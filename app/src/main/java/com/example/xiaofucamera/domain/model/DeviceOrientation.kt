package com.example.xiaofucamera.domain.model

import com.example.xiaofucamera.core.geomag.TrueNorth

/**
 * 设备姿态：方位角（0-360）、俯仰角（相对水平，0=镜头水平，负=向下俯视）与横滚角。
 *
 * 方位角的约定由实测确定（`SensorManager.remapCoordinateSystem(AXIS_X, AXIS_Z)` 后取
 * `getOrientation`）：**0=磁北，顺时针递增，等于后置镜头指向**。
 * 探针实测：竖屏直立镜头朝北=0 / 朝东=90 / 朝南=180 / 朝西=270；
 * 顺时针横屏（顶部朝右）roll=-90；反向竖屏 roll=±180；镜头朝天 pitch=+90、朝地 pitch=-90。
 * 镜头接近垂直（|pitch|≈90）时方位角在数学上退化，读数会在 180 附近乱跳，属预期。
 *
 * ## ⚠️ 两个方位角，别用错
 *
 * - [azimuth]：**磁北**基准。`TYPE_ROTATION_VECTOR` 的原生读数，
 *   **存储口径**——EXIF `GPSImgDirection` / XMP `GimbalYawDegree` / 水印「方位」都写它。
 * - [trueAzimuth]：**真北**基准（= [azimuth] + [declinationDeg]）。
 *   **显示口径**——十字标、视锥、相片标记箭头、AR 叠加一律用它。
 *
 * 混用的后果是整层方位均匀偏 `D`（WMM-2025 北京 7.5°，50m 处横向 6.6m），
 * 且看起来像抖动而不像系统偏。约定细节见 [TrueNorth]。
 */
data class DeviceOrientation(
    val azimuth: Float = 0f,
    val pitchFromVertical: Float = 0f,
    val roll: Float = 0f,
    /**
     * 是否已收到过传感器数据。
     * 没有磁力计/传感器被禁用时 azimuth 会一直停在 0，若直接展示就成了「正北 0°」的假值，
     * 所以调用方要先判这个标志。
     */
    val valid: Boolean = false,
    /**
     * 当地磁偏角（度，东正西负），由 [com.example.xiaofucamera.core.DeviceOrientationSource]
     * 在出帧时填入。尚未拿到定位时为 0，此时 [trueAzimuth] 与 [azimuth] 相等
     * （= 行为与加修正前逐位一致，不会凭空偏移）。
     */
    val declinationDeg: Float = 0f,
    /**
     * 磁力计精度档位（`SensorManager.SENSOR_STATUS_*` 原值 0~3）。
     *
     * [SENSOR_ACCURACY_UNKNOWN] 表示**还没收到过** `onAccuracyChanged` 回调——与
     * `SENSOR_STATUS_UNRELIABLE`（0）不是同一件事：前者是"不知道"，后者是"知道很差"。
     * 两者必须区分，否则刚进页面就会把角标压成最差档（见 [com.example.xiaofucamera.core.ar.OverlayConfidenceEvaluator]）。
     *
     * 这一档位是**航向不确定度**的唯一来源：`ROTATION_VECTOR` 本身不报角度误差，
     * 只能由档位折算（HIGH→3° / MEDIUM→8° / LOW→15° / 其它→25°）。
     */
    val sensorAccuracy: Int = SENSOR_ACCURACY_UNKNOWN
) {
    /**
     * 真北方位角（显示口径）。**一切给人看的方位都用这个**，
     * 只有写 EXIF/XMP 时才用 [azimuth]。
     */
    val trueAzimuth: Float
        get() = TrueNorth.applyDeclination(azimuth, declinationDeg)

    companion object {
        /** [sensorAccuracy] 的"未知"哨兵值（还没收到 `onAccuracyChanged`）。 */
        const val SENSOR_ACCURACY_UNKNOWN: Int = -1
    }
}
