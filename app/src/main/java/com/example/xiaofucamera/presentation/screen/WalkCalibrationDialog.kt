package com.example.xiaofucamera.presentation.screen

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.util.Log
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.core.DeviceOrientationSource
import com.example.xiaofucamera.core.GameRotationSource
import com.example.xiaofucamera.core.ar.HeadingMode
import com.example.xiaofucamera.core.ar.CalibrationHintCatalog
import com.example.xiaofucamera.core.ar.CalibrationSolution
import com.example.xiaofucamera.core.ar.CalibrationTier
import com.example.xiaofucamera.core.ar.MagnetometerWarmup
import com.example.xiaofucamera.core.ar.RoundTripEvaluation
import com.example.xiaofucamera.core.ar.RoundTripEvaluator
import com.example.xiaofucamera.core.ar.WalkCalibrationResult
import com.example.xiaofucamera.core.ar.WalkDirectionCalibrator
import com.example.xiaofucamera.core.ar.WalkFix
import com.example.xiaofucamera.core.ar.WalkGateReport
import com.example.xiaofucamera.core.ar.WalkProgress
import com.example.xiaofucamera.core.ar.WalkRejectReason
import com.example.xiaofucamera.core.ar.WarmupEvaluation
import com.example.xiaofucamera.core.ar.WarmupReason
import com.example.xiaofucamera.domain.model.GeoFix
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.util.Locale
import kotlin.math.sqrt

/** 行走校准对话框的阶段。 */
private enum class WalkStage {
    /** 未开始：只显示说明与「开始」 */
    IDLE,

    /** 画 8 字：采集磁力计，等平台磁标定收敛（D2 补全批新增） */
    WARMUP,

    /** 8 字已收敛：显示「8 字完成」与统计，等用户「开始走直线」 */
    WALK_READY,

    /** 采集中：显示样本进度，够了自动出结果 */
    RUNNING,

    /** 已出解：显示航向/σ/可信度，等用户「应用」或「重走」 */
    SOLVED,

    /** 被拒：显示原因与具体数字，等用户「重走」 */
    REJECTED
}

/**
 * 行走方向校准对话框（D2 的 UI 外壳，**薄**：全部算法在
 * [WalkDirectionCalibrator] 与 [MagnetometerWarmup]，这里只负责采集、显示、把解交出去）。
 *
 * ## 三段式流程（D2 补全批把第一段补上）
 *
 * | 段 | 干什么 | 判据 |
 * |---|---|---|
 * | ① 画 8 字 | 让设备经过全部朝向，让系统解出硬磁/软铁 | [MagnetometerWarmup]：模长 σ + 朝向覆盖 + 平台精度档位 |
 * | ② 走直线 | GNSS 轨迹拟合真实行进方向 | [WalkDirectionCalibrator]：六道闸门 + 主轴最小二乘 |
 * | ③ 应用 | 写入朝向偏移（`ArCalibrationOffset`），**持久化** | 有 σ 与可信度，超 ±30° 才夹取 |
 *
 * 为什么必须先画 8 字：未标定的磁力计航向误差是**随姿态变化**的（不是恒定偏一个角），
 * 这种误差走线校准救不了——走的时候一个姿态、举起来看屏幕另一个姿态，同一个偏移
 * 对应的真值不同。详见 [MagnetometerWarmup] 类注释。
 *
 * ## 一个新增的传感器监听（唯一的例外）
 *
 * 姿态仍然只由 [DeviceOrientationSource] 提供（全工程唯一 `ROTATION_VECTOR` 监听）。
 * 但"磁场模长是否稳定"必须读**原始磁力计**，`ROTATION_VECTOR` 不暴露模长。
 * 因此本对话框在**画 8 字阶段**临时注册 `TYPE_MAGNETIC_FIELD`，退出该阶段立即注销。
 * 这是全工程唯一的第二个磁相关监听，且生命周期严格限定在一次校准内——
 * 磁力计的**精度档位**仍只从 [DeviceOrientationSource] 取，不在这里另立第二份真源。
 *
 * ## 为什么状态机在 Composable 里而不是 ViewModel
 *
 * 采集会话的生命周期 = 对话框的生命周期：关掉就该丢弃，没有跨页面存活的需求
 * （与 `arCalibration` 相反，那个必须跨页保留）。放 `remember` 里最省事，
 * 也不会在 ViewModel 里留一堆只在对话框可见时有意义的中间量。
 *
 * ## 采样从哪来
 *
 * - 定位：`location` 参数（相机页已经在收，按权限屏蔽过），每次新值喂一点；
 * - 罗盘：订阅 [DeviceOrientationSource]（与 `ArSpotOverlay` 同一个唯一传感器源）；
 * - 磁力计模长：见上一节，仅画 8 字阶段。
 *
 * ## 一个必须说清的现场约束
 *
 * 走线时**手机要竖直持、镜头朝行进方向**：解出来的是"镜头轴相对真实行进方向的偏差"，
 * 手机横着拿或低头看屏幕，罗盘采样就与行进方向不是一回事，解出来的偏移会把环拧歪。
 * 提示文案里写死了这一条。
 */
@Composable
fun WalkCalibrationDialog(
    location: GeoFix?,
    onApply: (CalibrationSolution, Double) -> Unit,
    onDismiss: () -> Unit,
    /** 朝向来源模式：无磁模式跳过 8 字预热，解出的值作**初始对齐**而非标量补偿。 */
    headingMode: HeadingMode = HeadingMode.MAGNETIC
) {
    val calibrator = remember { WalkDirectionCalibrator() }
    val warmup = remember { MagnetometerWarmup() }
    val context = LocalContext.current
    var stage by remember { mutableStateOf(WalkStage.IDLE) }
    var progress by remember { mutableStateOf(calibrator.progress()) }
    var warmupEval by remember { mutableStateOf<WarmupEvaluation?>(null) }
    var solution by remember { mutableStateOf<CalibrationSolution?>(null) }
    var report by remember { mutableStateOf<WalkGateReport?>(null) }
    var rejectReason by remember { mutableStateOf<WalkRejectReason?>(null) }
    // ---- 双程（去程 / 原路回程）----
    /** 0 = 去程，1 = 回程。第二程走完才做一致性校验。 */
    var legIndex by remember { mutableStateOf(0) }
    /** 去程解（回程解出来之前先留着，供合成与"单程落位"兜底）。 */
    var firstLeg by remember { mutableStateOf<CalibrationSolution?>(null) }
    /** 双程合成结果；`null` = 还没走回程。 */
    var roundTrip by remember { mutableStateOf<RoundTripEvaluation?>(null) }
    // 同一个定位点会被重组带进来多次；按时刻去重，否则样本数会虚高（=假收敛）
    val lastFixTime = remember { longArrayOf(0L) }

    /** 进入走线采集：清空**本程**的走线状态（8 字数据与去程解都不动）。 */
    fun startWalking() {
        calibrator.reset()
        lastFixTime[0] = 0L
        progress = calibrator.progress()
        solution = null
        report = null
        rejectReason = null
        stage = WalkStage.RUNNING
    }

    /** 完整重来（含去程解与双程结果）。 */
    fun restartAll() {
        legIndex = 0
        firstLeg = null
        roundTrip = null
        startWalking()
    }

    fun finish() {
        when (val result = calibrator.evaluate()) {
            is WalkCalibrationResult.Solved -> {
                if (legIndex == 0) {
                    // 去程：先存解，等用户原路走回
                    firstLeg = result.solution
                    solution = result.solution
                    report = result.report
                    rejectReason = null
                    roundTrip = null
                    Log.i("XC_Render", "走线去程解：${result.solution.displayText()}")
                    stage = WalkStage.SOLVED
                } else {
                    val a = firstLeg
                    if (a == null) {
                        // 理论不可达（没有去程就没有"回程"），退化成单程，不炸
                        solution = result.solution
                        report = result.report
                        stage = WalkStage.SOLVED
                    } else {
                        val rt = RoundTripEvaluator.evaluate(a, result.solution)
                        roundTrip = rt
                        Log.i("XC_Render", "双程解算：${rt.logText()} 回程σ=±${result.solution.sigmaDeg}")
                        if (rt.accepted) {
                            solution = rt.combinedSolution()
                            report = result.report
                            rejectReason = null
                            stage = WalkStage.SOLVED
                        } else {
                            solution = null
                            report = result.report
                            rejectReason = null
                            stage = WalkStage.REJECTED
                        }
                    }
                }
            }

            is WalkCalibrationResult.Rejected -> {
                solution = null
                report = result.report
                rejectReason = result.reason
                roundTrip = null
                stage = WalkStage.REJECTED
            }
        }
    }

    // ---- 姿态源订阅：**整个对话框生命周期**（画 8 字 + 走线都要罗盘）----
    // 原先只有走线阶段 collect、且不 acquire：传感器能跑纯靠小地图的引用计数撑着，
    // 小地图一旦隐藏（面板折叠/权限拒绝）走线就恒报 NO_COMPASS。这里自己持有，
    // 与 mini-map 的订阅互不依赖，计数成对释放。
    DisposableEffect(Unit) {
        DeviceOrientationSource.start(context)
        DeviceOrientationSource.acquire()
        // 无磁模式下姿态来自 GameRotationSource：两路都持有，成本只是一个传感器监听，
        // 换来"切模式时对话框仍然有数据"（不需要重建对话框）。
        GameRotationSource.start(context)
        GameRotationSource.acquire()
        onDispose {
            DeviceOrientationSource.release()
            GameRotationSource.release()
        }
    }

    // ---- 画 8 字：临时注册原始磁力计（**仅本阶段**，见类注释的例外说明）----
    DisposableEffect(stage) {
        if (stage != WalkStage.WARMUP) return@DisposableEffect onDispose { }
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        var listener: SensorEventListener? = null
        if (manager != null && sensor != null) {
            val l = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    val v = event.values
                    if (v.size < 3) return
                    val magnitude = sqrt(
                        (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]).toDouble()
                    )
                    // 姿态与精度档位仍取唯一源：这里只贡献"模长"这一路数据，
                    // 不在本处另算方位角或档位（那会变成第二份真源）
                    val orientation = DeviceOrientationSource.orientation.value
                    warmup.addSample(
                        magnitudeMicroTesla = magnitude,
                        azimuthDeg = orientation.trueAzimuth.toDouble(),
                        sensorAccuracy = orientation.sensorAccuracy,
                        timeMillis = SystemClock.elapsedRealtime()
                    )
                }

                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            runCatching {
                manager.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI)
            }.onSuccess { listener = l }
        }
        onDispose {
            listener?.let { runCatching { manager?.unregisterListener(it) } }
            // 姿态源的 release 在对话框级的 DisposableEffect 里，这里只回收磁力计
        }
    }

    // ---- 画 8 字：轮询判据 ----
    LaunchedEffect(stage) {
        if (stage != WalkStage.WARMUP) return@LaunchedEffect
        var lastLogAt = 0L
        while (isActive) {
            delay(300L)
            val eval = warmup.evaluate(SystemClock.elapsedRealtime())
            warmupEval = eval
            if (eval.converged) {
                // 收敛只打一条：帧数与时刻是现场判"到底标定没标定"的唯一凭据
                Log.i(
                    "XC_Render",
                    "8字预热：收敛 累计帧=${eval.totalSamples} " +
                        "用时=${eval.windowMillis / 1000}s " + eval.logText()
                )
                stage = WalkStage.WALK_READY
                break
            }
            // 未收敛每 2 秒一条，避免 UI 速率刷屏；原因+数字能让现场知道"该怎么动"
            val now = SystemClock.elapsedRealtime()
            if (now - lastLogAt >= 2_000L) {
                lastLogAt = now
                Log.i(
                    "XC_Render",
                    "8字预热：未收敛 原因=${eval.reason} " + eval.logText()
                )
            }
        }
    }

    // ---- 定位点 ----
    LaunchedEffect(stage, location) {
        if (stage != WalkStage.RUNNING) return@LaunchedEffect
        val fix = location ?: return@LaunchedEffect
        if (fix.timeMillis == lastFixTime[0]) return@LaunchedEffect
        lastFixTime[0] = fix.timeMillis
        calibrator.addFix(
            WalkFix(
                latDeg = fix.latitude,
                lonDeg = fix.longitude,
                accuracyM = fix.accuracyMeters.toDouble(),
                timeMillis = fix.timeMillis,
                speedMps = fix.speedMps
            )
        )
        progress = calibrator.progress()
    }

    // ---- 罗盘（真北口径：与投影同一基准，混用磁北会整层偏一个磁偏角） ----
    LaunchedEffect(stage, headingMode) {
        if (stage != WalkStage.RUNNING) return@LaunchedEffect
        val source = if (headingMode == HeadingMode.GYRO) {
            GameRotationSource.orientation
        } else {
            DeviceOrientationSource.orientation
        }
        source.collect { orientation ->
            if (orientation.valid) {
                // 无磁模式喂进来的是"相对零点"的方位角，解出的偏移就是**对齐偏移**：
                // 由 AppViewModel 按模式决定写进补偿还是写进对齐基准
                calibrator.addCompassBearing(orientation.trueAzimuth.toDouble())
            }
        }
    }

    // ---- 轮询：刷新进度，够了自动收工 ----
    LaunchedEffect(stage) {
        if (stage != WalkStage.RUNNING) return@LaunchedEffect
        while (isActive) {
            delay(500L)
            progress = calibrator.progress()
            if (progress.ready) {
                finish()
                break
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("行走方向校准") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                when (stage) {
                    WalkStage.IDLE -> Text(
                        if (headingMode == HeadingMode.GYRO) {
                            "无磁模式：本次走线用来确定**陀螺初始朝向**" +
                                "（陀螺不含磁力计，每次启动零点都不同，必须对齐一次）。\n\n" +
                                "分两步：① 在开阔处沿任意方向直线走 ≥50m ② 原路走回。" +
                                "手机竖直、镜头朝行进方向，避开桥体/车辆/高压线。\n\n" +
                                "对齐结果只在本次运行有效，重启后需要重新对齐；" +
                                "磁力计旧路径的持久化补偿在无磁模式下不参与计算。"
                        } else {
                            "分三步：① 画 8 字校准磁力计 ② 在开阔处沿**任意方向**直线走 ≥50m " +
                                "③ 原路走回（双程合成，GPS 偏置会被抵消）。\n\n" +
                                "走线时手机竖直、镜头朝行进方向；不必对着某个参照物，方向随意。" +
                                "请避开桥体、车辆、高压线、钢结构 20m 以上——这些会让罗盘" +
                                "「随朝向」偏，双程也补不回来。\n\n" +
                                "结果会保存下来，重启 App 后按「场地作用域」自动恢复或提示确认；" +
                                "角标上的「归零」可随时清掉。"
                        }
                    )

                    WalkStage.WARMUP -> {
                        Text(
                            "第一步：把手机拿在手里，像画横着的 8 字（∞）那样转动，" +
                                "让镜头依次朝向各个方向，约 10~20 秒。",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        val e = warmupEval
                        if (e != null) {
                            Text(
                                String.format(
                                    Locale.CHINA,
                                    "磁场 %.1fµT · 波动 σ=%.2f（限 %.1f）· 覆盖 %.0f°（需 %.0f°）",
                                    e.magnitudeMeanMicroTesla,
                                    e.magnitudeStdMicroTesla,
                                    e.magnitudeStdMaxMicroTesla,
                                    e.headingSpanDeg,
                                    e.requiredSpanDeg
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                            LinearProgressIndicator(
                                progress = { e.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                "磁力计档位 ${accuracyText(e.accuracy)} · 采样帧 ${e.windowSamples}/${e.minSamples}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                warmupHint(e),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (e.reason == WarmupReason.FIELD_UNSTABLE) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        } else {
                            Text("等待磁力计第一帧…", style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    WalkStage.WALK_READY -> {
                        val e = warmupEval
                        Text(
                            if (headingMode == HeadingMode.GYRO) {
                                "① 无磁模式：跳过磁力计预热"
                            } else {
                                "① 8 字完成"
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (headingMode != HeadingMode.GYRO) {
                            Text(
                                String.format(
                                    Locale.CHINA,
                                    "磁力计已收敛：%d 帧 · 用时 %d 秒 · 波动 σ=%.2fµT · 覆盖 %.0f° · 档位 %s",
                                    e?.totalSamples ?: 0,
                                    (e?.windowMillis ?: 0L) / 1000,
                                    e?.magnitudeStdMicroTesla ?: 0.0,
                                    e?.headingSpanDeg ?: 0.0,
                                    accuracyText(e?.accuracy ?: MagnetometerWarmup.ACCURACY_UNKNOWN)
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            "② 下一步：竖直持机、镜头朝行进方向，在开阔处沿**任意方向**" +
                                "直线走 ≥50m（越快越好，别停），走到头后按提示原路走回。" +
                                "避开桥体/车辆/高压线等磁干扰源。",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }

                    WalkStage.RUNNING -> {
                        Text(
                            if (legIndex == 0) {
                                "第 1 程（去程）：沿直线走到头，不要停下。"
                            } else {
                                "第 2 程（回程）：**原路**走回出发点，角度不必精确。"
                            }
                        )
                        Text(
                            String.format(
                                Locale.CHINA,
                                "样本 %d/%d · 已走 %.0fm · %ds",
                                progress.samples,
                                progress.requiredSamples,
                                progress.walkedMeters,
                                progress.elapsedMillis / 1000
                            ),
                            style = MaterialTheme.typography.titleMedium
                        )
                        if (progress.droppedByAccuracy > 0) {
                            Text(
                                "已剔除 ${progress.droppedByAccuracy} 个低精度点（>10m），" +
                                    "请尽量在开阔处行走。",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }

                    WalkStage.SOLVED -> {
                        val s = solution
                        val rt = roundTrip
                        if (s != null && rt == null) {
                            // ---- 只走完去程 ----
                            Text("① 去程解", style = MaterialTheme.typography.titleSmall)
                            Text(
                                String.format(Locale.CHINA, "建议朝向偏移 %+.1f°", s.headingDeg),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                String.format(
                                    Locale.CHINA,
                                    "行走航向 %.1f° · 罗盘 %.1f° · σ ±%.1f° · %d 点",
                                    report?.walkBearingDeg ?: Double.NaN,
                                    report?.compassBearingDeg ?: Double.NaN,
                                    s.sigmaDeg,
                                    s.sampleCount
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "下一步：**原路走回出发点**。回程能抵消 GPS 横向偏置，" +
                                    "并把「随朝向变化的磁偏差」两端摊平——但**不保证调头后同样准**。",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        } else if (s != null && rt != null) {
                            // ---- 双程 ——
                            Text("双程合成（去程 + 回程）", style = MaterialTheme.typography.titleSmall)
                            Text(
                                String.format(Locale.CHINA, "建议朝向偏移 %+.1f°", s.headingDeg),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                String.format(
                                    Locale.CHINA,
                                    "去程 %+.1f°（σ±%.1f°）· 回程 %+.1f°（σ±%.1f°）",
                                    rt.outbound.headingDeg,
                                    rt.outbound.sigmaDeg,
                                    rt.inbound.headingDeg,
                                    rt.inbound.sigmaDeg
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                String.format(
                                    Locale.CHINA,
                                    "两程差 %.1f°（限 %.1f°）→ 一致，GPS 偏置已抵消；σ ±%.1f° · 可信度 %.0f%%",
                                    rt.diffDeg,
                                    rt.thresholdDeg,
                                    s.sigmaDeg,
                                    s.confidence * 100
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                            if (rt.diffDeg > CalibrationHintCatalog.ENVIRONMENT_HINT_DIFF_DEG) {
                                Text(
                                    CalibrationHintCatalog.directionalEnvironmentHint(rt.diffDeg),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        if (s != null && (s.headingDeg > 30.0 || s.headingDeg < -30.0)) {
                            Text(
                                "超出走线解范围（±30°），应用后会被夹取到边界值。" +
                                    "偏差这么大更可能是走线时手机没朝行进方向，建议重走。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Text(
                            "应用后按「场地作用域」保存：同场地 12 小时内重启自动生效，" +
                                "换场地/隔天会提示确认（角标「归零」可清掉）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    WalkStage.REJECTED -> {
                        Text("这次没算出可信结果：", style = MaterialTheme.typography.titleSmall)
                        val rt = roundTrip
                        Text(
                            when {
                                // 双程一致性不通过：两类病因文案完全不同（处方相反）
                                rt != null -> CalibrationHintCatalog.roundTripReject(rt)
                                else -> CalibrationHintCatalog.walkReject(
                                    rejectReason ?: WalkRejectReason.NO_FIX,
                                    report
                                )
                            },
                            style = MaterialTheme.typography.bodyMedium
                        )
                        if (rt != null && rt.diffDeg > CalibrationHintCatalog.ENVIRONMENT_HINT_DIFF_DEG) {
                            Text(
                                CalibrationHintCatalog.directionalEnvironmentHint(rt.diffDeg),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (firstLeg != null) {
                            Text(
                                "可以只用去程结果落位，但它只是**单程**：" +
                                    "GPS 偏置没被抵消，调头方向平行度不保证。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (stage) {
                WalkStage.IDLE -> TextButton(onClick = {
                    warmup.reset()
                    warmupEval = null
                    // 无磁模式不用磁力计，8 字预热没有意义（它校的是磁力计硬磁偏置）
                    stage = if (headingMode == HeadingMode.GYRO) {
                        WalkStage.WALK_READY
                    } else {
                        WalkStage.WARMUP
                    }
                }) { Text(if (headingMode == HeadingMode.GYRO) "开始（走线对齐）" else "开始（画 8 字）") }

                WalkStage.WARMUP -> TextButton(onClick = { stage = WalkStage.WALK_READY }) {
                    Text("跳过，直接走线")
                }

                WalkStage.WALK_READY -> TextButton(onClick = {
                    legIndex = 0
                    firstLeg = null
                    roundTrip = null
                    startWalking()
                }) {
                    Text("开始第 1 程（去程）")
                }

                WalkStage.RUNNING -> TextButton(onClick = { finish() }) {
                    Text(if (legIndex == 0) "结束去程并出结果" else "结束回程并合成")
                }

                WalkStage.SOLVED -> TextButton(onClick = {
                    if (roundTrip == null) {
                        // 去程已出解 → 引导回程（不清去程解）
                        legIndex = 1
                        startWalking()
                    } else {
                        solution?.let { onApply(it, it.headingDeg) }
                        onDismiss()
                    }
                }) {
                    Text(if (roundTrip == null) "下一步：原路走回" else "应用（双程平均）")
                }

                WalkStage.REJECTED -> TextButton(onClick = {
                    val single = firstLeg
                    if (single != null) {
                        // 双程不合格但去程有效：允许单程落位，**标低档**
                        onApply(single.copy(tier = CalibrationTier.SINGLE_PASS), single.headingDeg)
                        onDismiss()
                    } else {
                        restartAll()
                    }
                }) {
                    Text(if (firstLeg != null) "用去程单程（低档）" else "重走")
                }
            }
        },
        dismissButton = {
            Row {
                when {
                    // 只走完去程：可以只落单程（标低档）
                    stage == WalkStage.SOLVED && roundTrip == null -> {
                        TextButton(onClick = {
                            firstLeg?.let {
                                onApply(it.copy(tier = CalibrationTier.SINGLE_PASS), it.headingDeg)
                            }
                            onDismiss()
                        }) { Text("单程落位（低档）") }
                    }

                    stage == WalkStage.SOLVED -> {
                        TextButton(onClick = { restartAll() }) { Text("重走") }
                    }

                    // 双程不合/回程被拒：回程重走（保留去程解），或整轮重来
                    stage == WalkStage.REJECTED && firstLeg != null -> {
                        TextButton(onClick = {
                            legIndex = 1
                            roundTrip = null
                            startWalking()
                        }) { Text("回程重走") }
                    }

                    stage == WalkStage.REJECTED -> {
                        TextButton(onClick = { restartAll() }) { Text("重走") }
                    }
                }
                TextButton(onClick = onDismiss) { Text("取消") }
            }
        }
    )
}

/** 磁力计精度档位 → 现场可读的中文。 */
private fun accuracyText(accuracy: Int): String = when (accuracy) {
    MagnetometerWarmup.ACCURACY_HIGH -> "高（已标定）"
    2 -> "中"
    1 -> "低"
    0 -> "不可靠"
    else -> "未知"
}

/**
 * 未收敛时的下一句指示（**每条都要能照做**）。
 *
 * 判据不看"哪一项最差"而是按原因给一条：同时给三条用户只会挑最省力的那条做。
 */
private fun warmupHint(e: WarmupEvaluation): String = when (e.reason) {
    null -> "已收敛。"
    WarmupReason.NO_SAMPLE ->
        "读不到磁力计数据。请确认设备有磁力计（部分平板没有），或重启 App。"
    WarmupReason.TOO_FEW_SAMPLES ->
        "继续画 8 字，攒够 ${e.minSamples} 帧。"
    WarmupReason.FIELD_UNSTABLE ->
        "磁场波动偏大（σ=%.2f，限 %.1fµT）：附近可能有钢结构/车辆/磁铁，" +
            "走开几米再画；也可能是画得太快，放慢一点。".format(
                Locale.CHINA, e.magnitudeStdMicroTesla, e.magnitudeStdMaxMicroTesla
            )
    WarmupReason.HEADING_NOT_COVERED ->
        "朝向覆盖只有 %.0f°（需 %.0f°）：只是举着轻微晃动不算画 8 字，" +
            "要让镜头依次朝向四周与上下。".format(
                Locale.CHINA, e.headingSpanDeg, e.requiredSpanDeg
            )
    WarmupReason.ACCURACY_LOW ->
        "磁力计档位还是「${accuracyText(e.accuracy)}」：继续画 8 字，直到变成「高（已标定）」。"
}
