package com.kocak.edits;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.OpenableColumns;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Arayüz https://app.local/ adresinden sunulur (assets/www). Medya önizlemeleri de aynı sunucudan:
 *   /m/<id>          seçilen dosyalar (aralıklı okuma destekli)
 *   /ws/cur.wav      stüdyodaki güncel ses (anında WAV'a çevrilir)
 *   /ws/stem/<ad>.wav ayrılmış kanallar
 *   /ws/rec.wav      son kayıt
 *   /lut.png?l=...   renk görünümü (önizleme ile dışa aktarma aynı küpü kullanır)
 *   /thumb?u=&t=     video karesi küçük resmi
 */
public class MainActivity extends Activity {
    static final String HOST = "app.local";
    static final int REQ_PICK = 10, REQ_PERM = 11;

    private WebView web;
    private Workspace ws;
    private final Map<String, String> media = new ConcurrentHashMap<>();
    private String pickReq;
    private Runnable afterPerm;
    private static final Map<String, byte[]> lutCache = new HashMap<>();

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ws = JobService.ws(this);
        loadMediaMap();
        web = new WebView(this);
        web.setBackgroundColor(0xFF07080C);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                try { return serve(u, req.getRequestHeaders()); }
                catch (Exception e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null); }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                if (HOST.equals(req.getUrl().getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, req.getUrl())); } catch (ActivityNotFoundException ignored) { }
                return true;
            }
        });
        web.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            } else {
                @SuppressWarnings("deprecation") int t = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation") int bt = insets.getSystemWindowInsetBottom();
                v.setPadding(0, t, 0, bt);
            }
            return insets;
        });
        setContentView(web);
        JobService.events = this::emit;
        web.loadUrl("https://" + HOST + "/index.html");
        handleShare(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleShare(intent);
    }

    /** Başka uygulamadan "Paylaş → Koçak Edits" ile gelen dosya */
    void handleShare(Intent i) {
        if (i == null || !Intent.ACTION_SEND.equals(i.getAction())) return;
        Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
        if (u == null) return;
        try {
            JSONObject it = describe(u);
            web.postDelayed(() -> emit("shared", it.toString()), 900);
        } catch (Exception ignored) { }
    }

    void emit(String ev, String json) {
        final String js = "window.__native&&window.__native.emit('" + ev + "'," + (json == null ? "null" : json) + ")";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }

    // ------------------------------------------------------------------ medya kimlikleri
    void loadMediaMap() {
        JSONObject o = Workspace.readJson(new File(ws.root, "media.json"));
        if (o == null) return;
        for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); media.put(k, o.optString(k)); }
    }

    void saveMediaMap() {
        Workspace.writeJson(new File(ws.root, "media.json"), new JSONObject(media));
    }

    String idFor(String uri) {
        String id = Workspace.hash(uri);
        if (!uri.equals(media.get(id))) { media.put(id, uri); saveMediaMap(); }
        return id;
    }

    JSONObject describe(Uri u) throws Exception {
        String name = "dosya", type;
        long size = 0;
        try (Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME), si = c.getColumnIndex(OpenableColumns.SIZE);
                if (ni >= 0) name = c.getString(ni);
                if (si >= 0) size = c.getLong(si);
            }
        } catch (Exception ignored) { }
        String mime = getContentResolver().getType(u);
        if (mime == null) mime = "";
        type = mime.startsWith("video") ? "video" : mime.startsWith("image") ? "image" : "audio";
        JSONObject o = new JSONObject();
        String us = u.toString();
        o.put("uri", us).put("id", idFor(us)).put("name", name).put("size", size).put("mime", mime).put("type", type);
        o.put("url", "https://" + HOST + "/m/" + idFor(us));
        if (!type.equals("image")) {
            try {
                Codec.Info in = Codec.probe(this, u);
                o.put("dur", in.durationUs / 1e6).put("hasAudio", in.hasAudio).put("hasVideo", in.hasVideo);
                if (in.hasVideo) {
                    boolean rot = in.rotation == 90 || in.rotation == 270;
                    o.put("w", rot ? in.height : in.width).put("h", rot ? in.width : in.height).put("fps", in.fps);
                    if (!type.equals("video")) { type = "video"; o.put("type", type); }
                }
            } catch (Exception ignored) { }
        } else {
            android.graphics.BitmapFactory.Options op = new android.graphics.BitmapFactory.Options();
            op.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(u)) { android.graphics.BitmapFactory.decodeStream(in, null, op); }
            o.put("w", op.outWidth).put("h", op.outHeight).put("dur", 3);
        }
        return o;
    }

    // ------------------------------------------------------------------ yerel sunucu
    WebResourceResponse serve(Uri u, Map<String, String> headers) throws Exception {
        String path = u.getPath() == null || u.getPath().equals("/") ? "/index.html" : u.getPath();
        String range = null;
        for (Map.Entry<String, String> e : headers.entrySet()) if (e.getKey().equalsIgnoreCase("range")) range = e.getValue();

        if (path.startsWith("/m/")) {
            String uri = media.get(path.substring(3));
            if (uri == null) throw new IOException("yok");
            Uri cu = Uri.parse(uri);
            AssetFileDescriptor afd = getContentResolver().openAssetFileDescriptor(cu, "r");
            if (afd == null) throw new IOException("açılamadı");
            long len = afd.getLength();
            FileInputStream fis = afd.createInputStream();
            if (len < 0) len = fis.getChannel().size();
            String mime = getContentResolver().getType(cu);
            return ranged(fis, len, mime == null ? "application/octet-stream" : mime, range, afd);
        }
        if (path.startsWith("/ws/")) {
            File raw;
            if (path.startsWith("/ws/cur")) raw = ws.current();
            else if (path.startsWith("/ws/stem/")) raw = new File(ws.stems, path.substring(9).replace(".wav", "").replace("..", "") + ".raw");
            else if (path.startsWith("/ws/rec")) {
                String f = u.getQueryParameter("f");
                raw = f == null ? null : new File(f);
                if (raw != null && !raw.getCanonicalPath().startsWith(ws.rec.getCanonicalPath())) raw = null;
            } else raw = null;
            if (raw == null || !raw.exists()) throw new IOException("yok");
            return wavStream(raw, range);
        }
        if (path.equals("/lut.png")) {
            String l = u.getQueryParameter("l");
            byte[] png;
            synchronized (lutCache) { png = lutCache.get(l); }
            if (png == null) {
                Looks.Params p = Looks.Params.of(new JSONObject(l == null ? "{}" : l));
                Bitmap bm = Bitmap.createBitmap(Looks.pixels(p), Looks.N, Looks.N * Looks.N, Bitmap.Config.ARGB_8888);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                bm.compress(Bitmap.CompressFormat.PNG, 100, bo);
                png = bo.toByteArray();
                synchronized (lutCache) { if (lutCache.size() > 200) lutCache.clear(); lutCache.put(l, png); }
            }
            WebResourceResponse r = new WebResourceResponse("image/png", null, new ByteArrayInputStream(png));
            Map<String, String> h = new HashMap<>(); h.put("Cache-Control", "max-age=86400"); h.put("Access-Control-Allow-Origin", "*");
            r.setResponseHeaders(h);
            return r;
        }
        if (path.equals("/thumb")) {
            String uri = media.get(u.getQueryParameter("id"));
            double t = Double.parseDouble(u.getQueryParameter("t") == null ? "0" : u.getQueryParameter("t"));
            int size = Integer.parseInt(u.getQueryParameter("s") == null ? "160" : u.getQueryParameter("s"));
            byte[] jpg = thumb(uri, t, size);
            WebResourceResponse r = new WebResourceResponse("image/jpeg", null, new ByteArrayInputStream(jpg));
            Map<String, String> h = new HashMap<>(); h.put("Cache-Control", "max-age=86400");
            r.setResponseHeaders(h);
            return r;
        }
        InputStream in = getAssets().open("www" + path.replace("..", ""));
        String mime = path.endsWith(".html") ? "text/html" : path.endsWith(".css") ? "text/css" : path.endsWith(".js") ? "application/javascript"
                : path.endsWith(".svg") ? "image/svg+xml" : path.endsWith(".png") ? "image/png" : "application/octet-stream";
        return new WebResourceResponse(mime, "utf-8", in);
    }

    byte[] thumb(String uri, double t, int size) throws Exception {
        Uri cu = Uri.parse(uri);
        String mime = getContentResolver().getType(cu);
        Bitmap bm;
        if (mime != null && mime.startsWith("image")) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = getContentResolver().openInputStream(cu)) { android.graphics.BitmapFactory.decodeStream(in, null, o); }
            int ss = 1; while (Math.max(o.outWidth, o.outHeight) / (ss * 2) >= size) ss *= 2;
            o = new android.graphics.BitmapFactory.Options(); o.inSampleSize = ss;
            try (InputStream in = getContentResolver().openInputStream(cu)) { bm = android.graphics.BitmapFactory.decodeStream(in, null, o); }
        } else {
            MediaMetadataRetriever m = new MediaMetadataRetriever();
            try {
                m.setDataSource(this, cu);
                long us = (long) (t * 1e6);
                bm = Build.VERSION.SDK_INT >= 27 ? m.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size)
                        : m.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
            } finally { m.release(); }
        }
        if (bm == null) throw new IOException("kare yok");
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        bm.compress(Bitmap.CompressFormat.JPEG, 80, bo);
        return bo.toByteArray();
    }

    /** Aralıklı (Range) yanıt: video/ses oynatıcılarının ileri-geri sarabilmesi için */
    WebResourceResponse ranged(FileInputStream fis, long len, String mime, String range, java.io.Closeable extra) throws IOException {
        long start = 0, end = len - 1;
        boolean partial = false;
        if (range != null && range.startsWith("bytes=")) {
            String[] p = range.substring(6).split("-", 2);
            try {
                if (!p[0].isEmpty()) start = Long.parseLong(p[0].trim());
                if (p.length > 1 && !p[1].trim().isEmpty()) end = Math.min(len - 1, Long.parseLong(p[1].trim()));
                partial = true;
            } catch (NumberFormatException ignored) { }
        }
        if (start > 0) fis.getChannel().position(fis.getChannel().position() + start);
        final long count = Math.max(0, end - start + 1);
        InputStream body = new java.io.FilterInputStream(fis) {
            long left = count;
            @Override public int read() throws IOException { if (left <= 0) return -1; int b = super.read(); if (b >= 0) left--; return b; }
            @Override public int read(byte[] b, int off, int n) throws IOException {
                if (left <= 0) return -1;
                int k = super.read(b, off, (int) Math.min(n, left));
                if (k > 0) left -= k;
                return k;
            }
            @Override public void close() throws IOException { super.close(); if (extra != null) extra.close(); }
        };
        Map<String, String> h = new HashMap<>();
        h.put("Accept-Ranges", "bytes");
        h.put("Content-Length", String.valueOf(count));
        h.put("Cache-Control", "no-cache");
        if (partial) h.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
        return new WebResourceResponse(mime, null, partial ? 206 : 200, partial ? "Partial Content" : "OK", h, body);
    }

    /** Ham float dosyayı anında 16 bit WAV'a çevirerek sunar (aralıklı okuma destekli) */
    WebResourceResponse wavStream(File raw, String range) throws IOException {
        final long frames = Raw.frames(raw);
        final long dataLen = frames * 4, total = 44 + dataLen;
        long start = 0, end = total - 1;
        boolean partial = false;
        if (range != null && range.startsWith("bytes=")) {
            String[] p = range.substring(6).split("-", 2);
            try {
                if (!p[0].isEmpty()) start = Long.parseLong(p[0].trim());
                if (p.length > 1 && !p[1].trim().isEmpty()) end = Math.min(total - 1, Long.parseLong(p[1].trim()));
                partial = true;
            } catch (NumberFormatException ignored) { }
        }
        final ByteBuffer hdr = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        hdr.put("RIFF".getBytes()).putInt((int) Math.min(0xFFFFFFFFL, 36 + dataLen)).put("WAVE".getBytes())
                .put("fmt ".getBytes()).putInt(16).putShort((short) 1).putShort((short) 2).putInt(Raw.SR).putInt(Raw.SR * 4)
                .putShort((short) 4).putShort((short) 16).put("data".getBytes()).putInt((int) Math.min(0xFFFFFFFFL, dataLen));
        final byte[] header = hdr.array();
        final FileChannel ch = new FileInputStream(raw).getChannel();
        final long s0 = start, count = Math.max(0, end - start + 1);
        InputStream body = new InputStream() {
            long pos = s0, left = count;
            final ByteBuffer in = ByteBuffer.allocateDirect(8192 * 8).order(ByteOrder.LITTLE_ENDIAN);
            final byte[] out = new byte[8192 * 4];
            int outPos, outLen;

            @Override public int read() throws IOException { byte[] b = new byte[1]; int k = read(b, 0, 1); return k <= 0 ? -1 : b[0] & 0xFF; }

            @Override public int read(byte[] b, int off, int n) throws IOException {
                if (left <= 0) return -1;
                n = (int) Math.min(n, left);
                int done = 0;
                while (done < n && left > 0) {
                    if (pos < 44) {
                        int k = (int) Math.min(44 - pos, n - done);
                        System.arraycopy(header, (int) pos, b, off + done, k);
                        pos += k; left -= k; done += k;
                        continue;
                    }
                    if (outPos >= outLen) {
                        // pos'tan itibaren dönüştür
                        long dataPos = pos - 44;
                        long frame = dataPos / 4;
                        int skip = (int) (dataPos % 4);
                        in.clear();
                        int frs = (int) Math.min(8192, frames - frame);
                        if (frs <= 0) { left = 0; break; }
                        in.limit(frs * 8);
                        long fp = frame * 8;
                        while (in.hasRemaining()) { int k = ch.read(in, fp); if (k < 0) break; fp += k; }
                        in.flip();
                        int m = in.remaining() / 4;
                        for (int i = 0; i < m; i++) {
                            float v = in.getFloat();
                            int sv = Math.round((v > 1 ? 1 : v < -1 ? -1 : v) * 32767f);
                            out[2 * i] = (byte) sv; out[2 * i + 1] = (byte) (sv >> 8);
                        }
                        outLen = m * 2; outPos = skip;
                        if (outLen <= outPos) { left = 0; break; }
                    }
                    int k = Math.min(outLen - outPos, n - done);
                    System.arraycopy(out, outPos, b, off + done, k);
                    outPos += k; pos += k; left -= k; done += k;
                }
                return done == 0 ? -1 : done;
            }

            @Override public void close() throws IOException { ch.close(); }
        };
        Map<String, String> h = new HashMap<>();
        h.put("Accept-Ranges", "bytes");
        h.put("Content-Length", String.valueOf(count));
        h.put("Cache-Control", "no-store");
        if (partial) h.put("Content-Range", "bytes " + start + "-" + end + "/" + total);
        return new WebResourceResponse("audio/wav", null, partial ? 206 : 200, partial ? "Partial Content" : "OK", h, body);
    }

    // ------------------------------------------------------------------ seçici ve izinler
    void pick(String req, String kind, boolean multiple) {
        pickReq = req;
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        switch (kind) {
            case "audio": i.setType("audio/*"); i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"}); break;
            case "video": i.setType("video/*"); break;
            case "visual": i.setType("*/*"); i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"video/*", "image/*"}); break;
            case "image": i.setType("image/*"); break;
            default: i.setType("*/*");
        }
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try { startActivityForResult(i, REQ_PICK); }
        catch (ActivityNotFoundException e) { emit("toast", JSONObject.quote("Dosya seçici açılamadı")); }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK) return;
        final String req = pickReq;
        if (resultCode != RESULT_OK || data == null) { emit("picked", "{\"req\":" + JSONObject.quote(req) + ",\"items\":[]}"); return; }
        java.util.List<Uri> uris = new java.util.ArrayList<>();
        ClipData cd = data.getClipData();
        if (cd != null) for (int k = 0; k < cd.getItemCount(); k++) uris.add(cd.getItemAt(k).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        new Thread(() -> {
            JSONArray arr = new JSONArray();
            for (Uri u : uris) {
                try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
                try { arr.put(describe(u)); } catch (Exception ignored) { }
            }
            try { emit("picked", new JSONObject().put("req", req).put("items", arr).toString()); } catch (Exception ignored) { }
        }, "secim").start();
    }

    void withPerms(String[] perms, Runnable r) {
        java.util.List<String> miss = new java.util.ArrayList<>();
        for (String p : perms) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) miss.add(p);
        if (miss.isEmpty()) { r.run(); return; }
        afterPerm = r;
        requestPermissions(miss.toArray(new String[0]), REQ_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERM) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED && afterPerm != null) {
            boolean needsMic = false;
            for (String p : permissions) if (Manifest.permission.RECORD_AUDIO.equals(p)) needsMic = true;
            if (needsMic) { emit("recError", JSONObject.quote("Mikrofon izni verilmedi. Ayarlar → Uygulamalar → Koçak Edits → İzinler.")); afterPerm = null; return; }
        }
        Runnable r = afterPerm; afterPerm = null;
        if (r != null) r.run();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("window.__back?window.__back():false", v -> {
            if (!"true".equals(v)) moveTaskToBack(true);
        });
    }

    @Override
    protected void onDestroy() {
        if (JobService.events != null) JobService.events = null;
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ JavaScript köprüsü
    private class Bridge {
        @JavascriptInterface public void pick(String req, String kind, boolean multiple) { runOnUiThread(() -> MainActivity.this.pick(req, kind, multiple)); }

        @JavascriptInterface public String studio() { return ws.info().toString(); }

        @JavascriptInterface public String submit(String type, String json) {
            try { return JobService.submit(MainActivity.this, type, new JSONObject(json)); }
            catch (Exception e) { return ""; }
        }

        @JavascriptInterface public void cancel(String id) { JobService.cancel(id); }

        @JavascriptInterface public boolean undo() { return ws.undo(); }

        @JavascriptInterface public boolean redo() { return ws.redo(); }

        @JavascriptInterface public void clearStudio() { ws.clearStudio(); }

        /** Dalga formu tepe değerleri (base64 float32) — kısa sürer, arka planda hesaplanıp olayla gelir */
        @JavascriptInterface public void peaks(String what, int buckets) {
            new Thread(() -> {
                try {
                    File f = what.equals("studio") ? ws.current() : what.startsWith("rec:") ? new File(what.substring(4)) : new File(ws.stems, what + ".raw");
                    if (f == null || !f.exists()) return;
                    float[] p = Analysis.peaks(f, Math.max(16, Math.min(20000, buckets)));
                    ByteBuffer bb = ByteBuffer.allocate(p.length * 4).order(ByteOrder.LITTLE_ENDIAN);
                    for (float v : p) bb.putFloat(v);
                    String b64 = android.util.Base64.encodeToString(bb.array(), android.util.Base64.NO_WRAP);
                    emit("peaks", new JSONObject().put("what", what).put("data", b64).put("dur", Raw.seconds(f)).toString());
                } catch (Exception ignored) { }
            }, "tepeler").start();
        }

        @JavascriptInterface public String stems() { return ws.stemsInfo().toString(); }

        /** Stüdyodaki sesin kopyasını videoda müzik/seslendirme olarak kullanmak için çıkarır */
        @JavascriptInterface public String studioAsset() {
            try {
                File c = ws.current();
                if (c == null) return "null";
                File out = new File(ws.rec, "studyo_" + System.currentTimeMillis() + ".raw");
                try (java.io.FileInputStream in = new java.io.FileInputStream(c); java.io.FileOutputStream o = new java.io.FileOutputStream(out)) {
                    in.getChannel().transferTo(0, c.length(), o.getChannel());
                }
                return new JSONObject().put("uri", "raw:" + out.getAbsolutePath()).put("name", ws.name()).put("type", "audio")
                        .put("dur", Raw.seconds(out)).put("url", "/ws/rec.wav?f=" + Uri.encode(out.getAbsolutePath())).toString();
            } catch (Exception e) { return "null"; }
        }

        @JavascriptInterface public String describe(String uri) {
            try { return MainActivity.this.describe(Uri.parse(uri)).toString(); } catch (Exception e) { return "{}"; }
        }

        @JavascriptInterface public String filters() {
            JSONArray a = new JSONArray();
            for (String[] f : Looks.FILTERS) { JSONArray x = new JSONArray(); x.put(f[0]); x.put(f[1]); a.put(x); }
            return a.toString();
        }

        // --- kayıt
        @JavascriptInterface public void recStart(String json) {
            runOnUiThread(() -> {
                String[] perms = Build.VERSION.SDK_INT >= 33
                        ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}
                        : new String[]{Manifest.permission.RECORD_AUDIO};
                withPerms(perms, () -> {
                    try {
                        JobService.recStart(MainActivity.this, new JSONObject(json));
                        emit("recState", "\"rec\"");
                    } catch (Exception e) {
                        emit("recError", JSONObject.quote(e.getMessage() == null ? "Kayıt başlatılamadı" : e.getMessage()));
                    }
                });
            });
        }

        @JavascriptInterface public String recStop() { JSONObject o = JobService.recStop(); return o == null ? "null" : o.toString(); }

        @JavascriptInterface public void recPause(boolean p) { JobService.recPause(p); }

        @JavascriptInterface public boolean recording() { return Recorder.running; }

        @JavascriptInterface public void deleteRec(String path) {
            File f = new File(path);
            try { if (f.getCanonicalPath().startsWith(ws.rec.getCanonicalPath())) f.delete(); } catch (IOException ignored) { }
        }

        // --- proje kaydı (video zaman çizelgesi)
        @JavascriptInterface public void saveProject(String json) {
            try { Workspace.writeJson(new File(ws.root, "project.json"), new JSONObject(json)); } catch (Exception ignored) { }
        }

        @JavascriptInterface public String loadProject() {
            JSONObject o = Workspace.readJson(new File(ws.root, "project.json"));
            return o == null ? "null" : o.toString();
        }

        @JavascriptInterface public void open(String uri, String mime) {
            runOnUiThread(() -> {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(i);
                } catch (Exception e) { emit("toast", JSONObject.quote("Açacak uygulama bulunamadı")); }
            });
        }

        @JavascriptInterface public void share(String uri, String mime) {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, Uri.parse(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                startActivity(Intent.createChooser(i, "Gönder"));
            });
        }

        @JavascriptInterface public void haptic(int ms) {
            Vibrator v = getSystemService(Vibrator.class);
            if (v != null && v.hasVibrator()) v.vibrate(VibrationEffect.createOneShot(Math.max(5, ms), VibrationEffect.DEFAULT_AMPLITUDE));
        }

        @JavascriptInterface public String device() {
            try {
                return new JSONObject().put("cores", Runtime.getRuntime().availableProcessors())
                        .put("model", Build.MANUFACTURER + " " + Build.MODEL).put("sdk", Build.VERSION.SDK_INT).toString();
            } catch (Exception e) { return "{}"; }
        }
    }

    static String guessName(ContentResolver cr, Uri u) { return u.getLastPathSegment(); }
}
