# Tiggo 7 2026 Comfort – Dijital Kadran ve Medya Oynatıcı

Tiggo 7 (2026, Comfort paket) için tarayıcıda çalışan dijital gösterge paneli (kadran)
ve multimedya oynatıcı arayüzü. Kurulum gerektirmez; saf HTML/CSS/JavaScript.

## Çalıştırma

`index.html` dosyasını Chrome / Edge / Firefox ile açın. İsterseniz yerel sunucuyla da açabilirsiniz:

```bash
python3 -m http.server 8000   # sonra http://localhost:8000
```

## Özellikler

**Dijital kadran (1920×720, 12.3" oranında)**
- Hız göstergesi (0–220 km/h) ve devir göstergesi (0–8000 rpm, kırmızı bölge)
- P/R/N/D vites göstergesi ve 7 ileri DCT vites numarası (D1–D7)
- ECO / NORMAL / SPORT sürüş modları (mod rengine göre kadran teması değişir)
- Yakıt ve motor hararet çubukları, menzil, ODO, TRIP, ortalama tüketim
- Sinyal, dörtlü, kısa/uzun far, emniyet kemeri, düşük yakıt, park ikaz lambaları
- Çalan parçanın adı, sanatçısı ve ilerlemesi kadranın ortasında

**Multimedya oynatıcı**
- USB / yerel dosyalardan müzik ekleme (MP3, M4A, AAC, FLAC, WAV, OGG, OPUS) veya sürükle-bırak
- Çalma listesi, oynat/duraklat, önceki/sonraki, karıştır, tekrarla (kapalı / tümü / tek parça)
- Konum çubuğu, ses seviyesi, sessiz
- 3 bantlı ekolayzır (Bas / Orta / Tiz) ve hazır ayarlar (Düz, Bas+, Vokal, Rock)
- Canlı ses spektrumu görselleştirici
- Klavye/direksiyon medya tuşları (Media Session API)
- Ses, EQ, karıştır/tekrarla ayarları tarayıcıda hatırlanır

**Sürüş simülasyonu** – Gerçek araç verisi olmadan denemek için butonlar, klavye ve demo modu.

| Tuş | İşlev |
|---|---|
| ↑ / ↓ | Gaz / fren |
| P R N D | Vites |
| ← / → | Sol / sağ sinyal |
| H | Dörtlü |
| B | Uzun far |
| M | Sürüş modu |
| S | Emniyet kemeri |
| Boşluk | Oynat / duraklat |
| , / . | Önceki / sonraki parça |

## Dosya yapısı

```
index.html       Ekran düzeni
css/style.css    Görünüm
js/vehicle.js    Araç simülasyonu (hız, devir, DCT vites, yakıt, hararet)
js/cluster.js    Kadran çizimi (canvas)
js/media.js      Medya oynatıcı, EQ, görselleştirici
js/app.js        Hepsini bağlayan ana döngü ve kontroller
```

## Gerçek araç verisine bağlama

Kadran tüm değerleri `Vehicle` nesnesinden okur (`speed`, `rpm`, `gear`, `gearNum`, `fuel`,
`coolant`, `leftSignal` …). Gerçek veri için `vehicle.update()` içindeki simülasyon yerine
bir OBD-II (ELM327 Bluetooth/Wi-Fi) adaptörü veya CAN-bus köprüsünden gelen değerleri bu
alanlara yazmanız yeterlidir.

> Not: Bu bağımsız bir hobi projesidir; üreticinin resmi yazılımı değildir. Araçtaki
> orijinal sistemlere müdahale etmeden harici bir tablet/ekran üzerinde kullanılması önerilir.
