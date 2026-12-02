# Keep Room entities, DAOs, and AI domain enums intact during release minification
-keep class com.gyama.app.data.local.** { *; }
-keep class com.gyama.app.core.ai.** { *; }
-dontwarn org.jetbrains.annotations.**
