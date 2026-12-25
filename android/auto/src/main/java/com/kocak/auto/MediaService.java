package com.kocak.auto;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.MediaPlayer;
import android.media.browse.MediaBrowser;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.service.media.MediaBrowserService;
import android.util.Size;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Koçak Radyo: Android Auto'nun medya ekranında Türk internet radyoları, favoriler ve telefondaki müzikler.
 * Arayüzü Android Auto çizer (sürüşe uygun, büyük düğmeler); burası yalnızca liste ve oynatma.
 */
public final class MediaService extends MediaBrowserService {
    static final String ROOT = "root", RADIO = "radio", FAV = "fav", MUSIC = "music";
    static final String API = "https://de1.api.radio-browser.info/json/stations/bycountrycodeexact/TR?order=clickcount&reverse=true&limit=60&hidebroken=true";
    private static final String CH = "radyo";
    private static final String A_FAV = "fav", A_GAUGE = "gosterge";
    static final String GAUGE = "g:live";

    /** Bir radyo istasyonu ya da şarkı */
    static final class Item {
        String id, title, sub, url, icon; long dur; boolean local, gauge;
        JSONObject json() throws Exception { return new JSONObject().put("id", id).put("t", title).put("s", sub).put("u", url).put("i", icon == null ? "" : icon); }
        static Item of(JSONObject o) { Item it = new Item(); it.id = o.optString("id"); it.title = o.optString("t"); it.sub = o.optString("s"); it.url = o.optString("u"); it.icon = o.optString("i"); return it; }
    }

    private volatile boolean lastTrusted;
    private MediaSession ses;
    private MediaPlayer mp;
    private AudioManager am;
    private AudioFocusRequest afr;
    private SharedPreferences prefs;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Map<String, Item> known = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, List<Item>> lists = new java.util.concurrent.ConcurrentHashMap<>();   // klasör → son liste (sıradaki/önceki için)
    private List<Item> queue = new ArrayList<>();
    private int qi = -1;
    private boolean focusPause, foreground;
    private Bitmap art;

    // ---------- yaşam döngüsü
    @Override public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("radyo", MODE_PRIVATE);
        am = (AudioManager) getSystemService(AUDIO_SERVICE);
        ses = new MediaSession(this, "KocakRadyo");
        ses.setCallback(cb);
        Intent open = new Intent(this, PhoneActivity.class);
        ses.setSessionActivity(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE));
        setSessionToken(ses.getSessionToken());
        state(PlaybackState.STATE_NONE, null);
        for (Item it : favs()) known.put(it.id, it);
        known.put(GAUGE, gaugeItem());
    }

    static Item gaugeItem() { Item g = new Item(); g.id = GAUGE; g.title = "Canlı gösterge"; g.sub = "Hız, devir, motor ve depo · sessiz"; g.gauge = true; return g; }

    @Override public void onDestroy() {
        release();
        ses.release();
        super.onDestroy();
    }

    /** Telefondaki müzik listesini yalnızca Android Auto, Google Asistan, sistem ve bu uygulama görebilir (radyo listesi herkese açık bilgi) */
    static final java.util.Set<String> CALLERS = new java.util.HashSet<>(java.util.Arrays.asList(
            "com.google.android.projection.gearhead", "com.google.android.googlequicksearchbox", "com.google.android.carassistant",
            "com.android.systemui", "com.google.android.gms", "com.google.android.apps.automotive.templates.host"));
    static boolean trusted(String pkg, int uid, int myUid) {
        return uid == myUid || uid == android.os.Process.SYSTEM_UID || (pkg != null && (CALLERS.contains(pkg) || pkg.startsWith("com.kocak.")));
    }

    @Override public BrowserRoot onGetRoot(String pkg, int uid, Bundle hints) {
        // Kök her zaman verilir: Android Auto taramayı farklı paket adlarıyla yapabiliyor, null dönersek uygulama listeden düşer
        lastTrusted = trusted(pkg, uid, android.os.Process.myUid());
        getSharedPreferences("tani", MODE_PRIVATE).edit().putLong("media", System.currentTimeMillis()).putString("mediaPkg", String.valueOf(pkg)).apply();
        Bundle ex = new Bundle();
        ex.putBoolean("android.media.browse.CONTENT_STYLE_SUPPORTED", true);
        ex.putInt("android.media.browse.CONTENT_STYLE_BROWSABLE_HINT", 1);   // klasörler liste
        ex.putInt("android.media.browse.CONTENT_STYLE_PLAYABLE_HINT", 2);    // radyolar ızgara
        return new BrowserRoot(ROOT, ex);
    }

    @Override public void onLoadChildren(String parent, Result<List<MediaBrowser.MediaItem>> res) {
        switch (parent) {
            case ROOT: {
                List<MediaBrowser.MediaItem> l = new ArrayList<>();
                // haritasız kadran: Android Auto Play Store dışı haritalı uygulamaları gizlediği için gösterge burada
                l.add(new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(GAUGE).setTitle("Canlı gösterge")
                        .setSubtitle("Hız · devir · motor · depo").setIconBitmap(badge("⏱", 0xFF2FD189, 128)).build(), MediaBrowser.MediaItem.FLAG_PLAYABLE));
                l.add(folder(RADIO, "Türk radyoları", "En çok dinlenenler", 0xFFFF3D7F, "📻"));
                l.add(folder(FAV, "Favoriler", "Kalpli radyolarınız", 0xFFFFB020, "★"));
                l.add(folder(MUSIC, "Telefondaki müzikler", "Cihazdaki şarkılar", 0xFF00E0FF, "♪"));
                res.sendResult(l);
                break;
            }
            case FAV: res.sendResult(items(FAV, favs())); break;
            case RADIO: {
                List<Item> cached = parse(prefs.getString("cache", ""));
                long age = System.currentTimeMillis() - prefs.getLong("cacheT", 0);
                if (!cached.isEmpty() && age < 6 * 3600_000L) { res.sendResult(items(RADIO, cached)); break; }
                res.detach();
                new Thread(() -> {
                    List<Item> l = cached;
                    try {
                        String js = get(API);
                        List<Item> fresh = parse(js);
                        if (!fresh.isEmpty()) { l = fresh; prefs.edit().putString("cache", js).putLong("cacheT", System.currentTimeMillis()).apply(); }
                    } catch (Exception ignored) { }
                    if (l.isEmpty()) l = fallback();
                    List<MediaBrowser.MediaItem> out = items(RADIO, l);
                    h.post(() -> res.sendResult(out));
                }, "radyo").start();
                break;
            }
            case MUSIC: {
                if (!lastTrusted) { res.sendResult(new ArrayList<>()); break; }
                if (!Perms.music(this)) {
                    List<MediaBrowser.MediaItem> l = new ArrayList<>();
                    l.add(new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId("noperm").setTitle("Müzik izni gerekli")
                            .setSubtitle("Telefondaki Koçak Drive uygulamasını açıp izin verin").setIconBitmap(badge("!", 0xFF8592A8, 128)).build(), 0));
                    res.sendResult(l);
                    break;
                }
                res.detach();
                new Thread(() -> { List<MediaBrowser.MediaItem> out = items(MUSIC, songs()); h.post(() -> res.sendResult(out)); }, "muzik").start();
                break;
            }
            default: res.sendResult(new ArrayList<>());
        }
    }

    // ---------- liste yardımcıları
    private MediaBrowser.MediaItem folder(String id, String t, String s, int col, String g) {
        return new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(id).setTitle(t).setSubtitle(s).setIconBitmap(badge(g, col, 128)).build(), MediaBrowser.MediaItem.FLAG_BROWSABLE);
    }

    private List<MediaBrowser.MediaItem> items(String parent, List<Item> l) {
        List<MediaBrowser.MediaItem> out = new ArrayList<>();
        for (Item it : l) {
            known.put(it.id, it);
            out.add(new MediaBrowser.MediaItem(new MediaDescription.Builder().setMediaId(it.id).setTitle(it.title).setSubtitle(it.sub)
                    .setIconBitmap(badge(initials(it.title), color(it.title), 128)).build(), MediaBrowser.MediaItem.FLAG_PLAYABLE));
        }
        lists.put(parent, new ArrayList<>(l));
        return out;
    }

    /** radio-browser.info yanıtı → istasyonlar (aynı adlıları tekle) */
    static List<Item> parse(String js) {
        List<Item> l = new ArrayList<>();
        if (js == null || js.isEmpty()) return l;
        try {
            JSONArray a = new JSONArray(js);
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                String url = o.optString("url_resolved"); if (url.isEmpty()) url = o.optString("url");
                String name = o.optString("name").trim();
                if (url.isEmpty() || name.isEmpty() || !seen.add(name.toLowerCase(Locale.ROOT))) continue;
                Item it = new Item();
                it.id = "r:" + o.optString("stationuuid", name);
                it.title = name;
                String tags = o.optString("tags").replace(",", " · ");
                it.sub = tags.isEmpty() ? "Canlı yayın" : tags.length() > 40 ? tags.substring(0, 40) : tags;
                it.url = url; it.icon = o.optString("favicon");
                l.add(it);
            }
        } catch (Exception ignored) { }
        return l;
    }

    /** İnternet yoksa ve önbellek boşsa birkaç bilinen yayın */
    static List<Item> fallback() {
        String[][] s = {
            {"KRAL FM", "https://dygedge2.radyotvonline.net/kralfm/playlist.m3u8"},
            {"Power POP", "https://listen.powerapp.com.tr/powerpop/128/chunks.m3u8"},
            {"Süper FM", "http://27743.live.streamtheworld.com/SUPER_FMAAC_SC"},
            {"JOY TÜRK", "https://playerservices.streamtheworld.com/api/livestream-redirect/JOY_TURK_SC"},
        };
        List<Item> l = new ArrayList<>();
        for (String[] x : s) { Item it = new Item(); it.id = "r:" + x[0]; it.title = x[0]; it.sub = "Canlı yayın"; it.url = x[1]; l.add(it); }
        return l;
    }

    private List<Item> songs() {
        List<Item> l = new ArrayList<>();
        String[] cols = {MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION};
        try (Cursor c = getContentResolver().query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols, MediaStore.Audio.Media.IS_MUSIC + "!=0", null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE")) {
            while (c != null && c.moveToNext() && l.size() < 300) {
                Item it = new Item(); it.local = true;
                long id = c.getLong(0);
                it.id = "m:" + id; it.title = c.getString(1);
                String ar = c.getString(2);
                it.sub = ar == null || ar.equals("<unknown>") ? "Bilinmeyen sanatçı" : ar;
                it.dur = c.getLong(3);
                it.url = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString();
                l.add(it);
            }
        } catch (Exception ignored) { }
        return l;
    }

    // ---------- favoriler
    List<Item> favs() { return parseFav(prefs.getString("favs", "[]")); }
    private static List<Item> parseFav(String s) {
        List<Item> l = new ArrayList<>();
        try { JSONArray a = new JSONArray(s); for (int i = 0; i < a.length(); i++) l.add(Item.of(a.getJSONObject(i))); } catch (Exception ignored) { }
        return l;
    }
    private boolean isFav(String id) { for (Item it : favs()) if (it.id.equals(id)) return true; return false; }
    private void toggleFav(Item cur) {
        List<Item> l = favs();
        boolean removed = false;
        for (int i = l.size() - 1; i >= 0; i--) if (l.get(i).id.equals(cur.id)) { l.remove(i); removed = true; }
        if (!removed) l.add(0, cur);
        JSONArray a = new JSONArray();
        try { for (Item it : l) a.put(it.json()); } catch (Exception ignored) { }
        prefs.edit().putString("favs", a.toString()).apply();
        notifyChildrenChanged(FAV);
    }

    // ---------- oynatma
    private final MediaSession.Callback cb = new MediaSession.Callback() {
        @Override public void onPlayFromMediaId(String id, Bundle extras) {
            Item it = known.get(id);
            if (it == null) return;
            // radyo listesinden seçildiyse sıradaki/önceki o listede; favorilerden seçildiyse favorilerde
            String pref = id.startsWith("m:") ? MUSIC : RADIO;
            List<Item> q = null; int i = -1;
            for (String key : new String[]{pref, FAV, RADIO}) {
                List<Item> cand = lists.get(key);
                if (cand != null && (i = indexOf(cand, id)) >= 0) { q = new ArrayList<>(cand); break; }
            }
            if (q == null) { q = new ArrayList<>(Collections.singletonList(it)); i = 0; }
            queue = q; play(i);
        }
        @Override public void onPlayFromSearch(String query, Bundle extras) {
            // "Hey Google, Koçak Drive'da Kral FM çal"
            List<Item> l = parse(prefs.getString("cache", ""));
            if (l.isEmpty()) l = fallback();
            String qq = query == null ? "" : query.toLowerCase(new Locale("tr"));
            for (int i = 0; i < l.size(); i++) if (qq.isEmpty() || l.get(i).title.toLowerCase(new Locale("tr")).contains(qq)) { for (Item it : l) known.put(it.id, it); queue = l; play(i); return; }
            state(PlaybackState.STATE_ERROR, "\"" + query + "\" bulunamadı");
        }
        @Override public void onPlay() {
            if (cur() != null && cur().gauge) { play(qi); return; }
            if (mp != null && qi >= 0) { if (focus()) { mp.start(); state(PlaybackState.STATE_PLAYING, null); } }
            else {
                List<Item> f = favs();
                if (!f.isEmpty()) { for (Item it : f) known.put(it.id, it); queue = f; play(0); }
                else onPlayFromSearch("", null);
            }
        }
        @Override public void onPause() { if (mp != null && mp.isPlaying()) { mp.pause(); } state(PlaybackState.STATE_PAUSED, null); }
        @Override public void onStop() { release(); state(PlaybackState.STATE_STOPPED, null); }
        @Override public void onSkipToNext() { if (!queue.isEmpty()) play((qi + 1) % queue.size()); }
        @Override public void onSkipToPrevious() { if (!queue.isEmpty()) play((qi - 1 + queue.size()) % queue.size()); }
        @Override public void onSeekTo(long pos) { if (mp != null && cur() != null && cur().local) { mp.seekTo((int) pos); state(mp.isPlaying() ? PlaybackState.STATE_PLAYING : PlaybackState.STATE_PAUSED, null); } }
        @Override public void onCustomAction(String action, Bundle extras) {
            if (A_FAV.equals(action) && cur() != null) { toggleFav(cur()); state(lastState, null); }
            if (A_GAUGE.equals(action)) {
                boolean on = !prefs.getBoolean("gaugeArt", true);
                prefs.edit().putBoolean("gaugeArt", on).apply();
                Item it = cur();
                if (it != null) { if (!on) { art = cover(it); meta(it); } else tick.run(); }
                state(lastState, null);
            }
        }
    };

    private static int indexOf(List<Item> l, String id) { for (int i = 0; i < l.size(); i++) if (l.get(i).id.equals(id)) return i; return -1; }
    private Item cur() { return qi >= 0 && qi < queue.size() ? queue.get(qi) : null; }

    private void play(int i) {
        releasePlayer();
        qi = i;
        Item it = cur();
        if (it == null) return;
        if (it.gauge) {
            // ses yok: yalnızca canlı kadran (ses odağı alınmaz, başka uygulamanın müziği kesilmez)
            startData();
            state(PlaybackState.STATE_PLAYING, null);
            tick.run();
            return;
        }
        if (!focus()) { state(PlaybackState.STATE_ERROR, "Ses kanalı alınamadı"); return; }
        art = cover(it);
        meta(it);
        state(PlaybackState.STATE_BUFFERING, null);
        if (prefs.getBoolean("gaugeArt", true)) { startData(); h.removeCallbacks(tick); h.postDelayed(tick, 1500); }
        try {
            mp = new MediaPlayer();
            mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            mp.setWakeMode(this, android.os.PowerManager.PARTIAL_WAKE_LOCK);
            mp.setDataSource(this, Uri.parse(it.url));
            final MediaPlayer me = mp;
            mp.setOnPreparedListener(x -> { if (me == mp) { x.start(); state(PlaybackState.STATE_PLAYING, null); } });
            mp.setOnErrorListener((x, w, e) -> { if (me == mp) state(PlaybackState.STATE_ERROR, it.local ? "Şarkı çalınamadı" : "Yayın şu an açılamıyor, sonrakini deneyin"); return true; });
            mp.setOnCompletionListener(x -> { if (me == mp) { if (it.local && queue.size() > 1) play((qi + 1) % queue.size()); else state(PlaybackState.STATE_STOPPED, null); } });
            mp.prepareAsync();
        } catch (Exception e) {
            state(PlaybackState.STATE_ERROR, "Yayın açılamadı");
        }
        if (!it.local && it.icon != null && it.icon.startsWith("http") && !prefs.getBoolean("gaugeArt", true)) loadLogo(it);
        if (it.local) loadThumb(it);
    }

    // ---------- canlı gösterge (saniyede bir kapak ve başlık yenilenir)
    private Data data;
    private final Gauges gz = new Gauges();
    private Bitmap photo; private long photoT;
    /** Telefondan seçilen arka plan fotoğrafı (değişince yeniden okunur) */
    private Bitmap photo() {
        java.io.File f = new java.io.File(getFilesDir(), BG_FILE);
        if (!f.exists()) return null;
        if (photo == null || f.lastModified() != photoT) { photo = BitmapFactory.decodeFile(f.getPath()); photoT = f.lastModified(); }
        return photo;
    }
    static final String BG_FILE = "kadran_arka.jpg";

    private void startData() {
        if (data == null) data = Data.get(this);
        if (Perms.location(this)) data.startLocation();
        if (Perms.bluetooth(this)) data.obd.restore();
    }
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            h.removeCallbacks(this);
            Item it = cur();
            if (it == null || data == null) return;
            if (!it.gauge && !prefs.getBoolean("gaugeArt", true)) return;
            boolean live = lastState == PlaybackState.STATE_PLAYING || lastState == PlaybackState.STATE_BUFFERING;
            Gauges.Frame f = Gauges.frame(data);
            gz.setup(data.theme(), data.mode());
            long now = System.currentTimeMillis();
            String bg = data.prefs.getString("bg", "scene");
            art = gz.artwork(f, it.gauge ? Gauges.modeName(data.mode()) + " · Koçak Drive" : "♪ " + it.title, now, 480, bg, "photo".equals(bg) ? photo() : null);
            String line = (f.noSpeed ? "GPS bekleniyor" : Math.round(f.v) + " km/h") + " · " + Math.round(f.rpm / 50) * 50 + " rpm"
                    + (Double.isNaN(f.coolant) ? "" : " · " + Math.round(f.coolant) + "°C") + (Double.isNaN(f.fuel) ? "" : " · %" + Math.round(f.fuel));
            MediaMetadata.Builder b = new MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, it.id)
                    .putString(MediaMetadata.METADATA_KEY_TITLE, it.gauge ? line : it.title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, it.gauge ? (Double.isNaN(f.cons) ? "Canlı gösterge" : Gauges.num(f.cons, 1) + " " + f.consUnit) : line)
                    .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                    .putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, art);
            ses.setMetadata(b.build());
            if (live) h.postDelayed(this, 1000);
        }
    };

    private void meta(Item it) {
        MediaMetadata.Builder b = new MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, it.id)
                .putString(MediaMetadata.METADATA_KEY_TITLE, it.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, it.local ? it.sub : "Canlı · " + it.sub)
                .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, it.sub)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .putBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON, art);
        if (it.local && it.dur > 0) b.putLong(MediaMetadata.METADATA_KEY_DURATION, it.dur);
        ses.setMetadata(b.build());
    }

    private int lastState = PlaybackState.STATE_NONE;
    private void state(int st, String err) {
        lastState = st;
        Item it = cur();
        long act = PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE | PlaybackState.ACTION_STOP
                | PlaybackState.ACTION_PLAY_FROM_MEDIA_ID | PlaybackState.ACTION_PLAY_FROM_SEARCH
                | PlaybackState.ACTION_SKIP_TO_NEXT | PlaybackState.ACTION_SKIP_TO_PREVIOUS;
        if (it != null && it.local) act |= PlaybackState.ACTION_SEEK_TO;
        long pos = mp != null && it != null && it.local ? safePos() : PlaybackState.PLAYBACK_POSITION_UNKNOWN;
        PlaybackState.Builder b = new PlaybackState.Builder().setActions(act).setState(st, pos, st == PlaybackState.STATE_PLAYING ? 1f : 0f);
        if (it != null) {
            boolean g = prefs.getBoolean("gaugeArt", true);
            if (!it.gauge) b.addCustomAction(new PlaybackState.CustomAction.Builder(A_GAUGE, g ? "Kapakta göstergeyi kapat" : "Kapakta gösterge", R.drawable.ic_launcher_mono).build());
        }
        if (it != null && !it.local && !it.gauge) {
            boolean f = isFav(it.id);
            b.addCustomAction(new PlaybackState.CustomAction.Builder(A_FAV, f ? "Favorilerden çıkar" : "Favorilere ekle", f ? R.drawable.ic_fav_on : R.drawable.ic_fav_off).build());
        }
        if (err != null) b.setErrorMessage(err);
        if (st == PlaybackState.STATE_PLAYING && it != null && (it.gauge || prefs.getBoolean("gaugeArt", true)) && data != null) { h.removeCallbacks(tick); h.post(tick); }
        ses.setPlaybackState(b.build());
        ses.setActive(st != PlaybackState.STATE_NONE && st != PlaybackState.STATE_STOPPED);
        if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) fg(true); else fg(false);
    }
    private long safePos() { try { return mp.getCurrentPosition(); } catch (Exception e) { return 0; } }

    // ---------- ses odağı (navigasyon konuşunca kıs, telefon gelince durdur)
    private final AudioManager.OnAudioFocusChangeListener fl = ch -> {
        if (mp == null) return;
        switch (ch) {
            case AudioManager.AUDIOFOCUS_LOSS: cb.onPause(); abandon(); break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT: if (mp.isPlaying()) { mp.pause(); focusPause = true; state(PlaybackState.STATE_PAUSED, null); } break;
            case AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: mp.setVolume(.25f, .25f); break;
            case AudioManager.AUDIOFOCUS_GAIN:
                mp.setVolume(1f, 1f);
                if (focusPause) { focusPause = false; mp.start(); state(PlaybackState.STATE_PLAYING, null); }
                break;
        }
    };
    private boolean focus() {
        if (afr == null) afr = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setOnAudioFocusChangeListener(fl, h).build();
        return am.requestAudioFocus(afr) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
    }
    private void abandon() { if (afr != null) am.abandonAudioFocusRequest(afr); }

    private void releasePlayer() { if (mp != null) { try { mp.release(); } catch (Exception ignored) { } mp = null; } }
    private void release() { releasePlayer(); abandon(); fg(false); }

    // ---------- arka planda çalmaya devam (bildirim)
    private void fg(boolean on) {
        try {
            if (on) {
                NotificationManager nm = getSystemService(NotificationManager.class);
                nm.createNotificationChannel(new NotificationChannel(CH, "Koçak Radyo", NotificationManager.IMPORTANCE_LOW));
                Item it = cur();
                Notification n = new Notification.Builder(this, CH).setSmallIcon(R.drawable.ic_launcher_mono)
                        .setContentTitle(it == null ? "Koçak Radyo" : it.title).setContentText(it == null ? "" : it.sub).setLargeIcon(art)
                        .setStyle(new Notification.MediaStyle().setMediaSession(ses.getSessionToken())).setOngoing(true)
                        .setContentIntent(ses.getController().getSessionActivity()).build();
                if (!foreground) try { startService(new Intent(this, MediaService.class)); } catch (Exception ignored) { }
                if (Build.VERSION.SDK_INT >= 29) startForeground(7, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK); else startForeground(7, n);
                foreground = true;
            } else if (foreground) {
                stopForeground(STOP_FOREGROUND_DETACH);
                foreground = false;
                if (lastState == PlaybackState.STATE_STOPPED || lastState == PlaybackState.STATE_NONE) stopSelf();
            }
        } catch (Exception ignored) { /* arka planda başlatma kısıtı: çalma yine sürer */ }
    }

    // ---------- görseller
    private void loadLogo(Item it) {
        new Thread(() -> {
            try {
                byte[] b = bytes(it.icon, 400_000);
                Bitmap logo = BitmapFactory.decodeByteArray(b, 0, b.length);
                if (logo == null || logo.getWidth() < 32) return;
                Bitmap c = cover(it, logo);
                h.post(() -> { if (cur() == it) { art = c; meta(it); } });
            } catch (Exception ignored) { }
        }, "logo").start();
    }
    private void loadThumb(Item it) {
        if (Build.VERSION.SDK_INT < 29) return;
        new Thread(() -> {
            try {
                Bitmap t = getContentResolver().loadThumbnail(Uri.parse(it.url), new Size(512, 512), null);
                h.post(() -> { if (cur() == it) { art = t; meta(it); } });
            } catch (Exception ignored) { }
        }, "kapak").start();
    }

    /** Kapak: tema renginde degrade, istasyon baş harfleri, dalga çizgileri */
    static Bitmap cover(Item it) { return cover(it, null); }
    static Bitmap cover(Item it, Bitmap logo) {
        int s = 512, col = color(it.title);
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, s, s, 0xFF141A28, 0xFF05070B, Shader.TileMode.CLAMP)); c.drawRect(0, 0, s, s, p);
        p.setShader(new RadialGradient(s * .5f, s * .42f, s * .55f, (col & 0xFFFFFF) | 0x66000000, col & 0xFFFFFF, Shader.TileMode.CLAMP)); c.drawRect(0, 0, s, s, p);
        p.setShader(null);
        // ses dalgası
        p.setStyle(Paint.Style.STROKE); p.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 24; i++) {
            float x = s * (.12f + i * .032f), hh = (float) (s * (.03 + .09 * Math.abs(Math.sin(i * 1.7 + it.title.length()))));
            p.setStrokeWidth(s * .014f); p.setColor((col & 0xFFFFFF) | 0x99000000);
            c.drawLine(x, s * .86f - hh, x, s * .86f + hh, p);
        }
        p.setStyle(Paint.Style.FILL);
        if (logo != null) {
            float r = s * .26f;
            p.setColor(0xF2FFFFFF); c.drawRoundRect(s / 2f - r, s * .42f - r, s / 2f + r, s * .42f + r, r * .3f, r * .3f, p);
            float k = Math.min(r * 1.7f / logo.getWidth(), r * 1.7f / logo.getHeight());
            float w = logo.getWidth() * k, hgt = logo.getHeight() * k;
            c.drawBitmap(logo, null, new android.graphics.RectF(s / 2f - w / 2, s * .42f - hgt / 2, s / 2f + w / 2, s * .42f + hgt / 2), new Paint(Paint.FILTER_BITMAP_FLAG));
        } else {
            p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
            p.setTextSize(s * .3f); p.setShadowLayer(s * .04f, 0, 0, col);
            c.drawText(initials(it.title), s / 2f, s * .52f, p);
            p.clearShadowLayer();
        }
        p.setColor(0xFFEAF6FF); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD)); p.setTextSize(s * .05f);
        c.drawText(it.local ? "KOÇAK MÜZİK" : "KOÇAK RADYO · CANLI", s / 2f, s * .68f, p);
        return b;
    }

    static Bitmap badge(String g, int col, int s) {
        Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new LinearGradient(0, 0, s, s, col, (col & 0xFFFFFF) | 0x77000000, Shader.TileMode.CLAMP));
        c.drawRoundRect(0, 0, s, s, s * .22f, s * .22f, p);
        p.setShader(null); p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        p.setTextSize(s * (g.length() > 2 ? .3f : .42f));
        Paint.FontMetrics fm = p.getFontMetrics();
        c.drawText(g, s / 2f, s / 2f - (fm.ascent + fm.descent) / 2, p);
        return b;
    }

    static String initials(String t) {
        StringBuilder b = new StringBuilder();
        for (String w : t.trim().split("\\s+")) {
            if (w.isEmpty() || !Character.isLetterOrDigit(w.charAt(0))) continue;
            b.append(Character.toUpperCase(w.charAt(0)));
            if (b.length() == 2) break;
        }
        return b.length() == 0 ? "♪" : b.toString();
    }

    private static final int[] PAL = {0xFFFF3D7F, 0xFF00C8FF, 0xFFFFB020, 0xFF2FD189, 0xFF8A5CFF, 0xFFFF6A2A, 0xFF3A7BFF, 0xFFE0B870};
    static int color(String t) { return PAL[Math.abs(t.hashCode()) % PAL.length]; }

    // ---------- ağ
    static String get(String u) throws Exception { return new String(bytes(u, 2_000_000), StandardCharsets.UTF_8); }
    static byte[] bytes(String u, int max) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(10000);
        c.setRequestProperty("User-Agent", "KocakDrive/2.2");
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) { o.write(buf, 0, n); if (o.size() > max) break; }
            return o.toByteArray();
        } finally { c.disconnect(); }
    }
}
