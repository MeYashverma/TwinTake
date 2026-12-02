# Keep Camera2 / MediaCodec callback entry points (called from framework threads).
-keep class com.twintake.camera.camera.** { *; }
-keep class com.twintake.camera.record.** { *; }
-dontwarn org.jetbrains.annotations.**
