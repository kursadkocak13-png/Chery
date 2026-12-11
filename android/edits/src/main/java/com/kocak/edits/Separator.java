package com.kocak.edits;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Yapay zekâ ile şarkıyı kanallarına ayırır: davul, bas, diğer, vokal (Meta Demucs v4 "htdemucs", ONNX).
 * Modelin dışında kalan STFT / iSTFT ve parçalama işlemleri Python Demucs (PyTorch) ile aynı yapılır.
 * Bellek: şarkı uzunluğundan bağımsız (~250 MB); sonuçlar parça parça diske yazılır.
 * Android'e bağımlı değildir (masaüstünde test edilir).
 */
public final class Separator implements AutoCloseable {
    public static final String[] SOURCES = {"drums", "bass", "other", "vocals"};
    public static final int SR = 44100;
    static final int SEGMENT = (int) Math.floor(7.8 * SR); // 343980
    static final int NFFT = 4096, HOP = 1024, FREQS = 2048;
    static final int LE = (SEGMENT + HOP - 1) / HOP;         // 336 kare

    /** Çıkış hedefi (Raw.Writer ya da Wav.Writer) */
    public interface Sink {
        void write(float[] l, float[] r, int n) throws IOException;
    }

    public interface Progress {
        /** false dönerse işlem iptal edilir */
        boolean update(int done, int total);
    }

    private final OrtEnvironment env;
    private final OrtSession session;
    private final String inMix, inSpec, outFreq, outTime;
    private final float[] window = new float[NFFT];
    private final Fft fft = new Fft(NFFT);

    /** Yalnızca DSP testleri için (modelsiz) */
    Separator() {
        env = null; session = null; inMix = inSpec = outFreq = outTime = null;
        for (int i = 0; i < NFFT; i++) window[i] = (float) (0.5 * (1 - Math.cos(2 * Math.PI * i / NFFT)));
    }

    public Separator(String modelPath, int threads) throws OrtException {
        env = OrtEnvironment.getEnvironment();
        OrtSession.SessionOptions o = new OrtSession.SessionOptions();
        o.setIntraOpNumThreads(Math.max(1, threads));
        o.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
        session = env.createSession(modelPath, o);
        Iterator<String> in = session.getInputNames().iterator();
        inMix = in.next(); inSpec = in.next();
        Iterator<String> out = session.getOutputNames().iterator();
        outFreq = out.next(); outTime = out.next();
        for (int i = 0; i < NFFT; i++) window[i] = (float) (0.5 * (1 - Math.cos(2 * Math.PI * i / NFFT))); // periyodik Hann
    }

    /**
     * @param raw    44,1 kHz stereo ham PCM (float32, little-endian, LRLR…)
     * @param frames örnek sayısı (kanal başına)
     * @param outs   4 çıkış (SOURCES sırasıyla) ve isteğe bağlı 5. çıkış: enstrümantal (davul+bas+diğer). null olanlar yazılmaz.
     */
    public void separate(File raw, long frames, Sink[] outs, float overlap, Progress progress) throws IOException, OrtException {
        if (frames <= 0) throw new IOException("Ses boş");
        int length = (int) Math.min(frames, Integer.MAX_VALUE - SEGMENT);
        int stride = (int) Math.floor((1 - overlap) * SEGMENT);
        // üçgen ağırlık: parça geçişleri yumuşak olsun
        float[] w = new float[SEGMENT];
        for (int i = 0; i < SEGMENT / 2 + 1; i++) w[i] = i + 1;
        for (int i = SEGMENT / 2 + 1; i < SEGMENT; i++) w[i] = SEGMENT - i;
        float maxW = 0;
        for (float v : w) maxW = Math.max(maxW, v);
        for (int i = 0; i < SEGMENT; i++) w[i] /= maxW;

        // kaydırmalı biriktirici: [bufStart, bufStart + SEGMENT)
        float[][][] acc = new float[4][2][SEGMENT];
        float[] sumW = new float[SEGMENT];
        long bufStart = 0;
        int total = (int) Math.ceil(length / (double) stride);
        if (!progress.update(0, total)) throw new IOException("İptal edildi");

        try (RandomAccessFile f = new RandomAccessFile(raw, "r"); FileChannel ch = f.getChannel()) {
            MappedByteBuffer map = ch.map(FileChannel.MapMode.READ_ONLY, 0, Math.min(ch.size(), frames * 8L));
            map.order(ByteOrder.LITTLE_ENDIAN);
            FloatBuffer pcm = map.asFloatBuffer();
            int done = 0;
            for (int offset = 0; offset < length; offset += stride) {
                int L = Math.min(SEGMENT, length - offset);
                float[][][] chunk = inferChunk(pcm, length, offset, L); // [4][2][L]
                int base = (int) (offset - bufStart);
                for (int s = 0; s < 4; s++) for (int c = 0; c < 2; c++) {
                    float[] a = acc[s][c], o = chunk[s][c];
                    for (int t = 0; t < L; t++) a[base + t] += w[t] * o[t];
                }
                for (int t = 0; t < L; t++) sumW[base + t] += w[t];
                // bir sonraki parçanın başına kadar olan kısım kesinleşti: yaz ve kaydır
                long next = Math.min((long) offset + stride, length);
                int n = (int) (next - bufStart);
                flush(acc, sumW, n, outs);
                for (int s = 0; s < 4; s++) for (int c = 0; c < 2; c++) {
                    System.arraycopy(acc[s][c], n, acc[s][c], 0, SEGMENT - n);
                    java.util.Arrays.fill(acc[s][c], SEGMENT - n, SEGMENT, 0f);
                }
                System.arraycopy(sumW, n, sumW, 0, SEGMENT - n);
                java.util.Arrays.fill(sumW, SEGMENT - n, SEGMENT, 0f);
                bufStart = next;
                if (!progress.update(++done, total)) throw new IOException("İptal edildi");
            }
        }
    }

    private static void flush(float[][][] acc, float[] sumW, int n, Sink[] outs) throws IOException {
        if (n <= 0) return;
        float[][] st = new float[2][n];
        for (int s = 0; s < 4; s++) {
            for (int c = 0; c < 2; c++) for (int t = 0; t < n; t++) st[c][t] = sumW[t] > 0 ? acc[s][c][t] / sumW[t] : 0f;
            if (outs[s] != null) outs[s].write(st[0], st[1], n);
        }
        if (outs.length > 4 && outs[4] != null) { // enstrümantal = davul + bas + diğer
            for (int c = 0; c < 2; c++) for (int t = 0; t < n; t++) {
                float d = sumW[t] > 0 ? 1f / sumW[t] : 0f;
                st[c][t] = (acc[0][c][t] + acc[1][c][t] + acc[2][c][t]) * d;
            }
            outs[4].write(st[0], st[1], n);
        }
    }

    /** Tek parça (en fazla 7,8 sn) → [kaynak][kanal][L] */
    float[][][] inferChunk(FloatBuffer pcm, int total, int offset, int L) throws OrtException {
        // ortalanmış dolgu: komşu örnekler varsa onlar kullanılır, yoksa sıfır
        int delta = SEGMENT - L;
        int start = offset - delta / 2;
        float[] mix = new float[2 * SEGMENT]; // [1][2][SEGMENT]
        for (int i = 0; i < SEGMENT; i++) {
            int src = start + i;
            if (src < 0 || src >= total) continue;
            mix[i] = pcm.get(2 * src);
            mix[SEGMENT + i] = pcm.get(2 * src + 1);
        }
        float[] mag = new float[4 * FREQS * LE]; // [1][4][2048][336]: kanal0 gerçek, kanal0 sanal, kanal1 gerçek, kanal1 sanal
        spec(mix, 0, mag, 0);
        spec(mix, SEGMENT, mag, 2 * FREQS * LE);

        float[] outX, outXt;
        Map<String, OnnxTensor> feeds = new HashMap<>();
        try (OnnxTensor tMix = OnnxTensor.createTensor(env, FloatBuffer.wrap(mix), new long[]{1, 2, SEGMENT});
             OnnxTensor tMag = OnnxTensor.createTensor(env, FloatBuffer.wrap(mag), new long[]{1, 4, FREQS, LE})) {
            feeds.put(inMix, tMix);
            feeds.put(inSpec, tMag);
            try (OrtSession.Result r = session.run(feeds)) {
                outX = toArray((OnnxTensor) r.get(outFreq).get());   // [1][4 kaynak][4][2048][336]
                outXt = toArray((OnnxTensor) r.get(outTime).get());  // [1][4 kaynak][2][SEGMENT]
            }
        }
        mag = null; mix = null;

        float[][][] out = new float[4][2][L];
        float[] wave = new float[SEGMENT];
        int trim = (SEGMENT - L) / 2; // merkezden kırp
        for (int s = 0; s < 4; s++) for (int c = 0; c < 2; c++) {
            int reBase = ((s * 4) + c * 2) * FREQS * LE, imBase = reBase + FREQS * LE;
            ispec(outX, reBase, imBase, wave);
            int tBase = (s * 2 + c) * SEGMENT;
            float[] o = out[s][c];
            for (int t = 0; t < L; t++) o[t] = wave[trim + t] + outXt[tBase + trim + t];
        }
        return out;
    }

    private static float[] toArray(OnnxTensor t) {
        FloatBuffer b = t.getFloatBuffer();
        float[] a = new float[b.remaining()];
        b.get(a);
        return a;
    }

    // ---------- STFT (Demucs spec(): hop 1024, nfft 4096, yansıtmalı dolgu, normalize) ----------
    private final float[] re = new float[NFFT], im = new float[NFFT];

    /** x[xOff .. xOff+SEGMENT) → mag[magOff ..] içine gerçek ve sanal düzlemler (her biri 2048×336) */
    void spec(float[] x, int xOff, float[] mag, int magOff) {
        final int N = SEGMENT;
        final int pad = HOP / 2 * 3;                  // 1536
        final int padR = pad + LE * HOP - N;
        final int lenA = N + pad + padR;              // Demucs pad1d sonrası
        final int c = NFFT / 2;                       // torch.stft center dolgusu
        final float norm = (float) (1.0 / Math.sqrt(NFFT));
        final int plane = FREQS * LE;
        for (int fi = 0; fi < LE; fi++) {
            int frame = fi + 2;                       // z[..., 2:2+le]
            int startB = frame * HOP;                 // center dolgulu dizideki başlangıç
            for (int i = 0; i < NFFT; i++) {
                int ib = startB + i - c;              // pad1d çıktısındaki konum
                int ia = reflect(ib, lenA) - pad;     // özgün dizideki konum
                float v = reflectGet(x, xOff, N, ia);
                re[i] = v * window[i] * norm;
                im[i] = 0;
            }
            fft.transform(re, im, false);
            for (int k = 0; k < FREQS; k++) {         // son (Nyquist) frekans atılır
                mag[magOff + k * LE + fi] = re[k];
                mag[magOff + plane + k * LE + fi] = im[k];
            }
        }
    }

    /** torch "reflect" dolgu: [0, n) dışındaki indeksleri yansıt */
    private static int reflect(int i, int n) {
        while (i < 0 || i >= n) {
            if (i < 0) i = -i;
            if (i >= n) i = 2 * (n - 1) - i;
        }
        return i;
    }

    private static float reflectGet(float[] x, int off, int n, int i) {
        return x[off + reflect(i, n)];
    }

    // ---------- iSTFT (Demucs ispec(), torch.istft center=True, length verilmiş) ----------
    private final float[] ola = new float[LE * HOP + 2 * (HOP / 2 * 3) + NFFT + 4 * HOP];
    private final float[] env2 = new float[ola.length];

    void ispec(float[] z, int reBase, int imBase, float[] wave) {
        final int frames = LE + 4;                     // zaman ekseninde 2+2 sıfır kare
        final int pad = HOP / 2 * 3;
        final int le = HOP * LE + 2 * pad;             // istenen uzunluk
        final int full = NFFT + (frames - 1) * HOP;    // tam overlap-add uzunluğu
        final float norm = (float) Math.sqrt(NFFT);
        java.util.Arrays.fill(ola, 0, full, 0f);
        java.util.Arrays.fill(env2, 0, full, 0f);
        for (int f = 0; f < frames; f++) {
            int fi = f - 2;
            if (fi < 0 || fi >= LE) {
                // sıfır kare: yalnızca pencere zarfına katkı
                int s0 = f * HOP;
                for (int i = 0; i < NFFT; i++) env2[s0 + i] += window[i] * window[i];
                continue;
            }
            // tam spektrum (eşlenik simetri), Nyquist = 0
            for (int k = 0; k < FREQS; k++) { re[k] = z[reBase + k * LE + fi]; im[k] = z[imBase + k * LE + fi]; }
            re[FREQS] = 0; im[FREQS] = 0;
            for (int k = FREQS + 1; k < NFFT; k++) { re[k] = re[NFFT - k]; im[k] = -im[NFFT - k]; }
            fft.transform(re, im, true);
            int s0 = f * HOP;
            for (int i = 0; i < NFFT; i++) {
                ola[s0 + i] += re[i] * window[i] * norm;
                env2[s0 + i] += window[i] * window[i];
            }
        }
        // torch.istft: baştan nfft/2 at, 'le' örnek al; ardından Demucs [pad, pad+length) kırpar
        int startT = NFFT / 2;
        for (int t = 0; t < SEGMENT; t++) {
            int idx = startT + pad + t;
            if (idx >= full || idx - startT >= le) { wave[t] = 0; continue; }
            float e = env2[idx];
            wave[t] = e > 1e-11f ? ola[idx] / e : 0f;
        }
    }

    @Override
    public void close() throws OrtException {
        if (session != null) session.close();
    }

    /** Yerinde radix-2 karmaşık FFT (önceden hesaplanmış dönüş çarpanları) */
    static final class Fft {
        final int n;
        final float[] cos, sin;
        final int[] rev;

        Fft(int n) {
            this.n = n;
            cos = new float[n / 2];
            sin = new float[n / 2];
            for (int i = 0; i < n / 2; i++) { cos[i] = (float) Math.cos(2 * Math.PI * i / n); sin[i] = (float) Math.sin(2 * Math.PI * i / n); }
            rev = new int[n];
            int bits = Integer.numberOfTrailingZeros(n);
            for (int i = 0; i < n; i++) rev[i] = Integer.reverse(i) >>> (32 - bits);
        }

        /** inverse=true: 1/n ile ölçekli ters dönüşüm */
        void transform(float[] re, float[] im, boolean inverse) {
            for (int i = 0; i < n; i++) {
                int j = rev[i];
                if (j > i) { float t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; }
            }
            float sign = inverse ? 1f : -1f;
            for (int len = 2; len <= n; len <<= 1) {
                int half = len >> 1, step = n / len;
                for (int i = 0; i < n; i += len) {
                    for (int j = 0; j < half; j++) {
                        float wr = cos[j * step], wi = sign * sin[j * step];
                        int k = i + j, l = k + half;
                        float tr = wr * re[l] - wi * im[l];
                        float ti = wr * im[l] + wi * re[l];
                        re[l] = re[k] - tr; im[l] = im[k] - ti;
                        re[k] += tr; im[k] += ti;
                    }
                }
            }
            if (inverse) { float s = 1f / n; for (int i = 0; i < n; i++) { re[i] *= s; im[i] *= s; } }
        }
    }
}
