package com.kokpit.kamera;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Kimlik + şifreden kanal adı ve anahtar türetme, mesaj şifreleme.
 * İzleme sayfasındaki (izle.html) WebCrypto koduyla birebir aynı olmalı:
 *   kanal   = "uzg" + SHA-256("uzak-goz:kanal:" + id) ilk 20 hex
 *   anahtar = PBKDF2-HMAC-SHA256(şifre, "uzak-goz:anahtar:" + id, 150000) → AES-256-GCM
 *   şifreli = base64(iv[12] || şifreli metin || etiket[16])
 * Şifre hiçbir zaman ağa gönderilmez; yalnızca bu anahtarı üretmekte kullanılır.
 */
public final class Crypto {
    private Crypto() { }
    public static final int ITERATIONS = 150_000;
    private static final SecureRandom RNG = new SecureRandom();

    public static String normalizeId(String id) { return id == null ? "" : id.replaceAll("[^0-9]", ""); }

    public static String topic(String id) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(("uzak-goz:kanal:" + normalizeId(id)).getBytes(StandardCharsets.UTF_8));
            StringBuilder b = new StringBuilder("uzg");
            for (int i = 0; i < 10; i++) b.append(String.format("%02x", h[i]));
            return b.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /**
     * PBKDF2-HMAC-SHA256, şifre açıkça UTF-8 olarak. Platformun hazır PBKDF2'sine güvenmiyoruz:
     * bazı sağlayıcılar Türkçe karakterleri farklı kodlayabilir ve tarayıcıyla anahtar uyuşmaz.
     */
    public static byte[] deriveKey(String id, String password) {
        try {
            javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(password.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] salt = ("uzak-goz:anahtar:" + normalizeId(id)).getBytes(StandardCharsets.UTF_8);
            // tek blok (32 bayt = SHA-256 çıktısı): U1 = HMAC(salt || 00000001), Ui = HMAC(Ui-1)
            mac.update(salt);
            mac.update(new byte[]{0, 0, 0, 1});
            byte[] u = mac.doFinal();
            byte[] t = u.clone();
            for (int i = 1; i < ITERATIONS; i++) {
                u = mac.doFinal(u);
                for (int j = 0; j < t.length; j++) t[j] ^= u[j];
            }
            return t;
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static String encrypt(byte[] key, String plain) {
        try {
            byte[] iv = new byte[12];
            RNG.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            byte[] ct = c.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[12 + ct.length];
            System.arraycopy(iv, 0, out, 0, 12);
            System.arraycopy(ct, 0, out, 12, ct.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    /** Yanlış anahtar ya da bozuk veri → null */
    public static String decrypt(byte[] key, String b64) {
        try {
            byte[] all = Base64.getDecoder().decode(b64);
            if (all.length < 12 + 16) return null;
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, all, 0, 12));
            return new String(c.doFinal(all, 12, all.length - 12), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    /** SDP'yi küçült (ham deflate + base64): ücretsiz mesaj servisinin boyut sınırına sığsın */
    public static String pack(String s) {
        Deflater d = new Deflater(9, true);
        d.setInput(s.getBytes(StandardCharsets.UTF_8));
        d.finish();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) bo.write(buf, 0, d.deflate(buf));
        d.end();
        return Base64.getEncoder().encodeToString(bo.toByteArray());
    }

    public static String unpack(String b64) {
        try {
            Inflater in = new Inflater(true);
            in.setInput(Base64.getDecoder().decode(b64));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            while (!in.finished()) {
                int n = in.inflate(buf);
                if (n == 0 && (in.needsInput() || in.needsDictionary())) break;
                bo.write(buf, 0, n);
                if (bo.size() > 200_000) break;
            }
            in.end();
            return new String(bo.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) { return null; }
    }

    /** 9 haneli kamera kimliği */
    public static String newId() {
        int n = 100_000_000 + RNG.nextInt(900_000_000);
        return String.valueOf(n);
    }

    public static String randomId(int bytes) {
        byte[] b = new byte[bytes];
        RNG.nextBytes(b);
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(String.format("%02x", x));
        return s.toString();
    }
}
