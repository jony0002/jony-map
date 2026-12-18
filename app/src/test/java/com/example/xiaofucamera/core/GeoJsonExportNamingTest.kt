package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 块1（R2 拍板 1）：导出文件名规则单测。
 * 对应执行单 §10 / 纸面 N-01~N-08。
 */
class GeoJsonExportNamingTest {

    // N-01：普通图层名 → <name>.geojson
    @Test
    fun n01_plainLayerName() {
        assertEquals("test1.geojson", GeoJsonExportNaming.suggestedName("test1"))
        assertEquals("小班边界.geojson", GeoJsonExportNaming.suggestedName("小班边界"))
    }

    // N-02：非法字符替换为下划线（Windows/SAF 通用）
    @Test
    fun n02_illegalCharsReplaced() {
        assertEquals("a_b.geojson", GeoJsonExportNaming.suggestedName("a/b"))
        assertEquals("a_b_c.geojson", GeoJsonExportNaming.suggestedName("a\\b:c"))
        assertEquals("x_y.geojson", GeoJsonExportNaming.suggestedName("x*y"))
    }

    // N-03：已有 .geojson / .json 后缀不重复叠加
    @Test
    fun n03_existingSuffixNotDuplicated() {
        assertEquals("x.geojson", GeoJsonExportNaming.suggestedName("x.geojson"))
        assertEquals("x.geojson", GeoJsonExportNaming.suggestedName("x.GEOJSON"))
        assertEquals("x.geojson", GeoJsonExportNaming.suggestedName("x.json"))
        assertEquals("x.geojson", GeoJsonExportNaming.suggestedName("x.geojson.json"))
    }

    // N-04：空名 / 空白 / 纯非法字符 → 兜底 layer.geojson
    @Test
    fun n04_blankFallback() {
        assertEquals("layer.geojson", GeoJsonExportNaming.suggestedName(""))
        assertEquals("layer.geojson", GeoJsonExportNaming.suggestedName("   "))
        assertEquals("layer.geojson", GeoJsonExportNaming.suggestedName("..."))
        assertEquals("layer.geojson", GeoJsonExportNaming.suggestedName("///"))
    }

    // N-05：首尾空格与尾部点号被裁剪
    @Test
    fun n05_trimSpacesAndDots() {
        assertEquals("abc.geojson", GeoJsonExportNaming.suggestedName("  abc  "))
        assertEquals("abc.geojson", GeoJsonExportNaming.suggestedName("abc."))
    }

    // N-06：系统追加 .json 判定
    @Test
    fun n06_duplicateSuffixDetection() {
        val requested = GeoJsonExportNaming.suggestedName("test1")
        assertTrue(GeoJsonExportNaming.isDuplicateJsonSuffix("test1.geojson.json", requested))
        assertTrue(GeoJsonExportNaming.isDuplicateJsonSuffix("TEST1.GEOJSON.JSON", requested))
        assertFalse(GeoJsonExportNaming.isDuplicateJsonSuffix("test1.geojson", requested))
        assertFalse(GeoJsonExportNaming.isDuplicateJsonSuffix("test1.json", requested))
    }

    // N-07：去重后名字
    @Test
    fun n07_dedupedName() {
        assertEquals("test1.geojson", GeoJsonExportNaming.dedupedName("test1.geojson.json"))
        assertEquals("小班.geojson", GeoJsonExportNaming.dedupedName("小班.GEOJSON.JSON"))
        // 非重复后缀原样返回（不误改用户/系统另起的名字）
        assertEquals("test1.geojson", GeoJsonExportNaming.dedupedName("test1.geojson"))
        assertEquals("other.json", GeoJsonExportNaming.dedupedName("other.json"))
    }

    // N-08：MIME 常量为 RFC 7946 类型，扩展名带点
    @Test
    fun n08_constants() {
        assertEquals("application/geo+json", GeoJsonExportNaming.MIME_TYPE)
        assertEquals(".geojson", GeoJsonExportNaming.EXTENSION)
    }
}
