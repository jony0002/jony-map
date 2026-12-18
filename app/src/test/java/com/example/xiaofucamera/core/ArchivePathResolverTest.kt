package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.SelectedSpot
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 拍照归档路径决策契约（v0.2.2 子项①：二分支收紧）。
 * - 有图斑上下文 → {layerBase}/{spotId}（由 spot 推导，与文件夹选择状态流解耦）；
 * - 无上下文 → 「直接拍照/」（手选目录分支已退役，v1 §95 条款作废）。
 */
class ArchivePathResolverTest {

    private val spot = SelectedSpot(
        packName = "林场",
        spotId = "1785",
        rawSpotId = "1785",
    )

    /** 1) 有图斑上下文：路径由 spot 推导为 {layerBase}/{spotId}。 */
    @Test
    fun withSpot_spotDerivedTwoLevelPath() {
        assertEquals("林场/1785", ArchivePathResolver.resolve(spot))
    }

    /** 2) 无上下文：一律落「直接拍照/」（原手选/残留防线全部退役）。 */
    @Test
    fun withoutSpot_alwaysDirectCaptureDir() {
        assertEquals("直接拍照", ArchivePathResolver.resolve(null))
    }

    /** 3) 直接拍照目录名是组间契约常量（与 PhotoMarkScanner.GROUP_DIRECT 同名）。 */
    @Test
    fun directCaptureDir_nameIsContract() {
        assertEquals("直接拍照", ArchivePathResolver.DIRECT_CAPTURE_DIR)
    }

    /** 4) 图斑路径 = packName/spotId 纯拼接（不读任何外部状态）。 */
    @Test
    fun withSpot_pathIsPureConcatenation() {
        assertEquals(
            "t1500/916",
            ArchivePathResolver.resolve(SelectedSpot(packName = "t1500", spotId = "916"))
        )
    }
}
