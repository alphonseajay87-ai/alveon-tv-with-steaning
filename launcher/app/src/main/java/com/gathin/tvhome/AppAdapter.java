package com.gathin.tvhome;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * App tiles. The first {@link MainActivity#COLUMNS} positions are the pinned dock (favourites, fixed order),
 * the rest is alphabetical.
 */
public class AppAdapter extends RecyclerView.Adapter<AppAdapter.Holder> {

    interface TileListener {
        void onTileFocused(int position, View card);

        /** Called for D-pad Up/Down on a tile. Return true when handled. */
        boolean onTileVerticalKey(int position, int keyCode);

        /** A built-in dock tile (Settings, HDMI, Shortcuts) was clicked; type is one of the SPECIAL_ constants. */
        void onSpecialTile(int type);

        /** Long press on a tile. Return true when handled. */
        boolean onTileLongPress(int position);
    }

    /** Dock tokens in config.xml (dock_apps) that open a built-in screen instead of an app. */
    static final String TOKEN_SETTINGS = "@settings";
    static final String TOKEN_INPUTS = "@inputs";
    static final String TOKEN_SHORTCUTS = "@shortcuts";
    static final String TOKEN_STREAM = "@stream";
    static final int SPECIAL_NONE = 0;
    static final int SPECIAL_SETTINGS = 1;
    static final int SPECIAL_INPUTS = 2;
    static final int SPECIAL_SHORTCUTS = 3;
    static final int SPECIAL_STREAM = 4;

    static final class Entry {
        final String label;
        final ComponentName component;
        final String pkg;
        final Drawable banner;
        final Drawable icon;
        final int special;
        /** False for apps that only declare the normal LAUNCHER category (Chrome, Gallery, ...). */
        boolean leanback = true;
        int ambient;

        Entry(String label, ComponentName component, Drawable banner, Drawable icon) {
            this(label, component, banner, icon, SPECIAL_NONE);
        }

        Entry(String label, ComponentName component, Drawable banner, Drawable icon, int special) {
            this.label = label;
            this.component = component;
            this.pkg = component.getPackageName();
            this.banner = banner;
            this.icon = icon;
            this.special = special;
        }
    }

    /** Restrained focus zoom (was 1.10). */
    static final float FOCUS_SCALE = 1.08f;
    /** Corner radius of app tiles; keep in sync with res/drawable/tile_bg.xml. */
    static final float TILE_RADIUS_DP = 20f;
    /** Horizontal space between neighbouring tiles. */
    private static final float TILE_GAP_DP = 18f;

    /** Tile width in px when {@code columns} tiles share a row of this width, so any column count fits. */
    static int cardWidthPx(int usableWidthPx, int columns, float density) {
        int cell = usableWidthPx / Math.max(1, columns);
        return Math.max((int) (90 * density), cell - (int) (TILE_GAP_DP * density));
    }

    /** 16:9 tiles. */
    static int cardHeightPx(int cardWidthPx) {
        return cardWidthPx * 9 / 16;
    }

    /** Full height of one grid item: card + 8dp top/bottom padding + 8dp gap + 26dp name label (item_app.xml). */
    static int itemHeightPx(int cardHeightPx, float density) {
        return cardHeightPx + (int) (50 * density);
    }

    private final Context ctx;
    private final TileListener listener;
    private final int dockSize;
    /** Dock order: the user's own choice (long-press a dock tile) or res/values/config.xml, dock_apps. */
    private List<String> favourites;
    private final List<String> defaultFavourites;
    private final SharedPreferences prefs;
    private static final String PREF_DOCK = "dock";
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean loading;
    /** Never shown as tiles (res/values/config.xml, hidden_apps). */
    private final Set<String> hidden;
    private final List<Entry> items = new ArrayList<>();

    AppAdapter(Context ctx, TileListener listener, int dockSize) {
        this.ctx = ctx;
        this.listener = listener;
        this.dockSize = dockSize;
        this.defaultFavourites = Arrays.asList(ctx.getResources().getStringArray(R.array.dock_apps));
        this.prefs = ctx.getApplicationContext().getSharedPreferences("alveon", Context.MODE_PRIVATE);
        this.favourites = loadFavourites();
        this.hidden = new HashSet<>(Arrays.asList(ctx.getResources().getStringArray(R.array.hidden_apps)));
        // Tiles keep their identity across reload(), so a focused tile stays on its app instead of
        // its view being rebound to whatever app now sits in that slot.
        setHasStableIds(true);
    }

    private boolean dirty = true;

    /** Marks the app list as out of date (an app was installed, removed or updated). */
    void invalidate() {
        dirty = true;
    }

    interface LoadDone {
        void done(boolean changed);
    }

    /**
     * Rebuilds the list only when needed: the first time, or after an install/removal/dock edit. The heavy part
     * (querying every app and decoding its icon) runs off the main thread so the home screen appears at once.
     */
    void reloadIfNeeded(LoadDone cb) {
        if (!dirty) {
            cb.done(false);
            return;
        }
        if (loading) return;
        dirty = false;
        loading = true;
        final List<String> favs = new ArrayList<>(favourites);
        IO.execute(() -> {
            List<Entry> built;
            try {
                built = build(favs);
            } catch (Exception e) {
                built = new ArrayList<>();
            }
            final List<Entry> result = built;
            main.post(() -> {
                loading = false;
                items.clear();
                items.addAll(result);
                notifyDataSetChanged();
                cb.done(true);
            });
        });
    }

    private List<Entry> build(List<String> favs) {
        PackageManager pm = ctx.getPackageManager();
        Intent probe = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
        List<ResolveInfo> found = new ArrayList<>(pm.queryIntentActivities(probe, 0));
        // Many projector apps (Chrome, Gallery, Music, OfficeSuite, ScreenCast...) are not built for TV and only
        // declare the normal LAUNCHER category. Add them too, one tile per package.
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : found) {
            if (ri.activityInfo != null) seen.add(ri.activityInfo.packageName);
        }
        final int tvCount = found.size();
        Intent normal = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        for (ResolveInfo ri : pm.queryIntentActivities(normal, 0)) {
            if (ri.activityInfo != null && seen.add(ri.activityInfo.packageName)) found.add(ri);
        }
        List<Entry> fresh = new ArrayList<>();
        for (int idx = 0; idx < found.size(); idx++) {
            ResolveInfo ri = found.get(idx);
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (pkg.equals(ctx.getPackageName()) || hidden.contains(pkg)) continue;
            Drawable icon = ri.loadIcon(pm);
            String label = String.valueOf(ri.loadLabel(pm));
            Entry entry = new Entry(label, new ComponentName(pkg, ri.activityInfo.name), null, icon);
            entry.leanback = idx < tvCount;
            fresh.add(entry);
        }
        Collections.sort(fresh, (a, b) -> a.label.compareToIgnoreCase(b.label));

        // Dock: follow the saved/default order slot by slot (apps and built-in tiles), then top up with other
        // apps so the dock row is always full; everything else continues alphabetically in the grid.
        List<Entry> dock = new ArrayList<>();
        Set<Entry> used = new HashSet<>();
        Set<Integer> specialsUsed = new HashSet<>();
        for (String token : favs) {
            if (dock.size() >= dockSize) break;
            Entry s = specialEntry(token);
            if (s != null) {
                if (specialsUsed.add(s.special)) dock.add(s);
                continue;
            }
            for (Entry e : fresh) {
                if (!used.contains(e) && matches(token, e)) {
                    dock.add(e);
                    used.add(e);
                    break;
                }
            }
        }
        for (Entry e : fresh) {
            if (dock.size() >= dockSize) break;
            if (used.add(e)) dock.add(e);
        }
        List<Entry> ordered = new ArrayList<>(dock);
        for (Entry e : fresh) {
            if (!used.contains(e)) ordered.add(e);
        }
        return ordered;
    }

    private static boolean matches(String token, Entry e) {
        if (token.equals(e.pkg)) return true;
        return token.startsWith("label:") && token.substring(6).trim().equalsIgnoreCase(e.label.trim());
    }

    // ---- editable dock ---------------------------------------------------------------------------

    private List<String> loadFavourites() {
        String saved = prefs.getString(PREF_DOCK, null);
        if (saved == null || saved.trim().isEmpty()) return new ArrayList<>(defaultFavourites);
        return new ArrayList<>(Arrays.asList(saved.split("\n")));
    }

    /** The dock as it is shown right now, one token per slot (package name or @token). */
    List<String> currentDockTokens() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < Math.min(dockSize, items.size()); i++) {
            Entry e = items.get(i);
            out.add(e.special == SPECIAL_NONE ? e.pkg : tokenOf(e.special));
        }
        return out;
    }

    static String tokenOf(int special) {
        switch (special) {
            case SPECIAL_SETTINGS: return TOKEN_SETTINGS;
            case SPECIAL_INPUTS: return TOKEN_INPUTS;
            case SPECIAL_SHORTCUTS: return TOKEN_SHORTCUTS;
            case SPECIAL_STREAM: return TOKEN_STREAM;
            default: return "";
        }
    }

    void saveDock(List<String> tokens) {
        favourites = new ArrayList<>(tokens);
        prefs.edit().putString(PREF_DOCK, TextUtils.join("\n", tokens)).apply();
        dirty = true;
    }

    void resetDock() {
        prefs.edit().remove(PREF_DOCK).apply();
        favourites = new ArrayList<>(defaultFavourites);
        dirty = true;
    }

    /** Every installed app tile (not the built-in ones), alphabetical, for the dock picker. */
    List<Entry> allApps() {
        List<Entry> out = new ArrayList<>();
        for (Entry e : items) if (e.special == SPECIAL_NONE) out.add(e);
        Collections.sort(out, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }

    Entry specialEntryFor(int special) {
        return specialEntry(tokenOf(special));
    }

    boolean isSpecialAt(int position) {
        return position >= 0 && position < items.size() && items.get(position).special != SPECIAL_NONE;
    }

    int specialAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position).special : SPECIAL_NONE;
    }

    Drawable iconAt(int position) {
        return position >= 0 && position < items.size() ? iconCopy(items.get(position)) : null;
    }

    Drawable iconCopy(Entry e) {
        Drawable.ConstantState cs = e.icon != null ? e.icon.getConstantState() : null;
        return cs != null ? cs.newDrawable().mutate() : e.icon;
    }

    private Entry specialEntry(String token) {
        Entry e = null;
        if (TOKEN_SETTINGS.equals(token)) {
            e = new Entry(ctx.getString(R.string.settings),
                    new ComponentName(ctx.getPackageName(), "builtin.settings"),
                    null, ctx.getDrawable(R.drawable.ic_settings), SPECIAL_SETTINGS);
            e.ambient = 0xFF7D8590;
        } else if (TOKEN_INPUTS.equals(token)) {
            e = new Entry(ctx.getString(R.string.dock_inputs),
                    new ComponentName(ctx.getPackageName(), "builtin.inputs"),
                    null, ctx.getDrawable(R.drawable.ic_input), SPECIAL_INPUTS);
            e.ambient = 0xFF3B82F6;
        } else if (TOKEN_STREAM.equals(token)) {
            e = new Entry(ctx.getString(R.string.dock_stream),
                    new ComponentName(ctx.getPackageName(), "builtin.stream"),
                    null, ctx.getDrawable(R.drawable.ic_stream), SPECIAL_STREAM);
            e.ambient = 0xFFE0457B;
        } else if (TOKEN_SHORTCUTS.equals(token)) {
            e = new Entry(ctx.getString(R.string.shortcuts),
                    new ComponentName(ctx.getPackageName(), "builtin.shortcuts"),
                    null, ctx.getDrawable(R.drawable.ic_shortcuts), SPECIAL_SHORTCUTS);
            e.ambient = 0xFF8B5CF6;
        }
        return e;
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app, parent, false);
        // Size tiles from the real grid width so six (or any number of) columns fit on this screen.
        float density = parent.getResources().getDisplayMetrics().density;
        int usable = parent.getMeasuredWidth() - parent.getPaddingLeft() - parent.getPaddingRight();
        if (usable > 0) {
            int cw = cardWidthPx(usable, dockSize, density);
            int ch = cardHeightPx(cw);
            View card = v.findViewById(R.id.card);
            ViewGroup.LayoutParams cp = card.getLayoutParams();
            cp.width = cw;
            cp.height = ch;
            card.setLayoutParams(cp);
            View nameView = v.findViewById(R.id.name);
            ViewGroup.MarginLayoutParams np = (ViewGroup.MarginLayoutParams) nameView.getLayoutParams();
            np.width = cw;
            np.topMargin = ch + (int) (8 * density);
            nameView.setLayoutParams(np);
            // Logo only: a large icon centred on the tile.
            View iconView = v.findViewById(R.id.icon);
            ViewGroup.LayoutParams ip = iconView.getLayoutParams();
            ip.width = Math.round(ch * 0.62f);
            ip.height = Math.round(ch * 0.62f);
            iconView.setLayoutParams(ip);
        }
        return new Holder(v, listener);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder h, int position) {
        Entry e = items.get(position);
        h.name.setText(e.label);
        h.name.setVisibility(View.GONE);   // logos only: no app names under the tiles
        boolean focused = h.card.isFocused();   // a rebind after reload() can hit the focused tile
        h.name.setAlpha(focused ? 1f : 0f);
        h.card.setScaleX(focused ? FOCUS_SCALE : 1f);
        h.card.setScaleY(focused ? FOCUS_SCALE : 1f);
        // Logo only: every tile shows the app's icon, never its wide banner or its name.
        h.banner.setImageDrawable(null);
        h.banner.setVisibility(View.GONE);
        h.icon.setImageDrawable(e.icon);
        h.icon.setContentDescription(e.label);
        h.icon.setVisibility(View.VISIBLE);
        h.label.setVisibility(View.GONE);
        h.card.setOnClickListener(v -> {
            if (e.special != SPECIAL_NONE) {
                if (listener != null) listener.onSpecialTile(e.special);
            } else {
                launch(e);
            }
        });
        h.card.setOnLongClickListener(v -> {
            int p = h.getBindingAdapterPosition();
            return listener != null && p != RecyclerView.NO_POSITION && listener.onTileLongPress(p);
        });
    }

    private void launch(Entry e) {
        Intent i = new Intent(Intent.ACTION_MAIN)
                .addCategory(e.leanback ? Intent.CATEGORY_LEANBACK_LAUNCHER : Intent.CATEGORY_LAUNCHER)
                .setComponent(e.component)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            ctx.startActivity(i);
        } catch (Exception ex) {
            Toast.makeText(ctx, ctx.getString(R.string.cant_open, e.label), Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).component.flattenToShortString().hashCode();
    }

    /** Stable key for the app at a position (its component), or null. */
    String keyAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position).component.flattenToShortString() : null;
    }

    /** Position of the app with this key, or -1 when it is gone. */
    int positionOf(String key) {
        if (key == null) return -1;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).component.flattenToShortString().equals(key)) return i;
        }
        return -1;
    }

    /** Package of the app at a position, or null (built-in tiles have none worth matching). */
    String packageAt(int position) {
        return position >= 0 && position < items.size() && items.get(position).special == SPECIAL_NONE
                ? items.get(position).pkg : null;
    }

    String labelAt(int position) {
        return position >= 0 && position < items.size() ? items.get(position).label : "";
    }

    /** A vivid colour sampled from the app's banner (or icon), cached per entry. */
    int ambientColorAt(int position) {
        if (position < 0 || position >= items.size()) return 0xFF444444;
        Entry e = items.get(position);
        if (e.ambient == 0) e.ambient = vividColor(e.banner != null ? e.banner : e.icon);
        return e.ambient;
    }

    /** A private copy of the app's banner for the featured backdrop, or null (built-in tiles, no artwork). */
    Drawable backdropAt(int position) {
        if (position < 0 || position >= items.size()) return null;
        Drawable d = items.get(position).banner;
        if (d == null) return null;
        Drawable.ConstantState cs = d.getConstantState();
        return cs != null ? cs.newDrawable().mutate() : null;
    }

    private static int vividColor(Drawable live) {
        if (live == null) return 0xFF444444;
        // Draw a private copy: changing the bounds of the drawable an ImageView shows would blank the tile.
        Drawable d = live.getConstantState() != null ? live.getConstantState().newDrawable().mutate() : live;
        Rect saved = new Rect(d.getBounds());
        int n = 12;
        Bitmap bmp = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        d.setBounds(0, 0, n, n);
        d.draw(c);
        d.setBounds(saved);
        float[] hsv = new float[3];
        int best = 0xFF444444;
        float bestScore = -1f;
        long r = 0, g = 0, b = 0;
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                int p = bmp.getPixel(x, y);
                r += Color.red(p);
                g += Color.green(p);
                b += Color.blue(p);
                Color.colorToHSV(p, hsv);
                float score = hsv[1] * Math.min(1f, hsv[2] * 1.4f);   // saturated and not too dark
                if (score > bestScore) {
                    bestScore = score;
                    best = p;
                }
            }
        }
        bmp.recycle();
        if (bestScore < 0.25f) {   // nearly monochrome banner (e.g. white): use its average, lifted
            int avg = Color.rgb((int) (r / (n * n)), (int) (g / (n * n)), (int) (b / (n * n)));
            Color.colorToHSV(avg, hsv);
            hsv[2] = Math.max(hsv[2], 0.55f);
            return Color.HSVToColor(hsv);
        }
        Color.colorToHSV(best, hsv);
        hsv[1] = Math.min(1f, hsv[1] * 1.1f);
        hsv[2] = Math.max(0.5f, hsv[2]);
        return Color.HSVToColor(hsv);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final View card;
        final ImageView banner;
        final ImageView icon;
        final TextView label;
        final TextView name;

        Holder(View v, TileListener listener) {
            super(v);
            card = v.findViewById(R.id.card);
            banner = v.findViewById(R.id.banner);
            icon = v.findViewById(R.id.icon);
            label = v.findViewById(R.id.label);
            name = v.findViewById(R.id.name);

            final float density = v.getResources().getDisplayMetrics().density;
            final float radius = density * TILE_RADIUS_DP;
            card.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
                }
            });
            card.setClipToOutline(true);

            card.setOnKeyListener((view, keyCode, event) -> {
                if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
                if (keyCode != KeyEvent.KEYCODE_DPAD_UP && keyCode != KeyEvent.KEYCODE_DPAD_DOWN) return false;
                int pos = getBindingAdapterPosition();
                return listener != null && pos != RecyclerView.NO_POSITION && listener.onTileVerticalKey(pos, keyCode);
            });

            card.setOnFocusChangeListener((view, focused) -> {
                float s = focused ? FOCUS_SCALE : 1.0f;
                view.animate().scaleX(s).scaleY(s)
                        .setDuration(focused ? 170 : 130)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator(1.5f))
                        .start();
                name.animate().alpha(focused ? 1f : 0f)
                        .translationY(focused ? density * 4f : -density * 6f)
                        .setDuration(220).start();
                int pos = getBindingAdapterPosition();
                if (focused && listener != null && pos != RecyclerView.NO_POSITION) {
                    listener.onTileFocused(pos, view);
                }
            });
        }
    }
}
