package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.test.TestCriteria
import com.example.xiaofucamera.core.test.TestFrame
import com.example.xiaofucamera.core.test.TestId
import com.example.xiaofucamera.core.test.TestModeRecorder
import com.example.xiaofucamera.core.test.TestSection
import com.example.xiaofucamera.core.test.TestStatus
import com.example.xiaofucamera.core.test.TestVerdict
import kotlinx.coroutines.delay

/**
 * 外业自检面板（v0.5.0，**临时脚手架**）。
 *
 * ## 这一版刻意做小
 *
 * 它是用来跑通 ⑥ / E-1 / D 三项实测的工具，测过即撤。所以：
 * - 不做持久化、不做历史、不做导出——结果进 FieldLog（`XC_Test`）与 CSV 的 `note` 列；
 * - 不做动画与折叠，卡片是纯 `Column`，一屏能滚完；
 * - 撤除方式：删本文件与 `core/test/`，回滚 4 个接线点（见 `docs/decisions.md`）。
 *
 * ## 为什么面板里不能直接开始
 *
 * 面板在设置页，数据源在相机页。这里只**登记**（`select`），回相机页后由
 * [TestGuideOverlay] 带着真实帧过前置检查再开始——否则"定位是否正常"根本无从判断。
 */
@Composable
fun TestModeScreen(
    onBack: () -> Unit,
    onGoCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by TestModeRecorder.state.collectAsState()
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("外业自检") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    "一趟只测一个板块。选一项后回到相机页，屏幕顶部会出现引导条：" +
                        "照着一句话做完，app 自己掐时序、自己判、自己写日志。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
            TestSection.entries.forEach { section ->
                item(key = "h_${section.name}") {
                    SectionHeader(section)
                }
                items(
                    TestId.entries.filter { it.section == section },
                    key = { "c_${it.code}" }
                ) { id ->
                    TestCard(
                        id = id,
                        status = state.statusOf(id),
                        verdict = state.verdicts[id],
                        selected = state.pending == id,
                        onSelect = {
                            TestModeRecorder.select(id)
                            onGoCamera()
                        }
                    )
                }
            }
            item {
                Text(
                    "判定只是初筛：手机上「过」= 当场可划掉；「不过 / 证据不足」回传 CSV 复核。" +
                        "日志在 field_*.log 里 grep XC_Test。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(section: TestSection) {
    Column(Modifier.padding(top = 12.dp, bottom = 2.dp)) {
        Text(
            section.title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            section.summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun TestCard(
    id: TestId,
    status: TestStatus,
    verdict: TestVerdict?,
    selected: Boolean,
    onSelect: () -> Unit
) {
    val accent = statusColor(status)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                }
            )
            .clickable(onClick = onSelect)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
            Text(
                id.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 6.dp)
            )
            Box(Modifier.weight(1f))
            Text(status.label, fontSize = 11.sp, color = accent)
        }
        Text(
            id.goal,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "判据：" + com.example.xiaofucamera.core.test.TestCatalog.criteriaText(id),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
        )
        if (verdict != null) {
            Text(
                "上次：" + verdict.headline,
                style = MaterialTheme.typography.bodySmall,
                color = accent
            )
        }
    }
}

@Composable
private fun statusColor(status: TestStatus): Color = when (status) {
    TestStatus.PASS -> MaterialTheme.colorScheme.primary
    TestStatus.FAIL -> MaterialTheme.colorScheme.error
    TestStatus.RUNNING -> MaterialTheme.colorScheme.tertiary
    TestStatus.INSUFFICIENT -> MaterialTheme.colorScheme.onSurfaceVariant
    TestStatus.NOT_RUN -> MaterialTheme.colorScheme.outline
}

/**
 * 相机页顶部的**步进引导条**（v0.5.0）。
 *
 * ## 为什么是"条"不是"全屏页"
 *
 * 任务书写的是"全屏引导页"，但 ⑧ 要**看画面有没有动**、⑦ 要**看环出没出锥**——
 * 全屏页会把要观察的东西盖住，测出来是"照着一个看不见画面的屏点按钮"。
 * 所以这里做成顶部卡片 + 半透明底：指令、倒计时、实时指标都在，画面中下部全部可见，
 * 右侧「原点」按钮照常可点。
 *
 * ## 数据从哪来
 *
 * 前置检查用的帧由相机页构造（有定位即可）；**判据用的帧由 `ArSpotOverlay` 上报**
 * （那里才有 `final` 坐标与守卫状态）。两条来源分工明确，不在引导层里重复计算。
 *
 * @param frameProvider 当前帧（可能为 null = 还没定位）；只在 [TestModeRecorder.start] 时读
 */
@Composable
fun TestGuideOverlay(
    frameProvider: () -> TestFrame?,
    modifier: Modifier = Modifier
) {
    val state by TestModeRecorder.state.collectAsState()
    var lastResult by remember { mutableStateOf<TestVerdict?>(null) }
    val running = state.running
    val pending = state.pending

    // 倒计时：每秒走一格。key 用 countdownLeft 本身——tick 后它变了才会重启，
    // 不会因为别的状态更新把 1 秒切成 0 点几秒。
    LaunchedEffect(running, state.countdownLeft) {
        if (running != null && state.countdownLeft > 0) {
            delay(1000)
            TestModeRecorder.tick()
        }
    }

    if (lastResult != null && running == null) {
        ResultCard(
            verdict = lastResult!!,
            onDismiss = {
                lastResult = null
                TestModeRecorder.dismiss()
            },
            modifier = modifier
        )
        return
    }
    if (running == null && pending == null) return

    val steps = running?.let { TestModeRecorder.stepsOf(it) } ?: pending?.let {
        TestModeRecorder.stepsOf(it)
    }.orEmpty()
    val step = steps.getOrNull(state.stepIndex.coerceIn(0, (steps.size - 1).coerceAtLeast(0)))

    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // 0.6.1：右边界让出 TopEnd 角标面板（含「重设原点」格）——12-11 房间实测
            // ⑥ 引导条全屏宽把格子盖住，且格子正对「结束并判定」按钮，点原点点到了按钮。
            // 让位量与面板宽度同源（guideBarAvoidPanelFor 由 badgePanelWidthFor 派生，
            // R3 面板加宽后避让自动跟着加宽——避让不回归的构造性保证）。
            .padding(
                end = com.example.xiaofucamera.presentation.screen.guideBarAvoidPanelFor(
                    androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
                )
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                (pending ?: running)?.title.orEmpty(),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Box(Modifier.weight(1f))
            if (running != null) {
                Text(
                    "第 ${state.stepIndex + 1}/${steps.size} 步",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    lastResult = null
                    TestModeRecorder.dismiss()
                },
                modifier = Modifier.size(28.dp)
            ) {
                Icon(Icons.Default.Close, contentDescription = "放弃本段", modifier = Modifier.size(16.dp))
            }
        }

        if (running == null) {
            // ---- 准备态：还没开始 ----
            Text(
                step?.instruction ?: pending?.goal.orEmpty(),
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "判据：" + (pending?.let {
                    com.example.xiaofucamera.core.test.TestCatalog.criteriaText(it)
                } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (state.blockReason.isNotEmpty()) {
                Text(
                    "⚠ " + state.blockReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
            Button(
                onClick = {
                    val id = pending ?: return@Button
                    TestModeRecorder.start(id, frameProvider())
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("开始（先过前置检查）") }
            return@Column
        }

        // ---- 进行态 ----
        // R1（v0.5.7）：解冻信号的大字。⛔ 计时从**守卫解除那一刻**起跳（事件驱动），
        // 不是从"点下一步"起算——12-10 取证：旧倒计时与真实解冻完全脱钩。
        if (state.thawSignalLeftSec > 0) {
            Text(
                "解冻！现在点「原点」（还剩 ${state.thawSignalLeftSec}s）",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.error
            )
            Text(
                "窗口 ${TestCriteria.THAW_TAP_WITHIN_SEC.toInt()}s 从解冻那一刻起算；弹窗耗时不计入",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            step?.instruction ?: "",
            style = MaterialTheme.typography.bodyMedium
        )
        if (state.countdownLeft > 0) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    state.countdownLeft.toString(),
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    " 秒",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else if (step?.countdownFrom != null) {
            Text(
                "时间到 —— 可以点「结束并判定」",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary
            )
        }
        LiveMetrics(state)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.stepIndex + 1 < steps.size) {
                OutlinedButton(
                    onClick = { TestModeRecorder.nextStep() },
                    modifier = Modifier.weight(1f)
                ) { Text("下一步") }
            }
            Button(
                onClick = { lastResult = TestModeRecorder.finish() },
                modifier = Modifier.weight(1f)
            ) { Text("结束并判定") }
        }
    }
}

/**
 * 实时指标：让人对着**量**做，而不是对着秒表做（这是 E-1 走成 45m 的直接对策）。
 *
 * ⛔ 这里的每个阈值都必须引用 [TestCriteria]，不许写字面量 —— 否则"改判据只改常量"
 * 会退化成"改常量后界面上还是旧数"，现场照着旧数走，判定用的是新数。
 *
 * 用 [FlowRow] 而不是 Row：v0.5.4 起 E-1 一趟要看四个量（时间/路径/解/坐标），
 * 窄屏一行放不下，Row 会直接把最后两个裁掉——那等于又回到"看不见就不知道"。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveMetrics(state: TestModeRecorder.State) {
    val snap = state.snapshot ?: return
    val id = state.running ?: return
    val parts = when (id) {
        TestId.ARC -> listOf(
            // 三数（12-10 裁定 R4）：40s / ≤15m / ≥10 解 + 唯一坐标 ≥8。
            // 时间与路径同时看：慢慢挪到 40 秒，路径仍要压在 15m 内。
            "已走 ${"%.0f".format(snap.spanSec)}s / 需 ${TestCriteria.ARC_MIN_DURATION_SEC.toInt()}s" to
                (snap.spanSec >= TestCriteria.ARC_MIN_DURATION_SEC),
            "路径 ${"%.1f".format(snap.pathM)}m / 上限 ${TestCriteria.ARC_MAX_PATH_M.toInt()}m" to
                (snap.pathM <= TestCriteria.ARC_MAX_PATH_M),
            "解 ${snap.fixCount}/${TestCriteria.ARC_MIN_FIXES}" to
                (snap.fixCount >= TestCriteria.ARC_MIN_FIXES),
            "坐标 ${snap.uniqueFinal}/${TestCriteria.ARC_MIN_UNIQUE_FINAL}" to
                (snap.uniqueFinal >= TestCriteria.ARC_MIN_UNIQUE_FINAL),
            "冻结 ${snap.frozenFrames}" to (snap.frozenFrames <= TestCriteria.ARC_MAX_FROZEN_FRAMES)
        )
        TestId.STAND_STILL -> listOf(
            "final ${snap.uniqueFinal} 个" to
                (snap.uniqueFinal <= TestCriteria.STAND_STILL_MAX_UNIQUE_FINAL),
            "路径 ${"%.2f".format(snap.pathM)}m" to
                (snap.pathM < TestCriteria.STAND_STILL_MAX_PATH_M)
        )
        TestId.WALK -> listOf(
            "已走 ${"%.1f".format(snap.pathM)}m" to true,
            "解 ${snap.fixCount}" to true
        )
        TestId.LOOP -> listOf(
            // 20m 前置（R5）：不到 20m 就是"没走成圈"，当场就能看出来，别等到判定。
            "已走 ${"%.1f".format(snap.pathM)}m / 需 ≥${TestCriteria.LOOP_MIN_PATH_M.toInt()}m" to
                (snap.pathM >= TestCriteria.LOOP_MIN_PATH_M),
            // 唯一坐标只报数不判定：它不是判据，是"停摆凑数"的旁证（12-10 那次 3 个坐标）。
            "坐标 ${snap.uniqueFinal}" to true
        )
        TestId.LOOK_AROUND -> listOf(
            "final ${snap.uniqueFinal} 个" to (snap.uniqueFinal <= 3)
        )
        TestId.FIX_AGE -> listOf(
            "解龄 ${ageText(snap.maxFixAgeMillis)} / 需 >${TestCriteria.FIX_AGE_MIN_MS / 1000}s" to
                (snap.maxFixAgeMillis > TestCriteria.FIX_AGE_MIN_MS),
            "点击 ${snap.taps.size} 次" to (snap.taps.isNotEmpty())
        )
        TestId.THAW_WINDOW, TestId.P1_CAPTURE -> {
            // ⛔ 冻结期不能只显示"解龄"：守卫握着帧的时候，人最需要知道的是
            // "正在等合格解，不是卡死了"（12-10 的 B 段中位 4 秒、最长 33 秒）。
            val heldSec = snap.frames.count { it.thawHold }
            listOf(
                "解龄 ${ageText(snap.maxFixAgeMillis)}" to true,
                if (heldSec > 0) "正在等合格解（已等 ${heldSec}s）" to true
                else "点击 ${snap.taps.size} 次" to (snap.taps.isNotEmpty())
            )
        }
        TestId.FINGERPRINT -> listOf(
            "点击 ${snap.taps.size} 次（第 1 次应被拒）" to (snap.taps.isNotEmpty())
        )
        else -> listOf("帧 ${snap.frames.size}" to true)
    }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        parts.forEach { (text, ok) ->
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = if (ok) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

/** 解龄文案：`-1`（`ColdStartGate.UNKNOWN_AGE`）必须写"未知"，⛔ 不能写成 0s。 */
private fun ageText(millis: Long): String =
    if (millis < 0L) "未知" else "${millis / 1000}s"

@Composable
private fun ResultCard(verdict: TestVerdict, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // 0.6.1：右边界让出 TopEnd 角标面板（含「重设原点」格）——12-11 房间实测
            // ⑥ 引导条全屏宽把格子盖住，且格子正对「结束并判定」按钮，点原点点到了按钮。
            // 让位量与面板宽度同源（guideBarAvoidPanelFor 由 badgePanelWidthFor 派生，
            // R3 面板加宽后避让自动跟着加宽——避让不回归的构造性保证）。
            .padding(
                end = com.example.xiaofucamera.presentation.screen.guideBarAvoidPanelFor(
                    androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp
                )
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.96f))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            "已判定 · " + verdict.status.label,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = statusColor(verdict.status)
        )
        Text(verdict.headline, style = MaterialTheme.typography.bodyMedium)
        if (verdict.evidence.isNotEmpty()) {
            Text(
                verdict.evidence.joinToString("  ") { "${it.first}=${it.second}" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            "结果已写进 field_*.log（XC_Test）。需要截图时记得截一张，文件名带上测试项。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
        Button(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("知道了") }
    }
}
