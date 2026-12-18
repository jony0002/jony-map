package com.example.xiaofucamera.core

/**
 * 移除图层时的磁盘处置规则（r54，纯 JVM、无 Android 依赖）。
 *
 * 背景（r54 前置调查结论 c）：`onLayerRemove` 原先只做
 * `layers.filterNot { it.id == layer.id }`——只删配置记录，归档目录与文件夹树节点
 * 全部留下。真机磁盘实证：`DCIM/JONY外业相机/` 下 4 个孤儿目录
 * （donut / fallback / point / polyline），均 0 张照片。
 *
 * **保守口径**（用户批复：防误删）：
 * - 空目录 → 删；
 * - 有内容 → 一律保留，只提示。宁可留垃圾，不可删掉一张照片；
 * - 目录不存在 → 什么都不做。
 *
 * 为什么不做"递归删"：归档目录里可能混着用户从别处拷进来的文件（.hwbk、备注、
 * 后期成果），`deleteRecursively` 一次就没了。归档目录的删除权只属于用户。
 */
object LayerRemovalRules {

    /** 单个目录的处置结果。 */
    enum class Disposition {
        /** 目录不存在，无需处理。 */
        ABSENT,

        /** 目录存在且为空 → 删除。 */
        DELETE_EMPTY,

        /** 目录存在且有内容 → 保留（可能有照片/附件）。 */
        KEEP_HAS_CONTENT,
    }

    /**
     * 决定一个目录怎么处置。
     *
     * **判据是"递归文件数"，不是"直接子项数"**（r54 真机实证踩过）：
     * 归档结构天生是 `{图层}/{图斑}/`，父目录下面永远有子目录，按子项数判会
     * 把所有目录都判成"有内容"，这条清理规则等于永不生效。
     *
     * @param exists 目录是否存在
     * @param fileCount 目录下（含所有子目录）的**常规文件数**；[exists] 为 false 时忽略。
     *   任何文件都算内容——照片、附件、`.hwbk`、后期成果，一律不删。
     */
    fun decide(exists: Boolean, fileCount: Int): Disposition = when {
        !exists -> Disposition.ABSENT
        fileCount <= 0 -> Disposition.DELETE_EMPTY
        else -> Disposition.KEEP_HAS_CONTENT
    }

    /** 是否需要真的执行删除（只有空目录才删）。 */
    fun shouldDelete(disposition: Disposition): Boolean =
        disposition == Disposition.DELETE_EMPTY

    /**
     * 给用户的提示文案。
     *
     * 只在"有内容被保留"时提示——空目录静默删掉，不必打扰；
     * 全都不存在时返回 null（不发提示）。
     */
    fun notice(archive: Disposition, source: Disposition): String? {
        val kept = when {
            archive == Disposition.KEEP_HAS_CONTENT -> "归档目录"
            source == Disposition.KEEP_HAS_CONTENT -> "导入源文件目录"
            else -> return null
        }
        return "图层已移除，$kept 内仍有文件，已保留未删"
    }
}
