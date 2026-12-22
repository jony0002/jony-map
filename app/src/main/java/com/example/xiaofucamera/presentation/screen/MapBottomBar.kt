package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.MapBottomBarRules

/**
 * 地图底部常驻半透明按钮栏（v0.2.3 第 4 件，对齐 SurveyOnUCMap 底部栏风格）。
 *
 * 视觉口径（参照图）：整条深色半透明底、图标在上文字在下、等宽排布；
 * 不可用项整体降透明度（不画禁用框，避免脏）。
 *
 * 结构可扩展：按钮清单来自 [MapBottomBarRules.actions]，本组件只按 id 取图标并派发
 * 点击，**新增按钮不改这里**——只补一条 [iconOf] 映射。
 *
 * 位置：贴屏幕底边、背景延伸到系统导航条之下（Activity 为 edge-to-edge），
 * 内容用 [navigationBarsPadding] 让出导航条高度。
 */
@Composable
fun MapBottomBar(
    actions: List<MapBottomBarRules.Action>,
    onAction: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** 角标数字（如「属性」上提示本次进页有 N 处变更）；无角标传空 Map。 */
    badges: Map<String, Int> = emptyMap(),
) {
    if (actions.isEmpty()) return
    // 底栏底色固定（不跟主题）：参照图就是深色半透明压在地图上，浅色主题下也一致
    val barBg = Color(0xFF0C1410).copy(alpha = 0.82f)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(barBg)
            .navigationBarsPadding()
            // 批复：整条高度减 1/3（原 6dp 上下留白 + 22dp 图标 → 3dp + 15dp）
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        actions.forEach { action ->
            BottomBarItem(
                icon = iconOf(action.id),
                label = action.label,
                enabled = action.enabled,
                badge = badges[action.id] ?: 0,
                onClick = { onAction(action.id) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

/** 按钮 id → 图标。后续按钮在此追加（清单见 [MapBottomBarRules.actions]）。 */
private fun iconOf(id: String): ImageVector = when (id) {
    MapBottomBarRules.ACTION_ATTRIBUTE -> Icons.Outlined.Info
    MapBottomBarRules.ACTION_DELETE -> Icons.Outlined.Delete
    MapBottomBarRules.ACTION_COLLECT -> Icons.Default.Edit
    else -> Icons.Outlined.Info
}

@Composable
private fun BottomBarItem(
    icon: ImageVector,
    label: String,
    enabled: Boolean,
    badge: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tint = Color.White.copy(alpha = if (enabled) 0.92f else 0.30f)
    Column(
        modifier = modifier
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 1.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(15.dp))
            if (badge > 0) {
                Text(
                    text = if (badge > 99) "99+" else "$badge",
                    color = Color.White,
                    fontSize = 8.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .offset(x = 6.dp, y = (-4).dp)
                        .background(MaterialTheme.colorScheme.error, CircleShape)
                        .padding(horizontal = 3.dp, vertical = 0.5.dp)
                )
            }
        }
        Text(
            text = label,
            color = tint,
            fontSize = 9.sp,
            modifier = Modifier.padding(top = 1.dp)
        )
    }
}
