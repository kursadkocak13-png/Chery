package com.kocak.auto;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * ELM327 Bluetooth OBD-II adaptörü (telefonun Bluetooth'u ile):
 * hız, devir, motor sıcaklığı, depo, dış sıcaklık ve yakıt tüketimi.
 */
@SuppressLint("MissingPermission")
final class Obd {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private final Data d;
    private volatile BluetoothSocket sock;
    private volatile boolean run;
    private Thread th;
    private String name = "";

    Obd(Data d) { this.d = d; }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) d.ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    /** Eşleşmiş cihazlar: {ad, adres} */
    List<String[]> devices() {
        List<String[]> a = new ArrayList<>();
        try {
            BluetoothAdapter ad = adapter();
            if (ad != null) for (BluetoothDevice x : ad.getBondedDevices())
                a.add(new String[]{x.getName() == null ? x.getAddress() : x.getName(), x.getAddress()});
        } catch (Exception ignored) { }
        return a;
    }

    String saved() { return d.prefs.getString("obd", ""); }
    boolean running() { return run; }

    /** Kayıtlı adaptör varsa bağlan */
    void restore() { String a = saved(); if (!a.isEmpty() && !run) connect(a); }

    synchronized void connect(String address) {
        disconnect();
        d.prefs.edit().putString("obd", address).apply();
        run = true;
        th = new Thread(() -> loop(address), "obd");
        th.start();
    }

    synchronized void forget() { d.prefs.edit().remove("obd").apply(); disconnect(); d.obdStatus("off", "", null); }

    synchronized void disconnect() {
        run = false;
        BluetoothSocket s = sock; sock = null;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
        if (th != null) th.interrupt();
    }

    private void loop(String address) {
        int fails = 0;
        while (run) {
            try { session(address); fails = 0; }
            catch (Exception e) {
                if (!run) break;
                d.obdStatus("error", name, e.getMessage() == null ? e.toString() : e.getMessage());
            }
            // kontak kapalıyken / adaptör uykudayken arada bir yeniden dene
            fails++;
            try { Thread.sleep(Math.min(30000, 3000L * fails)); } catch (InterruptedException ie) { break; }
        }
    }

    private void session(String address) throws Exception {
        BluetoothAdapter ad = adapter();
        if (ad == null) throw new IOException("Bluetooth yok");
        if (!ad.isEnabled()) throw new IOException("Bluetooth kapalı");
        BluetoothDevice dev = ad.getRemoteDevice(address);
        name = dev.getName() == null ? address : dev.getName();
        d.obdStatus("connecting", name, null);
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
            d.obdStatus("connected", name, null);
            d.wantDtc = true;   // her bağlantıda arıza kodlarını yeniden oku
            int n = 0;
            Double coolant = null, fuel = null, lph = null, amb = null;
            double iat = 25;
            boolean mafOk = true;
            while (run) {
                if (d.wantDtc || n % 900 == 450) { d.wantDtc = false; readDtc(in, out); }
                Integer sp = pid(cmd(in, out, "010D", 2000), "0D", 1);
                Integer rp = pid(cmd(in, out, "010C", 2000), "0C", 2);
                double rpm = rp == null ? 0 : rp / 4.0;
                // tüketim: hava akışı (MAF) varsa ondan, yoksa emme basıncı + hava sıcaklığından
                if (n % 2 == 0) {
                    Double maf = null;
                    if (mafOk) { Integer m = pid(cmd(in, out, "0110", 2000), "10", 2); if (m != null) maf = m / 100.0; else mafOk = false; }
                    if (maf == null) {
                        Integer map = pid(cmd(in, out, "010B", 2000), "0B", 1);
                        if (map != null) d.obdExtra(null, null, null, (double) map, null, null, null);
                        if (n % 20 == 0) { Integer t = pid(cmd(in, out, "010F", 2000), "0F", 1); if (t != null) iat = t - 40.0; }
                        // 1.6 L motor, hacimsel verim ~%85 (hız-yoğunluk yöntemi)
                        if (map != null && rpm > 0) maf = rpm / 120.0 * (map * 1000.0 * 1.598e-3 * 0.85) / (287.05 * (iat + 273.15)) * 1000.0;
                    }
                    if (maf != null) lph = maf * 3600.0 / (14.7 * 745.0);
                }
                if (n % 25 == 0) {
                    Integer c = pid(cmd(in, out, "0105", 2000), "05", 1); if (c != null) coolant = c - 40.0;
                    Integer f = pid(cmd(in, out, "012F", 2000), "2F", 1); if (f != null) fuel = f * 100.0 / 255.0;
                    Integer a = pid(cmd(in, out, "0146", 2000), "46", 1); if (a != null) amb = a - 40.0;
                }
                if (n % 4 == 1) {
                    Integer ld = pid(cmd(in, out, "0104", 2000), "04", 1);
                    Integer tp = pid(cmd(in, out, "0111", 2000), "11", 1);
                    d.obdExtra(null, ld == null ? null : ld * 100.0 / 255, tp == null ? null : tp * 100.0 / 255, null, null, null, null);
                }
                if (n % 25 == 12) {
                    Integer v = pid(cmd(in, out, "0142", 2000), "42", 2);
                    Integer br = pid(cmd(in, out, "0133", 2000), "33", 1);
                    Integer ct = pid(cmd(in, out, "013C", 2000), "3C", 2);
                    Integer st = pid(cmd(in, out, "0101", 2000), "01", 1);
                    d.obdExtra(v == null ? null : v / 1000.0, null, null, null, br == null ? null : (double) br, ct == null ? null : ct / 10.0 - 40, st);
                }
                n++;
                d.obdData(sp == null ? null : (double) sp, rp == null ? null : rpm, coolant, fuel, lph, amb);
            }
        } finally {
            try { s.close(); } catch (IOException ignored) { }
            sock = null;
        }
    }

    /** Kayıtlı arıza kodlarını okur (mod 03). Silme bilerek yok: arızayı gizlemek güvenli değil. */
    private void readDtc(InputStream in, OutputStream out) {
        try {
            String r = cmd(in, out, "03", 5000);
            d.obdDtcs(parseDtc(r));
        } catch (Exception ignored) { }
    }

    static java.util.List<String> parseDtc(String r) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (r.contains("NO DATA")) return out;
        StringBuilder hex = new StringBuilder();
        for (String line : r.split("[\\r\\n]+")) {
            String raw = line.trim();
            boolean frame = raw.matches("^[0-9A-F]:.*");          // çok çerçeveli yanıt: "0: ...", "1: ..."
            String l = (frame ? raw.substring(2) : raw).replaceAll("[^0-9A-F]", "");
            if (!frame && !raw.contains(" ") && l.length() <= 3) continue;   // "00A" gibi uzunluk satırı
            int i = hex.length() == 0 ? l.indexOf("43") : -1;
            if (i >= 0) l = l.substring(i + 2);
            else if (hex.length() == 0) continue;
            hex.append(l);
        }
        String h = hex.toString();
        // CAN: ilk bayt kod sayısı olabilir
        if (h.length() >= 2) {
            int cnt = Integer.parseInt(h.substring(0, 2), 16), end = 2 + cnt * 4;
            // geri kalanı yalnızca dolgu (00) ise ilk bayt sayıdır
            if (end <= h.length() && h.substring(end).matches("0*") && (h.length() - 2) % 4 != 0 || end == h.length()) h = h.substring(2, end);
        }
        for (int i = 0; i + 4 <= h.length(); i += 4) {
            int a = Integer.parseInt(h.substring(i, i + 2), 16), b = Integer.parseInt(h.substring(i + 2, i + 4), 16);
            if (a == 0 && b == 0) continue;
            String code = "PCBU".charAt(a >> 6) + Integer.toString((a >> 4) & 3) + Integer.toHexString(a & 15).toUpperCase(java.util.Locale.ROOT) + String.format(java.util.Locale.ROOT, "%02X", b);
            if (!out.contains(code)) out.add(code);
        }
        return out;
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
