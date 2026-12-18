package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * r29：ID 字段设置的三态锁定。
 *
 * 无照片 = 自由切换；有照片 = 置灰 + 提示（不提供一键删照片）。
 * 照片数来自 r28 整盘重扫结果（[com.example.xiaofucamera.domain.model.PhotoMarkGroup.totalCount]）。
 */
class IdFieldLockRulesTest {

    @Test
    fun `无照片时自由切换`() {
        assertFalse(IdFieldLockRules.isLocked(0))
        assertTrue(IdFieldLockRules.entryEnabled(0))
        assertEquals("ID 字段设置", IdFieldLockRules.entryLabel(0))
    }

    @Test
    fun `有照片时锁定`() {
        assertTrue(IdFieldLockRules.isLocked(1))
        assertFalse(IdFieldLockRules.entryEnabled(1))
        assertEquals("ID 字段设置（已锁定）", IdFieldLockRules.entryLabel(1))
    }

    @Test
    fun `提示文案带照片数并给出操作路径`() {
        val msg = IdFieldLockRules.lockedMessage(7)
        assertTrue("要说出有几张照片", msg.contains("7 张照片"))
        assertTrue("要说明后果", msg.contains("照片关联错乱"))
        assertTrue("要给出第一步：拷贝导出", msg.contains("拷贝导出"))
        assertTrue("要给出第二步：删除图层照片", msg.contains("删除图层照片"))
        assertTrue("要说明之后可切换", msg.contains("即可切换"))
    }

    @Test
    fun `数量口径 0 与负数都视为无照片`() {
        assertFalse(IdFieldLockRules.isLocked(0))
        // 负数只可能来自异常统计；按无照片处理，不把用户锁死
        assertFalse(IdFieldLockRules.isLocked(-1))
        assertTrue(IdFieldLockRules.entryEnabled(-1))
    }

    @Test
    fun `提示文案不提供一键删除`() {
        val msg = IdFieldLockRules.lockedMessage(3)
        assertFalse("不得出现「一键删除/立即删除」类按钮文案", msg.contains("一键"))
    }
}
