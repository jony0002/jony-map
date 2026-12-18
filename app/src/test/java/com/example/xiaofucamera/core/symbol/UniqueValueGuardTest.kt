package com.example.xiaofucamera.core.symbol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 唯一值守卫（r55c 立、r55d 放宽）。
 *
 * r55d 的口径：**只有行数超过 500 才拦**；64~500 之间先确认；"字段取值全不重复"
 * 从"禁用字段"降级为一句说明（[UniqueFieldCheck.everyValueUnique]）。
 * 判定有优先级（上限 → 单值 → 偏多），所以每条用例都顺带断言没有被别的分支抢走。
 */
class UniqueValueGuardTest {

    @Test
    fun normalFieldIsOk() {
        val check = UniqueValueGuard.evaluate(valueCount = 8, featureCount = 300, maxFrequency = 120)
        assertEquals(UniqueFieldVerdict.OK, check.verdict)
        assertTrue(check.canAddAll)
        assertFalse(check.needsConfirm)
        assertFalse(check.everyValueUnique)
    }

    @Test
    fun warnBoundaryIsExclusive() {
        // 边界：64 是允许的、不弹确认；65 才进 MANY（阈值写成 > 而不是 >= 才有这条）
        assertEquals(UniqueFieldVerdict.OK, UniqueValueGuard.evaluate(64, 10_000, 50).verdict)
        assertEquals(UniqueFieldVerdict.MANY, UniqueValueGuard.evaluate(65, 10_000, 50).verdict)
    }

    @Test
    fun manyValuesWarnsButStillAllows() {
        val check = UniqueValueGuard.evaluate(valueCount = 200, featureCount = 5_000, maxFrequency = 90)
        assertEquals(UniqueFieldVerdict.MANY, check.verdict)
        assertTrue("超过 64 只确认，不是禁用", check.canAddAll)
        assertTrue(check.needsConfirm)
    }

    @Test
    fun addAllBoundaryIsFiveHundred() {
        // r55d 新边界：500 放行（确认后加），501 拦截
        val atLimit = UniqueValueGuard.evaluate(valueCount = 500, featureCount = 5_000, maxFrequency = 10)
        assertEquals(UniqueFieldVerdict.MANY, atLimit.verdict)
        assertTrue("500 是允许的上限", atLimit.canAddAll)

        val overLimit = UniqueValueGuard.evaluate(valueCount = 501, featureCount = 5_000, maxFrequency = 10)
        assertEquals(UniqueFieldVerdict.TOO_MANY, overLimit.verdict)
        assertFalse("501 必须拦住", overLimit.canAddAll)
        assertFalse("拦截即拦截，不再走确认", overLimit.needsConfirm)
    }

    @Test
    fun everyUniqueFieldIsAllowedNow() {
        // r55d 核心改动：40 要素 / 40 个互不相同的取值，过去整条字段被禁用，
        // 现在按行数判（40 <= 64）直接放行，只是标出"全不重复"
        val check = UniqueValueGuard.evaluate(valueCount = 40, featureCount = 40, maxFrequency = 1)
        assertEquals(UniqueFieldVerdict.OK, check.verdict)
        assertTrue("全不重复不再禁用字段", check.canAddAll)
        assertTrue(check.everyValueUnique)
    }

    @Test
    fun everyUniqueButManyValuesNeedsConfirm() {
        // 300 个互不相同的取值：放行，但已过 64 行，要走确认
        val check = UniqueValueGuard.evaluate(valueCount = 300, featureCount = 300, maxFrequency = 1)
        assertEquals(UniqueFieldVerdict.MANY, check.verdict)
        assertTrue(check.canAddAll)
        assertTrue(check.needsConfirm)
        assertTrue(check.everyValueUnique)
    }

    @Test
    fun everyUniqueOverLimitIsStillBlocked() {
        // 优先级：600 行既"全不重复"又"超上限"，必须被上限拦住——
        // 否则把 everyValueUnique 当唯一判据就会放行到几万行
        val check = UniqueValueGuard.evaluate(valueCount = 600, featureCount = 600, maxFrequency = 1)
        assertEquals(UniqueFieldVerdict.TOO_MANY, check.verdict)
        assertFalse(check.canAddAll)
        assertTrue(check.everyValueUnique)
    }

    @Test
    fun repeatedValueKeepsFieldUsableEvenWhenCountMatches() {
        // r55c 真机踩到的判定缺陷：4 要素 / 4 个取值（A、B、C、C）不是"全不重复"。
        // 值数 == 要素数只是必要条件，必须再看最大频次。
        val check = UniqueValueGuard.evaluate(valueCount = 4, featureCount = 4, maxFrequency = 2)
        assertEquals(UniqueFieldVerdict.OK, check.verdict)
        assertTrue("有重复就说明分得了类，不能禁用字段", check.canAddAll)
        assertFalse(check.everyValueUnique)
    }

    @Test
    fun singleValueIsHintedNotBlocked() {
        val check = UniqueValueGuard.evaluate(valueCount = 1, featureCount = 40, maxFrequency = 40)
        assertEquals(UniqueFieldVerdict.SINGLE_VALUE, check.verdict)
        assertTrue(check.canAddAll)
    }

    @Test
    fun singleFeatureLayerIsJudgedAsSingleValue() {
        // 1 要素 1 值：行数是 1，按 r55d 的口径落在 SINGLE_VALUE（提示"只有 1 个取值"），
        // 但仍如实标出 everyValueUnique；能加，不拦
        val check = UniqueValueGuard.evaluate(1, 1, maxFrequency = 1)
        assertEquals(UniqueFieldVerdict.SINGLE_VALUE, check.verdict)
        assertTrue(check.canAddAll)
        assertTrue(check.everyValueUnique)
    }

    @Test
    fun emptyLayerIsNotBlocked() {
        // 0 要素 0 值：valueCount >= featureCount 也成立，但"没有要素"不等于"全不重复"，
        // 不能把导入失败的空图层判成不可分类
        val check = UniqueValueGuard.evaluate(0, 0, maxFrequency = 0)
        assertEquals(UniqueFieldVerdict.SINGLE_VALUE, check.verdict)
        assertTrue(check.canAddAll)
        assertFalse(check.everyValueUnique)
    }

    @Test
    fun unknownFrequencyFailsOpenInsteadOfBlocking() {
        // 忘了传 maxFrequency 的默认值只能"不判全不重复"：少一句说明可以接受，
        // 误判成别的东西（禁用字段 / 强制确认）不可接受
        val check = UniqueValueGuard.evaluate(valueCount = 5, featureCount = 5)
        assertEquals(UniqueFieldVerdict.OK, check.verdict)
        assertFalse(check.everyValueUnique)
        assertTrue(check.canAddAll)
    }

    @Test
    fun thresholdsAreTheOnlySource() {
        // 阈值只此一处：UI 文案与判定共用两个常量，避免"文案说 64、代码判 50"
        assertEquals(64, UniqueValueGuard.WARN_VALUES)
        assertEquals(500, UniqueValueGuard.MAX_VALUES)
    }
}
