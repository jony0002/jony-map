package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import com.example.xiaofucamera.core.SpotPhotoDirectory
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.R
import com.example.xiaofucamera.domain.model.FolderNode
import com.example.xiaofucamera.domain.model.GeoFix
import com.example.xiaofucamera.domain.model.SelectedFolderPath
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotPack
import com.example.xiaofucamera.domain.model.VectorSpotLayer

/**
 * 文件夹选择抽屉（按原版截图还原）：
 * 逐层下拉选择照片保存位置，"+" 在该层创建子文件夹，底部显示当前路径并确认。
 * 顶部为图斑选择器（spotpack 任务包选定图斑 = 归档目录，契约见 docs/spotpack_contract_v1.md）。
 */
@Composable
fun FolderSelectionDrawer(
    folders: List<FolderNode>,
    selectedFolderPath: SelectedFolderPath,
    pendingSelectFolderId: String?,
    spotPacks: List<SpotPack>,
    vectorLayers: List<VectorSpotLayer>,
    selectedSpot: SelectedSpot?,
    currentLocation: GeoFix?,
    onSelectSpot: (SpotPack, Spot) -> Unit,
    onSelectVectorSpot: (VectorSpotLayer, Int) -> Unit,
    onClearSpot: () -> Unit,
    onSpotPhotoCount: (String, String) -> Int,
    onCreateFolder: (String, String?) -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onPendingSelectConsumed: () -> Unit,
    /** v0.2 R3 并发护栏：图层恢复/重建进行中冻结图斑列表交互 */
    vectorWorkBusy: Boolean = false,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    // 每层的选择（null = 空选）；初始恢复为当前选中路径
    var selected by remember(selectedFolderPath) {
        mutableStateOf(selectedFolderPath.folders.map { it } + listOfNulls(0))
    }
    var searchQuery by remember { mutableStateOf("") }
    var createAtLevel by remember { mutableStateOf<Int?>(null) }
    // 搜索设置：限定显示/搜索的层级范围（99 = 不限）
    var showSearchSettings by remember { mutableStateOf(false) }
    var minLevel by remember { mutableIntStateOf(1) }
    var maxLevel by remember { mutableIntStateOf(99) }
    // 文件夹管理：点 ⋮ 后的管理菜单 / 重命名输入 / 删除确认
    var manageTarget by remember { mutableStateOf<FolderNode?>(null) }
    var renameTarget by remember { mutableStateOf<FolderNode?>(null) }
    var deleteTarget by remember { mutableStateOf<FolderNode?>(null) }

    // 新建成功后自动选中并高亮定位：ViewModel 把新节点 id 写进 pendingSelectFolderId，
    // 这里等文件夹树出现该节点后把它填进对应层，然后通知消费完成。
    LaunchedEffect(pendingSelectFolderId, folders) {
        val pendingId = pendingSelectFolderId ?: return@LaunchedEffect
        val node = findFolderById(folders, pendingId) ?: return@LaunchedEffect
        selected = selected.take(node.level) + node
        onPendingSelectConsumed()
    }

    val bg = MaterialTheme.colorScheme.background
    val surface = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.primary

    fun childrenOf(level: Int): List<FolderNode> {
        // level 从 0 开始表示第 1 层；第 1 层的父是根
        return if (level == 0) {
            folders
        } else {
            val parent = selected.getOrNull(level - 1)
            parent?.children ?: emptyList()
        }
    }

    fun matches(folder: FolderNode): Boolean =
        searchQuery.isBlank() || folder.name.contains(searchQuery, ignoreCase = true)

    // 展示的层数：受搜索设置的最小/最大级别限定（第1层 = 索引0）
    val deepest = selected.indexOfLast { it != null }
    val startLevel = (minLevel - 1).coerceAtLeast(0)
    val upperLimit = if (maxLevel >= 99) deepest + 2 else maxLevel.coerceAtLeast(minLevel)
    val visibleLevels = (deepest + 2).coerceAtLeast(minLevel).coerceAtMost(upperLimit)
        .coerceAtLeast(1)

    Column(
        modifier = modifier
            .background(bg)
            .fillMaxWidth()
            .fillMaxHeight()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(16.dp)
    ) {
        // 标题
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Default.Folder,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(32.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    stringResource(R.string.folder_select_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    stringResource(R.string.folder_select_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // 图斑选择器（spotpack + SHP 直读：选定图斑 = 照片归档到 {图层名}/{spotId}/）
        SpotSelectorSection(
            spotPacks = spotPacks,
            vectorLayers = vectorLayers,
            selectedSpot = selectedSpot,
            currentLocation = currentLocation,
            onSelectSpot = onSelectSpot,
            onSelectVectorSpot = onSelectVectorSpot,
            onClearSpot = onClearSpot,
            onSpotPhotoCount = onSpotPhotoCount,
            vectorWorkBusy = vectorWorkBusy
        )

        Spacer(Modifier.height(16.dp))

        // 搜索 + 设置
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.folder_select_search_hint)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = { showSearchSettings = true }) {
                Icon(Icons.Default.Settings, contentDescription = "搜索设置", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(16.dp))

        // 逐层下拉（撑满剩余高度，可滚动）
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            for (levelIndex in startLevel until visibleLevels) {
                val options = childrenOf(levelIndex).filter { matches(it) }
                val chosen = selected.getOrNull(levelIndex)
                LevelSelector(
                    level = levelIndex + 1,
                    chosenName = chosen?.name,
                    options = options,
                    onSelect = { folder ->
                        selected = selected.take(levelIndex) + folder
                    },
                    onCreate = { createAtLevel = levelIndex },
                    onManageFolder = { manageTarget = it }
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // 当前路径
        val pathText = buildString {
            append(SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT + "/")
            append(selected.filterNotNull().joinToString("/") { it.name })
            if (selected.any { it != null }) append("/")
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(surface, RoundedCornerShape(12.dp))
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Default.LocationOn,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                pathText,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1
            )
        }

        Spacer(Modifier.height(12.dp))

        // v0.2.2 追加批次第 5 件：手选目录归档分支已随「归档契约二分支收紧」退役，
        // 原「✓ 确定选择」按钮失去语义（点了不改变归档去向）——整入口删除，
        // 抽屉退化为纯浏览/搜索；归档去向由「选图斑 / 直接拍照」唯一决定。
    }

    // 搜索设置对话框
    if (showSearchSettings) {
        SearchSettingsDialog(
            currentMin = minLevel,
            currentMax = maxLevel,
            onDismiss = { showSearchSettings = false },
            onConfirm = { lo, hi ->
                minLevel = lo
                maxLevel = hi
                showSearchSettings = false
            }
        )
    }

    // 新建文件夹对话框
    createAtLevel?.let { levelIndex ->
        var name by remember { mutableStateOf("") }
        val parentId = selected.getOrNull(levelIndex - 1)?.id
            .takeIf { levelIndex > 0 }
        AlertDialog(
            onDismissRequest = { createAtLevel = null },
            title = { Text(stringResource(R.string.folder_select_new_folder)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text(stringResource(R.string.folder_select_new_folder_hint)) },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (name.isNotBlank()) {
                        onCreateFolder(name.trim(), parentId)
                    }
                    createAtLevel = null
                }) { Text(stringResource(R.string.dialog_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { createAtLevel = null }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            }
        )
    }

    // 文件夹管理菜单：名称 + 重命名 + 删除 + 取消
    manageTarget?.let { folder ->
        AlertDialog(
            onDismissRequest = { manageTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(folder.name)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    // 重命名
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                            .clickable {
                                manageTarget = null
                                renameTarget = folder
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text("重命名", style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    // 删除（红色，递归删除需二次确认）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                            .clickable {
                                manageTarget = null
                                deleteTarget = folder
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "删除",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { manageTarget = null }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            }
        )
    }

    // 重命名对话框
    renameTarget?.let { folder ->
        var newName by remember(folder.id) { mutableStateOf(folder.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("重命名文件夹") },
            text = {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    placeholder = { Text("输入新的文件夹名") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newName.isNotBlank() && newName.trim() != folder.name,
                    onClick = {
                        onRenameFolder(folder.id, newName.trim())
                        renameTarget = null
                    }
                ) { Text(stringResource(R.string.dialog_ok)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            }
        )
    }

    // 删除确认对话框：deleteFolder 是递归删除，必须二次确认
    deleteTarget?.let { folder ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("删除文件夹") },
            text = {
                Text("将删除「${folder.name}」及其所有子文件夹和其中的照片，且无法恢复。确定删除吗？")
            },
            confirmButton = {
                TextButton(onClick = {
                    // 本地同步截断：若当前选择路径包含被删文件夹，从该层起清空
                    val idx = selected.indexOfFirst { it?.id == folder.id }
                    if (idx >= 0) selected = selected.take(idx)
                    onDeleteFolder(folder.id)
                    deleteTarget = null
                }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text(stringResource(R.string.dialog_cancel))
                }
            }
        )
    }
}

/** 搜索设置对话框：限定抽屉展示/搜索的层级范围，支持快捷选择。 */
@Composable
private fun SearchSettingsDialog(
    currentMin: Int,
    currentMax: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, Int) -> Unit
) {
    var draftMin by remember { mutableStateOf(currentMin.toString()) }
    var draftMax by remember { mutableStateOf(currentMax.toString()) }
    val draftMinValue = draftMin.toIntOrNull()?.coerceIn(1, 99) ?: 1
    val draftMaxValue = draftMax.toIntOrNull()?.coerceIn(1, 99) ?: 99
    val surface = MaterialTheme.colorScheme.surfaceVariant

    val presets = listOf(
        "全部" to (1 to 99),
        "1-3层" to (1 to 3),
        "1-5层" to (1 to 5),
        "仅1层" to (1 to 1)
    )
    // 数字键盘参数在 CompactNumberField 内统一处理

    fun applyPreset(min: Int, max: Int) {
        draftMin = min.toString()
        draftMax = max.toString()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Settings,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(10.dp))
                Text("搜索设置", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "限定搜索级别范围",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "最小级别",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("第", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            CompactNumberField(
                                value = draftMin,
                                onValueChange = { draftMin = it.filter(Char::isDigit).take(2) },
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 6.dp)
                            )
                            Text("层", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Text("—", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.weight(1f)) {
                        Text(
                            "最大级别",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("第", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            CompactNumberField(
                                value = draftMax,
                                onValueChange = { draftMax = it.filter(Char::isDigit).take(2) },
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 6.dp)
                            )
                            Text("层", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                Text(
                    "快捷选择",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 快捷选择：紧凑 chip，4 个一行完整显示（FilterChip 内边距过大导致"仅1层"被挤换行）
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { (label, range) ->
                        val selected =
                            draftMinValue == range.first && draftMaxValue == range.second
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (selected) MaterialTheme.colorScheme.primary else surface)
                                .clickable { applyPreset(range.first, range.second) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(surface, RoundedCornerShape(10.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (draftMaxValue >= 99) "搜索所有层级的文件夹"
                        else "限定第 $draftMinValue-$draftMaxValue 层的文件夹",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lo = draftMinValue
                    onConfirm(lo, maxOf(lo, draftMaxValue))
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                shape = RoundedCornerShape(20.dp)
            ) {
                Text("确定")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("取消", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                TextButton(onClick = { applyPreset(1, 99) }) {
                    Text("重置", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    )
}

/** 单层选择器：第 N 层标签 + 下拉框（含"空选"）+ 加号按钮。 */
@Composable
private fun LevelSelector(
    level: Int,
    chosenName: String?,
    options: List<FolderNode>,
    onSelect: (FolderNode?) -> Unit,
    onCreate: () -> Unit,
    onManageFolder: (FolderNode) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val surface = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.primary

    Column {
        // "第N层" 标签（带边框小胶囊）
        Box(
            modifier = Modifier
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                .padding(horizontal = 10.dp, vertical = 2.dp)
        ) {
            Text(
                stringResource(R.string.folder_select_level, level),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .background(surface, RoundedCornerShape(12.dp))
                    .clickable { expanded = true }
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        chosenName ?: stringResource(R.string.folder_select_none),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.folder_select_none)) },
                        onClick = {
                            onSelect(null)
                            expanded = false
                        }
                    )
                    options.forEach { folder ->
                        DropdownMenuItem(
                            text = { Text(folder.name) },
                            trailingIcon = {
                                // ⋮ 打开管理菜单（重命名 / 删除）；IconButton 自带点击消费，不会触发整行 onSelect
                                IconButton(onClick = { onManageFolder(folder) }) {
                                    Icon(
                                        Icons.Default.MoreVert,
                                        contentDescription = "文件夹管理",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            onClick = {
                                onSelect(folder)
                                expanded = false
                            }
                        )
                    }
                }
            }
            IconButton(onClick = onCreate) {
                Icon(
                    Icons.Default.CreateNewFolder,
                    contentDescription = stringResource(R.string.folder_select_new_folder),
                    tint = accent
                )
            }
        }
    }
}

private fun listOfNulls(count: Int): List<FolderNode?> = List(count) { null }

/** 在文件夹树中按 id 查找节点（新建完成后用于高亮定位）。 */
private fun findFolderById(nodes: List<FolderNode>, id: String): FolderNode? {
    nodes.forEach { node ->
        if (node.id == id) return node
        findFolderById(node.children, id)?.let { return it }
    }
    return null
}

/**
 * 紧凑数字输入框：38dp 高，替代默认 56dp 的 OutlinedTextField，
 * 避免"限定搜索级别"两个框与对话框整体比例失调。
 */
@Composable
private fun CompactNumberField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        ),
        modifier = modifier
            .height(38.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center
            ) { innerTextField() }
        }
    )
}
