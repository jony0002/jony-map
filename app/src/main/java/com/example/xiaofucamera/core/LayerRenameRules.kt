package com.example.xiaofucamera.core

/**
 * 图层重命名的合法性与锁定规则（v0.2.4 批复三：图层管理器能力补齐）。
 *
 * ## 为什么重命名要锁
 *
 * 图层名就是归档一级目录名（`DCIM/JONY外业相机/{图层名}/{图斑ID}/`，契约
 * `spotpack_contract_v1`）。已经拍过照片的层被改名，磁盘上的旧目录不会跟着走，
 * 地图上的新图层就"看不到自己拍过的照片"——与 ID 字段锁定（`IdFieldLockRules`）
 * 是同一个道理，所以采用同一把锁：**该层已有照片 → 不许改名**。
 *
 * 纯函数、无 Android 依赖：放 core 里才做得了单测。
 */
object LayerRenameRules {

    /** 名字长度上限：足够区分林班/小班，又不至于把目录名撑到文件系统上限。 */
    const val MAX_LENGTH = 40

    /** 文件名/目录名禁用字符（与 SpotIdSanitizer 的落盘口径对齐）。 */
    private val ILLEGAL = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    /** 重命名被拒绝的原因。 */
    enum class Rejection {
        /** 空名（或全是空白）。 */
        BLANK,

        /** 超长。 */
        TOO_LONG,

        /** 含路径分隔符等非法字符。 */
        ILLEGAL_CHARS,

        /** 与原名相同（无需改名）。 */
        UNCHANGED,

        /** 与已有图层重名（同名替换语义会把另一层顶掉）。 */
        DUPLICATE,
    }

    /** 是否锁定（该层已有归档照片）。 */
    fun isLocked(photoCount: Int): Boolean = photoCount > 0

    /** 菜单项是否可用（false = 置灰；仍可点击以便给出提示，与 [IdFieldLockRules] 同口径）。 */
    fun entryEnabled(photoCount: Int): Boolean = !isLocked(photoCount)

    /** 菜单项文案（锁定时加后缀，让"为什么点不动"在点之前就可见）。 */
    fun entryLabel(photoCount: Int): String =
        if (isLocked(photoCount)) "重命名（已锁定）" else "重命名"

    /** 锁定提示语（点一下也要给出原因，而不是静默无反应）。 */
    fun lockedMessage(photoCount: Int): String =
        "该图层已有 $photoCount 张归档照片，改名会让照片与图层对不上。" +
            "如需改名，请先确认该层照片已归档完毕并在图层管理中移除该层后重新导入。"

    /**
     * 校验新名字。
     *
     * @param current 现有图层名
     * @param existingNames 其余图层名（用于查重；调用方不需剔除 current 自己）
     * @return null = 可用；否则给出拒绝原因
     */
    fun validate(
        current: String,
        newName: String,
        existingNames: Collection<String>,
    ): Rejection? {
        val name = newName.trim()
        return when {
            name.isEmpty() -> Rejection.BLANK
            name.length > MAX_LENGTH -> Rejection.TOO_LONG
            name.any { it in ILLEGAL } -> Rejection.ILLEGAL_CHARS
            name == current -> Rejection.UNCHANGED
            existingNames.any { it == name && it != current } -> Rejection.DUPLICATE
            else -> null
        }
    }

    /** 拒绝原因 → 人话（弹窗正文）。 */
    fun rejectionMessage(rejection: Rejection, existingNames: Collection<String> = emptyList()): String =
        when (rejection) {
            Rejection.BLANK -> "图层名不能为空。"
            Rejection.TOO_LONG -> "图层名最多 $MAX_LENGTH 个字符。"
            Rejection.ILLEGAL_CHARS -> "图层名不能包含 \\ / : * ? \" < > | 这些字符（它同时是文件夹名）。"
            Rejection.UNCHANGED -> "新名字与当前名字相同。"
            Rejection.DUPLICATE -> "已有同名图层（${existingNames.firstOrNull { it.isNotBlank() } ?: "同名"}），" +
                "同名导入会替换原图层，请换一个名字。"
        }

    /** 清洗成可落盘的名字（去掉非法字符 + 首尾空白 + 截断）。 */
    fun sanitize(raw: String): String {
        val cleaned = raw.trim().filter { it !in ILLEGAL }
        return cleaned.take(MAX_LENGTH)
    }
}
