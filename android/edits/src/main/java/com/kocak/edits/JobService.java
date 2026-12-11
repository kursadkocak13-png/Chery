package com.kocak.edits;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.IBinder;
import android.os.PowerManager;
import android.provider.MediaStore;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Uzun işler (yapay zekâ ayırma, efekt, dışa aktarma, Auto Cut, kayıt) ön plan hizmetinde çalışır:
 * ekran kapansa ya da uygulamadan çıkılsa da devam eder.
 */
public class JobService extends Service {
    static final String CH = "isler";
    static final int NOTIF = 7;

    public interface Events { void emit(String event, String json); }

    public static volatile Events events;
    static Workspace ws;
    static final ExecutorService exec = Executors.newSingleThreadExecutor(r -> new Thread(r, "isler"));
    static final AtomicInteger seq = new AtomicInteger(1);
    static final AtomicInteger pending = new AtomicInteger();
    static volatile Job current;
    static Recorder recorder;
    static volatile JSONObject recInfo;
    static JobService instance;

    static final class Job {
        final String id, type;
        final JSONObject args;
        volatile boolean cancel;
        volatile double progress;
        volatile String stage = "";
        long lastEmit;
        Job(String id, String type, JSONObject args) { this.id = id; this.type = type; this.args = args; }

        boolean update(double f, String st) {
            progress = f;
            if (st != null) stage = st;
            long now = System.currentTimeMillis();
            if (now - lastEmit > 250) {
                lastEmit = now;
                emitJob(this, "progress", null, null);
                if (instance != null) instance.notifyProgress(this);
            }
            return !cancel;
        }
    }

    static synchronized Workspace ws(Context c) {
        if (ws == null) ws = new Workspace(c);
        return ws;
    }

    static void emit(String ev, Object json) {
        Events e = events;
        if (e != null) e.emit(ev, json == null ? "null" : json instanceof String ? JSONObject.quote((String) json) : json.toString());
    }

    static void emitJob(Job j, String state, Object result, String error) {
        try {
            JSONObject o = new JSONObject().put("id", j.id).put("type", j.type).put("state", state)
                    .put("progress", j.progress).put("stage", j.stage);
            if (result != null) o.put("result", result);
            if (error != null) o.put("error", error);
            if (j.args != null && j.args.has("tag")) o.put("tag", j.args.opt("tag"));
            emit("job", o);
        } catch (Exception ignored) { }
    }

    /** İşi kuyruğa ekler, kimliğini döndürür */
    public static String submit(Context ctx, String type, JSONObject args) {
        Context app = ctx.getApplicationContext();
        ws(app);
        Job j = new Job("j" + seq.getAndIncrement(), type, args);
        pending.incrementAndGet();
        Intent i = new Intent(app, JobService.class).setAction("work");
        try { app.startForegroundService(i); } catch (Exception ignored) { }
        exec.execute(() -> {
            current = j;
            PowerManager pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            PowerManager.WakeLock wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kocakedits:is");
            wl.acquire(6 * 60 * 60 * 1000L);
            try {
                emitJob(j, "start", null, null);
                Object r = run(app, j);
                j.progress = 1;
                emitJob(j, "done", r, null);
            } catch (Throwable e) {
                String m = e.getMessage() == null ? e.toString() : e.getMessage();
                if (e instanceof OutOfMemoryError) m = "Bellek yetmedi. Daha kısa bir dosya deneyin.";
                emitJob(j, j.cancel ? "cancelled" : "error", null, m);
                android.util.Log.e("JobService", "iş hatası " + j.type, e);
            } finally {
                current = null;
                if (wl.isHeld()) wl.release();
                ws.cleanTmp();
                if (pending.decrementAndGet() == 0 && instance != null) instance.maybeStop();
            }
        });
        return j.id;
    }

    public static void cancel(String id) {
        Job j = current;
        if (j != null && (id == null || id.equals(j.id))) j.cancel = true;
    }

    // ------------------------------------------------------------------ işler
    static Object run(Context ctx, Job j) throws Exception {
        JSONObject a = j.args == null ? new JSONObject() : j.args;
        Workspace w = ws;
        switch (j.type) {
            case "load": { // dosyayı stüdyoya aç
                String uri = a.getString("uri");
                File raw = w.decoded(uri, f -> j.update(f * 0.9, "Ses çözülüyor…"));
                File st = w.newStateFile();
                copy(raw, st);
                w.push(st, "Açıldı", a.optString("name", "Kayıt"));
                return w.info();
            }
            case "op": {
                File cur = w.current();
                if (cur == null) throw new IOException("Önce bir ses dosyası açın");
                File dst = w.newStateFile();
                JSONObject op = a.getJSONObject("op");
                j.stage = a.optString("label", op.optString("op"));
                Studio.apply(op, cur, dst, a.optLong("selA", -1), a.optLong("selB", -1), w.tmp,
                        loader(w), f -> j.update(f, null));
                w.push(dst, a.optString("label", op.optString("op")), null);
                return w.info();
            }
            case "separate": return separate(ctx, j, a);
            case "stemsMix": {
                JSONObject si = w.stemsInfo();
                JSONArray names = a.getJSONArray("names");
                JSONArray gains = a.getJSONArray("gains");
                File[] fs = new File[names.length()];
                float[] gs = new float[names.length()];
                for (int i = 0; i < fs.length; i++) { fs[i] = new File(w.stems, names.getString(i) + ".raw"); gs[i] = (float) gains.getDouble(i); }
                File dst = w.newStateFile();
                Studio.mix(fs, gs, dst, true, f -> j.update(f, "Kanallar karıştırılıyor…"));
                w.push(dst, "Kanal karışımı", si.optString("name", "Karışım") + " (karışım)");
                return w.info();
            }
            case "stemOpen": {
                String n = a.getString("name");
                File src = new File(w.stems, n + ".raw");
                File dst = w.newStateFile();
                copy(src, dst);
                w.push(dst, "Kanal açıldı", w.stemsInfo().optString("name", "") + " - " + a.optString("label", n));
                return w.info();
            }
            case "analyze": {
                File cur = w.current();
                if (cur == null) throw new IOException("Önce bir ses dosyası açın");
                j.update(0.1, "Tempo (BPM) bulunuyor…");
                Analysis.Tempo t = Analysis.tempo(cur);
                j.update(0.6, "Ton (key) bulunuyor…");
                String[] k = Analysis.key(cur);
                j.update(0.85, "Ses yüksekliği ölçülüyor…");
                Dsp.Loudness ld = new Dsp.Loudness();
                try (Raw.Reader rd = new Raw.Reader(cur)) {
                    float[] l = new float[Raw.BLOCK], r = new float[Raw.BLOCK]; int n;
                    while ((n = rd.read(l, r, Raw.BLOCK)) > 0) ld.add(l, r, n);
                }
                return new JSONObject().put("bpm", t.bpm).put("key", k[0]).put("keyEn", k[1]).put("camelot", k[2])
                        .put("lufs", Math.round(ld.lufs() * 10) / 10.0).put("peak", Math.round(ld.peakDb() * 10) / 10.0)
                        .put("beats", new JSONArray(t.beats.length > 2000 ? java.util.Arrays.copyOf(t.beats, 2000) : t.beats));
            }
            case "beats": { // videodaki müziğin vuruşları (video zamanına çevrilmiş)
                File m = w.decoded(a.getString("uri"), f -> j.update(f * 0.5, "Müzik çözülüyor…"));
                j.update(0.55, "Vuruşlar bulunuyor…");
                Analysis.Tempo t = Analysis.tempo(m);
                double st = a.optDouble("start", 0), dur = a.optDouble("dur", 1e9);
                JSONArray b = new JSONArray();
                for (double x : t.beats) { double v = x - st; if (v >= 0 && v <= dur && b.length() < 4000) b.put(Math.round(v * 1000) / 1000.0); }
                return new JSONObject().put("bpm", t.bpm).put("beats", b);
            }
            case "exportAudio": return exportAudio(ctx, j, a);
            case "exportVideo": {
                File out = new File(w.tmp, "video_" + System.currentTimeMillis() + ".mp4");
                VideoExport.export(ctx, a.getJSONObject("timeline"), out, w.tmp,
                        (u, p) -> w.decoded(u, f -> p.update(f)),
                        f -> j.update(f, "Video oluşturuluyor…"));
                j.update(0.995, "Galeriye kaydediliyor…");
                Uri u = publish(ctx, out, a.optString("name", "Koçak Edits"), "video/mp4", Environment.DIRECTORY_MOVIES);
                out.delete();
                return new JSONObject().put("uri", u.toString());
            }
            case "autocut": {
                JSONObject tl = AutoCut.run(ctx, a, w.tmp, (u, p) -> w.decoded(u, p), (f, st) -> j.update(f, st));
                return tl;
            }
            case "recClean": { // kaydı temizleyip stüdyoya al
                File src = new File(a.getString("file"));
                File dst = w.newStateFile();
                if (a.optBoolean("clean", true)) {
                    Studio.apply(new JSONObject().put("op", "clean").put("strength", a.optDouble("strength", 0.55)),
                            src, dst, -1, -1, w.tmp, loader(w), f -> j.update(f, "Kayıt temizleniyor…"));
                } else copy(src, dst);
                w.push(dst, a.optBoolean("clean", true) ? "Temiz kayıt" : "Kayıt", a.optString("name", "Kayıt"));
                return w.info();
            }
            case "karaoke": { // altyapı + kayıt karışımı
                File voice = new File(a.getString("file"));
                File back = w.decoded(a.getString("backing"), f -> j.update(f * 0.4, "Altyapı çözülüyor…"));
                long skip = Math.max(0, Math.round(a.optDouble("latencyMs", 120) * 0.001 * Raw.SR));
                File v2 = new File(w.tmp, "vox.raw");
                // gecikme telafisi: kaydın başından kes
                try (Raw.Reader in = new Raw.Reader(voice); Raw.Writer o = new Raw.Writer(v2)) { Raw.copy(in, o, skip, in.frames); }
                File cleaned = new File(w.tmp, "voxc.raw");
                if (a.optBoolean("clean", true)) Studio.apply(new JSONObject().put("op", "voice").put("preset", "studyo"), v2, cleaned, -1, -1, w.tmp, null, f -> j.update(0.4 + f * 0.3, "Vokal işleniyor…"));
                else copy(v2, cleaned);
                File dst = w.newStateFile();
                Studio.mix(new File[]{back, cleaned}, new float[]{(float) a.optDouble("backVol", 0.8), (float) a.optDouble("voxVol", 1.0)}, dst, true, f -> j.update(0.7 + f * 0.3, "Karıştırılıyor…"));
                w.push(dst, "Karaoke karışımı", a.optString("name", "Cover"));
                return w.info();
            }
            default: throw new IOException("Bilinmeyen iş: " + j.type);
        }
    }

    static Object separate(Context ctx, Job j, JSONObject a) throws Exception {
        Workspace w = ws;
        File src;
        String name;
        if (a.has("uri")) {
            src = w.decoded(a.getString("uri"), f -> j.update(f * 0.05, "Ses çözülüyor…"));
            name = a.optString("name", "Şarkı");
        } else {
            src = w.current();
            name = w.name();
        }
        if (src == null) throw new IOException("Önce bir ses dosyası açın");
        File model = ensureModel(ctx, j);
        int threads = Math.max(2, Math.min(8, Runtime.getRuntime().availableProcessors()));
        // önceki kanalları temizle
        File[] old = w.stems.listFiles();
        if (old != null) for (File f : old) f.delete();
        String[] names = {"drums", "bass", "other", "vocals", "instrumental"};
        Raw.Writer[] ws5 = new Raw.Writer[5];
        long t0 = System.currentTimeMillis();
        j.update(0.06, "Yapay zekâ modeli yükleniyor…");
        try (Separator sep = new Separator(model.getAbsolutePath(), threads)) {
            for (int i = 0; i < 5; i++) ws5[i] = new Raw.Writer(new File(w.stems, names[i] + ".raw"));
            Separator.Sink[] sinks = new Separator.Sink[5];
            for (int i = 0; i < 5; i++) { final Raw.Writer x = ws5[i]; sinks[i] = x::write; }
            final long start = System.currentTimeMillis();
            sep.separate(src, Raw.frames(src), sinks, (float) a.optDouble("overlap", 0.25), (done, total) -> {
                double f = done / (double) total;
                String eta = "";
                if (done > 0) {
                    long el = System.currentTimeMillis() - start;
                    long rem = (long) (el / f * (1 - f) / 1000);
                    eta = " · kalan ~" + (rem >= 60 ? rem / 60 + " dk " : "") + rem % 60 + " sn";
                }
                return j.update(0.08 + 0.9 * f, "Yapay zekâ ayırıyor " + done + "/" + total + eta);
            });
        } finally {
            for (Raw.Writer x : ws5) if (x != null) x.close();
        }
        JSONObject info = new JSONObject().put("name", name).put("dur", Raw.seconds(src))
                .put("secs", (System.currentTimeMillis() - t0) / 1000.0).put("mode", a.optInt("mode", 2));
        w.setStemsInfo(info);
        return info;
    }

    /** Model APK içinden ilk kullanımda uygulama klasörüne çıkarılır */
    static File ensureModel(Context ctx, Job j) throws IOException {
        File f = new File(ctx.getFilesDir(), "model/htdemucs.onnx");
        if (f.exists() && f.length() == 174263526L) return f;
        f.getParentFile().mkdirs();
        File part = new File(f.getPath() + ".part");
        try (InputStream in = ctx.getAssets().open("model/htdemucs.onnx"); OutputStream out = new FileOutputStream(part)) {
            byte[] b = new byte[1 << 20];
            long done = 0; int n;
            while ((n = in.read(b)) > 0) {
                out.write(b, 0, n); done += n;
                j.update(0.06 * done / 174263526.0, "Yapay zekâ modeli hazırlanıyor (ilk kullanım)…");
            }
        }
        if (!part.renameTo(f)) throw new IOException("model kaydedilemedi");
        return f;
    }

    static Object exportAudio(Context ctx, Job j, JSONObject a) throws Exception {
        Workspace w = ws;
        String srcSpec = a.optString("src", "studio");
        File src = srcSpec.equals("studio") ? w.current() : new File(w.stems, srcSpec.replace("stem:", "") + ".raw");
        if (src == null || !src.exists()) throw new IOException("Dışa aktarılacak ses yok");
        String fmt = a.optString("format", "mp3_320");
        String name = a.optString("name", "Koçak Edits").replaceAll("[\\\\/:*?\"<>|]", "_");
        // isteğe bağlı tepe sınırlayıcı (kırpılmayı önler)
        File work = src;
        if (a.optBoolean("limiter", true)) {
            File lim = new File(w.tmp, "lim.raw");
            Dsp.Limiter l = new Dsp.Limiter(-0.3);
            try (Raw.Reader in = new Raw.Reader(src); Raw.Writer o = new Raw.Writer(lim)) {
                Studio.runFx(in, o, 0, in.frames, l, l.latency(), 0, f -> j.update(f * 0.2, "Seviye kontrol ediliyor…"));
            }
            work = lim;
        }
        File out;
        String mime, ext;
        if (fmt.startsWith("wav")) {
            int bits = fmt.equals("wav24") ? 24 : fmt.equals("wav32") ? 32 : 16;
            ext = "wav"; mime = "audio/wav";
            out = new File(w.tmp, "out.wav");
            try (Raw.Reader in = new Raw.Reader(work); Wav.Writer o = new Wav.Writer(out, Raw.SR, 2, bits)) {
                float[] l = new float[Raw.BLOCK], r = new float[Raw.BLOCK]; int n; long done = 0;
                while ((n = in.read(l, r, Raw.BLOCK)) > 0) { o.write(l, r, n); done += n; j.update(0.2 + 0.75 * done / (double) in.frames, "WAV yazılıyor…"); }
            }
        } else if (fmt.startsWith("mp3")) {
            int kbps = Integer.parseInt(fmt.substring(4));
            ext = "mp3"; mime = "audio/mpeg";
            out = new File(w.tmp, "out.mp3");
            try (Raw.Reader in = new Raw.Reader(work); Mp3 o = new Mp3(out, Raw.SR, 2, kbps)) {
                float[] l = new float[4608], r = new float[4608]; int n; long done = 0;
                while ((n = in.read(l, r, 4608)) > 0) {
                    o.write(l, r, n); done += n;
                    if (!j.update(0.2 + 0.75 * done / (double) in.frames, "MP3 kodlanıyor…")) throw new IOException("İptal edildi");
                }
            }
        } else {
            int kbps = fmt.contains("_") ? Integer.parseInt(fmt.substring(fmt.indexOf('_') + 1)) : 256;
            ext = "m4a"; mime = "audio/mp4";
            out = new File(w.tmp, "out.m4a");
            Codec.encodeAac(work, out, kbps, f -> j.update(0.2 + 0.75 * f, "AAC kodlanıyor…"));
        }
        Uri u = publish(ctx, out, name + "." + ext, mime, Environment.DIRECTORY_MUSIC);
        out.delete();
        return new JSONObject().put("uri", u.toString()).put("name", name + "." + ext);
    }

    /** Dosyayı galeriye / müzik klasörüne kaydeder (Koçak Edits klasörü) */
    static Uri publish(Context ctx, File f, String displayName, String mime, String dir) throws IOException {
        ContentValues v = new ContentValues();
        String dn = displayName.contains(".") ? displayName : displayName + (mime.equals("video/mp4") ? ".mp4" : "");
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, dn);
        v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        Uri coll;
        if (mime.startsWith("video")) coll = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
        else coll = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
        if (Build.VERSION.SDK_INT >= 29) {
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, dir + "/Koçak Edits");
            v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        }
        Uri u = ctx.getContentResolver().insert(coll, v);
        if (u == null) throw new IOException("Kaydedilecek yer bulunamadı");
        try (InputStream in = new FileInputStream(f); OutputStream out = ctx.getContentResolver().openOutputStream(u)) {
            if (out == null) throw new IOException("Yazılamadı");
            byte[] b = new byte[1 << 16]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
        }
        if (Build.VERSION.SDK_INT >= 29) {
            ContentValues d = new ContentValues();
            d.put(MediaStore.MediaColumns.IS_PENDING, 0);
            ctx.getContentResolver().update(u, d, null, null);
        }
        return u;
    }

    static void copy(File a, File b) throws IOException {
        try (InputStream in = new FileInputStream(a); OutputStream out = new FileOutputStream(b)) {
            byte[] buf = new byte[1 << 20]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
    }

    // ------------------------------------------------------------------ kayıt
    public static void recStart(Context ctx, JSONObject o) throws Exception {
        Context app = ctx.getApplicationContext();
        ws(app);
        if (recorder == null) recorder = new Recorder(app);
        File f = new File(ws.rec, "kayit_" + System.currentTimeMillis() + ".raw");
        Intent i = new Intent(app, JobService.class).setAction("rec");
        app.startForegroundService(i);
        recorder.start(f, o.optString("mode", "raw"), o.optBoolean("stereo", false), o.optBoolean("sysNs", false),
                o.optString("backing", ""), (float) o.optDouble("backingVol", 0.8),
                (pk, rms, s) -> {
                    try { emit("level", new JSONObject().put("peak", pk).put("rms", rms).put("sec", s)); } catch (Exception ignored) { }
                });
        recInfo = o.put("file", f.getAbsolutePath());
    }

    public static JSONObject recStop() {
        if (recorder == null || !Recorder.running) return null;
        File f = recorder.stop();
        if (instance != null) instance.maybeStop();
        try {
            return new JSONObject().put("file", f.getAbsolutePath()).put("dur", Raw.seconds(f))
                    .put("backing", recInfo != null ? recInfo.optString("backing", "") : "");
        } catch (Exception e) { return null; }
    }

    public static void recPause(boolean p) { if (recorder != null) recorder.setPaused(p); }

    // ------------------------------------------------------------------ hizmet
    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CH, "İşlemler ve kayıt", NotificationManager.IMPORTANCE_LOW);
        nm.createNotificationChannel(ch);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String act = intent != null ? intent.getAction() : null;
        if ("cancel".equals(act)) { cancel(null); return START_NOT_STICKY; }
        boolean rec = "rec".equals(act) || Recorder.running;
        Notification n = build(rec ? "Kayıt yapılıyor" : "İşleniyor…", null, -1, rec);
        int type = 0;
        if (Build.VERSION.SDK_INT >= 29) {
            if (rec) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            if (!rec || pending.get() > 0) type |= Build.VERSION.SDK_INT >= 35 ? ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING : ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC;
            try { startForeground(NOTIF, n, type); }
            catch (Exception e) { startForeground(NOTIF, n); }
        } else startForeground(NOTIF, n);
        if (pending.get() == 0 && !Recorder.running) maybeStop();
        return START_NOT_STICKY;
    }

    Notification build(String title, String text, int pct, boolean rec) {
        Intent open = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b = new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentIntent(pi)
                .setOngoing(true)
                .setOnlyAlertOnce(true);
        if (text != null) b.setContentText(text);
        if (pct >= 0) b.setProgress(100, pct, false);
        if (!rec) {
            PendingIntent ci = PendingIntent.getService(this, 1, new Intent(this, JobService.class).setAction("cancel"), PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(null, "İptal", ci).build());
        }
        return b.build();
    }

    void notifyProgress(Job j) {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm == null) return;
        String title = Recorder.running ? "Kayıt + işlem sürüyor" : "Koçak Edits çalışıyor";
        nm.notify(NOTIF, build(title, j.stage, (int) (j.progress * 100), Recorder.running));
    }

    synchronized void maybeStop() {
        if (pending.get() == 0 && !Recorder.running) {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    /** Studio "append/insert/mix" için: dışarıdan seçilen dosyayı çözüp ham dosyaya çevirir. */
    private static Studio.Loader loader(Workspace w) {
        return (u, p) -> {
            try { return w.decoded(u, f -> p == null || p.update(f)); }
            catch (java.io.IOException e) { throw e; }
            catch (Exception e) { throw new java.io.IOException(e.getMessage(), e); }
        };
    }
}
