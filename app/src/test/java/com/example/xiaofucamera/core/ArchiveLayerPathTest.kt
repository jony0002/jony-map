package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.2.2 追加批次第 5 件：照片归档页图层归属（路径推导，覆盖未定位照片）。 */
class ArchiveLayerPathTest {

    @Test
    fun layerFromSpotArchivePath() {
        assertEquals(
            "test",
            ArchiveLayerPath.layerOf("/storage/emulated/0/DCIM/JonyMap/test/97815/a.jpg")
        )
    }

    @Test
    fun directCaptureLayer() {
        assertEquals(
            ArchiveLayerPath.DIRECT_LAYER,
            ArchiveLayerPath.layerOf("/storage/emulated/0/DCIM/JonyMap/直接拍照/a.jpg")
        )
    }

    @Test
    fun layerNameWithExtensionAndDot() {
        // 导入清单里可能出现带扩展名的层基名（PhotoMarkLayerKeys 同口径）
        assertEquals(
            "t10.shp",
            ArchiveLayerPath.layerOf("/DCIM/JonyMap/t10.shp/916/a.jpg")
        )
    }

    @Test
    fun windowsSeparatorsAndNoSubDir() {
        assertEquals("林场", ArchiveLayerPath.layerOf("D:\\DCIM\\JonyMap\\林场\\1\\a.jpg"))
        assertNull(ArchiveLayerPath.layerOf("D:\\DCIM\\JonyMap\\a.jpg"))
    }

    @Test
    fun outsideArchiveRootReturnsNull() {
        assertNull(ArchiveLayerPath.layerOf("/storage/emulated/0/Pictures/其他/1/a.jpg"))
        // 非生效根（Documents/JonyMap）不再被识别为归档根（2026-12-21 回退后生效根=DCIM/JonyMap）
        assertNull(ArchiveLayerPath.layerOf("/storage/emulated/0/Documents/JonyMap/test/97815/a.jpg"))
    }
}
