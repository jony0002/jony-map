package com.example.xiaofucamera.core

import com.example.xiaofucamera.core.LayerRemovalRules.Disposition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 移除图层的磁盘处置规则（r54）。
 *
 * 这些用例是"防误删"的唯一守卫：任何一条判反了，都会变成
 * 「移除图层顺手删掉用户照片」。所以三条分支逐一钉死，且单独钉住
 * shouldDelete（它才是真正决定删不删的地方）。
 */
class LayerRemovalRulesTest {

    @Test
    fun missingDirectoryIsAbsent() {
        assertEquals(Disposition.ABSENT, LayerRemovalRules.decide(exists = false, fileCount = 0))
        // 目录不存在时 fileCount 是脏数据，仍然必须判 ABSENT
        assertEquals(Disposition.ABSENT, LayerRemovalRules.decide(exists = false, fileCount = 7))
    }

    @Test
    fun emptyDirectoryIsDeletable() {
        assertEquals(
            Disposition.DELETE_EMPTY,
            LayerRemovalRules.decide(exists = true, fileCount = 0)
        )
    }

    @Test
    fun directoryWithFilesIsKept() {
        assertEquals(
            Disposition.KEEP_HAS_CONTENT,
            LayerRemovalRules.decide(exists = true, fileCount = 1)
        )
        assertEquals(
            Disposition.KEEP_HAS_CONTENT,
            LayerRemovalRules.decide(exists = true, fileCount = 830)
        )
    }

    @Test
    fun negativeFileCountIsTreatedAsEmpty() {
        // walkTopDown 在不可读目录上可能给 0/-1 之类的脏值；锁住"负值也不许判成有内容"
        assertEquals(
            Disposition.DELETE_EMPTY,
            LayerRemovalRules.decide(exists = true, fileCount = -1)
        )
    }

    @Test
    fun nestedEmptySpotDirectoriesStillCountAsEmpty() {
        // 关键回归：归档结构是 {图层}/{图斑}/，父目录的子项永远非空。
        // 按"递归文件数"判时，只有空子目录的图层必须仍可删——否则清理永不生效。
        val fileCountInNestedEmptyDirs = 0
        assertEquals(
            Disposition.DELETE_EMPTY,
            LayerRemovalRules.decide(exists = true, fileCount = fileCountInNestedEmptyDirs)
        )
    }

    @Test
    fun onlyDeleteEmptyIsActuallyDeletable() {
        assertTrue(LayerRemovalRules.shouldDelete(Disposition.DELETE_EMPTY))
        assertFalse(LayerRemovalRules.shouldDelete(Disposition.KEEP_HAS_CONTENT))
        assertFalse(LayerRemovalRules.shouldDelete(Disposition.ABSENT))
    }

    @Test
    fun noNoticeWhenNothingWasKept() {
        assertNull(LayerRemovalRules.notice(Disposition.DELETE_EMPTY, Disposition.ABSENT))
        assertNull(LayerRemovalRules.notice(Disposition.ABSENT, Disposition.ABSENT))
        assertNull(LayerRemovalRules.notice(Disposition.ABSENT, Disposition.DELETE_EMPTY))
    }

    @Test
    fun noticeMentionsArchiveWhenArchiveWasKept() {
        val notice = LayerRemovalRules.notice(Disposition.KEEP_HAS_CONTENT, Disposition.ABSENT)
        assertTrue(notice != null && notice.contains("归档目录"))
    }

    @Test
    fun noticePrefersArchiveWhenBothWereKept() {
        // 两个都保留时只说归档目录（用户最关心照片），不啰嗦两句
        val notice = LayerRemovalRules.notice(
            Disposition.KEEP_HAS_CONTENT,
            Disposition.KEEP_HAS_CONTENT
        )
        assertTrue(notice != null && notice.contains("归档目录"))
    }

    @Test
    fun noticeMentionsSourceWhenOnlySourceWasKept() {
        val notice = LayerRemovalRules.notice(Disposition.DELETE_EMPTY, Disposition.KEEP_HAS_CONTENT)
        assertTrue(notice != null && notice.contains("导入源文件目录"))
    }
}
