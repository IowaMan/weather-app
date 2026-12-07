# Keep Android entry points and manifest-registered components
-keep class com.example.weather.MainActivity { *; }
-keep class com.example.weather.widget.WeatherWidgetProvider { *; }
-keep class com.example.weather.sync.WeatherSyncWorker { *; }

# Keep WorkManager CoroutineWorker constructors invoked via reflection
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep Navigation 3 @Serializable NavKey entries
-keep class com.example.weather.Main { *; }
-keep class com.example.weather.Main$$serializer { *; }
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
