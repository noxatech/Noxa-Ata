# NOXA_ATA Release R8 / ProGuard Kuralları

# Hata ayıklama ve saha teşhisleri için satır numaralarını koru
-keepattributes SourceFile,LineNumberTable
-keepattributes *Annotation*,InnerClasses,Signature,EnclosingMethod

# kotlinx.serialization koruma kuralları
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.noxa.ata.**$$serializer { *; }
-keepclassmembers class com.noxa.ata.** {
    *** Companion;
}
-keepclasseswithmembers class com.noxa.ata.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Serializable veri sınıfları ve enum değerleri
-keep @kotlinx.serialization.Serializable class com.noxa.ata.** { *; }
-keepclassmembers enum com.noxa.ata.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Android bileşenleri (Manifest bağlantılı)
-keep class com.noxa.ata.MainActivity { *; }
-keep class com.noxa.ata.service.NoxaEngineService { *; }

# Release derlemede gereksiz debug/verbose log sızıntısını önle (OPSEC)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
