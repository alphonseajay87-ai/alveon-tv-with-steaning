package com.gathin.tvhome;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.KeyEvent;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Phone remote: a tiny web server on the local network. Open http://projector-ip:8080 on a phone that is on the same
 * Wi-Fi, enter the PIN shown in Shortcuts, then use the pad, app buttons, volume and the typing box.
 * Only private-network clients are served and every command needs the PIN.
 */
final class RemoteServer {
    private static final int[] PORTS = {8080, 8081, 8082, 8090};
    private static final String PREFS = "alveon";
    private static final String PREF_PIN = "remote_pin";

    private static RemoteServer instance;

    private final Context app;
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, long[]> fails = new HashMap<>();   // ip -> {count, lockedUntilMs}
    private volatile int port = -1;

    private RemoteServer(Context app) {
        this.app = app;
    }

    static synchronized void ensureStarted(Context c) {
        if (instance != null) return;
        RemoteServer s = new RemoteServer(c.getApplicationContext());
        s.start();
        instance = s;
    }

    /** "192.168.1.45:8080", or null when there is no network or the server could not start. */
    static String address(Context c) {
        ensureStarted(c);
        String ip = localIp();
        return (ip == null || instance.port < 0) ? null : ip + ":" + instance.port;
    }

    /** Short status for the hidden menu: where the server listens, or why it does not. */
    static String status(Context c) {
        ensureStarted(c);
        if (instance.port < 0) return "not started (ports busy)";
        String ip = localIp();
        return ip == null ? "running on port " + instance.port + " (no network address)"
                : "running at " + ip + ":" + instance.port;
    }

    static String pin(Context c) {
        SharedPreferences p = c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String pin = p.getString(PREF_PIN, null);
        if (pin == null) pin = newPin(c);
        return pin;
    }

    static String newPin(Context c) {
        String pin = String.format(Locale.ROOT, "%04d", new SecureRandom().nextInt(10000));
        c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(PREF_PIN, pin).apply();
        return pin;
    }

    private static String localIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return a.getHostAddress();
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    // ---- server ----------------------------------------------------------------------------------

    private void start() {
        final ServerSocket ss = bind();
        if (ss == null) return;
        Thread t = new Thread(() -> {
            while (!ss.isClosed()) {
                try {
                    final Socket s = ss.accept();
                    pool.execute(() -> handle(s));
                } catch (IOException e) {
                    break;
                } catch (RuntimeException ignored) {
                }
            }
        }, "alveon-remote");
        t.setDaemon(true);
        t.start();
    }

    private ServerSocket bind() {
        for (int p : PORTS) {
            try {
                ServerSocket ss = new ServerSocket();
                ss.setReuseAddress(true);
                ss.bind(new InetSocketAddress(p));
                port = p;
                return ss;
            } catch (IOException ignored) {
            }
        }
        return null;
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(3000);
            InputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String req = readLine(in);
            if (req == null) return;
            String[] parts = req.split(" ");
            if (parts.length < 2) return;
            String method = parts[0], path = parts[1];
            int q = path.indexOf('?');
            String query = q >= 0 ? path.substring(q + 1) : "";
            if (q >= 0) path = path.substring(0, q);
            int len = 0;
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                    try {
                        len = Integer.parseInt(line.substring(15).trim());
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            byte[] body = new byte[Math.max(0, Math.min(len, 4096))];
            int got = 0;
            while (got < body.length) {
                int n = in.read(body, got, body.length - got);
                if (n < 0) break;
                got += n;
            }

            InetAddress remote = s.getInetAddress();
            if (!(remote.isSiteLocalAddress() || remote.isLoopbackAddress() || remote.isLinkLocalAddress())) {
                send(out, 403, "text/plain", "Local network only".getBytes(StandardCharsets.UTF_8));
                return;
            }
            if ("GET".equals(method) && (path.equals("/") || path.equals("/index.html"))) {
                send(out, 200, "text/html; charset=utf-8", page());
                return;
            }
            if ("GET".equals(method) && path.equals("/icon")) {
                // App logo for the phone page: needs the PIN too (it is in the query because <img> cannot POST).
                Map<String, String> qs = parseForm(query);
                String ipa = remote.getHostAddress();
                if (locked(ipa) || !pinOk(qs.get("pin"))) {
                    if (!locked(ipa)) recordFail(ipa);
                    send(out, 401, "text/plain", "PIN".getBytes(StandardCharsets.UTF_8));
                    return;
                }
                byte[] png = iconPng(qs.get("p"));
                if (png == null) send(out, 404, "text/plain", "No icon".getBytes(StandardCharsets.UTF_8));
                else send(out, 200, "image/png", png, "private, max-age=3600");
                return;
            }
            if (!"POST".equals(method) || !path.startsWith("/api/")) {
                send(out, 404, "text/plain", "Not found".getBytes(StandardCharsets.UTF_8));
                return;
            }
            Map<String, String> form = parseForm(new String(body, 0, got, StandardCharsets.UTF_8));
            String ip = remote.getHostAddress();
            if (locked(ip)) {
                send(out, 429, "application/json", json(false, "Too many wrong PINs. Wait a minute."));
                return;
            }
            if (!pinOk(form.get("pin"))) {
                recordFail(ip);
                send(out, 401, "application/json", json(false, "pin"));
                return;
            }
            clearFails(ip);
            send(out, 200, "application/json", route(path, form));
        } catch (Exception ignored) {
        } finally {
            try {
                s.close();
            } catch (IOException ignored) {
            }
        }
    }

    private byte[] route(String path, Map<String, String> f) {
        try {
            switch (path) {
                case "/api/apps":
                    return appsJson();
                case "/api/key":
                    return resultJson(key(f.get("c")));
                case "/api/launch":
                    return resultJson(launch(f.get("id")));
                case "/api/search":
                    return resultJson(search(f.get("kind"), f.get("q")));
                case "/api/vol":
                    return resultJson(volume(f.get("d")));
                default:
                    return json(false, "Unknown command");
            }
        } catch (Exception e) {
            return json(false, "Failed");
        }
    }

    // ---- commands --------------------------------------------------------------------------------

    private static final Map<String, Integer> KEYS = new HashMap<>();

    static {
        KEYS.put("up", KeyEvent.KEYCODE_DPAD_UP);
        KEYS.put("down", KeyEvent.KEYCODE_DPAD_DOWN);
        KEYS.put("left", KeyEvent.KEYCODE_DPAD_LEFT);
        KEYS.put("right", KeyEvent.KEYCODE_DPAD_RIGHT);
        KEYS.put("ok", KeyEvent.KEYCODE_DPAD_CENTER);
        KEYS.put("back", KeyEvent.KEYCODE_BACK);
        KEYS.put("menu", KeyEvent.KEYCODE_MENU);
    }

    /** Returns null on success, otherwise a message for the phone. Keys only reach ALVéON itself. */
    private String key(String c) {
        if (c == null) return "No key";
        if (c.equals("home")) return startHome();
        Integer code = KEYS.get(c);
        if (code == null) return "Unknown key";
        if (!MainActivity.resumed) return "Press Home first: the pad only controls ALVéON.";
        try {
            new Instrumentation().sendKeyDownUpSync(code);
            return null;
        } catch (Exception e) {
            return "Could not send the key.";
        }
    }

    private String startHome() {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                    .setClassName(app.getPackageName(), "com.gathin.tvhome.MainActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            app.startActivity(i);
            return null;
        } catch (Exception e) {
            return "Could not open the home screen.";
        }
    }

    private String launch(String id) {
        if (id == null || id.isEmpty()) return "Nothing to open";
        try {
            if (id.equals("@home")) return startHome();
            if (id.equals("@settings")) {
                return SystemUi.openSettings(app) ? null : "Settings could not be opened.";
            }
            if (id.startsWith("@hdmi:")) {
                return Inputs.openInput(app, id.substring(6)) ? null : "Could not open that HDMI input.";
            }
            if (id.equals("@hdmi")) {
                if (Inputs.openHdmi(app)) return null;
                final MainActivity a = MainActivity.current;
                if (a == null) return "HDMI not found. Open ALVéON and use the HDMI button.";
                main.post(a::showInputs);
                return null;
            }
            if (id.startsWith("pkg:")) {
                String pkg = id.substring(4);
                PackageManager pm = app.getPackageManager();
                Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
                if (i == null) i = pm.getLaunchIntentForPackage(pkg);
                if (i == null) return "App not found";
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                app.startActivity(i);
                return null;
            }
        } catch (Exception e) {
            return "Could not open it.";
        }
        return "Unknown app";
    }

    private String search(String kind, String q) {
        if (q == null || q.trim().isEmpty()) return "Type something first";
        q = q.trim();
        try {
            if ("yt".equals(kind)) {
                Uri u = Uri.parse("https://www.youtube.com/results?search_query=" + URLEncoder.encode(q, "UTF-8"));
                for (String pkg : new String[]{"com.google.android.youtube.tv", "com.google.android.youtube"}) {
                    Intent i = new Intent(Intent.ACTION_VIEW, u).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (i.resolveActivity(app.getPackageManager()) != null) {
                        app.startActivity(i);
                        return null;
                    }
                }
                return viewUrl(u);
            }
            String lower = q.toLowerCase(Locale.ROOT);
            boolean url = lower.startsWith("http://") || lower.startsWith("https://")
                    || lower.matches("^[^\\s/]+\\.[a-z]{2,}(/\\S*)?$");
            Uri u = url ? Uri.parse(lower.startsWith("http") ? q : "https://" + q)
                    : Uri.parse("https://www.google.com/search?q=" + URLEncoder.encode(q, "UTF-8"));
            return viewUrl(u);
        } catch (Exception e) {
            return "Could not open it.";
        }
    }

    private String viewUrl(Uri u) {
        Intent chrome = new Intent(Intent.ACTION_VIEW, u).setPackage("com.android.chrome")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Intent any = new Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (chrome.resolveActivity(app.getPackageManager()) != null) app.startActivity(chrome);
            else app.startActivity(any);
            return null;
        } catch (Exception e) {
            return "No browser found";
        }
    }

    private String volume(String d) {
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        if (am == null || d == null) return "Volume unavailable";
        int dir = "up".equals(d) ? AudioManager.ADJUST_RAISE
                : "down".equals(d) ? AudioManager.ADJUST_LOWER : AudioManager.ADJUST_TOGGLE_MUTE;
        try {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
            return null;
        } catch (Exception e) {
            return "Volume unavailable";
        }
    }

    // ---- app list for the phone page ---------------------------------------------------------------

    private byte[] appsJson() {
        PackageManager pm = app.getPackageManager();
        Map<String, String> names = new HashMap<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            for (ResolveInfo ri : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(app.getPackageName()) || names.containsKey(pkg)) continue;
                names.put(pkg, String.valueOf(ri.loadLabel(pm)));
            }
        }
        // Dock buttons follow the user's own dock order.
        SharedPreferences p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String saved = p.getString("dock", null);
        List<String> tokens = (saved == null || saved.trim().isEmpty())
                ? new ArrayList<>(Arrays.asList(app.getResources().getStringArray(R.array.dock_apps)))
                : new ArrayList<>(Arrays.asList(saved.split("\n")));
        StringBuilder dock = new StringBuilder();
        List<String> usedPkgs = new ArrayList<>();
        int count = 0;
        for (String t : tokens) {
            if (count >= 6) break;
            String id = null, name = null;
            if (t.equals(AppAdapter.TOKEN_INPUTS)) {
                // One button per HDMI port the projector reports (one port: just "HDMI").
                List<String[]> ports = Inputs.hdmiPorts(app);
                if (ports.size() > 1) {
                    for (String[] port : ports) {
                        if (count >= 6) break;
                        if (count > 0) dock.append(',');
                        dock.append("{\"id\":").append(q("@hdmi:" + port[0])).append(",\"name\":")
                                .append(q(port[1])).append('}');
                        count++;
                    }
                    continue;
                }
                id = ports.size() == 1 ? "@hdmi:" + ports.get(0)[0] : "@hdmi";
                name = "HDMI";
            } else if (t.equals(AppAdapter.TOKEN_SETTINGS)) {
                id = "@settings";
                name = "Settings";
            } else if (t.startsWith("@")) {
                continue;
            } else {
                String pkg = null;
                if (t.startsWith("label:")) {
                    String want = t.substring(6).trim();
                    for (Map.Entry<String, String> e : names.entrySet()) {
                        if (e.getValue().trim().equalsIgnoreCase(want)) {
                            pkg = e.getKey();
                            break;
                        }
                    }
                } else if (names.containsKey(t)) {
                    pkg = t;
                }
                if (pkg == null || usedPkgs.contains(pkg)) continue;
                usedPkgs.add(pkg);
                id = "pkg:" + pkg;
                name = names.get(pkg);
            }
            if (count > 0) dock.append(',');
            dock.append("{\"id\":").append(q(id)).append(",\"name\":").append(q(name)).append('}');
            count++;
        }
        List<Map.Entry<String, String>> all = new ArrayList<>(names.entrySet());
        Collections.sort(all, (a, b) -> a.getValue().compareToIgnoreCase(b.getValue()));
        StringBuilder apps = new StringBuilder();
        for (int i = 0; i < all.size(); i++) {
            if (i > 0) apps.append(',');
            apps.append("{\"id\":").append(q("pkg:" + all.get(i).getKey()))
                    .append(",\"name\":").append(q(all.get(i).getValue())).append('}');
        }
        String out = "{\"ok\":true,\"dock\":[" + dock + "],\"apps\":[" + apps + "]}";
        return out.getBytes(StandardCharsets.UTF_8);
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private final Map<String, byte[]> iconCache = new HashMap<>();

    /** The launcher icon of an installed, launchable app as a 128 px PNG, or null (unknown or not launchable). */
    private byte[] iconPng(String pkg) {
        if (pkg == null || pkg.isEmpty() || pkg.length() > 200) return null;
        synchronized (iconCache) {
            byte[] hit = iconCache.get(pkg);
            if (hit != null) return hit;
        }
        try {
            PackageManager pm = app.getPackageManager();
            Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
            if (i == null) i = pm.getLaunchIntentForPackage(pkg);
            if (i == null) return null;          // only apps that can be launched
            Drawable d = null;
            try {
                d = pm.getActivityIcon(i);
            } catch (Exception ignored) {
            }
            if (d == null) d = pm.getApplicationIcon(pkg);
            int size = 128;
            Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, size, size);
            d.draw(new Canvas(b));
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, bos);
            b.recycle();
            byte[] png = bos.toByteArray();
            synchronized (iconCache) {
                if (iconCache.size() > 250) iconCache.clear();
                iconCache.put(pkg, png);
            }
            return png;
        } catch (Exception e) {
            return null;
        }
    }

    private byte[] page() throws IOException {
        InputStream in = app.getResources().openRawResource(R.raw.remote);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }

    private static byte[] resultJson(String error) {
        return error == null ? json(true, "") : json(false, error);
    }

    private static byte[] json(boolean ok, String msg) {
        return ("{\"ok\":" + ok + ",\"msg\":" + q(msg) + "}").getBytes(StandardCharsets.UTF_8);
    }

    private static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    private boolean pinOk(String given) {
        if (given == null) return false;
        return MessageDigest.isEqual(given.getBytes(StandardCharsets.UTF_8), pin(app).getBytes(StandardCharsets.UTF_8));
    }

    private synchronized boolean locked(String ip) {
        long[] f = fails.get(ip);
        return f != null && f[1] > System.currentTimeMillis();
    }

    private synchronized void recordFail(String ip) {
        long[] f = fails.get(ip);
        if (f == null) {
            f = new long[2];
            fails.put(ip, f);
        }
        f[0]++;
        if (f[0] >= 5) {
            f[0] = 0;
            f[1] = System.currentTimeMillis() + 60_000L;
        }
    }

    private synchronized void clearFails(String ip) {
        fails.remove(ip);
    }

    private static Map<String, String> parseForm(String body) {
        Map<String, String> m = new HashMap<>();
        for (String pair : body.split("&")) {
            int i = pair.indexOf('=');
            if (i <= 0) continue;
            try {
                m.put(URLDecoder.decode(pair.substring(0, i), "UTF-8"), URLDecoder.decode(pair.substring(i + 1), "UTF-8"));
            } catch (Exception ignored) {
            }
        }
        return m;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.append((char) c);
            if (b.length() > 4096) break;
        }
        if (c == -1 && b.length() == 0) return null;
        return b.toString();
    }

    private static void send(OutputStream out, int code, String type, byte[] body) throws IOException {
        send(out, code, type, body, "no-store");
    }

    private static void send(OutputStream out, int code, String type, byte[] body, String cache) throws IOException {
        String status = code == 200 ? "OK" : code == 401 ? "Unauthorized" : code == 403 ? "Forbidden"
                : code == 404 ? "Not Found" : code == 429 ? "Too Many Requests" : "Error";
        String head = "HTTP/1.1 " + code + " " + status + "\r\nContent-Type: " + type
                + "\r\nContent-Length: " + body.length
                + "\r\nCache-Control: " + cache + "\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }
}
