package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 现场微调偏移的纯逻辑：步进、量化、夹范围、方位角归一、日志文案。
 *
 * 这些断言之所以值得写，是因为它们全是"错了也不崩、只是环画错"的量：
 * 步进写成 `+= 0.1` 会积出 `0.30000000000000004`；方位角减法忘了归一会在 0° 附近
 * 冒出 `-357.7°`；夹范围写成回绕会让长按从 +10° 跳到 −10°。界面上一眼看不出，
 * 只有日志和单测能拦住。
 */
class ArCalibrationOffsetTest {

    @Test
    fun defaultsAreZero_soEveryLaunchStartsUncalibrated() {
        val offset = ArCalibrationOffset()
        assertEquals(0.0, offset.headingDeg, 0.0)
        assertEquals(0.0, offset.heightM, 0.0)
        assertTrue("默认态必须能被 isZero 认出来（周期日志据此决定是否打校准段）", offset.isZero)
        assertEquals("0.0°", offset.headingDisplay())
        assertEquals("0.0m", offset.heightDisplay())
    }

    @Test
    fun steppingAccumulatesWithoutFloatDrift() {
        var offset = ArCalibrationOffset()
        repeat(3) { offset = offset.stepHeading(1) }
        // 逐次 += 0.1 会得到 0.30000000000000004；量化后必须正好是 0.3
        assertEquals(0.3, offset.headingDeg, 0.0)
        assertEquals("+0.3°", offset.headingDisplay())

        repeat(5) { offset = offset.stepHeight(1) }
        assertEquals(0.5, offset.heightM, 0.0)
        assertEquals("+0.5m", offset.heightDisplay())
    }

    @Test
    fun negativeStepsKeepSignAndFormat() {
        val offset = ArCalibrationOffset().stepHeading(-4).stepHeight(-3)
        assertEquals(-0.4, offset.headingDeg, 0.0)
        assertEquals(-0.3, offset.heightM, 0.0)
        assertEquals("-0.4°", offset.headingDisplay())
        assertEquals("-0.3m", offset.heightDisplay())
        assertFalse(offset.isZero)
    }

    @Test
    fun stepsClampInsteadOfWrapping() {
        // 长按一次走 10 步，连按几次就会撞边界；回绕会让环突然翻到另一侧
        val maxHeading = ArCalibrationOffset().stepHeading(1000)
        assertEquals(ArCalibrationOffset.HEADING_RANGE_DEG.endInclusive, maxHeading.headingDeg, 0.0)
        val minHeading = ArCalibrationOffset().stepHeading(-1000)
        assertEquals(ArCalibrationOffset.HEADING_RANGE_DEG.start, minHeading.headingDeg, 0.0)

        val maxHeight = ArCalibrationOffset().stepHeight(1000)
        assertEquals(ArCalibrationOffset.HEIGHT_RANGE_M.endInclusive, maxHeight.heightM, 0.0)
        val minHeight = ArCalibrationOffset().stepHeight(-1000)
        assertEquals(ArCalibrationOffset.HEIGHT_RANGE_M.start, minHeight.heightM, 0.0)
    }

    @Test
    fun headingIsSubtractedOnce_andNormalizedInto0To360() {
        val offset = ArCalibrationOffset(headingDeg = 2.3)
        assertEquals(121.1, offset.adjustedAzimuthDeg(123.4), 1e-9)
        // 原始方位角小于偏移时必须绕回，而不是给负数（负数进 CameraPose 会让整层反向）
        assertEquals(358.7, offset.adjustedAzimuthDeg(1.0), 1e-9)
        // 偏移为 0 时严格恒等（不做无意义的浮点抖动）
        assertEquals(0.0, ArCalibrationOffset().adjustedAzimuthDeg(0.0), 0.0)
        assertEquals(359.9, ArCalibrationOffset().adjustedAzimuthDeg(359.9), 1e-9)
    }

    @Test
    fun heightOffsetLiftsLine_andIsClampedByGroundPlane() {
        // v0.2.7 符号翻转：正偏移 = **线在画面里上升** = 认为机位更矮
        // （现场 UX 问题①：原来 + 是降，每次都要先想一下）
        assertEquals(1.2, ArCalibrationOffset(heightM = 0.3).adjustedHandheldHeightM(), 1e-9)
        assertEquals(1.8, ArCalibrationOffset(heightM = -0.3).adjustedHandheldHeightM(), 1e-9)
        // 极端值交给 GroundPlane 收敛，返回值必须是"实际生效的那个数"而不是原始和。
        // ⚠️ 收敛用 AR 口径（机高 ±5m 地形修正），不是物理机高 0.3~3.0：
        // 用后者会把 ±1.2 之外的部分夹平，旋钮静默失效（r47 数值实验）。
        // 符号翻转后：heightM 极大 → 机高被压到**下限**；极小 → 顶到**上限**。
        assertEquals(
            GroundPlane.AR_GROUND_HEIGHT_RANGE_M.start,
            ArCalibrationOffset(heightM = 99.0).adjustedHandheldHeightM(),
            1e-9
        )
        assertEquals(
            GroundPlane.AR_GROUND_HEIGHT_RANGE_M.endInclusive,
            ArCalibrationOffset(heightM = -99.0).adjustedHandheldHeightM(),
            1e-9
        )
    }

    @Test
    fun heightRangeIsTheDecidedFiveMeters() {
        // 这个数字是**批复决定**，不是随手取的：依据见 docs/ar_height_offset_range.md
        // （±10 几何全程可用 → 几何不设上限；按"可分辨性 + 仍属地面高差"取 ±5）。
        // 改它必须同步那份文档与校准方案 §2.0.1 的"高度能拧多远"一行。
        assertEquals(-5.0, ArCalibrationOffset.HEIGHT_RANGE_M.start, 0.0)
        assertEquals(5.0, ArCalibrationOffset.HEIGHT_RANGE_M.endInclusive, 0.0)
        assertEquals(0.1, ArCalibrationOffset.HEIGHT_STEP_M, 0.0)
        // 长按一次走 10 步 = 1.0m，从 0 到边界要约 5 次长按（现场可接受的手速）
        assertEquals(5.0, ArCalibrationOffset.HEIGHT_STEP_M * 10 * 5, 1e-9)
    }

    /**
     * 钳制到边界时**不许被夹取吃掉**（r47 批复一.1 的核心不变量）。
     *
     * 这是"±5 是真的能拧到 5"的唯一保证：若 HEIGHT_RANGE_M 超过
     * `AR_GROUND_HEIGHT_RANGE_M` 的可容纳幅度，边界这两档会算出与内档相同的有效机高，
     * 现场表现为"拧到头了画面不动"。两条断言互为上下界，任一方向越界都会红。
     */
    @Test
    fun clampBoundariesStayInsideGroundPlaneTolerance() {
        val maxH = ArCalibrationOffset().stepHeight(1000).heightM
        val minH = ArCalibrationOffset().stepHeight(-1000).heightM
        assertEquals(ArCalibrationOffset.HEIGHT_RANGE_M.endInclusive, maxH, 0.0)
        assertEquals(ArCalibrationOffset.HEIGHT_RANGE_M.start, minH, 0.0)
        // 边界处有效机高必须严格等于 1.5 − 偏移（未被夹取）
        assertEquals(
            GroundPlane.DEFAULT_HANDHELD_HEIGHT_M - maxH,
            ArCalibrationOffset().stepHeight(1000).adjustedHandheldHeightM(),
            1e-9
        )
        assertEquals(
            GroundPlane.DEFAULT_HANDHELD_HEIGHT_M - minH,
            ArCalibrationOffset().stepHeight(-1000).adjustedHandheldHeightM(),
            1e-9
        )
        // 且必须留有余量：钳制边界要严格窄于夹取边界，否则现场分不清"到边界"与"夹死了"。
        // v0.2.7 符号翻转：heightM 越大 → 机高越小 → 逼近**下界**；反之逼近上界。
        assertTrue(
            "上边界 $maxH 太贴近夹取下界 ${GroundPlane.AR_GROUND_HEIGHT_RANGE_M.start - 1.5}",
            -maxH > GroundPlane.AR_GROUND_HEIGHT_RANGE_M.start -
                GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
        )
        assertTrue(
            "下边界 $minH 太贴近夹取上界 ${GroundPlane.AR_GROUND_HEIGHT_RANGE_M.endInclusive - 1.5}",
            -minH < GroundPlane.AR_GROUND_HEIGHT_RANGE_M.endInclusive -
                GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
        )
    }

    @Test
    fun headingLogCarriesRawAndAdjusted() {
        val offset = ArCalibrationOffset(headingDeg = 2.3)
        assertEquals(
            "朝向偏移=+2.3° 原始方位角=123.4° 调整后=121.1°",
            offset.headingLog(123.4)
        )
        // 绕回场景的日志也要是 0~360 的读法，不能出现 -2.7°
        assertEquals(
            "朝向偏移=+2.3° 原始方位角=1.0° 调整后=358.7°",
            offset.headingLog(1.0)
        )
    }

    @Test
    fun heightLogCarriesBothGroundPlanes() {
        // v0.2.7：`+0.3` = 线上升 0.3m = 机高变小（1.5→1.2）= 地面抬高（98.5→98.8）
        val offset = ArCalibrationOffset(heightM = 0.3)
        assertEquals(
            "高度偏移=+0.3m 原始机高=1.5m 调整后=1.2m 原始地面=98.5m 调整后=98.8m",
            offset.heightLog(cameraAltM = 100.0)
        )
    }

    @Test
    fun zeroOffsetLogsZeroWithoutPlusSign() {
        // 0 写成 +0.0 会让人误以为"还有修正量"，现场排障时最恨这种假信息
        assertEquals("0.0°", ArCalibrationOffset().headingDisplay())
        assertEquals(
            "朝向偏移=0.0° 原始方位角=123.4° 调整后=123.4°",
            ArCalibrationOffset().headingLog(123.4)
        )
    }

    @Test
    fun nonFiniteAzimuthIsNotFakedIntoNorth() {
        // 传感器偶发 NaN（部分机型灭屏恢复时会吐 NaN）。这里**刻意不伪造 0°**：
        // 0° 会让环指向正北且照常绘制——现场看到的是"一个位置错误的环"，
        // 比"不画环 + 日志说视锥内顶点=0"糟糕得多。NaN 传下去由裁剪链路兜底不绘制。
        val adjusted = ArCalibrationOffset(headingDeg = 1.0).adjustedAzimuthDeg(Double.NaN)
        assertTrue("非有限输入必须原样返回而非伪造角度", adjusted.isNaN())
        // 步进收到 NaN 时归零，避免 NaN 粘在状态里再也拧不动
        assertEquals(0.0, ArCalibrationOffset(headingDeg = Double.NaN).stepHeading(1).headingDeg, 0.0)
    }

    // ---------------------------------------------------------------- 水平平移（v0.2.8）

    @Test
    fun lateralStepTurnsIntoCameraShiftInWorldCoordinates() {
        // 朝北（yaw=0）时"线右移 1 步（0.2m）" ⇒ 相机左移 0.2m ⇒ 东向 −0.2、北向 0
        val north = ArCalibrationOffset.cameraShiftForLateral(0.0, 1)
        assertEquals(-0.2, north[0], 1e-9)
        assertEquals(0.0, north[1], 1e-9)

        // 朝东（yaw=90）时"右"是正南 ⇒ 相机往北挪 0.2m ⇒ 东向 0、北向 +0.2
        val east = ArCalibrationOffset.cameraShiftForLateral(90.0, 1)
        assertEquals(0.0, east[0], 1e-9)
        assertEquals(0.2, east[1], 1e-9)

        // 负步数（线左移）方向必须相反
        val back = ArCalibrationOffset.cameraShiftForLateral(0.0, -1)
        assertEquals(0.2, back[0], 1e-9)
    }

    @Test
    fun repeatedLateralStepsDoNotDriftInMagnitude() {
        // ⚠️ 这条钉的是"不做十进制量化"这个决定。每步在世界坐标里是 (−0.1414, +0.1414)
        // （45° 航向），若每步都把分量舍到 0.1，按 10 次只走了 71%，而界面写着 2.0m。
        var offset = ArCalibrationOffset()
        repeat(10) {
            val vec = ArCalibrationOffset.cameraShiftForLateral(45.0, 1)
            offset = offset.addShift(vec[0], vec[1])
        }
        val magnitude = kotlin.math.hypot(offset.shiftEastM, offset.shiftNorthM)
        assertEquals("10 步 × 0.2m 必须正好 2.0m", 2.0, magnitude, 1e-6)
        assertEquals("2.0m", offset.shiftDisplay())
    }

    @Test
    fun lateralShiftIsClampedAndZeroedOnNonFinite() {
        val far = ArCalibrationOffset().addShift(99.0, -99.0)
        assertEquals(5.0, far.shiftEastM, 0.0)
        assertEquals(-5.0, far.shiftNorthM, 0.0)
        // NaN 不能粘进状态：否则经纬度算出 NaN，整环消失且再也拧不回来
        val dirty = ArCalibrationOffset().addShift(Double.NaN, 1.0)
        assertEquals(0.0, dirty.shiftEastM, 0.0)
        assertEquals(1.0, dirty.shiftNorthM, 0.0)
    }

    @Test
    fun shiftedLonLatMovesNorthByRequestedMeters() {
        // 30°N 处 1m 纬度 ≈ 1/110852 度；断言放到 1cm，够抓"当成 111320 用"这类粗差
        val base = ArCalibrationOffset().shiftedLonLat(116.0, 30.0)
        val moved = ArCalibrationOffset().addShift(0.0, 1.0).shiftedLonLat(116.0, 30.0)
        assertEquals(116.0, moved[0], 1e-12)
        val dLatM = (moved[1] - base[1]) * 110852.0
        assertEquals(1.0, dLatM, 0.01)
    }

    @Test
    fun shiftCountsAsNonZeroSoResetLinkAppears() {
        // 角标的「归零」只在有偏移时露出；漏算平移会让现场**没法撤销**推歪的那一次
        assertTrue(ArCalibrationOffset().isZero)
        assertFalse(ArCalibrationOffset(shiftEastM = 0.2).isZero)
        assertFalse(ArCalibrationOffset(shiftNorthM = -0.2).isZero)
        assertTrue(ArCalibrationOffset().addShift(0.0, -0.2).hasShift)
    }
}
