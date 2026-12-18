package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.LayerPanelRules
import com.example.xiaofucamera.core.symbol.LegendItem

/** 图例里的一个图层分组（一个 UNIQUE 图层 = 一组）。 */
data class LegendGroup(
    val layerName: String,
    val kind: LayerPanelRules.ShapeKind,
    val items: List<LegendItem>,
)

/**
 * 地图图例（r55c）：**只读**，与地图/分类表共用同一份 [com.example.xiaofucamera.domain.model.SymbolStyle]。
 *
 * 为什么默认收起成一个「图例」小按钮：外业看图的屏幕本来就小，图例常驻会一直压着
 * 地块边界。需要对照颜色时点一下，看完再点收起。
 *
 * 只显示"可见 + 分类模式 + 表非空"的图层；全部都不满足时整个按钮不出现
 * （单一符号的图层不需要图例，那句"蓝色 = 这个图层"是废话）。
 */
@Composable
fun MapLegendOverlay(
    groups: List<LegendGroup>,
    modifier: Modifier = Modifier,
) {
    if (groups.isEmpty()) return
    var expanded by remember { mutableStateOf(false) }

    Column(modifier = modifier, horizontalAlignment = Alignment.End) {
        Box(
            modifier = Modifier
                .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(16.dp))
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = if (expanded) "收起图例" else "图例",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFF333333),
            )
        }
        if (expanded) {
            Spacer(Modifier.size(6.dp))
            Column(
                modifier = Modifier
                    .width(180.dp)
                    .heightIn(max = 320.dp)
                    .background(Color.White.copy(alpha = 0.95f), RoundedCornerShape(10.dp))
                    .border(1.dp, Color(0x33000000), RoundedCornerShape(10.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                groups.forEachIndexed { index, group ->
                    if (index > 0) {
                        HorizontalDivider(color = Color(0x22000000))
                        Spacer(Modifier.size(2.dp))
                    }
                    Text(
                        text = group.layerName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color(0xFF1B5E20),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    group.items.forEach { item ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SymbolSwatch(
                                style = item.style,
                                kind = group.kind,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.label,
                                fontSize = 11.sp,
                                color = Color(0xFF222222),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
