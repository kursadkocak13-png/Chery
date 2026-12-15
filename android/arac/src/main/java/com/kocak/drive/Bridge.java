package com.kocak.drive;

import android.content.Intent;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.provider.Settings;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

/** JavaScript'ten window.Android.* (ana ekran ve gösterge sayfası ortak kullanır) */
final class Bridge {
    private final MainActivity a;
    Bridge(MainActivity a) { this.a = a; }

    private void ui(Runnable r) { a.runOnUiThread(r); }

    // --- uygulamalar
    @JavascriptInterface public String apps() { return Apps.list(a); }
    @JavascriptInterface public boolean launch(String pkg) { try { return Apps.launch(a, pkg); } catch (Exception e) { return false; } }
    @JavascriptInterface public void appInfo(String pkg) { ui(() -> Apps.info(a, pkg)); }
    @JavascriptInterface public void uninstall(String pkg) { ui(() -> Apps.uninstall(a, pkg)); }

    // --- ekranlar / gösterge
    @JavascriptInterface public String displays() { return a.cluster.list(); }
    @JavascriptInterface public void clusterShow(int id, String page) { ui(() -> { String r = a.cluster.show(id, page); Hub.emit("clusterResult", JSONObject.quote(r)); Hub.emit("displays", a.cluster.list()); }); }
    @JavascriptInterface public void clusterHide() { ui(() -> { a.cluster.hide(); Hub.emit("displays", a.cluster.list()); }); }
    @JavascriptInterface public void launchOn(String pkg, int id) { ui(() -> Hub.emit("clusterResult", JSONObject.quote(a.cluster.launchOn(pkg, id)))); }
    /** Ana ekrandaki tema/ayar değişikliğini göstergeye iletir */
    @JavascriptInterface public void theme(String json) { Hub.emit("theme", json); }

    // --- video
    /** Önceden seçilmiş videonun (kalıcı izinli) oynatma adresi */
    @JavascriptInterface public String mediaUrl(String uri) { return Server.register(uri); }
    @JavascriptInterface public void pickVideo() { ui(() -> a.pick(MainActivity.REQ_VIDEO, "video/*", true)); }

    // --- APK
    @JavascriptInterface public boolean canInstall() { return Installer.allowed(a); }
    @JavascriptInterface public void installPermission() { ui(() -> Installer.openPermission(a)); }
    @JavascriptInterface public void pickApk() { ui(() -> a.pick(MainActivity.REQ_APK, "*/*", true)); }

    // --- medya (Bluetooth, Spotify, radyo uygulamaları…)
    @JavascriptInterface public boolean mediaAccess() { return a.media.hasAccess(); }
    @JavascriptInterface public void mediaPermission() { ui(() -> a.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))); }
    @JavascriptInterface public void media(String act) { a.media.control(act); }

    // --- OBD (gerçek devir için ELM327 Bluetooth adaptörü)
    @JavascriptInterface public String obdDevices() { return a.obd.devices(); }
    @JavascriptInterface public String obdSaved() { return a.obd.saved(); }
    @JavascriptInterface public void obdConnect(String addr) { if (a.btReady()) a.obd.connect(addr); }
    @JavascriptInterface public void obdForget() { a.obd.forget(); }
    @JavascriptInterface public boolean btPermission() { return a.btReady(); }

    // --- yerleşik uygulamalar (araçta yoksa)
    @JavascriptInterface public boolean hasApp(String pkg) { try { a.getPackageManager().getPackageInfo(pkg, 0); return true; } catch (Exception e) { return false; } }
    @JavascriptInterface public void openWeb(String url) { ui(() -> a.startActivity(new Intent(a, WebApp.class).setData(android.net.Uri.parse(url)))); }
    /** Play Store varsa uygulama sayfasını açar; yoksa false */
    @JavascriptInterface public boolean store(String pkg) {
        try { a.startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + pkg)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true; }
        catch (Exception e) { return false; }
    }

    // --- navigasyon
    /** Rota ana ekrandan göstergeye (ve tersi) gider */
    @JavascriptInterface public void route(String json) { Hub.emit("route", json == null || json.isEmpty() ? "null" : json); }
    @JavascriptInterface public void speak(String text) { a.speak(text); }

    // --- araç sistemi taraması (ambiyans aydınlatma, araç API'si var mı?)
    @JavascriptInterface public String vehicle() { return Vehicle.probe(a); }

    // --- sistem
    @JavascriptInterface public void locationPermission() { ui(a::askLocation); }
    @JavascriptInterface public void openSettings(String which) {
        ui(() -> {
            String act;
            switch (which) {
                case "wifi": act = Settings.ACTION_WIFI_SETTINGS; break;
                case "bt": act = Settings.ACTION_BLUETOOTH_SETTINGS; break;
                case "home": act = Settings.ACTION_HOME_SETTINGS; break;
                case "display": act = Settings.ACTION_DISPLAY_SETTINGS; break;
                case "dev": act = Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS; break;
                default: act = Settings.ACTION_SETTINGS;
            }
            try { a.startActivity(new Intent(act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception e) { try { a.startActivity(new Intent(Settings.ACTION_SETTINGS)); } catch (Exception ignored) { } }
        });
    }
    @JavascriptInterface public String device() {
        try {
            StatFs st = new StatFs(Environment.getDataDirectory().getPath());
            return new JSONObject().put("brand", Build.BRAND).put("model", Build.MODEL).put("maker", Build.MANUFACTURER).put("board", Build.BOARD)
                    .put("hw", Build.HARDWARE).put("android", Build.VERSION.RELEASE).put("sdk", Build.VERSION.SDK_INT).put("build", Build.DISPLAY)
                    .put("free", st.getAvailableBytes()).put("total", st.getTotalBytes()).put("abi", Build.SUPPORTED_ABIS[0])
                    .put("cores", Runtime.getRuntime().availableProcessors()).put("ram", Runtime.getRuntime().maxMemory())
                    .put("launcherDefault", isDefaultHome()).put("canInstall", Installer.allowed(a)).put("media", a.media.hasAccess()).toString();
        } catch (Exception e) { return "{}"; }
    }
    private boolean isDefaultHome() {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        android.content.pm.ResolveInfo r = a.getPackageManager().resolveActivity(i, 0);
        return r != null && r.activityInfo != null && a.getPackageName().equals(r.activityInfo.packageName);
    }
}
