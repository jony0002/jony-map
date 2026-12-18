package com.example.xiaofucamera.presentation.screen

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.KmlSpotIdResolver
import com.example.xiaofucamera.core.LayerPanelRules
import com.example.xiaofucamera.core.symbol.SymbolLegend
import com.example.xiaofucamera.core.symbol.SymbolPalette
import com.example.xiaofucamera.core.symbol.SymbolSetEditor
import com.example.xiaofucamera.core.symbol.UniqueFieldCheck
import com.example.xiaofucamera.core.symbol.UniqueFieldVerdict
import com.example.xiaofucamera.core.symbol.UniqueValueCollector
import com.example.xiaofucamera.core.symbol.UniqueValueGuard
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SymbolRenderType
import com.example.xiaofucamera.domain.model.SymbolSet
import com.example.xiaofucamera.domain.model.SymbolStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert

/**
 * 图层分类符号（r55c）：**整页**，符号设置的唯一入口。
 *
 * 页面结构照用户裁定的方案一（参考图 1「图层分类符号(默认面图层)」）：
 * 顶栏（返回 / 标题 / ⋮）→ 分类字段下拉 → 默认符号 → 值/名称/样式表格 → 底部「应用」。
 *
 * 三条关键交互口径：
 * 1. **分类字段 = 「请选择（不分类）」时不显示表格**：未选字段就是单一符号模式，
 *    点「默认符号」进 13 字段面板；选了字段才出现分类表，且默认符号转为"未命中兜底"。
 * 2. **⋮ 只有三项**：添加所有唯一值 / 添加单个值 / 删除。没有"字典值"——
 *    本项目没有字典体系，多一项只会让人点空。
 * 3. **整页提交制**：所有改动都在 [draft]，点「应用」才回写 `map_layers.json`；
 *    有改动时返回（系统返回键或左上箭头）先弹确认，避免现场白配一遍。
 */
@Composable
fun SymbolClassScreen(
    layer: MapLayer,
    /** 该图层实际包含的几何类型（决定默认符号面板显示面/线/点哪几段）。 */
    kinds: Set<LayerPanelRules.ShapeKind>,
    onDismiss: () -> Unit,
    onApply: (SymbolSet) -> Unit,
) {
    val original = remember(layer.id) { layer.symbol ?: SymbolSet() }
    var draft by remember(layer.id) { mutableStateOf(original) }
    var selectedValue by remember(layer.id) { mutableStateOf<String?>(null) }
    var fieldMenuOpen by remember { mutableStateOf(false) }
    var moreMenuOpen by remember { mutableStateOf(false) }
    var addSingleOpen by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var warnCheck by remember { mutableStateOf<UniqueFieldCheck?>(null) }
    var discardConfirm by remember { mutableStateOf(false) }
    var styleTarget by remember { mutableStateOf<StyleTarget?>(null) }

    val dirty = draft != original
    val fields = remember(layer.id) { KmlSpotIdResolver.fieldNames(layer.features) }
    val field = draft.uniqueField
    val showTable = field != null && draft.renderType == SymbolRenderType.UNIQUE

    // 每个字段的体检（唯一值表 + 最热取值次数）：放后台算——50 个字段 × 几万要素
    // 在主线程算会让整页打开卡一下，而这一步只是"能不能选"的引导，晚一点没关系。
    // ⚠️ 必须同时拿到 maxFrequency：只看"值数 == 要素数"会把 A/B/C/C 这种
    // "4 要素 4 取值但确实有重复"的字段误判成不可分类（r55c 真机踩到）。
    var fieldStats by remember(layer.id) {
        mutableStateOf<Map<String, UniqueValueCollector.FieldStats>>(emptyMap())
    }
    LaunchedEffect(layer.id, fields, layer.features.size) {
        if (fields.isEmpty()) {
            fieldStats = emptyMap()
            return@LaunchedEffect
        }
        fieldStats = withContext(Dispatchers.Default) {
            // r56a 下拉口径：dropdown_all = 页面打开时全字段统计的总成本；
            // dropdown_single = 单个字段的成本（下拉文案真正需要的那个数）。
            // 两个都记，是因为它们回答的是不同问题——"页面卡不卡"与"下拉展开卡不卡"。
            val all = com.example.xiaofucamera.core.bench.BenchProbe.measure("dropdown_all") {
                fields.associateWith { name -> UniqueValueCollector.stats(layer.features, name) }
            }
            com.example.xiaofucamera.core.bench.BenchProbe.measure("dropdown_single") {
                UniqueValueCollector.stats(layer.features, fields.first())
            }
            all
        }
    }
    val checks = remember(fieldStats, layer.features.size) {
        val total = layer.features.size
        fieldStats.mapValues { (_, st) ->
            UniqueValueGuard.evaluate(st.values.size, total, st.maxFrequency)
        }
    }

    val currentCheck = field?.let { checks[it] }
    val values = field?.let { fieldStats[it]?.values } ?: emptyList()
    // 预览用"该图层主体几何"（混合层取多数、并列 UNKNOWN→按面画）：
    // 用 kinds.first() 会因为 Set 顺序不定而随机变，同一图层两行预览不一样
    val previewKind = remember(layer.features) {
        LayerPanelRules.shapeKindOfFeatures(layer.features.map { it.type })
    }

    fun requestClose() {
        if (dirty) discardConfirm = true else onDismiss()
    }

    BackHandler { requestClose() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // ---- 顶栏 ----
        Surface(color = MaterialTheme.colorScheme.primaryContainer) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { requestClose() }) {
                    Icon(
                        Icons.Default.ArrowBack,
                        contentDescription = "返回",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                Text(
                    text = "图层分类符号（${layer.name}）",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { moreMenuOpen = true }) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = "更多操作",
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                    MoreMenu(
                        expanded = moreMenuOpen,
                        onDismiss = { moreMenuOpen = false },
                        canAddAll = showTable && currentCheck?.canAddAll == true,
                        canDelete = selectedValue != null,
                        onAddAll = {
                            moreMenuOpen = false
                            if (currentCheck?.needsConfirm == true) {
                                warnCheck = currentCheck
                            } else {
                                draft = SymbolSetEditor.addAllValues(draft, values)
                                selectedValue = null
                            }
                        },
                        onAddSingle = {
                            moreMenuOpen = false
                            addSingleOpen = true
                        },
                        onDelete = {
                            moreMenuOpen = false
                            selectedValue?.let { v ->
                                draft = SymbolSetEditor.removeValue(draft, v)
                                selectedValue = null
                            }
                        },
                    )
                }
            }
        }

        // ---- 分类字段 / 默认符号 ----
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "分类字段",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(72.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { fieldMenuOpen = true }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = field ?: "请选择",
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (field == null) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "▾",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(expanded = fieldMenuOpen, onDismissRequest = { fieldMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("请选择（不分类）") },
                            onClick = {
                                fieldMenuOpen = false
                                draft = SymbolSetEditor.withUniqueField(draft, null)
                                selectedValue = null
                            },
                        )
                        HorizontalDivider()
                        fields.forEach { name ->
                            val check = checks[name]
                            // r55d：字段一律可选——"全不重复"不再锁字段（只是文案），
                            // 真正拦人的地方是「添加所有唯一值」超过 500 行。
                            DropdownMenuItem(
                                text = {
                                    Column {
                                        Text(name)
                                        check?.let {
                                            Text(
                                                text = describe(it),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (it.verdict == UniqueFieldVerdict.TOO_MANY) {
                                                    MaterialTheme.colorScheme.error
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                },
                                            )
                                        }
                                    }
                                },
                                enabled = true,
                                onClick = {
                                    fieldMenuOpen = false
                                    draft = SymbolSetEditor.withUniqueField(draft, name)
                                    selectedValue = null
                                },
                            )
                        }
                        if (fields.isEmpty()) {
                            DropdownMenuItem(
                                text = { Text("该图层没有属性字段") },
                                enabled = false,
                                onClick = {},
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "默认符号",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.width(72.dp),
                )
                Text(
                    text = if (showTable) "未匹配到分类时使用" else "整个图层使用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(6.dp),
                        )
                        .clickable {
                            styleTarget = StyleTarget.Default
                        }
                        .padding(4.dp),
                ) {
                    SymbolSwatch(
                        style = draft.defaultStyle,
                        kind = previewKind,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // 守卫提示条（只在选了字段后出现）
            if (showTable) {
                currentCheck?.let { check ->
                    val hint = when (check.verdict) {
                        UniqueFieldVerdict.TOO_MANY ->
                            "该字段有 ${check.valueCount} 个取值，超过 ${UniqueValueGuard.MAX_VALUES} 个，量级过大；" +
                                "请改用「添加单个值」"
                        UniqueFieldVerdict.MANY ->
                            "该字段有 ${check.valueCount} 个不同值，全量添加前会再确认一次"
                        UniqueFieldVerdict.SINGLE_VALUE ->
                            "该字段只有 1 个取值，分类后整层仍是同一种样式"
                        UniqueFieldVerdict.OK ->
                            // 全不重复只是说明，不是警告（r55d）
                            if (check.everyValueUnique) "全不重复：每个图斑会各占一行、各一种颜色" else null
                    }
                    hint?.let {
                        Text(
                            text = it,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (check.verdict == UniqueFieldVerdict.TOO_MANY) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                }
            }
        }

        // ---- 分类表 ----
        if (showTable) {
            TableHeader()
            if (draft.valueStyles.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = "还没有分类",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "点右上角更多菜单 → 添加所有唯一值",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    // 不用 value 做 key：从别处拷来的配置可能有重复值，重复键会直接崩
                    items(draft.valueStyles) { row ->
                        ValueRow(
                            value = row.value,
                            name = row.name,
                            style = row.style,
                            kind = previewKind,
                            selected = selectedValue == row.value,
                            onSelect = {
                                selectedValue = if (selectedValue == row.value) null else row.value
                            },
                            onEditName = { renameTarget = row.value },
                            onEditStyle = { styleTarget = StyleTarget.Value(row.value) },
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.weight(1f))
        }

        // ---- 底部应用 ----
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.navigationBarsPadding()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Button(
                    onClick = { onApply(draft) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Text(if (dirty) "应用" else "完成")
                }
            }
        }
    }

    // ---- 单个样式编辑面板（默认符号 / 某一行）----
    styleTarget?.let { target ->
        val initialStyle = when (target) {
            StyleTarget.Default -> draft.defaultStyle
            is StyleTarget.Value -> draft.valueStyles.firstOrNull { it.value == target.value }?.style
                ?: draft.defaultStyle
        }
        SymbolStyleSheet(
            title = when (target) {
                StyleTarget.Default -> "默认符号"
                is StyleTarget.Value -> "样式：${target.value.ifBlank { SymbolLegend.EMPTY_LABEL }}"
            },
            kinds = kinds,
            initial = initialStyle,
            onDismiss = { styleTarget = null },
            onConfirm = { style ->
                draft = when (target) {
                    StyleTarget.Default -> SymbolSetEditor.withDefaultStyle(draft, style)
                    is StyleTarget.Value -> SymbolSetEditor.withValueStyle(draft, target.value, style)
                }
                styleTarget = null
            },
        )
    }

    // ---- 添加单个值 ----
    if (addSingleOpen) {
        AddSingleValueDialog(
            existing = draft.valueStyles.map { it.value }.toSet(),
            onDismiss = { addSingleOpen = false },
            onConfirm = { value, name ->
                val style = SymbolPalette.tint(draft.defaultStyle, draft.valueStyles.size)
                val (next, added) = SymbolSetEditor.addValue(draft, value, style)
                if (added) {
                    draft = if (name.isBlank()) next else SymbolSetEditor.withValueName(next, value, name)
                    selectedValue = value
                }
                addSingleOpen = false
            },
        )
    }

    // ---- 重命名 ----
    renameTarget?.let { value ->
        val current = draft.valueStyles.firstOrNull { it.value == value }
        RenameValueDialog(
            value = value,
            initialName = current?.name.orEmpty(),
            onDismiss = { renameTarget = null },
            onConfirm = { name ->
                draft = SymbolSetEditor.withValueName(draft, value, name)
                renameTarget = null
            },
        )
    }

    // ---- 超阈值确认 ----
    warnCheck?.let { check ->
        AlertDialog(
            onDismissRequest = { warnCheck = null },
            title = { Text("添加所有唯一值") },
            text = {
                Text(
                    "字段「${field.orEmpty()}」有 ${check.valueCount} 个不同值，" +
                        "会生成 ${check.valueCount} 行分类，全量添加可能卡顿，可改用「添加单个值」。确定继续吗？"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    draft = SymbolSetEditor.addAllValues(draft, values)
                    warnCheck = null
                }) { Text("仍然添加") }
            },
            dismissButton = {
                TextButton(onClick = { warnCheck = null }) { Text("取消") }
            },
        )
    }

    // ---- 有草稿时返回确认 ----
    if (discardConfirm) {
        AlertDialog(
            onDismissRequest = { discardConfirm = false },
            title = { Text("有未应用的修改") },
            text = { Text("返回将丢弃本次改动，确定吗？") },
            confirmButton = {
                TextButton(onClick = {
                    discardConfirm = false
                    onDismiss()
                }) { Text("放弃修改") }
            },
            dismissButton = {
                TextButton(onClick = { discardConfirm = false }) { Text("继续编辑") }
            },
        )
    }
}

/** 样式编辑目标：默认符号，或唯一值表的某一行。 */
private sealed class StyleTarget {
    object Default : StyleTarget()
    data class Value(val value: String) : StyleTarget()
}

private fun describe(check: UniqueFieldCheck): String = when (check.verdict) {
    // 全不重复现在是"可分类"的一种，不再是拒绝理由（r55d）
    UniqueFieldVerdict.TOO_MANY -> "${check.valueCount} 个取值，超过上限 ${UniqueValueGuard.MAX_VALUES}"
    UniqueFieldVerdict.SINGLE_VALUE -> "只有 1 个取值"
    UniqueFieldVerdict.MANY -> "${check.valueCount} 个取值"
    UniqueFieldVerdict.OK ->
        if (check.everyValueUnique) "${check.valueCount} 个取值（全不重复）" else "${check.valueCount} 个取值"
}

@Composable
private fun TableHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "值",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1.1f),
        )
        Text(
            text = "名称",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = "样式",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ValueRow(
    value: String,
    name: String,
    style: SymbolStyle,
    kind: LayerPanelRules.ShapeKind,
    selected: Boolean,
    onSelect: () -> Unit,
    onEditName: () -> Unit,
    onEditStyle: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                } else {
                    MaterialTheme.colorScheme.surface
                }
            )
            .clickable(onClick = onSelect)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = value.ifBlank { SymbolLegend.EMPTY_LABEL },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1.1f),
        )
        Text(
            text = name.ifBlank { "—" },
            style = MaterialTheme.typography.bodyMedium,
            color = if (name.isBlank()) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .clickable(onClick = onEditName)
                .padding(vertical = 6.dp),
        )
        Box(
            modifier = Modifier
                .width(56.dp)
                .height(36.dp)
                .clickable(onClick = onEditStyle),
            contentAlignment = Alignment.Center,
        ) {
            SymbolSwatch(
                style = style,
                kind = kind,
                modifier = Modifier.size(28.dp),
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
}

/** 右上角 ⋮：只保留三项（用户裁定），没有"添加所有字典值"。 */
@Composable
private fun MoreMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    canAddAll: Boolean,
    canDelete: Boolean,
    onAddAll: () -> Unit,
    onAddSingle: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("添加所有唯一值") },
            enabled = canAddAll,
            onClick = onAddAll,
        )
        DropdownMenuItem(
            text = { Text("添加单个值") },
            onClick = onAddSingle,
        )
        DropdownMenuItem(
            text = {
                Text(
                    text = "删除",
                    color = if (canDelete) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    },
                )
            },
            enabled = canDelete,
            onClick = onDelete,
        )
    }
}

@Composable
private fun AddSingleValueDialog(
    existing: Set<String>,
    onDismiss: () -> Unit,
    onConfirm: (value: String, name: String) -> Unit,
) {
    var value by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    val duplicated = value in existing
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加单个值") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("值（必填）") },
                    singleLine = true,
                    isError = duplicated,
                )
                if (duplicated) {
                    Text(
                        text = "该值已存在",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称（可空，图例用）") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotEmpty() && !duplicated,
                onClick = { onConfirm(value, name) },
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun RenameValueDialog(
    value: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("修改名称") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "值：${value.ifBlank { SymbolLegend.EMPTY_LABEL }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称") },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }) { Text("确定") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
