package com.gathin.tvhome;

import android.content.Context;
import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Popular titles on Netflix in your country, for the Netflix tile's top shelf. The list and artwork come from
 * The Movie Database (TMDB), which is not Netflix and can lag behind it. Needs a free TMDB API key, injected at
 * build time as the string resource "tmdb_api_key". Without it nothing is fetched.
 *
 * This product uses the TMDB API but is not endorsed or certified by TMDB.
 */
final class TmdbFeed {

    private static final long REFRESH_MS = 6L * 60L * 60_000L;
    private static final int PER_KIND = 4;
    /** TMDB's watch-provider id for Netflix. */
    private static final String NETFLIX_PROVIDER = "8";
    private static final String IMAGE_BASE = "https://image.tmdb.org/t/p/w1280";

    /** Only touched on the main thread. */
    private static final List<PreviewItem> ITEMS = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static long lastFetch;
    private static boolean loading;
    static volatile String status = "not started";

    private TmdbFeed() {
    }

    static List<PreviewItem> items() {
        return ITEMS;
    }

    static void forceNext() {
        lastFetch = Long.MIN_VALUE / 2;
    }

    static void refresh(Context ctx, final FeedListener listener) {
        final String key = apiKey(ctx);
        if (key.isEmpty()) {
            status = "no TMDB key in this build";
            return;
        }
        if (loading) return;
        if (!ITEMS.isEmpty() && SystemClock.elapsedRealtime() - lastFetch < REFRESH_MS) return;
        loading = true;
        status = "loading";
        final String region = ctx.getString(R.string.youtube_region).trim();
        final String lang = ctx.getString(R.string.tmdb_language).trim();
        new Thread(() -> {
            List<PreviewItem> tv = fetchKind("tv", key, region, lang);
            List<PreviewItem> movies = fetchKind("movie", key, region, lang);
            final List<PreviewItem> merged = new ArrayList<>();
            for (int i = 0; i < Math.max(tv.size(), movies.size()); i++) {
                if (i < tv.size()) merged.add(tv.get(i));
                if (i < movies.size()) merged.add(movies.get(i));
            }
            MAIN.post(() -> {
                loading = false;
                if (merged.isEmpty()) {
                    if ("loading".equals(status)) status = "no previews received";
                    return;
                }
                status = "OK, " + merged.size() + " previews";
                ITEMS.clear();
                ITEMS.addAll(merged);
                lastFetch = SystemClock.elapsedRealtime();
                if (listener != null) listener.onFeedUpdated();
            });
        }, "tmdb-feed").start();
    }

    private static String apiKey(Context ctx) {
        // The GitHub secret (injected at build time) wins; otherwise the key built into the app.
        for (String name : new String[]{"tmdb_api_key", "tmdb_api_key_builtin"}) {
            int id = ctx.getResources().getIdentifier(name, "string", ctx.getPackageName());
            String k = id == 0 ? "" : ctx.getString(id).trim();
            if (!k.isEmpty()) return k;
        }
        return "";
    }

    private static List<PreviewItem> fetchKind(String kind, String key, String region, String lang) {
        List<PreviewItem> out = new ArrayList<>();
        HttpURLConnection c = null;
        try {
            boolean tv = kind.equals("tv");
            String url = "https://api.themoviedb.org/3/discover/" + kind
                    + "?api_key=" + URLEncoder.encode(key, "UTF-8")
                    + "&with_watch_providers=" + NETFLIX_PROVIDER
                    + "&with_watch_monetization_types=flatrate"
                    + "&sort_by=popularity.desc&page=1"
                    + (region.isEmpty() ? "" : "&watch_region=" + URLEncoder.encode(region, "UTF-8"))
                    + (lang.isEmpty() ? "" : "&language=" + URLEncoder.encode(lang, "UTF-8"));
            c = Net.open(url);
            int code = c.getResponseCode();
            if (code != 200) {
                status = "TMDB refused the key (HTTP " + code + ")";
                return out;
            }
            JSONArray arr = new JSONObject(Net.readAll(c.getInputStream())).getJSONArray("results");
            for (int i = 0; i < arr.length() && out.size() < PER_KIND; i++) {
                JSONObject o = arr.getJSONObject(i);
                String path = o.optString("backdrop_path", "");
                String title = o.optString(tv ? "name" : "title", "");
                if (path.isEmpty() || path.equals("null") || title.isEmpty()) continue;
                String date = o.optString(tv ? "first_air_date" : "release_date", "");
                String year = date.length() >= 4 ? date.substring(0, 4) : "";
                Bitmap bmp = Net.downloadBitmap(IMAGE_BASE + path);
                if (bmp != null) out.add(new PreviewItem(String.valueOf(o.optInt("id")), title, year, bmp));
            }
        } catch (Exception e) {
            // No network, bad key...: keep whatever was there before.
            status = "network problem (" + e.getClass().getSimpleName() + ")";
        } finally {
            if (c != null) c.disconnect();
        }
        return out;
    }
}
