package com.kocak.auto;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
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

/**
 * Android Auto harita yüzeyi: tam ekran harita (gidiş yönü yukarı), rota çizgisi, araç simgesi,
 * altta yarı saydam hız ve devir kadranları. Ayrı bir iş parçacığında ~15 kare/sn çizilir.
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
    private final Paint tileP = new Paint(Paint.FILTER_BITMAP_FLAG), p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF dst = new RectF();
    private final Rect src = new Rect();

    // harita durumu
    float zoomAdj = 0;              // kullanıcı +/− ile
    private float ox, oy;           // kaydırma (pan) kayması
    private double mapRot, vShown, rShown;
    private long last, splashT0, sweepT0;
    private String lastMode = null, lastTheme = null;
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

    // ---------- Web Mercator
    private static double wx(double lon, int z) { return (lon + 180) / 360 * 256 * (1 << z); }
    private static double wy(double lat, int z) {
        double s = Math.sin(Math.toRadians(Math.max(-85, Math.min(85, lat))));
        return (0.5 - Math.log((1 + s) / (1 - s)) / (4 * Math.PI)) * 256 * (1 << z);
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
        int ac = gz.accent();

        // yumuşatılmış değerler
        double sp = d.speed(), k = mode.equals("sport") ? 6 : mode.equals("eco") ? 2.5 : 4;
        vShown += (Math.max(0, sp) - vShown) * Math.min(1, dt * k);
        rShown += (d.rpm() - rShown) * Math.min(1, dt * 5);
        double want = d.heading, dd = ((want - mapRot + 540) % 360) - 180;
        mapRot = (mapRot + dd * Math.min(1, dt * 3) + 360) % 360;

        c.drawColor(0xFF0A0D14);
        Rect v = visible.isEmpty() ? new Rect(0, 0, W, H) : visible;
        float carX = v.centerX() + ox, carY = v.top + v.height() * .58f + oy;

        // ---- harita
        if (d.hasPos) {
            double spd = Math.max(0, sp);
            double zf = (spd > 100 ? 15 : spd > 60 ? 15.75 : spd > 25 ? 16.5 : 17) + zoomAdj;
            int z = (int) Math.floor(zf);
            z = Math.max(3, Math.min(19, z));
            float scale = (float) (Math.pow(2, zf - z) * dpi / 160.0);
            double cx = wx(d.lon, z), cy = wy(d.lat, z);
            c.save();
            c.translate(carX, carY);
            c.rotate((float) -mapRot);
            double R = Math.hypot(W, H) / scale;
            int x0 = (int) Math.floor((cx - R) / 256), x1 = (int) Math.floor((cx + R) / 256);
            int y0 = (int) Math.floor((cy - R) / 256), y1 = (int) Math.floor((cy + R) / 256);
            for (int ty = y0; ty <= y1; ty++) for (int tx = x0; tx <= x1; tx++) {
                dst.set((float) ((tx * 256 - cx) * scale), (float) ((ty * 256 - cy) * scale), (float) (((tx + 1) * 256 - cx) * scale), (float) (((ty + 1) * 256 - cy) * scale));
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
            if (r != null) {
                path.reset();
                int startI = nav.prog != null ? nav.prog.idx : 0;
                boolean first = true;
                for (int i = startI; i < r.lat.length; i++) {
                    float px = (float) ((wx(r.lon[i], z) - cx) * scale), py = (float) ((wy(r.lat[i], z) - cy) * scale);
                    if (first) { path.moveTo(0, 0); path.lineTo(px, py); first = false; } else path.lineTo(px, py);
                }
                p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
                p.setStrokeWidth(dpi / 160f * 13); p.setColor(0xCC000000); c.drawPath(path, p);
                p.setStrokeWidth(dpi / 160f * 8); p.setColor(ac); c.drawPath(path, p);
                float ex = (float) ((wx(r.to.lon, z) - cx) * scale), ey = (float) ((wy(r.to.lat, z) - cy) * scale);
                p.reset(); p.setAntiAlias(true); p.setColor(0xFFFF3D7F); c.drawCircle(ex, ey, dpi / 160f * 10, p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setColor(Color.WHITE); c.drawCircle(ex, ey, dpi / 160f * 10, p);
            }
            // araç simgesi
            c.rotate((float) (d.heading));
            float s = dpi / 160f * 22;
            path.reset(); path.moveTo(0, -s); path.lineTo(s * .7f, s * .85f); path.lineTo(0, s * .45f); path.lineTo(-s * .7f, s * .85f); path.close();
            p.reset(); p.setAntiAlias(true); p.setColor(ac); p.setShadowLayer(s * .6f, 0, 0, ac); c.drawPath(path, p);
            p.reset(); p.setAntiAlias(true); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3); p.setStrokeJoin(Paint.Join.ROUND); p.setColor(Color.WHITE); c.drawPath(path, p);
            c.restore();
        } else {
            gz.text(c, "Konum bekleniyor… (telefonda konum izni ve GPS açık olmalı)", v.centerX(), v.top + v.height() * .4f, v.height() * .045f, 0xFF8592A8, 600);
        }

        // kenar karartması: kadranlar okunaklı kalsın, harita ortada net
        p.reset();
        p.setShader(new LinearGradient(0, v.bottom - v.height() * .55f, 0, v.bottom, 0x00000000, 0x99000000, Shader.TileMode.CLAMP));
        c.drawRect(v.left, v.bottom - v.height() * .55f, v.right, v.bottom, p);

        // ---- kadranlar
        Gauges.Frame f = new Gauges.Frame();
        f.v = vShown; f.rpm = rShown; f.noSpeed = sp < 0; f.rpmReal = d.rpmReal(); f.accel = d.accel(); f.gear = d.gear();
        f.coolant = d.obdFresh() ? d.coolant : Double.NaN; f.fuel = d.obdFresh() ? d.fuel : Double.NaN;
        f.cons = d.consumption(); f.consUnit = d.consUnit(); f.avg = d.avgL100(); f.range = d.range(); f.trip = d.tripKm;
        f.limit = d.prefs.getInt("limit", 120);
        // ibre süpürme (açılış, tema ve mod değişimi)
        double sw = (now - sweepT0) / 1600.0;
        if (sw >= 0 && sw < 1) { double s2 = Math.sin(sw * Math.PI); f.v = vShown + (220 - vShown) * s2; f.rpm = rShown + (7000 - rShown) * s2; f.noSpeed = false; }

        if (gz.current().face.equals("minimal")) {
            float pw = v.width() * .26f, ph = v.height() * .5f, py = v.bottom - ph - v.height() * .04f;
            gz.minimalLeft(c, v.left + v.width() * .02f, py, pw, ph, f);
            gz.minimalRight(c, v.right - pw - v.width() * .02f, py, pw, ph, f);
        } else {
            float r = Math.min(v.height() * .3f, v.width() * .14f);
            float cy2 = v.bottom - r * 1.05f;
            gz.speedDial(c, v.left + r * 1.15f, cy2, r, f, (now / 400) % 2 == 0);
            gz.rpmDial(c, v.right - r * 1.15f, cy2, r, f, now);
        }
        gz.text(c, "© OpenStreetMap © CARTO", v.centerX(), v.bottom - 8, 10 * dpi / 160f, 0x66FFFFFF, 500);

        // ---- mod değişim yazısı
        double spT = (now - splashT0) / 1900.0;
        if (splashT0 > 0 && spT < 1) gz.splash(c, W, H, (float) spT);
        dirty = false;
    }
}
