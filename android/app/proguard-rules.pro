# Keep Room entities and DAOs intact during release minification
-keep class com.gyama.app.data.local.** { *; }
-dontwarn org.jetbrains.annotations.**
