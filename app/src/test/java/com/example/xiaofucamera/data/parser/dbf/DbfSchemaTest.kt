package com.example.xiaofucamera.data.parser.dbf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * DBF 字段布局解释层（r57a 骨架）。
 *
 * 锁三件事，都是"接错就静默错位"的类型：
 * 1. **记录内偏移**：首字节是删除标记，第一个字段从 1 起；累加规则必须与
 *    [DbfReader] 的 `scanOnce` 一致，否则读出来的属性会整体错位一个字段；
 * 2. **类型归类**：'N'/'F' 都是数值、未知类型不丢；
 * 3. **ID 候选**：排除日期/逻辑/备忘与超长字段，短文本优先。
 */
class DbfSchemaTest {

    private fun field(
        name: String,
        type: Char,
        length: Int,
        decimals: Int = 0,
    ) = DbfField(name = name, type = type, length = length, decimalCount = decimals)

    private fun header(vararg fields: DbfField, recordCount: Int = 3): DbfHeader {
        val recordLength = 1 + fields.sumOf { it.length }
        return DbfHeader(
            version = 0x03,
            recordCount = recordCount,
            headerLength = 32 + 32 * fields.size + 1,
            recordLength = recordLength,
            ldid = 0x57,
            fields = fields.toList(),
        )
    }

    @Test
    fun offsetsStartAfterDeleteFlagAndAccumulate() {
        // 典型国土云属性表：FID 文本 10 + NAME 文本 32 + AREA 数值 18 位 3 小数 + 日期 8
        val h = header(
            field("FID", 'C', 10),
            field("NAME", 'C', 32),
            field("AREA", 'N', 18, 3),
            field("RQ", 'D', 8),
        )
        val schema = DbfSchema.of(h)

        assertEquals(1, schema.fields[0].offsetInRecord)
        assertEquals(11, schema.fields[1].offsetInRecord)   // 1 + 10
        assertEquals(43, schema.fields[2].offsetInRecord)   // 1 + 10 + 32
        assertEquals(61, schema.fields[3].offsetInRecord)   // 1 + 10 + 32 + 18
        assertEquals(h.recordLength, schema.declaredRecordLength())
        assertTrue(schema.isConsistent())
    }

    @Test
    fun offsetMatchesReaderSlicing() {
        // 与 DbfReader.scanOnce 的切片口径对拍：字段 i 的值 = record[offset, offset+length)
        val h = header(field("A", 'C', 4), field("B", 'N', 6), field("C", 'C', 2))
        val schema = DbfSchema.of(h)
        val record = " xxxx 12345zz".toByteArray(Charsets.US_ASCII)
        // 记录首字节是删除标记 ' '，字段 A='xxxx'、B=' 12345'、C='zz'
        for (f in schema.fields) {
            val slice = String(record, f.offsetInRecord, f.length, Charsets.US_ASCII)
            when (f.name) {
                "A" -> assertEquals("xxxx", slice)
                "B" -> assertEquals(" 12345", slice)
                "C" -> assertEquals("zz", slice)
            }
        }
    }

    @Test
    fun kindsMapTypesAndUnknownIsKept() {
        val schema = DbfSchema.of(
            header(
                field("T", 'C', 8),
                field("N", 'N', 10, 2),
                field("F", 'F', 12, 4),
                field("D", 'D', 8),
                field("L", 'L', 1),
                field("M", 'M', 10),
                field("X", 'Q', 4),
            )
        )
        val kinds = schema.fields.map { it.kind }
        assertEquals(
            listOf(
                FieldKind.TEXT, FieldKind.NUMBER, FieldKind.NUMBER, FieldKind.DATE,
                FieldKind.LOGICAL, FieldKind.MEMO, FieldKind.OTHER,
            ),
            kinds
        )
        // 未知类型不丢字段：schema 必须与头一一对应（丢字段会让属性页错位）
        assertEquals(7, schema.fields.size)
    }

    @Test
    fun idCandidatesExcludeNonTextAndOverlong() {
        val schema = DbfSchema.of(
            header(
                field("OBJECTID", 'N', 9),
                field("NAME", 'C', 16),
                field("LONGNAME", 'C', 80),   // > 64：备注/坐标串，做目录名会爆
                field("RQ", 'D', 8),
                field("FLAG", 'L', 1),
                field("MEMO", 'M', 10),
            )
        )
        val names = schema.idCandidates().map { it.name }
        assertEquals(listOf("OBJECTID", "NAME"), names)
        assertFalse("超长文本不该进候选", names.contains("LONGNAME"))
        assertFalse(names.contains("RQ"))
        assertFalse(names.contains("FLAG"))
        assertFalse(names.contains("MEMO"))
    }

    @Test
    fun idCandidatesPreferShortFieldsThenOriginalOrder() {
        // 短文本（≤20）优先；同为短字段时保持 DBF 原序（OBJECTID 在前就排前）
        val schema = DbfSchema.of(
            header(
                field("BIGNAME", 'C', 40),
                field("FID", 'N', 9),
                field("CODE", 'C', 12),
            )
        )
        assertEquals(listOf("FID", "CODE", "BIGNAME"), schema.idCandidates().map { it.name })
    }

    @Test
    fun indexOfIsCaseInsensitiveAndMissingIsMinusOne() {
        val schema = DbfSchema.of(header(field("FID", 'C', 10), field("Name", 'C', 20)))
        assertEquals(0, schema.indexOf("fid"))
        assertEquals(1, schema.indexOf("NAME"))
        assertEquals(-1, schema.indexOf("不存在"))
    }

    @Test
    fun decodedFieldsOverrideRawNames() {
        // 编码降级链解码后的字段名必须优先（GBK 字段名用 US_ASCII 直读会成乱码）
        val raw = header(field("????", 'C', 10))
        val decoded = listOf(DbfField(name = "图斑号", type = 'C', length = 10, decimalCount = 0))
        val schema = DbfSchema.of(raw, decoded)
        assertEquals("图斑号", schema.fields[0].name)
        assertEquals(0, schema.indexOf("图斑号"))
    }

    @Test
    fun inconsistentRecordLengthIsReported() {
        // 记录长度小于字段之和 = 头/描述符损坏；不抛异常，由调用方决定降级
        val bad = DbfHeader(
            version = 0x03, recordCount = 1, headerLength = 97,
            recordLength = 5, ldid = 0, fields = listOf(field("A", 'C', 10)),
        )
        val schema = DbfSchema.of(bad)
        assertFalse(schema.isConsistent())
        assertEquals(11, schema.declaredRecordLength())
    }
}
