package com.example.xiaofucamera.domain.model

/**
 * 图斑归档命名方式（v0.2 R4 设置项）。
 *
 * ⚠️ 契约硬约束（docs/spotpack_contract_v1.md §4/§7）：
 * 图斑目录名（spotId 段）与图斑照片名是**桌面端 TongshanForest 回收链的
 * 解析依据**（按 spotId 归组 + mapping.csv 对应），当前各自只有唯一
 * 契约合法值。设置项先落「配置贯通 + 契约说明」，未来扩展新值前
 * 必须先做双端（手机 + 桌面）联动改造与回收链对拍。
 */
enum class SpotFolderNaming(val displayName: String, val description: String) {
    SPOT_ID("图层名/小班号（契约）", "Documents/JonyMap/photos/{图层名}/{小班号}/，桌面端按小班号归组；小班号经 SpotIdSanitizer 清洗");

    companion object {
        fun fromString(value: String): SpotFolderNaming =
            entries.firstOrNull { it.name == value } ?: SPOT_ID
    }
}

enum class SpotPhotoNaming(val displayName: String, val description: String) {
    SPOT_ID_TIME("小班号_拍摄时间（契约）", "{小班号}_{yyyyMMdd_HHmmss_SSS}.jpg，桌面端回收链的照片名解析依据");

    companion object {
        fun fromString(value: String): SpotPhotoNaming =
            entries.firstOrNull { it.name == value } ?: SPOT_ID_TIME
    }
}
