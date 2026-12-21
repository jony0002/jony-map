package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.layer.LayerCacheSchemaVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 缓存库 schema 常量核对（块2a-2 §3.2；SQL 真跑在模拟器/真机，这里钉字符串契约防漂移）。 */
class LayerCacheSchemaTest {

    @Test
    fun `S-01 schema 版本号与库文件名`() {
        assertEquals(1, LayerCacheSchema.VERSION)
        assertEquals(LayerCacheSchemaVersion, LayerCacheSchema.VERSION)
        assertEquals("layers.db", LayerCacheSchema.DB_NAME)
    }

    @Test
    fun `S-02 表与关键列齐全`() {
        assertEquals(setOf("layers", "fields", "features", "meta"), LayerCacheSchema.REQUIRED_TABLES)
        assertFalse("rtree 不在必需表集合（不可用时可降级）", "feature_rtree" in LayerCacheSchema.REQUIRED_TABLES)

        val layers = LayerCacheSchema.CREATE_LAYERS
        for (col in listOf(
            "dir_name", "display_name", "geometry_type", "shape_type", "feature_count",
            "crs", "crs_label", "origin", "name_field", "collectable", "block_reason",
            "files_json", "fingerprint", "indexed_at",
        )) {
            assertTrue("layers 缺列 $col", layers.contains(col))
        }
        val fields = LayerCacheSchema.CREATE_FIELDS
        for (col in listOf(
            "dir_name", "ordinal", "dbf_name", "display_name", "type", "length",
            "decimals", "options_json", "is_system",
        )) {
            assertTrue("fields 缺列 $col", fields.contains(col))
        }
        val features = LayerCacheSchema.CREATE_FEATURES
        for (col in listOf(
            "id", "dir_name", "fid", "minx", "miny", "maxx", "maxy", "rec_offset", "content_len",
        )) {
            assertTrue("features 缺列 $col", features.contains(col))
        }
        assertTrue(LayerCacheSchema.CREATE_RTREE.contains("USING rtree(id, minx, maxx, miny, maxy)"))
        assertTrue(LayerCacheSchema.CREATE_META.contains("k TEXT PRIMARY KEY"))
        assertTrue(LayerCacheSchema.CREATE_FEATURES.contains("UNIQUE (dir_name, fid)"))
        assertTrue(LayerCacheSchema.CREATE_FEATURES.contains("ON DELETE CASCADE"))
    }
}
