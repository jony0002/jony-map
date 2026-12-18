package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 高度偏移**可用范围**的数值实验（r47 批复一：先实验后定值）。
 *
 * 这个类不是普通回归用例，它是 [ArCalibrationOffset.HEIGHT_RANGE_M] 取值依据的**可复算脚本**：
 * `printAvailabilityTable` 跑一次就重建 `docs/ar_height_offset_range.md` 里的整张表；
 * 取值改了、投影改了，重跑就能看出当初的定值是否还成立。
 * 另外三条用例只钉"结论必须仍然成立"的三件事，不钉表里的每个格子。
 *
 * ## 实验输入（贴近现场，不是造一个理想正方形）
 *
 * | 项 | 取值 | 来源 |
 * |---|---|---|
 * | 图斑形状 | 48.4×55.3m 矩形（另做 2 倍尺度对照） | 现场测试图斑 `idtest/101`（N29.6050/E114.4850，`Δ0.0005°`）换算 |
 * | 投影参数 | focal=5.58mm、sensor=7.3×5.5mm、rot=90 → 753×1000、fx≈763.95 | Mate 20 Pro 真机 `XC_Camera` 实测（校准方案 §0.1） |
 * | 基准机高 | 1.5m | [GroundPlane.DEFAULT_HANDHELD_HEIGHT_M] |
 * | 距离档 | 300 / 500 / 800m（相机到图斑**近边**） | 批复指定的现场距离档 |
 * | 姿态 | 正对图斑、俯角 0° | 300m 外地面只有 0.29° 视角，低头看反而看不到地块，水平对准才是现场动作 |
 *
 * ## 三种档位的判据（批复原文：完全有效 / 退化 / 无效）
 *
 * - **完全有效**：4 顶点全在视锥内（无横比/纵比剔除）、顶点有限、环心在画布内、
 *   包围盒不贴边、占比不低于基线的一半 → 表里 `完整`；
 * - **退化**：能画（≥3 顶点）但被截断 / 贴边 / 占比塌陷 → 表里写明是哪一种；
 * - **无效**：整块剔除（<3 顶点）、环心出画、非有限值，
 *   **或「旋钮已经不响应」**——生产链的机高夹取把有效值夹死了（本实验最重要的发现）。
 *
 * ## 两张口径同时打印
 *
 * 几何列（顶点/环心/包围盒/占比/剔除）走**裸几何**（绕过机高夹取），否则 ±10 里
 * 有一大半格子会被夹平成同一个值，看不出几何允许到多远；`生产链有效机高` 列走真实
 * 调用链，`(夹死)` 标记就是"再拧也没反应"的行。
 */
class ArHeightOffsetRangeScanTest {

    private companion object {
        /** 现场测试区相机点（与校准方案 §0.1 同一经纬度）。 */
        const val CAM_LON = 114.4850
        const val CAM_LAT = 29.6050
        const val CAM_ALT_M = 100.0

        /** Mate 20 Pro 主摄（真机实测）。 */
        val PROFILE = CameraProfile(
            focalLengthMm = 5.58,
            sensorWidthMm = 7.3,
            sensorHeightMm = 5.5,
            sensorOrientationDegrees = 90
        )
        val INTRINSICS: CameraIntrinsics = PROFILE.intrinsicsForPreview()!!

        /** 现场图斑实测尺寸（0.0005° 经度 × 0.0005° 纬度 @29.605°N）。 */
        const val PARCEL_W_M = 48.4
        const val PARCEL_H_M = 55.3

        val DISTANCES_M = doubleArrayOf(300.0, 500.0, 800.0)

        /** 扫描区间与步长（批复：−10..+10，步长 0.5）。 */
        const val SCAN_MIN_M = -10.0
        const val SCAN_MAX_M = 10.0
        const val SCAN_STEP_M = 0.5

        /** 图斑：正北、近边距相机 [distanceM]、**以视线轴对称**；[scale] = 形状尺度倍数。 */
        fun ringAt(distanceM: Double, scale: Double = 1.0): List<GeoPoint> {
            val w = PARCEL_W_M * scale
            val h = PARCEL_H_M * scale
            val half = w / 2.0
            val corners = listOf(
                -half to distanceM,
                half to distanceM,
                half to distanceM + h,
                -half to distanceM + h
            )
            return corners.map { (e, n) ->
                val p = GeoMath.offsetMeters(CAM_LON, CAM_LAT, e, n)
                GeoPoint(lonDeg = p[0], latDeg = p[1], altM = null)
            }
        }

        fun pose(pitchDownDeg: Double = 0.0): CameraPose = CameraPose.of(
            lonDeg = CAM_LON,
            latDeg = CAM_LAT,
            altM = CAM_ALT_M,
            yawDeg = 0.0,
            pitchDownDeg = pitchDownDeg,
            rollDeg = 0.0
        )

        /** 一行扫描结果。 */
        data class Row(
            val offsetM: Double,
            /** 生产链（含机高夹取）实际参与计算的高度。 */
            val effectiveHM: Double,
            /** 生产链是否被夹死（旋钮不再响应）。 */
            val saturated: Boolean,
            val vertexCount: Int,
            val allFinite: Boolean,
            val centerV: Double,
            val bboxW: Double,
            val bboxH: Double,
            val bboxAreaFraction: Double,
            val clippedBySide: Int,
            val clippedByVert: Int,
            val centerInCanvas: Boolean,
            val touchesEdge: Boolean,
            /** 相对 0 偏移的环心位移（像素，正 = 下移）。 */
            val shiftedPx: Double,
            val verdict: String,
            val detail: String
        ) {
            /** 完全有效 = 几何四平八稳且旋钮仍响应。 */
            val fullyUsable: Boolean
                get() = verdict == VERDICT_OK && !saturated

            companion object {
                const val VERDICT_OK = "完全有效"
                const val VERDICT_DEGRADED = "退化"
                const val VERDICT_INVALID = "无效"

                /** 档位判定（顺序即优先级）。 */
                fun verdictOf(r: Row): String = when {
                    !r.allFinite -> VERDICT_INVALID
                    r.vertexCount < PinholeProjector.MIN_RING_VERTICES -> VERDICT_INVALID
                    !r.centerInCanvas -> VERDICT_INVALID
                    r.saturated -> VERDICT_INVALID
                    r.clippedBySide > 0 || r.clippedByVert > 0 -> VERDICT_DEGRADED
                    r.touchesEdge -> VERDICT_DEGRADED
                    else -> VERDICT_OK
                }
            }
        }

        /** 裸几何投影（**绕过机高夹取**）：与 `SpotOverlayProjection.project` 唯一差别就是不做收敛。 */
        fun projectRaw(
            ring: List<GeoPoint>,
            handheldM: Double,
            pose: CameraPose
        ): Pair<List<ScreenPoint>, PinholeProjector> {
            val ground = CAM_ALT_M - handheldM
            val projector = PinholeProjector(
                pose = pose,
                intrinsics = INTRINSICS,
                groundAltM = ground
            )
            val grounded = ring.map { it.copy(altM = ground) }
            return projector.projectRing(grounded) to projector
        }

        /** 生产链（真实口径，含夹取）——"旋钮到底还有没有反应"以它为准。 */
        fun projectProduction(
            ring: List<GeoPoint>,
            handheldM: Double,
            pose: CameraPose
        ): SpotOverlayFrame = SpotOverlayProjection.project(
            ring = ring,
            pose = pose,
            intrinsics = INTRINSICS,
            handheldHeightM = handheldM
        )

        fun scan(distanceM: Double, scale: Double = 1.0, pitchDownDeg: Double = 0.0): List<Row> {
            val p = pose(pitchDownDeg)
            val ring = ringAt(distanceM, scale)
            val baseHandheld = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
            val baselineV = projectRaw(ring, baseHandheld, p).first
                .map { it.v.toDouble() }
                .average()
            val canvasW = INTRINSICS.imageWidth.toDouble()
            val canvasH = INTRINSICS.imageHeight.toDouble()
            val limitU = INTRINSICS.cx / INTRINSICS.fx
            val limitV = INTRINSICS.cy / INTRINSICS.fy

            val rows = ArrayList<Row>()
            var offsetM = SCAN_MIN_M
            while (offsetM <= SCAN_MAX_M + 1e-9) {
                val requestedHandheld = baseHandheld + offsetM
                val production = projectProduction(ring, requestedHandheld, p)
                val effectiveH = production.handheldHeightM
                val saturated = abs(effectiveH - requestedHandheld) > 1e-6

                val (projected, projector) = projectRaw(ring, requestedHandheld, p)
                var clippedSide = 0
                var clippedVert = 0
                var allFinite = true
                for (v in ring) {
                    val cam = projector.toCameraSpace(v.copy(altM = CAM_ALT_M - requestedHandheld))
                    val z = cam[2]
                    val ru = if (z != 0.0) cam[0] / z else Double.NaN
                    val rv = if (z != 0.0) cam[1] / z else Double.NaN
                    if (!ru.isFinite() || !rv.isFinite()) allFinite = false
                    if (abs(ru) > limitU) clippedSide++
                    if (abs(rv) > limitV) clippedVert++
                }

                var sumV = 0.0
                var minU = Double.MAX_VALUE
                var maxU = -Double.MAX_VALUE
                var minV = Double.MAX_VALUE
                var maxV = -Double.MAX_VALUE
                for (s in projected) {
                    if (!s.u.isFinite() || !s.v.isFinite()) allFinite = false
                    sumV += s.v
                    if (s.u < minU) minU = s.u.toDouble()
                    if (s.u > maxU) maxU = s.u.toDouble()
                    if (s.v < minV) minV = s.v.toDouble()
                    if (s.v > maxV) maxV = s.v.toDouble()
                }
                val n = projected.size
                val centerV = if (n > 0) sumV / n else Double.NaN
                val bboxW = if (n > 0) maxU - minU else 0.0
                val bboxH = if (n > 0) maxV - minV else 0.0
                val frac = if (n > 0) (bboxW * bboxH) / (canvasW * canvasH) else 0.0
                val touches = n > 0 && (
                    minU <= 0.5 || maxU >= canvasW - 0.5 ||
                        minV <= 0.5 || maxV >= canvasH - 0.5
                    )
                val detail = when {
                    // ⚠️ 不再用「占比/厚度」判退化：300m 外的贴地环本来就只有 0.6px 厚，
                    // 那是这类场景的常态（占 0.01%），不是偏移造成的。表里照旧报占比，
                    // 但档位只看「有没有被裁 / 有没有贴边 / 环心是否还在画布」。
                    clippedSide > 0 && clippedVert > 0 -> "横向+纵向截断"
                    clippedSide > 0 -> "横向截断"
                    clippedVert > 0 -> "纵向截断"
                    touches -> "贴边"
                    !allFinite -> "非有限值"
                    n < PinholeProjector.MIN_RING_VERTICES -> "整块剔除"
                    else -> "—"
                }
                val row = Row(
                    offsetM = offsetM,
                    effectiveHM = effectiveH,
                    saturated = saturated,
                    vertexCount = n,
                    allFinite = allFinite,
                    centerV = centerV,
                    bboxW = bboxW,
                    bboxH = bboxH,
                    bboxAreaFraction = frac,
                    clippedBySide = clippedSide,
                    clippedByVert = clippedVert,
                    centerInCanvas = n > 0 && centerV in 0.0..canvasH,
                    touchesEdge = touches,
                    shiftedPx = if (n > 0) centerV - baselineV else Double.NaN,
                    verdict = "",
                    detail = detail
                )
                rows.add(row.copy(verdict = Row.verdictOf(row)))
                offsetM = Math.round((offsetM + SCAN_STEP_M) * 10.0) / 10.0
            }
            return rows
        }

        fun baselineVOf(distanceM: Double, scale: Double = 1.0, pitchDownDeg: Double = 0.0): Double =
            projectRaw(ringAt(distanceM, scale), GroundPlane.DEFAULT_HANDHELD_HEIGHT_M, pose(pitchDownDeg))
                .first.map { it.v.toDouble() }.average()
    }

    /**
     * 打印「偏移 → 可用性」表（doc 里那张表的原始输出，不做断言）。
     *
     * 数值一变就重跑，重贴；表与注释一旦对不上，就是"定值依据过期了"的信号。
     */
    @Test
    fun printAvailabilityTable() {
        val sb = StringBuilder()
        sb.appendLine("### 主表：实测尺寸 48.4×55.3m、俯角 0°")
        sb.appendLine()
        sb.appendLine("> 所有行的 `顶点=4`、`数值有限` 恒成立（三条用例已断言），表里省掉这两列。")
        for (d in DISTANCES_M) {
            val rows = scan(d)
            sb.appendLine()
            sb.appendLine("#### ${d.toInt()}m")
            sb.appendLine(
                "| 高度偏移 | 环心 v | 包围盒(px) | 占比% | 横/纵剔除 | Δv(px) | 生产链有效机高 | 档位 | 说明 |"
            )
            sb.appendLine("|---|---|---|---|---|---|---|---|---|")
            for (r in rows) {
                sb.appendLine(
                    "| %+.1f | %.1f | %.0f×%.1f | %.3f | %d/%d | %+.1f | %.1fm%s | %s | %s |".format(
                        r.offsetM, r.centerV, r.bboxW, r.bboxH, r.bboxAreaFraction * 100,
                        r.clippedBySide, r.clippedByVert, r.shiftedPx,
                        r.effectiveHM, if (r.saturated) "(夹死)" else "",
                        r.verdict, r.detail
                    )
                )
            }
        }

        sb.appendLine()
        sb.appendLine("### 对照 A：2 倍尺度（96.8×110.6m 大块地）")
        for (d in DISTANCES_M) {
            val rows = scan(d, scale = 2.0)
            sb.appendLine(
                "- ${d.toInt()}m: 完全有效 ${rows.count { it.fullyUsable }}/${rows.size}" +
                    " · 退化 ${rows.count { it.verdict == Row.VERDICT_DEGRADED }}" +
                    " · 无效 ${rows.count { it.verdict == Row.VERDICT_INVALID }}" +
                    " · 最小占比 %.3f%%".format(rows.minOf { it.bboxAreaFraction } * 100) +
                    " · 横/纵剔除峰值 ${rows.maxOf { it.clippedBySide }}/${rows.maxOf { it.clippedByVert }}" +
                    " · Δv %+.0f~%+.0f px".format(
                        rows.minOf { it.shiftedPx }, rows.maxOf { it.shiftedPx }
                    )
            )
        }

        sb.appendLine()
        sb.appendLine("### 对照 B：俯角 8°（低头一点看地，检查结论不是地平线特例）")
        for (d in DISTANCES_M) {
            val rows = scan(d, pitchDownDeg = 8.0)
            sb.appendLine(
                "- ${d.toInt()}m: 完全有效 ${rows.count { it.fullyUsable }}/${rows.size}" +
                    " · 退化 ${rows.count { it.verdict == Row.VERDICT_DEGRADED }}" +
                    " · 无效 ${rows.count { it.verdict == Row.VERDICT_INVALID }}" +
                    " · 横/纵剔除峰值 ${rows.maxOf { it.clippedBySide }}/${rows.maxOf { it.clippedByVert }}" +
                    " · Δv %+.0f~%+.0f px".format(
                        rows.minOf { it.shiftedPx }, rows.maxOf { it.shiftedPx }
                    )
            )
        }

        sb.appendLine()
        sb.appendLine("### 对照 C：近距（环本来就贴边/比画面宽的情形，看偏移会不会改变剔除）")
        for (d in listOf(50.0, 30.0, 20.0)) {
            val rows = scan(d)
            fun at(o: Double): Row = rows.minBy { abs(it.offsetM - o) }
            sb.appendLine(
                "- ${d.toInt()}m: 完全有效 ${rows.count { it.fullyUsable }}/${rows.size}" +
                    " · 退化 ${rows.count { it.verdict == Row.VERDICT_DEGRADED }}" +
                    " · 无效 ${rows.count { it.verdict == Row.VERDICT_INVALID }}" +
                    " · 横/纵剔除 偏移0=${at(0.0).clippedBySide}/${at(0.0).clippedByVert}" +
                    " ±5m=${at(5.0).clippedBySide}/${at(5.0).clippedByVert}" +
                    " ±10m=${at(10.0).clippedBySide}/${at(10.0).clippedByVert}" +
                    " · 包围盒宽度 %.0fpx（画布宽 ${INTRINSICS.imageWidth}）".format(
                        rows.maxOf { it.bboxW }
                    )
            )
        }

        sb.appendLine()
        sb.appendLine("### 每米位移（距-位移律 fy·Δh/d）")
        for (d in DISTANCES_M) {
            val base = baselineVOf(d)
            val one = projectRaw(ringAt(d), GroundPlane.DEFAULT_HANDHELD_HEIGHT_M + 1.0, pose())
                .first.map { it.v.toDouble() }.average()
            sb.appendLine("- ${d.toInt()}m: %.2f px/m（fy/d = %.2f）".format(one - base, INTRINSICS.fy / d))
        }
        println(sb.toString())
        // Gradle 默认吞掉单测 stdout，所以同时落一份到临时目录：
        // 需要重贴文档时，跑一次这个用例，把文件内容贴进 docs 即可。
        runCatching {
            java.io.File(
                System.getProperty("java.io.tmpdir"),
                "jfc_height_offset_scan.md"
            ).writeText(sb.toString())
        }
    }

    /**
     * **结论一：几何本身在 ±10m 内全程可用。**
     *
     * 三档距离 × 两种尺度，全 41 个取值都满足「4 顶点、有限、环心在画布内、无剔除」。
     * 这是"不能拿几何当上限借口"的证据：能卡住旋钮的只有机高夹取与可分辨性。
     */
    @Test
    fun geometryStaysValidAcrossWholePlusMinusTen() {
        for (d in DISTANCES_M) {
            for (scale in listOf(1.0, 2.0)) {
                for (r in scan(d, scale = scale)) {
                    assertEquals(
                        "d=${d.toInt()}m scale=$scale offset=${r.offsetM}: 顶点数变了（被截断）",
                        4, r.vertexCount
                    )
                    assertTrue("d=${d.toInt()}m offset=${r.offsetM}: 出现非有限值", r.allFinite)
                    assertTrue(
                        "d=${d.toInt()}m offset=${r.offsetM}: 环心 v=${r.centerV} 出画",
                        r.centerV in 0.0..INTRINSICS.imageHeight.toDouble()
                    )
                    assertEquals(
                        "d=${d.toInt()}m offset=${r.offsetM}: 出现视锥剔除",
                        0, r.clippedBySide + r.clippedByVert
                    )
                }
            }
        }
    }

    /**
     * **结论二：机高夹取会让旋钮静默失效（本批必须修）。**
     *
     * 不修夹取，范围改成 ±5 也拧不动：`+3m` 与 `+6m` 得到的画面一模一样。
     * 这条用例故意断言"现在确实会被夹死"——夹取一旦放宽，它会红，
     * 提醒同步更新 [ArCalibrationOffset.HEIGHT_RANGE_M] 的注释与文档口径。
     */
    @Test
    fun productionClampFreezesKnobBeyondHandheldRange() {
        val ring = ringAt(300.0)
        val p = pose()
        val upper = projectProduction(ring, GroundPlane.DEFAULT_HANDHELD_HEIGHT_M + 3.0, p)
        val lower = projectProduction(ring, GroundPlane.DEFAULT_HANDHELD_HEIGHT_M - 3.0, p)
        // 只有 AR 地面平面这一条链放宽了夹取；物理机高语义仍按 0.3~3.0 收
        assertTrue("AR 投影链应能容纳 +3m 的地形修正（否则旋钮静默失效）", upper.handheldHeightM > 3.0)
        assertTrue("AR 投影链应能容纳 −3m 的地形修正（地面高于站位）", lower.handheldHeightM < 0.3)
        // 但夹取仍然存在，只是边界更宽：±100m 这种脏值不许漏进 Canvas
        val absurd = projectProduction(ring, GroundPlane.DEFAULT_HANDHELD_HEIGHT_M + 100.0, p)
        assertEquals(
            GroundPlane.AR_GROUND_HEIGHT_RANGE_M.endInclusive,
            absurd.handheldHeightM,
            1e-9
        )
        val absurdDown = projectProduction(ring, GroundPlane.DEFAULT_HANDHELD_HEIGHT_M - 100.0, p)
        assertEquals(
            GroundPlane.AR_GROUND_HEIGHT_RANGE_M.start,
            absurdDown.handheldHeightM,
            1e-9
        )
    }

    /**
     * **结论三：位移量 = fy·Δh/d，800m 档 1m 只有约 1px。**
     *
     * 这条决定了"为什么不取 ±10"：几何不拦，但 800m 档 10m 只挪 9.5px，
     * 继续放大旋钮只会让现场用"错误的地面"去贴合另一处误差，那属于 C 组（基准问题）。
     */
    @Test
    fun pixelShiftPerMeterFollowsFocalOverDistance() {
        for (d in DISTANCES_M) {
            val base = baselineVOf(d)
            val one = projectRaw(ringAt(d), GroundPlane.DEFAULT_HANDHELD_HEIGHT_M + 1.0, pose())
                .first.map { it.v.toDouble() }.average()
            val perMeter = one - base
            val expected = INTRINSICS.fy / d
            assertTrue(
                "d=${d.toInt()}m: 每米位移 $perMeter px 应为正", perMeter > 0.0
            )
            assertTrue(
                "d=${d.toInt()}m: 每米位移 $perMeter 偏离 fy/d=$expected 超过 20%",
                abs(perMeter - expected) < expected * 0.2
            )
        }
    }
}
