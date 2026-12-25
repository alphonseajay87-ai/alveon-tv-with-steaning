package com.gathin.tvhome;

import android.app.Activity;
import android.app.Dialog;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.graphics.Color;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.tv.TvContract;
import android.media.tv.TvInputInfo;
import android.media.tv.TvInputManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AnimationUtils;
import android.view.animation.LayoutAnimationController;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.List;

/**
 * tvOS style home: charcoal background, a featured backdrop, a pinned dock row, an app grid, and one glass
 * highlight that springs between tiles.
 */
public class MainActivity extends Activity implements AppAdapter.TileListener {

    /** Tiles per row and dock slots (res/values/config.xml, columns). Set in onCreate. */
    static int COLUMNS = 4;
    private static final long SIGNAL_MS = 15_000L;
    /** How strongly the focused app's artwork shows through at the top of the screen. */
    private static final float BACKDROP_ALPHA = 0.5f;
    /** How long each trending YouTube video stays on the top shelf. */
    private static final long CAROUSEL_MS = 6_000L;
    private String liveTvPkg;

    private AppAdapter adapter;
    private RecyclerView grid;
    private FrameLayout root;
    private GlassView glass;
    private View ambient;
    private ImageView backdrop;
    private TextView heroName;
    private TextView heroSub;
    private float heroY;
    private int carouselIndex;
    private boolean carouselOn;
    private List<PreviewItem> carouselItems;
    private GradientDrawable ambientGlow;
    private int ambientColor;
    private boolean heroShown;
    private TextView greeting;
    private SignalView wifiSignal;
    private SpringAnimation springX, springY;
    private float glassTargetX, glassTargetY;
    private boolean glassShown;
    // Static so they survive the activity being destroyed while another app is open (low-memory TVs,
    // or Developer options → "Don't keep activities"); they only reset when the process dies.
    private static int lastFocused = 0;
    /** The tiles slide in only the first time the home screen appears, not on every return from an app. */
    private static boolean introPlayed;
    /** App of the last focused tile, so focus follows it when the app list changes. */
    private static String lastFocusedKey;
    private float density;
    /** The visible launcher, for the phone remote. */
    static volatile MainActivity current;
    static volatile boolean resumed;
    private String pendingFocusKey;
    private static boolean setupShown;
    private boolean setupChain;
    private static final int REQ_BATTERY = 90, REQ_HOME = 91;
    private Dialog openDialog;

    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Refreshes the network pill when the connection changes: at boot Wi-Fi often connects after Home is shown. */
    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(@NonNull Network network) {
            handler.post(MainActivity.this::updateWifiLabel);
            // At boot Wi-Fi often connects after the home screen is shown: fetch the previews as soon as it does.
            handler.post(MainActivity.this::refreshFeeds);
        }

        @Override
        public void onLost(@NonNull Network network) {
            handler.post(MainActivity.this::updateWifiLabel);
        }
    };
    private final Runnable minuteTick = new Runnable() {
        @Override
        public void run() {
            updateGreeting();
            updateWifiLabel();
            handler.postDelayed(this, SIGNAL_MS);
        }
    };

    /** Flags the app list for a rebuild when apps are installed, removed or updated. */
    private final BroadcastReceiver packageReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (adapter != null) adapter.invalidate();
        }
    };

    /** Advances the YouTube top shelf to the next trending video. */
    private final Runnable carouselTick = new Runnable() {
        @Override
        public void run() {
            if (!carouselOn) return;
            showCarouselItem();
        }
    };

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(LocaleUtil.wrap(base));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        // The root view paints the whole screen itself; dropping the window background avoids drawing it twice.
        getWindow().setBackgroundDrawable(null);
        density = getResources().getDisplayMetrics().density;
        COLUMNS = Math.max(1, getResources().getInteger(R.integer.columns));
        liveTvPkg = getString(R.string.live_tv_package).trim();

        root = findViewById(R.id.root);
        glass = findViewById(R.id.glass);
        ambient = findViewById(R.id.ambient);
        backdrop = findViewById(R.id.backdrop);
        heroName = findViewById(R.id.heroName);
        heroSub = findViewById(R.id.heroSub);
        ambientGlow = new GradientDrawable();
        ambientGlow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        ambientGlow.setGradientCenter(0.32f, 0.42f);
        ambient.setBackground(ambientGlow);
        ambient.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) ->
                ambientGlow.setGradientRadius((r - l) * 0.62f));
        greeting = findViewById(R.id.greeting);
        wifiSignal = findViewById(R.id.wifiSignal);

        grid = findViewById(R.id.grid);
        grid.setLayoutManager(new GridLayoutManager(this, COLUMNS));
        grid.setHasFixedSize(true);
        grid.setItemViewCacheSize(14);
        grid.getRecycledViewPool().setMaxRecycledViews(0, 24);
        grid.setItemAnimator(null);
        grid.addItemDecoration(new DockDecoration(COLUMNS, density));
        grid.setLayoutAnimation(new LayoutAnimationController(
                AnimationUtils.loadAnimation(this, R.anim.tile_enter), 0.03f));
        adapter = new AppAdapter(this, this, COLUMNS);
        grid.setAdapter(adapter);
        IntentFilter pkgFilter = new IntentFilter();
        pkgFilter.addAction(Intent.ACTION_PACKAGE_ADDED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REMOVED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_CHANGED);
        pkgFilter.addAction(Intent.ACTION_PACKAGE_REPLACED);
        pkgFilter.addDataScheme("package");
        registerReceiver(packageReceiver, pkgFilter);

        // tvOS layout: push the dock row to the bottom of the screen; the grid hides below until you press Down.
        grid.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            int h = b - t;
            // Item height follows the tile size, which follows the grid width and column count.
            int usable = (r - l) - grid.getPaddingLeft() - grid.getPaddingRight();
            int cardH = AppAdapter.cardHeightPx(AppAdapter.cardWidthPx(usable, COLUMNS, density));
            int dockRow = AppAdapter.itemHeightPx(cardH, density) + (int) ((6 + 12) * density);   // plus DockDecoration offsets
            int want = Math.max(0, h - dockRow - (int) (30 * density));
            if (grid.getPaddingTop() != want) {
                grid.setPadding(grid.getPaddingLeft(), want, grid.getPaddingRight(), grid.getPaddingBottom());
            }
        });

        // Keep the glass glued to its tile while the grid scrolls.
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (!glassShown) return;
                glassTargetY -= dy;
                if (springY.isRunning()) springY.animateToFinalPosition(glassTargetY);
                else glass.setTranslationY(glassTargetY);
            }
        });

        // Liquid feel: soft springs on the highlight's position.
        springX = new SpringAnimation(glass, DynamicAnimation.TRANSLATION_X);
        springY = new SpringAnimation(glass, DynamicAnimation.TRANSLATION_Y);
        for (SpringAnimation s : new SpringAnimation[]{springX, springY}) {
            s.setSpring(new SpringForce().setStiffness(700f).setDampingRatio(0.88f));
        }

        View btnInputs = findViewById(R.id.btnInputs);
        View btnSettings = findViewById(R.id.btnSettings);
        btnInputs.setOnClickListener(v -> openHdmi());
        btnSettings.setOnClickListener(v -> openSettings());
        // Long-press Settings for the projector shortcuts (display, sound, language, phone remote...).
        btnSettings.setOnLongClickListener(v -> {
            showSecretMenu();
            return true;
        });

        // Keep focus on the top bar at its ends and at the top: Android's focus finder would otherwise
        // jump to a tile far below when there is nothing in that direction.
        View.OnKeyListener pillKeys = (v, keyCode, event) -> {
            if (ListDialog.isConfirm(keyCode)) {
                // OK / Enter on a top-bar button: click it directly (works with every remote and the phone remote).
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) v.performClick();
                return true;
            }
            if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return true;
            if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT && v.getId() == R.id.brand) return true;
            return keyCode == KeyEvent.KEYCODE_DPAD_RIGHT && v.getId() == R.id.btnSettings;
        };
        btnInputs.setOnKeyListener(pillKeys);
        View brandView = findViewById(R.id.brand);
        brandView.setOnKeyListener(pillKeys);
        // Hidden menu: select the ALVéON wordmark (Left from the HDMI button), or press Menu on the remote.
        brandView.setOnClickListener(v -> showSecretMenu());
        btnSettings.setOnKeyListener(pillKeys);

        // Hide the glass when focus leaves the tiles.
        getWindow().getDecorView().getViewTreeObserver().addOnGlobalFocusChangeListener((oldF, newF) -> {
            boolean onTile = newF != null && newF.getId() == R.id.card;
            if (!onTile) hideGlass();
        });

        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null) cm.registerDefaultNetworkCallback(networkCallback);
    }

    @Override
    protected void onResume() {
        super.onResume();
        glassShown = false;
        glass.setAlpha(0f);
        heroShown = false;
        heroName.setAlpha(0f);
        ambient.setAlpha(0f);
        backdrop.setAlpha(0f);
        heroSub.setAlpha(0f);
        refreshFeeds();
        // Read these before reload(): rebinding can move focus to the first tile and overwrite them.
        final String returnKey = lastFocusedKey;
        final int returnSlot = lastFocused;
        updateGreeting();
        updateWifiLabel();
        handler.postDelayed(minuteTick, SIGNAL_MS);
        current = this;
        resumed = true;
        RemoteService.start(getApplicationContext());

        // The app list loads off the main thread, so the home screen appears at once. Return to the app we
        // left from, or the same slot if that app is gone; always refocus, as a rebind can move focus.
        adapter.reloadIfNeeded(changed -> {
            if (changed && !introPlayed) {
                introPlayed = true;
                grid.scheduleLayoutAnimation();
            }
            grid.post(() -> {
                String key = pendingFocusKey != null ? pendingFocusKey : returnKey;
                pendingFocusKey = null;
                int pos = adapter.positionOf(key);
                focusTile(pos >= 0 ? pos : returnSlot);
            });
            // First launch only: offer the one-time setup (background running, home screen).
            if (!setupShown && !isSetupDone()) {
                setupShown = true;
                handler.postDelayed(this::showSetup, 700);
            }
        });
    }

    /** Fetches the YouTube and Netflix previews when they are missing or stale (no-op otherwise). */
    private void refreshFeeds() {
        FeedListener feedListener = () -> {
            // New previews arrived while a YouTube or Netflix tile is already focused: start showing them.
            if (heroShown) updateCarousel(lastFocused);
        };
        YouTubeFeed.refresh(this, feedListener);
        TmdbFeed.refresh(this, feedListener);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        if (current == this) current = null;
        handler.removeCallbacks(minuteTick);
        stopCarousel();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        try {
            unregisterReceiver(packageReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        if (cm != null) cm.unregisterNetworkCallback(networkCallback);
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_SETTINGS) {
            // Menu on a dock tile edits that tile; anywhere else it opens the hidden ALVéON menu.
            View f = getCurrentFocus();
            if (f != null && f.getId() == R.id.card && lastFocused < COLUMNS && adapter.getItemCount() > 0) {
                showDockMenu(lastFocused);
            } else {
                showSecretMenu();
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void onBackPressed() {
        // Home screen: Back goes nowhere.
    }

    // ---- glass highlight -------------------------------------------------------------------------

    @Override
    public void onTileFocused(int position, View card) {
        lastFocused = position;
        lastFocusedKey = adapter.keyAt(position);
        // Tile rect in root coordinates, using layout positions (ignores the scale animation).
        Rect r = new Rect(0, 0, card.getWidth(), card.getHeight());
        root.offsetDescendantRectToMyCoords(card, r);
        float pad = 6f * density;        // matches GlassView's glow inset
        float w = card.getWidth() * AppAdapter.FOCUS_SCALE + 2 * pad;
        float h = card.getHeight() * AppAdapter.FOCUS_SCALE + 2 * pad;
        float x = r.exactCenterX() - w / 2f;
        float y = r.exactCenterY() - h / 2f;

        ViewGroup.LayoutParams lp = glass.getLayoutParams();
        if (lp.width != (int) w || lp.height != (int) h) {
            lp.width = (int) w;
            lp.height = (int) h;
            glass.setLayoutParams(lp);
            glass.setRadius(AppAdapter.TILE_RADIUS_DP * density * AppAdapter.FOCUS_SCALE + pad);
        }
        glassTargetX = x;
        glassTargetY = y;
        if (!glassShown) {
            springX.cancel();
            springY.cancel();
            glass.setTranslationX(x);
            glass.setTranslationY(y);
            glass.animate().alpha(1f).setDuration(180).start();
            glassShown = true;
        } else {
            springX.animateToFinalPosition(x);
            springY.animateToFinalPosition(y);
        }
        View item = (View) card.getParent();
        if (position < COLUMNS) {
            // Dock: park it at the bottom of the screen and show the top shelf for this app.
            int decoratedTop = item.getTop() - (int) (6 * density);
            int dy = decoratedTop - grid.getPaddingTop();
            if (Math.abs(dy) > 1) grid.smoothScrollBy(0, dy);
            showHero(position, r.top - dy);
        } else {
            hideHero();
            // Scroll just enough so the whole glass (not only the tile) is visible.
            Rect want = new Rect(0, -(int) pad * 2, item.getWidth(), item.getHeight() + (int) pad);
            grid.requestChildRectangleOnScreen(item, want, false);
        }
    }

    // ---- top shelf -------------------------------------------------------------------------------

    private void showHero(int position, float dockTopInRoot) {
        String label = adapter.labelAt(position);
        int color = adapter.ambientColorAt(position);
        float y = dockTopInRoot - (14 + 26 + 34) * density - heroName.getHeight();
        heroY = y;
        boolean changed = !label.contentEquals(heroName.getText());

        if (!heroShown) {
            heroName.setText(label);
            heroName.setY(y);
            heroName.setTranslationX(0f);
            heroName.animate().alpha(1f).setDuration(180).start();
            setAmbient(color);
            ambient.animate().alpha(1f).setDuration(350).start();
            showBackdrop(position);
            heroShown = true;
        } else if (changed) {
            showBackdrop(position);
            heroName.animate().alpha(0f).translationX(-12 * density).setDuration(90).withEndAction(() -> {
                heroName.setText(label);
                heroName.setY(y);
                heroName.setTranslationX(12 * density);
                heroName.animate().alpha(1f).translationX(0f).setDuration(140).start();
            }).start();
            if (color != ambientColor) {
                ambient.animate().alpha(0.35f).setDuration(140).withEndAction(() -> {
                    setAmbient(color);
                    ambient.animate().alpha(1f).setDuration(300).start();
                }).start();
            }
        } else {
            heroName.setY(y);
        }
        updateCarousel(position);
    }

    // ---- trending top shelf (YouTube and Netflix) -------------------------------------------------

    /** Runs the carousel while a YouTube or Netflix tile is focused and its previews are loaded; stops it otherwise. */
    private void updateCarousel(int position) {
        String pkg = adapter.packageAt(position);
        List<PreviewItem> list = null;
        if (pkg != null) {
            if (pkg.startsWith("com.google.android.youtube")) list = YouTubeFeed.items();
            else if (pkg.startsWith("com.netflix")) list = TmdbFeed.items();
        }
        if (list != null && !list.isEmpty()) {
            if (!carouselOn || list != carouselItems) {
                carouselOn = true;
                carouselItems = list;
                carouselIndex = 0;
                handler.removeCallbacks(carouselTick);
                showCarouselItem();
            }
        } else {
            stopCarousel();
        }
    }

    private void showCarouselItem() {
        List<PreviewItem> list = carouselItems;
        if (list == null || list.isEmpty()) {
            stopCarousel();
            return;
        }
        PreviewItem it = list.get(carouselIndex % list.size());
        carouselIndex++;
        backdrop.animate().cancel();
        backdrop.setImageBitmap(it.thumb);
        backdrop.setAlpha(0f);
        backdrop.animate().alpha(0.8f).setDuration(500).withLayer().start();
        heroSub.setText(it.subtitle.isEmpty() ? it.title : it.title + "  ·  " + it.subtitle);
        heroSub.setY(heroY + heroName.getHeight() + 6 * density);
        heroSub.animate().cancel();
        heroSub.setAlpha(0f);
        heroSub.animate().alpha(1f).setDuration(500).start();
        handler.removeCallbacks(carouselTick);
        handler.postDelayed(carouselTick, CAROUSEL_MS);
    }

    private void stopCarousel() {
        handler.removeCallbacks(carouselTick);
        if (carouselOn) {
            carouselOn = false;
            heroSub.animate().cancel();
            heroSub.animate().alpha(0f).setDuration(160).start();
        }
    }

    /** Fades in the focused app's artwork, enlarged, as the featured backdrop (nothing for built-in tiles). */
    private void showBackdrop(int position) {
        // Only the YouTube and Netflix previews use the backdrop (see showCarouselItem); everything else stays black.
        backdrop.animate().cancel();
        backdrop.animate().alpha(0f).setDuration(200).start();
    }

    private void setAmbient(int color) {
        ambientColor = color;
        int c = color & 0x00FFFFFF;
        ambientGlow.setColors(new int[]{0x38000000 | c, 0x14000000 | c, 0x00000000 | c});
    }

    private void hideHero() {
        if (!heroShown) return;
        heroShown = false;
        heroName.animate().alpha(0f).setDuration(160).start();
        ambient.animate().alpha(0f).setDuration(300).start();
        backdrop.animate().alpha(0f).setDuration(300).start();
        stopCarousel();
    }

    private void hideGlass() {
        if (!glassShown) return;
        glassShown = false;
        glass.animate().alpha(0f).setDuration(160).start();
    }

    // ---- navigation ------------------------------------------------------------------------------

    @Override
    public void onSpecialTile(int type) {
        if (type == AppAdapter.SPECIAL_SETTINGS) {
            openSettings();
        } else if (type == AppAdapter.SPECIAL_INPUTS) {
            openHdmi();
        } else if (type == AppAdapter.SPECIAL_SHORTCUTS) {
            showShortcuts();
        } else if (type == AppAdapter.SPECIAL_STREAM) {
            try {
                startActivity(new Intent(this, StreamActivity.class));
            } catch (Exception e) {
                // ignore: the tile simply does nothing if the activity cannot start
            }
        }
    }

    void openSettings() {
        try {
            startActivity(new Intent(this, SettingsActivity.class));
        } catch (Exception e) {
            if (!SystemUi.openSettings(this)) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
        }
    }

    /** The projector has one HDMI port: go straight to it, and only show the Inputs menu if that fails. */
    void openHdmi() {
        try {
            if (!Inputs.openHdmi(this)) showInputs();
        } catch (RuntimeException e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean onTileVerticalKey(int position, int keyCode) {
        int count = adapter.getItemCount();
        int target;
        if (keyCode == KeyEvent.KEYCODE_DPAD_UP) {
            if (position < COLUMNS) return false;          // dock row: let focus move to the top bar
            target = position - COLUMNS;
        } else {
            int lastRowStart = ((count - 1) / COLUMNS) * COLUMNS;
            if (position >= lastRowStart) return true;     // already on the last row: stay put
            target = Math.min(position + COLUMNS, count - 1);
        }
        focusTile(target);
        return true;
    }

    private void focusTile(int position) {
        if (adapter.getItemCount() == 0) return;
        final int pos = Math.max(0, Math.min(position, adapter.getItemCount() - 1));
        RecyclerView.ViewHolder vh = grid.findViewHolderForAdapterPosition(pos);
        if (vh != null) {
            View card = vh.itemView.findViewById(R.id.card);
            // Already focused (e.g. back from an app): no focus change fires, so restore the glass by hand.
            if (card.isFocused()) onTileFocused(pos, card);
            else card.requestFocus();
            return;
        }
        // Not laid out yet: scroll there, then focus once the scroll settles.
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return;
                rv.removeOnScrollListener(this);
                RecyclerView.ViewHolder h = rv.findViewHolderForAdapterPosition(pos);
                View target = h != null ? h.itemView.findViewById(R.id.card) : rv.getChildAt(0);
                if (target != null) target.requestFocus();
            }
        });
        grid.smoothScrollToPosition(pos);
    }

    // ---- top bar ---------------------------------------------------------------------------------

    private void updateGreeting() {
        int hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        int res;
        if (hour < 5) res = R.string.good_night;
        else if (hour < 12) res = R.string.good_morning;
        else if (hour < 17) res = R.string.good_afternoon;
        else if (hour < 22) res = R.string.good_evening;
        else res = R.string.good_night;
        greeting.setText(res);
    }

    /** Updates the four signal bars: Wi-Fi strength, full for Ethernet/other links, dim when offline. */
    @SuppressWarnings("deprecation")
    private void updateWifiLabel() {
        int level = 0;
        boolean offline = false;
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            Network net = cm != null ? cm.getActiveNetwork() : null;
            NetworkCapabilities caps = net != null ? cm.getNetworkCapabilities(net) : null;
            if (caps == null) {
                offline = true;
            } else if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo info = wm != null ? wm.getConnectionInfo() : null;
                if (info != null) level = WifiManager.calculateSignalLevel(info.getRssi(), 5);
            } else {
                level = 4;
            }
        } catch (Exception ignored) {
        }
        wifiSignal.setLevel(level, offline);
    }

    private void open(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    // ---- dock editing, shortcuts ------------------------------------------------------------------

    @Override
    public boolean onTileLongPress(int position) {
        if (position < COLUMNS) {
            showDockMenu(position);
            return true;
        }
        String pkg = adapter.packageAt(position);
        if (pkg == null) return false;
        openAppInfo(pkg);
        return true;
    }

    private void openAppInfo(String pkg) {
        open(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
    }

    /** Shows a menu and, when it closes, restores the glass highlight on the tile that still has focus. */
    private void showList(String title, List<ListDialog.Row> rows) {
        Dialog d = ListDialog.show(this, title, rows);
        d.setOnDismissListener(x -> grid.post(() -> focusTile(lastFocused)));
    }

    private void showDockMenu(final int slot) {
        List<ListDialog.Row> rows = new ArrayList<>();
        if (slot > 0) rows.add(new ListDialog.Row(getString(R.string.move_left), null, null, () -> moveDock(slot, -1)));
        if (slot < COLUMNS - 1) {
            rows.add(new ListDialog.Row(getString(R.string.move_right), null, null, () -> moveDock(slot, 1)));
        }
        rows.add(new ListDialog.Row(getString(R.string.replace_with), null, null, () -> pickReplacement(slot)));
        String pkg = adapter.packageAt(slot);
        if (pkg != null) rows.add(new ListDialog.Row(getString(R.string.app_info), null, null, () -> openAppInfo(pkg)));
        rows.add(new ListDialog.Row(getString(R.string.reset_dock), null, null, () -> {
            adapter.resetDock();
            reloadAndFocusSlot(slot);
        }));
        showList( adapter.labelAt(slot), rows);
    }

    private void moveDock(int slot, int delta) {
        List<String> tokens = adapter.currentDockTokens();
        int target = slot + delta;
        if (target < 0 || target >= tokens.size() || slot >= tokens.size()) return;
        Collections.swap(tokens, slot, target);
        adapter.saveDock(tokens);
        reloadAndFocusSlot(target);
    }

    private void pickReplacement(final int slot) {
        List<ListDialog.Row> rows = new ArrayList<>();
        int[] specials = {AppAdapter.SPECIAL_STREAM, AppAdapter.SPECIAL_INPUTS, AppAdapter.SPECIAL_SETTINGS, AppAdapter.SPECIAL_SHORTCUTS};
        for (int sp : specials) {
            AppAdapter.Entry e = adapter.specialEntryFor(sp);
            if (e == null) continue;
            final String token = AppAdapter.tokenOf(sp);
            Drawable ic = adapter.iconCopy(e);
            if (ic != null) ic.setTint(0xFFFFFFFF);
            rows.add(new ListDialog.Row(e.label, null, ic, () -> replaceDock(slot, token)));
        }
        for (AppAdapter.Entry e : adapter.allApps()) {
            final String token = e.pkg;
            rows.add(new ListDialog.Row(e.label, null, adapter.iconCopy(e), () -> replaceDock(slot, token)));
        }
        showList( getString(R.string.pick_title), rows);
    }

    private void replaceDock(int slot, String token) {
        List<String> tokens = adapter.currentDockTokens();
        if (slot >= tokens.size()) return;
        int j = tokens.indexOf(token);
        if (j >= 0 && j != slot) Collections.swap(tokens, j, slot);
        else tokens.set(slot, token);
        adapter.saveDock(tokens);
        reloadAndFocusSlot(slot);
    }

    private void reloadAndFocusSlot(final int slot) {
        adapter.reloadIfNeeded(changed -> grid.post(() -> focusTile(slot)));
    }

    /**
     * Hidden menu (select the ALVéON wordmark, press Menu, or long-press Settings): server address and status,
     * dock editing, the real HDMI input, language, and the full list of inputs the projector reports.
     */
    void showSecretMenu() {
        List<ListDialog.Row> rows = new ArrayList<>();
        String addr = RemoteServer.address(this);
        rows.add(new ListDialog.Row(getString(R.string.remote_title),
                addr == null ? RemoteServer.status(this)
                        : getString(R.string.remote_open, addr, RemoteServer.pin(this)),
                null, () -> {
                    RemoteServer.newPin(this);
                    Toast.makeText(this, getString(R.string.remote_new_pin) + ": " + RemoteServer.pin(this),
                            Toast.LENGTH_LONG).show();
                }));
        rows.add(new ListDialog.Row("Server status", RemoteServer.status(this), null, null));
        rows.add(new ListDialog.Row(getString(R.string.edit_dock), null, null, this::showEditDockPicker));
        String chosen = Inputs.chosen(this);
        rows.add(new ListDialog.Row(getString(R.string.choose_hdmi),
                chosen == null ? getString(R.string.lang_auto) : chosen.replaceAll(".*/", ""),
                null, () -> showInputList(true)));
        rows.add(new ListDialog.Row(getString(R.string.hdmi_app), hdmiAppName(), null, this::showHdmiAppPicker));
        rows.add(new ListDialog.Row(getString(R.string.hdmi_viewer),
                getString(Inputs.viewerFirst(this) ? R.string.viewer_on : R.string.viewer_off), null, () -> {
                    Inputs.setViewerFirst(this, !Inputs.viewerFirst(this));
                    Toast.makeText(this, getString(Inputs.viewerFirst(this) ? R.string.viewer_on : R.string.viewer_off),
                            Toast.LENGTH_SHORT).show();
                }));
        rows.add(new ListDialog.Row(getString(R.string.all_inputs), null, null, () -> showInputList(false)));
        rows.add(new ListDialog.Row(getString(R.string.sc_language), languageName(), null, () -> {
            LocaleUtil.cycle(this);
            recreate();
        }));
        rows.add(new ListDialog.Row(getString(R.string.shortcuts_title), null, null, this::showShortcuts));
        // Why a preview is missing: no key in this build, key refused, no network...
        Runnable retry = () -> {
            YouTubeFeed.forceNext();
            TmdbFeed.forceNext();
            refreshFeeds();
            Toast.makeText(this, R.string.previews_refreshing, Toast.LENGTH_SHORT).show();
        };
        rows.add(new ListDialog.Row(getString(R.string.previews_youtube), YouTubeFeed.status, null, retry));
        rows.add(new ListDialog.Row(getString(R.string.previews_netflix), TmdbFeed.status, null, retry));
        rows.add(new ListDialog.Row(getString(R.string.setup_menu), null, null, this::showSetup));
        showList("ALVéON", rows);
    }

    // ---- first-run setup ---------------------------------------------------------------------------

    private boolean isSetupDone() {
        return getSharedPreferences("alveon", MODE_PRIVATE).getBoolean("setup_done", false);
    }

    private void markSetupDone() {
        getSharedPreferences("alveon", MODE_PRIVATE).edit().putBoolean("setup_done", true).apply();
    }

    private boolean batteryOk() {
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        return pm == null || pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean isDefaultHome() {
        try {
            Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
            ResolveInfo ri = getPackageManager().resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    /** The setup screen: shown once on first launch, and again from the ALVéON menu. */
    void showSetup() {
        markSetupDone();
        List<ListDialog.Row> rows = new ArrayList<>();
        rows.add(new ListDialog.Row(getString(R.string.setup_start), null, null, () -> {
            setupChain = true;
            setupBattery();
        }));
        rows.add(new ListDialog.Row(getString(R.string.setup_battery),
                getString(batteryOk() ? R.string.setup_on : R.string.setup_off), null, () -> {
                    setupChain = false;
                    if (!requestBattery()) Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                }));
        rows.add(new ListDialog.Row(getString(R.string.setup_home),
                getString(isDefaultHome() ? R.string.setup_on : R.string.setup_off), null, () -> {
                    setupChain = false;
                    if (!requestHome()) Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                }));
        rows.add(new ListDialog.Row(getString(R.string.setup_skip), null, null, () -> { }));
        showList(getString(R.string.setup_title), rows);
    }

    private void setupBattery() {
        if (batteryOk() || !requestBattery()) setupHome();
    }

    private void setupHome() {
        if (isDefaultHome() || !requestHome()) finishSetup();
    }

    private void finishSetup() {
        setupChain = false;
        Toast.makeText(this, R.string.setup_done, Toast.LENGTH_LONG).show();
    }

    private boolean requestBattery() {
        try {
            startActivityForResult(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:" + getPackageName())), REQ_BATTERY);
            return true;
        } catch (Exception e) {
            try {
                startActivityForResult(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), REQ_BATTERY);
                return true;
            } catch (Exception e2) {
                return false;
            }
        }
    }

    private boolean requestHome() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = (RoleManager) getSystemService(Context.ROLE_SERVICE);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_HOME)) {
                    if (rm.isRoleHeld(RoleManager.ROLE_HOME)) return false;
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQ_HOME);
                    return true;
                }
            }
            startActivityForResult(new Intent(Settings.ACTION_HOME_SETTINGS), REQ_HOME);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (!setupChain) return;
        if (requestCode == REQ_BATTERY) setupHome();
        else if (requestCode == REQ_HOME) finishSetup();
    }

    private String hdmiAppName() {
        String pkg = Inputs.chosenPackage(this);
        if (pkg == null) return getString(R.string.lang_auto);
        try {
            PackageManager pm = getPackageManager();
            return String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)));
        } catch (Exception e) {
            return pkg;
        }
    }

    /** Pick an installed app (for example the projector's own Source / Input app) for the HDMI button to open. */
    private void showHdmiAppPicker() {
        List<ListDialog.Row> rows = new ArrayList<>();
        rows.add(new ListDialog.Row(getString(R.string.lang_auto), null, null, () -> {
            Inputs.setChosenPackage(this, null);
            Toast.makeText(this, R.string.hdmi_auto, Toast.LENGTH_SHORT).show();
        }));
        for (AppAdapter.Entry e : adapter.allApps()) {
            final String pkg = e.pkg;
            rows.add(new ListDialog.Row(e.label, null, adapter.iconCopy(e), () -> {
                Inputs.setChosenPackage(this, pkg);
                Toast.makeText(this, getString(R.string.hdmi_saved, e.label), Toast.LENGTH_SHORT).show();
            }));
        }
        showList(getString(R.string.hdmi_app), rows);
    }

    private void showEditDockPicker() {
        List<ListDialog.Row> rows = new ArrayList<>();
        for (int i = 0; i < Math.min(COLUMNS, adapter.getItemCount()); i++) {
            final int slot = i;
            Drawable ic = adapter.iconAt(i);
            rows.add(new ListDialog.Row((i + 1) + "  ·  " + adapter.labelAt(i), null, ic, () -> showDockMenu(slot)));
        }
        showList(getString(R.string.edit_dock), rows);
    }

    /** Lists every input the projector reports. With {@code choose}, selecting one makes it the HDMI button's target. */
    private void showInputList(final boolean choose) {
        List<ListDialog.Row> rows = new ArrayList<>();
        if (choose) {
            rows.add(new ListDialog.Row(getString(R.string.lang_auto), null, null, () -> {
                Inputs.setChosen(this, null);
                Toast.makeText(this, R.string.hdmi_auto, Toast.LENGTH_SHORT).show();
            }));
        }
        for (android.media.tv.TvInputInfo info : Inputs.allInputs(this)) {
            final String id = info.getId();
            String sub = Inputs.typeName(info.getType()) + " · " + Inputs.stateName(this, info)
                    + (info.isPassthroughInput() ? "" : " · app");
            rows.add(new ListDialog.Row(Inputs.labelOf(this, info), sub, null, () -> {
                if (choose) {
                    Inputs.setChosen(this, id);
                    Toast.makeText(this, getString(R.string.hdmi_saved, Inputs.labelOf(this, info)),
                            Toast.LENGTH_SHORT).show();
                } else if (!Inputs.openInput(this, id)) {
                    Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                }
            }));
        }
        if (rows.isEmpty() || (choose && rows.size() == 1)) {
            Toast.makeText(this, R.string.no_inputs, Toast.LENGTH_SHORT).show();
            if (rows.isEmpty()) return;
        }
        showList(getString(choose ? R.string.choose_hdmi : R.string.all_inputs), rows);
    }

    /** Projector shortcuts: phone remote address, quick system pages, language, vendor projector apps. */
    private void showShortcuts() {
        List<ListDialog.Row> rows = new ArrayList<>();
        String addr = RemoteServer.address(this);
        rows.add(new ListDialog.Row(getString(R.string.remote_title),
                addr == null ? getString(R.string.remote_none)
                        : getString(R.string.remote_open, addr, RemoteServer.pin(this)),
                null, () -> {
                    RemoteServer.newPin(this);
                    Toast.makeText(this, getString(R.string.remote_new_pin) + ": " + RemoteServer.pin(this),
                            Toast.LENGTH_LONG).show();
                }));
        rows.add(new ListDialog.Row(getString(R.string.sc_language), languageName(), null, () -> {
            LocaleUtil.cycle(this);
            recreate();
        }));
        rows.add(shortcutRow(R.string.sc_display, Settings.ACTION_DISPLAY_SETTINGS));
        rows.add(shortcutRow(R.string.sc_sound, Settings.ACTION_SOUND_SETTINGS));
        rows.add(shortcutRow(R.string.sc_wifi, Settings.ACTION_WIFI_SETTINGS));
        rows.add(shortcutRow(R.string.sc_bluetooth, Settings.ACTION_BLUETOOTH_SETTINGS));
        rows.add(shortcutRow(R.string.sc_storage, Settings.ACTION_INTERNAL_STORAGE_SETTINGS));
        rows.add(shortcutRow(R.string.sc_date, Settings.ACTION_DATE_SETTINGS));
        // Projectors ship a vendor app for keystone / focus / picture. Its name varies, so look for it by label.
        PackageManager pm = getPackageManager();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                String label = String.valueOf(ri.loadLabel(pm));
                if (pkg.equals(getPackageName()) || !seen.add(pkg)) continue;
                if (!label.toLowerCase(java.util.Locale.ROOT).matches(".*(keystone|projector|projection|trapez|beamer).*")) continue;
                final Intent launch = new Intent(Intent.ACTION_MAIN).addCategory(cat)
                        .setClassName(pkg, ri.activityInfo.name);
                rows.add(new ListDialog.Row(getString(R.string.sc_projector, label), null, ri.loadIcon(pm),
                        () -> open(launch)));
            }
        }
        showList( getString(R.string.shortcuts_title), rows);
    }

    private ListDialog.Row shortcutRow(int titleRes, String action) {
        return new ListDialog.Row(getString(titleRes), null, null, () -> {
            // Not every projector has every settings page: fall back to the main Settings.
            if (!SystemUi.start(this, new Intent(action)) && !SystemUi.openSettings(this)) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private String languageName() {
        String l = LocaleUtil.get(this);
        return getString("en".equals(l) ? R.string.lang_en : "fr".equals(l) ? R.string.lang_fr : R.string.lang_auto);
    }

    /** Dropdown menu under the Inputs pill: HDMI ports (with connection state), AV and Live TV. */
    void showInputs() {
        View anchor = findViewById(R.id.btnInputs);
        View panel = getLayoutInflater().inflate(R.layout.popup_inputs, root, false);
        LinearLayout rows = panel.findViewById(R.id.rows);

        // Compact: as wide as the Inputs pill (a touch wider so "HDMI 1" fits), hanging right below it.
        int width = Math.max(anchor.getWidth(), (int) (200 * density));
        final PopupWindow popup = new PopupWindow(panel, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));   // needed for Back to dismiss
        popup.setOutsideTouchable(true);
        popup.setAnimationStyle(0);
        popup.setElevation(0f);

        TvInputManager tim = (TvInputManager) getSystemService(TV_INPUT_SERVICE);
        boolean sawNonHdmi = false;
        String tunerId = null;
        if (tim != null) {
            List<TvInputInfo> inputs = new ArrayList<>(tim.getTvInputList());
            // HDMI ports first in port order, then AV and the rest.
            Collections.sort(inputs, (a, b) -> {
                boolean ha = a.getType() == TvInputInfo.TYPE_HDMI, hb = b.getType() == TvInputInfo.TYPE_HDMI;
                if (ha != hb) return ha ? -1 : 1;
                return String.valueOf(a.loadLabel(this)).compareToIgnoreCase(String.valueOf(b.loadLabel(this)));
            });
            // Some TVs (Sony) report every HDMI port as connected whether or not anything is plugged in,
            // so drop the HDMI status then. A TV with every port really in use loses it too.
            int hdmiPorts = 0, hdmiConnected = 0;
            for (TvInputInfo info : inputs) {
                if (!info.isPassthroughInput() || info.getType() != TvInputInfo.TYPE_HDMI) continue;
                hdmiPorts++;
                if (tim.getInputState(info.getId()) == TvInputManager.INPUT_STATE_CONNECTED) hdmiConnected++;
            }
            boolean hdmiStateBogus = hdmiPorts > 1 && hdmiConnected == hdmiPorts;
            for (TvInputInfo info : inputs) {
                if (info.getType() == TvInputInfo.TYPE_TUNER
                        && (info.getServiceInfo().applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                        && (tunerId == null || info.getId().compareTo(tunerId) < 0)) {
                    tunerId = info.getId();
                }
                if (!info.isPassthroughInput()) continue;
                CharSequence l = info.loadLabel(this);
                String label = l == null ? info.getId() : l.toString();
                boolean hdmi = info.getType() == TvInputInfo.TYPE_HDMI;
                if (hdmi && !label.toUpperCase().contains("HDMI")) label = "HDMI " + label;
                final String id = info.getId();
                int state = hdmi && hdmiStateBogus ? -1 : tim.getInputState(id);
                if (!hdmi && rows.getChildCount() > 0 && !sawNonHdmi) addSeparator(rows);
                if (!hdmi) sawNonHdmi = true;
                addInputRow(rows, popup, hdmi ? R.drawable.ic_input : R.drawable.ic_av, label, state, () -> {
                    if (!Inputs.openInput(this, id)) Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
                });
            }
        }
        Intent liveTv = liveTvPkg.isEmpty() ? null : getPackageManager().getLeanbackLaunchIntentForPackage(liveTvPkg);
        if (liveTv != null && tunerId != null) {
            liveTv = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(TvContract.buildChannelUriForPassthroughInput(tunerId), "vnd.android.cursor.item/channel")
                    .setPackage(liveTvPkg);
        }
        if (liveTv != null) {
            if (rows.getChildCount() > 0) addSeparator(rows);
            final Intent liveTvIntent = liveTv;
            addInputRow(rows, popup, R.drawable.ic_livetv, getString(R.string.live_tv), -1, () -> open(liveTvIntent));
        }
        if (rows.getChildCount() == 0) {
            Toast.makeText(this, R.string.no_inputs, Toast.LENGTH_SHORT).show();
            return;
        }

        // Fit the widest row: TVs that report a status on every port (Sony) would otherwise squeeze the names out.
        panel.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED);
        popup.setWidth(Math.max(width, panel.getMeasuredWidth()));

        // Drop in: fade and unfold from the top edge.
        panel.setAlpha(0f);
        panel.setPivotY(0f);
        panel.setScaleY(0.92f);
        panel.setTranslationY(-8 * density);
        popup.showAsDropDown(anchor, 0, (int) (10 * density), Gravity.START);
        panel.animate().alpha(1f).scaleY(1f).translationY(0f).setDuration(220)
                .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
        rows.getChildAt(0).requestFocus();
    }

    private void addSeparator(LinearLayout rows) {
        View line = new View(this);
        line.setBackgroundColor(0x1FFFFFFF);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) density);
        int m = (int) (6 * density), h = (int) (12 * density);
        lp.setMargins(h, m, h, m);
        rows.addView(line, lp);
    }

    private void addInputRow(LinearLayout rows, PopupWindow popup, int iconRes, String title, int state, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.item_input, rows, false);
        ((ImageView) row.findViewById(R.id.icon)).setImageResource(iconRes);
        ((TextView) row.findViewById(R.id.title)).setText(title);
        TextView status = row.findViewById(R.id.status);
        View dot = row.findViewById(R.id.dot);
        // This TV reports "standby" for every port whether or not something is plugged in, so only
        // definite states are shown.
        if (state == TvInputManager.INPUT_STATE_CONNECTED) {
            status.setText(R.string.connected);
            dot.setVisibility(View.VISIBLE);
        } else if (state == TvInputManager.INPUT_STATE_DISCONNECTED) {
            status.setText(R.string.not_connected);
            dot.setVisibility(View.GONE);
        } else {
            status.setVisibility(View.GONE);
            dot.setVisibility(View.GONE);
        }
        row.setOnClickListener(v -> {
            popup.dismiss();
            action.run();
        });
        row.setOnKeyListener((v, keyCode, event) -> {
            if (!ListDialog.isConfirm(keyCode)) return false;
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) v.performClick();
            return true;
        });
        rows.addView(row);
    }
}
