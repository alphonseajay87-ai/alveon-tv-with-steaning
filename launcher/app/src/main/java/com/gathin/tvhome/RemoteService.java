package com.gathin.tvhome;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.IBinder;

/**
 * Keeps the phone remote running in the background (all day, also while another app is open) and restarts it
 * after a reboot. Shows one quiet, minimal notification, as Android requires for a background service.
 */
public class RemoteService extends Service {
    private static final String CHANNEL = "remote";
    private WifiManager.WifiLock wifiLock;

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.remote_title),
                    NotificationManager.IMPORTANCE_MIN);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_shortcuts)
                .setContentTitle(getString(R.string.remote_title))
                .setOngoing(true)
                .build();
        startForeground(7, n);
        RemoteServer.ensureStarted(getApplicationContext());
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "alveon-remote");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        RemoteServer.ensureStarted(getApplicationContext());
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        try {
            if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Starts the service; safe to call repeatedly. */
    static void start(Context c) {
        try {
            c.startForegroundService(new Intent(c, RemoteService.class));
        } catch (Exception ignored) {
        }
    }
}
