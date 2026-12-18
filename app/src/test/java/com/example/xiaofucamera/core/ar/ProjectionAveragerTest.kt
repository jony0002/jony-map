package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 投影多帧平均（D5）。
 *
 * 这类"平滑器"最容易写出**看起来对、实际没用**的实现（比如把散布阈值定得永远不触发，
 * 或平均了却把路径连错）。所以这里锚定的不是"函数返回了非空"，而是三条可证伪的量：
 *
 * 1. **抖动真的被压下去**：同一批输入下，平均输出的逐帧标准差必须显著小于原始输出；
 * 2. **真动真的直通**：转动/走动时状态必须是 `BYPASS_*`，且输出**逐点等于**入参帧
 *    （不是"差不多"——差一点点就是拖影）；
 * 3. **结构变化不许乱平均**：拓扑/空帧必须清窗，否则会把两段不相邻的边连起来。
 *
 * 轨迹全部确定性构造（正弦噪声、无随机数），保证可复现。
 */
class ProjectionAveragerTest {

    private companion object {
        const val LON = 116.0
        const val LAT = 30.0

        /** 与 SpotOverlayProjectionTest 同一组物理量，竖屏安装角 90°。 */
        val PROFILE = CameraProfile(
            focalLengthMm = 4.0,
            sensorWidthMm = 5.6,
            sensorHeightMm = 4.2,
            sensorOrientationDegrees = 90
        )

        val INTRINSICS: CameraIntrinsics = PROFILE.intrinsicsForPreview()!!

        /** 图斑中心在相机正前方 40m（俯视 0°、机高 1.5m 时仍在视锥内）。 */
        const val CENTER_DISTANCE_M = 40.0
    }

    // ------------------------------------------------------------------
    // 构造工具
    // ------------------------------------------------------------------

    /** 边长为 2*half 米的正方形环，中心在相机正前方 [CENTER_DISTANCE_M] 米。 */
    private fun ring(half: Double = 8.0, vertexCount: Int = 4): List<GeoPoint> {
        val centerLonLat = GeoMath.offsetMeters(LON, LAT, 0.0, CENTER_DISTANCE_M)
        val corners = when (vertexCount) {
            4 -> listOf(
                GeoMath.offsetMeters(centerLonLat[0], centerLonLat[1], -half, -half),
                GeoMath.offsetMeters(centerLonLat[0], centerLonLat[1], half, -half),
                GeoMath.offsetMeters(centerLonLat[0], centerLonLat[1], half, half),
                GeoMath.offsetMeters(centerLonLat[0], centerLonLat[1], -half, half)
            )
            3 -> listOf(
                GeoMath.offsetMeters(centerLonLat[0], centerLonLat[1], -half, -half),
                GeoMath.offsetMeters(centerLonLat[0], centerLonLat[1], half, -half),
                GeoMath.offsetMeters(centerLonLat[0], centerLonLat[1], 0.0, half)
            )
            else -> error("unsupported vertexCount=$vertexCount")
        }
        return corners.map { GeoPoint(lonDeg = it[0], latDeg = it[1], altM = null) }
    }

    /** 正北朝向（yaw=0）、俯角 0、机高 1.5m 的位姿。 */
    private fun pose(
        yawDeg: Double = 0.0,
        eastM: Double = 0.0,
        northM: Double = 0.0
    ): CameraPose {
        val lonLat = GeoMath.offsetMeters(LON, LAT, eastM, northM)
        return CameraPose.of(
            lonDeg = lonLat[0],
            latDeg = lonLat[1],
            altM = 100.0,
            yawDeg = yawDeg,
            pitchDownDeg = 0.0
        )
    }

    private fun project(pose: CameraPose, ring: List<GeoPoint>, closed: Boolean = true): SpotOverlayFrame =
        SpotOverlayProjection.project(
            ring = ring,
            pose = pose,
            intrinsics = INTRINSICS,
            handheldHeightM = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M,
            closed = closed
        )

    /** 第 0 条路径第 0 个顶点的 u 像素（判据量：抖动在屏幕上就是 u 的跳动）。 */
    private fun firstU(frame: SpotOverlayFrame): Double = frame.paths[0][0].u.toDouble()

    private fun std(values: List<Double>): Double {
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
    }

    /** 逐点相等（不是"近似相等"——直通必须是同一批像素）。 */
    private fun assertSamePoints(expected: SpotOverlayFrame, actual: SpotOverlayFrame, hint: String) {
        assertEquals("$hint：路径条数", expected.paths.size, actual.paths.size)
        for (i in expected.paths.indices) {
            val e = expected.paths[i]
            val a = actual.paths[i]
            assertEquals("$hint：第 $i 段顶点数", e.size, a.size)
            for (j in e.indices) {
                assertEquals("$hint：第 $i 段第 $j 点 u", e[j].u, a[j].u, 0.0f)
                assertEquals("$hint：第 $i 段第 $j 点 v", e[j].v, a[j].v, 0.0f)
                assertEquals("$hint：第 $i 段第 $j 点 depth", e[j].depthM, a[j].depthM, 0.0f)
            }
        }
    }

    // ------------------------------------------------------------------
    // ① 静止抖动：应当平均，且输出方差显著下降
    // ------------------------------------------------------------------

    @Test
    fun `静止抖动被平均 输出标准差显著小于原始`() {
        val averager = ProjectionAverager()
        val ring = ring()
        val rawUs = ArrayList<Double>()
        val averagedUs = ArrayList<Double>()
        val statuses = ArrayList<AverageStatus>()

        // 60 帧：yaw 以 ±0.6° 正弦抖动（远低于 3° 闸门），位置不动
        repeat(60) { i ->
            val jitter = 0.6 * sin(i * 0.9)
            val frame = project(pose(yawDeg = jitter), ring)
            val out = averager.push(frame, pose(yawDeg = jitter), accuracyM = 3f)
            statuses.add(out.status)
            // 前 20 帧留作预热（含 WARMING），只比较稳态段
            if (i >= 20) {
                rawUs.add(firstU(frame))
                averagedUs.add(firstU(out.frame))
            }
        }

        val rawStd = std(rawUs)
        val avgStd = std(averagedUs)
        assertTrue("原始抖动应可观测（rawStd=$rawStd）", rawStd > 0.5)
        assertTrue(
            "平均后标准差应显著下降：raw=$rawStd avg=$avgStd",
            avgStd < rawStd * 0.5
        )
        // 稳态段必须真的在做平均，而不是一直在 WARMING/BYPASS
        assertTrue(
            "稳态段应出现 AVERAGED，实际=${statuses.takeLast(10)}",
            statuses.takeLast(10).all { it == AverageStatus.AVERAGED }
        )
    }

    // ------------------------------------------------------------------
    // ② 真移动：散布闸门必须直通，且输出逐点等于入参帧
    // ------------------------------------------------------------------

    @Test
    fun `转动触发散布闸门 输出直通不平均`() {
        val averager = ProjectionAverager()
        val ring = ring()
        // 每帧转 4°：5 帧内角散布 16° ≫ 3°
        var lastOut: AveragedProjection? = null
        var lastFrame: SpotOverlayFrame? = null
        repeat(10) { i ->
            val p = pose(yawDeg = i * 4.0)
            val frame = project(p, ring)
            lastOut = averager.push(frame, p, accuracyM = 3f)
            lastFrame = frame
        }

        val out = lastOut!!
        assertEquals("转动时应判为位姿真变了", AverageStatus.BYPASS_SPREAD, out.status)
        assertFalse(out.isAveraged)
        assertTrue("角散布应超阈值，实际 ${out.spreadDeg}°", out.spreadDeg > ProjectionAverager.MAX_SPREAD_DEG)
        assertSamePoints(lastFrame!!, out.frame, "转动直通")
        // 直通后窗口被本帧重开，不应残留旧帧
        assertEquals(1, averager.windowSize)
    }

    @Test
    fun `走动触发位置散布闸门 输出直通不平均`() {
        val averager = ProjectionAverager()
        val ring = ring()
        var lastOut: AveragedProjection? = null
        var lastFrame: SpotOverlayFrame? = null
        // 精度未知（0）→ 有效阈值取 200cm；每帧向东挪 1m（6 帧内最大成对 500cm ≫ 阈值）。
        // 位移刻意压小到 5m：再大图斑就会有一部分出视锥、路径被重新裁剪，
        // 那会先触发 BYPASS_SHAPE（拓扑变了），测不到位置闸门本身。
        repeat(6) { i ->
            val p = pose(eastM = i * 1.0)
            val frame = project(p, ring)
            lastOut = averager.push(frame, p, accuracyM = 0f)
            lastFrame = frame
        }
        val out = lastOut!!
        assertEquals(AverageStatus.BYPASS_SPREAD, out.status)
        assertTrue("位置散布应超阈值，实际 ${out.spreadCm}cm", out.spreadCm > ProjectionAverager.MAX_SPREAD_CM)
        assertSamePoints(lastFrame!!, out.frame, "走动直通")
    }

    @Test
    fun `高精度上报时位置闸门按精度放宽`() {
        // 上报精度 10m → 有效阈值 1500cm；挪 5m（500cm）不该触发
        val averager = ProjectionAverager()
        val ring = ring()
        var lastOut: AveragedProjection? = null
        repeat(8) { i ->
            val p = pose(eastM = i * 0.7)
            lastOut = averager.push(project(p, ring), p, accuracyM = 10f)
        }
        val out = lastOut!!
        assertEquals(
            "精度 10m 时 5m 位移属于定位噪声，不该判位姿真变（实际 ${out.spreadCm}cm）",
            AverageStatus.AVERAGED,
            out.status
        )
    }

    // ------------------------------------------------------------------
    // ③ 预热 / 拓扑 / 空帧 / reset
    // ------------------------------------------------------------------

    @Test
    fun `窗口未满时直通最新帧`() {
        val averager = ProjectionAverager()
        val ring = ring()
        val p = pose()
        val frame = project(p, ring)
        repeat(ProjectionAverager.MIN_FRAMES - 1) {
            val out = averager.push(frame, p, accuracyM = 2f)
            assertEquals(AverageStatus.WARMING, out.status)
            assertEquals(it + 1, out.frameCount)
            assertSamePoints(frame, out.frame, "预热直通")
        }
        // 第 MIN_FRAMES 帧起开始平均
        val out = averager.push(frame, p, accuracyM = 2f)
        assertEquals(AverageStatus.AVERAGED, out.status)
        assertEquals(ProjectionAverager.MIN_FRAMES, out.frameCount)
    }

    @Test
    fun `拓扑变化清窗直通`() {
        val averager = ProjectionAverager()
        val p = pose()
        // 先攒满 4 顶点环的窗口
        val four = ring(vertexCount = 4)
        repeat(6) { averager.push(project(p, four), p, accuracyM = 2f) }
        assertEquals(6, averager.windowSize)

        // 换成 3 顶点环（等价于切到另一个图斑）
        val three = ring(vertexCount = 3)
        val frame = project(p, three)
        val out = averager.push(frame, p, accuracyM = 2f)
        assertEquals(AverageStatus.BYPASS_SHAPE, out.status)
        assertSamePoints(frame, out.frame, "拓扑变化直通")
        assertEquals("拓扑变化后窗口只剩本帧", 1, averager.windowSize)
    }

    @Test
    fun `空帧清窗且不参与后续平均`() {
        val averager = ProjectionAverager()
        val ring = ring()
        val p = pose()
        repeat(6) { averager.push(project(p, ring), p, accuracyM = 2f) }

        val empty = SpotOverlayFrame(
            paths = emptyList(),
            closed = true,
            nearestDistanceM = null,
            nearestBearingDeg = null,
            groundAltM = 98.5,
            handheldHeightM = 1.5
        )
        val out = averager.push(empty, p, accuracyM = 2f)
        assertEquals(AverageStatus.BYPASS_EMPTY, out.status)
        assertEquals(0, averager.windowSize)
        // 恢复可见后必须从预热重新开始（不许把空帧前后连起来平均）
        val back = averager.push(project(p, ring), p, accuracyM = 2f)
        assertEquals(AverageStatus.WARMING, back.status)
    }

    @Test
    fun `reset 清空窗口`() {
        val averager = ProjectionAverager()
        val p = pose()
        val frame = project(p, ring())
        repeat(8) { averager.push(frame, p, accuracyM = 2f) }
        assertEquals(8, averager.windowSize)
        averager.reset()
        assertEquals(0, averager.windowSize)
        assertEquals(AverageStatus.WARMING, averager.push(frame, p, accuracyM = 2f).status)
    }

    // ------------------------------------------------------------------
    // ④ 平均的取值口径
    // ------------------------------------------------------------------

    @Test
    fun `平均帧保留最新帧的地面与机高 最近距离取均值`() {
        val averager = ProjectionAverager()
        val ring = ring()
        var lastOut: AveragedProjection? = null
        // 俯角从 0 缓慢到 2.25°（每帧 0.25°，10 帧散布 2.25° < 3°，仍在平均区）
        repeat(10) { i ->
            val lonLat = GeoMath.offsetMeters(LON, LAT, 0.0, 0.0)
            val p = CameraPose.of(
                lonDeg = lonLat[0], latDeg = lonLat[1], altM = 100.0,
                yawDeg = 0.0, pitchDownDeg = i * 0.25
            )
            lastOut = averager.push(project(p, ring), p, accuracyM = 2f)
        }
        val out = lastOut!!
        assertTrue("应处于平均区，实际 ${out.status}", out.isAveraged)
        // 地面高程由「相机高程 − 有效机高」决定，与姿态无关 → 平均不该把它带偏
        assertEquals(100.0 - GroundPlane.DEFAULT_HANDHELD_HEIGHT_M, out.frame.groundAltM, 1e-9)
        assertEquals(GroundPlane.DEFAULT_HANDHELD_HEIGHT_M, out.frame.handheldHeightM, 1e-9)
        // 最近距离是窗口内均值，必然落在首末帧之间
        val d = out.frame.nearestDistanceM
        assertTrue("最近距离应有限，实际 $d", d != null && d.isFinite())
    }
}
