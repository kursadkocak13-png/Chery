package com.kokpit.koc;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.WindowInsets;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * İçerik Koçu. Arayüz https://app.local/ adresinden sunulur (assets/www): böylece Claude API'ye
 * tarayıcı gibi CORS ile bağlanır ve seçilen videolar kopyalanmadan /media/ altından oynatılır.
 */
public class MainActivity extends Activity {
    static final String HOST = "app.local";
    static final String ORIGIN = "https://" + HOST + "/";
    private static final int REQ_VIDEO = 20;
    private static final int REQ_SAVE = 21;
    private static final int REQ_FILE = 22;

    private WebView web;
    private String pendingText;
    private String openPostId;
    private ValueCallback<Uri[]> fileCallback;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        openPostId = getIntent().getStringExtra(ReminderReceiver.EXTRA_POST);
        ReminderReceiver.ensureChannel(this);

        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.bg));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new WebBridge(this), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                Uri u = req.getUrl();
                if (!HOST.equals(u.getHost())) return null; // Claude API vb. normal yoldan
                String path = u.getPath() == null ? "/" : u.getPath();
                if (path.startsWith("/media/")) return media(u.getQueryParameter("u"), req.getRequestHeaders());
                return asset(path.equals("/") ? "/index.html" : path);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest req) {
                // dış bağlantılar tarayıcıda açılsın
                if (HOST.equals(req.getUrl().getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, req.getUrl())); } catch (ActivityNotFoundException ignored) { }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try { startActivityForResult(params.createIntent(), REQ_FILE); }
                catch (ActivityNotFoundException e) { fileCallback = null; return false; }
                return true;
            }
        });
        web.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            } else {
                @SuppressWarnings("deprecation") int t = insets.getSystemWindowInsetTop();
                @SuppressWarnings("deprecation") int b = insets.getSystemWindowInsetBottom();
                v.setPadding(0, t, 0, b);
            }
            return insets;
        });
        setContentView(web);
        web.loadUrl(ORIGIN + "index.html");
    }

    // ---------- Yerel sunucu ----------
    private WebResourceResponse asset(String path) {
        try {
            String clean = path.replace("..", "");
            InputStream in = getAssets().open("www" + clean);
            return new WebResourceResponse(mimeOf(clean), mimeOf(clean).startsWith("text") || clean.endsWith(".js") ? "utf-8" : null, in);
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null);
        }
    }

    private static String mimeOf(String p) {
        String l = p.toLowerCase(Locale.ROOT);
        if (l.endsWith(".html")) return "text/html";
        if (l.endsWith(".css")) return "text/css";
        if (l.endsWith(".js")) return "application/javascript";
        if (l.endsWith(".json")) return "application/json";
        if (l.endsWith(".png")) return "image/png";
        if (l.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }

    /** Seçilen videoyu (content:// adresi) bayt aralığı (Range) destekleyerek sunar: oynatıcı ileri sarabilsin */
    private WebResourceResponse media(String uriStr, Map<String, String> reqHeaders) {
        if (uriStr == null) return new WebResourceResponse("text/plain", "utf-8", 400, "Bad Request", null, null);
        Uri uri = Uri.parse(uriStr);
        try {
            String mime = getContentResolver().getType(uri);
            if (mime == null) mime = "video/mp4";
            long size = -1;
            try (AssetFileDescriptor fd = getContentResolver().openAssetFileDescriptor(uri, "r")) {
                if (fd != null) size = fd.getLength();
            } catch (Exception ignored) { }
            if (size < 0) size = querySize(uri);
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) throw new IOException("açılamadı");
            Map<String, String> h = new HashMap<>();
            h.put("Accept-Ranges", "bytes");
            h.put("Access-Control-Allow-Origin", ORIGIN.substring(0, ORIGIN.length() - 1));
            String range = null;
            if (reqHeaders != null) for (Map.Entry<String, String> e : reqHeaders.entrySet()) if ("range".equalsIgnoreCase(e.getKey())) range = e.getValue();
            if (range != null && size > 0 && range.startsWith("bytes=")) {
                String[] p = range.substring(6).split("-", 2);
                long start = p[0].isEmpty() ? 0 : Long.parseLong(p[0].trim());
                long end = p.length > 1 && !p[1].trim().isEmpty() ? Math.min(Long.parseLong(p[1].trim()), size - 1) : size - 1;
                if (start >= size) { in.close(); return new WebResourceResponse(mime, null, 416, "Range Not Satisfiable", h, null); }
                long skipped = 0;
                while (skipped < start) { long n = in.skip(start - skipped); if (n <= 0) break; skipped += n; }
                h.put("Content-Range", "bytes " + start + "-" + end + "/" + size);
                h.put("Content-Length", String.valueOf(end - start + 1));
                return new WebResourceResponse(mime, null, 206, "Partial Content", h, new Limited(in, end - start + 1));
            }
            if (size > 0) h.put("Content-Length", String.valueOf(size));
            return new WebResourceResponse(mime, null, 200, "OK", h, in);
        } catch (Exception e) {
            return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null);
        }
    }

    private static final class Limited extends FilterInputStream {
        private long left;
        Limited(InputStream in, long n) { super(in); left = n; }
        @Override public int read() throws IOException { if (left <= 0) return -1; int b = super.read(); if (b >= 0) left--; return b; }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int n = super.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }
    }

    long querySize(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst() && !c.isNull(0)) return c.getLong(0);
        } catch (Exception ignored) { }
        return -1;
    }

    String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        return uri.getLastPathSegment();
    }

    static String mediaUrl(String uri) { return ORIGIN + "media/v?u=" + Uri.encode(uri); }

    void emit(String event, String json) {
        final String js = "window.__native&&window.__native.emit('" + event + "'," + (json == null ? "null" : json) + ")";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }

    void toast(String text) {
        try { emit("toast", new JSONObject().put("text", text).toString()); } catch (JSONException ignored) { }
    }

    // ---------- Video seçme ----------
    void pickVideo() {
        runOnUiThread(() -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("video/*");
            try { startActivityForResult(i, REQ_VIDEO); }
            catch (ActivityNotFoundException e) { Toast.makeText(this, "Dosya seçici açılamadı", Toast.LENGTH_LONG).show(); }
        });
    }

    // ---------- Paylaşım ----------
    void share(String target, String uriStr, String text) {
        runOnUiThread(() -> {
            if (text != null && !text.isEmpty()) copy(text);
            String pkg = "instagram".equals(target) ? "com.instagram.android" : "youtube".equals(target) ? "com.google.android.youtube" : null;
            boolean installed = pkg != null && isInstalled(pkg);
            if (uriStr == null || uriStr.isEmpty()) {
                // video yok: uygulamayı aç (açıklama panoda)
                Intent launch = installed ? getPackageManager().getLaunchIntentForPackage(pkg) : null;
                if (launch != null) startActivity(launch);
                else toast("Paylaşmak için önce plana bir video ekleyin.");
                return;
            }
            Uri uri = Uri.parse(uriStr);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("video/*");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            if (text != null && !text.isEmpty()) send.putExtra(Intent.EXTRA_TEXT, text);
            send.setClipData(ClipData.newRawUri("video", uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            try {
                if (installed) { send.setPackage(pkg); startActivity(send); }
                else startActivity(Intent.createChooser(send, "Paylaş"));
            } catch (ActivityNotFoundException | SecurityException e) {
                try { startActivity(Intent.createChooser(send, "Paylaş")); }
                catch (Exception e2) { toast("Paylaşım açılamadı. Videoya erişim izni kalmamış olabilir; videoyu yeniden ekleyin."); }
            }
        });
    }

    private boolean isInstalled(String pkg) {
        try { getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    void copy(String text) {
        runOnUiThread(() -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("İçerik Koçu", text));
        });
    }

    void requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 30));
        }
    }

    synchronized String takeOpenPost() { String id = openPostId; openPostId = null; return id; }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String id = intent.getStringExtra(ReminderReceiver.EXTRA_POST);
        if (id != null) emit("openPost", JSONObject.quote(id));
    }

    // ---------- Dosya kaydetme ----------
    void saveText(String name, String mime, String content) {
        runOnUiThread(() -> {
            pendingText = content;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_TITLE, name);
            try { startActivityForResult(i, REQ_SAVE); }
            catch (ActivityNotFoundException e) { toast("Kaydetme ekranı açılamadı"); }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Uri u = resultCode == RESULT_OK && data != null ? data.getData() : null;
        if (requestCode == REQ_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(u == null ? null : new Uri[]{u});
            fileCallback = null;
        } else if (requestCode == REQ_VIDEO && u != null) {
            // planlı paylaşımlar için kalıcı okuma izni
            try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch (SecurityException ignored) { }
            try {
                JSONObject o = new JSONObject();
                o.put("uri", u.toString());
                o.put("url", mediaUrl(u.toString()));
                o.put("name", displayName(u));
                o.put("size", querySize(u));
                o.put("mime", getContentResolver().getType(u));
                emit("video", o.toString());
            } catch (JSONException ignored) { }
        } else if (requestCode == REQ_SAVE) {
            String text = pendingText;
            pendingText = null;
            if (u == null || text == null) return;
            try (OutputStream os = getContentResolver().openOutputStream(u)) {
                if (os == null) throw new IOException("hedef açılamadı");
                os.write(text.getBytes(StandardCharsets.UTF_8));
                emit("saved", new JSONObject().put("name", displayName(u)).toString());
            } catch (IOException | JSONException e) {
                toast("Kaydedilemedi: " + e.getMessage());
            }
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack(); else moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
