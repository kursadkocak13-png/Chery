package com.kocak.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.media.browse.MediaBrowser;
import android.service.media.MediaBrowserService;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/** Koçak Radyo: istasyon listesi çözümleme, kök menü ve kapak görseli */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class RadioTest {
    @Test public void parse() {
        String js = "[{\"stationuuid\":\"a\",\"name\":\"KRAL FM\",\"url_resolved\":\"https://x/kral.m3u8\",\"tags\":\"pop,türkçe\",\"favicon\":\"\"},"
                + "{\"stationuuid\":\"b\",\"name\":\"Kral FM \",\"url_resolved\":\"https://y\"},"
                + "{\"stationuuid\":\"c\",\"name\":\"\",\"url_resolved\":\"https://z\"},"
                + "{\"stationuuid\":\"d\",\"name\":\"Süper FM\",\"url\":\"http://s\",\"url_resolved\":\"\"}]";
        List<MediaService.Item> l = MediaService.parse(js);
        assertEquals(2, l.size());                       // aynı ad tekilleşir, adsız atılır
        assertEquals("r:a", l.get(0).id);
        assertEquals("pop · türkçe", l.get(0).sub);
        assertEquals("Canlı yayın", l.get(1).sub);
        assertTrue(MediaService.parse("bozuk").isEmpty());
        assertEquals("KF", MediaService.initials("KRAL FM"));
        assertEquals("JT", MediaService.initials("JOY TÜRK TURKEY"));
        assertEquals(4, MediaService.fallback().size());
    }

    @Test public void root() throws Exception {
        MediaService s = Robolectric.buildService(MediaService.class).create().get();
        MediaBrowserService.BrowserRoot r = s.onGetRoot("com.google.android.projection.gearhead", 1, null);
        assertEquals(MediaService.ROOT, r.getRootId());
        assertTrue(r.getExtras().getBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED"));
        // tanınmayan çağıran da kökü alır (Android Auto taraması düşmesin) ama telefondaki müzikleri göremez
        org.junit.Assert.assertNotNull(s.onGetRoot("com.example.yabanci", 99999, null));
        assertTrue(!MediaService.trusted("com.example.yabanci", 99999, 1) && MediaService.trusted("com.google.android.projection.gearhead", 99999, 1));
        // kapak görseli
        MediaService.Item it = MediaService.fallback().get(0);
        Bitmap b = MediaService.cover(it);
        assertEquals(512, b.getWidth());
        File out = new File(System.getProperty("shots", "/tmp"), "radio_cover.png");
        try (FileOutputStream o = new FileOutputStream(out)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        // haritasız kadran kapağı (Android Auto medya ekranı)
        int k = 0;
        for (String[] tm : new String[][]{{"neon", "normal"}, {"pist", "sport"}, {"luks", "eco"}}) {
            Gauges g = new Gauges(); g.setup(tm[0], tm[1]);
            Gauges.Frame f = new Gauges.Frame(); f.v = 87 + k * 20; f.rpm = 2400 + k * 1500; f.coolant = 91; f.fuel = 64; f.cons = 6.2; f.volt = 14.2; f.rpmReal = true; f.trip = 23.4; f.limit = 50 + k * 40; f.ambient = 10.5; f.range = 420;
            if (k == 1) { f.mil = true; f.dtc = 1; }
            Bitmap ph = null;
            if (k == 2) ph = android.graphics.BitmapFactory.decodeFile(System.getProperty("shots", "/tmp") + "/car_in.png");
            if (k == 2 && ph == null) { ph = Bitmap.createBitmap(640, 400, Bitmap.Config.ARGB_8888); android.graphics.Canvas pc = new android.graphics.Canvas(ph);
                android.graphics.Paint pp = new android.graphics.Paint(); pp.setShader(new android.graphics.LinearGradient(0, 0, 640, 400, 0xFF3A6EA5, 0xFFE8A040, android.graphics.Shader.TileMode.CLAMP)); pc.drawRect(0, 0, 640, 400, pp);
                pp.setShader(null); pp.setColor(0xFF20242C); pc.drawRoundRect(140, 200, 500, 330, 40, 40, pp); pp.setColor(0xFF101010); pc.drawCircle(220, 330, 45, pp); pc.drawCircle(420, 330, 45, pp); }   // sahte araç fotoğrafı
            Bitmap gb = g.artwork(f, k == 0 ? "♪ KRAL FM" : "Koçak Drive", 1234567, 480, k == 0 ? "light" : k == 1 ? "scene" : "photo", ph);
            try (FileOutputStream o = new FileOutputStream(new File(System.getProperty("shots", "/tmp"), "gauge_art_" + tm[0] + ".png"))) { gb.compress(Bitmap.CompressFormat.PNG, 100, o); }
            k++;
        }
        assertEquals(MediaService.GAUGE, MediaService.gaugeItem().id);
        Bitmap row = Bitmap.createBitmap(4 * 140, 140, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(row);
        String[] n = {"Türk radyoları", "Favoriler", "KRAL FM", "Süper FM"};
        for (int i = 0; i < 4; i++) c.drawBitmap(MediaService.badge(i == 0 ? "📻" : i == 1 ? "★" : MediaService.initials(n[i]), i < 2 ? 0xFFFF3D7F : MediaService.color(n[i]), 128), i * 140 + 6, 6, null);
        try (FileOutputStream o = new FileOutputStream(new File(System.getProperty("shots", "/tmp"), "radio_badges.png"))) { row.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
}
