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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.core.PointInPolygon
import com.example.xiaofucamera.core.SpotFeatureMapper
import com.example.xiaofucamera.core.SpotGeometryResolver
import com.example.xiaofucamera.domain.model.GeoFix
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotPack
import com.example.xiaofucamera.domain.model.VectorSpotLayer

/** 图斑选择条目：spotpack 与 SHP 直读两类来源的统一视图。 */
data class SpotEntry(
    /** 归档目录名（pack.packName 或 layer.layerName）。 */
    val sourceName: String,
    val spotId: String,
    val rawSpotId: String?,
    /** 质心 (lon, lat)，距离排序用；无几何为 null。 */
    val centroid: Pair<Double, Double>?,
    val pack: SpotPack? = null,
    val spot: Spot? = null,
    val vectorLayer: VectorSpotLayer? = null,
    val vectorIndex: Int = -1,
)

/**
 * 图斑选择器（相机页抽屉顶部条，契约 docs/spotpack_contract_v1.md + v0.2 直读）：
 * - 显示当前选定图斑 spotId + 已拍张数；
 * - 点开图斑列表：有定位时按「当前位置 → 质心」距离升序，否则按导入顺序；
 * - 支持 spotId 搜索/筛选；「清除选择」回未选状态。
 */
@Composable
fun SpotSelectorSection(
    spotPacks: List<SpotPack>,
    vectorLayers: List<VectorSpotLayer>,
    selectedSpot: SelectedSpot?,
    currentLocation: GeoFix?,
    onSelectSpot: (SpotPack, Spot) -> Unit,
    onSelectVectorSpot: (VectorSpotLayer, Int) -> Unit,
    onClearSpot: () -> Unit,
    onSpotPhotoCount: (packName: String, spotId: String) -> Int,
    /** v0.2 R3 并发护栏：图层恢复/重建进行中——冻结列表交互（根治并发 OOM） */
    vectorWorkBusy: Boolean = false,
    modifier: Modifier = Modifier
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val accent = Color(SpotFeatureMapper.SPOT_STROKE_COLOR)
    val surface = MaterialTheme.colorScheme.surfaceVariant
    val hasSources = spotPacks.isNotEmpty() || vectorLayers.isNotEmpty()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(surface, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        // 摘要条：当前图斑状态 + 展开/收起
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    "图斑",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                if (!hasSources) {
                    Text(
                        "未导入图斑（地图页 → 图层 → 导入 SHP）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                } else {
                    Text(
                        selectedSpot?.spotId ?: "未选图斑",
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (selectedSpot != null) accent else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (selectedSpot != null) {
                        val count = remember(selectedSpot) {
                            onSpotPhotoCount(selectedSpot.packName, selectedSpot.spotId)
                        }
                        Text(
                            "已拍 $count 张",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (selectedSpot != null) {
                TextButton(onClick = onClearSpot) {
                    Text("清除", color = MaterialTheme.colorScheme.error)
                }
            }
            IconButton(onClick = { expanded = !expanded }, enabled = hasSources) {
                Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "收起图斑列表" else "展开图斑列表",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 展开的图斑列表
        if (expanded && hasSources) {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索 spotId", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            )
            Spacer(Modifier.height(8.dp))

            val entries = remember(spotPacks, vectorLayers, query, currentLocation) {
                buildList<SpotEntry> {
                    spotPacks.forEach { pack ->
                        pack.spots.forEach { spot ->
                            if (query.isBlank() || spot.spotId.contains(query, ignoreCase = true)) {
                                add(
                                    SpotEntry(
                                        sourceName = pack.packName,
                                        spotId = spot.spotId,
                                        rawSpotId = spot.rawSpotId,
                                        centroid = SpotGeometryResolver.centroidOf(spot)
                                            ?.let { it.lon to it.lat },
                                        pack = pack,
                                        spot = spot,
                                    )
                                )
                            }
                        }
                    }
                    vectorLayers.forEach { layer ->
                        layer.selectableIndices.forEach { idx ->
                            val sid = layer.spotIds[idx] ?: return@forEach
                            if (query.isBlank() || sid.contains(query, ignoreCase = true)) {
                                val c = layer.store.centroids
                                add(
                                    SpotEntry(
                                        sourceName = layer.layerName,
                                        spotId = sid,
                                        rawSpotId = layer.rawSpotIds[idx],
                                        centroid = c[idx * 2].let { lon ->
                                            if (lon == 0.0 && c[idx * 2 + 1] == 0.0) null
                                            else lon to c[idx * 2 + 1]
                                        },
                                        vectorLayer = layer,
                                        vectorIndex = idx,
                                    )
                                )
                            }
                        }
                    }
                    if (currentLocation != null) {
                        // 按当前位置到质心的距离升序；无质心/几何的排最后
                        sortBy { entry ->
                            entry.centroid?.let {
                                PointInPolygon.distanceMeters(
                                    currentLocation.latitude, currentLocation.longitude,
                                    it.second, it.first
                                )
                            } ?: Double.MAX_VALUE
                        }
                    }
                }
            }

            if (vectorWorkBusy) {
                // R3 并发护栏提示：图层重活进行中，列表冻结
                Text(
                    "图层恢复/重建中，列表暂不可滚动…",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.padding(bottom = 4.dp)
                )
            }
            Box(Modifier.height(220.dp)) {
                if (entries.isEmpty()) {
                    Text(
                        "没有匹配的图斑",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        // R3 并发护栏：图层重活进行中冻结滚动（后台重解析与前台滚动
                        // 并发抢 192M Java 堆曾致 osmdroid BitmapPool OOM）
                        userScrollEnabled = !vectorWorkBusy,
                    ) {
                        // key 带索引：真实 SHP 不同面要素的唯一值可能重复（同 spotId 多图斑），
                        // 纯 sourceName/spotId 作 key 会触发 LazyColumn "Key was already used" 崩溃
                        itemsIndexed(entries, key = { index, entry -> "$entry#$index" }) { _, entry ->
                            val isSelected = selectedSpot?.packName == entry.sourceName &&
                                selectedSpot.spotId == entry.spotId
                            val count = remember(entry.spotId, selectedSpot) {
                                onSpotPhotoCount(entry.sourceName, entry.spotId)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                                        else MaterialTheme.colorScheme.surface,
                                        RoundedCornerShape(8.dp)
                                    )
                                    .clickable {
                                        val pack = entry.pack
                                        val spot = entry.spot
                                        if (pack != null && spot != null) onSelectSpot(pack, spot)
                                        else entry.vectorLayer?.let { onSelectVectorSpot(it, entry.vectorIndex) }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        entry.spotId,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) accent else MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!entry.rawSpotId.isNullOrBlank() && entry.rawSpotId != entry.spotId) {
                                        Text(
                                            "原始：${entry.rawSpotId}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                // 距离（有定位时）+ 已拍张数
                                if (currentLocation != null) {
                                    entry.centroid?.let { c ->
                                        Text(
                                            PointInPolygon.formatDistance(
                                                PointInPolygon.distanceMeters(
                                                    currentLocation.latitude, currentLocation.longitude,
                                                    c.second, c.first
                                                )
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Spacer(Modifier.width(10.dp))
                                    }
                                }
                                Text(
                                    "$count 张",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
