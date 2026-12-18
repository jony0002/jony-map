package com.example.xiaofucamera.core.log

import com.example.xiaofucamera.core.ar.CameraFovAudit
import com.example.xiaofucamera.core.ar.CameraProfile
import com.example.xiaofucamera.core.ar.FovAuditResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 现场日志格式（12-06 补充包任务 1）。
 *
 * 这里锁的是**现场唯一的可读证据**：手机带回来之后，没有电脑、没有 logcat，
 * 只能看这个文件。所以"版本对不对、FOV 排没排除"必须出现在**首段**，
 * 且字段名不能悄悄改——改了现场就找不到。
 */
class FieldLogFormatTest {

    private fun header(
        fovLine: String? = null,
        versionName: String = "0.2.4",
        versionCode: Int = 24
    ): String = FieldLogFormat.headerBlock(
        versionName = versionName,
        versionCode = versionCode,
        startedAtIso = "2026-12-06 10:32:00.000",
        deviceLabel = "HUAWEI LYA-AL00",
        androidLabel = "Android 10 (API 29)",
        fovLine = fovLine
    )

    /** 典型 4:3 主摄（与 CameraFovAuditTest 同一组参数），保证 FOV 行是**实测形态**而非占位。 */
    private fun realAudit(): FovAuditResult {
        val profile = CameraProfile(
            focalLengthMm = 4.0,
            sensorWidthMm = 5.6,
            sensorHeightMm = 4.2,
            sensorOrientationDegrees = 90
        )
        return CameraFovAudit.audit(
            focalLengthMm = profile.focalLengthMm,
            sensorWidthMm = profile.sensorWidthMm,
            sensorHeightMm = profile.sensorHeightMm,
            sensorOrientationDegrees = profile.sensorOrientationDegrees,
            previewWidth = 1632,
            previewHeight = 1224,
            activeArrayWidth = 4032,
            activeArrayHeight = 3024,
            intrinsics = profile.intrinsicsForPreview(1.0)
        )
    }

    @Test
    fun `首段含版本_机型_启动时间`() {
        val h = header()
        assertTrue(h.startsWith(FieldLogFormat.HEADER_BEGIN))
        assertTrue("现场第一眼要看装的是不是对的那个包", h.contains("版本 0.2.4 (24)"))
        assertTrue(h.contains("机型 HUAWEI LYA-AL00"))
        assertTrue(h.contains("Android 10 (API 29)"))
        assertTrue(h.contains("启动 2026-12-06 10:32:00.000"))
    }

    @Test
    fun `首段必含 FOV 行_相机未绑定时写占位`() {
        val h = header(fovLine = null)
        assertTrue("FOV 行必须出现在首段", h.contains(FieldLogFormat.FOV_MARK))
        assertTrue(h.contains(FieldLogFormat.FOV_PENDING))
        // 占位也要能被识别成"还没算"，而不是假装算过了
        assertFalse(h.contains("结论=FOV 已排除"))
    }

    @Test
    fun `首段写入实测 FOV 行时含物理与虚拟视场及差值`() {
        val audit = realAudit()
        val h = header(fovLine = audit.logText())
        assertTrue(h.contains(FieldLogFormat.FOV_MARK))
        // 单测锁定这一行的**字段名**：现场按这些字找数
        assertTrue(h.contains("物理 H="))
        assertTrue(h.contains("V="))
        assertTrue(h.contains("虚拟 H="))
        assertTrue(h.contains("差="))
        assertTrue(h.contains("1x裁切="))
        assertTrue(h.contains("结论="))
        // 不该再出现占位文案（否则分不清哪行算数）
        assertFalse(h.contains(FieldLogFormat.FOV_PENDING))
    }

    @Test
    fun `FOV 行格式可被正则稳定解析`() {
        val line = FieldLogFormat.fovLine(realAudit().logText())
        assertTrue("补记的 FOV 行以 # 开头，与运行时日志行区分", line.startsWith("# "))
        val pattern = Regex(
            """FOV 校验 focal=[\d.]+mm sensor=[\d.]+x[\d.]+mm rot=\d+ 有效阵列=\d+x\d+ """ +
                """预览=\d+x\d+ 比例 预览=[\d.]+ 传感器=[\d.]+ \| """ +
                """物理 H=[\d.]+° V=[\d.]+° 虚拟 H=[\d.]+° V=[\d.]+° """ +
                """应有 H=[\d.]+° 差=[+\-\d.]+° \| 1x裁切=[是否] 结论=.+"""
        )
        assertTrue("格式漂了会让人现场抄错数：$line", pattern.containsMatchIn(line))
    }

    @Test
    fun `空字符串的 FOV 行按未算处理`() {
        val h = header(fovLine = "   ")
        assertTrue(h.contains(FieldLogFormat.FOV_PENDING))
    }

    @Test
    fun `运行日志行含时间与 tag`() {
        val line = FieldLogFormat.line("XC_Render", "陀螺漂移校偏：施加 +2.0°", "2026-12-06 10:33:01.123")
        assertEquals("[2026-12-06 10:33:01.123] [XC_Render] 陀螺漂移校偏：施加 +2.0°", line)
    }

    @Test
    fun `按天切分的文件名稳定`() {
        // 2026-12-06 10:32:00 GMT+8
        val t = 1_796_533_920_000L
        val day = FieldLogFormat.dayStamp(t)
        assertEquals(8, day.length)
        assertTrue(day.all { it.isDigit() })
        assertEquals("field_$day.log", FieldLogFormat.fieldLogFileName(day))
        assertEquals("ar_sync_$day.csv", FieldLogFormat.arSyncFileName(day))
    }

    @Test
    fun `同一天换版本的序号文件名`() {
        val day = "20261206"
        // seq=0 就是主文件（旧调用点不受影响，逐字节相同）
        assertEquals("ar_sync_20261206.csv", FieldLogFormat.arSyncFileName(day, 0))
        // 表头变了才用带序号的名字：第 2 个文件叫 _v2（人读"第2个"，不是 _v1）
        assertEquals("ar_sync_20261206_v2.csv", FieldLogFormat.arSyncFileName(day, 1))
        assertEquals("ar_sync_20261206_v3.csv", FieldLogFormat.arSyncFileName(day, 2))
        // 负数/零都归主文件，不会产生 _v0 / _v-1 这种看不懂的名字
        assertEquals("ar_sync_20261206.csv", FieldLogFormat.arSyncFileName(day, -1))
    }

    @Test
    fun `zip 文件名与条目名带目录前缀`() {        val name = FieldLogFormat.zipFileName(1_796_533_920_000L)
        assertTrue(name.startsWith("jony_logs_"))
        assertTrue(name.endsWith(".zip"))
        // 条目名必须带 logs/ 前缀，否则解压出来几十个文件全摊在根目录
        assertEquals(
            "logs/field_20261206.log",
            FieldLogFormat.zipEntryName("field_20261206.log")
        )
    }

    @Test
    fun `日志目录名是 logs`() {
        assertEquals("logs", FieldLogFormat.DIR_NAME)
    }
}
