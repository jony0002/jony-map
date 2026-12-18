package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.domain.location.FixSourcePolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.11（R47）设原点陈旧解硬门回归闸门。
 *
 * 用户拍板 A：只补「陈旧解/无新解」一条硬门——点击时解龄 >30s 或定位源关闭/无新解
 * → 拒写并提示「定位已关闭/超过30秒无新解，不能设原点」；acc≤5m 保留；速度/离散/指纹
 * 仍不阻断；不回退记录制其他部分；顺手修「窗内解龄=0s」日志误导。
 *
 * 口径：这是补齐 R40「缓存解不入样」红线在记录制下的缺口，不是新增门。
 */
class StaleFixOriginGateTest {

    // ---------- 1. 判据本身（唯一入口 ArOriginGate.recordRejection） ----------

    @Test
    fun `定位源关闭直接拒写_不看精度与解龄`() {
        assertEquals(
            OriginRejection.LOCATION_DISABLED,
            ArOriginGate.recordRejection(4.9, locationSourceEnabled = false)
        )
        // 即使精度合格、解龄为 0 或未知，只要定位源关闭就拒
        assertEquals(
            OriginRejection.LOCATION_DISABLED,
            ArOriginGate.recordRejection(
                4.9,
                fixAgeMillis = 1_000L,
                locationSourceEnabled = false
            )
        )
        assertEquals(
            OriginRejection.LOCATION_DISABLED,
            ArOriginGate.recordRejection(
                4.9,
                fixAgeMillis = FixSourcePolicy.AGE_UNKNOWN,
                locationSourceEnabled = false
            )
        )
    }

    @Test
    fun `解龄超过30秒拒为陈旧解_30秒整与未知仍放行`() {
        assertEquals(OriginRejection.FIX_TOO_OLD, ArOriginGate.recordRejection(4.9, fixAgeMillis = 30_001L))
        assertNull("30 秒整不算陈旧（严格大于）", ArOriginGate.recordRejection(4.9, fixAgeMillis = 30_000L))
        assertNull("解龄未知按既有纪律不拒", ArOriginGate.recordRejection(4.9, fixAgeMillis = FixSourcePolicy.AGE_UNKNOWN))
    }

    @Test
    fun `精度5米硬上限与降级帧判定不回退`() {
        assertNull(ArOriginGate.recordRejection(5.0, fixAgeMillis = 1_000L))
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.recordRejection(5.01, fixAgeMillis = 1_000L))
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.recordRejection(0.0, fixAgeMillis = 1_000L))
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.recordRejection(Double.NaN, fixAgeMillis = 1_000L))
        // 0.8.12（拍板甲）：降级帧独立为 LOCATION_DEGRADED，不再落成 ACCURACY
        assertEquals(OriginRejection.LOCATION_DEGRADED, ArOriginGate.recordRejection(4.0, degraded = true, fixAgeMillis = 1_000L))
        // 速度/离散/指纹不在入参里（编译期钉死）；短间隔波动（30s 内）仍可记录
        assertNull(ArOriginGate.recordRejection(4.9, fixAgeMillis = 29_000L))
    }

    // ---------- 2. 状态行 / 拒绝文案同源 ----------

    @Test
    fun `定位源关闭时状态行与点击拒绝文案同源`() {
        val r = ArOriginReadiness(
            hasFix = true,
            hasOrigin = true,
            rejection = OriginRejection.LOCATION_DISABLED,
            accuracyM = 4.4
        )
        assertTrue("状态行必须说定位已关闭：${r.locationStatusText()}", r.locationStatusText().contains("定位:已关闭"))
        assertFalse("关闭时不能装正常：${r.locationStatusText()}", r.locationStatusText().contains("正常"))
        assertTrue("原点段要显示重设受阻：${r.originStatusText()}", r.originStatusText().contains("重设受阻"))

        val snack = r.rejectText()
        assertTrue("提示必须说定位已关闭：$snack", snack.contains("定位已关闭"))
        assertTrue("提示必须说不能设原点：$snack", snack.contains("不能设原点"))
        assertTrue("有原点时不许说原点未设定：$snack", snack.contains("仍是上一次那个"))
    }

    @Test
    fun `陈旧解超过30秒时状态行与拒绝文案同源`() {
        val r = ArOriginReadiness(
            hasFix = true,
            hasOrigin = false,
            rejection = OriginRejection.FIX_TOO_OLD,
            accuracyM = 4.9,
            coldStart = ColdStartGate(fixAgeMillis = 33_000L)
        )
        assertTrue("状态行要说超过30秒未更新：${r.locationStatusText()}", r.locationStatusText().contains("超过30秒未更新"))
        assertTrue("原点段受阻：${r.originStatusText()}", r.originStatusText().contains("受阻"))
        val snack = r.rejectText()
        assertTrue("提示必须说定位过旧：$snack", snack.contains("定位过旧"))
        assertTrue("提示必须说超过30秒无新解：$snack", snack.contains("超过30秒无新解"))
        assertTrue("提示必须说不能设原点：$snack", snack.contains("不能设原点"))
        assertFalse("提示不许让用户走动（停摆时走动无用）：$snack", snack.contains("走动"))
    }

    // ---------- 3. 源码闸门：点击/显示同源接入 + 样本时间用解生成时刻 ----------

    private fun sourceRoot(): File =
        listOf(
            File("src/main/java/com/example/xiaofucamera"),
            File("app/src/main/java/com/example/xiaofucamera")
        ).firstOrNull { it.isDirectory }
            ?: error("找不到主源码目录，测试工作目录异常：${File("").absolutePath}")

    private fun codeOf(path: String): String = sourceRoot().resolve(path).readLines()
        .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") }
        .joinToString("\n")

    @Test
    fun `点击路径与状态行同传解龄与定位源开关`() {
        val vm = codeOf("presentation/viewmodel/AppViewModel.kt")
        val repo = codeOf("data/repository/LocationRepositoryImpl.kt")
        assertTrue("点击路径必须查系统定位开关", vm.contains("locationRepository.isLocationSourceEnabled()"))
        assertTrue("点击路径必须把解龄传给 recordRejection", vm.contains("fixAgeMillis = age"))
        assertTrue("点击路径必须把定位源开关传给 recordRejection", vm.contains("locationSourceEnabled = sourceEnabled"))
        assertTrue(
            "状态行同源必须传解龄",
            Regex("""recordRejection\([\s\S]*?fixAgeMillis = fixAgeMillisOf\(fix\)[\s\S]*?locationSourceEnabled = locationRepository\.isLocationSourceEnabled\(\)""")
                .containsMatchIn(vm)
        )
        assertTrue("状态行文案必须区分定位已关闭", vm.contains("定位已关闭，不能设原点"))
        assertTrue("点击提示必须说超过30秒无新解", vm.contains("超过30秒无新解，不能设原点"))
        assertTrue("仓库必须实现定位源开关查询", repo.contains("override fun isLocationSourceEnabled()"))
        assertTrue("API28+ 用 isLocationEnabled", repo.contains("lm.isLocationEnabled"))
        assertTrue("旧版回退 LOCATION_MODE", repo.contains("LOCATION_MODE"))
        assertFalse("位置流不得直接碰原点门", repo.contains("recordRejection"))
    }

    @Test
    fun `记录窗口样本时间必须用解生成时刻而非点击时刻`() {
        val vm = codeOf("presentation/viewmodel/AppViewModel.kt")
        assertTrue("锚点时间必须是 fixTimeMillis", vm.contains("atMillis = fixTimeMillis"))
        assertTrue("fixTimeMillis 来自 fix.timeMillis", vm.contains("fix.timeMillis.takeIf"))
        assertFalse("锚点不得再用点击时刻 nowMillis", vm.contains("atMillis = nowMillis"))
        assertFalse("喂窗不得再用接收时刻 System.currentTimeMillis", vm.contains("atMillis = System.currentTimeMillis()"))
    }
}
