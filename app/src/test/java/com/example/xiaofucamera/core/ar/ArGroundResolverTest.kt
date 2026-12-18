package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 高程来源决策（D2.5 第二包）。
 *
 * 核心断言只有一条但极关键：**带顶点 z 的要素必须跳过 GroundHeightUpdater**。
 * 桥面比地面高 8m，若仍走贴地逻辑，3D 线会被拽回地面——表现是"导入成功但画成平的"，
 * 现场几乎无法归因到"高度更新器"。
 */
class ArGroundResolverTest {

    @Test
    fun `无顶点高程_走地面平面且允许高度更新`() {
        val d = ArGroundResolver.resolve(
            hasVertexZ = false,
            explicitDatumAltM = 512.0,
            groundAltM = 500.0
        )
        assertEquals(ArGroundResolver.GroundSource.GROUND_PLANE, d.source)
        assertEquals(500.0, d.datumAltM, 1e-9)
        assertTrue(d.useHeightUpdater)
    }

    @Test
    fun `有顶点高程_跳过高度更新`() {
        val d = ArGroundResolver.resolve(
            hasVertexZ = true,
            explicitDatumAltM = null,
            groundAltM = 500.0
        )
        assertEquals(ArGroundResolver.GroundSource.VERTEX_Z, d.source)
        assertEquals(500.0, d.datumAltM, 1e-9)
        assertFalse("带 z 的要素绝不能再被贴地改写", d.useHeightUpdater)
        assertTrue(d.note.contains("未标定"))
    }

    @Test
    fun `标定过基准_用标定值作零点`() {
        val d = ArGroundResolver.resolve(
            hasVertexZ = true,
            explicitDatumAltM = 512.5,
            groundAltM = 500.0
        )
        assertEquals(512.5, d.datumAltM, 1e-9)
        assertFalse(d.useHeightUpdater)
        assertTrue(d.note.contains("512.5"))
    }

    @Test
    fun `基准给非有限值按未标定处理`() {
        val d = ArGroundResolver.resolve(
            hasVertexZ = true,
            explicitDatumAltM = Double.NaN,
            groundAltM = 501.0
        )
        assertEquals(501.0, d.datumAltM, 1e-9)
        assertFalse(d.useHeightUpdater)
    }

    // ---- 高度偏移必须进 3D 基准（12-06 核查修的静默失效）----

    @Test
    fun `标定过基准时高度偏移仍然生效`() {
        // 标定 512.5m，高度旋钮 +2.0m（v0.2.7 语义 = 线上升）→ 基准抬到 514.5，线在画面里往上走
        val d = ArGroundResolver.resolve(
            hasVertexZ = true,
            explicitDatumAltM = 512.5,
            groundAltM = 500.0,
            heightOffsetM = 2.0
        )
        assertEquals(
            "标定后旋钮必须仍然生效，否则是整条 3D 路径的静默失效",
            514.5,
            d.datumAltM,
            1e-9
        )
        assertFalse(d.useHeightUpdater)
        assertTrue("日志要能看出偏移吃掉了多少", d.note.contains("+2.0"))
    }

    @Test
    fun `高度偏移为零时标定基准原样使用`() {
        val d = ArGroundResolver.resolve(
            hasVertexZ = true,
            explicitDatumAltM = 512.5,
            groundAltM = 500.0,
            heightOffsetM = 0.0
        )
        assertEquals(512.5, d.datumAltM, 1e-9)
        assertFalse("零偏移不该在 note 里加噪声", d.note.contains("高度偏移"))
    }

    @Test
    fun `高度偏移方向与地面平面路径一致`() {
        // 同一偏移下，两条路径的基准变化量必须同号同量。
        //
        // ⚠️ 地面平面这一侧必须走 `ArCalibrationOffset.adjustedHandheldHeightM()`
        // 而不是在这里手算「1.5 − 偏移」：v0.2.7 的符号同时改了两个文件
        // （`ArCalibrationOffset` 的机高、`ArGroundResolver` 的基准），
        // 手算的话这条测试只能证明"我自己算得对"，抓不到两处改漏一处。
        // 变异验证：只把 `adjustedHandheldHeightM` 的减号改回加号，本用例必须红。
        val cameraAlt = 512.0
        val offset = ArCalibrationOffset(heightM = 2.0)
        val groundAlt = GroundPlane.groundElevationForArM(
            cameraAlt,
            offset.adjustedHandheldHeightM()
        )
        val planeDecision = ArGroundResolver.resolve(false, null, groundAlt)
        val vertexDecision = ArGroundResolver.resolve(
            true,
            explicitDatumAltM = cameraAlt - GroundPlane.DEFAULT_HANDHELD_HEIGHT_M, // 与"零偏移地面"同高
            groundAltM = groundAlt,
            heightOffsetM = offset.heightM
        )
        assertEquals(
            "`+` 在两条路径上必须让世界同样上移，否则现场同一手势两种结果",
            planeDecision.datumAltM,
            vertexDecision.datumAltM,
            1e-9
        )
    }

    @Test
    fun `负偏移把线降低`() {
        val d = ArGroundResolver.resolve(
            hasVertexZ = true,
            explicitDatumAltM = 512.5,
            groundAltM = 500.0,
            heightOffsetM = -1.5
        )
        assertEquals(511.0, d.datumAltM, 1e-9)
    }

    @Test
    fun `非有限偏移按零处理`() {
        val d = ArGroundResolver.resolve(
            hasVertexZ = true,
            explicitDatumAltM = 512.5,
            groundAltM = 500.0,
            heightOffsetM = Double.NaN
        )
        assertEquals(512.5, d.datumAltM, 1e-9)
    }
}
