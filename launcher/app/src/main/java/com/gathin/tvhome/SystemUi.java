package com.gathin.tvhome;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.provider.Settings;

/** Opening the system Settings reliably: projectors differ in which Settings app they ship. */
final class SystemUi {
    private SystemUi() {
    }

    /** Tries the standard Settings action first, then the usual Settings apps by package. True when one opened. */
    static boolean openSettings(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent[] tries = {
                new Intent(Settings.ACTION_SETTINGS),
                pm.getLeanbackLaunchIntentForPackage("com.android.tv.settings"),
                pm.getLaunchIntentForPackage("com.android.tv.settings"),
                pm.getLaunchIntentForPackage("com.android.settings"),
                new Intent().setComponent(new ComponentName("com.android.settings", "com.android.settings.Settings")),
                new Intent().setComponent(new ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings")),
        };
        for (Intent i : tries) {
            if (i == null) continue;
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                c.startActivity(i);
                return true;
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    /** Starts any intent; false when nothing can handle it or it is refused. */
    static boolean start(Context c, Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Opens an installed app by package (TV launcher first, then the normal one). */
    static boolean openPackage(Context c, String pkg) {
        if (pkg == null || pkg.isEmpty()) return false;
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return start(c, i);
    }
}
