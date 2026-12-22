package com.example.xiaofucamera.data.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** audit detail 4KB 截断（T-D12，拍板 T-D05）。 */
class AuditDetailPolicyTest {

    @Test
    fun `T-D12 未超限原样返回`() {
        val s = "{\"a\":1}"
        assertEquals(s, AuditDetailPolicy.clamp(s))
        assertNull(AuditDetailPolicy.clamp(null))
    }

    @Test
    fun `T-D12 超限截断并带 truncated 标记（仍是合法 JSON 对象）`() {
        val big = "{\"detail\":\"" + "x".repeat(10 * 1024) + "\"}"
        val clamped = AuditDetailPolicy.clamp(big)!!
        assertTrue(clamped.toByteArray(Charsets.UTF_8).size <= AuditDetailPolicy.MAX_BYTES)
        assertTrue(clamped.startsWith("{\"truncated\":true"))
        // head 字段可反解（截断点未切在转义中间）
        val parsed = kotlinx.serialization.json.Json.parseToJsonElement(clamped)
        assertTrue(parsed.toString().contains("truncated"))
    }

    @Test
    fun `T-D12 多字节字符不切半`() {
        val big = "{\"detail\":\"" + "林".repeat(4000) + "\"}" // 3 字节/字，12KB
        val clamped = AuditDetailPolicy.clamp(big)!!
        assertTrue(clamped.toByteArray(Charsets.UTF_8).size <= AuditDetailPolicy.MAX_BYTES)
        // head 里不应有残缺字符（UTF-8 解码后无替换符）
        val head = kotlinx.serialization.json.Json.parseToJsonElement(clamped)
            .toString()
        assertFalse(head.contains('\uFFFD'))
    }
}
