package com.kocak.auto;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Rota takibi: ilerleme, rotadan çıkınca yeniden hesaplama, Türkçe sesli yönlendirme */
final class Nav implements Data.Listener {
    private static Nav inst;
    static synchronized Nav get(Context c) { if (inst == null) inst = new Nav(c); return inst; }

    interface Listener { void nav(boolean structural); }
    private final CopyOnWriteArrayList<Listener> ls = new CopyOnWriteArrayList<>();
    void listen(Listener l) { ls.addIfAbsent(l); }
    void unlisten(Listener l) { ls.remove(l); }

    private final android.app.Application app;   // uygulama bağlamı: etkinlik sızdırmaz
    private final Data d;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private TextToSpeech tts;
    private boolean ttsOk;
    private final AudioManager am;
    private AudioFocusRequest focus;

    volatile Geo.Route route;
    volatile Geo.Progress prog;
    volatile boolean busy;
    volatile String error = "";
    private int offCount, lastStep = -1;
    private boolean rerouting;
    private final Set<String> said = new HashSet<>();

    private Nav(Context c) {
        app = (android.app.Application) c.getApplicationContext();
        d = Data.get(c);
        am = (AudioManager) c.getSystemService(Context.AUDIO_SERVICE);
        d.listen(this);
    }

    private void ensureTts() {
        if (tts != null) return;
        tts = new TextToSpeech(app, st -> {
            ttsOk = st == TextToSpeech.SUCCESS;
            if (ttsOk) {
                tts.setLanguage(new Locale("tr", "TR"));
                tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { abandon(); }
                    @Override public void onError(String id) { abandon(); }
                });
            }
        });
    }

    /** Sesli yönlendirme: müziğin sesi konuşurken kısılır */
    void say(String text) {
        if (!d.voice()) return;
        ensureTts();
        if (!ttsOk) return;
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).build();
        am.requestAudioFocus(focus);
        Bundle b = new Bundle();
        b.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC);
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, b, "nav");
    }
    private void abandon() { if (focus != null) am.abandonAudioFocusRequest(focus); }

    private void fire(boolean structural) { main.post(() -> { for (Listener l : ls) l.nav(structural); }); }

    boolean active() { return route != null; }

    void start(Geo.Place to) {
        if (!d.hasPos) { error = "Önce konum gerekli"; fire(true); return; }
        busy = true; error = ""; fire(true);
        ensureTts();
        final double la = d.lat, lo = d.lon;
        net.execute(() -> {
            try {
                Geo.Route r = Geo.route(la, lo, to);
                route = r; prog = Geo.progress(r, la, lo, -1); said.clear(); lastStep = -1; offCount = 0;
                addRecent(to);
                say("Rota hazır. " + Geo.fmtDist(r.dist).replace(",", " virgül ") + ", yaklaşık " + Geo.fmtTime(r.dur).replace("sa", "saat").replace("dk", "dakika"));
            } catch (Exception e) { error = "Rota alınamadı: " + (e.getMessage() == null ? "bağlantı yok" : e.getMessage()); }
            busy = false; fire(true);
        });
    }

    void stop() { route = null; prog = null; busy = false; fire(true); }

    @Override
    public void changed() {
        Geo.Route r = route;
        if (r == null || !d.hasPos) return;
        Geo.Progress p = Geo.progress(r, d.lat, d.lon, prog == null ? -1 : prog.idx);
        prog = p;
        // sesli uyarılar: 600 m, 150 m (her adımda bir kez)
        String ka = p.step + "a", kb = p.step + "b";
        if (p.toNext < 650 && p.toNext > 450 && said.add(ka)) say(Geo.fmtDist(p.toNext).replace(",", " virgül ") + " sonra " + p.next.text);
        if (p.toNext < 160 && p.toNext > 40 && said.add(kb)) say(p.next.text);
        if (p.arrived) { say("Varış noktasına ulaştınız"); stop(); return; }
        // rotadan çıkıldıysa yeniden hesapla
        if (p.off > 70 && d.speed() > 5) offCount++; else offCount = 0;
        if (offCount >= 4 && !rerouting) { offCount = 0; reroute(); }
        boolean structural = p.step != lastStep;
        lastStep = p.step;
        fire(structural);
    }

    private void reroute() {
        final Geo.Route r = route;
        if (r == null) return;
        rerouting = true;
        final double la = d.lat, lo = d.lon;
        net.execute(() -> {
            try { Geo.Route nr = Geo.route(la, lo, r.to); if (route != null) { route = nr; prog = null; said.clear(); say("Rota yeniden hesaplandı"); } }
            catch (Exception ignored) { }
            rerouting = false; fire(true);
        });
    }

    // ---------- son gidilenler
    List<Geo.Place> recent() {
        List<Geo.Place> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(d.prefs.getString("recent", "[]"));
            for (int i = 0; i < a.length(); i++) { JSONObject o = a.getJSONObject(i); out.add(new Geo.Place(o.getString("n"), o.optString("a"), o.getDouble("la"), o.getDouble("lo"))); }
        } catch (Exception ignored) { }
        return out;
    }

    private void addRecent(Geo.Place p) {
        try {
            JSONArray a = new JSONArray();
            a.put(new JSONObject().put("n", p.name).put("a", p.addr).put("la", p.lat).put("lo", p.lon));
            for (Geo.Place q : recent()) {
                if (a.length() >= 10) break;
                if (Math.abs(q.lat - p.lat) < 1e-4 && Math.abs(q.lon - p.lon) < 1e-4) continue;
                a.put(new JSONObject().put("n", q.name).put("a", q.addr).put("la", q.lat).put("lo", q.lon));
            }
            d.prefs.edit().putString("recent", a.toString()).apply();
        } catch (Exception ignored) { }
    }

    void nearby(String kind, java.util.function.Consumer<List<Geo.Place>> done, java.util.function.Consumer<String> fail) {
        if (!d.hasPos) { fail.accept("Konum bekleniyor"); return; }
        final double la = d.lat, lo = d.lon;
        net.execute(() -> {
            try { List<Geo.Place> r = Geo.nearby(kind, la, lo); main.post(() -> done.accept(r)); }
            catch (Exception e) { main.post(() -> fail.accept("Arama yapılamadı — internet bağlantısını kontrol edin")); }
        });
    }

    void search(String q, java.util.function.Consumer<List<Geo.Place>> done, java.util.function.Consumer<String> fail) {
        final double la = d.lat, lo = d.lon; final boolean has = d.hasPos;
        net.execute(() -> {
            try { List<Geo.Place> r = Geo.search(q, la, lo, has); main.post(() -> done.accept(r)); }
            catch (Exception e) { main.post(() -> fail.accept("Arama yapılamadı — internet bağlantısını kontrol edin")); }
        });
    }
}
