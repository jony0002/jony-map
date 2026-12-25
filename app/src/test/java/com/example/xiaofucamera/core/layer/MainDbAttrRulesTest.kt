package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.data.store.DictEntryRow
import com.example.xiaofucamera.data.store.FeatureRow
import com.example.xiaofucamera.data.store.FieldDefRow
import com.example.xiaofucamera.data.store.LayerRow
import com.example.xiaofucamera.testsupport.FakeMainDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 阶段 3 G1 属性编辑规则单测（T-G1-01~14；纸面 §5.1）。
 *
 * 钉死：校验只调 [LayerFieldRules]（不写第二份正则）、必填判空在 MainDbAttrRules、
 * DICT 选项来自 dict 表 label（空字典不可编）、UTF-8 超长拒绝不截断、canonical 等值口径。
 */
class MainDbAttrRulesTest {

    private fun textField(length: Int = 254, name: String = "名称") =
        LayerFieldDef(displayName = name, type = LayerFieldType.TEXT, length = length)

    private fun intField(length: Int = 10, name: String = "数量") =
        LayerFieldDef(displayName = name, type = LayerFieldType.INTEGER, length = length, decimals = 0)

    private fun decField(length: Int = 10, decimals: Int = 2, name: String = "系数") =
        LayerFieldDef(displayName = name, type = LayerFieldType.DECIMAL, length = length, decimals = decimals)

    private fun dateField() = LayerFieldDef(displayName = "日期", type = LayerFieldType.DATE)

    private fun boolField() = LayerFieldDef(displayName = "标记", type = LayerFieldType.BOOLEAN)

    private fun row(
        fieldId: Long = 1,
        name: String = "NAME",
        type: String = "TEXT",
        length: Int? = null,
        required: Boolean = false,
        ord: Int = 0,
        dictId: Long? = null,
    ) = FieldDefRow(fieldId, name, null, type, length, required, null, ord, dictId)

    // ---- T-G1-01 非必填空值通过 ----

    @Test
    fun `T-G1-01 非必填空值通过_空串_空白_null`() {
        val f = textField()
        assertNull(MainDbAttrRules.validateEdit(f, "", required = false))
        assertNull(MainDbAttrRules.validateEdit(f, "   ", required = false))
        assertNull(MainDbAttrRules.validateEdit(f, null, required = false))
    }

    // ---- T-G1-02 必填空值拒绝 ----

    @Test
    fun `T-G1-02 必填空值拒绝_文案含字段名`() {
        val f = textField(name = "备注")
        assertEquals(
            "「备注」为必填，不能为空",
            MainDbAttrRules.validateEdit(f, "", required = true),
        )
        assertEquals(
            "「备注」为必填，不能为空",
            MainDbAttrRules.validateEdit(f, "  ", required = true),
        )
        assertEquals(
            "「备注」为必填，不能为空",
            MainDbAttrRules.validateEdit(f, null, required = true),
        )
        // 非空通过
        assertNull(MainDbAttrRules.validateEdit(f, "x", required = true))
    }

    // ---- T-G1-03 TEXT UTF-8 字节边界（拒绝不截断） ----

    @Test
    fun `T-G1-03 TEXT UTF-8 字节边界_超长拒绝不截断`() {
        val f = textField(length = 254)
        val ok254 = "a".repeat(254)
        assertNull(MainDbAttrRules.validateEdit(f, ok254, required = false))
        val over = "中".repeat(85) // 85 × 3 = 255 字节 > 254
        val err = MainDbAttrRules.validateEdit(f, over, required = false)
        assertNotNull(err)
        assertTrue("原文案透传含「不自动截断」：$err", err!!.contains("不自动截断"))
        assertTrue(err.contains("254"))
        assertTrue(err.contains("255"))
        // 不截断：输入值本身不被改短（规则纯函数，值原样留在调用方）
        assertEquals(85, over.length)
        assertEquals(255, LayerFieldRules.utf8ByteLength(over))
    }

    // ---- T-G1-04 DICT 选项与超字节 ----

    @Test
    fun `T-G1-04 DICT 值须在选项内_超字节拒绝`() {
        val f = LayerFieldDef(
            displayName = "地类",
            type = LayerFieldType.DICT,
            length = 254,
            options = listOf("乔木", "灌木"),
        )
        assertNull(MainDbAttrRules.validateEdit(f, "乔木", required = false))
        val notIn = MainDbAttrRules.validateEdit(f, "草地", required = false)
        assertNotNull(notIn)
        assertTrue(notIn!!.contains("不在字典选项中"))
        // 超字节：DICT 同样按 UTF-8 字节拒绝
        val short = LayerFieldDef(
            displayName = "地类",
            type = LayerFieldType.DICT,
            length = 3,
            options = listOf("乔木"),
        )
        val tooLong = MainDbAttrRules.validateEdit(short, "乔木", required = false)
        assertNotNull(tooLong)
        assertTrue(tooLong!!.contains("不自动截断"))
    }

    // ---- T-G1-05 INTEGER ----

    @Test
    fun `T-G1-05 INTEGER_合法非法位数与溢出`() {
        val f = intField(length = 5)
        assertNull(MainDbAttrRules.validateEdit(f, "12", required = false))
        assertNull(MainDbAttrRules.validateEdit(f, "-3", required = false))
        assertTrue(MainDbAttrRules.validateEdit(f, "1.2", required = false)!!.contains("须为整数"))
        assertTrue(MainDbAttrRules.validateEdit(f, "abc", required = false)!!.contains("须为整数"))
        assertTrue(MainDbAttrRules.validateEdit(f, "123456", required = false)!!.contains("整数位数超过 5 位"))
        // 溢出 Long（位数足够时才走到溢出分支）
        val wide = intField(length = 25)
        assertTrue(MainDbAttrRules.validateEdit(wide, "99999999999999999999", required = false)!!.contains("整数超出范围"))
    }

    // ---- T-G1-06 DECIMAL ----

    @Test
    fun `T-G1-06 DECIMAL_小数位与总长`() {
        val f = decField(length = 6, decimals = 2)
        assertNull(MainDbAttrRules.validateEdit(f, "12.34", required = false))
        assertNull(MainDbAttrRules.validateEdit(f, "-3.5", required = false))
        assertTrue(MainDbAttrRules.validateEdit(f, "12.345", required = false)!!.contains("小数位超过 2 位"))
        assertTrue(MainDbAttrRules.validateEdit(f, "1234.56", required = false)!!.contains("数值长度超过 6 位"))
        assertTrue(MainDbAttrRules.validateEdit(f, "abc", required = false)!!.contains("须为小数"))
    }

    // ---- T-G1-07 DATE ----

    @Test
    fun `T-G1-07 DATE_严格 yyyy-MM-dd 且真实存在`() {
        val f = dateField()
        assertNull(MainDbAttrRules.validateEdit(f, "2026-02-28", required = false))
        assertNull(MainDbAttrRules.validateEdit(f, "2024-02-29", required = false))
        for (bad in listOf("2026-02-30", "2026-2-3", "2026/01/01", "20260228")) {
            val err = MainDbAttrRules.validateEdit(f, bad, required = false)
            assertNotNull("应拒绝：$bad", err)
            assertTrue(err!!.contains("yyyy-MM-dd"))
        }
    }

    // ---- T-G1-08 BOOLEAN ----

    @Test
    fun `T-G1-08 BOOLEAN_仅 T F true false`() {
        val f = boolField()
        for (ok in listOf("T", "F", "true", "false")) {
            assertNull("应通过：$ok", MainDbAttrRules.validateEdit(f, ok, required = false))
        }
        for (bad in listOf("X", "1")) {
            val err = MainDbAttrRules.validateEdit(f, bad, required = false)
            assertNotNull("应拒绝：$bad", err)
            assertTrue(err!!.contains("T / F"))
        }
    }

    // ---- T-G1-09 toLayerFieldDef ----

    @Test
    fun `T-G1-09 toLayerFieldDef_类型长度默认值映射_未知类型 null`() {
        val mapped = MainDbAttrRules.toLayerFieldDef(
            row(fieldId = 7, name = "面积", type = "INTEGER", length = null, required = true),
            dictLabels = null,
        )
        assertNotNull(mapped)
        assertEquals("面积", mapped!!.displayName)
        assertEquals(LayerFieldType.INTEGER, mapped.type)
        assertEquals(LayerFieldType.INTEGER.defaultLength, mapped.length)
        assertEquals(LayerFieldType.INTEGER.defaultDecimals, mapped.decimals)
        assertEquals(10, mapped.length)

        val text = MainDbAttrRules.toLayerFieldDef(row(name = "NAME", type = "TEXT", length = 50), null)
        assertEquals(50, text!!.length)

        // 小写类型也识别（fromName 忽略大小写）
        assertEquals(
            LayerFieldType.DATE,
            MainDbAttrRules.toLayerFieldDef(row(type = "date"), null)!!.type,
        )

        // 未知类型 → null（不可编）
        assertNull(MainDbAttrRules.toLayerFieldDef(row(type = "GEOMETRY"), null))
    }

    // ---- T-G1-10 toLayerFieldDef DICT 选项按 ord ----

    @Test
    fun `T-G1-10 toLayerFieldDef DICT 选项取 dict 表 label 按 ord`() {
        val db = FakeMainDb()
        db.registerDict(
            100L,
            listOf(
                DictEntryRow(100L, "02", "乔木", ord = 2),
                DictEntryRow(100L, "01", "灌木", ord = 1),
                DictEntryRow(100L, "00", "草地", ord = 0),
            ),
        )
        val labels = db.listDict(100L).map { it.label }
        assertEquals(listOf("草地", "灌木", "乔木"), labels)
        val f = MainDbAttrRules.toLayerFieldDef(
            row(name = "地类", type = "DICT", dictId = 100L),
            labels,
        )
        assertEquals(listOf("草地", "灌木", "乔木"), f!!.options)
        assertEquals(LayerFieldType.DICT, f.type)
        // 空字典 → 空列表（不凭空造选项）
        val empty = MainDbAttrRules.toLayerFieldDef(row(name = "地类", type = "DICT", dictId = 100L), null)
        assertTrue(empty!!.options.isEmpty())
        // 非 DICT 字段不透传选项
        val text = MainDbAttrRules.toLayerFieldDef(row(name = "NAME", type = "TEXT"), listOf("x"))
        assertTrue(text!!.options.isEmpty())
    }

    // ---- T-G1-11 fieldReadOnlyReason ----

    @Test
    fun `T-G1-11 fieldReadOnlyReason_层只读_未知类型_DICT 无选项`() {
        val textRow = row(name = "NAME", type = "TEXT")
        // 层不可编 → 透传层原因；null 原因用「只读」兜底
        assertEquals(
            MapCollectRules.HINT_MAINDB_NOT_4490,
            MainDbAttrRules.fieldReadOnlyReason(textRow, false, MapCollectRules.HINT_MAINDB_NOT_4490),
        )
        assertEquals("只读", MainDbAttrRules.fieldReadOnlyReason(textRow, false, null))
        // 未知类型
        assertEquals(
            MainDbAttrRules.HINT_FIELD_TYPE_UNSUPPORTED,
            MainDbAttrRules.fieldReadOnlyReason(row(type = "FOO"), true, null),
        )
        // DICT：dictId 空 / 无条目 → 缺失；有 label → 可编
        val dictRow = row(name = "地类", type = "DICT", dictId = null)
        assertEquals(
            MainDbAttrRules.HINT_DICT_OPTIONS_MISSING,
            MainDbAttrRules.fieldReadOnlyReason(dictRow, true, null, emptyList()),
        )
        assertEquals(
            MainDbAttrRules.HINT_DICT_OPTIONS_MISSING,
            MainDbAttrRules.fieldReadOnlyReason(dictRow.copy(dictId = 100L), true, null, emptyList()),
        )
        assertNull(
            MainDbAttrRules.fieldReadOnlyReason(dictRow.copy(dictId = 100L), true, null, listOf("乔木")),
        )
        // 普通可编字段
        assertNull(MainDbAttrRules.fieldReadOnlyReason(textRow, true, null))
    }

    // ---- T-G1-12 canonical ----

    @Test
    fun `T-G1-12 canonical_数值等价与空值归一`() {
        val dec = decField()
        assertEquals(MainDbAttrRules.canonical(dec, "12.30"), MainDbAttrRules.canonical(dec, "12.3"))
        assertEquals(MainDbAttrRules.canonical(dec, "12"), MainDbAttrRules.canonical(dec, "12.0"))
        assertEquals("12.3", MainDbAttrRules.canonical(dec, "12.30"))
        assertEquals("12", MainDbAttrRules.canonical(dec, "12.00"))
        assertEquals("-3.5", MainDbAttrRules.canonical(dec, "-3.50"))

        val int = intField()
        assertEquals("7", MainDbAttrRules.canonical(int, "007"))
        assertEquals(MainDbAttrRules.canonical(int, "007"), MainDbAttrRules.canonical(int, "7"))

        // 空串/null 一律 null
        assertNull(MainDbAttrRules.canonical(dec, ""))
        assertNull(MainDbAttrRules.canonical(dec, null))
        assertNull(MainDbAttrRules.canonical(int, null))

        // TEXT 原样（不 trim、不改写）
        val text = textField()
        assertEquals("abc ", MainDbAttrRules.canonical(text, "abc "))
        assertEquals("  ", MainDbAttrRules.canonical(text, "  "))
        assertEquals("原样", MainDbAttrRules.canonical(text, "原样"))
    }

    // ---- T-G1-13 空值归一 ----

    @Test
    fun `T-G1-13 空值归一_必填拒_非必填写 null`() {
        val f = textField()
        // 必填 + 空 → 拒
        assertNotNull(MainDbAttrRules.validateEdit(f, "   ", required = true))
        // 非必填 + 空 → 通过，且归一为 null（typedValue=null）
        assertNull(MainDbAttrRules.validateEdit(f, "   ", required = false))
        assertNull(MainDbAttrRules.normalizeInput("   "))
        assertNull(MainDbAttrRules.normalizeInput(""))
        assertNull(MainDbAttrRules.normalizeInput(null))
        // 非空原样（G1-01 甲：不静默 trim）
        assertEquals("  a  ", MainDbAttrRules.normalizeInput("  a  "))
        assertNull(MainDbAttrRules.canonical(f, MainDbAttrRules.normalizeInput("   ")))
    }

    // ---- T-G1-13b buildEditModel（读取模型，T-G1-33 复用） ----

    @Test
    fun `T-G1-13b buildEditModel_字段顺序取值与只读原因`() {
        val layer = LayerRow(5, "小班", "POLYGON", 4490, "NAME", "t", "import")
        val defs = listOf(
            row(fieldId = 1, name = "NAME", type = "TEXT", ord = 0),
            row(fieldId = 2, name = "地类", type = "DICT", ord = 1, dictId = 100L),
            row(fieldId = 3, name = "怪字段", type = "FOO", ord = 2),
        )
        val feature = FeatureRow(1, 9, ByteArray(0), mapOf(1L to "乔木", 2L to "灌木"))
        val model = MainDbAttrRules.buildEditModel(layer, defs, feature, rev = 3, dictProvider = { listOf("灌木", "乔木") })
        assertEquals("小班", model.layerName)
        assertEquals(5L, model.layerId)
        assertEquals(9L, model.jonyid)
        assertEquals(3L, model.rev)
        assertEquals("NAME", model.nameField)
        assertEquals("乔木", model.nameValue)
        assertTrue(model.editable)
        assertNull(model.blockReason)
        assertEquals(listOf("NAME", "地类", "怪字段"), model.fields.map { it.name })
        assertTrue(model.fields[0].editable)
        assertEquals("乔木", model.fields[0].value)
        assertEquals(listOf("灌木", "乔木"), model.fields[1].options)
        assertEquals("DICT", model.fields[1].fieldType)
        assertFalse(model.fields[2].editable)
        assertEquals(MainDbAttrRules.HINT_FIELD_TYPE_UNSUPPORTED, model.fields[2].readOnlyReason)

        // 只读层：整层不可编，字段带层原因
        val ro = MainDbAttrRules.buildEditModel(
            layer.copy(srid = 4326), defs, feature, rev = 1, dictProvider = { emptyList() }
        )
        assertFalse(ro.editable)
        assertEquals(MapCollectRules.HINT_MAINDB_NOT_4490, ro.blockReason)
        assertTrue(ro.fields.all { !it.editable && it.readOnlyReason == MapCollectRules.HINT_MAINDB_NOT_4490 })
    }

    // ---- T-G1-14 只调 LayerFieldRules，不写第二份实现 ----

    @Test
    fun `T-G1-14 校验只调 LayerFieldRules_不复制正则实现`() {
        val src = readRepo("core/layer/MainDbAttrRules.kt")
        val code = src.lineSequence().map { it.substringBefore("//") }.joinToString("\n")
        assertTrue("必须调用 LayerFieldRules.validateValue", code.contains("LayerFieldRules.validateValue("))
        assertFalse("不得自写第二份校验（正则）", code.contains("Regex("))
        assertFalse("不得复制日期正则", code.contains("\\d{4}-\\d{2}-\\d{2}"))
        assertFalse("不得自定义 validateValue", code.contains("fun validateValue("))
        assertFalse("不得自定义 isValidIsoDate", code.contains("fun isValidIsoDate("))
        // 必填判空只在本对象（LayerFieldRules.validateValue 不查 required）
        assertTrue(code.contains("requiredMessage"))
    }

    private fun readRepo(rel: String): String {
        val candidates = listOf("src/main/java/com/example/xiaofucamera/$rel", "app/src/main/java/com/example/xiaofucamera/$rel")
        val f = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("源文件不在预期位置：$rel（cwd=${File(".").absolutePath}）")
        return f.readText()
    }
}
