package com.example.xiaofucamera.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 修复项 2（v0.2.2 / r22）：导入嗅探失败分诊文案。
 *
 * 现场成因（2026-11-26）：Mate 9 导入 t1500 只得到
 * 「无法识别的图层文件（支持 KML/KMZ/SHP/ZIP/SPOTPACK）」，
 * 无法区分「后缀在传输中丢了」「只发了 .dbf」「zip 里缺件」。
 * 这里锁定三类证据：实际后缀 / 包内件名 / 缺失件名。
 */
class ImportSniffDiagnosticsTest {

    // ---- 扩展名解析 ----

    @Test
    fun `扩展名解析_大小写_无扩展名_多点_带目录`() {
        assertEquals("shp", ImportSniffDiagnostics.extensionOf("t1500.SHP"))
        assertEquals("zip", ImportSniffDiagnostics.extensionOf("a/b/t1500（mate9）.zip"))
        assertEquals("gz", ImportSniffDiagnostics.extensionOf("t1500.tar.gz"))
        assertEquals("无扩展名返回空串", "", ImportSniffDiagnostics.extensionOf("t1500"))
        assertEquals("隐藏文件不算扩展名", "", ImportSniffDiagnostics.extensionOf(".gitignore"))
        assertEquals("尾点不算扩展名", "", ImportSniffDiagnostics.extensionOf("t1500."))
    }

    // ---- 不在白名单 ----

    @Test
    fun `不支持的扩展名_文案带实际后缀与文件名`() {
        val msg = ImportSniffDiagnostics.unsupportedMessage("t1500.dat")
        assertTrue(".dat 必须出现", msg.contains("「.dat」"))
        assertTrue("收到的文件名必须出现", msg.contains("t1500.dat"))
        assertTrue("必须给 zip 指引", msg.contains("zip"))
    }

    @Test
    fun `无扩展名_点名传输改名`() {
        val msg = ImportSniffDiagnostics.unsupportedMessage("t1500")
        assertTrue(msg.contains("没有扩展名"))
        assertTrue(msg.contains("t1500"))
    }

    @Test
    fun `附属文件_单独导入时点名指路`() {
        val msg = ImportSniffDiagnostics.sidecarMessage("DBF")
        assertTrue(msg.contains("「.dbf」"))
        assertTrue(msg.contains(".shp"))
    }

    // ---- zip 分诊 ----

    @Test
    fun `zip 无 shp_列出包内件名`() {
        val msg = ImportSniffDiagnostics.zipNoShpMessage(
            listOf("t1500.dbf", "t1500.shx", "t1500.prj")
        )
        assertTrue(msg.contains("没有 .shp"))
        assertTrue(msg.contains("t1500.dbf"))
        assertTrue(msg.contains("t1500.shx"))
        assertTrue(msg.contains("t1500.prj"))
    }

    @Test
    fun `zip 空包_明确说空`() {
        assertTrue(ImportSniffDiagnostics.zipNoShpMessage(emptyList()).contains("空"))
    }

    @Test
    fun `zip 件名过多_截断且给出总数`() {
        val many = (1..20).map { "f$it.txt" }
        val msg = ImportSniffDiagnostics.zipNoShpMessage(many)
        assertTrue("超出上限要截断展示", !msg.contains("f9.txt"))
        assertTrue("要给出总数", msg.contains("20 个文件"))
    }

    @Test
    fun `缺 shx_提示但不阻断`() {
        val note = ImportSniffDiagnostics.zipMissingPartsNote(
            listOf("t1500.shp", "t1500.dbf", "t1500.prj")
        )
        assertTrue(note != null && note.contains(".shx"))
        assertTrue("不能出现缺 dbf 的误报", note!!.contains(".dbf").not())
        assertTrue("说明不阻断", note.contains("本机可继续解析"))
    }

    @Test
    fun `缺 dbf_提示件名`() {
        val note = ImportSniffDiagnostics.zipMissingPartsNote(listOf("t1500.shp", "t1500.shx"))
        assertTrue(note != null && note.contains(".dbf"))
    }

    @Test
    fun `三件套齐全_无提示`() {
        assertNull(
            ImportSniffDiagnostics.zipMissingPartsNote(
                listOf("t1500.shp", "t1500.shx", "t1500.dbf")
            )
        )
    }

    @Test
    fun `无 shp 时缺件函数不越界`() {
        assertNull(ImportSniffDiagnostics.zipMissingPartsNote(listOf("a.kml")))
        assertNull(ImportSniffDiagnostics.zipMissingPartsNote(emptyList()))
    }

    @Test
    fun `子目录条目也能配对缺件`() {
        assertNull(
            ImportSniffDiagnostics.zipMissingPartsNote(
                listOf("out/t9.shp", "out/t9.shx", "out/t9.dbf")
            )
        )
    }

    // ---- 解析失败 ----

    @Test
    fun `KML 解析失败文案区分类型`() {
        assertTrue(ImportSniffDiagnostics.parseFailureMessage("t.kml").contains("KML 解析失败"))
        assertTrue(ImportSniffDiagnostics.parseFailureMessage("t.kmz").contains("KMZ 解析失败"))
        assertTrue(
            ImportSniffDiagnostics.parseFailureMessage("t.spotpack").contains("任务包解析失败")
        )
    }

    @Test
    fun `压缩包打不开_文案带原因`() {
        val msg = ImportSniffDiagnostics.zipUnreadableMessage("Unexpected end of ZLIB input stream")
        assertTrue(msg.contains("无法读取"))
        assertTrue(msg.contains("Unexpected end of ZLIB input stream"))
    }

    // ---- 修复项 1 的用户可见文案 ----

    @Test
    fun `降级文案_原字段与实际字段都点名`() {
        val msg = ImportSniffDiagnostics.idFieldFallbackNote("NAME", "OBJECTID_1")
        assertEquals("原 ID 字段 NAME 不存在于本图层，已改用 OBJECTID_1", msg)
    }
}
