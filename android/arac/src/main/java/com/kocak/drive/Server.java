package com.kocak.drive;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** https://app.local/ adresini uygulama içinden sunar: arayüz dosyaları, uygulama simgeleri, seçilen videolar */
final class Server extends WebViewClient {
    static final String HOST = "app.local";
    static final Map<String, String> media = new ConcurrentHashMap<>();
    private static final Map<String, byte[]> icons = new ConcurrentHashMap<>();
    private final Context ctx;
    private final Runnable onLoaded;

    Server(Context ctx, Runnable onLoaded) { this.ctx = ctx; this.onLoaded = onLoaded; }

    static String register(String uri) {
        String id = Integer.toHexString(uri.hashCode()) + Integer.toHexString(uri.length());
        media.put(id, uri);
        return "https://" + HOST + "/m/" + id;
    }

    @Override
    public void onPageFinished(WebView view, String url) { if (onLoaded != null) onLoaded.run(); }

    @Override
    public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
        return !HOST.equals(req.getUrl().getHost());   // dış bağlantılar sayfayı değiştirmesin
    }

    @Override
    public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
        Uri u = req.getUrl();
        if (!HOST.equals(u.getHost())) return null;      // harita karoları vb. internetten
        try { return serve(u, req.getRequestHeaders()); }
        catch (Exception e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, new ByteArrayInputStream(new byte[0])); }
    }

    WebResourceResponse serve(Uri u, Map<String, String> headers) throws Exception {
        String path = u.getPath() == null || u.getPath().equals("/") ? "/index.html" : u.getPath();
        if (path.startsWith("/icon/")) {
            String pkg = path.substring(6).replace(".png", "");
            byte[] png = icons.get(pkg);
            if (png == null) { png = icon(pkg); icons.put(pkg, png); }
            Map<String, String> h = new HashMap<>(); h.put("Cache-Control", "max-age=604800");
            WebResourceResponse r = new WebResourceResponse("image/png", null, new ByteArrayInputStream(png));
            r.setResponseHeaders(h);
            return r;
        }
        if (path.startsWith("/m/")) {
            String uri = media.get(path.substring(3));
            if (uri == null) throw new IOException("yok");
            String range = null;
            for (Map.Entry<String, String> e : headers.entrySet()) if (e.getKey().equalsIgnoreCase("range")) range = e.getValue();
            Uri cu = Uri.parse(uri);
            AssetFileDescriptor afd = ctx.getContentResolver().openAssetFileDescriptor(cu, "r");
            if (afd == null) throw new IOException("açılamadı");
            FileInputStream fis = afd.createInputStream();
            long len = afd.getLength();
            if (len < 0) len = fis.getChannel().size();
            String mime = ctx.getContentResolver().getType(cu);
            return ranged(fis, len, mime == null ? "video/mp4" : mime, range, afd);
        }
        InputStream in = ctx.getAssets().open("www" + path.replace("..", ""));
        String mime = path.endsWith(".html") ? "text/html" : path.endsWith(".css") ? "text/css" : path.endsWith(".js") ? "application/javascript"
                : path.endsWith(".png") ? "image/png" : path.endsWith(".svg") ? "image/svg+xml" : "application/octet-stream";
        return new WebResourceResponse(mime, "utf-8", in);
    }

    byte[] icon(String pkg) {
        try {
            Drawable d = ctx.getPackageManager().getApplicationIcon(pkg);
            int s = 144;
            Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, s, s);
            d.draw(c);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, bos);
            return bos.toByteArray();
        } catch (PackageManager.NameNotFoundException e) { return new byte[0]; }
    }

    static WebResourceResponse ranged(FileInputStream fis, long len, String mime, String range, java.io.Closeable extra) throws IOException {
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
        if (partial) h.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
        return new WebResourceResponse(mime, null, partial ? 206 : 200, partial ? "Partial Content" : "OK", h, body);
    }
}
