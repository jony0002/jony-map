package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.core.ar.ArSyncLogger
import com.example.xiaofucamera.core.ar.BridgeDatum
import com.example.xiaofucamera.core.log.CsvExporter
import com.example.xiaofucamera.core.log.FieldLog
import com.example.xiaofucamera.core.log.LogExporter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 现场工具面板（原「现场日志」；v0.2.6 加 3D 桥面基准）。
 *
 * ## 为什么是"一个面板"而不是再加几个角标
 *
 * 角标只有约 110dp 宽，已经塞了模式/诊断/工具三格 + 行走校准 + 对齐桥边 + 两个步进器。
 * 再往上加会挤到点不中（r47 的老问题）。所以把「导出」那一格改成**入口**，
 * 点开是一个对话框：会话标记、导出、3D 基准都在里面，按钮大、点得中。
 *
 * ## 会话标记解决什么
 *
 * 现场验收要「A 向 3 次、B 向 3 次，各取中位数」。靠时间戳猜切段，一旦中途停下喝水
 * 或多按了一次对齐，切段就错了——而错的中位数**看不出来**，它会安静地把结果拉偏几度。
 * 所以点一次写一行 `SESSION_START` + 标签，点一次写 `SESSION_END`，事后按标记切段。
 *
 * 标签只给 A向 / B向 / 不填 三档：现场戴手套打字不现实，而验收口径本来就只有这两向。
 *
 * ## 3D 桥面基准为什么在这里（v0.2.6 / P0-2）
 *
 * 它是"3D 线画在哪个高度"的唯一开关，但**平时不需要动**（默认跟随相机高程，最稳）。
 * 放在主角标上会诱导现场随手去点，所以收进工具面板，且面板里写清两种口径的差别。
 */
@Composable
fun LogPanelDialog(
    onDismiss: () -> Unit,
    /** 导出当前 CSV（SAF，走相机页已有的 launcher）。 */
    onExportCsv: () -> Unit,
    /** 当前 3D 桥面基准；null = 未标定。 */
    bridgeDatum: BridgeDatum? = null,
    /** 当前定位（用于显示"距标定点多远"）。 */
    currentLatDeg: Double = Double.NaN,
    currentLonDeg: Double = Double.NaN,
    /** 用当前定位标定；返回是否成功。 */
    onCalibrateDatum: () -> Boolean = { false },
    onClearDatum: () -> Unit = {}
) {
    val context = LocalContext.current
    val logger = ArSyncLogger.latest()
    var label by remember { mutableStateOf("A向") }
    var sessionOpen by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("现场工具") },
        text = {
            // ⚠️ 结构：**滚动区 + 固定反馈条**（v0.2.7 / P0-3）。
            //
            // 原来 `toast` 是滚动内容区的最后一项，而面板内容比一屏高——点「用当前定位
            // 标定」时那行字在可视区**外面**，现场看到的就是"点了没任何反应"
            // （第 2 次上桥的原话）。反馈不能跟内容一起滚走。
            Column {
                Column(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                Text(
                    "日志按天落盘，目录：\n" +
                        "Android/data/com.example.xiaofucamera/files/logs/",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "运行日志：${FieldLog.currentFile()?.name ?: "（本次还没写）"}\n" +
                        "同步采样：${logger?.currentFile()?.name ?: "（进过 AR 页才写）"}",
                    style = MaterialTheme.typography.bodySmall
                )

                // ---- 会话标记 ----
                Text("会话标记（按 A/B 切段，不用时间戳猜）", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("A向", "B向", "不填").forEach { option ->
                        val selected = label == option
                        TextButton(onClick = { label = option }) {
                            Text(
                                text = if (selected) "● $option" else "○ $option",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = {
                        val l = if (label == "不填") "" else label
                        logger?.markSession(start = true, label = l)
                        sessionOpen = true
                        toast = "已标记开始${if (l.isNotEmpty()) "（$l）" else ""}"
                    }) { Text("开始标记") }
                    TextButton(onClick = {
                        val l = if (label == "不填") "" else label
                        logger?.markSession(start = false, label = l)
                        sessionOpen = false
                        toast = "已标记结束${if (l.isNotEmpty()) "（$l）" else ""}"
                    }) { Text("结束标记") }
                }
                Text(
                    if (sessionOpen) "当前有一段落未结束（再点「结束标记」才闭合）" else "当前无进行中的段",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (sessionOpen) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                // ---- 3D 桥面基准（P0-2）----
                Text("3D 桥面基准（只影响带顶点 z 的要素）", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = bridgeDatum?.let {
                        val time = if (it.calibratedAtMillis > 0L) {
                            SimpleDateFormat("MM-dd HH:mm", Locale.ROOT)
                                .format(Date(it.calibratedAtMillis))
                        } else {
                            ""
                        }
                        "当前：" + it.label(time, it.distanceToM(currentLatDeg, currentLonDeg))
                    } ?: "当前：未标定（3D 线跟随相机高程）",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (bridgeDatum == null) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary
                    }
                )
                Text(
                    "未标定：相对高差 = z − 机高，与 GPS 高程无关，**站着看最稳**，但跨启动不可对位。\n" +
                        "已标定：绝对高程 = 基准 + z，可跨启动对位，但相机 GPS 高程噪声（±3~10m）会进画面。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = {
                        // 成功与否只看返回值；写进去之后 bridgeDatum 参数会随 ViewModel
                        // 的 StateFlow 回流，面板自然刷新（不在本地另存一份，免得两处不同步）
                        val ok = onCalibrateDatum()
                        toast = if (ok) {
                            "已标定（站到桥面上标才准）"
                        } else {
                            "标定失败：当前无定位或本次定位不含海拔"
                        }
                    }) { Text("用当前定位标定") }
                    if (bridgeDatum != null) {
                        TextButton(onClick = {
                            onClearDatum()
                            toast = "已清除，3D 线改为跟随相机高程"
                        }) { Text("清除") }
                    }
                }
                Text(
                    "⚠️ 必须**站在桥面上**点标定：站在岸上标 = 把基准标到岸上，整条线会整体偏一个岸桥高差。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // ---- 导出 ----
                Text("导出", style = MaterialTheme.typography.titleSmall)
                Text(
                    "「导出日志」把 logs/ 整个打成 zip 放到**下载**目录，文件管理器直接可见；\n" +
                        "「CSV 存到下载」只把当天的同步采样 CSV 原样复制一份到**下载**（不打包，Excel 直接开）；\n" +
                        "「只导 CSV」走系统文件选择器（给需要另存到别处的人）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(onClick = {
                        // v0.3.6：Android 11 起「文件管理」看不到 Android/data，
                        // 现场要拿走当天 CSV 只能靠这一下（不再需要数据线）。
                        val r = CsvExporter.exportToday(context, FieldLog.logDir())
                        toast = if (r.ok) {
                            "已复制 ${r.sourceName} → ${r.message}"
                        } else {
                            "CSV 导出失败：${r.message}"
                        }
                    }) { Text("CSV 存到下载") }
                }
                Text(
                    "⚠️ CSV 原文件在应用私有目录（Android/data/…/files/logs/），" +
                        "Android 11 起系统文件管理与电脑都看不到——这就是「现场找不到 CSV」的原因，文件并没有丢。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                }  // ← 滚动区结束（反馈条在滚动区外，见上方注释）

                // ---- 固定反馈条：任何按钮的结果都落在这里，永远可见 ----
                toast?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val result = LogExporter.export(context, FieldLog.logDir())
                toast = if (result.ok) {
                    String.format(
                        Locale.CHINA,
                        "已导出 %d 个文件 → %s",
                        result.fileCount,
                        result.message
                    )
                } else {
                    "导出失败：${result.message}"
                }
            }) { Text("导出日志（zip→下载）") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onExportCsv) { Text("只导 CSV") }
                TextButton(onClick = onDismiss) { Text("关闭") }
            }
        }
    )
}
