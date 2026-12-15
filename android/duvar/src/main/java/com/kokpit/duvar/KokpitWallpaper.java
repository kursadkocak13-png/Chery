package com.kokpit.duvar;

import android.annotation.TargetApi;
import android.app.WallpaperColors;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;

/** Hareketli duvar kağıdı: ibre pil seviyesini gösterir; ortada saat ve tarih.
 *  Yalnızca dakika, pil veya ekran durumu değişince çizer; açılış animasyonu ~1,4 sn sürer. */
public class KokpitWallpaper extends WallpaperService {
    static final String PREFS = "duvar";
    static final String KEY_COLOR = "color";
    static final String KEY_ANIM = "anim";

    @Override
    public Engine onCreateEngine() { return new KokpitEngine(); }

    /** Açılış animasyonu: ibre sona kadar gider, sonra pil değerine iner (araç kontağı gibi). */
    static float sweepValue(long elapsed, float target) {
        if (elapsed < 0) return target;
        if (elapsed < 600) return ease(elapsed / 600f);
        if (elapsed < 1400) return 1f + (target - 1f) * ease((elapsed - 600) / 800f);
        return target;
    }

    private static float ease(float t) { return 1f - (1f - t) * (1f - t) * (1f - t); }

    private class KokpitEngine extends Engine implements SharedPreferences.OnSharedPreferenceChangeListener {
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final Renderer renderer = new Renderer();
        private SharedPreferences prefs;
        private boolean visible;
        private int width, height;
        private int battery = -1;
        private boolean charging;
        private long animStart = -1;
        private boolean firstShow = true;

        private final Runnable frame = this::drawFrame;

        private final BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                String act = intent.getAction();
                if (Intent.ACTION_BATTERY_CHANGED.equals(act)) readBattery(intent);
                if (Intent.ACTION_USER_PRESENT.equals(act)) startAnimation();
                if (visible) drawFrame();
            }
        };

        @Override
        public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
            prefs.registerOnSharedPreferenceChangeListener(this);
            renderer.setAccent(Renderer.colorFor(prefs.getString(KEY_COLOR, Renderer.KEYS[0])));
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_TIME_TICK);
            f.addAction(Intent.ACTION_TIME_CHANGED);
            f.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            f.addAction(Intent.ACTION_BATTERY_CHANGED);
            f.addAction(Intent.ACTION_USER_PRESENT);
            Intent sticky = Build.VERSION.SDK_INT >= 33
                    ? registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED)
                    : registerReceiver(receiver, f);
            if (sticky != null) readBattery(sticky);
        }

        private void readBattery(Intent i) {
            int level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level >= 0 && scale > 0) battery = Math.round(level * 100f / scale);
            int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
        }

        private void startAnimation() {
            if (!prefs.getBoolean(KEY_ANIM, true)) return;
            animStart = SystemClock.uptimeMillis();
        }

        @Override
        public void onVisibilityChanged(boolean v) {
            visible = v;
            if (v) {
                if (firstShow) { firstShow = false; startAnimation(); }
                drawFrame();
            } else {
                handler.removeCallbacks(frame);
            }
        }

        @Override
        public void onSurfaceChanged(SurfaceHolder holder, int format, int w, int h) {
            super.onSurfaceChanged(holder, format, w, h);
            width = w;
            height = h;
            drawFrame();
        }

        @Override
        public void onSurfaceDestroyed(SurfaceHolder holder) {
            visible = false;
            handler.removeCallbacks(frame);
            super.onSurfaceDestroyed(holder);
        }

        @Override
        public void onDestroy() {
            handler.removeCallbacks(frame);
            try { unregisterReceiver(receiver); } catch (IllegalArgumentException ignored) { }
            prefs.unregisterOnSharedPreferenceChangeListener(this);
            super.onDestroy();
        }

        @Override
        public void onSharedPreferenceChanged(SharedPreferences sp, String key) {
            renderer.setAccent(Renderer.colorFor(sp.getString(KEY_COLOR, Renderer.KEYS[0])));
            if (Build.VERSION.SDK_INT >= 27) notifyColorsChanged();
            if (visible) drawFrame();
        }

        /** Android 12+ "Material You": sistem renkleri seçilen renge uyar. */
        @Override
        @TargetApi(27)
        public WallpaperColors onComputeColors() {
            int accent = Renderer.colorFor(prefs == null ? null : prefs.getString(KEY_COLOR, Renderer.KEYS[0]));
            if (Build.VERSION.SDK_INT >= 31) {
                return new WallpaperColors(Color.valueOf(accent), Color.valueOf(Renderer.BG), null,
                        WallpaperColors.HINT_SUPPORTS_DARK_THEME);
            }
            return new WallpaperColors(Color.valueOf(accent), Color.valueOf(Renderer.BG), null);
        }

        private void drawFrame() {
            handler.removeCallbacks(frame);
            if (width == 0 || height == 0) return;
            SurfaceHolder holder = getSurfaceHolder();
            float target = battery < 0 ? 0.75f : battery / 100f;
            long elapsed = animStart < 0 ? -1 : SystemClock.uptimeMillis() - animStart;
            boolean animating = elapsed >= 0 && elapsed < 1400;
            if (!animating) animStart = -1;
            Canvas c = null;
            try {
                c = holder.lockHardwareCanvas();
                if (c != null) renderer.draw(KokpitWallpaper.this, c, width, height, sweepValue(elapsed, target), battery, charging);
            } catch (IllegalStateException | IllegalArgumentException ignored) {
                // yüzey o anda kullanılamıyor
            } finally {
                if (c != null) {
                    try { holder.unlockCanvasAndPost(c); } catch (IllegalStateException ignored) { }
                }
            }
            if (animating && visible) handler.postDelayed(frame, 16);
        }
    }
}
