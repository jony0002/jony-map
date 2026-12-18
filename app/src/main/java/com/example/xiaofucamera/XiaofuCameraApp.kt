package com.example.xiaofucamera

import android.app.Application
import com.example.xiaofucamera.core.BarometerAltitude
import com.example.xiaofucamera.core.DeviceOrientationSource
import com.example.xiaofucamera.data.map.MapEnvironment
import dagger.hilt.android.HiltAndroidApp

/**
 * 应用入口。
 * 原 APK 中对应 com.example.xiaofucamera.XiaofuCameraApp，标注 @HiltAndroidApp。
 */
@HiltAndroidApp
class XiaofuCameraApp : Application() {

    override fun onCreate() {
        // r56a 首屏口径起点：必须在这里（Application 第一行）而不是 Activity，
        // 否则 Hilt 注入、osmdroid 初始化这些固定开销会被算进"首屏之外"。
        com.example.xiaofucamera.core.bench.BenchProbe.onAppStart()
        super.onCreate()
        // osmdroid 全局配置（原 APK 有此初始化，反编译产物中丢失，按 osmdroid 文档要求补回）。
        // 配置内容在 data 层（MapEnvironment）：User-Agent 必须是包名，瓦片缓存指到私有目录。
        MapEnvironment.initialize(this)

        // 气压计常驻监听：卫星定位拿不到海拔时（室内/林下）用它兜底，见 BarometerAltitude
        BarometerAltitude.start(this)

        // 姿态来源（方位角 / 俯仰角 / 横滚角只有这一份，remap 换算也在里面）。
        // 这里只是把 Application Context 交给它，**不会注册传感器**：
        // 相机页/地图页用 rememberDeviceOrientation() 订阅（0→1 注册、1→0 注销），
        // 没有界面需要时传感器彻底停掉，见 DeviceOrientationSource 的类注释。
        DeviceOrientationSource.start(this)
        // D2.5 任务 2：无磁姿态源同样只记 Context（不注册），由 AR 页按引用计数启停
        com.example.xiaofucamera.core.GameRotationSource.start(this)

        // 12-06 补充包：现场日志按天落盘，**首段**写版本/机型/启动时间 + FOV 行占位。
        // 必须在这里（不是 Activity）：现场中途杀掉重进也要留下"这一次是什么版本启动的"。
        // FOV 行的实测值要等相机绑定才拿得到，由 CameraRepositoryImpl 补记。
        com.example.xiaofucamera.core.log.FieldLog.start(
            context = this,
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE
        )
    }
}
