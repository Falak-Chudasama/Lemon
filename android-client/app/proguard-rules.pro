# Lemon Production ProGuard / R8 Rules

# Keep kotlinx.serialization serializers and metadata (critical for Tailscale sync!)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.coconut.**$$serializer { *; }
-keepclassmembers class com.coconut.** {
    *** Companion;
}
-keepclasseswithmembers class com.coconut.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room Database
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# Android Components, Receivers & WorkManager Workers
-keep class com.coconut.CoconutApplication { *; }
-keep class com.coconut.MainActivity { *; }
-keep class com.coconut.policy.CoconutDeviceAdminReceiver { *; }
-keep class com.coconut.policy.PackageReconcileReceiver { *; }
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Data Models & Sync
-keep class com.coconut.data.** { *; }
-keep class com.coconut.sync.** { *; }
-keep class com.coconut.policy.PolicyResult { *; }
-keep class com.coconut.policy.PolicyCapabilities { *; }
-keep class com.coconut.dns.DnsTestResult { *; }
-keep class com.coconut.dns.DnsServerTelemetry { *; }

# OkHttp / Coroutines safe warnings suppression
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
