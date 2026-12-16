# Auralix R8 Release Hardening Rules

-repackageclasses 'o'
-allowaccessmodification

# Strip verbose debug/verbose logs in release builds while keeping warnings/errors minimal
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}

# Keep Cast OptionsProvider referenced via AndroidManifest meta-data
-keep class com.auralix.app.cast.CastOptionsProvider { *; }

# Keep domain models & repository compatibility serialization classes intact
-keep class com.auralix.app.model.** { *; }
-keep class com.auralix.app.domain.repository.AuthUser { *; }

# Google Play Integrity & GMS Tasks
-keep class com.google.android.play.core.integrity.** { *; }
-dontwarn com.google.android.play.core.integrity.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.**

# Preserve @JavascriptInterface bridge methods and annotations for release WebView runtimes
-keepattributes *Annotation*
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.auralix.app.data.youtube.YouTubeBotGuardRuntime$AndroidBgBridge { *; }
