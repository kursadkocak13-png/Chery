package com.kocak.drive;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;

/** USB / indirilenler klasöründen APK kurulumu (Android PackageInstaller) */
final class Installer {
    private Installer() { }

    static boolean allowed(Context c) { return Build.VERSION.SDK_INT < 26 || c.getPackageManager().canRequestPackageInstalls(); }

    static void openPermission(Context c) {
        c.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    static void install(Context c, Uri apk, String name) {
        new Thread(() -> {
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            try {
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                int sid = pi.createSession(p);
                try (PackageInstaller.Session s = pi.openSession(sid)) {
                    long total = -1;
                    try (android.content.res.AssetFileDescriptor afd = c.getContentResolver().openAssetFileDescriptor(apk, "r")) { if (afd != null) total = afd.getLength(); } catch (Exception ignored) { }
                    try (InputStream in = c.getContentResolver().openInputStream(apk); OutputStream out = s.openWrite("base.apk", 0, total)) {
                        byte[] b = new byte[1 << 16]; int k; long done = 0, lastEmit = 0;
                        while ((k = in.read(b)) > 0) {
                            out.write(b, 0, k); done += k;
                            if (total > 0 && System.currentTimeMillis() - lastEmit > 300) {
                                lastEmit = System.currentTimeMillis();
                                Hub.emit("install", new JSONObject().put("state", "copy").put("name", name).put("p", done / (double) total).toString());
                            }
                        }
                        s.fsync(out);
                    }
                    Intent i = new Intent(c, Result.class).putExtra("name", name);
                    int fl = PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
                    PendingIntent pend = PendingIntent.getBroadcast(c, sid, i, fl);
                    s.commit(pend.getIntentSender());
                }
                Hub.emit("install", new JSONObject().put("state", "wait").put("name", name).toString());
            } catch (Exception e) {
                try { Hub.emit("install", new JSONObject().put("state", "error").put("name", name).put("msg", e.getMessage() == null ? e.toString() : e.getMessage()).toString()); } catch (Exception ignored) { }
            }
        }, "apk").start();
    }

    /** Kurulum sonucu; Android onay ekranı gerekiyorsa onu açar */
    public static class Result extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            String name = i.getStringExtra("name");
            try {
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    @SuppressWarnings("deprecation") Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    Hub.emit("install", new JSONObject().put("state", "confirm").put("name", name).toString());
                } else if (st == PackageInstaller.STATUS_SUCCESS) {
                    Hub.emit("install", new JSONObject().put("state", "done").put("name", name).toString());
                    Hub.emit("apps", null);
                } else {
                    String m = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                    Hub.emit("install", new JSONObject().put("state", "error").put("name", name).put("code", st).put("msg", m == null ? "Kurulum başarısız" : m).toString());
                }
            } catch (Exception ignored) { }
        }
    }
}
