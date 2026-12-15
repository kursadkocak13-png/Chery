package com.kocak.drive;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

/** Ana ekran: uygulamalar, video, gösterge yönetimi, APK yükleyici, sistem tarama */
public class MainActivity extends Activity {
    static final int REQ_VIDEO = 20, REQ_APK = 21, REQ_PERM = 22;

    WebView web;
    Drive drive;
    Cluster cluster;
    MediaWatcher media;
    Obd obd;
    private android.speech.tts.TextToSpeech tts;
    private boolean ttsOk;
    static final int REQ_BT = 23;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        drive = new Drive(this);
        cluster = new Cluster(this);
        media = new MediaWatcher(this);
        obd = new Obd(this);
        web = new WebView(this);
        web.setBackgroundColor(0xFF05070C);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(this), "Android");
        web.setWebViewClient(new Server(this, () -> Hub.replay(web)));
        web.setWebChromeClient(new WebChromeClient());
        setContentView(web);
        Hub.add(web);
        hideBars();
        web.loadUrl("https://" + Server.HOST + "/index.html");
        askLocation();
        web.postDelayed(() -> cluster.restore(), 1500);
        if (btReady()) obd.restore();
        tts = new android.speech.tts.TextToSpeech(this, st -> {
            ttsOk = st == android.speech.tts.TextToSpeech.SUCCESS;
            if (ttsOk) tts.setLanguage(new java.util.Locale("tr", "TR"));
        });
    }

    void askLocation() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) drive.start();
        else requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_PERM);
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] p, int[] r) {
        super.onRequestPermissionsResult(rc, p, r);
        if (rc == REQ_PERM && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) drive.start();
        if (rc == REQ_BT) Hub.emit("btPerm", "true");
    }

    /** Android 12+ için Bluetooth bağlantı izni */
    boolean btReady() {
        if (Build.VERSION.SDK_INT < 31) return true;
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) return true;
        runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_BT));
        return false;
    }

    /** Sesli yön tarifi */
    void speak(String t) { if (ttsOk && t != null) tts.speak(t, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "nav"); }

    void pick(int req, String mime, boolean multi) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime);
        if (req == REQ_APK) i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/vnd.android.package-archive", "application/octet-stream", "application/zip"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multi);
        try { startActivityForResult(i, req); }
        catch (Exception e) { Hub.emit("toast", JSONObject.quote("Dosya seçici bulunamadı")); }
    }

    @Override
    protected void onActivityResult(int rc, int res, Intent data) {
        super.onActivityResult(rc, res, data);
        if (res != RESULT_OK || data == null) return;
        java.util.List<Uri> us = new java.util.ArrayList<>();
        if (data.getClipData() != null) for (int i = 0; i < data.getClipData().getItemCount(); i++) us.add(data.getClipData().getItemAt(i).getUri());
        else if (data.getData() != null) us.add(data.getData());
        try {
            if (rc == REQ_VIDEO) {
                JSONArray a = new JSONArray();
                for (Uri u : us) {
                    try { getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) { }
                    a.put(new JSONObject().put("uri", u.toString()).put("url", Server.register(u.toString())).put("name", name(u)));
                }
                Hub.emit("videos", a.toString());
            } else if (rc == REQ_APK) {
                for (Uri u : us) Installer.install(this, u, name(u));
            }
        } catch (Exception ignored) { }
    }

    String name(Uri u) {
        try (android.database.Cursor c = getContentResolver().query(u, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) { }
        return u.getLastPathSegment();
    }

    @Override protected void onResume() { super.onResume(); hideBars(); media.start(); Hub.emit("resume", null); }

    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK) { web.evaluateJavascript("window.__back&&window.__back()", null); return true; }
        return super.onKeyDown(code, e);
    }

    @Override
    protected void onDestroy() {
        drive.stop(); media.stop(); cluster.destroy(); obd.disconnect();
        if (tts != null) tts.shutdown();
        Hub.remove(web); web.destroy();
        super.onDestroy();
    }

    @SuppressWarnings("deprecation")
    void hideBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) { c.hide(WindowInsets.Type.statusBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }
}
