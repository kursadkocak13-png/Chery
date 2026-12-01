package com.kokpit.seslendir;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.WindowInsets;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** WebView arayüzü (assets/www) + cihazın ses motoru. */
public class MainActivity extends Activity {

    private static final int REQ_FILE = 10;
    private static final int REQ_EXPORT = 11;

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private File pendingExport;
    private String sharedText;
    Speaker speaker;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        speaker = new Speaker(this);
        sharedText = extractText(getIntent());

        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.bg));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        // Yapay zekâ sesleri, cümleler arka arkaya gelirken dokunma beklemeden çalınabilmeli
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new WebBridge(this), "Android");
        web.setWebViewClient(new WebViewClient());
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                        "text/plain", "application/pdf",
                        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"});
                try {
                    startActivityForResult(Intent.createChooser(i, "Belge seç (TXT, PDF, Word)"), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });

        // Android 15+ uygulamayı kenardan kenara çizer: sistem çubukları ve klavye kadar boşluk bırak
        web.setOnApplyWindowInsetsListener((v, insets) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                l = i.left; t = i.top; r = i.right; b = i.bottom;
            } else {
                l = legacyInset(insets, 0); t = legacyInset(insets, 1); r = legacyInset(insets, 2); b = legacyInset(insets, 3);
            }
            v.setPadding(l, t, r, b);
            return insets;
        });

        setContentView(web);
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl("file:///android_asset/www/index.html");
    }

    @SuppressWarnings("deprecation")
    private static int legacyInset(WindowInsets in, int side) {
        switch (side) {
            case 0: return in.getSystemWindowInsetLeft();
            case 1: return in.getSystemWindowInsetTop();
            case 2: return in.getSystemWindowInsetRight();
            default: return in.getSystemWindowInsetBottom();
        }
    }

    /** JavaScript tarafına olay gönderir: window.__native.emit(ad, json) */
    void emit(String event, String json) {
        final String js = "window.__native&&window.__native.emit('" + event + "'," + (json == null ? "null" : json) + ")";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }

    // ---------- Paylaşılan metin ----------
    private static String extractText(Intent i) {
        if (i == null) return null;
        CharSequence t = null;
        if (Intent.ACTION_SEND.equals(i.getAction())) t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        else if (Intent.ACTION_PROCESS_TEXT.equals(i.getAction())) t = i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT);
        return t == null ? null : t.toString();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String t = extractText(intent);
        if (t != null) emit("sharedText", JSONObject.quote(t));
    }

    synchronized String takeSharedText() {
        String t = sharedText;
        sharedText = null;
        return t == null ? "null" : JSONObject.quote(t);
    }

    // ---------- Ses dosyasını kaydet ----------
    void chooseExportTarget(File file, String ext, String mime) {
        runOnUiThread(() -> {
            pendingExport = file;
            String name = "seslendirme-" + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(new Date()) + "." + ext;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_TITLE, name);
            try {
                startActivityForResult(i, REQ_EXPORT);
                speaker.exportState("choose", null);
            } catch (ActivityNotFoundException e) {
                speaker.exportState("error", "Dosya kaydetme ekranı açılamadı");
            }
        });
    }

    private void writeExport(Uri uri) {
        final File src = pendingExport;
        pendingExport = null;
        new Thread(() -> {
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = getContentResolver().openOutputStream(uri)) {
                if (out == null) throw new IOException("hedef açılamadı");
                byte[] buf = new byte[1 << 16];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                speaker.exportState("saved", displayName(uri));
            } catch (IOException e) {
                speaker.exportState("error", "Kaydedilemedi (" + e.getMessage() + ")");
            } finally {
                //noinspection ResultOfMethodCallIgnored
                src.delete();
            }
        }, "save").start();
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        return uri.getLastPathSegment();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE && fileCallback != null) {
            Uri u = resultCode == RESULT_OK && data != null ? data.getData() : null;
            fileCallback.onReceiveValue(u == null ? null : new Uri[]{u});
            fileCallback = null;
        } else if (requestCode == REQ_EXPORT) {
            if (resultCode == RESULT_OK && data != null && data.getData() != null && pendingExport != null) {
                writeExport(data.getData());
            } else {
                if (pendingExport != null) //noinspection ResultOfMethodCallIgnored
                    pendingExport.delete();
                pendingExport = null;
                speaker.exportState("cancelled", null);
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        // Arka plana al, okuma devam etsin
        moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        speaker.shutdown();
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    void openSettings(String action) {
        runOnUiThread(() -> {
            try {
                startActivity(new Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException e) {
                try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
                catch (ActivityNotFoundException ignored) { }
            }
        });
    }
}
