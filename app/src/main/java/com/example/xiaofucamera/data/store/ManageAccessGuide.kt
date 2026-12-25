package com.example.xiaofucamera.data.store

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import java.io.File

/**
 * MANAGE_EXTERNAL_STORAGE 引导（A11+，阶段 1 范围 5）。
 *
 * 流程：未授权 → 状态提示"需授权后迁移"（Download 兜底继续可用，不阻塞作业）→
 * 用户点引导 → 跳系统设置页（ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION）→
 * 返回时 [isManageGranted] 复查 → 已授权则触发迁移编排（复制→两端校验→删旧，失败保留旧库）。
 *
 * 侧载应用可接受（拍板：上架审核风险记档，本应用不进商店）。
 */
object ManageAccessGuide {

    const val FLAG_MAIN_DB_IMPORT = "feature_main_db_import"

    /** A11+ 是否已授"所有文件访问"（A10 恒 false——A10 走 legacy，不需要 MANAGE）。 */
    fun isManageGranted(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    /** WRITE_EXTERNAL_STORAGE 运行时授权状态（A10 legacy 生效前提）。 */
    fun isWriteGranted(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED

    /** 构建跳系统"所有文件访问"设置页的 Intent（A11+；低版本返回 null）。 */
    fun manageSettingsIntent(context: Context): Intent? {
        if (Build.VERSION.SDK_INT < 30) return null
        return runCatching {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
        }.getOrElse { Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION) }
    }

    /**
     * 迁移编排入口（授权复查通过后由调用方触发）：
     * 复制 → 两端校验（行数/表清单/integrity_check）→ 删旧；状态机见 [MigrationPlan]。
     * 失败保留旧库（不丢数据第一优先级）。
     *
     * @return 迁移结果；未触发（无需迁移/新库校验失败）返回 null 并记 audit。
     */
    fun migrateIfNeeded(
        oldDb: ProjectDb,
        oldLocation: StoragePolicy.MainDbLocation,
        projectName: String,
        newManageGranted: Boolean,
        appVersion: String,
        now: () -> String,
    ): MigrationOutcome? {
        if (!StoragePolicy.needsMigration(oldLocation, newManageGranted)) return null
        val newLocation = StoragePolicy.resolve(
            Build.VERSION.SDK_INT, newManageGranted,
            legacyAccess = Build.VERSION.SDK_INT < 29 || (Build.VERSION.SDK_INT < 30 && Environment.isExternalStorageLegacy()),
            extRoot = Environment.getExternalStorageDirectory(),
        )
        val newDbFile = StoragePolicy.dbFile(newLocation, projectName)
            ?: return MigrationOutcome.Failed("工程名非法")
        val plan = MigrationPlan.recoverAction(newDbFile)
        if (plan == MigrationPlan.Recovery.FAILED_NO_SOURCE) {
            return MigrationOutcome.Failed("迁移中断现场：新库缺失且无来源，保留现场回报")
        }
        if (plan == MigrationPlan.Recovery.CLEANUP_RETIRED) {
            // 上次已晋升（新库已是运行态），只清退役文件
            val retired = File(newDbFile.parentFile, MigrationPlan.retiredName(newDbFile.name))
            retired.delete()
            return MigrationOutcome.Migrated(newDbFile)
        }
        val tmp = File(newDbFile.parentFile, MigrationPlan.migratingName(newDbFile.name))
        try {
            // 段1：复制（旧库 → 临时名；中断=残留临时名，重跑覆盖，旧库未动）
            // ⚠️ 目标工程目录可能不存在（授权切换后公共根从未建过库，12-23 模拟器实证
            // SQLITE_CANTOPEN）——复制段前先建目录
            tmp.parentFile?.let { d -> if (!d.isDirectory) d.mkdirs() }
            oldDb.vacuumInto(tmp.absolutePath)
            // 段2：两端校验（行数/表清单/integrity_check）
            val newDb = ProjectDb.open(tmp)
            try {
                val oldTables = oldDb.tableNames().filter { !it.startsWith("sqlite_") }.sorted()
                val newTables = newDb.tableNames().filter { !it.startsWith("sqlite_") }.sorted()
                if (oldTables != newTables) {
                    return MigrationOutcome.Failed("表清单不一致：旧=${oldTables.size} 新=${newTables.size}")
                }
                for (t in oldTables.filter { it.startsWith("feat_") }) {
                    val lid = t.removePrefix("feat_").toLongOrNull() ?: continue
                    if (oldDb.countFeatures(lid) != newDb.countFeatures(lid)) {
                        return MigrationOutcome.Failed("要素数不一致：feat_$lid")
                    }
                }
                if (newDb.integrityCheck() != "ok") {
                    return MigrationOutcome.Failed("新库 integrity_check 失败")
                }
                // 迁移审计写进新库（晋升前提交，随库一起走）
                newDb.insertAudit(
                    AuditEntry(
                        ts = now(), op = "MIGRATE",
                        detail = AuditDetailPolicy.clamp(
                            "{\"from\":\"${oldDb.dbFile.absolutePath}\",\"to\":\"${newDbFile.absolutePath}\"}"
                        ),
                        appVersion = appVersion,
                    )
                )
            } finally {
                newDb.close()
            }
            // 段3：晋升（临时名原子改名 → 旧库改名退役 → 删）
            if (!tmp.renameTo(newDbFile)) {
                return MigrationOutcome.Failed("新库改名失败：${tmp.absolutePath}")
            }
            val retired = File(oldDb.dbFile.parentFile, MigrationPlan.retiredName(oldDb.dbFile.name))
            if (oldDb.dbFile.renameTo(retired)) retired.delete()
            return MigrationOutcome.Migrated(newDbFile)
        } catch (e: Exception) {
            // 失败保留旧库；临时名残留下次重跑覆盖
            return MigrationOutcome.Failed("迁移失败（旧库保留）：${e.message}")
        }
    }

    sealed class MigrationOutcome {
        data class Migrated(val newDbFile: File) : MigrationOutcome()
        data class Failed(val reason: String) : MigrationOutcome()
    }
}
