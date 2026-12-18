package com.example.xiaofucamera.core.symbol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 内置图标目录的完整性（r55b）。
 *
 * 这里不碰 Android 资源（纯 JVM），但能钉住三类"改名/删漏就会现场崩"的约定：
 * id 唯一、必须带 `ic_poi_` 前缀（落盘的字符串要能反查到资源）、分组都有人管。
 */
class SymbolIconCatalogTest {

    @Test
    fun allIdsAreUnique() {
        val ids = SymbolIconCatalog.allIds()
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun everyIdUsesDrawablePrefix() {
        // 落盘只存字符串，绘制端按 `getIdentifier(id, "drawable", pkg)` 反查；
        // 少了前缀就可能撞上同名资源（例如 ic_launcher）
        SymbolIconCatalog.ICONS.forEach { icon ->
            assertTrue("图标 id 必须以 ic_poi_ 开头：${icon.id}", icon.id.startsWith("ic_poi_"))
        }
    }

    @Test
    fun everyGroupHasAtLeastOneIcon() {
        SymbolIconCatalog.GROUPS.forEach { group ->
            assertTrue("分组「$group」没有任何图标", SymbolIconCatalog.ofGroup(group).isNotEmpty())
        }
    }

    @Test
    fun everyIconBelongsToADeclaredGroup() {
        // 组里多出来的图标会在网格里永远不显示（只遍历 GROUPS）
        SymbolIconCatalog.ICONS.forEach { icon ->
            assertTrue("图标「${icon.id}」的组「${icon.group}」未在 GROUPS 声明",
                icon.group in SymbolIconCatalog.GROUPS)
        }
    }

    @Test
    fun labelsAreNonBlank() {
        SymbolIconCatalog.ICONS.forEach { icon ->
            assertTrue("图标「${icon.id}」没有中文名", icon.label.isNotBlank())
        }
    }

    @Test
    fun lookupToleratesMissingId() {
        // 旧配置里可能残留已删掉的图标 id，查不到必须返回 null 而不是抛
        assertNull(SymbolIconCatalog.byId("ic_poi_not_exist"))
        assertNull(SymbolIconCatalog.byId(null))
        assertNull(SymbolIconCatalog.byId("  "))
        assertEquals("针叶", SymbolIconCatalog.byId("ic_poi_conifer")?.label)
    }

    @Test
    fun unknownGroupReturnsEmpty() {
        assertTrue(SymbolIconCatalog.ofGroup("不存在的组").isEmpty())
    }
}
