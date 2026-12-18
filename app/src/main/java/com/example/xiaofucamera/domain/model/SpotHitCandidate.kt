package com.example.xiaofucamera.domain.model

/**
 * 相机页「点选图斑」的候选（**会话内存态**，不落库、不依赖 ID 字段唯一性）。
 *
 * 由点击坐标经 JTS 命中测试（[com.example.xiaofucamera.data.spot.SpotHitTester]）产出：
 * - 0 个候选 → 提示「未命中」；
 * - 1 个 → 直接选中；
 * - 多个 → 列表让用户挑（KML 按加载/名称顺序展示即可）。
 *
 * 与 [SelectedSpot] 的关系：
 * - [featureIndex] 非空 = 命中要素在所属图层里的下标（SHP 直读层与 KML/KMZ 渲染层都有），
 *   高亮与 AR 环解析**优先用它**，不靠名字回查；
 * - [spotId] 取要素名称清洗值（KML，既有导入契约）或所选字段值（SHP），
 *   只决定归档目录名，不参与命中判定。
 *
 * 为什么不再要求「唯一值字段」：字段是**归档目录名**的来源，不是**命中判定**的依据。
 * 命中判定只依赖几何（谁包含点），字段缺失/重复都不该让点选失效（v0.2.2 Bug A 的根因
 * 就是把字段值当成了要素身份）。
 *
 * 为什么 KML 也要带 [featureIndex]（v0.2.4 r38 真机实测）：KMZ 常见要素名全为 "0"
 * （ArcGIS 导出未命名），只按名字回查会让高亮/AR 环固定指到第 0 个要素。
 */
data class SpotHitCandidate(
    /** 图层名 / 任务包名（归档一层目录 + 候选列表副标题）。 */
    val layerName: String,
    /** 图斑 ID（归档二层目录）；KML 为要素名清洗值，SHP 为所选字段值（缺失时回退）。 */
    val spotId: String,
    /** 原始展示值（KML 要素名 / DBF 字段原值）；null = 与 [spotId] 相同。 */
    val rawSpotId: String? = null,
    /** 命中要素在图层内的下标（SHP 与 KML 都有）；null = 无下标可用（如任务包链路）。 */
    val featureIndex: Int? = null,
    /** 候选列表主文案。 */
    val label: String,
    /**
     * 命中的几何类型（r51）。点/线是靠"屏幕距离"命中的，与面（PIP）语义不同：
     * 多个点/线同时命中时按距离取最近者，不再弹列表（[com.example.xiaofucamera.presentation.screen.decideMapTap]）。
     * 默认 POLYGON 是为了让 SHP / 任务包等既有构造点不必改。
     */
    val type: FeatureType = FeatureType.POLYGON,
)
