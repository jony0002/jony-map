package com.example.xiaofucamera.core.ar

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 无磁姿态解算（`TYPE_GAME_ROTATION_VECTOR`）。
 *
 * ## 为什么不用 `SensorManager.getOrientation`
 *
 * `getOrientation` 输出的是**欧拉角**（azimuth/pitch/roll），在 pitch 接近 ±90°
 * 时 azimuth 与 roll 在数学上不可分（万向锁）——本应用是竖拍看地面/桥面，
 * 俯角经常在 70°~90°，正好落在退化区。旧磁力计路径靠"pitch 接近垂直时
 * 方位角乱跳"这条已知现象活着（见 `DeviceOrientation` 注释），无磁路径不能继承这个病。
 *
 * 这里改为**直接从旋转矩阵取相机前向向量**再算方位角：
 * 前向向量永远良定义，方位角退化只发生在"镜头垂直朝天/朝地"这一个奇异点上，
 * 而且此时方位角本来就无意义（画面里没有水平方向可参照）。
 *
 * ## 坐标与符号（与既有链路逐位一致）
 *
 * Android 旋转矩阵 `R` 把**设备坐标**映射到世界坐标（X 东、Y 北、Z 天）。
 * 后置镜头指向设备 **−Z**，于是：
 * - 前向 `f = R·(0,0,−1) = (−R[2], −R[5], −R[8])`
 * - 方位角 `= atan2(fE, fN)`（北 0 顺时针）
 * - 仰角 `= asin(fU) = −asin(R[8])` —— 与 `DeviceOrientationSource` 的 `elevation` 同式
 * - 横滚 `= atan2(R[3], R[0])` —— 与 `−values[2]`（remap 后）代数等价，已单测锚定
 *
 * 这三条与磁力计路径**同口径**，所以两条路径可以随时切换而画面不翻。
 *
 * ## 方位角的"绝对零点"是任意的
 *
 * GAME_ROTATION_VECTOR 不含磁力计，它的偏航零点由**启动瞬间**的姿态决定，
 * 每次启动都不同。因此本类输出的 `azimuthDeg` 只是"相对零点的角度"，
 * 必须由初始对齐（行走 GNSS 轨迹航向 / 一键对齐）给出 `headingOffsetDeg`，
 * 才能变成真北方位角。见 [GameRotationAligner]。
 */
object GameRotationMath {

    /**
     * 解算结果。
     *
     * @property azimuthDeg 相对零点方位角（0~360），**不是真北**
     * @property pitchFromVerticalDeg 仰角（抬头为正，与 `DeviceOrientation.pitchFromVertical` 同号）
     * @property rollDeg 横滚（与 `DeviceOrientation.roll` 同号）
     * @property azimuthReliable 镜头是否接近垂直（此时水平方向退化，方位角仅供参考）
     */
    data class Attitude(
        val azimuthDeg: Double,
        val pitchFromVerticalDeg: Double,
        val rollDeg: Double,
        val azimuthReliable: Boolean
    )

    /** 方位角退化阈值（度）：|仰角| 超过它时水平分量太小，方位角噪声急剧放大。 */
    const val AZIMUTH_DEGENERATE_ELEVATION_DEG: Double = 88.0

    /**
     * 旋转向量（四元数 x,y,z + 隐含 w）→ 姿态。
     *
     * @param rotationVector 长度 ≥3；不足 4 时按 `w = sqrt(1−|v|²)` 补全（与 Android 同口径）
     */
    fun fromRotationVector(rotationVector: FloatArray): Attitude? {
        if (rotationVector.size < 3) return null
        val x = rotationVector[0].toDouble()
        val y = rotationVector[1].toDouble()
        val z = rotationVector[2].toDouble()
        val w = if (rotationVector.size >= 4) {
            rotationVector[3].toDouble()
        } else {
            val sq = 1.0 - (x * x + y * y + z * z)
            if (sq <= 0.0) return null
            sqrt(sq)
        }
        return fromQuaternion(x, y, z, w)
    }

    /** 四元数（x,y,z,w）→ 姿态。 */
    fun fromQuaternion(x: Double, y: Double, z: Double, w: Double): Attitude {
        val norm = sqrt(x * x + y * y + z * z + w * w)
        if (norm <= 1e-12 || !norm.isFinite()) {
            return Attitude(0.0, 0.0, 0.0, azimuthReliable = false)
        }
        val qx = x / norm
        val qy = y / norm
        val qz = z / norm
        val qw = w / norm
        val r = doubleArrayOf(
            1.0 - 2.0 * (qy * qy + qz * qz), 2.0 * (qx * qy - qz * qw), 2.0 * (qx * qz + qy * qw),
            2.0 * (qx * qy + qz * qw), 1.0 - 2.0 * (qx * qx + qz * qz), 2.0 * (qy * qz - qx * qw),
            2.0 * (qx * qz - qy * qw), 2.0 * (qy * qz + qx * qw), 1.0 - 2.0 * (qx * qx + qy * qy)
        )
        return fromRotationMatrix(r)
    }

    /**
     * 旋转矩阵（行主序 9 元，world←device）→ 姿态。
     *
     * 直接取前向向量，**不做欧拉分解**（见类注释）。
     */
    fun fromRotationMatrix(r: DoubleArray): Attitude {
        if (r.size < 9) return Attitude(0.0, 0.0, 0.0, azimuthReliable = false)
        // 后置镜头 = 设备 −Z；世界 X 东 / Y 北 / Z 天
        val fEast = -r[2]
        val fNorth = -r[5]
        val fUp = -r[8]
        val horizontal = sqrt(fEast * fEast + fNorth * fNorth)
        val azimuth = if (horizontal < 1e-9) 0.0 else normalize360(
            Math.toDegrees(atan2(fEast, fNorth))
        )
        val elevation = Math.toDegrees(asin(fUp.coerceIn(-1.0, 1.0)))
        // 横滚：设备 +Y（屏幕向上）相对"图像向上"的夹角（推导见 [imageRoll]）
        val roll = imageRoll(
            deviceUp = doubleArrayOf(r[1], r[4], r[7]),
            forward = doubleArrayOf(fEast, fNorth, fUp)
        )
        return Attitude(
            azimuthDeg = azimuth,
            pitchFromVerticalDeg = elevation,
            rollDeg = roll,
            azimuthReliable = abs(elevation) < AZIMUTH_DEGENERATE_ELEVATION_DEG
        )
    }

    /**
     * 图像横滚（度）。
     *
     * 定义：把设备 +Y（屏幕向上）投影到像平面，量它与"像平面内的世界竖直方向"的夹角。
     * 符号与现场约定一致（`DeviceOrientation` 实测记录）：**手机顺时针转 90°（顶部朝右）
     * → roll = −90°**；竖直持机镜头朝任意水平方向 → 0°。
     *
     * 为什么不用欧拉角：`getOrientation` 的 roll 在 |pitch|→90° 时与方位角耦合，
     * 而本应用常把手机压到 70°~90° 俯角。
     */
    private fun imageRoll(deviceUp: DoubleArray, forward: DoubleArray): Double {
        // right = normalize(forward × 世界天顶)
        val rx = forward[1]
        val ry = -forward[0]
        val rn = sqrt(rx * rx + ry * ry)
        if (rn < 1e-9) return 0.0 // 镜头垂直朝天/朝地：像平面内没有"水平右"可参照
        val right = doubleArrayOf(rx / rn, ry / rn, 0.0)
        // up' = right × forward（像平面内的"上"）
        val ux = right[1] * forward[2] - right[2] * forward[1]
        val uy = right[2] * forward[0] - right[0] * forward[2]
        val uz = right[0] * forward[1] - right[1] * forward[0]
        val x = deviceUp[0] * right[0] + deviceUp[1] * right[1] + deviceUp[2] * right[2]
        val y = deviceUp[0] * ux + deviceUp[1] * uy + deviceUp[2] * uz
        return -Math.toDegrees(atan2(x, y))
    }

    /** 归一化到 `[0, 360)`。 */
    fun normalize360(v: Double): Double {
        if (!v.isFinite()) return 0.0
        return ((v % 360.0) + 360.0) % 360.0
    }

    /** 归一化到 `(−180, 180]`。 */
    fun normalizeSigned(v: Double): Double {
        if (!v.isFinite()) return 0.0
        val n = normalize360(v)
        return if (n > 180.0) n - 360.0 else n
    }

    /**
     * 把相对方位角 + 对齐偏移 → 真北方位角。
     *
     * @param rawAzimuthDeg 相对零点方位角
     * @param headingOffsetDeg 对齐偏移（= 行走航向 − 对齐瞬间的原始方位角）
     */
    fun absoluteAzimuth(rawAzimuthDeg: Double, headingOffsetDeg: Double): Double =
        normalize360(rawAzimuthDeg + headingOffsetDeg)

    /**
     * 由"已知真北航向"与"同一时刻的原始方位角"求对齐偏移。
     *
     * @return 偏移（度，`(−180, 180]`）；任一输入非有限时返回 null
     */
    fun alignmentOffset(rawAzimuthDeg: Double, trueHeadingDeg: Double): Double? {
        if (!rawAzimuthDeg.isFinite() || !trueHeadingDeg.isFinite()) return null
        return normalizeSigned(trueHeadingDeg - rawAzimuthDeg)
    }
}
