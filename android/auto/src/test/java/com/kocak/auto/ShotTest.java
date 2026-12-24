package com.kocak.auto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

/** Tasarım kontrolü: her tema ve mod için araç ekranı görüntüsü üretir (APK'ya girmez) */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ShotTest {
    static final double LAT = 41.0082, LON = 28.9784;
    final File out = new File(System.getProperty("shots", "/tmp"));

    static double wx(double lon, int z) { return (lon + 180) / 360 * 256 * (1 << z); }
    static double wy(double lat, int z) { double s = Math.sin(Math.toRadians(lat)); return (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * 256 * (1 << z); }

    /** CARTO koyu temasına benzeyen sentetik karolar */
    void tiles(Context c) throws Exception {
        for (int z = 15; z <= 17; z++) {
            int cx = (int) (wx(LON, z) / 256), cy = (int) (wy(LAT, z) / 256), R = z == 17 ? 9 : 6;
            for (int x = cx - R; x <= cx + R; x++) for (int y = cy - R; y <= cy + R; y++) {
                Bitmap b = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888);
                Canvas g = new Canvas(b);
                g.drawColor(0xFF0E0F11);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                float s = 2 * (float) Math.pow(2, z - 17);   // 17'deki dünya pikseli → karo pikseli
                double ox = x * 256, oy = y * 256;
                // su (sahil)
                p.setColor(0xFF1B1D22);
                for (int i = 0; i < 512; i += 4) {
                    double wxx = (ox + i / 2.0) / (s / 2);
                    double shore = 120 + 90 * Math.sin(wxx / 260.0);
                    float top = (float) ((wy(LAT, 17) + shore - oy * (2 / s)) * s);
                    g.drawRect(i, Math.max(0, top), i + 4, 512, p);
                }
                // yapı adaları
                p.setColor(0xFF15161A);
                for (int i = -2; i < 6; i++) for (int j = -2; j < 6; j++) {
                    double bx = Math.floor(ox * 2 / s / 110 + i) * 110, by = Math.floor(oy * 2 / s / 90 + j) * 90;
                    float l = (float) ((bx + 14 - ox * 2 / s) * s / 2 * 2), t = (float) ((by + 12 - oy * 2 / s) * s);
                    g.drawRect(l, t, l + 82 * s, t + 64 * s, p);
                }
                // sokaklar ve ana yollar
                p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
                for (int k = -3; k < 8; k++) {
                    double gx = Math.floor(ox * 2 / s / 110 + k) * 110 - ox * 2 / s, gy = Math.floor(oy * 2 / s / 90 + k) * 90 - oy * 2 / s;
                    p.setColor(0xFF26282D); p.setStrokeWidth(5 * s);
                    g.drawLine((float) (gx * s), 0, (float) (gx * s + 40 * s), 512, p);
                    g.drawLine(0, (float) (gy * s), 512, (float) (gy * s - 30 * s), p);
                }
                p.setColor(0xFF3A3D44); p.setStrokeWidth(11 * s);
                double ax = wx(LON, 17) - ox * 2 / s, ay = wy(LAT, 17) - oy * 2 / s;
                g.drawLine((float) ((ax - 3000) * s), (float) ((ay + 1700) * s), (float) ((ax + 3000) * s), (float) ((ay - 1730) * s), p);
                p.setColor(0xFF33353B); p.setStrokeWidth(8 * s);
                g.drawLine((float) ((ax - 900) * s), (float) ((ay - 2600) * s), (float) ((ax + 700) * s), (float) ((ay + 2600) * s), p);
                File f = new File(c.getCacheDir(), "tiles/" + z + "/" + x + "/" + y + ".png");
                f.getParentFile().mkdirs();
                try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
            }
        }
    }

    Geo.Route route() {
        Geo.Route r = new Geo.Route();
        r.to = new Geo.Place("Kadıköy İskelesi", "Kadıköy, İstanbul", LAT + .0085, LON + .0105);
        int n = 60;
        r.lat = new double[n]; r.lon = new double[n]; r.cum = new double[n];
        for (int i = 0; i < n; i++) {
            double t = i / (n - 1.0);
            // önce kuzeydoğuya, sonra sağa dönüp doğuya
            if (t < .45) { r.lat[i] = LAT + t / .45 * .0045; r.lon[i] = LON + t / .45 * .0026; }
            else { double q = (t - .45) / .55; r.lat[i] = LAT + .0045 + q * .004; r.lon[i] = LON + .0026 + q * .0079; }
            if (i > 0) r.cum[i] = r.cum[i - 1] + Geo.dist(r.lat[i - 1], r.lon[i - 1], r.lat[i], r.lon[i]);
        }
        r.dist = r.cum[n - 1]; r.dur = r.dist / 11;
        Geo.Step a = new Geo.Step(); a.i = 0; a.type = "depart"; a.mod = "straight"; a.name = "Rıhtım Cd."; a.text = "Yola çıkın";
        Geo.Step b = new Geo.Step(); b.i = 27; b.type = "turn"; b.mod = "right"; b.name = "Söğütlüçeşme Cd."; b.text = "Sağa dönün";
        Geo.Step e = new Geo.Step(); e.i = n - 1; e.type = "arrive"; e.mod = "straight"; e.name = ""; e.text = "Varış";
        r.steps.add(a); r.steps.add(b); r.steps.add(e);
        return r;
    }

    void data(Data d, double kmh, double rpm) {
        long now = System.currentTimeMillis();
        d.lat = LAT; d.lon = LON; d.hasPos = true; d.hasFix = true; d.lastFix = now; d.gpsKmh = kmh; d.heading = 31;
        d.obdT = now; d.obdKmh = kmh; d.obdRpm = rpm; d.coolant = 91; d.fuel = 64; d.lph = 5.6; d.ambient = 14; d.obdState = "data";
        d.tripKm = 23.4; d.obdKm = 23.4; d.liters = 1.62;
        d.volt = 14.3; d.mapKpa = 150; d.baro = 101; d.load = 42; d.mil = false; d.dtcCount = 0;
    }

    void save(Bitmap b, String name) throws Exception {
        try (FileOutputStream o = new FileOutputStream(new File(out, name + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }

    @Test public void shots() throws Exception {
        out.mkdirs();
        Context c = RuntimeEnvironment.getApplication();
        tiles(c);
        Data d = Data.get(c);
        Nav nav = Nav.get(c);
        Renderer rd = new Renderer(d, nav, c);
        int W = 1280, H = 720, dpi = 200;
        Rect navVis = new Rect(400, 0, W - 120, H), freeVis = new Rect(0, 0, W - 120, H);
        Geo.Route r = route();
        String only = System.getProperty("only", System.getenv("ONLY"));
        // ısınma: karolar yüklensin
        data(d, 87, 2400);
        nav.route = r; nav.prog = Geo.progress(r, LAT, LON, -1);
        Bitmap bm = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        for (int i = 0; i < 3; i++) { rd.renderTest(new Canvas(bm), W, H, freeVis, dpi, 0); Thread.sleep(900); }
        for (Gauges.Theme t : Gauges.THEMES) {
            if (only != null && !only.isEmpty() && !only.contains(t.id)) continue;
            d.prefs.edit().putString("theme", t.id).putString("mode", "normal").commit();
            data(d, 87, 2400);
            rd.renderTest(new Canvas(bm), W, H, freeVis, dpi, 0); Thread.sleep(150);
            rd.renderTest(new Canvas(bm), W, H, freeVis, dpi, 0);
            save(bm, "t_" + t.id);
            rd.renderTest(new Canvas(bm), W, H, navVis, dpi, 0);
            save(bm, "n_" + t.id);
        }
        if (only == null || only.isEmpty() || only.contains("mode")) {
            for (String m : new String[]{"eco", "sport"}) {
                for (String t : new String[]{"neon", "pist"}) {
                    d.prefs.edit().putString("theme", t).putString("mode", m).commit();
                    data(d, m.equals("sport") ? 134 : 62, m.equals("sport") ? 5900 : 1700);
                    d.accel = m.equals("sport") ? 3.4 : 0;
                    rd.renderTest(new Canvas(bm), W, H, freeVis, dpi, 0);
                    save(bm, "m_" + t + "_" + m);
                }
            }
            // uyarılar: arıza lambası + düşük şarj + pist turbo satırı
            for (String t : new String[]{"neon", "pist"}) {
                d.prefs.edit().putString("theme", t).putString("mode", "sport").commit();
                data(d, 96, 3800); d.mil = true; d.dtcCount = 2; d.volt = 12.4;
                rd.renderTest(new Canvas(bm), W, H, freeVis, dpi, 0);
                save(bm, "w_" + t);
            }
            data(d, 87, 2400);
            // mod geçiş animasyonu
            d.prefs.edit().putString("theme", "neon").putString("mode", "sport").commit();
            rd.renderTest(new Canvas(bm), W, H, freeVis, dpi, System.currentTimeMillis() - 600);
            save(bm, "m_splash");
            // küçük ekran (800x480), rota yok, konum yok
            nav.route = null; nav.prog = null;
            d.prefs.edit().putString("theme", "klasik").putString("mode", "normal").commit();
            Bitmap sm = Bitmap.createBitmap(800, 480, Bitmap.Config.ARGB_8888);
            rd.renderTest(new Canvas(sm), 800, 480, new Rect(0, 0, 720, 480), 160, 0);
            save(sm, "s_klasik_800");
            d.hasPos = false; d.lastFix = 0; d.obdT = 0;
            rd.renderTest(new Canvas(sm), 800, 480, new Rect(0, 0, 720, 480), 160, 0);
            save(sm, "s_nogps_800");
            // tema küçük resimleri
            Gauges g = new Gauges();
            Bitmap all = Bitmap.createBitmap(10 * 170, 170, Bitmap.Config.ARGB_8888);
            Canvas ca = new Canvas(all);
            for (int i = 0; i < Gauges.THEMES.length; i++) ca.drawBitmap(g.thumb(Gauges.THEMES[i].id, "normal", 160), i * 170 + 5, 5, null);
            save(all, "thumbs");
            // uygulama simgesi (adaptif: arka plan + ön plan, yuvarlak maske)
            Bitmap ic = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888);
            Canvas ci = new Canvas(ic);
            android.graphics.Path mask = new android.graphics.Path(); mask.addCircle(216, 216, 216, android.graphics.Path.Direction.CW);
            ci.clipPath(mask);
            for (int id : new int[]{R.drawable.ic_launcher_bg, R.drawable.ic_launcher_fg}) {
                android.graphics.drawable.Drawable dr = c.getDrawable(id); dr.setBounds(-72, -72, 504, 504); dr.draw(ci);
            }
            save(ic, "icon");
        }
    }
}
