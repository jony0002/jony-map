package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.FeatureType

/**
 * 新建空 SHP 图层草稿（块2a-1）。
 *
 * [fields] 含系统字段「名称」（首位、system=true）；用户字段按声明顺序排在后面，
 * `dbfName` 可留空，落码前由 [LayerFieldRules.prepareDraft] 统一分配（NAME / F001…）。
 */
data class LayerDraft(
    val name: String,
    val geometryType: FeatureType,
    val fields: List<LayerFieldDef>,
)
