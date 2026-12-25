package com.example.xiaofucamera.presentation.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.Adjust
import androidx.compose.material.icons.outlined.Square
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.LayerPanelRules
import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.core.PhotoLoadSelectorRules
import com.example.xiaofucamera.data.photomark.PhotoMarkLayerKeys
import com.example.xiaofucamera.data.spot.VectorLayerPrefs
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapBaseLayer
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.PhotoMarkGroup
import com.example.xiaofucamera.domain.model.PhotoMarkGroupType
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import com.example.xiaofucamera.domain.model.VectorSpotLayer

/**
 * 图层管理面板（v0.2.3 第 2 件，按用户三轮批复定稿）。
 *
 * 最终结构：
 * 1. 标题只有「图层管理」——排序按钮、关闭按钮均已按批复删除（点面板外关闭）；
 * 2. 无「所有」行：只保留单图层的眼睛（显隐）与勾选（可选）；
 * 3. **一个**「矢量和影像」组：矢量（SHP / KML / 任务包）在上，在线影像三条在下；
 *    行结构 [几何符号][名称][眼睛][可选勾选][三点菜单]，无副标题；
 * 4. 「照片标记层」组：紧凑单行（标题不带计数，r28），展开即整盘重扫照片目录。
 * 5. 两组标题均可点击折叠/展开（块2a-1 收口，纯 UI 状态：只影响组内行渲染，不改数据与计数）。
 *
 * 尺寸口径：面板宽 75%（原 340dp 固定宽在 1080p 上约等于屏宽 95%），字号整体收小，
 * 单行高度压到 30dp 上下，把纵向空间让给照片标记层。
 */
@Composable
fun LayerManagerPanel(
    layers: List<MapLayer>,
    baseLayer: MapBaseLayer,
    importing: Boolean,
    vectorLayers: List<VectorSpotLayer>,
    vectorLayerPrefs: Map<String, VectorLayerPrefs.Flags>,
    vectorWorkBusy: Boolean,
    onDismiss: () -> Unit,
    onVectorImportClick: () -> Unit,
    onBaseLayerChange: (MapBaseLayer) -> Unit,
    onLayerVisibleChange: (MapLayer, Boolean) -> Unit,
    onLayerRemove: (MapLayer) -> Unit,
    onVectorLayerVisibleChange: (layerName: String, visible: Boolean) -> Unit,
    onVectorLayerSelectableChange: (layerName: String, selectable: Boolean) -> Unit,
    onVectorLayerFieldClick: (VectorSpotLayer) -> Unit,
    onVectorLayerRemove: (VectorSpotLayer) -> Unit,
    /**
     * 批复三：KML/KMZ 图层的「ID 字段设置」入口（与 SHP 同一套对话框与唯一值规则）。
     * 锁定判据同样复用 [com.example.xiaofucamera.core.IdFieldLockRules]。
     */
    onLayerIdFieldClick: (MapLayer) -> Unit = {},
    /** 批复三：KML/KMZ 图层重命名（图层名 = 归档目录名，有照片时入口已锁定）。 */
    onLayerRename: (MapLayer, String) -> Unit = { _, _ -> },
    /** 批复三：SHP 图层重命名（同上；清单/偏好/字段记忆一并迁移）。 */
    onVectorLayerRename: (VectorSpotLayer, String) -> Unit = { _, _ -> },
    /** 三点菜单「定位」：缩放到该图层范围。 */
    onFlyToLayer: (VectorSpotLayer) -> Unit = {},
    /** KML/任务包层的定位（有 bbox 时生效）。 */
    onFlyToLegacyLayer: (MapLayer) -> Unit = {},
    /**
     * 阶段 3 R1（Q-FD-10）：逐层手迁旧 SHP → 工程主库（预检/V-FD/归档三段式在迁移器内）。
     * 回调 ok=false 时 msg 为拒绝/失败原因（原样提示，不改写）。
     */
    onMigrateShpLayer: (MapLayer, (Boolean, String?) -> Unit) -> Unit = { _, cb -> cb(false, "不支持迁移") },
    /**
     * r54b 标注设置：打开底部弹层（显示开关 + 段数字段 + 样式 + 比例档位）。
     *
     * **这里是标注的唯一入口**。r53 的「标注：开/关」菜单项已删除——同一个
     * 开关放在两处（菜单一处、弹层一处），用户改完关掉弹层再看菜单会怀疑
     * 没生效；开关统一收进弹层内（r54b 批复第 1 条）。
     */
    onLayerLabelEdit: (MapLayer) -> Unit = {},
    /**
     * r55b：KML/KMZ 图层「符号设置」入口（面 4 / 线 3 / 点 6 字段）。
     *
     * 只挂 KML/KMZ 这一路：SHP 矢量图层走 `VectorLayerOverlay`，是另一条渲染链，
     * 符号接入排在 r56；现在挂菜单只会"改了没反应"。
     */
    onLayerSymbolEdit: (MapLayer) -> Unit = {},
    /** 天地图影像注记叠加开关（「天地图影像标注」条目）。 */
    annotationOverlayEnabled: Boolean = false,
    onAnnotationOverlayChange: (Boolean) -> Unit = { },
    /** 照片标记层分组（空 = 尚未扫描或没有照片）。 */
    photoMarkGroups: List<PhotoMarkGroup> = emptyList(),
    photoMarkBusy: Boolean = false,
    photoMarkLayerFlags: Map<String, PhotoMarkLayerKeys.Flags> = emptyMap(),
    onPhotoMarkLoadChange: (String, Boolean) -> Unit = { _, _ -> },
    onPhotoMarkMapVisibleChange: (String, Boolean) -> Unit = { _, _ -> },
    /**
     * v0.2.3 第 3 件：「加载图层」下拉框选中 → 单选加载该层照片标记到地图
     * （其余图斑层关闭；直接拍照 / 未定位常驻不受影响）。
     */
    onPhotoMarkLayerSelect: (String) -> Unit = { },
    /** 点照片行 → 打开照片详情弹窗（内含 EXIF 与「定位」）。 */
    onPhotoMarkItemClick: (PhotoMarkItem) -> Unit = { },
    /** 照片行右侧「定位」→ 直接飞到该照片拍摄点（地图平移 + 箭头填充态）。 */
    onPhotoMarkItemLocate: (PhotoMarkItem) -> Unit = { },
    /**
     * r29：某图层已有照片数（决定「ID 字段设置」是否锁定）。
     *
     * 数据直接取 r28 整盘重扫的分组结果（`PhotoMarkGroup.totalCount`），
     * 不另建缓存——面板打开即重扫，所以这里永远是当前磁盘真相。
     */
    photoCountOf: (layerName: String) -> Int = { 0 },
    /**
     * r28 批复②：**整盘重扫**入口（展开「照片标记层」组时调用）。
     *
     * 面板打开、展开「照片标记层」组、展开某图层组都走这里（D3：双扫入口已合并）。
     * 枚举归档根下**全部**图层目录，不跳过任何「未加载」层——下拉要列出所有
     * 有照片的图层，只扫单层或跳过未加载层正是 r27 下拉只剩「直接拍照」的根因。
     */
    onPhotoMarkRescan: () -> Unit = { },
    /** 块1（R1）：底部四项——新建（只输名称）/ 导出（非空 GEOJSON）/ 添加（图层库块2a 前占位）。 */
    onNewLayer: (LayerDraft) -> Unit = {},
    onExportLayer: (MapLayer) -> Unit = {},
    /** 主库可导出（flag 开且有主库层）——「导出」点击分流 MapZone 式导出对话框（12-23 拍板）。 */
    mainDbExportable: Boolean = false,
    onExportMainDbClick: () -> Unit = {},
    onAddFromLibrary: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val panelBg = MaterialTheme.colorScheme.surface
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    val accent = MaterialTheme.colorScheme.primary

    // 块2a-1 收口：两组折叠状态（只做展开/折叠，不动数据逻辑）
    var expansion by rememberSaveable(
        stateSaver = listSaver<LayerPanelRules.GroupExpansion, Boolean>(
            save = { listOf(it.vectorExpanded, it.photoExpanded) },
            restore = { LayerPanelRules.GroupExpansion(it[0], it[1]) }
        )
    ) { mutableStateOf(LayerPanelRules.GroupExpansion()) }
    // 三点菜单「图层信息」：非空即弹窗（弹窗内容随屏转丢失可接受，故用 remember）
    var info by remember { mutableStateOf<LayerInfo?>(null) }
    // r29：ID 字段锁定提示（非空即弹窗）
    var idFieldLockHint by remember { mutableStateOf<String?>(null) }
    // 批复三：重命名对话框 / 重命名锁定提示
    var renameTarget by remember { mutableStateOf<RenameTarget?>(null) }
    var renameLockHint by remember { mutableStateOf<String?>(null) }
    // 阶段 3 R1（Q-FD-10）：旧 SHP 逐层手迁确认框（非空即弹）
    var migrateTarget by remember { mutableStateOf<MapLayer?>(null) }
    // 迁移进行中（防重复点；VM 侧 vectorWorkBusy 同步置位）
    var migrating by remember { mutableStateOf(false) }
    val appContext = androidx.compose.ui.platform.LocalContext.current

    val spotFlags = vectorLayers.associate {
        it.layerName to (vectorLayerPrefs[it.layerName] ?: VectorLayerPrefs.Flags())
    }
    // 后添加的排在最上（排序按钮已删，固定「新在上」）
    // 块2a-3 单行规则：已注册为 MapLayer(SHP) 的 SHP 层不再以运行时行重复显示（只出一行）
    val runtimeOnlySpots = LayerPanelRules.runtimeLayersWithoutShpCounterpart(vectorLayers, layers)
    val orderedSpots = LayerPanelRules.ordered(runtimeOnlySpots)
    val orderedLegacy = LayerPanelRules.ordered(layers)
    val total = LayerPanelRules.vectorGroupCount(runtimeOnlySpots.size, layers.size)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.25f))
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                // 批复：面板宽 75%（原固定 340dp 在 1080p 上约等于屏宽 95%）
                .fillMaxWidth(0.75f)
                .background(panelBg)
                .clickable(enabled = false) { } // 阻断冒泡到遮罩
                // v0.2.3：面板贴屏幕上下沿，必须让开状态栏/刘海与导航栏——
                // 否则「图层管理」标题会被 Mate 20 Pro 的刘海切掉上半截（真机实测，
                // 截图不渲染遮挡所以模拟器看不出来）。背景仍在 padding 之前，保持通栏。
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
        ) {
            // ---- 标题行：只有「图层管理」，无排序/关闭按钮 ----
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "图层管理",
                    color = onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (vectorWorkBusy) {
                    Text(
                        if (migrating) "迁移中…" else "恢复中…",
                        color = onSurfaceVariant, fontSize = 10.sp
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                // ================= 矢量和影像（单组，内容合并） =================
                // 块1（R1）：原右上「+」移除——导入归底部「导入」（LayerManagerBar）
                GroupHeader(
                    title = "矢量和影像",
                    count = total,
                    expanded = expansion.vectorExpanded,
                    onToggle = { expansion = expansion.toggle(LayerPanelRules.Group.VECTOR) }
                )
                AnimatedVisibility(
                    visible = expansion.rowsVisible(LayerPanelRules.Group.VECTOR)
                ) {
                    Column {
                        orderedSpots.forEach { layer ->
                            val flags = spotFlags[layer.layerName] ?: VectorLayerPrefs.Flags()
                            LayerRow(
                                icon = shapeIcon(layer.store.shapeType),
                                name = layer.layerName,
                                visible = flags.visible,
                                onToggleVisible = {
                                    onVectorLayerVisibleChange(layer.layerName, !flags.visible)
                                },
                                checked = flags.selectable,
                                onToggleChecked = {
                                    onVectorLayerSelectableChange(layer.layerName, !flags.selectable)
                                },
                                menu = listOf(
                                    LayerMenuItem("图层信息") {
                                        info = LayerInfo(
                                            title = layer.layerName,
                                            rows = buildList {
                                                add("类型" to LayerPanelRules.shapeKindLabel(layer.store.shapeType))
                                                add("要素总数" to "${layer.store.featureCount}")
                                                add("图斑 ID 字段" to layer.idField.ifBlank { "未设置" })
                                                if (layer.sourceName.isNotBlank()) {
                                                    add("源文件" to layer.sourceName)
                                                }
                                            }
                                        )
                                    },
                                    // r29：该层有照片 → ID 字段锁定（置灰 + 点击给提示，不提供一键删照片）
                                    LayerMenuItem(
                                        label = com.example.xiaofucamera.core.IdFieldLockRules.entryLabel(
                                            photoCountOf(layer.layerName)
                                        ),
                                        enabled = com.example.xiaofucamera.core.IdFieldLockRules.entryEnabled(
                                            photoCountOf(layer.layerName)
                                        )
                                    ) {
                                        val photos = photoCountOf(layer.layerName)
                                        if (com.example.xiaofucamera.core.IdFieldLockRules.isLocked(photos)) {
                                            idFieldLockHint =
                                                com.example.xiaofucamera.core.IdFieldLockRules
                                                    .lockedMessage(photos)
                                        } else {
                                            onVectorLayerFieldClick(layer)
                                        }
                                    },
                                    LayerMenuItem("定位") { onFlyToLayer(layer) },
                                    LayerMenuItem(
                                        label = com.example.xiaofucamera.core.LayerRenameRules
                                            .entryLabel(photoCountOf(layer.layerName)),
                                        enabled = com.example.xiaofucamera.core.LayerRenameRules
                                            .entryEnabled(photoCountOf(layer.layerName))
                                    ) {
                                        val photos = photoCountOf(layer.layerName)
                                        if (com.example.xiaofucamera.core.LayerRenameRules.isLocked(photos)) {
                                            renameLockHint = com.example.xiaofucamera.core.LayerRenameRules
                                                .lockedMessage(photos)
                                        } else {
                                            renameTarget = RenameTarget(
                                                current = layer.layerName,
                                                existing = vectorLayers.map { it.layerName } +
                                                    layers.map { it.name },
                                                onConfirm = { onVectorLayerRename(layer, it) },
                                            )
                                        }
                                    },
                                    LayerMenuItem("移除图层", destructive = true) {
                                        onVectorLayerRemove(layer)
                                    }
                                )
                            )
                        }
                        orderedLegacy.forEach { layer ->
                            // 块2a-3：SHP 层行——元数据来自扫描 shpMeta，渲染/选中仍走运行时图层偏好。
                            // 阶段 3 R1（Q-FD-04/FD-D03）：旧 SHP 只读过渡窗——可查看、可定位、
                            // 可逐层手迁入主库；重命名/改 ID 字段/移除入口已撤（写侧一律拒）。
                            if (layer.type == LayerType.SHP) {
                                val meta = layer.shpMeta
                                val rt = vectorLayers.firstOrNull {
                                    it.layerName == layer.name ||
                                        (it.store.shpPath != null && it.store.shpPath == layer.filePath)
                                }
                                val flags = vectorLayerPrefs[layer.name] ?: VectorLayerPrefs.Flags()
                                val shapeType = meta?.shapeType ?: rt?.store?.shapeType ?: 0
                                val featureCount = meta?.featureCount ?: rt?.store?.featureCount ?: 0
                                LayerRow(
                                    icon = shapeIcon(shapeType),
                                    name = layer.name,
                                    visible = flags.visible,
                                    onToggleVisible = {
                                        onVectorLayerVisibleChange(layer.name, !flags.visible)
                                    },
                                    checked = flags.selectable,
                                    onToggleChecked = {
                                        onVectorLayerSelectableChange(layer.name, !flags.selectable)
                                    },
                                    trailingHint = "只读",
                                    menu = buildList {
                                        // 12-22 拍板修订：图层管理行菜单不再放「采集」入口——
                                        // 编辑目标层统一走 MapZone 式下拉选层（采集钮/底栏/面板图层行）
                                        add(LayerMenuItem("图层信息") {
                                            info = LayerInfo(
                                                title = layer.name,
                                                rows = buildList {
                                                    add("类型" to LayerPanelRules.shapeKindLabel(shapeType))
                                                    add("要素总数" to "$featureCount")
                                                    val crsLabel = meta?.crsLabel?.takeIf { it.isNotBlank() }
                                                    if (crsLabel != null) add("坐标系" to crsLabel)
                                                    add("状态" to "旧 SHP 只读（可迁入主库）")
                                                    add(
                                                        "图斑 ID 字段" to (rt?.idField?.ifBlank { null }
                                                            ?: meta?.nameField ?: "未设置")
                                                    )
                                                }
                                            )
                                        })
                                        if (rt != null) {
                                            add(LayerMenuItem("定位") { onFlyToLayer(rt) })
                                        }
                                        // 阶段 3 R1（Q-FD-10）：逐层手迁，不做一键全迁
                                        add(LayerMenuItem("迁入主库") {
                                            if (!migrating) migrateTarget = layer
                                        })
                                    }
                                )
                                return@forEach
                            }
                            // 批复三：KML/KMZ 补齐与 SHP 一致的模板——眼睛（渲染）与勾选（点选/拍照）
                            // 是两个语义，共用同一份偏好表（按图层名），互不顶替。
                            val legacyFlags = vectorLayerPrefs[layer.name] ?: VectorLayerPrefs.Flags()
                            LayerRow(
                                icon = shapeIconOfFeatures(layer.features.map { it.type }, layer.type),
                                name = layer.name,
                                visible = layer.isVisible,
                                onToggleVisible = { onLayerVisibleChange(layer, !layer.isVisible) },
                                checked = legacyFlags.selectable,
                                onToggleChecked = {
                                    onVectorLayerSelectableChange(layer.name, !legacyFlags.selectable)
                                },
                                // 阶段 3 R1（Q-FD-08）：主库半成品层（迁移/导入未完成）行内提示
                                trailingHint = when {
                                    layer.type != LayerType.MAIN_DB -> null
                                    layer.mainDbMeta?.collectable != false -> null
                                    layer.mainDbMeta?.blockReason ==
                                        com.example.xiaofucamera.core.MapCollectRules.HINT_MAINDB_INCOMPLETE ->
                                        "迁移未完成"
                                    else -> "只读"
                                },
                                menu = buildList {
                                    // 12-22 拍板修订：行菜单不放「采集」——编辑入口统一走下拉选层
                                    //（GeoJSON 恒可采的判定口径保留在 MapCollectRules.isCollectable）
                                    add(LayerMenuItem("图层信息") {
                                        info = LayerInfo(
                                            title = layer.name,
                                            rows = buildList {
                                                add("类型" to typeName(layer.type))
                                                add("要素总数" to "${com.example.xiaofucamera.core.MapCollectRules.featureCountOf(layer)}")
                                                if (layer.type == LayerType.SHP && layer.features.isEmpty()) {
                                                    add("状态" to "空层（块3手绘开放）")
                                                }
                                                if (layer.type == LayerType.MAIN_DB) {
                                                    val m = layer.mainDbMeta
                                                    add("状态" to when {
                                                        m == null -> "不可采集"
                                                        m.collectable -> "可采集"
                                                        else -> "只读：${m.blockReason ?: "不可采集"}"
                                                    })
                                                }
                                                add("图斑 ID 字段" to (layer.idField ?: "未设置"))
                                                val attrCount = com.example.xiaofucamera.core.KmlSpotIdResolver
                                                    .fieldNames(layer.features).size
                                                add("属性字段数" to "$attrCount")
                                            }
                                        )
                                    })
                                    // 阶段 2（P2-05）：主库层只读——ID 字段/重命名禁用（身份 JONYID、层名在库 layer.name，
                                    // 改内存会与库分叉）；库即真相，删层/改字段走导出/重建
                                    if (layer.type != LayerType.MAIN_DB) {
// 与 SHP 同一个锁定规则：已有归档照片 → 换字段/改名都会让照片对不上
                                    add(LayerMenuItem(
                                        label = com.example.xiaofucamera.core.IdFieldLockRules.entryLabel(
                                            photoCountOf(layer.name)
                                        ),
                                        enabled = com.example.xiaofucamera.core.IdFieldLockRules.entryEnabled(
                                            photoCountOf(layer.name)
                                        )
                                    ) {
                                        val photos = photoCountOf(layer.name)
                                        if (com.example.xiaofucamera.core.IdFieldLockRules.isLocked(photos)) {
                                            idFieldLockHint =
                                                com.example.xiaofucamera.core.IdFieldLockRules
                                                    .lockedMessage(photos)
                                        } else {
                                            onLayerIdFieldClick(layer)
                                        }
                                    })
                                    add(LayerMenuItem(
                                        label = com.example.xiaofucamera.core.LayerRenameRules
                                            .entryLabel(photoCountOf(layer.name)),
                                        enabled = com.example.xiaofucamera.core.LayerRenameRules
                                            .entryEnabled(photoCountOf(layer.name))
                                    ) {
                                        val photos = photoCountOf(layer.name)
                                        if (com.example.xiaofucamera.core.LayerRenameRules.isLocked(photos)) {
                                            renameLockHint = com.example.xiaofucamera.core.LayerRenameRules
                                                .lockedMessage(photos)
                                        } else {
                                            renameTarget = RenameTarget(
                                                current = layer.name,
                                                existing = layers.map { it.name } +
                                                    vectorLayers.map { it.layerName },
                                                onConfirm = { onLayerRename(layer, it) },
                                            )
                                        }
                                    })
                                                                        }
                                    add(LayerMenuItem("定位") { onFlyToLegacyLayer(layer) })
                                    // 12-23 拍板：主库层导出统一走底部「导出」→ MapZone 式多选对话框，
                                    // 行菜单不再放导出项（多选/格式/文件名都在对话框里）。
                                    // r55b：符号设置（面 4 / 线 3 / 点 6）。与标注并列、互不覆盖：
                                    // 标注管"写什么字"，符号管"画成什么样"。
                                    add(LayerMenuItem("符号设置") { onLayerSymbolEdit(layer) })
                                    // r54b：标注唯一入口（开关也收进弹层内，菜单不再放第二个开关）
                                    add(LayerMenuItem("标注设置") { onLayerLabelEdit(layer) })
                                    if (layer.type != LayerType.MAIN_DB) {
                                        add(LayerMenuItem("移除图层", destructive = true) {
                                            onLayerRemove(layer)
                                        })
                                    }
                                }
                            )
                        }

                        // 在线影像：只需要眼睛（点一下即切换底图/叠加），无勾选、无三点
                        val annotationEnabled = LayerPanelRules.annotationRowEnabled(baseLayer.name)
                        LayerRow(
                            icon = Icons.Default.GridOn,
                            name = "天地图影像标注",
                            visible = annotationOverlayEnabled && annotationEnabled,
                            enabled = annotationEnabled,
                            onToggleVisible = { onAnnotationOverlayChange(!annotationOverlayEnabled) },
                            checked = null,
                            onToggleChecked = {},
                            menu = emptyList()
                        )
                        LayerRow(
                            icon = Icons.Default.GridOn,
                            name = MapBaseLayer.TIANDITU_IMAGERY.displayName,
                            visible = baseLayer == MapBaseLayer.TIANDITU_IMAGERY,
                            onToggleVisible = { onBaseLayerChange(MapBaseLayer.TIANDITU_IMAGERY) },
                            checked = null,
                            onToggleChecked = {},
                            menu = emptyList()
                        )
                        LayerRow(
                            icon = Icons.Default.GridOn,
                            name = "在线（ArcGIS）",
                            visible = baseLayer == MapBaseLayer.ARCGIS_WAYBACK,
                            onToggleVisible = { onBaseLayerChange(MapBaseLayer.ARCGIS_WAYBACK) },
                            checked = null,
                            onToggleChecked = {},
                            menu = emptyList()
                        )

                        if (total == 0) {
                            EmptyHint("点下方「导入」导入 SHP / KMZ / ZIP / GeoJSON / 任务包")
                        }
                    }
                }

                Spacer(Modifier.size(4.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // ================= 照片标记层（紧凑单行） =================
                GroupHeader(
                    title = if (photoMarkBusy) "照片标记层(扫描中…)" else "照片标记层",
                    // r28 批复①：去掉组标题的括号计数（「照片标记层(5)」→「照片标记层」）
                    count = null,
                    expanded = expansion.photoExpanded,
                    onToggle = {
                        expansion = expansion.toggle(LayerPanelRules.Group.PHOTO)
                        // r28 批复②口径：展开即**整盘重扫**（四个图层目录一次性列举），
                        // 不做结果缓存——外业新拍的照片、新加的图层目录，展开就能看到。
                        if (expansion.photoExpanded) onPhotoMarkRescan()
                    }
                )
                AnimatedVisibility(
                    visible = expansion.rowsVisible(LayerPanelRules.Group.PHOTO)
                ) {
                    Column {
                        // v0.2.3 第 3 件：「加载图层」下拉（对齐 SurveyOnUCMap 地理相册
                        // 「搜索图层：请选择…」样式）——恢复「选一层即上地图」的能力。
                        PhotoLoadSelector(
                            label = PhotoLoadSelectorRules.label(
                                photoMarkGroups, photoMarkLayerFlags
                            ),
                            options = PhotoLoadSelectorRules.options(
                                photoMarkGroups, photoMarkLayerFlags
                            ),
                            onSelect = onPhotoMarkLayerSelect
                        )
                        // 第 4 轮批复：**没选图层时下面不列任何图层**，选了哪层才出当前层
                        // （层级 = 当前层 → 相片文件夹 → 照片；照片行可看详情、可定位）。
                        val shownGroups = PhotoLoadSelectorRules.visibleGroups(
                            photoMarkGroups, photoMarkLayerFlags
                        )
                        shownGroups.forEach { group ->
                            val flags = photoMarkLayerFlags[group.name]
                                ?: PhotoMarkLayerKeys.Flags()
                            PhotoMarkLayerTree(
                                group = group,
                                mapVisible = flags.mapVisible,
                                onMapVisibleChange = onPhotoMarkMapVisibleChange,
                                onPhotoClick = onPhotoMarkItemClick,
                                onPhotoLocate = onPhotoMarkItemLocate,
                                onExpand = { onPhotoMarkRescan() }
                            )
                        }
                        if (shownGroups.isEmpty()) {
                            EmptyHint(
                                if (photoMarkBusy) "正在扫描照片…"
                                else PhotoLoadSelectorRules.EMPTY_HINT
                            )
                        }
                    }
                }
            }

            // 块1（R1）：底部四项（新建 / 导入 / 添加 / 导出）
            LayerManagerBar(
                layers = layers,
                importing = importing,
                vectorWorkBusy = vectorWorkBusy,
                onNewLayer = onNewLayer,
                onImport = onVectorImportClick,
                onAddFromLibrary = onAddFromLibrary,
                onExport = onExportLayer,
                // 主库可导出时「导出」点击 → MapZone 式多选导出对话框（12-23 拍板）
                mainDbExportable = mainDbExportable,
                onExportMainDbClick = onExportMainDbClick,
            )
        }

        // 委托属性不能 smart cast，先取本地快照
        val target = info
        if (target != null) {
            AlertDialog(
                onDismissRequest = { info = null },
                title = { Text(target.title, fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        target.rows.forEach { (label, value) ->
                            Row(Modifier.fillMaxWidth()) {
                                Text(
                                    label,
                                    color = onSurfaceVariant,
                                    fontSize = 12.sp,
                                    modifier = Modifier.width(88.dp)
                                )
                                Text(value, color = onSurface, fontSize = 12.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { info = null }) { Text("关闭", fontSize = 13.sp) }
                }
            )
        }

        // r29：ID 字段锁定提示（该层已有照片 → 只说操作路径，不给一键删照片按钮）
        val lockHint = idFieldLockHint
        if (lockHint != null) {
            AlertDialog(
                onDismissRequest = { idFieldLockHint = null },
                title = { Text("无法切换 ID 字段", fontSize = 15.sp) },
                text = { Text(lockHint, fontSize = 12.sp, color = onSurface) },
                confirmButton = {
                    TextButton(onClick = { idFieldLockHint = null }) { Text("知道了", fontSize = 13.sp) }
                }
            )
        }

        // 批复三：重命名锁定提示（图层名 = 归档目录名，有照片时不许改）
        val renameHint = renameLockHint
        if (renameHint != null) {
            AlertDialog(
                onDismissRequest = { renameLockHint = null },
                title = { Text("无法重命名", fontSize = 15.sp) },
                text = { Text(renameHint, fontSize = 12.sp, color = onSurface) },
                confirmButton = {
                    TextButton(onClick = { renameLockHint = null }) { Text("知道了", fontSize = 13.sp) }
                }
            )
        }

        // 批复三：重命名对话框（校验统一走 LayerRenameRules，纯规则可单测）
        val rename = renameTarget
        if (rename != null) {
            var input by remember(rename) { mutableStateOf(rename.current) }
            val rejection = com.example.xiaofucamera.core.LayerRenameRules
                .validate(rename.current, input, rename.existing)
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                title = { Text("重命名图层", fontSize = 15.sp) },
                text = {
                    Column {
                        OutlinedTextField(
                            value = input,
                            onValueChange = {
                                // 输入即清洗非法字符：图层名同时是文件夹名，不让用户先敲进非法字符
                                input = com.example.xiaofucamera.core.LayerRenameRules.sanitize(it)
                            },
                            singleLine = true,
                            label = { Text("图层名（同时是归档文件夹名）", fontSize = 11.sp) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (rejection != null) {
                            Text(
                                com.example.xiaofucamera.core.LayerRenameRules
                                    .rejectionMessage(rejection, rename.existing),
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = rejection == null,
                        onClick = {
                            val target = renameTarget
                            renameTarget = null
                            if (target != null) {
                                target.onConfirm(
                                    com.example.xiaofucamera.core.LayerRenameRules.sanitize(input)
                                )
                            }
                        }
                    ) { Text("确定", fontSize = 13.sp) }
                },
                dismissButton = {
                    TextButton(onClick = { renameTarget = null }) { Text("取消", fontSize = 13.sp) }
                }
            )
        }

        // 阶段 3 R1（Q-FD-10/Q-FD-14）：旧 SHP 逐层手迁确认框——把校验/归档/删源三件事说清
        val migrate = migrateTarget
        if (migrate != null) {
            AlertDialog(
                onDismissRequest = { if (!migrating) migrateTarget = null },
                title = { Text("迁入工程主库", fontSize = 15.sp) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "将旧 SHP 图层「${migrate.name}」迁入工程主库：",
                            fontSize = 12.sp,
                            color = onSurface
                        )
                        Text(
                            "1. 预检通过后逐批导入主库（中断可续传，半成品不可采不可编）；\n" +
                                "2. 校验全过后把 data/${migrate.name}/ 归档到 " +
                                "JonyMap/archive/shp/${migrate.name}_<时间戳>/ 并写 manifest，" +
                                "源/归档逐个 md5 一致才删源目录；\n" +
                                "3. 任一步失败：保留源与已复制归档，不删数据；\n" +
                                "4. 照片目录（DCIM/JonyMap/${migrate.name}/）不动。",
                            fontSize = 11.sp,
                            color = onSurfaceVariant
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        enabled = !migrating,
                        onClick = {
                            val target = migrateTarget
                            migrateTarget = null
                            if (target != null) {
                                migrating = true
                                onMigrateShpLayer(target) { ok, msg ->
                                    migrating = false
                                    val text = if (ok) {
                                        "已迁入工程主库「${target.name}」"
                                    } else {
                                        "未迁入：${msg ?: "未知原因"}"
                                    }
                                    android.widget.Toast.makeText(
                                        appContext,
                                        text,
                                        if (ok) android.widget.Toast.LENGTH_SHORT
                                        else android.widget.Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    ) { Text("开始迁移", fontSize = 13.sp) }
                },
                dismissButton = {
                    TextButton(
                        onClick = { if (!migrating) migrateTarget = null }
                    ) { Text("取消", fontSize = 13.sp) }
                }
            )
        }
    }
}

/** 图层信息弹窗数据（面板内部模型）。 */
private data class LayerInfo(val title: String, val rows: List<Pair<String, String>>)

/**
 * 「加载图层」下拉（v0.2.3 第 3 件）。
 *
 * 样式对齐 SurveyOnUCMap 地理相册：「标题：值 ▼」+ 主题色下划线；
 * 无选项时（该机还没有带照片的图层）不可点，值位显示灰色占位。
 */
@Composable
private fun PhotoLoadSelector(
    label: String,
    options: List<PhotoLoadSelectorRules.Option>,
    onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val accent = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val isPlaceholder = label == PhotoLoadSelectorRules.PLACEHOLDER

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "${PhotoLoadSelectorRules.LABEL}：",
            fontSize = 11.sp,
            color = variant
        )
        Box {
            Column {
                Row(
                    modifier = Modifier
                        .clickable(enabled = options.isNotEmpty()) { open = true }
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        color = when {
                            isPlaceholder -> variant
                            else -> accent
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        Icons.Default.ArrowDropDown,
                        contentDescription = "选择要加载的图层",
                        tint = if (options.isEmpty()) variant else accent,
                        modifier = Modifier.size(14.dp)
                    )
                }
                // 参照图的下划线：颜色随主题，高度 1dp，长度跟随值文本
                HorizontalDivider(
                    color = accent.copy(alpha = 0.55f),
                    thickness = 1.dp
                )
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                PhotoLoadSelectorRules.optionText(option),
                                fontSize = 12.sp,
                                color = if (option.loaded) accent else onSurface
                            )
                        },
                        onClick = {
                            open = false
                            onSelect(option.name)
                        }
                    )
                }
            }
        }
    }
}

/**
 * 照片标记层层级树（v0.2.3 第 4 轮批复）：当前层 → 相片文件夹 → 照片。
 *
 * 结构与 v0.2.2 子项② 的两级树同源（图层基名 → 图斑 ID → 照片），差别只在
 * **由「加载图层」下拉决定显示哪一层**：没选层就一行都不列
 * （[PhotoLoadSelectorRules.visibleGroups]）。展开层 / 展开图斑才扫该层目录（按需加载），
 * 照片点行看详情、点右侧图标直达拍摄点。
 */
@Composable
private fun PhotoMarkLayerTree(
    group: PhotoMarkGroup,
    mapVisible: Boolean,
    onMapVisibleChange: (String, Boolean) -> Unit,
    onPhotoClick: (PhotoMarkItem) -> Unit,
    onPhotoLocate: (PhotoMarkItem) -> Unit,
    onExpand: (String) -> Unit,
) {
    val isSpot = group.type == PhotoMarkGroupType.SPOT
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    // 选中层后默认摊开：省一次点击，直接看到「有哪些相片夹」
    var groupExpanded by rememberSaveable("layer_" + group.name) { mutableStateOf(true) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val next = !groupExpanded
                groupExpanded = next
                // 展开才扫该层目录（缓存命中的组由增量合并秒回，不重复读 EXIF）
                if (next && isSpot) onExpand(group.name)
            }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (groupExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = variant,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            group.name,
            color = onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            if (isSpot) "${group.spotGroups.size} 图斑 · ${group.totalCount} 张"
            else "${group.totalCount} 张",
            color = variant,
            fontSize = 11.sp
        )
        // 「加载」由上方下拉负责，这里只留「地图显示」——选层后临时藏箭头不必取消选择
        IconButton(
            onClick = { onMapVisibleChange(group.name, !mapVisible) },
            modifier = Modifier.size(30.dp)
        ) {
            Icon(
                if (mapVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                contentDescription = if (mapVisible) "该层箭头不显示在地图" else "该层箭头显示在地图",
                tint = if (mapVisible) onSurface else variant.copy(alpha = 0.45f),
                modifier = Modifier.size(15.dp)
            )
        }
    }

    if (groupExpanded) {
        if (isSpot) {
            group.spotGroups.forEach { spot ->
                var spotExpanded by rememberSaveable("spot_" + group.name + "_" + spot.spotId) {
                    mutableStateOf(false)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { spotExpanded = !spotExpanded }
                        .padding(start = 20.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (spotExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = variant,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        spot.spotId,
                        color = onSurface,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text("${spot.items.size} 张", color = variant, fontSize = 10.sp)
                }
                if (spotExpanded) {
                    spot.items.forEach { item ->
                        PhotoMarkPhotoRow(
                            item = item,
                            onClick = { onPhotoClick(item) },
                            onLocate = { onPhotoLocate(item) },
                            indent = 36
                        )
                    }
                }
            }
            if (group.spotGroups.isEmpty()) {
                EmptyHint("该层没有相片子文件夹")
            }
        } else {
            // 单级：直接拍照 / 未定位 → 照片
            group.directItems.forEach { item ->
                PhotoMarkPhotoRow(
                    item = item,
                    onClick = { onPhotoClick(item) },
                    onLocate = { onPhotoLocate(item) },
                    indent = 20
                )
            }
        }
    }
}

/** 照片条目（末级）：缩略图 + 文件名 + 时间/未定位；右侧「定位」直达拍摄点。 */
@Composable
private fun PhotoMarkPhotoRow(
    item: PhotoMarkItem,
    onClick: () -> Unit,
    onLocate: () -> Unit,
    indent: Int,
) {
    val located = item.latitude != null && item.longitude != null
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = indent.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        coil.compose.AsyncImage(
            model = java.io.File(item.path),
            contentDescription = item.name,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier
                .size(34.dp)
                .background(
                    MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(5.dp)
                )
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                (if (located) "" else "未定位 · ") +
                    java.text.SimpleDateFormat("MM/dd HH:mm", java.util.Locale.CHINA)
                        .format(java.util.Date(item.capturedAt)),
                color = if (located) variant else Color(0xFFE53935),
                fontSize = 9.sp
            )
        }
        IconButton(
            onClick = onLocate,
            enabled = located,
            modifier = Modifier.size(28.dp)
        ) {
            Icon(
                Icons.Default.Place,
                contentDescription = if (located) "定位到拍照点" else "该照片无定位",
                tint = if (located) MaterialTheme.colorScheme.primary else variant.copy(alpha = 0.30f),
                modifier = Modifier.size(15.dp)
            )
        }
    }
}


/**
 * 重命名目标（面板内部模型）：一句话说清「改谁、跟谁撞名、改完调谁」。
 *
 * SHP 与 KML 两类图层共用同一个对话框与同一套校验
 * （[com.example.xiaofucamera.core.LayerRenameRules]），差别只在 [onConfirm] 的落点。
 */
private class RenameTarget(
    val current: String,
    /** 全部图层的名字（查重用；含自己，校验时会排除）。 */
    val existing: List<String>,
    val onConfirm: (String) -> Unit,
)

/** 三点菜单项（面板内部模型，避免把 Compose 菜单状态抬进调用方）。 */
private class LayerMenuItem(    val label: String,
    val destructive: Boolean = false,
    /** false = 置灰（点仍可响应——r29：锁定项点一下要给出原因，不是静默无反应）。 */
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * 统一图层行：[几何符号][名称][眼睛][可选勾选][三点菜单]。
 *
 * - [checked] 传 null 时勾选位留空（影像 / KML 任务包层无「加载」语义），保持列对齐；
 * - [menu] 为空时不渲染三点（影像行），同样留空位；
 * - 无副标题：要素总数等详情进三点菜单「图层信息」（批复：行要简洁）。
 */
@Composable
private fun LayerRow(
    icon: ImageVector,
    name: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    checked: Boolean?,
    onToggleChecked: () -> Unit,
    menu: List<LayerMenuItem>,
    enabled: Boolean = true,
    trailingHint: String? = null,
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    var menuOpen by rememberSaveable(name) { mutableStateOf(false) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = when {
                !enabled -> onSurfaceVariant.copy(alpha = 0.3f)
                visible -> MaterialTheme.colorScheme.primary
                else -> onSurfaceVariant.copy(alpha = 0.5f)
            },
            modifier = Modifier.size(17.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            name,
            color = when {
                !enabled -> onSurfaceVariant.copy(alpha = 0.45f)
                visible -> onSurface
                else -> onSurfaceVariant
            },
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (trailingHint != null) {
            Text(trailingHint, color = onSurfaceVariant.copy(alpha = 0.7f), fontSize = 9.sp)
        }
        IconButton(onClick = onToggleVisible, enabled = enabled, modifier = Modifier.size(30.dp)) {
            Icon(
                if (visible) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                contentDescription = if (visible) "隐藏图层" else "显示图层",
                tint = when {
                    !enabled -> onSurfaceVariant.copy(alpha = 0.25f)
                    visible -> onSurface
                    else -> onSurfaceVariant.copy(alpha = 0.55f)
                },
                modifier = Modifier.size(16.dp)
            )
        }
        if (checked != null) {
            Checkbox(
                checked = checked,
                onCheckedChange = { onToggleChecked() },
                colors = CheckboxDefaults.colors(
                    checkedColor = MaterialTheme.colorScheme.primary,
                    uncheckedColor = onSurfaceVariant.copy(alpha = 0.6f)
                ),
                modifier = Modifier.size(28.dp)
            )
        } else {
            Spacer(Modifier.size(28.dp))
        }
        if (menu.isEmpty()) {
            Spacer(Modifier.size(28.dp))
        } else {
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(28.dp)) {
                    Icon(
                        Icons.Default.MoreVert,
                        contentDescription = "更多操作",
                        tint = onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    menu.forEach { item ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    item.label,
                                    fontSize = 13.sp,
                                    color = when {
                                        !item.enabled -> onSurfaceVariant.copy(alpha = 0.45f)
                                        item.destructive -> MaterialTheme.colorScheme.error
                                        else -> onSurface
                                    }
                                )
                            },
                            onClick = {
                                menuOpen = false
                                item.onClick()
                            }
                        )
                    }
                }
            }
        }
    }
}

/** 分组标题：名称(数量) + 可选「+」+ 可选折叠箭头。 */
@Composable
private fun GroupHeader(
    title: String,
    /** null = 不显示计数（r28：「照片标记层(5)」的括号数字已按批复删除）。 */
    count: Int?,
    onToggle: (() -> Unit)? = null,
    expanded: Boolean = true,
    onAdd: (() -> Unit)? = null,
    addEnabled: Boolean = true,
    addBusy: Boolean = false,
    addDescription: String = "添加",
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (count != null) "$title($count)" else title,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = onSurface,
            modifier = Modifier
                .weight(1f)
                .then(if (onToggle != null) Modifier.clickable(onClick = onToggle) else Modifier)
        )
        if (onAdd != null) {
            IconButton(
                onClick = { if (addEnabled) onAdd() },
                enabled = addEnabled,
                modifier = Modifier.size(30.dp)
            ) {
                if (addBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = addDescription,
                        tint = if (addEnabled) MaterialTheme.colorScheme.primary
                        else onSurfaceVariant.copy(alpha = 0.4f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        if (onToggle != null) {
            IconButton(onClick = onToggle, modifier = Modifier.size(26.dp)) {
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "收起" else "展开",
                    tint = onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 11.sp,
        modifier = Modifier.padding(vertical = 8.dp, horizontal = 2.dp)
    )
}

/**
 * SHP 几何类型 → 行首符号（1=点 3=线 5=面，含 Z/M 变体）。
 *
 * 用 Outlined 系列：描边图标在浅/深色主题下都能与实心色块区分，
 * 且点(同心圆)/线(折线)/面(方框)三者轮廓差异明显。
 */
private fun shapeIcon(shapeType: Int): ImageVector =
    when (LayerPanelRules.shapeKind(shapeType)) {
        LayerPanelRules.ShapeKind.POINT -> Icons.Outlined.Adjust     // 点：同心圆
        LayerPanelRules.ShapeKind.LINE -> Icons.Outlined.Timeline    // 线：折线
        LayerPanelRules.ShapeKind.POLYGON -> Icons.Outlined.Square   // 面：方框
        LayerPanelRules.ShapeKind.RASTER -> Icons.Default.GridOn     // 栅格：网格
        LayerPanelRules.ShapeKind.UNKNOWN -> Icons.Outlined.Square
    }

/**
 * KML/KMZ/任务包层图标（r54d：**按层内要素真实几何**，不再按来源一律方框）。
 *
 * 原实现 `legacyIcon(type)` 对 KML/KMZ 一律给方框，线图层也长成面图标；
 * 现场按图标认图层类型就会认错。现在用 [LayerPanelRules.shapeKindOfFeatures]
 * 判层内要素：同类型取该类型，混合取多数，判不出来才退回来源默认。
 */
private fun shapeIconOfFeatures(types: List<FeatureType>, type: LayerType): ImageVector =
    when (LayerPanelRules.shapeKindOfFeatures(types)) {
        LayerPanelRules.ShapeKind.POINT -> Icons.Outlined.Adjust
        LayerPanelRules.ShapeKind.LINE -> Icons.Outlined.Timeline
        LayerPanelRules.ShapeKind.POLYGON -> Icons.Outlined.Square
        LayerPanelRules.ShapeKind.RASTER, LayerPanelRules.ShapeKind.UNKNOWN -> legacyIcon(type)
    }

/** 判不出几何时的来源兜底图标（只在层内无要素/几何并列时用到）。 */
private fun legacyIcon(type: LayerType): ImageVector = when (type) {
    LayerType.KML, LayerType.KMZ -> Icons.Outlined.Square
    LayerType.SHP -> Icons.Outlined.Square
    LayerType.GEOJSON -> Icons.Outlined.Square
    LayerType.PHOTO -> Icons.Outlined.Square
    LayerType.SPOT_PACK -> Icons.Outlined.Adjust
    LayerType.MAIN_DB -> Icons.Outlined.Square
}

private fun typeName(type: LayerType): String = when (type) {
    LayerType.KML -> "KML"
    LayerType.KMZ -> "KMZ"
    LayerType.SHP -> "SHP"
    LayerType.GEOJSON -> "3D"
    LayerType.PHOTO -> "相片"
    LayerType.SPOT_PACK -> "图斑"
    LayerType.MAIN_DB -> "主库"
}
