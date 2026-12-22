# Keep JNI native bridge methods & signatures intact for liblinuxcore_pty.so
-keep class com.example.linux.nativebridge.NativePtyBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Room entities / DAOs / database constructors
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# OkHttp & Kotlin Coroutines optional warnings
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**

# Tukaani XZ decompression
-keep class org.tukaani.xz.** { *; }

# Keep stack trace line numbers for crash debugging
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
