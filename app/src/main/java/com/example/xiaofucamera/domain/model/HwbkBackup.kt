package com.example.xiaofucamera.domain.model

/**
 * 华为图库「最近删除」原图备份的一条记录（v0.2.3 设置页清理入口）。
 *
 * 来源：递归扫描 `DCIM/JONY外业相机/` 下所有 `.{原文件名}.hwbk`。
 * 语义与风险说明见 [com.example.xiaofucamera.core.HwbkBackupRules]。
 *
 * @param path 绝对路径（删除时按它定位，不复用 MediaStore，因为隐藏文件不进媒体库）
 * @param fileName 备份文件名（含点前缀与 `.hwbk` 后缀）
 * @param originalName 对应的原照片文件名（展示「这张备份是谁的」）
 * @param sizeBytes 备份体积（≈ 原图体积）
 * @param capturedAtMillis 拍摄时间：优先解析文件名，缺失回退文件 mtime
 */
data class HwbkBackup(
    val path: String,
    val fileName: String,
    val originalName: String,
    val sizeBytes: Long,
    val capturedAtMillis: Long,
)
