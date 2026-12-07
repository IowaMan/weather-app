# Keep Android entry points and manifest-registered components
-keep class com.example.weather.MainActivity { *; }
-keep class com.example.weather.widget.WeatherWidgetProvider { *; }
-keep class com.example.weather.sync.WeatherSyncWorker { *; }

# Keep WorkManager CoroutineWorker, Room WorkDatabase_Impl, and App Startup Initializers (AGP 9 R8 full mode)
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}
-keep class androidx.work.impl.WorkDatabase_Impl {
    public <init>();
}
-keep class * implements androidx.startup.Initializer {
    public <init>();
}

# Keep Navigation 3 @Serializable NavKey entries
-keep class com.example.weather.Main { *; }
-keep class com.example.weather.Main$$serializer { *; }
-keep class * implements androidx.navigation3.runtime.NavKey { *; }
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontnote kotlinx.serialization.**
