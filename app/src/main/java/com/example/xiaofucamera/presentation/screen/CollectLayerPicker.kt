package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 可编辑图层选择栏（块1，R1 拍板 B1-7；块2a-1 R4 拍板 D 扩展）。
 *
 * 列出 GEOJSON + 新建 SHP 层：
 * - GEOJSON：空层也可选（首要素定几何类型）；
 * - SHP：空层可见但置灰，右侧标「空层 · 块3手绘开放」，点击只回调提示不进入采集；
 *   非空 SHP 层可选；
 * - 空态给文案 + 去图层管理。
 */
@Composable
fun CollectLayerPicker(
    layers: List<MapLayer>,
    onPick: (MapLayer) -> Unit,
    onDismiss: () -> Unit,
    onGoLayerManager: () -> Unit,
    onUnavailable: (String) -> Unit = {},
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val editable = MapCollectRules.editableLayers(layers)
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = "选择采集图层",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "只列点 / 线 / 面图层（GeoJSON 与 SHP 层）",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
            )
            if (editable.isEmpty()) {
                Text(
                    text = MapCollectRules.EMPTY_LAYER_HINT,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
                TextButton(onClick = onGoLayerManager) {
                    Text(MapCollectRules.GO_LAYER_MANAGER, fontSize = 13.sp)
                }
            } else {
                Column(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    editable.forEach { layer ->
                        val collectable = MapCollectRules.isCollectable(layer)
                        val hint = MapCollectRules.unavailableHint(layer)
                        val contentColor = if (collectable) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (collectable) onPick(layer)
                                    else onUnavailable(hint ?: MapCollectRules.HINT_SHP_EMPTY)
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Layers,
                                contentDescription = null,
                                tint = if (collectable) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                layer.name,
                                fontSize = 14.sp,
                                color = contentColor,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = hint ?: "${MapCollectRules.featureCountOf(layer)} 个要素",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }
}
