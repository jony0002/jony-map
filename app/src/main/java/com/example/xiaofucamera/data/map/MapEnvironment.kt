package com.example.xiaofucamera.data.map

import android.content.Context
import org.osmdroid.config.Configuration
import java.io.File

/**
 * osmdroid 全局环境初始化。
 *
 * 原本直接写在 `XiaofuCameraApp.onCreate()` 里——那是表现层（Application）在替数据层
 * 做平台配置。现在配置内容留在 data 层，Application 只留一行调用。
 *
 * 两条都是 osmdroid 文档的硬性要求：
 * 1) User-Agent 必须与应用包名一致，瓦片服务器会拒绝默认的 "osmdroid"；
 * 2) 瓦片缓存指到应用私有目录，避免写到外部共享存储。
 */
object MapEnvironment {

    /**
     * 幂等：`Configuration.getInstance()` 是进程级单例，重复调用只是重复赋值。
     * 必须在任何 MapView 创建之前完成。
     */
    fun initialize(context: Context) {
        val configuration = Configuration.getInstance()
        configuration.userAgentValue = context.packageName
        configuration.osmdroidBasePath = File(context.cacheDir, "osmdroid")
        configuration.osmdroidTileCache = File(context.cacheDir, "osmdroid/tiles")
    }
}
