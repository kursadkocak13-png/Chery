package com.kocak.drive;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Uygulama içi YouTube / web: araçta YouTube uygulaması yoksa youtube.com burada açılır.
 * Güvenlik: araç hareket halindeyken görüntü kapatılır, ses devam eder.
 */
public class WebApp extends Activity {
    private WebView web;
    private FrameLayout root;
    private View full;                 // tam ekran video görünümü
    private WebChromeClient.CustomViewCallback fullCb;
    private TextView lock;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean moving;
    private long slowSince;

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            double sp = Math.max(Drive.kmh, Obd.kmh);
            long now = System.currentTimeMillis();
            if (sp >= 8) { moving = true; slowSince = 0; }
            else if (moving) { if (slowSince == 0) slowSince = now; if (now - slowSince > 3000) moving = false; }
            lock.setVisibility(moving ? View.VISIBLE : View.GONE);
            h.postDelayed(this, 500);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);   // YouTube oturumu kalsın
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String sc = r.getUrl().getScheme();
                if ("http".equals(sc) || "https".equals(sc)) return false;
                // intent:// vnd.youtube: gibi bağlantıları sayfada tut (uygulama yoksa hata vermesin)
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) { }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onShowCustomView(View v, CustomViewCallback cb) {
                if (full != null) { cb.onCustomViewHidden(); return; }
                full = v; fullCb = cb;
                root.addView(v, root.indexOfChild(lock), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                web.setVisibility(View.GONE);
            }
            @Override public void onHideCustomView() { exitFull(); }
        });
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        lock = new TextView(this);
        lock.setBackgroundColor(Color.BLACK);
        lock.setTextColor(Color.WHITE);
        lock.setTextSize(26);
        lock.setGravity(Gravity.CENTER);
        lock.setText("🚗\n\nSürüş sırasında görüntü kapalı\nSes devam ediyor — durduğunuzda görüntü geri gelir");
        lock.setVisibility(View.GONE);
        lock.setClickable(true);   // kilit varken dokunuşlar alttaki sayfaya geçmesin
        root.addView(lock, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);

        Uri u = getIntent().getData();
        web.loadUrl(u == null ? "https://m.youtube.com/" : u.toString());
        h.post(watch);
    }

    private void exitFull() {
        if (full == null) return;
        root.removeView(full); full = null;
        web.setVisibility(View.VISIBLE);
        if (fullCb != null) fullCb.onCustomViewHidden();
        fullCb = null;
    }

    @Override
    public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK) {
            if (full != null) { exitFull(); return true; }
            if (web.canGoBack()) { web.goBack(); return true; }
        }
        return super.onKeyDown(code, e);
    }

    @Override protected void onDestroy() { h.removeCallbacks(watch); web.destroy(); super.onDestroy(); }
}
