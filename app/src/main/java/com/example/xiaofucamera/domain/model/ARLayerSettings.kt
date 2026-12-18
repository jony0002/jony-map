package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * AR 图层设置。
 * 还原自 jadx 反编译产物 ARLayerSettings.java（原类带 Companion.serializer()，故标注 @Serializable）。
 */
@Serializable
data class ARLayerSettings(
    /**
     * AR 叠加总开关（v0.2.4 批复一：相机页顶栏图标与设置页「AR 实景叠加」共用）。
     *
     * **默认 true**：升级前 AR 环是"有选中图斑就画"，等于恒开；把默认设成 false
     * 会让老用户（以及现场正在做 A/B/C 校准的人）升级后突然看不到环，误判成功能坏了。
     * 默认保持开 = 升级前后行为一致；要省电的用户自己关一次即可（关掉后整块不进入
     * 组合：投影循环不跑、右上角浮窗不出现）。
     */
    val enabled: Boolean = true,
    val maxRenderDistance: Double = 5000.0,
    val showLabels: Boolean = true,
    val lineWidth: Float = 3.0f
)
