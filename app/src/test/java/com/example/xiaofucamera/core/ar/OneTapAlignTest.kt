package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 一键对齐判定（v0.2.6 / P0-1）。
 *
 * 这组测试锁的是**旧实现为什么会画歪线**这条现场故障：未对齐时按一下等于把陀螺
 * 随机零点宣布为真北。所以每个"拒绝"分支都单独有断言——宁可继续不画环。
 */
class OneTapAlignTest {

    @Test
    fun `未对齐时用磁力计真北定基准`() {
        // 陀螺原始 312.5°（相对零点），磁罗盘真北 118.4°
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = 312.5,
            compassAzimuthDeg = 118.4,
            compassValid = true,
            currentOffsetDeg = null,
            compensationDeg = 0.0
        )
        assertEquals(OneTapAlign.Kind.FROM_COMPASS, d.kind)
        assertTrue(d.accepted)
        // 基准 = 磁真北 − 陀螺原始 = −194.1 → 归一到 (−180,180] 得 165.9
        assertEquals(165.9, d.offsetDeg, 1e-9)
        // 渲染式自检：raw + 基准 应等于磁真北
        assertEquals(118.4, GameRotationMath.normalize360(312.5 + d.offsetDeg), 1e-9)
        // 定基准这一支**不清补偿**：用户可能已经在未对齐状态拧过步进器
        assertFalse(d.clearCompensation)
    }

    @Test
    fun `定基准跨越 0 度时归一化正确`() {
        // 陀螺 10°、磁罗盘 350°：需要的偏移是 −20°，不是 +340°
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = 10.0,
            compassAzimuthDeg = 350.0,
            compassValid = true,
            currentOffsetDeg = null,
            compensationDeg = 0.0
        )
        assertEquals(-20.0, d.offsetDeg, 1e-9)
        assertEquals(350.0, GameRotationMath.normalize360(10.0 + d.offsetDeg), 1e-9)
    }

    @Test
    fun `未对齐且无磁罗盘读数时拒绝对齐`() {
        // 这是旧实现的病根：没有绝对参考就点，等于把陀螺随机零点当真北。
        // 现在必须**拒绝**——宁可继续不画环，也不画一条自信的歪线。
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = 312.5,
            compassAzimuthDeg = Double.NaN,
            compassValid = false,
            currentOffsetDeg = null,
            compensationDeg = 0.0
        )
        assertEquals(OneTapAlign.Kind.REFUSED, d.kind)
        assertFalse(d.accepted)
        assertEquals(OneTapAlign.Refusal.NO_COMPASS_READING, d.refusal)
        assertTrue("拒绝时不得给出可用偏移", d.offsetDeg.isNaN())
        assertFalse(d.clearCompensation)
    }

    @Test
    fun `磁罗盘 valid 但角度非有限同样拒绝`() {
        // 防御性：valid 与数值可能短暂不一致，宁可拒绝
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = 312.5,
            compassAzimuthDeg = Double.NaN,
            compassValid = true,
            currentOffsetDeg = null,
            compensationDeg = 0.0
        )
        assertEquals(OneTapAlign.Refusal.NO_COMPASS_READING, d.refusal)
    }

    @Test
    fun `已对齐时把手工补偿并入基准`() {
        // 渲染 = raw + 基准 − 补偿。并入后画面不能动：新基准 = 旧基准 − 补偿
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = 312.5,
            compassAzimuthDeg = 118.4,
            compassValid = true,
            currentOffsetDeg = 165.9,
            compensationDeg = 2.4
        )
        assertEquals(OneTapAlign.Kind.MERGE_COMPENSATION, d.kind)
        assertEquals(163.5, d.offsetDeg, 1e-9)
        assertTrue("并入后补偿必须归零，否则会重复生效", d.clearCompensation)
    }

    @Test
    fun `已对齐且补偿为 0 时基准不变`() {
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = 10.0,
            compassAzimuthDeg = 90.0,
            compassValid = true,
            currentOffsetDeg = 80.0,
            compensationDeg = 0.0
        )
        assertEquals(80.0, d.offsetDeg, 1e-9)
        assertTrue(d.clearCompensation)
    }

    @Test
    fun `负补偿并入后基准变大`() {
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = 0.0,
            compassAzimuthDeg = 0.0,
            compassValid = true,
            currentOffsetDeg = -3.2,
            compensationDeg = -1.5
        )
        // −3.2 − (−1.5) = −1.7
        assertEquals(-1.7, d.offsetDeg, 1e-9)
    }

    @Test
    fun `磁力计模式下拒绝对齐`() {
        // 磁北是绝对基准，补偿本身就是对齐结果，合并没有意义
        val d = OneTapAlign.decide(
            isGyroMode = false,
            gyroRawDeg = 100.0,
            compassAzimuthDeg = 100.0,
            compassValid = true,
            currentOffsetDeg = 5.0,
            compensationDeg = 1.0
        )
        assertEquals(OneTapAlign.Kind.REFUSED, d.kind)
        assertEquals(OneTapAlign.Refusal.WRONG_MODE, d.refusal)
    }

    @Test
    fun `陀螺无读数时拒绝`() {
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = Double.NaN,
            compassAzimuthDeg = 118.4,
            compassValid = true,
            currentOffsetDeg = null,
            compensationDeg = 0.0
        )
        assertEquals(OneTapAlign.Refusal.NO_GYRO_READING, d.refusal)
    }

    @Test
    fun `按钮可点性与判定同源`() {
        // 未对齐 + 无磁罗盘 → 必须禁用（点了只会画歪线）
        assertFalse(
            OneTapAlign.canAlign(
                isGyroMode = true,
                gyroRawDeg = 312.5,
                compassValid = false,
                currentOffsetDeg = null
            )
        )
        // 未对齐 + 有磁罗盘 → 可点
        assertTrue(
            OneTapAlign.canAlign(
                isGyroMode = true,
                gyroRawDeg = 312.5,
                compassValid = true,
                currentOffsetDeg = null
            )
        )
        // 已对齐 → 可点（并入微调不需要磁罗盘）
        assertTrue(
            OneTapAlign.canAlign(
                isGyroMode = true,
                gyroRawDeg = 312.5,
                compassValid = false,
                currentOffsetDeg = 165.9
            )
        )
        // 磁模式 → 不可点
        assertFalse(
            OneTapAlign.canAlign(
                isGyroMode = false,
                gyroRawDeg = 312.5,
                compassValid = true,
                currentOffsetDeg = null
            )
        )
    }

    @Test
    fun `日志说明含两个来源的角度`() {
        val d = OneTapAlign.decide(
            isGyroMode = true,
            gyroRawDeg = 312.5,
            compassAzimuthDeg = 118.4,
            compassValid = true,
            currentOffsetDeg = null,
            compensationDeg = 0.0
        )
        // 现场事后复盘靠这句：磁真北与陀螺原始都要出现，否则算不出偏移对不对
        assertTrue(d.note, d.note.contains("118.4"))
        assertTrue(d.note, d.note.contains("312.5"))
        assertTrue(d.note, d.note.contains("+165.9"))
    }
}
