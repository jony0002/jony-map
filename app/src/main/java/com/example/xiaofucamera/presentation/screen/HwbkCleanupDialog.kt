package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.HwbkBackupRules
import com.example.xiaofucamera.domain.model.HwbkBackup
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 华为原图备份清理对话框（v0.2.3 批复，hwbk 方案 B）。
 *
 * 设计约束（用户原话「列清单+时间戳，勾选才删」）：
 * 1. **只列不删**：打开只刷新清单，任何删除都必须先在清单里勾选；
 * 2. **二次确认**：勾选后点删除还要再确认一次（沿用项目删除纪律）；
 * 3. **如实反馈**：删失败（API 29+ 可能拒绝删公共目录隐藏文件）由 ViewModel 走
 *    错误提示，本对话框不谎报「已清理」。
 *
 * 为什么要这个入口：`.hwbk` 是**被删除照片的本体**——华为图库把用户删掉的照片改名成
 * 点开头的 `.原名.hwbk` 藏起来，这就是系统「图库 → 最近删除」的内容（清空回收站会一并
 * 消失）。r35 真机实证推翻了旧定性「水印前原图」：14 个历史备份抽检都带完整水印，
 * 且今天只拍不删时零生成、一删照片就生成。**删掉它 = 永久丢弃这张已删照片的最后恢复机会。**
 */
@Composable
fun HwbkCleanupDialog(
    backups: List<HwbkBackup>,
    busy: Boolean,
    safAuthorized: Boolean = false,
    onRefresh: () -> Unit,
    onAuthorize: () -> Unit = {},
    onDelete: (List<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    // 勾选态：key = 绝对路径（路径唯一；文件名可能重名）
    val checked = remember { mutableStateMapOf<String, Boolean>() }
    var confirmOpen by remember { mutableStateOf(false) }
    val selected = backups.filter { checked[it.path] == true }
    val totalBytes = backups.sumOf { it.sizeBytes }
    val selectedBytes = selected.sumOf { it.sizeBytes }
    val timeFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA) }

    if (!confirmOpen) AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("最近删除备份（.hwbk）", fontSize = 16.sp) },
        text = {
            Column {
                Text(
                    "这些是你删除过的照片本体：华为图库把被删照片改名成点开头的 .hwbk 藏在这里，" +
                        "也就是系统「最近删除」里的内容。手机相册看不到，只有接电脑或在这里才能看到。\n" +
                        "删除备份 = 永久丢弃这些已删照片的最后一次恢复机会。",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    if (backups.isEmpty()) {
                        if (busy) "正在扫描…" else "未发现备份"
                    } else {
                        "共 ${backups.size} 个 · ${HwbkBackupRules.formatSize(totalBytes)}" +
                            if (selected.isEmpty()) "" else
                                "　已选 ${selected.size} 个 · ${HwbkBackupRules.formatSize(selectedBytes)}"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                // r36：EMUI 的 sdcardfs 按「包归属」拦第三方删除（真机 errno=13 EACCES），
                // 这些文件归图库所有，只有用户授权的 SAF 目录才能删。未授权时不藏这条，
                // 否则用户点了删除只会得到「失败」却不知道为什么。
                if (!safAuthorized && backups.isNotEmpty()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "系统限制：删除前需一次性授权照片目录",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                        TextButton(onClick = onAuthorize) { Text("去授权", fontSize = 11.sp) }
                    }
                }
                if (backups.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = {
                                val allChecked = checked.count { it.value } == backups.size
                                backups.forEach { checked[it.path] = !allChecked }
                            },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 4.dp, vertical = 0.dp
                            )
                        ) {
                            Text(
                                if (checked.count { it.value } == backups.size) "全不选" else "全选",
                                fontSize = 11.sp
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                        TextButton(
                            onClick = onRefresh,
                            enabled = !busy,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(
                                horizontal = 4.dp, vertical = 0.dp
                            )
                        ) {
                            Text("重新扫描", fontSize = 11.sp)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(backups, key = { it.path }) { backup ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) {
                                        checked[backup.path] = checked[backup.path] != true
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = checked[backup.path] == true,
                                    onCheckedChange = { on ->
                                        checked[backup.path] = on
                                    },
                                    enabled = !busy,
                                    modifier = Modifier.size(30.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        backup.originalName,
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        timeFormat.format(Date(backup.capturedAtMillis)) +
                                            "　" + HwbkBackupRules.formatSize(backup.sizeBytes),
                                        fontSize = 9.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        "清理不会影响已生成的水印照片；被删掉的是这些已删照片在「最近删除」里的最后副本。",
                        fontSize = 9.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { confirmOpen = true },
                enabled = selected.isNotEmpty() && !busy
            ) {
                Text(
                    if (selected.isEmpty()) "删除所选" else "删除所选（${selected.size}）",
                    color = if (selected.isEmpty()) {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.error
                    },
                    fontSize = 13.sp
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭", fontSize = 13.sp) }
        }
    )

    // 二次确认：删除不可恢复，勾选之外的这一道不能省
    if (confirmOpen) {
        AlertDialog(
            onDismissRequest = { confirmOpen = false },
            title = { Text("确认删除", fontSize = 15.sp) },
            text = {
                Text(
                    "将删除 ${selected.size} 个最近删除备份" +
                        "（${HwbkBackupRules.formatSize(selectedBytes)}）。\n" +
                        "这会把这些已删照片的最后恢复机会一并丢弃，删除后无法恢复。\n" +
                        "如果这批照片在电脑上还没有底片，请先导出。",
                    fontSize = 12.sp
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmOpen = false
                        val paths = HwbkBackupRules.selectedPaths(
                            backups.map { it.path }, selected.map { it.path }.toSet()
                        )
                        // 勾选态就地清掉，清单刷新后不会残留「已选已删」的假象
                        selected.forEach { checked.remove(it.path) }
                        onDelete(paths)
                    }
                ) {
                    Text("确认删除", color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmOpen = false }) { Text("取消", fontSize = 13.sp) }
            }
        )
    }
}
