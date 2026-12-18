package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 预览映射单测（旋转 + FILL_CENTER）。
 *
 * 变异验证要点：
 * - 把 [ViewMapping.rotate] 的 90° 分支改成 `(v, u)`（漏掉 H−v），
 *   `rotate90_mapsCornersCorrectly` 必须 FAILED；
 * - 把 [ViewMapping.scale] 的 `max` 改成 `min`，`fillCenter_cropsInsteadOfLetterbox`
 *   必须 FAILED（会出现黑边而不是裁剪）。
 */
class ViewMappingTest {

    // 传感器横向 1920×1440，竖屏 View 1080×1920 → 旋转 90° + 放大填满
    private val portrait = ViewMapping(
        viewWidth = 1080,
        viewHeight = 1920,
        imageWidth = 1920,
        imageHeight = 1440,
        rotationDegrees = 90
    )

    @Test
    fun rotation_normalizedAndSwapsAxes() {
        assertEquals(90, portrait.normalizedRotation)
        assertTrue(portrait.swapsAxes)
        assertEquals(1440, portrait.rotatedWidth)
        assertEquals(1920, portrait.rotatedHeight)
    }

    @Test
    fun rotate90_mapsCornersCorrectly() {
        // 图像左上 (0,0) → 顺时针转 90° → 屏幕右上 (H,0) = (1440,0)
        val tl = portrait.rotate(0.0, 0.0)
        assertEquals(1440.0, tl.first, 1e-9)
        assertEquals(0.0, tl.second, 1e-9)

        // 图像右上 (W,0) → 屏幕右下 (H,W) = (1440,1920)
        val tr = portrait.rotate(1920.0, 0.0)
        assertEquals(1440.0, tr.first, 1e-9)
        assertEquals(1920.0, tr.second, 1e-9)

        // 图像左下 (0,H) → 屏幕左上 (0,0)
        val bl = portrait.rotate(0.0, 1440.0)
        assertEquals(0.0, bl.first, 1e-9)
        assertEquals(0.0, bl.second, 1e-9)
    }

    @Test
    fun rotateIsReversible() {
        val cases = listOf(0, 90, 180, 270).map { r ->
            ViewMapping(1080, 1920, 1920, 1440, r)
        }
        for (m in cases) {
            val (uRot, vRot) = m.rotate(700.0, 300.0)
            val (u, v) = m.unrotate(uRot, vRot)
            assertEquals(700.0, u, 1e-9)
            assertEquals(300.0, v, 1e-9)
        }
    }

    @Test
    fun imageCenter_mapsToViewCenter() {
        val (u, v) = portrait.toView(960.0, 720.0)
        assertEquals(540f, u, 1e-3f)
        assertEquals(960f, v, 1e-3f)
    }

    @Test
    fun fillCenter_cropsInsteadOfLetterbox() {
        // 旋转后 1440×1920，View 1080×1920：
        // scaleX = 1080/1440 = 0.75；scaleY = 1920/1920 = 1.0 → FILL 取 1.0 → 水平被裁
        assertEquals(1.0, portrait.scale, 1e-9)
        assertTrue("水平应被裁掉", portrait.croppedHorizontalFraction > 0.2)
        assertEquals("垂直不应被裁", 0.0, portrait.croppedVerticalFraction, 1e-9)
    }

    @Test
    fun toImage_roundTripsToView() {
        val (uView, vView) = portrait.toView(1200.0, 500.0)
        val (u, v) = portrait.toImage(uView.toDouble(), vView.toDouble())
        assertEquals(1200.0, u, 1e-6)
        assertEquals(500.0, v, 1e-6)
    }

    @Test
    fun visibleImageRect_staysWithinImage() {
        for (rotation in listOf(0, 90, 180, 270)) {
            val m = ViewMapping(1080, 1920, 1920, 1440, rotation)
            val r = m.visibleImageRect()
            assertTrue("left=${r[0]}", r[0] >= -1e-3f)
            assertTrue("top=${r[1]}", r[1] >= -1e-3f)
            assertTrue("right=${r[2]}", r[2] <= 1920f + 1e-3f)
            assertTrue("bottom=${r[3]}", r[3] <= 1440f + 1e-3f)
            assertTrue("矩形应非退化", r[2] > r[0])
            assertTrue("矩形应非退化", r[3] > r[1])
        }
    }

    @Test
    fun landscapeView_matchesSquareCase() {
        // 横屏 View 1920×1080 + 图像 1920×1080，rotation=0 → scale=1，无裁剪
        val m = ViewMapping(1920, 1080, 1920, 1080, 0)
        assertEquals(1.0, m.scale, 1e-9)
        assertEquals(0.0, m.croppedHorizontalFraction, 1e-9)
        assertEquals(0.0, m.croppedVerticalFraction, 1e-9)
        val (u, v) = m.toView(100.0, 200.0)
        assertEquals(100f, u, 1e-3f)
        assertEquals(200f, v, 1e-3f)
    }

    @Test
    fun invalidRotation_fallsBackToZero() {
        val m = ViewMapping(1080, 1920, 1920, 1440, rotationDegrees = 45)
        assertEquals("非法旋转角应退化为 0", 0, m.normalizedRotation)
        val m2 = ViewMapping(1080, 1920, 1920, 1440, rotationDegrees = -90)
        assertEquals("负角应归一化到 270", 270, m2.normalizedRotation)
    }
}
