package com.example.xiaofucamera.data.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 存储位置裁决（T-D13，拍板=方案甲，decisions §2.24/§2.26）。 */
class StoragePolicyTest {

    private val extRoot = File("/storage/emulated/0")
    private val preferredRoot = File(extRoot, "JonyMap/data")
    private val fallbackRoot = File(extRoot, "Download/JonyMap/data")

    @Test
    fun `T-D13 A10 legacy 生效走根路径`() {
        val loc = StoragePolicy.resolve(29, manageGranted = false, legacyAccess = true, extRoot = extRoot)
        assertEquals(preferredRoot, loc.root)
        assertTrue(loc.preferred)
        assertFalse(loc.migrationPending)
    }

    @Test
    fun `T-D13 A10 legacy 失效且无 MANAGE 走 Download 兜底并提示迁移`() {
        val loc = StoragePolicy.resolve(29, manageGranted = false, legacyAccess = false, extRoot = extRoot)
        assertEquals(fallbackRoot, loc.root)
        assertFalse(loc.preferred)
        assertTrue(loc.migrationPending)
    }

    @Test
    fun `T-D13 A11 无 MANAGE 走 Download 兜底`() {
        val loc = StoragePolicy.resolve(30, manageGranted = false, legacyAccess = false, extRoot = extRoot)
        assertEquals(fallbackRoot, loc.root)
        assertTrue(loc.migrationPending)
    }

    @Test
    fun `T-D13 A11 授 MANAGE 翻盘走根路径`() {
        val loc = StoragePolicy.resolve(30, manageGranted = true, legacyAccess = false, extRoot = extRoot)
        assertEquals(preferredRoot, loc.root)
        assertTrue(loc.preferred)
        assertFalse(loc.migrationPending)
    }

    @Test
    fun `T-D13 迁移裁决=非偏好位置且 MANAGE 已授`() {
        val fallback = StoragePolicy.resolve(30, false, false, extRoot)
        val preferred = StoragePolicy.resolve(30, true, false, extRoot)
        assertTrue(StoragePolicy.needsMigration(fallback, manageNowGranted = true))
        assertFalse(StoragePolicy.needsMigration(fallback, manageNowGranted = false))
        assertFalse(StoragePolicy.needsMigration(preferred, manageNowGranted = true))
    }

    @Test
    fun `T-D13 工程目录与库文件路径`() {
        val loc = StoragePolicy.resolve(30, true, false, extRoot)
        val dir = StoragePolicy.projectDir(loc, "demo工程")
        val db = StoragePolicy.dbFile(loc, "demo工程")
        assertEquals(File(preferredRoot, "demo工程"), dir)
        assertEquals(File(preferredRoot, "demo工程/demo工程.db"), db)
    }

    @Test
    fun `T-D13 非法工程名拒绝`() {
        val loc = StoragePolicy.resolve(30, true, false, extRoot)
        assertNull(StoragePolicy.projectDir(loc, ""))
        assertNull(StoragePolicy.projectDir(loc, "."))
        assertNull(StoragePolicy.projectDir(loc, ".."))
        assertNull(StoragePolicy.projectDir(loc, "a/b"))
        assertNull(StoragePolicy.projectDir(loc, "a\\b"))
        assertNotNull(StoragePolicy.projectDir(loc, "正常-名_1"))
    }

    @Test
    fun `T-D13b 存储兼容_API28 不得直调 isExternalStorageLegacy`() {
        // API 28（Android 9，minSdk 24 覆盖范围）没有 Environment.isExternalStorageLegacy()（API 29 才有）。
        // 真机/模拟器实测：未守卫直调 → NoSuchMethodError → 主库层/旧 SHP 层全部加载失败。
        val files = listOf(
            "core/layer/ShpDataRoot.kt",
            "data/store/MainDbBridge.kt",
            "data/store/ManageAccessGuide.kt",
        )
        for (rel in files) {
            val text = listOf(
                "app/src/main/java/com/example/xiaofucamera/$rel",
                "src/main/java/com/example/xiaofucamera/$rel",
            ).map { File(it) }.firstOrNull { it.isFile }?.readText() ?: error("找不到 $rel")
            assertTrue(
                "$rel 缺少 API<29 短路守卫",
                text.contains(
                    "Build.VERSION.SDK_INT < 29 || (Build.VERSION.SDK_INT < 30 && Environment.isExternalStorageLegacy())"
                ),
            )
        }
    }
}
