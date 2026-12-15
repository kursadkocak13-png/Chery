package com.kokpit.koc;

import android.webkit.JavascriptInterface;

/** JavaScript'ten `window.Android.*` (koc/js/*.js). */
public class WebBridge {
    private final MainActivity a;

    WebBridge(MainActivity activity) { this.a = activity; }

    /** Sonuç "video" olayıyla: {uri, url, name, size, mime} */
    @JavascriptInterface public void pickVideo() { a.pickVideo(); }

    /** target: instagram | youtube | any. Metin panoya kopyalanır, video ilgili uygulamanın paylaşım ekranına gider. */
    @JavascriptInterface public void share(String target, String uri, String text) { a.share(target, uri, text); }

    @JavascriptInterface public void copy(String text) { a.copy(text); }

    @JavascriptInterface public void schedule(String id, double whenMs, String title, String body) {
        a.requestNotifications();
        ReminderReceiver.schedule(a, id, (long) whenMs, title, body);
    }

    @JavascriptInterface public void cancel(String id) { ReminderReceiver.cancel(a, id); }

    @JavascriptInterface public String takeOpenPost() { return a.takeOpenPost(); }

    @JavascriptInterface public void saveText(String name, String mime, String content) { a.saveText(name, mime, content); }
}
