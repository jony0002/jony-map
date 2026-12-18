package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 世界原点 / 锚点标记的屏幕投影（v0.3.4 渲染批）。
 *
 * ## 这批测试防的是什么
 *
 * 花坛与桥上两次现场反馈"打了原点/锚点在相机里看不到"，根因不是投影算错，
 * 而是**画布上一个像素都没画**（只有面板文字）。所以这里钉死的不是"画得好不好看"，
 * 而是三个**数据事实**：
 *
 * 1. 在视野内的标记必须给出**有限且落在画面内**的像素坐标；
 * 2. 在视野外的标记**必须仍给出方向**（`inView=false` + 边缘指示点 + 相对偏角），
 *    否则"看不到"就退化成零信息——现场不知道该往哪转；
 * 3. 距离/方向文案必须**单一来源**（绘制层与日志共用），避免两处格式不一致。
 *
 * 位姿一律用"朝北、水平、站在原点"的最简形态：这样期望值可以手算，
 * 断言不用围着实现转（否则就是自说自话）。
 */
class ArMarkerProjectionTest {

    private val lon0 = 114.4973868
    private val lat0 = 29.6074961

    /** 4000×3000、f=3000、主点居中：水平 FOV ≈ 67°，垂直 ≈ 53°。 */
    private val intrinsics = CameraIntrinsics(
        imageWidth = 4000,
        imageHeight = 3000,
        fx = 3000.0,
        fy = 3000.0,
        cx = 2000.0,
        cy = 1500.0
    )

    /** 站在原点、朝北、水平、相机高 100m。 */
    private fun poseNorth(yawDeg: Double = 0.0) = CameraPose(
        lonDeg = lon0,
        latDeg = lat0,
        altM = 100.0,
        yawDeg = yawDeg,
        pitchDeg = 0.0,
        rollDeg = 0.0
    )

    /** 从原点朝正北走 [northM] 米（纬度方向）。 */
    private fun northOf(northM: Double) = GeoPoint(lon0, lat0 + northM / 111_320.0)

    /** 从原点朝正东走 [eastM] 米。 */
    private fun eastOf(eastM: Double) = GeoPoint(
        lon0 + eastM / (111_320.0 * Math.cos(Math.toRadians(lat0))),
        lat0
    )

    @Test
    fun `正前方十米的原点落在画面内且居中偏下`() {
        val result = ArMarkerProjection.project(
            markers = listOf(ArMarkerKind.ORIGIN to northOf(10.0)),
            pose = poseNorth(),
            intrinsics = intrinsics
        )
        assertEquals(1, result.size)
        val m = result[0]
        assertTrue("正前方 10m 必须可见", m.inView)
        // 水平居中（主点在图像中心，且点就在正前方）
        assertTrue("u 应接近主点，实际 ${m.u}", abs(m.u - 2000f) < 20f)
        // 点在地面（比相机低 1.5m）→ 投在画面下半部
        assertTrue("v 应大于主点，实际 ${m.v}", m.v > 1500f)
        assertTrue("v 不能超出画面，实际 ${m.v}", m.v < 3000f)
        assertEquals(10.0, m.distanceM, 0.2)
        assertEquals(0.0, m.relativeDeg, 0.5)
    }

    @Test
    fun `背后的原点不可见但仍给出方向与距离`() {
        val result = ArMarkerProjection.project(
            markers = listOf(ArMarkerKind.ORIGIN to northOf(-10.0)),
            pose = poseNorth(),
            intrinsics = intrinsics
        )
        val m = result[0]
        assertFalse("正后方的点不在视锥内", m.inView)
        // 偏角必须接近 ±180（正后），不能因为 z<0 的符号问题被算成"正前"
        assertEquals(180.0, abs(m.relativeDeg), 1.0)
        assertEquals(10.0, m.distanceM, 0.2)
        // 边缘指示点必须落在画面矩形内（留出 margin），否则等于没画
        assertTrue("u 应在画面内，实际 ${m.u}", m.u >= 0f && m.u <= 4000f)
        assertTrue("v 应在画面内，实际 ${m.v}", m.v >= 0f && m.v <= 3000f)
        // ⚠️ 关键：地面上的点在视线**下方**，即使它在背后，边缘指示也必须朝下。
        // 这条专钉 `|z|` 与 `z` 的区别——用 z（负数）做分母会把 y 的符号翻过来，
        // 指示跑到画面顶部，现场照着转就永远找不到（这正是"看不到"的另一种形态）。
        assertTrue("背后点的边缘指示应指向画面下半部，实际 v=${m.v}", m.v > 1500f)
    }

    @Test
    fun `左侧九十度的锚点偏角为负且贴左边`() {
        val result = ArMarkerProjection.project(
            markers = listOf(ArMarkerKind.ANCHOR to eastOf(-10.0)),
            pose = poseNorth(),
            intrinsics = intrinsics
        )
        val m = result[0]
        assertFalse(m.inView)
        assertEquals(-90.0, m.relativeDeg, 1.0)
        // 贴左边：u 应接近 0 一侧（margin 26px 内）
        assertTrue("u 应贴近左边界，实际 ${m.u}", m.u <= ArMarkerProjection.DEFAULT_EDGE_MARGIN_PX + 1f)
    }

    @Test
    fun `视锥外的边缘点不会被挤出画面`() {
        // 四个方向各一个，全部应在画面矩形内
        val far = 5000.0
        val result = ArMarkerProjection.project(
            markers = listOf(
                ArMarkerKind.ORIGIN to northOf(-far),
                ArMarkerKind.ANCHOR to eastOf(far),
                ArMarkerKind.ORIGIN to eastOf(-far),
                ArMarkerKind.ANCHOR to northOf(far)
            ),
            pose = poseNorth(),
            intrinsics = intrinsics
        )
        result.forEach { m ->
            assertTrue("u 越界：${m.u}", m.u >= 0f && m.u <= 4000f)
            assertTrue("v 越界：${m.v}", m.v >= 0f && vOk(m.v))
        }
    }

    private fun vOk(v: Float) = v <= 3000f

    @Test
    fun `无标记时返回空列表`() {
        val result = ArMarkerProjection.project(
            markers = emptyList(),
            pose = poseNorth(),
            intrinsics = intrinsics
        )
        assertTrue(result.isEmpty())
    }

    @Test
    fun `绘制顺序远的先画`() {
        val result = ArMarkerProjection.project(
            markers = listOf(
                ArMarkerKind.ANCHOR to northOf(5.0),
                ArMarkerKind.ORIGIN to northOf(50.0)
            ),
            pose = poseNorth(),
            intrinsics = intrinsics
        )
        val ordered = ArMarkerProjection.drawOrder(result)
        assertEquals(50.0, ordered[0].distanceM, 0.5)
        assertEquals(5.0, ordered[1].distanceM, 0.5)
    }

    @Test
    fun `距离文案按量级换单位`() {
        assertEquals("5.0m", ArMarkerProjection.distanceText(5.0))
        assertEquals("12m", ArMarkerProjection.distanceText(12.3))
        assertEquals("1.50km", ArMarkerProjection.distanceText(1500.0))
        assertEquals("--", ArMarkerProjection.distanceText(Double.NaN))
    }

    @Test
    fun `方向文案按偏角分左右前后`() {
        assertEquals("正前", ArMarkerProjection.directionText(0.0, 12.0))
        assertEquals("正前", ArMarkerProjection.directionText(-8.0, 12.0))
        assertEquals("左35°", ArMarkerProjection.directionText(-35.4, 12.0))
        assertEquals("右120°", ArMarkerProjection.directionText(120.2, 12.0))
        assertEquals("正后", ArMarkerProjection.directionText(175.0, 12.0))
    }

    /**
     * 12-08 D 段回环到原点（v0.3.8 裁定 3）：距离 0.0m 时标签显示「左89°」。
     *
     * 89.39° 恰好等于当时的朝向——两点重合时方位是 `atan2(0,0)=0`（正北）减朝向的产物，
     * 只反映手机朝哪边。距离近到没有方向可言时**不许给数字**。
     */
    @Test
    fun `距离近到没有方向时不显示方位`() {
        assertEquals("—", ArMarkerProjection.directionText(-89.39, 0.0))
        assertEquals("—", ArMarkerProjection.directionText(-89.39, 0.49))
        assertEquals("左89°", ArMarkerProjection.directionText(-89.39, 0.5))
        // 距离未知时不隐藏（"不知道多远"不等于"就在脚下"），保持原有文案
        assertEquals("左89°", ArMarkerProjection.directionText(-89.39, Double.NaN))
    }

    @Test
    fun `偏角归一化到正负一百八十度`() {
        assertEquals(-10.0, ArMarkerProjection.normalizeSigned(350.0), 1e-9)
        assertEquals(10.0, ArMarkerProjection.normalizeSigned(370.0), 1e-9)
        assertEquals(180.0, ArMarkerProjection.normalizeSigned(180.0), 1e-9)
        assertEquals(0.0, ArMarkerProjection.normalizeSigned(0.0), 1e-9)
    }

    @Test
    fun `朝向转过九十度后正北的标记变成右侧九十度`() {
        val result = ArMarkerProjection.project(
            markers = listOf(ArMarkerKind.ORIGIN to northOf(10.0)),
            pose = poseNorth(yawDeg = 270.0), // 面朝西
            intrinsics = intrinsics
        )
        val m = result[0]
        assertFalse(m.inView)
        // 面朝西时，正北在右手边 = +90°
        assertEquals(90.0, m.relativeDeg, 1.0)
    }
}
