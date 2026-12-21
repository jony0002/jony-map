package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.CollectMenuRules
import com.example.xiaofucamera.core.MapCollectRules

/**
 * 采集态左下悬浮功能菜单（块2a-3，2026-12-21 拍板 F）。
 *
 * 位置：左下、底部留白与右下「拍照」按钮一致（[CollectMenuRules] 常量）；
 * 内容：上方小标签「采集中 · 层名」+ 竖排 5 钮（手绘 / 轨迹 / 中心 / 回退 / 完成，
 * 顺序/可用性/占位提示沿用 [MapCollectRules.toolbar]）；
 * 2a-3 只做菜单/选层：手绘/轨迹仍占位提示「块3开放」，回退空草稿禁用，中心=定位，完成=退出。
 */
@Composable
fun CollectMenu(
    targetLayerName: String?,
    tools: List<MapCollectRules.CollectTool>,
    onTool: (MapCollectRules.CollectToolId) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.Start
    ) {
        Text(
            text = CollectMenuRules.title(targetLayerName),
            color = MaterialTheme.colorScheme.onSurface,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .padding(start = 2.dp, bottom = 4.dp)
                .background(
                    MaterialTheme.colorScheme.surface.copy(alpha = 0.88f),
                    RoundedCornerShape(8.dp)
                )
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
        Column(
            modifier = Modifier
                .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(20.dp))
                .padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            tools.forEach { tool ->
                val tint = if (tool.enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                }
                Row(
                    modifier = Modifier
                        .clickable(enabled = tool.enabled) { onTool(tool.id) }
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        iconOf(tool.id),
                        contentDescription = tool.label,
                        tint = tint,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = tool.label,
                        color = tint,
                        fontSize = 11.sp,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .width(30.dp)
                    )
                }
            }
        }
    }
}

private fun iconOf(id: MapCollectRules.CollectToolId): ImageVector = when (id) {
    MapCollectRules.CollectToolId.DRAW -> Icons.Default.Edit
    MapCollectRules.CollectToolId.TRACK -> Icons.Outlined.Timeline
    MapCollectRules.CollectToolId.CENTER -> Icons.Default.MyLocation
    MapCollectRules.CollectToolId.BACK -> Icons.AutoMirrored.Filled.Undo
    MapCollectRules.CollectToolId.DONE -> Icons.Default.Check
}
