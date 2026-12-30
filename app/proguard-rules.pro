# BaleCast TV release keep rules for R8.

-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, AnnotationDefault
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# App entry points referenced from the manifest / layouts.
-keep class com.balecast.tv.BaleCastApp { *; }
-keep class com.balecast.tv.MainActivity { *; }
-keep class com.balecast.tv.player.PlayerActivity { *; }
-keep class com.balecast.tv.server.LanServerService { *; }

# JSON models are serialized by hand, but keep names used by status payloads.
-keep class com.balecast.tv.server.** { *; }
-keep class com.balecast.tv.extract.** { *; }
-keep class com.balecast.tv.net.** { *; }
-keep class com.balecast.tv.sniff.** { *; }
-keep class com.balecast.tv.data.** { *; }

# Conscrypt JNI + provider lookup.
-keep class org.conscrypt.** { *; }
-dontwarn org.conscrypt.**
-keepclasseswithmembernames class * {
    native <methods>;
}

# Media3 / ExoPlayer use reflection for renderers and extractors.
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# OkHttp / Okio platform lookups.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-keep class okhttp3.** { *; }
-keep interface okhttp3.** { *; }
-keep class okio.** { *; }

# ZXing QR encoder.
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Android JSON used by Bilibili / history / resume stores.
-keep class org.json.** { *; }
