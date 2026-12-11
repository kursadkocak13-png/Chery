package com.kocak.edits;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;

/**
 * Ses düzenleme işlemleri. Her işlem bir ham dosyadan yenisini üretir (geri alma için eski korunur).
 * Seçim varsa (selB > selA) efektler yalnızca seçime uygulanır ve kenarlar tıkırtısız birleştirilir.
 */
public final class Studio {
    public interface Progress { boolean update(double f); }

    /** Bir uri'yi ham dosyaya çözen yardımcı (MainActivity sağlar) */
    public interface Loader { File load(String uri, Progress p) throws IOException; }

    private Studio() { }

    static final int BLOCK = Raw.BLOCK;

    // ----------------------------------------------------------------- yardımcılar
    /** fx'i [from,to) aralığına uygular; gecikmeyi telafi eder, tail kadar kuyruk ekler */
    static void runFx(Raw.Reader in, Raw.Writer out, long from, long to, Dsp.Fx fx, int latency, int tail, Progress p) throws IOException {
        float[] l = new float[BLOCK], r = new float[BLOCK];
        in.seek(from);
        long left = to - from, done = 0, total = Math.max(1, to - from);
        int skip = latency;
        long extra = latency + tail;
        while (left > 0 || extra > 0) {
            int k;
            if (left > 0) {
                k = in.read(l, r, (int) Math.min(left, BLOCK));
                if (k <= 0) { left = 0; continue; }
                left -= k;
            } else {
                k = (int) Math.min(extra, BLOCK);
                java.util.Arrays.fill(l, 0, k, 0); java.util.Arrays.fill(r, 0, k, 0);
                extra -= k;
            }
            fx.process(l, r, k);
            int off = Math.min(skip, k);
            skip -= off;
            if (k - off > 0) out.write(l, r, off, k - off);
            done += k;
            if (p != null && !p.update(Math.min(1, done / (double) total))) throw new IOException("İptal edildi");
        }
    }

    /** Akış dönüştürücü (uzunluk değiştirebilir) */
    interface Stream {
        void feed(float[] l, float[] r, int n, Dsp.Out out) throws IOException;
        void end(Dsp.Out out) throws IOException;
    }

    static void runStream(Raw.Reader in, Raw.Writer out, long from, long to, Stream s, Progress p) throws IOException {
        float[] l = new float[BLOCK], r = new float[BLOCK];
        in.seek(from);
        long left = to - from, done = 0, total = Math.max(1, to - from);
        Dsp.Out o = out::write;
        while (left > 0) {
            int k = in.read(l, r, (int) Math.min(left, BLOCK));
            if (k <= 0) break;
            left -= k;
            s.feed(l, r, k, o);
            done += k;
            if (p != null && !p.update(Math.min(1, done / (double) total))) throw new IOException("İptal edildi");
        }
        s.end(o);
    }

    /** Seçimin kenarlarında işlenmiş ile orijinal arasında 10 ms geçiş yapar */
    static void crossfadeEdges(File orig, File processedRegion, long from, long to, File dst) throws IOException {
        int xf = (int) Math.min(441, (to - from) / 4);
        try (Raw.Reader o = new Raw.Reader(orig); Raw.Reader pr = new Raw.Reader(processedRegion); Raw.Writer w = new Raw.Writer(dst)) {
            Raw.copy(o, w, 0, from);
            long n = pr.frames;
            float[] l = new float[BLOCK], r = new float[BLOCK], ol = new float[BLOCK], or = new float[BLOCK];
            long pos = 0;
            pr.seek(0);
            o.seek(from);
            boolean same = n == to - from;
            while (pos < n) {
                int k = pr.read(l, r, (int) Math.min(BLOCK, n - pos));
                if (k <= 0) break;
                if (same && xf > 0) {
                    o.read(ol, or, k);
                    for (int i = 0; i < k; i++) {
                        long q = pos + i;
                        float a = 1;
                        if (q < xf) a = q / (float) xf;
                        else if (q >= n - xf) a = (n - 1 - q) / (float) xf;
                        if (a < 1) { l[i] = l[i] * a + ol[i] * (1 - a); r[i] = r[i] * a + or[i] * (1 - a); }
                    }
                }
                w.write(l, r, k);
                pos += k;
            }
            Raw.copy(o, w, to, o.frames);
        }
    }

    // ----------------------------------------------------------------- işlem
    /**
     * @return yeni dosyanın kare sayısı. Seçimli işlemlerde seçim [selA, selB).
     */
    public static long apply(JSONObject op, File src, File dst, long selA, long selB, File tmpDir, Loader loader, Progress p) throws Exception {
        String name = op.getString("op");
        long total = Raw.frames(src);
        boolean hasSel = selB > selA && selA >= 0 && selB <= total && (selB - selA) >= 64;
        long a = hasSel ? selA : 0, b = hasSel ? selB : total;

        switch (name) {
            // --------------------------------------------------- kurgu
            case "trim": { // seçimi tut
                if (!hasSel) throw new IOException("Önce bir bölge seçin");
                try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(dst)) { Raw.copy(in, w, a, b); }
                return Raw.frames(dst);
            }
            case "cut": { // seçimi sil (birleşim noktasında kısa geçiş)
                if (!hasSel) throw new IOException("Önce bir bölge seçin");
                int xf = 220;
                try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(dst)) {
                    long head = Math.max(0, a - xf);
                    Raw.copy(in, w, 0, head);
                    float[] l1 = new float[xf], r1 = new float[xf], l2 = new float[xf], r2 = new float[xf];
                    in.seek(head); int k1 = in.read(l1, r1, (int) (a - head));
                    in.seek(b); int k2 = in.read(l2, r2, (int) Math.min(xf, total - b));
                    int k = Math.min(k1, k2);
                    for (int i = 0; i < k; i++) { float t = (i + 1) / (float) (k + 1); l1[i] = l1[i] * (1 - t) + l2[i] * t; r1[i] = r1[i] * (1 - t) + r2[i] * t; }
                    if (k1 > 0) w.write(l1, r1, k1);
                    Raw.copy(in, w, b + Math.min(k, k2), total);
                }
                return Raw.frames(dst);
            }
            case "silence": { // seçimi sustur
                if (!hasSel) throw new IOException("Önce bir bölge seçin");
                return fxRegion(src, dst, a, b, (l, r, n) -> { java.util.Arrays.fill(l, 0, n, 0); java.util.Arrays.fill(r, 0, n, 0); }, 0, 0, tmpDir, p, true);
            }
            case "insertSilence": {
                long n = Math.round(op.optDouble("sec", 1) * Raw.SR);
                long at = Math.max(0, Math.min(total, selA));
                try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(dst)) {
                    Raw.copy(in, w, 0, at); w.silence(n); Raw.copy(in, w, at, total);
                }
                return Raw.frames(dst);
            }
            case "fadeIn": case "fadeOut": {
                long len = hasSel ? b - a : Math.min(total, Math.round(op.optDouble("sec", 3) * Raw.SR));
                final long fa = hasSel ? a : name.equals("fadeIn") ? 0 : total - len;
                final boolean in = name.equals("fadeIn");
                final String curve = op.optString("curve", "s");
                Dsp.Fx f = new Dsp.Fx() {
                    long t;
                    @Override public void process(float[] l, float[] r, int n) {
                        for (int i = 0; i < n; i++, t++) {
                            double x = t / (double) Math.max(1, len - 1);
                            if (!in) x = 1 - x;
                            double g = curve.equals("lin") ? x : curve.equals("exp") ? x * x : 0.5 - 0.5 * Math.cos(Math.PI * x);
                            l[i] *= g; r[i] *= g;
                        }
                    }
                };
                return fxRegion(src, dst, fa, fa + len, f, 0, 0, tmpDir, p, false);
            }
            case "reverse": {
                File reg = new File(tmpDir, "rev.raw");
                try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(reg)) {
                    float[] l = new float[BLOCK], r = new float[BLOCK];
                    long end = b;
                    while (end > a) {
                        int k = (int) Math.min(BLOCK, end - a);
                        in.seek(end - k);
                        in.read(l, r, k);
                        for (int i = 0, j = k - 1; i < j; i++, j--) {
                            float t = l[i]; l[i] = l[j]; l[j] = t; t = r[i]; r[i] = r[j]; r[j] = t;
                        }
                        w.write(l, r, k);
                        end -= k;
                    }
                }
                crossfadeEdges(src, reg, a, b, dst);
                reg.delete();
                return Raw.frames(dst);
            }
            case "append": case "insert": case "mix": {
                File other = loader.load(op.getString("uri"), f -> p == null || p.update(f * 0.5));
                long on = Raw.frames(other);
                try (Raw.Reader in = new Raw.Reader(src); Raw.Reader ot = new Raw.Reader(other); Raw.Writer w = new Raw.Writer(dst)) {
                    if (name.equals("append")) { Raw.copy(in, w, 0, total); Raw.copy(ot, w, 0, on); }
                    else if (name.equals("insert")) {
                        long at = Math.max(0, Math.min(total, selA));
                        Raw.copy(in, w, 0, at); Raw.copy(ot, w, 0, on); Raw.copy(in, w, at, total);
                    } else {
                        long at = Math.max(0, Math.min(total, Math.round(op.optDouble("at", selA / (double) Raw.SR) * Raw.SR)));
                        float g = Dsp.db2lin(op.optDouble("gainDb", 0)), g0 = Dsp.db2lin(op.optDouble("baseDb", 0));
                        long end = Math.max(total, at + on);
                        float[] l = new float[BLOCK], r = new float[BLOCK], l2 = new float[BLOCK], r2 = new float[BLOCK];
                        in.seek(0);
                        for (long pos = 0; pos < end; ) {
                            int k = (int) Math.min(BLOCK, end - pos);
                            java.util.Arrays.fill(l, 0); java.util.Arrays.fill(r, 0);
                            in.read(l, r, k);
                            // diğer dosyanın bu bloğa düşen kısmı
                            long s0 = pos - at;
                            java.util.Arrays.fill(l2, 0); java.util.Arrays.fill(r2, 0);
                            if (s0 + k > 0 && s0 < on) {
                                int off = (int) Math.max(0, -s0);
                                ot.seek(Math.max(0, s0));
                                ot.read(l2, r2, off, (int) Math.min(k - off, on - Math.max(0, s0)));
                            }
                            for (int i = 0; i < k; i++) { l[i] = l[i] * g0 + l2[i] * g; r[i] = r[i] * g0 + r2[i] * g; }
                            w.write(l, r, k);
                            pos += k;
                        }
                    }
                }
                return Raw.frames(dst);
            }

            // --------------------------------------------------- seviye
            case "gain": return fxRegion(src, dst, a, b, Dsp.gain(op.optDouble("db", 0)), 0, 0, tmpDir, p, false);
            case "normalize": {
                String mode = op.optString("mode", "peak");
                double target = op.optDouble("target", mode.equals("lufs") ? -14 : -1);
                Dsp.Loudness ld = new Dsp.Loudness();
                try (Raw.Reader in = new Raw.Reader(src)) {
                    float[] l = new float[BLOCK], r = new float[BLOCK];
                    in.seek(a);
                    for (long left = b - a; left > 0; ) {
                        int k = in.read(l, r, (int) Math.min(left, BLOCK)); if (k <= 0) break;
                        ld.add(l, r, k); left -= k;
                    }
                }
                double g;
                Dsp.Chain c = new Dsp.Chain();
                int lat = 0;
                if (mode.equals("lufs")) {
                    g = target - ld.lufs();
                    c.add(Dsp.gain(g));
                    if (ld.peakDb() + g > -1) { Dsp.Limiter lim = new Dsp.Limiter(-1); c.add(lim); lat = lim.latency(); }
                } else {
                    g = target - ld.peakDb();
                    c.add(Dsp.gain(g));
                }
                return fxRegion(src, dst, a, b, c, lat, 0, tmpDir, p, false);
            }
            case "comp": {
                Dsp.Compressor cp = new Dsp.Compressor(op.optDouble("thr", -18), op.optDouble("ratio", 3), op.optDouble("atk", 10), op.optDouble("rel", 150), op.optDouble("makeup", 0));
                return fxRegion(src, dst, a, b, cp, 0, 0, tmpDir, p, false);
            }
            case "limit": {
                Dsp.Limiter lim = new Dsp.Limiter(op.optDouble("ceil", -1));
                return fxRegion(src, dst, a, b, lim, lim.latency(), 0, tmpDir, p, false);
            }

            // --------------------------------------------------- ton rengi
            case "eq": {
                JSONArray g = op.optJSONArray("g");
                double[] v = new double[5];
                for (int i = 0; i < 5; i++) v[i] = g == null ? 0 : g.optDouble(i, 0);
                return fxRegion(src, dst, a, b, Dsp.eq(v[0], v[1], v[2], v[3], v[4]), 0, 0, tmpDir, p, false);
            }
            case "hpf": return fxRegion(src, dst, a, b, new Dsp.Chain().add(Dsp.Biquad.highpass(op.optDouble("hz", 80), 0.707)).add(Dsp.Biquad.highpass(op.optDouble("hz", 80), 0.707)), 0, 0, tmpDir, p, false);
            case "lpf": return fxRegion(src, dst, a, b, new Dsp.Chain().add(Dsp.Biquad.lowpass(op.optDouble("hz", 8000), 0.707)).add(Dsp.Biquad.lowpass(op.optDouble("hz", 8000), 0.707)), 0, 0, tmpDir, p, false);
            case "bass": return fxRegion(src, dst, a, b, new Dsp.Chain().add(Dsp.Biquad.lowShelf(100, 0.8, op.optDouble("db", 6))).add(new Dsp.Limiter(-1)), 220, 0, tmpDir, p, false);

            // --------------------------------------------------- uzay
            case "reverb": {
                String pr = op.optString("preset", "hall");
                double wet = op.optDouble("wet", 0.3);
                Dsp.Reverb rv;
                switch (pr) {
                    case "room": rv = new Dsp.Reverb(0.45, 0.5, wet, 0.8, 5); break;
                    case "plate": rv = new Dsp.Reverb(0.6, 0.2, wet, 1.0, 10); break;
                    case "church": rv = new Dsp.Reverb(0.95, 0.3, wet, 1.0, 40); break;
                    default: rv = new Dsp.Reverb(0.8, 0.35, wet, 1.0, 25);
                }
                return fxRegion(src, dst, a, b, rv, 0, hasSel ? 0 : (int) (3 * Raw.SR), tmpDir, p, false);
            }
            case "echo": {
                double ms = op.optDouble("ms", 350), fb = op.optDouble("fb", 0.4);
                int tail = hasSel ? 0 : (int) Math.min(8 * Raw.SR, ms * 0.001 * Raw.SR * Math.log(0.001) / Math.log(Math.max(0.05, fb)));
                return fxRegion(src, dst, a, b, new Dsp.Echo(ms, fb, op.optDouble("mix", 0.35), op.optBoolean("ping", false)), 0, tail, tmpDir, p, false);
            }
            case "8d": return fxRegion(src, dst, a, b, new Dsp.Chain().add(Dsp.eightD(op.optDouble("hz", 0.12))).add(new Dsp.Reverb(0.6, 0.4, 0.12, 1, 10)), 0, 0, tmpDir, p, false);
            case "width": return fxRegion(src, dst, a, b, Dsp.width(op.optDouble("amt", 1.5)), 0, 0, tmpDir, p, false);
            case "mono": return fxRegion(src, dst, a, b, Dsp.width(0), 0, 0, tmpDir, p, false);
            case "karaoke": // klasik merkez kanal iptali (yapay zekâ ayırma yerine hızlı yöntem)
                return fxRegion(src, dst, a, b, (l, r, n) -> { for (int i = 0; i < n; i++) { float s = (l[i] - r[i]); l[i] = s; r[i] = s; } }, 0, 0, tmpDir, p, false);

            // --------------------------------------------------- zaman / ton
            case "tempo": case "pitch": case "speed": {
                double tempo = name.equals("pitch") ? 1 : op.optDouble("x", 1);
                double semis = name.equals("tempo") ? 0 : name.equals("pitch") ? op.optDouble("st", 0) : 12 * Math.log(tempo) / Math.log(2);
                if (name.equals("pitch") && op.has("cents")) semis += op.optDouble("cents", 0) / 100.0;
                final double tp = tempo, st = semis;
                return streamRegion(src, dst, a, b, () -> new Stream() {
                    Dsp.Stretcher s;
                    Dsp.Out cur;
                    final Dsp.Out relay = (l, r, n) -> cur.put(l, r, n);
                    @Override public void feed(float[] l, float[] r, int n, Dsp.Out out) throws IOException {
                        cur = out;
                        if (s == null) s = new Dsp.Stretcher(tp, st, relay);
                        s.process(l, r, n);
                    }
                    @Override public void end(Dsp.Out out) throws IOException { cur = out; if (s != null) s.finish(); }
                }, tmpDir, p);
            }

            // --------------------------------------------------- temizlik
            case "denoise": {
                double strength = op.optDouble("strength", 0.6);
                Dsp.Denoiser dn = new Dsp.Denoiser();
                // profil: "profileSel" ise yalnızca seçilen gürültü örneğinden, değilse işlenen bölgenin tamamından
                boolean fromSel = op.optBoolean("profileSel", false) && hasSel;
                long pa = fromSel ? a : a, pb = fromSel ? b : b;
                try (Raw.Reader in = new Raw.Reader(src)) {
                    float[] l = new float[BLOCK], r = new float[BLOCK];
                    in.seek(pa);
                    for (long left = pb - pa; left > 0; ) { int k = in.read(l, r, (int) Math.min(left, BLOCK)); if (k <= 0) break; dn.profile(l, r, k); left -= k; }
                }
                dn.finishProfile(fromSel ? 0.5 : 0.1);
                dn.setStrength(strength);
                // gürültü örneği seçildiyse temizlik tüm dosyaya uygulanır
                long ra = fromSel ? 0 : a, rb = fromSel ? total : b;
                final int lat = dn.latency();
                return streamRegion(src, dst, ra, rb, () -> new Stream() {
                    long skip = lat, fed, emitted;
                    // gecikmeyi at, çıkışı giriş uzunluğuyla sınırla (uzunluk birebir korunur)
                    Dsp.Out wrap(Dsp.Out out) {
                        return (l, r, n) -> {
                            int off = (int) Math.min(skip, n); skip -= off;
                            int m = (int) Math.min(n - off, fed - emitted);
                            if (m <= 0) return;
                            out.put(java.util.Arrays.copyOfRange(l, off, off + m), java.util.Arrays.copyOfRange(r, off, off + m), m);
                            emitted += m;
                        };
                    }
                    @Override public void feed(float[] l, float[] r, int n, Dsp.Out out) throws IOException { fed += n; dn.process(l, r, n, wrap(out)); }
                    @Override public void end(Dsp.Out out) throws IOException {
                        float[] z = new float[lat + 2 * Dsp.Denoiser.N];
                        dn.process(z, z, z.length, wrap(out));
                    }
                }, tmpDir, p, true);
            }
            case "removeSilence": {
                File work = src;
                if (hasSel) {
                    work = new File(tmpDir, "rs_in.raw");
                    try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(work)) { Raw.copy(in, w, a, b); }
                }
                long[] seg = Analysis.voiced(work, op.optDouble("thr", 12), op.optDouble("gap", 0.35), op.optDouble("pad", 0.08));
                if (seg.length == 0) throw new IOException("Silinecek sessizlik bulunamadı");
                File reg = new File(tmpDir, "rs_out.raw");
                try (Raw.Reader in = new Raw.Reader(work); Raw.Writer w = new Raw.Writer(reg)) {
                    for (int i = 0; i + 1 < seg.length; i += 2) {
                        // her parçaya 5 ms giriş/çıkış
                        long s0 = seg[i], s1 = seg[i + 1];
                        int f = (int) Math.min(220, (s1 - s0) / 2);
                        float[] l = new float[BLOCK], r = new float[BLOCK];
                        in.seek(s0);
                        for (long pos = s0; pos < s1; ) {
                            int k = in.read(l, r, (int) Math.min(BLOCK, s1 - pos)); if (k <= 0) break;
                            for (int j = 0; j < k; j++) {
                                long q = pos + j;
                                float g = 1;
                                if (q - s0 < f) g = (q - s0) / (float) f; else if (s1 - 1 - q < f) g = (s1 - 1 - q) / (float) f;
                                l[j] *= g; r[j] *= g;
                            }
                            w.write(l, r, k); pos += k;
                        }
                    }
                }
                if (hasSel) {
                    try (Raw.Reader in = new Raw.Reader(src); Raw.Reader rg = new Raw.Reader(reg); Raw.Writer w = new Raw.Writer(dst)) {
                        Raw.copy(in, w, 0, a); Raw.copy(rg, w, 0, rg.frames); Raw.copy(in, w, b, total);
                    }
                    work.delete();
                } else {
                    if (!reg.renameTo(dst)) throw new IOException("dosya taşınamadı");
                }
                reg.delete();
                return Raw.frames(dst);
            }
            case "clean": {
                // "Temiz kayıt": gürültü azaltma → alçak kesme → kompresör → varlık EQ → yayın seviyesi
                File t1 = new File(tmpDir, "c1.raw"), t2 = new File(tmpDir, "c2.raw");
                JSONObject d = new JSONObject().put("op", "denoise").put("strength", op.optDouble("strength", 0.55));
                apply(d, src, t1, selA, selB, tmpDir, loader, f -> p == null || p.update(f * 0.5));
                Dsp.Chain c = new Dsp.Chain()
                        .add(Dsp.Biquad.highpass(85, 0.707)).add(Dsp.Biquad.highpass(85, 0.707))
                        .add(Dsp.Biquad.peak(250, 1.0, -2))          // çamur
                        .add(new Dsp.Compressor(-22, 3, 8, 120, 4))
                        .add(Dsp.Biquad.peak(3500, 0.9, 2.5))        // anlaşılırlık
                        .add(Dsp.Biquad.highShelf(10000, 0.7, 2));   // hava
                apply2fx(t1, t2, c, 0, f -> p == null || p.update(0.5 + f * 0.25));
                JSONObject n = new JSONObject().put("op", "normalize").put("mode", "lufs").put("target", op.optDouble("lufs", -16));
                long r = apply(n, t2, dst, -1, -1, tmpDir, loader, f -> p == null || p.update(0.75 + f * 0.25));
                t1.delete(); t2.delete();
                return r;
            }
            case "master": {
                // Otomatik mastering: hafif EQ eğrisi + yapıştırıcı kompresör + stereo + -14 LUFS / -1 dBTP
                File t1 = new File(tmpDir, "m1.raw");
                double amt = op.optDouble("amt", 0.6);
                Dsp.Chain c = new Dsp.Chain()
                        .add(Dsp.Biquad.highpass(28, 0.707))
                        .add(Dsp.Biquad.lowShelf(90, 0.7, 1.5 * amt))
                        .add(Dsp.Biquad.peak(300, 0.8, -1.2 * amt))
                        .add(Dsp.Biquad.highShelf(9000, 0.7, 2.0 * amt))
                        .add(new Dsp.Compressor(-16, 1.8 + amt, 25, 200, 1.5 * amt))
                        .add(Dsp.width(1 + 0.15 * amt));
                apply2fx(src, t1, c, 0, f -> p == null || p.update(f * 0.6));
                JSONObject n = new JSONObject().put("op", "normalize").put("mode", "lufs").put("target", op.optDouble("lufs", -14));
                long r = apply(n, t1, dst, -1, -1, tmpDir, loader, f -> p == null || p.update(0.6 + f * 0.4));
                t1.delete();
                return r;
            }

            // --------------------------------------------------- ses değiştirici
            case "voice": {
                String v = op.optString("preset", "robot");
                double semis = 0;
                Dsp.Chain c = new Dsp.Chain();
                switch (v) {
                    case "robot": c.add(Dsp.ringMod(55, 0.85)).add(Dsp.comb(7, 0.55, 0.6)).add(Dsp.Biquad.peak(1800, 1.2, 4)); break;
                    case "sincap": semis = 7; c.add(Dsp.Biquad.highShelf(6000, 0.7, -2)); break;
                    case "canavar": semis = -7; c.add(Dsp.Biquad.lowShelf(150, 0.7, 4)).add(Dsp.drive(6, -3)); break;
                    case "kadin": semis = 4; break;
                    case "erkek": semis = -4; c.add(Dsp.Biquad.lowShelf(140, 0.7, 2)); break;
                    case "telefon": c.add(Dsp.Biquad.highpass(400, 0.9)).add(Dsp.Biquad.highpass(400, 0.9)).add(Dsp.Biquad.lowpass(3200, 0.9)).add(Dsp.Biquad.lowpass(3200, 0.9)).add(Dsp.drive(8, -4)); break;
                    case "radyo": c.add(Dsp.Biquad.highpass(500, 0.8)).add(Dsp.Biquad.lowpass(4500, 0.8)).add(new Dsp.Compressor(-25, 6, 3, 80, 8)).add(Dsp.drive(4, -2)); break;
                    case "megafon": c.add(Dsp.Biquad.highpass(700, 1)).add(Dsp.Biquad.lowpass(3000, 1)).add(Dsp.drive(20, -6)).add(Dsp.Biquad.peak(1500, 2, 6)); break;
                    case "uzayli": semis = 3; c.add(Dsp.ringMod(420, 0.35)).add(new Dsp.Echo(90, 0.5, 0.35, true)); break;
                    case "magara": c.add(new Dsp.Echo(260, 0.45, 0.4, false)).add(new Dsp.Reverb(0.9, 0.5, 0.35, 1, 30)); break;
                    case "stadyum": c.add(new Dsp.Reverb(0.97, 0.25, 0.45, 1, 60)).add(new Dsp.Echo(420, 0.25, 0.2, true)); break;
                    case "lofi": c.add(Dsp.Biquad.lowpass(3800, 0.7)).add(Dsp.crush(10, 3)).add(Dsp.Biquad.highpass(120, 0.7)); break;
                    case "studyo": c.add(Dsp.Biquad.highpass(90, 0.707)).add(new Dsp.Compressor(-20, 3, 6, 120, 4)).add(Dsp.Biquad.peak(4000, 0.9, 3)).add(Dsp.Biquad.highShelf(11000, 0.7, 2.5)).add(new Dsp.Reverb(0.55, 0.3, 0.12, 1, 15)); break;
                    case "koro": c.add(new Dsp.Echo(23, 0.2, 0.5, true)).add(new Dsp.Echo(31, 0.2, 0.4, true)).add(new Dsp.Reverb(0.7, 0.3, 0.25, 1, 20)); break;
                    default: break;
                }
                if (semis == 0) return fxRegion(src, dst, a, b, c, 0, 0, tmpDir, p, false);
                File t1 = new File(tmpDir, "v1.raw");
                apply(new JSONObject().put("op", "pitch").put("st", semis), src, t1, selA, selB, tmpDir, loader, f -> p == null || p.update(f * 0.7));
                long r;
                if (c.isEmpty()) { if (!t1.renameTo(dst)) throw new IOException("dosya taşınamadı"); return Raw.frames(dst); }
                // ton aynı uzunlukta kaldığı için seçim sınırları değişmez
                r = fxRegion(t1, dst, a, b, c, 0, 0, tmpDir, f -> p == null || p.update(0.7 + f * 0.3), false);
                t1.delete();
                return r;
            }
            default:
                throw new IOException("Bilinmeyen işlem: " + name);
        }
    }

    static void apply2fx(File src, File dst, Dsp.Fx fx, int latency, Progress p) throws IOException {
        try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(dst)) {
            runFx(in, w, 0, in.frames, fx, latency, 0, p);
        }
    }

    /** Seçime (ya da tümüne) efekt uygular, geri kalanı kopyalar */
    static long fxRegion(File src, File dst, long a, long b, Dsp.Fx fx, int latency, int tail, File tmpDir, Progress p, boolean hard) throws IOException {
        long total = Raw.frames(src);
        if (a == 0 && b == total) {
            try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(dst)) { runFx(in, w, 0, total, fx, latency, tail, p); }
            return Raw.frames(dst);
        }
        File reg = new File(tmpDir, "reg.raw");
        try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(reg)) { runFx(in, w, a, b, fx, latency, 0, p); }
        if (hard) {
            try (Raw.Reader in = new Raw.Reader(src); Raw.Reader rg = new Raw.Reader(reg); Raw.Writer w = new Raw.Writer(dst)) {
                Raw.copy(in, w, 0, a); Raw.copy(rg, w, 0, rg.frames); Raw.copy(in, w, b, total);
            }
        } else crossfadeEdges(src, reg, a, b, dst);
        reg.delete();
        return Raw.frames(dst);
    }

    interface StreamFactory { Stream make(); }

    static long streamRegion(File src, File dst, long a, long b, StreamFactory sf, File tmpDir, Progress p) throws IOException {
        return streamRegion(src, dst, a, b, sf, tmpDir, p, false);
    }

    static long streamRegion(File src, File dst, long a, long b, StreamFactory sf, File tmpDir, Progress p, boolean xfade) throws IOException {
        long total = Raw.frames(src);
        if (a == 0 && b == total) {
            try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(dst)) { runStream(in, w, 0, total, sf.make(), p); }
            return Raw.frames(dst);
        }
        File reg = new File(tmpDir, "sreg.raw");
        try (Raw.Reader in = new Raw.Reader(src); Raw.Writer w = new Raw.Writer(reg)) { runStream(in, w, a, b, sf.make(), p); }
        if (xfade && Raw.frames(reg) == b - a) crossfadeEdges(src, reg, a, b, dst);
        else {
            try (Raw.Reader in = new Raw.Reader(src); Raw.Reader rg = new Raw.Reader(reg); Raw.Writer w = new Raw.Writer(dst)) {
                Raw.copy(in, w, 0, a); Raw.copy(rg, w, 0, rg.frames); Raw.copy(in, w, b, total);
            }
        }
        reg.delete();
        return Raw.frames(dst);
    }

    /** Birden çok ham dosyayı kazançlarıyla karıştırır (kök/stem karıştırıcı) */
    public static void mix(File[] srcs, float[] gains, File dst, boolean limit, Progress p) throws IOException {
        long n = 0;
        for (File f : srcs) n = Math.max(n, Raw.frames(f));
        Raw.Reader[] rd = new Raw.Reader[srcs.length];
        try (Raw.Writer w = new Raw.Writer(dst)) {
            for (int i = 0; i < srcs.length; i++) rd[i] = new Raw.Reader(srcs[i]);
            float[] l = new float[BLOCK], r = new float[BLOCK], tl = new float[BLOCK], tr = new float[BLOCK];
            Dsp.Limiter lim = limit ? new Dsp.Limiter(-0.5) : null;
            int skip = lim != null ? lim.latency() : 0;
            for (long pos = 0; pos < n + skip; ) {
                int k = (int) Math.min(BLOCK, n + skip - pos);
                java.util.Arrays.fill(l, 0); java.util.Arrays.fill(r, 0);
                for (int i = 0; i < rd.length; i++) {
                    if (gains[i] == 0) continue;
                    java.util.Arrays.fill(tl, 0); java.util.Arrays.fill(tr, 0);
                    rd[i].read(tl, tr, k);
                    for (int j = 0; j < k; j++) { l[j] += tl[j] * gains[i]; r[j] += tr[j] * gains[i]; }
                }
                if (lim != null) lim.process(l, r, k);
                int off = (int) Math.min(skip, k); skip -= off;
                if (k - off > 0) w.write(l, r, off, k - off);
                pos += k;
                if (p != null && !p.update(pos / (double) Math.max(1, n))) throw new IOException("İptal edildi");
            }
        } finally {
            for (Raw.Reader x : rd) if (x != null) x.close();
        }
    }
}
