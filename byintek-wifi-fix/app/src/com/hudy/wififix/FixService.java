package com.hudy.wififix;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

import java.io.File;
import java.io.FileWriter;

public class FixService extends Service {
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("fix", "WiFi Fix", NotificationManager.IMPORTANCE_LOW));
        Notification n = new Notification.Builder(this, "fix")
                .setContentTitle("WiFi Fix")
                .setContentText("Applying IPv6 fix...")
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .build();
        startForeground(1, n);
        new Thread(() -> {
            final File logf = new File(getFilesDir(), "boot-log.txt");
            AdbClient.Log log = s -> {
                try (FileWriter w = new FileWriter(logf, true)) {
                    w.write(new java.util.Date() + "  " + s + "\n");
                } catch (Exception ignored) {}
            };
            Fixer.run(getFilesDir(), log, 40, 15000);
            stopForeground(true);
            stopSelf();
        }).start();
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent i) { return null; }
}
