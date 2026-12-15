package com.kocak.drive;

import android.annotation.SuppressLint;
import android.app.ActivityOptions;
import android.app.Presentation;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.Display;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Aracın ikinci ekranları (gösterge / kadran). Android'e açık bir ekran varsa oraya kendi göstergemizi çizer
 *  ya da başka bir uygulamayı (ör. navigasyon) o ekranda başlatır. */
final class Cluster implements DisplayManager.DisplayListener {
    private final MainActivity a;
    private final DisplayManager dm;
    private Screen shown;
    private int shownId = -1;
    private String shownPage;

    Cluster(MainActivity a) {
        this.a = a;
        dm = (DisplayManager) a.getSystemService(Context.DISPLAY_SERVICE);
        dm.registerDisplayListener(this, new Handler(Looper.getMainLooper()));
    }

    /** Ekran listesi (ana ekran dahil) ve özellikleri */
    String list() {
        JSONArray arr = new JSONArray();
        int mainId = a.getWindowManager().getDefaultDisplay().getDisplayId();
        for (Display d : dm.getDisplays()) {
            try {
                DisplayMetrics m = new DisplayMetrics();
                d.getRealMetrics(m);
                int f = d.getFlags();
                JSONArray fl = new JSONArray();
                if ((f & Display.FLAG_PRESENTATION) != 0) fl.put("sunum");
                if ((f & Display.FLAG_PRIVATE) != 0) fl.put("özel");
                if ((f & Display.FLAG_SECURE) != 0) fl.put("güvenli");
                if ((f & Display.FLAG_SUPPORTS_PROTECTED_BUFFERS) != 0) fl.put("korumalı");
                if ((f & Display.FLAG_ROUND) != 0) fl.put("yuvarlak");
                arr.put(new JSONObject().put("id", d.getDisplayId()).put("name", d.getName()).put("w", m.widthPixels).put("h", m.heightPixels)
                        .put("dpi", m.densityDpi).put("hz", Math.round(d.getRefreshRate())).put("main", d.getDisplayId() == mainId)
                        .put("state", d.getState()).put("flags", fl).put("shown", d.getDisplayId() == shownId));
            } catch (Exception ignored) { }
        }
        // Presentation kategorisindeki ekranlar (bazı araçlarda gösterge yalnız burada görünür)
        for (Display d : dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)) {
            boolean dup = false;
            for (int i = 0; i < arr.length(); i++) if (arr.optJSONObject(i).optInt("id") == d.getDisplayId()) dup = true;
            if (!dup) try { arr.put(new JSONObject().put("id", d.getDisplayId()).put("name", d.getName()).put("main", false).put("flags", new JSONArray().put("sunum"))); } catch (Exception ignored) { }
        }
        return arr.toString();
    }

    /** Kendi gösterge sayfamızı (cluster.html) seçilen ekranda açar */
    String show(int id, String page) {
        Display d = dm.getDisplay(id);
        if (d == null) return "Ekran bulunamadı";
        if (shown != null && shownId == id && page.equals(shownPage)) return "";
        hide();
        try {
            shown = new Screen(a, d, page);
            shown.show();
            shownId = id; shownPage = page;
            a.getSharedPreferences("drive", 0).edit().putInt("cluster", id).putString("page", page).apply();
            return "";
        } catch (WindowManager.InvalidDisplayException | SecurityException e) {
            shown = null; shownId = -1;
            return "Bu ekrana çizim izni yok (" + e.getClass().getSimpleName() + "). Araç sistemi göstergeyi kendine ayırmış.";
        } catch (Exception e) {
            shown = null; shownId = -1;
            return "Açılamadı: " + e.getMessage();
        }
    }

    void hide() {
        if (shown != null) { try { shown.dismiss(); } catch (Exception ignored) { } }
        shown = null; shownId = -1;
        a.getSharedPreferences("drive", 0).edit().remove("cluster").apply();
    }

    /** Uygulama son kullanılan ekrana göstergeyi otomatik açar */
    void restore() {
        int id = a.getSharedPreferences("drive", 0).getInt("cluster", -1);
        if (id >= 0 && shown == null && dm.getDisplay(id) != null) show(id, a.getSharedPreferences("drive", 0).getString("page", "cluster.html"));
    }

    /** Başka bir uygulamayı seçilen ekranda başlatır (Android 8+: ActivityOptions.setLaunchDisplayId) */
    String launchOn(String pkg, int id) {
        Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i == null) return "Uygulama açılamıyor";
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        try {
            Bundle b = ActivityOptions.makeBasic().setLaunchDisplayId(id).toBundle();
            if (id == shownId) hide();      // kendi göstergemiz o ekranı kaplıyorsa kaldır
            a.startActivity(i, b);
            return "";
        } catch (SecurityException e) {
            return "Araç sistemi bu ekranda başka uygulama açılmasına izin vermiyor.";
        } catch (Exception e) { return "Açılamadı: " + e.getMessage(); }
    }

    @Override public void onDisplayAdded(int id) { Hub.emit("displays", list()); }
    @Override public void onDisplayRemoved(int id) { if (id == shownId) { shown = null; shownId = -1; } Hub.emit("displays", list()); }
    @Override public void onDisplayChanged(int id) { }

    void destroy() { dm.unregisterDisplayListener(this); hide(); }

    /** Göstergede çalışan tam ekran WebView */
    static final class Screen extends Presentation {
        private final MainActivity a;
        private final String page;
        private WebView web;

        Screen(MainActivity a, Display d, String page) { super(a, d); this.a = a; this.page = page; }

        @SuppressLint("SetJavaScriptEnabled")
        @Override
        protected void onCreate(Bundle b) {
            super.onCreate(b);
            web = new WebView(getContext());
            web.setBackgroundColor(0xFF000000);
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setMediaPlaybackRequiresUserGesture(false);
            web.addJavascriptInterface(new Bridge(a), "Android");
            web.setWebViewClient(new Server(a, () -> Hub.replay(web)));
            setContentView(web);
            Hub.add(web);
            web.loadUrl("https://" + Server.HOST + "/" + page);
        }

        @Override
        protected void onStop() {
            if (web != null) { Hub.remove(web); web.destroy(); web = null; }
            super.onStop();
        }
    }
}
