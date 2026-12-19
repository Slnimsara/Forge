# Keep kotlinx.serialization generated classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.nexora.forge.**$$serializer { *; }
-keepclassmembers class com.nexora.forge.** {
    *** Companion;
}
-keepclasseswithmembers class com.nexora.forge.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# OkHttp / Okio
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Keep WebView JS interfaces if added later
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
