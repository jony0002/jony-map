package com.example.xiaofucamera.domain.model

/**
 * 一次定位结果。
 *
 * 存在的理由：`android.location.Location` 是平台类型，直接让它穿过 domain 会让领域层
 * 粘上 Android（架构不变式里的老债，不该再添新的）。这里只取水印/地图真正用到的四个字段。
 *
 * 与 [PhotoMetadata] 的区别：那是「拍摄瞬间」的一次性快照，本类是「当前实时读数」。
 * 两者刻意不复用同一个类型——取值时刻不同是语义差异，不是重复。
 */
data class GeoFix(
    val latitude: Double,
    val longitude: Double,
    /**
     * 设备上报的海拔（米）。
     *
     * null 的含义是「本次定位不含高度」（室内/纯基站定位常见），
     * 与「海拔为 0」是两件事——0 米在珠三角是合法读数，不能当缺失处理。
     * 0.5 米以下的噪声判定不在这里，统一由 [com.example.xiaofucamera.domain.altitude.AltitudeResolver] 负责。
     */
    val altitudeMeters: Double? = null,
    /** 水平精度（米），0 表示设备未提供。 */
    val accuracyMeters: Float = 0f,
    /**
     * 地面速度（米/秒）；`null` = 设备未提供（`Location.hasSpeed()` = false）。
     *
     * 存在的理由：行走方向校准（D2）要判「站着还是走着」。由相邻定位点位移反推速度
     * 在 2s 采样、5~10m 精度下噪声可达 2.5m/s，完全不能用；平台速度是多普勒/载波相位
     * 推算的，量级正确。没有它时校准器退化为「位移小于半个精度半径」的代理判据
     * （见 `WalkDirectionCalibrator.isStaticSegment`）。
     */
    val speedMps: Double? = null,
    /**
     * 行进方向（度，真北顺时针，0~360）；`null` = 设备未提供（`Location.hasBearing()` = false）。
     *
     * 存在的理由（v0.2.6 / P0-3）：CSV 的 `gnss_course_deg` 要的是**实时**定位航向。
     * 原来那一列记的是"最近一次行走校准用的航向"，只在那一瞬间有值，其余全空，
     * 导致现场"磁力计 vs 陀螺 vs GNSS"三路对照根本做不出来。
     *
     * ⚠️ 静止时 `bearing` 常是**上一次运动的残留**（`hasBearing()` 仍为 true），
     * 所以它只作诊断参考，不能拿来当"手机朝向"。
     */
    val bearingDegrees: Double? = null,
    /** 定位时刻（epoch millis），0 表示未知。 */
    val timeMillis: Long = 0L,
    /**
     * 来源 provider（`"gps"` / `"network"` / …）。0.8.7（R44）新增：
     * 屏显/日志/原点判定/CSV 必须同源看到"这一帧到底是谁给的"。
     */
    val provider: String? = null,
    /**
     * 是否为降级解（NETWORK 兜底）。`true` 时**只供显示**，不参与 AR 估计器、
     * NewFixGate、OriginRecordWindow、OriginSampler 与原点合格判定。
     */
    val degraded: Boolean = false
)
