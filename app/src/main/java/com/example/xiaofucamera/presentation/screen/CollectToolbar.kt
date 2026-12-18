package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.MapCollectRules

/**
 * 采集态工具栏骨架（块1，R1 拍板 B1-6 / B1-10）。
 *
 * 五项：手绘 / 轨迹 / 中心 / 回退 / 完成；风格沿用底栏（深色半透明 + 图标在上文字在下）。
 * 块1 手绘/轨迹只占位提示「块3开放」，不落点；回退空态禁用；完成 = 退出采集态。
 * 采集态下常驻按钮（定位/图层/拍照/工具）隐藏，只留本工具栏 + 退出（完成）。
 */
@Composable
fun CollectToolbar(
    targetLayerName: String?,
    tools: List<MapCollectRules.CollectTool>,
    onTool: (MapCollectRules.CollectToolId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val barBg = Color(0xFF0C1410).copy(alpha = 0.82f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(barBg)
            .navigationBarsPadding()
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (targetLayerName.isNullOrBlank()) "采集中" else "采集中 · $targetLayerName",
            color = Color.White.copy(alpha = 0.75f),
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(bottom = 1.dp)
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            tools.forEach { tool ->
                val tint = Color.White.copy(alpha = if (tool.enabled) 0.92f else 0.30f)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = tool.enabled) { onTool(tool.id) }
                        .padding(vertical = 1.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        iconOf(tool.id),
                        contentDescription = tool.label,
                        tint = tint,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = tool.label,
                        color = tint,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(top = 1.dp)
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
