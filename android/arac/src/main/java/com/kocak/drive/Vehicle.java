package com.kocak.drive;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Araç sistemi taraması: ambiyans aydınlatma, sürüş modu gibi araç işlevleri üçüncü taraf
 * uygulamalara açık mı? (Android Automotive Car API ve üreticinin araç servisleri aranır)
 */
final class Vehicle {
    private Vehicle() { }

    static String probe(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            JSONObject o = new JSONObject();
            o.put("automotive", pm.hasSystemFeature("android.hardware.type.automotive"));
            boolean carLib = false;
            String[] libs = pm.getSystemSharedLibraryNames();   // gizli API yok: sistem kütüphanesi listesi
            if (libs != null) for (String l : libs) if ("android.car".equals(l)) carLib = true;
            o.put("carApi", carLib);
            JSONArray hits = new JSONArray();
            String re = ".*(chery|ambient|atmos|light|vehicle|carservice|car\\.|can|mcu|hvac|bodyctrl|drivemode|dmc|desay|neusoft|pateo|yf|autolink).*";
            for (ApplicationInfo ai : pm.getInstalledApplications(0)) {
                String p = ai.packageName.toLowerCase(java.util.Locale.ROOT);
                if (p.matches(re) && !p.startsWith("com.kocak.")) hits.put(p);
            }
            o.put("pkgs", hits);
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }
}
