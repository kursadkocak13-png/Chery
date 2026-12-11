package com.kocak.edits;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.HandlerThread;

import androidx.media3.common.C;
import androidx.media3.common.Effect;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.audio.AudioProcessor;
import androidx.media3.common.audio.BaseAudioProcessor;
import androidx.media3.common.audio.ChannelMixingAudioProcessor;
import androidx.media3.common.audio.ChannelMixingMatrix;
import androidx.media3.common.audio.SpeedProvider;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.CanvasOverlay;
import androidx.media3.effect.GaussianBlur;
import androidx.media3.effect.MatrixTransformation;
import androidx.media3.effect.OverlayEffect;
import androidx.media3.effect.Presentation;
import androidx.media3.effect.ScaleAndRotateTransformation;
import androidx.media3.effect.SingleColorLut;
import androidx.media3.effect.TextureOverlay;
import androidx.media3.transformer.Composition;
import androidx.media3.transformer.DefaultEncoderFactory;
import androidx.media3.transformer.EditedMediaItem;
import androidx.media3.transformer.EditedMediaItemSequence;
import androidx.media3.transformer.Effects;
import androidx.media3.transformer.ExportException;
import androidx.media3.transformer.ExportResult;
import androidx.media3.transformer.ProgressHolder;
import androidx.media3.transformer.Transformer;
import androidx.media3.transformer.VideoEncoderSettings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Zaman çizelgesini (JSON) Media3 Transformer ile MP4'e dönüştürür.
 * Klip başına: kırpma, hız, döndürme/çevirme, yakınlaştırma, renk (LUT), bulanıklık, ses seviyesi.
 * Bütün çıktıya: yazılar, geçişler, vinyet, film greni, sinema bantları, ritim efektleri, Ken Burns.
 * Müzik ve dış ses önceden tek bir "fon" WAV'a karıştırılır (tam süre, giriş/çıkış yumuşatmalı).
 */
@UnstableApi
public final class VideoExport {
    public interface Progress { boolean update(double f); }

    /** Fon sesini hazırlayan yardımcı (MainActivity: uri → ham dosya) */
    public interface Decoder { File decode(String uri, Progress p) throws Exception; }

    // ------------------------------------------------------------------ zaman çizelgesi
    public static final class Clip {
        public String uri, type;
        public double in, out, speed = 1, vol = 1, dur, zoom = 1, trDur = 0.5, blur;
        public double focusX, focusY, srcW, srcH; // kadraj odağı (−1..1) ve kaynak görüntü boyutu
        public int rot;
        public boolean flip, mute;
        public String kb = "none", tr = "none";
        public Looks.Params look;
        public double vig, grain;
        public double start, length; // çıktı zaman çizelgesinde
    }

    public static final class Timeline {
        public final List<Clip> clips = new ArrayList<>();
        public JSONArray texts = new JSONArray(), fx = new JSONArray();
        public JSONObject music, voice;
        public int w = 1080, h = 1920, fps = 30;
        public boolean fill = true, letterbox, hevc;
        public double fadeIn, fadeOut, total;
        public int bitrate;
    }

    public static Timeline parse(JSONObject o) {
        Timeline t = new Timeline();
        String aspect = o.optString("aspect", "9:16");
        int res = o.optInt("res", 1080);
        double ar;
        switch (aspect) {
            case "16:9": ar = 16 / 9.0; break;
            case "1:1": ar = 1; break;
            case "4:5": ar = 4 / 5.0; break;
            case "21:9": ar = 2.35; break;
            default: ar = 9 / 16.0;
        }
        if (aspect.equals("orig") && o.has("srcW")) ar = o.optDouble("srcW") / o.optDouble("srcH", 1);
        if (ar >= 1) { t.h = res; t.w = even(res * ar); } else { t.w = res; t.h = even(res / ar); }
        t.fps = o.optInt("fps", 30);
        t.fill = !"fit".equals(o.optString("fit", "fill"));
        t.letterbox = o.optBoolean("letterbox", false);
        t.hevc = o.optBoolean("hevc", false);
        t.fadeIn = o.optDouble("fadeIn", 0);
        t.fadeOut = o.optDouble("fadeOut", 0);
        t.texts = o.optJSONArray("texts") != null ? o.optJSONArray("texts") : new JSONArray();
        t.fx = o.optJSONArray("fx") != null ? o.optJSONArray("fx") : new JSONArray();
        t.music = o.optJSONObject("music");
        t.voice = o.optJSONObject("voice");
        long px = (long) t.w * t.h;
        int base = px >= 3840L * 2160 ? 45_000_000 : px >= 2560L * 1440 ? 24_000_000 : px >= 1920L * 1080 ? 16_000_000 : 8_000_000;
        t.bitrate = (int) (base * (t.fps > 30 ? 1.5 : 1) * o.optDouble("quality", 1));
        JSONArray cs = o.optJSONArray("clips");
        double pos = 0;
        for (int i = 0; cs != null && i < cs.length(); i++) {
            JSONObject c = cs.optJSONObject(i);
            Clip k = new Clip();
            k.uri = c.optString("uri");
            k.type = c.optString("type", "video");
            k.in = c.optDouble("in", 0);
            k.out = c.optDouble("out", k.in + c.optDouble("dur", 3));
            k.dur = c.optDouble("dur", 3);
            k.speed = Math.max(0.1, Math.min(8, c.optDouble("speed", 1)));
            k.vol = c.optDouble("vol", 1);
            k.mute = c.optBoolean("mute", false);
            k.rot = c.optInt("rot", 0);
            k.flip = c.optBoolean("flip", false);
            k.zoom = c.optDouble("zoom", 1);
            k.focusX = c.optDouble("focusX", 0);
            k.focusY = c.optDouble("focusY", 0);
            k.srcW = c.optDouble("srcW", 0);
            k.srcH = c.optDouble("srcH", 0);
            k.kb = c.optString("kb", "none");
            k.tr = c.optString("tr", "none");
            k.trDur = c.optDouble("trDur", 0.5);
            JSONObject lk = c.optJSONObject("look");
            k.look = Looks.Params.of(lk);
            k.vig = lk == null ? 0 : lk.optDouble("vig", 0);
            k.grain = lk == null ? 0 : lk.optDouble("grain", 0);
            k.blur = lk == null ? 0 : lk.optDouble("blur", 0);
            k.length = "image".equals(k.type) ? k.dur : Math.max(0.05, (k.out - k.in) / k.speed);
            k.start = pos;
            pos += k.length;
            t.clips.add(k);
        }
        t.total = pos;
        return t;
    }

    static int even(double v) { int x = (int) Math.round(v); return x + (x & 1); }

    // ------------------------------------------------------------------ dışa aktar
    public static void export(Context ctx, JSONObject json, File out, File tmpDir, Decoder dec, Progress progress) throws Exception {
        Timeline t = parse(json);
        if (t.clips.isEmpty()) throw new IOException("Zaman çizelgesi boş");

        // 1) fon sesi (müzik + dış ses) tam süreye göre hazırlanır
        File bed = null;
        if (t.music != null || t.voice != null) {
            bed = new File(tmpDir, "fon.wav");
            buildBed(t, bed, tmpDir, dec, f -> progress.update(f * 0.08));
        }

        // 2) ana dizi
        List<EditedMediaItem> items = new ArrayList<>();
        for (Clip c : t.clips) items.add(item(c, t));
        EditedMediaItemSequence main = new EditedMediaItemSequence.Builder(items)
                .experimentalSetForceAudioTrack(true).build();
        List<EditedMediaItemSequence> seqs = new ArrayList<>();
        seqs.add(main);
        if (bed != null) {
            EditedMediaItem b = new EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(bed))).setRemoveVideo(true).build();
            seqs.add(new EditedMediaItemSequence.Builder(b).build());
        }

        // 3) bütün çıktıya uygulanan efektler (çıktı zamanıyla çalışır)
        List<Effect> comp = new ArrayList<>();
        comp.add(new Motion(t));
        List<TextureOverlay> ov = new ArrayList<>();
        ov.add(new Overlay(t));
        comp.add(new OverlayEffect(ov));
        List<AudioProcessor> compAudio = new ArrayList<>();
        if (t.fadeIn > 0 || t.fadeOut > 0) compAudio.add(new FadeProcessor(t.fadeIn, t.fadeOut, t.total));

        Composition composition = new Composition.Builder(seqs)
                .setEffects(new Effects(compAudio, comp))
                .build();

        // 4) Transformer kendi Looper'ında çalışır
        HandlerThread ht = new HandlerThread("disa-aktar");
        ht.start();
        Handler h = new Handler(ht.getLooper());
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<Exception> err = new AtomicReference<>();
        AtomicReference<Transformer> tr = new AtomicReference<>();
        h.post(() -> {
            try {
                VideoEncoderSettings vs = new VideoEncoderSettings.Builder().setBitrate(t.bitrate).build();
                DefaultEncoderFactory ef = new DefaultEncoderFactory.Builder(ctx)
                        .setRequestedVideoEncoderSettings(vs).setEnableFallback(true).build();
                Transformer x = new Transformer.Builder(ctx)
                        .setVideoMimeType(t.hevc ? MimeTypes.VIDEO_H265 : MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .setEncoderFactory(ef)
                        .addListener(new Transformer.Listener() {
                            @Override public void onCompleted(Composition c, ExportResult r) { done.countDown(); }
                            @Override public void onError(Composition c, ExportResult r, ExportException e) { err.set(e); done.countDown(); }
                        })
                        .build();
                tr.set(x);
                x.start(composition, out.getAbsolutePath());
            } catch (Exception e) {
                err.set(e);
                done.countDown();
            }
        });
        ProgressHolder ph = new ProgressHolder();
        final double base = bed != null ? 0.08 : 0;
        try {
            while (!done.await(400, java.util.concurrent.TimeUnit.MILLISECONDS)) {
                CountDownLatch q = new CountDownLatch(1);
                final int[] pct = {-1};
                h.post(() -> {
                    Transformer x = tr.get();
                    if (x != null && x.getProgress(ph) == Transformer.PROGRESS_STATE_AVAILABLE) pct[0] = ph.progress;
                    q.countDown();
                });
                q.await(1, java.util.concurrent.TimeUnit.SECONDS);
                double f = pct[0] < 0 ? base : base + (1 - base) * pct[0] / 100.0;
                if (!progress.update(Math.min(0.99, f))) {
                    h.post(() -> { Transformer x = tr.get(); if (x != null) x.cancel(); });
                    throw new IOException("İptal edildi");
                }
            }
        } finally {
            ht.quitSafely();
            if (bed != null) bed.delete();
        }
        if (err.get() != null) {
            Exception e = err.get();
            String m = e.getMessage();
            if (e instanceof ExportException) m = ((ExportException) e).getErrorCodeName() + ": " + m;
            throw new IOException("Dışa aktarma hatası: " + m, e);
        }
    }

    static EditedMediaItem item(Clip c, Timeline t) {
        MediaItem.Builder mb = new MediaItem.Builder().setUri(Uri.parse(c.uri));
        boolean image = "image".equals(c.type);
        if (image) mb.setImageDurationMs(Math.round(c.dur * 1000));
        else mb.setClippingConfiguration(new MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(Math.round(c.in * 1000)).setEndPositionMs(Math.round(c.out * 1000)).build());
        List<Effect> v = new ArrayList<>();
        List<AudioProcessor> a = new ArrayList<>();
        if (!image && Math.abs(c.speed - 1) > 1e-3) {
            final float sp = (float) c.speed;
            android.util.Pair<AudioProcessor, Effect> p = Effects.createExperimentalSpeedChangingEffect(new SpeedProvider() {
                @Override public float getSpeed(long timeUs) { return sp; }
                @Override public long getNextSpeedChangeTimeUs(long timeUs) { return C.TIME_UNSET; }
            });
            a.add(p.first);
            v.add(p.second);
        }
        if (c.rot != 0 || c.flip) {
            v.add(new ScaleAndRotateTransformation.Builder().setRotationDegrees(-c.rot).setScale(c.flip ? -1 : 1, 1).build());
        }
        // doldur modunda kadraj odağı: hedef en-boy oranında pencereyi odak noktasına göre kırp
        if (t.fill && c.srcW > 0 && c.srcH > 0 && (c.focusX != 0 || c.focusY != 0)) {
            double sw = c.srcW, sh = c.srcH;
            if (c.rot == 90 || c.rot == 270) { double x = sw; sw = sh; sh = x; }
            double srcAr = sw / sh, dstAr = t.w / (double) t.h;
            float cw = (float) (2 * Math.min(1, dstAr / srcAr)), ch = (float) (2 * Math.min(1, srcAr / dstAr));
            float fx = (float) Math.max(-1, Math.min(1, c.focusX)), fy = (float) Math.max(-1, Math.min(1, c.focusY));
            float left = -1 + (2 - cw) * (fx + 1) / 2, top = 1 - (2 - ch) * (fy + 1) / 2;
            if (cw < 1.999f || ch < 1.999f) v.add(new androidx.media3.effect.Crop(left, left + cw, top - ch, top));
        }
        v.add(Presentation.createForWidthAndHeight(t.w, t.h, t.fill ? Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP : Presentation.LAYOUT_SCALE_TO_FIT));
        if (c.zoom > 1.001) {
            final float z = (float) Math.min(4, c.zoom);
            v.add((MatrixTransformation) us -> { Matrix m = new Matrix(); m.postScale(z, z); return m; });
        }
        if (!c.look.identity()) v.add(SingleColorLut.createFromCube(Looks.cube(c.look)));
        if (c.blur > 0.01) v.add(new GaussianBlur((float) (c.blur * 12)));
        // ses seviyesi (mono/stereo girişler için)
        float g = c.mute ? 0f : (float) c.vol;
        if (Math.abs(g - 1) > 1e-3) {
            ChannelMixingAudioProcessor mix = new ChannelMixingAudioProcessor();
            mix.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(1, 2).scaleBy(g));
            mix.putChannelMixingMatrix(ChannelMixingMatrix.createForConstantGain(2, 2).scaleBy(g));
            a.add(mix);
        }
        EditedMediaItem.Builder eb = new EditedMediaItem.Builder(mb.build()).setEffects(new Effects(a, v));
        if (image) eb.setFrameRate(t.fps).setDurationUs(Math.round(c.dur * 1_000_000));
        return eb.build();
    }

    // ------------------------------------------------------------------ fon sesi
    static void buildBed(Timeline t, File wav, File tmp, Decoder dec, Progress p) throws Exception {
        long n = Math.round(t.total * Raw.SR);
        File m = t.music != null ? dec.decode(t.music.getString("uri"), f -> p.update(f * 0.5)) : null;
        File v = t.voice != null ? dec.decode(t.voice.getString("uri"), f -> p.update(0.5 + f * 0.3)) : null;
        Raw.Reader mr = m != null ? new Raw.Reader(m) : null, vr = v != null ? new Raw.Reader(v) : null;
        try (Wav.Writer w = new Wav.Writer(wav, Raw.SR, 2, 16)) {
            long mf = mr != null ? mr.frames : 0;
            float mvol = t.music != null ? (float) t.music.optDouble("vol", 0.8) : 0;
            double fi = t.music != null ? t.music.optDouble("fadeIn", 0.5) : 0, fo = t.music != null ? t.music.optDouble("fadeOut", 2.0) : 0;
            boolean loop = t.music == null || t.music.optBoolean("loop", true);
            double duck = t.music != null ? t.music.optDouble("duck", 0) : 0;
            float dg = (float) Math.pow(10, -duck / 20);
            if (mr != null) mr.seek(Math.min(Math.round(t.music.optDouble("start", 0) * Raw.SR), Math.max(0, mf - 1)));
            long vat = t.voice != null ? Math.round(t.voice.optDouble("at", 0) * Raw.SR) : 0;
            float vvol = t.voice != null ? (float) t.voice.optDouble("vol", 1) : 0;
            float[] l = new float[Raw.BLOCK], r = new float[Raw.BLOCK], tl = new float[Raw.BLOCK], tr = new float[Raw.BLOCK];
            int ramp = (int) (0.25 * Raw.SR);
            for (long pos = 0; pos < n; ) {
                int k = (int) Math.min(Raw.BLOCK, n - pos);
                java.util.Arrays.fill(l, 0); java.util.Arrays.fill(r, 0);
                if (mr != null && mf > 0) {
                    int got = 0;
                    while (got < k) {
                        int q = mr.read(tl, tr, got, k - got);
                        if (q <= 0) { if (!loop) break; mr.seek(0); continue; }
                        got += q;
                    }
                    for (int i = 0; i < got; i++) {
                        double ts = (pos + i) / (double) Raw.SR;
                        double g = mvol;
                        if (fi > 0 && ts < fi) g *= ts / fi;
                        if (fo > 0 && ts > t.total - fo) g *= Math.max(0, (t.total - ts) / fo);
                        if (duck > 0) {
                            // klip sesi olan yerlerde müziği kıs (kenarlarda 250 ms geçiş)
                            for (Clip c : t.clips) {
                                if (c.mute || c.vol < 0.05 || "image".equals(c.type)) continue;
                                long a = (long) (c.start * Raw.SR), b = (long) ((c.start + c.length) * Raw.SR), x = pos + i;
                                if (x < a || x >= b) continue;
                                float wv = 1;
                                if (x - a < ramp) wv = (x - a) / (float) ramp; else if (b - x < ramp) wv = (b - x) / (float) ramp;
                                g *= 1 - (1 - dg) * wv;
                                break;
                            }
                        }
                        l[i] += (float) (tl[i] * g); r[i] += (float) (tr[i] * g);
                    }
                }
                if (vr != null && pos + k > vat) {
                    int off = (int) Math.max(0, vat - pos);
                    if (pos >= vat) vr.seek(pos - vat); else vr.seek(0);
                    int q = vr.read(tl, tr, 0, k - off);
                    for (int i = 0; i < q; i++) { l[off + i] += tl[i] * vvol; r[off + i] += tr[i] * vvol; }
                }
                w.write(l, r, k);
                pos += k;
                if (n > 0) p.update(0.8 + 0.2 * pos / (double) n);
            }
        } finally {
            if (mr != null) mr.close();
            if (vr != null) vr.close();
        }
    }

    // ------------------------------------------------------------------ çıktı zamanıyla çalışan efektler
    static Clip clipAt(Timeline t, double ts) {
        for (Clip c : t.clips) if (ts < c.start + c.length) return c;
        return t.clips.get(t.clips.size() - 1);
    }

    /** Ken Burns, yakınlaşan geçiş, ritim zıplaması ve sarsıntı */
    static final class Motion implements MatrixTransformation {
        final Timeline t;
        final double[] beatT; final String[] beatType;
        Motion(Timeline t) {
            this.t = t;
            beatT = new double[t.fx.length()]; beatType = new String[t.fx.length()];
            for (int i = 0; i < beatT.length; i++) { JSONObject o = t.fx.optJSONObject(i); beatT[i] = o.optDouble("t"); beatType[i] = o.optString("type"); }
        }

        @Override
        public Matrix getMatrix(long us) {
            double ts = us / 1e6;
            Clip c = clipAt(t, ts);
            double local = ts - c.start, u = Math.max(0, Math.min(1, local / Math.max(0.01, c.length)));
            double s = 1, tx = 0, ty = 0;
            switch (c.kb) {
                case "in": s *= 1 + 0.12 * ease(u); break;
                case "out": s *= 1.12 - 0.12 * ease(u); break;
                case "left": s *= 1.1; tx += 0.09 * (1 - 2 * u); break;
                case "right": s *= 1.1; tx -= 0.09 * (1 - 2 * u); break;
                default: break;
            }
            if ("zoom".equals(c.tr) && local < c.trDur) s *= 1 + 0.35 * Math.pow(1 - local / c.trDur, 2);
            if ("spin".equals(c.tr) && local < c.trDur) s *= 1 + 0.2 * Math.pow(1 - local / c.trDur, 2);
            float rot = 0;
            if ("spin".equals(c.tr) && local < c.trDur) rot = (float) (-25 * Math.pow(1 - local / c.trDur, 3));
            for (int i = 0; i < beatT.length; i++) {
                double d = ts - beatT[i];
                if (d < 0 || d > 0.35) continue;
                if ("zoom".equals(beatType[i])) s *= 1 + 0.07 * Math.exp(-d * 14);
                else if ("shake".equals(beatType[i])) {
                    double a = 0.025 * Math.exp(-d * 10);
                    tx += a * Math.sin(d * 90); ty += a * Math.cos(d * 70);
                    s *= 1.05;
                }
            }
            Matrix m = new Matrix();
            if (rot != 0) m.postRotate(rot);
            m.postScale((float) s, (float) s);
            m.postTranslate((float) tx, (float) ty);
            return m;
        }

        static double ease(double u) { return 0.5 - 0.5 * Math.cos(Math.PI * u); }
    }

    /** Yazılar, geçiş kararmaları/flaşlar, vinyet, gren, sinema bantları */
    static final class Overlay extends CanvasOverlay {
        final Timeline t;
        final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        final Bitmap[] grain = new Bitmap[4];
        final Random rnd = new Random(7);
        int w, h;
        final List<JSONObject> texts = new ArrayList<>();

        Overlay(Timeline t) {
            super(true);
            this.t = t;
            for (int i = 0; i < t.texts.length(); i++) texts.add(t.texts.optJSONObject(i));
            for (int g = 0; g < grain.length; g++) {
                Bitmap b = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888);
                int[] px = new int[192 * 192];
                for (int i = 0; i < px.length; i++) {
                    int v = (int) Math.max(0, Math.min(255, 128 + rnd.nextGaussian() * 60));
                    px[i] = Color.argb(255, v, v, v);
                }
                b.setPixels(px, 0, 192, 0, 0, 192, 192);
                grain[g] = b;
            }
        }

        @Override
        public void configure(androidx.media3.common.util.Size videoSize) {
            super.configure(videoSize);
            w = videoSize.getWidth(); h = videoSize.getHeight();
        }

        @Override
        public synchronized void onDraw(Canvas cv, long us) {
            cv.drawColor(Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR);
            if (w == 0) { w = cv.getWidth(); h = cv.getHeight(); }
            double ts = us / 1e6;
            Clip c = clipAt(t, ts);
            double local = ts - c.start;

            // vinyet
            if (c.vig > 0.01) {
                float r = (float) Math.hypot(w, h) * 0.62f;
                fill.setShader(new RadialGradient(w / 2f, h / 2f, r,
                        new int[]{0x00000000, 0x00000000, Color.argb((int) (230 * Math.min(1, c.vig)), 0, 0, 0)},
                        new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
                cv.drawRect(0, 0, w, h, fill);
                fill.setShader(null);
            }
            // gren (her karede farklı desen/konum)
            if (c.grain > 0.01) {
                Bitmap g = grain[rnd.nextInt(grain.length)];
                BitmapShader sh = new BitmapShader(g, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
                Matrix m = new Matrix();
                float sc = Math.max(1f, h / 900f);
                m.setScale(sc, sc);
                m.postTranslate(rnd.nextInt(192), rnd.nextInt(192));
                sh.setLocalMatrix(m);
                fill.setShader(sh);
                fill.setAlpha((int) (70 * Math.min(1, c.grain)));
                fill.setXfermode(new android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.OVERLAY));
                cv.drawRect(0, 0, w, h, fill);
                fill.setXfermode(null);
                fill.setShader(null);
                fill.setAlpha(255);
            }
            // sinema bantları
            if (t.letterbox) {
                float bar = Math.max(0, (h - w / 2.35f) / 2f);
                if (w < h) bar = h * 0.1f;
                fill.setColor(Color.BLACK);
                cv.drawRect(0, 0, w, bar, fill);
                cv.drawRect(0, h - bar, w, h, fill);
            }
            // yazılar
            for (JSONObject o : texts) drawText(cv, o, ts);

            // geçişler (klibin başında)
            int black = 0, white = 0;
            if ("fade".equals(c.tr) && local < c.trDur && c.start > 0) black = (int) (255 * Math.max(0, 1 - local / c.trDur));
            if ("flash".equals(c.tr) && local < c.trDur && c.start > 0) white = (int) (255 * Math.max(0, 1 - local / c.trDur));
            // bir sonraki klip kararmayla giriyorsa bu klibin sonu da kararır
            int idx = t.clips.indexOf(c);
            if (idx + 1 < t.clips.size()) {
                Clip nx = t.clips.get(idx + 1);
                double toEnd = c.start + c.length - ts;
                if ("fade".equals(nx.tr) && toEnd < nx.trDur) black = Math.max(black, (int) (255 * (1 - toEnd / nx.trDur)));
                if ("flash".equals(nx.tr) && toEnd < nx.trDur * 0.5) white = Math.max(white, (int) (255 * (1 - toEnd / (nx.trDur * 0.5))));
            }
            for (int i = 0; i < t.fx.length(); i++) {
                JSONObject f = t.fx.optJSONObject(i);
                if (!"flash".equals(f.optString("type"))) continue;
                double d = ts - f.optDouble("t");
                if (d >= 0 && d < 0.25) white = Math.max(white, (int) (170 * (1 - d / 0.25)));
            }
            if (t.fadeIn > 0 && ts < t.fadeIn) black = Math.max(black, (int) (255 * (1 - ts / t.fadeIn)));
            if (t.fadeOut > 0 && ts > t.total - t.fadeOut) black = Math.max(black, (int) (255 * Math.min(1, (ts - (t.total - t.fadeOut)) / t.fadeOut)));
            if (white > 0) { fill.setColor(Color.argb(Math.min(255, white), 255, 255, 255)); cv.drawRect(0, 0, w, h, fill); }
            if (black > 0) { fill.setColor(Color.argb(Math.min(255, black), 0, 0, 0)); cv.drawRect(0, 0, w, h, fill); }
        }

        Typeface font(String f) {
            switch (f) {
                case "serif": return Typeface.create(Typeface.SERIF, Typeface.BOLD);
                case "mono": return Typeface.create(Typeface.MONOSPACE, Typeface.BOLD);
                case "hand": return Typeface.create("casual", Typeface.BOLD);
                case "condensed": return Typeface.create("sans-serif-condensed", Typeface.BOLD);
                case "light": return Typeface.create("sans-serif-light", Typeface.NORMAL);
                case "script": return Typeface.create("cursive", Typeface.NORMAL);
                default: return Typeface.create("sans-serif-black", Typeface.NORMAL);
            }
        }

        void drawText(Canvas cv, JSONObject o, double ts) {
            double st = o.optDouble("start", 0), en = o.optDouble("end", st + 3);
            if (ts < st || ts > en) return;
            String text = o.optString("t", "");
            if (text.isEmpty()) return;
            double local = ts - st, left = en - ts;
            String anim = o.optString("anim", "fade");
            float size = (float) (o.optDouble("size", 0.06) * h);
            float alpha = 1, scale = 1, dy = 0;
            int chars = Integer.MAX_VALUE;
            double ai = 0.35;
            switch (anim) {
                case "fade": alpha = (float) Math.min(1, Math.min(local / ai, left / ai)); break;
                case "pop": {
                    double u = Math.min(1, local / 0.4);
                    scale = (float) (u < 1 ? 0.5 + 0.6 * Math.sin(u * Math.PI * 0.75) / Math.sin(Math.PI * 0.75) * (1 - 0.15 * u) : 1);
                    if (u >= 1) scale = 1;
                    alpha = (float) Math.min(1, Math.min(local / 0.15, left / 0.2));
                    break;
                }
                case "slide": {
                    double u = Math.min(1, local / 0.45);
                    dy = (float) ((1 - (1 - Math.pow(1 - u, 3))) * size * 1.2);
                    alpha = (float) Math.min(1, Math.min(local / 0.3, left / 0.3));
                    break;
                }
                case "type": chars = (int) (local * o.optDouble("cps", 18)); alpha = (float) Math.min(1, left / 0.3); break;
                default: break;
            }
            if (alpha <= 0) return;
            if (chars < text.length()) text = text.substring(0, Math.max(0, chars));
            p.setTypeface(font(o.optString("font", "bold")));
            p.setTextSize(size);
            String align = o.optString("align", "center");
            String[] lines = text.split("\n", -1);
            Paint.FontMetrics fm = p.getFontMetrics();
            float lh = (fm.descent - fm.ascent) * 1.05f;
            float maxW = 0;
            for (String l : lines) maxW = Math.max(maxW, p.measureText(l));
            float cx = (float) (o.optDouble("x", 0.5) * w), cy = (float) (o.optDouble("y", 0.8) * h) + dy;
            float bh = lh * lines.length;
            cv.save();
            cv.scale(scale, scale, cx, cy);
            int bgCol = parseColor(o.optString("bgColor", "#B3000000"));
            String bg = o.optString("bg", "none");
            float pad = size * 0.35f;
            float x0 = align.equals("left") ? cx - maxW / 2 : align.equals("right") ? cx + maxW / 2 : cx;
            if (!bg.equals("none")) {
                fill.setColor(bgCol);
                fill.setAlpha((int) (Color.alpha(bgCol) * alpha));
                RectF rr = new RectF(cx - maxW / 2 - pad, cy - bh / 2 - pad * 0.6f, cx + maxW / 2 + pad, cy + bh / 2 + pad * 0.6f);
                float rad = bg.equals("pill") ? rr.height() / 2 : size * 0.22f;
                cv.drawRoundRect(rr, rad, rad, fill);
            }
            int col = parseColor(o.optString("color", "#FFFFFF"));
            boolean grad = o.optBoolean("grad", false);
            float y = cy - bh / 2 - fm.ascent + (lh - (fm.descent - fm.ascent)) / 2;
            for (String l : lines) {
                float lw = p.measureText(l);
                float x = align.equals("left") ? x0 - maxW / 2 + 0 : align.equals("right") ? x0 + maxW / 2 - lw : cx - lw / 2;
                if (align.equals("left")) x = cx - maxW / 2;
                if (o.optBoolean("shadow", true)) {
                    p.setShadowLayer(size * 0.12f, 0, size * 0.05f, Color.argb((int) (170 * alpha), 0, 0, 0));
                } else p.clearShadowLayer();
                if (o.optDouble("stroke", 0) > 0) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeJoin(Paint.Join.ROUND);
                    p.setStrokeWidth((float) (size * 0.14 * o.optDouble("stroke", 1)));
                    int sc = parseColor(o.optString("strokeColor", "#000000"));
                    p.setColor(sc);
                    p.setAlpha((int) (255 * alpha));
                    cv.drawText(l, x, y, p);
                    p.clearShadowLayer();
                    p.setStyle(Paint.Style.FILL);
                }
                if (grad) p.setShader(new LinearGradient(x, y + fm.ascent, x, y + fm.descent, col, parseColor(o.optString("color2", "#FFD54A")), Shader.TileMode.CLAMP));
                p.setColor(col);
                p.setAlpha((int) (255 * alpha));
                cv.drawText(l, x, y, p);
                p.setShader(null);
                y += lh;
            }
            cv.restore();
        }

        static int parseColor(String s) {
            try {
                if (s.startsWith("#") && s.length() == 9) {
                    // CSS biçimi #RRGGBBAA → Android #AARRGGBB
                    long v = Long.parseLong(s.substring(1), 16);
                    int rgb = (int) (v >> 8), a = (int) (v & 0xFF);
                    return (a << 24) | (rgb & 0xFFFFFF);
                }
                return Color.parseColor(s);
            } catch (Exception e) { return Color.WHITE; }
        }
    }

    /** Bütün sesin girişte/çıkışta yumuşakça açılıp kapanması */
    static final class FadeProcessor extends BaseAudioProcessor {
        final double fi, fo, total;
        long frames;

        FadeProcessor(double fi, double fo, double total) { this.fi = fi; this.fo = fo; this.total = total; }

        @Override
        protected AudioFormat onConfigure(AudioFormat in) throws UnhandledAudioFormatException {
            if (in.encoding != C.ENCODING_PCM_16BIT && in.encoding != C.ENCODING_PCM_FLOAT) throw new UnhandledAudioFormatException(in);
            return in;
        }

        @Override
        public void queueInput(ByteBuffer in) {
            int rem = in.remaining();
            ByteBuffer out = replaceOutputBuffer(rem);
            in.order(ByteOrder.nativeOrder());
            boolean flt = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT;
            int ch = inputAudioFormat.channelCount, sr = inputAudioFormat.sampleRate;
            int bps = flt ? 4 : 2;
            int n = rem / (bps * ch);
            for (int i = 0; i < n; i++) {
                double ts = (frames + i) / (double) sr;
                double g = 1;
                if (fi > 0 && ts < fi) g = ts / fi;
                if (fo > 0 && ts > total - fo) g = Math.min(g, Math.max(0, (total - ts) / fo));
                for (int c = 0; c < ch; c++) {
                    if (flt) out.putFloat((float) (in.getFloat() * g));
                    else out.putShort((short) Math.round(in.getShort() * g));
                }
            }
            frames += n;
            out.flip();
        }

        @Override protected void onFlush() { /* zaman sayacı sürer: yalnızca dışa aktarmada kullanılır */ }

        @Override protected void onReset() { frames = 0; }
    }
}
