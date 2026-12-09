# NOXA_ATA (v1)

**NOXA_ATA**, internet bağlantısının olmadığı dağ, kış, orman ve ekstrem arazi koşulları için tasarlanmış **çevrimdışı öncelikli (offline-first)** bir Android saha, navigasyon ve hayatta kalma platformudur.

Root veya ek harici donanım gerektirmez. Cihazın mevcut sensörlerini ve Android API'lerini **sıfır kara kutu (zero-black-box)** şeffaflığıyla kullanır; donanım eksikliği veya Android güvenlik sınırları nedeniyle çalışmayan yetenekleri gizlemek yerine açıkça raporlar.

> **Harita Yaklaşımı:** APK boyutunu ve pil tüketimini düşük tutmak için ağır gömülü harita motoru yerine doğrudan **OsmAnd~ / `geo:` URI köprüsü** ve **GPX dışa aktarımı** kullanır. Konum, hedef veya yürüyüş izi tek dokunuşla cihazdaki 3B çevrimdışı harita uygulamasına aktarılır.

---

## Temel Yetenekler

### GEOINT, GNSS & Navigasyon
- **Çoklu Takımyıldız GNSS:** GPS, GLONASS, Galileo ve BeiDou uydu takibi, NMEA `$GSA` tabanlı HDOP, `GnssClock` saat sapması, ön planda C/N0 parazit/jamming şüphesi ve sahte konum (Mock) engelleme (`EĞİTİM` profili hariç).
- **Koordinat Motoru:** MGRS (10 m), UTM/UPS, WGS84 (DD / DMS) ve Maidenhead anlık dönüşümü + 3×3 SRTM `.hgt` pafta adlandırması.
- **Taktik Hesaplayıcılar:** 2 nokta Azimut Kesiştirme (Resection), İleri Kestirme (Intersection) ve eğim bazlı Tobler yürüyüş süresi hesabı.
- **WMM Gerçek Kuzey Pusula & Eve Dön (Backtrack):** Dünya Manyetik Modeli sapma düzeltmeli pusula, azimut kilidi, başlangıç noktasına geri dönüş yön oku ve GPX iz aktarımı.
- **OsmAnd~ Köprüsü:** Mevcut konum ve sinyal hedeflerini tek dokunuşla dış harita uygulamalarında açma.

### SIGINT & Sinyal Avcısı (Çift SIM)
- **Çift SIM Hücre Telemetrisi:** Slot bazlı 5G NR / 4G LTE / 3G WCDMA / 2G GSM okumaları (PLMN, TAC/LAC, CID/NCI, PCI/PSC, ARFCN, dBm).
- **Sinyal Avcısı & Pusula Yönlendirmesi:** Şebeke kırıntılarından son çekim noktasını ve sinyal artış yönünü pusula üzerinde gösterme, hedef yöne dönüldüğünde titreşimli bildirim ve dBm'den anlaşılır kapsama özeti.
- **Sezgisel Anomali & SIM OPSEC:** Ani 4G/5G → 2G düşüşü, yeni hücrede ani sinyal sıçraması, sık TAC/LAC geçişi uyarıları ve SIM abonelik değişim takibi.

### COMINT, Kurtarma & Güvenlik Kalkanı
- **Flaş / Ekran Mors Yayını:** Ayarlanabilir birim süreyle (100–1000 ms) serbest metin veya sürekli `SOS` döngüsü.
- **Akustik Kurtarma & Fırtına Ölçer:** Harici ses dosyası olmadan sentezlenen 3.2 kHz SOS düdük/siren ve şimşek-gök gürültüsü mesafe kronometresi.
- **Acil MGRS SMS Kuyruğu:** Şebeke yoksa mesajı kuyrukta bekleten şablonlu MGRS SMS gönderimi (`EĞİTİM` modunda kilitli) ve gelen koordinat SMS'ini hedef olarak çözümleme.
- **Kullanıcı Kontrollü Güvenlik Kalkanı:** İsteğe bağlı Ölü Adam Anahtarı ve yüksek G darbe algılama (30 saniyelik iptal geri sayımı; yalnızca kullanıcının tanımladığı kişisel numaraya SMS + flaş/düdük tetikler, **112'yi otomatik aramaz**).
- **Çevrimdışı Referans Kartları:** Hipotermi, MARCH ilk yardım, kış kazası/enkaz ve PMR446/VHF acil frekans protokolleri.

### METEO, Sensörler, Güç & OPSEC
- **Barometre & Gök Takvimi:** Basınç sensörü olan cihazlarda 3 saatlik fırtına eğilimi ve QNH kalibrasyonu; çevrimdışı güneş pusulası, ay fazı, optimum solar panel açısı, rüzgar soğuğu, ısı indeksi, çiğ noktası ve ıslak termometre hesabı.
- **Klinometre & Fiziksel Sensörler:** 30°–45° kritik çığ eğim bandı uyarılı Pitch/Roll ölçer, sıfırlanabilir (`Tare`) ham manyetometre tarayıcı ve donanım destekliyse adım tabanlı ölü hesap.
- **8 Senaryo Profili & 3 Görsel Mod:** `DAĞ KIŞ`, `KENT`, `KIYI`, `GECE`, `HAYALET`, `SON %20`, `EĞİTİM`, `UZMAN` profilleri; Standart Koyu, Gece Görüşü Kırmızı (`NIGHT_RED`) ve Güneş/Kar Kontrast temaları.
- **Çift Termal Pil Zarfı & Pre-Flight:** Soğuk/sıcak pil eşik alarmları, Doze/ColorOS arka plan hayatta kalma testi ve 7 maddelik görev öncesi hazırlık raporu.
- **Sıfır Kara Kutu Denetimi & SAF:** Canlı sensör/izin/disk yazım sayacı, tek tuşla **Master Kill Switch**, `FLAG_SECURE`, donanım Keystore (StrongBox/TEE) doğrulaması, Just-in-Time izin yönetimi (Android 13+ kullanılmayan izin iadesi) ve SHA-256 doğrulamalı SAF paket klasörü.

---

## Yetenek Sınıflandırması (Şeffaflık Matrisi)

| Sınıf | Açıklama |
| :--- | :--- |
| **Sınıf A** | Rootsuz standart Android cihazlarda doğrudan çalışan çekirdek modüller. |
| **Sınıf B** | Fiziksel donanıma bağlı modüller (barometre, manyetometre, adım sayar vb. yoksa otomatik pasifleşir). |
| **Sınıf C** | Android kısıtlı veya sezgisel çözümler (ör. ön plan C/N0, sezgisel hücre anomalisi). |
| **Sınıf D** | Root veya harici donanım gerektirdiği için kapsam dışı tutulan ve teknik sebebiyle uygulama içinde listelenen maddeler (USB-C termal kamera, otomatik uçak modu, Wi-Fi monitor mode). |

---

## Kurulum (APK)

1. **Releases** sayfasından (veya **Actions** sekmesindeki son derleme çıktısından) `NOXA_ATA-*-release.apk` / `debug.apk` dosyasını ve `SHA256SUMS.txt` dosyasını indirin.
2. Yükleme öncesi dosya bütünlüğünü doğrulayın:
   ```bash
   sha256sum -c SHA256SUMS.txt
