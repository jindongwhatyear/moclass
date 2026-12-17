-keep class com.moning.kebiao.data.db.entity.** { *; }
-keep class com.moning.kebiao.data.model.** { *; }
-keepclassmembers class * implements kotlinx.serialization.KSerializer { *; }
-keep class kotlinx.serialization.json.** { *; }
-dontwarn kotlinx.serialization.**

# Android 16 实时通知（Live Updates）通过反射调用框架方法保留，
# 避免 release 构建下方法名被优化导致 NoSuchMethodException。
-keepclassmembers class android.app.NotificationManager {
    public boolean canPostPromotedNotifications();
}
-keepclassmembers class android.app.Notification$Builder {
    public android.app.Notification$Builder setRequestPromotedOngoing(boolean);
    public android.app.Notification$Builder setShortCriticalText(java.lang.String);
}
