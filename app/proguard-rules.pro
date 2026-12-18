# 混淆规则
# 说明：当前 release 构建默认关闭混淆（isMinifyEnabled = false）。
# 若后续开启，请保留以下条目。

# 保留 Hilt 生成代码
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }

# 保留 kotlinx.serialization 生成代码与模型
-keepclassmembers class com.example.xiaofucamera.domain.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.xiaofucamera.domain.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.xiaofucamera.domain.model.**$$serializer { *; }

# CameraX
-keep class androidx.camera.core.** { *; }

# osmdroid
-keep class org.osmdroid.** { *; }
-dontwarn org.osmdroid.**

# 保留自定义 Application 与 Activity
-keep class com.example.xiaofucamera.XiaofuCameraApp { *; }
-keep class com.example.xiaofucamera.MainActivity { *; }
