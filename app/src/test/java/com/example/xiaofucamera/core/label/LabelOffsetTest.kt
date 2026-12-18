package com.example.xiaofucamera.core.label

import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 标注垂直偏移（r54b 改动四，写死不做设置项）。
 *
 * 两条硬规则：
 * - 无背景：文字底边离锚点 6dp（与 r53 的 offsetY=-6 观感一致）；
 * - 有背景：背景底边离要素本体上沿 4dp（背景不得压住圆点/线条）。
 */
class LabelOffsetTest {

    /** 常见手机密度（xxhdpi = 3）。 */
    private val density = 3f

    // ---- 无背景分支 ----

    @Test
    fun withoutBackgroundTextSitsSixDpAboveAnchor() {
        // 锚点 y=500、块高 60、密度 3 → 顶边 = 500 - 18 - 60 = 422
        assertEquals(
            422f,
            LabelOffset.blockTop(
                type = FeatureType.POINT,
                anchorYPx = 500f,
                bodyTopPx = 480f, // 无背景时不该被用到
                hasBackground = false,
                blockHeightPx = 60f,
                backgroundPaddingPx = 9f,
                density = density,
            ),
            1e-4f,
        )
    }

    @Test
    fun withoutBackgroundIgnoresBodyTopAndPadding() {
        // 背景内边距与要素本体都不参与：无背景时文字底边只由锚点决定
        val a = LabelOffset.blockTop(FeatureType.POINT, 500f, 100f, false, 60f, 0f, density)
        val b = LabelOffset.blockTop(FeatureType.POINT, 500f, 999f, false, 60f, 40f, density)
        assertEquals(a, b, 0f)
    }

    @Test
    fun multiLineBlockKeepsItsBottomEdgeAtTheSameDistance() {
        // 多行只改变块高，底边仍离锚点 6dp：3 行比 1 行整体上移两行
        val one = LabelOffset.blockTop(FeatureType.POINT, 500f, 500f, false, 20f, 0f, density)
        val three = LabelOffset.blockTop(FeatureType.POINT, 500f, 500f, false, 60f, 0f, density)
        assertEquals(40f, one - three, 1e-4f)
        assertEquals(500f - 18f, one + 20f, 1e-4f)
        assertEquals(500f - 18f, three + 60f, 1e-4f)
    }

    // ---- 面要素：块心对齐锚点（r54f，参考桌面端） ----

    @Test
    fun polygonBlockIsCenteredOnAnchor() {
        // 面：块高 60、锚点 500 → 顶边 470，块心 500
        assertEquals(
            470f,
            LabelOffset.blockTop(FeatureType.POLYGON, 500f, 480f, false, 60f, 9f, density),
            1e-4f,
        )
    }

    @Test
    fun polygonBlockCenterEqualsAnchorRegardlessOfBackgroundAndBodyTop() {
        // 面允许压盖：有没有背景、bodyTop 给多少，都不影响块心
        val noBg = LabelOffset.blockTop(FeatureType.POLYGON, 500f, 480f, false, 60f, 0f, density)
        val withBg = LabelOffset.blockTop(FeatureType.POLYGON, 500f, 480f, true, 60f, 9f, density)
        val weirdBody = LabelOffset.blockTop(FeatureType.POLYGON, 500f, 999f, true, 60f, 40f, density)
        assertEquals(noBg, withBg, 0f)
        assertEquals(noBg, weirdBody, 0f)
        assertEquals(500f, noBg + 30f, 1e-4f)
    }

    @Test
    fun polygonMultiLineStaysCenteredSoItDoesNotDriftWhenSegmentCountChanges() {
        // 1 行/2 行/3 行/4 行都居中：换段数只改块高，块心不动
        listOf(20f, 40f, 60f, 80f).forEach { h ->
            val top = LabelOffset.blockTop(FeatureType.POLYGON, 500f, 500f, false, h, 0f, density)
            assertEquals("块高=$h 时块心必须落在锚点", 500f, top + h / 2f, 1e-4f)
        }
    }

    @Test
    fun pointAndLineStillSitAboveTheAnchor() {
        // 面口径不得泄漏到点/线：点无背景仍是"底边离锚点 6dp"（500-18-60=422）；
        // 线有背景先让出本体再留 4dp（500-12-9-60=419）
        assertEquals(
            422f,
            LabelOffset.blockTop(FeatureType.POINT, 500f, 500f, false, 60f, 0f, density),
            1e-4f,
        )
        assertEquals(
            419f,
            LabelOffset.blockTop(FeatureType.LINE, 500f, 500f, true, 60f, 9f, density),
            1e-4f,
        )
    }

    // ---- 有背景分支 ----

    @Test
    fun withBackgroundClearsTheBodyPlusFourDp() {
        // 本体上沿 480、密度 3、内边距 9、块高 60
        // → 顶边 = 480 - 12 - 9 - 60 = 399；背景底边 = 399 + 60 + 9 = 468 = 480 - 12
        val top = LabelOffset.blockTop(
            type = FeatureType.POINT,
            anchorYPx = 500f,
            bodyTopPx = 480f,
            hasBackground = true,
            blockHeightPx = 60f,
            backgroundPaddingPx = 9f,
            density = density,
        )
        assertEquals(399f, top, 1e-4f)
        assertEquals(480f - 12f, top + 60f + 9f, 1e-4f)
    }

    @Test
    fun backgroundBranchIgnoresAnchorWhenBodyTopIsGiven() {
        // 背景位置由"要素本体上沿"决定，锚点只在无背景分支用
        val a = LabelOffset.blockTop(FeatureType.POINT, 500f, 480f, true, 60f, 9f, density)
        val b = LabelOffset.blockTop(FeatureType.POINT, 900f, 480f, true, 60f, 9f, density)
        assertEquals(a, b, 0f)
    }

    @Test
    fun pointBodyTopLiftsBySymbolRadius() {
        // 点：锚点 500、半径 18 → 本体上沿 482（背景底边再往上 12）
        assertEquals(482f, LabelOffset.bodyTopPx(FeatureType.POINT, 500f, 18f, 99f), 1e-4f)
    }

    @Test
    fun lineBodyTopLiftsByHalfStrokeWidth() {
        // 线：线宽 6 → 半宽 3 → 本体上沿 497
        assertEquals(497f, LabelOffset.bodyTopPx(FeatureType.LINE, 500f, 99f, 3f), 1e-4f)
    }

    @Test
    fun polygonBodyTopIsTheAnchorItself() {
        // 面：标注落在内点上（锚点不变），不像点/线那样再让出符号尺寸
        assertEquals(500f, LabelOffset.bodyTopPx(FeatureType.POLYGON, 500f, 18f, 3f), 1e-4f)
    }

    @Test
    fun negativeRadiusOrStrokeIsTreatedAsZero() {
        // 脏数据（style 里写了负宽度）不能把标注推到锚点下方
        assertEquals(500f, LabelOffset.bodyTopPx(FeatureType.POINT, 500f, -10f, 0f), 1e-4f)
        assertEquals(500f, LabelOffset.bodyTopPx(FeatureType.LINE, 500f, 0f, -10f), 1e-4f)
    }

    // ---- 垂直钳制 ----

    @Test
    fun blockAboveTheCanvasIsPushedToMargin() {
        // 顶边 -50 出屏 → 收到 margin=6
        assertEquals(6f, LabelOffset.clampTop(-50f, 60f, 1000f, 6f), 1e-4f)
    }

    @Test
    fun blockBelowTheCanvasIsPulledInside() {
        // 1000 高、块 60、margin 6 → 最大顶边 934
        assertEquals(934f, LabelOffset.clampTop(990f, 60f, 1000f, 6f), 1e-4f)
    }

    @Test
    fun blockInsideTheCanvasIsUntouched() {
        assertEquals(400f, LabelOffset.clampTop(400f, 60f, 1000f, 6f), 1e-4f)
    }

    @Test
    fun blockTallerThanCanvasKeepsTopMarginInsteadOfThrowing() {
        // min > max 的经典坑：块比画布还高时只保证上边距，不许抛异常
        assertEquals(6f, LabelOffset.clampTop(-100f, 2000f, 1000f, 6f), 1e-4f)
        assertEquals(6f, LabelOffset.clampTop(500f, 2000f, 1000f, 6f), 1e-4f)
    }

    @Test
    fun negativeMarginIsTreatedAsZero() {
        assertEquals(0f, LabelOffset.clampTop(-50f, 60f, 1000f, -8f), 1e-4f)
    }
}
