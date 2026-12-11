package com.kocak.edits;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** MediaCodec ile çözme (her biçim → ham 44,1 kHz stereo) ve AAC (.m4a) kodlama. */
public final class Codec {
    private Codec() { }

    public interface Progress { boolean update(double fraction); }

    public static final class Info {
        public long durationUs;
        public int sampleRate, channels;
        public String mime;
        public boolean hasVideo, hasAudio;
        public int width, height, rotation;
        public float fps;
    }

    public static Info probe(Context ctx, Uri uri) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        try {
            ex.setDataSource(ctx, uri, null);
            Info in = new Info();
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime == null) continue;
                long d = f.containsKey(MediaFormat.KEY_DURATION) ? f.getLong(MediaFormat.KEY_DURATION) : 0;
                in.durationUs = Math.max(in.durationUs, d);
                if (mime.startsWith("audio/") && !in.hasAudio) {
                    in.hasAudio = true; in.mime = mime;
                    in.sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    in.channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                } else if (mime.startsWith("video/") && !in.hasVideo) {
                    in.hasVideo = true;
                    in.width = f.getInteger(MediaFormat.KEY_WIDTH);
                    in.height = f.getInteger(MediaFormat.KEY_HEIGHT);
                    if (f.containsKey(MediaFormat.KEY_ROTATION)) in.rotation = f.getInteger(MediaFormat.KEY_ROTATION);
                    if (f.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                        try { in.fps = f.getInteger(MediaFormat.KEY_FRAME_RATE); }
                        catch (ClassCastException e) { in.fps = f.getFloat(MediaFormat.KEY_FRAME_RATE); }
                    }
                }
            }
            return in;
        } finally {
            ex.release();
        }
    }

    /**
     * Ses izini çözüp 44,1 kHz stereo float ham dosyaya yazar. Dönüş: yazılan kare sayısı.
     * startUs/endUs ≤ 0 ise tümü.
     */
    public static long decodeToRaw(Context ctx, Uri uri, File raw, long startUs, long endUs, Progress progress) throws IOException {
        MediaExtractor ex = new MediaExtractor();
        MediaCodec dec = null;
        try (Raw.Writer out = new Raw.Writer(raw)) {
            ex.setDataSource(ctx, uri, null);
            int track = -1;
            MediaFormat fmt = null;
            for (int i = 0; i < ex.getTrackCount(); i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && m.startsWith("audio/")) { track = i; fmt = f; break; }
            }
            if (track < 0) throw new IOException("Bu dosyada ses izi yok");
            ex.selectTrack(track);
            long dur = fmt.containsKey(MediaFormat.KEY_DURATION) ? fmt.getLong(MediaFormat.KEY_DURATION) : 0;
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long stopUs = endUs > 0 ? endUs : Long.MAX_VALUE;
            long total = (endUs > 0 ? endUs : dur) - Math.max(0, startUs);

            dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
            fmt.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT);
            try { dec.configure(fmt, null, null, 0); }
            catch (Exception e) {
                // bazı çözücüler float istemez: 16 bit ile tekrar dene
                fmt.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT);
                dec.release();
                dec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME));
                dec.configure(fmt, null, null, 0);
            }
            dec.start();

            int rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE);
            int ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
            int enc = AudioFormat.ENCODING_PCM_16BIT;
            Dsp.Resampler rs = null;
            final long[] written = {0};
            final long startFrame = startUs > 0 ? Math.round(startUs * 1e-6 * Raw.SR) : 0;
            final long endFrame = endUs > 0 ? Math.round(endUs * 1e-6 * Raw.SR) : Long.MAX_VALUE;
            final long[] outPos = {-1}; // ilk örneğin zamanı (kare)
            Dsp.Out sink = (l, r, n) -> {
                // başlangıç/bitiş kırpması (arama anahtar kareden başladığı için)
                long p = outPos[0];
                int off = 0, m = n;
                if (p < startFrame) off = (int) Math.min(n, startFrame - p);
                if (p + n > endFrame) m = (int) Math.max(0, endFrame - p);
                if (m > off) out.write(l, r, off, m - off);
                outPos[0] += n;
                written[0] += Math.max(0, m - off);
            };

            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            float[] l = new float[4096], r = new float[4096];
            while (!outDone) {
                if (!inDone) {
                    int ii = dec.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer b = dec.getInputBuffer(ii);
                        int sz = ex.readSampleData(b, 0);
                        long t = ex.getSampleTime();
                        if (sz < 0 || t > stopUs + 200_000) {
                            dec.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            dec.queueInputBuffer(ii, 0, sz, t, 0);
                            ex.advance();
                        }
                    }
                }
                int oi = dec.dequeueOutputBuffer(bi, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = dec.getOutputFormat();
                    rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                    enc = of.containsKey(MediaFormat.KEY_PCM_ENCODING) ? of.getInteger(MediaFormat.KEY_PCM_ENCODING) : AudioFormat.ENCODING_PCM_16BIT;
                    rs = null;
                } else if (oi >= 0) {
                    if (outPos[0] < 0) outPos[0] = Math.round(bi.presentationTimeUs * 1e-6 * Raw.SR);
                    if (rs == null && rate != Raw.SR) rs = new Dsp.Resampler(rate / (double) Raw.SR);
                    ByteBuffer ob = dec.getOutputBuffer(oi);
                    if (ob != null && bi.size > 0) {
                        ob.position(bi.offset).limit(bi.offset + bi.size);
                        ob.order(ByteOrder.nativeOrder());
                        int bps = enc == AudioFormat.ENCODING_PCM_FLOAT ? 4 : 2;
                        int frames = bi.size / (bps * ch);
                        if (l.length < frames) { l = new float[frames]; r = new float[frames]; }
                        for (int i = 0; i < frames; i++) {
                            float a, b2;
                            if (bps == 4) {
                                a = ob.getFloat();
                                b2 = ch > 1 ? ob.getFloat() : a;
                                for (int c = 2; c < ch; c++) ob.getFloat();
                            } else {
                                a = ob.getShort() / 32768f;
                                b2 = ch > 1 ? ob.getShort() / 32768f : a;
                                for (int c = 2; c < ch; c++) ob.getShort();
                            }
                            l[i] = a; r[i] = b2;
                        }
                        if (rs != null) rs.process(l, r, frames, sink); else sink.put(l, r, frames);
                    }
                    dec.releaseOutputBuffer(oi, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                    if (bi.presentationTimeUs > stopUs) outDone = true;
                    if (progress != null && total > 0) {
                        double f = (bi.presentationTimeUs - Math.max(0, startUs)) / (double) total;
                        if (!progress.update(Math.max(0, Math.min(1, f)))) throw new IOException("İptal edildi");
                    }
                }
            }
            if (rs != null) rs.flush(sink);
            return written[0];
        } finally {
            if (dec != null) { try { dec.stop(); } catch (Exception ignored) { } dec.release(); }
            ex.release();
        }
    }

    /** Ham dosyayı AAC-LC .m4a olarak kodlar */
    public static void encodeAac(File raw, File m4a, int kbps, Progress progress) throws IOException {
        MediaFormat f = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, Raw.SR, 2);
        f.setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC);
        f.setInteger(MediaFormat.KEY_BIT_RATE, kbps * 1000);
        f.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384);
        MediaCodec enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        enc.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        enc.start();
        MediaMuxer mux = new MediaMuxer(m4a.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
        int track = -1;
        boolean muxStarted = false;
        try (Raw.Reader rd = new Raw.Reader(raw)) {
            long total = rd.frames, pos = 0;
            float[] l = new float[2048], r = new float[2048];
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            boolean inDone = false, outDone = false;
            while (!outDone) {
                if (!inDone) {
                    int ii = enc.dequeueInputBuffer(10000);
                    if (ii >= 0) {
                        ByteBuffer b = enc.getInputBuffer(ii);
                        b.clear(); b.order(ByteOrder.nativeOrder());
                        int max = Math.min(2048, b.remaining() / 4);
                        int k = rd.read(l, r, max);
                        long pts = pos * 1_000_000L / Raw.SR;
                        if (k <= 0) {
                            enc.queueInputBuffer(ii, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                            inDone = true;
                        } else {
                            for (int i = 0; i < k; i++) {
                                b.putShort((short) Math.round(Math.max(-1f, Math.min(1f, l[i])) * 32767f));
                                b.putShort((short) Math.round(Math.max(-1f, Math.min(1f, r[i])) * 32767f));
                            }
                            enc.queueInputBuffer(ii, 0, k * 4, pts, 0);
                            pos += k;
                            if (progress != null && !progress.update(pos / (double) Math.max(1, total))) throw new IOException("İptal edildi");
                        }
                    }
                }
                int oi = enc.dequeueOutputBuffer(bi, 10000);
                if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    track = mux.addTrack(enc.getOutputFormat());
                    mux.start();
                    muxStarted = true;
                } else if (oi >= 0) {
                    ByteBuffer ob = enc.getOutputBuffer(oi);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) bi.size = 0;
                    if (bi.size > 0 && muxStarted && ob != null) {
                        ob.position(bi.offset).limit(bi.offset + bi.size);
                        mux.writeSampleData(track, ob, bi);
                    }
                    enc.releaseOutputBuffer(oi, false);
                    if ((bi.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outDone = true;
                }
            }
        } finally {
            try { enc.stop(); } catch (Exception ignored) { }
            enc.release();
            try { if (muxStarted) mux.stop(); } catch (Exception ignored) { }
            mux.release();
        }
    }
}
