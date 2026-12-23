package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.LayerManagerBarRules
import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 图层管理底部四项（块1，R1 拍板 UQ-07 / UQ-09 / B1-8；块2a-1 新建改为 SHP 空层）。
 *
 * 新建 / 导入 / 添加 / 导出；原右上「+」归导入并移到底部。
 * 新建弹 [NewLayerDialog]（名称 + 点/线/面 + 字段表 → 空 SHP 文件组）；导出空层禁用；
 * 添加的数据源 = 图层库（块2a 前不可用，点不可用/置灰）。
 */
@Composable
fun LayerManagerBar(
    layers: List<MapLayer>,
    importing: Boolean,
    vectorWorkBusy: Boolean,
    onNewLayer: (LayerDraft) -> Unit,
    onImport: () -> Unit,
    onAddFromLibrary: () -> Unit,
    onExport: (MapLayer) -> Unit,
    /** 主库可导出（flag 开且有主库层）→ 「导出」点击分流到 MapZone 式多选对话框（12-23 拍板）。 */
    mainDbExportable: Boolean = false,
    onExportMainDbClick: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val exportable = LayerManagerBarRules.exportableLayers(layers)
    val items = LayerManagerBarRules.items(
        importing = importing,
        vectorLayerBusy = vectorWorkBusy,
        exportableCount = exportable.size,
        hasLibraryLayers = false,
    )
    var showNewDialog by remember { mutableStateOf(false) }
    var showExportPicker by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val tint = if (item.enabled) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                // 主库可导出时「导出」恒亮（主库层不在 exportable GEOJSON 判定里）
                val clickable = item.enabled || (item.id == LayerManagerBarRules.ItemId.EXPORT && mainDbExportable)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = clickable) {
                            when (item.id) {
                                LayerManagerBarRules.ItemId.NEW -> showNewDialog = true
                                LayerManagerBarRules.ItemId.IMPORT -> onImport()
                                LayerManagerBarRules.ItemId.ADD -> onAddFromLibrary()
                                LayerManagerBarRules.ItemId.EXPORT -> {
                                    if (mainDbExportable) {
                                        onExportMainDbClick()
                                    } else if (exportable.size == 1) {
                                        onExport(exportable.first())
                                    } else {
                                        showExportPicker = true
                                    }
                                }
                            }
                        }
                        .padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        iconOf(item.id),
                        contentDescription = item.label,
                        tint = if (clickable) MaterialTheme.colorScheme.primary else tint,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = item.label,
                        color = if (clickable) MaterialTheme.colorScheme.primary else tint,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }

    if (showNewDialog) {
        NewLayerDialog(
            existing = layers.map { it.name },
            onDismiss = { showNewDialog = false },
            onConfirm = { draft ->
                showNewDialog = false
                onNewLayer(draft)
            }
        )
    }
    if (showExportPicker) {
        ExportTargetDialog(
            layers = exportable,
            onDismiss = { showExportPicker = false },
            onPick = { layer ->
                showExportPicker = false
                onExport(layer)
            }
        )
    }
}

/** 导出目标层选择（多个非空 GEOJSON 层时弹出；仅一个时直接导出）。 */
@Composable
private fun ExportTargetDialog(
    layers: List<MapLayer>,
    onDismiss: () -> Unit,
    onPick: (MapLayer) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择导出图层", fontSize = 15.sp) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                layers.forEach { layer ->
                    Text(
                        text = "${layer.name}（${layer.features.size} 个要素）",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(layer) }
                            .padding(vertical = 10.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消", fontSize = 13.sp) }
        }
    )
}

/**
 * 主库导出对话框（12-23 拍板，MapZone 策略参考）：
 * 图层多选（「所有」全选框）+ 格式下拉（db/SHAP/KML——db=整工程干净副本，电脑端可直读；
 * SHP=每层一组五件到 `<文件名>/` 子目录；KML=多层合成单文件）+ 文件名（默认
 * `默认工程_yyyyMMddHHmm`）→ 导出。
 */
@Composable
fun MainDbExportDialog(
    layers: List<MapLayer>,
    defaultFileName: String,
    onDismiss: () -> Unit,
    onExport: (layerNames: List<String>, format: String, fileName: String, attachPhotos: Boolean) -> Unit,
) {
    val selected = remember { mutableStateMapOf<String, Boolean>().apply {
        layers.forEach { put(it.name, false) }
    } }
    val allChecked = layers.isNotEmpty() && layers.all { selected[it.name] == true }
    var format by remember { mutableStateOf(
        com.example.xiaofucamera.data.store.MainDbBridge.ExportFormat.SHP
    ) }
    var fileName by remember { mutableStateOf(defaultFileName) }
    var formatMenuOpen by remember { mutableStateOf(false) }
    // 「导出附件」（MapZone 同款开关，拍板 d013）：勾选后按勾选图层复制 DCIM/JonyMap 照片
    // 到 附件/<图层>/<唯一值>/——复制非移动，App 归档链不断。
    var attachPhotos by remember { mutableStateOf(false) }
    val anySelected = selected.values.any { it }
    val formatLabel = when (format) {
        com.example.xiaofucamera.data.store.MainDbBridge.ExportFormat.DB -> "db"
        com.example.xiaofucamera.data.store.MainDbBridge.ExportFormat.SHP -> "SHP"
        else -> "KML"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导出主库图层", fontSize = 15.sp) },
        text = {
            Column {
                // 「所有」全选行（MapZone 同款）
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            val target = !allChecked
                            layers.forEach { selected[it.name] = target }
                        }
                        .padding(vertical = 4.dp)
                ) {
                    Checkbox(
                        checked = allChecked,
                        onCheckedChange = { target ->
                            layers.forEach { layer -> selected[layer.name] = target }
                        }
                    )
                    Text("所有", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                }
                Column(
                    modifier = Modifier
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    layers.forEach { layer ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selected[layer.name] = !(selected[layer.name] ?: false) }
                                .padding(vertical = 2.dp)
                        ) {
                            Checkbox(
                                checked = selected[layer.name] ?: false,
                                onCheckedChange = { selected[layer.name] = it }
                            )
                            Text(
                                "${layer.name}（${layer.features.size} 个要素）",
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                // 导出格式（db / SHP / KML）
                Text("导出格式", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box {
                    OutlinedButton(
                        onClick = { formatMenuOpen = true },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(formatLabel, fontSize = 13.sp)
                    }
                    DropdownMenu(expanded = formatMenuOpen, onDismissRequest = { formatMenuOpen = false }) {
                        com.example.xiaofucamera.data.store.MainDbBridge.ExportFormat.ALL.forEach { f ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when (f) {
                                            com.example.xiaofucamera.data.store.MainDbBridge.ExportFormat.DB -> "db（整工程，电脑可直读）"
                                            com.example.xiaofucamera.data.store.MainDbBridge.ExportFormat.SHP -> "SHP"
                                            else -> "KML"
                                        },
                                        fontSize = 13.sp
                                    )
                                },
                                onClick = {
                                    format = f
                                    formatMenuOpen = false
                                }
                            )
                        }
                    }
                }
                if (format == com.example.xiaofucamera.data.store.MainDbBridge.ExportFormat.DB) {
                    Text(
                        "db = 整个工程主库的干净副本（所选图层忽略）",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("文件名称", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(8.dp))
                // 导出附件开关（MapZone 同款；勾选图层有照片时复制到 附件/<图层>/<唯一值>/）
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { attachPhotos = !attachPhotos }
                ) {
                    Text(
                        "导出附件（照片复制到 附件/）",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    Switch(checked = attachPhotos, onCheckedChange = { attachPhotos = it })
                }
            }
        },
        confirmButton = {
            Button(
                enabled = anySelected || format == com.example.xiaofucamera.data.store.MainDbBridge.ExportFormat.DB,
                onClick = {
                    onExport(
                        selected.filterValues { it }.keys.toList(),
                        format,
                        fileName,
                        attachPhotos,
                    )
                }
            ) { Text("导出") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", fontSize = 13.sp) }
        }
    )
}

private fun iconOf(id: LayerManagerBarRules.ItemId): ImageVector = when (id) {
    LayerManagerBarRules.ItemId.NEW -> Icons.Default.Add
    LayerManagerBarRules.ItemId.IMPORT -> Icons.Default.FileDownload
    LayerManagerBarRules.ItemId.ADD -> Icons.Default.PlaylistAdd
    LayerManagerBarRules.ItemId.EXPORT -> Icons.Default.FileUpload
}
