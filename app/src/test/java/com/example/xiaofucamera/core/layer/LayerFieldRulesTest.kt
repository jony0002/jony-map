package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图层字段/草稿/记录规则单测（块2a-1，F-01 ~ F-16；R4 拍板 B/C 与补条）。
 */
class LayerFieldRulesTest {

    private fun user(
        name: String,
        type: LayerFieldType = LayerFieldType.TEXT,
        length: Int = type.defaultLength,
        options: List<String> = emptyList(),
    ) = LayerFieldDef(
        displayName = name,
        type = type,
        length = length,
        decimals = type.defaultDecimals,
        options = options,
    )

    private fun draft(
        name: String = "测试层",
        type: FeatureType = FeatureType.POINT,
        users: List<LayerFieldDef> = emptyList(),
    ) = LayerDraft(name = name, geometryType = type, fields = LayerFieldRules.defaultFields() + users)

    // F-01 默认字段 [名称 TEXT system]，不强制用户字段
    @Test
    fun `F-01 默认字段仅系统名称_不强制用户字段`() {
        val fields = LayerFieldRules.defaultFields()
        assertEquals(1, fields.size)
        val name = fields.first()
        assertEquals("名称", name.displayName)
        assertEquals("NAME", name.dbfName)
        assertEquals(LayerFieldType.TEXT, name.type)
        assertEquals(254, name.length)
        assertEquals(0, name.decimals)
        assertTrue(name.system)
        val prepared = LayerFieldRules.prepareDraft(draft())
        assertEquals(1, prepared.fields.size)
        assertNull(LayerFieldRules.validateFields(prepared.fields))
    }

    // F-02 保留名拒绝（大小写不敏感）
    @Test
    fun `F-02 保留名拒绝`() {
        listOf("名称", "id", "ID", "Id", "fid", "FID", "geometry", "Geometry", " id ").forEach { raw ->
            assertNotNull("应拒绝保留名：$raw", LayerFieldRules.validateDisplayName(raw))
        }
        assertNull(LayerFieldRules.validateDisplayName("小班号"))
    }

    // F-03 空名/重复名/非法字符/超长拒绝
    @Test
    fun `F-03 字段名校验`() {
        assertEquals("字段名不能为空", LayerFieldRules.validateDisplayName("   "))
        assertNotNull(LayerFieldRules.validateDisplayName("a/b"))
        assertNotNull(LayerFieldRules.validateDisplayName("a:b"))
        assertNotNull(LayerFieldRules.validateDisplayName("a*b"))
        assertNotNull(LayerFieldRules.validateDisplayName("a?b"))
        assertNotNull(LayerFieldRules.validateDisplayName("a\"b"))
        assertNotNull(LayerFieldRules.validateDisplayName("a<b"))
        assertNotNull(LayerFieldRules.validateDisplayName("a>b"))
        assertNotNull(LayerFieldRules.validateDisplayName("a|b"))
        assertNotNull(LayerFieldRules.validateDisplayName("a\u0001b"))
        assertNotNull(LayerFieldRules.validateDisplayName("x".repeat(65)))
        assertNull(LayerFieldRules.validateDisplayName("x".repeat(64)))

        val dup = runCatching {
            LayerFieldRules.prepareDraft(draft(users = listOf(user("小班号"), user("小班号"))))
        }.exceptionOrNull()
        assertNotNull(dup)
        assertTrue(dup!!.message!!.contains("重复"))

        val dupCase = runCatching {
            LayerFieldRules.prepareDraft(draft(users = listOf(user("Code"), user("code"))))
        }.exceptionOrNull()
        assertNotNull(dupCase)
    }

    // F-04 类型 → DBF 映射（TEXT/DICT 默认 254 可配，其余固定）
    @Test
    fun `F-04 六类型到DBF映射`() {
        assertEquals('C', LayerFieldType.TEXT.dbfType)
        assertEquals(254, LayerFieldType.TEXT.defaultLength)
        assertEquals(0, LayerFieldType.TEXT.defaultDecimals)
        assertTrue(LayerFieldType.TEXT.lengthConfigurable)

        assertEquals('N', LayerFieldType.INTEGER.dbfType)
        assertEquals(10, LayerFieldType.INTEGER.defaultLength)
        assertEquals(0, LayerFieldType.INTEGER.defaultDecimals)

        assertEquals('N', LayerFieldType.DECIMAL.dbfType)
        assertEquals(19, LayerFieldType.DECIMAL.defaultLength)
        assertEquals(6, LayerFieldType.DECIMAL.defaultDecimals)

        assertEquals('D', LayerFieldType.DATE.dbfType)
        assertEquals(8, LayerFieldType.DATE.defaultLength)

        assertEquals('C', LayerFieldType.DICT.dbfType)
        assertEquals(254, LayerFieldType.DICT.defaultLength)
        assertTrue(LayerFieldType.DICT.supportsOptions)
        assertTrue(LayerFieldType.DICT.lengthConfigurable)

        assertEquals('L', LayerFieldType.BOOLEAN.dbfType)
        assertEquals(1, LayerFieldType.BOOLEAN.defaultLength)

        // 选择器默认五类（布尔可选不进选择器）
        assertEquals(5, LayerFieldType.pickerValues.size)
        assertFalse(LayerFieldType.BOOLEAN in LayerFieldType.pickerValues)

        // TEXT 可配长度 1..254；越界拒绝
        val ok = user("备注", LayerFieldType.TEXT, 50)
        assertNull(LayerFieldRules.validateField(ok))
        assertNotNull(LayerFieldRules.validateField(ok.copy(length = 0)))
        assertNotNull(LayerFieldRules.validateField(ok.copy(length = 255)))
        // 固定类型长度不可改
        assertNotNull(LayerFieldRules.validateField(user("数", LayerFieldType.INTEGER).copy(length = 8)))
        // 字典默认 254 也可配
        assertNull(LayerFieldRules.validateField(user("地类", LayerFieldType.DICT, 50, listOf("乔木林地"))))
    }

    // F-05 字典选项校验 + 值必须在选项内
    @Test
    fun `F-05 字典选项与值校验`() {
        val emptyOpts = user("地类", LayerFieldType.DICT, options = emptyList())
        assertNotNull(LayerFieldRules.validateOptions(emptyOpts))
        val dup = user("地类", LayerFieldType.DICT, options = listOf("乔木", "乔木"))
        assertNotNull(LayerFieldRules.validateOptions(dup))
        val blank = user("地类", LayerFieldType.DICT, options = listOf("乔木", " "))
        assertNotNull(LayerFieldRules.validateOptions(blank))
        val long = user("地类", LayerFieldType.DICT, options = listOf("x".repeat(65)))
        assertNotNull(LayerFieldRules.validateOptions(long))
        val tooMany = user("地类", LayerFieldType.DICT, options = (1..51).map { "项$it" })
        assertNotNull(LayerFieldRules.validateOptions(tooMany))
        val nonDict = user("文本", LayerFieldType.TEXT, options = listOf("a"))
        assertNotNull(LayerFieldRules.validateOptions(nonDict))

        val dict = user("地类", LayerFieldType.DICT, options = listOf("乔木林地", "灌木林地"))
        assertNull(LayerFieldRules.validateOptions(dict))
        assertNull(LayerFieldRules.validateValue(dict, "乔木林地"))
        assertNotNull(LayerFieldRules.validateValue(dict, "草地"))
        // 字典值按字节校验，超长拒绝
        val shortDict = dict.copy(length = 6) // 乔木林地 = 12 字节
        assertNotNull(LayerFieldRules.validateValue(shortDict, "乔木林地"))
    }

    // F-06 日期严格 yyyy-MM-dd
    @Test
    fun `F-06 日期严格校验`() {
        val date = user("调查日期", LayerFieldType.DATE)
        assertNull(LayerFieldRules.validateValue(date, "2026-12-18"))
        assertNull(LayerFieldRules.validateValue(date, "2024-02-29")) // 闰年
        assertNotNull(LayerFieldRules.validateValue(date, "2026-02-30"))
        assertNotNull(LayerFieldRules.validateValue(date, "2025-02-29"))
        assertNotNull(LayerFieldRules.validateValue(date, "2026/01/01"))
        assertNotNull(LayerFieldRules.validateValue(date, "2026-1-1"))
        assertNotNull(LayerFieldRules.validateValue(date, "20261218"))
    }

    // F-07 INTEGER/DECIMAL/TEXT/BOOLEAN 值校验（超长不静默截断）
    @Test
    fun `F-07 各类型值校验与超长拒绝`() {
        val text = user("名称2", LayerFieldType.TEXT, 4)
        assertNull(LayerFieldRules.validateValue(text, "abcd"))
        // "中" = 3 字节，2 个中文 = 6 字节 > 4 → 拒绝
        assertNotNull(LayerFieldRules.validateValue(text, "中文"))
        assertNotNull(LayerFieldRules.validateValue(text, "abcde"))
        assertTrue(LayerFieldRules.validateValue(text, "中文")!!.contains("不自动截断"))

        val integer = user("数量", LayerFieldType.INTEGER)
        assertNull(LayerFieldRules.validateValue(integer, "123"))
        assertNull(LayerFieldRules.validateValue(integer, "-123"))
        assertNotNull(LayerFieldRules.validateValue(integer, "12.3"))
        assertNotNull(LayerFieldRules.validateValue(integer, "abc"))
        assertNotNull(LayerFieldRules.validateValue(integer, "12345678901")) // 11 位 > 10

        val decimal = user("面积", LayerFieldType.DECIMAL)
        assertNull(LayerFieldRules.validateValue(decimal, "12.345678"))
        assertNotNull(LayerFieldRules.validateValue(decimal, "12.3456789")) // 7 位小数 > 6
        assertNotNull(LayerFieldRules.validateValue(decimal, "abc"))

        val bool = user("是否", LayerFieldType.BOOLEAN)
        assertNull(LayerFieldRules.validateValue(bool, "T"))
        assertNull(LayerFieldRules.validateValue(bool, "F"))
        assertNull(LayerFieldRules.validateValue(bool, "true"))
        assertNotNull(LayerFieldRules.validateValue(bool, "Y"))
    }

    // F-08 dbfName 生成：NAME + F001…，F999 后 G001；ASCII ≤10 字节；不重复
    @Test
    fun `F-08 dbfName生成规则`() {
        assertEquals("F001", LayerFieldRules.userDbfName(1))
        assertEquals("F999", LayerFieldRules.userDbfName(999))
        assertEquals("G001", LayerFieldRules.userDbfName(1000))
        val fields = LayerFieldRules.assignDbfNames(
            LayerFieldRules.defaultFields() + listOf(user("小班号"), user("面积", LayerFieldType.DECIMAL))
        )
        assertEquals(listOf("NAME", "F001", "F002"), fields.map { it.dbfName })
        fields.forEach { f ->
            assertTrue(f.dbfName.length <= 10)
            assertTrue(f.dbfName.all { it.code in 0x21..0x7E })
        }
        assertEquals(fields.map { it.dbfName }.distinct().size, fields.size)
    }

    // F-09 显示名中文不进入 dbfName（映射只在 sidecar）
    @Test
    fun `F-09 中文显示名不进DBF列名`() {
        val prepared = LayerFieldRules.prepareDraft(
            draft(users = listOf(user("小班号"), user("调查日期", LayerFieldType.DATE)))
        )
        assertEquals(listOf("名称", "小班号", "调查日期"), prepared.fields.map { it.displayName })
        assertEquals(listOf("NAME", "F001", "F002"), prepared.fields.map { it.dbfName })
        prepared.fields.forEach { f ->
            assertTrue(f.dbfName.none { it.code > 0x7F })
        }
    }

    // F-10 系统字段不可删/改类型/改名
    @Test
    fun `F-10 系统字段不可删改`() {
        val sys = LayerFieldRules.defaultFields().first()
        assertFalse(LayerFieldRules.canDeleteField(sys))
        assertFalse(LayerFieldRules.canRenameField(sys))
        assertFalse(LayerFieldRules.canChangeFieldType(sys, 0))
        val u = user("小班号")
        assertTrue(LayerFieldRules.canDeleteField(u))
        assertTrue(LayerFieldRules.canRenameField(u))
        // 系统字段改类型/改名/挪位/重复都拒绝
        assertNotNull(LayerFieldRules.validateFields(listOf(sys.copy(type = LayerFieldType.INTEGER))))
        assertNotNull(LayerFieldRules.validateFields(listOf(sys.copy(displayName = "别的"))))
        assertNotNull(LayerFieldRules.validateFields(listOf(u, sys.copy(dbfName = "NAME"))))
        assertNotNull(LayerFieldRules.validateFields(listOf(sys, sys.copy(dbfName = "NAME"))))
    }

    // F-11 有要素禁改类型；空层可改；字段表只读由 UI 用 featureCount 判
    @Test
    fun `F-11 有要素禁改字段类型`() {
        val u = user("小班号")
        assertTrue(LayerFieldRules.canChangeFieldType(u, 0))
        assertFalse(LayerFieldRules.canChangeFieldType(u, 1))
        assertFalse(LayerFieldRules.canChangeFieldType(LayerFieldRules.defaultFields().first(), 0))
    }

    // F-12 记录长度公式 1 + Σlength（六类型混合）
    @Test
    fun `F-12 记录长度与字段数上限`() {
        val fields = LayerFieldRules.assignDbfNames(
            LayerFieldRules.defaultFields() + listOf(
                user("文本", LayerFieldType.TEXT, 50),
                user("整数", LayerFieldType.INTEGER),
                user("小数", LayerFieldType.DECIMAL),
                user("日期", LayerFieldType.DATE),
                user("字典", LayerFieldType.DICT, 30, listOf("A")),
                user("布尔", LayerFieldType.BOOLEAN),
            )
        )
        val expected = 1 + 254 + 50 + 10 + 19 + 8 + 30 + 1
        assertEquals(expected, LayerFieldRules.recordLengthOf(fields))
        assertEquals(32 + 32 * fields.size + 1, LayerFieldRules.headerLengthOf(fields.size))
        assertNull(LayerFieldRules.validateFields(fields))

        // 字段数上限 255
        val tooMany = LayerFieldRules.assignDbfNames(
            LayerFieldRules.defaultFields() + (1..255).map { user("字段$it", LayerFieldType.BOOLEAN) }
        )
        assertEquals(256, tooMany.size)
        assertNotNull(LayerFieldRules.validateFields(tooMany))
    }

    // F-13 超长拒绝（不静默截断）；显式按字符边界截断不产生半个字符
    @Test
    fun `F-13 超长拒绝与显式字符边界截断`() {
        assertEquals(6, LayerFieldRules.utf8ByteLength("中文"))
        assertEquals(3, LayerFieldRules.utf8ByteLength("中"))
        assertEquals("中", LayerFieldRules.truncateUtf8AtCharBoundary("中文", 4))
        assertEquals("中", LayerFieldRules.truncateUtf8AtCharBoundary("中文", 3))
        assertEquals("", LayerFieldRules.truncateUtf8AtCharBoundary("中文", 2))
        assertEquals("abc", LayerFieldRules.truncateUtf8AtCharBoundary("abc", 10))

        val field = user("文本", LayerFieldType.TEXT, 5)
        assertNotNull(LayerFieldRules.validateValue(field, "中文")) // 6 > 5，拒绝而非截成"中"
        assertNull(LayerFieldRules.validateValue(field, "中a")) // 4 ≤ 5
    }

    // F-14 记录删除标记常量
    @Test
    fun `F-14 删除标记常量`() {
        assertEquals(0x20, LayerFieldRules.DELETE_FLAG_ACTIVE)
        assertEquals(0x2A, LayerFieldRules.DELETE_FLAG_DELETED)
    }

    // F-15 记录值编码：C 左对齐空格补 / N 右对齐空格补 / D YYYYMMDD / L T·F·?
    @Test
    fun `F-15 记录值编码布局`() {
        val sys = LayerFieldRules.defaultFields().first().copy(length = 3)
        val fields = LayerFieldRules.assignDbfNames(
            listOf(
                sys,
                user("文本", LayerFieldType.TEXT, 5),
                user("整数", LayerFieldType.INTEGER),
                user("小数", LayerFieldType.DECIMAL),
                user("日期", LayerFieldType.DATE),
                user("布尔", LayerFieldType.BOOLEAN),
            )
        )
        val record = LayerFieldRules.encodeRecord(
            fields,
            listOf("A", "中", "42", "3.14", "2026-12-18", "T"),
        )
        assertEquals(1 + 3 + 5 + 10 + 19 + 8 + 1, record.size)
        assertEquals(0x20.toByte(), record[0])
        assertEquals("A  ", String(record, 1, 3, Charsets.UTF_8))
        assertEquals("中", String(record, 4, 3, Charsets.UTF_8))
        assertEquals("  ", String(record, 7, 2, Charsets.UTF_8))
        val intCell = String(record, 9, 10, Charsets.US_ASCII)
        assertEquals(10, intCell.length)
        assertEquals("42", intCell.trim())
        assertTrue(intCell.startsWith(" "))
        val decCell = String(record, 19, 19, Charsets.US_ASCII)
        assertEquals(19, decCell.length)
        assertEquals("3.14", decCell.trim())
        assertTrue(decCell.startsWith(" "))
        assertEquals("20261218", String(record, 38, 8, Charsets.US_ASCII))
        assertEquals('T'.code.toByte(), record[46])

        // 空值：C/N/D 全空格，L 为 ?
        val empty = LayerFieldRules.encodeRecord(fields, listOf(null, null, null, null, null, null), deleted = true)
        assertEquals(0x2A.toByte(), empty[0])
        assertEquals("   ", String(empty, 1, 3, Charsets.UTF_8))
        assertEquals("     ", String(empty, 4, 5, Charsets.UTF_8))
        assertEquals(" ".repeat(10), String(empty, 9, 10, Charsets.US_ASCII))
        assertEquals(" ".repeat(19), String(empty, 19, 19, Charsets.US_ASCII))
        assertEquals("        ", String(empty, 38, 8, Charsets.US_ASCII))
        assertEquals('?'.code.toByte(), empty[46])

        // 超长值编码直接抛错（不静默截断）
        val err = runCatching {
            LayerFieldRules.encodeRecord(fields, listOf("A", "中文", "1", "1.5", "2026-12-18", "F"))
        }.exceptionOrNull()
        assertNotNull(err)
    }

    // F-16 字段顺序与 sidecar/DBF 描述符顺序一致
    @Test
    fun `F-16 字段顺序保持声明顺序`() {
        val prepared = LayerFieldRules.prepareDraft(
            draft(users = listOf(user("甲"), user("乙", LayerFieldType.INTEGER), user("丙", LayerFieldType.DATE)))
        )
        assertEquals(listOf("名称", "甲", "乙", "丙"), prepared.fields.map { it.displayName })
        assertEquals(listOf("NAME", "F001", "F002", "F003"), prepared.fields.map { it.dbfName })
    }

    // 草稿校验：名称/几何类型/字段表
    @Test
    fun `D-草稿校验_名称与几何类型`() {
        assertNotNull(runCatching { LayerFieldRules.prepareDraft(draft(name = " ")) }.exceptionOrNull())
        assertNotNull(runCatching { LayerFieldRules.prepareDraft(draft(name = "x".repeat(65))) }.exceptionOrNull())
        // 名称为空但字段合法 → 抛
        val blank = runCatching { LayerFieldRules.prepareDraft(draft(name = "")) }.exceptionOrNull()
        assertEquals("请输入图层名称", blank!!.message)
        // 草稿不含系统字段 → 拒绝
        val noSys = runCatching {
            LayerFieldRules.prepareDraft(LayerDraft("层", FeatureType.POINT, listOf(user("甲"))))
        }.exceptionOrNull()
        assertNotNull(noSys)
        assertTrue(noSys!!.message!!.contains("首个字段"))
    }
}
