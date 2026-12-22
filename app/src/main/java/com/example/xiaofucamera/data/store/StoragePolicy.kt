package com.example.xiaofucamera.data.store

import java.io.File

/**
 * 主库存储位置裁决（阶段 1，拍板=方案甲，decisions §2.24/§2.26）。
 *
 * - Android 10（legacy 标记生效，legacyAccess=true）：直用根路径
 *   `/sdcard/JonyMap/data/<工程>/<工程名>.db`；
 * - Android 11+：MANAGE_EXTERNAL_STORAGE 授予 → 根路径；未授予 → **临时兜底**
 *   `/sdcard/Download/JonyMap/data/<工程>/<工程名>.db`，UI 提示"授权后迁移"；
 * - 授权后迁移 = 复制 → 两端校验 → 删旧（三段式，见 [MigrationPlan]）；
 *   **不长期双路径、不静默双库**（任一时刻只有一个运行态主库）。
 *
 * 纯逻辑（SDK_INT/MANAGE 状态由调用方传入），JVM 单测可直接覆盖（T-D13）。
 */
object StoragePolicy {

    /** 主库根目录（工程目录 = root/<工程名>/）。 */
    data class MainDbLocation(
        /** 主库根（含 data 段）。 */
        val root: File,
        /** true=用户拍板的目标根路径；false=Download 临时兜底（未授 MANAGE）。 */
        val preferred: Boolean,
        /** 是否需要提示"授权后迁移"（仅兜底时 true）。 */
        val migrationPending: Boolean,
    )

    /** 根路径：`/storage/emulated/0/JonyMap/data`（Environment.getExternalStorageDirectory()/JonyMap/data）。 */
    const val PREFERRED_ROOT_SEGMENT = "JonyMap/data"

    /** 兜底根：`Download/JonyMap/data`（A11+ 对 Download/Documents 直路径零权限放行，d010 实测）。 */
    const val FALLBACK_ROOT_SEGMENT = "Download/JonyMap/data"

    /**
     * 裁决主库位置。
     *
     * @param sdkInt Build.VERSION.SDK_INT
     * @param manageGranted Environment.isExternalStorageManager()（API30+；低版本恒 false）
     * @param legacyAccess Environment.isExternalStorageLegacy()（A10 legacy 生效时 true）
     */
    fun resolve(sdkInt: Int, manageGranted: Boolean, legacyAccess: Boolean, extRoot: File): MainDbLocation {
        val preferredRoot = File(extRoot, PREFERRED_ROOT_SEGMENT)
        return when {
            // A10：legacy 标记生效 → 根路径直用（d010 实测 File 直写+SQLite 全过）
            sdkInt < 30 && legacyAccess -> MainDbLocation(preferredRoot, preferred = true, migrationPending = false)
            // A11+：MANAGE 授予 → 根路径（d010 实测翻盘全过）
            sdkInt >= 30 && manageGranted -> MainDbLocation(preferredRoot, preferred = true, migrationPending = false)
            // A11+ 未授权 → Download 临时兜底 + 提示迁移（d010 实测零权限全功能）
            else -> MainDbLocation(File(extRoot, FALLBACK_ROOT_SEGMENT), preferred = false, migrationPending = true)
        }
    }

    /** 工程目录：`<root>/<工程名>/`；非法字符（路径分隔符等）拒绝，返回 null。 */
    fun projectDir(location: MainDbLocation, projectName: String): File? {
        val name = projectName.trim()
        if (name.isEmpty() || name == "." || name == "..") return null
        if (name.contains('/') || name.contains('\\') || name.contains(File.separatorChar)) return null
        if (name.contains('\u0000')) return null
        return File(location.root, name)
    }

    /** 主库文件：`<工程目录>/<工程名>.db`。 */
    fun dbFile(location: MainDbLocation, projectName: String): File? =
        projectDir(location, projectName)?.let { File(it, "${projectName.trim()}.db") }

    /**
     * 迁移裁决：当前位置非偏好（Download 兜底）且偏好路径可写（MANAGE 已授）→ 需要迁移。
     * 迁移执行 = 复制 → 两端校验 → 删旧；**中断安全**（见 [MigrationPlan]）。
     */
    fun needsMigration(current: MainDbLocation, manageNowGranted: Boolean): Boolean =
        !current.preferred && manageNowGranted
}

/**
 * Download → 根路径三段式迁移的状态机（纯逻辑，T-D14 单测覆盖状态转换与中断安全性）。
 *
 * 阶段（迁移信息持久化在旧库 meta 表 + 新库临时名约定）：
 * - `IDLE`：无迁移；
 * - `COPYING`：复制旧库 → 新库**临时名**（`<工程名>.db.migrating`）；
 *   中断：临时库残留但**旧库未动** → 下次重跑整段复制（幂等，覆盖临时名）；
 * - `VERIFYING`：两端校验（行数/表清单/integrity_check）；
 *   中断：同上，重跑校验段；
 * - `PROMOTING`：新库临时名**原子改名**为正式名 → 旧库改名为 `.db.oldmigrate` → 删除；
 *   中断点分三处：
 *   a) 改名前 → 与 VERIFYING 中断同（旧库仍是运行态）；
 *   b) 新库已改名、旧库未删 → **新库是运行态**，旧库 `.oldmigrate` 残留待清（不双库：App 只认正式名）；
 *   c) 旧库已改名未删 → 同 b，下次启动清理 `.oldmigrate`；
 * - `DONE` / `FAILED`（失败保留旧库，不丢数据）。
 *
 * **任一时刻"正式名的库"只有一个**（旧正式名或新正式名），满足"不长期双路径、不静默双库"。
 */
enum class MigrationStage { IDLE, COPYING, VERIFYING, PROMOTING, DONE, FAILED }

object MigrationPlan {
    /** 新库迁移期临时名。 */
    fun migratingName(dbName: String): String = "$dbName.migrating"

    /** 旧库退役名（PROMOTING 后残留，启动清理）。 */
    fun retiredName(dbName: String): String = "$dbName.oldmigrate"

    /**
     * 给定现场文件状态，推断迁移恢复动作（启动时调用）：
     * - 正式名+临时名并存 → 从 COPYING 重跑（覆盖临时名）；
     * - 仅临时名（旧库已删？不可能：删旧只在改名后）→ 失败态，保留现场回报；
     * - 正式名+退役名并存 → PROMOTING 已完成到 b/c → 清退役文件，DONE；
     * - 仅正式名 → IDLE/DONE。
     */
    fun recoverAction(dbFile: File): Recovery {
        val migrating = File(dbFile.parentFile, migratingName(dbFile.name))
        val retired = File(dbFile.parentFile, retiredName(dbFile.name))
        return when {
            dbFile.isFile && retired.isFile -> Recovery.CLEANUP_RETIRED
            dbFile.isFile && migrating.isFile -> Recovery.RESTART_FROM_COPY
            !dbFile.isFile && migrating.isFile -> Recovery.FAILED_NO_SOURCE
            else -> Recovery.NONE
        }
    }

    enum class Recovery { NONE, RESTART_FROM_COPY, CLEANUP_RETIRED, FAILED_NO_SOURCE }
}
