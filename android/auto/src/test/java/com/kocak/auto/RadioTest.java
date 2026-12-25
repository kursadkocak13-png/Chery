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
        Bitmap row = Bitmap.createBitmap(4 * 140, 140, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas c = new android.graphics.Canvas(row);
        String[] n = {"Türk radyoları", "Favoriler", "KRAL FM", "Süper FM"};
        for (int i = 0; i < 4; i++) c.drawBitmap(MediaService.badge(i == 0 ? "📻" : i == 1 ? "★" : MediaService.initials(n[i]), i < 2 ? 0xFFFF3D7F : MediaService.color(n[i]), 128), i * 140 + 6, 6, null);
        try (FileOutputStream o = new FileOutputStream(new File(System.getProperty("shots", "/tmp"), "radio_badges.png"))) { row.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
}
