package com.kokpit.seslendir;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.util.Base64;
import android.webkit.JavascriptInterface;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** JavaScript'ten `window.Android.*` olarak çağrılan yöntemler (seslendir/tts.js, app.js). */
public class WebBridge {
    private final MainActivity a;
    private final ExecutorService net = Executors.newFixedThreadPool(3);
    private static final int MAX_BYTES = 30 << 20;
    private static final Pattern CHARSET = Pattern.compile("charset=\"?([\\w.:-]+)", Pattern.CASE_INSENSITIVE);

    // JavaScript'ten parça parça gelen ses dosyası (MP3)
    private File saveFile;
    private OutputStream saveOut;
    private String saveExt, saveMime;

    WebBridge(MainActivity activity) { this.a = activity; }

    @JavascriptInterface public String ttsState() { return a.speaker.state(); }

    @JavascriptInterface public void ttsSpeak(String id, String text, float rate, float pitch, String voice) {
        a.speaker.speak(id, text, rate, pitch, voice);
    }

    @JavascriptInterface public void ttsStop() { a.speaker.stop(); }

    @JavascriptInterface public void ttsExport(String chunksJson, float rate, float pitch, String voice) {
        a.speaker.export(chunksJson, rate, pitch, voice);
    }

    @JavascriptInterface public void ttsOpenSettings() { a.openSettings("com.android.settings.TTS_SETTINGS"); }

    @JavascriptInterface public void ttsInstallData() { a.openSettings(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA); }

    @JavascriptInterface public String takeSharedText() { return a.takeSharedText(); }

    /** Panodaki metin (JSON dizgesi) veya null */
    @JavascriptInterface public String clipboardText() {
        final String[] out = {null};
        final Object lock = new Object();
        // Pano yalnızca ana iş parçacığından güvenle okunur
        a.runOnUiThread(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clip = cm == null ? null : cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence t = clip.getItemAt(0).coerceToText(a);
                    out[0] = t == null ? "" : t.toString();
                } else {
                    out[0] = "";
                }
            } catch (Exception ignored) { }
            synchronized (lock) { lock.notifyAll(); }
        });
        synchronized (lock) {
            try { if (out[0] == null) lock.wait(1500); } catch (InterruptedException ignored) { }
        }
        return out[0] == null ? "null" : JSONObject.quote(out[0]);
    }

    // ---------- HTTP (yapay zekâ ses servisleri, web sayfaları) ----------
    /** Sonuç "http" olayıyla gelir: {id, status, body, b64} veya {id, error} */
    @JavascriptInterface
    public void http(String id, String method, String url, String headersJson, String body, boolean binary) {
        net.execute(() -> {
            JSONObject res = new JSONObject();
            HttpURLConnection c = null;
            try {
                res.put("id", id);
                if (!url.startsWith("https://") && !url.startsWith("http://")) throw new IOException("geçersiz adres");
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(20000);
                c.setReadTimeout(90000);
                c.setInstanceFollowRedirects(true);
                c.setRequestMethod("POST".equals(method) ? "POST" : "GET");
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Seslendir/2.0");
                JSONObject h = new JSONObject(headersJson == null || headersJson.isEmpty() ? "{}" : headersJson);
                for (Iterator<String> it = h.keys(); it.hasNext(); ) {
                    String k = it.next();
                    c.setRequestProperty(k, h.optString(k));
                }
                if ("POST".equals(method)) {
                    byte[] b = (body == null ? "" : body).getBytes(StandardCharsets.UTF_8);
                    c.setDoOutput(true);
                    c.setFixedLengthStreamingMode(b.length);
                    try (OutputStream os = c.getOutputStream()) { os.write(b); }
                }
                int st = c.getResponseCode();
                res.put("status", st);
                InputStream in = st >= 400 ? c.getErrorStream() : c.getInputStream();
                byte[] data = in == null ? new byte[0] : readAll(in);
                if (binary && st < 400) {
                    res.put("b64", true);
                    res.put("body", Base64.encodeToString(data, Base64.NO_WRAP));
                } else {
                    res.put("body", new String(data, charsetOf(c.getContentType())));
                }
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

    private static Charset charsetOf(String contentType) {
        if (contentType != null) {
            Matcher m = CHARSET.matcher(contentType);
            if (m.find()) {
                try { return Charset.forName(m.group(1).toUpperCase(Locale.ROOT)); } catch (Exception ignored) { }
            }
        }
        return StandardCharsets.UTF_8;
    }

    // ---------- Ses dosyasını kaydet (MP3, parça parça) ----------
    @JavascriptInterface
    public void saveBegin(String ext, String mime) {
        closeSave();
        saveExt = ext.replaceAll("[^a-z0-9]", "");
        saveMime = mime;
        try {
            saveFile = new File(a.speaker.exportDir(), "seslendirme." + saveExt);
            saveOut = new FileOutputStream(saveFile);
        } catch (IOException e) {
            saveOut = null;
            a.speaker.exportState("error", "Dosya oluşturulamadı (" + e.getMessage() + ")");
        }
    }

    @JavascriptInterface
    public void saveChunk(String b64) {
        if (saveOut == null) return;
        try {
            saveOut.write(Base64.decode(b64, Base64.DEFAULT));
        } catch (IOException | IllegalArgumentException e) {
            closeSave();
            a.speaker.exportState("error", "Dosya yazılamadı (" + e.getMessage() + ")");
        }
    }

    @JavascriptInterface
    public void saveEnd() {
        if (saveOut == null) return;
        File f = saveFile;
        try {
            saveOut.close();
            saveOut = null;
            a.chooseExportTarget(f, saveExt, saveMime);
        } catch (IOException e) {
            closeSave();
            a.speaker.exportState("error", "Dosya yazılamadı (" + e.getMessage() + ")");
        }
    }

    private void closeSave() {
        if (saveOut != null) {
            try { saveOut.close(); } catch (IOException ignored) { }
            saveOut = null;
        }
    }
}
