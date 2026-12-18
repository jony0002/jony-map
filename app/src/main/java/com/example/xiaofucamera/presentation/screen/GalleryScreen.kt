package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.ViewModule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.xiaofucamera.R
import com.example.xiaofucamera.core.ArchiveLayerPath
import com.example.xiaofucamera.data.photomark.PhotoMarkLayerKeys
import com.example.xiaofucamera.domain.model.GalleryViewMode
import com.example.xiaofucamera.domain.model.Photo
import com.example.xiaofucamera.domain.model.PhotoMarkGroup
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import com.example.xiaofucamera.domain.model.PhotoSortOrder

/** 归档页两个页签（v0.2.3 第 3 件，对齐参照项目「照片归档 / 地理相册」）。 */
private enum class ArchiveTab(val label: String) {
    ARCHIVE("照片归档"),
    GEO("地理相册")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GalleryScreen(
    photos: List<Photo>,
    viewMode: GalleryViewMode,
    sortOrder: PhotoSortOrder,
    onBack: () -> Unit,
    onPhotoClick: (Photo) -> Unit,
    onRefresh: () -> Unit,
    onDeletePhotos: (List<Photo>) -> Unit,
    onViewModeChange: (GalleryViewMode) -> Unit,
    onSortOrderChange: (PhotoSortOrder) -> Unit,
    /** v0.2.2 追加批次第 5 件：照片归档页「选择图层」下拉（已导入/已索引图层）。 */
    archiveLayerNames: List<String> = emptyList(),
    /** null = 全部图层。 */
    selectedArchiveLayer: String? = null,
    onArchiveLayerSelected: (String?) -> Unit = {},
    // v0.2.3 第 2 件：照片标记管理入口从图层面板迁到这里（数据链路未改）
    photoMarkGroups: List<PhotoMarkGroup> = emptyList(),
    photoMarkBusy: Boolean = false,
    photoMarkLayerFlags: Map<String, PhotoMarkLayerKeys.Flags> = emptyMap(),
    onPhotoMarkLoadChange: (layerName: String, enabled: Boolean) -> Unit = { _, _ -> },
    onPhotoMarkMapVisibleChange: (layerName: String, visible: Boolean) -> Unit = { _, _ -> },
    onPhotoMarkPhotoClick: (PhotoMarkItem) -> Unit = { },
    /** 打开照片标记管理时刷新一次索引（原由地图页图层面板触发）。 */
    onPhotoMarkRefresh: () -> Unit = { },
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var layerMenuOpen by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(ArchiveTab.ARCHIVE) }
    var showPhotoMarkManager by rememberSaveable { mutableStateOf(false) }

    val visiblePhotos = remember(photos, query, sortOrder, selectedArchiveLayer) {
        // 图层归属由路径推导（未定位照片不在图幅组里，但同样属于某图层）
        val byLayer = if (selectedArchiveLayer == null) {
            photos
        } else {
            photos.filter { ArchiveLayerPath.layerOf(it.path) == selectedArchiveLayer }
        }
        val filtered = if (query.isBlank()) byLayer else byLayer.filter { photo ->
            photo.name.contains(query, ignoreCase = true) ||
                photo.path.contains(query, ignoreCase = true)
        }
        when (sortOrder) {
            PhotoSortOrder.DATE_DESC -> filtered.sortedByDescending(Photo::timestamp)
            PhotoSortOrder.DATE_ASC -> filtered.sortedBy(Photo::timestamp)
            PhotoSortOrder.NAME_ASC -> filtered.sortedBy(Photo::name)
            PhotoSortOrder.NAME_DESC -> filtered.sortedByDescending(Photo::name)
            PhotoSortOrder.SIZE_DESC -> filtered.sortedByDescending(Photo::size)
            PhotoSortOrder.SIZE_ASC -> filtered.sortedBy(Photo::size)
        }
    }

    // 「地理相册」：按图层归档目录分组（数据层不动，仅展示维度不同）
    val photosByLayer = remember(visiblePhotos) {
        visiblePhotos
            .groupBy { ArchiveLayerPath.layerOf(it.path) ?: ArchiveLayerPath.DIRECT_LAYER }
            .toSortedMap()
    }

    // 多选删除：长按任意照片进入选择模式，右上角可全选/批量删除。
    // 记录的是 path（visiblePhotos 每次重算都是新对象，按 path 比对才稳）。
    var selectionMode by remember { mutableStateOf(false) }
    val selectedPaths = remember { mutableStateListOf<String>() }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    fun toggleSelect(photo: Photo) {
        if (!selectedPaths.remove(photo.path)) selectedPaths.add(photo.path)
    }

    fun exitSelection() {
        selectionMode = false
        selectedPaths.clear()
    }

    // 取消选择后一张不剩 → 自动退出选择模式（避免空选择模式下点删除无意义）
    LaunchedEffect(selectedPaths.size) {
        if (selectionMode && selectedPaths.isEmpty()) selectionMode = false
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            if (selectionMode) {
                // 多选模式顶栏：取消 / 已选计数 / 全选 / 删除
                TopAppBar(
                    title = { Text("已选 ${selectedPaths.size} 项") },
                    navigationIcon = {
                        IconButton(onClick = ::exitSelection) {
                            Icon(Icons.Default.Close, contentDescription = "取消选择")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                if (selectedPaths.size == visiblePhotos.size) {
                                    selectedPaths.clear()
                                } else {
                                    selectedPaths.clear()
                                    visiblePhotos.forEach { selectedPaths.add(it.path) }
                                }
                            },
                            enabled = visiblePhotos.isNotEmpty()
                        ) {
                            Text(
                                if (selectedPaths.size == visiblePhotos.size &&
                                    visiblePhotos.isNotEmpty()
                                ) "取消全选" else "全选"
                            )
                        }
                        TextButton(
                            onClick = { showDeleteConfirm = true },
                            enabled = selectedPaths.isNotEmpty()
                        ) {
                            Text(
                                "删除",
                                color = if (selectedPaths.isEmpty()) {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }
                    }
                )
            } else {
                TopAppBar(
                    title = { Text(stringResource(R.string.gallery_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.Default.ArrowBack, stringResource(R.string.gallery_title))
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = {
                                val next = when (viewMode) {
                                    GalleryViewMode.GRID -> GalleryViewMode.BY_DATE
                                    GalleryViewMode.BY_DATE -> GalleryViewMode.BY_FOLDER
                                    GalleryViewMode.BY_FOLDER -> GalleryViewMode.GRID
                                }
                                onViewModeChange(next)
                            }
                        ) {
                            Icon(Icons.Default.ViewModule, viewModeDescription(viewMode))
                        }
                        IconButton(
                            onClick = {
                                val values = PhotoSortOrder.entries
                                onSortOrderChange(values[(sortOrder.ordinal + 1) % values.size])
                            }
                        ) {
                            Icon(Icons.Default.Sort, sortOrderDescription(sortOrder))
                        }
                        IconButton(onClick = onRefresh) {
                            Icon(Icons.Default.Refresh, stringResource(R.string.gallery_title))
                        }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // ---- 页签行（对齐参照：照片归档 / 地理相册） ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArchiveTab.entries.forEach { entry ->
                    val selected = entry == tab
                    Column(
                        modifier = Modifier
                            .clickable { tab = entry }
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            entry.label,
                            fontSize = 15.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier
                                .width(if (selected) 44.dp else 0.dp)
                                .height(2.dp)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else Color.Transparent
                                )
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                // 照片标记管理入口（原图层面板「照片标记层」分组迁入）
                IconButton(
                    onClick = {
                        showPhotoMarkManager = true
                        // 打开即刷新索引，保证列表与实际文件一致
                        onPhotoMarkRefresh()
                        onRefresh()
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        Icons.Default.PhotoLibrary,
                        contentDescription = "照片标记管理",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // ---- 搜索图层行（对齐参照：「搜索图层：请选择要搜索的图层 ▼」） ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "搜索图层：",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Box {
                    Row(
                        modifier = Modifier
                            .clickable { layerMenuOpen = true }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            selectedArchiveLayer ?: "请选择要搜索的图层",
                            fontSize = 13.sp,
                            color = if (selectedArchiveLayer == null) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        Icon(
                            Icons.Default.ArrowDropDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = layerMenuOpen,
                        onDismissRequest = { layerMenuOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("全部图层") },
                            onClick = {
                                layerMenuOpen = false
                                onArchiveLayerSelected(null)
                            }
                        )
                        (listOf(ArchiveLayerPath.DIRECT_LAYER) +
                            archiveLayerNames.filter { it != ArchiveLayerPath.DIRECT_LAYER })
                            .forEach { name ->
                                DropdownMenuItem(
                                    text = { Text(name) },
                                    onClick = {
                                        layerMenuOpen = false
                                        onArchiveLayerSelected(name)
                                    }
                                )
                            }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "${visiblePhotos.size} 张",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // ---- 搜索框 ----
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(stringResource(R.string.gallery_search_hint)) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 2.dp)
            )

            // ---- 列表标题条（对齐参照：「图片或视频列表」） ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "图片列表",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            if (visiblePhotos.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        if (query.isBlank()) {
                            if (selectedArchiveLayer != null) "该图层暂无照片"
                            else stringResource(R.string.gallery_empty)
                        } else {
                            stringResource(R.string.gallery_search_no_result)
                        },
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (tab == ArchiveTab.GEO) {
                        // 地理相册：按归档图层分组，组标题占满整行
                        photosByLayer.forEach { (layerName, list) ->
                            item(span = { GridItemSpan(3) }, key = "hdr_$layerName") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 10.dp, top = 10.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        layerName,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "${list.size} 张",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            items(list, key = { it.path }) { photo ->
                                PhotoCell(
                                    photo = photo,
                                    selected = photo.path in selectedPaths,
                                    onClick = {
                                        if (selectionMode) toggleSelect(photo)
                                        else onPhotoClick(photo)
                                    },
                                    onLongClick = {
                                        selectionMode = true
                                        toggleSelect(photo)
                                    }
                                )
                            }
                        }
                    } else {
                        items(visiblePhotos, key = Photo::path) { photo ->
                            PhotoCell(
                                photo = photo,
                                selected = photo.path in selectedPaths,
                                onClick = {
                                    if (selectionMode) toggleSelect(photo)
                                    else onPhotoClick(photo)
                                },
                                onLongClick = {
                                    selectionMode = true
                                    toggleSelect(photo)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    // v0.2.3 第 2 件：照片标记管理（原图层面板分组迁入）
    if (showPhotoMarkManager) {
        PhotoMarkManagerDialog(
            groups = photoMarkGroups,
            busy = photoMarkBusy,
            layerFlags = photoMarkLayerFlags,
            onLoadChange = onPhotoMarkLoadChange,
            onMapVisibleChange = onPhotoMarkMapVisibleChange,
            onPhotoClick = { item ->
                showPhotoMarkManager = false
                onPhotoMarkPhotoClick(item)
            },
            // D3：展开某层 = 整盘重扫（与本页「刷新索引」同一入口，不再有单层扫描路径）
            onExpandGroup = { onPhotoMarkRefresh() },
            onDismiss = { showPhotoMarkManager = false }
        )
    }

    // 批量删除二次确认：长按多选很容易碰到，没有确认一步误删就回不来了
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除照片") },
            text = { Text("确定删除选中的 ${selectedPaths.size} 张照片吗？删除后无法恢复。") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val toDelete = visiblePhotos.filter { it.path in selectedPaths }
                        if (toDelete.isNotEmpty()) onDeletePhotos(toDelete)
                        showDeleteConfirm = false
                        exitSelection()
                    }
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }
}

/** 照片格子（归档页两种页签共用；锁定 1:1 防 Coil 缓存命中撑破行高）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhotoCell(
    photo: Photo,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Box {
        AsyncImage(
            model = photo.uri,
            contentDescription = photo.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
        )
        if (selected) {
            Box(
                Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.35f))
            )
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = "已选中",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(22.dp)
            )
        }
    }
}

@Composable
private fun viewModeDescription(mode: GalleryViewMode): String = when (mode) {
    GalleryViewMode.GRID -> stringResource(R.string.gallery_view_grid)
    GalleryViewMode.BY_DATE -> stringResource(R.string.gallery_view_by_date)
    GalleryViewMode.BY_FOLDER -> stringResource(R.string.gallery_view_by_folder)
}

@Composable
private fun sortOrderDescription(order: PhotoSortOrder): String = when (order) {
    PhotoSortOrder.DATE_DESC -> stringResource(R.string.gallery_sort_date_desc)
    PhotoSortOrder.DATE_ASC -> stringResource(R.string.gallery_sort_date_asc)
    PhotoSortOrder.NAME_ASC -> stringResource(R.string.gallery_sort_name_asc)
    PhotoSortOrder.NAME_DESC -> stringResource(R.string.gallery_sort_name_desc)
    PhotoSortOrder.SIZE_DESC -> stringResource(R.string.gallery_sort_size_desc)
    PhotoSortOrder.SIZE_ASC -> stringResource(R.string.gallery_sort_size_asc)
}
