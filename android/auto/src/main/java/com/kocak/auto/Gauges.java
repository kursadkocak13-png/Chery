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
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;

import java.util.Locale;

/**
 * Android Auto ekranındaki kadranlar. Koçak Drive (araç uygulaması) temalarının Canvas karşılığı:
 * yüzey, ibre, çentik, yazı ve renk temaya göre; renk ve tepki sürüş moduna göre değişir.
 */
final class Gauges {
    static final class Theme {
        final String id, name, face, arc, needle, tick; final int font; final Integer col; final boolean mono;
        Theme(String id, String name, String face, String arc, String needle, int font, String tick, Integer col, boolean mono) {
            this.id = id; this.name = name; this.face = face; this.arc = arc; this.needle = needle; this.font = font; this.tick = tick; this.col = col; this.mono = mono;
        }
    }

    static final Theme[] THEMES = {
        new Theme("neon", "Neon", "glass", "glow", null, 200, "line", null, false),
        new Theme("spor", "Karbon Spor", "carbon", "solid", "sport", 800, "line", 0xFFFF2D4A, false),
        new Theme("klasik", "Krom Klasik", "chrome", "thin", "classic", 300, "line", null, false),
        new Theme("luks", "Lüks", "lux", "thin", "thin", 300, "fine", 0xFFD9B46A, false),
        new Theme("retro", "Retro", "retro", "seg", null, 700, "none", 0xFFFFB020, true),
        new Theme("hud", "HUD", "hud", "seg", null, 300, "dash", 0xFF3CF2FF, false),
        new Theme("gece", "Gece Mavisi", "night", "glow", "thin", 200, "line", 0xFF6AA8FF, false),
        new Theme("minimal", "Minimal", "minimal", "thin", null, 200, "line", null, false),
    };
    static Theme theme(String id) { for (Theme t : THEMES) if (t.id.equals(id)) return t; return THEMES[0]; }

    static int modeColor(String mode) { return mode.equals("eco") ? 0xFF2FD189 : mode.equals("sport") ? 0xFFFF2D4A : 0; }
    static String modeName(String mode) { return mode.equals("eco") ? "ECO" : mode.equals("sport") ? "SPORT" : "NORMAL"; }

    /** Bir karede çizilecek değerler */
    static final class Frame {
        double v, rpm, accel, coolant = Double.NaN, fuel = Double.NaN, cons = Double.NaN, avg = Double.NaN, range = Double.NaN, trip, limit = 120;
        boolean noSpeed, rpmReal, demo; String consUnit = "L/100 km"; int gear;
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
                fill(0); p.setShader(new RadialGradient(cx, cy - r * .4f, r * 1.1f, 0x14FFFFFF, 0x80000000, Shader.TileMode.CLAMP)); c.drawCircle(cx, cy, r * 1.06f, p);
                stroke(r * .012f, a(ac, .8f)); p.setPathEffect(new DashPathEffect(new float[]{r * .03f, r * .025f}, 0)); c.drawCircle(cx, cy, r * 1.03f, p);
                break;
            case "chrome":
                fill(0); p.setShader(new RadialGradient(cx, cy, r, 0xE612141A, 0xBF040508, Shader.TileMode.CLAMP)); c.drawCircle(cx, cy, r * 1.02f, p);
                stroke(r * .07f, 0); p.setShader(new LinearGradient(cx - r, cy - r, cx + r, cy + r,
                        new int[]{0xFFF4F6F8, 0xFF6C727C, 0xFFE6E9EE, 0xFF4A4F57, 0xFFC9CED6}, new float[]{0, .3f, .5f, .72f, 1}, Shader.TileMode.CLAMP));
                c.drawCircle(cx, cy, r * 1.06f, p);
                break;
            case "lux":
                fill(0); p.setShader(new RadialGradient(cx, cy, r * 1.05f, 0xD916110A, 0x8C060503, Shader.TileMode.CLAMP)); c.drawCircle(cx, cy, r * 1.05f, p);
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
                fill(0); p.setShader(new RadialGradient(cx, cy - r * .3f, r * 1.1f, 0xD9121E40, 0x80030610, Shader.TileMode.CLAMP)); c.drawCircle(cx, cy, r * 1.08f, p);
                stroke(2, a(ac, .4f)); p.setShadowLayer(r * .15f, 0, 0, ac); c.drawCircle(cx, cy, r * 1.08f, p);
                break;
            default: // cam (neon)
                fill(0); p.setShader(new RadialGradient(cx, cy, r * 1.08f, new int[]{0xDB03050A, 0x9903050A, 0x4003050A}, new float[]{.2f, .8f, 1}, Shader.TileMode.CLAMP));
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
            fill(0); p.setShader(new RadialGradient(cx - r * .02f, cy - r * .02f, r * .07f, t.needle.equals("classic") ? 0xFFE9EDF2 : 0xFF3A4250, 0xFF0D1016, Shader.TileMode.CLAMP));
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
        if (mode.equals("eco")) {
            double f = Double.isNaN(d.cons) ? Double.NaN : clamp(1 - d.cons / 16, 0, 1);
            float w = r * .7f;
            fill(0x1AFFFFFF); c.drawRect(cx - w / 2, y2 - r * .1f, cx + w / 2, y2 - r * .07f, p);
            if (!Double.isNaN(f)) { fill(f > .5 ? 0xFF2FD189 : f > .3 ? 0xFFFFB020 : 0xFFFF5A36); c.drawRect(cx - w / 2, y2 - r * .1f, cx - w / 2 + (float) (w * f), y2 - r * .07f, p); }
            text(c, "verimlilik", cx, y2 + r * .02f, r * .07f, 0xFF8592A8, 600);
        } else if (mode.equals("sport")) {
            double g = d.accel / 9.81;
            text(c, (g >= 0 ? "+" : "") + num(g, 2) + " G", cx, y2 - r * .06f, r * .1f, Math.abs(g) > .3 ? ac : Color.WHITE, 800);
            text(c, "ivme", cx, y2 + r * .05f, r * .07f, 0xFF8592A8, 600);
        } else {
            text(c, !Double.isNaN(d.range) ? "Menzil " + Math.round(d.range) + " km" : "Yolculuk " + num(d.trip, 1) + " km", cx, y2 - r * .03f, r * .085f, 0xFFCFD8E8, 600);
        }
        if (d.noSpeed) text(c, "GPS bekleniyor", cx, cy - r * .42f, r * .075f, 0xFFFFB020, 600);
        else if (over) text(c, "HIZ SINIRI " + Math.round(d.limit), cx, cy - r * .42f, r * .08f, 0xFFFF3030, 800);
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

    // ---------- mod değişim yazısı
    void splash(Canvas c, float w, float h, float p01) {
        float alpha = p01 < .15f ? p01 / .15f : p01 > .7f ? (1 - p01) / .3f : 1;
        float sc = p01 < .15f ? 1.4f - .4f * (p01 / .15f) : 1 - .04f * Math.max(0, p01 - .7f) / .3f;
        c.save(); c.scale(sc, sc, w / 2, h / 2);
        tp.setShadowLayer(h * .04f, 0, 0, ac);
        tp.setTextSkewX(-.2f);
        text(c, modeName(mode), w / 2, h * .46f, h * .2f, a(Color.WHITE, alpha), 900);
        tp.setTextSkewX(0); tp.clearShadowLayer();
        text(c, mode.equals("eco") ? "VERİMLİ SÜRÜŞ" : mode.equals("sport") ? "TAM PERFORMANS" : "DENGELİ", w / 2, h * .6f, h * .04f, a(ac, alpha), 700);
        c.restore();
    }
}
