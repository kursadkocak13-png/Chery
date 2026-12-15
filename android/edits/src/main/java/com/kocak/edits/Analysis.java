package com.kocak.edits;

import java.io.File;
import java.io.IOException;

/** Ses analizi: dalga formu, BPM/vuruşlar, ton (key), ses yüksekliği zarfı, sessizlik. */
public final class Analysis {
    private Analysis() { }

    /** Dalga formu için kova başına min/max (L+R ortalaması) → [2*buckets] */
    public static float[] peaks(File raw, int buckets) throws IOException {
        float[] out = new float[buckets * 2];
        try (Raw.Reader rd = new Raw.Reader(raw)) {
            long n = rd.frames;
            if (n == 0) return out;
            float[] l = new float[Raw.BLOCK], r = new float[Raw.BLOCK];
            long pos = 0;
            for (int b = 0; b < buckets; b++) { out[2 * b] = 1; out[2 * b + 1] = -1; }
            int k;
            while ((k = rd.read(l, r, Raw.BLOCK)) > 0) {
                for (int i = 0; i < k; i++) {
                    int b = (int) ((pos + i) * buckets / n);
                    float v = (l[i] + r[i]) * 0.5f;
                    if (v < out[2 * b]) out[2 * b] = v;
                    if (v > out[2 * b + 1]) out[2 * b + 1] = v;
                }
                pos += k;
            }
            for (int b = 0; b < buckets; b++) if (out[2 * b] > out[2 * b + 1]) { out[2 * b] = 0; out[2 * b + 1] = 0; }
        }
        return out;
    }

    // ------------------------------------------------------------------ Tempo
    public static final class Tempo {
        public double bpm, confidence;
        public double[] beats = new double[0]; // saniye
        public float[] onset;                  // 100 kare/sn başlangıç gücü
        public double fps;
    }

    /** Başlangıç (onset) zarfı: log-spektral akı, 100 Hz */
    public static float[] onsetEnvelope(File raw, long from, long to) throws IOException {
        return onsetEnvelopes(raw, from, to)[0];
    }

    /** [0] tüm bantlar, [1] yalnızca 200 Hz altı (davul/bas vuruşları) */
    public static float[][] onsetEnvelopes(File raw, long from, long to) throws IOException {
        final int N = 2048, H = 441;
        Dsp.Fft fft = new Dsp.Fft(N);
        double[] win = Dsp.hann(N), re = new double[N], im = new double[N], prev = new double[N / 2 + 1];
        try (Raw.Reader rd = new Raw.Reader(raw)) {
            if (to <= 0 || to > rd.frames) to = rd.frames;
            int frames = (int) Math.max(0, (to - from - N) / H + 1);
            float[] env = new float[Math.max(frames, 0)], low = new float[Math.max(frames, 0)];
            float[] buf = new float[N];
            float[] l = new float[H], r = new float[H];
            rd.seek(from);
            float[] tl = new float[N], tr = new float[N];
            int got = rd.read(tl, tr, N);
            for (int i = 0; i < got; i++) buf[i] = (tl[i] + tr[i]) * 0.5f;
            for (int f = 0; f < frames; f++) {
                for (int i = 0; i < N; i++) { re[i] = buf[i] * win[i]; im[i] = 0; }
                fft.transform(re, im, false);
                double flux = 0, lf = 0;
                for (int j = 1; j <= N / 2; j++) {
                    double m = Math.log1p(1000 * Math.hypot(re[j], im[j]));
                    double d = m - prev[j];
                    if (d > 0) { flux += d; if (j <= 9) lf += d; }
                    prev[j] = m;
                }
                env[f] = f == 0 ? 0 : (float) flux;
                low[f] = f == 0 ? 0 : (float) lf;
                System.arraycopy(buf, H, buf, 0, N - H);
                int k = rd.read(l, r, H);
                for (int i = 0; i < H; i++) buf[N - H + i] = i < k ? (l[i] + r[i]) * 0.5f : 0;
            }
            return new float[][]{env, low};
        }
    }

    static double[] rectified(float[] env) {
        int n = env.length, w = 16;
        double[] o = new double[n];
        for (int i = 0; i < n; i++) {
            double s = 0; int c = 0;
            for (int k = Math.max(0, i - w); k < Math.min(n, i + w); k++) { s += env[k]; c++; }
            o[i] = Math.max(0, env[i] - s / c);
        }
        return o;
    }

    public static Tempo tempo(File raw) throws IOException { return tempo(raw, 0, 0); }

    public static Tempo tempo(File raw, long from, long to) throws IOException {
        Tempo t = new Tempo();
        t.fps = Raw.SR / 441.0;
        float[][] envs = onsetEnvelopes(raw, from, to);
        float[] env = envs[0];
        t.onset = env;
        int n = env.length;
        if (n < 400) { t.bpm = 0; return t; }
        // yerel ortalamayı çıkar, yarım dalga doğrult
        double[] o = rectified(env), lo = rectified(envs[1]);
        double run = 0, runL = 0;
        for (int i = 0; i < n; i++) { run += o[i]; runL += lo[i]; }
        if (run <= 0) return t;
        // faz için: bas bandı ve tüm bant eşit ağırlıkta (vuruşlar hi-hat yerine davula otursun)
        double[] ph2 = new double[n];
        for (int i = 0; i < n; i++) ph2[i] = o[i] / run + (runL > 0 ? 2 * lo[i] / runL : 0);
        // otokorelasyon, 60..200 BPM
        double fps = t.fps;
        int minLag = (int) Math.floor(fps * 60 / 200), maxLag = (int) Math.ceil(fps * 60 / 60);
        double[] ac = new double[maxLag + 2];
        for (int lag = minLag; lag <= maxLag + 1; lag++) {
            double s = 0;
            for (int i = lag; i < n; i++) s += o[i] * o[i - lag];
            ac[lag] = s / (n - lag);
        }
        double best = -1; int bl = minLag;
        double mean = 0; for (int lag = minLag; lag <= maxLag; lag++) mean += ac[lag]; mean /= (maxLag - minLag + 1);
        for (int lag = minLag; lag <= maxLag; lag++) {
            double bpm = 60 * fps / lag;
            double wgt = Math.exp(-0.5 * Math.pow(Math.log(bpm / 115) / Math.log(2) / 1.0, 2));
            double sc = ac[lag] * wgt;
            if (sc > best) { best = sc; bl = lag; }
        }
        // parabolik iyileştirme
        double lag = bl;
        if (bl > minLag && bl <= maxLag) {
            double a = ac[bl - 1], b = ac[bl], c = ac[bl + 1], den = a - 2 * b + c;
            if (den < 0) lag = bl + 0.5 * (a - c) / den;
        }
        t.bpm = Math.round(60 * fps / lag * 10) / 10.0;
        t.confidence = Math.min(1, ac[bl] / (mean * 3 + 1e-12));
        // faz: periyodik tarakla en güçlü başlangıç kayması
        double period = lag;
        double bestPh = 0, bestS = -1;
        for (int ph = 0; ph < (int) Math.ceil(period); ph++) {
            double s = 0;
            for (double p = ph; p < n; p += period) s += ph2[(int) p];
            if (s > bestS) { bestS = s; bestPh = ph; }
        }
        java.util.ArrayList<Double> beats = new java.util.ArrayList<>();
        // her vuruşu yakınındaki gerçek tepeye hafifçe çek
        for (double p = bestPh; p < n; p += period) {
            int c = (int) Math.round(p), bi = c; double bv = -1;
            for (int k = Math.max(0, c - 3); k <= Math.min(n - 1, c + 3); k++) if (ph2[k] > bv) { bv = ph2[k]; bi = k; }
            beats.add((from + (double) bi * 441 + 1900) / Raw.SR); // pencere gecikmesi telafisi (~20 ms)
        }
        t.beats = new double[beats.size()];
        for (int i = 0; i < t.beats.length; i++) t.beats[i] = beats.get(i);
        return t;
    }

    // ------------------------------------------------------------------ Ton
    static final String[] NOTES = {"Do", "Do#", "Re", "Re#", "Mi", "Fa", "Fa#", "Sol", "Sol#", "La", "La#", "Si"};
    static final String[] NOTES_EN = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};
    static final double[] MAJOR = {6.35, 2.23, 3.48, 2.33, 4.38, 4.09, 2.52, 5.19, 2.39, 3.66, 2.29, 2.88};
    static final double[] MINOR = {6.33, 2.68, 3.52, 5.38, 2.60, 3.53, 2.54, 4.75, 3.98, 2.69, 3.34, 3.17};

    /** Krumhansl-Schmuckler ton tahmini → {"key":"La minör (Am)", "camelot":...} */
    public static String[] key(File raw) throws IOException {
        final int N = 8192, H = 4096;
        Dsp.Fft fft = new Dsp.Fft(N);
        double[] win = Dsp.hann(N), re = new double[N], im = new double[N];
        double[] chroma = new double[12];
        int[] pc = new int[N / 2 + 1];
        double[] wgt = new double[N / 2 + 1];
        for (int j = 1; j <= N / 2; j++) {
            double f = j * (double) Raw.SR / N;
            if (f < 55 || f > 2500) { pc[j] = -1; continue; }
            double midi = 69 + 12 * Math.log(f / 440) / Math.log(2);
            int m = (int) Math.round(midi);
            if (Math.abs(midi - m) > 0.35) { pc[j] = -1; continue; } // perdeler arasında kalan kutuları atla
            pc[j] = ((m % 12) + 12) % 12;
            wgt[j] = 1.0;
        }
        try (Raw.Reader rd = new Raw.Reader(raw)) {
            long total = rd.frames;
            // uzun dosyalarda en fazla ~400 kare örnekle
            long step = Math.max(H, (total - N) / 400);
            float[] l = new float[N], r = new float[N];
            for (long p = 0; p + N <= total; p += step) {
                rd.seek(p);
                int k = rd.read(l, r, N);
                if (k < N) break;
                for (int i = 0; i < N; i++) { re[i] = (l[i] + r[i]) * 0.5 * win[i]; im[i] = 0; }
                fft.transform(re, im, false);
                double[] fr = new double[12];
                for (int j = 1; j <= N / 2; j++) if (pc[j] >= 0) fr[pc[j]] += Math.log1p(100 * Math.hypot(re[j], im[j])) * wgt[j];
                for (int c = 0; c < 12; c++) chroma[c] += fr[c];
            }
        }
        double best = -2; int bk = 0; boolean minor = false;
        for (int k = 0; k < 12; k++) {
            double a = corr(chroma, MAJOR, k), b = corr(chroma, MINOR, k);
            if (a > best) { best = a; bk = k; minor = false; }
            if (b > best) { best = b; bk = k; minor = true; }
        }
        String tr = NOTES[bk] + (minor ? " minör" : " majör");
        String en = NOTES_EN[bk] + (minor ? "m" : "");
        return new String[]{tr, en, camelot(bk, minor), String.format(java.util.Locale.US, "%.2f", best)};
    }

    static double corr(double[] x, double[] prof, int shift) {
        double mx = 0, mp = 0;
        for (int i = 0; i < 12; i++) { mx += x[i]; mp += prof[i]; }
        mx /= 12; mp /= 12;
        double sxy = 0, sxx = 0, syy = 0;
        for (int i = 0; i < 12; i++) {
            double a = x[(i + shift) % 12] - mx, b = prof[i] - mp;
            sxy += a * b; sxx += a * a; syy += b * b;
        }
        return sxy / Math.sqrt(sxx * syy + 1e-20);
    }

    static String camelot(int k, boolean minor) {
        int[] maj = {8, 3, 10, 5, 12, 7, 2, 9, 4, 11, 6, 1};
        int[] min = {5, 12, 7, 2, 9, 4, 11, 6, 1, 8, 3, 10};
        return (minor ? min[k] + "A" : maj[k] + "B");
    }

    // ------------------------------------------------------------------ Zarf / sessizlik
    /** win saniyelik pencerelerde RMS (dB) */
    public static float[] rmsDb(File raw, double win) throws IOException {
        int w = Math.max(1, (int) (win * Raw.SR));
        try (Raw.Reader rd = new Raw.Reader(raw)) {
            int n = (int) (rd.frames / w);
            float[] out = new float[n];
            float[] l = new float[w], r = new float[w];
            for (int i = 0; i < n; i++) {
                int k = rd.read(l, r, w);
                double s = 0;
                for (int j = 0; j < k; j++) s += (l[j] * l[j] + r[j] * r[j]) * 0.5;
                out[i] = (float) (10 * Math.log10(s / Math.max(1, k) + 1e-12));
            }
            return out;
        }
    }

    /**
     * Konuşulan/ses olan bölgeler: eşiğin üstündeki pencereler, kısa boşluklar birleştirilir,
     * kenarlara pay eklenir. Dönüş [başlangıç, bitiş] çiftleri (kare).
     */
    public static long[] voiced(File raw, double thrDb, double minGapSec, double padSec) throws IOException {
        double win = 0.01;
        float[] db = rmsDb(raw, win);
        int n = db.length;
        // eşik: verilen sabit ya da (thrDb > 0 ise) otomatik: gürültü tabanı + thrDb
        double thr = thrDb;
        if (thrDb > 0) {
            float[] s = db.clone(); java.util.Arrays.sort(s);
            double floor = s.length == 0 ? -80 : s[(int) (s.length * 0.1)];
            double top = s.length == 0 ? -20 : s[(int) (s.length * 0.95)];
            // sessizlik yoksa (taban ≈ tepe) hiçbir şey silinmesin: eşik tepeden en az 20 dB aşağıda kalır
            thr = Math.min(floor + thrDb, top - 20);
        }
        java.util.ArrayList<long[]> seg = new java.util.ArrayList<>();
        int i = 0;
        while (i < n) {
            while (i < n && db[i] < thr) i++;
            if (i >= n) break;
            int s = i;
            while (i < n && db[i] >= thr) i++;
            seg.add(new long[]{s, i});
        }
        // kısa boşlukları birleştir, çok kısa parçaları at
        int gap = (int) (minGapSec / win), pad = (int) (padSec / win);
        java.util.ArrayList<long[]> m = new java.util.ArrayList<>();
        for (long[] g : seg) {
            if (!m.isEmpty() && g[0] - m.get(m.size() - 1)[1] <= gap) m.get(m.size() - 1)[1] = g[1];
            else m.add(new long[]{g[0], g[1]});
        }
        java.util.ArrayList<Long> out = new java.util.ArrayList<>();
        long w = (long) (win * Raw.SR), total = (long) n * w;
        for (long[] g : m) {
            if (g[1] - g[0] < 5) continue; // < 50 ms
            long a = Math.max(0, (g[0] - pad) * w), b = Math.min(total, (g[1] + pad) * w);
            if (!out.isEmpty() && a <= out.get(out.size() - 1)) { out.set(out.size() - 1, b); continue; }
            out.add(a); out.add(b);
        }
        long[] r = new long[out.size()];
        for (int k = 0; k < r.length; k++) r[k] = out.get(k);
        return r;
    }
}
