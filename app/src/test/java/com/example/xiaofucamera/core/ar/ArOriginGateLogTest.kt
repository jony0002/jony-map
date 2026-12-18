package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 门控结构化日志（v0.3.7）。
 *
 * ## 这组用例守的是什么
 *
 * 冷启动用例（"头 30 秒内点→预期被拒；等 1~3 分钟再点→预期通过"）事后**只能靠这行日志核对**，
 * 所以真正要钉的不是"有没有输出"，而是三件事：
 *
 * 1. **字段名当契约**：`rejectedBy` / `acc` / `coldStartElapsedMs` 一旦改名，现场
 *    `grep` 脚本与判读口径同时失效，必须让改名的人先看到这条测试；
 * 2. **成功与被拒同一前缀**：`event=` 开头才能一条命令把一对拉平，否则"这次到底
 *    成功了没有"只能读句子猜；
 * 3. **缺失值不许美化**：`speed=none`（设备未提供）、`acc=NaN`（未知）、
 *    `coldStartElapsedMs=-1`（还没打点）三者语义完全不同，混成 `0` 就是制造假数据。
 *
 * 全部用真实口径的数值（12-07 桥上 acc=30.0、下午 0.438、设定成功 acc=4.9），
 * 这样这组用例同时是一份"现场日志长什么样"的样本。
 */
class ArOriginGateLogTest {

    /** 12-07 12:35:57 那次误采的坐标（重启后恢复的缓存旧解）。 */
    private val staleLon = 114.4849070
    private val staleLat = 29.6052520

    @Test
    fun `被精度门拦下_字段顺序与取值固定`() {
        val line = ArOriginGateLog.reject(
            rejection = OriginRejection.ACCURACY,
            lonDeg = staleLon,
            latDeg = staleLat,
            accuracyM = 30.0,
            speedMps = null,
            positionHold = false,
            holdFrames = 1,
            coldStartElapsedMs = 18_344L
        )
        assertEquals(
            "event=reject rejectedBy=ACCURACY lon=114.4849070 lat=29.6052520 " +
                "acc=30.0 speed=none positionHold=false holdFrames=1 " +
                "coldStartBypassDisabled=false zeroSpeedFrames=0 fixAgeMs=-1 " +
                "fingerprintFrames=0 fingerprintBreak=none fingerprintBreakAgo=0 thawJumpM=none " +
                "coldStartElapsedMs=18344",
            line
        )
    }

    @Test
    fun `被速度门拦下_rejectedBy区分MOVING`() {
        // 16:32 那段的真实口径：位置保持 + 冻结的 0.438（速度门被跳过时不会走到这条分支）
        val line = ArOriginGateLog.reject(
            rejection = OriginRejection.MOVING,
            lonDeg = 114.4853067,
            latDeg = 29.6054420,
            accuracyM = 6.4,
            speedMps = 0.438,
            positionHold = false,
            holdFrames = 2,
            coldStartElapsedMs = 96_200L
        )
        assertTrue(line.contains("rejectedBy=MOVING"))
        assertTrue("速度两位小数，与 Snackbar 口径一致", line.contains("speed=0.44"))
        assertTrue(line.contains("positionHold=false"))
        assertTrue(line.contains("holdFrames=2"))
    }

    @Test
    fun `粘滞门_同样是字段而不是句子`() {
        val line = ArOriginGateLog.reject(
            rejection = OriginRejection.STALE_CACHE,
            lonDeg = staleLon,
            latDeg = staleLat,
            accuracyM = 30.0,
            speedMps = 0.0,
            positionHold = true,
            holdFrames = 9,
            coldStartElapsedMs = 4_100L
        )
        assertTrue(line.contains("rejectedBy=STALE_CACHE"))
        assertTrue(line.contains("positionHold=true"))
    }

    @Test
    fun `设定成功_与拒绝同一前缀且带样本数与启动耗时`() {
        val line = ArOriginGateLog.accept(
            source = ArOriginSource.MANUAL,
            lonDeg = 114.4851000,
            latDeg = 29.6053000,
            accuracyM = 4.9,
            speedMps = 0.02,
            positionHold = true,
            holdFrames = 5,
            speedGateBypassed = false,
            sampleCount = 1,
            coldStartElapsedMs = 121_500L
        )
        assertEquals(
            "event=accept source=MANUAL lon=114.4851000 lat=29.6053000 acc=4.9 speed=0.02 " +
                "positionHold=true holdFrames=5 coldStartBypassDisabled=false " +
                "zeroSpeedFrames=0 fixAgeMs=-1 fingerprintFrames=0 fingerprintBreak=none fingerprintBreakAgo=0 " +
                "thawJumpM=none speedGateBypassed=false samples=1 " +
                // v0.6.0（R9 / ⑥ 豁免）：两组字段"没有时也显式写"——
                // 省掉就会被读成"这条是旧版本写的"，而不是"这次不是重设 / 没有豁免"。
                "originReset=false originResetReason=none wouldHaveRejectedBy=none " +
                "coldStartElapsedMs=121500",
            line
        )
    }

    @Test
    fun `自动采集成功_source区分AUTO_STATIC并带真实样本数`() {
        val line = ArOriginGateLog.accept(
            source = ArOriginSource.AUTO_STATIC,
            lonDeg = 114.4851000,
            latDeg = 29.6053000,
            accuracyM = 3.2,
            speedMps = null,
            positionHold = false,
            holdFrames = 1,
            speedGateBypassed = false,
            sampleCount = 12,
            coldStartElapsedMs = 240_000L
        )
        assertTrue(line.contains("source=AUTO_STATIC"))
        assertTrue("样本数要写出来——自动原点的精度靠 √n，光看 acc 不够", line.contains("samples=12"))
    }

    @Test
    fun `速度门被跳过时_日志必须写明_否则事后无法解释偏差`() {
        val line = ArOriginGateLog.accept(
            source = ArOriginSource.MANUAL,
            lonDeg = 114.4853067,
            latDeg = 29.6054420,
            accuracyM = 6.4,
            speedMps = 0.438,
            positionHold = true,
            holdFrames = 41,
            speedGateBypassed = true,
            sampleCount = 1,
            coldStartElapsedMs = 180_000L
        )
        assertTrue(line.contains("speedGateBypassed=true"))
        assertTrue(line.contains("holdFrames=41"))
    }

    /**
     * 12-08 裁定 1 的**验收字段**：窗口内旁路被禁时必须能在日志里看到。
     *
     * 回放 09:37:19.700 那一帧的形态（`holdFrames=4` + `coldStartElapsedMs=34592`），
     * 但按 v0.3.8 的结论写：旁路被禁、零速只数到 1 帧 → 拒。
     * 现场验收只需 `grep coldStartBypassDisabled=true` 就能确认新判据真的生效了。
     */
    @Test
    fun `冷启动窗口内旁路被禁_日志可见且字段齐全`() {
        val line = ArOriginGateLog.reject(
            rejection = OriginRejection.COLD_START_UNSTILL,
            lonDeg = 114.4852074,
            latDeg = 29.6054544,
            accuracyM = 4.9,
            speedMps = 0.0,
            positionHold = true,
            holdFrames = 4,
            coldStartElapsedMs = 34_592L,
            coldStartBypassDisabled = true,
            zeroSpeedFrames = 1,
            fixAgeMs = 900L
        )
        assertTrue(line.contains("rejectedBy=COLD_START_UNSTILL"))
        assertTrue("验收字段：必须能 grep 到", line.contains("coldStartBypassDisabled=true"))
        assertTrue(line.contains("zeroSpeedFrames=1"))
        assertTrue(line.contains("fixAgeMs=900"))
        assertTrue(line.contains("coldStartElapsedMs=34592"))
    }

    @Test
    fun `无定位被拒_单独一类_不混进三条门`() {
        val line = ArOriginGateLog.noFix(coldStartElapsedMs = 3_200L)
        assertEquals(
            "event=rejectNoFix rejectedBy=NO_FIX coldStartElapsedMs=3200",
            line
        )
    }

    @Test
    fun `未知值不许美化`() {
        val line = ArOriginGateLog.reject(
            rejection = OriginRejection.ACCURACY,
            lonDeg = Double.NaN,
            latDeg = Double.NaN,
            accuracyM = Double.NaN,
            speedMps = Double.NaN,
            positionHold = false,
            holdFrames = 0,
            coldStartElapsedMs = ArOriginGateLog.UNKNOWN_ELAPSED
        )
        // NaN 原样写出（"不知道"不能被读成"0 米"）；-1 表示还没打点
        assertTrue(line.contains("acc=NaN"))
        assertTrue(line.contains("speed=NaN"))
        assertTrue(line.contains("lon=NaN"))
        assertTrue(line.contains("coldStartElapsedMs=-1"))
    }

    /** 单行、`key=value` 可机读——这是"结构化"这个词的最低要求。 */
    @Test
    fun `单行且每个字段都是键值对`() {
        val lines = listOf(
            ArOriginGateLog.reject(
                OriginRejection.ACCURACY, staleLon, staleLat, 30.0, null, false, 1, 1_000L
            ),
            ArOriginGateLog.accept(
                ArOriginSource.MANUAL, staleLon, staleLat, 4.9, 0.0, false, 1, false, 1, 2_000L
            ),
            ArOriginGateLog.noFix(3_000L)
        )
        for (line in lines) {
            assertTrue("不许含换行：一条事件一行", !line.contains('\n'))
            for (token in line.split(' ')) {
                assertTrue("字段格式坏了：$token（整行 $line）", token.contains('='))
            }
            assertTrue("必须以 event= 开头，才能一条 grep 拉平成功/被拒", line.startsWith("event="))
        }
    }
}
