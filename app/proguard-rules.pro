-keepattributes *Annotation*
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-keep class com.resic.music.data.remote.** { *; }
-dontwarn okhttp3.**
