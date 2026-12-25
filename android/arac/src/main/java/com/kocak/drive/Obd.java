package com.kocak.drive;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * ELM327 Bluetooth OBD-II adaptöründen gerçek devir (RPM), hız ve su sıcaklığı.
 * Adaptör yoksa gösterge devri GPS hızından tahmin eder (JS tarafı).
 * Olay: obd {state, name, msg, rpm, speed, coolant}
 */
@SuppressLint("MissingPermission")
final class Obd {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    static volatile double kmh = -1;
    private final Context ctx;
    private final SharedPreferences prefs;
    private volatile BluetoothSocket sock;
    private volatile boolean run;
    private Thread th;
    private String name;

    Obd(Context c) { ctx = c; prefs = c.getSharedPreferences("drive", Context.MODE_PRIVATE); }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    String devices() {
        JSONArray a = new JSONArray();
        try {
            BluetoothAdapter ad = adapter();
            if (ad != null) for (BluetoothDevice d : ad.getBondedDevices())
                a.put(new JSONObject().put("name", d.getName() == null ? d.getAddress() : d.getName()).put("address", d.getAddress()));
        } catch (Exception ignored) { }
        return a.toString();
    }

    String saved() { return prefs.getString("obd", ""); }

    /** Kayıtlı adaptöre otomatik bağlan (uygulama açılışında) */
    void restore() { String a = saved(); if (!a.isEmpty()) connect(a); }

    synchronized void connect(String address) {
        disconnect();
        prefs.edit().putString("obd", address).apply();
        run = true;
        th = new Thread(() -> loop(address), "obd");
        th.start();
    }

    synchronized void forget() { prefs.edit().remove("obd").apply(); disconnect(); }

    synchronized void disconnect() {
        run = false;
        BluetoothSocket s = sock; sock = null;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
        if (th != null) th.interrupt();
        kmh = -1;
    }

    private void state(String st, String msg) {
        try { Hub.emit("obd", new JSONObject().put("state", st).put("name", name).put("msg", msg).toString()); } catch (Exception ignored) { }
    }

    private void loop(String address) {
        int fails = 0;
        while (run) {
            try {
                session(address);
                fails = 0;
            } catch (Exception e) {
                kmh = -1;
                if (!run) break;
                state("error", e.getMessage() == null ? e.toString() : e.getMessage());
            }
            // kontak kapandığında / adaptör uykudayken arada bir yeniden dene
            fails++;
            try { Thread.sleep(Math.min(30000, 3000L * fails)); } catch (InterruptedException ie) { break; }
        }
        state("off", null);
    }

    private void session(String address) throws Exception {
        BluetoothAdapter ad = adapter();
        if (ad == null) throw new IOException("Bluetooth yok");
        if (!ad.isEnabled()) throw new IOException("Bluetooth kapalı");
        BluetoothDevice dev = ad.getRemoteDevice(address);
        name = dev.getName() == null ? address : dev.getName();
        state("connecting", null);
        try { ad.cancelDiscovery(); } catch (Exception ignored) { }
        BluetoothSocket s;
        try { s = dev.createRfcommSocketToServiceRecord(SPP); s.connect(); }
        catch (IOException first) { s = dev.createInsecureRfcommSocketToServiceRecord(SPP); s.connect(); }  // ucuz klonlar
        sock = s;
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        try {
            for (String c : new String[]{"ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATAT1", "ATSP0"}) cmd(in, out, c, c.equals("ATZ") ? 5000 : 2500);
            String r = cmd(in, out, "0100", 12000);
            if (r.contains("UNABLE") || r.contains("ERROR")) throw new IOException("Araç cevap vermedi (kontak açık mı?)");
            state("connected", null);
            int n = 0;
            Double coolant = null, fuel = null, lph = null, iat = 25.0, amb = null;
            boolean mafOk = true;
            while (run) {
                Integer sp = pid(cmd(in, out, "010D", 2000), "0D", 1);
                Integer rp = pid(cmd(in, out, "010C", 2000), "0C", 2);
                double rpm = rp == null ? 0 : rp / 4.0;
                // yakıt tüketimi: hava akışı (MAF) varsa ondan, yoksa emme basıncı + hava sıcaklığından (hız-yoğunluk yöntemi)
                if (n % 2 == 0) {
                    Double maf = null;
                    if (mafOk) { Integer m = pid(cmd(in, out, "0110", 2000), "10", 2); if (m != null) maf = m / 100.0; else mafOk = false; }
                    if (maf == null) {
                        Integer map = pid(cmd(in, out, "010B", 2000), "0B", 1);
                        if (n % 20 == 0) { Integer t = pid(cmd(in, out, "010F", 2000), "0F", 1); if (t != null) iat = t - 40.0; }
                        // 1.6 L motor, hacimsel verim ~%85; turbo basıncı MAP'e yansır
                        if (map != null && rpm > 0) maf = rpm / 120.0 * (map * 1000.0 * 1.598e-3 * 0.85) / (287.05 * (iat + 273.15)) * 1000.0;
                    }
                    if (maf != null) lph = maf * 3600.0 / (14.7 * 745.0);
                }
                if (n % 25 == 0) {
                    Integer c = pid(cmd(in, out, "0105", 2000), "05", 1); if (c != null) coolant = c - 40.0;
                    Integer f = pid(cmd(in, out, "012F", 2000), "2F", 1); if (f != null) fuel = f * 100.0 / 255.0;
                    Integer a = pid(cmd(in, out, "0146", 2000), "46", 1); if (a != null) amb = a - 40.0;
                }
                n++;
                if (sp != null) kmh = sp;
                JSONObject o = new JSONObject().put("state", "data").put("name", name);
                if (sp != null) o.put("speed", sp);
                if (rp != null) o.put("rpm", rpm);
                if (coolant != null) o.put("coolant", coolant);
                if (fuel != null) o.put("fuel", Math.round(fuel * 10) / 10.0);
                if (lph != null) o.put("lph", Math.round(lph * 100) / 100.0);
                if (amb != null) o.put("ambient", amb);
                Hub.emit("obd", o.toString());
            }
        } finally {
            kmh = -1;
            try { s.close(); } catch (IOException ignored) { }
            sock = null;
        }
    }

    /** Komutu gönderip '>' istemine kadar okur */
    private static String cmd(InputStream in, OutputStream out, String c, long timeout) throws IOException {
        out.write((c + "\r").getBytes(StandardCharsets.US_ASCII));
        out.flush();
        StringBuilder sb = new StringBuilder();
        long end = System.currentTimeMillis() + timeout;
        while (System.currentTimeMillis() < end) {
            if (in.available() > 0) {
                int b = in.read();
                if (b < 0) throw new IOException("Bağlantı kapandı");
                if (b == '>') return sb.toString().toUpperCase(java.util.Locale.ROOT);
                sb.append((char) b);
            } else {
                try { Thread.sleep(8); } catch (InterruptedException e) { throw new IOException("durdu"); }
            }
        }
        if (sb.length() == 0) throw new IOException("Adaptör cevap vermiyor");
        return sb.toString().toUpperCase(java.util.Locale.ROOT);
    }

    /** "410C1AF8" → ham değer */
    private static Integer pid(String r, String p, int bytes) {
        for (String line : r.split("[\\r\\n]+")) {
            String l = line.replaceAll("[^0-9A-F]", "");
            int i = l.indexOf("41" + p);
            if (i < 0 || l.length() < i + 4 + bytes * 2) continue;
            int v = 0;
            for (int k = 0; k < bytes; k++) v = v * 256 + Integer.parseInt(l.substring(i + 4 + k * 2, i + 6 + k * 2), 16);
            return v;
        }
        return null;
    }
}
