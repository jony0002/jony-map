package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * spotpack 契约 v1 清洗规则单测（docs/spotpack_contract_v1.md §4）。
 */
class SpotIdSanitizerTest {

    @Test
    fun `九个非法字符逐个替换为下划线`() {
        val input = "a\\b/c:d*e?f\"g<h>i|j"
        assertEquals("a_b_c_d_e_f_g_h_i_j", SpotIdSanitizer.sanitizeSpotId(input))
    }

    @Test
    fun `控制字符替换为下划线`() {
        assertEquals("a_b_c", SpotIdSanitizer.sanitizeSpotId("a\u0001b\u001Fc"))
        assertEquals("a_b", SpotIdSanitizer.sanitizeSpotId("a\u007Fb"))
    }

    @Test
    fun `中文字符与空格原样保留`() {
        assertEquals("图斑 001号", SpotIdSanitizer.sanitizeSpotId("图斑 001号"))
    }

    @Test
    fun `超长截断至80字符`() {
        val long = "x".repeat(120) + "/" + "y".repeat(10)
        val cleaned = SpotIdSanitizer.sanitizeSpotId(long)
        assertEquals(80, cleaned.length)
        // 截断发生在替换之后：第 81 个字符起（含那个 / 位置）被截掉
        assertTrue(cleaned.all { it == 'x' })
    }

    @Test
    fun `恰好80字符不截断`() {
        val exact = "s".repeat(80)
        assertEquals(exact, SpotIdSanitizer.sanitizeSpotId(exact))
    }

    @Test
    fun `单个非法字符清洗为下划线而非兜底`() {
        // 契约只对「清洗后为空白」兜底；"/" 清洗后是 "_"（非空白），不触发兜底
        assertEquals("_", SpotIdSanitizer.sanitizeSpotId("/"))
        assertEquals("_", SpotIdSanitizer.sanitizeSpotId("\u0001"))
    }

    @Test
    fun `空串兜底`() {
        assertEquals("SPOT", SpotIdSanitizer.sanitizeSpotId(""))
        assertEquals("PACK", SpotIdSanitizer.sanitizePackName(""))
    }

    @Test
    fun `合法包名不变`() {
        assertEquals("通山县2026年图斑核查", SpotIdSanitizer.sanitizePackName("通山县2026年图斑核查"))
    }

    @Test
    fun `归档文件名格式符合契约`() {
        // 契约 §7：{spotId}_{yyyyMMdd_HHmmss_SSS}
        // epoch 常量：2026-10-31T01:02:03.456Z = 北京时间 09:02:03.456
        val millis = 1793408523456L
        val name = SpotIdSanitizer.spotPhotoName("TB_001", millis)
        assertEquals("TB_001_20261031_090203_456", name)
    }

    @Test
    fun `文件名中的spotId也经清洗`() {
        val millis = 1793408523456L
        val name = SpotIdSanitizer.spotPhotoName("TB/001", millis)
        assertEquals("TB_001_20261031_090203_456", name)
    }

    @Test
    fun `路径段清洗与spotId同规则且不兜底`() {
        assertEquals("图斑_A_1", SpotIdSanitizer.sanitizeSegment("图斑:A*1"))
        assertEquals("_", SpotIdSanitizer.sanitizeSegment("/"))
        assertEquals("", SpotIdSanitizer.sanitizeSegment(""))
        assertEquals("x".repeat(80), SpotIdSanitizer.sanitizeSegment("x".repeat(120)))
        // 全路径逐段清洗组合：folderPath 组装由 CameraRepositoryImpl.sanitizeFolderPath 完成
        val multi = listOf("pack:2026", "TB/001").joinToString("/") {
            SpotIdSanitizer.sanitizeSegment(it)
        }
        assertEquals("pack_2026/TB_001", multi)
    }
}
