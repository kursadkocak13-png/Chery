package com.kokpit.seslendir;

import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Cihazın ses motoru (TextToSpeech). JavaScript tarafı cümle cümle okutur: seslendir/tts.js */
public class Speaker implements TextToSpeech.OnInitListener {
    private static final Locale TR = new Locale("tr", "TR");
    private static final Locale UI = new Locale("tr");

    private final MainActivity a;
    private final TextToSpeech tts;
    private volatile boolean ready;
    private volatile boolean failed;
    private final Map<String, Voice> voices = new HashMap<>();
    private JSONArray voiceJson = new JSONArray();

    // Ses dosyası dışa aktarma
    private int[] exportGaps;
    private int exportGen;
    private int exportTotal;
    private int exportDone;
    private List<File> exportFiles;
    private boolean exporting;

    Speaker(MainActivity activity) {
        this.a = activity;
        this.tts = new TextToSpeech(activity, this);
    }

    @Override
    public void onInit(int status) {
        if (status == TextToSpeech.SUCCESS) {
            tts.setOnUtteranceProgressListener(listener);
            loadVoices();
            ready = true;
        } else {
            failed = true;
        }
        a.emit("ttsReady", state());
    }

    /** {ready, error, voices:[{id, name, lang, local}]} */
    String state() {
        JSONObject o = new JSONObject();
        try {
            o.put("ready", ready || failed);
            if (failed) o.put("error", "init");
            o.put("voices", voiceJson);
        } catch (JSONException ignored) { }
        return o.toString();
    }

    private void loadVoices() {
        voices.clear();
        List<Voice> list = new ArrayList<>();
        try {
            Set<Voice> set = tts.getVoices();
            if (set != null) {
                for (Voice v : set) {
                    Set<String> f = v.getFeatures();
                    if (f != null && f.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)) continue;
                    list.add(v);
                }
            }
        } catch (Exception ignored) {
            // Bazı motorlar ses listesini desteklemez: varsayılan Türkçe kullanılır
        }
        // Aynı dildeki sesleri numaralandır: önce cihazda yüklü olanlar
        Collections.sort(list, (x, y) -> {
            int c = x.getLocale().toLanguageTag().compareTo(y.getLocale().toLanguageTag());
            if (c != 0) return c;
            if (x.isNetworkConnectionRequired() != y.isNetworkConnectionRequired())
                return x.isNetworkConnectionRequired() ? 1 : -1;
            return x.getName().compareTo(y.getName());
        });
        JSONArray arr = new JSONArray();
        Map<String, Integer> counter = new HashMap<>();
        for (Voice v : list) {
            String tag = v.getLocale().toLanguageTag();
            int n = counter.containsKey(tag) ? counter.get(tag) + 1 : 1;
            counter.put(tag, n);
            voices.put(v.getName(), v);
            try {
                JSONObject o = new JSONObject();
                o.put("id", v.getName());
                o.put("name", v.getLocale().getDisplayName(UI) + " – ses " + n);
                o.put("lang", tag);
                o.put("local", !v.isNetworkConnectionRequired());
                arr.put(o);
            } catch (JSONException ignored) { }
        }
        voiceJson = arr;
    }

    /** Ses seçimi; seçilmemişse Türkçe. Başarısızsa hata mesajı döner. */
    private String apply(String voice, float rate, float pitch) {
        tts.setSpeechRate(rate);
        tts.setPitch(pitch);
        Voice v = voice == null ? null : voices.get(voice);
        if (v != null && tts.setVoice(v) == TextToSpeech.SUCCESS) return null;
        int r = tts.setLanguage(TR);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            return "Türkçe ses paketi yüklü değil. \"Türkçe ses paketi indir\"e dokunun.";
        }
        return null;
    }

    synchronized void speak(String id, String text, float rate, float pitch, String voice) {
        if (!ready) { emitTts(id, "error", failed ? "Ses motoru başlatılamadı" : "Ses motoru hazırlanıyor, tekrar deneyin"); return; }
        if (exporting) { emitTts(id, "error", "Ses dosyası hazırlanırken dinlenemez"); return; }
        String err = apply(voice, rate, pitch);
        if (err != null) { emitTts(id, "error", err); return; }
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), "s:" + id) != TextToSpeech.SUCCESS) {
            emitTts(id, "error", "Seslendirme başlatılamadı");
        }
    }

    synchronized void stop() {
        if (ready && !exporting) tts.stop();
    }

    // ---------- Ses dosyası ----------
    /** chunksJson: [{t: metin, gap: önündeki sessizlik (ms)}] */
    synchronized void export(String chunksJson, float rate, float pitch, String voice) {
        if (!ready) { exportState("error", "Ses motoru hazır değil"); return; }
        JSONArray chunks;
        try { chunks = new JSONArray(chunksJson); } catch (JSONException e) { exportState("error", "Geçersiz metin"); return; }
        if (chunks.length() == 0) { exportState("error", "Metin boş"); return; }
        String err = apply(voice, rate, pitch);
        if (err != null) { exportState("error", err); return; }

        tts.stop();
        File dir = exportDir();
        exportGen++;
        exportTotal = chunks.length();
        exportDone = 0;
        exportFiles = new ArrayList<>();
        exportGaps = new int[exportTotal];
        exporting = true;
        for (int i = 0; i < exportTotal; i++) {
            File f = new File(dir, "p" + i + ".wav");
            exportFiles.add(f);
            JSONObject c = chunks.optJSONObject(i);
            String text = c != null ? c.optString("t") : chunks.optString(i);
            exportGaps[i] = c != null ? Math.max(0, Math.min(10000, c.optInt("gap", 300))) : 300;
            int r = tts.synthesizeToFile(text, new Bundle(), f, "x:" + exportGen + ":" + i);
            if (r != TextToSpeech.SUCCESS) { failExport("Ses dosyası oluşturulamadı"); return; }
        }
    }

    File exportDir() {
        File dir = new File(a.getCacheDir(), "export");
        if (!dir.isDirectory() && !dir.mkdirs()) return a.getCacheDir();
        return dir;
    }

    private synchronized void onExportDone(int gen) {
        if (!exporting || gen != exportGen) return;
        exportDone++;
        exportProgress();
        if (exportDone < exportTotal) return;
        exporting = false;
        final List<File> parts = exportFiles;
        final int[] gaps = exportGaps;
        new Thread(() -> {
            File out = new File(exportDir(), "seslendirme.wav");
            try {
                WavMerger.merge(parts, out, gaps);
                for (File p : parts) //noinspection ResultOfMethodCallIgnored
                    p.delete();
                a.chooseExportTarget(out, "wav", "audio/wav");
            } catch (IOException e) {
                exportState("error", "Ses dosyası birleştirilemedi (" + e.getMessage() + ")");
            }
        }, "wav").start();
    }

    private synchronized void failExport(String msg) {
        if (!exporting) return;
        exporting = false;
        exportGen++;
        tts.stop();
        exportState("error", msg);
    }

    private void exportProgress() {
        try {
            JSONObject o = new JSONObject();
            o.put("state", "progress");
            o.put("done", exportDone);
            o.put("total", exportTotal);
            a.emit("ttsExport", o.toString());
        } catch (JSONException ignored) { }
    }

    void exportState(String state, String msg) {
        try {
            JSONObject o = new JSONObject();
            o.put("state", state);
            if (msg != null) o.put(state.equals("saved") ? "name" : "msg", msg);
            a.emit("ttsExport", o.toString());
        } catch (JSONException ignored) { }
    }

    // ---------- Olaylar ----------
    private void emitTts(String id, String ev, String msg) {
        try {
            JSONObject o = new JSONObject();
            o.put("id", id);
            o.put("ev", ev);
            if (msg != null) o.put("msg", msg);
            a.emit("tts", o.toString());
        } catch (JSONException ignored) { }
    }

    private final UtteranceProgressListener listener = new UtteranceProgressListener() {
        @Override public void onStart(String uid) {
            if (uid.startsWith("s:")) emitTts(uid.substring(2), "start", null);
        }

        @Override public void onDone(String uid) {
            if (uid.startsWith("s:")) emitTts(uid.substring(2), "done", null);
            else if (uid.startsWith("x:")) onExportDone(gen(uid));
        }

        @Override @SuppressWarnings("deprecation") public void onError(String uid) { onError(uid, -1); }

        @Override public void onError(String uid, int code) {
            if (uid.startsWith("s:")) emitTts(uid.substring(2), "error", "Seslendirme hatası (" + code + ")");
            else if (uid.startsWith("x:") && gen(uid) == exportGen) failExport("Ses dosyası oluşturulamadı (" + code + ")");
        }

        @Override public void onRangeStart(String uid, int start, int end, int frame) {
            if (!uid.startsWith("s:")) return;
            try {
                JSONObject o = new JSONObject();
                o.put("id", uid.substring(2));
                o.put("ev", "range");
                o.put("start", start);
                o.put("end", end);
                a.emit("tts", o.toString());
            } catch (JSONException ignored) { }
        }

        private int gen(String uid) {
            try { return Integer.parseInt(uid.split(":")[1]); } catch (Exception e) { return -1; }
        }
    };

    void shutdown() {
        tts.stop();
        tts.shutdown();
    }
}
