package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.Locale;

/** In-launcher language choice: Auto (system), English or French. Stored in SharedPreferences. */
final class LocaleUtil {
    private static final String PREFS = "alveon";
    private static final String KEY = "lang";

    private LocaleUtil() {
    }

    static String get(Context c) {
        return prefs(c).getString(KEY, "auto");
    }

    /** Cycles auto -> en -> fr -> auto and returns the new value. */
    static String cycle(Context c) {
        String cur = get(c);
        String next = "auto".equals(cur) ? "en" : "en".equals(cur) ? "fr" : "auto";
        prefs(c).edit().putString(KEY, next).apply();
        return next;
    }

    static Context wrap(Context base) {
        String lang = get(base);
        if ("auto".equals(lang)) return base;
        Locale locale = new Locale(lang);
        Locale.setDefault(locale);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.setLocale(locale);
        return base.createConfigurationContext(cfg);
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
