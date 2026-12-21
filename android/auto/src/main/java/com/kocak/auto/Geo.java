package com.kocak.auto;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Navigasyon çekirdeği: adres arama (OpenStreetMap Nominatim), rota (OSRM),
 * rota üzerindeki ilerleme ve Türkçe yön tarifi. (Koçak Drive'daki nav.js ile aynı mantık)
 */
final class Geo {
    private Geo() { }
    static final String UA = "KocakDriveAuto/1.0 (kisisel kullanim)";

    // ---------- yardımcılar
    static double dist(double a, double b, double c, double d) {
        double x = Math.toRadians(c - a), y = Math.toRadians(d - b);
        double h = Math.sin(x / 2) * Math.sin(x / 2) + Math.cos(Math.toRadians(a)) * Math.cos(Math.toRadians(c)) * Math.sin(y / 2) * Math.sin(y / 2);
        return 2 * 6371000 * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    static String fmtDist(double m) {
        if (m >= 10000) return Math.round(m / 1000) + " km";
        if (m >= 1000) return String.format(Locale.ROOT, "%.1f", m / 1000).replace('.', ',') + " km";
        if (m >= 100) return (Math.round(m / 10) * 10) + " m";
        return Math.round(m) + " m";
    }

    static String fmtTime(double s) {
        long m = Math.round(s / 60);
        return m >= 60 ? (m / 60) + " sa " + (m % 60) + " dk" : m + " dk";
    }

    static String get(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000); c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Accept-Language", "tr");
        int code = c.getResponseCode();
        if (code != 200) throw new IOException("Sunucu cevabı " + code);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[16384]; int n;
            while ((n = in.read(b)) > 0) o.write(b, 0, n);
            return o.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    // ---------- arama
    static final class Place {
        final String name, addr; final double lat, lon;
        Place(String name, String addr, double lat, double lon) { this.name = name; this.addr = addr; this.lat = lat; this.lon = lon; }
    }

    static List<Place> search(String q, double nearLat, double nearLon, boolean hasNear) throws Exception {
        String u = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=0&limit=8&accept-language=tr&q=" + URLEncoder.encode(q, "UTF-8");
        if (hasNear) u += String.format(Locale.ROOT, "&viewbox=%.4f,%.4f,%.4f,%.4f", nearLon - 1, nearLat + 1, nearLon + 1, nearLat - 1);
        JSONArray a = new JSONArray(get(u));
        List<Place> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            String[] parts = x.optString("display_name").split(",");
            String name = x.optString("name");
            if (name.isEmpty()) name = parts[0].trim();
            StringBuilder addr = new StringBuilder();
            for (int k = 1; k < Math.min(parts.length, 4); k++) { if (addr.length() > 0) addr.append(','); addr.append(parts[k].trim()); }
            out.add(new Place(name, addr.toString(), x.getDouble("lat"), x.getDouble("lon")));
        }
        return out;
    }

    /** Yakındaki yerler (benzinlik, otopark…): ~6 km çevrede, mesafeye göre sıralı */
    static List<Place> nearby(String kind, double lat, double lon) throws Exception {
        double dl = .055;
        String u = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=0&limit=20&bounded=1&accept-language=tr&q=" + URLEncoder.encode(kind, "UTF-8")
                + String.format(Locale.ROOT, "&viewbox=%.4f,%.4f,%.4f,%.4f", lon - dl * 1.3, lat + dl, lon + dl * 1.3, lat - dl);
        JSONArray a = new JSONArray(get(u));
        List<Place> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.getJSONObject(i);
            String[] parts = x.optString("display_name").split(",");
            String name = x.optString("name");
            if (name.isEmpty()) name = parts[0].trim();
            String addr = parts.length > 2 ? parts[1].trim() + "," + parts[2].trim() : parts.length > 1 ? parts[1].trim() : "";
            out.add(new Place(name, addr, x.getDouble("lat"), x.getDouble("lon")));
        }
        out.sort((p1, p2) -> Double.compare(dist(lat, lon, p1.lat, p1.lon), dist(lat, lon, p2.lat, p2.lon)));
        return out;
    }

    // ---------- rota
    static final class Step {
        int i; String text, name, type, mod; int exit;
        /** Android Auto manevra türü (Maneuver.TYPE_*) için ham bilgi */
    }

    static final class Route {
        Place to;
        double[] lat, lon, cum;
        List<Step> steps = new ArrayList<>();
        double dist, dur;
    }

    static Route route(double fLat, double fLon, Place to) throws Exception {
        String u = String.format(Locale.ROOT, "https://router.project-osrm.org/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true", fLon, fLat, to.lon, to.lat);
        JSONObject j = new JSONObject(get(u));
        if (!"Ok".equals(j.optString("code"))) throw new IOException("Rota bulunamadı");
        JSONObject rt = j.getJSONArray("routes").getJSONObject(0);
        JSONArray co = rt.getJSONObject("geometry").getJSONArray("coordinates");
        Route r = new Route();
        r.to = to; r.dist = rt.getDouble("distance"); r.dur = rt.getDouble("duration");
        int n = co.length();
        r.lat = new double[n]; r.lon = new double[n]; r.cum = new double[n];
        for (int i = 0; i < n; i++) {
            JSONArray c = co.getJSONArray(i);
            r.lon[i] = c.getDouble(0); r.lat[i] = c.getDouble(1);
            if (i > 0) r.cum[i] = r.cum[i - 1] + dist(r.lat[i - 1], r.lon[i - 1], r.lat[i], r.lon[i]);
        }
        JSONArray steps = rt.getJSONArray("legs").getJSONObject(0).getJSONArray("steps");
        int ci = 0;
        for (int k = 0; k < steps.length(); k++) {
            JSONObject s = steps.getJSONObject(k), m = s.getJSONObject("maneuver");
            JSONArray loc = m.getJSONArray("location");
            double la = loc.getDouble(1), lo = loc.getDouble(0);
            // manevra noktasına en yakın rota noktası (ileriye doğru arar)
            int best = ci; double bd = 1e12;
            for (int i = ci; i < Math.min(n, ci + 3000); i++) {
                double d = dist(la, lo, r.lat[i], r.lon[i]);
                if (d < bd) { bd = d; best = i; }
                if (d > bd + 2000) break;
            }
            ci = best;
            Step st = new Step();
            st.i = best; st.name = s.optString("name"); st.type = m.optString("type"); st.mod = m.optString("modifier", "straight"); st.exit = m.optInt("exit", 1);
            st.text = text(st, s.optString("ref"));
            r.steps.add(st);
        }
        return r;
    }

    private static String yon(String mod) {
        switch (mod) {
            case "left": return "sola";
            case "right": return "sağa";
            case "slight left": return "hafif sola";
            case "slight right": return "hafif sağa";
            case "sharp left": return "keskin sola";
            case "sharp right": return "keskin sağa";
            case "uturn": return "geri";
            default: return "";
        }
    }

    private static String sira(int n) {
        String[] s = {"", "birinci", "ikinci", "üçüncü", "dördüncü", "beşinci", "altıncı", "yedinci", "sekizinci"};
        return n > 0 && n < s.length ? s[n] : n + ".";
    }

    /** OSRM adımını Türkçe cümleye çevirir */
    static String text(Step st, String ref) {
        String yol = st.name.isEmpty() ? "" : " " + st.name + (ref.isEmpty() ? "" : " (" + ref + ")");
        String t = st.type, mod = st.mod;
        if (t.equals("depart")) return "Yola çıkın" + (yol.isEmpty() ? "" : "," + yol + " üzerinde ilerleyin");
        if (t.equals("arrive")) return "Varış noktasına ulaştınız";
        if (t.startsWith("roundabout") || t.startsWith("rotary")) return "Döner kavşakta " + sira(st.exit) + " çıkıştan çıkın" + (yol.isEmpty() ? "" : "," + yol);
        if (t.startsWith("exit ")) return "Kavşaktan çıkın" + (yol.isEmpty() ? "" : "," + yol);
        if (mod.equals("uturn")) return "U dönüşü yapın";
        if (t.equals("merge")) return (mod.contains("left") ? "Sola" : mod.contains("right") ? "Sağa" : "Yola") + " katılın" + (yol.isEmpty() ? "" : "," + yol);
        if (t.equals("on ramp")) return "Bağlantı yoluna " + yon(mod) + " girin" + (yol.isEmpty() ? "" : "," + yol);
        if (t.equals("off ramp")) return "Çıkıştan " + yon(mod) + " çıkın" + (yol.isEmpty() ? "" : "," + yol);
        if (t.equals("fork")) return "Yol ayrımında " + (mod.contains("left") ? "soldan" : "sağdan") + " devam edin" + (yol.isEmpty() ? "" : "," + yol);
        if (t.equals("end of road")) return "Yolun sonunda " + yon(mod) + " dönün" + (yol.isEmpty() ? "" : "," + yol);
        if (t.equals("continue") || t.equals("new name") || mod.equals("straight")) return "Düz devam edin" + (yol.isEmpty() ? "" : "," + yol);
        String y = yon(mod);
        return (y.isEmpty() ? "Devam edin" : Character.toUpperCase(y.charAt(0)) + y.substring(1) + " dönün") + (yol.isEmpty() ? "" : "," + yol + " yoluna");
    }

    // ---------- ilerleme
    static final class Progress {
        int idx, step; double off, remain, eta, toNext; boolean arrived;
        Step next, after;
    }

    static Progress progress(Route r, double lat, double lon, int hint) {
        int n = r.lat.length, from = 0, to = n;
        if (hint >= 0) { from = Math.max(0, hint - 50); to = Math.min(n, hint + 400); }
        int best = from; double bd = 1e12;
        for (int i = from; i < to; i++) { double d = dist(lat, lon, r.lat[i], r.lon[i]); if (d < bd) { bd = d; best = i; } }
        if (bd > 200 && hint >= 0) return progress(r, lat, lon, -1);   // geniş arama
        Progress p = new Progress();
        double total = r.cum[n - 1], here = r.cum[best];
        p.idx = best; p.off = bd; p.remain = Math.max(0, total - here);
        int s = -1;
        for (int k = 0; k < r.steps.size(); k++) if (r.steps.get(k).i > best + 1) { s = k; break; }
        if (s < 0) s = r.steps.size() - 1;
        p.step = s; p.next = r.steps.get(s);
        p.after = s + 1 < r.steps.size() ? r.steps.get(s + 1) : null;
        p.toNext = Math.max(0, r.cum[p.next.i] - here);
        p.eta = r.dur * (p.remain / Math.max(1, total));
        p.arrived = p.remain < 30;
        return p;
    }

}
