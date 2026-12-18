package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 同步日志 CSV 格式（D2.5 任务 2 / 12-06 补充包加 `session` / v0.2.6 加五列）。
 *
 * 列顺序是**契约**：现场拿到 CSV 后靠列名对时间轴，列一错整份数据作废。
 * 空值必须写空列而不是 0——0° 是合法方位角，写成 0 会被读成"朝北"。
 */
class ArSyncCsvTest {

    @Test
    fun `表头三十三列且旧列位置不变`() {
        // v0.4.1（P2）：31 → 33（末尾追加 origin_status / loc_status）。
        // ⛔ 前 31 列的**顺序与含义**一个都不许动：tem/d26/check_csv.py 等既有脚本按列号解析。
        assertEquals(33, ArSyncCsv.HEADER.size)
        // 前十一列是 0.2.5 已发出去的契约，**一个都不许动**
        assertEquals("time_iso", ArSyncCsv.HEADER[0])
        assertEquals("rendered_heading_deg", ArSyncCsv.HEADER[4])
        assertEquals("heading_offset_deg", ArSyncCsv.HEADER[7])
        assertEquals("mode", ArSyncCsv.HEADER[8])
        assertEquals("note", ArSyncCsv.HEADER[9])
        assertEquals("session", ArSyncCsv.HEADER[10])
        // v0.2.6 追加的五列
        assertEquals("gyro_raw_azimuth_deg", ArSyncCsv.HEADER[11])
        assertEquals("gnss_course_deg", ArSyncCsv.HEADER[12])
        assertEquals("height_offset_m", ArSyncCsv.HEADER[13])
        assertEquals("distance_m", ArSyncCsv.HEADER[14])
        assertEquals("gnss_accuracy_m", ArSyncCsv.HEADER[15])
        // v0.2.7 追加的两列（P0-2：没有坐标就无法事后复核位置误差）
        assertEquals("lon_deg", ArSyncCsv.HEADER[16])
        assertEquals("lat_deg", ArSyncCsv.HEADER[17])
        // v0.2.8 追加的两列（P1-3：平移必须留痕，否则"线贴住了"分不清是谁的功劳）
        assertEquals("shift_east_m", ArSyncCsv.HEADER[18])
        assertEquals("shift_north_m", ArSyncCsv.HEADER[19])
        // v0.2.9 追加的十列（位置估计三段链路 + 门控 + 模式）
        assertEquals("origin_lon_deg", ArSyncCsv.HEADER[20])
        assertEquals("final_lat_deg", ArSyncCsv.HEADER[25])
        assertEquals("gate_state", ArSyncCsv.HEADER[26])
        assertEquals("position_source", ArSyncCsv.HEADER[27])
        assertEquals("residual_m", ArSyncCsv.HEADER[28])
        assertEquals("lock_mode", ArSyncCsv.HEADER[29])
        // v0.3.0 追加的一列（任务 7.5 裁决②：静止判定的输入速度）
        assertEquals("speed_mps", ArSyncCsv.HEADER[30])
        // v0.4.1 追加的两列（状态栏两段原文：CSV 必须能逐秒回放"现场看到什么"）
        assertEquals("origin_status", ArSyncCsv.HEADER[31])
        assertEquals("loc_status", ArSyncCsv.HEADER[32])
        assertEquals(33, ArSyncCsv.headerLine().split(",").size)
    }

    @Test
    fun `缺失值写空列而不是零`() {
        val row = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "2026-12-06 09:00:00.000",
                magneticAzimuthDeg = 289.04,
                renderedHeadingDeg = 275.5,
                mode = "GYRO"
            )
        )
        val cells = row.split(",")
        assertEquals(33, cells.size)
        assertEquals("289.04", cells[1])
        assertEquals("", cells[2]) // 陀螺绝对缺失
        assertEquals("", cells[3]) // GNSS 对齐航向缺失
        assertEquals("275.50", cells[4])
        assertEquals("", cells[5])
        assertEquals("", cells[7])
        assertEquals("GYRO", cells[8])
        assertEquals("", cells[10]) // 非标记行没有会话标签
        // v0.2.6 五列 + v0.2.7 两列同样遵守"缺就空"
        for (i in 11..17) assertEquals("新列 $i 应写空列", "", cells[i])
        // v0.2.9 的十列同样"缺就空"（origin/corrected/final 三类坐标缺定位时全空）
        for (i in 20..27) assertEquals("v0.2.9 列 $i 应写空列", "", cells[i])
        // v0.3.0 的 speed_mps 在首帧/断档时不可判 → 也必须空列，不能写 0
        assertEquals("", cells[30])
        // v0.4.1 的状态栏两段：没有界面状态时同样写空列
        assertEquals("", cells[31])
        assertEquals("", cells[32])
    }

    @Test
    fun `速度写三位小数以便分辨零点一阈值两侧`() {
        // 两位小数会把 0.095 与 0.104 都写成 "0.10"，正好落在静止判据两侧却看不出——
        // 7.5-补 已在经纬度 7 位小数上踩过一次同样的坑
        val row = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "2026-12-06 09:00:00.000",
                speedMps = 0.095
            )
        )
        assertEquals("0.095", row.split(",")[30])
        val row2 = ArSyncCsv.row(
            ArSyncCsv.Sample(timeIso = "2026-12-06 09:00:01.000", speedMps = 1.4)
        )
        assertEquals("1.400", row2.split(",")[30])
    }

    @Test
    fun `含逗号与引号的备注被正确转义`() {
        val row = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "2026-12-06 09:00:00.000",
                mode = "MAGNETIC",
                note = "对齐,\"桥边\""
            )
        )
        // 转义后仍应能被"简单解析器"读成 33 列（引号内的逗号不算分隔）
        assertEquals(33, countFields(row))
    }

    // ---- v0.2.6 新五列（P0-3）----

    @Test
    fun `陀螺原始航向与绝对航向分两列且各自可空`() {
        // 未对齐：只有原始值，绝对列为空 —— 这是现场"还需要多少偏移"的唯一线索
        val unaligned = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "t",
                gyroRawAzimuthDeg = 312.5,
                mode = "MAGNETIC"
            )
        ).split(",")
        assertEquals("312.50", unaligned[11])
        assertEquals("", unaligned[2])

        val aligned = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "t",
                gyroAzimuthDeg = 271.0,
                gyroRawAzimuthDeg = 312.5,
                mode = "GYRO"
            )
        ).split(",")
        assertEquals("271.00", aligned[2])
        assertEquals("312.50", aligned[11])
    }

    @Test
    fun `GNSS 实时航向 高度偏移 距离 精度 落在末四列`() {
        val cells = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "2026-12-06 14:20:00.000",
                gnssCourseDeg = 118.4,
                heightOffsetM = -1.3,
                distanceM = 12.6,
                gnssAccuracyM = 3.0,
                mode = "GYRO"
            )
        ).split(",")
        assertEquals("118.40", cells[12])
        assertEquals("-1.30", cells[13])
        assertEquals("12.60", cells[14])
        assertEquals("3.00", cells[15])
    }

    @Test
    fun `GNSS 实时航向缺失时不写 0`() {
        // hasBearing()=false 的机型：这一列必须空。写 0 会被读成"正朝北行进"
        val cells = ArSyncCsv.row(
            ArSyncCsv.Sample(timeIso = "t", gnssCourseDeg = Double.NaN, mode = "GYRO")
        ).split(",")
        assertEquals("", cells[12])
    }

    // ---- v0.2.7 追加的经纬度两列（P0-2）----

    @Test
    fun `经纬度写七位小数`() {
        val cells = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "2026-12-06 16:37:00.000",
                lonDeg = 114.4971234,
                latDeg = 29.6076543,
                mode = "GYRO"
            )
        ).split(",")
        // 7 位小数是必须的：2 位（与角度同格式）在纬度上约 1.1km，
        // 补了坐标也验不了 ±3m 级 GPS 误差——这正是本批要回答的问题。
        assertEquals("114.4971234", cells[16])
        assertEquals("29.6076543", cells[17])
    }

    @Test
    fun `经纬度缺失时写空列`() {
        val cells = ArSyncCsv.row(ArSyncCsv.Sample(timeIso = "t")).split(",")
        assertEquals("", cells[16])
        assertEquals("", cells[17])
        // 会话标记行也不该带坐标（它只是一个时间切点）
        val marker = ArSyncCsv.row(
            ArSyncCsv.sessionRow(start = true, label = "A向", atIso = "t")
        ).split(",")
        assertEquals("", marker[16])
        assertEquals("", marker[17])
    }

    // ---- 会话标记（12-06 补充包任务 3）----

    @Test
    fun `开始标记写 SESSION_START 且标签进独立列`() {
        val s = ArSyncCsv.sessionRow(
            start = true,
            label = "A向",
            atIso = "2026-12-06 10:00:00.000",
            mode = "GYRO"
        )
        assertEquals(ArSyncCsv.SESSION_START, s.note)
        assertEquals("A向", s.session)
        assertEquals("GYRO", s.mode)
        // 标记行不带任何角度：带上会被当成采样点参与统计
        assertTrue(s.renderedHeadingDeg.isNaN())
        assertTrue(s.magneticAzimuthDeg.isNaN())
        assertTrue(s.headingOffsetDeg.isNaN())
        assertTrue(s.gyroRawAzimuthDeg.isNaN())
        assertTrue(s.distanceM.isNaN())
    }

    @Test
    fun `结束标记写 SESSION_END`() {
        val s = ArSyncCsv.sessionRow(start = false, label = "B向", atIso = "t")
        assertEquals(ArSyncCsv.SESSION_END, s.note)
        assertEquals("B向", s.session)
    }

    @Test
    fun `标记行的标签列落在第 11 列`() {
        val row = ArSyncCsv.row(
            ArSyncCsv.sessionRow(start = true, label = "B向", atIso = "2026-12-06 10:00:00.000")
        )
        val cells = row.split(",")
        assertEquals(33, cells.size)
        assertEquals(ArSyncCsv.SESSION_START, cells[9])
        assertEquals("B向", cells[10])
    }

    @Test
    fun `标签前后空格被裁掉`() {
        val s = ArSyncCsv.sessionRow(start = true, label = "  A向  ", atIso = "t")
        assertEquals("A向", s.session)
    }

    @Test
    fun `不填标签时标记行标签列为空`() {
        val s = ArSyncCsv.sessionRow(start = true, label = "", atIso = "t")
        assertEquals("", s.session)
        assertEquals(ArSyncCsv.SESSION_START, s.note)
    }

    @Test
    fun `标记行识别只认两种取值`() {
        assertTrue(ArSyncCsv.isSessionMarker(ArSyncCsv.SESSION_START))
        assertTrue(ArSyncCsv.isSessionMarker(ArSyncCsv.SESSION_END))
        assertFalse(ArSyncCsv.isSessionMarker(""))
        assertFalse(ArSyncCsv.isSessionMarker("对齐桥边"))
        // 大小写敏感：拼错就是拼错，不做宽容匹配（否则分析侧永远发现不了自己写错）
        assertFalse(ArSyncCsv.isSessionMarker("session_start"))
    }

    @Test
    fun `v0_2_9 的十列落在第 21 到 30 列且与契约同名`() {
        assertEquals("origin_lon_deg", ArSyncCsv.HEADER[20])
        assertEquals("origin_lat_deg", ArSyncCsv.HEADER[21])
        assertEquals("corrected_lon_deg", ArSyncCsv.HEADER[22])
        assertEquals("corrected_lat_deg", ArSyncCsv.HEADER[23])
        assertEquals("final_lon_deg", ArSyncCsv.HEADER[24])
        assertEquals("final_lat_deg", ArSyncCsv.HEADER[25])
        assertEquals("gate_state", ArSyncCsv.HEADER[26])
        assertEquals("position_source", ArSyncCsv.HEADER[27])
        assertEquals("residual_m", ArSyncCsv.HEADER[28])
        assertEquals("lock_mode", ArSyncCsv.HEADER[29])
    }

    @Test
    fun `位置三档坐标各自独立且经纬度七位小数`() {
        // 任务 7.5 的核心：原始 / 校正后 / 最终必须是**三组不同的数**，
        // 否则事后无法判断"是 GPS 抖、是偏差没吃掉、还是估计器在压"。
        val cells = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "2026-12-06 20:00:00.000",
                lonDeg = 121.1234567,
                latDeg = 31.1234567,
                shiftEastM = -1.5,
                shiftNorthM = 0.0,
                originLonDeg = 121.1000000,
                originLatDeg = 31.1000000,
                correctedLonDeg = 121.1234401,
                correctedLatDeg = 31.1234567,
                finalLonDeg = 121.1234400,
                finalLatDeg = 31.1234570,
                gateState = "正常",
                positionSource = "原点估计",
                residualM = 0.83,
                lockMode = "跟随"
            )
        ).split(",")
        // v0.4.1：33 列（末尾两列是状态栏原文，本用例未填 → 空列）
        assertEquals(33, cells.size)
        assertEquals("121.1234567", cells[16])
        assertEquals("121.1000000", cells[20])
        assertEquals("121.1234401", cells[22])
        assertEquals("121.1234400", cells[24])
        assertEquals("正常", cells[26])
        assertEquals("原点估计", cells[27])
        assertEquals("0.83", cells[28])
        assertEquals("跟随", cells[29])
    }

    /** 最小 CSV 解析（只为断言列数；引号内的逗号跳过）。 */
    private fun countFields(line: String): Int {
        var count = 1
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> i++
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> count++
            }
            i++
        }
        return count
    }

    // ---- v0.4.1（P2）：状态栏两段必须能逐秒回放 ----

    /**
     * 状态栏两段**原样落盘**（含 `原点:` / `定位:` 前缀）。
     *
     * 记枚举名也能分析，但事后没人能把枚举名还原成"现场看到的那句话"——
     * 12-09 的判读事故就是"界面到底写了什么"没有文本证据。所以这两列存**原文**。
     */
    @Test
    fun `状态栏两段原文落在最后两列`() {
        val cells = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "2026-12-09 09:22:15.000",
                originStatus = "原点:沿用上次 · 可重设",
                locStatus = "定位:位置未更新 · 走动1~2米重试"
            )
        ).split(",")
        assertEquals(33, cells.size)
        assertEquals("原点:沿用上次 · 可重设", cells[31])
        assertEquals("定位:位置未更新 · 走动1~2米重试", cells[32])
    }

    /**
     * 状态文本里若含逗号，必须转义后仍然是一列。
     *
     * 现在的文案没有逗号，但文案是会改的——`escape` 的兜底必须被这条用例钉住，
     * 否则某天有人在提示里加一个逗号，整份 CSV 就悄悄错列。
     */
    @Test
    fun `状态文本含逗号时不影响列数`() {
        val row = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "t",
                originStatus = "原点:未设,可设",
                locStatus = "定位:正常"
            )
        )
        assertEquals(33, countFields(row))
    }
}
