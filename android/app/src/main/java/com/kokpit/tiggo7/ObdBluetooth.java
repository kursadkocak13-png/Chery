package com.kokpit.tiggo7;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothSocket;
import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Klasik Bluetooth (SPP) ELM327 adaptörü ile ham metin bağlantısı.
 *  ELM327 protokolü (AT komutları, PID çözümleme) JavaScript tarafında: js/obd.js */
@SuppressLint("MissingPermission")
public class ObdBluetooth {
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private final MainActivity a;
    private volatile BluetoothSocket socket;
    private volatile OutputStream out;
    private Thread thread;

    ObdBluetooth(MainActivity activity) { this.a = activity; }

    private BluetoothAdapter adapter() {
        BluetoothManager m = (BluetoothManager) a.getSystemService(Context.BLUETOOTH_SERVICE);
        return m == null ? null : m.getAdapter();
    }

    String listPairedDevices() {
        JSONArray arr = new JSONArray();
        BluetoothAdapter ad = adapter();
        if (ad == null || !a.hasBluetoothPermission()) return arr.toString();
        try {
            for (BluetoothDevice d : ad.getBondedDevices()) {
                JSONObject o = new JSONObject();
                o.put("name", d.getName() == null ? "?" : d.getName());
                o.put("address", d.getAddress());
                arr.put(o);
            }
        } catch (SecurityException | JSONException ignored) { }
        return arr.toString();
    }

    synchronized void connect(final String address) {
        disconnect();
        thread = new Thread(() -> run(address), "obd");
        thread.start();
    }

    private void state(String state, String name, String message) {
        try {
            JSONObject o = new JSONObject();
            o.put("state", state);
            if (name != null) o.put("name", name);
            if (message != null) o.put("message", message);
            a.emit("obdState", o.toString());
        } catch (JSONException ignored) { }
    }

    private void run(String address) {
        BluetoothAdapter ad = adapter();
        if (ad == null) { state("error", null, "Bu cihazda Bluetooth yok"); return; }
        if (!a.hasBluetoothPermission()) { state("error", null, "Bluetooth izni verilmedi"); return; }
        if (!ad.isEnabled()) { state("error", null, "Bluetooth kapalı"); return; }
        BluetoothSocket s = null;
        String name = address;
        try {
            BluetoothDevice dev = ad.getRemoteDevice(address);
            if (dev.getName() != null) name = dev.getName();
            state("connecting", name, null);
            ad.cancelDiscovery();
            try {
                s = dev.createRfcommSocketToServiceRecord(SPP);
                s.connect();
            } catch (IOException first) {
                // Bazı ucuz ELM327 klonları yalnızca güvensiz bağlantı kabul eder
                try { if (s != null) s.close(); } catch (IOException ignored) { }
                s = dev.createInsecureRfcommSocketToServiceRecord(SPP);
                s.connect();
            }
            socket = s;
            out = s.getOutputStream();
            state("connected", name, null);

            InputStream in = s.getInputStream();
            byte[] buf = new byte[512];
            int n;
            while ((n = in.read(buf)) > 0) {
                String chunk = new String(buf, 0, n, StandardCharsets.ISO_8859_1);
                a.emit("obdData", JSONObject.quote(chunk));
            }
            state("closed", name, null);
        } catch (Exception e) {
            if (socket == null) state("error", name, "Adaptöre bağlanılamadı (" + e.getMessage() + ")");
            else state("closed", name, null);
        } finally {
            try { if (s != null) s.close(); } catch (IOException ignored) { }
            socket = null;
            out = null;
        }
    }

    void write(String text) {
        OutputStream o = out;
        if (o == null) return;
        try {
            o.write(text.getBytes(StandardCharsets.US_ASCII));
            o.flush();
        } catch (IOException e) {
            disconnect();
        }
    }

    synchronized void disconnect() {
        BluetoothSocket s = socket;
        socket = null;
        out = null;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) { }
        }
    }
}
