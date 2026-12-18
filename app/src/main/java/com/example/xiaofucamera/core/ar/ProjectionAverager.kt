package com.example.xiaofucamera.core.ar

import kotlin.math.abs
import kotlin.math.max

/**
 * 本次输出的来源（现场排障与单测都要能一眼分清"为什么现在不稳/为什么现在有延迟"）。
 */
enum class AverageStatus {

    /** 窗口未满（刚进页面 / 刚切图斑），**直通最新帧**——不能为了平滑先让画面停半秒。 */
    WARMING,

    /** 已平均：窗口内 ≥ [ProjectionAverager.MIN_FRAMES] 帧且散布在阈值内。 */
    AVERAGED,

    /** 散布超阈值 → 判"位姿真变了"，**清窗直通**（防转头/走动的拖影）。 */
    BYPASS_SPREAD,

    /** 拓扑变了（切图斑、折线被视锥切成不同段数）→ 无法逐点平均，清窗直通。 */
    BYPASS_SHAPE,

    /** 本帧没有可见路径（图斑在视锥外）→ 清窗直通，避免"从画面外滑进来"的假动画。 */
    BYPASS_EMPTY
}

/**
 * 平均器的单帧输出。
 *
 * @property frame 真正拿去绘制的那一帧（[AverageStatus.AVERAGED] 时是平均结果，其余等于入参帧）
 * @property status 本帧来源
 * @property frameCount 参与平均的帧数（直通时为 0 或 1）
 * @property spreadDeg 当前窗口的**角散布**（度，三轴最大成对差）
 * @property spreadCm 当前窗口的**位置散布**（厘米，水平最大成对距离）
 */
data class AveragedProjection(
    val frame: SpotOverlayFrame,
    val status: AverageStatus,
    val frameCount: Int,
    val spreadDeg: Double,
    val spreadCm: Double
) {
    /** 是否真的做了平均（日志/单测的便捷判据）。 */
    val isAveraged: Boolean get() = status == AverageStatus.AVERAGED
}

/**
 * 投影结果的多帧平均器（D5，纯 JVM，无 Android 依赖）。
 *
 * ## 为什么平均"投影结果"而不是再平均一遍姿态
 *
 * 姿态已经有 [PoseSmoother]（自适应一阶低通）。再对姿态做一次滑动平均会有两个问题：
 * ① 两级低通叠加，转动时的滞后成倍放大；② 透视除法是非线性的——**平均后的姿态投出来的点
 * 不等于投出来的点的平均**，边界在近处会系统性内缩。
 *
 * 平均投影后的像素点则是线性的：`mean(project(pose_i))` 正好是这些帧在屏幕上的"重心"，
 * 抖动被压掉、位置不偏。代价是引入约 `window/2` 帧的延迟，见下面「延迟与散布闸门」。
 *
 * ## 思路来源（Trimble SiteVision，B 级证据）
 *
 * `AveragedQRCodeModelPlacer` / `RollingAverageQRCodeModelPlacer`：
 * `minPoses = 5` / `maxPoses = 20` 的滚动平均 + `MaxSpreadCm` / `MaxSpreadDegrees`
 * 一致性闸门（散布太大说明这几帧不是同一个位姿，不平均）。
 *
 * ⚠️ **参考项目只给了字段名，没有导出默认数值**（`public float MaxSpreadCm;` 无初始化器）。
 * 所以下面三个阈值是**按本机噪声量级自定的**，不是照抄；来源逐条写在常量注释里。
 *
 * ## 延迟与散布闸门（为什么不会"转头拖影"）
 *
 * 窗口 20 帧 ≈ 1.2s（`SENSOR_DELAY_UI` ≈ 16.7Hz）。若一直平均，转 90° 时边界会拖在身后一秒，
 * 那是不可接受的。所以每帧都先量窗口内的**散布**：
 *
 * - 角散布 > [MAX_SPREAD_DEG] → 判"人在转"，**立刻清窗直通**；
 * - 位置散布 > 有效位置阈值 → 判"人在走"，同样清窗直通。
 *
 * 净效果：静止观察时（散布只剩罗盘噪声）得到平均后的稳定边界；一旦真动，退化为直通，
 * 延迟只出现在"本来就不该平滑"的场景之外。
 *
 * ## 位置闸门在民用 GPS 下是**弱闸门**（如实说明）
 *
 * 参考项目的位置来自 ARCore 的世界坐标（厘米级、连续），我们的位置来自 GPS（2s 一帧、
 * ±2~5m 跳变）。用固定的厘米阈值会在**每次 GPS 更新时**误判"位姿真变了"，
 * 于是平均永远填不满窗口。因此有效阈值取
 * `max(MAX_SPREAD_CM, 1.5 × 上报精度)`：精度 5m 时阈值 7.5m——
 * 这意味着"走了两三米"靠位置闸门是抓不住的（那是 GPS 分辨率的极限，不是实现的取舍）。
 * 真正起作用的是**角散布闸门**：转头 3° 就直通。
 *
 * ## 线程与生命周期
 *
 * 非线程安全（有可变窗口），按「渲染循环单线程持有」使用。
 * 页面切走 / 换图斑 / 关 AR 时调 [reset]。
 */
class ProjectionAverager(
    /** 最少累计多少帧才出平均结果（Trimble `RollingAverageQRCodeModelPlacer` 的 `minPoses`）。 */
    private val minFrames: Int = MIN_FRAMES,
    /** 窗口上限（同上 `maxPoses`）。 */
    private val maxFrames: Int = MAX_FRAMES,
    /** 角散布阈值（度）。 */
    private val maxSpreadDeg: Double = MAX_SPREAD_DEG,
    /** 位置散布阈值（厘米，会被上报精度抬高，见类注释）。 */
    private val maxSpreadCm: Double = MAX_SPREAD_CM
) {

    private class Sample(val frame: SpotOverlayFrame, val pose: CameraPose)

    /** 最近若干帧（队首最旧）。用 ArrayList 而不是 ArrayDeque：窗口 ≤ 20，删头代价可忽略。 */
    private val window = ArrayList<Sample>(maxFrames.coerceAtLeast(1))

    /** 当前窗口帧数（0 = 空）。 */
    val windowSize: Int get() = window.size

    /** 清空窗口：下一次 [push] 从 [AverageStatus.WARMING] 重新开始。 */
    fun reset() {
        window.clear()
    }

    /**
     * 喂入一帧投影结果。
     *
     * @param frame 本帧投影（[SpotOverlayProjection.project] 的输出）
     * @param pose 本帧位姿（散布闸门的输入）
     * @param accuracyM 本帧定位上报精度（米，`Location.accuracy`；≤0 = 设备未提供）
     * @return 本帧应当绘制的帧 + 来源 + 诊断量
     */
    fun push(frame: SpotOverlayFrame, pose: CameraPose, accuracyM: Float = 0f): AveragedProjection {
        // ① 空帧：没有可平均的顶点。清窗，避免恢复可见时把"画面外那几帧"平均进来，
        //    表现为边界从画面外缓缓滑入（比直接出现更像 bug）。
        if (!frame.isVisible) {
            window.clear()
            return AveragedProjection(frame, AverageStatus.BYPASS_EMPTY, 0, 0.0, 0.0)
        }

        // ② 拓扑变了：闭合环 ↔ 折线、或折线被视锥切成不同段数/不同顶点数。
        //    逐点平均要求下标语义一致；不一致时平均出来的路径会把两段不相邻的边连起来。
        val last = window.lastOrNull()
        if (last != null && !sameTopology(last.frame, frame)) {
            window.clear()
            window.add(Sample(frame, pose))
            return AveragedProjection(frame, AverageStatus.BYPASS_SHAPE, 1, 0.0, 0.0)
        }

        window.add(Sample(frame, pose))
        while (window.size > maxFrames) window.removeAt(0)

        val spreadDeg = angularSpreadDeg()
        val spreadCm = positionSpreadCm()

        // ③ 散布闸门：位姿真变了 → 不平均、直接输出，并**用本帧重开窗口**
        //    （不是清空——否则连续转动期间永远 WARMING，日志里也看不到"刚刚动过"）。
        val effectiveMaxCm = max(maxSpreadCm, accuracyM.toDouble() * POSITION_NOISE_FACTOR * 100.0)
        if (window.size >= 2 && (spreadDeg > maxSpreadDeg || spreadCm > effectiveMaxCm)) {
            window.clear()
            window.add(Sample(frame, pose))
            return AveragedProjection(frame, AverageStatus.BYPASS_SPREAD, 1, spreadDeg, spreadCm)
        }

        // ④ 窗口未满：直通（宁可不平滑，也不让画面晚半秒才出现）
        if (window.size < minFrames) {
            return AveragedProjection(
                frame, AverageStatus.WARMING, window.size, spreadDeg, spreadCm
            )
        }

        return AveragedProjection(
            frame = average(),
            status = AverageStatus.AVERAGED,
            frameCount = window.size,
            spreadDeg = spreadDeg,
            spreadCm = spreadCm
        )
    }

    // ------------------------------------------------------------------
    // 散布
    // ------------------------------------------------------------------

    /** 三轴（yaw/pitch/roll）成对最大差；yaw 走最短弧（359° 与 1° 差 2° 而不是 358°）。 */
    private fun angularSpreadDeg(): Double {
        if (window.size < 2) return 0.0
        var maxYaw = 0.0
        var maxPitch = 0.0
        var maxRoll = 0.0
        for (i in window.indices) {
            val a = window[i].pose
            for (j in i + 1 until window.size) {
                val b = window[j].pose
                maxYaw = max(maxYaw, abs(PoseSmoother.shortestDeltaDeg(a.yawDeg, b.yawDeg)))
                maxPitch = max(maxPitch, abs(a.pitchDeg - b.pitchDeg))
                maxRoll = max(maxRoll, abs(PoseSmoother.shortestDeltaDeg(a.rollDeg, b.rollDeg)))
            }
        }
        return max(maxYaw, max(maxPitch, maxRoll))
    }

    /** 水平成对最大距离（厘米）。高程不参与：GPS 高程噪声比水平大一个量级，纳入会盖掉水平信号。 */
    private fun positionSpreadCm(): Double {
        if (window.size < 2) return 0.0
        var maxM = 0.0
        for (i in window.indices) {
            val a = window[i].pose
            for (j in i + 1 until window.size) {
                val b = window[j].pose
                val d = GeoMath.horizontalDistanceMeters(
                    lon1Deg = a.lonDeg, lat1Deg = a.latDeg,
                    lon2Deg = b.lonDeg, lat2Deg = b.latDeg
                )
                if (d > maxM) maxM = d
            }
        }
        return maxM * 100.0
    }

    // ------------------------------------------------------------------
    // 平均
    // ------------------------------------------------------------------

    /**
     * 逐点平均。
     *
     * 逐点平均要求所有帧的 `paths` 结构与下标语义一致（由 [sameTopology] 保证）。
     * `nearestBearingDeg` **不平均**：方位是环形量，且它是 HUD 的"朝哪看"读数，
     * 平滑它只会让"转身后数字慢慢爬"，没有收益。`groundAltM` / `handheldHeightM`
     * 取最新（它们由标定与机高决定，抖动只来自标定变更，平均反而滞后一帧）。
     */
    private fun average(): SpotOverlayFrame {
        val n = window.size
        val latest = window.last().frame
        val paths = latest.paths.mapIndexed { pathIndex, strip ->
            strip.mapIndexed { vertexIndex, _ ->
                var u = 0.0
                var v = 0.0
                var depth = 0.0
                for (sample in window) {
                    val p = sample.frame.paths[pathIndex][vertexIndex]
                    u += p.u
                    v += p.v
                    depth += p.depthM
                }
                ScreenPoint(
                    u = (u / n).toFloat(),
                    v = (v / n).toFloat(),
                    depthM = (depth / n).toFloat()
                )
            }
        }
        var distSum = 0.0
        var distCount = 0
        for (sample in window) {
            val d = sample.frame.nearestDistanceM ?: continue
            distSum += d
            distCount++
        }
        return latest.copy(
            paths = paths,
            nearestDistanceM = if (distCount == 0) null else distSum / distCount
        )
    }

    private fun sameTopology(a: SpotOverlayFrame, b: SpotOverlayFrame): Boolean {
        if (a.closed != b.closed) return false
        if (a.paths.size != b.paths.size) return false
        for (i in a.paths.indices) {
            if (a.paths[i].size != b.paths[i].size) return false
        }
        return true
    }

    companion object {

        /** 出平均结果所需的最少帧数（参考 `RollingAverageQRCodeModelPlacer(minPoses = 5)`）。 */
        const val MIN_FRAMES: Int = 5

        /** 窗口上限（参考同类的 `maxPoses = 20`）。 */
        const val MAX_FRAMES: Int = 20

        /**
         * 角散布阈值（度）。
         *
         * **本机自定值，非照抄**：参考项目未导出数值。定 3.0° 的依据是
         * `PoseSmoother` 的实测噪声量级——静止时平滑后 yaw 残余抖动约 ±0.5~1°，
         * 成对最大差约 2°；而"人在转"的最慢可辨速度约 3°/s，在 1.2s 窗口内必然 > 3°。
         * 取 3° 让静止抖动全部落在平均区、真实转动立刻直通。
         */
        const val MAX_SPREAD_DEG: Double = 3.0

        /**
         * 位置散布阈值（厘米）。
         *
         * 参考项目的 `MaxSpreadCm` 是 ARCore 世界坐标口径（厘米级、连续）；我们的位置是
         * GPS（2s 一帧、±2~5m 跳变）。取 200cm（2m）作为**下限**，实际生效阈值会被
         * 上报精度抬高到 `1.5 × accuracy`（见 [POSITION_NOISE_FACTOR]），
         * 否则每次 GPS 更新都会被判成"位姿真变了"，窗口永远填不满。
         */
        const val MAX_SPREAD_CM: Double = 200.0

        /**
         * 位置噪声系数：有效位置阈值 = `max(MAX_SPREAD_CM, 系数 × 精度)`。
         *
         * 1.5 的来历：两个独立定位点各自有 ±acc 的 68% 误差，其差的 68% 半径约
         * `√2 × acc ≈ 1.41 × acc`；取 1.5 让"同一位置的两次定位"稳定落在阈值内。
         */
        const val POSITION_NOISE_FACTOR: Double = 1.5
    }
}
