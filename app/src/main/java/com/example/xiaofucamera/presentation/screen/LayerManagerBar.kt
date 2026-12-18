package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 图层管理底部四项（块1，R1 拍板 UQ-07 / UQ-09 / B1-8）。
 *
 * 新建 / 导入 / 添加 / 导出；原右上「+」归导入并移到底部。
 * 新建只输名称、不选几何类型（首要素定类型）；导出空层禁用；
 * 添加的数据源 = 图层库（块2a 前不可用，点不可用/置灰）。
 */
@Composable
fun LayerManagerBar(
    layers: List<MapLayer>,
    importing: Boolean,
    vectorWorkBusy: Boolean,
    onNewLayer: (String) -> Unit,
    onImport: () -> Unit,
    onAddFromLibrary: () -> Unit,
    onExport: (MapLayer) -> Unit,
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
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = item.enabled) {
                            when (item.id) {
                                LayerManagerBarRules.ItemId.NEW -> showNewDialog = true
                                LayerManagerBarRules.ItemId.IMPORT -> onImport()
                                LayerManagerBarRules.ItemId.ADD -> onAddFromLibrary()
                                LayerManagerBarRules.ItemId.EXPORT -> {
                                    if (exportable.size == 1) {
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
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = item.label,
                        color = tint,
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
            onConfirm = { name ->
                showNewDialog = false
                onNewLayer(name)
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

/** 新建图层：只输名称、不选几何类型（`MapLayer` 无几何类型字段，首要素定类型）。 */
@Composable
private fun NewLayerDialog(
    existing: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val error = LayerManagerBarRules.validateNewLayerName(input, existing)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建图层", fontSize = 15.sp) },
        text = {
            Column {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    label = { Text("图层名称", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null && input.isNotEmpty()) {
                    Text(
                        error,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = error == null,
                onClick = { onConfirm(input.trim()) }
            ) { Text("确定", fontSize = 13.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", fontSize = 13.sp) }
        }
    )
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

private fun iconOf(id: LayerManagerBarRules.ItemId): ImageVector = when (id) {
    LayerManagerBarRules.ItemId.NEW -> Icons.Default.Add
    LayerManagerBarRules.ItemId.IMPORT -> Icons.Default.FileDownload
    LayerManagerBarRules.ItemId.ADD -> Icons.Default.PlaylistAdd
    LayerManagerBarRules.ItemId.EXPORT -> Icons.Default.FileUpload
}
