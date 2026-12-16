package com.kocak.auto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;

/**
 * Sürüş boyunca konum ve OBD bağlantısı kesilmesin diye ön plan servisi
 * (telefon ekranı kapalıyken de çalışır). Android Auto oturumu bitince durur.
 */
public final class DriveService extends Service {
    private static final String CH = "surus";

    static void start(Context c) {
        try { c.startForegroundService(new Intent(c, DriveService.class)); } catch (Exception ignored) { /* arka plandan başlatma kısıtı: konum yine çalışır */ }
    }
    static void stop(Context c) { c.stopService(new Intent(c, DriveService.class)); }

    @Override
    public int onStartCommand(Intent i, int flags, int id) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(CH, "Sürüş", NotificationManager.IMPORTANCE_LOW));
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, PhoneActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle("Koçak Drive Auto çalışıyor")
                .setContentText("Harita, hız ve OBD verisi Android Auto ekranında")
                .setContentIntent(pi).setOngoing(true).build();
        try {
            if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            else startForeground(1, n);
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        Data.get(this).startLocation();
        return START_NOT_STICKY;
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
