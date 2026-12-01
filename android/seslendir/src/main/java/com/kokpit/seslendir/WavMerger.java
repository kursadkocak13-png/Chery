package com.kokpit.seslendir;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/** Ses motorunun ürettiği WAV parçalarını, aralarına kısa sessizlik koyarak tek dosyada birleştirir. */
final class WavMerger {
    private WavMerger() { }

    private static final class Part {
        byte[] fmt;
        long dataOffset;
        long dataLength;
    }

    /** gapsMs[i]: i. parçadan önce eklenecek sessizlik (ilk parça için yok sayılır) */
    static void merge(List<File> files, File out, int[] gapsMs) throws IOException {
        Part[] parts = new Part[files.size()];
        byte[] fmt = null;
        long total = 0;
        for (int i = 0; i < parts.length; i++) {
            parts[i] = read(files.get(i));
            if (fmt == null) fmt = parts[i].fmt;
            else if (!Arrays.equals(fmt, parts[i].fmt)) throw new IOException("parçaların ses biçimi farklı");
            total += parts[i].dataLength;
        }
        if (fmt == null || fmt.length < 16) throw new IOException("ses verisi yok");

        int sampleRate = le32(fmt, 4);
        int blockAlign = le16(fmt, 12);
        long[] gaps = new long[parts.length];
        for (int i = 1; i < parts.length; i++) {
            gaps[i] = (long) sampleRate * gapsMs[i] / 1000 * blockAlign;
            total += gaps[i];
        }
        if (total > 0xFFFFFFFFL - 64) throw new IOException("ses dosyası çok büyük");

        try (OutputStream os = new BufferedOutputStream(new FileOutputStream(out), 1 << 16)) {
            os.write("RIFF".getBytes(StandardCharsets.US_ASCII));
            writeLe32(os, 4 + 8 + fmt.length + 8 + total);
            os.write("WAVEfmt ".getBytes(StandardCharsets.US_ASCII));
            writeLe32(os, fmt.length);
            os.write(fmt);
            os.write("data".getBytes(StandardCharsets.US_ASCII));
            writeLe32(os, total);

            byte[] buf = new byte[1 << 16];
            byte[] silence = new byte[buf.length];
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) {
                    long left = gaps[i];
                    while (left > 0) { int n = (int) Math.min(left, silence.length); os.write(silence, 0, n); left -= n; }
                }
                try (RandomAccessFile r = new RandomAccessFile(files.get(i), "r")) {
                    r.seek(parts[i].dataOffset);
                    long left = parts[i].dataLength;
                    while (left > 0) {
                        int n = r.read(buf, 0, (int) Math.min(left, buf.length));
                        if (n < 0) break;
                        os.write(buf, 0, n);
                        left -= n;
                    }
                }
            }
        }
    }

    private static Part read(File f) throws IOException {
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            long len = r.length();
            byte[] head = new byte[12];
            r.readFully(head);
            if (!new String(head, 0, 4, StandardCharsets.US_ASCII).equals("RIFF")
                    || !new String(head, 8, 4, StandardCharsets.US_ASCII).equals("WAVE")) {
                throw new IOException("WAV değil");
            }
            Part p = new Part();
            byte[] ch = new byte[8];
            long pos = 12;
            while (pos + 8 <= len) {
                r.seek(pos);
                r.readFully(ch);
                String id = new String(ch, 0, 4, StandardCharsets.US_ASCII);
                long size = le32(ch, 4) & 0xFFFFFFFFL;
                if (id.equals("fmt ")) {
                    p.fmt = new byte[(int) Math.min(size, 64)];
                    r.readFully(p.fmt);
                } else if (id.equals("data")) {
                    p.dataOffset = pos + 8;
                    // Akış olarak yazılmış dosyalarda boyut 0 veya hatalı olabilir
                    long remain = len - p.dataOffset;
                    p.dataLength = (size == 0 || size > remain) ? remain : size;
                    break;
                }
                pos += 8 + size + (size & 1);
            }
            if (p.fmt == null) throw new IOException("WAV biçim bilgisi yok");
            if (p.dataOffset == 0) p.dataLength = 0; // boş parça (ör. yalnızca noktalama)
            int blockAlign = Math.max(1, le16(p.fmt, 12));
            p.dataLength -= p.dataLength % blockAlign;
            return p;
        }
    }

    private static int le16(byte[] b, int o) { return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8; }

    private static int le32(byte[] b, int o) {
        return (b[o] & 0xFF) | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24;
    }

    private static void writeLe32(OutputStream os, long v) throws IOException {
        os.write((int) (v & 0xFF));
        os.write((int) (v >> 8 & 0xFF));
        os.write((int) (v >> 16 & 0xFF));
        os.write((int) (v >> 24 & 0xFF));
    }
}
