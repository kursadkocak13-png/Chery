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
```

Android derlemesi, depo kökündeki web dosyalarını otomatik olarak APK'ya kopyalar.

> Not: Bu bağımsız bir hobi projesidir; üreticinin resmi yazılımı değildir. Aracın orijinal
> sistemlerine müdahale etmez. Sürüş sırasında ekranla etkileşimi en aza indirin.
