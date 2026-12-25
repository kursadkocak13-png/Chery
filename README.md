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

Ayrı bir uygulama: `seslendir/` (web) ve `android/seslendir/` (APK). İki ses motoru vardır:

- **Yapay zekâ sesi (varsayılan, çok doğal):** Microsoft Azure, Google Cloud, ElevenLabs veya OpenAI.
  Kendi API anahtarınızla çalışır; anahtar yalnızca cihazda saklanır, kullanım o servisteki hesabınızdan düşer.
  Türkçe için önerilen: **Azure** (Emel, Ahmet; ücretsiz katmanda aylık kota) ya da **Google Chirp3-HD** sesleri.
  En doğal ses otomatik seçilir; robotik "Standard" sesler sona iner ve işaretlenir.
  Azure'da duygu/tarz (destekleyen seslerde), OpenAI'de yazıyla tarif edilen konuşma tarzı.
  Aynı cümleyi tekrar dinlemek yeni istek göndermez (kota harcamaz); sıradaki cümleler önceden hazırlanır.
- **Cihaz sesi:** telefonun/tarayıcının kendi motoru; ücretsiz ve internetsiz ama daha robotik.

Özellikler:

- Metni yazın, yapıştırın ya da **PDF, Word (.docx), .txt** açın; **web sayfası** adresinden metni alın
  (web sayfası Android uygulamasında çalışır; tarayıcılar başka sitelerin okunmasını engeller)
- **Duraklama:** metne `[ara 1,5 sn]` yazın veya *+ Duraklama* düğmesini kullanın
- **Telaffuz sözlüğü:** "TL" → "Türk lirası" gibi okunuş kuralları (tüm motorlarda)
- Cümle cümle okur; okunan cümle ve kelime vurgulanır; bir cümleye dokununca oradan okur
- Ses seçimi, hız ve ton; ayarlar, anahtarlar ve taslak hatırlanır; kayıtlı metinler (en fazla 50)
- **Ses dosyası:** yapay zekâ sesiyle **MP3** (tarayıcıda ve Android'de), cihaz sesiyle **WAV** (Android)
- **Android:** *Paylaş → Seslendir* ve metin seçince çıkan menüden *Seslendir*
- Cihazda Türkçe ses yoksa: **Türkçe ses paketi indir** (genelde Google Konuşma Hizmetleri)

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

## Liman Şehri – açık dünya oyunu (Android)

Özgün, low-poly 3D bir açık dünya sürüş ve kovalamaca oyunu: `sehir/` (oyun) ve `android/sehir/` (APK).
Telefonda tam ekran ve yatay çalışır; tarayıcıda da oynanır (`sehir/index.html`).

- 9×9 bloklu şehir: gökdelenler, parklar, sokak lambaları; gece-gündüz döngüsü (gece pencereler yanar)
- Yürüme, koşma, yumruk; her araca binme (sürücülü araçları da), 5 araç tipi, arcade sürüş, el freniyle drift
- Trafik ve yayalar; çarpışma, hasar, duman ve patlama
- **Aranma seviyesi (1–5 yıldız):** polis kovalamacası, 3 yıldızdan sonra helikopter; gözden kaybolunca
  yıldızlar söner. Polis dibindeyken durursan yakalanırsın; canın biterse hastanede uyanırsın
- **Boyahane (B):** aracı tamir eder, boyar ve polisin izini siler
- **Görevler:** Kemal (teslimat), Selin (sokak yarışı), Dayı (polisi atlat / araç çal) – her seferinde zorlaşır;
  taksideyken korna ile **taksicilik**; GPS rotalı mini harita, toplanabilir para ve sağlık
- Dokunmatik joystick ve düğmeler (Gaz, Fren, El freni, Korna, Bin/İn, Vur, Koş); klavye + fare
- Grafik kalitesi (Düşük/Yüksek), ses açma/kapama; ilerleme cihazda kaydedilir
- Sesler Web Audio ile üretilir (motor, siren, çarpma, korna); Android'de çarpmada titreşim

APK: GitHub → Actions → **Android APK** → `LimanSehri-apk`, ya da `cd android && ./gradlew :sehir:assembleDebug`
→ `android/sehir/build/outputs/apk/debug/sehir-debug.apk`.

## Borsa Asistanı – BIST hisseleri için strateji testi ve işlem günlüğü

`borsa/` (web) ve `android/borsa/` (APK). Eğitim amaçlıdır, yatırım tavsiyesi değildir.

- **Analiz:** hisse kodu (ör. THYAO) → Yahoo Finance'ten günlük veri (Android uygulamasında; tarayıcıda CSV içe aktarın:
  TradingView ve Investing.com biçimleri desteklenir). Mum grafiği (EMA20/50/200, alım-satım işaretleri),
  bugünkü durum (Kurulum / Pozisyonda / Takipte / Trend / Uzak dur), kurulumda giriş-stop-hedef-lot planı.
- **Strateji – trendde geri çekilme:** fiyat EMA200 üstünde ve yükselirken EMA20'ye geri çekilir, yükselen mumla
  dönünce ertesi açılışta alınır; stop son dibin altı (1–2,5 ATR); yarısı 2R'de satılır, stop başa başa çekilir,
  kalanı kapanış EMA20 altına inince satılır. Tüm parametreler ayarlanabilir.
- **Geriye dönük test:** işlem başına sabit risk (%1), komisyon dahil; kazanma oranı, ortalama R, kâr faktörü,
  en büyük düşüş, al-tut karşılaştırması, sermaye eğrisi, işlem listesi ve sonucun yorumu. Geleceği görmeden
  (ertesi gün açılışta giriş) hesaplanır.
- **Tarama:** izleme listesindeki (varsayılan BIST 30) hisselerde bugünkü kurulumlar ve 5 yıllık test sonucu.
- **Hesapla:** sermaye, risk %, giriş ve stop → lot, pozisyon tutarı, 1R/2R/3R hedefler.
- **Günlük:** işlemleri kaydet, kapat; kazanma oranı, ortalama R, açık risk; CSV olarak dışa aktar.

APK: GitHub → Actions → **Android APK** → `BorsaAsistani-apk`, ya da `cd android && ./gradlew :borsa:assembleDebug`.

## İçerik Koçu – Instagram ve YouTube için yapay zekâ koçu

`koc/` (web) ve `android/koc/` (APK). Yapay zekâ: Claude (`claude-opus-5-5`), resmi Anthropic SDK'si
(`@anthropic-ai/sdk`, tarayıcı için `koc/js/vendor/anthropic-kit.js` olarak paketlendi). Kullanıcının kendi
API anahtarıyla doğrudan cihazdan çalışır; anahtar yalnızca cihazda saklanır, yedeklere girmez.

- **Koç:** profilini, paylaşım planını ve performans kayıtlarını bilen sohbet (akışlı yanıt)
- **Video kontrolü:** cihazda ücretsiz teknik kontrol (9:16 / 16:9, çözünürlük, süre, bit hızı, karanlık/siyah açılış,
  ses seviyesi, baştaki sessizlik) + yapay zekâ değerlendirmesi (videodan 7 kare: kanca puanı, daha güçlü kanca
  önerileri, önem sıralı sorunlar ve düzeltmeleri, kapak karesi)
- **Yazı:** YouTube başlıkları (puanlı, karakter sayılı), açıklama, etiketler, kapak yazısı; Instagram açıklamaları
  (en fazla 5 hashtag), sabitlenecek yorum
- **Plan:** yapay zekâ ile 7/14 günlük içerik planı (kanca, çekim planı, saat); hatırlatıcı bildirimleri;
  **Paylaş** → videoyla birlikte Instagram veya YouTube'un paylaşım ekranı açılır, açıklama panoya kopyalanır
- **Veriler:** paylaşım sonuçları (izlenme, kaydetme, paylaşma, izlenme oranı, takipçi) ve yapay zekâ analizi

Tam otomatik yayınlama yoktur: Instagram (Graph API: işletme hesabı + Meta uygulama incelemesi) ve YouTube
(Data API: Google OAuth uygulaması) kendi geliştirici hesabı ve onayı gerektirir. Uygulama paylaşım ekranını
hazırlar, son dokunuşu kullanıcı yapar.

APK: GitHub → Actions → **Android APK** → `IcerikKocu-apk`, ya da `cd android && ./gradlew :koc:assembleDebug`.

## Uzak Göz – ekranı kapalı telefonla uzaktan kamera

`android/kamera/` (APK). Bir telefon ekranı kapalıyken kamera + mikrofon yayınlar; başka bir telefondan
(aynı uygulamada "Kamerayı izle") ya da bilgisayardan (`android/kamera/src/main/assets/www/izle.html`) **kamera ID'si
ve şifreyle** internet üzerinden izlenir.

- Görüntü ve ses **WebRTC** ile iki cihaz arasında doğrudan ve şifreli (DTLS-SRTP) akar; sunucu yok.
- Bağlantı kurmak için iki kısa mesaj ücretsiz **ntfy.sh** servisinden geçer. Kanal adı ID'den, mesaj anahtarı
  şifreden türetilir (PBKDF2-HMAC-SHA256, 150.000 tur → AES-256-GCM); şifre cihazdan çıkmaz, servis içeriği göremez.
  Yanlış şifreli istekler kamerada çözülemez ve yanıtlanmaz.
- Kamera telefonu: ön plan hizmeti (kamera + mikrofon türü), uyanık kalma kilidi; kamera ve mikrofon yalnızca biri
  izlerken açılır. Bildirimde "Uzak Göz açık" uyarısı ve Durdur düğmesi. En fazla 3 izleyici.
- İzleyici: canlı görüntü, ses, ses seviyesi göstergesi, **ses alarmı** (titreşim + bip), ön/arka kamera,
  kalite (480p/720p/1080p), döndürme, tam ekran, fotoğraf; kopunca otomatik yeniden bağlanır.
- **Canlı konum (isteğe bağlı, varsayılan kapalı):** kamera telefonu açarsa izleyici haritada konumu, adresi,
  doğruluk payını, hızı ve güncelliği görür; Google Haritalar'da açma / kopyalama. Konum yalnızca biri izlerken
  alınır (GPS + ağ konumu, ~5 sn'de bir), şifreli kontrol kanalından gider; bildirimde "konum paylaşılıyor" yazar.
- Doğrudan bağlantıya izin vermeyen bazı ağlar için ayarlardan kendi TURN sunucunuzu girebilirsiniz.

APK: GitHub → Actions → **Android APK** → `UzakGoz-apk`, ya da `cd android && ./gradlew :kamera:assembleDebug`.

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
seslendir/            Seslendir web arayüzü (index.html, style.css, tts.js, cloud.js, importers.js, app.js; vendor/pdfjs)
android/seslendir/    Seslendir Android uygulaması (ses motoru, HTTP köprüsü, WAV/MP3 kaydetme)
sehir/                Liman Şehri oyunu (index.html, style.css, js/: core, world, entities, ai, hud, game; vendor/three.min.js)
android/sehir/        Liman Şehri Android uygulaması (tam ekran, yatay WebView)
borsa/                Borsa Asistanı (index.html, style.css, js/: data, strategy, chart, app)
android/borsa/        Borsa Asistanı Android uygulaması (Yahoo Finance köprüsü, CSV aç/kaydet)
koc/                  İçerik Koçu (index.html, style.css, js/: store, ai, video, app; vendor/anthropic-kit.js)
android/koc/          İçerik Koçu Android uygulaması (app.local yerel sunucu, video seçme/paylaşma, hatırlatıcılar)
android/kamera/       Uzak Göz (CameraService: WebRTC, Signal: ntfy buluşma, Crypto; assets/www: kurulum ve izle.html)
android/duvar/        Kokpit hareketli duvar kağıdı
duvar-kagitlari/      Duvar kağıdı görselleri ve üretici
```

Android derlemesi, depo kökündeki web dosyalarını otomatik olarak APK'ya kopyalar.

> Not: Bu bağımsız bir hobi projesidir; üreticinin resmi yazılımı değildir. Aracın orijinal
> sistemlerine müdahale etmez. Sürüş sırasında ekranla etkileşimi en aza indirin.

## Koçak Edits – yapay zekâ ses ayırma, ses stüdyosu, temiz kayıt ve premium video editörü

`android/edits/` (APK). Kişisel kullanım içindir. Uygulamanın **internet izni yoktur**; bütün işlemler telefonda yapılır.

- **Ses Ayır (yapay zekâ):** Demucs (htdemucs) modeli telefonda ONNX Runtime ile çalışır. Şarkıyı 2 kanala (vokal + müzik) ya da 4 kanala (vokal, davul, bas, melodi) ayırır. Kanal karıştırıcıda susturma (M) ve tek çalma (S) vardır; karışım stüdyoya alınabilir, kanallar tek tek kaydedilebilir.
  Model, derleme sırasında npm'deki `demucs@1.0.0` paketinden indirilir (yaklaşık 174 MB). Model ağırlıkları yalnızca kişisel ve araştırma amaçlı kullanım lisanslıdır.
- **Ses Stüdyosu:** dalga formu üzerinde seçim yapılır, iki parmakla yakınlaştırılır ve 15 adıma kadar geri alınabilir.
  - Düzenleme: kırp, sil, sustur, fade, ters çevir, ekle ve karıştır.
  - Temizleme: tek dokunuşla "Temiz Ses", spektral gürültü azaltma, sessizlik silme.
  - Ses işleme: EQ, kompresör, limitör, mastering, LUFS normalize, reverb, eko, 8D.
  - Zaman ve ton: tonu bozmadan tempo, hızı bozmadan pitch.
  - Hazır efektler: 14 ses değiştirici, slowed + reverb, nightcore.
  - Analiz: BPM, ton (key/Camelot), LUFS.
  - Dışa aktarma: MP3 320/192, AAC, WAV 16/24/32.
- **Kayıt:** doğal, konuşma ve ham (işlenmemiş) mikrofon modları; seviye göstergesi ve duraklatma vardır. Kayıt tek dokunuşla temizlenir. Altyapı ile karaoke/cover kaydı yapılır; senkron düzeltmesi ve otomatik karışım vardır.
- **Video editörü:** Media3 Transformer ile telefonun donanım kodlayıcısını kullanır.
  - Kurgu: kes, böl, hız (0.1×–8×), kadraj/odak, döndür, aynala.
  - Görüntü: 18 LUT filtresi ve 9 renk ayarı; vinyet, gren, bulanıklık.
  - Hareket ve geçiş: Ken Burns ve geçişler (kararma, flaş, yakınlaşma, dönme).
  - Yazı: animasyonlu yazılar (pop, kayma, daktilo, degrade, kontur).
  - Ses: müzik ve seslendirme, ses kısma (ducking), ritim efektleri.
  - Çıkış: 9:16, 16:9, 1:1, 4:5 ve 21:9 biçimleri; 720p'den 4K'ya, 60 fps, HEVC.
  - WebGL önizleme dışa aktarma ile aynı mantıkla çizilir.
- **Auto Cut:** klipleri ve isteğe bağlı müziği seçersiniz, uygulama videoyu kendisi kurgular.
  - Her kare netlik, hareket, renk, yüz ve sahne değişimine göre puanlanır.
  - En iyi anlar müziğin vuruşlarına göre kesilir.
  - Dört stil vardır: Dinamik, Sinematik, Vlog ve Hikâye.
  - Bu bulut tabanlı bir dil modeli değildir; telefonda çalışan algoritmik bir analizdir.

## Koçak Drive – araç ana ekranı, gösterge temaları, video ve APK yükleyici

Chery Tiggo 7 (2026, DMC multimedya) için Android uygulaması (`android/arac`, paket `com.kocak.drive`).

- **Ana ekran (launcher):** saat, GPS hızı, çalan müzik (Bluetooth/Spotify vb.) kontrolleri, sabitlenmiş uygulamalar, navigasyon kısayolu. Varsayılan ana ekran yapılabilir.
- **Uygulamalar:** yüklü tüm uygulamalar; uzun basınca sabitle / göstergede aç / bilgi / kaldır.
- **Video:** USB veya hafızadaki dosyalar ve internet adresleri. Güvenlik için araç hareket halindeyken (GPS > 8 km/s) görüntü gizlenir, ses devam eder.
- **Gösterge:** tam ekran GPS haritası (gidiş yönü yukarı) üstünde yarı saydam kadranlar: solda hız, sağda devir + motor sıcaklığı + depo + anlık/ortalama tüketim, menzil. 10 tema (Neon, Karbon Spor, Krom Klasik, Lüks, Retro, HUD, Gece Mavisi, Pist, Minimal, Harita); ana ekran da seçilen temaya göre değişir. ECO / NORMAL / SPORT sürüş modları: renk, harita tonu, ibre tepkisi, ECO verimlilik çubuğu, SPORT ivme (G) ve vites ışığı, geçiş animasyonu ve sesli bildirim. renk, hız uyarısı, ortada canlı harita (CARTO/OSM). Araç göstergeyi Android'e ikinci ekran olarak açıyorsa tema oraya çizilir ve navigasyon uygulamaları göstergede açılabilir; açmıyorsa Sistem sayfası bunu gösterir.
- **Harita (yerleşik navigasyon):** adres arama (OpenStreetMap), rota (OSRM), Türkçe sesli yön tarifi, rotadan çıkınca yeniden hesaplama, Ev/İş ve son gidilenler. Rota göstergedeki haritaya da gider.
- **YouTube:** araçta YouTube uygulaması varsa o açılır, yoksa uygulama içi YouTube (sürüşte görüntü kapalı, ses açık).
- **Devir (RPM):** ELM327 Bluetooth OBD adaptörü bağlıysa gerçek devir, hız ve su sıcaklığı; yoksa hızdan tahmini devir.
- **APK yükle:** USB/indirilenlerden .apk kurulumu (PackageInstaller).
- **Sistem:** cihaz bilgisi, ekran taraması, izin durumu.

Ambiyans aydınlatma ve sürüş modu aracın kendi sisteminde; Sistem sayfası araç API'sinin açık olup olmadığını tarar.

## Koçak Drive Auto – Android Auto sürümü

Telefona kurulup Android Auto ile araç ekranına yansıyan sürüm (`android/auto`, paket `com.kocak.auto`). Araca APK kurmaya gerek yoktur.

- **3B harita:** eğik (perspektif) gidiş yönü yukarı harita (CARTO/OSM, önbellekli); harita rengi temaya ve sürüş moduna göre boyanır, ufukta sis, parlayan rota, sıradaki manevra noktası, hedef iğnesi, gölgeli araç oku.
- **10 tema:** Neon, Karbon Spor, Krom Klasik, Lüks, Retro, HUD, Gece Mavisi, **Pist** (vites ışıkları, parçalı devir çubuğu, karbon yarış panelleri, vites ve G), Minimal, **Harita** (harita önde, küçük hız/devir baloncukları ve bilgi hapları).
- **ECO / NORMAL / SPORT:** renk, harita tonu, ibre tepkisi, ECO verimlilik çubuğu, SPORT ivme (G), devirle artan kırmızı kenar parlaması, vites uyarısı; geçişte hız çizgili animasyon ve sesli bildirim.
- **Göstergeler:** hız, devir, motor sıcaklığı, depo, anlık/ortalama tüketim, menzil, yolculuk, dış sıcaklık, bulunulan yol adı, hız uyarısı.
- **Araç ekranı menüsü:** küçük resimli tema listesi, canlı araç bilgisi (OBD) ve yolculuk sıfırlama, sesli yönlendirme anahtarı, hız uyarısı sınırı.
- **Navigasyon:** adres arama, yakındaki benzinlik / otopark / yemek, son gidilenler, OSRM rota, Türkçe sesli yön tarifi, yeniden rota; dönüş bilgisi Android Auto'ya da gönderilir.
- **OBD (ELM327 Bluetooth):** telefona bağlanır; gerçek devir, hız, motor sıcaklığı, depo yüzdesi, tüketim, dış sıcaklık, **akü/şarj voltajı, turbo basıncı (emme basıncı − atmosfer), motor yükü, arıza lambası ve kayıtlı arıza kodları** (P0420 gibi; yalnızca okunur, silinmez). Okunan PID'ler OBDb'nin Tiggo 7 / 7 Pro / 8 listelerinde motor beyninin desteklediği komutlardır. Adaptör yoksa devir hızdan tahmin edilir.
- **Koçak Radyo (Android Auto medya ekranı):** en çok dinlenen Türk internet radyoları (radio-browser.info, 6 saat önbellek, çevrimdışı yedek liste), kalp düğmesiyle favoriler, telefondaki müzikler; "Hey Google, Kral FM çal" sesli arama; navigasyon konuşurken ses kısılır, telefon gelince durur; istasyon logolu kapak.
- **Haritasız canlı gösterge (Koçak Radyo içinde):** Android Auto, Play Store dışından kurulan haritalı uygulamaları bazı sürümlerde gizlediği için kadran medya ekranına da taşındı: "Canlı gösterge" sessiz çalınır, radyo/müzik çalarken kapakta canlı hız kadranı, devir yayı, motor sıcaklığı, depo, tüketim, akü ve uyarılar saniyede bir yenilenir.
- **Uyarılar:** arıza lambası, düşük şarj voltajı, hararet ve az yakıt ekranın üst ortasında yanıp sönen uyarı olarak çıkar.
- **Telefon ekranı:** canlı önizleme, mod ve tema seçimi, ayarlar, OBD adaptörü, Android Auto kurulum adımları.
- Play Store dışı kurulduğu için Android Auto'da *Geliştirici ayarları → Bilinmeyen kaynaklar* açılmalıdır.
- **Simge:** adaptif simge (degrade gösterge yayı, ibre, perspektif yol) ve Android 13+ için tek renkli katman.
- Kablosuz Android Auto destekleyen araçta telefon Wi‑Fi ile bağlanır; uygulama telefondan çalıştığı için araca hiçbir şey kurulmaz.
- Tasarım kontrolü: `src/test` altındaki Robolectric testleri her tema ve mod için ekran görüntüsü üretir ve Android Auto şablonlarını kütüphane kurallarına göre doğrular.
