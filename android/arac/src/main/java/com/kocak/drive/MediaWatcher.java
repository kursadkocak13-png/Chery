package com.kocak.drive;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Base64;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.List;

/** Cihazda çalan medyayı (Bluetooth ses, Spotify, YouTube Music…) izler ve kontrol eder. */
public class MediaWatcher {
    private final MainActivity a;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ComponentName listener;
    private MediaSessionManager msm;
    private MediaController controller;
    private String artKey;
    private String artData;
    private boolean started;

    private final MediaController.Callback callback = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata metadata) { push(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { pick(); push(); }
        @Override public void onSessionDestroyed() { pick(); push(); }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            controllers -> { pick(); push(); };

    MediaWatcher(MainActivity activity) {
        this.a = activity;
        this.listener = new ComponentName(activity, MediaListenerService.class);
    }

    boolean hasAccess() {
        String flat = Settings.Secure.getString(a.getContentResolver(), "enabled_notification_listeners");
        return flat != null && flat.contains(a.getPackageName());
    }

    void start() {
        if (started || !hasAccess()) { if (started) { pick(); push(); } return; }
        try {
            msm = (MediaSessionManager) a.getSystemService(Context.MEDIA_SESSION_SERVICE);
            msm.addOnActiveSessionsChangedListener(sessionsListener, listener, main);
            started = true;
            pick();
            push();
        } catch (SecurityException e) {
            started = false;
        }
    }

    void stop() {
        if (msm != null && started) msm.removeOnActiveSessionsChangedListener(sessionsListener);
        setController(null);
        started = false;
    }

    /** Çalan oturumu, yoksa en son etkin oturumu seç. */
    private void pick() {
        if (msm == null) return;
        List<MediaController> list;
        try { list = msm.getActiveSessions(listener); } catch (SecurityException e) { return; }
        MediaController best = null;
        for (MediaController c : list) {
            if (c.getPackageName().equals(a.getPackageName())) continue; // kendi WebView sesimiz
            PlaybackState st = c.getPlaybackState();
            if (st != null && st.getState() == PlaybackState.STATE_PLAYING) { best = c; break; }
            if (best == null) best = c;
        }
        if (best == null || controller == null || !best.getSessionToken().equals(controller.getSessionToken())) {
            setController(best);
        }
    }

    private void setController(MediaController c) {
        if (controller != null) controller.unregisterCallback(callback);
        controller = c;
        if (c != null) c.registerCallback(callback, main);
    }

    private void push() {
        MediaController c = controller;
        if (c == null || c.getMetadata() == null) { Hub.emit("media", "null"); return; }
        MediaMetadata md = c.getMetadata();
        PlaybackState st = c.getPlaybackState();
        try {
            JSONObject o = new JSONObject();
            String title = md.getString(MediaMetadata.METADATA_KEY_TITLE);
            String artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
            if (artist == null) artist = md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
            o.put("title", title == null ? "" : title);
            o.put("artist", artist == null ? "" : artist);
            o.put("app", appLabel(c.getPackageName()));
            boolean playing = st != null && st.getState() == PlaybackState.STATE_PLAYING;
            o.put("playing", playing);
            long dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION);
            o.put("duration", dur > 0 ? dur / 1000.0 : 0);
            if (st != null) {
                long pos = st.getPosition();
                if (playing && st.getLastPositionUpdateTime() > 0) {
                    pos += (long) ((SystemClock.elapsedRealtime() - st.getLastPositionUpdateTime()) * st.getPlaybackSpeed());
                }
                o.put("position", Math.max(0, pos) / 1000.0);
            }
            String art = art(md, title + "|" + artist);
            if (art != null) o.put("art", art);
            Hub.emit("media", o.toString());
        } catch (JSONException ignored) { }
    }

    private String art(MediaMetadata md, String key) {
        if (key.equals(artKey)) return artData;
        Bitmap bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        if (bmp == null) bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ART);
        String data = null;
        if (bmp != null) {
            Bitmap small = Bitmap.createScaledBitmap(bmp, 256, 256 * bmp.getHeight() / Math.max(1, bmp.getWidth()), true);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            small.compress(Bitmap.CompressFormat.JPEG, 80, bos);
            data = "data:image/jpeg;base64," + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        }
        artKey = key;
        artData = data;
        return data;
    }

    private String appLabel(String pkg) {
        try {
            PackageManager pm = a.getPackageManager();
            ApplicationInfo info = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(info).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return pkg;
        }
    }

    void control(String action) {
        main.post(() -> {
            if (controller == null) pick();
            MediaController c = controller;
            if (c == null) return;
            MediaController.TransportControls t = c.getTransportControls();
            switch (action) {
                case "play": t.play(); break;
                case "pause": t.pause(); break;
                case "next": t.skipToNext(); break;
                case "prev": t.skipToPrevious(); break;
                default: break;
            }
        });
    }
}
