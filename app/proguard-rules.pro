# Keep LGPL-2.1 jump3r MP3 encoder unobfuscated so it remains identifiable and replaceable.
-keep class de.sciss.jump3r.** { *; }
-dontwarn de.sciss.jump3r.**

# Keep FileProvider, Service & MainActivity referenced by AndroidManifest.xml
-keep class com.soundcut.app.export.AudioFileProvider { *; }
-keep class com.soundcut.app.MainActivity { *; }
-keep class com.soundcut.app.service.ExtractionForegroundService { *; }

# Keep Lottie animation engine
-keep class com.airbnb.lottie.** { *; }
-dontwarn com.airbnb.lottie.**

# Zero-cost Release stripping of verbose/debug Android logcat calls
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
}
