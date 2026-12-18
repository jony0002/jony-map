package com.example.xiaofucamera.domain.location

import com.example.xiaofucamera.core.ar.ArOriginGate
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.10（R46 / G1 拍板）回归闸门：主解超时收到 NETWORK 帧时，**先强制一次 GPS 单次刷新**，
 * 成功按主解处理、失败才降级。
 *
 * 本测试钉四件事：
 * 1. 强制刷新判据 [FixSourcePolicy.isFreshPrimaryRefresh]：GPS + 新鲜 + **非缓存**才算成功；
 *    网络帧 / 同帧缓存 / 旧解 / 未知时间戳一律失败（不得拿缓存解除降级）。
 * 2. 限频冷却 [FixSourcePolicy.canForcePrimaryRefresh]：首次允许，冷却期内拒绝，到点恢复。
 * 3. 常量关系：冷却 ≥ 超时窗口 > 0；MAX_FIX_AGE_MILLIS 仍与原点门同源（未改 30s）。
 * 4. 源码闸门：位置流走 isFreshPrimaryRefresh、强制刷新请求 GPS、两处都不再调用
 *    getLastKnownLocation（不得用缓存兜底），且不绕过位置流 publish（不直接碰门）。
 */
class G1ForceRefreshPolicyTest {

    // ---------- 1. 刷新结果判据 ----------

    @Test
    fun `GPS新鲜且比上次主解新才算强制刷新成功`() {
        val now = 1_000_000L
        assertTrue(
            FixSourcePolicy.isFreshPrimaryRefresh(
                provider = FixSourcePolicy.PROVIDER_GPS,
                timeMillis = now - 500L,
                lastPrimaryTimeMillis = now - 40_000L,
                nowMillis = now
            )
        )
        assertTrue(
            "gnss 也是主解",
            FixSourcePolicy.isFreshPrimaryRefresh(
                provider = FixSourcePolicy.PROVIDER_GNSS,
                timeMillis = now - 1_000L,
                lastPrimaryTimeMillis = -1L,
                nowMillis = now
            )
        )
    }

    @Test
    fun `缓存或重复同一帧不算强制刷新成功`() {
        val now = 1_000_000L
        val lastPrimary = now - 2_000L
        assertFalse(
            "time 相同 = 同一帧，按缓存拒",
            FixSourcePolicy.isFreshPrimaryRefresh(
                provider = FixSourcePolicy.PROVIDER_GPS,
                timeMillis = lastPrimary,
                lastPrimaryTimeMillis = lastPrimary,
                nowMillis = now
            )
        )
        assertFalse(
            "time 更早 = 旧缓存帧，按缓存拒",
            FixSourcePolicy.isFreshPrimaryRefresh(
                provider = FixSourcePolicy.PROVIDER_GPS,
                timeMillis = lastPrimary - 5_000L,
                lastPrimaryTimeMillis = lastPrimary,
                nowMillis = now
            )
        )
    }

    @Test
    fun `非GPS或超龄或未知时间戳一律不算刷新成功`() {
        val now = 1_000_000L
        assertFalse(
            "NETWORK 回包不是主解",
            FixSourcePolicy.isFreshPrimaryRefresh(
                provider = FixSourcePolicy.PROVIDER_NETWORK,
                timeMillis = now - 100L,
                lastPrimaryTimeMillis = now - 40_000L,
                nowMillis = now
            )
        )
        assertFalse(
            "超过 30s 算陈旧，不得解除降级",
            FixSourcePolicy.isFreshPrimaryRefresh(
                provider = FixSourcePolicy.PROVIDER_GPS,
                timeMillis = now - FixSourcePolicy.MAX_FIX_AGE_MILLIS - 1L,
                lastPrimaryTimeMillis = -1L,
                nowMillis = now
            )
        )
        assertFalse(
            "time<=0 未知时间戳不算新解",
            FixSourcePolicy.isFreshPrimaryRefresh(
                provider = FixSourcePolicy.PROVIDER_GPS,
                timeMillis = 0L,
                lastPrimaryTimeMillis = -1L,
                nowMillis = now
            )
        )
    }

    @Test
    fun `解龄边界30秒仍算新鲜`() {
        val now = 2_000_000L
        assertTrue(
            FixSourcePolicy.isFreshPrimaryRefresh(
                provider = FixSourcePolicy.PROVIDER_GPS,
                timeMillis = now - FixSourcePolicy.MAX_FIX_AGE_MILLIS,
                lastPrimaryTimeMillis = -1L,
                nowMillis = now
            )
        )
    }

    // ---------- 2. 限频冷却 ----------

    @Test
    fun `强制刷新限频冷却_首次放行_冷却内拒绝_到点恢复`() {
        val now = 500_000L
        assertTrue("会话首次可强制刷新", FixSourcePolicy.canForcePrimaryRefresh(-1L, now))
        val lastForce = now
        assertFalse(
            "冷却 1ms 内不得再次强制刷新",
            FixSourcePolicy.canForcePrimaryRefresh(lastForce, now + 1L)
        )
        assertFalse(
            "冷却窗口内拒绝",
            FixSourcePolicy.canForcePrimaryRefresh(
                lastForce,
                lastForce + FixSourcePolicy.FORCE_REFRESH_COOLDOWN_MILLIS - 1L
            )
        )
        assertTrue(
            "冷却到点恢复",
            FixSourcePolicy.canForcePrimaryRefresh(
                lastForce,
                lastForce + FixSourcePolicy.FORCE_REFRESH_COOLDOWN_MILLIS
            )
        )
    }

    // ---------- 3. 常量关系（未动既有门参数） ----------

    @Test
    fun `冷却不小于超时窗口且未改解龄上限`() {
        assertTrue(
            "冷却必须 ≥ 单次刷新等待上限，否则上一次还没结果就再次拉起 GPS",
            FixSourcePolicy.FORCE_REFRESH_COOLDOWN_MILLIS >=
                FixSourcePolicy.FORCE_REFRESH_TIMEOUT_MILLIS
        )
        assertTrue(FixSourcePolicy.FORCE_REFRESH_TIMEOUT_MILLIS > 0L)
        assertEquals(
            "30s 单一来源不变，原点门仍引用同一常量",
            ArOriginGate.MAX_FIX_AGE_MILLIS,
            FixSourcePolicy.MAX_FIX_AGE_MILLIS
        )
        assertEquals(
            "原点记录精度门未被 G1 改动",
            5.0,
            ArOriginGate.RECORD_MAX_ACCURACY_M,
            0.0
        )
    }

    // ---------- 4. 源码闸门 ----------

    private fun sourceRoot(): File =
        listOf(
            File("src/main/java/com/example/xiaofucamera"),
            File("app/src/main/java/com/example/xiaofucamera")
        ).firstOrNull { it.isDirectory }
            ?: error("找不到主源码目录，测试工作目录异常：${File("").absolutePath}")

    @Test
    fun `位置流走统一判据且强制刷新只请求GPS且不再用lastKnown兜底`() {
        fun codeOf(path: String): String = sourceRoot().resolve(path).readLines()
            .filterNot { it.trimStart().startsWith("//") || it.trimStart().startsWith("*") || it.trimStart().startsWith("/*") }
            .joinToString("\n")
        val repo = codeOf("data/repository/LocationRepositoryImpl.kt")
        val capture = codeOf("data/repository/CaptureMetadataProvider.kt")
        assertTrue("位置流必须调用 FixSourcePolicy.isFreshPrimaryRefresh", repo.contains("isFreshPrimaryRefresh"))
        assertTrue("位置流必须走 canForcePrimaryRefresh 限频", repo.contains("canForcePrimaryRefresh"))
        assertTrue(
            "强制刷新必须向 GPS_PROVIDER 请求且 minTime=0/minDistance=0",
            Regex(
                """requestLocationUpdates\s*\(\s*LocationManager\.GPS_PROVIDER,\s*0L,\s*0f""",
                RegexOption.DOT_MATCHES_ALL
            ).containsMatchIn(repo)
        )
        assertFalse("位置流不得再用 getLastKnownLocation 缓存兜底", repo.contains("getLastKnownLocation"))
        assertFalse("拍照定位不得再用 getLastKnownLocation 缓存兜底", capture.contains("getLastKnownLocation"))
        assertFalse(
            "强制刷新不得直接调用 recordRejection 等门，必须走原 publish/下游",
            repo.contains("recordRejection")
        )
    }
}
