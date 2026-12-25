# Keep kotlinx.serialization serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.personal.lingdong.**$$serializer { *; }
-keepclassmembers class com.personal.lingdong.** {
    *** Companion;
}
-keepclasseswithmembers class com.personal.lingdong.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep WebView JS bridge methods
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Keep Eclipse Paho MQTTv3
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**

# Keep AMap 3D Map & Search SDK (required when R8 minify is enabled on release)
-keep class com.amap.api.** { *; }
-keep class com.autonavi.** { *; }
-keep class com.loc.** { *; }
-dontwarn com.amap.api.**
-dontwarn com.autonavi.**
-dontwarn com.loc.**

# Suppress compile-only ErrorProne annotations referenced by Tink (androidx.security.crypto)
-dontwarn com.google.errorprone.annotations.**

