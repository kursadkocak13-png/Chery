# Tiggo 7 2026 Comfort – Dijital Kadran ve Multimedya

Tiggo 7 (2026, Comfort paket) için dijital gösterge paneli (kadran) ve multimedya arayüzü.
Aynı kod hem tarayıcıda hem de Android uygulaması (APK) olarak çalışır.

## Çalıştırma

**Tarayıcı:** `index.html` dosyasını Chrome / Edge ile açın (veya `python3 -m http.server 8000`).

**Android (tablet / Android multimedya ekranı):**
1. APK'yı alın:
   - GitHub'da depo → **Actions** → **Android APK** → son çalıştırma → `Tiggo7Kokpit-apk` dosyasını indirin, ya da
   - kendiniz derleyin: `cd android && ./gradlew assembleDebug` → `android/app/build/outputs/apk/debug/app-debug.apk`
2. APK'yı cihaza kopyalayıp kurun ("Bilinmeyen kaynaklar"a izin vermeniz gerekir).
3. İlk açılışta Bluetooth iznini verin.

Uygulama yatay, tam ekran açılır ve ekran kapanmaz. Android 8.0 (API 26) ve üzeri gerekir.

## Özellikler

**Dijital kadran (1920×720)**
- Hız (0–220 km/h) ve devir (0–8000 rpm) göstergesi, P/R/N/D + 7 ileri DCT vites numarası
- ECO / NORMAL / SPORT sürüş modları
- Yakıt, motor hararet, menzil, ODO, TRIP, ortalama tüketim
- Sinyal, dörtlü, far, emniyet kemeri, düşük yakıt, park ikazları
- Çalan parça / radyo istasyonu bilgisi; OBD bağlıyken **OBD** göstergesi

**Multimedya – 3 kaynak**
- **USB:** Yerel müzik dosyaları (MP3, M4A, FLAC, WAV, OGG), çalma listesi, karıştır/tekrarla,
  3 bantlı ekolayzır (Bas/Orta/Tiz + hazır ayarlar), ses görselleştirici
- **Radyo:** Türkiye'nin popüler istasyonları ve istasyon arama ([radio-browser.info](https://www.radio-browser.info)),
  favoriler (★). İnternet yayını çalınır; aracın FM tuner'ı kullanılmaz. HLS (.m3u8) yayınları
  Android'de çalışır, bazı masaüstü tarayıcılarda çalmayabilir.
- **Bluetooth:** *(yalnızca Android uygulaması)* Cihazda çalan medyayı (Bluetooth ses, Spotify,
  YouTube Music…) kapak resmiyle gösterir; oynat/duraklat/önceki/sonraki. İlk kullanımda
  "Bildirim erişimi" izni ister.

**Renk temaları:** Okyanus Mavisi, Spor Kırmızı, Zümrüt Yeşil, Amber, Ametist, Buz Beyazı.
Seçim hatırlanır; arayüz ve kadranın NORMAL mod rengi değişir.

**OBD-II gerçek araç verisi** – Bir ELM327 Bluetooth adaptörü ile:

| Okunan veri | PID |
|---|---|
| Hız | 01 0D |
| Motor devri | 01 0C |
| Soğutma suyu sıcaklığı | 01 05 |
| Yakıt seviyesi | 01 2F |
| Dış sıcaklık | 01 46 |
| Hava akışı (MAF → anlık/ortalama tüketim) | 01 10 |

- Android: klasik Bluetooth ELM327 adaptörü önce telefon/tablet ayarlarından eşleştirilir
  (PIN genelde `1234` veya `0000`), sonra Ayarlar → OBD-II listesinden seçilip **Bağlan**'a basılır.
- Tarayıcı (Chrome/Edge): BLE ELM327 adaptörleri Web Bluetooth ile bağlanır.
- Vites numarası devir/hız oranından tahmin edilir. P/R/N/D konumu, sinyal ve far bilgisi
  standart OBD-II'de bulunmadığı için manuel kalır. Aracın desteklemediği PID'ler otomatik atlanır.

**Sürüş simülasyonu** – OBD bağlı değilken butonlar, klavye ve demo modu ile denenebilir.

| Tuş | İşlev |
|---|---|
| ↑ / ↓ | Gaz / fren |
| P R N D | Vites |
| ← / → | Sol / sağ sinyal |
| H / B | Dörtlü / uzun far |
| M / S | Sürüş modu / emniyet kemeri |
| Boşluk | Oynat / duraklat |
| , / . | Önceki / sonraki |

## Seslendir – metni sese çevirme uygulaması

Ayrı bir uygulama: `seslendir/` (web) ve `android/seslendir/` (APK). Cihazın kendi ses motorunu kullanır;
ücretsizdir, Türkçe ses paketi yüklüyse internet gerekmez.

- Metni yazın, yapıştırın ya da `.txt` dosyası açın (UTF-8 ve eski Windows Türkçe kodlaması)
- Cümle cümle okur; okunan cümle ve (motor destekliyorsa) kelime vurgulanır
- Oynat / duraklat / önceki-sonraki cümle; bir cümleye dokununca oradan okur
- Ses seçimi, hız (0,5×–2×) ve ton ayarı; ayarlar ve taslak hatırlanır
- Kayıtlı metinler (en fazla 50)
- **Android:** metnin tamamını **WAV ses dosyası** olarak kaydetme; başka uygulamadan
  *Paylaş → Seslendir* ve metin seçince çıkan menüden *Seslendir*
- Türkçe ses yoksa: uygulamada **Türkçe ses paketi indir** (genelde Google Konuşma Hizmetleri)

APK: GitHub → Actions → **Android APK** → `Seslendir-apk`, ya da `cd android && ./gradlew :seslendir:assembleDebug`
→ `android/seslendir/build/outputs/apk/debug/seslendir-debug.apk`.
Tarayıcıda: `seslendir/index.html` (Chrome, Edge, Safari; Türkçe ses tarayıcıya ve işletim sistemine bağlıdır).

## Telefon teması ve duvar kağıtları

**Duvar kağıtları** – `duvar-kagitlari/jpg/` (1440×3200, 20:9 telefonlar için; diğer ekranlarda telefon kırpar).
3 tasarım (`kadran`, `gece-yolu`, `hiz`) × 6 renk (uygulamadaki temalarla aynı). Telefonda görseli açıp
*Duvar kağıdı olarak ayarla* deyin. Yeniden üretmek için: `node duvar-kagitlari/generate.js`.

**Kokpit Duvar Kağıdı** (hareketli, `android/duvar/`) – Ana ekranda kadran: ibre pil seviyesini gösterir
(%15 altında kırmızı), ortada saat ve Türkçe tarih. Kilit açılınca ibre kontak açılır gibi sona gidip geri gelir.
Yalnızca dakika veya pil değişince çizer, pili yormaz. 6 renk seçeneği vardır; Android 12 ve üzerinde
sistem renkleri (Material You) seçilen renge uyar. APK: Actions → **Android APK** → `KokpitDuvarKagidi-apk`.

## Dosya yapısı

```
index.html            Ekran düzeni
css/style.css         Görünüm
js/vehicle.js         Araç modeli (simülasyon + OBD verisi)
js/cluster.js         Kadran çizimi (canvas)
js/media.js           USB oynatıcı, ekolayzır, görselleştirici
js/radio.js           İnternet radyosu
js/bluetooth.js       Telefon / Bluetooth medyası (Android)
js/obd.js             ELM327 protokolü, Web Bluetooth ve Android bağlantısı
js/themes.js          Renk temaları
js/native.js          Android ↔ web köprüsü
js/app.js             Ana döngü ve kontroller
android/              Android uygulaması (WebView + Bluetooth OBD + medya izleyici)
seslendir/            Seslendir web arayüzü (index.html, style.css, tts.js, app.js)
android/seslendir/    Seslendir Android uygulaması (ses motoru, WAV kaydetme)
android/duvar/        Kokpit hareketli duvar kağıdı
duvar-kagitlari/      Duvar kağıdı görselleri ve üretici
```

Android derlemesi, depo kökündeki web dosyalarını otomatik olarak APK'ya kopyalar.

> Not: Bu bağımsız bir hobi projesidir; üreticinin resmi yazılımı değildir. Aracın orijinal
> sistemlerine müdahale etmez. Sürüş sırasında ekranla etkileşimi en aza indirin.
