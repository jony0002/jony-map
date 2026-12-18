package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KML/KMZ 的图斑 ID 字段规则（v0.2.4 批复二·5a）。
 *
 * 覆盖三件事：
 * 1. **属性来源合成**：Schema 声明（SimpleField）在前、逐要素 Data/SimpleData 键在后；
 * 2. **唯一值统计口径与 DBF 一致**：空值不计入唯一值也不计入分母（否则正常字段被误判重复）；
 * 3. **无字段时的降级**：spotId 退回要素名——这是老图层与"只看不拍"的兼容路径。
 */
class KmlSpotIdResolverTest {

    private fun poly(name: String, attrs: Map<String, String>) = MapFeature(
        name = name,
        type = FeatureType.POLYGON,
        coordinates = listOf(
            GeoCoordinate(29.0, 119.0),
            GeoCoordinate(29.0, 119.001),
            GeoCoordinate(29.001, 119.001),
            GeoCoordinate(29.0, 119.0),
        ),
        extendedData = attrs,
    )

    private val features = listOf(
        poly("大班-1", mapOf("TBBH" to "196", "XZQDM" to "330100")),
        poly("大班-2", mapOf("TBBH" to "217", "XZQDM" to "330100")),
        poly("0", mapOf("TBBH" to "218")),
    )

    @Test
    fun fieldNames_declaredFirstThenDataKeys_deduped() {
        val fields = KmlSpotIdResolver.fieldNames(features, listOf("TBBH", "MJ"))
        // 声明顺序在前（TBBH、MJ），数据里新出现的键在后（XZQDM）
        assertEquals(listOf("TBBH", "MJ", "XZQDM"), fields)
    }

    @Test
    fun fieldNames_ignoresBlankDeclarations() {
        val fields = KmlSpotIdResolver.fieldNames(features, listOf("", "  "))
        assertEquals(listOf("TBBH", "XZQDM"), fields)
    }

    @Test
    fun uniqueStats_ignoresBlankValues_likeDbf() {
        // 第三个要素没有 XZQDM：非空 2、唯一 1 —— 是"重复"而不是"缺数据即通过"
        val xz = KmlSpotIdResolver.uniqueStats(features, "XZQDM")
        assertEquals(2, xz.nonBlankCount)
        assertEquals(1, xz.uniqueCount)
        assertFalse(xz.isUnique)
        assertEquals(1, xz.duplicateCount)

        // TBBH 三值全不同 → 可作 ID 字段
        val tbbh = KmlSpotIdResolver.uniqueStats(features, "TBBH")
        assertEquals(3, tbbh.uniqueCount)
        assertTrue(tbbh.isUnique)
    }

    @Test
    fun uniqueStats_allBlank_isNotUnique() {
        val stat = KmlSpotIdResolver.uniqueStats(features, "NOT_EXIST")
        assertEquals(0, stat.nonBlankCount)
        assertFalse(stat.isUnique)
    }

    @Test
    fun previewCounts_capsAtPreviewCap_andCountsRealOnes() {
        val many = (0 until KmlSpotIdResolver.PREVIEW_CAP + 20).map {
            poly("p$it", mapOf("ID" to "$it", "GROUP" to "A"))
        }
        val preview = KmlSpotIdResolver.previewCounts(many, listOf("ID", "GROUP"))
        assertEquals(KmlSpotIdResolver.PREVIEW_CAP, preview["ID"])
        assertEquals(1, preview["GROUP"])
    }

    @Test
    fun spotId_usesIdFieldValue_whenFieldSet() {
        assertEquals("196", KmlSpotIdResolver.spotIdOf(features[0], "TBBH"))
        // 名字全叫 "0" 的 ArcGIS 样例：有字段就能区分，这是修"点中 B 画 A"的根本
        assertEquals("218", KmlSpotIdResolver.spotIdOf(features[2], "TBBH"))
    }

    @Test
    fun spotId_fallsBackToFeatureName_whenFieldValueBlank() {
        // **v0.2.4 真机反馈修复**：字段空值曾被判成"整块不可选"，现场表现为
        // 「三个图斑有一个点不中」且没有任何提示（idtest.kml 第三个要素只有
        // name=104、没有 TBBH）。现在回退要素名。
        assertEquals("0", KmlSpotIdResolver.spotIdOf(features[2], "XZQDM"))
        assertEquals("104", KmlSpotIdResolver.spotIdOf(poly("104", emptyMap()), "TBBH"))
    }

    @Test
    fun spotId_nullOnlyWhenNameAlsoBlank() {
        // 回退也不是万能的：连名字都空才真的定不出归档目录名 → 才是不可选
        assertNull(KmlSpotIdResolver.spotIdOf(poly("", emptyMap()), "TBBH"))
        assertNull(KmlSpotIdResolver.spotIdOf(poly("   ", emptyMap()), null))
    }

    @Test
    fun rawSpotIdFallsBackWithName_too() {
        // 与 spotIdOf 同口径：否则会出现「用 name 归档、属性页却显示空」的分裂
        assertEquals("104", KmlSpotIdResolver.rawSpotIdOf(poly("104", emptyMap()), "TBBH"))
        assertEquals("196", KmlSpotIdResolver.rawSpotIdOf(features[0], "TBBH"))
        assertNull(KmlSpotIdResolver.rawSpotIdOf(poly("", emptyMap()), "TBBH"))
    }

    @Test
    fun spotId_fallsBackToFeatureName_withoutIdField() {
        assertEquals("大班-1", KmlSpotIdResolver.spotIdOf(features[0], null))
        assertEquals("大班-1", KmlSpotIdResolver.spotIdOf(features[0], "  "))
        // 名字降级是既有行为，不能被新规则改掉
        assertEquals("大班-2", KmlSpotIdResolver.spotIdOf(poly("大班-2", emptyMap()), null))
    }

    @Test
    fun featureIndexBySpotId_roundTrip() {
        assertEquals(1, KmlSpotIdResolver.featureIndexBySpotId(features, "TBBH", "217"))
        assertEquals(-1, KmlSpotIdResolver.featureIndexBySpotId(features, "TBBH", "999"))
        // 无字段时按名字
        assertEquals(0, KmlSpotIdResolver.featureIndexBySpotId(features, null, "大班-1"))
    }

    @Test
    fun isIndexConsistent_rejectsStaleIndex() {
        // 下标 0 指向 TBBH=196：与 spotId 自洽
        assertTrue(KmlSpotIdResolver.isIndexConsistent(features, "TBBH", 0, "196"))
        // 图层重导出后顺序变了：下标 0 已经不是 217 → 不可信（必须按字段值重算）
        assertFalse(KmlSpotIdResolver.isIndexConsistent(features, "TBBH", 0, "217"))
        assertFalse(KmlSpotIdResolver.isIndexConsistent(features, "TBBH", 99, "196"))
    }
}

/**
 * 导入对话框的决策与硬校验（批复二·5a「与 SHP 同一套对话框与规则」）。
 *
 * 这些分支以前长在 Composable 的 `when` 里，无法单测；漏一个条件就会变成
 * "记忆字段失效也静默采用"或"重复值字段被放行"——两者都会让照片归档到同一个目录。
 */
class KmlIdFieldRulesTest {

    private fun poly(name: String, attrs: Map<String, String>) = MapFeature(
        name = name,
        type = FeatureType.POLYGON,
        coordinates = listOf(GeoCoordinate(29.0, 119.0), GeoCoordinate(29.0, 119.1)),
        extendedData = attrs,
    )

    private val features = listOf(
        poly("a", mapOf("TBBH" to "1", "MC" to "甲")),
        poly("b", mapOf("TBBH" to "2", "MC" to "甲")),
    )

    @Test
    fun decideImport_noFields_buildsWithoutField() {
        assertTrue(
            KmlIdFieldRules.decideImport(emptyList(), null)
                is KmlIdFieldRules.ImportDecision.NoFields
        )
        // 有记忆但图层没字段（换了文件）→ 仍然 NoFields，不能拿旧记忆硬套
        assertTrue(
            KmlIdFieldRules.decideImport(emptyList(), "TBBH")
                is KmlIdFieldRules.ImportDecision.NoFields
        )
    }

    @Test
    fun decideImport_rememberedStillPresent_usesItSilently() {
        val d = KmlIdFieldRules.decideImport(listOf("TBBH", "MC"), "TBBH")
        assertEquals("TBBH", (d as KmlIdFieldRules.ImportDecision.UseRemembered).field)
    }

    @Test
    fun decideImport_rememberedGone_asksUser() {
        // 记忆里的字段这次不在图层里 → 必须重新问，不能静默换字段
        assertTrue(
            KmlIdFieldRules.decideImport(listOf("MC"), "TBBH")
                is KmlIdFieldRules.ImportDecision.AskUser
        )
        assertTrue(
            KmlIdFieldRules.decideImport(listOf("TBBH"), null)
                is KmlIdFieldRules.ImportDecision.AskUser
        )
    }

    @Test
    fun validate_rejectsDuplicates() {
        val p = KmlIdFieldRules.validate(features, "MC")!!
        assertEquals("MC", p.field)
        assertEquals(1, p.duplicates)
        assertFalse(p.allBlank)
    }

    @Test
    fun validate_rejectsAllBlank() {
        val p = KmlIdFieldRules.validate(features, "NOT_EXIST")!!
        assertTrue(p.allBlank)
        assertEquals(0, p.duplicates)
    }

    @Test
    fun validate_passesUniqueField() {
        assertNull(KmlIdFieldRules.validate(features, "TBBH"))
    }
}
