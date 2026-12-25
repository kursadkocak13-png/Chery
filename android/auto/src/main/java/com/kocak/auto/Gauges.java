package com.kocak.auto;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.DashPathEffect;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Android Auto ekranındaki kadranlar. Koçak Drive (araç uygulaması) temalarının Canvas karşılığı:
 * yüzey, ibre, çentik, yazı ve renk temaya göre; renk ve tepki sürüş moduna göre değişir.
 */
final class Gauges {
    static final class Theme {
        final String id, name, face, arc, needle, tick, layout; final int font; final Integer col; final boolean mono;
        /** harita tonu (0 = tonsuz), ton gücü ve 3B eğim açısı */
        final int tint; final float tintS, tilt;
        Theme(String id, String name, String face, String arc, String needle, int font, String tick, Integer col, boolean mono, String layout, int tint, float tintS, float tilt) {
            this.id = id; this.name = name; this.face = face; this.arc = arc; this.needle = needle; this.font = font; this.tick = tick; this.col = col; this.mono = mono;
            this.layout = layout; this.tint = tint; this.tintS = tintS; this.tilt = tilt;
        }
    }

    static final Theme[] THEMES = {
        new Theme("neon", "Neon", "glass", "glow", null, 200, "line", null, false, "dial", 0xFF00C8FF, .35f, 48),
        new Theme("spor", "Karbon Spor", "carbon", "solid", "sport", 800, "line", 0xFFFF2D4A, false, "dial", 0xFFFF4A5A, .22f, 50),
        new Theme("klasik", "Krom Klasik", "chrome", "thin", "classic", 300, "line", null, false, "dial", 0, 0, 42),
        new Theme("luks", "Lüks", "lux", "thin", "thin", 300, "fine", 0xFFD9B46A, false, "dial", 0xFFE0B870, .45f, 44),
        new Theme("retro", "Retro", "retro", "seg", null, 700, "none", 0xFFFFB020, true, "dial", 0xFFFFA020, .8f, 40),
        new Theme("hud", "HUD", "hud", "seg", null, 300, "dash", 0xFF3CF2FF, false, "dial", 0xFF30E8FF, .6f, 52),
        new Theme("gece", "Gece Mavisi", "night", "glow", "thin", 200, "line", 0xFF6AA8FF, false, "dial", 0xFF4A7CFF, .55f, 46),
        new Theme("pist", "Pist", "carbon", "seg", null, 800, "line", 0xFFFF7A1A, false, "pist", 0xFFFF8A3A, .18f, 50),
        new Theme("minimal", "Minimal", "minimal", "thin", null, 200, "line", null, false, "minimal", 0, 0, 40),
        new Theme("harita", "Harita", "glass", "glow", null, 700, "line", null, false, "map", 0xFF5AA0FF, .25f, 58),
    };
    static Theme theme(String id) { for (Theme t : THEMES) if (t.id.equals(id)) return t; return THEMES[0]; }

    static int modeColor(String mode) { return mode.equals("eco") ? 0xFF2FD189 : mode.equals("sport") ? 0xFFFF2D4A : 0; }
    static String modeName(String mode) { return mode.equals("eco") ? "ECO" : mode.equals("sport") ? "SPORT" : "NORMAL"; }

    /** Bir karede çizilecek değerler */
    static final class Frame {
        double v, rpm, accel, coolant = Double.NaN, fuel = Double.NaN, cons = Double.NaN, avg = Double.NaN, range = Double.NaN, ambient = Double.NaN, trip, limit = 120;
        boolean noSpeed, rpmReal, demo; String consUnit = "L/100 km", road = ""; int gear;
        double volt = Double.NaN, boost = Double.NaN, load = Double.NaN;
        boolean mil, lowVolt; int dtc;
    }

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();
    private final Path path = new Path();
    private Theme t = THEMES[0];
    private String mode = "normal";
    private int ac = 0xFF00E0FF;
    private Shader carbon;

    Gauges() { tp.setTextAlign(Paint.Align.CENTER); }

    void setup(String themeId, String m) {
        t = theme(themeId); mode = m;
        int mc = modeColor(m);
        ac = mc != 0 ? mc : t.col != null ? t.col : 0xFF00E0FF;
    }
    int accent() { return ac; }
    Theme current() { return t; }

    // ---------- yardımcılar
    private static int a(int c, float alpha) { return (Math.round(alpha * 255) << 24) | (c & 0xFFFFFF); }
    private static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }
    private static float ang(double f, boolean mirror) { return (float) (mirror ? 135 + 270 - 270 * f : 135 + 270 * f); }
    static String num(double v, int d) { return String.format(Locale.ROOT, "%." + d + "f", v).replace('.', ','); }

    private Typeface face(int w) {
        if (t.mono) return Typeface.create(Typeface.MONOSPACE, w >= 600 ? Typeface.BOLD : Typeface.NORMAL);
        if (w <= 300) return Typeface.create("sans-serif-light", Typeface.NORMAL);
        if (w <= 500) return Typeface.create("sans-serif", Typeface.NORMAL);
        if (w <= 650) return Typeface.create("sans-serif-medium", Typeface.NORMAL);
        if (w <= 800) return Typeface.create("sans-serif", Typeface.BOLD);
        return Typeface.create("sans-serif-black", Typeface.NORMAL);
    }

    void text(Canvas c, String s, float x, float y, float px, int col, int w, Paint.Align al) {
        tp.setTypeface(face(w)); tp.setTextSize(px); tp.setColor(col); tp.setTextAlign(al);
        Paint.FontMetrics fm = tp.getFontMetrics();
        c.drawText(s, x, y - (fm.ascent + fm.descent) / 2, tp);
    }
    void text(Canvas c, String s, float x, float y, float px, int col, int w) { text(c, s, x, y, px, col, w, Paint.Align.CENTER); }

    private void stroke(float w, int col) { p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(w); p.setColor(col); p.setStrokeCap(Paint.Cap.ROUND); }
    private void fill(int col) { p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.FILL); p.setColor(col); }
    private void arc(Canvas c, float cx, float cy, float r, float a0, float sweep) { rf.set(cx - r, cy - r, cx + r, cy + r); c.drawArc(rf, a0, sweep, false, p); }

    private Shader carbonShader() {
        if (carbon != null) return carbon;
        Bitmap b = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888);
        Canvas x = new Canvas(b);
        Paint q = new Paint();
        x.drawColor(0xFF0B0C0E);
        q.setShader(new LinearGradient(0, 0, 6, 6, 0xFF24272C, 0xFF111316, Shader.TileMode.CLAMP));
        x.drawRect(0, 0, 6, 6, q); x.drawRect(6, 6, 12, 12, q);
        q.setShader(new LinearGradient(6, 0, 12, 6, 0xFF15171A, 0xFF2A2D33, Shader.TileMode.CLAMP));
        x.drawRect(6, 0, 12, 6, q); x.drawRect(0, 6, 6, 12, q);
        return carbon = new BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
    }

    // ---------- kadran yüzeyi (haritanın üstünde yarı saydam)
    private void faceBg(Canvas c, float cx, float cy, float r) {
        switch (t.face) {
            case "carbon":
                fill(Color.BLACK); p.setShader(carbonShader()); p.setAlpha(230); c.drawCircle(cx, cy, r * 1.06f, p);
                fill(Color.BLACK); p.setShader(new RadialGradient(cx, cy - r * .4f, r * 1.1f, 0x14FFFFFF, 0x80000000, Shader.TileMode.CLAMP)); c.drawCircle(cx, cy, r * 1.06f, p);
                stroke(r * .012f, a(ac, .8f)); p.setPathEffect(new DashPathEffect(new float[]{r * .03f, r * .025f}, 0)); c.drawCircle(cx, cy, r * 1.03f, p);
                break;
            case "chrome":
                fill(Color.BLACK); p.setShader(new RadialGradient(cx, cy, r, 0xE612141A, 0xBF040508, Shader.TileMode.CLAMP)); c.drawCircle(cx, cy, r * 1.02f, p);
                stroke(r * .07f, 0); p.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                        new int[]{0xFFF4F6F8, 0xFF6C727C, 0xFFE6E9EE, 0xFF4A4F57, 0xFFC9CED6}, new float[]{0, .3f, .5f, .72f, 1}, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, r * 1.06f, p);
                break;
            case "lux":
                fill(Color.BLACK); p.setShader(new RadialGradient(cx, cy, r * 1.05f, 0xD916110A, 0x8C060503, Shader.TileMode.CLAMP)); c.drawCircle(cx, cy, r * 1.05f, p);
                stroke(2.5f, a(0xD9B46A, .9f)); c.drawCircle(cx, cy, r * 1.05f, p);
                stroke(1.2f, a(0xD9B46A, .45f)); c.drawCircle(cx, cy, r, p);
                break;
            case "retro":
                fill(0xD1080500); rf.set(cx - r * 1.08f, cy - r * 1.02f, cx + r * 1.08f, cy + r * .98f); c.drawRoundRect(rf, r * .12f, r * .12f, p);
                stroke(2, a(ac, .35f)); c.drawRoundRect(rf, r * .12f, r * .12f, p);
                fill(a(ac, .07f)); for (float y = cy - r; y < cy + r * .96f; y += 4) c.drawRect(cx - r * 1.05f, y, cx + r * 1.05f, y + 1, p);
                break;
            case "hud":
                path.reset();
                for (int i = 0; i < 6; i++) { double an = Math.toRadians(60 * i + 30); float x = cx + (float) Math.cos(an) * r * 1.1f, y = cy + (float) Math.sin(an) * r * 1.1f; if (i == 0) path.moveTo(x, y); else path.lineTo(x, y); }
                path.close();
                fill(0x8C000E14); c.drawPath(path, p);
                stroke(1.8f, a(ac, .55f)); c.drawPath(path, p);
                stroke(1.5f, a(ac, .35f)); p.setPathEffect(new DashPathEffect(new float[]{2, 6}, 0)); c.drawCircle(cx, cy, r * .62f, p);
                break;
            case "night":
                fill(Color.BLACK); p.setShader(new RadialGradient(cx, cy - r * .3f, r * 1.1f, 0xD9121E40, 0x80030610, Shader.TileMode.CLAMP)); c.drawCircle(cx, cy, r * 1.08f, p);
                stroke(2, a(ac, .4f)); p.setShadowLayer(r * .15f, 0, 0, ac); c.drawCircle(cx, cy, r * 1.08f, p);
                break;
            default: // cam (neon)
                fill(Color.BLACK); p.setShader(new RadialGradient(cx, cy, r * 1.08f, new int[]{0xDB03050A, 0x9903050A, 0x4003050A}, new float[]{.2f, .8f, 1}, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, r * 1.08f, p);
                stroke(1.5f, 0x1AFFFFFF); c.drawCircle(cx, cy, r * 1.02f, p);
        }
    }

    // ---------- ana kadran
    private void gauge(Canvas c, float cx, float cy, float r, double v, double max, int col, boolean mirror, double step, double major, double red, double[] band) {
        double f = clamp(v / max, 0, 1);
        float aw = t.arc.equals("thin") ? r * .035f : t.arc.equals("solid") ? r * .1f : r * .085f, ar = t.arc.equals("thin") ? r * .96f : r * .93f;
        if (t.arc.equals("seg")) {
            int N = 54; float gap = 270f / N;
            for (int i = 0; i < N; i++) {
                double fi = (i + .5) / N; boolean lit = mirror ? fi > 1 - f : fi < f;
                boolean isRed = red > 0 && (mirror ? 1 - fi : fi) * max >= red;
                stroke(r * .1f, lit ? (isRed ? 0xFFFF3048 : col) : 0x12FFFFFF); p.setStrokeCap(Paint.Cap.BUTT);
                if (lit) p.setShadowLayer(r * .05f, 0, 0, col);
                arc(c, cx, cy, ar, 135 + i * gap + gap * .18f, gap * .64f);
            }
        } else {
            stroke(aw, 0x14FFFFFF); arc(c, cx, cy, ar, 135, 270);
            if (band != null) {   // ECO bölgesi
                float b1 = ang(band[0] / max, mirror), b2 = ang(band[1] / max, mirror);
                stroke(r * .022f, 0x992FD189); p.setStrokeCap(Paint.Cap.BUTT); arc(c, cx, cy, ar - aw * 1.2f, Math.min(b1, b2), Math.abs(b2 - b1));
            }
            if (red > 0) {
                float a1 = ang(red / max, mirror), a2 = ang(1, mirror);
                stroke(r * .022f, 0xD9FF283C); p.setStrokeCap(Paint.Cap.BUTT); arc(c, cx, cy, ar + aw * .9f, Math.min(a1, a2), Math.abs(a2 - a1));
            }
            if (f > .001) {
                stroke(aw, col);
                float blur = t.arc.equals("glow") ? r * (mode.equals("sport") ? .22f : .14f) : t.arc.equals("thin") ? r * .07f : r * .05f;
                p.setShadowLayer(blur, 0, 0, col);
                if (t.arc.equals("glow")) p.setShader(new LinearGradient(cx - r, cy, cx + r, cy, mirror ? col : a(col, .25f), mirror ? a(col, .25f) : col, Shader.TileMode.CLAMP));
                float sweep = (float) (270 * f);
                arc(c, cx, cy, ar, mirror ? 405 - sweep : 135, sweep);
            }
        }
        // çentikler ve rakamlar
        int n = (int) Math.round(max / step);
        for (int i = 0; i <= n; i++) {
            double s = i * step; float an = ang(s / max, mirror);
            boolean big = Math.abs(s / major - Math.round(s / major)) < 1e-6, lit = s <= v + 1e-6, isRed = red > 0 && s >= red - 1e-6;
            double rad = Math.toRadians(an); float co = (float) Math.cos(rad), si = (float) Math.sin(rad);
            if (!t.tick.equals("none")) {
                stroke(t.tick.equals("fine") && !big ? 1.2f : big ? r * .02f : r * .01f,
                        isRed ? 0xFFFF3048 : lit ? 0xF2FFFFFF : big ? 0x73FFFFFF : 0x33FFFFFF);
                p.setStrokeCap(Paint.Cap.BUTT);
                if (t.tick.equals("dash")) p.setPathEffect(new DashPathEffect(new float[]{3, 3}, 0));
                float r1 = r * (big ? .76f : .81f), r2 = r * .86f;
                c.drawLine(cx + co * r1, cy + si * r1, cx + co * r2, cy + si * r2, p);
            }
            if (big) {
                float lr = t.tick.equals("none") ? r * .74f : r * .65f;
                String lab = major < 1.5 ? String.valueOf((int) Math.round(s)) : String.valueOf((int) Math.round(s));
                text(c, lab, cx + co * lr, cy + si * lr, r * (t.face.equals("lux") ? .085f : .095f),
                        isRed ? 0xFFFF5A6A : lit ? (t.face.equals("lux") ? 0xFFF3DCA6 : Color.WHITE) : 0xFF7D8798, 600);
            }
        }
        // ibre
        if (t.needle != null) {
            double an = Math.toRadians(ang(f, mirror));
            float nl = t.needle.equals("thin") ? .88f : .9f, wd = t.needle.equals("thin") ? .016f : .032f;
            int nc = t.needle.equals("classic") ? 0xFFFF6A1A : t.needle.equals("thin") && t.face.equals("lux") ? 0xFFF3DCA6 : col;
            float co = (float) Math.cos(an), si = (float) Math.sin(an), cp = (float) Math.cos(an + Math.PI / 2), sp = (float) Math.sin(an + Math.PI / 2);
            path.reset();
            path.moveTo(cx + co * r * nl, cy + si * r * nl);
            path.lineTo(cx + cp * r * wd, cy + sp * r * wd);
            path.lineTo(cx - co * r * .14f, cy - si * r * .14f);
            path.lineTo(cx - cp * r * wd, cy - sp * r * wd);
            path.close();
            fill(nc); p.setShadowLayer(r * .1f, 0, 0, nc); c.drawPath(path, p);
            fill(Color.BLACK); p.setShader(new RadialGradient(cx - r * .02f, cy - r * .02f, r * .07f, t.needle.equals("classic") ? 0xFFE9EDF2 : 0xFF3A4250, 0xFF0D1016, Shader.TileMode.CLAMP));
            c.drawCircle(cx, cy, r * .065f, p);
            stroke(1.5f, a(nc, .8f)); c.drawCircle(cx, cy, r * .065f, p);
        }
    }

    /** Parçalı çubuk (motor sıcaklığı, depo) */
    private void bars(Canvas c, float cx, float y, float w, float r, double f, String label, String lo, String hi, int col, boolean warn) {
        text(c, label, cx, y - r * .08f, r * .075f, warn ? 0xFFFF5A6A : Color.WHITE, 700);
        int n = 8; float gap = w * .03f, sw = (w - gap * (n - 1)) / n, x0 = cx - w / 2, h = r * .035f;
        for (int i = 0; i < n; i++) {
            boolean on = !Double.isNaN(f) && (i + .5) / n <= clamp(f, 0, 1);
            fill(on ? (warn ? 0xFFFF3048 : col) : 0x1FFFFFFF);
            if (on) p.setShadowLayer(5, 0, 0, p.getColor());
            c.drawRect(x0 + i * (sw + gap), y, x0 + i * (sw + gap) + sw, y + h, p);
        }
        text(c, lo, x0 - r * .045f, y + h / 2, r * .055f, 0xFF8592A8, 700);
        text(c, hi, x0 + w + r * .045f, y + h / 2, r * .055f, warn ? 0xFFFF5A6A : 0xFF8592A8, 700);
    }

    private void badge(Canvas c, float cx, float y, float r) {
        float bw = r * .52f;
        rf.set(cx - bw / 2, y - r * .07f, cx + bw / 2, y + r * .07f);
        fill(a(ac, .2f)); c.drawRoundRect(rf, r * .07f, r * .07f, p);
        stroke(1.5f, ac); c.drawRoundRect(rf, r * .07f, r * .07f, p);
        text(c, (mode.equals("eco") ? "🍃 " : mode.equals("sport") ? "⚡ " : "") + modeName(mode), cx, y, r * .085f, Color.WHITE, 800);
    }

    // ---------- sol: hız
    void speedDial(Canvas c, float cx, float cy, float r, Frame d, boolean blink) {
        boolean over = d.v > d.limit && !d.noSpeed;
        int col = over && blink ? 0xFFFF3030 : ac;
        faceBg(c, cx, cy, r);
        double max = mode.equals("sport") || t.id.equals("spor") ? 240 : 220;
        gauge(c, cx, cy, r, d.v, max, col, false, 10, 20, -1, null);
        boolean nd = t.needle != null;
        text(c, d.noSpeed ? "--" : String.valueOf(Math.round(d.v)), cx, cy + (nd ? r * .3f : -r * .06f), r * (nd ? .28f : .44f), over && blink ? 0xFFFF3030 : Color.WHITE, mode.equals("sport") ? 800 : t.font);
        text(c, "km/h", cx, cy + (nd ? r * .48f : r * .24f), r * .09f, 0xFF8592A8, 600);
        badge(c, cx, cy + (nd ? r * .6f : r * .42f), r);
        float y2 = cy + r * .84f;
        if (over) {
            // dış halka yanıp söner, alt satırda uyarı
            if (blink) { stroke(r * .035f, 0xFFFF3030); p.setShadowLayer(r * .2f, 0, 0, 0xFFFF3030); c.drawCircle(cx, cy, r * 1.09f, p); }
            text(c, "⚠ SINIR " + Math.round(d.limit), cx, y2 - r * .03f, r * .1f, 0xFFFF3030, 800);
        } else if (d.noSpeed) {
            text(c, "GPS bekleniyor", cx, y2 - r * .03f, r * .085f, 0xFFFFB020, 700);
        } else if (mode.equals("eco")) {
            double f = Double.isNaN(d.cons) ? Double.NaN : clamp(1 - d.cons / 16, 0, 1);
            float w = r * .7f;
            fill(0x1AFFFFFF); c.drawRoundRect(cx - w / 2, y2 - r * .11f, cx + w / 2, y2 - r * .07f, r * .02f, r * .02f, p);
            if (!Double.isNaN(f)) { fill(f > .5 ? 0xFF2FD189 : f > .3 ? 0xFFFFB020 : 0xFFFF5A36); p.setShadowLayer(r * .04f, 0, 0, p.getColor()); c.drawRoundRect(cx - w / 2, y2 - r * .11f, cx - w / 2 + (float) (w * f), y2 - r * .07f, r * .02f, r * .02f, p); }
            text(c, "verimlilik", cx, y2 + r * .02f, r * .075f, 0xFF8592A8, 600);
        } else if (mode.equals("sport")) {
            double g = d.accel / 9.81;
            text(c, (g >= 0 ? "+" : "") + num(g, 2) + " G", cx, y2 - r * .06f, r * .11f, Math.abs(g) > .3 ? ac : Color.WHITE, 800);
            text(c, "ivme", cx, y2 + r * .05f, r * .07f, 0xFF8592A8, 600);
        } else {
            String s = !d.road.isEmpty() ? d.road : !Double.isNaN(d.range) ? "Menzil " + Math.round(d.range) + " km" : "Yolculuk " + num(d.trip, 1) + " km";
            tp.setTextSize(r * .09f); tp.setTypeface(face(600));
            while (s.length() > 4 && tp.measureText(s) > r * 1.2f) s = s.substring(0, s.length() - 2) + "…";
            text(c, s, cx, y2 - r * .03f, r * .09f, 0xFFCFD8E8, 600);
        }
    }

    // ---------- sağ: devir + motor sıcaklığı + depo + tüketim
    void rpmDial(Canvas c, float cx, float cy, float r, Frame d, long now) {
        double k = d.rpm / 1000;
        faceBg(c, cx, cy, r);
        if (mode.equals("sport") && d.rpm > 5500 && (now / 120) % 2 == 0) {   // vites uyarısı
            stroke(r * .04f, 0xFFFF2030); p.setShadowLayer(r * .25f, 0, 0, 0xFFFF2030); c.drawCircle(cx, cy, r * 1.1f, p);
        }
        gauge(c, cx, cy, r, k, 7, k >= 6 ? 0xFFFF3048 : ac, true, .5, 1, 6, mode.equals("eco") ? new double[]{1, 2.5} : null);
        boolean nd = t.needle != null;
        text(c, nd ? num(k, 1) : String.valueOf(Math.round(d.rpm / 50) * 50), cx, cy - r * (nd ? .36f : .2f), r * (nd ? .19f : .26f), Color.WHITE, mode.equals("sport") ? 800 : t.font);
        text(c, nd ? "×1000 rpm" : "rpm" + (d.rpmReal ? "" : " · tahmini"), cx, cy - r * (nd ? .22f : .04f), r * .065f, 0xFF8592A8, 600);
        double cool = d.coolant, fuel = d.fuel;
        bars(c, cx - r * .28f, cy + r * .3f, r * .3f, r, Double.isNaN(cool) ? Double.NaN : (cool - 50) / 80, "🌡 " + (Double.isNaN(cool) ? "--" : Math.round(cool) + "°C"), "C", "H", ac, !Double.isNaN(cool) && cool > 110);
        bars(c, cx + r * .28f, cy + r * .3f, r * .3f, r, Double.isNaN(fuel) ? Double.NaN : fuel / 100, "⛽ " + (Double.isNaN(fuel) ? "%--" : "%" + Math.round(fuel)), "E", "F", ac, !Double.isNaN(fuel) && fuel < 12);
        String cs = !Double.isNaN(d.cons) ? num(d.cons, 1) + " " + d.consUnit : d.rpmReal ? "-- L/100 km" : "OBD ile yakıt bilgisi";
        text(c, cs, cx, cy + r * .78f, r * .085f, !Double.isNaN(d.cons) ? Color.WHITE : 0xFF8592A8, 700);
        text(c, !Double.isNaN(d.avg) ? "ort. " + num(d.avg, 1) + " L/100 km" : "anlık tüketim", cx, cy + r * .89f, r * .062f, 0xFF8592A8, 600);
    }

    // ---------- Minimal: iki dijital panel
    private void panel(Canvas c, float x, float y, float w, float h, float rr) {
        rf.set(x, y, x + w, y + h);
        fill(0xB804060A); c.drawRoundRect(rf, rr, rr, p);
        stroke(1.5f, 0x1AFFFFFF); c.drawRoundRect(rf, rr, rr, p);
    }

    void minimalLeft(Canvas c, float x, float y, float w, float h, Frame d) {
        panel(c, x, y, w, h, h * .08f);
        float cx = x + w / 2;
        text(c, d.noSpeed ? "--" : String.valueOf(Math.round(d.v)), cx, y + h * .38f, h * .4f, Color.WHITE, 200);
        text(c, "km/h · " + modeName(mode), cx, y + h * .66f, h * .065f, ac, 700);
        float bw = w * .8f, bx = cx - bw / 2;
        fill(0x1AFFFFFF); c.drawRect(bx, y + h * .78f, bx + bw, y + h * .78f + 4, p);
        fill(ac); c.drawRect(bx, y + h * .78f, bx + bw * (float) clamp(d.v / 200, 0, 1), y + h * .78f + 4, p);
        fill(0x1AFFFFFF); c.drawRect(bx, y + h * .85f, bx + bw, y + h * .85f + 3, p);
        fill(d.rpm > 6000 ? 0xFFFF3048 : 0xFFCFD8E8); c.drawRect(bx, y + h * .85f, bx + bw * (float) clamp(d.rpm / 7000, 0, 1), y + h * .85f + 3, p);
        text(c, Math.round(d.rpm / 50) * 50 + " rpm" + (d.rpmReal ? "" : " · tahmini"), bx + bw, y + h * .92f, h * .05f, 0xFF8592A8, 600, Paint.Align.RIGHT);
    }

    void minimalRight(Canvas c, float x, float y, float w, float h, Frame d) {
        panel(c, x, y, w, h, h * .08f);
        String[][] it = {
            {"Motor", Double.isNaN(d.coolant) ? "--" : Math.round(d.coolant) + "°C"},
            {"Depo", Double.isNaN(d.fuel) ? "--" : "%" + Math.round(d.fuel)},
            {"Tüketim", Double.isNaN(d.cons) ? "--" : num(d.cons, 1) + " " + d.consUnit},
            {"Menzil", Double.isNaN(d.range) ? "--" : Math.round(d.range) + " km"}};
        for (int i = 0; i < it.length; i++) {
            float yy = y + h * (.13f + i * .22f);
            text(c, it[i][0], x + w * .1f, yy, h * .055f, 0xFF8592A8, 600, Paint.Align.LEFT);
            text(c, it[i][1], x + w * .1f, yy + h * .085f, h * .09f, Color.WHITE, 300, Paint.Align.LEFT);
        }
    }

    // =====================================================================
    // Tam yerleşim: verilen alana (Android Auto'nun boş bıraktığı alan) temanın düzenini çizer
    // =====================================================================
    void cockpit(Canvas c, Rect v, Frame f, long now, float dp) {
        alerts(c, v, f, now);
        switch (t.layout) {
            case "minimal": {
                float pw = Math.min(v.width() * .27f, v.height() * .62f), ph = v.height() * .5f, py = v.bottom - ph - v.height() * .04f;
                minimalLeft(c, v.left + v.width() * .02f, py, pw, ph, f);
                minimalRight(c, v.right - pw - v.width() * .02f, py, pw, ph, f);
                break;
            }
            case "pist": pist(c, v, f, now); break;
            case "map": mapLayout(c, v, f, now, dp); break;
            default: {
                float r = Math.min(v.height() * .3f, v.width() * .16f);
                float cy2 = v.bottom - r * 1.06f;
                speedDial(c, v.left + r * 1.16f, cy2, r, f, (now / 400) % 2 == 0);
                rpmDial(c, v.right - r * 1.16f, cy2, r, f, now);
                // iki kadranın arasında yolculuk şeridi
                float gap = v.width() - r * 4.7f;
                if (gap > r * 1.2f) strip(c, v.centerX(), v.bottom - r * .27f, gap * .92f, r * .26f, f);
            }
        }
    }

    /** Üst ortada uyarı hapları: arıza lambası, akü, hararet, yakıt */
    void alerts(Canvas c, Rect v, Frame f, long now) {
        List<String> al = new ArrayList<>();
        if (f.mil) al.add("⚠ MOTOR ARIZA LAMBASI" + (f.dtc > 0 ? " · " + f.dtc + " kod" : ""));
        if (f.lowVolt) al.add("🔋 ŞARJ DÜŞÜK " + (Double.isNaN(f.volt) ? "" : num(f.volt, 1) + " V"));
        if (!Double.isNaN(f.coolant) && f.coolant > 110) al.add("🌡 HARARET " + Math.round(f.coolant) + "°C");
        if (!Double.isNaN(f.fuel) && f.fuel < 10) al.add("⛽ YAKIT AZ %" + Math.round(f.fuel));
        if (al.isEmpty()) return;
        float u = Math.min(v.height(), v.width() * .56f), h = u * .068f, y = v.top + (t.layout.equals("pist") ? u * .2f : u * .05f);
        boolean blink = (now / 600) % 2 == 0;
        tp.setTextSize(h * .46f); tp.setTypeface(face(800));
        for (String s : al) {
            float w = tp.measureText(s) + h * 1.2f;
            rf.set(v.centerX() - w / 2, y, v.centerX() + w / 2, y + h);
            fill(blink ? 0xF0B3141E : 0xF07A0E16); p.setShadowLayer(h * .4f, 0, 0, 0x88FF2030); c.drawRoundRect(rf, h / 2, h / 2, p);
            stroke(1.5f, 0x66FF8A90); c.drawRoundRect(rf, h / 2, h / 2, p);
            text(c, s, v.centerX(), y + h / 2, h * .46f, Color.WHITE, 800);
            y += h * 1.2f;
        }
    }

    /** Alt orta bilgi şeridi: yolculuk, ortalama, dış sıcaklık */
    private void strip(Canvas c, float cx, float cy, float w, float h, Frame f) {
        List<String[]> it = new ArrayList<>();
        if (mode.equals("sport") && !Double.isNaN(f.boost)) it.add(new String[]{(f.boost >= 0 ? "+" : "") + num(f.boost, 2), "bar turbo"});
        it.add(new String[]{num(f.trip, 1), "km yolculuk"});
        if (!Double.isNaN(f.volt)) it.add(new String[]{num(f.volt, 1) + " V", "akü"});
        if (!Double.isNaN(f.avg)) it.add(new String[]{num(f.avg, 1), "ort. L/100"});
        if (!Double.isNaN(f.ambient)) it.add(new String[]{Math.round(f.ambient) + "°C", "dış"});
        if (!Double.isNaN(f.range)) it.add(new String[]{Math.round(f.range) + "", "km menzil"});
        while (it.size() > 1 && w / it.size() < h * 3.4f) it.remove(it.size() - 1);   // sığmayanı at
        float iw = Math.min(w / it.size(), h * 4.2f), x0 = cx - iw * it.size() / 2;
        rf.set(x0, cy - h * .62f, x0 + iw * it.size(), cy + h * .62f);
        fill(0xB0060910); c.drawRoundRect(rf, h * .62f, h * .62f, p);
        stroke(1.2f, 0x1FFFFFFF); c.drawRoundRect(rf, h * .62f, h * .62f, p);
        for (int i = 0; i < it.size(); i++) {
            float x = x0 + iw * (i + .5f);
            if (i > 0) { fill(0x26FFFFFF); c.drawRect(x - iw / 2 - .6f, cy - h * .3f, x - iw / 2 + .6f, cy + h * .3f, p); }
            text(c, it.get(i)[0], x, cy - h * .13f, h * .46f, Color.WHITE, 700);
            text(c, it.get(i)[1], x, cy + h * .3f, h * .25f, 0xFF8592A8, 600);
        }
    }

    // ---------- PİST: yarış göstergesi (vites ışıkları, devir çubuğu, dijital paneller)
    void pist(Canvas c, Rect v, Frame d, long now) {
        int col = ac;
        double k = d.rpm;
        float W = v.width(), H = v.height(), L = v.left, T = v.top;
        float u = Math.min(H, W * .56f);
        // vites ışıkları
        int n = 15; float lw = Math.min(W * .5f, u * 1.05f), x0 = v.centerX() - lw / 2, ly = T + u * .055f, cr = Math.min(lw / n * .34f, u * .021f);
        boolean flash = k > 6200 && (now / 90) % 2 == 0;
        rf.set(x0 - cr * 1.4f, ly - cr * 1.9f, x0 + lw + cr * 1.4f, ly + cr * 1.9f);
        fill(0xC8040507); c.drawRoundRect(rf, cr * 1.9f, cr * 1.9f, p);
        for (int i = 0; i < n; i++) {
            double th = 1800 + i * 300; boolean on = k >= th;
            int cc = flash ? 0xFF3A7BFF : i < 5 ? 0xFF2FD189 : i < 10 ? 0xFFFFB020 : 0xFFFF3048;
            float x = x0 + (i + .5f) * lw / n;
            if (on || flash) { fill(cc); p.setShadowLayer(cr * 1.6f, 0, 0, cc); }
            else fill(0x18FFFFFF);
            c.drawCircle(x, ly, cr, p);
            if (on || flash) { fill(0x66FFFFFF); c.drawCircle(x - cr * .3f, ly - cr * .3f, cr * .35f, p); }
        }
        // devir çubuğu (parçalı)
        float bw = Math.min(W * .62f, u * 1.35f), bx = v.centerX() - bw / 2, by = ly + u * .055f, bh = u * .045f;
        int segs = 56; double fr = clamp(k / 7000, 0, 1);
        for (int i = 0; i < segs; i++) {
            float sx = bx + bw * i / segs, ex = bx + bw * (i + .78f) / segs;
            double fi = (i + .5) / segs; boolean lit = fi <= fr, red = fi * 7000 >= 6000;
            float hh = bh * (float) (.55 + .45 * fi);
            int cc = lit ? (red ? 0xFFFF3048 : fi > .72 ? 0xFFFFB020 : col) : 0x1AFFFFFF;
            fill(cc); if (lit) p.setShadowLayer(bh * .4f, 0, 0, cc);
            c.drawRect(sx, by + bh - hh, ex, by + bh, p);
        }
        for (int i = 1; i <= 7; i++) text(c, String.valueOf(i), bx + bw * i / 7f - bw / segs * .5f, by + bh + u * .028f, u * .026f, i >= 6 ? 0xFFFF5A6A : 0xFF8592A8, 800);

        // sol panel: hız
        float pw = Math.min(W * .25f, u * .58f), ph = Math.min(H * .5f, u * .5f), py = v.bottom - ph - u * .035f, px = L + u * .03f;
        racePanel(c, px, py, pw, ph, col);
        boolean over = d.v > d.limit && !d.noSpeed && (now / 400) % 2 == 0;
        text(c, d.noSpeed ? "--" : String.valueOf(Math.round(d.v)), px + pw / 2, py + ph * .4f, ph * .44f, over ? 0xFFFF3030 : Color.WHITE, 900);
        text(c, "KM/H", px + pw / 2, py + ph * .67f, ph * .07f, 0xFF8592A8, 800);
        // üst köşe: mod; alt satır: vites ve G
        text(c, modeName(mode), px + pw - ph * .06f, py + ph * .075f, ph * .06f, col, 900, Paint.Align.RIGHT);
        float yy = py + ph * .86f;
        fill(0x14FFFFFF); c.drawRect(px + pw * .08f, yy - ph * .1f, px + pw * .92f, yy - ph * .1f + 1.5f, p);
        text(c, "VİTES", px + pw * .1f, yy, ph * .05f, 0xFF8592A8, 800, Paint.Align.LEFT);
        text(c, d.gear <= 0 ? "N" : String.valueOf(d.gear), px + pw * .1f + ph * .17f, yy, ph * .11f, col, 900, Paint.Align.LEFT);
        double g = d.accel / 9.81;
        text(c, num(Math.abs(g), 2) + " G", px + pw * .9f, yy, ph * .08f, Math.abs(g) > .3 ? col : Color.WHITE, 800, Paint.Align.RIGHT);
        if (over) text(c, "⚠ SINIR " + Math.round(d.limit), px + pw / 2, py + ph * .075f, ph * .055f, 0xFFFF3030, 800);

        // sağ panel: devir + motor + depo + tüketim
        float qx = v.right - pw - u * .03f;
        racePanel(c, qx, py, pw, ph, col);
        text(c, String.valueOf(Math.round(k / 50) * 50), qx + pw / 2, py + ph * .16f, ph * .17f, k > 6000 ? 0xFFFF3048 : Color.WHITE, 900);
        text(c, d.rpmReal ? "RPM" : "RPM · TAHMİNİ", qx + pw / 2, py + ph * .29f, ph * .05f, 0xFF8592A8, 800);
        Object[][] rows = {
            {"MOTOR", Double.isNaN(d.coolant) ? "--" : Math.round(d.coolant) + "°C", Double.isNaN(d.coolant) ? Double.NaN : (d.coolant - 50) / 80, !Double.isNaN(d.coolant) && d.coolant > 110},
            {"DEPO", Double.isNaN(d.fuel) ? "--" : "%" + Math.round(d.fuel) + (Double.isNaN(d.range) ? "" : " · " + Math.round(d.range) + " km"), Double.isNaN(d.fuel) ? Double.NaN : d.fuel / 100, !Double.isNaN(d.fuel) && d.fuel < 12},
            {"TÜKETİM", Double.isNaN(d.cons) ? "--" : num(d.cons, 1) + " " + d.consUnit, Double.isNaN(d.cons) ? Double.NaN : d.cons / 20, !Double.isNaN(d.cons) && d.cons > 15},
            {"TURBO", Double.isNaN(d.boost) ? "--" : (d.boost >= 0 ? "+" : "") + num(d.boost, 2) + " bar", Double.isNaN(d.boost) ? Double.NaN : (d.boost + .3) / 1.8, false},
        };
        if (Double.isNaN(d.boost)) rows = java.util.Arrays.copyOf(rows, 3);
        float step = rows.length > 3 ? .145f : .19f;
        for (int i = 0; i < rows.length; i++) {
            float ry = py + ph * (.43f + i * step), rx = qx + pw * .08f, rw = pw * .84f;
            boolean warn = (Boolean) rows[i][3];
            text(c, (String) rows[i][0], rx, ry, ph * .05f, 0xFF8592A8, 800, Paint.Align.LEFT);
            text(c, (String) rows[i][1], rx + rw, ry, ph * .062f, warn ? 0xFFFF5A6A : Color.WHITE, 800, Paint.Align.RIGHT);
            double fv = (Double) rows[i][2];
            fill(0x1AFFFFFF); c.drawRect(rx, ry + ph * .05f, rx + rw, ry + ph * .068f, p);
            if (!Double.isNaN(fv)) { fill(warn ? 0xFFFF3048 : col); p.setShadowLayer(ph * .02f, 0, 0, p.getColor()); c.drawRect(rx, ry + ph * .05f, rx + rw * (float) clamp(fv, 0, 1), ry + ph * .068f, p); }
        }
    }

    private void racePanel(Canvas c, float x, float y, float w, float h, int col) {
        float rr = h * .07f;
        rf.set(x, y, x + w, y + h);
        fill(Color.BLACK); p.setShader(carbonShader()); p.setAlpha(225); c.drawRoundRect(rf, rr, rr, p);
        fill(Color.BLACK); p.setShader(new LinearGradient(0, y, 0, y + h, 0x22FFFFFF, 0x99000000, Shader.TileMode.CLAMP)); c.drawRoundRect(rf, rr, rr, p);
        stroke(1.5f, 0x26FFFFFF); c.drawRoundRect(rf, rr, rr, p);
        // üst köşede renkli çizgi
        stroke(h * .012f, col); p.setStrokeCap(Paint.Cap.BUTT); p.setShadowLayer(h * .03f, 0, 0, col);
        c.drawLine(x + rr, y + 1, x + w * .38f, y + 1, p);
    }

    // ---------- HARİTA: harita önde, küçük baloncuklar
    void mapLayout(Canvas c, Rect v, Frame d, long now, float dp) {
        float u = Math.min(v.height(), v.width() * .56f), r = u * .15f, cy = v.bottom - r * 1.25f;
        boolean over = d.v > d.limit && !d.noSpeed;
        float sx = v.left + r * 1.25f, rx = v.right - r * 1.25f;
        bubble(c, sx, cy, r, d.noSpeed ? "--" : String.valueOf(Math.round(d.v)), "km/h", d.v / 200, over && (now / 400) % 2 == 0 ? 0xFFFF3030 : ac);
        bubble(c, rx, cy, r, num(d.rpm / 1000, 1), d.rpmReal ? "×1000 rpm" : "×1000 · tahmini", d.rpm / 7000, d.rpm > 6000 ? 0xFFFF3048 : ac);
        // hızın yanında yatay bilgi hapı
        List<String> chips = new ArrayList<>();
        chips.add((mode.equals("eco") ? "🍃 " : mode.equals("sport") ? "⚡ " : "") + modeName(mode));
        if (!Double.isNaN(d.coolant)) chips.add("🌡 " + Math.round(d.coolant) + "°C");
        if (!Double.isNaN(d.fuel)) chips.add("⛽ %" + Math.round(d.fuel));
        if (!Double.isNaN(d.cons)) chips.add("💧 " + num(d.cons, 1));
        float hx = sx + r * 1.35f, hy = cy + r * .45f, chH = r * .42f;
        tp.setTextSize(chH * .5f); tp.setTypeface(face(700));
        for (int i = 0; i < chips.size(); i++) {
            String s = chips.get(i);
            float w = tp.measureText(s) + chH * .9f;
            if (hx + w > rx - r * 1.2f) break;
            rf.set(hx, hy - chH / 2, hx + w, hy + chH / 2);
            fill(i == 0 ? a(ac, .9f) : 0xE0060910); c.drawRoundRect(rf, chH / 2, chH / 2, p);
            if (i != 0) { stroke(1.2f, 0x22FFFFFF); c.drawRoundRect(rf, chH / 2, chH / 2, p); }
            text(c, s, hx + w / 2, hy, chH * .5f, i == 0 ? Color.BLACK : Color.WHITE, 700);
            hx += w + chH * .25f;
        }
    }

    private void bubble(Canvas c, float x, float y, float r, String val, String unit, double f, int col) {
        fill(0xFF000000); p.setShadowLayer(r * .25f, 0, r * .08f, 0x99000000); c.drawCircle(x, y, r * .99f, p);
        fill(Color.BLACK); p.setShader(new RadialGradient(x, y - r * .3f, r * 1.2f, 0xFF161C28, 0xFF040508, Shader.TileMode.CLAMP)); c.drawCircle(x, y, r, p);
        stroke(r * .085f, 0x16FFFFFF); arc(c, x, y, r * .86f, 135, 270);
        stroke(r * .085f, col); p.setShadowLayer(r * .12f, 0, 0, col); arc(c, x, y, r * .86f, 135, (float) (270 * clamp(f, 0, 1)));
        text(c, val, x, y - r * .05f, r * .56f, Color.WHITE, 700);
        text(c, unit, x, y + r * .42f, r * .15f, 0xFF8592A8, 600);
    }

    /** Canlı veriden gösterge karesi (Renderer ve Koçak Radyo ortak kullanır) */
    static Frame frame(Data d) {
        Frame f = new Frame();
        double sp = d.speed();
        f.v = Math.max(0, sp); f.rpm = d.rpm(); f.noSpeed = sp < 0; f.rpmReal = d.rpmReal(); f.accel = d.accel(); f.gear = d.gear();
        f.coolant = d.obdFresh() ? d.coolant : Double.NaN; f.fuel = d.obdFresh() ? d.fuel : Double.NaN;
        f.ambient = d.obdFresh() ? d.ambient : Double.NaN;
        f.cons = d.consumption(); f.consUnit = d.consUnit(); f.avg = d.avgL100(); f.range = d.range(); f.trip = d.tripKm;
        f.limit = d.limit();
        if (d.obdFresh()) { f.volt = d.volt; f.boost = d.boost(); f.load = d.load; f.mil = d.mil; f.dtc = Math.max(0, d.dtcCount); f.lowVolt = d.lowVolt(); }
        return f;
    }

    /**
     * Haritasız kare gösterge (Android Auto medya ekranındaki kapak görseli):
     * ortada büyük hız kadranı, çevresinde devir yayı, altta motor/depo/tüketim, en altta çalan yayın.
     */
    Bitmap artwork(Frame d, String caption, long now, int s) { return artwork(d, caption, now, s, "scene", null); }

    /**
     * Aracın kendi göstergesine benzer düzen (kare, Android Auto medya kapağı):
     * üstte saat · vites · dış sıcaklık; solda analog hız kadranı + yakıt yayı; ortada büyük dijital hız ve araç;
     * sağda müzik/yolculuk kadranı + devir halkası + motor sıcaklığı yayı; altta menzil · mod · yolculuk.
     * bg: "light" (açık, araç gibi), "scene" (gece), "plain" (koyu sade), "photo" (ortada kullanıcının araç fotoğrafı)
     */
    Bitmap artwork(Frame d, String caption, long now, int s, String bg, Bitmap photo) {
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(b);
        boolean L = "light".equals(bg) || "photo".equals(bg);
        if (L) {
            fill(Color.BLACK); p.setShader(new RadialGradient(s * .5f, s * .45f, s * .8f, new int[]{0xFFF4F6F9, 0xFFDCE1E8, 0xFFB9C1CC}, new float[]{0, .6f, 1}, Shader.TileMode.CLAMP)); c.drawRect(0, 0, s, s, p);
        } else if ("scene".equals(bg)) scene(c, s, s, d.noSpeed ? 0 : d.v, now);
        else { fill(Color.BLACK); p.setShader(new RadialGradient(s * .5f, s * .45f, s * .8f, a(ac, .2f), 0xFF05070B, Shader.TileMode.CLAMP)); c.drawRect(0, 0, s, s, p); }
        int ink = L ? 0xFF2C333D : Color.WHITE, soft = L ? 0xFF6A7380 : 0xFF8592A8, face = L ? 0xFFFAFBFC : 0xFF0B0F18, rim = L ? 0xFFB4BCC8 : 0xFF2A3344;
        int acc = L ? 0xFF2D7FE0 : ac;
        float r = s * .185f, cy = s * .4f, lx = s * .235f, rx = s * .765f;

        // ---- üst çubuk: saat · vites · dış sıcaklık
        float ty = s * .055f;
        fill(L ? 0x22000000 : 0x33FFFFFF);
        path.reset(); path.moveTo(s * .4f, 0); path.lineTo(s * .6f, 0); path.lineTo(s * .57f, ty * 1.6f); path.lineTo(s * .43f, ty * 1.6f); path.close(); c.drawPath(path, p);
        text(c, new java.text.SimpleDateFormat("HH:mm", new Locale("tr")).format(new java.util.Date(now)), s * .3f, ty, s * .042f, ink, 700);
        text(c, d.v < 1 && !d.noSpeed ? "P" : "D", s * .5f, ty * .95f, s * .062f, ink, 800);
        text(c, Double.isNaN(d.ambient) ? "--°C" : num(d.ambient, 1) + "°C", s * .7f, ty, s * .042f, ink, 700);

        // ---- sol: analog hız kadranı
        dialFace(c, lx, cy, r, face, rim, L);
        double max = 260;
        for (int i = 0; i <= 52; i++) {
            double a0 = Math.toRadians(135 + 270 * i / 52.0);
            boolean maj = i % 4 == 0;
            float r1 = r * (maj ? .84f : .88f), r2 = r * .93f;
            stroke(maj ? s * .005f : s * .0025f, soft);
            c.drawLine(lx + (float) Math.cos(a0) * r1, cy + (float) Math.sin(a0) * r1, lx + (float) Math.cos(a0) * r2, cy + (float) Math.sin(a0) * r2, p);
            if (maj) text(c, String.valueOf(i * 5), lx + (float) Math.cos(a0) * r * .69f, cy + (float) Math.sin(a0) * r * .69f, r * .115f, ink, 600);
        }
        text(c, "km/h", lx, cy - r * .38f, r * .09f, soft, 600);
        // hız sınırı rozeti
        if (d.limit > 0 && d.limit < 200) {
            float bx = lx, by = cy + r * .32f, br = r * .15f;
            fill(Color.WHITE); c.drawCircle(bx, by, br, p);
            stroke(br * .2f, 0xFFE0242E); c.drawCircle(bx, by, br * .9f, p);
            text(c, String.valueOf(Math.round(d.limit)), bx, by, br * .85f, 0xFF1A1A1A, 800);
        }
        // ibre
        double fr = Math.max(0, Math.min(1, (d.noSpeed ? 0 : d.v) / max));
        double na = Math.toRadians(135 + 270 * fr);
        stroke(s * .007f, 0xFFE0242E); p.setShadowLayer(s * .01f, 0, 0, 0x88E0242E);
        c.drawLine(lx - (float) Math.cos(na) * r * .1f, cy - (float) Math.sin(na) * r * .1f, lx + (float) Math.cos(na) * r * .8f, cy + (float) Math.sin(na) * r * .8f, p);
        fill(L ? 0xFFE6E9EE : 0xFF1A2130); c.drawCircle(lx, cy, r * .09f, p);
        stroke(s * .004f, rim); c.drawCircle(lx, cy, r * .09f, p);
        text(c, modeName(mode), lx, cy + r * .64f, r * .11f, mode.equals("eco") ? 0xFF1FA85A : mode.equals("sport") ? 0xFFE0242E : acc, 800);
        // yakıt yayı (dış sol alt)
        sideArc(c, lx, cy, r * 1.08f, 105, 60, Double.isNaN(d.fuel) ? Double.NaN : d.fuel / 100, true, "F", "E", acc, soft, s, d.fuel < 12);

        // ---- sağ: müzik / yolculuk kadranı + devir halkası
        dialFace(c, rx, cy, r, face, rim, L);
        double k = Math.max(0, Math.min(1, d.rpm / 7000));
        stroke(s * .012f, L ? 0x14000000 : 0x1AFFFFFF); arc(c, rx, cy, r * .93f, 135, 270);
        int rc = d.rpm > 6000 ? 0xFFE0242E : d.rpm > 4500 ? 0xFFF0A020 : acc;
        stroke(s * .012f, rc); arc(c, rx, cy, r * .93f, 135, (float) (270 * k));
        boolean music = caption != null && caption.startsWith("♪");
        String title = music ? caption.substring(1).trim() : "Koçak Drive";
        tp.setTextSize(r * .13f); tp.setTypeface(face(800));
        while (title.length() > 4 && tp.measureText(title) > r * 1.45f) title = title.substring(0, title.length() - 2) + "…";
        text(c, music ? "♪ Çalıyor" : "Yolculuk", rx, cy - r * .58f, r * .09f, soft, 700);
        text(c, title, rx, cy - r * .42f, r * .13f, ink, 800);
        String[][] rows = {
            {"rpm", String.valueOf(Math.round(d.rpm / 50) * 50) + (d.rpmReal ? "" : " ~")},
            {"L/100", Double.isNaN(d.cons) ? "--,-" : num(d.cons, 1)},
            {"km", num(d.trip, 1)},
            {"akü", Double.isNaN(d.volt) ? "--,- V" : num(d.volt, 1) + " V"}};
        for (int i = 0; i < rows.length; i++) {
            float yy = cy - r * .17f + i * r * .2f;
            text(c, rows[i][1], rx + r * .12f, yy, r * .13f, i == 3 && d.lowVolt ? 0xFFE0242E : ink, 700, Paint.Align.RIGHT);
            text(c, rows[i][0], rx + r * .2f, yy, r * .085f, soft, 600, Paint.Align.LEFT);
        }
        // motor sıcaklığı yayı (dış sağ alt)
        sideArc(c, rx, cy, r * 1.08f, 15, 60, Double.isNaN(d.coolant) ? Double.NaN : (d.coolant - 50) / 80, false, "H", "C", acc, soft, s, d.coolant > 110);

        // ---- orta: dijital hız ve araç
        text(c, d.noSpeed ? "--" : String.valueOf(Math.round(d.v)), s * .5f, s * .26f, s * .11f, d.v > d.limit && !d.noSpeed ? 0xFFE0242E : ink, 800);
        text(c, "km/h", s * .5f, s * .33f, s * .03f, soft, 600);
        if ("photo".equals(bg) && photo != null) {
            // şeffaf PNG (kesilmiş araç) çerçevesiz ortalanır; normal fotoğraf yuvarlak çerçevede
            boolean cut = L;   // açık görünümde fotoğraf zemine yumuşak geçişle karışır, koyuda çerçevede durur
            RectF in = cut ? new RectF(s * .13f, s * .53f, s * .87f, s * .93f) : new RectF(s * .24f, s * .62f, s * .76f, s * .86f);
            float rr = s * .03f;
            float kk = cut ? Math.min(in.width() / photo.getWidth(), in.height() / photo.getHeight()) : Math.max(in.width() / photo.getWidth(), in.height() / photo.getHeight());
            float w = photo.getWidth() * kk, h = photo.getHeight() * kk;
            RectF dst = new RectF(in.centerX() - w / 2, in.centerY() - h / 2, in.centerX() + w / 2, in.centerY() + h / 2);
            if (cut) {
                // kenarları yumuşak geçişle zemine karıştır (kesilmiş PNG'nin köşeleri görünmesin)
                Bitmap tmp = Bitmap.createBitmap(Math.max(1, Math.round(dst.width())), Math.max(1, Math.round(dst.height())), Bitmap.Config.ARGB_8888);
                Canvas tc = new Canvas(tmp);
                tc.drawBitmap(photo, null, new RectF(0, 0, tmp.getWidth(), tmp.getHeight()), new Paint(Paint.FILTER_BITMAP_FLAG));
                Paint mk = new Paint(Paint.ANTI_ALIAS_FLAG);
                mk.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.DST_IN));
                android.graphics.Matrix mx2 = new android.graphics.Matrix(); mx2.setScale(1, tmp.getHeight() / (float) tmp.getWidth(), tmp.getWidth() / 2f, tmp.getHeight() / 2f);
                RadialGradient rg = new RadialGradient(tmp.getWidth() / 2f, tmp.getHeight() / 2f, tmp.getWidth() / 2f, new int[]{0xFF000000, 0xFF000000, 0x00000000}, new float[]{0, .8f, 1}, Shader.TileMode.CLAMP);
                rg.setLocalMatrix(mx2); mk.setShader(rg);
                tc.drawRect(0, 0, tmp.getWidth(), tmp.getHeight(), mk);
                c.drawBitmap(tmp, dst.left, dst.top, null);
            } else {
                c.save();
                path.reset(); path.addRoundRect(in, rr, rr, Path.Direction.CW); c.clipPath(path);
                c.drawBitmap(photo, null, dst, new Paint(Paint.FILTER_BITMAP_FLAG));
                c.restore();
            }
            if (!cut) { stroke(s * .004f, L ? rim : a(ac, .85f)); c.drawRoundRect(in, rr, rr, p); }
        } else {
            suvLight = L;
            suv(c, s * .5f, s * .735f, s * .5f);
            suvLight = false;
        }

        // ---- alt satır: menzil · yolculuk
        text(c, (Double.isNaN(d.range) ? "---" : String.valueOf(Math.round(d.range))) + " km", s * .1f, s * .93f, s * .036f, ink, 700, Paint.Align.LEFT);
        text(c, num(d.trip, 1) + " km", s * .9f, s * .93f, s * .036f, ink, 700, Paint.Align.RIGHT);
        if (!music && caption != null) text(c, "Koçak Drive", s * .5f, s * .93f, s * .03f, soft, 700);
        alerts(c, new Rect(0, (int) (s * .52f), s, s), d, now);   // kadranlarla araç arasında
        return b;
    }

    boolean suvLight;

    private void dialFace(Canvas c, float cx, float cy, float r, int face, int rim, boolean light) {
        fill(face); p.setShader(new RadialGradient(cx, cy - r * .2f, r * 1.1f, light ? 0xFFFFFFFF : mix(face, ac, .12f), light ? 0xFFE3E7EC : 0xFF05070B, Shader.TileMode.CLAMP));
        p.setShadowLayer(r * .08f, 0, r * .03f, light ? 0x40000000 : 0x80000000); c.drawCircle(cx, cy, r, p);
        stroke(r * .035f, rim); c.drawCircle(cx, cy, r, p);
        stroke(r * .01f, light ? 0x30FFFFFF : 0x22FFFFFF); c.drawCircle(cx, cy, r * .96f, p);
    }

    /** Kadranın dışında küçük yay gösterge (yakıt ya da motor sıcaklığı) */
    private void sideArc(Canvas c, float cx, float cy, float r, float a0, float sweep, double f, boolean left, String hi, String lo, int col, int soft, int s, boolean warn) {
        stroke(s * .008f, 0x22000000 | (soft & 0xFFFFFF)); arc(c, cx, cy, r, a0, sweep);
        if (!Double.isNaN(f)) {
            float ff = (float) Math.max(0, Math.min(1, f));
            stroke(s * .008f, warn ? 0xFFE0242E : col);
            if (left) arc(c, cx, cy, r, a0 + sweep * (1 - ff), sweep * ff); else arc(c, cx, cy, r, a0, sweep * ff);
        }
        // sol yayda üst uç F (dolu), alt uç E; sağ yayda üst uç H, alt uç C
        double top = left ? Math.toRadians(a0 + sweep) : Math.toRadians(a0);
        double bot = left ? Math.toRadians(a0) : Math.toRadians(a0 + sweep);
        text(c, hi, cx + (float) Math.cos(top) * r * 1.09f, cy + (float) Math.sin(top) * r * 1.09f, s * .028f, soft, 700);
        text(c, lo, cx + (float) Math.cos(bot) * r * 1.09f, cy + (float) Math.sin(bot) * r * 1.09f, s * .028f, soft, 700);
    }

    /** Yandan SUV çizimi: metalik boya, koyu camlar, alüminyum jantlar, LED farlar */
    private void suv(Canvas c, float cx, float cy, float w) {
        float h = w * .42f, x0 = cx - w / 2, y0 = cy - h / 2;
        float R = w * .1f, wr = w * .085f;
        float fx = x0 + w * .79f, bx = x0 + w * .21f, wy = y0 + h * .8f;
        // zemin ışığı ve gölge
        fill(Color.BLACK); p.setShader(new RadialGradient(cx, wy + wr, w * .6f, new int[]{a(suvLight ? 0xFF000000 : ac, suvLight ? .25f : .5f), a(ac, suvLight ? 0 : .12f), 0}, new float[]{0, .4f, 1}, Shader.TileMode.CLAMP)); c.drawOval(cx - w * .62f, wy + wr - h * .08f, cx + w * .62f, wy + wr + h * .1f, p);
        fill(0xC0000000); c.drawOval(x0 + w * .06f, wy + wr - h * .05f, x0 + w * .94f, wy + wr + h * .04f, p);
        // gövde
        path.reset();
        path.moveTo(x0 + w * .03f, wy);
        path.lineTo(x0 + w * .02f, y0 + h * .56f);
        path.quadTo(x0 + w * .02f, y0 + h * .4f, x0 + w * .05f, y0 + h * .36f);
        path.quadTo(x0 + w * .08f, y0 + h * .2f, x0 + w * .14f, y0 + h * .15f);
        path.quadTo(x0 + w * .17f, y0 + h * .12f, x0 + w * .24f, y0 + h * .12f);
        path.lineTo(x0 + w * .6f, y0 + h * .12f);
        path.quadTo(x0 + w * .65f, y0 + h * .13f, x0 + w * .7f, y0 + h * .24f);
        path.lineTo(x0 + w * .77f, y0 + h * .37f);
        path.quadTo(x0 + w * .92f, y0 + h * .41f, x0 + w * .96f, y0 + h * .47f);
        path.quadTo(x0 + w * .99f, y0 + h * .52f, x0 + w * .985f, y0 + h * .66f);
        path.lineTo(x0 + w * .975f, wy);
        path.lineTo(fx + R, wy);
        path.arcTo(new RectF(fx - R, wy - R, fx + R, wy + R), 0, -180, false);
        path.lineTo(bx + R, wy);
        path.arcTo(new RectF(bx - R, wy - R, bx + R, wy + R), 0, -180, false);
        path.close();
        int top = suvLight ? 0xFFFFFFFF : mix(0xFF3A4458, ac, .35f), mid = suvLight ? 0xFFE4E8EE : mix(0xFF1A2130, ac, .18f);
        fill(Color.BLACK); p.setShader(new LinearGradient(0, y0 + h * .1f, 0, wy + R, new int[]{top, mid, suvLight ? 0xFFA9B1BE : 0xFF0A0D14}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP)); c.drawPath(path, p);
        if (suvLight) stroke(w * .004f, 0xFF8A93A0); else { stroke(w * .006f, a(ac, .9f)); p.setShadowLayer(w * .025f, 0, 0, ac); }
        c.drawPath(path, p);
        // camlar
        Path g = new Path();
        g.moveTo(x0 + w * .1f, y0 + h * .36f);
        g.quadTo(x0 + w * .12f, y0 + h * .22f, x0 + w * .17f, y0 + h * .19f);
        g.lineTo(x0 + w * .59f, y0 + h * .18f);
        g.quadTo(x0 + w * .63f, y0 + h * .19f, x0 + w * .67f, y0 + h * .27f);
        g.lineTo(x0 + w * .72f, y0 + h * .37f);
        g.close();
        fill(Color.BLACK); p.setShader(new LinearGradient(x0, y0 + h * .18f, x0 + w * .3f, y0 + h * .38f, new int[]{0xFF2A3448, 0xFF06080D, suvLight ? 0xFF3A4458 : a(ac, .35f)}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP)); c.drawPath(g, p);
        // direkler
        fill(0xFF0A0D14);
        c.drawRect(x0 + w * .42f, y0 + h * .18f, x0 + w * .445f, y0 + h * .37f, p);
        c.drawRect(x0 + w * .2f, y0 + h * .19f, x0 + w * .215f, y0 + h * .36f, p);
        // tavan rayı, bel çizgisi, kapı çizgileri
        stroke(w * .008f, 0xFFB8C2D6); c.drawLine(x0 + w * .16f, y0 + h * .11f, x0 + w * .58f, y0 + h * .105f, p);
        stroke(w * .004f, a(0xFFFFFF, .45f)); c.drawLine(x0 + w * .05f, y0 + h * .45f, x0 + w * .9f, y0 + h * .48f, p);
        stroke(w * .003f, 0x66000000);
        c.drawLine(x0 + w * .43f, y0 + h * .38f, x0 + w * .43f, wy - h * .02f, p);
        c.drawLine(x0 + w * .7f, y0 + h * .38f, x0 + w * .69f, wy - h * .1f, p);
        // kapı kolları
        fill(0xFFB8C2D6); c.drawRoundRect(x0 + w * .35f, y0 + h * .5f, x0 + w * .39f, y0 + h * .52f, w * .005f, w * .005f, p);
        c.drawRoundRect(x0 + w * .6f, y0 + h * .5f, x0 + w * .64f, y0 + h * .52f, w * .005f, w * .005f, p);
        // alt koruma
        fill(0xFF06080D); c.drawRect(bx + R, wy - h * .07f, fx - R, wy, p);
        // farlar
        fill(Color.WHITE); p.setShadowLayer(w * .03f, 0, 0, Color.WHITE);
        path.reset(); path.moveTo(x0 + w * .9f, y0 + h * .45f); path.lineTo(x0 + w * .975f, y0 + h * .49f); path.lineTo(x0 + w * .97f, y0 + h * .52f); path.lineTo(x0 + w * .91f, y0 + h * .49f); path.close(); c.drawPath(path, p);
        fill(0xFFFF2A40); p.setShadowLayer(w * .03f, 0, 0, 0xFFFF2A40); c.drawRoundRect(x0 + w * .018f, y0 + h * .42f, x0 + w * .05f, y0 + h * .5f, w * .006f, w * .006f, p);
        // jantlar
        for (float px : new float[]{bx, fx}) {
            fill(0xFF05070B); c.drawCircle(px, wy, wr, p);
            fill(Color.BLACK); p.setShader(new RadialGradient(px, wy, wr * .68f, 0xFFDDE3EE, 0xFF5A6478, Shader.TileMode.CLAMP)); c.drawCircle(px, wy, wr * .66f, p);
            fill(0xFF141924);
            for (int k = 0; k < 5; k++) {
                double a0 = Math.toRadians(k * 72 - 90);
                path.reset(); path.moveTo(px, wy);
                path.lineTo(px + (float) Math.cos(a0 - .3) * wr * .62f, wy + (float) Math.sin(a0 - .3) * wr * .62f);
                path.lineTo(px + (float) Math.cos(a0 - .1) * wr * .62f, wy + (float) Math.sin(a0 - .1) * wr * .62f);
                path.close(); c.drawPath(path, p);
            }
            fill(ac); c.drawCircle(px, wy, wr * .12f, p);
            stroke(w * .004f, a(ac, .8f)); c.drawCircle(px, wy, wr * .98f, p);
        }
    }

    /** Kullanıcı fotoğrafı: ortadan kırpılır, kadran okunsun diye karartılır ve tema rengine hafif boyanır */
    private void photoBg(Canvas c, int s, Bitmap ph) {
        float k = Math.max((float) s / ph.getWidth(), (float) s / ph.getHeight());
        float w = ph.getWidth() * k, h = ph.getHeight() * k;
        c.drawBitmap(ph, null, new RectF((s - w) / 2, (s - h) / 2, (s + w) / 2, (s + h) / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
        fill(Color.BLACK); p.setShader(new RadialGradient(s * .5f, s * .44f, s * .72f, new int[]{0xB805070B, 0x8005070B, 0xE005070B}, new float[]{0, .55f, 1}, Shader.TileMode.CLAMP)); c.drawRect(0, 0, s, s, p);
        fill(a(ac, .10f)); c.drawRect(0, 0, s, s, p);
    }

    /**
     * Gece yolu sahnesi: yıldızlı gökyüzü, tema renginde ufuk ışıması, şehir silüeti, perspektif yol.
     * Orta şerit çizgileri hıza göre akar; harita yerine kadranın arkası boş kalmasın diye.
     */
    void scene(Canvas c, float w, float h, double kmh, long now) {
        float hz = h * .56f, cx = w / 2;
        int tint = t.tint != 0 ? t.tint : ac;
        // gökyüzü
        fill(Color.BLACK); p.setShader(new LinearGradient(0, 0, 0, hz, new int[]{0xFF03050A, 0xFF070C18, mix(0xFF0A1020, tint, .35f)}, new float[]{0, .6f, 1}, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, hz, p);
        // yıldızlar (sabit tohum: her karede aynı yerde)
        java.util.Random rnd = new java.util.Random(7);
        for (int i = 0; i < 70; i++) {
            float x = rnd.nextFloat() * w, y = rnd.nextFloat() * hz * .75f, r = (.4f + rnd.nextFloat() * 1.1f) * w / 480;
            float tw = .35f + .65f * (float) Math.abs(Math.sin(now / 900.0 + i));
            fill(a(0xFFFFFF, .25f + .45f * tw * rnd.nextFloat())); c.drawCircle(x, y, r, p);
        }
        // ufuk ışıması
        fill(Color.BLACK); p.setShader(new RadialGradient(cx, hz, w * .7f, new int[]{a(tint, .55f), a(tint, .12f), 0}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, h, p);
        // uzak dağlar
        path.reset(); path.moveTo(0, hz);
        for (int i = 0; i <= 12; i++) { float x = w * i / 12f; path.lineTo(x, hz - h * (.035f + .045f * (float) Math.abs(Math.sin(i * 1.9 + 1)))); }
        path.lineTo(w, hz); path.close();
        fill(mix(0xFF0B1220, tint, .12f)); c.drawPath(path, p);
        // şehir silüeti ve ışıklı pencereler
        rnd = new java.util.Random(11);
        float x = 0;
        while (x < w) {
            float bw = w * (.025f + rnd.nextFloat() * .05f), bh = h * (.02f + rnd.nextFloat() * .09f) * (Math.abs(x + bw / 2 - cx) < w * .12f ? .4f : 1);
            fill(0xFF070A12); c.drawRect(x, hz - bh, x + bw, hz + 1, p);
            for (float wy = hz - bh + h * .01f; wy < hz - h * .008f; wy += h * .014f)
                for (float wx = x + bw * .2f; wx < x + bw * .85f; wx += bw * .28f)
                    if (rnd.nextFloat() < .28f) { fill(rnd.nextFloat() < .5 ? a(0xFFC870, .7f) : a(tint, .7f)); c.drawRect(wx, wy, wx + w * .004f, wy + h * .005f, p); }
            x += bw + w * .004f;
        }
        // zemin
        fill(Color.BLACK); p.setShader(new LinearGradient(0, hz, 0, h, 0xFF06080E, 0xFF020306, Shader.TileMode.CLAMP)); c.drawRect(0, hz, w, h, p);
        // yol
        float topW = w * .03f, botW = w * 1.5f;
        path.reset(); path.moveTo(cx - topW, hz); path.lineTo(cx + topW, hz); path.lineTo(cx + botW / 2, h); path.lineTo(cx - botW / 2, h); path.close();
        fill(Color.BLACK); p.setShader(new LinearGradient(0, hz, 0, h, 0xFF141822, 0xFF07090D, Shader.TileMode.CLAMP)); c.drawPath(path, p);
        // kenar çizgileri (parlayan)
        stroke(w * .006f, a(tint, .9f)); p.setShadowLayer(w * .02f, 0, 0, tint);
        c.drawLine(cx - topW, hz, cx - botW / 2, h, p); c.drawLine(cx + topW, hz, cx + botW / 2, h, p);
        // orta şerit: hıza göre akar
        double off = (now / 1000.0 * (0.25 + kmh / 60.0)) % 1.0;
        p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 9; i++) {
            double t0 = (i + off) / 9.0, t1 = t0 + .045;
            float y0 = hz + (h - hz) * (float) (t0 * t0), y1 = hz + (h - hz) * (float) Math.min(1, t1 * t1);
            float w0 = w * .002f + w * .012f * (float) t0, w1 = w * .002f + w * .012f * (float) t1;
            path.reset(); path.moveTo(cx - w0, y0); path.lineTo(cx + w0, y0); path.lineTo(cx + w1, y1); path.lineTo(cx - w1, y1); path.close();
            p.setColor(a(0xFFFFFF, .25f + .6f * (float) t0)); c.drawPath(path, p);
        }
        // kenar karartma: kadran okunsun
        fill(Color.BLACK); p.setShader(new RadialGradient(cx, h * .44f, w * .75f, new int[]{0x00000000, 0x55000000, 0xCC000000}, new float[]{0, .6f, 1}, Shader.TileMode.CLAMP)); c.drawRect(0, 0, w, h, p);
    }

    private static int mix(int c1, int c2, float k) {
        int r = (int) (((c1 >> 16) & 255) * (1 - k) + ((c2 >> 16) & 255) * k), g = (int) (((c1 >> 8) & 255) * (1 - k) + ((c2 >> 8) & 255) * k), b = (int) ((c1 & 255) * (1 - k) + (c2 & 255) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    // ---------- tema küçük resmi (araç ekranındaki tema listesi ve telefon için)
    Bitmap thumb(String themeId, String m, int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        setup(themeId, m);
        float s = size;
        rf.set(0, 0, s, s);
        fill(Color.BLACK); p.setShader(new LinearGradient(0, 0, s, s, 0xFF141A26, 0xFF06080D, Shader.TileMode.CLAMP)); c.drawRoundRect(rf, s * .16f, s * .16f, p);
        // birkaç yol çizgisi (harita hissi)
        stroke(s * .05f, a(t.tint != 0 ? t.tint : 0xFFFFFF, .18f)); c.drawLine(-s * .1f, s * .75f, s * 1.1f, s * .3f, p);
        stroke(s * .025f, a(t.tint != 0 ? t.tint : 0xFFFFFF, .12f)); c.drawLine(s * .25f, -s * .1f, s * .45f, s * 1.1f, p);
        Frame f = new Frame(); f.v = 87; f.rpm = 3100; f.coolant = 90; f.fuel = 64; f.cons = 6.2; f.range = 420; f.gear = 4; f.rpmReal = true;
        switch (t.layout) {
            case "pist": {
                int n = 9; float lw = s * .8f, x0 = s * .1f;
                for (int i = 0; i < n; i++) { int cc = i < 3 ? 0xFF2FD189 : i < 6 ? 0xFFFFB020 : 0xFFFF3048; fill(i < 6 ? cc : 0x22FFFFFF); c.drawCircle(x0 + (i + .5f) * lw / n, s * .16f, s * .035f, p); }
                racePanel(c, s * .14f, s * .3f, s * .72f, s * .56f, ac);
                text(c, "87", s / 2, s * .53f, s * .3f, Color.WHITE, 900);
                text(c, "KM/H", s / 2, s * .74f, s * .06f, ac, 800);
                break;
            }
            case "map":
                bubble(c, s * .5f, s * .52f, s * .34f, "87", "km/h", .44, ac);
                break;
            case "minimal":
                panel(c, s * .12f, s * .18f, s * .76f, s * .64f, s * .06f);
                text(c, "87", s / 2, s * .44f, s * .3f, Color.WHITE, 200);
                text(c, "km/h · " + modeName(mode), s / 2, s * .66f, s * .065f, ac, 700);
                break;
            default:
                speedDial(c, s / 2, s * .53f, s * .4f, f, false);
        }
        return b;
    }

    // ---------- mod değişim yazısı
    void splash(Canvas c, float w, float h, float p01) {
        float alpha = p01 < .15f ? p01 / .15f : p01 > .7f ? (1 - p01) / .3f : 1;
        float sc = p01 < .15f ? 1.4f - .4f * (p01 / .15f) : 1 - .04f * Math.max(0, p01 - .7f) / .3f;
        // koyu bant ve renk parlaması
        float by = h * .5f, bh = h * .34f;
        fill(Color.BLACK); p.setShader(new LinearGradient(0, by - bh / 2, 0, by + bh / 2, new int[]{0, a(0xFF000000, .78f * alpha), a(0xFF000000, .78f * alpha), 0}, new float[]{0, .25f, .75f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, by - bh / 2, w, by + bh / 2, p);
        // hız çizgileri: soldan sağa akar
        java.util.Random rnd = new java.util.Random(7);
        for (int i = 0; i < 18; i++) {
            float yy = by - bh * .42f + rnd.nextFloat() * bh * .84f, len = w * (.12f + rnd.nextFloat() * .25f);
            float x = (rnd.nextFloat() + p01 * (1.5f + rnd.nextFloat())) % 1.4f * w - len;
            stroke(h * (.002f + rnd.nextFloat() * .004f), a(ac, alpha * (.25f + rnd.nextFloat() * .5f)));
            c.drawLine(x, yy, x + len, yy, p);
        }
        // ince renkli çizgiler (bandın üstü ve altı)
        stroke(h * .004f, a(ac, alpha)); p.setShadowLayer(h * .015f, 0, 0, a(ac, alpha)); p.setStrokeCap(Paint.Cap.BUTT);
        float lw = w * .5f * Math.min(1, p01 / .25f);
        c.drawLine(w / 2 - lw / 2, by - bh * .36f, w / 2 + lw / 2, by - bh * .36f, p);
        c.drawLine(w / 2 - lw / 2, by + bh * .36f, w / 2 + lw / 2, by + bh * .36f, p);
        c.save(); c.scale(sc, sc, w / 2, h / 2);
        tp.setShadowLayer(h * .04f, 0, 0, a(ac, alpha * .9f));
        tp.setTextSkewX(-.2f);
        text(c, modeName(mode), w / 2, h * .47f, h * .19f, a(Color.WHITE, alpha), 900);
        tp.setTextSkewX(0); tp.clearShadowLayer();
        text(c, mode.equals("eco") ? "VERİMLİ SÜRÜŞ" : mode.equals("sport") ? "TAM PERFORMANS" : "DENGELİ SÜRÜŞ", w / 2, h * .6f, h * .04f, a(ac, alpha), 800);
        c.restore();
    }
}
