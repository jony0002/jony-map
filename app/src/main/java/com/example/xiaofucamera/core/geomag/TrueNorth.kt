package com.example.xiaofucamera.core.geomag

/**
 * 真北 / 磁北的口径换算——**纯 JVM、零 Android 依赖**，可在单测里直接断言。
 *
 * ## 为什么需要这一层
 *
 * 全工程的「方位角」有两个参考基准，混用会造成**系统性常偏**（不是噪声、不是抖动）：
 *
 * | 来源 | 基准 | 谁在用 |
 * |---|---|---|
 * | [android.hardware.SensorManager.getOrientation]（`TYPE_ROTATION_VECTOR`） | **磁北** | 姿态源、EXIF `GPSImgDirection` / `GPSDestBearing`、XMP `GimbalYawDegree` |
 * | [com.example.xiaofucamera.core.ar.GeoMath.bearingDegrees]、地图、图斑坐标 | **真北** | 方位显示、视锥、AR 投影、水印「方位」 |
 *
 * 两者之差＝当地磁偏角 `D`（东偏为正）。WMM-2025 北京 `D ≈ −7.5°`：
 * 50m 处横向偏差 `50·tan(7.5°) ≈ 6.6m`——单这一项就吃掉 AR「可接受 ≤6m」的全部预算，
 * 而外观是「整层均匀转了一点」，极易被误判成磁力计噪声或手抖。
 *
 * ## 存储口径 vs 显示口径（**这是本类的核心约定**）
 *
 * - **存储不动**：EXIF `GPSImgDirection` / `GPSDestBearing` / XMP `GimbalYawDegree` 仍写**磁北**。
 *   这是行业事实标准（GIS/摄影软件按 `*Ref = "M"` 解析但不做地磁修正的默认，
 *   且历史照片全是这个口径），改了就要迁移存量数据。
 * - **显示统一真北**：App 内一切「给人看的方位」都走 [applyDeclination]。
 *   历史照片的旧值在**读取时**换算（[com.example.xiaofucamera.domain.model.PhotoMarkItem.trueAzimuth]），
 *   数据层零迁移。水印是印在照片上给人看的，也归这一类（[WatermarkAzimuth]）。
 *
 * 换句话说：**读的时候校正，写的时候不动。**
 *
 * @see MagneticDeclination 提供 `D` 的 Android 实现（WMM 模型、离线、无需网络）
 */
object TrueNorth {

    /**
     * 合理磁偏角上限（度）。
     *
     * 中国大陆实际范围约 −11° ~ +6°，全球极端区（近磁极）可达 ±30° 以上。
     * 这里只用来**拦住明显错误的输入**（传感器/坐标脏数据导致的离谱值），
     * 不做业务裁剪：超限只记日志，不改变换算结果。
     */
    const val PLAUSIBLE_LIMIT_DEG: Float = 45f

    /** 把任意角度归一化到 `[0, 360)`。非有限值按 0 处理。 */
    fun normalize360(deg: Float): Float {
        if (!deg.isFinite()) return 0f
        val r = deg % 360f
        return if (r < 0f) r + 360f else r
    }

    /**
     * 磁北方位角 → 真北方位角。
     *
     * @param magneticAzimuthDeg 磁北基准的方位角（旋转向量/罗盘读数，0=磁北，顺时针）
     * @param declinationDeg 当地磁偏角，**东偏为正、西偏为负**（`GeomagneticField.declination` 同此约定）
     * @return 真北基准的方位角，归一化到 `[0, 360)`
     */
    fun applyDeclination(magneticAzimuthDeg: Float, declinationDeg: Float): Float =
        normalize360(magneticAzimuthDeg + if (declinationDeg.isFinite()) declinationDeg else 0f)

    /** 磁偏角是否在合理范围内（用于日志告警，不用于裁剪）。 */
    fun isPlausibleDeclination(declinationDeg: Float): Boolean =
        declinationDeg.isFinite() && kotlin.math.abs(declinationDeg) <= PLAUSIBLE_LIMIT_DEG
}
