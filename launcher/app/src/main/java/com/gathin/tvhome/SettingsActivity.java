package com.gathin.tvhome;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

/**
 * Clean Apple-style settings front-end for ALVéON.
 * Deep-links into the system pages the projector actually has, so the user rarely needs
 * the stock Settings app. Focus-friendly for D-pad / remote.
 */
public class SettingsActivity extends Activity {

    private LinearLayout content;
    private Typeface font;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);

        try {
            if (Build.VERSION.SDK_INT >= 26) {
                font = getResources().getFont(R.font.outfit);
            } else {
                font = Typeface.create("sans-serif", Typeface.NORMAL);
            }
        } catch (Exception e) {
            font = Typeface.create("sans-serif", Typeface.NORMAL);
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0A0A0C);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setPadding(dp(48), dp(36), dp(48), dp(48));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll);
        setContentView(root);

        buildUi();
    }

    private void buildUi() {
        content.removeAllViews();

        TextView title = label("Settings", 34, 0xFFF5F5F7, true);
        title.setPadding(0, 0, 0, dp(8));
        content.addView(title);

        TextView sub = label("ALVéON  ·  clean control", 14, 0xFF8E8E93, false);
        sub.setPadding(0, 0, 0, dp(28));
        content.addView(sub);

        section("Projection & Display");
        card("Display settings", "Brightness, picture mode, contrast…", () ->
                openOrFallback(Settings.ACTION_DISPLAY_SETTINGS, "com.android.tv.settings"));
        card("Projection settings", "Installation, trapezoid, scaling", this::openProjection);
        card("Picture & sound", "Sound output, equalizer if available", () ->
                openOrFallback(Settings.ACTION_SOUND_SETTINGS, null));

        section("Network");
        card("Wi-Fi", currentWifi(), () ->
                openOrFallback(Settings.ACTION_WIFI_SETTINGS, null));
        card("Network & internet", "Hotspot, Ethernet, advanced", () ->
                openOrFallback(Settings.ACTION_WIRELESS_SETTINGS, null));

        section("Bluetooth");
        card("Bluetooth", "Pair headphones, speakers, remotes", () ->
                openOrFallback(Settings.ACTION_BLUETOOTH_SETTINGS, null));

        section("Apps");
        card("Application management", "Force stop, permissions, storage", () ->
                openOrFallback(Settings.ACTION_APPLICATION_SETTINGS, null));
        card("App permissions", "Microphone, location, storage…", () ->
                openOrFallback(Settings.ACTION_PRIVACY_SETTINGS, null));

        section("Language & input");
        card("Language", "System language", () ->
                openOrFallback(Settings.ACTION_LOCALE_SETTINGS, null));
        card("Keyboard & input", "Input methods", () ->
                openOrFallback(Settings.ACTION_INPUT_METHOD_SETTINGS, null));

        section("Date & time");
        card("Date & time", "Automatic time, time zone, 24-hour", () ->
                openOrFallback(Settings.ACTION_DATE_SETTINGS, null));

        section("Device");
        card("Storage", storageSummary(), () ->
                openOrFallback(Settings.ACTION_INTERNAL_STORAGE_SETTINGS, null));
        card("About this projector", aboutSummary(), this::showAboutDetail);
        card("System settings (full)", "Open the original system Settings", () ->
                SystemUi.openSettings(this));

        section("ALVéON");
        card("Phone remote", remoteStatus(), this::showRemoteInfo);
        card("HDMI viewer", "Open the clean HDMI pass-through", () -> {
            if (!Inputs.openHdmi(this)) {
                Toast.makeText(this, R.string.no_inputs, Toast.LENGTH_SHORT).show();
            }
        });
        card("Home screen setup", "Set ALVéON as home / permissions", () -> {
            try {
                startActivity(new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
            } catch (Exception e) {
                Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void section(String name) {
        TextView t = label(name.toUpperCase(Locale.US), 12, 0xFF8E8E93, true);
        t.setPadding(dp(4), dp(22), 0, dp(10));
        t.setLetterSpacing(0.08f);
        content.addView(t);
    }

    private void card(String title, String subtitle, Runnable action) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(22), dp(16), dp(22), dp(16));
        row.setFocusable(true);
        row.setClickable(true);
        row.setBackground(cardBg(false));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        row.setLayoutParams(lp);

        TextView t = label(title, 17, 0xFFF5F5F7, true);
        row.addView(t);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = label(subtitle, 13, 0xFF8E8E93, false);
            s.setPadding(0, dp(3), 0, 0);
            row.addView(s);
        }

        row.setOnFocusChangeListener((v, has) -> v.setBackground(cardBg(has)));
        row.setOnClickListener(v -> {
            if (action != null) action.run();
        });
        row.setOnKeyListener((v, keyCode, event) -> {
            if (event.getAction() == KeyEvent.ACTION_DOWN
                    && (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER)) {
                v.performClick();
                return true;
            }
            return false;
        });
        content.addView(row);
    }

    private GradientDrawable cardBg(boolean focused) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(16));
        if (focused) {
            d.setColor(0xFF2C2C2E);
            d.setStroke(dp(2), 0xFF0A84FF);
        } else {
            d.setColor(0xFF1C1C1E);
            d.setStroke(1, 0x22FFFFFF);
        }
        return d;
    }

    private TextView label(String text, float sp, int color, boolean medium) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(sp);
        tv.setTypeface(font, medium ? Typeface.BOLD : Typeface.NORMAL);
        return tv;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void openOrFallback(String action, String pkgHint) {
        Intent i = new Intent(action);
        if (SystemUi.start(this, i)) return;
        if (pkgHint != null && SystemUi.openPackage(this, pkgHint)) return;
        if (!SystemUi.openSettings(this)) {
            Toast.makeText(this, R.string.not_available, Toast.LENGTH_SHORT).show();
        }
    }

    private void openProjection() {
        String[][] tries = {
                {"com.android.settings", "com.android.settings.Settings$DisplaySettingsActivity"},
                {"com.android.tv.settings", "com.android.tv.settings.device.display.DisplayActivity"},
                {"com.android.settings", "com.android.settings.DisplaySettings"},
                {"com.droidlogic.app.systemtool", null},
                {"com.android.projector", null},
        };
        PackageManager pm = getPackageManager();
        for (String[] t : tries) {
            try {
                Intent i;
                if (t[1] != null) {
                    i = new Intent().setComponent(new ComponentName(t[0], t[1]));
                } else {
                    i = pm.getLaunchIntentForPackage(t[0]);
                    if (i == null) continue;
                }
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        openOrFallback(Settings.ACTION_DISPLAY_SETTINGS, null);
    }

    private String currentWifi() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            Network n = cm.getActiveNetwork();
            if (n == null) return "Offline";
            NetworkCapabilities caps = cm.getNetworkCapabilities(n);
            if (caps == null) return "Offline";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return "Ethernet";
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    WifiInfo info = wm.getConnectionInfo();
                    if (info != null && info.getSSID() != null) {
                        String ssid = info.getSSID().replace("\"", "");
                        if (!ssid.equals("<unknown ssid>") && !ssid.isEmpty()) return "Connected · " + ssid;
                    }
                }
                return "Connected";
            }
        } catch (Exception ignored) {
        }
        return "Not connected";
    }

    private String storageSummary() {
        try {
            StatFs st = new StatFs(Environment.getDataDirectory().getPath());
            long total = st.getTotalBytes();
            long free = st.getAvailableBytes();
            return String.format(Locale.US, "%.1f GB free of %.1f GB", free / 1e9, total / 1e9);
        } catch (Exception e) {
            return "Storage info";
        }
    }

    private String aboutSummary() {
        return Build.MODEL + "  ·  Android " + Build.VERSION.RELEASE;
    }

    private void showAboutDetail() {
        StringBuilder sb = new StringBuilder();
        sb.append("Model: ").append(Build.MODEL).append("\n");
        sb.append("Manufacturer: ").append(Build.MANUFACTURER).append("\n");
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Build: ").append(Build.DISPLAY).append("\n");
        try {
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            ((ActivityManager) getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(mi);
            sb.append(String.format(Locale.US, "RAM: %.0f MB free / %.0f MB\n",
                    mi.availMem / 1e6, mi.totalMem / 1e6));
        } catch (Exception ignored) {
        }
        sb.append("Resolution: ").append(getResources().getDisplayMetrics().widthPixels)
                .append(" × ").append(getResources().getDisplayMetrics().heightPixels);
        Toast.makeText(this, sb.toString(), Toast.LENGTH_LONG).show();
        openOrFallback(Settings.ACTION_DEVICE_INFO_SETTINGS, null);
    }

    private String remoteStatus() {
        String addr = RemoteServer.address(this);
        if (addr == null) return "Not on a network";
        return addr + "  ·  PIN " + RemoteServer.pin(this);
    }

    private void showRemoteInfo() {
        String addr = RemoteServer.address(this);
        String msg = addr == null
                ? getString(R.string.remote_none)
                : getString(R.string.remote_open, addr, RemoteServer.pin(this));
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
