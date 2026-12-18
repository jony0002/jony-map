package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.domain.model.DeviceOrientation
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 相机位姿（与桌面端 `photo_ar_projector.camera_basis` 完全同口径）。
 *
 * ## 角度约定（**改这里之前先读三遍**）
 *
 * | 字段 | 语义 | 范围 |
 * |---|---|---|
 * | [yawDeg] | 罗盘航向，**北 0° 顺时针** | 0~360 |
 * | [pitchDeg] | **俯角**：水平 0°，天底 +90°，抬头为负 | −180~90 |
 * | [rollDeg] | 横滚，绕视轴右手为正 | −180~180 |
 *
 * ⚠️ **本项目 [DeviceOrientation.pitchFromVertical] 是「仰角」口径**（抬头为正、低头为负），
 * 与这里的「俯角」符号相反。换算只在 [fromDeviceOrientation] 一处发生：
 * `pitchDeg = −pitchFromVertical`。写反的直接后果是图斑投到天上，而不是报错——
 * 所以不要把符号换算散到调用方。
 *
 * ## 为什么 roll 在接近天底时被强制归零
 *
 * pitch→90° 时 yaw 与 roll 在像平面内耦合（图像内的旋转等于二者组合，数学上不可分），
 * 此时保留 roll 会让同一姿态产生两套等价解、画面抖动。桌面端同样处理（GIMBAL_LOCK_EPS）。
 * 手持场景几乎不会出现 pitch≈90（要完全俯视地面），此项主要是防御性一致。
 */
data class CameraPose(
    val lonDeg: Double,
    val latDeg: Double,
    val altM: Double,
    val yawDeg: Double,
    val pitchDeg: Double,
    val rollDeg: Double
) {

    /** 是否处于「万向锁」区间（俯角接近天底）。 */
    fun isGimbalLocked(): Boolean = abs(pitchDeg - 90.0) < GIMBAL_LOCK_EPS_DEG

    /**
     * 姿态 → ENU 下的正交基。
     *
     * 构造顺序（与桌面端逐字一致）：
     * 1. 机头朝北：forward₀=(0,1,0)、right₀=(1,0,0)、up₀=(0,0,1)；
     * 2. 俯仰：绕东轴旋转 **−pitch**（俯角正=向下 → 视轴 z 分量变负）；
     * 3. 偏航：绕天轴旋转 **−yaw**（罗盘顺时针 = ENU 数学负向）；
     * 4. 滚转：在像平面内绕视轴旋转 roll。
     *
     * @return `[right, up, forward]`，每个元素是 ENU 下的单位向量 [E,N,U]。
     *   三者两两点积为 0、模长为 1（单测锚定）。
     */
    fun basis(): Array<DoubleArray> {
        val effectiveRoll = if (isGimbalLocked()) 0.0 else rollDeg
        // Rz(−yaw) · Rx(−pitch)：行主序手写，避免引入矩阵库
        val yawRad = Math.toRadians(-yawDeg)
        val pitchRad = Math.toRadians(-pitchDeg)
        val cy = cos(yawRad)
        val sy = sin(yawRad)
        val cp = cos(pitchRad)
        val sp = sin(pitchRad)
        // rz = [[cy,-sy,0],[sy,cy,0],[0,0,1]]；rx = [[1,0,0],[0,cp,-sp],[0,sp,cp]]
        val m00 = cy
        val m01 = -sy * cp
        val m02 = sy * sp
        val m10 = sy
        val m11 = cy * cp
        val m12 = -cy * sp
        val m20 = 0.0
        val m21 = sp
        val m22 = cp

        // 基向量 = 矩阵的**列**：m·(1,0,0)=第一列、m·(0,1,0)=第二列、m·(0,0,1)=第三列
        var right = doubleArrayOf(m00, m10, m20)          // m·(1,0,0)
        var up = doubleArrayOf(m02, m12, m22)             // m·(0,0,1)
        val forward = doubleArrayOf(m01, m11, m21)        // m·(0,1,0)

        if (effectiveRoll != 0.0) {
            val rollRad = Math.toRadians(effectiveRoll)
            val c = cos(rollRad)
            val s = sin(rollRad)
            val r2 = doubleArrayOf(
                c * right[0] + s * up[0],
                c * right[1] + s * up[1],
                c * right[2] + s * up[2]
            )
            val u2 = doubleArrayOf(
                -s * right[0] + c * up[0],
                -s * right[1] + c * up[1],
                -s * right[2] + c * up[2]
            )
            right = r2
            up = u2
        }
        return arrayOf(right, up, forward)
    }

    companion object {

        /** 万向锁阈值（度）：|pitch − 90| 小于此值视为垂直下视。 */
        const val GIMBAL_LOCK_EPS_DEG: Double = 0.5

        /**
         * 设备姿态 + 当前位置 → 相机位姿。
         *
         * @param azimuthDeg 方位角（度，北 0 顺时针，= 后置镜头指向）。
         *   ⚠️ 必须是**真北**基（[DeviceOrientation.trueAzimuth]）——投影的世界坐标系
         *   （ENU）以真北为 +Y，喂磁北会整层绕竖直轴偏一个磁偏角。
         * @param pitchFromVerticalDeg **仰角**（度，抬头为正）——来自
         *   [DeviceOrientation.pitchFromVertical]，本函数内取反为俯角
         * @param rollDeg 横滚角（度）
         */
        fun fromDeviceOrientation(
            azimuthDeg: Float,
            pitchFromVerticalDeg: Float,
            rollDeg: Float,
            lonDeg: Double,
            latDeg: Double,
            altM: Double
        ): CameraPose = CameraPose(
            lonDeg = lonDeg,
            latDeg = latDeg,
            altM = altM,
            yawDeg = ((azimuthDeg.toDouble()) % 360.0 + 360.0) % 360.0,
            pitchDeg = -pitchFromVerticalDeg.toDouble(),
            rollDeg = rollDeg.toDouble()
        )

        /** [fromDeviceOrientation] 的便利重载（姿态源对象直接传入，自动取真北口径）。 */
        fun fromDeviceOrientation(
            orientation: DeviceOrientation,
            lonDeg: Double,
            latDeg: Double,
            altM: Double
        ): CameraPose = fromDeviceOrientation(
            azimuthDeg = orientation.trueAzimuth,
            pitchFromVerticalDeg = orientation.pitchFromVertical,
            rollDeg = orientation.roll,
            lonDeg = lonDeg,
            latDeg = latDeg,
            altM = altM
        )

        /**
         * 由「俯角」直接构造（内部/单测用）。
         *
         * 与 [fromDeviceOrientation] 的区别：这里不做符号换算，pitchDownDeg
         * 已经是桌面端口径的俯角。
         */
        fun of(
            lonDeg: Double,
            latDeg: Double,
            altM: Double,
            yawDeg: Double,
            pitchDownDeg: Double,
            rollDeg: Double = 0.0
        ): CameraPose = CameraPose(
            lonDeg = lonDeg,
            latDeg = latDeg,
            altM = altM,
            yawDeg = ((yawDeg % 360.0) + 360.0) % 360.0,
            pitchDeg = pitchDownDeg,
            rollDeg = rollDeg
        )
    }
}
