package com.kocak.auto;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Harita karoları (CARTO koyu tema, OpenStreetMap verisi): bellek + disk önbelleği.
 * Disk önbelleği sayesinde daha önce geçilen yerler internetsiz de görünür.
 */
final class Tiles {
    interface Ready { void tile(); }

    private final File dir;
    private final Ready ready;
    private final LruCache<String, Bitmap> mem = new LruCache<String, Bitmap>(48 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private final Set<String> pending = Collections.synchronizedSet(new HashSet<>());
    private final Set<String> failed = Collections.synchronizedSet(new HashSet<>());
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private static final String[] SUB = {"a", "b", "c", "d"};

    Tiles(Context c, Ready ready) {
        dir = new File(c.getCacheDir(), "tiles");
        this.ready = ready;
    }

    /** Hazırsa karo; değilse indirmeyi başlatır ve null döner */
    Bitmap get(int z, int x, int y) {
        int n = 1 << z;
        x = ((x % n) + n) % n;
        if (y < 0 || y >= n) return null;
        final String k = z + "/" + x + "/" + y;
        Bitmap b = mem.get(k);
        if (b != null || failed.contains(k) || !pending.add(k)) return b;
        final int fx = x, fy = y;
        pool.execute(() -> {
            try {
                Bitmap bm = load(z, fx, fy);
                if (bm != null) { mem.put(k, bm); ready.tile(); } else failed.add(k);
            } catch (Throwable t) { /* internet yok: sonra tekrar denenir */ }
            finally { pending.remove(k); }
        });
        return null;
    }

    /** Hazırsa döner, indirme başlatmaz (yedek olarak üst seviye karo için) */
    Bitmap peek(int z, int x, int y) {
        int n = 1 << z;
        x = ((x % n) + n) % n;
        return mem.get(z + "/" + x + "/" + y);
    }

    private Bitmap load(int z, int x, int y) throws Exception {
        File f = new File(dir, z + "/" + x + "/" + y + ".png");
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < 30L * 86400000) {
            Bitmap b = BitmapFactory.decodeFile(f.getPath());
            if (b != null) return b;
        }
        String u = "https://" + SUB[(x + y) & 3] + ".basemaps.cartocdn.com/dark_all/" + z + "/" + x + "/" + y + "@2x.png";
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(6000); c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", Geo.UA);
        try {
            int code = c.getResponseCode();
            if (code == 404) return null;
            if (code != 200) throw new java.io.IOException("karo " + code);
            byte[] data;
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] buf = new byte[16384]; int n;
                while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
                data = o.toByteArray();
            }
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (b != null) {
                //noinspection ResultOfMethodCallIgnored
                f.getParentFile().mkdirs();
                try (FileOutputStream o = new FileOutputStream(f)) { o.write(data); } catch (Exception ignored) { }
            }
            return b;
        } finally { c.disconnect(); }
    }

    void shutdown() { pool.shutdownNow(); mem.evictAll(); }
}
