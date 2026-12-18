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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import com.example.xiaofucamera.core.label.LabelLayout
import com.example.xiaofucamera.core.label.LabelSpecEditor
import com.example.xiaofucamera.core.label.ScaleTiers
import com.example.xiaofucamera.domain.model.LabelAlign
import com.example.xiaofucamera.domain.model.LabelSpec

/**
 * 标注设置底部弹层（r54 / r54b）。
 *
 * 页面结构对齐参考项目林地通 `FeatureLayerLabelActivity`（r54b 截图一）：
 * 显示开关 → 显示比例（档位弹窗，见截图二）→ 标注格式（1~4 段）→
 * 标注字段（逐段下拉）→ 标注样式（颜色/大小等）。
 *
 * 与参考实现的差别（有意为之）：
 * - 参考实现是 0~4 段，0 段等于"不显示"；我们把开关独立出来，段数只有 1~4
 *   ——"关掉标注"和"设成 0 段"是两件事，混在一个 chip 组里最容易点错。
 * - 参考实现的显示比例是 0 表示不限（`1:0`）；我们用哨兵 null，UI 显示「不限」，
 *   永远不会渲染出 `1:0` 这种读法（r54 真机踩过）。
 * - 模板串保留在「高级」里：段模型表达不了混合字面量（如 `{TBBH}号`）时用它兜底，
 *   但默认折叠起来，避免现场用户被花括号语法劝退。
 *
 * 交互口径：
 * - 弹层内改的是 **draft**，点「应用」才回写图层（避免拖控件时每帧写 `map_layers.json`）；
 * - 字段下拉只是把该段设成字段名，段模型与模板串不互斥（段字段全空 = 模板模式）；
 * - 所有改动都经 [LabelSpecEditor] 产出，不在 UI 里直接 `copy`（校验规则单测钉住）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LabelSettingsSheet(
    layerName: String,
    fields: List<String>,
    initial: LabelSpec,
    /** 当前地图中心纬度：比例尺/档位换算要用（换算只影响显示与显隐判定）。 */
    latitude: Double,
    onDismiss: () -> Unit,
    onConfirm: (LabelSpec) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // key 用 initial：换图层/外部改了配置时重建 draft，不残留上一次编辑
    var draft by remember(initial) { mutableStateOf(initial) }
    // 当前展开的字段下拉行（-1 = 都收起）
    var openFieldRow by remember { mutableStateOf(-1) }
    var tierDialogOpen by remember { mutableStateOf(false) }
    var advancedOpen by remember { mutableStateOf(false) }

    // 显示用档位：未设档位时按旧 zoom 区间就近映射，**不写回**（用户没动比例就不改配置）
    val currentTierId = LabelSpecEditor.tierIdOf(draft, latitude)
    val currentTier = ScaleTiers.byId(currentTierId) ?: ScaleTiers.all()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "标注设置",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = layerName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            // ---- 0. 显示图层标注（标注的唯一开关，r54b 起菜单里不再有第二个） ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "显示图层标注",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Switch(
                    checked = draft.enabled,
                    onCheckedChange = { draft = draft.copy(enabled = it) },
                )
            }

            // ---- 1. 显示比例（档位，点击弹窗选择） ----
            SectionLabel("显示比例")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { tierDialogOpen = true }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = currentTier.summary(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "选择档位 ›",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                // 说明为什么不再给自由滑块：现场拿手指在 30 级里点准一级几乎不可能。
                text = "按机构档位设置可见范围，档位外整层标注不画",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // ---- 2. 标注格式（段数 1~4，无 0） ----
            SectionLabel("标注格式")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (LabelLayout.MIN_LABEL_COUNT..LabelLayout.MAX_LABEL_COUNT).forEach { count ->
                    ChoiceChip(
                        text = "$count 个字段",
                        selected = draft.labelCount.coerceIn(
                            LabelLayout.MIN_LABEL_COUNT, LabelLayout.MAX_LABEL_COUNT
                        ) == count,
                        onClick = { draft = LabelSpecEditor.withLabelCount(draft, count) },
                    )
                }
            }

            // ---- 3. 标注字段（逐段下拉；段数决定行数） ----
            SectionLabel("标注字段")
            val rowCount = draft.labelCount.coerceIn(
                LabelLayout.MIN_LABEL_COUNT, LabelLayout.MAX_LABEL_COUNT
            )
            repeat(rowCount) { index ->
                val current = draft.fields.getOrElse(index) { "" }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "字段 ${index + 1}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Box {
                        TextButton(onClick = { openFieldRow = index }) {
                            Text(
                                text = when {
                                    current.isEmpty() -> "请选择字段 ›"
                                    current == "name" -> "{name}（要素名）"
                                    else -> current
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        DropdownMenu(
                            expanded = openFieldRow == index,
                            onDismissRequest = { openFieldRow = -1 },
                        ) {
                            fields.forEach { field ->
                                DropdownMenuItem(
                                    text = {
                                        Text(if (field == "name") "{name}（要素名）" else field)
                                    },
                                    onClick = {
                                        openFieldRow = -1
                                        draft = LabelSpecEditor.withField(draft, index, field)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // ---- 4. 高级：自定义模板（默认折叠） ----
            TextButton(
                onClick = { advancedOpen = !advancedOpen },
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            ) {
                Text(
                    text = if (advancedOpen) "高级：自定义模板 ▾" else "高级：自定义模板 ▸",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (advancedOpen) {
                OutlinedTextField(
                    value = draft.template,
                    onValueChange = { draft = LabelSpecEditor.withTemplate(draft, it) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("模板") },
                    supportingText = {
                        Text(
                            if (LabelSpecEditor.isTemplateMode(draft)) {
                                "当前生效：模板模式（字段全空时按这里画）"
                            } else {
                                "当前不生效：已按段字段绘制；清空全部字段才回到模板"
                            }
                        )
                    },
                )
            }

            // ---- 5. 字号 ----
            SectionLabel("字号 ${draft.textSizeSp.toInt()} sp")
            Slider(
                value = draft.textSizeSp,
                onValueChange = { draft = LabelSpecEditor.withTextSize(draft, it) },
                valueRange = LabelSpecEditor.MIN_TEXT_SIZE_SP..LabelSpecEditor.MAX_TEXT_SIZE_SP,
                steps = 15,
            )

            // ---- 6. 本色 ----
            SectionLabel("文字颜色")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                COLOR_PRESETS.forEach { (label, argb) ->
                    ColorDot(
                        argb = argb,
                        label = label,
                        selected = draft.color == argb,
                        onClick = { draft = LabelSpecEditor.withColor(draft, argb) },
                    )
                }
            }

            // ---- 7. 描边 ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    SectionLabel("白色描边")
                    Text(
                        text = "深色影像上靠它把字托出来",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = draft.haloWidth > 0f,
                    onCheckedChange = { draft = LabelSpecEditor.withHalo(draft, it) },
                )
            }

            // ---- 8. 背景底 ----
            SectionLabel("背景底")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LabelSpecEditor.BackgroundMode.entries.forEach { mode ->
                    ChoiceChip(
                        text = when (mode) {
                            LabelSpecEditor.BackgroundMode.NONE -> "无"
                            LabelSpecEditor.BackgroundMode.WHITE -> "白底"
                            LabelSpecEditor.BackgroundMode.DARK -> "半透明黑"
                        },
                        selected = LabelSpecEditor.modeOf(draft) == mode,
                        onClick = { draft = LabelSpecEditor.withBackground(draft, mode) },
                    )
                }
            }

            // ---- 9. 对齐 ----
            SectionLabel("对齐")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ChoiceChip(
                    text = "居中",
                    selected = draft.align == LabelAlign.CENTER,
                    onClick = { draft = LabelSpecEditor.withAlign(draft, LabelAlign.CENTER) },
                )
                ChoiceChip(
                    text = "左对齐",
                    selected = draft.align == LabelAlign.LEFT,
                    onClick = { draft = LabelSpecEditor.withAlign(draft, LabelAlign.LEFT) },
                )
            }

            // ---- 底部按钮 ----
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("取消") }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { onConfirm(draft) }) {
                    Text(
                        text = "应用",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.SemiBold
                        ),
                    )
                }
            }
        }
    }

    // 档位选择弹窗（结构参照林地通截图二：一列文本项 + 确定）
    if (tierDialogOpen) {
        AlertDialog(
            onDismissRequest = { tierDialogOpen = false },
            title = { Text("显示比例") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    ScaleTiers.TIERS.forEach { tier ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    // 选档即写：同时把 minZoom/maxZoom 同步成等价区间
                                    draft = LabelSpecEditor.withScaleTier(draft, tier.id, latitude)
                                    tierDialogOpen = false
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .border(
                                        width = if (tier.id == currentTierId) 5.dp else 1.dp,
                                        color = if (tier.id == currentTierId) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outline
                                        },
                                        shape = CircleShape,
                                    )
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = tier.summary(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { tierDialogOpen = false }) { Text("确定") }
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun ColorDot(
    argb: Int,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val color = Color(argb)
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .background(color, CircleShape)
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = CircleShape,
                )
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/**
 * 文字本色预设。
 *
 * 只给"一定能看清"的几个：纯白在有描边时可用，但没有描边会消失在浅底图上，
 * 所以在 UI 上白与描边是两件独立的事，让用户自己组合。
 */
private val COLOR_PRESETS: List<Pair<String, Int>> = listOf(
    "黑" to 0xFF222222.toInt(),
    "白" to 0xFFFFFFFF.toInt(),
    "红" to 0xFFD32F2F.toInt(),
    "蓝" to 0xFF1565C0.toInt(),
    "黄" to 0xFFF9A825.toInt(),
)
