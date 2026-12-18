package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.MapFeature

/**
 * KML/KMZ 导入前的「唯一值字段兜底」（v0.2.4 r52）。
 *
 * ## 为什么要兜底
 *
 * ID 字段的唯一值是归档/高亮/属性回查的前提（见 [KmlSpotIdResolver]）。但现场
 * ArcGIS Pro 导出的 KML 常常这样：
 * - 要素全叫 `<name>0</name>`（名字不唯一、也没信息量）；
 * - 属性表里的 `Id` 字段整列都是 0（用户根本没维护）；
 * - 只有 `FID` 是递增的，甚至有的导出连 `FID` 都不带。
 *
 * 这种文件导入后没有任何字段能设成 ID → 只能退回要素名 → 所有要素共用同一个
 * spotId（真机症状：4 个点编号全是 0、归档目录撞车、高亮/AR 指错要素）。
 *
 * 兜底规则：**解析之后**先看现有字段有没有能用的唯一值字段，一个都没有才合成
 * `fid`（0,1,2,… 按加载顺序）。顺序不能反——先合成会盖掉用户真实的 `fid`/`FID`。
 *
 * ## 为什么不改要素名
 *
 * 名字是用户能看见的东西（属性页「名称」行、归档提示），拿序号去覆盖等于篡改
 * 数据。合成一列显式的 `fid` 既保留原名，又让"编号"这件事有明确出处。
 */
object KmlUniqueIdGuard {

    /** 合成字段的首选名（字段已存在同名时退让，见 [syntheticFieldName]）。 */
    const val SYNTHETIC_FIELD: String = "fid"

    /**
     * @param features 原始要素（不会被修改）
     * @param synthesizedField 合成的字段名；null = 原本就有可用唯一值字段，什么都没做
     */
    data class Outcome(
        val features: List<MapFeature>,
        val synthesizedField: String? = null,
    ) {
        val synthesized: Boolean get() = synthesizedField != null
    }

    /**
     * 没有可用唯一值字段时，按加载顺序合成一列并返回新要素表。
     *
     * 判定与 ID 字段校验同源（[KmlSpotIdResolver.uniqueStats]）：
     * 至少一个非空值、且无非空重复值才算"能用"。空值不计入分母的既有口径不变。
     */
    fun ensureUniqueIdField(
        features: List<MapFeature>,
        declared: List<String> = emptyList(),
    ): Outcome {
        if (features.isEmpty()) return Outcome(features)
        val fields = KmlSpotIdResolver.fieldNames(features, declared)
        val hasUsable = fields.any { isUsable(features, it) }
        if (hasUsable) return Outcome(features)

        val field = syntheticFieldName(fields)
        val assigned = features.mapIndexed { index, feature ->
            feature.copy(extendedData = feature.extendedData + (field to index.toString()))
        }
        return Outcome(features = assigned, synthesizedField = field)
    }

    /** 现有字段里有没有能当唯一值的（供上层打日志/做提示复用）。 */
    fun hasUsableUniqueField(
        features: List<MapFeature>,
        declared: List<String> = emptyList(),
    ): Boolean = KmlSpotIdResolver.fieldNames(features, declared).any { isUsable(features, it) }

    private fun isUsable(features: List<MapFeature>, field: String): Boolean {
        val stat = KmlSpotIdResolver.uniqueStats(features, field)
        return stat.nonBlankCount > 0 && stat.isUnique
    }

    /**
     * 合成字段名：`fid` 被占用就退让成 `fid_1`、`fid_2`…
     *
     * 不直接覆盖同名 `fid`：那个字段是用户数据（哪怕整列都是 0），覆盖会让"我明明
     * 有 fid 字段，怎么值变了"变成无法解释的事。退让命名牺牲一点美观，换来可追溯。
     */
    private fun syntheticFieldName(existing: List<String>): String {
        if (SYNTHETIC_FIELD !in existing) return SYNTHETIC_FIELD
        var n = 1
        while ("${SYNTHETIC_FIELD}_$n" in existing) n++
        return "${SYNTHETIC_FIELD}_$n"
    }
}
