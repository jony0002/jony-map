package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** 坏库回退决策单测（块2a-2 §5.2：F-01 ~ F-03）。 */
class LayerCacheFallbackTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `F-01 错误码到动作矩阵`() {
        assertEquals(LayerCacheAction.CREATE, LayerCacheFallback.decide(LayerCacheErrorCode.MISSING))
        assertEquals(LayerCacheAction.DELETE_REBUILD, LayerCacheFallback.decide(LayerCacheErrorCode.CORRUPT))
        assertEquals(LayerCacheAction.DELETE_REBUILD, LayerCacheFallback.decide(LayerCacheErrorCode.SCHEMA_MISMATCH))
        assertEquals(LayerCacheAction.FALLBACK_BBOX, LayerCacheFallback.decide(LayerCacheErrorCode.RTREE_UNAVAILABLE))
        assertEquals(LayerCacheAction.DISABLE_CACHE, LayerCacheFallback.decide(LayerCacheErrorCode.RUNTIME_ERROR))
        assertEquals(LayerCacheAction.DISABLE_CACHE, LayerCacheFallback.decide(LayerCacheErrorCode.IO_ERROR))
        assertEquals(LayerCacheAction.EMPTY, LayerCacheFallback.decide(LayerCacheErrorCode.NO_DATA))
        assertEquals(LayerCacheErrorCode.IO_ERROR, LayerCacheFallback.classifyFailure(IOException("disk")))
        assertEquals(LayerCacheErrorCode.RUNTIME_ERROR, LayerCacheFallback.classifyFailure(IllegalStateException("x")))
    }

    @Test
    fun `F-02 删除目标仅允许缓存根下白名单文件 路径穿越被拒`() {
        val cacheRoot = tmp.newFolder("cache", "layers")
        val targets = LayerCacheFallback.deletionTargets(cacheRoot)
        assertEquals(listOf("layers.db", "layers.db-journal", "layers.db-wal", "layers.db-shm"), targets.map { it.name })
        assertTrue(targets.all { it.parentFile == cacheRoot })
        assertTrue(LayerCacheFallback.isCacheOwnedFile(cacheRoot, File(cacheRoot, "layers.db")))
        assertTrue(LayerCacheFallback.isCacheOwnedFile(cacheRoot, File(cacheRoot, "layers.db-journal")))
        assertFalse(LayerCacheFallback.isCacheOwnedFile(cacheRoot, File(cacheRoot, "other.db")))
        // 路径穿越 / 外部目录 / data 目录 → 一律拒绝
        assertFalse(LayerCacheFallback.isCacheOwnedFile(cacheRoot, File(cacheRoot, "../data/L/layers.db")))
        assertFalse(LayerCacheFallback.isCacheOwnedFile(cacheRoot, File(tmp.root, "layers.db")))
        val dataRoot = tmp.newFolder("data")
        assertFalse(LayerCacheFallback.isCacheOwnedFile(cacheRoot, File(dataRoot, "layers.db")))
    }

    @Test
    fun `F-03 回退只删缓存白名单文件 不碰其它文件与 data`() {
        val cacheRoot = tmp.newFolder("cache2")
        val dataRoot = tmp.newFolder("data2")
        val db = File(cacheRoot, "layers.db").apply { writeText("bad") }
        val journal = File(cacheRoot, "layers.db-journal").apply { writeText("j") }
        val other = File(cacheRoot, "keep.txt").apply { writeText("keep") }
        val dataFile = File(dataRoot, "L.shp").apply { writeBytes(ByteArray(8)) }

        val deleted = LayerCacheFallback.deleteCacheDbFiles(cacheRoot)
        assertEquals(listOf("layers.db", "layers.db-journal"), deleted)
        assertFalse(db.exists())
        assertFalse(journal.exists())
        assertTrue(other.exists())
        assertTrue(dataFile.exists())
        assertEquals(8, dataFile.length().toInt())
        // 全部错误码的动作都不产生任何针对 data/ 的动作（动作枚举仅 CREATE/DELETE_REBUILD/FALLBACK_BBOX/DISABLE_CACHE/EMPTY）
        val actions = LayerCacheErrorCode.values().map { LayerCacheFallback.decide(it) }.toSet()
        assertTrue(actions.all { it in LayerCacheAction.values() })
        assertFalse(actions.any { it.name.contains("DATA") && it != LayerCacheAction.EMPTY })
    }
}
