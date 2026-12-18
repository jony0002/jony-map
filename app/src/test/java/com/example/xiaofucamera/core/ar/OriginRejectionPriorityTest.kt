package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.domain.location.FixSourcePolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.12 拒因优先级与 G1 落盘回归闸门（拍板甲）。
 *
 * 范围只限提示优先级 + G1 日志：
 * 1. 拒因顺序：LOCATION_DISABLED → LOCATION_DEGRADED（提示网络降级/AR 已冻结，不再落成 ACCURACY）
 *    → FIX_TOO_OLD（解龄 >30s）→ ACCURACY（>5m）。解龄 >30s 且精度 >5m 时报「超过30秒无新解，
 *    不能设原点」，与状态行「超过30秒未更新」同源。
 * 2. G1 强制刷新触发/成功/失败/降级全部落 FieldLog（不只 logcat）。
 * 3. 不动 acc≤5m、不回退 0.8.11 LOCATION_DISABLED。
 */
class OriginRejectionPriorityTest {

    private fun readiness(
        rejection: OriginRejection,
        accuracyM: Double = 4.9,
        ageMillis: Long = 1_000L,
        locationDegraded: Boolean = false,
        hasOrigin: Boolean = false
    ): ArOriginReadiness = ArOriginReadiness(
        hasFix = true,
        hasOrigin = hasOrigin,
        rejection = rejection,
        locationDegraded = locationDegraded,
        accuracyM = accuracyM,
        coldStart = ColdStartGate(fixAgeMillis = ageMillis)
    )

    // ---------- 1. 拒因顺序 ----------

    @Test
    fun `定位关闭优先于降级陈旧与精度`() {
        assertEquals(
            OriginRejection.LOCATION_DISABLED,
            ArOriginGate.recordRejection(
                accuracyM = 30.0,
                degraded = true,
                fixAgeMillis = 99_000L,
                locationSourceEnabled = false
            )
        )
    }

    @Test
    fun `降级帧独立为网络降级且不落成精度`() {
        assertEquals(
            OriginRejection.LOCATION_DEGRADED,
            ArOriginGate.recordRejection(
                accuracyM = 30.0,
                degraded = true,
                fixAgeMillis = 99_000L,
                locationSourceEnabled = true
            )
        )
        assertEquals(
            OriginRejection.LOCATION_DEGRADED,
            ArOriginGate.recordRejection(
                accuracyM = 3.0,
                degraded = true,
                fixAgeMillis = 1_000L,
                locationSourceEnabled = true
            )
        )
        assertNotEquals(
            OriginRejection.ACCURACY,
            ArOriginGate.recordRejection(4.0, degraded = true, fixAgeMillis = 1_000L)
        )
    }

    @Test
    fun `解龄超过30秒先于精度_同帧精度差也报陈旧解`() {
        assertEquals(
            "解龄 37s + 精度 23.6m 应报陈旧解（12-18 09:32:38 实况）",
            OriginRejection.FIX_TOO_OLD,
            ArOriginGate.recordRejection(
                accuracyM = 23.6,
                degraded = false,
                fixAgeMillis = 37_000L,
                locationSourceEnabled = true
            )
        )
        assertEquals(
            "精度未知但解龄超限同样按陈旧解",
            OriginRejection.FIX_TOO_OLD,
            ArOriginGate.recordRejection(
                accuracyM = Double.NaN,
                degraded = false,
                fixAgeMillis = 30_001L
            )
        )
        assertNull(
            "边界：30 秒整不算陈旧（严格大于）",
            ArOriginGate.recordRejection(4.9, degraded = false, fixAgeMillis = 30_000L)
        )
        assertEquals(
            "解龄未超限时才轮到精度拒",
            OriginRejection.ACCURACY,
            ArOriginGate.recordRejection(23.6, degraded = false, fixAgeMillis = 30_000L)
        )
        assertNull("acc=5.0 上限保留", ArOriginGate.recordRejection(5.0, degraded = false, fixAgeMillis = 1_000L))
        assertEquals(
            "acc>5m 仍拒",
            OriginRejection.ACCURACY,
            ArOriginGate.recordRejection(5.01, degraded = false, fixAgeMillis = 1_000L)
        )
        assertNull(
            "解龄未知仍不拒",
            ArOriginGate.recordRejection(4.9, degraded = false, fixAgeMillis = FixSourcePolicy.AGE_UNKNOWN)
        )
    }

    // ---------- 2. 状态行与点击提示同源 ----------

    @Test
    fun `陈旧解状态行与点击提示同源_超过30秒无新解`() {
        val r = readiness(
            rejection = OriginRejection.FIX_TOO_OLD,
            accuracyM = 23.6,
            ageMillis = 37_000L
        )
        assertTrue(
            "状态行必须说超过30秒未更新：${r.locationStatusText()}",
            r.locationStatusText().contains("定位:超过30秒未更新")
        )
        assertFalse(
            "状态行不得在陈旧解时说成精度差：${r.locationStatusText()}",
            r.locationStatusText().contains("精度差")
        )
        val snack = r.rejectText()
        assertTrue("点击提示必须说超过30秒无新解：$snack", snack.contains("超过30秒无新解，不能设原点"))
        assertFalse("点击提示不得说成精度超5m：$snack", snack.contains("精度超出"))
        assertTrue("原点段受阻：${r.originStatusText()}", r.originStatusText().contains("受阻"))
    }

    @Test
    fun `降级帧状态行与点击提示同源_网络降级AR已冻结`() {
        val r = readiness(
            rejection = OriginRejection.LOCATION_DEGRADED,
            accuracyM = 30.0,
            ageMillis = 99_000L,
            locationDegraded = true
        )
        assertEquals(
            "定位:网络降级(network 30.0m) · AR 线已冻结",
            r.locationStatusText()
        )
        val snack = r.rejectText()
        assertTrue("点击提示必须说网络降级：$snack", snack.contains("网络降级"))
        assertTrue("点击提示必须说 AR 已冻结：$snack", snack.contains("AR 线已冻结"))
        assertFalse("点击提示不得落成精度不达标：$snack", snack.contains("精度超出"))

        // 即使 locationDegraded 未置位，只要拒因是 LOCATION_DEGRADED 也同源说网络降级
        val r2 = readiness(
            rejection = OriginRejection.LOCATION_DEGRADED,
            accuracyM = 4.0,
            ageMillis = 1_000L,
            locationDegraded = false
        )
        assertTrue(r2.locationStatusText().contains("网络降级"))
        assertTrue(r2.rejectText().contains("网络降级"))
    }

    @Test
    fun `定位关闭仍是最高优先且不回退0_8_11`() {
        val r = readiness(
            rejection = OriginRejection.LOCATION_DISABLED,
            accuracyM = 22.1,
            ageMillis = 40_000L,
            locationDegraded = true
        )
        assertTrue("状态行说定位已关闭：${r.locationStatusText()}", r.locationStatusText().contains("定位:已关闭"))
        val snack = r.rejectText()
        assertTrue("点击提示说定位已关闭：$snack", snack.contains("定位已关闭"))
        assertTrue("点击提示说不能设原点：$snack", snack.contains("不能设原点"))
    }

    // ---------- 3. 源码闸门：顺序与 G1 全事件落盘 ----------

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
    fun `recordRejection源码顺序固定为定位关闭_降级_解龄_精度`() {
        val gate = codeOf("core/ar/ArOriginGate.kt")
        val fn = gate.substringAfter("fun recordRejection(").substringBefore("const val RECORD_MAX_ACCURACY_M")
        val idxDisabled = fn.indexOf("return OriginRejection.LOCATION_DISABLED")
        val idxDegraded = fn.indexOf("return OriginRejection.LOCATION_DEGRADED")
        val idxOld = fn.indexOf("return OriginRejection.FIX_TOO_OLD")
        val idxAcc = fn.indexOf("return OriginRejection.ACCURACY")
        assertTrue("四个拒因分支都必须存在", listOf(idxDisabled, idxDegraded, idxOld, idxAcc).all { it >= 0 })
        assertTrue(
            "顺序必须为 LOCATION_DISABLED → LOCATION_DEGRADED → FIX_TOO_OLD → ACCURACY（实际 $idxDisabled/$idxDegraded/$idxOld/$idxAcc）",
            idxDisabled < idxDegraded && idxDegraded < idxOld && idxOld < idxAcc
        )
    }

    @Test
    fun `点击路径日志与提示分支降级先于陈旧先于精度`() {
        val vm = codeOf("presentation/viewmodel/AppViewModel.kt")
        val clickBlock = vm.substringAfter("fun setArOriginHere()").substringBefore("val nowMillis = System.currentTimeMillis()")
        assertTrue(
            "点击日志必须有网络降级分支",
            clickBlock.contains("fix.degraded || recordRej == com.example.xiaofucamera.core.ar.OriginRejection.LOCATION_DEGRADED")
        )
        assertTrue(
            "点击提示必须说网络降级/AR 线已冻结",
            clickBlock.contains("网络降级（只供显示，AR 线已冻结）")
        )
        val idxDegradedLog = clickBlock.indexOf("fix.degraded || recordRej ==")
        val idxOldLog = clickBlock.indexOf("OriginRejection.FIX_TOO_OLD -> String.format")
        assertTrue("日志分支降级先于陈旧（$idxDegradedLog / $idxOldLog）", idxDegradedLog in 1 until idxOldLog)
        val idxDegradedMsg = clickBlock.indexOf("\"原点未记录：网络降级")
        val idxOldMsg = clickBlock.indexOf("\"原点未记录：超过30秒无新解")
        assertTrue("提示分支降级先于陈旧（$idxDegradedMsg / $idxOldMsg）", idxDegradedMsg in 1 until idxOldMsg)
        assertTrue("定位关闭分支仍在最前", clickBlock.contains("!sourceEnabled ->"))
    }

    @Test
    fun `G1强制刷新触发成功失败降级全部落FieldLog`() {
        val repo = codeOf("data/repository/LocationRepositoryImpl.kt")
        val block = repo.substringAfter("private fun startForceRefresh")
            .substringBefore("private fun logForceRefresh")
        assertTrue("触发文案必须在", block.contains("主解超时收到 NETWORK：先强制一次 GPS 单次刷新"))
        assertTrue("成功文案必须在", block.contains("强制刷新成功"))
        assertTrue("失败文案必须在", block.contains("强制刷新失败"))
        assertTrue("超时/降级文案必须在", block.contains("强制刷新超时"))
        assertTrue("请求失败文案必须在", block.contains("强制刷新请求失败"))
        assertTrue("降级发布文案必须在", block.contains("按降级发布 NETWORK"))
        val calls = block.split("logForceRefresh(").size - 1
        assertTrue("G1 各事件（含触发/成功/失败/超时/请求失败/无LM）必须走统一落盘，实际 $calls 处", calls >= 6)
        assertFalse("G1 事件不得只写 logcat", block.contains("Log.i(\"XC_Location\""))
        assertFalse("G1 事件不得绕过 helper 直写 FieldLog", block.contains("FieldLog.write(\"XC_Location\""))
        val helper = repo.substringAfter("private fun logForceRefresh(text: String)")
            .substringBefore("private fun cancelForceRefresh")
        assertTrue("helper 必须写 logcat", helper.contains("Log.i(\"XC_Location\", text)"))
        assertTrue("helper 必须写 FieldLog", helper.contains("FieldLog.write(\"XC_Location\", text)"))
    }
}
