package com.kokpit.koc;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Planlanan paylaşım zamanı gelince bildirim gösterir; dokununca uygulama o paylaşımla açılır. */
public class ReminderReceiver extends BroadcastReceiver {
    static final String EXTRA_POST = "postId";
    private static final String CHANNEL = "paylasim";

    static void ensureChannel(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, c.getString(R.string.channel_name), NotificationManager.IMPORTANCE_HIGH);
        nm.createNotificationChannel(ch);
    }

    private static PendingIntent alarmIntent(Context c, String id, String title, String body) {
        Intent i = new Intent(c, ReminderReceiver.class).putExtra(EXTRA_POST, id);
        if (title != null) i.putExtra("title", title);
        if (body != null) i.putExtra("body", body);
        return PendingIntent.getBroadcast(c, id.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void schedule(Context c, String id, long when, String title, String body) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null || when <= System.currentTimeMillis()) return;
        // Kesin alarm izni gerektirmez; cihaz birkaç dakika geciktirebilir
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, when, alarmIntent(c, id, title, body));
    }

    static void cancel(Context c, String id) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am != null) am.cancel(alarmIntent(c, id, null, null));
    }

    @Override
    public void onReceive(Context c, Intent intent) {
        ensureChannel(c);
        String id = intent.getStringExtra(EXTRA_POST);
        if (id == null) return;
        Intent open = new Intent(c, MainActivity.class).putExtra(EXTRA_POST, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, id.hashCode(), open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_launcher_fg)
                .setContentTitle(intent.getStringExtra("title"))
                .setContentText(intent.getStringExtra("body"))
                .setAutoCancel(true)
                .setContentIntent(pi)
                .build();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        try { if (nm != null) nm.notify(id.hashCode(), n); } catch (SecurityException ignored) { /* bildirim izni yok */ }
    }
}
