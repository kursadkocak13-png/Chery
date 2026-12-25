package com.kocak.auto;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Looper;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Canlı sürüş verisi (tek nesne): telefon GPS'i + ELM327 OBD adaptörü.
 * Android Auto ekranı (Renderer) ve telefon ayar ekranı buradan okur.
 */
final class Data implements LocationListener {
    private static Data inst;
    static synchronized Data get(Context c) { if (inst == null) inst = new Data(c.getApplicationContext()); return inst; }

    interface Listener { void changed(); }
    private final CopyOnWriteArrayList<Listener> ls = new CopyOnWriteArrayList<>();
    void listen(Listener l) { ls.addIfAbsent(l); }
    void unlisten(Listener l) { ls.remove(l); }
    void fire() { for (Listener l : ls) l.changed(); }

    final android.bluetooth.BluetoothManager bt;   // OBD için; bağlam tutulmaz
    final SharedPreferences prefs;
    final Obd obd;
    private final LocationManager lm;
    private boolean locOn;

    // GPS
    volatile double gpsKmh = -1, heading, lat, lon;
    volatile boolean hasFix, hasPos;
    volatile long lastFix;
    // OBD
    volatile double obdRpm = -1, obdKmh = -1, coolant = Double.NaN, fuel = Double.NaN, lph = Double.NaN, ambient = Double.NaN;
    volatile long obdT;
    volatile String obdState = "off", obdName = "", obdMsg = "";
    // yolculuk
    volatile double tripKm, liters, obdKm;
    private long lastT;
    double accel;

    private Data(Context c) {
        bt = (android.bluetooth.BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        prefs = c.getSharedPreferences("auto", Context.MODE_PRIVATE);
        lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        obd = new Obd(this);
    }

    // ---------- ayarlar
    String theme() { return prefs.getString("theme", "neon"); }
    String mode() { return prefs.getString("mode", "normal"); }
    boolean voice() { return prefs.getBoolean("voice", true); }
    void set(String k, String v) { prefs.edit().putString(k, v).apply(); fire(); }
    void setVoice(boolean v) { prefs.edit().putBoolean("voice", v).apply(); fire(); }
    /** Hız uyarısı sınırı (0 = kapalı) */
    int limitSetting() { return prefs.getInt("limit", 120); }
    double limit() { int l = limitSetting(); return l <= 0 ? 9999 : l; }
    void setLimit(int l) { prefs.edit().putInt("limit", l).apply(); fire(); }
    /** Yolculuk sayaçlarını sıfırla */
    void resetTrip() { tripKm = 0; liters = 0; obdKm = 0; fire(); }

    // ---------- konum
    @SuppressLint("MissingPermission")
    synchronized boolean startLocation() {
        if (locOn || lm == null) return locOn;
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0, this, Looper.getMainLooper());
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 3000, 0, this, Looper.getMainLooper());
            Location l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l == null) l = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (l != null) { lat = l.getLatitude(); lon = l.getLongitude(); hasPos = true; }
            locOn = true;
        } catch (SecurityException | IllegalArgumentException e) { locOn = false; }
        return locOn;
    }

    synchronized void stopLocation() { if (lm != null) lm.removeUpdates(this); locOn = false; }

    @Override
    public void onLocationChanged(Location l) {
        lat = l.getLatitude(); lon = l.getLongitude(); hasPos = true;
        if (LocationManager.GPS_PROVIDER.equals(l.getProvider())) {
            long now = System.currentTimeMillis();
            double v = l.hasSpeed() ? l.getSpeed() * 3.6 : gpsKmh;
            if (lastT > 0 && v >= 0) {
                double dt = (now - lastT) / 1000.0;
                if (!obdFresh()) tripKm += v * dt / 3600;
                if (gpsKmh >= 0 && dt > 0.1) accel = accel * .6 + .4 * ((v - gpsKmh) / 3.6 / dt);
            }
            lastT = now; lastFix = now; gpsKmh = v; hasFix = true;
            if (l.hasBearing() && v > 3) heading = l.getBearing();
        }
        fire();
    }
    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }

    // ---------- OBD'den gelen veri (arka plan iş parçacığı)
    void obdData(Double kmh, Double rpm, Double cool, Double fu, Double lh, Double amb) {
        long now = System.currentTimeMillis();
        double dt = obdT > 0 ? Math.min(2, (now - obdT) / 1000.0) : 0;
        obdT = now;
        if (kmh != null) { obdKmh = kmh; obdKm += kmh * dt / 3600; tripKm += kmh * dt / 3600; }
        if (rpm != null) obdRpm = rpm;
        if (cool != null) coolant = cool;
        if (fu != null) fuel = fu;
        if (lh != null) { lph = lh; liters += lh * dt / 3600; }
        if (amb != null) ambient = amb;
        obdState = "data";
        fire();
    }
    // ---------- ek motor verileri (OBDb listesine göre Tiggo 7 motor beyninin desteklediği PID'ler)
    volatile double volt = Double.NaN, load = Double.NaN, throttle = Double.NaN, mapKpa = Double.NaN, baro = Double.NaN, cat = Double.NaN;
    volatile boolean mil; volatile int dtcCount = -1; volatile long extraT;
    volatile java.util.List<String> dtcs = null; volatile long dtcT; volatile boolean wantDtc = true;
    void obdExtra(Double v, Double ld, Double tp, Double mp, Double br, Double ct, Integer milDtc) {
        if (v != null) volt = v;
        if (ld != null) load = ld;
        if (tp != null) throttle = tp;
        if (mp != null) mapKpa = mp;
        if (br != null) baro = br;
        if (ct != null) cat = ct;
        if (milDtc != null) { mil = (milDtc & 0x80) != 0; dtcCount = milDtc & 0x7F; }
        extraT = System.currentTimeMillis();
    }
    void obdDtcs(java.util.List<String> l) { dtcs = l; dtcT = System.currentTimeMillis(); fire(); }
    /** Turbo basıncı (bar, atmosfer üstü); bilinmiyorsa NaN */
    double boost() {
        if (!obdFresh() || Double.isNaN(mapKpa)) return Double.NaN;
        double b = Double.isNaN(baro) ? 101.3 : baro;
        return (mapKpa - b) / 100.0;
    }
    /** Motor çalışırken akü/şarj voltajı düşükse uyarı */
    boolean lowVolt() { return obdFresh() && !Double.isNaN(volt) && (obdRpm > 500 ? volt < 13.0 : volt < 11.8); }

    void obdStatus(String st, String name, String msg) { obdState = st; if (name != null) obdName = name; obdMsg = msg == null ? "" : msg; fire(); }

    boolean obdFresh() { return System.currentTimeMillis() - obdT < 3000; }
    boolean gpsFresh() { return System.currentTimeMillis() - lastFix < 4000; }

    /** Gösterilecek hız: OBD varsa ondan, yoksa GPS'ten; bilinmiyorsa -1 */
    double speed() { if (obdFresh() && obdKmh >= 0) return obdKmh; return gpsFresh() ? gpsKmh : -1; }
    double accel() { return accel; }

    // ---------- tahmini devir (7 ileri çift kavramalı şanzıman varsayımı)
    private static final double[] KMH_PER_1000 = {7.5, 13, 20, 28, 36, 44, 52};
    private int gear = 1;
    /** Vites: gerçek devir varsa hız/devir oranından en yakın vites, yoksa tahmin */
    int gear() {
        if (rpmReal()) {
            double v = speed();
            if (v < 3 || obdRpm < 500) return 0;
            double ratio = v / (obdRpm / 1000); int best = 1; double bd = 1e9;
            for (int i = 0; i < KMH_PER_1000.length; i++) { double e = Math.abs(KMH_PER_1000[i] - ratio); if (e < bd) { bd = e; best = i + 1; } }
            return best;
        }
        return speed() < 3 ? 0 : gear;
    }
    boolean rpmReal() { return obdFresh() && obdRpm >= 0; }
    double rpm() {
        if (rpmReal()) return obdRpm;
        double v = speed();
        if (v < 0) return 0;
        if (v < 3) { gear = 1; return 850; }
        String m = mode();
        boolean sp = m.equals("sport"), eco = m.equals("eco");
        double up = accel > .4 || sp ? (sp ? 4200 : 3000) : (eco ? 1800 : 2100), down = sp ? 2400 : eco ? 1150 : 1300;
        double r = v / KMH_PER_1000[gear - 1] * 1000;
        while (r > up && gear < 7) { gear++; r = v / KMH_PER_1000[gear - 1] * 1000; }
        while (r < down && gear > 1) { gear--; r = v / KMH_PER_1000[gear - 1] * 1000; }
        return Math.max(900, r + Math.max(0, accel) * 400);
    }

    // ---------- yakıt
    static final double TANK_L = 51;   // Tiggo 7 deposu
    /** anlık tüketim: L/100 km (hız > 8) veya L/sa; bilinmiyorsa NaN */
    double consumption() {
        if (Double.isNaN(lph) || !obdFresh()) return Double.NaN;
        double v = speed();
        return v > 8 ? Math.min(40, lph / v * 100) : lph;
    }
    String consUnit() { return speed() > 8 ? "L/100 km" : "L/sa"; }
    double avgL100() { return obdKm > 2 && liters > 0 ? liters / obdKm * 100 : Double.NaN; }
    double range() {
        if (Double.isNaN(fuel)) return Double.NaN;
        double avg = avgL100();
        return fuel / 100 * TANK_L / (Double.isNaN(avg) ? 7.8 : avg) * 100;
    }
}
