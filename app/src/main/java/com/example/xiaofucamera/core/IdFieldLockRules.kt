package com.example.xiaofucamera.core

/**
 * 「ID 字段设置」入口的三态锁定规则（r29 批复，纯 JVM 可单测）。
 *
 * 口径（用户裁定）：
 * - 图层**无照片**（整盘扫描 photoCount == 0）→ 字段自由切换；
 * - 图层**有照片** → 入口置灰，点击只弹提示、不进字段选择；
 *   理由是照片归档目录名 = `{图层}/{ID 字段值}/`，换字段会让存量照片与图斑错位；
 * - **不提供一键删照片**（防误触），只把操作路径写在提示里。
 *
 * 照片数来源：复用 r28 的整盘重扫结果（[PhotoMarkGroup.totalCount]），不另建缓存。
 */
object IdFieldLockRules {

    /** 锁定阈值：只要该层有照片就锁（不设「少量可换」的灰度）。 */
    fun isLocked(photoCount: Int): Boolean = photoCount > 0

    /** 菜单项是否可用（false = 置灰；仍可点击以便给出提示）。 */
    fun entryEnabled(photoCount: Int): Boolean = !isLocked(photoCount)

    /** 菜单项文案（锁定时加后缀，让「为什么点不动」在点之前就可见）。 */
    fun entryLabel(photoCount: Int): String =
        if (isLocked(photoCount)) "ID 字段设置（已锁定）" else "ID 字段设置"

    /**
     * 锁定提示（用户给定原文，勿改口径）：
     * 「该图层已有 N 张照片，切换唯一值字段会导致照片关联错乱。请先将照片拷贝导出，
     *  再删除图层照片，之后即可切换」
     */
    fun lockedMessage(photoCount: Int): String =
        "该图层已有 $photoCount 张照片，切换唯一值字段会导致照片关联错乱。" +
            "请先将照片拷贝导出，再删除图层照片，之后即可切换"
}
