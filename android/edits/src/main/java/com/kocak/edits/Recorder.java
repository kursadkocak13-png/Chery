package com.kocak.edits;

import android.annotation.SuppressLint;
import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.media.audiofx.AutomaticGainControl;
import android.media.audiofx.NoiseSuppressor;
import android.net.Uri;

import java.io.File;
import java.io.IOException;

/**
 * Mikrofon kaydı (ekran kapalıyken de sürer; ön plan hizmetinde çalışır).
 * Kayıt 44,1 kHz stereo ham dosyaya yazılır; istenirse bir altyapı (backing track) çalarken kaydedilir.
 */
public final class Recorder {
    public interface Listener { void level(float peakDb, float rmsDb, double seconds); }

    public static volatile boolean running, paused;
    public static volatile double seconds;
    public static volatile float lastPeak = -90;

    private final Context ctx;
    private Thread th;
    private AudioRecord ar;
    private MediaPlayer backing;
    private NoiseSuppressor ns;
    private AutomaticGainControl agc;
    public long backingOffsetFrames = -1;
    public File out;

    public Recorder(Context c) { ctx = c.getApplicationContext(); }

    /**
     * mode: "raw" (işlemsiz), "natural" (mikrofon), "voice" (sistem gürültü engelleme + yankı giderme)
     */
    @SuppressLint("MissingPermission")
    public void start(File out, String mode, boolean stereo, boolean sysNs, String backingUri, float backingVol, Listener listener) throws IOException {
        if (running) throw new IOException("Kayıt zaten sürüyor");
        this.out = out;
        int source;
        switch (mode) {
            case "voice": source = MediaRecorder.AudioSource.VOICE_COMMUNICATION; break;
            case "natural": source = MediaRecorder.AudioSource.MIC; break;
            default: {
                AudioManager am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
                boolean unp = am != null && "true".equals(am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
                source = unp ? MediaRecorder.AudioSource.UNPROCESSED : MediaRecorder.AudioSource.VOICE_RECOGNITION;
            }
        }
        if (stereo) source = MediaRecorder.AudioSource.CAMCORDER;
        int rate = 48000;
        int chMask = stereo ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO;
        int ch = stereo ? 2 : 1;
        int min = AudioRecord.getMinBufferSize(rate, chMask, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) { rate = 44100; min = AudioRecord.getMinBufferSize(rate, chMask, AudioFormat.ENCODING_PCM_16BIT); }
        ar = new AudioRecord(source, rate, chMask, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 4, rate / 5 * 2 * ch));
        if (ar.getState() != AudioRecord.STATE_INITIALIZED && stereo) {
            ar.release();
            ch = 1; chMask = AudioFormat.CHANNEL_IN_MONO;
            min = AudioRecord.getMinBufferSize(rate, chMask, AudioFormat.ENCODING_PCM_16BIT);
            ar = new AudioRecord(MediaRecorder.AudioSource.MIC, rate, chMask, AudioFormat.ENCODING_PCM_16BIT, Math.max(min * 4, rate / 5 * 2));
        }
        if (ar.getState() != AudioRecord.STATE_INITIALIZED) { ar.release(); ar = null; throw new IOException("Mikrofon açılamadı"); }
        if (sysNs && NoiseSuppressor.isAvailable()) { try { ns = NoiseSuppressor.create(ar.getAudioSessionId()); if (ns != null) ns.setEnabled(true); } catch (Exception ignored) { } }
        if (mode.equals("voice") && AutomaticGainControl.isAvailable()) { try { agc = AutomaticGainControl.create(ar.getAudioSessionId()); if (agc != null) agc.setEnabled(true); } catch (Exception ignored) { } }

        if (backingUri != null && !backingUri.isEmpty()) {
            backing = new MediaPlayer();
            backing.setDataSource(ctx, Uri.parse(backingUri));
            backing.setVolume(backingVol, backingVol);
            backing.prepare();
        }

        final int fch = ch, frate = rate;
        final AudioRecord rec = ar;
        running = true; paused = false; seconds = 0; backingOffsetFrames = -1;
        final Raw.Writer w = new Raw.Writer(out);
        th = new Thread(() -> {
            short[] buf = new short[frate / 50 * fch]; // 20 ms
            float[] l = new float[buf.length / fch], r = new float[buf.length / fch];
            Dsp.Resampler rs = frate == Raw.SR ? null : new Dsp.Resampler(frate / (double) Raw.SR);
            long frames = 0;
            float pk = 0; double rms = 0; int cnt = 0;
            try {
                rec.startRecording();
                if (backing != null) { backingOffsetFrames = 0; backing.start(); }
                while (running) {
                    int k = rec.read(buf, 0, buf.length);
                    if (k <= 0) continue;
                    if (paused) { if (backing != null && backing.isPlaying()) backing.pause(); continue; }
                    if (backing != null && !backing.isPlaying() && backing.getCurrentPosition() < backing.getDuration() - 50) backing.start();
                    int n = k / fch;
                    for (int i = 0; i < n; i++) {
                        float a = buf[i * fch] / 32768f, b = fch > 1 ? buf[i * fch + 1] / 32768f : a;
                        l[i] = a; r[i] = b;
                        float m = Math.max(Math.abs(a), Math.abs(b));
                        if (m > pk) pk = m;
                        rms += a * a; cnt++;
                    }
                    if (rs != null) rs.process(l, r, n, w::write); else w.write(l, r, n);
                    frames += n;
                    seconds = frames / (double) frate;
                    if (cnt >= frate / 20) {
                        float pdb = (float) Dsp.lin2db(pk), rdb = (float) (10 * Math.log10(rms / cnt + 1e-12));
                        lastPeak = pdb;
                        if (listener != null) listener.level(pdb, rdb, seconds);
                        pk = 0; rms = 0; cnt = 0;
                    }
                }
                if (rs != null) rs.flush(w::write);
            } catch (Exception e) {
                android.util.Log.e("Recorder", "kayıt hatası", e);
            } finally {
                try { rec.stop(); } catch (Exception ignored) { }
                try { w.close(); } catch (IOException ignored) { }
            }
        }, "kayit");
        th.setPriority(Thread.MAX_PRIORITY);
        th.start();
    }

    public void setPaused(boolean p) {
        paused = p;
        if (!p && backing != null && !backing.isPlaying()) backing.start();
    }

    /** Kaydı durdurur ve dosyanın tamamen yazılmasını bekler */
    public File stop() {
        running = false;
        if (th != null) { try { th.join(3000); } catch (InterruptedException ignored) { } }
        if (ar != null) { ar.release(); ar = null; }
        if (ns != null) { ns.release(); ns = null; }
        if (agc != null) { agc.release(); agc = null; }
        if (backing != null) { try { backing.stop(); } catch (Exception ignored) { } backing.release(); backing = null; }
        return out;
    }
}
