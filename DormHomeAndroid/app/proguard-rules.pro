# Keep kotlinx.serialization & reflection metadata
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.sakiyui.dormhome.**$$serializer { *; }
-keepclassmembers class com.sakiyui.dormhome.** {
    *** Companion;
}
-keepclasseswithmembers class com.sakiyui.dormhome.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.sakiyui.dormhome.core.network.** { *; }
-keep class com.sakiyui.dormhome.core.storage.** { *; }
-keep class com.sakiyui.dormhome.core.modules.ServiceModuleKind { *; }

# OkHttp / Okio optional platform classes
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
