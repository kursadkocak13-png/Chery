package com.kokpit.borsa;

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
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Borsa Asistanı: arayüz WebView içinde (assets/www); veri ve dosya işlemleri yerel köprüde. */
public class MainActivity extends Activity {
    private static final int REQ_FILE = 10;
    private static final int REQ_SAVE = 11;

    private WebView web;
    private ValueCallback<Uri[]> fileCallback;
    private String pendingText;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.bg));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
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
                i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/csv", "text/comma-separated-values", "text/plain", "application/vnd.ms-excel"});
                try {
                    startActivityForResult(Intent.createChooser(i, "CSV dosyası seç"), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCallback = null;
                    return false;
                }
                return true;
            }
        });
        // Android 15+ kenardan kenara çizer: sistem çubukları ve klavye kadar boşluk bırak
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
        if (savedInstanceState != null) web.restoreState(savedInstanceState);
        else web.loadUrl("file:///android_asset/www/index.html");
    }

    void emit(String event, String json) {
        final String js = "window.__native&&window.__native.emit('" + event + "'," + (json == null ? "null" : json) + ")";
        runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
    }

    /** Metni kullanıcının seçtiği yere kaydet (CSV dışa aktarma) */
    void saveText(String name, String mime, String content) {
        runOnUiThread(() -> {
            pendingText = content;
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType(mime);
            i.putExtra(Intent.EXTRA_TITLE, name);
            try { startActivityForResult(i, REQ_SAVE); }
            catch (ActivityNotFoundException e) { Toast.makeText(this, "Kaydetme ekranı açılamadı", Toast.LENGTH_LONG).show(); }
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Uri u = resultCode == RESULT_OK && data != null ? data.getData() : null;
        if (requestCode == REQ_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(u == null ? null : new Uri[]{u});
            fileCallback = null;
        } else if (requestCode == REQ_SAVE) {
            final String text = pendingText;
            pendingText = null;
            if (u == null || text == null) return;
            try (OutputStream os = getContentResolver().openOutputStream(u)) {
                if (os == null) throw new IOException("hedef açılamadı");
                os.write(text.getBytes(StandardCharsets.UTF_8));
                JSONObject o = new JSONObject();
                o.put("name", displayName(u));
                emit("saved", o.toString());
            } catch (IOException | JSONException e) {
                Toast.makeText(this, "Kaydedilemedi: " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private String displayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) return c.getString(0);
        } catch (Exception ignored) { }
        return uri.getLastPathSegment();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        web.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }
}
