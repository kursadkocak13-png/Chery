package com.kokpit.kamera;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Buluşma kanalı: ntfy (herkese açık yayınla/abone ol servisi) üzerinden şifreli mesajlaşma.
 * Kanal adı ve içerik şifrelidir; servis yalnızca anlamsız veri görür. Görüntü ve ses buradan geçmez
 * (WebRTC ile doğrudan cihazlar arasında akar).
 *
 * Zarf (servise giden düz JSON): {"v":1,"k":tür,"s":oturum,"d":şifreli}
 *   tür: offer (izleyici → kamera), answer / err (kamera → izleyici)
 * Şifreli içerik: {"ts":ms,"sdp":paketlenmiş SDP} veya {"ts":ms,"msg":hata}
 */
public final class Signal {

    public interface Listener {
        /** İzleyiciden bağlantı isteği (şifresi çözülmüş, zaman damgası geçerli) */
        void onOffer(String session, String sdp);
        /** Yanlış anahtarla gelen ya da bozuk mesaj */
        void onBadMessage();
        void onStatus(boolean connected);
    }

    private final String base;    // ör. https://ntfy.sh
    private final String topic;
    private final byte[] key;
    private final Listener listener;
    private volatile boolean running;
    private volatile HttpURLConnection conn;
    private Thread thread;
    private final Set<String> seen = new LinkedHashSet<>();

    public Signal(String base, String id, byte[] key, Listener listener) {
        this.base = base.replaceAll("/+$", "");
        this.topic = Crypto.topic(id);
        this.key = key;
        this.listener = listener;
    }

    public void start() {
        running = true;
        thread = new Thread(this::loop, "sinyal");
        thread.setDaemon(true);
        thread.start();
    }

    public void stop() {
        running = false;
        HttpURLConnection c = conn;
        if (c != null) c.disconnect();
        if (thread != null) thread.interrupt();
    }

    private void loop() {
        long backoff = 2000;
        while (running) {
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(base + "/" + topic + "/json").openConnection();
                conn = c;
                c.setConnectTimeout(15000);
                c.setReadTimeout(120000); // servis ~45 sn'de bir "keepalive" gönderir
                c.setRequestProperty("User-Agent", "UzakGoz/1.0");
                if (c.getResponseCode() != 200) throw new java.io.IOException("HTTP " + c.getResponseCode());
                try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    listener.onStatus(true);
                    backoff = 2000;
                    String line;
                    while (running && (line = r.readLine()) != null) handleEvent(line);
                }
            } catch (Exception e) {
                // bağlantı koptu: aşağıda yeniden dene
            }
            listener.onStatus(false);
            if (!running) break;
            try { Thread.sleep(backoff); } catch (InterruptedException e) { break; }
            backoff = Math.min(backoff * 2, 60000);
        }
    }

    void handleEvent(String line) {
        try {
            JSONObject ev = new JSONObject(line);
            if (!"message".equals(ev.optString("event"))) return;
            String body = ev.optString("message", "");
            JSONObject att = ev.optJSONObject("attachment");
            if (att != null && !body.startsWith("{")) body = fetch(att.optString("url")); // büyük mesaj eke dönüşmüşse
            handleBody(body);
        } catch (Exception ignored) { }
    }

    /** Test için de kullanılır */
    void handleBody(String body) {
        try {
            JSONObject env = new JSONObject(body);
            if (env.optInt("v") != 1 || !"offer".equals(env.optString("k"))) return; // kendi yanıtlarımız vb.
            String session = env.optString("s");
            if (session.isEmpty() || session.length() > 64) return;
            synchronized (seen) {
                if (seen.contains(session)) return;
                seen.add(session);
                if (seen.size() > 200) seen.remove(seen.iterator().next());
            }
            String plain = Crypto.decrypt(key, env.optString("d"));
            if (plain == null) { listener.onBadMessage(); return; }
            JSONObject p = new JSONObject(plain);
            long ts = p.optLong("ts");
            if (Math.abs(System.currentTimeMillis() - ts) > 120_000) return; // eski / tekrar oynatılmış mesaj
            String sdp = Crypto.unpack(p.optString("sdp"));
            if (sdp == null || !sdp.startsWith("v=0")) return;
            listener.onOffer(session, sdp);
        } catch (Exception ignored) { }
    }

    public void sendAnswer(String session, String sdp) throws Exception {
        JSONObject p = new JSONObject();
        p.put("ts", System.currentTimeMillis());
        p.put("sdp", Crypto.pack(sdp));
        publish("answer", session, p.toString());
    }

    public void sendError(String session, String msg) throws Exception {
        JSONObject p = new JSONObject();
        p.put("ts", System.currentTimeMillis());
        p.put("msg", msg);
        publish("err", session, p.toString());
    }

    private void publish(String kind, String session, String plain) throws Exception {
        JSONObject env = new JSONObject();
        env.put("v", 1);
        env.put("k", kind);
        env.put("s", session);
        env.put("d", Crypto.encrypt(key, plain));
        byte[] body = env.toString().getBytes(StandardCharsets.UTF_8);
        HttpURLConnection c = (HttpURLConnection) new URL(base + "/" + topic).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setFixedLengthStreamingMode(body.length);
        c.setRequestProperty("User-Agent", "UzakGoz/1.0");
        c.setRequestProperty("Content-Type", "text/plain; charset=utf-8");
        try (OutputStream os = c.getOutputStream()) { os.write(body); }
        int code = c.getResponseCode();
        c.disconnect();
        if (code >= 300) throw new java.io.IOException("Yayınlanamadı (HTTP " + code + ")");
    }

    private static String fetch(String url) throws Exception {
        if (url == null || !url.startsWith("https://")) return "";
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(15000);
        try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
            StringBuilder b = new StringBuilder();
            String l;
            while ((l = r.readLine()) != null && b.length() < 100_000) b.append(l);
            return b.toString();
        }
    }

    public String topic() { return topic; }
}
