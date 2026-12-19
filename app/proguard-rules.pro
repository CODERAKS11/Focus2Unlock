# Add project specific ProGuard rules here.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep Room entities & DAOs
-keep class com.example.data.** { *; }

# Keep Android components declared in Manifest
-keep public class * extends android.app.Service
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.app.admin.DeviceAdminReceiver
-keep public class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver

# Keep ViewModels created by Factory
-keep class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# Keep WorkManager workers
-keep class * extends androidx.work.ListenableWorker {
    <init>(android.content.Context, androidx.work.WorkerParameters);
}
