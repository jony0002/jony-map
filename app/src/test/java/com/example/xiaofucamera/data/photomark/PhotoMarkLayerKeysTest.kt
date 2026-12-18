package com.example.xiaofucamera.data.photomark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 照片标记层偏好键规则（v0.2.2 子项②）。
 * 重点覆盖「层基名带扩展名/点号」与「名字里含 # 」两类真实归档目录名。
 */
class PhotoMarkLayerKeysTest {

    @Test
    fun keyOf_usesLayerNameVerbatim() {
        assertEquals("t10#loadPhotos", PhotoMarkLayerKeys.keyOf("t10", PhotoMarkLayerKeys.FIELD_LOAD_PHOTOS))
        assertEquals("t10#mapVisible", PhotoMarkLayerKeys.keyOf("t10", PhotoMarkLayerKeys.FIELD_MAP_VISIBLE))
    }

    /** 带扩展名的层名（PhotoMarkGroup.name 可能保留 .shp 基名）原样往返。 */
    @Test
    fun parseEntries_layerNameWithExtension() {
        val map = mapOf(
            "test.shp#loadPhotos" to true,
            "test.shp#mapVisible" to false,
            "林场.v2#loadPhotos" to true,
            "林场.v2#mapVisible" to true,
        )
        val parsed = PhotoMarkLayerKeys.parseEntries(map)
        assertEquals(
            PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = false),
            parsed["test.shp"]
        )
        assertEquals(
            PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = true),
            parsed["林场.v2"]
        )
    }

    /** 层名自身含 `#` 时按最后一个 `#` 切分，名字不被截断。 */
    @Test
    fun parseEntries_layerNameWithHash() {
        val parsed = PhotoMarkLayerKeys.parseEntries(mapOf("a#b#loadPhotos" to true))
        assertEquals(PhotoMarkLayerKeys.Flags(loadPhotos = true), parsed["a#b"])
        assertNull(parsed["a"])
    }

    /** 非法键/非布尔值/未知字段一律忽略（不产生半截条目）。 */
    @Test
    fun parseEntries_ignoresInvalidEntries() {
        val parsed = PhotoMarkLayerKeys.parseEntries(
            mapOf(
                "noSeparator" to true,
                "#loadPhotos" to true,
                "layer#unknownField" to true,
                "layer#loadPhotos" to "true", // 字符串不是布尔
            )
        )
        // 「layer」只有未知字段 → 无条目
        assertEquals(emptyMap<String, PhotoMarkLayerKeys.Flags>(), parsed)
    }

    /** 只落一个开关时，另一个开关保持默认 false（不因缺键变 true）。 */
    @Test
    fun parseEntries_partialKeyKeepsDefaults() {
        val parsed = PhotoMarkLayerKeys.parseEntries(mapOf("t1500#mapVisible" to true))
        assertEquals(PhotoMarkLayerKeys.Flags(loadPhotos = false, mapVisible = true), parsed["t1500"])
    }
}
