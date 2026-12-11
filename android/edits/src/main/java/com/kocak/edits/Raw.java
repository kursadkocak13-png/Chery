package com.kocak.edits;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

/**
 * Uygulamanın çalışma biçimi: 44,1 kHz, stereo, iç içe (L,R) little-endian float32 ham dosya.
 * Tüm işlemler akışlıdır; şarkının uzunluğu bellek kullanımını büyütmez.
 */
public final class Raw {
    public static final int SR = 44100;
    public static final int BLOCK = 8192;

    private Raw() { }

    public static long frames(File f) { return f.length() / 8; }

    public static double seconds(File f) { return frames(f) / (double) SR; }

    /** Rastgele erişimli okuyucu */
    public static final class Reader implements Closeable {
        private final RandomAccessFile raf;
        private final FileChannel ch;
        private final ByteBuffer bb = ByteBuffer.allocateDirect(BLOCK * 8).order(ByteOrder.LITTLE_ENDIAN);
        public final long frames;
        private long pos;

        public Reader(File f) throws IOException {
            raf = new RandomAccessFile(f, "r");
            ch = raf.getChannel();
            frames = ch.size() / 8;
        }

        public void seek(long frame) { pos = Math.max(0, Math.min(frames, frame)); }

        public long position() { return pos; }

        /** En fazla n kare okur; okunan kare sayısını döndürür (dosya sonunda 0). */
        public int read(float[] l, float[] r, int off, int n) throws IOException {
            int total = 0;
            while (total < n && pos < frames) {
                int m = (int) Math.min(Math.min(n - total, BLOCK), frames - pos);
                bb.clear().limit(m * 8);
                long p = pos * 8;
                while (bb.hasRemaining()) {
                    int k = ch.read(bb, p);
                    if (k < 0) break;
                    p += k;
                }
                bb.flip();
                int got = bb.remaining() / 8;
                for (int i = 0; i < got; i++) {
                    l[off + total + i] = bb.getFloat();
                    r[off + total + i] = bb.getFloat();
                }
                total += got;
                pos += got;
                if (got < m) break;
            }
            return total;
        }

        public int read(float[] l, float[] r, int n) throws IOException { return read(l, r, 0, n); }

        @Override public void close() throws IOException { raf.close(); }
    }

    public static final class Writer implements Closeable {
        private final BufferedOutputStream os;
        private final ByteBuffer bb = ByteBuffer.allocate(BLOCK * 8).order(ByteOrder.LITTLE_ENDIAN);
        public long frames;

        public Writer(File f) throws IOException {
            os = new BufferedOutputStream(new FileOutputStream(f), 1 << 17);
        }

        public void write(float[] l, float[] r, int off, int n) throws IOException {
            for (int i = 0; i < n; i++) {
                if (bb.remaining() < 8) flush();
                float a = l[off + i], b = r[off + i];
                // NaN/Inf hiçbir zaman dosyaya girmesin
                if (!(a == a) || Float.isInfinite(a)) a = 0f;
                if (!(b == b) || Float.isInfinite(b)) b = 0f;
                bb.putFloat(a);
                bb.putFloat(b);
            }
            frames += n;
        }

        public void write(float[] l, float[] r, int n) throws IOException { write(l, r, 0, n); }

        /** n kare sessizlik */
        public void silence(long n) throws IOException {
            float[] z = new float[BLOCK];
            while (n > 0) { int m = (int) Math.min(n, BLOCK); write(z, z, m); n -= m; }
        }

        private void flush() throws IOException {
            os.write(bb.array(), 0, bb.position());
            bb.clear();
        }

        @Override public void close() throws IOException { flush(); os.close(); }
    }

    /** [from, to) kare aralığını kopyalar */
    public static void copy(Reader in, Writer out, long from, long to) throws IOException {
        float[] l = new float[BLOCK], r = new float[BLOCK];
        in.seek(from);
        long left = to - from;
        while (left > 0) {
            int k = in.read(l, r, (int) Math.min(left, BLOCK));
            if (k <= 0) break;
            out.write(l, r, k);
            left -= k;
        }
    }
}
