# Reglas de R8/ProGuard para build Release de AETHER (Google Play)

# Mantener nombres de línea para depuración de crashes en Play Console (retrace)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepattributes Signature,RuntimeVisibleAnnotations,AnnotationDefault,*Annotation*,InnerClasses,EnclosingMethod

# Modelos de datos y serialización JSON (Moshi / Retrofit / Room)
-keep class com.example.model.** { *; }
-keep class com.example.manager.GenerateContentRequest { *; }
-keep class com.example.manager.GenerationConfig { *; }
-keep class com.example.manager.Tool { *; }
-keep class com.example.manager.GoogleSearch { *; }
-keep class com.example.manager.Content { *; }
-keep class com.example.manager.Part { *; }
-keep class com.example.manager.Blob { *; }
-keep class com.example.manager.GenerateContentResponse { *; }
-keep class com.example.manager.Candidate { *; }
-keep class com.example.manager.GeminiApiService { *; }
-keep class com.squareup.moshi.** { *; }
-keep class kotlin.Metadata { *; }

# Room Database
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Retrofit & OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn retrofit2.**
-keepattributes *Annotation*
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# JavaMail / Android Mail (IMAP solo lectura)
-keep class javax.mail.** { *; }
-keep class com.sun.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class com.sun.activation.** { *; }
-dontwarn javax.mail.**
-dontwarn com.sun.mail.**
-dontwarn javax.activation.**
-dontwarn java.awt.**
-dontwarn java.beans.**

# MediaPipe & TensorFlow Lite (Visión local y Gemma 3)
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
-dontwarn com.google.mediapipe.**
-dontwarn org.tensorflow.**

# CameraX & Android AccessibilityService
-keep class com.example.accessibility.AetherScreenAccessibilityService { *; }
-keep class com.example.core.AetherCoreService { *; }
-keep class com.example.core.UpdateWorker { *; }
-keep class com.example.manager.ModelDownloadWorker { *; }

# Evitar warnings de Chaquopy opcional no compilado
-dontwarn com.chaquo.python.**
