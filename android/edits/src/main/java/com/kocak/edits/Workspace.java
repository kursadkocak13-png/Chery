package com.kocak.edits;

import android.content.Context;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Uygulamanın çalışma alanı (yalnızca uygulamanın özel klasöründe; hiçbir yere gönderilmez):
 * ses stüdyosu geçmişi (geri al / yinele), ayrılmış kanallar, kayıtlar, çözülmüş medya önbelleği.
 */
public final class Workspace {
    public static final int MAX_HISTORY = 15;

    final Context ctx;
    public final File root, hist, stems, cache, rec, tmp;
    private JSONObject state;

    public Workspace(Context c) {
        ctx = c.getApplicationContext();
        root = new File(ctx.getFilesDir(), "ws");
        hist = new File(root, "hist");
        stems = new File(root, "stems");
        cache = new File(ctx.getCacheDir(), "decoded");
        rec = new File(root, "rec");
        tmp = new File(ctx.getCacheDir(), "tmp");
        for (File f : new File[]{root, hist, stems, cache, rec, tmp}) f.mkdirs();
        state = readJson(new File(root, "studio.json"));
        if (state == null) state = new JSONObject();
    }

    // ----------------------------------------------------------------- durum
    synchronized void save() { writeJson(new File(root, "studio.json"), state); }

    public synchronized File current() {
        int i = state.optInt("pos", -1);
        if (i < 0) return null;
        File f = new File(hist, "h" + state.optJSONArray("list").optInt(i) + ".raw");
        return f.exists() ? f : null;
    }

    public synchronized int version() { return state.optInt("ver", 0); }

    public synchronized String name() { return state.optString("name", ""); }

    /** Yeni bir durum dosyası ayırır (henüz eklenmez) */
    public synchronized File newStateFile() {
        int id = state.optInt("next", 0);
        try { state.put("next", id + 1); } catch (Exception ignored) { }
        save();
        return new File(hist, "h" + id + ".raw");
    }

    /** Dosyayı yeni durum olarak ekler; ileri geçmişi siler, eski geçmişi budar */
    public synchronized void push(File f, String label, String newName) {
        try {
            int id = Integer.parseInt(f.getName().replaceAll("[^0-9]", ""));
            JSONArray list = state.optJSONArray("list");
            JSONArray labels = state.optJSONArray("labels");
            if (list == null) { list = new JSONArray(); labels = new JSONArray(); }
            int pos = state.optInt("pos", -1);
            JSONArray nl = new JSONArray(), nlab = new JSONArray();
            for (int i = 0; i <= pos && i < list.length(); i++) { nl.put(list.getInt(i)); nlab.put(labels.optString(i)); }
            for (int i = pos + 1; i < list.length(); i++) new File(hist, "h" + list.getInt(i) + ".raw").delete();
            nl.put(id); nlab.put(label);
            while (nl.length() > MAX_HISTORY) {
                new File(hist, "h" + nl.getInt(0) + ".raw").delete();
                nl.remove(0); nlab.remove(0);
            }
            state.put("list", nl).put("labels", nlab).put("pos", nl.length() - 1).put("ver", version() + 1);
            if (newName != null) state.put("name", newName);
            save();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    public synchronized boolean undo() {
        int pos = state.optInt("pos", -1);
        if (pos <= 0) return false;
        try { state.put("pos", pos - 1).put("ver", version() + 1); } catch (Exception ignored) { }
        save();
        return true;
    }

    public synchronized boolean redo() {
        int pos = state.optInt("pos", -1);
        JSONArray list = state.optJSONArray("list");
        if (list == null || pos >= list.length() - 1) return false;
        try { state.put("pos", pos + 1).put("ver", version() + 1); } catch (Exception ignored) { }
        save();
        return true;
    }

    public synchronized JSONObject info() {
        JSONObject o = new JSONObject();
        try {
            File c = current();
            JSONArray list = state.optJSONArray("list");
            int pos = state.optInt("pos", -1);
            o.put("loaded", c != null);
            o.put("name", name());
            o.put("ver", version());
            if (c != null) o.put("frames", Raw.frames(c)).put("dur", Raw.seconds(c));
            o.put("canUndo", pos > 0);
            o.put("canRedo", list != null && pos < list.length() - 1);
            JSONArray labels = state.optJSONArray("labels");
            if (labels != null && pos >= 0) o.put("last", labels.optString(pos));
        } catch (Exception ignored) { }
        return o;
    }

    public synchronized void clearStudio() {
        File[] fs = hist.listFiles();
        if (fs != null) for (File f : fs) f.delete();
        state = new JSONObject();
        save();
    }

    // ----------------------------------------------------------------- çözme önbelleği
    /** Bir uri'yi (ya da yerel ham dosya yolunu) ham dosyaya çözer; sonuç önbelleğe alınır */
    public File decoded(String uri, Codec.Progress p) throws Exception {
        if (uri.startsWith("raw:")) return new File(uri.substring(4));
        File f = new File(cache, hash(uri) + ".raw");
        if (f.exists() && f.length() > 0) return f;
        File part = new File(cache, hash(uri) + ".part");
        Codec.decodeToRaw(ctx, Uri.parse(uri), part, 0, 0, p);
        if (!part.renameTo(f)) throw new IOException("önbellek yazılamadı");
        trimCache();
        return f;
    }

    /** Önbellek 3 GB'ı aşarsa en eski dosyaları sil */
    void trimCache() {
        File[] fs = cache.listFiles();
        if (fs == null) return;
        long total = 0;
        for (File f : fs) total += f.length();
        java.util.Arrays.sort(fs, (a, b) -> Long.compare(a.lastModified(), b.lastModified()));
        for (File f : fs) {
            if (total < 3L << 30) break;
            total -= f.length();
            f.delete();
        }
    }

    static String hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < 10; i++) b.append(String.format("%02x", d[i]));
            return b.toString();
        } catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }

    // ----------------------------------------------------------------- kanallar (stem)
    public JSONObject stemsInfo() {
        JSONObject o = readJson(new File(stems, "stems.json"));
        return o == null ? new JSONObject() : o;
    }

    public void setStemsInfo(JSONObject o) { writeJson(new File(stems, "stems.json"), o); }

    // ----------------------------------------------------------------- yardımcılar
    public static JSONObject readJson(File f) {
        if (!f.exists()) return null;
        try (InputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int n = 0;
            while (n < b.length) { int k = in.read(b, n, b.length - n); if (k < 0) break; n += k; }
            return new JSONObject(new String(b, 0, n, StandardCharsets.UTF_8));
        } catch (Exception e) { return null; }
    }

    public static void writeJson(File f, JSONObject o) {
        File t = new File(f.getPath() + ".tmp");
        try (OutputStream out = new FileOutputStream(t)) {
            out.write(o.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) { return; }
        t.renameTo(f);
    }

    public void cleanTmp() {
        File[] fs = tmp.listFiles();
        if (fs != null) for (File f : fs) f.delete();
    }
}
