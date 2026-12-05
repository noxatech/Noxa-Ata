package com.noxa.ata.core.model

import android.Manifest
import kotlinx.serialization.Serializable

@Serializable
enum class ModuleClass(val badge: String, val label: String) {
    A_CORE("A", "Çekirdek (Rootsuz Garantili)"),
    B_HARDWARE_GATED("B", "Envanter Koşullu"),
    C_SIMPLIFIED("C", "Etiketli / Kısıtlı Çözüm"),
    D_EXCLUDED("D", "Kapsam Dışı (Şeffaf Bilgilendirme)")
}

@Serializable
enum class ModuleCategory(val title: String) {
    GEOINT("KONUM & ARAZİ"),
    SIGINT("SİNYAL & AĞ"),
    FIELD("SAHA & SENSÖR"),
    OPSEC("GÜVENLİK & GÜÇ"),
    EXCLUDED("ANDROID / DONANIM SINIRLARI")
}

@Serializable
enum class ScenarioProfile(
    val displayName: String,
    val shortCode: String,
    val description: String,
    val isPrimaryCard: Boolean
) {
    DAG_KIS(
        displayName = "DAĞ KIŞ",
        shortCode = "ALP",
        description = "Soğuk pil zarfı (2°C), HDOP kanyon uyarısı, eğim/çığ ve barometre odağı",
        isPrimaryCard = true
    ),
    KENT(
        displayName = "KENT",
        shortCode = "URB",
        description = "IMSI anomali sezgisi, manuel BLE takipçi, EXIF/ağ araçları ve OPSEC",
        isPrimaryCard = true
    ),
    KIYI(
        displayName = "KIYI",
        shortCode = "MAR",
        description = "Deniz mili/knot, barometrik basınç takibi, güneş/ay ve VHF referansları",
        isPrimaryCard = true
    ),
    GECE(
        displayName = "GECE",
        shortCode = "NVG",
        description = "Kırmızı gece görüş filtresi + minimum parlaklık (LCD görüş koruması)",
        isPrimaryCard = true
    ),
    HAYALET(
        displayName = "HAYALET",
        shortCode = "GHT",
        description = "Uygulamanın tüm aktif tarama/yayını durur; donanım radyoları raporlanır",
        isPrimaryCard = false
    ),
    SON_20(
        displayName = "SON %20",
        shortCode = "E20",
        description = "Nokta konum modu + acil çekirdek (72 saat hedef güç profili)",
        isPrimaryCard = false
    ),
    EGITIM(
        displayName = "EĞİTİM",
        shortCode = "TRN",
        description = "Sıfır disk yazımı — salt görüntüleme ve Mock Location simülasyonu",
        isPrimaryCard = false
    ),
    UZMAN(
        displayName = "UZMAN",
        shortCode = "EXP",
        description = "Tüm eşik, birim ve sensör döngülerinde serbest manuel kontrol",
        isPrimaryCard = false
    )
}

@Serializable
enum class ModuleId {
    GEOINT,
    NAV,
    SIGINT,
    OSINT,
    COMINT,
    METEO,
    MEDIC,
    PHYSICAL_SENSORS,
    OPSEC,
    POWER,
    VAULT,
    FLEET,
    D_THERMAL_CAMERA,
    D_AUTO_AIRPLANE_MODE,
    D_MONITOR_MODE
}

enum class HardwareRequirement(val label: String) {
    GPS("GNSS / GPS Alıcısı"),
    BAROMETER("Barometre (Basınç Sensörü)"),
    MAGNETOMETER("Manyetometre (Pusula)"),
    GYROSCOPE("Jiroskop"),
    ACCELEROMETER("İvmeölçer"),
    STEP_COUNTER("Donanımsal Adım Sayar"),
    TELEPHONY("Hücresel Modem / SIM"),
    BLE("Bluetooth Low Energy"),
    WIFI_DIRECT("Wi-Fi Direct"),
    CAMERA_FLASH("Kamera Flaşı (Torch)"),
    MICROPHONE("Mikrofon")
}

data class PermissionRationale(
    val permission: String,
    val label: String,
    val linkedModules: List<ModuleId>,
    val triggerMoment: String,
    val rationaleText: String,
    val fallbackBehavior: String
)

data class ModuleDescriptor(
    val id: ModuleId,
    val code: String,
    val title: String,
    val summary: String,
    val category: ModuleCategory,
    val primaryClass: ModuleClass,
    val secondaryClass: ModuleClass? = null,
    val requiredHardware: List<HardwareRequirement> = emptyList(),
    val optionalHardware: List<HardwareRequirement> = emptyList(),
    val requiredPermissions: List<String> = emptyList(),
    val caveatLabel: String? = null,
    val exclusionReason: String? = null,
    val defaultEnabled: Boolean = true,
    val activeInPhase1: Boolean = true
)

object NoxaCatalog {

    val allModules: List<ModuleDescriptor> = listOf(
        ModuleDescriptor(
            id = ModuleId.GEOINT,
            code = "GEOINT",
            title = "Harita, SRTM Arazi & Koordinat",
            summary = "WGS84/MGRS/UTM/UPS/Maidenhead, azimut kesiştirme, HDOP, SAF paket ve .hgt pafta motoru.",
            category = ModuleCategory.GEOINT,
            primaryClass = ModuleClass.A_CORE,
            optionalHardware = listOf(HardwareRequirement.GPS),
            requiredPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION),
            caveatLabel = "Sürekli LOS kapalıdır; Viewshed ve geniş arazi hesabı tek seferlik asenkron çalışır.",
            defaultEnabled = true,
            activeInPhase1 = true
        ),
        ModuleDescriptor(
            id = ModuleId.NAV,
            code = "NAV",
            title = "WMM Pusula, Güneş Yönü & Yedek İz",
            summary = "GeomagneticField WMM gerçek kuzey, güneş pusulası, Tobler yürüyüş süresi ve adım tabanlı ölü hesap.",
            category = ModuleCategory.GEOINT,
            primaryClass = ModuleClass.A_CORE,
            secondaryClass = ModuleClass.B_HARDWARE_GATED,
            optionalHardware = listOf(
                HardwareRequirement.MAGNETOMETER,
                HardwareRequirement.STEP_COUNTER,
                HardwareRequirement.ACCELEROMETER
            ),
            requiredPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION),
            caveatLabel = "Adım tabanlı ölü hesap yalnızca TYPE_STEP_COUNTER donanımı varsa aktiftir.",
            defaultEnabled = true,
            activeInPhase1 = true
        ),
        ModuleDescriptor(
            id = ModuleId.SIGINT,
            code = "SIGINT",
            title = "Çift SIM Hücre, C/N0 Parazit & Saat Sapması",
            summary = "Çift SIM ayrımlı 2G-5G RSRP/PCI/TAC telemetrisi, GnssClock sapma denetimi, ekran açık C/N0 izleyici.",
            category = ModuleCategory.SIGINT,
            primaryClass = ModuleClass.A_CORE,
            secondaryClass = ModuleClass.C_SIMPLIFIED,
            optionalHardware = listOf(HardwareRequirement.TELEPHONY, HardwareRequirement.BLE),
            requiredPermissions = listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.READ_PHONE_STATE
            ),
            caveatLabel = "GnssMeasurements (C/N0) Android 12+ üzerinde yalnızca ekran açıkken veri üretir. IMSI sezgisi düşük güvenilirlik etiketlidir.",
            defaultEnabled = true,
            activeInPhase1 = true
        ),
        ModuleDescriptor(
            id = ModuleId.OSINT,
            code = "OSINT",
            title = "EXIF Kazıyıcı, Referans & Ön Plan LAN",
            summary = "Meta veri temizleme, SHA-256 doğrulama, çevrimdışı referans/arama ve manuel ön plan LAN keşfi.",
            category = ModuleCategory.SIGINT,
            primaryClass = ModuleClass.C_SIMPLIFIED,
            caveatLabel = "LAN keşfi yalnızca ön planda ve manuel tetikle çalışır. Faz 3'te tam genişler.",
            defaultEnabled = false,
            activeInPhase1 = false
        ),
        ModuleDescriptor(
            id = ModuleId.COMINT,
            code = "COMINT",
            title = "SMS Kuyruğu, Torch Mors, SOS & Siren",
            summary = "Şebeke gelince boşalan MGRS SMS kuyruğu, ekran/flaş Mors kodu, 2.5-4 kHz siren ve P2P paylaşım.",
            category = ModuleCategory.FIELD,
            primaryClass = ModuleClass.A_CORE,
            secondaryClass = ModuleClass.C_SIMPLIFIED,
            optionalHardware = listOf(HardwareRequirement.CAMERA_FLASH, HardwareRequirement.WIFI_DIRECT),
            requiredPermissions = listOf(Manifest.permission.SEND_SMS),
            caveatLabel = "Torch hızı ~100 ms altında donanıma göre kısıtlanabilir; Wi-Fi Direct karşı tarafta da NOXA_ATA ister.",
            defaultEnabled = true,
            activeInPhase1 = true
        ),
        ModuleDescriptor(
            id = ModuleId.METEO,
            code = "METEO",
            title = "Barometre, İklim Riski & Gök Takvimi",
            summary = "3 saatlik basınç eğilimi (sensör varsa), rüzgar soğuğu, ısı indeksi, çiğ noktası ve güneş/ay açıları.",
            category = ModuleCategory.FIELD,
            primaryClass = ModuleClass.A_CORE,
            secondaryClass = ModuleClass.B_HARDWARE_GATED,
            optionalHardware = listOf(HardwareRequirement.BAROMETER),
            caveatLabel = "Barometre yoksa basınç katmanı grileşir; manuel girdi ve GRIB paketine düşer.",
            defaultEnabled = true,
            activeInPhase1 = true
        ),
        ModuleDescriptor(
            id = ModuleId.MEDIC,
            code = "MEDIC",
            title = "Hipotermi, İlk Yardım & Tıbbi Kart",
            summary = "MARCH/hipotermi/soğuk yanığı/sıcak çarpması protokolleri, kilit ekranı kartı ve ılık ortam PPG.",
            category = ModuleCategory.FIELD,
            primaryClass = ModuleClass.A_CORE,
            secondaryClass = ModuleClass.C_SIMPLIFIED,
            caveatLabel = "PPG nabız yalnız ılık ortam etiketlidir (soğukta vazokonstriksiyon nedeniyle güvenilmez).",
            defaultEnabled = false,
            activeInPhase1 = false
        ),
        ModuleDescriptor(
            id = ModuleId.PHYSICAL_SENSORS,
            code = "SENSÖR",
            title = "Klinometre, Eğim, FFT & Düşme Algılama",
            summary = "Jiroskop/ivmeölçer eğimölçer, mikrofon canlı FFT/dBA (Faz 3), manyetometre yaklaşık metal tarama.",
            category = ModuleCategory.FIELD,
            primaryClass = ModuleClass.B_HARDWARE_GATED,
            secondaryClass = ModuleClass.C_SIMPLIFIED,
            optionalHardware = listOf(
                HardwareRequirement.GYROSCOPE,
                HardwareRequirement.MAGNETOMETER,
                HardwareRequirement.MICROPHONE
            ),
            caveatLabel = "Manyetometre metal taraması 'yaklaşık' etiketlidir; eksikler envanterde gri görünür.",
            defaultEnabled = true,
            activeInPhase1 = true
        ),
        ModuleDescriptor(
            id = ModuleId.OPSEC,
            code = "OPSEC",
            title = "3 PIN, Ölü Adam, SIM Koruma & FLAG_SECURE",
            summary = "Ekran görüntüsü engeli, SubscriptionManager SIM değişim izleme, manuel kurmalı ölü adam sayacı.",
            category = ModuleCategory.OPSEC,
            primaryClass = ModuleClass.A_CORE,
            requiredPermissions = listOf(Manifest.permission.READ_PHONE_STATE),
            caveatLabel = "StrongBox yoksa Android Keystore otomatik TEE donanımına düşer.",
            defaultEnabled = true,
            activeInPhase1 = true
        ),
        ModuleDescriptor(
            id = ModuleId.POWER,
            code = "POWER",
            title = "Çift Termal Zarf, Son %20 & ColorOS Sihirbazı",
            summary = "2°C soğuk / 42°C sıcak pil koruması, akım/voltaj izleme, ColorOS arka plan ve 10 dk hayatta kalma testi.",
            category = ModuleCategory.OPSEC,
            primaryClass = ModuleClass.A_CORE,
            caveatLabel = "BATTERY_PROPERTY_CURRENT_NOW bazı cihazlarda geçersiz döner; desteklenmiyorsa açıkça belirtilir.",
            defaultEnabled = true,
            activeInPhase1 = true
        ),
        ModuleDescriptor(
            id = ModuleId.VAULT,
            code = "VAULT",
            title = "Şifreli Kasa, Hash Günlük & Tanık Kanalı",
            summary = "SQLCipher kasa, BIP39 kurtarma, SHA-256 hash-zincirli günlük ve Panik silme sonrası QR Tanık özeti.",
            category = ModuleCategory.OPSEC,
            primaryClass = ModuleClass.A_CORE,
            caveatLabel = "Tam SQLCipher + QR Tanık ihracı Faz 2'de devreye girer; Faz 1'de SAF veri defteri aktiftir.",
            defaultEnabled = true,
            activeInPhase1 = false
        ),
        ModuleDescriptor(
            id = ModuleId.FLEET,
            code = "FLEET",
            title = "Araç, Zincir Noktası & Su Kaynakları",
            summary = "Sıfır izinli yerel bakım günlüğü, kar zinciri noktaları ve mevsim etiketli su kaynakları kaydı.",
            category = ModuleCategory.OPSEC,
            primaryClass = ModuleClass.A_CORE,
            defaultEnabled = false,
            activeInPhase1 = false
        ),
        // D SINIFI — Şeffaflık ilkesi gereği gizlenmez, sebebiyle görünür
        ModuleDescriptor(
            id = ModuleId.D_THERMAL_CAMERA,
            code = "TERMAL",
            title = "USB-C Termal Kamera (FLIR / Seek)",
            summary = "Harici termal görüntüleme desteği.",
            category = ModuleCategory.EXCLUDED,
            primaryClass = ModuleClass.D_EXCLUDED,
            exclusionReason = "Harici USB-C donanım ister (sıfır ek donanım kısıtı nedeniyle kapsam dışı).",
            defaultEnabled = false,
            activeInPhase1 = false
        ),
        ModuleDescriptor(
            id = ModuleId.D_AUTO_AIRPLANE_MODE,
            code = "RADYO-OTO",
            title = "Otomatik Uçak Modu / Hücresel Radyo Kapatma",
            summary = "Kapsama dışında modemi veya Wi-Fi/BT donanımını otomatik kapatma.",
            category = ModuleCategory.EXCLUDED,
            primaryClass = ModuleClass.D_EXCLUDED,
            exclusionReason = "Android 10+/13+ güvenlik modeli ve sistem imzası engeller (root ister). Yerine durum raporu ve sistem paneli kısayolu sunulur.",
            defaultEnabled = false,
            activeInPhase1 = false
        ),
        ModuleDescriptor(
            id = ModuleId.D_MONITOR_MODE,
            code = "MON-MODE",
            title = "Wi-Fi Monitor Mode / Paket Enjeksiyonu & GSM Dinleme",
            summary = "Ham 802.11 çerçeve yakalama veya şifreli GSM sesi çözme.",
            category = ModuleCategory.EXCLUDED,
            primaryClass = ModuleClass.D_EXCLUDED,
            exclusionReason = "Mobil yonga seti sürücüsü, çekirdek kilidi ve yasal sınırlar nedeniyle rootsuz Android'de imkânsızdır.",
            defaultEnabled = false,
            activeInPhase1 = false
        )
    )

    val permissionMatrix: List<PermissionRationale> = listOf(
        PermissionRationale(
            permission = Manifest.permission.ACCESS_FINE_LOCATION,
            label = "Hassas Konum (GNSS + Hücre + C/N0)",
            linkedModules = listOf(ModuleId.GEOINT, ModuleId.NAV, ModuleId.SIGINT),
            triggerMoment = "Canlı konum, WMM pusula, GNSS saat sapması veya hücre telemetrisi açıldığında",
            rationaleText = "Ham GNSS koordinatı, WMM manyetik sapma, uydu C/N0 ve baz istasyonu okuması için gereklidir.",
            fallbackBehavior = "Manuel koordinat girişi ve çevrimdışı hesaplayıcılar çalışmaya devam eder."
        ),
        PermissionRationale(
            permission = Manifest.permission.ACCESS_BACKGROUND_LOCATION,
            label = "Arka Plan Konumu",
            linkedModules = listOf(ModuleId.GEOINT, ModuleId.SIGINT),
            triggerMoment = "Yalnızca kilitli ekranda sürekli iz/kapsama kaydı veya 10 dk Pre-Flight testi başlatıldığında",
            rationaleText = "Ekran kilitliyken iz ve kapsama haritası kaydının kesilmemesi için gereklidir.",
            fallbackBehavior = "Kayıt yalnızca uygulama ön plandayken yapılır; ekran kapanınca durur."
        ),
        PermissionRationale(
            permission = Manifest.permission.READ_PHONE_STATE,
            label = "Telefon / Çift SIM Durumu",
            linkedModules = listOf(ModuleId.SIGINT, ModuleId.OPSEC),
            triggerMoment = "Çift SIM kapsama telemetrisi veya SIM abonelik değişimi denetimi açıldığında",
            rationaleText = "Çift SIM baz istasyonu RSRP/Cell ID ayrımı ve SIM abonelik değişimi kontrolü için gereklidir.",
            fallbackBehavior = "Hücre telemetrisi ve SIM değişim uyarısı devre dışı kalır."
        ),
        PermissionRationale(
            permission = Manifest.permission.SEND_SMS,
            label = "SMS Gönderme",
            linkedModules = listOf(ModuleId.COMINT, ModuleId.OPSEC),
            triggerMoment = "Ölü Adam Anahtarı, Check-in kuyruğu veya Pre-Flight kendi numarana SMS testi başlatıldığında",
            rationaleText = "Şebeke geldiğinde kuyruktaki MGRS durum mesajını tanımladığın numaraya iletmek için gereklidir.",
            fallbackBehavior = "SMS gönderilmez; kopyalanabilir metin ve QR çıktısı üretilir."
        ),
        PermissionRationale(
            permission = Manifest.permission.BLUETOOTH_SCAN,
            label = "Pasif BLE Tarama",
            linkedModules = listOf(ModuleId.SIGINT),
            triggerMoment = "Kullanıcı manuel BLE takipçi taraması başlattığında",
            rationaleText = "Çevredeki tekrarlayan BLE işaretçilerini pasif olarak listelemek için gereklidir.",
            fallbackBehavior = "Yalnızca BLE takipçi aracı pasif kalır."
        ),
        PermissionRationale(
            permission = Manifest.permission.NEARBY_WIFI_DEVICES,
            label = "Yakındaki Wi-Fi Cihazları",
            linkedModules = listOf(ModuleId.OSINT, ModuleId.COMINT),
            triggerMoment = "Ön plan LAN keşfi veya Wi-Fi Direct P2P aktarımı başlatıldığında",
            rationaleText = "Yerel ağ keşfi ve diğer NOXA_ATA cihazlarıyla şebekesiz P2P eşleşme için gereklidir.",
            fallbackBehavior = "LAN/P2P kapanır; QR aktarım etkilenmez."
        ),
        PermissionRationale(
            permission = Manifest.permission.CAMERA,
            label = "Kamera (Klinometre / QR / PPG)",
            linkedModules = listOf(ModuleId.MEDIC, ModuleId.VAULT, ModuleId.PHYSICAL_SENSORS),
            triggerMoment = "QR okuyucu, optik klinometre veya ılık ortam PPG açıldığında",
            rationaleText = "Optik hedef nişangahı, parçalı QR okuma veya flaşlı PPG ölçümü için gereklidir.",
            fallbackBehavior = "Torch Mors (CameraManager) etkilenmez; yalnızca kamera önizleme araçları kapanır."
        ),
        PermissionRationale(
            permission = Manifest.permission.RECORD_AUDIO,
            label = "Mikrofon (FFT / Sesli Not)",
            linkedModules = listOf(ModuleId.PHYSICAL_SENSORS, ModuleId.COMINT),
            triggerMoment = "Canlı FFT/dBA ölçer veya şifreli sesli not açıldığında",
            rationaleText = "Ortam ses spektrumu analizi ve şifreli sesli günlük kaydı için gereklidir.",
            fallbackBehavior = "FFT ve sesli not pasif kalır; yazılı araçlar çalışır."
        ),
        PermissionRationale(
            permission = Manifest.permission.POST_NOTIFICATIONS,
            label = "Şeffaflık Bildirimleri",
            linkedModules = listOf(ModuleId.POWER),
            triggerMoment = "NoxaEngineService arka plan motoru ilk kez başlatıldığında",
            rationaleText = "Arka planda çalışan servisleri ve kilit ekranı hızlı kayıt butonlarını şeffafça göstermek için gereklidir.",
            fallbackBehavior = "Servis durumu yalnızca uygulama içindeki Audit HUD'dan izlenebilir."
        )
    )

    fun findModule(id: ModuleId): ModuleDescriptor? = allModules.firstOrNull { it.id == id }

    fun operationalModules(): List<ModuleDescriptor> =
        allModules.filter { it.primaryClass != ModuleClass.D_EXCLUDED }

    fun excludedModules(): List<ModuleDescriptor> =
        allModules.filter { it.primaryClass == ModuleClass.D_EXCLUDED }

    fun requiredPermissionsFor(enabledModules: Set<ModuleId>): Set<String> =
        allModules
            .filter { it.id in enabledModules && it.primaryClass != ModuleClass.D_EXCLUDED }
            .flatMap { it.requiredPermissions }
            .toSet()
}
