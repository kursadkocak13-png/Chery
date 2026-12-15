package com.kokpit.borsa;

import android.webkit.JavascriptInterface;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** JavaScript'ten `window.Android.*` (borsa/js/data.js, app.js). */
public class WebBridge {
    private static final int MAX_BYTES = 20 << 20;
    private final MainActivity a;
    // Tarama sırasında aynı anda en fazla 2 istek: sunucuyu yormamak için
    private final ExecutorService net = Executors.newFixedThreadPool(2);

    WebBridge(MainActivity activity) { this.a = activity; }

    /** Yalnızca Yahoo Finance'e GET. Sonuç "http" olayıyla: {id, status, body} veya {id, error} */
    @JavascriptInterface
    public void http(String id, String method, String url, String headersJson, String body, boolean binary) {
        net.execute(() -> {
            JSONObject res = new JSONObject();
            HttpURLConnection c = null;
            try {
                res.put("id", id);
                URL u = new URL(url);
                if (!"https".equals(u.getProtocol()) || !u.getHost().endsWith(".finance.yahoo.com")) throw new IOException("izin verilmeyen adres");
                c = (HttpURLConnection) u.openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) BorsaAsistani/1.0");
                JSONObject h = new JSONObject(headersJson == null || headersJson.isEmpty() ? "{}" : headersJson);
                for (Iterator<String> it = h.keys(); it.hasNext(); ) { String k = it.next(); c.setRequestProperty(k, h.optString(k)); }
                int st = c.getResponseCode();
                res.put("status", st);
                InputStream in = st >= 400 ? c.getErrorStream() : c.getInputStream();
                res.put("body", in == null ? "" : new String(readAll(in), StandardCharsets.UTF_8));
            } catch (Exception e) {
                try { res.put("error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()); }
                catch (JSONException ignored) { }
            } finally {
                if (c != null) c.disconnect();
            }
            a.emit("http", res.toString());
        });
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[1 << 15];
            int n;
            while ((n = is.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > MAX_BYTES) throw new IOException("yanıt çok büyük");
            }
            return bo.toByteArray();
        }
    }

    @JavascriptInterface
    public void saveText(String name, String mime, String content) { a.saveText(name, mime, content); }
}
