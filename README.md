# NOXA_ATA

Çevrimdışı öncelikli Android saha uygulaması: GNSS ve sensör telemetrisi,
koordinat araçları, cihaz denetimi ve SAF üzerinden yerel paket yönetimi.
Donanım/Android sürümüne bağlı özellikler uygulama içinde ayrıca raporlanır.

## Geliştirme

- Android Studio, JDK 17 ve Android SDK 35 gerekir.
- Android Studio'dan kök projeyi açıp `app` yapılandırmasını çalıştırın.
- CI derlemeleri yalnızca Actions sekmesindeki **Run workflow** düğmesiyle
  manuel olarak başlatılır; workflow_dispatch ile varyant seçilebilir.
- Uygulama ve başlatıcı simgesi, kökteki `noxaapplogo.png` dosyasından
  `app/src/main/res/drawable-nodpi/noxa_app_logo.png` kaynağına alınır.

Uygulama internet bağlantısı olmadan kullanılacak şekilde tasarlanmıştır.
Harita katmanı osmdroid tile önbelleğini kullanır; önce çevrim içi açılan
bölgeler daha sonra çevrim dışı kullanılabilir.
Konum, telefon, kamera ve sensör erişimleri Android izinlerine ve cihaz
donanımına bağlıdır; Android'in sağlamadığı/root veya harici donanım isteyen
özellikler uygulama içindeki yetenek sınırları olarak değerlendirilmelidir.
