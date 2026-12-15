package com.kocak.drive;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Yüklü uygulamalar: liste, açma, bilgi, kaldırma */
final class Apps {
    private Apps() { }

    static String list(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> rs = pm.queryIntentActivities(i, 0);
        JSONArray a = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo r : rs) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(c.getPackageName()) || !seen.add(pkg)) continue;
            try {
                ApplicationInfo ai = r.activityInfo.applicationInfo;
                PackageInfo pi = pm.getPackageInfo(pkg, 0);
                boolean sys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0 && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
                a.put(new JSONObject().put("pkg", pkg).put("label", r.loadLabel(pm).toString()).put("sys", sys)
                        .put("ver", pi.versionName == null ? "" : pi.versionName).put("installed", pi.firstInstallTime));
            } catch (Exception ignored) { }
        }
        return a.toString();
    }

    static boolean launch(Context c, String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        c.startActivity(i);
        return true;
    }

    static void info(Context c, String pkg) {
        c.startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    @SuppressWarnings("deprecation")
    static void uninstall(Context c, String pkg) {
        c.startActivity(new Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }
}
