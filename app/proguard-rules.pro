# kotlinx.serialization: сохраняем сгенерированные сериализаторы моделей API.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**
-keepclassmembers class ru.nasmenu.core.** {
    *** Companion;
}
-keepclasseswithmembers class ru.nasmenu.core.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class ru.nasmenu.core.**$$serializer { *; }

# OkHttp
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# osmdroid
-dontwarn org.osmdroid.**
-keep class org.osmdroid.** { *; }

# Tink (security-crypto)
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# RuStore Push (сборка с -Pnasmenu.rustorePush=true): модели SDK передаются между процессами.
-keep public class com.vk.push.** extends android.os.Parcelable
-dontwarn com.vk.push.**
-dontwarn ru.rustore.sdk.**
