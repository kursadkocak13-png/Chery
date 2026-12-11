package com.kocak.edits;

import java.io.IOException;

/** Akışlı ses işleme blokları (hepsi 44,1 kHz stereo float üzerinde çalışır). */
public final class Dsp {
    private Dsp() { }

    public static final float SR = Raw.SR;

    /** Yerinde işleyen efekt */
    public interface Fx {
        void process(float[] l, float[] r, int n);
    }

    /** Değişken uzunlukta çıktı üreten aşamaların çıkışı */
    public interface Out {
        void put(float[] l, float[] r, int n) throws IOException;
    }

    public static float db2lin(double db) { return (float) Math.pow(10, db / 20.0); }

    public static double lin2db(double v) { return 20 * Math.log10(Math.max(v, 1e-12)); }

    // ------------------------------------------------------------------ Biquad
    /** RBJ biquad (stereo durum) */
    public static final class Biquad implements Fx {
        double b0, b1, b2, a1, a2;
        double l1, l2, r1, r2; // DF2T durumları

        public static Biquad lowpass(double f, double q) { return make(0, f, q, 0); }
        public static Biquad highpass(double f, double q) { return make(1, f, q, 0); }
        public static Biquad bandpass(double f, double q) { return make(2, f, q, 0); }
        public static Biquad peak(double f, double q, double db) { return make(3, f, q, db); }
        public static Biquad lowShelf(double f, double q, double db) { return make(4, f, q, db); }
        public static Biquad highShelf(double f, double q, double db) { return make(5, f, q, db); }

        static Biquad make(int type, double f, double q, double db) {
            Biquad b = new Biquad();
            f = Math.max(10, Math.min(f, SR * 0.45));
            double A = Math.pow(10, db / 40), w = 2 * Math.PI * f / SR, cs = Math.cos(w), sn = Math.sin(w);
            double alpha = sn / (2 * q);
            double b0, b1, b2, a0, a1, a2;
            switch (type) {
                case 0: b0 = (1 - cs) / 2; b1 = 1 - cs; b2 = (1 - cs) / 2; a0 = 1 + alpha; a1 = -2 * cs; a2 = 1 - alpha; break;
                case 1: b0 = (1 + cs) / 2; b1 = -(1 + cs); b2 = (1 + cs) / 2; a0 = 1 + alpha; a1 = -2 * cs; a2 = 1 - alpha; break;
                case 2: b0 = alpha; b1 = 0; b2 = -alpha; a0 = 1 + alpha; a1 = -2 * cs; a2 = 1 - alpha; break;
                case 3: b0 = 1 + alpha * A; b1 = -2 * cs; b2 = 1 - alpha * A; a0 = 1 + alpha / A; a1 = -2 * cs; a2 = 1 - alpha / A; break;
                case 4: {
                    double s = 2 * Math.sqrt(A) * alpha;
                    b0 = A * ((A + 1) - (A - 1) * cs + s); b1 = 2 * A * ((A - 1) - (A + 1) * cs); b2 = A * ((A + 1) - (A - 1) * cs - s);
                    a0 = (A + 1) + (A - 1) * cs + s; a1 = -2 * ((A - 1) + (A + 1) * cs); a2 = (A + 1) + (A - 1) * cs - s; break;
                }
                default: {
                    double s = 2 * Math.sqrt(A) * alpha;
                    b0 = A * ((A + 1) + (A - 1) * cs + s); b1 = -2 * A * ((A - 1) + (A + 1) * cs); b2 = A * ((A + 1) + (A - 1) * cs - s);
                    a0 = (A + 1) - (A - 1) * cs + s; a1 = 2 * ((A - 1) - (A + 1) * cs); a2 = (A + 1) - (A - 1) * cs - s; break;
                }
            }
            b.b0 = b0 / a0; b.b1 = b1 / a0; b.b2 = b2 / a0; b.a1 = a1 / a0; b.a2 = a2 / a0;
            return b;
        }

        @Override
        public void process(float[] l, float[] r, int n) {
            for (int i = 0; i < n; i++) {
                double x = l[i], y = b0 * x + l1;
                l1 = b1 * x - a1 * y + l2; l2 = b2 * x - a2 * y; l[i] = (float) y;
                x = r[i]; y = b0 * x + r1;
                r1 = b1 * x - a1 * y + r2; r2 = b2 * x - a2 * y; r[i] = (float) y;
            }
        }

        float tickL(float x) { double y = b0 * x + l1; l1 = b1 * x - a1 * y + l2; l2 = b2 * x - a2 * y; return (float) y; }
    }

    /** Efekt zinciri */
    public static final class Chain implements Fx {
        private final java.util.List<Fx> list = new java.util.ArrayList<>();
        public Chain add(Fx f) { if (f != null) list.add(f); return this; }
        public boolean isEmpty() { return list.isEmpty(); }
        @Override public void process(float[] l, float[] r, int n) { for (Fx f : list) f.process(l, r, n); }
    }

    public static Fx gain(double db) {
        final float g = db2lin(db);
        return (l, r, n) -> { for (int i = 0; i < n; i++) { l[i] *= g; r[i] *= g; } };
    }

    /** 5 bantlı ekolayzır: 60 Hz raf, 250 Hz, 1 kHz, 4 kHz, 12 kHz raf (dB) */
    public static Chain eq(double b60, double b250, double b1k, double b4k, double b12k) {
        Chain c = new Chain();
        if (b60 != 0) c.add(Biquad.lowShelf(80, 0.707, b60));
        if (b250 != 0) c.add(Biquad.peak(250, 1.0, b250));
        if (b1k != 0) c.add(Biquad.peak(1000, 1.0, b1k));
        if (b4k != 0) c.add(Biquad.peak(4000, 1.0, b4k));
        if (b12k != 0) c.add(Biquad.highShelf(10000, 0.707, b12k));
        return c;
    }

    // ------------------------------------------------------------------ Dinamik
    /** Stereo bağlı, yumuşak dizli kompresör */
    public static final class Compressor implements Fx {
        final double thr, ratio, knee = 6, makeup, atk, rel;
        double env = -120;

        public Compressor(double thresholdDb, double ratio, double attackMs, double releaseMs, double makeupDb) {
            this.thr = thresholdDb; this.ratio = Math.max(1, ratio); this.makeup = makeupDb;
            atk = Math.exp(-1.0 / (attackMs * 0.001 * SR));
            rel = Math.exp(-1.0 / (releaseMs * 0.001 * SR));
        }

        double curve(double x) {
            double over = x - thr;
            if (2 * over < -knee) return x;
            if (2 * Math.abs(over) <= knee) return x + (1 / ratio - 1) * (over + knee / 2) * (over + knee / 2) / (2 * knee);
            return thr + over / ratio;
        }

        @Override
        public void process(float[] l, float[] r, int n) {
            for (int i = 0; i < n; i++) {
                double x = lin2db(Math.max(Math.abs(l[i]), Math.abs(r[i])));
                double c = x > env ? atk : rel;
                env = c * env + (1 - c) * x;
                double gr = curve(env) - env + makeup;
                float g = (float) Math.pow(10, gr / 20);
                l[i] *= g; r[i] *= g;
            }
        }
    }

    /** İleriye bakan tepe sınırlayıcı (çıkış lookahead kadar gecikir; latency() ile telafi edilir) */
    public static final class Limiter implements Fx {
        final float ceil;
        final int la;
        final float[] dl, dr;
        int w;
        double env = 1;
        final double rel, atk;
        // kayan pencere minimumu için dairesel deque
        final long[] qt; final double[] qg; int qh, qn; final int qc;
        long t;

        public Limiter(double ceilingDb) {
            ceil = db2lin(ceilingDb);
            la = (int) (0.005 * SR);
            dl = new float[la]; dr = new float[la];
            rel = Math.exp(-1.0 / (0.08 * SR));
            atk = Math.exp(-1.0 / (la / 4.0));
            qc = la + 2; qt = new long[qc]; qg = new double[qc];
        }

        public int latency() { return la; }

        @Override
        public void process(float[] l, float[] r, int n) {
            for (int i = 0; i < n; i++) {
                float pk = Math.max(Math.abs(l[i]), Math.abs(r[i]));
                double g = pk > ceil ? ceil / pk : 1.0;
                while (qn > 0 && qg[(qh + qn - 1) % qc] >= g) qn--;
                qt[(qh + qn) % qc] = t; qg[(qh + qn) % qc] = g; qn++;
                while (qt[qh] < t - la) { qh = (qh + 1) % qc; qn--; }
                double target = qg[qh];
                // atak: önden bakış süresinin ~1/4'ü (pencere içinde hedefe ulaşır), bırakma 80 ms
                if (target < env) env = atk * env + (1 - atk) * target;
                else env = rel * env + (1 - rel) * target;
                float ol = dl[w], or = dr[w];
                dl[w] = l[i]; dr[w] = r[i];
                w = (w + 1) % la;
                float g2 = (float) env;
                float a = ol * g2, b = or * g2;
                l[i] = a > ceil ? ceil : a < -ceil ? -ceil : a;
                r[i] = b > ceil ? ceil : b < -ceil ? -ceil : b;
                t++;
            }
        }
    }

    // ------------------------------------------------------------------ Uzay
    /** Freeverb (Jezar) */
    public static final class Reverb implements Fx {
        static final int[] COMB = {1116, 1188, 1277, 1356, 1422, 1491, 1557, 1617};
        static final int[] AP = {556, 441, 341, 225};
        final float[][] cbL = new float[8][], cbR = new float[8][], apL = new float[4][], apR = new float[4][];
        final int[] ciL = new int[8], ciR = new int[8], aiL = new int[4], aiR = new int[4];
        final float[] fsL = new float[8], fsR = new float[8];
        final float fb, damp, wet1, wet2, dry;
        final float[] pre; int pw; final int preN;

        /** size 0..1, damping 0..1, wet 0..1, width 0..1, preDelayMs */
        public Reverb(double size, double damping, double wet, double width, double preDelayMs) {
            for (int i = 0; i < 8; i++) { cbL[i] = new float[COMB[i]]; cbR[i] = new float[COMB[i] + 23]; }
            for (int i = 0; i < 4; i++) { apL[i] = new float[AP[i]]; apR[i] = new float[AP[i] + 23]; }
            fb = (float) (size * 0.28 + 0.7);
            damp = (float) (damping * 0.4);
            float w = (float) (wet * 3);
            wet1 = w * (float) (width / 2 + 0.5);
            wet2 = w * (float) ((1 - width) / 2);
            dry = (float) (1 - wet * 0.5);
            preN = Math.max(1, (int) (preDelayMs * 0.001 * SR));
            pre = new float[preN * 2];
        }

        @Override
        public void process(float[] l, float[] r, int n) {
            for (int i = 0; i < n; i++) {
                float inp = (l[i] + r[i]) * 0.015f;
                // ön gecikme
                float d = pre[pw]; pre[pw] = inp; pw = (pw + 1) % preN; inp = preN > 1 ? d : inp;
                float oL = 0, oR = 0;
                for (int c = 0; c < 8; c++) {
                    float[] b = cbL[c]; int k = ciL[c]; float y = b[k];
                    fsL[c] = y * (1 - damp) + fsL[c] * damp; b[k] = inp + fsL[c] * fb; ciL[c] = (k + 1) % b.length; oL += y;
                    b = cbR[c]; k = ciR[c]; y = b[k];
                    fsR[c] = y * (1 - damp) + fsR[c] * damp; b[k] = inp + fsR[c] * fb; ciR[c] = (k + 1) % b.length; oR += y;
                }
                for (int a = 0; a < 4; a++) {
                    float[] b = apL[a]; int k = aiL[a]; float bo = b[k];
                    b[k] = oL + bo * 0.5f; oL = bo - oL; aiL[a] = (k + 1) % b.length;
                    b = apR[a]; k = aiR[a]; bo = b[k];
                    b[k] = oR + bo * 0.5f; oR = bo - oR; aiR[a] = (k + 1) % b.length;
                }
                float x = l[i], y = r[i];
                l[i] = oL * wet1 + oR * wet2 + x * dry;
                r[i] = oR * wet1 + oL * wet2 + y * dry;
            }
        }
    }

    /** Geri beslemeli yankı (geri besleme yolunda alçak geçiren; pingpong seçeneği) */
    public static final class Echo implements Fx {
        final float[] bl, br; int w; final int len;
        final float fb, mix; final boolean ping;
        float lpL, lpR;

        public Echo(double delayMs, double feedback, double mix, boolean pingPong) {
            len = Math.max(1, (int) (delayMs * 0.001 * SR));
            bl = new float[len]; br = new float[len];
            fb = (float) Math.min(0.95, feedback); this.mix = (float) mix; ping = pingPong;
        }

        @Override
        public void process(float[] l, float[] r, int n) {
            for (int i = 0; i < n; i++) {
                float dL = bl[w], dR = br[w];
                lpL += 0.45f * (dL - lpL); lpR += 0.45f * (dR - lpR);
                float x = l[i], y = r[i];
                if (ping) { bl[w] = (x + y) * 0.5f + lpR * fb; br[w] = lpL * fb; }
                else { bl[w] = x + lpL * fb; br[w] = y + lpR * fb; }
                w = (w + 1) % len;
                l[i] = x + dL * mix;
                r[i] = y + dR * mix;
            }
        }
    }

    /** Stereo genişlik: 0 = mono, 1 = aynı, 2 = çok geniş */
    public static Fx width(double amount) {
        final float a = (float) amount;
        return (l, r, n) -> {
            for (int i = 0; i < n; i++) {
                float m = (l[i] + r[i]) * 0.5f, s = (l[i] - r[i]) * 0.5f * a;
                l[i] = m + s; r[i] = m - s;
            }
        };
    }

    /** 8D ses: başın etrafında dönen kaynak hissi */
    public static Fx eightD(double hz) {
        return new Fx() {
            long t;
            final Biquad shade = Biquad.lowpass(5500, 0.707);
            @Override public void process(float[] l, float[] r, int n) {
                float[] bl = new float[n], br = new float[n];
                for (int i = 0; i < n; i++) {
                    double ph = 2 * Math.PI * hz * (t + i) / SR;
                    double pan = Math.sin(ph);           // -1 sol, +1 sağ
                    double back = (1 - Math.cos(ph)) * 0.5; // 0 önde, 1 arkada
                    double a = (pan + 1) * Math.PI / 4;
                    float m = (l[i] + r[i]) * 0.5f, s = (l[i] - r[i]) * 0.25f;
                    bl[i] = (float) (m * Math.cos(a) * 1.3 + s);
                    br[i] = (float) (m * Math.sin(a) * 1.3 - s);
                    // arkadayken hafif boğuk
                    l[i] = (float) back; r[i] = 0;
                }
                float[] sl = bl.clone(), sr = br.clone();
                shade.process(sl, sr, n);
                for (int i = 0; i < n; i++) {
                    float b = l[i];
                    l[i] = bl[i] * (1 - b * 0.6f) + sl[i] * b * 0.6f;
                    r[i] = br[i] * (1 - b * 0.6f) + sr[i] * b * 0.6f;
                }
                t += n;
            }
        };
    }

    /** Halka modülatörü (robot/uzaylı) */
    public static Fx ringMod(double hz, double mix) {
        return new Fx() {
            long t;
            @Override public void process(float[] l, float[] r, int n) {
                for (int i = 0; i < n; i++) {
                    float c = (float) Math.sin(2 * Math.PI * hz * (t++) / SR);
                    l[i] = (float) (l[i] * (1 - mix) + l[i] * c * mix);
                    r[i] = (float) (r[i] * (1 - mix) + r[i] * c * mix);
                }
            }
        };
    }

    /** Yumuşak doyum / distorsiyon (drive dB) */
    public static Fx drive(double driveDb, double outDb) {
        final float d = db2lin(driveDb), o = db2lin(outDb);
        final float k = (float) (o / Math.tanh(d));
        return (l, r, n) -> {
            for (int i = 0; i < n; i++) {
                l[i] = (float) Math.tanh(l[i] * d) * k;
                r[i] = (float) Math.tanh(r[i] * d) * k;
            }
        };
    }

    /** Lo-fi: bit derinliği ve örnekleme hızı düşürme */
    public static Fx crush(int bits, int hold) {
        return new Fx() {
            int c; float hl, hr;
            final float q = (float) Math.pow(2, bits - 1);
            @Override public void process(float[] l, float[] r, int n) {
                for (int i = 0; i < n; i++) {
                    if (c++ % hold == 0) { hl = Math.round(l[i] * q) / q; hr = Math.round(r[i] * q) / q; }
                    l[i] = hl; r[i] = hr;
                }
            }
        };
    }

    /** Kısa geri beslemeli tarak filtresi (metalik ton) */
    public static Fx comb(double ms, double fb, double mix) {
        return new Echo(ms, fb, mix, false);
    }

    // ------------------------------------------------------------------ FFT
    static final class Fft {
        final int n; final double[] cos, sin; final int[] rev;
        Fft(int n) {
            this.n = n; cos = new double[n / 2]; sin = new double[n / 2];
            for (int i = 0; i < n / 2; i++) { cos[i] = Math.cos(2 * Math.PI * i / n); sin[i] = Math.sin(2 * Math.PI * i / n); }
            rev = new int[n]; int bits = Integer.numberOfTrailingZeros(n);
            for (int i = 0; i < n; i++) rev[i] = Integer.reverse(i) >>> (32 - bits);
        }
        void transform(double[] re, double[] im, boolean inverse) {
            for (int i = 0; i < n; i++) { int j = rev[i]; if (j > i) { double t = re[i]; re[i] = re[j]; re[j] = t; t = im[i]; im[i] = im[j]; im[j] = t; } }
            double sign = inverse ? 1 : -1;
            for (int len = 2; len <= n; len <<= 1) {
                int half = len >> 1, step = n / len;
                for (int i = 0; i < n; i += len) for (int j = 0; j < half; j++) {
                    double wr = cos[j * step], wi = sign * sin[j * step];
                    int k = i + j, m = k + half;
                    double tr = wr * re[m] - wi * im[m], ti = wr * im[m] + wi * re[m];
                    re[m] = re[k] - tr; im[m] = im[k] - ti; re[k] += tr; im[k] += ti;
                }
            }
            if (inverse) { double s = 1.0 / n; for (int i = 0; i < n; i++) { re[i] *= s; im[i] *= s; } }
        }
    }

    static double[] hann(int n) {
        double[] w = new double[n];
        for (int i = 0; i < n; i++) w[i] = 0.5 - 0.5 * Math.cos(2 * Math.PI * i / n);
        return w;
    }

    // ------------------------------------------------------------------ Yeniden örnekleme
    /**
     * Pencereli sinc yeniden örnekleyici. step = çıkış örneği başına ilerlenen giriş örneği
     * (ör. 48 kHz → 44,1 kHz için 48000/44100). step > 1 iken kenar yumuşatma süzgeci otomatik daralır.
     */
    public static final class Resampler {
        static final int ZC = 16, PH = 256;
        final double step;
        final float cut;
        final float[] table; // [PH+1][2*ZC]
        float[] bl = new float[4096], br = new float[4096];
        int len;          // tampondaki örnek sayısı
        double pos = ZC;  // okuma konumu (tampon içinde); başta ZC sıfır doldurulur
        float[] ol = new float[4096], or = new float[4096];

        public Resampler(double step) {
            this.step = step;
            cut = (float) Math.min(1.0, 1.0 / step) * 0.97f;
            table = new float[(PH + 1) * 2 * ZC];
            for (int p = 0; p <= PH; p++) {
                double frac = p / (double) PH;
                for (int k = 0; k < 2 * ZC; k++) {
                    double x = k - ZC + 1 - frac; // örnek konumu - okuma konumu
                    double s = x == 0 ? 1 : Math.sin(Math.PI * x * cut) / (Math.PI * x * cut);
                    double wn = (x + ZC) / (2.0 * ZC); // 0..1
                    double win = wn <= 0 || wn >= 1 ? 0 : 0.42 - 0.5 * Math.cos(2 * Math.PI * wn) + 0.08 * Math.cos(4 * Math.PI * wn);
                    table[p * 2 * ZC + k] = (float) (s * win * cut);
                }
            }
            len = ZC; // başlangıç sıfırları
        }

        public void process(float[] l, float[] r, int n, Out out) throws IOException {
            ensure(len + n);
            System.arraycopy(l, 0, bl, len, n);
            System.arraycopy(r, 0, br, len, n);
            len += n;
            drain(out, false);
        }

        public void flush(Out out) throws IOException {
            ensure(len + 2 * ZC);
            for (int i = 0; i < 2 * ZC; i++) { bl[len + i] = 0; br[len + i] = 0; }
            len += 2 * ZC;
            drain(out, true);
        }

        private void ensure(int cap) {
            if (bl.length < cap) {
                int c = Math.max(cap, bl.length * 2);
                bl = java.util.Arrays.copyOf(bl, c); br = java.util.Arrays.copyOf(br, c);
            }
        }

        private void drain(Out out, boolean last) throws IOException {
            int m = 0;
            while (pos + ZC < len) {
                int i0 = (int) pos;
                double frac = pos - i0;
                double fp = frac * PH;
                int p = (int) fp; float pf = (float) (fp - p);
                int base = i0 - ZC + 1;
                int t0 = p * 2 * ZC, t1 = t0 + 2 * ZC;
                float sl = 0, sr = 0;
                for (int k = 0; k < 2 * ZC; k++) {
                    float c = table[t0 + k] + (table[t1 + k] - table[t0 + k]) * pf;
                    sl += bl[base + k] * c; sr += br[base + k] * c;
                }
                if (m == ol.length) { out.put(ol, or, m); m = 0; }
                ol[m] = sl; or[m] = sr; m++;
                pos += step;
            }
            if (m > 0) out.put(ol, or, m);
            // kullanılmış örnekleri at (ZC geçmiş kalsın)
            int drop = (int) pos - ZC;
            if (drop > 0) {
                System.arraycopy(bl, drop, bl, 0, len - drop);
                System.arraycopy(br, drop, br, 0, len - drop);
                len -= drop; pos -= drop;
            }
        }
    }

    // ------------------------------------------------------------------ Faz vokoderi
    /**
     * Bağımsız tempo ve ton değiştirici: faz kilitli (identity phase locking) faz vokoderi
     * + sinc yeniden örnekleme. tempo 2 = iki kat hızlı, pitchSemis +12 = bir oktav tiz.
     */
    public static final class Stretcher {
        static final int N = 4096, HS = 1024;
        final double s;      // analiz/sentez atlama oranı
        final double tempo;
        final double pitch;
        final double ha;
        final Fft fft = new Fft(N);
        final double[] win = hann(N);
        final double[][] prevPh = new double[2][N / 2 + 1], synPh = new double[2][N / 2 + 1];
        final double[] re = new double[N], im = new double[N], mag = new double[N / 2 + 1], ph = new double[N / 2 + 1];
        final boolean[] peak = new boolean[N / 2 + 1];
        float[][] in = {new float[N * 4], new float[N * 4]};
        int inLen; long inStart; // in[0] = global giriş örneği inStart
        final double[][] acc = {new double[N + HS], new double[N + HS]};
        long frame; long lastT = -1;
        final Resampler rs;
        final boolean bypass;
        long toDrop, produced, expect = -1;
        final Out sink;
        final float[] tl = new float[HS], tr = new float[HS];

        public Stretcher(double tempo, double pitchSemis, Out out) {
            pitch = Math.pow(2, pitchSemis / 12.0);
            this.tempo = tempo;
            s = tempo / pitch;            // ton için önce pitch kat uzat, sonra yeniden örnekle
            ha = HS * s;
            bypass = Math.abs(tempo - 1) < 1e-4 && Math.abs(pitchSemis) < 1e-3;
            rs = Math.abs(pitch - 1) < 1e-6 ? null : new Resampler(pitch);
            sink = out;
            // ön dolgu: N/2 sıfır → sentez tarafında N/2/s örnek, yeniden örnekleme sonrası N/2/s/pitch
            int pad = N / 2;
            inLen = pad; inStart = -pad;
            toDrop = Math.round(pad / s / pitch);
        }

        private final Out trimmed = new Out() {
            @Override public void put(float[] l, float[] r, int n) throws IOException {
                int off = 0;
                if (toDrop > 0) { int d = (int) Math.min(toDrop, n); toDrop -= d; off = d; }
                int m = n - off;
                if (expect >= 0) m = (int) Math.max(0, Math.min(m, expect - produced));
                if (m <= 0) return;
                if (off == 0) sink.put(l, r, m);
                else sink.put(java.util.Arrays.copyOfRange(l, off, off + m), java.util.Arrays.copyOfRange(r, off, off + m), m);
                produced += m;
            }
        };

        private void emit(float[] l, float[] r, int n) throws IOException {
            if (rs != null) rs.process(l, r, n, trimmed); else trimmed.put(l, r, n);
        }

        long fed;

        public void process(float[] l, float[] r, int n) throws IOException {
            fed += n;
            if (bypass) { sink.put(l, r, n); return; }
            if (inLen + n > in[0].length) {
                int c = Math.max(inLen + n, in[0].length * 2);
                in[0] = java.util.Arrays.copyOf(in[0], c); in[1] = java.util.Arrays.copyOf(in[1], c);
            }
            System.arraycopy(l, 0, in[0], inLen, n);
            System.arraycopy(r, 0, in[1], inLen, n);
            inLen += n;
            run();
        }

        public void finish() throws IOException {
            if (bypass) return;
            expect = Math.round(fed / tempo);
            float[] z = new float[N];
            // kuyruğu boşalt
            for (int k = 0; k < 3; k++) {
                if (inLen + N > in[0].length) { in[0] = java.util.Arrays.copyOf(in[0], inLen + N * 2); in[1] = java.util.Arrays.copyOf(in[1], inLen + N * 2); }
                System.arraycopy(z, 0, in[0], inLen, N); System.arraycopy(z, 0, in[1], inLen, N); inLen += N;
                run();
            }
            // birikmiş son parça
            float[] ol = new float[N], or = new float[N];
            for (int i = 0; i < N; i++) { ol[i] = (float) acc[0][i]; or[i] = (float) acc[1][i]; }
            emit(ol, or, N);
            if (rs != null) rs.flush(trimmed);
            // eksik kalırsa sessizlikle tamamla
            while (produced < expect) {
                int m = (int) Math.min(HS, expect - produced);
                sink.put(new float[m], new float[m], m); produced += m;
            }
        }

        private void run() throws IOException {
            while (true) {
                // dolgulu akışta analiz başlangıcı gt; tamponun başı dolgulu akışta (inStart + N/2)
                long gt = Math.round(frame * ha);
                int li = (int) (gt - (inStart + N / 2));
                if (li < 0) li = 0;
                if (li + N > inLen) break;
                int dt = lastT < 0 ? 0 : (int) (gt - lastT);
                for (int c = 0; c < 2; c++) {
                    float[] x = in[c];
                    for (int i = 0; i < N; i++) { re[i] = x[li + i] * win[i]; im[i] = 0; }
                    fft.transform(re, im, false);
                    for (int j = 0; j <= N / 2; j++) { mag[j] = Math.hypot(re[j], im[j]); ph[j] = Math.atan2(im[j], re[j]); }
                    double[] pp = prevPh[c], sp = synPh[c];
                    if (dt == 0) {
                        System.arraycopy(ph, 0, sp, 0, N / 2 + 1);
                    } else {
                        // tepeler
                        for (int j = 0; j <= N / 2; j++) {
                            double m = mag[j];
                            peak[j] = (j < 2 || m > mag[j - 1] && m > mag[j - 2]) && (j > N / 2 - 2 || m >= mag[j + 1] && m >= mag[j + 2]);
                        }
                        for (int j = 0; j <= N / 2; j++) {
                            if (!peak[j]) continue;
                            double w = 2 * Math.PI * j / N;
                            double d = ph[j] - pp[j] - w * dt;
                            d -= 2 * Math.PI * Math.rint(d / (2 * Math.PI));
                            double f = w + d / dt;
                            sp[j] = sp[j] + f * HS;
                        }
                        // tepe olmayanlar en yakın tepeye kilitlenir
                        int lastPeak = -1;
                        for (int j = 0; j <= N / 2; j++) {
                            if (peak[j]) { lastPeak = j; continue; }
                            int nxt = j + 1; while (nxt <= N / 2 && !peak[nxt]) nxt++;
                            int p = lastPeak < 0 ? (nxt <= N / 2 ? nxt : -1) : (nxt > N / 2 || j - lastPeak <= nxt - j ? lastPeak : nxt);
                            if (p < 0) { double w = 2 * Math.PI * j / N; sp[j] = sp[j] + w * HS; }
                            else sp[j] = sp[p] + (ph[j] - ph[p]);
                        }
                    }
                    System.arraycopy(ph, 0, pp, 0, N / 2 + 1);
                    for (int j = 0; j <= N / 2; j++) {
                        re[j] = mag[j] * Math.cos(sp[j]); im[j] = mag[j] * Math.sin(sp[j]);
                        if (j > 0 && j < N / 2) { re[N - j] = re[j]; im[N - j] = -im[j]; }
                    }
                    im[0] = 0; im[N / 2] = 0;
                    fft.transform(re, im, true);
                    double[] a = acc[c];
                    for (int i = 0; i < N; i++) a[i] += re[i] * win[i] / 1.5;
                }
                lastT = gt;
                frame++;
                // HS örnek hazır
                for (int i = 0; i < HS; i++) { tl[i] = (float) acc[0][i]; tr[i] = (float) acc[1][i]; }
                for (int c = 0; c < 2; c++) {
                    System.arraycopy(acc[c], HS, acc[c], 0, N);
                    java.util.Arrays.fill(acc[c], N, N + HS, 0);
                }
                emit(tl, tr, HS);
                // eski girişleri at
                long nextGt = Math.round(frame * ha);
                int drop = (int) Math.min(inLen, nextGt - (inStart + N / 2));
                if (drop > 16384) {
                    System.arraycopy(in[0], drop, in[0], 0, inLen - drop);
                    System.arraycopy(in[1], drop, in[1], 0, inLen - drop);
                    inLen -= drop; inStart += drop;
                }
            }
        }
    }

    // ------------------------------------------------------------------ Gürültü azaltma
    /**
     * Spektral kapılama ile gürültü azaltma. Önce profile() ile her frekans bandının gürültü tabanı
     * çıkarılır (dosyanın en sessiz %10'u), sonra process() ile akış temizlenir. Gecikme N örnektir.
     */
    public static final class Denoiser {
        static final int N = 2048, H = 512, BINS = N / 2 + 1;
        final Fft fft = new Fft(N);
        final double[] win = hann(N);
        final double[] re = new double[N], im = new double[N], re2 = new double[N], im2 = new double[N];
        final int[][] hist = new int[BINS][180];
        long histFrames;
        double[] noise = new double[BINS];
        final double[] gPrev = new double[BINS], g = new double[BINS];
        double strength = 0.6;

        // akış durumu
        final float[] bufL = new float[N], bufR = new float[N];
        int fill;
        final double[] accL = new double[N], accR = new double[N];

        /** Gürültü profili için örnek ekle (mono karışım) */
        public void profile(float[] l, float[] r, int n) {
            for (int i = 0; i < n; i++) {
                bufL[fill] = (l[i] + r[i]) * 0.5f; fill++;
                if (fill == N) {
                    for (int k = 0; k < N; k++) { re[k] = bufL[k] * win[k]; im[k] = 0; }
                    fft.transform(re, im, false);
                    for (int j = 0; j < BINS; j++) {
                        double db = lin2db(Math.hypot(re[j], im[j]));
                        int b = (int) Math.max(0, Math.min(179, db + 140));
                        hist[j][b]++;
                    }
                    histFrames++;
                    System.arraycopy(bufL, H, bufL, 0, N - H); fill = N - H;
                }
            }
        }

        /** Profili tamamla; percentil 0..1 (0.1 = en sessiz %10) */
        public void finishProfile(double percentile) {
            for (int j = 0; j < BINS; j++) {
                long target = (long) (histFrames * percentile), c = 0; int b = 0;
                for (; b < 180; b++) { c += hist[j][b]; if (c > target) break; }
                // Rayleigh dağılımı varsayımıyla yüzdelik büyüklükten ortalama gürültü gücüne geç
                double m = Math.pow(10, (b - 140 + 0.5) / 20.0);
                noise[j] = m * m / (-Math.log(1 - percentile));
            }
            // frekans ekseninde yumuşat
            double[] sm = noise.clone();
            for (int j = 1; j < BINS - 1; j++) noise[j] = (sm[j - 1] + 2 * sm[j] + sm[j + 1]) / 4;
            fill = 0;
            java.util.Arrays.fill(bufL, 0); java.util.Arrays.fill(bufR, 0);
            java.util.Arrays.fill(gPrev, 1);
        }

        public void setStrength(double s) { strength = Math.max(0, Math.min(1, s)); }

        public int latency() { return N - H; }

        public void process(float[] l, float[] r, int n, Out out) throws IOException {
            float[] ol = new float[n + H], or = new float[n + H];
            int m = 0;
            for (int i = 0; i < n; i++) {
                bufL[fill] = l[i]; bufR[fill] = r[i]; fill++;
                if (fill == N) {
                    frameOut();
                    for (int k = 0; k < H; k++) { ol[m] = (float) accL[k]; or[m] = (float) accR[k]; m++; }
                    System.arraycopy(accL, H, accL, 0, N - H); java.util.Arrays.fill(accL, N - H, N, 0);
                    System.arraycopy(accR, H, accR, 0, N - H); java.util.Arrays.fill(accR, N - H, N, 0);
                    System.arraycopy(bufL, H, bufL, 0, N - H); System.arraycopy(bufR, H, bufR, 0, N - H); fill = N - H;
                }
            }
            if (m > 0) out.put(ol, or, m);
        }

        private void frameOut() {
            for (int k = 0; k < N; k++) { re[k] = bufL[k] * win[k]; im[k] = 0; re2[k] = bufR[k] * win[k]; im2[k] = 0; }
            fft.transform(re, im, false);
            fft.transform(re2, im2, false);
            double over = 2.0 + 3.0 * strength;            // gürültü gücünün kaç katı çıkarılır
            double floor = db2lin(-8 - 22 * strength);     // en fazla azaltma
            for (int j = 0; j < BINS; j++) {
                double m2 = (re[j] * re[j] + im[j] * im[j] + re2[j] * re2[j] + im2[j] * im2[j]) * 0.5;
                double nn = noise[j] * over;
                double snr = Math.max(0, m2 - nn) / (nn + 1e-20);
                double gg = snr / (1 + snr);
                g[j] = Math.max(floor, gg);
            }
            // zaman ve frekans yumuşatma (müzikal gürültüyü azaltır)
            for (int j = 0; j < BINS; j++) {
                double a = j > 0 ? g[j - 1] : g[j], b = j < BINS - 1 ? g[j + 1] : g[j];
                double v = (a + 2 * g[j] + b) / 4;
                v = v > gPrev[j] ? 0.5 * v + 0.5 * gPrev[j] : 0.35 * v + 0.65 * gPrev[j];
                gPrev[j] = v;
            }
            for (int j = 0; j < BINS; j++) {
                double v = gPrev[j];
                re[j] *= v; im[j] *= v; re2[j] *= v; im2[j] *= v;
                if (j > 0 && j < N / 2) { re[N - j] = re[j]; im[N - j] = -im[j]; re2[N - j] = re2[j]; im2[N - j] = -im2[j]; }
            }
            fft.transform(re, im, true);
            fft.transform(re2, im2, true);
            for (int k = 0; k < N; k++) { accL[k] += re[k] * win[k] / 1.5; accR[k] += re2[k] * win[k] / 1.5; }
        }

        public void flush(Out out) throws IOException {
            float[] z = new float[N];
            process(z, z, N, out);
        }
    }

    // ------------------------------------------------------------------ Ses yüksekliği
    /** ITU-R BS.1770 entegre ses yüksekliği (LUFS) ölçer */
    public static final class Loudness {
        final Biquad shelf = Biquad.highShelf(1500, 0.7071, 4.0), hp = Biquad.highpass(38, 0.5);
        final int block = (int) (0.4 * SR), hop = (int) (0.1 * SR);
        final double[] ring = new double[4]; int rc;
        double acc; int cnt;
        final java.util.ArrayList<Double> blocks = new java.util.ArrayList<>();
        double peak;

        public void add(float[] l, float[] r, int n) {
            float[] a = java.util.Arrays.copyOf(l, n), b = java.util.Arrays.copyOf(r, n);
            for (int i = 0; i < n; i++) peak = Math.max(peak, Math.max(Math.abs(l[i]), Math.abs(r[i])));
            shelf.process(a, b, n); hp.process(a, b, n);
            for (int i = 0; i < n; i++) {
                acc += a[i] * a[i] + b[i] * b[i];
                if (++cnt == hop) {
                    ring[rc++ % 4] = acc / hop; acc = 0; cnt = 0;
                    if (rc >= 4) blocks.add((ring[0] + ring[1] + ring[2] + ring[3]) / 4);
                }
            }
        }

        public double lufs() {
            if (blocks.isEmpty()) return -70;
            double s = 0; int c = 0;
            for (double z : blocks) { if (-0.691 + 10 * Math.log10(z + 1e-20) > -70) { s += z; c++; } }
            if (c == 0) return -70;
            double rel = -0.691 + 10 * Math.log10(s / c) - 10;
            s = 0; c = 0;
            for (double z : blocks) { if (-0.691 + 10 * Math.log10(z + 1e-20) > rel) { s += z; c++; } }
            return c == 0 ? -70 : -0.691 + 10 * Math.log10(s / c);
        }

        public double peakDb() { return lin2db(peak); }
    }
}
