package com.example.xiaofucamera.core.geomag

import com.example.xiaofucamera.domain.model.WatermarkItemType
import com.example.xiaofucamera.domain.model.WatermarkLineBuilder
import com.example.xiaofucamera.domain.model.WatermarkSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 水印「方位」行的真北口径回归网。
 *
 * ## 钉住的是什么
 *
 * 缺陷形态：水印（以及成片）此前吃的是 `metadata.orientation` / `orientation.azimuth`
 * 这类**磁北**读数，而同屏的十字标、方位读数是**真北** —— 同一块屏幕上两个"方位"差一个磁偏角
 * （北京 7.5°，肉眼可见），拍出来的照片上印的数与取景时看到的数不一致。
 *
 * 修法不是"在水印 builder 里加个修正"（那样 builder 就有了口径，预览与成片各传各的，
 * 迟早再次漂移），而是把取数收敛到 [WatermarkAzimuth]，**两个调用点都只调它**。
 * 因此这里的断言对象是：
 * 1. [WatermarkAzimuth.resolveWithDeclination] 的换算语义（符号、回绕、无坐标回退）；
 * 2. 换算结果喂进 [WatermarkLineBuilder] 后，**文案里印的就是真北值**。
 */
class WatermarkAzimuthTest {

    /** WMM-2025 北京磁偏角约 −7.5°（西偏，东正西负约定下取负）。 */
    private val beijingDeclination = -7.5f

    @Test
    fun `磁北加西偏磁偏角_得到更小的真北读数`() {
        // 磁北 90° + D=-7.5 → 真北 82.5°（西偏时真北角小于磁北角）
        assertEquals(82.5f, WatermarkAzimuth.resolveWithDeclination(90f, beijingDeclination), 1e-4f)
    }

    @Test
    fun `东偏磁偏角会增大读数`() {
        // 符号检查：若实现写成减号，下面两条会同时红
        assertEquals(97.5f, WatermarkAzimuth.resolveWithDeclination(90f, 7.5f), 1e-4f)
        assertEquals(82.5f, WatermarkAzimuth.resolveWithDeclination(90f, -7.5f), 1e-4f)
    }

    @Test
    fun `负向回绕落在 0 到 360 之间`() {
        // 磁北 3°，D=-7.5 → -4.5 → 355.5（不是 -4.5，也不是 4.5）
        assertEquals(355.5f, WatermarkAzimuth.resolveWithDeclination(3f, beijingDeclination), 1e-4f)
    }

    @Test
    fun `超过 360 同样回绕`() {
        assertEquals(2.5f, WatermarkAzimuth.resolveWithDeclination(355f, 7.5f), 1e-4f)
    }

    @Test
    fun `无坐标时不修正_只归一回绕范围内`() {
        // 没有坐标就无从算 D：显示磁北比显示一个凭空的值诚实
        assertEquals(90f, WatermarkAzimuth.resolveWithDeclination(90f, null), 1e-4f)
        assertEquals(0f, WatermarkAzimuth.resolveWithDeclination(360f, null), 1e-4f)
        assertEquals(180f, WatermarkAzimuth.resolveWithDeclination(-180f, null), 1e-4f)
    }

    @Test
    fun `非有限磁偏角按不修正处理_不产生 NaN`() {
        assertEquals(90f, WatermarkAzimuth.resolveWithDeclination(90f, Float.NaN), 1e-4f)
    }

    @Test
    fun `resolve 无坐标时与纯函数分支完全一致`() {
        // Android 侧入口在"没有定位"这条路径上不能去碰 GeomagneticField（单测里它返回 0，
        // 真机上它返回真实值 —— 两条路径必须收敛到同一句"不修正"）
        assertEquals(
            WatermarkAzimuth.resolveWithDeclination(123.4f, null),
            WatermarkAzimuth.resolve(123.4f, null, null),
            0f
        )
        assertEquals(
            WatermarkAzimuth.resolveWithDeclination(123.4f, null),
            WatermarkAzimuth.resolve(123.4f, 39.9, null), // 只有纬度不算有坐标
            0f
        )
    }

    // ---------------------------------------------------------------- 文案断言

    /** 只开水印「方位角」一项，其余关掉，便于把断言钉在那一行上。 */
    private fun azimuthOnlySettings() = WatermarkSettings(
        enabled = true,
        showDirection = false,
        showAzimuth = true,
        showDateTime = false,
        showLocation = false,
        showAltitude = false,
        showAddress = false,
        showPitch = false,
        showRoll = false,
        showDeviceInfo = false,
        showCustomText = false,
        itemOrder = listOf(WatermarkItemType.AZIMUTH)
    )

    @Test
    fun `水印印出的是真北值_不是磁北值`() {
        val magnetic = 90f
        val displayed = WatermarkAzimuth.resolveWithDeclination(magnetic, beijingDeclination)

        val lines = WatermarkLineBuilder.build(
            settings = azimuthOnlySettings(),
            azimuth = displayed
        )
        assertEquals(listOf("方位角 82.5°"), lines)
        // 反向保护：如果哪天有人把磁北值直接传进来，这里会变成 90.0°，与十字标又分裂
        assertTrue("水印不得出现磁北原值 90.0°", lines.none { it.contains("90.0") })
    }

    @Test
    fun `西偏后越过 0 度_水印显示 355_x 而不是负角`() {
        val displayed = WatermarkAzimuth.resolveWithDeclination(3f, beijingDeclination)
        val lines = WatermarkLineBuilder.build(
            settings = azimuthOnlySettings(),
            azimuth = displayed
        )
        assertEquals(listOf("方位角 355.5°"), lines)
    }
}
