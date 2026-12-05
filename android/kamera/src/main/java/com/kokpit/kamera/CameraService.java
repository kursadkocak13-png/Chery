package com.kokpit.kamera;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Address;
import android.location.Geocoder;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Base64;

import org.json.JSONObject;
import org.webrtc.AudioSource;
import org.webrtc.AudioTrack;
import org.webrtc.Camera2Enumerator;
import org.webrtc.CameraVideoCapturer;
import org.webrtc.DataChannel;
import org.webrtc.DefaultVideoDecoderFactory;
import org.webrtc.DefaultVideoEncoderFactory;
import org.webrtc.EglBase;
import org.webrtc.IceCandidate;
import org.webrtc.MediaConstraints;
import org.webrtc.MediaStream;
import org.webrtc.PeerConnection;
import org.webrtc.PeerConnectionFactory;
import org.webrtc.SdpObserver;
import org.webrtc.SessionDescription;
import org.webrtc.SurfaceTextureHelper;
import org.webrtc.VideoSource;
import org.webrtc.VideoTrack;
import org.webrtc.audio.JavaAudioDeviceModule;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Kamera telefonu: ön plan hizmeti olarak (ekran kapalıyken de) çalışır.
 * Buluşma kanalından gelen şifreli bağlantı isteklerine WebRTC ile yanıt verir; görüntü ve ses
 * izleyiciye doğrudan, şifreli (DTLS-SRTP) akar. Kamera ve mikrofon yalnızca biri izlerken açılır.
 */
public class CameraService extends Service implements Signal.Listener {
    static final String PREFS = "kamera";
    static final String ACTION_STOP = "com.kokpit.kamera.STOP";
    private static final String CHANNEL = "kamera";
    private static final int NOTIF_ID = 1;
    private static final int MAX_VIEWERS = 3;

    // Arayüzün okuduğu durum
    static volatile boolean running;
    static volatile boolean signalOnline;
    static volatile int viewerCount;
    static volatile String lastError = "";
    static volatile int badAttempts;

    private final ScheduledExecutorService rtc = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "rtc"));
    private final Map<String, Peer> peers = new ConcurrentHashMap<>();
    private SharedPreferences prefs;
    private Signal signal;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;

    private EglBase egl;
    private PeerConnectionFactory factory;
    private CameraVideoCapturer capturer;
    private SurfaceTextureHelper helper;
    private VideoSource videoSource;
    private VideoTrack videoTrack;
    private AudioSource audioSource;
    private AudioTrack audioTrack;
    private String facing;
    private int quality;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    @Override
    @android.annotation.SuppressLint("WakelockTimeout") // kamera açık kaldıkça süresiz; onDestroy'da bırakılır
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) { stopSelf(); return START_NOT_STICKY; }
        if (running) return START_STICKY;
        String id = prefs.getString("id", null);
        String k = prefs.getString("key", null);
        if (id == null || k == null) { lastError = "Önce şifre belirleyin."; stopSelf(); return START_NOT_STICKY; }

        try {
            if (Build.VERSION.SDK_INT >= 30) {
                int type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                if (micAllowed()) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
                if (locationAllowed()) type |= ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
                startForeground(NOTIF_ID, notification(), type);
            } else {
                startForeground(NOTIF_ID, notification());
            }
        } catch (Exception e) {
            // Android 14+: izinler eksikse ya da uygulama ön planda değilken başlatılamaz
            lastError = "Kamera hizmeti başlatılamadı: " + e.getMessage();
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        lastError = "";
        badAttempts = 0;

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "UzakGoz:kamera");
        wake.acquire();
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm != null) {
            wifi = wm.createWifiLock(Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY : WifiManager.WIFI_MODE_FULL_HIGH_PERF, "UzakGoz:wifi");
            wifi.acquire();
        }

        facing = prefs.getString("facing", "back");
        quality = prefs.getInt("quality", 720);
        rtc.execute(this::initRtc);
        signal = new Signal(prefs.getString("ntfy", "https://ntfy.sh"), id, Base64.decode(k, Base64.NO_WRAP), this);
        signal.start();
        rtc.scheduleWithFixedDelay(this::broadcastInfo, 15, 15, TimeUnit.SECONDS);
        return START_STICKY;
    }

    private boolean locationAllowed() {
        return prefs.getBoolean("location", false) && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean micAllowed() {
        return prefs.getBoolean("audio", true) && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    // ---------- Bildirim ----------
    private Notification notification() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        if (nm.getNotificationChannel(CHANNEL) == null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, CameraService.class).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE);
        String id = prefs.getString("id", "");
        String text = viewerCount > 0 ? viewerCount + " kişi izliyor" : (signalOnline ? "Hazır, izleyici bekleniyor" : "İnternete bağlanıyor…");
        if (locationAllowed()) text += " · konum paylaşılıyor";
        return new Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle("Uzak Göz açık · ID " + MainActivity.formatId(id))
                .setContentText(text)
                .setOngoing(true)
                .setContentIntent(open)
                .addAction(new Notification.Action.Builder(null, "Durdur", stop).build())
                .build();
    }

    private void updateNotification() {
        if (!running) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        try { nm.notify(NOTIF_ID, notification()); } catch (SecurityException ignored) { }
    }

    // ---------- WebRTC ----------
    private void initRtc() {
        PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(getApplicationContext()).createInitializationOptions());
        egl = EglBase.create();
        JavaAudioDeviceModule adm = JavaAudioDeviceModule.builder(getApplicationContext())
                // bebek ağlaması gibi sesleri bastırmasın
                .setUseHardwareNoiseSuppressor(false)
                .setUseHardwareAcousticEchoCanceler(false)
                .createAudioDeviceModule();
        factory = PeerConnectionFactory.builder()
                .setAudioDeviceModule(adm)
                .setVideoEncoderFactory(new DefaultVideoEncoderFactory(egl.getEglBaseContext(), true, true))
                .setVideoDecoderFactory(new DefaultVideoDecoderFactory(egl.getEglBaseContext()))
                .createPeerConnectionFactory();
        adm.release(); // fabrika kendi referansını tutar
    }

    private int[] size(int q) {
        if (q >= 1080) return new int[]{1920, 1080};
        if (q >= 720) return new int[]{1280, 720};
        return new int[]{640, 480};
    }

    private String findCamera(Camera2Enumerator en, String want) {
        String fallback = null;
        for (String n : en.getDeviceNames()) {
            if ("front".equals(want) ? en.isFrontFacing(n) : en.isBackFacing(n)) return n;
            if (fallback == null) fallback = n;
        }
        return fallback;
    }

    /** İlk izleyici gelince kamerayı ve mikrofonu aç */
    private boolean ensureMedia() {
        if (videoTrack != null) return true;
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { lastError = "Kamera izni yok."; return false; }
        Camera2Enumerator en = new Camera2Enumerator(this);
        String name = findCamera(en, facing);
        if (name == null) { lastError = "Kamera bulunamadı."; return false; }
        capturer = en.createCapturer(name, null);
        helper = SurfaceTextureHelper.create("yakalama", egl.getEglBaseContext());
        videoSource = factory.createVideoSource(false);
        capturer.initialize(helper, getApplicationContext(), videoSource.getCapturerObserver());
        int[] s = size(quality);
        capturer.startCapture(s[0], s[1], 24);
        videoTrack = factory.createVideoTrack("v0", videoSource);
        if (micAllowed()) {
            MediaConstraints mc = new MediaConstraints();
            // Uzaktan dinlemede yankı giderici gereksiz; gürültü bastırma ağlama gibi sesleri kısabilir
            mc.mandatory.add(new MediaConstraints.KeyValuePair("googEchoCancellation", "false"));
            mc.mandatory.add(new MediaConstraints.KeyValuePair("googNoiseSuppression", "false"));
            mc.mandatory.add(new MediaConstraints.KeyValuePair("googAutoGainControl", "true"));
            audioSource = factory.createAudioSource(mc);
            audioTrack = factory.createAudioTrack("a0", audioSource);
        }
        return true;
    }

    /** Son izleyici ayrılınca kamerayı ve mikrofonu kapat (pil) */
    private void releaseMediaIfIdle() {
        if (!peers.isEmpty() || videoTrack == null) return;
        try { capturer.stopCapture(); } catch (InterruptedException ignored) { }
        capturer.dispose(); capturer = null;
        videoTrack.dispose(); videoTrack = null;
        videoSource.dispose(); videoSource = null;
        helper.dispose(); helper = null;
        if (audioTrack != null) { audioTrack.dispose(); audioTrack = null; }
        if (audioSource != null) { audioSource.dispose(); audioSource = null; }
    }

    private List<PeerConnection.IceServer> iceServers() {
        List<PeerConnection.IceServer> l = new ArrayList<>();
        l.add(PeerConnection.IceServer.builder(java.util.Arrays.asList("stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302", "stun:stun.cloudflare.com:3478")).createIceServer());
        String turn = prefs.getString("turnUrl", "");
        if (!turn.isEmpty()) {
            l.add(PeerConnection.IceServer.builder(turn).setUsername(prefs.getString("turnUser", "")).setPassword(prefs.getString("turnPass", "")).createIceServer());
        }
        return l;
    }

    // ---------- Buluşma kanalı olayları ----------
    @Override public void onStatus(boolean connected) { signalOnline = connected; updateNotification(); }

    @Override public void onBadMessage() { badAttempts++; }

    @Override
    public void onOffer(String session, String sdp) {
        rtc.execute(() -> handleOffer(session, sdp));
    }

    private void handleOffer(String session, String sdp) {
        if (!running || factory == null) return;
        if (peers.size() >= MAX_VIEWERS) {
            sendError(session, "Kamera meşgul: aynı anda en fazla " + MAX_VIEWERS + " kişi izleyebilir.");
            return;
        }
        if (!ensureMedia()) { sendError(session, "Kamera açılamadı: " + lastError); return; }
        PeerConnection.RTCConfiguration cfg = new PeerConnection.RTCConfiguration(iceServers());
        cfg.sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN;
        cfg.continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY;
        Peer peer = new Peer(session);
        PeerConnection pc = factory.createPeerConnection(cfg, peer);
        if (pc == null) { sendError(session, "Bağlantı oluşturulamadı."); releaseMediaIfIdle(); return; }
        peer.pc = pc;
        peers.put(session, peer);
        pc.addTrack(videoTrack, Collections.singletonList("s0"));
        if (audioTrack != null) pc.addTrack(audioTrack, Collections.singletonList("s0"));
        pc.setRemoteDescription(new Sdp() {
            @Override public void onSetSuccess() {
                rtc.execute(() -> pc.createAnswer(new Sdp() {
                    @Override public void onCreateSuccess(SessionDescription answer) {
                        rtc.execute(() -> pc.setLocalDescription(new Sdp() {
                            @Override public void onSetSuccess() {
                                // ICE adaylarının toplanmasını bekle (en fazla 4 sn), sonra tek mesajla gönder
                                rtc.schedule(() -> sendAnswer(peer), 4, TimeUnit.SECONDS);
                            }
                            @Override public void onSetFailure(String e) { drop(peer, "Yerel SDP: " + e); }
                        }, answer));
                    }
                    @Override public void onCreateFailure(String e) { drop(peer, "Yanıt oluşturulamadı: " + e); }
                }, new MediaConstraints()));
            }
            @Override public void onSetFailure(String e) { drop(peer, "Uzak SDP: " + e); }
        }, new SessionDescription(SessionDescription.Type.OFFER, sdp));
        // 45 sn içinde bağlanmazsa bırak
        rtc.schedule(() -> { if (!peer.connected && peers.containsKey(session)) drop(peer, "zaman aşımı"); }, 45, TimeUnit.SECONDS);
    }

    private void sendAnswer(Peer p) {
        if (p.answered || p.pc == null || !peers.containsKey(p.session)) return;
        p.answered = true;
        SessionDescription d = p.pc.getLocalDescription();
        if (d == null) { drop(p, "yerel SDP yok"); return; }
        new Thread(() -> {
            try { signal.sendAnswer(p.session, d.description); }
            catch (Exception e) { lastError = "Yanıt gönderilemedi: " + e.getMessage(); rtc.execute(() -> drop(p, "gönderim")); }
        }, "yanit").start();
    }

    private void sendError(String session, String msg) {
        new Thread(() -> { try { signal.sendError(session, msg); } catch (Exception ignored) { } }, "hata").start();
    }

    private void drop(Peer p, String why) {
        rtc.execute(() -> {
            if (peers.remove(p.session) == null) return;
            if (p.dc != null) { p.dc.unregisterObserver(); p.dc.dispose(); p.dc = null; }
            if (p.pc != null) { p.pc.dispose(); p.pc = null; }
            setViewers();
            releaseMediaIfIdle();
        });
    }

    private void setViewers() {
        int n = 0;
        for (Peer p : peers.values()) if (p.connected) n++;
        viewerCount = n;
        // konum yalnızca biri izlerken alınır (pil ve gizlilik)
        if (n > 0) startLocation(); else stopLocation();
        updateNotification();
    }

    // ---------- Canlı konum ----------
    private LocationManager lm;
    private LocationListener locListener;
    private Location lastLoc;
    private String lastAddress;
    private Location lastGeocoded;
    private long lastGeocodeAt;

    private String locationState() {
        if (!prefs.getBoolean("location", false)) return "off";
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return "perm";
        LocationManager m = getSystemService(LocationManager.class);
        boolean enabled = m != null && (Build.VERSION.SDK_INT >= 28 ? m.isLocationEnabled()
                : m.isProviderEnabled(LocationManager.GPS_PROVIDER) || m.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
        if (!enabled) return "gps-off";
        return "on";
    }

    @android.annotation.SuppressLint("MissingPermission") // locationAllowed() izni kontrol eder
    private void startLocation() {
        if (locListener != null || !locationAllowed()) return;
        lm = getSystemService(LocationManager.class);
        if (lm == null) return;
        // Android 8-10'da bu arayüzün varsayılan metotları yok: hepsini açıkça yaz
        locListener = new LocationListener() {
            @Override public void onLocationChanged(Location loc) { rtc.execute(() -> onLocation(loc)); }
            @Override public void onProviderEnabled(String p) { }
            @Override public void onProviderDisabled(String p) { rtc.execute(CameraService.this::broadcastInfo); }
            @SuppressWarnings("deprecation") @Override public void onStatusChanged(String p, int st, Bundle b) { }
        };
        boolean any = false;
        for (String prov : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                if (!lm.isProviderEnabled(prov)) continue;
                lm.requestLocationUpdates(prov, 5000, 3f, locListener, Looper.getMainLooper());
                Location k = lm.getLastKnownLocation(prov);
                if (k != null && (lastLoc == null || k.getTime() > lastLoc.getTime())) lastLoc = k;
                any = true;
            } catch (Exception ignored) { }
        }
        if (!any) { stopLocation(); return; }
        if (lastLoc != null) { Location l = lastLoc; rtc.execute(() -> onLocation(l)); }
    }

    private void stopLocation() {
        if (lm != null && locListener != null) { try { lm.removeUpdates(locListener); } catch (Exception ignored) { } }
        locListener = null;
    }

    private void onLocation(Location loc) {
        // ağ konumu, daha yeni ve daha isabetli bir GPS konumunu ezmesin
        if (lastLoc != null && loc != lastLoc && loc.getTime() - lastLoc.getTime() < 10000
                && LocationManager.NETWORK_PROVIDER.equals(loc.getProvider()) && LocationManager.GPS_PROVIDER.equals(lastLoc.getProvider())
                && lastLoc.getAccuracy() < loc.getAccuracy()) return;
        lastLoc = loc;
        broadcastLocation();
        maybeGeocode(loc);
    }

    /** Adres (sokak, ilçe, il): telefonun konum servisi üzerinden, en fazla dakikada bir */
    @SuppressWarnings("deprecation")
    private void maybeGeocode(Location loc) {
        if (!Geocoder.isPresent()) return;
        long now = System.currentTimeMillis();
        if (lastGeocoded != null && loc.distanceTo(lastGeocoded) < 40 && now - lastGeocodeAt < 300000) return;
        if (now - lastGeocodeAt < 30000) return;
        lastGeocodeAt = now;
        lastGeocoded = loc;
        Geocoder g = new Geocoder(this, new java.util.Locale("tr", "TR"));
        if (Build.VERSION.SDK_INT >= 33) {
            g.getFromLocation(loc.getLatitude(), loc.getLongitude(), 1, list -> rtc.execute(() -> onAddress(list)));
        } else {
            new Thread(() -> {
                try { List<Address> list = g.getFromLocation(loc.getLatitude(), loc.getLongitude(), 1); rtc.execute(() -> onAddress(list)); }
                catch (Exception ignored) { }
            }, "adres").start();
        }
    }

    private void onAddress(List<Address> list) {
        if (list == null || list.isEmpty()) return;
        Address a = list.get(0);
        if (a.getMaxAddressLineIndex() >= 0) lastAddress = a.getAddressLine(0);
        else {
            StringBuilder b = new StringBuilder();
            for (String x : new String[]{a.getThoroughfare(), a.getSubLocality(), a.getLocality(), a.getAdminArea()}) {
                if (x != null && !x.isEmpty()) { if (b.length() > 0) b.append(", "); b.append(x); }
            }
            lastAddress = b.toString();
        }
        broadcastLocation();
    }

    private String locationJson() {
        Location l = lastLoc;
        if (l == null) return null;
        try {
            JSONObject o = new JSONObject().put("type", "loc").put("lat", l.getLatitude()).put("lon", l.getLongitude())
                    .put("acc", Math.round(l.getAccuracy())).put("t", l.getTime()).put("src", l.getProvider());
            if (l.hasSpeed()) o.put("speed", l.getSpeed());
            if (l.hasBearing()) o.put("bearing", Math.round(l.getBearing()));
            if (l.hasAltitude()) o.put("alt", Math.round(l.getAltitude()));
            if (lastAddress != null) o.put("address", lastAddress);
            return o.toString();
        } catch (Exception e) { return null; }
    }

    private void broadcastLocation() {
        String j = locationJson();
        if (j == null) return;
        for (Peer p : peers.values()) sendCtl(p, j);
    }

    // ---------- Kontrol kanalı (izleyiciden komutlar) ----------
    private void onCommand(Peer p, String text) {
        try {
            JSONObject m = new JSONObject(text);
            switch (m.optString("cmd")) {
                case "switch":
                    if (capturer != null) capturer.switchCamera(new CameraVideoCapturer.CameraSwitchHandler() {
                        @Override public void onCameraSwitchDone(boolean isFront) {
                            facing = isFront ? "front" : "back";
                            prefs.edit().putString("facing", facing).apply();
                            rtc.execute(CameraService.this::broadcastInfo);
                        }
                        @Override public void onCameraSwitchError(String e) { rtc.execute(() -> sendCtl(p, err("Kamera değiştirilemedi"))); }
                    });
                    break;
                case "quality": {
                    int h = m.optInt("h", 720);
                    quality = h >= 1080 ? 1080 : h >= 720 ? 720 : 480;
                    prefs.edit().putInt("quality", quality).apply();
                    int[] s = size(quality);
                    if (capturer != null) capturer.changeCaptureFormat(s[0], s[1], 24);
                    broadcastInfo();
                    break;
                }
                case "loc": {
                    String j = locationJson();
                    if (j != null) sendCtl(p, j);
                    break;
                }
                default:
                    sendCtl(p, info());
            }
        } catch (Exception ignored) { }
    }

    private static String err(String msg) {
        try { return new JSONObject().put("type", "error").put("msg", msg).toString(); } catch (Exception e) { return "{}"; }
    }

    private String info() {
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            JSONObject o = new JSONObject().put("type", "info").put("facing", facing).put("quality", quality)
                    .put("model", Build.MODEL).put("viewers", viewerCount).put("audio", audioTrack != null).put("loc", locationState());
            if (b != null) {
                int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                int st = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                if (level >= 0 && scale > 0) o.put("battery", Math.round(level * 100f / scale));
                o.put("charging", st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL);
            }
            return o.toString();
        } catch (Exception e) { return "{}"; }
    }

    private void broadcastInfo() {
        String i = info();
        for (Peer p : peers.values()) sendCtl(p, i);
    }

    private void sendCtl(Peer p, String text) {
        DataChannel dc = p.dc;
        if (dc == null || dc.state() != DataChannel.State.OPEN) return;
        dc.send(new DataChannel.Buffer(ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8)), false));
    }

    // ---------- Bir izleyici bağlantısı ----------
    private final class Peer implements PeerConnection.Observer {
        final String session;
        PeerConnection pc;
        DataChannel dc;
        volatile boolean connected, answered;

        Peer(String session) { this.session = session; }

        @Override public void onIceGatheringChange(PeerConnection.IceGatheringState s) {
            if (s == PeerConnection.IceGatheringState.COMPLETE) rtc.execute(() -> sendAnswer(this));
        }

        @Override public void onConnectionChange(PeerConnection.PeerConnectionState s) {
            rtc.execute(() -> {
                if (s == PeerConnection.PeerConnectionState.CONNECTED) { connected = true; setViewers(); }
                else if (s == PeerConnection.PeerConnectionState.FAILED || s == PeerConnection.PeerConnectionState.CLOSED) drop(this, s.name());
                else if (s == PeerConnection.PeerConnectionState.DISCONNECTED) {
                    rtc.schedule(() -> { if (pc != null && pc.connectionState() != PeerConnection.PeerConnectionState.CONNECTED) drop(this, "koptu"); }, 15, TimeUnit.SECONDS);
                }
            });
        }

        @Override public void onDataChannel(DataChannel channel) {
            rtc.execute(() -> {
                dc = channel;
                channel.registerObserver(new DataChannel.Observer() {
                    @Override public void onBufferedAmountChange(long l) { }
                    @Override public void onStateChange() {
                        if (channel.state() == DataChannel.State.OPEN) rtc.execute(() -> {
                            sendCtl(Peer.this, info());
                            String j = locationJson();
                            if (j != null) sendCtl(Peer.this, j);
                        });
                    }
                    @Override public void onMessage(DataChannel.Buffer buf) {
                        byte[] b = new byte[buf.data.remaining()];
                        buf.data.get(b);
                        String text = new String(b, StandardCharsets.UTF_8);
                        rtc.execute(() -> onCommand(Peer.this, text));
                    }
                });
            });
        }

        @Override public void onSignalingChange(PeerConnection.SignalingState s) { }
        @Override public void onIceConnectionChange(PeerConnection.IceConnectionState s) { }
        @Override public void onIceConnectionReceivingChange(boolean b) { }
        @Override public void onIceCandidate(IceCandidate c) { }
        @Override public void onIceCandidatesRemoved(IceCandidate[] c) { }
        @Override public void onAddStream(MediaStream s) { }
        @Override public void onRemoveStream(MediaStream s) { }
        @Override public void onRenegotiationNeeded() { }
    }

    private abstract static class Sdp implements SdpObserver {
        @Override public void onCreateSuccess(SessionDescription d) { }
        @Override public void onSetSuccess() { }
        @Override public void onCreateFailure(String e) { }
        @Override public void onSetFailure(String e) { }
    }

    // ---------- Kapanış ----------
    @Override
    public void onDestroy() {
        running = false;
        signalOnline = false;
        viewerCount = 0;
        if (signal != null) signal.stop();
        rtc.execute(() -> {
            for (Peer p : peers.values()) {
                if (p.dc != null) p.dc.dispose();
                if (p.pc != null) p.pc.dispose();
            }
            peers.clear();
            stopLocation();
            releaseMediaIfIdle();
            if (factory != null) { factory.dispose(); factory = null; }
            if (egl != null) { egl.release(); egl = null; }
        });
        rtc.shutdown();
        if (wake != null && wake.isHeld()) wake.release();
        if (wifi != null && wifi.isHeld()) wifi.release();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
