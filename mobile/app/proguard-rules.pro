# Conservar números de línea y SourceFile para reportes de Google Play Console (mapping.txt)
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod
-renamesourcefileattribute SourceFile

# Gson y modelos de datos / serialización de respaldo
-keep class com.google.gson.** { *; }
-keep class com.cobrix.pocket.data.model.** { *; }
-keep class com.cobrix.pocket.utils.BackupManager$* { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Servicios y BroadcastReceivers declarados en AndroidManifest / dinámicos
-keep public class * extends android.service.notification.NotificationListenerService
-keep public class * extends android.content.BroadcastReceiver
-keep public class * extends android.app.Activity

# ViewBinding y vistas personalizadas XML
-keep class com.cobrix.pocket.ui.ConfettiView { *; }
-keep class com.cobrix.pocket.ui.DonutProgressView { *; }
-keepclassmembers class * implements androidx.viewbinding.ViewBinding {
    public static *** inflate(...);
    public static *** bind(...);
}

# Biometric y AndroidX Core
-keep class androidx.biometric.** { *; }
-keep class com.google.zxing.** { *; }

# Coroutines
-dontwarn kotlinx.coroutines.**
-dontwarn sun.misc.Unsafe

# Google Play Billing Client
-keep class com.android.billingclient.** { *; }
-dontwarn com.android.billingclient.**

# TextToSpeech y Soundbox (Voz en segundo plano sin alteración por R8)
-keep class com.cobrix.pocket.utils.SoundHelper { *; }
-keep interface android.speech.tts.TextToSpeech$OnInitListener { *; }
-keep class * implements android.speech.tts.TextToSpeech$OnInitListener { *; }
-keep class * extends android.speech.tts.UtteranceProgressListener { *; }
-keepclassmembers class android.speech.tts.TextToSpeech { *; }
-keepclassmembers class * {
    void onInit(int);
}

