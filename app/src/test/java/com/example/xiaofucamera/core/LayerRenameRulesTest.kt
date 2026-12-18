package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图层重命名规则（v0.2.4 批复三：图层管理器能力补齐）。
 *
 * 锁定的产品理由：图层名 = 归档一级目录名。改名后磁盘上的旧目录不会跟着走，
 * 地图上的新图层就"看不到自己拍过的照片"——与 ID 字段锁定同一把锁。
 */
class LayerRenameRulesTest {

    private val existing = listOf("测试林班", "另一层")

    @Test
    fun lockedWhenLayerHasPhotos() {
        assertFalse(LayerRenameRules.isLocked(0))
        assertTrue(LayerRenameRules.isLocked(1))
        // 没照片 → 入口可用；有照片 → 置灰（仍可点击以给出原因）
        assertTrue(LayerRenameRules.entryEnabled(0))
        assertFalse(LayerRenameRules.entryEnabled(3))
        assertEquals("重命名", LayerRenameRules.entryLabel(0))
        assertTrue(LayerRenameRules.entryLabel(2).contains("已锁定"))
        // 锁定提示必须给出照片数与操作方向（点一下要有原因）
        assertTrue(LayerRenameRules.lockedMessage(2).contains("2 张"))
    }

    @Test
    fun blankNameRejected() {
        assertEquals(
            LayerRenameRules.Rejection.BLANK,
            LayerRenameRules.validate("测试林班", "   ", existing)
        )
    }

    @Test
    fun tooLongRejected() {
        val long = "长".repeat(LayerRenameRules.MAX_LENGTH + 1)
        assertEquals(
            LayerRenameRules.Rejection.TOO_LONG,
            LayerRenameRules.validate("测试林班", long, existing)
        )
    }

    @Test
    fun illegalPathCharsRejected() {
        // 图层名同时是文件夹名：分隔符会让归档跑到别的目录去
        listOf("a/b", "a\\b", "a:b", "a?b", "a*b", "a\"b", "a<b", "a>b", "a|b").forEach {
            assertEquals(
                "应拒绝 $it",
                LayerRenameRules.Rejection.ILLEGAL_CHARS,
                LayerRenameRules.validate("测试林班", it, existing)
            )
        }
    }

    @Test
    fun unchangedRejected() {
        assertEquals(
            LayerRenameRules.Rejection.UNCHANGED,
            LayerRenameRules.validate("测试林班", " 测试林班 ", existing)
        )
    }

    @Test
    fun duplicateRejected_butSelfIsNotDuplicate() {
        assertEquals(
            LayerRenameRules.Rejection.DUPLICATE,
            LayerRenameRules.validate("测试林班", "另一层", existing)
        )
        // 原名不算"撞名"，只算"没改"——两者要区分，否则提示文案会指错方向
        assertEquals(
            LayerRenameRules.Rejection.UNCHANGED,
            LayerRenameRules.validate("另一层", "另一层", existing)
        )
    }

    @Test
    fun validNamePasses() {
        assertNull(LayerRenameRules.validate("测试林班", "2026 春季外业", existing))
    }

    @Test
    fun sanitize_stripsIllegalAndTrims() {
        assertEquals("ab", LayerRenameRules.sanitize(" a/b "))
        assertEquals(
            "长".repeat(LayerRenameRules.MAX_LENGTH),
            LayerRenameRules.sanitize("长".repeat(LayerRenameRules.MAX_LENGTH + 5))
        )
    }

    @Test
    fun rejectionMessagesAreHumanReadable() {
        LayerRenameRules.Rejection.entries.forEach { rejection ->
            val msg = LayerRenameRules.rejectionMessage(rejection, existing)
            assertTrue("空文案：$rejection", msg.isNotBlank())
        }
    }
}
