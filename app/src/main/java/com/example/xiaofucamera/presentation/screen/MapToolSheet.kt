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
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.MapToolSheetRules

/**
 * 地图页工具面板（块1，R1 拍板 UQ-04 / UQ-10）。
 *
 * 条目由 [MapToolSheetRules] 钉住：图例（面板内嵌）/ 设置 / 关于 / 授权说明。
 * AR / RTK 入口**不在此重复放**（AR 走图层菜单 / 相机内开关，RTK 走设置页）。
 * 条目点击 = 收起并调原回调（或同一函数），不另写实现。
 */
@Composable
fun MapToolSheet(
    legendGroups: List<LegendGroup>,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAbout: () -> Unit,
    onShowLicense: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var legendExpanded by remember { mutableStateOf(false) }
    val legendAvailable = legendGroups.isNotEmpty()
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp)
        ) {
            Text(
                text = "工具",
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.size(4.dp))
            MapToolSheetRules.sections(legendAvailable).forEach { (section, tools) ->
                Text(
                    text = section.label,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 10.dp, bottom = 2.dp)
                )
                tools.forEach { tool ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = tool.enabled) {
                                when (tool.id) {
                                    MapToolSheetRules.ToolId.LEGEND ->
                                        legendExpanded = !legendExpanded
                                    MapToolSheetRules.ToolId.SETTINGS -> {
                                        onDismiss()
                                        onOpenSettings()
                                    }
                                    MapToolSheetRules.ToolId.ABOUT -> {
                                        onDismiss()
                                        onOpenAbout()
                                    }
                                    MapToolSheetRules.ToolId.LICENSE -> {
                                        onDismiss()
                                        onShowLicense()
                                    }
                                }
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            iconOf(tool.id),
                            contentDescription = null,
                            tint = if (tool.enabled) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                tool.label,
                                fontSize = 14.sp,
                                color = if (tool.enabled) MaterialTheme.colorScheme.onSurface
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            tool.description?.let {
                                Text(
                                    it,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (tool.id == MapToolSheetRules.ToolId.LEGEND && legendExpanded) {
                        LegendInline(legendGroups)
                    }
                }
            }
        }
    }
}

/** 面板内嵌图例（UQ-04 拍板：图例进工具 BottomSheet，不再用 TopEnd 常驻小条）。 */
@Composable
private fun LegendInline(groups: List<LegendGroup>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 260.dp)
            .verticalScroll(rememberScrollState())
            .padding(start = 34.dp, bottom = 6.dp)
    ) {
        groups.forEachIndexed { index, group ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.size(4.dp))
            }
            Text(
                group.layerName,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            group.items.forEach { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(vertical = 2.dp)
                ) {
                    SymbolSwatch(
                        style = item.style,
                        kind = group.kind,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        item.label,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun iconOf(id: MapToolSheetRules.ToolId): ImageVector = when (id) {
    MapToolSheetRules.ToolId.LEGEND -> Icons.Default.List
    MapToolSheetRules.ToolId.SETTINGS -> Icons.Default.Settings
    MapToolSheetRules.ToolId.ABOUT -> Icons.Default.Info
    MapToolSheetRules.ToolId.LICENSE -> Icons.Default.Lock
}
