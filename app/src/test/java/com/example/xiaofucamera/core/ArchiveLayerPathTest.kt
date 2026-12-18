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
            ArchiveLayerPath.layerOf("/storage/emulated/0/Documents/JonyMap/photos/test/97815/a.jpg")
        )
    }

    @Test
    fun directCaptureLayer() {
        assertEquals(
            ArchiveLayerPath.DIRECT_LAYER,
            ArchiveLayerPath.layerOf("/storage/emulated/0/Documents/JonyMap/photos/直接拍照/a.jpg")
        )
    }

    @Test
    fun layerNameWithExtensionAndDot() {
        // 导入清单里可能出现带扩展名的层基名（PhotoMarkLayerKeys 同口径）
        assertEquals(
            "t10.shp",
            ArchiveLayerPath.layerOf("/Documents/JonyMap/photos/t10.shp/916/a.jpg")
        )
    }

    @Test
    fun windowsSeparatorsAndNoSubDir() {
        assertEquals("林场", ArchiveLayerPath.layerOf("D:\\Documents\\JonyMap\\photos\\林场\\1\\a.jpg"))
        assertNull(ArchiveLayerPath.layerOf("D:\\Documents\\JonyMap\\photos\\a.jpg"))
    }

    @Test
    fun outsideArchiveRootReturnsNull() {
        assertNull(ArchiveLayerPath.layerOf("/storage/emulated/0/Pictures/其他/1/a.jpg"))
        // 旧根（DCIM/JonyMap）不再被识别为归档根
        assertNull(ArchiveLayerPath.layerOf("/storage/emulated/0/DCIM/JonyMap/test/97815/a.jpg"))
    }
}
