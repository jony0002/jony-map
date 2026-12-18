package com.example.xiaofucamera.core

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import com.example.xiaofucamera.core.ar.GameRotationMath
import com.example.xiaofucamera.domain.model.DeviceOrientation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 无磁姿态源：`TYPE_GAME_ROTATION_VECTOR`（陀螺 + 加速度计，**不含磁力计**）。
 *
 * ## 与 [DeviceOrientationSource] 的关系
 *
 * 两者**同接口**（都吐 [DeviceOrientation]），但语义差一条：
 * - 磁力计源的 `azimuth` 是磁北（绝对）；
 * - 本源的 `azimuth` 是**相对启动瞬间的任意零点**，必须加上 [headingOffsetDeg]
 *   （由初始对齐给出）才是真北。
 *
 * 所以本源的 [orientation] 里 `declinationDeg` 恒为 0——对齐之后的方位角已经在
 * 真北基准上，再加磁偏角就是**修正两次**（与"磁偏角只修一次"同纪律）。
 *
 * ## 生命周期
 *
 * 与 [DeviceOrientationSource] 同一套引用计数：0→1 注册、1→0 注销。
 * 相机页与小地图同时活着也只注册一份。
 *
 * ## 对齐（绝对基准）
 *
 * [headingOffsetDeg] 为 `null` 表示**未对齐**：此时渲染管线不得绘制叠加层
 * （相对零点的角度画出来的环会指向随机方向，比不画更糟）。
 * 对齐来源见 [GameRotationMath.alignmentOffset]（行走 GNSS 轨迹航向 / 一键对齐）。
 *
 * ⚠️ 无磁模式**不跨启动恢复**对齐值：陀螺零点每次启动都变，
 * 上一场的偏移套到新零点上就是随机偏差。见 `CalibrationRestorePolicy`。
 *
 * ✅ 但**同一次运行内**（进程没死、传感器没重新注册）零点是不变的，
 * 所以 v0.2.8 起磁↔陀螺**来回切模式不再丢对齐**——切换只影响"用哪一路姿态"，
 * 不影响陀螺零点。第 3 次上桥做 A/B 对照时，每次切模式都要重新对齐会让两组的
 * 基准不同，对照本身就不成立了。
 */
object GameRotationSource {

    private const val TAG = "XC_Orientation"

    private val _orientation = MutableStateFlow(DeviceOrientation())

    /** 最新姿态（`azimuth` 已是真北；未对齐时按 0 偏移输出，消费端须先判 [aligned]）。 */
    val orientation: StateFlow<DeviceOrientation> = _orientation.asStateFlow()

    private val _rawAzimuthDeg = MutableStateFlow(Double.NaN)

    /** 原始（相对零点）方位角，仅供日志/CSV 对照，**不可用于渲染**。 */
    val rawAzimuthDeg: StateFlow<Double> = _rawAzimuthDeg.asStateFlow()

    private val _headingOffsetDeg = MutableStateFlow<Double?>(null)

    /** 对齐偏移（度）；`null` = 未对齐。 */
    val headingOffsetDeg: StateFlow<Double?> = _headingOffsetDeg.asStateFlow()

    /** 是否已完成初始对齐。 */
    val aligned: Boolean get() = _headingOffsetDeg.value != null

    /** 最近一次对齐用的 GNSS 轨迹航向（度）；没有则为 NaN（CSV 诊断列）。 */
    @Volatile
    var lastGnssHeadingDeg: Double = Double.NaN
        private set

    private val lock = Any()
    private val subscribers = SubscriberCounter()

    private var appContext: Context? = null
    private var sensorManager: SensorManager? = null
    private var listener: SensorEventListener? = null

    /** 设备是否支持无磁模式（无该传感器则必须降级回磁力计路径）。 */
    fun isSupported(context: Context): Boolean = runCatching {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        sm?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null
    }.getOrDefault(false)

    /** 记住 Application Context（不注册）；可重复调用。 */
    fun start(context: Context) {
        synchronized(lock) {
            if (appContext == null) appContext = context.applicationContext
            if (subscribers.active > 0) registerLocked()
        }
    }

    fun acquire() {
        synchronized(lock) {
            if (!subscribers.acquire()) return
            registerLocked()
        }
    }

    fun release() {
        synchronized(lock) {
            if (!subscribers.release()) return
            unregisterLocked()
        }
    }

    /**
     * 设置对齐偏移。
     *
     * @param offsetDeg 偏移（度，`(−180,180]`）；非有限值被忽略
     * @param gnssHeadingDeg 对齐时用的 GNSS 轨迹航向（仅记录，供 CSV 对照）
     */
    fun setHeadingOffset(offsetDeg: Double, gnssHeadingDeg: Double = Double.NaN) {
        if (!offsetDeg.isFinite()) return
        val normalized = GameRotationMath.normalizeSigned(offsetDeg)
        _headingOffsetDeg.value = normalized
        lastGnssHeadingDeg = gnssHeadingDeg
        Log.i(
            TAG,
            "无磁对齐：偏移=${"%+.1f".format(normalized)}°" +
                " GNSS航向=${if (gnssHeadingDeg.isFinite()) "%.1f".format(gnssHeadingDeg) + "°" else "未提供"}"
        )
    }

    /** 清除对齐（切回磁力计、或用户要求重新对齐时调用）。 */
    fun clearAlignment() {
        if (_headingOffsetDeg.value == null) return
        _headingOffsetDeg.value = null
        lastGnssHeadingDeg = Double.NaN
        Log.i(TAG, "无磁对齐：已清除（下次进入需重新对齐）")
    }

    private fun registerLocked() {
        if (listener != null) return
        // ⚠️ 重新注册 = 姿态参考系可能被**重新锚定**（v0.2.8）。
        //
        // `TYPE_GAME_ROTATION_VECTOR` 的零点由厂商实现决定，"注销再注册后是否延续"
        // 没有任何 API 能保证。延续不了的时候，旧的 [headingOffsetDeg] 套到新零点上
        // 就是一个任意角度的偏差——而画面看起来"像是对齐过的"，比不画更危险。
        //
        // 所以这里**不猜**：重新注册时若有对齐，直接清掉并要求重新对齐。
        // 与 P0-1「宁可拒绝也不画」同一条纪律。
        //
        // 反过来说，**切模式不会走到这里**（传感器一直注册着、引用计数不归零），
        // 所以磁↔陀螺来回切**不再丢对齐**——这正是 v0.2.8 要修的那条。
        if (_headingOffsetDeg.value != null) {
            Log.w(TAG, "无磁对齐：传感器重新注册，姿态参考系可能已变 → 清除对齐，请重新对齐")
            _headingOffsetDeg.value = null
            lastGnssHeadingDeg = Double.NaN
        }
        val sm = sensorManager ?: run {
            val ctx = appContext ?: return
            (ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.also {
                sensorManager = it
            }
        } ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: run {
            Log.w(TAG, "无磁模式：本机无 GAME_ROTATION_VECTOR，须降级回磁力计")
            return
        }
        val newListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val attitude = GameRotationMath.fromRotationVector(event.values) ?: return
                _rawAzimuthDeg.value = attitude.azimuthDeg
                val offset = _headingOffsetDeg.value ?: 0.0
                _orientation.value = DeviceOrientation(
                    azimuth = GameRotationMath.absoluteAzimuth(attitude.azimuthDeg, offset)
                        .toFloat(),
                    pitchFromVertical = attitude.pitchFromVerticalDeg.toFloat(),
                    roll = attitude.rollDeg.toFloat(),
                    valid = true,
                    // 对齐后已是真北：再加磁偏角就是修正两次
                    declinationDeg = 0f,
                    // 陀螺不报精度档位：让评估器走"未知 ±12°"那条既有分支，
                    // 不伪造 HIGH（那会让角标谎称"可靠"）
                    sensorAccuracy = DeviceOrientation.SENSOR_ACCURACY_UNKNOWN
                )
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        val ok = runCatching {
            sm.registerListener(newListener, sensor, SensorManager.SENSOR_DELAY_UI)
        }.getOrDefault(false)
        if (ok) {
            listener = newListener
            Log.d(TAG, "register GAME_ROTATION_VECTOR, subscribers=${subscribers.active}")
        }
    }

    private fun unregisterLocked() {
        val current = listener ?: return
        listener = null
        runCatching { sensorManager?.unregisterListener(current) }
        Log.d(TAG, "unregister GAME_ROTATION_VECTOR, subscribers=0")
    }
}
