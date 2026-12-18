package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 唯一值兜底合成（v0.2.4 r52）。
 *
 * 现场那份 Pro 导出的 point.kmz：4 个要素全叫 `<name>0</name>`、属性只有
 * `FID`(0..3) 和 `Id`(全 0)。属性解析修好后 `FID` 天然唯一，兜底**不该**触发；
 * 但别的导出连 FID 都没有，那时必须能自动补一列，否则 4 个点共用同一个 spotId。
 *
 * 顺序纪律（用户批复）：先查现有字段、后合成。反过来会把用户真实的 `fid` 盖掉。
 */
class KmlUniqueIdGuardTest {

    private fun point(name: String, attrs: Map<String, String>) = MapFeature(
        name = name,
        type = FeatureType.POINT,
        coordinates = listOf(GeoCoordinate(latitude = 29.6, longitude = 114.4)),
        extendedData = attrs,
    )

    @Test
    fun missingFieldIsSynthesizedInLoadOrder() {
        val features = List(4) { point("0", emptyMap()) }
        val outcome = KmlUniqueIdGuard.ensureUniqueIdField(features)

        assertEquals("fid", outcome.synthesizedField)
        assertTrue(outcome.synthesized)
        assertEquals(listOf("0", "1", "2", "3"), outcome.features.map { it.extendedData["fid"] })
        // 原名不动（名字是用户能看见的数据，不能被序号覆盖）
        assertEquals(listOf("0", "0", "0", "0"), outcome.features.map { it.name })
    }

    @Test
    fun existingUniqueFieldMeansNoSynthesis() {
        val features = List(4) { point("0", mapOf("FID" to it.toString())) }
        val outcome = KmlUniqueIdGuard.ensureUniqueIdField(features)

        assertNull(outcome.synthesizedField)
        assertFalse(outcome.synthesized)
        // 原表原样返回（不做无意义的拷贝）
        assertSame(features, outcome.features)
    }

    @Test
    fun allDuplicateValuesTriggerSynthesis() {
        // 真机现场那种：Id 整列都是 0，只有名字也都是 0
        val features = List(4) { point("0", mapOf("Id" to "0")) }
        val outcome = KmlUniqueIdGuard.ensureUniqueIdField(features)

        assertEquals("fid", outcome.synthesizedField)
        assertEquals(listOf("0", "1", "2", "3"), outcome.features.map { it.extendedData["fid"] })
        // 原有列保留（用户数据不能被覆盖）
        assertEquals(listOf("0", "0", "0", "0"), outcome.features.map { it.extendedData["Id"] })
    }

    @Test
    fun blankValuesDoNotCountAsUsable() {
        val features = listOf(
            point("a", mapOf("FID" to "")),
            point("b", mapOf("FID" to "  ")),
        )
        assertEquals("fid", KmlUniqueIdGuard.ensureUniqueIdField(features).synthesizedField)
    }

    @Test
    fun declaredOnlyFieldStillTriggersSynthesis() {
        // `<Schema><SimpleField name="TBBH"/>` 只声明没值 —— 字段清单里有它，但没有值
        val features = List(2) { point("0", emptyMap()) }
        val outcome = KmlUniqueIdGuard.ensureUniqueIdField(features, declared = listOf("TBBH"))

        assertEquals("fid", outcome.synthesizedField)
    }

    @Test
    fun existingFidColumnIsNotOverwritten() {
        // fid 已被占用（哪怕整列重复）→ 退让命名，绝不改用户那一列的值
        val features = List(2) { point("0", mapOf("fid" to "0")) }
        val outcome = KmlUniqueIdGuard.ensureUniqueIdField(features)

        assertEquals("fid_1", outcome.synthesizedField)
        assertEquals(listOf("0", "0"), outcome.features.map { it.extendedData["fid"] })
        assertEquals(listOf("0", "1"), outcome.features.map { it.extendedData["fid_1"] })
    }

    @Test
    fun emptyLayerIsUntouched() {
        val outcome = KmlUniqueIdGuard.ensureUniqueIdField(emptyList())
        assertNull(outcome.synthesizedField)
        assertTrue(outcome.features.isEmpty())
    }

    @Test
    fun hasUsableUniqueFieldMatchesUniqueStats() {
        assertTrue(
            KmlUniqueIdGuard.hasUsableUniqueField(
                List(3) { point("0", mapOf("FID" to it.toString())) }
            )
        )
        assertFalse(
            KmlUniqueIdGuard.hasUsableUniqueField(
                List(3) { point("0", mapOf("FID" to "0")) }
            )
        )
    }
}
