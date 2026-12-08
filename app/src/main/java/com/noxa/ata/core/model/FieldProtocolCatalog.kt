package com.noxa.ata.core.model

data class FieldProtocolCard(
    val code: String,
    val title: String,
    val bullets: List<String>
)

object FieldProtocolCatalog {
    val cards: List<FieldProtocolCard> = listOf(
        FieldProtocolCard(
            code = "SOĞUK",
            title = "Soğukta korunma",
            bullets = listOf(
                "Islak giysileri değiştirip kuru katmanlarla ısı kaybını azaltın.",
                "Donma şüphesinde bölgeyi ovalamayın; tıbbi yardım alın.",
                "Bilinç değişikliği veya şiddetli soğukta yerel acil servisi arayın."
            )
        ),
        FieldProtocolCard(
            code = "YARDIM",
            title = "Yaralanmada ilk adımlar",
            bullets = listOf(
                "Önce çevrenin güvenliğini kontrol edin ve acil yardımı arayın.",
                "Şiddetli kanamada temiz bezle doğrudan bası uygulayın; acil çağrı görevlisinin yönlendirmesini izleyin.",
                "Boyun/sırt yaralanması ihtimalinde kişiyi gereksiz yere hareket ettirmeyin."
            )
        ),
        FieldProtocolCard(
            code = "KAZA",
            title = "Araç kazası / enkaz",
            bullets = listOf(
                "Yangın, duman veya yakıt kaçağı varsa güvenli mesafeye geçin ve acil servisi arayın.",
                "Kapalı alanda yakıt veya araç parçalarını yakmayın; zehirli gaz riski vardır.",
                "Konumunuzu paylaşın ve kurtarma ekiplerinin talimatlarını izleyin."
            )
        ),
        FieldProtocolCard(
            code = "FREKANS",
            title = "Acil iletişim başvurusu",
            bullets = listOf(
                "Türkiye'de acil yardım için 112'yi arayın.",
                "Deniz VHF Kanal 16 (156.800 MHz) uluslararası tehlike/çağrı kanalıdır.",
                "Havacılık acil frekansı 121.500 MHz'dir; yalnız uygun telsiz ve yetkiyle kullanın.",
                "Telsiz kullanım kurallarına ve yerel mevzuata uyun."
            )
        )
    )
}
