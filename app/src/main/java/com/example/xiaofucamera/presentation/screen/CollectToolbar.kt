package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.outlined.Adjust
import androidx.compose.material.icons.outlined.Square
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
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
 * 12-22 拍板修订：图层行的「换层」= MapZone 式下拉选层（[CollectLayerDropdown]），
 * 只列图层管理器里的可采 SHP 层——不再打开图层管理面板。
 */
@Composable
fun CollectPanel(
    targetLayerName: String?,
    geometryType: FeatureType?,
    tools: List<MapCollectRules.CollectTool>,
    onTool: (MapCollectRules.CollectToolId) -> Unit,
    layerOptions: List<CollectLayerOption>,
    onSelectLayer: (CollectLayerOption) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var layerMenuOpen by remember { mutableStateOf(false) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CollectPanelBg)
            .navigationBarsPadding()
    ) {
        // 上层：图层选择行（点击弹下拉换层；✕ 关闭面板）。
        // 行外套 Box：下拉 Popup 锚在行的 BottomStart → 弹层出现在图层行上方（MapZone 同款）
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = CollectMenuRules.PANEL_LAYER_ROW_DP.dp)
                    .clickable(onClick = { layerMenuOpen = true })
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // 12-22 拍板：未选层（geometryType=null）时**不显示几何图标**——「未设置当前编辑图层」
                // 前面不放占位图标；选层后图标与图层管理器同一套
                if (geometryType != null) {
                    Icon(
                        geometryIconOf(geometryType),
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
            // 图层行下拉（MapZone ShowEditableLayersPopupWindow 策略：点击图层行弹可采层列表）
            CollectLayerDropdown(
                expanded = layerMenuOpen,
                options = layerOptions,
                currentLayerName = targetLayerName,
                onSelect = {
                    layerMenuOpen = false
                    onSelectLayer(it)
                },
                onDismiss = { layerMenuOpen = false },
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
    // 12-22 晚拍板：当前绘制方式**选中高亮**（MapZone Q0 同策略：选中项渲染选中色，
    // 用与下拉选中指示条同一支蓝 CollectMenuSelectedBar）；未选中维持白。
    val tint = when {
        tool.selected -> CollectMenuSelectedBar
        tool.enabled -> Color.White.copy(alpha = 0.92f)
        else -> Color.White.copy(alpha = 0.30f)
    }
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

/**
 * 目标层几何类型 → 面板图层行/下拉图标——**与图层管理器同一套**
 * （LayerManagerPanel.shapeIconOfFeatures：点 Adjust / 线 Timeline / 面 Square）。
 * 12-22 拍板：编辑图层图标和图层管理器要一致。判不出几何 → Square（legacyIcon SHP 兜底同款）。
 */
private fun geometryIconOf(type: FeatureType?): ImageVector = when (type) {
    FeatureType.POINT -> Icons.Outlined.Adjust
    FeatureType.LINE -> Icons.Outlined.Timeline
    FeatureType.POLYGON -> Icons.Outlined.Square
    null -> Icons.Outlined.Square
}

/**
 * 下拉选层项（12-22 拍板修订）：编辑入口 = MapZone 式下拉，只列图层管理器里的
 * 可采 SHP 层（[com.example.xiaofucamera.core.MapCollectRules.isCollectable]）。
 */
data class CollectLayerOption(
    val id: String,
    val name: String,
    val geometryType: FeatureType?,
)

/** 下拉选中行左侧指示条颜色（MapZone PopAdapter2 选中色 -15693589 = 0xFF1191CB）。 */
internal val CollectMenuSelectedBar = Color(0xFF1191CB)

/**
 * MapZone 式可采层下拉（参照 `ShowEditableLayersPopupWindow` + `item_list_layer_editable_adapter`）：
 * 宽 200dp、行高 45dp、最多 5 项可滚、行 = [3dp 选中指示条][16dp 几何图标][层名]；
 * 当前目标层指示条高亮。锚定在调用处 [Box] 的 BottomStart——弹层出现在锚点**上方**
 * （Popup bottom 对齐锚点 bottom），与 MapZone 弹层盖在工具条上方的行为一致。
 *
 * 12-25 D-A10-01 修复（decisions §2.43）：Column 之前只设 `heightIn(max = 45.dp * 5)` 而无
 * `verticalScroll`，可采层 >5 时第 6 项起被裁且滑动无效（LYA-AL00 上 `p2a10_empty` 排第 6 不可达）。
 * 现保留 max 高度（仍最多露 5 行）并加 `verticalScroll(rememberScrollState())` 使超出部分可滚动。
 * 源码钉：`CollectLayerDropdownSourceTest` 锁两个 modifier 并存。
 */
@Composable
fun CollectLayerDropdown(
    expanded: Boolean,
    options: List<CollectLayerOption>,
    currentLayerName: String?,
    onSelect: (CollectLayerOption) -> Unit,
    onDismiss: () -> Unit,
) {
    if (!expanded) return
    Popup(
        alignment = Alignment.BottomStart,
        onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true)
    ) {
        Column(
            modifier = Modifier
                .width(200.dp)
                .heightIn(max = 45.dp * 5)
                .background(CollectPanelBg.copy(alpha = 0.95f), RoundedCornerShape(8.dp))
                .padding(vertical = 4.dp)
                .verticalScroll(rememberScrollState())
        ) {
            options.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(45.dp)
                        .clickable { onSelect(option) }
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .width(3.dp)
                            .height(24.dp)
                            .background(
                                if (option.name == currentLayerName) CollectMenuSelectedBar
                                else Color.Transparent
                            )
                    )
                    Spacer(Modifier.width(6.dp))
                    geometryIconOf(option.geometryType)?.let { icon ->
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.9f),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = option.name,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}
