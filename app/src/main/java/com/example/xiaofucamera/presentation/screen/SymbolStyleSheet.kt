package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.LayerPanelRules
import com.example.xiaofucamera.core.symbol.SymbolEditor
import com.example.xiaofucamera.core.symbol.SymbolIconCatalog
import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.PointShape
import com.example.xiaofucamera.domain.model.SymbolStyle
import java.util.Locale

/**
 * 主符号编辑面板（r55b 建立，r55c 改造）：**一份** [SymbolStyle] 的 13 个字段。
 *
 * 两个入口共用同一份 UI：
 * - 分类页的「默认符号」行 → 编辑 `SymbolSet.defaultStyle`；
 * - 唯一值表的某一行 → 编辑该行的 `style`。
 * 所以本面板不带"图层"概念，只认标题与几何类型（[kinds]）。
 *
 * 点段从 6 行减为 5 行（r55c 用户裁定）：
 * 「点样式」一行里放**两组网格**——上组 5 格（圆/方/长方/三角/图标）、
 * 下组 12 个内置图标；形状与图标互斥（[SymbolEditor.withPointShape] 负责清图标），
 * 原来单独占一行的「点图标」下拉随之取消。
 *
 * 交互口径与标注面板一致：改的是 **draft**，点「应用」才回写；拖滑块不会每帧写盘。
 */
@Composable
fun SymbolStyleSheet(
    title: String,
    /** 该图层实际包含的几何类型（空集按"三类都显示"处理，宁可多给也不藏字段）。 */
    kinds: Set<LayerPanelRules.ShapeKind>,
    initial: SymbolStyle,
    onDismiss: () -> Unit,
    onConfirm: (SymbolStyle) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // key 用 initial：换编辑目标时重建 draft，不残留上一次编辑
    var draft by remember(initial) { mutableStateOf(initial) }
    var colorTarget by remember { mutableStateOf<ColorTarget?>(null) }

    val showPolygon = kinds.isEmpty() || LayerPanelRules.ShapeKind.POLYGON in kinds
    val showLine = kinds.isEmpty() || LayerPanelRules.ShapeKind.LINE in kinds
    val showPoint = kinds.isEmpty() || LayerPanelRules.ShapeKind.POINT in kinds

    // 面板宽度：M3 默认整屏宽（手机上左右贴边），行内"标签 ←→ 值"被拉得太开。
    // 两道约束：`sheetMaxWidth = 400dp` 管平板/横屏；左右各内缩 12dp 管手机
    // （本机逻辑宽度仅 270dp，400dp 上限根本不触发）。
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        modifier = Modifier.padding(horizontal = 12.dp),
        sheetState = sheetState,
        sheetMaxWidth = 400.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (showPolygon) {
                SymbolSectionTitle("面")
                ColorRow("边界颜色", draft.polygonBorderColor) {
                    colorTarget = ColorTarget.POLYGON_BORDER
                }
                WidthRow(
                    label = "边界线宽",
                    mm = draft.polygonBorderWidthMm,
                    onChange = { draft = SymbolEditor.withPolygonBorderWidth(draft, it) },
                )
                ColorRow("填充颜色", draft.polygonFillColor) {
                    colorTarget = ColorTarget.POLYGON_FILL
                }
                SwitchRow(
                    label = "填充",
                    hint = "关掉只画边界（空心面）",
                    checked = draft.polygonFilled,
                    onChange = { draft = SymbolEditor.withPolygonFilled(draft, it) },
                )
            }

            if (showLine) {
                SymbolSectionTitle("线")
                ColorRow("线颜色", draft.lineColor) { colorTarget = ColorTarget.LINE }
                WidthRow(
                    label = "线宽",
                    mm = draft.lineWidthMm,
                    onChange = { draft = SymbolEditor.withLineWidth(draft, it) },
                )
                RowLabel("线型")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LineType.entries.forEach { type ->
                        SymbolChip(
                            text = lineTypeText(type),
                            selected = draft.lineType == type,
                            onClick = { draft = SymbolEditor.withLineType(draft, type) },
                        )
                    }
                }
            }

            if (showPoint) {
                SymbolSectionTitle("点")
                RowLabel("点样式")
                PointShapeGrid(draft = draft, onChange = { draft = it })
                ColorRow("点颜色", draft.pointFillColor) { colorTarget = ColorTarget.POINT_FILL }
                ColorRow("边界颜色", draft.pointBorderColor) {
                    colorTarget = ColorTarget.POINT_BORDER
                }
                WidthRow(
                    label = "边界线宽",
                    mm = draft.pointBorderWidthMm,
                    onChange = { draft = SymbolEditor.withPointBorderWidth(draft, it) },
                    hint = "0 = 不画描边",
                )
                SizeRow(
                    label = "点大小",
                    mm = draft.pointSizeMm,
                    onChange = { draft = SymbolEditor.withPointSize(draft, it) },
                )
            }

            // 恢复默认：现场调歪了想回退时，不必记得每个默认值
            TextButton(onClick = { draft = SymbolStyle() }) {
                Text(
                    text = "恢复默认符号",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }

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

    // ---- 取色器 ----
    colorTarget?.let { target ->
        val current = when (target) {
            ColorTarget.POLYGON_BORDER -> draft.polygonBorderColor
            ColorTarget.POLYGON_FILL -> draft.polygonFillColor
            ColorTarget.LINE -> draft.lineColor
            ColorTarget.POINT_FILL -> draft.pointFillColor
            ColorTarget.POINT_BORDER -> draft.pointBorderColor
        }
        SymbolColorDialog(
            initial = current,
            onDismiss = { colorTarget = null },
            onConfirm = { argb ->
                draft = when (target) {
                    ColorTarget.POLYGON_BORDER -> SymbolEditor.withPolygonBorderColor(draft, argb)
                    ColorTarget.POLYGON_FILL -> SymbolEditor.withPolygonFillColor(draft, argb)
                    ColorTarget.LINE -> SymbolEditor.withLineColor(draft, argb)
                    ColorTarget.POINT_FILL -> SymbolEditor.withPointFillColor(draft, argb)
                    ColorTarget.POINT_BORDER -> SymbolEditor.withPointBorderColor(draft, argb)
                }
                colorTarget = null
            },
        )
    }
}

/** 取色器要改的是哪个颜色（一处枚举，避免五个 lambda 各写一遍重复逻辑）。 */
private enum class ColorTarget {
    POLYGON_BORDER,
    POLYGON_FILL,
    LINE,
    POINT_FILL,
    POINT_BORDER,
}

private fun lineTypeText(type: LineType): String = when (type) {
    LineType.SOLID -> "实线"
    LineType.DASHED -> "虚线"
    LineType.DASH_DOT -> "点划线"
}

/**
 * 点样式两组网格（r55c）。
 *
 * 上组 5 格：圆 / 方 / 长方 / 三角 / 图标。第 5 格是"图标态"的总开关——
 * 与 mapzone 的 5 个常量一一对应（circle/square/rectangle/triangle/SVG）。
 * 下组是 12 个内置图标，选中即"写 style + icon"；选任一几何形状即清 icon
 * （两条规则都在 [SymbolEditor] 里，UI 不重复判定）。
 *
 * 图标必须**用点颜色染色**：不染的话 12 个黑色图标在深色底图上黑成一片，
 * 也分不出"这一类是什么颜色"；染色与地图端 `setTint(pointFillColor)` 同一口径。
 */
@Composable
private fun PointShapeGrid(
    draft: SymbolStyle,
    onChange: (SymbolStyle) -> Unit,
) {
    val shapes = listOf(
        PointShape.CIRCLE to "圆",
        PointShape.SQUARE to "方",
        PointShape.RECTANGLE to "长方",
        PointShape.TRIANGLE to "三角",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        shapes.forEach { (shape, text) ->
            ShapeChip(
                label = text,
                shape = shape,
                selected = draft.pointShape == shape,
                style = draft,
                onClick = { onChange(SymbolEditor.withPointShape(draft, shape)) },
            )
        }
        // 图标入口：没选过图标时点它 = 默认选第一个内置图标（否则"点了没反应"）
        ShapeChip(
            label = "图标",
            shape = null,
            selected = draft.pointShape == PointShape.ICON,
            style = draft,
            onClick = {
                onChange(
                    if (draft.pointIcon.isNullOrBlank()) {
                        SymbolEditor.withPointIcon(draft, SymbolIconCatalog.ICONS.first().id)
                    } else {
                        SymbolEditor.withPointShape(draft, PointShape.ICON)
                    }
                )
            },
        )
    }

    Spacer(Modifier.height(2.dp))
    SymbolIconCatalog.GROUPS.forEach { group ->
        val icons = SymbolIconCatalog.ofGroup(group)
        if (icons.isEmpty()) return@forEach
        Text(
            text = group,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            icons.forEach { icon ->
                IconGridCell(
                    icon = icon,
                    selected = draft.pointShape == PointShape.ICON && draft.pointIcon == icon.id,
                    tint = Color(draft.pointFillColor),
                    onClick = { onChange(SymbolEditor.withPointIcon(draft, icon.id)) },
                )
            }
        }
    }
}

/** 形状格：既显示名字，也用当前配色画出该形状的小样（比纯文字 chip 直观）。 */
@Composable
private fun ShapeChip(
    label: String,
    shape: PointShape?,
    selected: Boolean,
    style: SymbolStyle,
    onClick: () -> Unit,
) {
    // 图标格的样例：有图标画图标，没有就画一个圆（此时点"图标"会落第一个内置图标）
    val swatchStyle = when {
        shape != null -> style.copy(pointShape = shape, pointIcon = null)
        !style.pointIcon.isNullOrBlank() -> style.copy(pointShape = PointShape.ICON)
        else -> style.copy(pointShape = PointShape.CIRCLE)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(44.dp)
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 5.dp),
    ) {
        SymbolSwatch(
            style = swatchStyle,
            kind = LayerPanelRules.ShapeKind.POINT,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

/** 图标格（48dp，每行 4 个）：单色矢量 + 点颜色染色。 */
@Composable
private fun IconGridCell(
    icon: SymbolIconCatalog.Icon,
    selected: Boolean,
    tint: Color,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val drawable = remember(icon.id) {
        val resId = context.resources.getIdentifier(icon.id, "drawable", context.packageName)
        if (resId == 0) null else androidx.core.content.ContextCompat.getDrawable(context, resId)
    }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .width(48.dp)
            .background(
                color = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                shape = RoundedCornerShape(8.dp),
            )
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(vertical = 4.dp),
    ) {
        Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            if (drawable != null) {
                Canvas(modifier = Modifier.size(24.dp)) {
                    drawable.setTint(tint.toArgb())
                    drawable.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                    drawIntoCanvas { drawable.draw(it.nativeCanvas) }
                }
            } else {
                // 资源缺失不该让网格塌掉：显示占位方块
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .border(1.dp, MaterialTheme.colorScheme.outline)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = icon.label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun SymbolSectionTitle(text: String) {
    Spacer(Modifier.height(2.dp))
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun RowLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
}

@Composable
private fun ColorRow(label: String, argb: Int, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        // 只留色块，不显示 #AARRGGBB：十六进制对现场用户没有意义，
        // 反而把"标签 ←→ 值"撑成两列（用户 r55b 返工要求）。
        Box(
            modifier = Modifier
                .size(30.dp)
                .background(Color.White, RoundedCornerShape(6.dp))
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                .padding(2.dp)
                .background(Color(argb), RoundedCornerShape(4.dp))
        )
    }
}

@Composable
private fun WidthRow(
    label: String,
    mm: Float,
    onChange: (Float) -> Unit,
    hint: String? = null,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RowLabel(label)
            Text(
                text = String.format(Locale.US, "%.1f mm", mm),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = mm.coerceIn(SymbolEditor.MIN_WIDTH_MM, SymbolEditor.MAX_WIDTH_MM),
            onValueChange = onChange,
            valueRange = SymbolEditor.MIN_WIDTH_MM..SymbolEditor.MAX_WIDTH_MM,
            steps = 9,
        )
        hint?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SizeRow(label: String, mm: Float, onChange: (Float) -> Unit) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            RowLabel(label)
            Text(
                text = String.format(Locale.US, "%.1f mm", mm),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = mm.coerceIn(SymbolEditor.MIN_POINT_SIZE_MM, SymbolEditor.MAX_POINT_SIZE_MM),
            onValueChange = onChange,
            valueRange = SymbolEditor.MIN_POINT_SIZE_MM..SymbolEditor.MAX_POINT_SIZE_MM,
            steps = 38,
        )
    }
}

@Composable
private fun SwitchRow(
    label: String,
    hint: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            RowLabel(label)
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SymbolChip(text: String, selected: Boolean, onClick: () -> Unit) {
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

/** ARGB → `#AARRGGBB`（只在取色器弹窗里用，面板行内不显示）。 */
private fun hexOf(argb: Int): String =
    String.format(Locale.US, "#%08X", argb)

/**
 * HSV 取色器（r55b）。
 *
 * 为什么自己做而不引第三方：项目里已经有一堆"就差一个取色器"的地方（标注本色、
 * 水印），但引一个库只为颜色不值得；这里覆盖了现场真正会用到的三件事——
 * 色相、明暗、透明度。
 *
 * ⚠️ 现场使用提醒（写进使用说明）：SV 方块、色相条、透明度条都是**拖动**生效
 * （`detectDragGestures`），单点一下不会有反应。外业反馈里"点了没变色"基本都是这个。
 */
@Composable
private fun SymbolColorDialog(
    initial: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val hsv = remember(initial) {
        FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) }
    }
    var hue by remember { mutableStateOf(hsv[0]) }
    var sat by remember { mutableStateOf(hsv[1]) }
    var value by remember { mutableStateOf(hsv[2]) }
    var alpha by remember { mutableStateOf(SymbolEditor.alphaOf(initial)) }

    val current = remember(hue, sat, value, alpha) {
        val rgb = android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value))
        SymbolEditor.withAlpha(rgb, alpha)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择颜色") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // SV 方块：横向 白→纯色相，纵向 透明→黑
                    Box(
                        modifier = Modifier
                            .size(width = 200.dp, height = 140.dp)
                            .background(Color.White)
                            .pointerInput(Unit) {
                                fun pick(pos: Offset) {
                                    sat = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    value = 1f - (pos.y / size.height.toFloat()).coerceIn(0f, 1f)
                                }
                                detectDragGestures(
                                    onDragStart = { pick(it) },
                                    onDrag = { change, _ -> pick(change.position) },
                                )
                            }
                    ) {
                        Canvas(modifier = Modifier.fillMaxWidth().height(140.dp)) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    listOf(
                                        Color.White,
                                        Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                                    )
                                )
                            )
                            drawRect(
                                brush = Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black)
                                )
                            )
                            // 当前色点
                            drawCircle(
                                color = Color.White,
                                radius = 6.dp.toPx(),
                                center = Offset(
                                    x = sat * size.width,
                                    y = (1f - value) * size.height,
                                ),
                                style = Stroke(width = 2.dp.toPx()),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    // 预览：白底 + 描边，透明色也能看出"这是个淡色"
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .background(Color.White, CircleShape)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                .padding(3.dp)
                                .background(Color(current), CircleShape)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = hexOf(current),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 色相条
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(24.dp)
                        .pointerInput(Unit) {
                            fun pick(pos: Offset) {
                                hue = (pos.x / size.width.toFloat()).coerceIn(0f, 1f) * 360f
                            }
                            detectDragGestures(
                                onDragStart = { pick(it) },
                                onDrag = { change, _ -> pick(change.position) },
                            )
                        }
                ) {
                    val colors = (0..6).map { i ->
                        Color(android.graphics.Color.HSVToColor(floatArrayOf(i * 60f % 360f, 1f, 1f)))
                    }
                    drawRect(brush = Brush.horizontalGradient(colors))
                    drawRect(
                        color = Color.White,
                        topLeft = Offset(hue / 360f * size.width - 2.dp.toPx(), 0f),
                        size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height),
                    )
                }

                Text(
                    text = "透明度 ${alpha * 100 / 255}%（拖动滑条调整）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Slider(
                    value = alpha.toFloat(),
                    onValueChange = { alpha = it.toInt().coerceIn(0, 255) },
                    valueRange = 0f..255f,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(current) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
