package com.example.xiaofucamera.data.store

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** 迁移状态机恢复动作（T-D14：中断后任一时刻只有一个运行态主库）。 */
class MigrationPlanTest {

    @Test
    fun `T-D14 无迁移现场返回 NONE`() {
        val dir = createTempDir()
        assertEquals(MigrationPlan.Recovery.NONE, MigrationPlan.recoverAction(File(dir, "p.db")))
        dir.deleteRecursively()
    }

    @Test
    fun `T-D14 正式名+临时名并存=从复制段重跑（旧库未动）`() {
        val dir = createTempDir()
        File(dir, "p.db").writeBytes(byteArrayOf(1))
        File(dir, MigrationPlan.migratingName("p.db")).writeBytes(byteArrayOf(2))
        assertEquals(MigrationPlan.Recovery.RESTART_FROM_COPY, MigrationPlan.recoverAction(File(dir, "p.db")))
        dir.deleteRecursively()
    }

    @Test
    fun `T-D14 正式名+退役名并存=清退役文件（晋升已完成）`() {
        val dir = createTempDir()
        File(dir, "p.db").writeBytes(byteArrayOf(1))
        File(dir, MigrationPlan.retiredName("p.db")).writeBytes(byteArrayOf(2))
        assertEquals(MigrationPlan.Recovery.CLEANUP_RETIRED, MigrationPlan.recoverAction(File(dir, "p.db")))
        dir.deleteRecursively()
    }

    @Test
    fun `T-D14 仅临时名=失败现场保留回报（不静默双库）`() {
        val dir = createTempDir()
        File(dir, MigrationPlan.migratingName("p.db")).writeBytes(byteArrayOf(2))
        assertEquals(MigrationPlan.Recovery.FAILED_NO_SOURCE, MigrationPlan.recoverAction(File(dir, "p.db")))
        dir.deleteRecursively()
    }

    @Test
    fun `T-D14 临时名与退役名约定`() {
        assertEquals("p.db.migrating", MigrationPlan.migratingName("p.db"))
        assertEquals("p.db.oldmigrate", MigrationPlan.retiredName("p.db"))
    }
}
