package com.example.xiaofucamera.core

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import com.example.xiaofucamera.core.geomag.MagneticDeclination
import com.example.xiaofucamera.domain.model.DeviceOrientation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 设备姿态的唯一来源：**全工程只有这一处**监听 `TYPE_ROTATION_VECTOR`，
 * 也只有这一处做「竖屏 remap → 方位角/俯仰角/横滚角」的换算。
 *
 * 为什么收成一个单例：这套换算原先有**两份**——预览的 `rememberOrientationSensor()`（每个
 * Composable 各自 `registerListener`）和成片的 `CaptureMetadataProvider.readAttitude()`
 * （每次拍照临时注册、取一帧就注销）。两份公式逐字相同，全靠「两处同时改对」维持一致，
 * 而且相机页 + 地图页各监听一次同一个传感器。
 *
 * ## 生命周期：引用计数，不是常驻
 *
 * 合并后第一版是「App 启动即 [start]，进程活多久监听多久」。那是**电量泄漏**：
 * 用户在设置页 / 相册 / 照片预览里待着时，罗盘没有任何人看，传感器却还在 UI 速率出数。
 * 外业场景一开机就是几小时，这笔账必须收。
 *
 * 现在：
 * - [acquire] / [release] 成对调用（Compose 里由 `DisposableEffect` 配对）；
 * - 订阅者 **0→1** 注册传感器，**1→0** 注销；
 * - 相机页与地图页同时活着也只注册一份（计数 = 2）；
 * - 卸载/重进页面走到同一条路径，不额外引入「已注销」之类的状态。
 *
 * [start] 只剩「记住 Application Context」这一个作用，**不再注册**（原先注册在这里，
 * 调用方是 `XiaofuCameraApp.onCreate`——那正是常驻的根）。保留这个函数名与调用点是为了
 * 不动阶段 3 涉及的文件，见本次提交说明的「偏离与原因」。
 *
 * ## 数值语义：`azimuth` 仍是**磁北**（存储口径），新增真北显示口径
 *
 * remap（`AXIS_X, AXIS_Z`）、取角公式、[SensorManager.SENSOR_DELAY_UI] 采样率一个字没改。
 * 唯一的增强是出帧时把当地磁偏角填进 `DeviceOrientation.declinationDeg`，
 * 由 `DeviceOrientation.trueAzimuth` 给出真北值——存储链路读 `azimuth`（磁北），
 * 显示链路读 `trueAzimuth`（真北）。为什么要分两个见 [MagneticDeclination] 的说明。
 *
 * ## 退订空窗（已知代价）
 *
 * 注销时**不重置** [orientation]：保留最后一帧，`valid` 仍然是 true。
 * 这样重进相机页时底栏方位角不会先闪一下空白再出现（那是把最后值清成
 * `DeviceOrientation()` 的写法会有的观感问题）。
 * 代价是「重新订阅」到「首帧到达」之间，界面显示的是**上一次的旧方位角**。
 * 这个窗口只有传感器首帧的延迟（模拟器实测见提交说明，真机通常更短），
 * 而它出现的时机恰好是页面切换动画期间，人眼不可见 —— 判定为可接受。
 *
 * 反之若在此处清零，代价是每次进页面都闪空一次，且 [awaitSample] 的返回值语义
 * 也会跟着变；两害相权，保留旧值更安全。
 *
 * ## 拍照快照语义（阶段 2 已验证，本次未动）
 *
 * [awaitSample] 读的是 [orientation] 这个 StateFlow 的**不可变帧**：
 * 取到的那一刻就是一份完整 (`azimuth`,`pitch`,`roll`,`valid`) 快照，
 * 之后传感器继续刷不会影响已取到的对象（`data class` + 每次 `parse` 新建实例）。
 */
object DeviceOrientationSource {

    private const val TAG = "XC_Orientation"

    private val _orientation = MutableStateFlow(DeviceOrientation())

    /** 最新姿态；未收到数据（或从未订阅过）前 [DeviceOrientation.valid] 为 false。 */
    val orientation: StateFlow<DeviceOrientation> = _orientation.asStateFlow()

    /**
     * 帧序号：每收到一帧 +1。
     *
     * 用 `Long` 递增而不是直接等 [orientation] 变化，是因为 StateFlow 会**合并相等值**：
     * 万一某两帧的浮点读数完全一致，等 `orientation` 的人会等不到发射而白等到超时。
     * 序号每条必增，永远不会被合并，所以「来了新帧」这件事是可判定的。
     */
    private val _frameSeq = MutableStateFlow(0L)

    /** 保护 [subscribers] / [listener] / [sensorManager] / [appContext] 的一致性。 */
    private val lock = Any()

    private val subscribers = SubscriberCounter()

    /**
     * 磁力计精度档位（`SensorManager.SENSOR_STATUS_*`）。
     *
     * 只有 `onAccuracyChanged` 能给出它，而它**不随帧变化**——所以存在字段里，
     * 由 `onSensorChanged` 每帧带进 [DeviceOrientation]。初值取"未知"而不是 0：
     * 0 是 `SENSOR_STATUS_UNRELIABLE`（真的差），会把角标一进页面就压到最差档。
     */
    @Volatile
    private var accuracyStatus: Int = DeviceOrientation.SENSOR_ACCURACY_UNKNOWN

    private var appContext: Context? = null
    private var sensorManager: SensorManager? = null
    private var listener: SensorEventListener? = null

    /**
     * 初始化：只记住 Application Context，**不注册传感器**。
     * 可重复调用；`Application.onCreate` 里调一次即可，之后 [acquire] 会在需要时注册。
     *
     * 顺序容错：万一 [acquire] 先于本函数被调用（订阅者已在等），这里补一次注册，
     * 免得「先订阅后初始化」把监听永久漏掉。
     */
    fun start(context: Context) {
        synchronized(lock) {
            if (appContext == null) appContext = context.applicationContext
            if (subscribers.active > 0) registerLocked()
        }
    }

    /**
     * 订阅姿态。第一个订阅者到达时才注册传感器。
     *
     * **必须与 [release] 成对**：Compose 里用
     * `DisposableEffect(Unit) { acquire(); onDispose { release() } }`。
     * 多调一次会多算一个订阅者，导致别人都退订了传感器还不注销。
     */
    fun acquire() {
        synchronized(lock) {
            if (!subscribers.acquire()) return // 已有订阅者：监听已经在跑，不必重复注册
            registerLocked()
        }
    }

    /** 退订。最后一个订阅者离开时注销传感器；多余的调用被忽略（计数不会变负）。 */
    fun release() {
        synchronized(lock) {
            if (!subscribers.release()) return
            unregisterLocked()
        }
    }

    /**
     * 取「此刻」的姿态，供拍照元数据使用。
     *
     * 两条路径，**语义都是「拍摄瞬间的最新一帧」**：
     * - 已有订阅者（相机页预览活着，正常拍照路径）：监听在跑，[orientation] 里的最新帧
     *   就是这一刻的姿态（最多落后一个 [SensorManager.SENSOR_DELAY_UI] 周期），直接取；
     * - 没有订阅者（页面已退订却仍触发拍照，如退出动画期间）：临时 [acquire]，
     *   **丢弃缓存值**，等一帧编号更新的数据，取完立刻 [release]。
     *   不丢缓存的话，可能把几分钟前的姿态写进照片，那是比"没有姿态"更糟的假数据。
     *
     * @return 无可用数据（无传感器 / 超时）时返回 null，**不要**当成「正北 0°」使用。
     */
    suspend fun awaitSample(timeoutMillis: Long = 500L): DeviceOrientation? {
        val live = synchronized(lock) { subscribers.active > 0 }
        val baseline = _frameSeq.value
        if (!live) acquire()
        try {
            if (live) {
                return withTimeoutOrNull(timeoutMillis) { orientation.first { it.valid } }
            }
            return withTimeoutOrNull(timeoutMillis) {
                _frameSeq.first { it > baseline }
                // 序号先于姿态写？不会：onSensorChanged 里先写姿态再写序号，
                // 看到新序号时姿态一定已是同一帧（同一线程顺序写 + volatile 语义）。
                orientation.value.takeIf { it.valid }
            }
        } finally {
            if (!live) release()
        }
    }

    private fun registerLocked() {
        if (listener != null) return
        val sm = sensorManager ?: run {
            val ctx = appContext ?: return // 没 start 过：静默降级（valid 恒为 false）
            (ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager)?.also {
                sensorManager = it
            }
        } ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        val newListener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                // 顺序有意义：先姿态、后序号（见 awaitSample 的注释）
                _orientation.value = parse(event.values, accuracyStatus)
                _frameSeq.value = _frameSeq.value + 1
            }

            // ROTATION_VECTOR 的精度档位反映磁力计标定质量（它由磁力计 + 陀螺融合而来）。
            // 这是全工程唯一能拿到"航向有多不准"的地方——不接它，角标只能按"未知"折算，
            // GOOD 档永远不可达（D3 修的正是这件事）。
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
                accuracyStatus = accuracy
            }
        }
        val ok = runCatching {
            sm.registerListener(newListener, sensor, SensorManager.SENSOR_DELAY_UI)
        }.getOrDefault(false)
        if (ok) {
            listener = newListener
            Log.d(TAG, "register ROTATION_VECTOR, subscribers=${subscribers.active}")
        }
    }

    private fun unregisterLocked() {
        val current = listener ?: return
        listener = null
        runCatching { sensorManager?.unregisterListener(current) }
        Log.d(TAG, "unregister ROTATION_VECTOR, subscribers=0")
    }

    /**
     * 旋转向量 → 姿态。remap 与取角公式只在这一次出现。
     *
     * 竖屏：把坐标轴重映射为「屏幕法线方向作为新的 Y 轴」，使方位角等于后置镜头指向
     * （实测：镜头朝北 0 / 东 90 / 南 180 / 西 270，见 [DeviceOrientation] 的说明）。
     */
    private fun parse(rotationVector: FloatArray, sensorAccuracy: Int): DeviceOrientation {
        val rotationMatrix = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(rotationMatrix, rotationVector)
        val remapped = FloatArray(9)
        SensorManager.remapCoordinateSystem(
            rotationMatrix,
            SensorManager.AXIS_X,
            SensorManager.AXIS_Z,
            remapped
        )
        val values = FloatArray(3)
        SensorManager.getOrientation(remapped, values)
        val azimuth = (Math.toDegrees(values[0].toDouble()).toFloat() + 360f) % 360f
        // 俯仰：直接由未重映射矩阵第三列（设备 +Z 在世界坐标的 z 分量）求镜头仰角。
        // m[8]=1 屏幕朝上→镜头朝下(-90°)；m[8]=0 竖持→镜头水平(0°)；m[8]=-1→镜头朝上(+90°)
        val elevation = -Math.toDegrees(
            Math.asin(rotationMatrix[8].toDouble().coerceIn(-1.0, 1.0))
        ).toFloat()
        // 横滚：重映射后再取第三轴，抵消竖屏握持时的坐标系差异
        val roll = -Math.toDegrees(values[2].toDouble()).toFloat()
        return DeviceOrientation(
            azimuth = azimuth,
            pitchFromVertical = elevation,
            roll = roll,
            valid = true,
            // 磁偏角在**出帧处**附上，于是「显示统一真北」只需消费端改用 trueAzimuth，
            // 而 azimuth 仍是磁北口径、存储链路（EXIF/XMP）一个字都不用改。
            // 水印走 WatermarkAzimuth（按坐标算 D），不直接用 trueAzimuth：
            // 成片时用的是照片自己的坐标，两处必须同一个函数才能逐位一致。
            // 读的是 volatile 字段（定位回调里更新），UI 速率下零开销。
            declinationDeg = MagneticDeclination.referenceDeclinationDeg(),
            // 精度档位随帧带出：调用方（AR 角标）据此折算航向不确定度，
            // 不接这个字段就只剩"按未知 ±12° 保守处理"一条路（D3 前的实际状态）。
            sensorAccuracy = sensorAccuracy
        )
    }
}

/**
 * 订阅者计数：只回答「这次 +1 是不是第一个」「这次 -1 是不是最后一个」。
 *
 * 单独成类是为了能用纯 JVM 单测锁住三条不变式：
 * 0→1 只该注册一次、1→0 只该注销一次、多余的 release 不得把计数减成负数
 * （减成负数后下一个订阅者的 acquire 就不会返回 true，传感器再也注册不上）。
 *
 * **自身不加锁**：所有调用都在 [DeviceOrientationSource] 的 `synchronized(lock)` 里。
 */
internal class SubscriberCounter {

    var active: Int = 0
        private set

    /** @return true 表示这是 0→1 的那一次（调用方应当注册） */
    fun acquire(): Boolean {
        active += 1
        return active == 1
    }

    /** @return true 表示这是 1→0 的那一次（调用方应当注销）；计数已为 0 时返回 false 且不变 */
    fun release(): Boolean {
        if (active == 0) return false
        active -= 1
        return active == 0
    }
}
