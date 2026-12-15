package com.kokpit.tiggo7;

import android.content.Intent;
import android.provider.Settings;
import android.webkit.JavascriptInterface;

/** JavaScript'ten `window.Android.*` olarak çağrılan yöntemler. (js/native.js) */
public class WebBridge {
    private final MainActivity a;

    WebBridge(MainActivity activity) { this.a = activity; }

    // ---------- OBD-II ----------
    @JavascriptInterface public String obdListDevices() { return a.obd.listPairedDevices(); }
    @JavascriptInterface public void obdConnect(String address) { a.obd.connect(address); }
    @JavascriptInterface public void obdWrite(String text) { a.obd.write(text); }
    @JavascriptInterface public void obdDisconnect() { a.obd.disconnect(); }

    @JavascriptInterface public void requestBluetooth() {
        a.runOnUiThread(() -> {
            if (!a.hasBluetoothPermission()) a.requestBluetoothPermission();
            else openBluetoothSettings();
        });
    }

    @JavascriptInterface public void openBluetoothSettings() {
        a.runOnUiThread(() -> a.startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
    }

    // ---------- Telefon / Bluetooth medyası ----------
    @JavascriptInterface public boolean mediaHasAccess() { return a.media.hasAccess(); }

    @JavascriptInterface public void mediaRequestAccess() {
        a.runOnUiThread(() -> a.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
    }

    @JavascriptInterface public void mediaControl(String action) { a.media.control(action); }
}
