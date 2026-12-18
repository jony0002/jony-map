package com.example.xiaofucamera.core.symbol

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * `SymbolUnits` 的换算正确性（r55a）。
 *
 * 这组测试的价值不在"会不会乘"，而在**把换算唯一入口钉死**：
 * 谁要是把 `/ 25.4` 当成多余的约分删了，或者把基准 160dpi 写成 96，
 * 下面的数值会整体差 25 倍 / 1.67 倍，一个都过不去。
 */
class SymbolUnitsTest {

    private val delta = 1e-3f

    @Test
    fun oneMillimeterAtBaselineDensityIsSixPointThreeDp() {
        // 1mm = 1/25.4 英寸 = 160/25.4 dp ≈ 6.2992dp → density=1 时即 6.2992px
        assertEquals(6.2992f, SymbolUnits.mmToPxRaw(1f, 1f), delta)
    }

    @Test
    fun borderWidthUsesDensityAndKeepsOnePixelFloor() {
        // 0.3mm @xxhdpi(2.75) ≈ 5.197px
        assertEquals(5.1968f, SymbolUnits.mmToPx(0.3f, 2.75f), delta)
        // 0.3mm @mdpi ≈ 1.89px
        assertEquals(1.8898f, SymbolUnits.mmToPx(0.3f, 1f), delta)
        // 0.05mm @mdpi ≈ 0.31px → 抬到 1px，否则瓦片底图上等于没画
        assertEquals(1f, SymbolUnits.mmToPx(0.05f, 1f), delta)
        // 0mm 也走 1px 下限（配置被清空时仍看得见一条细线，而不是消失）
        assertEquals(1f, SymbolUnits.mmToPx(0f, 2.75f), delta)
    }

    @Test
    fun pointSizeUsesTwoPixelFloorInsteadOfStrokeFloor() {
        // 1.8mm @xxhdpi ≈ 31.18px（直径）
        assertEquals(31.1811f, SymbolUnits.mmToPointPx(1.8f, 2.75f), delta)
        // 0.1mm @mdpi ≈ 0.63px → 抬到 2px；不能用描边的 1px 下限，否则点退化成噪点
        assertEquals(2f, SymbolUnits.mmToPointPx(0.1f, 1f), delta)
    }

    @Test
    fun negativeAndZeroInputsDoNotProduceNegativeOrInfinitePixels() {
        // 负数按 0 处理：配置被改坏时不至于画出反向的描边
        assertEquals(0f, SymbolUnits.mmToPxRaw(-3f, 2f), delta)
        // density 传 0/负数按 1 处理：宁可算小，也不要 NaN/Inf 把 Canvas 弄崩
        assertEquals(6.2992f, SymbolUnits.mmToPxRaw(1f, 0f), delta)
        assertEquals(6.2992f, SymbolUnits.mmToPxRaw(1f, -2f), delta)
    }

    @Test
    fun rawConversionHasNoFloor() {
        // 纯换算不许偷偷钳制：钳制只发生在 mmToPx / mmToPointPx 两个口径函数里
        assertEquals(0.6299f, SymbolUnits.mmToPxRaw(0.1f, 1f), delta)
        assertEquals(0f, SymbolUnits.mmToPxRaw(0f, 1f), delta)
    }
}
