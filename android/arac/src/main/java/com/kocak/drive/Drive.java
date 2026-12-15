package com.kocak.drive;

import android.annotation.SuppressLint;
import android.content.Context;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

/** GPS ile hız, yön ve konum. Hız göstergeye ve "sürüşte video kapalı" kilidine gider. */
final class Drive implements LocationListener {
    private final LocationManager lm;
    private final Handler h = new Handler(Looper.getMainLooper());
    private long lastFix;
    private double speed, heading, lat, lon, acc;
    private boolean on;
    /** Son bilinen GPS hızı (km/s), bilinmiyorsa -1: tam ekran video kilidi kullanır */
    static volatile double kmh = -1;
    private final Runnable stale = new Runnable() {
        @Override public void run() {
            // 4 sn boyunca konum gelmezse (tünel, kapalı otopark) hız bilinmiyor say
            if (on && System.currentTimeMillis() - lastFix > 4000) push(false);
            h.postDelayed(this, 1000);
        }
    };

    Drive(Context c) { lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE); }

    @SuppressLint("MissingPermission")
    void start() {
        if (on || lm == null) return;
        try {
            if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500, 0, this, Looper.getMainLooper());
            if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 2000, 0, this, Looper.getMainLooper());
            Location l = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            if (l == null) l = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (l != null) { lat = l.getLatitude(); lon = l.getLongitude(); acc = l.getAccuracy(); }
            on = true;
            h.removeCallbacks(stale);
            h.post(stale);
            push(false);
        } catch (SecurityException | IllegalArgumentException e) { on = false; }
    }

    void stop() { if (lm != null) lm.removeUpdates(this); on = false; h.removeCallbacks(stale); }

    @Override
    public void onLocationChanged(Location l) {
        boolean gps = LocationManager.GPS_PROVIDER.equals(l.getProvider());
        lat = l.getLatitude(); lon = l.getLongitude(); acc = l.getAccuracy();
        if (gps) {
            lastFix = System.currentTimeMillis();
            speed = l.hasSpeed() ? l.getSpeed() * 3.6 : speed;
            if (l.hasBearing() && speed > 3) heading = l.getBearing();
        }
        push(gps);
    }

    private void push(boolean fresh) {
        try {
            boolean known = System.currentTimeMillis() - lastFix < 4000;
            kmh = known ? speed : -1;
            JSONObject o = new JSONObject().put("speed", known ? Math.round(speed * 10) / 10.0 : -1).put("heading", heading)
                    .put("lat", lat).put("lon", lon).put("acc", acc).put("gps", known).put("t", System.currentTimeMillis());
            Hub.emit("drive", o.toString());
        } catch (Exception ignored) { }
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }
}
