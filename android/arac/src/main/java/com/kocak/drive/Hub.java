package com.kocak.drive;

import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;

import java.util.concurrent.CopyOnWriteArrayList;

/** Yerel olayları açık bütün WebView'lere (ana ekran + gösterge) dağıtır: window.__native.emit(ad, json) */
final class Hub {
    private static final CopyOnWriteArrayList<WebView> views = new CopyOnWriteArrayList<>();
    private static final Handler main = new Handler(Looper.getMainLooper());
    /** Son değerler: sonradan açılan ekran (gösterge) hemen güncel veriyi alsın */
    private static final java.util.concurrent.ConcurrentHashMap<String, String> last = new java.util.concurrent.ConcurrentHashMap<>();

    private Hub() { }

    static void add(WebView w) { views.addIfAbsent(w); }
    static void remove(WebView w) { views.remove(w); }

    static void emit(String ev, String json) {
        final String data = json == null ? "null" : json;
        if (ev.equals("drive") || ev.equals("media") || ev.equals("theme") || ev.equals("obd") || ev.equals("route")) last.put(ev, data);
        final String js = "window.__native&&window.__native.emit('" + ev + "'," + data + ")";
        main.post(() -> { for (WebView w : views) w.evaluateJavascript(js, null); });
    }

    /** Yeni yüklenen sayfaya son bilinen durumu gönderir */
    static void replay(WebView w) {
        main.post(() -> {
            for (java.util.Map.Entry<String, String> e : last.entrySet())
                w.evaluateJavascript("window.__native&&window.__native.emit('" + e.getKey() + "'," + e.getValue() + ")", null);
        });
    }
}
