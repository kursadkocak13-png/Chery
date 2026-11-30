package com.kokpit.seslendir;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

/** JavaScript'ten `window.Android.*` olarak çağrılan yöntemler (seslendir/tts.js, app.js). */
public class WebBridge {
    private final MainActivity a;

    WebBridge(MainActivity activity) { this.a = activity; }

    @JavascriptInterface public String ttsState() { return a.speaker.state(); }

    @JavascriptInterface public void ttsSpeak(String id, String text, float rate, float pitch, String voice) {
        a.speaker.speak(id, text, rate, pitch, voice);
    }

    @JavascriptInterface public void ttsStop() { a.speaker.stop(); }

    @JavascriptInterface public void ttsExport(String chunksJson, float rate, float pitch, String voice) {
        a.speaker.export(chunksJson, rate, pitch, voice);
    }

    @JavascriptInterface public void ttsOpenSettings() { a.openSettings("com.android.settings.TTS_SETTINGS"); }

    @JavascriptInterface public void ttsInstallData() { a.openSettings(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA); }

    @JavascriptInterface public String takeSharedText() { return a.takeSharedText(); }

    /** Panodaki metin (JSON dizgesi) veya null */
    @JavascriptInterface public String clipboardText() {
        final String[] out = {null};
        final Object lock = new Object();
        // Pano yalnızca ana iş parçacığından güvenle okunur
        a.runOnUiThread(() -> {
            try {
                ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                ClipData clip = cm == null ? null : cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence t = clip.getItemAt(0).coerceToText(a);
                    out[0] = t == null ? "" : t.toString();
                } else {
                    out[0] = "";
                }
            } catch (Exception ignored) { }
            synchronized (lock) { lock.notifyAll(); }
        });
        synchronized (lock) {
            try { if (out[0] == null) lock.wait(1500); } catch (InterruptedException ignored) { }
        }
        return out[0] == null ? "null" : JSONObject.quote(out[0]);
    }
}
