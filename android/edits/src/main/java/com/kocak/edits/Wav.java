package com.kocak.edits;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** WAV okuma (PCM 16/24/32, float32) ve parça parça yazma (16 bit veya float32) */
public final class Wav {
    private Wav() { }

    public static final class Info {
        public int channels, sampleRate, bits;
        public boolean isFloat;
        public long dataOffset, dataBytes;
        public long frames() { return dataBytes / ((long) channels * (bits / 8)); }
    }

    public static Info readInfo(File f) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            byte[] h = new byte[12];
            r.readFully(h);
            if (h[0] != 'R' || h[1] != 'I' || h[2] != 'F' || h[3] != 'F' || h[8] != 'W' || h[9] != 'A' || h[10] != 'V' || h[11] != 'E')
                throw new IOException("WAV değil");
            Info in = new Info();
            long pos = 12, len = r.length();
            byte[] ch = new byte[8];
            while (pos + 8 <= len) {
                r.seek(pos);
                r.readFully(ch);
                String id = new String(ch, 0, 4, "US-ASCII");
                long size = ByteBuffer.wrap(ch, 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt() & 0xFFFFFFFFL;
                if (id.equals("fmt ")) {
                    byte[] fmt = new byte[(int) Math.min(size, 40)];
                    r.readFully(fmt);
                    ByteBuffer b = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN);
                    int tag = b.getShort(0) & 0xFFFF;
                    in.channels = b.getShort(2);
                    in.sampleRate = b.getInt(4);
                    in.bits = b.getShort(14);
                    if (tag == 0xFFFE && fmt.length >= 26) tag = b.getShort(24) & 0xFFFF; // WAVE_FORMAT_EXTENSIBLE
                    in.isFloat = tag == 3;
                } else if (id.equals("data")) {
                    in.dataOffset = pos + 8;
                    in.dataBytes = Math.min(size == 0 ? len - pos - 8 : size, len - pos - 8);
                    break;
                }
                pos += 8 + size + (size & 1);
            }
            if (in.channels == 0 || in.dataOffset == 0) throw new IOException("WAV başlığı okunamadı");
            return in;
        }
    }

    /** WAV'ı 44,1 kHz değilse bile olduğu gibi okuyup stereo float ham dosyaya yazar (masaüstü testleri ve WAV girişleri için) */
    public static long toRawStereo(File wav, File raw) throws IOException {
        Info in = readInfo(wav);
        int bps = in.bits / 8, frameBytes = bps * in.channels;
        long frames = in.frames();
        try (DataInputStream is = new DataInputStream(new java.io.BufferedInputStream(new FileInputStream(wav), 1 << 16));
             OutputStream os = new BufferedOutputStream(new FileOutputStream(raw), 1 << 16)) {
            is.skipBytes((int) in.dataOffset);
            byte[] fb = new byte[frameBytes];
            ByteBuffer out = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN);
            for (long i = 0; i < frames; i++) {
                is.readFully(fb);
                ByteBuffer b = ByteBuffer.wrap(fb).order(ByteOrder.LITTLE_ENDIAN);
                float l = sample(b, 0, in), r = in.channels > 1 ? sample(b, bps, in) : l;
                out.clear(); out.putFloat(l); out.putFloat(r);
                os.write(out.array());
            }
        }
        return frames;
    }

    private static float sample(ByteBuffer b, int off, Info in) {
        switch (in.bits) {
            case 16: return b.getShort(off) / 32768f;
            case 24: { int v = (b.get(off) & 0xFF) | (b.get(off + 1) & 0xFF) << 8 | b.get(off + 2) << 16; return v / 8388608f; }
            case 32: return in.isFloat ? b.getFloat(off) : b.getInt(off) / 2147483648f;
            default: return ((b.get(off) & 0xFF) - 128) / 128f;
        }
    }

    /** Akışlı WAV yazıcı: başlık kapanışta düzeltilir */
    public static final class Writer implements Closeable {
        private final RandomAccessFile file;
        private final BufferedOutputStream os;
        private final boolean f32;
        private final int channels, rate, bits;
        private long dataBytes;
        private final ByteBuffer buf = ByteBuffer.allocate(1 << 16).order(ByteOrder.LITTLE_ENDIAN);

        public Writer(File f, int rate, int channels, boolean float32) throws IOException {
            this(f, rate, channels, float32 ? 32 : 16);
        }

        /** bits: 16, 24 (tam sayı) ya da 32 (float) */
        public Writer(File f, int rate, int channels, int bits) throws IOException {
            this.file = new RandomAccessFile(f, "rw");
            file.setLength(0);
            this.os = new BufferedOutputStream(new FileOutputStream(file.getFD()), 1 << 16);
            this.f32 = bits == 32; this.bits = bits; this.channels = channels; this.rate = rate;
            os.write(header(0));
        }

        private byte[] header(long data) {
            int bps = bits / 8;
            ByteBuffer h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
            h.put("RIFF".getBytes()); h.putInt((int) Math.min(0xFFFFFFFFL, 36 + data)); h.put("WAVE".getBytes());
            h.put("fmt ".getBytes()); h.putInt(16); h.putShort((short) (f32 ? 3 : 1)); h.putShort((short) channels);
            h.putInt(rate); h.putInt(rate * channels * bps); h.putShort((short) (channels * bps)); h.putShort((short) (bps * 8));
            h.put("data".getBytes()); h.putInt((int) Math.min(0xFFFFFFFFL, data));
            return h.array();
        }

        /** Stereo (ya da mono için r=null) örnekler */
        public void write(float[] l, float[] r, int n) throws IOException {
            for (int i = 0; i < n; i++) {
                if (buf.remaining() < 8) flushBuf();
                put(l[i]);
                if (channels > 1) put(r != null ? r[i] : l[i]);
            }
        }

        private void put(float v) {
            if (f32) { buf.putFloat(v); dataBytes += 4; return; }
            float c = v < -1f ? -1f : v > 1f ? 1f : v;
            if (bits == 24) {
                int x = Math.round(c * 8388607f);
                buf.put((byte) x); buf.put((byte) (x >> 8)); buf.put((byte) (x >> 16));
                dataBytes += 3;
            } else {
                buf.putShort((short) Math.round(c * 32767f));
                dataBytes += 2;
            }
        }

        private void flushBuf() throws IOException {
            os.write(buf.array(), 0, buf.position());
            buf.clear();
        }

        @Override
        public void close() throws IOException {
            flushBuf();
            os.flush();
            file.seek(0);
            file.write(header(dataBytes));
            file.close();
        }
    }
}
