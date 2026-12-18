package com.example.xiaofucamera.core.symbol

/**
 * 符号长度单位换算（r55）：**mm → px**，唯一入口。
 *
 * 为什么要有这个类：符号的线宽/点大小存的是 mm（用户口径、与桌面端出图一致），
 * 而 Canvas 只认 px。换算一旦散落在绘制端各处，就会出现"线宽按 3 倍密度算、
 * 点大小按 2 倍算"这种对不上的情况，而且改一处忘一处没有任何编译期提示。
 *
 * 换算依据：Android 的 dp 定义是 1dp = 1/160 英寸，1mm = 1/25.4 英寸，
 * 故 `1mm = 160 / 25.4 ≈ 6.2992dp`，再乘屏幕密度得到 px：
 * ```
 * px = mm / 25.4 * 160 * density
 * ```
 * 典型值：0.3mm @xxhdpi(2.75) ≈ 5.2px；1.8mm @xxhdpi ≈ 31.2px（直径）。
 */
object SymbolUnits {

    /** 一英寸的毫米数。写死成常量，禁止各处自算（少除一次就差 25 倍）。 */
    const val MM_PER_INCH = 25.4f

    /** Android dp 的基准 dpi：1dp = 1/160 英寸。 */
    const val BASELINE_DPI = 160f

    /**
     * 描边类尺寸的最小可见像素（1px）。
     *
     * 低于 1px 的线在瓦片底图上会被抗锯齿摊成半透明的雾，用户会以为"没画"。
     * 0.1mm@mdpi 只有 0.63px，不给下限就真的看不见。
     */
    const val MIN_STROKE_PX = 1f

    /** 点大小的最小像素（直径 2px）：再小连选中都难点到。 */
    const val MIN_POINT_PX = 2f

    /**
     * mm → px（描边口径，带 1px 下限）。
     *
     * @param mm 毫米值；负数按 0 处理（配置被改坏时不至于画出反向的线）
     * @param density 屏幕密度（`DisplayMetrics.density`）
     */
    fun mmToPx(mm: Float, density: Float): Float {
        val px = mmToPxRaw(mm, density)
        return if (px < MIN_STROKE_PX) MIN_STROKE_PX else px
    }

    /**
     * mm → px（点大小口径，带 2px 下限，但**不**套用 1px 描边逻辑）。
     *
     * 点的直径与描边是两件事：描边有 1px 下限就够，点的直径若被压到 2px 以下，
     * 圆形会退化成方块噪点。
     */
    fun mmToPointPx(mm: Float, density: Float): Float {
        val px = mmToPxRaw(mm, density)
        return if (px < MIN_POINT_PX) MIN_POINT_PX else px
    }

    /** mm → px，**不做任何钳制**（纯换算，供上面两个函数与单测共用）。 */
    fun mmToPxRaw(mm: Float, density: Float): Float {
        val safeMm = if (mm < 0f) 0f else mm
        val safeDensity = if (density <= 0f) 1f else density
        return safeMm / MM_PER_INCH * BASELINE_DPI * safeDensity
    }
}
