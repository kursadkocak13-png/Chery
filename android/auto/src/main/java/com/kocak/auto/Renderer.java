package com.kocak.auto;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import androidx.annotation.NonNull;
import androidx.car.app.SurfaceCallback;
import androidx.car.app.SurfaceContainer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Android Auto harita yüzeyi: 3B eğik harita (gidiş yönü yukarı), temaya göre harita tonu,
 * rota, sıradaki manevra noktası, araç oku ve temanın gösterge düzeni. Ayrı iş parçacığında ~15 kare/sn.
 */
final class Renderer implements SurfaceCallback, Tiles.Ready {
    private final Data d;
    private final Nav nav;
    final Gauges gz = new Gauges();
    private final Tiles tiles;
    private final HandlerThread thread = new HandlerThread("cizim");
    private final Handler h;
    private Surface surface;
    private int W, H, dpi = 160;
    private final Rect visible = new Rect(), stable = new Rect();
    private final Paint tileP = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF dst = new RectF();
    private final Rect src = new Rect();
    private final Matrix M = new Matrix(), inv = new Matrix();
    private final float[] pt = new float[8];

    // harita durumu
    float zoomAdj = 0;              // kullanıcı +/− ile
    private float ox, oy;           // kaydırma (pan) kayması
    private double mapRot, vShown, rShown, tiltShown = -1;
    private long last, splashT0, sweepT0;
    private String lastMode = null, lastTheme = null, tintKey = "";
    private volatile boolean dirty = true;

    Renderer(Data d, Nav nav, android.content.Context c) {
        this.d = d; this.nav = nav;
        tiles = new Tiles(c, this);
        thread.start();
        h = new Handler(thread.getLooper());
        sweepT0 = System.currentTimeMillis();   // açılışta ibreler bir tur atar
    }

    @Override public void tile() { dirty = true; }

    void zoomIn() { zoomAdj = Math.min(3, zoomAdj + .75f); }
    void zoomOut() { zoomAdj = Math.max(-5, zoomAdj - .75f); }
    void recenter() { ox = oy = 0; zoomAdj = 0; }

    // ---------- SurfaceCallback
    @Override
    public void onSurfaceAvailable(@NonNull SurfaceContainer sc) {
        h.post(() -> {
            surface = sc.getSurface(); W = sc.getWidth(); H = sc.getHeight(); dpi = sc.getDpi() > 0 ? sc.getDpi() : 160;
            if (visible.isEmpty()) visible.set(0, 0, W, H);
            loop();
        });
    }
    @Override public void onVisibleAreaChanged(@NonNull Rect r) { h.post(() -> visible.set(r)); }
    @Override public void onStableAreaChanged(@NonNull Rect r) { h.post(() -> stable.set(r)); }
    @Override public void onSurfaceDestroyed(@NonNull SurfaceContainer sc) { h.post(() -> { surface = null; h.removeCallbacksAndMessages(null); }); }
    @Override public void onScroll(float dx, float dy) { h.post(() -> { ox -= dx; oy -= dy; }); }
    @Override public void onScale(float fx, float fy, float s) { h.post(() -> zoomAdj = (float) Math.max(-5, Math.min(3, zoomAdj + Math.log(s) / Math.log(2)))); }

    void destroy() { h.removeCallbacksAndMessages(null); h.post(() -> { surface = null; tiles.shutdown(); thread.quitSafely(); }); }

    private final Runnable loopR = this::loop;
    private void loop() {
        if (surface == null || !surface.isValid()) return;
        try { draw(); } catch (Exception ignored) { }
        h.postDelayed(loopR, 66);
    }

    private void draw() {
        Canvas c;
        try { c = Build.VERSION.SDK_INT >= 28 ? surface.lockHardwareCanvas() : surface.lockCanvas(null); }
        catch (Exception e) { return; }
        try { frame(c); } finally { surface.unlockCanvasAndPost(c); }
    }

    /** Ekran görüntüsü testleri için: yüzey olmadan bir kare çizer */
    void renderTest(Canvas c, int w, int hgt, Rect vis, int dens, long splashAt) {
        W = w; H = hgt; dpi = dens; visible.set(vis);
        sweepT0 = 0; splashT0 = splashAt; lastMode = d.mode(); lastTheme = d.theme();
        last = 0; vShown = Math.max(0, d.speed()); rShown = d.rpm(); mapRot = d.heading; tiltShown = -1;
        frame(c);
    }

    // ---------- Web Mercator
    private static double wx(double lon, int z) { return (lon + 180) / 360 * 256 * (1 << z); }
    private static double wy(double lat, int z) {
        double s = Math.sin(Math.toRadians(Math.max(-85, Math.min(85, lat))));
        return (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * 256 * (1 << z);
    }
    private static int a(int c, float alpha) { return (Math.round(Math.max(0, Math.min(1, alpha)) * 255) << 24) | (c & 0xFFFFFF); }

    /** Zemini X ekseni etrafında eğen perspektif matrisi (kamera uzaklığı D piksel) */
    private final Matrix tiltM = new Matrix();
    private final float[] gsrc = new float[8], gdst = new float[8];
    private Matrix tilt(float deg, float D) {
        double th = Math.toRadians(deg), co = Math.cos(th), si = Math.sin(th);
        float q = 1000;
        float[] g = {-q, -q, q, -q, q, q, -q, q};
        for (int i = 0; i < 8; i += 2) {
            double x = g[i], y = g[i + 1], zz = -y * si, f = D / (D + zz);
            gsrc[i] = g[i]; gsrc[i + 1] = g[i + 1];
            gdst[i] = (float) (x * f); gdst[i + 1] = (float) (y * co * f);
        }
        tiltM.setPolyToPoly(gsrc, 0, gdst, 0, 4);
        return tiltM;
    }

    /** Koyu harita karolarını temanın rengine boyar (ışıklılığı korur) */
    private void updateTint(Gauges.Theme t, String mode) {
        String key = t.id + mode;
        if (key.equals(tintKey)) return;
        tintKey = key;
        int col = t.tint; float s = t.tintS;
        int mc = Gauges.modeColor(mode);
        if (mc != 0) { col = col == 0 ? mc : mix(col, mc, .55f); s = Math.max(s, .3f); }
        if (col == 0 || s <= 0) { ColorMatrix cm = new ColorMatrix(); cm.setScale(1.08f, 1.1f, 1.18f, 1); tileP.setColorFilter(new ColorMatrixColorFilter(cm)); return; }
        float r = Color.red(col) / 255f, g = Color.green(col) / 255f, b = Color.blue(col) / 255f;
        float k = 1.9f, br = 1.12f;
        float[] lum = {.30f, .59f, .11f};
        float[] m = new float[20];
        float[] tc = {r, g, b};
        for (int i = 0; i < 3; i++) {
            float mul = br * ((1 - s) + s * k * tc[i]);
            for (int j = 0; j < 3; j++) m[i * 5 + j] = lum[j] * mul;
            m[i * 5 + 4] = s * tc[i] * 6;      // siyahları hafifçe renge kaldır
        }
        m[18] = 1;
        tileP.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(m)));
    }
    private static int mix(int x, int y, float f) {
        return Color.rgb((int) (Color.red(x) * (1 - f) + Color.red(y) * f), (int) (Color.green(x) * (1 - f) + Color.green(y) * f), (int) (Color.blue(x) * (1 - f) + Color.blue(y) * f));
    }

    private void frame(Canvas c) {
        long now = System.currentTimeMillis();
        double dt = last == 0 ? 0 : Math.min(.2, (now - last) / 1000.0);
        last = now;
        String mode = d.mode(), theme = d.theme();
        if (lastMode != null && !lastMode.equals(mode)) { splashT0 = now; sweepT0 = now; }
        else if (lastTheme != null && !lastTheme.equals(theme)) sweepT0 = now;
        lastMode = mode; lastTheme = theme;
        gz.setup(theme, mode);
        Gauges.Theme th = gz.current();
        int ac = gz.accent();
        float dp = dpi / 160f;
        updateTint(th, mode);

        // yumuşatılmış değerler
        double sp = d.speed(), k = mode.equals("sport") ? 6 : mode.equals("eco") ? 2.5 : 4;
        vShown += (Math.max(0, sp) - vShown) * Math.min(1, dt * k);
        rShown += (d.rpm() - rShown) * Math.min(1, dt * 5);
        double want = d.heading, dd = ((want - mapRot + 540) % 360) - 180;
        mapRot = (mapRot + dd * Math.min(1, dt * 3) + 360) % 360;
        boolean panning = ox != 0 || oy != 0;
        double tiltWant = panning ? 0 : th.tilt;
        tiltShown = tiltShown < 0 ? tiltWant : tiltShown + (tiltWant - tiltShown) * Math.min(1, dt * 3);

        int bg = 0xFF0A0D14;
        c.drawColor(bg);
        Rect v = visible.isEmpty() ? new Rect(0, 0, W, H) : visible;
        boolean mapL = th.layout.equals("map");
        float carX = v.centerX() + ox, carY = v.top + v.height() * (mapL ? .66f : .6f) + oy;

        if (d.hasPos) drawMap(c, v, carX, carY, sp, ac, dp, now);
        else waiting(c, v, now, ac, dp);

        // ufuk sisi (uzak harita yumuşakça kaybolur) ve alt karartma (göstergeler okunaklı)
        float fogH = v.height() * (.18f + (float) tiltShown / 200f);
        p.reset(); p.setShader(new LinearGradient(0, 0, 0, v.top + fogH, new int[]{bg, a(bg, .75f), a(bg, 0)}, new float[]{0, .45f, 1}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, W, v.top + fogH, p);
        float sh = v.height() * (mapL ? .35f : .55f);
        p.reset(); p.setShader(new LinearGradient(0, v.bottom - sh, 0, v.bottom, 0x00000000, mapL ? 0x88000000 : 0xB0000000, Shader.TileMode.CLAMP));
        c.drawRect(0, v.bottom - sh, W, H, p);

        // SPORT: devirle artan kırmızı kenar parlaması
        if (mode.equals("sport")) {
            float in = (float) Math.max(0, Math.min(1, (rShown - 3000) / 3500));
            if (in > 0) {
                p.reset();
                p.setShader(new RadialGradient(W / 2f, H / 2f, Math.max(W, H) * .75f, new int[]{0, 0, a(0xFFFF1030, .55f * in)}, new float[]{0, .62f, 1}, Shader.TileMode.CLAMP));
                c.drawRect(0, 0, W, H, p);
            }
        }

        // ---- göstergeler
        Gauges.Frame f = new Gauges.Frame();
        f.v = vShown; f.rpm = rShown; f.noSpeed = sp < 0; f.rpmReal = d.rpmReal(); f.accel = d.accel(); f.gear = d.gear();
        f.coolant = d.obdFresh() ? d.coolant : Double.NaN; f.fuel = d.obdFresh() ? d.fuel : Double.NaN;
        f.ambient = d.obdFresh() ? d.ambient : Double.NaN;
        f.cons = d.consumption(); f.consUnit = d.consUnit(); f.avg = d.avgL100(); f.range = d.range(); f.trip = d.tripKm;
        f.limit = d.limit();
        if (d.obdFresh()) { f.volt = d.volt; f.boost = d.boost(); f.load = d.load; f.mil = d.mil; f.dtc = Math.max(0, d.dtcCount); f.lowVolt = d.lowVolt(); }
        Geo.Progress pg = nav.prog; Geo.Route rt = nav.route;
        if (rt != null && pg != null && pg.step > 0 && pg.step - 1 < rt.steps.size()) f.road = rt.steps.get(pg.step - 1).name;
        // ibre süpürme (açılış, tema ve mod değişimi)
        double sw = (now - sweepT0) / 1600.0;
        if (sw >= 0 && sw < 1) { double s2 = Math.sin(sw * Math.PI); f.v = vShown + (220 - vShown) * s2; f.rpm = rShown + (7000 - rShown) * s2; f.noSpeed = false; }
        gz.cockpit(c, v, f, now, dp);

        gz.text(c, "© OpenStreetMap © CARTO", v.centerX(), v.bottom - 6 * dp, 8.5f * dp, 0x59FFFFFF, 500);

        // ---- mod değişim animasyonu
        double spT = (now - splashT0) / 1900.0;
        if (splashT0 > 0 && spT >= 0 && spT < 1) gz.splash(c, W, H, (float) spT);
        dirty = false;
    }

    // ---------- harita
    private void drawMap(Canvas c, Rect v, float carX, float carY, double sp, int ac, float dp, long now) {
        double spd = Math.max(0, sp);
        double zf = (spd > 100 ? 15.2 : spd > 60 ? 15.9 : spd > 25 ? 16.6 : 17.1) + zoomAdj;
        int z = (int) Math.floor(zf);
        z = Math.max(3, Math.min(19, z));
        float scale = (float) (Math.pow(2, zf - z) * dp);
        double cx = wx(d.lon, z), cy = wy(d.lat, z);

        // zemin → ekran matrisi: döndür, eğ (perspektif), araca taşı
        M.reset();
        M.postRotate((float) -mapRot);
        if (tiltShown > .5) M.postConcat(tilt((float) tiltShown, H * 1.7f));
        M.postTranslate(carX, carY);
        M.invert(inv);

        // görünen zemin alanı → gereken karolar
        pt[0] = 0; pt[1] = 0; pt[2] = W; pt[3] = 0; pt[4] = 0; pt[5] = H; pt[6] = W; pt[7] = H;
        inv.mapPoints(pt);
        float lim = Math.max(W, H) * 3.2f;
        float gx0 = Float.MAX_VALUE, gy0 = Float.MAX_VALUE, gx1 = -Float.MAX_VALUE, gy1 = -Float.MAX_VALUE;
        for (int i = 0; i < 8; i += 2) {
            float x = Math.max(-lim, Math.min(lim, pt[i])), y = Math.max(-lim, Math.min(lim, pt[i + 1]));
            gx0 = Math.min(gx0, x); gx1 = Math.max(gx1, x); gy0 = Math.min(gy0, y); gy1 = Math.max(gy1, y);
        }
        int x0 = (int) Math.floor((cx + gx0 / scale) / 256), x1 = (int) Math.floor((cx + gx1 / scale) / 256);
        int y0 = (int) Math.floor((cy + gy0 / scale) / 256), y1 = (int) Math.floor((cy + gy1 / scale) / 256);
        List<int[]> want = new ArrayList<>();
        int ctx = (int) Math.floor(cx / 256), cty = (int) Math.floor(cy / 256);
        for (int ty = y0; ty <= y1; ty++) for (int tx = x0; tx <= x1; tx++) want.add(new int[]{tx, ty, (tx - ctx) * (tx - ctx) + (ty - cty) * (ty - cty)});
        Collections.sort(want, (p1, p2) -> p1[2] - p2[2]);   // yakın karolar önce iner
        if (want.size() > 160) want = want.subList(0, 160);

        c.save();
        c.concat(M);
        for (int[] tt : want) {
            int tx = tt[0], ty = tt[1];
            dst.set((float) ((tx * 256 - cx) * scale), (float) ((ty * 256 - cy) * scale), (float) (((tx + 1) * 256 - cx) * scale), (float) (((ty + 1) * 256 - cy) * scale));
            dst.inset(-.6f, -.6f);   // karo aralarında çizgi kalmasın
            Bitmap b = tiles.get(z, tx, ty);
            if (b != null) { c.drawBitmap(b, null, dst, tileP); continue; }
            // yedek: bir üst seviyedeki karonun ilgili çeyreği
            Bitmap pb = z > 3 ? tiles.peek(z - 1, tx >> 1, ty >> 1) : null;
            if (pb != null) {
                int hw = pb.getWidth() / 2;
                src.set((tx & 1) * hw, (ty & 1) * hw, (tx & 1) * hw + hw, (ty & 1) * hw + hw);
                c.drawBitmap(pb, src, dst, tileP);
            }
        }

        // rota
        Geo.Route r = nav.route;
        Geo.Progress pr = nav.prog;
        if (r != null) {
            path.reset();
            int startI = pr != null ? pr.idx : 0;
            path.moveTo(0, 0);
            for (int i = startI; i < r.lat.length; i++)
                path.lineTo((float) ((wx(r.lon[i], z) - cx) * scale), (float) ((wy(r.lat[i], z) - cy) * scale));
            p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            p.setStrokeWidth(dp * 17); p.setColor(0x99000000); c.drawPath(path, p);
            p.setStrokeWidth(dp * 12); p.setColor(mix(ac, 0xFF000000, .45f) | 0xFF000000); c.drawPath(path, p);
            p.setStrokeWidth(dp * 8.5f); p.setColor(ac); p.setShadowLayer(dp * 6, 0, 0, a(ac, .7f)); c.drawPath(path, p);
            p.clearShadowLayer();
            p.setStrokeWidth(dp * 2.5f); p.setColor(0x73FFFFFF); c.drawPath(path, p);
            // sıradaki manevra noktası
            if (pr != null && pr.next != null && pr.next.i < r.lat.length) {
                float mx = (float) ((wx(r.lon[pr.next.i], z) - cx) * scale), my = (float) ((wy(r.lat[pr.next.i], z) - cy) * scale);
                p.reset(); p.setAntiAlias(true); p.setColor(Color.WHITE); c.drawCircle(mx, my, dp * 9, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp * 3.5f); p.setColor(ac); c.drawCircle(mx, my, dp * 9, p);
                p.setStyle(Paint.Style.FILL); p.setColor(mix(ac, 0xFF000000, .3f) | 0xFF000000); c.drawCircle(mx, my, dp * 3.5f, p);
            }
        }

        // araç: zemin gölgesi, nabız halkası, iki yüzlü ok (perspektifle zemine yatar)
        c.rotate((float) (d.heading));
        float s = dp * 19;
        double pulse = (now % 2000) / 2000.0;
        p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp * 2); p.setColor(a(ac, (float) (.6 * (1 - pulse))));
        c.drawCircle(0, 0, s * (1.2f + 1.8f * (float) pulse), p);
        p.reset(); p.setAntiAlias(true); p.setShader(new RadialGradient(0, s * .25f, s * 1.6f, a(ac, .35f), 0, Shader.TileMode.CLAMP));
        c.drawCircle(0, s * .25f, s * 1.6f, p);
        p.reset(); p.setAntiAlias(true); p.setColor(0x88000000); p.setShadowLayer(s * .4f, 0, s * .25f, 0xAA000000);
        path.reset(); path.moveTo(0, -s * 1.05f); path.lineTo(s * .78f, s * .9f); path.lineTo(0, s * .5f); path.lineTo(-s * .78f, s * .9f); path.close();
        c.drawPath(path, p);
        // sol yüz (aydınlık) ve sağ yüz (gölgeli)
        p.reset(); p.setAntiAlias(true);
        path.reset(); path.moveTo(0, -s); path.lineTo(0, s * .45f); path.lineTo(-s * .72f, s * .82f); path.close();
        p.setColor(mix(ac, 0xFFFFFFFF, .35f) | 0xFF000000); c.drawPath(path, p);
        path.reset(); path.moveTo(0, -s); path.lineTo(s * .72f, s * .82f); path.lineTo(0, s * .45f); path.close();
        p.setColor(mix(ac, 0xFF000000, .3f) | 0xFF000000); c.drawPath(path, p);
        path.reset(); path.moveTo(0, -s); path.lineTo(s * .72f, s * .82f); path.lineTo(0, s * .45f); path.lineTo(-s * .72f, s * .82f); path.close();
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp * 2.2f); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(Color.WHITE); c.drawPath(path, p);
        c.restore();

        // hedef iğnesi (ekranda dik durur)
        if (r != null && r.to != null) {
            pt[0] = (float) ((wx(r.to.lon, z) - cx) * scale); pt[1] = (float) ((wy(r.to.lat, z) - cy) * scale);
            M.mapPoints(pt, 0, pt, 0, 1);
            if (pt[0] > -50 && pt[0] < W + 50 && pt[1] > v.top + v.height() * .12f && pt[1] < H + 50) pin(c, pt[0], pt[1], dp);
        }
    }

    private void pin(Canvas c, float x, float y, float dp) {
        float s = dp * 15;
        p.reset(); p.setAntiAlias(true); p.setColor(0x66000000); c.drawOval(x - s * .55f, y - s * .18f, x + s * .55f, y + s * .18f, p);
        path.reset();
        path.moveTo(x, y);
        path.cubicTo(x - s * .35f, y - s * .9f, x - s, y - s * 1.3f, x - s, y - s * 2f);
        path.arcTo(new RectF(x - s, y - s * 3f, x + s, y - s), 180, 180);
        path.cubicTo(x + s, y - s * 1.3f, x + s * .35f, y - s * .9f, x, y);
        path.close();
        p.setColor(0xFFFF3D7F); p.setShadowLayer(dp * 6, 0, dp * 2, 0x99000000); c.drawPath(path, p);
        p.clearShadowLayer(); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp * 2); p.setColor(Color.WHITE); c.drawPath(path, p);
        p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); c.drawCircle(x, y - s * 2f, s * .38f, p);
    }

    /** Konum yokken: hafif ızgara ve nabız atan GPS simgesi */
    private void waiting(Canvas c, Rect v, long now, int ac, float dp) {
        p.reset(); p.setStrokeWidth(1); p.setColor(0x0FFFFFFF);
        float g = 48 * dp;
        for (float x = (now / 40f) % g - g; x < W; x += g) c.drawLine(x, 0, x, H, p);
        for (float y = 0; y < H; y += g) c.drawLine(0, y, W, y, p);
        float cx = v.centerX(), cy = v.top + v.height() * .36f;
        double ph = (now % 1600) / 1600.0;
        p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp * 2.5f);
        for (int i = 0; i < 2; i++) { double q = (ph + i * .5) % 1; p.setColor(a(ac, (float) (1 - q) * .8f)); c.drawCircle(cx, cy, dp * (14 + 40 * (float) q), p); }
        p.setStyle(Paint.Style.FILL); p.setColor(ac); c.drawCircle(cx, cy, dp * 9, p);
        gz.text(c, "Konum bekleniyor", cx, cy + dp * 70, dp * 22, Color.WHITE, 700);
        gz.text(c, "Telefonda konum izni ve GPS açık olmalı", cx, cy + dp * 98, dp * 14, 0xFF8592A8, 500);
    }
}
