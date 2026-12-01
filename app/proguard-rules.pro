# ==============================================================================
# OpenList Android R8 / ProGuard Optimization & Keep Rules
# ==============================================================================

# Preserve annotations, generic type signatures, and enclosing metadata
-keepattributes *Annotation*, InnerClasses, EnclosingMethod, Signature
-keepattributes RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, AnnotationDefault

# ------------------------------------------------------------------------------
# 1. Kotlinx Serialization
# ------------------------------------------------------------------------------
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}

-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepnames class <2>$$serializer

-keepclassmembers class **$$serializer {
    <init>();
    *** descriptor;
    *** serialize(...);
    *** deserialize(...);
    *** childSerializers(...);
    *** typeParametersSerializers(...);
}

-keep,includedescriptorclasses class com.openlist.android.**$$serializer { *; }
-keepclassmembers class com.openlist.android.** {
    *** Companion;
}
-keepclasseswithmembers class com.openlist.android.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep DTOs, Room Entities/DAOs, and Serializable Domain Models
-keep class com.openlist.android.data.remote.dto.** { *; }
-keep class com.openlist.android.data.local.db.** { *; }
-keep class com.openlist.android.domain.model.** { *; }

# ------------------------------------------------------------------------------
# 2. Retrofit2 & OkHttp3 (R8 Full Mode Compatible)
# ------------------------------------------------------------------------------
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>

-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.Unit

-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn org.checkerframework.**

# ------------------------------------------------------------------------------
# 3. AndroidX Media3 (ExoPlayer, HLS, DASH, Session, OkHttp DataSource)
# ------------------------------------------------------------------------------
-keep class androidx.media3.** { *; }
-keep class com.openlist.android.service.** { *; }
-dontwarn androidx.media3.**

# ------------------------------------------------------------------------------
# 4. Coil (Singleton ImageLoader, Hardware/GIF/Video Decoders, Fetchers)
# ------------------------------------------------------------------------------
-keep class * implements coil.ImageLoaderFactory { *; }
-keep class * implements coil.EventListener$Factory { *; }
-keep class * implements coil.decode.Decoder$Factory { *; }
-keep class * implements coil.fetch.Fetcher$Factory { *; }
-keep class coil.util.** { *; }
-dontwarn coil.**

# ------------------------------------------------------------------------------
# 5. AndroidX Room, WorkManager & ZXing
# ------------------------------------------------------------------------------
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

-keepclassmembers class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

-dontwarn com.google.zxing.**
