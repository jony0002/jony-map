package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 3D 桥面基准的持久化编解码（v0.2.6 / P0-2）。
 *
 * 核心不变量：**标一次、跨启动还是那个数**。`SharedPreferences` 拿不到纯 JVM 单测，
 * 所以把编解码抽成 [BridgeDatumCodec]，用"写进 Map → 换一个实例从同一张 Map 读回"
 * 模拟一次重启，把这条不变量钉住。
 */
class BridgeDatumCodecTest {

    private fun roundTrip(datum: BridgeDatum): BridgeDatum? {
        val map = BridgeDatumCodec.encode(datum)
        // 模拟重启：新实例只拿到这张 Map
        val reread = map.toMap()
        return BridgeDatumCodec.decode { key -> reread[key] }
    }

    @Test
    fun `编码后跨启动读回同一个高程`() {
        val original = BridgeDatum(
            altitudeM = 512.345,
            latDeg = 30.592012,
            lonDeg = 114.305031,
            calibratedAtMillis = 1_796_539_521_556L
        )
        val back = roundTrip(original)
        assertNotNull("标一次应能跨启动读回", back)
        assertEquals(512.345, back!!.altitudeM, 1e-3)
        // 经纬度 7 位小数（≈1cm）：3 位只有 111m，"距此 3m" 会失真成"距此 0m"
        assertEquals(30.592012, back.latDeg, 1e-7)
        assertEquals(114.305031, back.lonDeg, 1e-7)
        assertEquals(1_796_539_521_556L, back.calibratedAtMillis)
    }

    @Test
    fun `编码结果可人工阅读`() {
        // 现场排查时会直接看 SharedPreferences 的 xml，所以用十进制字符串而不是 long bits
        val map = BridgeDatumCodec.encode(
            BridgeDatum(altitudeM = 512.3, latDeg = 30.5, lonDeg = 114.3, calibratedAtMillis = 1L)
        )
        assertEquals("512.300", map[BridgeDatumCodec.KEY_ALTITUDE])
        assertEquals("30.5000000", map[BridgeDatumCodec.KEY_LAT])
        assertEquals("114.3000000", map[BridgeDatumCodec.KEY_LON])
        assertEquals("1", map[BridgeDatumCodec.KEY_TIME])
    }

    @Test
    fun `缺高程时解码为未标定`() {
        val map = BridgeDatumCodec.encode(BridgeDatum(altitudeM = 100.0)).toMutableMap()
        map.remove(BridgeDatumCodec.KEY_ALTITUDE)
        assertNull(BridgeDatumCodec.decode { map[it] })
    }

    @Test
    fun `高程是脏数据时解码为未标定`() {
        // 半个基准比没有更危险：会画出一条看起来正常、实则错几十米的 3D 线
        assertNull(
            BridgeDatumCodec.decode {
                when (it) {
                    BridgeDatumCodec.KEY_ALTITUDE -> "not-a-number"
                    else -> null
                }
            }
        )
        assertNull(
            BridgeDatumCodec.decode {
                when (it) {
                    BridgeDatumCodec.KEY_ALTITUDE -> "NaN"
                    else -> null
                }
            }
        )
    }

    @Test
    fun `经纬度越界时整体作废`() {
        val bad = mapOf(
            BridgeDatumCodec.KEY_ALTITUDE to "512.0",
            BridgeDatumCodec.KEY_LAT to "95.0",
            BridgeDatumCodec.KEY_LON to "114.0"
        )
        assertNull(BridgeDatumCodec.decode { bad[it] })
        val badLon = mapOf(
            BridgeDatumCodec.KEY_ALTITUDE to "512.0",
            BridgeDatumCodec.KEY_LAT to "30.0",
            BridgeDatumCodec.KEY_LON to "-181.0"
        )
        assertNull(BridgeDatumCodec.decode { badLon[it] })
    }

    @Test
    fun `缺经纬度时仍可恢复高程`() {
        // 老版本（或手工清过）只有高程：高程才是投影唯一要用的量，经纬度只是提示
        val map = mapOf(BridgeDatumCodec.KEY_ALTITUDE to "512.000")
        val back = BridgeDatumCodec.decode { map[it] }
        assertNotNull(back)
        assertEquals(512.0, back!!.altitudeM, 1e-9)
        assertTrue(back.latDeg.isNaN())
        assertNull("没有经纬度就不该给距离", back.distanceToM(30.0, 114.0))
    }

    @Test
    fun `标定时间缺失时归零而不是报错`() {
        val map = mapOf(BridgeDatumCodec.KEY_ALTITUDE to "512.000")
        assertEquals(0L, BridgeDatumCodec.decode { map[it] }!!.calibratedAtMillis)
    }

    @Test
    fun `同一位置的距离为零`() {
        val d = BridgeDatum(altitudeM = 512.0, latDeg = 30.592012, lonDeg = 114.305031)
        assertEquals(0.0, d.distanceToM(30.592012, 114.305031)!!, 0.05)
    }

    @Test
    fun `距离随纬度偏移增大`() {
        val d = BridgeDatum(altitudeM = 512.0, latDeg = 30.592012, lonDeg = 114.305031)
        // 纬度 0.001° ≈ 111m
        val near = d.distanceToM(30.593012, 114.305031)!!
        assertEquals(111.0, near, 3.0)
        val far = d.distanceToM(30.602012, 114.305031)!!
        assertTrue("0.01° 应约 1.1km，实际 $far", far in 1050.0..1150.0)
    }

    @Test
    fun `面板描述含高程时间与距离`() {
        val d = BridgeDatum(altitudeM = 512.345, latDeg = 30.5, lonDeg = 114.3)
        val label = d.label(timeLabel = "12-06 14:20", distanceM = 3.4)
        assertTrue(label, label.contains("+512.35m"))
        assertTrue(label, label.contains("12-06 14:20 标定"))
        assertTrue(label, label.contains("距此 3m"))
    }

    @Test
    fun `面板描述在无时间无距离时只给高程`() {
        val d = BridgeDatum(altitudeM = 512.345)
        assertEquals("+512.35m", d.label(timeLabel = "", distanceM = null))
    }

    @Test
    fun `远距离用公里显示`() {
        val d = BridgeDatum(altitudeM = 512.0)
        val label = d.label(timeLabel = "", distanceM = 1250.0)
        assertTrue(label, label.contains("1.3km"))
    }

    @Test
    fun `非有限高程不可用`() {
        assertTrue(BridgeDatum(altitudeM = 512.0).isUsable)
        assertTrue(!BridgeDatum(altitudeM = Double.NaN).isUsable)
    }
}
