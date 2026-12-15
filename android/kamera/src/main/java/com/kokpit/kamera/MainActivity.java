package com.kokpit.kamera;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Base64;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

/** Arayüz https://app.local/ adresinden sunulur (assets/www): kurulum (index.html) ve izleme (izle.html). */
public class MainActivity extends Activity {
    private static final String HOST = "app.local";
    private static final int REQ_PERMS = 40;

    private WebView web;
    private SharedPreferences prefs;

    static String formatId(String id) {
        if (id == null) return "";
        return id.replaceAll("(\\d{3})(?=\\d)", "$1 ");
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(CameraService.PREFS, MODE_PRIVATE);
        if (!prefs.contains("id")) prefs.edit().putString("id", Crypto.newId()).apply();

        web = new WebView(this);
        web.setBackgroundColor(0xFF0B0F17);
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
                String path = u.getPath() == null || u.getPath().equals("/") ? "/index.html" : u.getPath();
                try {
                    InputStream in = getAssets().open("www" + path.replace("..", ""));
                    String mime = path.endsWith(".html") ? "text/html" : path.endsWith(".css") ? "text/css" : path.endsWith(".js") ? "application/javascript" : "application/octet-stream";
                    return new WebResourceResponse(mime, "utf-8", in);
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null);
                }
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
                @SuppressWarnings("deprecation") int b = insets.getSystemWindowInsetBottom();
                v.setPadding(0, t, 0, b);
            }
            return insets;
        });
        setContentView(web);
        web.loadUrl("https://" + HOST + "/index.html");
    }

    private void emit(String event, String json) {
        final String js = "window.__native&&window.__native.emit('" + event + "'," + (json == null ? "null" : json) + ")";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }

    private boolean has(String perm) { return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED; }

    private String[] missingPerms() {
        List<String> l = new ArrayList<>();
        if (!has(Manifest.permission.CAMERA)) l.add(Manifest.permission.CAMERA);
        if (prefs.getBoolean("audio", true) && !has(Manifest.permission.RECORD_AUDIO)) l.add(Manifest.permission.RECORD_AUDIO);
        if (Build.VERSION.SDK_INT >= 33 && !has(Manifest.permission.POST_NOTIFICATIONS)) l.add(Manifest.permission.POST_NOTIFICATIONS);
        if (prefs.getBoolean("location", false) && !has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            l.add(Manifest.permission.ACCESS_FINE_LOCATION);
            l.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        return l.toArray(new String[0]);
    }

    private void startCamera() {
        String[] miss = missingPerms();
        if (miss.length > 0) { requestPermissions(miss, REQ_PERMS); return; }
        Intent i = new Intent(this, CameraService.class);
        startForegroundService(i);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMS) return;
        if (!has(Manifest.permission.CAMERA)) { emit("error", JSONObject.quote("Kamera izni verilmeden çalışamaz. Ayarlar → Uygulamalar → Uzak Göz → İzinler bölümünden açabilirsiniz.")); return; }
        if (prefs.getBoolean("audio", true) && !has(Manifest.permission.RECORD_AUDIO)) {
            prefs.edit().putBoolean("audio", false).apply();
            emit("error", JSONObject.quote("Mikrofon izni verilmedi: yalnızca görüntü yayınlanacak."));
        }
        if (prefs.getBoolean("location", false) && !has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            prefs.edit().putBoolean("location", false).apply();
            emit("error", JSONObject.quote(has(Manifest.permission.ACCESS_COARSE_LOCATION)
                    ? "Konum paylaşımı için \"Tam konum\" izni gerekli; konum kapatıldı."
                    : "Konum izni verilmedi: konum paylaşılmayacak."));
        }
        startForegroundService(new Intent(this, CameraService.class));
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

    /** JavaScript'ten window.Android.* */
    private class Bridge {
        @JavascriptInterface
        public String state() {
            try {
                PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                JSONObject o = new JSONObject();
                o.put("id", prefs.getString("id", ""));
                o.put("hasKey", prefs.contains("key"));
                o.put("running", CameraService.running);
                o.put("online", CameraService.signalOnline);
                o.put("viewers", CameraService.viewerCount);
                o.put("error", CameraService.lastError);
                o.put("bad", CameraService.badAttempts);
                o.put("audio", prefs.getBoolean("audio", true));
                o.put("facing", prefs.getString("facing", "back"));
                o.put("quality", prefs.getInt("quality", 720));
                o.put("ntfy", prefs.getString("ntfy", "https://ntfy.sh"));
                o.put("turnUrl", prefs.getString("turnUrl", ""));
                o.put("turnUser", prefs.getString("turnUser", ""));
                o.put("camPerm", has(Manifest.permission.CAMERA));
                o.put("micPerm", has(Manifest.permission.RECORD_AUDIO));
                o.put("location", prefs.getBoolean("location", false));
                o.put("locPerm", has(Manifest.permission.ACCESS_FINE_LOCATION));
                o.put("batteryFree", pm != null && pm.isIgnoringBatteryOptimizations(getPackageName()));
                return o.toString();
            } catch (Exception e) { return "{}"; }
        }

        /** Şifreden anahtar türet (PBKDF2 birkaç saniye sürebilir) → "keyReady" olayı */
        @JavascriptInterface
        public void setPassword(String password) {
            new Thread(() -> {
                String id = prefs.getString("id", "");
                byte[] k = Crypto.deriveKey(id, password);
                prefs.edit().putString("key", Base64.encodeToString(k, Base64.NO_WRAP)).apply();
                emit("keyReady", "true");
                if (CameraService.running) restartService();
            }, "anahtar").start();
        }

        @JavascriptInterface
        public void newId() {
            boolean wasRunning = CameraService.running;
            if (wasRunning) stopService(new Intent(MainActivity.this, CameraService.class));
            // anahtar kimliğe bağlı: yeni kimlikte şifre yeniden girilmeli
            prefs.edit().putString("id", Crypto.newId()).remove("key").apply();
        }

        @JavascriptInterface public void start() { runOnUiThread(MainActivity.this::startCamera); }

        @JavascriptInterface public void stop() { stopService(new Intent(MainActivity.this, CameraService.class)); }

        @JavascriptInterface
        public void setOption(String name, String value) {
            SharedPreferences.Editor e = prefs.edit();
            switch (name) {
                case "audio": e.putBoolean("audio", "true".equals(value)); break;
                case "location": e.putBoolean("location", "true".equals(value)); break;
                case "facing": e.putString("facing", "front".equals(value) ? "front" : "back"); break;
                case "quality": try { e.putInt("quality", Integer.parseInt(value)); } catch (NumberFormatException ignored) { } break;
                case "ntfy": if (value.startsWith("https://")) e.putString("ntfy", value.replaceAll("/+$", "")); break;
                case "turnUrl": case "turnUser": case "turnPass": e.putString(name, value.trim()); break;
                default: return;
            }
            e.apply();
            if (CameraService.running && !"facing".equals(name) && !"quality".equals(name)) restartService();
        }

        @JavascriptInterface
        public void batteryExemption() {
            runOnUiThread(() -> {
                @SuppressLint("BatteryLife")
                Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()));
                try { startActivity(i); }
                catch (ActivityNotFoundException e) {
                    try { startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)); } catch (ActivityNotFoundException ignored) { }
                }
            });
        }

        @JavascriptInterface
        public void shareId() {
            runOnUiThread(() -> {
                Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, "Uzak Göz kamera ID: " + formatId(prefs.getString("id", "")) + "\n(Şifreyi ayrıca söyleyeceğim.)");
                startActivity(Intent.createChooser(i, "Kamera ID'sini paylaş"));
            });
        }

        @JavascriptInterface
        public void saveImage(String name, String b64) {
            new Thread(() -> {
                try {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                    v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                    if (Build.VERSION.SDK_INT >= 29) v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Uzak Göz");
                    Uri u = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                    if (u == null) throw new IOException("kayıt yeri yok");
                    try (OutputStream os = getContentResolver().openOutputStream(u)) {
                        if (os == null) throw new IOException("yazılamadı");
                        os.write(Base64.decode(b64, Base64.DEFAULT));
                    }
                    emit("toast", JSONObject.quote("Fotoğraf Galeri'ye kaydedildi"));
                } catch (Exception e) {
                    emit("toast", JSONObject.quote("Fotoğraf kaydedilemedi"));
                }
            }, "foto").start();
        }

        @JavascriptInterface
        public void alarm() {
            Vibrator vb = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vb != null && vb.hasVibrator()) vb.vibrate(VibrationEffect.createWaveform(new long[]{0, 400, 200, 400}, -1));
        }
    }

    private void restartService() {
        runOnUiThread(() -> {
            stopService(new Intent(this, CameraService.class));
            web.postDelayed(this::startCamera, 800);
        });
    }
}
