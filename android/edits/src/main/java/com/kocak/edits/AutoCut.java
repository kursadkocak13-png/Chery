package com.kocak.edits;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.PointF;
import android.media.FaceDetector;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Auto Cut: videoları cihaz üzerinde analiz edip otomatik kurgu (zaman çizelgesi) üretir.
 *
 * Her klip için kareler örneklenir ve şunlar ölçülür: netlik (Laplace varyansı), pozlama, kontrast,
 * renk canlılığı, hareket miktarı, sahne değişimleri (renk histogramı farkı) ve yüzler (konum + sayı).
 * Klibin sesi çözülüp konuşma/ses enerjisi çıkarılır. Müzik varsa BPM, vuruşlar ve en enerjik bölüm
 * (nakarat/drop) bulunur. En yüksek puanlı anlar seçilir, kesmeler vuruşlara oturtulur; yüz varsa
 * dikey kadraj yüze göre ortalanır; stile göre renk, geçiş ve efektler eklenir.
 */
public final class AutoCut {
    public interface Progress { boolean update(double f, String stage); }

    public interface Decoder { File decode(String uri, Codec.Progress p) throws Exception; }

    private AutoCut() { }

    static final class Sample {
        double t, sharp, mean, std, color, motion, sceneDiff, faceX = Double.NaN, faceY = Double.NaN, faceSize;
        int faces;
        double score;
    }

    static final class Source {
        int index;
        String uri, type;
        double dur, fps, srcW, srcH;
        boolean hasAudio;
        List<Sample> s = new ArrayList<>();
        float[] audioDb; // 0,1 sn'lik pencereler
        long[] voiced;   // konuşma bölgeleri (kare)
        double meanLuma = 0.5, quality;
        int sceneCount = 1;
    }

    static final class Seg {
        Source src; double in, out, speed = 1, score; double focusX, focusY; boolean hasFace;
    }

    // ------------------------------------------------------------------ ana giriş
    public static JSONObject run(Context ctx, JSONObject req, File tmp, Decoder dec, Progress pr) throws Exception {
        JSONArray clips = req.getJSONArray("clips");
        String style = req.optString("style", "dinamik");
        String aspect = req.optString("aspect", "9:16");
        double target = req.optDouble("target", 0);
        JSONObject musicReq = req.optJSONObject("music");
        double targetAR = aspect.equals("16:9") ? 16 / 9.0 : aspect.equals("1:1") ? 1 : aspect.equals("4:5") ? 0.8 : 9 / 16.0;

        // 1) klipleri analiz et
        List<Source> srcs = new ArrayList<>();
        int nc = clips.length();
        for (int i = 0; i < nc; i++) {
            JSONObject c = clips.getJSONObject(i);
            Source s = new Source();
            s.index = i; s.uri = c.getString("uri"); s.type = c.optString("type", "video");
            final int fi = i;
            Progress sub = (f, st) -> pr.update((fi + f) / nc * 0.7, st);
            if ("image".equals(s.type)) analyzeImage(ctx, s, sub);
            else analyzeVideo(ctx, s, tmp, dec, style, sub);
            srcs.add(s);
        }

        // 2) müzik: BPM, vuruşlar, en enerjik bölüm
        Analysis.Tempo tempo = null;
        double musicStart = 0, musicDur = 0;
        double[] beats = null;
        if (musicReq != null) {
            pr.update(0.72, "Müzik analiz ediliyor (BPM, nakarat)…");
            File m = dec.decode(musicReq.getString("uri"), f -> pr.update(0.72 + f * 0.08, "Müzik çözülüyor…"));
            musicDur = Raw.seconds(m);
            tempo = Analysis.tempo(m);
            beats = tempo.beats;
        }

        // 3) hedef süre
        double material = 0;
        for (Source s : srcs) material += s.type.equals("image") ? 3 : s.dur;
        if (target <= 0) {
            switch (style) {
                case "sinematik": target = Math.min(45, Math.max(12, material * 0.45)); break;
                case "vlog": target = Math.min(180, material); break;
                case "hikaye": target = Math.min(60, Math.max(15, material * 0.5)); break;
                default: target = Math.min(30, Math.max(8, material * 0.35));
            }
        }
        if (musicReq != null && musicDur > 0) target = Math.min(target, musicDur);

        // müzik başlangıcı: hedef süre boyunca en yüksek enerjili ölçü başı
        if (tempo != null && beats != null && beats.length > 8 && !style.equals("vlog")) {
            musicStart = bestMusicStart(dec, musicReq.getString("uri"), beats, target, musicDur);
        }

        pr.update(0.82, "En iyi anlar seçiliyor…");
        // 4) kesim noktaları (müziğe göre ya da sabit ritim)
        List<Double> cuts = new ArrayList<>();
        List<Seg> segs;
        if (style.equals("vlog")) {
            segs = vlogSegments(srcs, target);
        } else {
            double bpm = tempo != null && tempo.bpm > 0 ? tempo.bpm : (style.equals("sinematik") ? 90 : 120);
            double beat = 60 / bpm;
            int[] pattern = style.equals("sinematik") ? new int[]{8, 4, 4, 8, 4, 4} : style.equals("hikaye") ? new int[]{4, 4, 2, 4, 4, 2, 4} : new int[]{4, 2, 2, 1, 1, 2, 2, 2, 1, 1, 4};
            // ritim aralıkları çok kısa olmasın (hızlı şarkılarda vuruşları ikişer al)
            double minLen = style.equals("dinamik") ? 0.42 : 1.2;
            List<Double> grid = new ArrayList<>();
            if (beats != null && beats.length > 4) {
                for (double b : beats) if (b >= musicStart - 1e-3 && b <= musicStart + target + 1e-3) grid.add(b - musicStart);
                if (grid.isEmpty() || grid.get(0) > 0.05) grid.add(0, 0.0);
            } else {
                for (double x = 0; x <= target + 1e-6; x += beat) grid.add(x);
            }
            int gi = 0, pi = 0;
            cuts.add(0.0);
            while (gi < grid.size() - 1) {
                int stepBeats = pattern[pi++ % pattern.length];
                int ni = gi + stepBeats;
                // çok kısa parçaları uzat
                while (ni < grid.size() && grid.get(ni) - grid.get(gi) < minLen) ni++;
                if (ni >= grid.size()) break;
                cuts.add(grid.get(ni));
                gi = ni;
            }
            double end = Math.min(target, grid.isEmpty() ? target : grid.get(grid.size() - 1));
            if (cuts.get(cuts.size() - 1) < end - 0.3) cuts.add(end);
            if (cuts.size() < 2) { cuts.clear(); cuts.add(0.0); cuts.add(target); }
            segs = choose(srcs, cuts, style);
        }

        // 5) zaman çizelgesi
        pr.update(0.92, "Kurgu oluşturuluyor…");
        JSONObject tl = new JSONObject();
        tl.put("aspect", aspect).put("res", 1080).put("fps", 30).put("fit", "fill");
        JSONArray outClips = new JSONArray();
        JSONArray fx = new JSONArray();
        double pos = 0;
        int k = 0;
        String lookName; double lookI;
        switch (style) {
            case "sinematik": lookName = "sinematik"; lookI = 0.85; break;
            case "hikaye": lookName = "kodak"; lookI = 0.7; break;
            case "vlog": lookName = "yok"; lookI = 0; break;
            default: lookName = "canli"; lookI = 0.55;
        }
        for (Seg sg : segs) {
            JSONObject c = new JSONObject();
            c.put("uri", sg.src.uri).put("type", sg.src.type);
            if (sg.src.type.equals("image")) c.put("dur", sg.out - sg.in);
            else c.put("in", round(sg.in)).put("out", round(sg.out)).put("speed", sg.speed);
            c.put("srcW", sg.src.srcW).put("srcH", sg.src.srcH);
            // dikey kadrajı yüze göre ortala
            if (sg.hasFace) c.put("focusX", round(sg.focusX)).put("focusY", round(sg.focusY));
            JSONObject look = new JSONObject().put("f", lookName).put("i", lookI);
            // otomatik pozlama düzeltmesi
            double ml = sg.src.meanLuma;
            if (ml < 0.38) look.put("exp", round(Math.min(0.6, (0.46 - ml) * 1.6)));
            else if (ml > 0.72) look.put("exp", round(Math.max(-0.4, (0.6 - ml) * 1.2)));
            if (style.equals("sinematik")) look.put("vig", 0.35).put("grain", 0.18);
            if (style.equals("hikaye")) look.put("vig", 0.2).put("grain", 0.1).put("fade", 0.15);
            c.put("look", look);
            // ses
            if (style.equals("vlog")) c.put("vol", 1);
            else c.put("vol", musicReq != null ? 0 : 0.8);
            // hareket ve geçişler
            if (sg.src.type.equals("image")) c.put("kb", k % 2 == 0 ? "in" : "out");
            else if (style.equals("sinematik")) c.put("kb", k % 3 == 0 ? "in" : k % 3 == 1 ? "out" : "none");
            if (k > 0) {
                switch (style) {
                    case "sinematik": c.put("tr", "fade").put("trDur", 0.6); break;
                    case "hikaye": c.put("tr", k % 4 == 0 ? "fade" : "none").put("trDur", 0.4); break;
                    case "dinamik": c.put("tr", k % 6 == 0 ? "spin" : k % 4 == 0 ? "zoom" : "none").put("trDur", 0.3); break;
                    default: break;
                }
            }
            double len = sg.src.type.equals("image") ? sg.out - sg.in : (sg.out - sg.in) / sg.speed;
            if (style.equals("dinamik") && k > 0) {
                fx.put(new JSONObject().put("t", round(pos)).put("type", k % 8 == 0 ? "flash" : k % 2 == 0 ? "zoom" : "shake"));
            }
            outClips.put(c);
            pos += len;
            k++;
        }
        tl.put("clips", outClips).put("fx", fx);
        tl.put("fadeIn", style.equals("sinematik") ? 0.8 : 0).put("fadeOut", style.equals("vlog") ? 0.8 : 1.2);
        if (style.equals("sinematik")) tl.put("letterbox", true);
        if (musicReq != null) {
            JSONObject mu = new JSONObject().put("uri", musicReq.getString("uri")).put("start", round(musicStart))
                    .put("vol", style.equals("vlog") ? 0.25 : 0.9).put("fadeIn", musicStart > 1 ? 0.3 : 0).put("fadeOut", 1.5)
                    .put("name", musicReq.optString("name", ""));
            if (style.equals("vlog")) mu.put("duck", 10);
            tl.put("music", mu);
        }
        String title = req.optString("title", "").trim();
        JSONArray texts = new JSONArray();
        if (!title.isEmpty()) {
            texts.put(new JSONObject().put("t", title).put("start", 0.2).put("end", Math.min(3.2, pos - 0.2))
                    .put("x", 0.5).put("y", style.equals("sinematik") ? 0.5 : 0.78).put("size", style.equals("sinematik") ? 0.05 : 0.065)
                    .put("font", style.equals("sinematik") ? "serif" : "bold").put("anim", style.equals("sinematik") ? "fade" : "pop")
                    .put("color", "#FFFFFF").put("shadow", true).put("stroke", style.equals("dinamik") ? 1 : 0));
        }
        tl.put("texts", texts);

        // 6) rapor
        JSONObject rep = new JSONObject();
        int faces = 0, scenes = 0;
        for (Source s : srcs) { scenes += s.sceneCount; for (Sample x : s.s) if (x.faces > 0) { faces++; } }
        rep.put("clips", srcs.size()).put("scenes", scenes).put("faceFrames", faces).put("segments", segs.size())
                .put("duration", round(pos)).put("style", style);
        if (tempo != null) rep.put("bpm", tempo.bpm).put("musicStart", round(musicStart));
        tl.put("report", rep);
        pr.update(1, "Hazır");
        return tl;
    }

    static double round(double v) { return Math.round(v * 1000) / 1000.0; }

    // ------------------------------------------------------------------ video analizi
    static void analyzeVideo(Context ctx, Source s, File tmp, Decoder dec, String style, Progress pr) throws Exception {
        Uri uri = Uri.parse(s.uri);
        Codec.Info info = Codec.probe(ctx, uri);
        s.dur = info.durationUs / 1e6;
        s.fps = info.fps;
        s.hasAudio = info.hasAudio;
        boolean rot = info.rotation == 90 || info.rotation == 270;
        s.srcW = rot ? info.height : info.width;
        s.srcH = rot ? info.width : info.height;
        if (s.dur <= 0) throw new Exception("Video süresi okunamadı");

        // ses enerjisi (konuşma/olay)
        if (s.hasAudio) {
            try {
                File raw = dec.decode(s.uri, f -> pr.update(f * 0.3, "Klip " + (s.index + 1) + ": ses analizi…"));
                s.audioDb = Analysis.rmsDb(raw, 0.1);
                if (style.equals("vlog")) s.voiced = Analysis.voiced(raw, 12, 0.45, 0.12);
            } catch (Exception e) { s.audioDb = null; }
        }

        MediaMetadataRetriever mmr = new MediaMetadataRetriever();
        try {
            mmr.setDataSource(ctx, uri);
            double step = Math.max(0.33, Math.min(1.5, s.dur / 90.0));
            int opt = s.dur <= 90 ? MediaMetadataRetriever.OPTION_CLOSEST : MediaMetadataRetriever.OPTION_CLOSEST_SYNC;
            int[] prevHist = null; float[] prevGray = null;
            int n = (int) Math.max(1, Math.floor(s.dur / step));
            double lumSum = 0;
            for (int i = 0; i < n; i++) {
                double t = Math.min(s.dur - 0.05, (i + 0.5) * step);
                Bitmap b = frame(mmr, (long) (t * 1e6), opt);
                if (b == null) continue;
                if (rot && b.getWidth() > b.getHeight() && s.srcH > s.srcW) {
                    android.graphics.Matrix m = new android.graphics.Matrix(); m.postRotate(info.rotation);
                    Bitmap r = Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true); b.recycle(); b = r;
                }
                Sample x = new Sample();
                x.t = t;
                float[] gray = measure(b, x);
                int[] hist = hist(b);
                if (prevHist != null) x.sceneDiff = histDiff(prevHist, hist);
                if (prevGray != null && prevGray.length == gray.length) {
                    double d = 0; for (int k = 0; k < gray.length; k++) d += Math.abs(gray[k] - prevGray[k]);
                    x.motion = d / gray.length / step;
                }
                faces(b, x);
                prevHist = hist; prevGray = gray;
                lumSum += x.mean;
                s.s.add(x);
                b.recycle();
                if (!pr.update(0.3 + 0.7 * (i + 1) / n, "Klip " + (s.index + 1) + ": sahneler, yüzler, netlik…")) throw new Exception("İptal edildi");
            }
            s.meanLuma = s.s.isEmpty() ? 0.5 : lumSum / s.s.size();
        } finally {
            try { mmr.release(); } catch (Exception ignored) { }
        }
        score(s);
    }

    static void analyzeImage(Context ctx, Source s, Progress pr) throws Exception {
        s.dur = 3;
        Bitmap b;
        try (java.io.InputStream in = ctx.getContentResolver().openInputStream(Uri.parse(s.uri))) {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inSampleSize = 8;
            b = android.graphics.BitmapFactory.decodeStream(in, null, o);
        }
        Sample x = new Sample();
        x.t = 0;
        if (b != null) {
            s.srcW = b.getWidth(); s.srcH = b.getHeight();
            Bitmap sc = Bitmap.createScaledBitmap(b, 320, Math.max(2, (int) (320.0 * b.getHeight() / b.getWidth())) & ~1, true);
            measure(sc, x);
            faces(sc, x);
            s.meanLuma = x.mean;
            sc.recycle(); b.recycle();
        }
        x.score = 0.6;
        s.s.add(x);
        s.quality = 0.6;
        pr.update(1, "Fotoğraf " + (s.index + 1) + " analiz edildi");
    }

    static Bitmap frame(MediaMetadataRetriever mmr, long us, int opt) {
        try {
            if (Build.VERSION.SDK_INT >= 27) return mmr.getScaledFrameAtTime(us, opt, 320, 320);
            Bitmap b = mmr.getFrameAtTime(us, opt);
            if (b == null) return null;
            double sc = 320.0 / Math.max(b.getWidth(), b.getHeight());
            Bitmap r = Bitmap.createScaledBitmap(b, Math.max(2, (int) (b.getWidth() * sc)), Math.max(2, (int) (b.getHeight() * sc)), true);
            if (r != b) b.recycle();
            return r;
        } catch (Exception e) { return null; }
    }

    /** netlik, pozlama, kontrast, renk canlılığı; küçültülmüş gri görüntüyü döndürür (hareket için) */
    static float[] measure(Bitmap b, Sample x) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        float[] g = new float[w * h];
        double sum = 0, sum2 = 0, rg = 0, yb = 0, rg2 = 0, yb2 = 0;
        for (int i = 0; i < px.length; i++) {
            int c = px[i];
            double r = (c >> 16 & 255) / 255.0, gg = (c >> 8 & 255) / 255.0, bb = (c & 255) / 255.0;
            double y = 0.299 * r + 0.587 * gg + 0.114 * bb;
            g[i] = (float) y; sum += y; sum2 += y * y;
            double a = r - gg, d = 0.5 * (r + gg) - bb;
            rg += a; yb += d; rg2 += a * a; yb2 += d * d;
        }
        int n = px.length;
        x.mean = sum / n;
        x.std = Math.sqrt(Math.max(0, sum2 / n - x.mean * x.mean));
        double srg = Math.sqrt(Math.max(0, rg2 / n - (rg / n) * (rg / n))), syb = Math.sqrt(Math.max(0, yb2 / n - (yb / n) * (yb / n)));
        x.color = Math.sqrt(srg * srg + syb * syb) + 0.3 * Math.sqrt((rg / n) * (rg / n) + (yb / n) * (yb / n));
        // Laplace varyansı
        double ls = 0, ls2 = 0; int cnt = 0;
        for (int yy = 1; yy < h - 1; yy++) for (int xx = 1; xx < w - 1; xx++) {
            int i = yy * w + xx;
            double l = 4 * g[i] - g[i - 1] - g[i + 1] - g[i - w] + g[i + w] * -1;
            ls += l; ls2 += l * l; cnt++;
        }
        x.sharp = cnt > 0 ? ls2 / cnt - (ls / cnt) * (ls / cnt) : 0;
        // hareket için 40x? küçük gri
        int sw = 40, sh = Math.max(1, h * 40 / w);
        float[] small = new float[sw * sh];
        for (int yy = 0; yy < sh; yy++) for (int xx = 0; xx < sw; xx++) small[yy * sw + xx] = g[(yy * h / sh) * w + (xx * w / sw)];
        return small;
    }

    static int[] hist(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        int[] hs = new int[8 * 8 * 8];
        for (int c : px) hs[((c >> 21) & 7) << 6 | ((c >> 13) & 7) << 3 | ((c >> 5) & 7)]++;
        return hs;
    }

    static double histDiff(int[] a, int[] b) {
        double sa = 0, sb = 0, d = 0;
        for (int i = 0; i < a.length; i++) { sa += a[i]; sb += b[i]; }
        for (int i = 0; i < a.length; i++) d += Math.abs(a[i] / sa - b[i] / sb);
        return d / 2; // 0..1
    }

    static void faces(Bitmap b, Sample x) {
        try {
            int w = b.getWidth() & ~1, h = b.getHeight();
            if (w < 32 || h < 32) return;
            Bitmap c = b.getWidth() == w && b.getConfig() == Bitmap.Config.RGB_565 ? b : Bitmap.createBitmap(b, 0, 0, w, h).copy(Bitmap.Config.RGB_565, false);
            FaceDetector fd = new FaceDetector(w, h, 4);
            FaceDetector.Face[] fs = new FaceDetector.Face[4];
            int n = fd.findFaces(c, fs);
            double bx = 0, by = 0, wsum = 0, big = 0;
            int good = 0;
            for (int i = 0; i < n; i++) {
                if (fs[i] == null || fs[i].confidence() < 0.3f) continue;
                PointF p = new PointF(); fs[i].getMidPoint(p);
                double e = fs[i].eyesDistance();
                bx += p.x * e; by += p.y * e; wsum += e; big = Math.max(big, e);
                good++;
            }
            if (c != b) c.recycle();
            x.faces = good;
            if (good > 0) {
                x.faceX = bx / wsum / w; x.faceY = by / wsum / h; x.faceSize = big / w;
            }
        } catch (Exception ignored) { }
    }

    /** Her karenin puanı (klip içinde göreli) */
    static void score(Source s) {
        if (s.s.isEmpty()) return;
        double[] sharp = new double[s.s.size()];
        for (int i = 0; i < sharp.length; i++) sharp[i] = s.s.get(i).sharp;
        double[] sorted = sharp.clone(); java.util.Arrays.sort(sorted);
        double med = sorted[sorted.length / 2] + 1e-9, top = sorted[(int) (sorted.length * 0.9)] + 1e-9;
        double motMed;
        { double[] m = new double[s.s.size()]; for (int i = 0; i < m.length; i++) m[i] = s.s.get(i).motion; java.util.Arrays.sort(m); motMed = m[m.length / 2] + 1e-9; }
        int scenes = 1;
        double q = 0;
        for (int i = 0; i < s.s.size(); i++) {
            Sample x = s.s.get(i);
            if (x.sceneDiff > 0.45) scenes++;
            double sh = Math.min(1, x.sharp / top);
            double expo = 1 - Math.min(1, Math.abs(x.mean - 0.48) * 2.2);
            double contrast = Math.min(1, x.std / 0.22);
            double col = Math.min(1, x.color / 0.35);
            // orta düzey hareket iyi; aşırı hareket (titreme/bulanıklık) ceza
            double mv = x.motion / motMed;
            double motion = mv < 0.3 ? 0.35 : mv < 3 ? 0.8 : mv < 6 ? 0.55 : 0.2;
            double face = x.faces > 0 ? Math.min(1, 0.6 + x.faceSize * 3) : 0;
            double aud = 0;
            if (s.audioDb != null && s.audioDb.length > 0) {
                int ai = Math.min(s.audioDb.length - 1, (int) (x.t / 0.1));
                aud = Math.max(0, Math.min(1, (s.audioDb[ai] + 45) / 30));
            }
            double v = 0.26 * sh + 0.14 * expo + 0.1 * contrast + 0.12 * col + 0.12 * motion + 0.18 * face + 0.08 * aud;
            if (x.mean < 0.08 || x.mean > 0.95) v *= 0.3;        // simsiyah / bembeyaz
            if (x.sharp < med * 0.35) v *= 0.55;                  // bulanık
            x.score = v;
            q += v;
        }
        s.sceneCount = scenes;
        s.quality = q / s.s.size();
    }

    // ------------------------------------------------------------------ seçim
    /** Kesim aralıklarına klipleri dağıtır ve her aralık için klipteki en iyi pencereyi seçer */
    static List<Seg> choose(List<Source> srcs, List<Double> cuts, String style) {
        int slots = cuts.size() - 1;
        List<Seg> out = new ArrayList<>();
        if (srcs.isEmpty() || slots <= 0) return out;
        // klip başına aralık sayısı: kaliteli ve uzun kliplere daha çok
        double[] weight = new double[srcs.size()];
        double wsum = 0;
        for (int i = 0; i < weight.length; i++) {
            Source s = srcs.get(i);
            double len = s.type.equals("image") ? 2.5 : Math.min(s.dur, 60);
            weight[i] = (0.4 + s.quality) * Math.sqrt(Math.max(0.5, len));
            wsum += weight[i];
        }
        int[] count = new int[srcs.size()];
        int assigned = 0;
        if (slots >= srcs.size()) { for (int i = 0; i < count.length; i++) count[i] = 1; assigned = srcs.size(); }
        while (assigned < slots) {
            int best = 0; double bv = -1;
            for (int i = 0; i < count.length; i++) {
                Source s = srcs.get(i);
                // bir klipten alınabilecek en fazla parça (uzunluğu yetmeli)
                int cap = s.type.equals("image") ? 2 : (int) Math.max(1, s.dur / 1.0);
                if (count[i] >= cap) continue;
                double v = weight[i] / wsum / (count[i] + 1);
                if (v > bv) { bv = v; best = i; }
            }
            if (bv < 0) break;
            count[best]++; assigned++;
        }
        // aralıkları kliplere sırayla dağıt (klip sırası korunur, aynı klip art arda gelmesin diye harmanla)
        List<Integer> order = new ArrayList<>();
        int[] left = count.clone();
        int last = -1;
        for (int k = 0; k < slots; k++) {
            int pick = -1; double bv = -1;
            for (int i = 0; i < left.length; i++) {
                if (left[i] == 0) continue;
                double v = left[i] / (double) count[i] + (i == last ? -1 : 0) - i * 1e-3;
                if (v > bv) { bv = v; pick = i; }
            }
            if (pick < 0) break;
            order.add(pick); left[pick]--; last = pick;
        }
        // her klipten gereken parçalar: uzunlukları belli, en iyi örtüşmeyen pencereler
        List<List<double[]>> picked = new ArrayList<>();
        for (int i = 0; i < srcs.size(); i++) picked.add(new ArrayList<>());
        int[] used = new int[srcs.size()];
        for (int k = 0; k < order.size(); k++) {
            int ci = order.get(k);
            Source s = srcs.get(ci);
            double len = cuts.get(k + 1) - cuts.get(k);
            Seg sg = new Seg();
            sg.src = s;
            if (s.type.equals("image")) {
                sg.in = 0; sg.out = len;
                Sample x = s.s.get(0);
                if (x.faces > 0) { sg.hasFace = true; sg.focusX = x.faceX * 2 - 1; sg.focusY = x.faceY * 2 - 1; }
            } else {
                double speed = 1;
                // sinematik stil: yüksek kare hızlı ve hareketli çekimlerde ağır çekim
                if (style.equals("sinematik") && s.fps >= 50) speed = 0.5;
                double need = len * speed;
                if (need > s.dur - 0.05) { speed = Math.max(0.25, (s.dur - 0.05) / len); need = len * speed; }
                double[] w = bestWindow(s, need, picked.get(ci));
                sg.in = w[0]; sg.out = w[0] + need; sg.score = w[1]; sg.speed = round(speed);
                picked.get(ci).add(new double[]{sg.in, sg.out});
                focus(s, sg);
            }
            out.add(sg);
            used[ci]++;
        }
        // aynı klipten gelen parçalar zaman sırasıyla oynasın
        for (int i = 0; i < srcs.size(); i++) {
            List<Seg> mine = new ArrayList<>();
            List<Integer> idx = new ArrayList<>();
            for (int k = 0; k < out.size(); k++) if (out.get(k).src == srcs.get(i)) { mine.add(out.get(k)); idx.add(k); }
            List<double[]> spans = new ArrayList<>();
            for (Seg sg : mine) spans.add(new double[]{sg.in, sg.out, sg.speed, sg.focusX, sg.focusY, sg.hasFace ? 1 : 0});
            Collections.sort(spans, (a, b) -> Double.compare(a[0], b[0]));
            // pencere uzunlukları aralığa bağlı: sıralanmış başlangıçlarla yeniden eşle
            List<Double> starts = new ArrayList<>();
            for (double[] sp : spans) starts.add(sp[0]);
            for (int j = 0; j < mine.size(); j++) {
                Seg sg = mine.get(j);
                double l = sg.out - sg.in;
                double st = starts.get(j);
                if (st + l > sg.src.dur) st = Math.max(0, sg.src.dur - l - 0.02);
                sg.in = st; sg.out = st + l;
                focus(sg.src, sg);
            }
        }
        return out;
    }

    /** need saniyelik pencere: puanı en yüksek, daha önce seçilenlerle örtüşmeyen */
    static double[] bestWindow(Source s, double need, List<double[]> taken) {
        double best = -1e9, bt = 0;
        double step = 0.1;
        for (double st = 0; st + need <= s.dur - 0.02 || st == 0; st += step) {
            double end = Math.min(s.dur, st + need);
            boolean overlap = false;
            for (double[] t : taken) if (st < t[1] + 0.25 && end > t[0] - 0.25) { overlap = true; break; }
            double sc = 0; int c = 0; boolean cut = false;
            for (Sample x : s.s) {
                if (x.t < st || x.t > end) continue;
                sc += x.score; c++;
                if (x.t > st + 0.15 && x.sceneDiff > 0.45) cut = true; // pencerenin içinde sahne değişmesin
            }
            double v = c > 0 ? sc / c : 0.3;
            if (cut) v *= 0.6;
            if (overlap) v -= 1;
            // ses olayları (gülme, alkış, vurgu) küçük bonus
            if (s.audioDb != null) {
                int a = (int) (st / 0.1), b = Math.min(s.audioDb.length, (int) (end / 0.1));
                double mx = -100; for (int i = a; i < b; i++) mx = Math.max(mx, s.audioDb[i]);
                v += 0.05 * Math.max(0, Math.min(1, (mx + 35) / 25));
            }
            if (v > best) { best = v; bt = st; }
            if (st + need > s.dur - 0.02) break;
        }
        return new double[]{bt, best};
    }

    /** Penceredeki yüzlerin ortalama konumu → odak (−1..1) */
    static void focus(Source s, Seg sg) {
        double fx = 0, fy = 0, w = 0;
        for (Sample x : s.s) {
            if (x.t < sg.in - 0.2 || x.t > sg.out + 0.2 || x.faces == 0 || Double.isNaN(x.faceX)) continue;
            double ww = 0.5 + x.faceSize;
            fx += x.faceX * ww; fy += x.faceY * ww; w += ww;
        }
        if (w > 0) {
            sg.hasFace = true;
            sg.focusX = Math.max(-1, Math.min(1, (fx / w) * 2 - 1));
            // yüz kadrajın üst üçte birine gelsin
            sg.focusY = Math.max(-1, Math.min(1, ((fy / w) - 0.15) * 2 - 1));
        } else {
            sg.hasFace = false;
        }
    }

    /** Vlog: konuşulan bölgeleri tut, sessizlikleri at (atlamalı kesim), puanı düşük kısımları kısalt */
    static List<Seg> vlogSegments(List<Source> srcs, double target) {
        List<Seg> out = new ArrayList<>();
        for (Source s : srcs) {
            if (s.type.equals("image")) {
                Seg sg = new Seg(); sg.src = s; sg.in = 0; sg.out = 2.5; out.add(sg); continue;
            }
            if (s.voiced != null && s.voiced.length >= 2) {
                for (int i = 0; i + 1 < s.voiced.length; i += 2) {
                    Seg sg = new Seg(); sg.src = s;
                    sg.in = s.voiced[i] / (double) Raw.SR; sg.out = Math.min(s.dur, s.voiced[i + 1] / (double) Raw.SR);
                    if (sg.out - sg.in < 0.4) continue;
                    focus(s, sg);
                    out.add(sg);
                }
            } else {
                // konuşma yoksa en iyi %60
                double need = Math.min(s.dur, Math.max(2, s.dur * 0.6));
                double[] w = bestWindow(s, need, new ArrayList<>());
                Seg sg = new Seg(); sg.src = s; sg.in = w[0]; sg.out = w[0] + need; focus(s, sg); out.add(sg);
            }
        }
        // hedef süreyi aşarsa en düşük puanlı parçaları at
        double total = 0; for (Seg sg : out) total += sg.out - sg.in;
        if (total > target * 1.05 && out.size() > 1) {
            for (Seg sg : out) {
                double sc = 0; int c = 0;
                for (Sample x : sg.src.s) if (x.t >= sg.in && x.t <= sg.out) { sc += x.score; c++; }
                sg.score = c > 0 ? sc / c : 0.3;
            }
            List<Seg> byScore = new ArrayList<>(out);
            Collections.sort(byScore, (a, b) -> Double.compare(a.score, b.score));
            for (Seg sg : byScore) {
                if (total <= target) break;
                out.remove(sg); total -= sg.out - sg.in;
            }
        }
        return out;
    }

    /** Müzikte, hedef süre boyunca enerjisi en yüksek olan ölçü başı (4 vuruşta bir) */
    static double bestMusicStart(Decoder dec, String uri, double[] beats, double target, double musicDur) throws Exception {
        File m = dec.decode(uri, null);
        float[] db = Analysis.rmsDb(m, 0.5);
        double best = -1e9, bs = 0;
        for (int i = 0; i < beats.length; i += 4) {
            double st = beats[i];
            if (st + target > musicDur) break;
            int a = (int) (st / 0.5), b = Math.min(db.length, (int) ((st + target) / 0.5));
            if (b <= a) continue;
            double s = 0; for (int k = a; k < b; k++) s += Math.pow(10, db[k] / 10);
            s = 10 * Math.log10(s / (b - a) + 1e-12);
            // başlangıçta enerji yükseliyorsa (drop/nakarat girişi) bonus
            int pa = Math.max(0, a - 4);
            double before = 0; for (int k = pa; k < a; k++) before += db[k]; before = a > pa ? before / (a - pa) : db[a];
            double rise = Math.max(0, Math.min(6, db[a] - before));
            double v = s + 0.5 * rise - (st < 1 ? 0.5 : 0);
            if (v > best) { best = v; bs = st; }
        }
        return bs;
    }

    static String fmt(double v) { return String.format(Locale.US, "%.2f", v); }
}
