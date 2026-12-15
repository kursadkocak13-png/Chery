package com.kokpit.duvar;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.text.format.DateFormat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Kadran duvar kağıdını çizer. Duvar kağıdı servisi ve ayarlar önizlemesi aynı sınıfı kullanır. */
final class Renderer {
    static final String[] KEYS = {"okyanus", "kirmizi", "zumrut", "amber", "ametist", "buz"};
    static final String[] NAMES = {"Okyanus Mavisi", "Spor Kırmızı", "Zümrüt Yeşil", "Amber", "Ametist", "Buz Beyazı"};
    static final int[] COLORS = {0xFF35B8FF, 0xFFFF4D5E, 0xFF3DDC97, 0xFFFFB020, 0xFFA78BFA, 0xFFDFE7F5};
    static final int BG = 0xFF080C15;
    private static final int NEEDLE = 0xFFFF6A3D;
    private static final int LOW = 0xFFFF4D5E;
    private static final float A0 = 135f, SWEEP = 270f; // derece; açıklık altta
    private static final int TICKS = 80;
    private static final Locale TR = new Locale("tr");

    static int colorFor(String key) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return COLORS[i];
        return COLORS[0];
    }

    private int accent = COLORS[0];
    private Bitmap bg;
    private int bw, bh, bAccent;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("d MMMM EEEE", TR);

    void setAccent(int c) { accent = c; }

    private static int alpha(int color, float a) {
        return Color.argb(Math.round(Color.alpha(color) * a), Color.red(color), Color.green(color), Color.blue(color));
    }

    /** Değişmeyen katman (arka plan, ızgara, iz, gri çentikler, göbek) önbelleğe alınır. */
    private void buildBackground(int w, int h) {
        if (bg != null) bg.recycle();
        bg = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        bw = w; bh = h; bAccent = accent;
        Canvas c = new Canvas(bg);
        Geo g = new Geo(w, h);

        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        f.setShader(new RadialGradient(g.cx, g.cy, Math.max(w, h) * 0.8f,
                new int[]{0xFF111A2B, BG, 0xFF020305}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(new RadialGradient(g.cx, g.cy, Math.max(w, h) * 0.6f,
                alpha(accent, 0.16f), alpha(accent, 0f), Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(null);

        // Nokta ızgarası
        f.setColor(0x0BFFFFFF);
        float step = g.s * 0.039f, dot = Math.max(1f, g.s * 0.0015f);
        for (float y = step * 0.7f; y < h; y += step)
            for (float x = step * 0.7f; x < w; x += step) c.drawCircle(x, y, dot, f);

        Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeCap(Paint.Cap.ROUND);
        // Gösterge izi ve halkalar
        s.setColor(0x10FFFFFF);
        s.setStrokeWidth(g.arcW);
        oval.set(g.cx - g.r, g.cy - g.r, g.cx + g.r, g.cy + g.r);
        c.drawArc(oval, A0, SWEEP, false, s);
        s.setStrokeWidth(Math.max(1f, g.r * 0.005f));
        s.setColor(0x14FFFFFF);
        float ro = g.r * 1.12f;
        oval.set(g.cx - ro, g.cy - ro, g.cx + ro, g.cy + ro);
        c.drawArc(oval, A0, SWEEP, false, s);
        c.drawCircle(g.cx, g.cy, g.r * 0.62f, s);

        // Gri çentikler
        for (int i = 0; i <= TICKS; i++) tick(c, g, i, s, false);

        // 0 ve 100 etiketleri
        text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        text.setTextSize(g.r * 0.07f);
        text.setColor(0x80FFFFFF);
        double a0 = Math.toRadians(A0), a1 = Math.toRadians(A0 + SWEEP);
        float lr = g.r * 0.62f;
        c.drawText("0", g.cx + (float) Math.cos(a0) * lr, g.cy + (float) Math.sin(a0) * lr, text);
        c.drawText("100", g.cx + (float) Math.cos(a1) * lr, g.cy + (float) Math.sin(a1) * lr, text);
    }

    private void tick(Canvas c, Geo g, int i, Paint s, boolean lit) {
        double a = Math.toRadians(A0 + SWEEP * i / TICKS);
        boolean major = i % 10 == 0, mid = i % 5 == 0;
        float r1 = g.r * 0.913f, r2 = r1 - g.r * (major ? 0.097f : mid ? 0.059f : 0.035f);
        s.setStrokeWidth(g.r * (major ? 0.014f : mid ? 0.009f : 0.0055f));
        if (!lit) s.setColor(major ? 0x80FFFFFF : 0x38FFFFFF);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        c.drawLine(g.cx + cos * r1, g.cy + sin * r1, g.cx + cos * r2, g.cy + sin * r2, s);
    }

    /**
     * @param value   ibre konumu 0..1 (açılış animasyonu için pil değerinden farklı olabilir)
     * @param battery pil yüzdesi, bilinmiyorsa -1
     */
    void draw(Context ctx, Canvas c, int w, int h, float value, int battery, boolean charging) {
        if (bg == null || bw != w || bh != h || bAccent != accent) buildBackground(w, h);
        c.drawBitmap(bg, 0, 0, null);
        Geo g = new Geo(w, h);
        value = Math.max(0f, Math.min(1f, value));
        int col = (battery >= 0 && battery <= 15 && !charging) ? LOW : accent;

        // Değer yayı: geniş yarı saydam katmanlarla parlama
        Paint s = p;
        s.setShader(null);
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeCap(Paint.Cap.ROUND);
        oval.set(g.cx - g.r, g.cy - g.r, g.cx + g.r, g.cy + g.r);
        float sweep = SWEEP * value;
        if (sweep > 0.5f) {
            s.setColor(alpha(col, 0.10f)); s.setStrokeWidth(g.arcW * 2.6f);
            c.drawArc(oval, A0, sweep, false, s);
            s.setColor(alpha(col, 0.22f)); s.setStrokeWidth(g.arcW * 1.6f);
            c.drawArc(oval, A0, sweep, false, s);
            s.setShader(new LinearGradient(g.cx - g.r, g.cy + g.r, g.cx + g.r, g.cy - g.r,
                    alpha(col, 0.35f), col, Shader.TileMode.CLAMP));
            s.setStrokeWidth(g.arcW);
            c.drawArc(oval, A0, sweep, false, s);
            s.setShader(null);
        }
        // Yanan çentikler
        int lit = Math.round(TICKS * value);
        for (int i = 0; i <= lit; i++) {
            s.setColor(alpha(col, i % 10 == 0 ? 1f : 0.8f));
            tick(c, g, i, s, true);
        }

        // İbre
        double a = Math.toRadians(A0 + SWEEP * value);
        float cos = (float) Math.cos(a), sin = (float) Math.sin(a);
        float n1 = g.r * 0.45f, n2 = g.r * 0.86f;
        s.setColor(alpha(NEEDLE, 0.25f)); s.setStrokeWidth(g.r * 0.05f);
        c.drawLine(g.cx + cos * n1, g.cy + sin * n1, g.cx + cos * n2, g.cy + sin * n2, s);
        s.setShader(new LinearGradient(g.cx + cos * n1, g.cy + sin * n1, g.cx + cos * n2, g.cy + sin * n2,
                alpha(NEEDLE, 0f), NEEDLE, Shader.TileMode.CLAMP));
        s.setStrokeWidth(g.r * 0.022f);
        c.drawLine(g.cx + cos * n1, g.cy + sin * n1, g.cx + cos * n2, g.cy + sin * n2, s);
        s.setShader(null);

        // Göbek
        s.setStyle(Paint.Style.FILL);
        s.setShader(new RadialGradient(g.cx, g.cy, g.hub, 0xFF1A2436, 0xFF070A11, Shader.TileMode.CLAMP));
        c.drawCircle(g.cx, g.cy, g.hub, s);
        s.setShader(null);
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeWidth(Math.max(1.5f, g.r * 0.007f));
        s.setColor(alpha(col, 0.55f));
        c.drawCircle(g.cx, g.cy, g.hub, s);

        // Saat ve tarih
        Date now = new Date();
        String time = DateFormat.is24HourFormat(ctx)
                ? new SimpleDateFormat("HH:mm", TR).format(now)
                : new SimpleDateFormat("h:mm", TR).format(now);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        text.setTextSize(g.hub * 0.56f);
        text.setColor(0xFFF2F5FC);
        c.drawText(time, g.cx, g.cy + g.hub * 0.12f, text);
        text.setTypeface(Typeface.DEFAULT);
        text.setTextSize(g.hub * 0.13f);
        text.setColor(0x99C9D3EA);
        c.drawText(dateFmt.format(now), g.cx, g.cy + g.hub * 0.42f, text);

        // Pil: göstergenin alttaki açıklığında
        if (battery >= 0) {
            text.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            text.setTextSize(g.r * 0.15f);
            text.setColor(col);
            float by = g.cy + g.r * 0.92f;
            c.drawText("%" + battery, g.cx, by, text);
            text.setTypeface(Typeface.DEFAULT);
            text.setTextSize(g.r * 0.065f);
            text.setColor(0x99C9D3EA);
            c.drawText(charging ? "ŞARJ OLUYOR" : "PİL", g.cx, by + g.r * 0.11f, text);
        }
    }

    /** Yerleşim: dikey ekranda kadran biraz yukarıda, uygulama ikonlarına yer kalsın. */
    private static final class Geo {
        final float cx, cy, r, s, arcW, hub;

        Geo(int w, int h) {
            s = Math.min(w, h);
            cx = w / 2f;
            cy = h > w ? h * 0.40f : h * 0.5f;
            r = s * (h > w ? 0.40f : 0.36f);
            arcW = r * 0.066f;
            hub = r * 0.46f;
        }
    }
}
