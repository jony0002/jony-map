@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.domain.model.WatermarkAlignment
import com.example.xiaofucamera.domain.model.WatermarkBorderStyle
import com.example.xiaofucamera.domain.model.WatermarkColor
import com.example.xiaofucamera.domain.model.WatermarkDateFormat
import com.example.xiaofucamera.domain.model.WatermarkFontStyle
import com.example.xiaofucamera.domain.model.WatermarkItemType
import com.example.xiaofucamera.domain.model.WatermarkLineBuilder
import com.example.xiaofucamera.domain.model.WatermarkSettings
import com.example.xiaofucamera.domain.model.WatermarkTextEffect
import java.util.Locale

/**
 * 水印设置浮层面板。
 *
 * 入口：相机页顶栏水印按钮**长按**（单击仍是开关水印），设置页「水印设置」也是同一浮窗。
 * 配色全部取 MaterialTheme 语义色，跟随系统深浅色，与设置页保持统一。
 *
 * 所有控件都真正作用于拍照渲染（见 WatermarkLineBuilder + CameraRepositoryImpl.drawWatermark）：
 * 内容项 / 排序 / 自定义文字 / 字号 / 透明度 / 文字颜色 / 背景颜色 /
 * 字体样式 / 文字效果 / 效果颜色 / 对齐方式 / 日期格式 /
 * 边框样式 / 边框颜色 / 圆角 / 字间距 / 行间距 / 地址每行字数 / 保存原图副本。
 * 改动先进草稿，点「保存」才落 DataStore。
 */
@Composable
fun WatermarkSettingsPanel(
    settings: WatermarkSettings,
    onDismiss: () -> Unit,
    onSave: (WatermarkSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    var reorderTarget by remember { mutableStateOf<WatermarkItemType?>(null) }
    var fontDialog by remember { mutableStateOf(false) }
    var effectDialog by remember { mutableStateOf(false) }
    var alignDialog by remember { mutableStateOf(false) }
    var dateDialog by remember { mutableStateOf(false) }
    var borderDialog by remember { mutableStateOf(false) }

    val colors = MaterialTheme.colorScheme
    val panelBg = colors.surface
    val textPrimary = colors.onSurface
    val textSecondary = colors.onSurfaceVariant
    val sectionColor = colors.primary
    val divider = colors.outlineVariant

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .fillMaxSize(0.88f)
                .clip(RoundedCornerShape(14.dp))
                .background(panelBg)
        ) {
            // 标题栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 6.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "水印设置",
                    color = textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Default.Close, "关闭", tint = textSecondary)
                }
            }
            HorizontalDivider(color = divider)

            LazyColumn(modifier = Modifier.weight(1f)) {
                // ---------- 启用 ----------
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "启用水印",
                            color = textPrimary,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = draft.enabled,
                            onCheckedChange = { draft = draft.copy(enabled = it) }
                        )
                    }
                }
                item { HorizontalDivider(color = divider) }

                // ---------- 水印内容 ----------
                item { PanelSectionTitle("水印内容（长按可调整顺序）", sectionColor) }
                // 显示列表 = **补全后**的序列，不是存储原样。
                // 存储的 itemOrder 可能缺项（枚举新增过 AZIMUTH / PITCH / ROLL），缺项在渲染时
                // 本来就会被追加到末尾（WatermarkLineBuilder.renderOrder）；面板若照原样遍历，
                // 那些行既看不见、也勾不上、更排不了序。补齐规则只保留一处实现，这里直接复用。
                //
                // 只影响显示，**不写回** draft.itemOrder：勾选复选框走 withItem，只 copy(showXxx)，
                // 补全项不会因此被固化进存储（"补全默认不落盘"）；只有用户真正排序时（moveItem）
                // 才随新顺序一起落盘（"用户操作时自然固化"）。
                val displayOrder = WatermarkLineBuilder.renderOrder(draft.itemOrder)
                items(displayOrder.size, key = { displayOrder[it].name }) { index ->
                    val type = displayOrder[index]
                    val checked = draft.isItemOn(type)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = { draft = draft.withItem(type, !checked) },
                                onLongClick = { reorderTarget = type }
                            )
                            .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "≡",
                            color = textSecondary,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(end = 12.dp)
                        )
                        Text(
                            type.displayName,
                            color = textPrimary,
                            fontSize = 15.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Checkbox(checked = checked, onCheckedChange = null)
                    }
                }

                // 海拔来源说明：只在勾了「海拔高度」时出现，避免用户以为功能坏了
                if (draft.showAltitude) {
                    item {
                        Text(
                            "海拔优先取卫星定位高度；室内或信号弱拿不到卫星高度时，" +
                                "改用手机气压计估算，显示为「海拔约 xx 米」；两者都没有时这一行隐藏。",
                            color = textSecondary,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(
                                start = 16.dp,
                                end = 16.dp,
                                top = 2.dp,
                                bottom = 8.dp
                            )
                        )
                    }
                }

                // 自定义水印文字
                item {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Text("自定义水印文字", color = textPrimary, fontSize = 15.sp)
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = draft.text,
                            onValueChange = { draft = draft.copy(text = it) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // ---------- 字号 / 透明度 ----------
                item {
                    PanelSlider(
                        title = "字号",
                        value = draft.fontSize,
                        range = 10f..40f,
                        valueText = "${draft.fontSize.toInt()}",
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        accent = sectionColor,
                        onValueChange = { draft = draft.copy(fontSize = it) }
                    )
                }
                item {
                    PanelSlider(
                        title = "透明度",
                        value = draft.opacity,
                        range = 0.05f..1f,
                        valueText = "${(draft.opacity * 100).toInt()}%",
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        accent = sectionColor,
                        onValueChange = { draft = draft.copy(opacity = it) }
                    )
                }

                // ---------- 颜色 ----------
                item {
                    PanelColorRow(
                        title = "文字颜色",
                        selected = draft.textColor,
                        textPrimary = textPrimary,
                        onSelect = { draft = draft.copy(textColor = it) }
                    )
                }
                item {
                    PanelColorRow(
                        title = "背景颜色",
                        selected = draft.backgroundColor,
                        textPrimary = textPrimary,
                        onSelect = { draft = draft.copy(backgroundColor = it) }
                    )
                }

                // ---------- 样式设置 ----------
                item { PanelSectionTitle("样式设置", sectionColor) }
                item {
                    PanelPickerRow(
                        "字体样式",
                        draft.fontStyle.displayName,
                        textPrimary,
                        textSecondary
                    ) { fontDialog = true }
                }
                item {
                    PanelPickerRow(
                        "文字效果",
                        draft.textEffect.displayName,
                        textPrimary,
                        textSecondary
                    ) { effectDialog = true }
                }
                item {
                    PanelColorRow(
                        title = "效果颜色",
                        selected = draft.shadowColor,
                        textPrimary = textPrimary,
                        onSelect = { draft = draft.copy(shadowColor = it) }
                    )
                }
                item {
                    PanelPickerRow(
                        "对齐方式",
                        draft.alignment.displayName,
                        textPrimary,
                        textSecondary
                    ) { alignDialog = true }
                }
                item {
                    PanelPickerRow(
                        "日期格式",
                        draft.dateFormat.displayName,
                        textPrimary,
                        textSecondary
                    ) { dateDialog = true }
                }

                // ---------- 边框设置 ----------
                item { PanelSectionTitle("边框设置", sectionColor) }
                item {
                    PanelPickerRow(
                        "边框样式",
                        draft.borderStyle.displayName,
                        textPrimary,
                        textSecondary
                    ) { borderDialog = true }
                }
                item {
                    PanelColorRow(
                        title = "边框颜色",
                        selected = draft.borderColor,
                        textPrimary = textPrimary,
                        onSelect = { draft = draft.copy(borderColor = it) }
                    )
                }
                item {
                    PanelSlider(
                        title = "圆角半径",
                        value = draft.cornerRadius,
                        range = 0f..40f,
                        valueText = "${draft.cornerRadius.toInt()}dp",
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        accent = sectionColor,
                        onValueChange = { draft = draft.copy(cornerRadius = it) }
                    )
                }

                // ---------- 间距设置 ----------
                item { PanelSectionTitle("间距设置", sectionColor) }
                item {
                    PanelSlider(
                        title = "字间距",
                        value = draft.letterSpacing,
                        range = 0f..3f,
                        valueText = String.format(Locale.CHINA, "%.1f", draft.letterSpacing),
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        accent = sectionColor,
                        onValueChange = { draft = draft.copy(letterSpacing = it) }
                    )
                }
                item {
                    PanelSlider(
                        title = "行间距",
                        value = draft.lineSpacing,
                        range = 1f..2.5f,
                        valueText = String.format(Locale.CHINA, "%.1fx", draft.lineSpacing),
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        accent = sectionColor,
                        onValueChange = { draft = draft.copy(lineSpacing = it) }
                    )
                }
                item {
                    PanelSlider(
                        title = "地址每行字数",
                        value = draft.addressLineLength.toFloat(),
                        range = 6f..40f,
                        valueText = "${draft.addressLineLength} 字",
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        accent = sectionColor,
                        onValueChange = { draft = draft.copy(addressLineLength = it.toInt()) }
                    )
                }

                // ---------- 提示 + 其它 ----------
                item {
                    Text(
                        "提示：回到画面直接拖动水印可调整位置（双指缩放暂未支持）",
                        color = textSecondary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                    )
                }
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "同时保存原图副本",
                            color = textPrimary,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = draft.saveOriginalCopy,
                            onCheckedChange = { draft = draft.copy(saveOriginalCopy = it) }
                        )
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }

            // ---------- 底部按钮 ----------
            HorizontalDivider(color = divider)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(RoundedCornerShape(21.dp))
                        .border(1.dp, colors.outline, RoundedCornerShape(21.dp))
                ) {
                    Text("取消", color = textPrimary, fontSize = 15.sp)
                }
                Button(
                    onClick = { onSave(draft) },
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                    shape = RoundedCornerShape(21.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary)
                ) {
                    Text("保存", color = colors.onPrimary, fontSize = 15.sp)
                }
            }
        }
    }

    // ===== 排序对话框 =====
    val target = reorderTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { reorderTarget = null },
            title = { Text("调整顺序：${target.displayName}") },
            text = { Text("把这一项在列表里上移或下移", color = textSecondary) },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        draft = draft.moveItem(target, -1)
                        reorderTarget = null
                    }) { Text("上移") }
                    TextButton(onClick = {
                        draft = draft.moveItem(target, 1)
                        reorderTarget = null
                    }) { Text("下移") }
                }
            },
            dismissButton = {
                TextButton(onClick = { reorderTarget = null }) { Text("取消") }
            }
        )
    }

    // ===== 各类选择对话框 =====
    if (fontDialog) {
        PanelChoiceDialog(
            title = "字体样式",
            options = WatermarkFontStyle.entries.map { it.name to it.displayName },
            selected = draft.fontStyle.name,
            onSelect = {
                draft = draft.copy(fontStyle = WatermarkFontStyle.valueOf(it))
                fontDialog = false
            },
            onDismiss = { fontDialog = false }
        )
    }
    if (effectDialog) {
        PanelChoiceDialog(
            title = "文字效果",
            options = WatermarkTextEffect.entries.map { it.name to it.displayName },
            selected = draft.textEffect.name,
            onSelect = {
                draft = draft.copy(textEffect = WatermarkTextEffect.valueOf(it))
                effectDialog = false
            },
            onDismiss = { effectDialog = false }
        )
    }
    if (alignDialog) {
        PanelChoiceDialog(
            title = "对齐方式",
            options = WatermarkAlignment.entries.map { it.name to it.displayName },
            selected = draft.alignment.name,
            onSelect = {
                draft = draft.copy(alignment = WatermarkAlignment.valueOf(it))
                alignDialog = false
            },
            onDismiss = { alignDialog = false }
        )
    }
    if (dateDialog) {
        PanelChoiceDialog(
            title = "日期格式",
            options = WatermarkDateFormat.entries.map { it.name to "${it.displayName}  ${it.pattern}" },
            selected = draft.dateFormat.name,
            onSelect = {
                draft = draft.copy(dateFormat = WatermarkDateFormat.valueOf(it))
                dateDialog = false
            },
            onDismiss = { dateDialog = false }
        )
    }
    if (borderDialog) {
        PanelChoiceDialog(
            title = "边框样式",
            options = WatermarkBorderStyle.entries.map { it.name to it.displayName },
            selected = draft.borderStyle.name,
            onSelect = {
                draft = draft.copy(borderStyle = WatermarkBorderStyle.valueOf(it))
                borderDialog = false
            },
            onDismiss = { borderDialog = false }
        )
    }
}

@Composable
private fun PanelSectionTitle(title: String, color: Color) {
    Text(
        title,
        color = color,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 6.dp)
    )
}

@Composable
private fun PanelPickerRow(
    title: String,
    value: String,
    textPrimary: Color,
    textSecondary: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onClick)
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            color = textPrimary,
            fontSize = 15.sp,
            modifier = Modifier.weight(1f)
        )
        Text(value, color = textPrimary, fontSize = 14.sp)
        Text(
            "›",
            color = textSecondary,
            fontSize = 16.sp,
            modifier = Modifier.padding(start = 6.dp)
        )
    }
}

@Composable
private fun PanelSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueText: String,
    textPrimary: Color,
    textSecondary: Color,
    accent: Color,
    onValueChange: (Float) -> Unit
) {
    var local by remember(value) { mutableStateOf(value.coerceIn(range)) }
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(title, color = textPrimary, fontSize = 15.sp)
            Text(valueText, color = textSecondary, fontSize = 13.sp)
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onValueChange(local) },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent
            )
        )
    }
}

/** 横向色块选择行。 */
@Composable
private fun PanelColorRow(
    title: String,
    selected: WatermarkColor,
    textPrimary: Color,
    onSelect: (WatermarkColor) -> Unit
) {
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(
            title,
            color = textPrimary,
            fontSize = 15.sp,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            WatermarkColor.entries.forEach { color ->
                val isSel = color == selected
                val swatch = Color(color.colorValue.toInt())
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (color == WatermarkColor.TRANSPARENT) {
                            Color(0x11000000)
                        } else {
                            swatch
                        })
                        .border(
                            width = if (isSel) 2.dp else 1.dp,
                            color = if (isSel) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outline,
                            shape = CircleShape
                        )
                        .clickable { onSelect(color) },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isSel -> Text(
                            "✓",
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 14.sp
                        )

                        color == WatermarkColor.TRANSPARENT -> Text(
                            "／",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PanelChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .combinedClickable(
                                onClick = { onSelect(value) },
                                onLongClick = { onSelect(value) }
                            )
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = value == selected,
                            onClick = { onSelect(value) }
                        )
                        Text(label, fontSize = 14.sp)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

// ===== 内容项 ↔ 开关 映射 =====

private fun WatermarkSettings.isItemOn(type: WatermarkItemType): Boolean = when (type) {
    WatermarkItemType.CUSTOM_TEXT -> showCustomText
    WatermarkItemType.DATE_TIME -> showDateTime
    WatermarkItemType.LOCATION -> showLocation
    WatermarkItemType.ADDRESS -> showAddress
    WatermarkItemType.ALTITUDE -> showAltitude
    WatermarkItemType.DIRECTION -> showDirection
    WatermarkItemType.AZIMUTH -> showAzimuth
    WatermarkItemType.PITCH -> showPitch
    WatermarkItemType.ROLL -> showRoll
    WatermarkItemType.DEVICE_INFO -> showDeviceInfo
}

private fun WatermarkSettings.withItem(type: WatermarkItemType, on: Boolean): WatermarkSettings =
    when (type) {
        WatermarkItemType.CUSTOM_TEXT -> copy(showCustomText = on)
        WatermarkItemType.DATE_TIME -> copy(showDateTime = on)
        WatermarkItemType.LOCATION -> copy(showLocation = on)
        WatermarkItemType.ADDRESS -> copy(showAddress = on)
        WatermarkItemType.ALTITUDE -> copy(showAltitude = on)
        WatermarkItemType.DIRECTION -> copy(showDirection = on)
        WatermarkItemType.AZIMUTH -> copy(showAzimuth = on)
        WatermarkItemType.PITCH -> copy(showPitch = on)
        WatermarkItemType.ROLL -> copy(showRoll = on)
        WatermarkItemType.DEVICE_INFO -> copy(showDeviceInfo = on)
    }

/**
 * 把 [type] 在顺序里上移 / 下移一位（长按弹窗的「上移 / 下移」）。
 *
 * **必须与面板显示列表用同一份补全序列，这两处是联动的，不能只改一处**：
 * 面板现在遍历的是 `WatermarkLineBuilder.renderOrder(itemOrder)`，比存储的 itemOrder 多了
 * 末尾补出来的缺项。若这里仍用 `itemOrder.indexOf(type)`，对补出来的项会返回 -1 →
 * 命中下面那行 `return this` → 长按「上移 / 下移」**静默无反应**（既不报错也不动），
 * 用户只会觉得功能坏了。所以这里同样先补全再 indexOf。
 *
 * 顺带这是「补全默认不落盘、用户操作时自然固化」的落点：只要用户做过一次排序
 * （哪怕动的是原有项），写回的就是这份补全后的完整顺序——这是他的主动操作，
 * 不是静默迁移；没排序过则存储一直是原样，下次进面板照样补出来，行为不变。
 */
private fun WatermarkSettings.moveItem(type: WatermarkItemType, delta: Int): WatermarkSettings {
    val list = WatermarkLineBuilder.renderOrder(itemOrder).toMutableList()
    val from = list.indexOf(type)
    if (from < 0) return this
    val to = (from + delta).coerceIn(0, list.lastIndex)
    if (to == from) return this
    list.removeAt(from)
    list.add(to, type)
    return copy(itemOrder = list)
}
