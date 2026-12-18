package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.core.SpotFeatureMapper
import com.example.xiaofucamera.data.parser.dbf.DbfUniqueStats

/** 图斑 ID 字段选择器按图层名的记忆键（SharedPreferences 名）。 */
const val SPOT_ID_FIELD_PREFS = "v11_spot_id_fields"

/**
 * 图斑 ID 字段选择器（v0.2.2 追加批次第 2 件：唯一值预检体系）。
 *
 * - **字段按 DBF 原始顺序显示**：不排序、无星标推荐（用户裁定：OBJECTID 类
 *   ID 字段通常在首位，推荐策略只会把真正可用的字段挤下去）；
 * - 每行右侧显示唯一值数预览（[DbfUniqueStats.preview]，有界
 *   [DbfUniqueStats.PREVIEW_CAP]，到顶显示 500+）；
 * - 「确定」不直接生效：调用方先跑 [DbfUniqueStats.exact] 硬校验，
 *   有重复值则弹拒绝框（唯一值字段是归档正确性的前提）。
 */
@Composable
fun FieldSelectorDialog(
    layerName: String,
    fields: List<Pair<String, Char>>,
    uniqueCounts: Map<String, Int>,
    recordCount: Int,
    rememberedField: String?,
    onDismiss: () -> Unit,
    onConfirm: (field: String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = androidx.compose.ui.graphics.Color(SpotFeatureMapper.SPOT_STROKE_COLOR)
    // 原始顺序（不排序、不推荐）；记忆字段只作初始选中
    val ordered = fields
    var selected by remember(ordered) {
        mutableStateOf(
            rememberedField?.takeIf { f -> ordered.any { it.first == f } }
                ?: ordered.firstOrNull()?.first
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择图斑 ID 字段", style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(
                    "「$layerName」共 ${fields.size} 个字段、$recordCount 条记录。" +
                        "该字段值将作为照片归档目录名（${layerName}/{字段值}/），必须是唯一值字段。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Box(Modifier.height(360.dp)) {
                    LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(ordered) { _, field ->
                            val (name, type) = field
                            val count = uniqueCounts[name] ?: 0
                            val isSel = name == selected
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isSel) MaterialTheme.colorScheme.secondaryContainer
                                        else MaterialTheme.colorScheme.surface,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable { selected = name }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSel) accent else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "$type",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    // 0 = 预览未就绪（仍在统计中）→ 显示 —
                                    when {
                                        count <= 0 -> "—"
                                        count >= DbfUniqueStats.PREVIEW_CAP -> "500+"
                                        else -> "$count"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = selected != null,
                onClick = { selected?.let(onConfirm) }
            ) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
        modifier = modifier
    )
}
