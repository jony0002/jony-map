package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.xiaofucamera.data.photomark.PhotoMarkLayerKeys
import com.example.xiaofucamera.domain.model.PhotoMarkGroup
import com.example.xiaofucamera.domain.model.PhotoMarkGroupType
import com.example.xiaofucamera.domain.model.PhotoMarkItem

private val PhotoDotYellow = Color(0xFFFFC400)

/**
 * 照片标记管理弹窗（v0.2.3 第 2 件：入口从图层管理面板迁到照片归档页）。
 *
 * 内容与原「照片标记层」分组一致——
 * 图层基名 → 图斑 ID → 照片 两级列表，每层两个开关（加载照片 / 地图显示）。
 * 迁出原因：用户要求图层管理面板只保留矢量/影像两组，照片标记属归档域。
 *
 * D3（v0.2.3）：展开某层 = 通知调用方**整盘重扫**（[onExpandGroup]），不再有单层扫描路径——
 * 单层扫描会把别层目录挡在门外，正是 r27「下拉只剩直接拍照」的根因之一。
 */
@Composable
fun PhotoMarkManagerDialog(
    groups: List<PhotoMarkGroup>,
    busy: Boolean,
    layerFlags: Map<String, PhotoMarkLayerKeys.Flags>,
    onLoadChange: (layerName: String, enabled: Boolean) -> Unit,
    onMapVisibleChange: (layerName: String, visible: Boolean) -> Unit,
    onPhotoClick: (PhotoMarkItem) -> Unit,
    /** 展开任意图层组 → 整盘重扫（与地图面板、本页刷新同一入口）。 */
    onExpandGroup: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 3.dp
        ) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "照片标记",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Text(
                    if (busy) "索引扫描中…"
                    else "${groups.sumOf { it.locatedCount }} 张已定位" +
                        "（黄边框=未查看，缩略图填充=当前查看）",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
                Spacer(Modifier.size(8.dp))
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    groups.forEach { group ->
                        PhotoMarkGroupBlock(
                            group = group,
                            flags = layerFlags[group.name] ?: PhotoMarkLayerKeys.Flags(),
                            onLoadChange = onLoadChange,
                            onMapVisibleChange = onMapVisibleChange,
                            onPhotoClick = onPhotoClick,
                            onExpandGroup = onExpandGroup
                        )
                    }
                    if (groups.isEmpty() && !busy) {
                        Text(
                            "暂无照片（拍摄后自动出现在这里）",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

/** 单个照片标记组（图层组带两开关，直接拍照/未定位常驻无开关）。 */
@Composable
private fun PhotoMarkGroupBlock(
    group: PhotoMarkGroup,
    flags: PhotoMarkLayerKeys.Flags,
    onLoadChange: (String, Boolean) -> Unit,
    onMapVisibleChange: (String, Boolean) -> Unit,
    onPhotoClick: (PhotoMarkItem) -> Unit,
    onExpandGroup: () -> Unit,
) {
    val isSpot = group.type == PhotoMarkGroupType.SPOT
    val loaded = !isSpot || flags.loadPhotos
    val isEmpty = group.spotGroups.isEmpty() && group.directItems.isEmpty()
    // 常驻组无内容不占行；图层组即使未加载也占行（两开关挂在这一行）
    if (isEmpty && !isSpot) return

    var expanded by rememberSaveable("pm_" + group.name) { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val next = !expanded
                expanded = next
                if (next && isSpot) onExpandGroup()
            }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(6.dp))
        if (isSpot) {
            Box(
                Modifier
                    .size(8.dp)
                    .background(PhotoDotYellow, CircleShape)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            group.name,
            color = if (loaded) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            when {
                !loaded -> "未加载"
                isSpot -> "${group.spotGroups.size} 图斑 · ${group.totalCount} 张"
                else -> "${group.totalCount} 张"
            },
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp
        )
        if (isSpot) {
            PhotoMarkFlagToggle(
                icon = Icons.Default.Download,
                checked = flags.loadPhotos,
                contentDescription = if (flags.loadPhotos) "不加载该层照片" else "加载该层照片",
            ) { onLoadChange(group.name, !flags.loadPhotos) }
            PhotoMarkFlagToggle(
                icon = if (flags.mapVisible) Icons.Default.Visibility
                else Icons.Default.VisibilityOff,
                checked = flags.mapVisible,
                contentDescription = if (flags.mapVisible) "该层箭头不显示在地图"
                else "该层箭头显示在地图",
            ) { onMapVisibleChange(group.name, !flags.mapVisible) }
        }
    }

    if (expanded) {
        if (isSpot) {
            if (!loaded) {
                Text(
                    "该层照片未加载（点 ⬇ 加载）",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(start = 20.dp, top = 2.dp)
                )
            }
            // r28：分组内容不再随开关清空（清空会让下拉丢掉该层），
            // 所以「未加载」的层在这里显式不展开图斑行，只留上面的提示。
            val spotsToShow = if (loaded) group.spotGroups else emptyList()
            spotsToShow.forEach { spot ->
                var spotExpanded by rememberSaveable("pms_" + group.name + "_" + spot.spotId) {
                    mutableStateOf(false)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { spotExpanded = !spotExpanded }
                        .padding(start = 20.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (spotExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        spot.spotId,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${spot.items.size} 张",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                }
                if (spotExpanded) {
                    spot.items.forEach { item ->
                        PhotoMarkRow(item = item, onClick = { onPhotoClick(item) }, indent = 40)
                    }
                }
            }
        } else {
            group.directItems.forEach { item ->
                PhotoMarkRow(item = item, onClick = { onPhotoClick(item) }, indent = 20)
            }
        }
    }
}

@Composable
private fun PhotoMarkFlagToggle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    checked: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, modifier = Modifier.size(34.dp)) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = if (checked) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
            modifier = Modifier.size(17.dp)
        )
    }
}

@Composable
private fun PhotoMarkRow(item: PhotoMarkItem, onClick: () -> Unit, indent: Int) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = indent.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        coil.compose.AsyncImage(
            model = java.io.File(item.path),
            contentDescription = item.name,
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            modifier = Modifier
                .size(38.dp)
                .background(
                    MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(6.dp)
                )
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                item.name,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                (if (item.latitude == null) "未定位 · " else "") +
                    java.text.SimpleDateFormat(
                        "yyyy/MM/dd HH:mm", java.util.Locale.CHINA
                    ).format(java.util.Date(item.capturedAt)),
                color = if (item.latitude == null) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 10.sp
            )
        }
    }
}
