package com.example.xiaofucamera.core.label

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 标注模板分词与渲染（r53）。
 *
 * 期望值一律用**字面量**（不引用被测常量/被测函数），否则把实现改坏也照样绿。
 */
class LabelTemplateTest {

    @Test
    fun singleFieldIsExtractedAndRendered() {
        val t = LabelTemplate.parse("{FID}")
        assertEquals(listOf("FID"), t.variables)
        assertEquals("7", t.render(mapOf("FID" to "7")))
    }

    @Test
    fun multipleFieldsKeepOrderAndLiterals() {
        val t = LabelTemplate.parse("{TBBH}-{XZQDM}")
        assertEquals(listOf("TBBH", "XZQDM"), t.variables)
        assertEquals("101-350102", t.render(mapOf("TBBH" to "101", "XZQDM" to "350102")))
    }

    @Test
    fun escapedBracesAreLiteralAndNotVariables() {
        val t = LabelTemplate.parse("{{FID}}")
        assertEquals(emptyList<String>(), t.variables)
        assertEquals("{FID}", t.render(mapOf("FID" to "7")))
    }

    @Test
    fun emptyTemplateRendersEmptyString() {
        val t = LabelTemplate.parse("")
        assertTrue(t.segments.isEmpty())
        assertEquals("", t.render(mapOf("FID" to "7")))
    }

    @Test
    fun unclosedBraceIsKeptLiterally() {
        val t = LabelTemplate.parse("{FID")
        assertEquals(emptyList<String>(), t.variables)
        assertEquals("{FID", t.render(mapOf("FID" to "7")))
    }

    @Test
    fun emptyBracesAreLiteralInsteadOfEmptyVariable() {
        val t = LabelTemplate.parse("{}")
        assertEquals(emptyList<String>(), t.variables)
        assertEquals("{}", t.render(emptyMap()))
    }

    @Test
    fun repeatedVariableIsListedOnceButRenderedEachTime() {
        val t = LabelTemplate.parse("{A}/{A}")
        assertEquals(listOf("A"), t.variables)
        assertEquals("5/5", t.render(mapOf("A" to "5")))
    }

    @Test
    fun missingFieldRendersAsEmptyInsteadOfPlaceholder() {
        val t = LabelTemplate.parse("[{MISSING}]")
        assertEquals("[]", t.render(emptyMap()))
    }
}
