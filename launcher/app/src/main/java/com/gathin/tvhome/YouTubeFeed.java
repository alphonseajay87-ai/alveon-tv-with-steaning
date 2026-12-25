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
 * Trending YouTube videos for the home screen's top shelf, fetched from the official YouTube Data API.
 * Needs a free API key, injected at build time as the string resource "youtube_api_key" (see the GitHub
 * workflow). When that resource is missing or empty nothing is fetched and the home screen works as before.
 * Videos are only shown as thumbnails and titles; the launcher never plays them.
 */
final class YouTubeFeed {

    private static final long REFRESH_MS = 30L * 60_000L;
    private static final int MAX_ITEMS = 8;
    private static final String[] THUMB_SIZES = {"maxres", "standard", "high", "medium"};

    /** Only touched on the main thread. */
    private static final List<PreviewItem> ITEMS = new ArrayList<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static long lastFetch;
    private static boolean loading;
    /** Short human-readable state for the hidden menu: no key, HTTP error, number of previews... */
    static volatile String status = "not started";

    private YouTubeFeed() {
    }

    static List<PreviewItem> items() {
        return ITEMS;
    }

    /** Makes the next refresh() fetch again even if the cached list is still fresh. */
    static void forceNext() {
        lastFetch = Long.MIN_VALUE / 2;
    }

    /** Fetches in the background when there is a key and the cached list is older than 30 minutes. */
    static void refresh(Context ctx, final FeedListener listener) {
        final String key = apiKey(ctx);
        if (key.isEmpty()) {
            status = "no YouTube key in this build";
            return;
        }
        if (loading) return;
        if (!ITEMS.isEmpty() && SystemClock.elapsedRealtime() - lastFetch < REFRESH_MS) return;
        loading = true;
        status = "loading";
        final String region = ctx.getString(R.string.youtube_region).trim();
        new Thread(() -> {
            final List<PreviewItem> fresh = fetch(key, region);
            MAIN.post(() -> {
                loading = false;
                if (fresh.isEmpty()) {
                    if (ITEMS.isEmpty() && "loading".equals(status)) status = "no previews received";
                    return;
                }
                status = "OK, " + fresh.size() + " previews";
                ITEMS.clear();
                ITEMS.addAll(fresh);
                lastFetch = SystemClock.elapsedRealtime();
                if (listener != null) listener.onFeedUpdated();
            });
        }, "yt-feed").start();
    }

    /** The key resource only exists when the build injected one, so look it up by name. */
    private static String apiKey(Context ctx) {
        int id = ctx.getResources().getIdentifier("youtube_api_key", "string", ctx.getPackageName());
        return id == 0 ? "" : ctx.getString(id).trim();
    }

    private static List<PreviewItem> fetch(String key, String region) {
        List<PreviewItem> out = new ArrayList<>();
        HttpURLConnection c = null;
        try {
            String url = "https://www.googleapis.com/youtube/v3/videos?part=snippet&chart=mostPopular&maxResults="
                    + MAX_ITEMS
                    + (region.isEmpty() ? "" : "&regionCode=" + URLEncoder.encode(region, "UTF-8"))
                    + "&key=" + URLEncoder.encode(key, "UTF-8");
            c = Net.open(url);
            int code = c.getResponseCode();
            if (code != 200) {
                status = "YouTube refused the key (HTTP " + code + ")";
                return out;
            }
            JSONArray arr = new JSONObject(Net.readAll(c.getInputStream())).getJSONArray("items");
            for (int i = 0; i < arr.length() && out.size() < MAX_ITEMS; i++) {
                JSONObject o = arr.getJSONObject(i);
                JSONObject sn = o.getJSONObject("snippet");
                String thumbUrl = pickThumb(sn.optJSONObject("thumbnails"));
                Bitmap bmp = thumbUrl == null ? null : Net.downloadBitmap(thumbUrl);
                if (bmp != null) {
                    out.add(new PreviewItem(o.getString("id"), sn.optString("title"), sn.optString("channelTitle"), bmp));
                }
            }
        } catch (Exception e) {
            // No network, bad key, quota used up...: keep whatever was there before.
            status = "network problem (" + e.getClass().getSimpleName() + ")";
        } finally {
            if (c != null) c.disconnect();
        }
        return out;
    }

    private static String pickThumb(JSONObject thumbs) {
        if (thumbs == null) return null;
        for (String size : THUMB_SIZES) {
            JSONObject t = thumbs.optJSONObject(size);
            if (t != null && t.optString("url").startsWith("https://")) return t.optString("url");
        }
        return null;
    }
}
