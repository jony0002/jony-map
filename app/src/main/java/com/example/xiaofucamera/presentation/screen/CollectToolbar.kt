package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.Square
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
import com.example.xiaofucamera.core.CollectMenuRules
import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.domain.model.FeatureType

/**
 * 采集态底栏与悬浮钮共用深色半透明背景——「属性」底栏（[MapBottomBar]）同款口径，
 * 深色半透明压在地图上，浅色主题下表现一致（MapZone 参照值 #99000000）。
 */
internal val CollectPanelBg = Color(0xFF0C1410).copy(alpha = 0.82f)

/**
 * 采集态底部工具面板（2026-12-22 拍板，对齐 MapZone `fragment_create_tools` 结构）：
 *
 * - 上层行（44dp）= 图层选择：几何类型图标 + 目标层名 + 下拉 ▼（整行点击弹选层栏换层）；
 *   面板右上角 = 关闭 ✕（点击等同「完成」：草稿非空先提交写回，成功后退出采集态）；
 * - 下层行（42dp）= 工具横排：手绘 / 轨迹 / 中心 / 回退 / 完成，图标在上文字在下，
 *   顺序/可用性沿用 [MapCollectRules.toolbar]；禁用项整体降透明度。
 *
 * 视觉：整条深色半透明底（[CollectPanelBg]），贴屏幕底边并延伸到导航条之下。
 * 12-22 追加拍板：整体压低（44/42，行内 padding 收紧）——「尽量像 MapZone 一样低一点」。
 */
@Composable
fun CollectPanel(
    targetLayerName: String?,
    geometryType: FeatureType?,
    tools: List<MapCollectRules.CollectTool>,
    onTool: (MapCollectRules.CollectToolId) -> Unit,
    onLayerRowClick: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CollectPanelBg)
            .navigationBarsPadding()
    ) {
        // 上层：图层选择行（点击弹选层栏换层；✕ 关闭面板）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CollectMenuRules.PANEL_LAYER_ROW_DP.dp)
                .clickable(onClick = onLayerRowClick)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            geometryIconOf(geometryType)?.let { icon ->
                Icon(
                    icon,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
            }
            // 内层 Row 吃满 ✕ 之前的全部空间：层名只占实际宽度、▼ 紧跟其后
            //（12-22 批复：三角不远离层名）；层名过长时在行内截断，✕ 恒靠右
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = targetLayerName ?: "",
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                Spacer(Modifier.width(2.dp))
                Icon(
                    Icons.Default.ArrowDropDown,
                    contentDescription = "选择采集图层",
                    tint = Color.White.copy(alpha = 0.7f),
                    modifier = Modifier.size(24.dp)
                )
            }
            Icon(
                Icons.Default.Close,
                contentDescription = "关闭",
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .size(26.dp)
                    .clickable(onClick = onClose)
            )
        }
        // 下层：工具横排行（压低：无行级垂直 padding，靠 item 内容自适应）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = CollectMenuRules.PANEL_TOOLS_ROW_DP.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tools.forEach { tool ->
                CollectToolItem(
                    tool = tool,
                    onTool = onTool,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CollectToolItem(
    tool: MapCollectRules.CollectTool,
    onTool: (MapCollectRules.CollectToolId) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = Color.White.copy(alpha = if (tool.enabled) 0.92f else 0.30f)
    Column(
        modifier = modifier
            .clickable(enabled = tool.enabled) { onTool(tool.id) },
        horizontalAlignment = Alignment.CenterHorizontally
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
            fontSize = 10.sp,
            maxLines = 1,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}

private fun iconOf(id: MapCollectRules.CollectToolId): ImageVector = when (id) {
    MapCollectRules.CollectToolId.DRAW -> Icons.Default.Edit
    MapCollectRules.CollectToolId.TRACK -> Icons.Outlined.Timeline
    MapCollectRules.CollectToolId.CENTER -> Icons.Default.MyLocation
    MapCollectRules.CollectToolId.BACK -> Icons.AutoMirrored.Filled.Undo
    MapCollectRules.CollectToolId.DONE -> Icons.Default.Check
}

/** 目标层几何类型 → 面板图层行图标；类型未知返回 null（不占位）。 */
private fun geometryIconOf(type: FeatureType?): ImageVector? = when (type) {
    FeatureType.POINT -> Icons.Default.LocationOn
    FeatureType.LINE -> Icons.Outlined.Timeline
    FeatureType.POLYGON -> Icons.Outlined.Square
    null -> null
}
