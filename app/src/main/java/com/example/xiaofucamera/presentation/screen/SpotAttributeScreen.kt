package com.example.xiaofucamera.presentation.screen

import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.xiaofucamera.core.SpotPhotoDirectory
import com.example.xiaofucamera.domain.model.MainDbAttrEditModel
import com.example.xiaofucamera.domain.model.MainDbAttrField
import com.example.xiaofucamera.domain.model.Photo
import com.example.xiaofucamera.presentation.viewmodel.AppViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 图斑属性页（v0.2 R2，对标林地通属性全字段页）：
 * - 页顶：spotId +「拍照」「浏览照片」按钮；拍照**不再盲拍直出**——经
 *   [onCaptureWithPreview] 跳相机页预览确认（v0.2.1 第 10 件批复语义），
 *   pendingSpotCapture 已带当前图斑上下文，拍完自动返回属性链路；
 * - 属性区：全字段两列表格（字段名 + 值，DBF 原序全列，LazyColumn 虚拟化——
 *   211 字段流畅滚动；值按记录定位 + 偏移现场读，不缓存全表）；
 * - 照片区：当前 spotId 目录（{layerName}/{spotId}/）已有照片网格，可看大图。
 */
@Composable
fun SpotAttributeScreen(
    layerName: String,
    spotId: String,
    featureIndex: Int,
    /** 业务名原始值（主库层旧 F 号目录只读映射用；非主库层/无 → null）。 */
    rawSpotId: String? = null,
    /** 是否启用旧键只读映射（仅主库层 true：新键 JONYID 目录 + 旧业务值目录只读合并）。 */
    allowLegacyPhotoKeys: Boolean = false,
    photos: List<Photo>,
    onBack: () -> Unit,
    onLoadAttributes: suspend (layerName: String, featureIndex: Int) ->
        List<Pair<String, String?>>?,
    onOpenPhoto: (Photo) -> Unit,
    /** v0.2.1 第 10 件批复：属性页「拍照」→ 跳相机页预览确认（不盲拍直出） */
    onCaptureWithPreview: () -> Unit,
    appViewModel: AppViewModel,
    /** 阶段 3 G1：主库层属性编辑入口（默认 false／null → 非主库层逐位不变）。 */
    isMainDbLayer: Boolean = false,
    onLoadMainDbAttr: (suspend (layerName: String, spotId: String) -> MainDbAttrEditModel?)? = null,
    onSaveMainDbAttr: ((layerName: String, spotId: String, expectRev: Long, fieldId: Long, raw: String?, onDone: (Boolean, String?) -> Unit) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // 阶段 3 G1：主库属性模型（只读加载；保存成功后刷新 tick 重读拿新 rev）
    var mainDbModel by remember { mutableStateOf<MainDbAttrEditModel?>(null) }
    var mainDbError by remember { mutableStateOf<String?>(null) }
    var mainDbTick by remember { mutableIntStateOf(0) }
    var mainDbSaving by remember { mutableStateOf(false) }
    var mainDbEditField by remember { mutableStateOf<MainDbAttrField?>(null) }
    var mainDbSaveError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(isMainDbLayer, layerName, spotId, mainDbTick) {
        if (isMainDbLayer && onLoadMainDbAttr != null) {
            mainDbError = null
            val model = onLoadMainDbAttr(layerName, spotId)
            if (model == null) {
                mainDbError = "主库属性读取失败"
            } else {
                mainDbModel = model
            }
        }
    }
    // v0.2.1 第 10 件批复（更正版）：属性页「拍照」按钮保留，但不再自带
    // ImageCapture 盲拍绑定（原实现直接 takePicture 无预览）——点击经
    // [onCaptureWithPreview] 跳相机页预览确认。无预览盲拍语义全局废弃，
    // 唯一快门在相机页本体。

    // v0.2.1 第 8 件：照片栏改为**纯读图斑目录**（DCIM/JONY外业相机/{layerBase}/{spotId}/，
    // 与拍照写入同源、无日期子层，推导规则见 core/SpotPhotoDirectory）。
    // 旧实现拿全局照片列表（MediaStore 绝对路径）按归档相对路径做前缀过滤，
    // 永远匹配不上 → 「浏览照片(0)」与磁盘不符的根因。
    var spotDirPhotos by remember { mutableStateOf<List<Photo>>(emptyList()) }
    var dirScanTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(layerName, spotId, rawSpotId, allowLegacyPhotoKeys, dirScanTick) {
        spotDirPhotos = withContext(Dispatchers.IO) {
            val publicRoot = Environment.getExternalStorageDirectory()
            // 阶段 2（P2-04）：主库层照片键已切 JONYID；旧 F 号目录只读合并展示（不迁移不双写）；
            // 非主库层 allowLegacyPhotoKeys=false → 行为与旧版逐位一致（只读 spotId 目录）。
            com.example.xiaofucamera.core.PhotoLegacyKeyResolver.listPhotos(
                publicRoot, layerName, spotId, rawSpotId, allowLegacyPhotoKeys
            ).map {
                Photo(
                    uri = android.net.Uri.fromFile(it.file),
                    name = it.name,
                    path = it.file.absolutePath,
                    timestamp = it.lastModified,
                    size = it.size
                )
            }
        }
    }
    // 进页面刷一次全局照片索引：PhotoViewer 按 path 映射全局下标（见 AppNavHost 接线）
    LaunchedEffect(Unit) { appViewModel.loadPhotos() }
    val spotPhotos = spotDirPhotos

    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    var attributes by remember { mutableStateOf<List<Pair<String, String?>>?>(null) }
    var loadingError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(layerName, featureIndex) {
        loadingError = null
        val result = onLoadAttributes(layerName, featureIndex)
        if (result == null) {
            loadingError = "属性读取失败（图层未导入或 DBF 不可读）"
            attributes = emptyList()
        } else {
            attributes = result
        }
    }

    // 「点在图斑内」提示随旧盲拍绑定移除：拍摄走相机页预览，onCapture 自带同语义判断。

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("图斑属性", style = MaterialTheme.typography.titleMedium)
                        Text(
                            spotId,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 页顶操作：拍照（跳相机页预览确认）+ 浏览照片（切照片页签）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onCaptureWithPreview,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PhotoCamera, null, Modifier.height(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("拍照")
                }
                OutlinedButton(
                    onClick = { tab = 1 },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.PhotoLibrary, null, Modifier.height(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("浏览照片（${spotPhotos.size}）")
                }
            }

            TabRow(selectedTabIndex = tab) {
                val attrCount = if (isMainDbLayer) mainDbModel?.fields?.size else attributes?.size
                Tab(
                    selected = tab == 0,
                    onClick = { tab = 0 },
                    text = { Text("属性${attrCount?.let { "（$it）" } ?: ""}") }
                )
                Tab(
                    selected = tab == 1,
                    onClick = { tab = 1 },
                    text = { Text("照片（${spotPhotos.size}）") }
                )
            }

            when {
                tab == 0 -> if (isMainDbLayer) {
                    MainDbAttrContent(
                        model = mainDbModel,
                        error = mainDbError,
                        saveError = mainDbSaveError,
                        onEdit = { field ->
                            mainDbSaveError = null
                            mainDbEditField = field
                        },
                    )
                } else {
                    AttributeTable(attributes, loadingError)
                }
                else -> PhotoGrid(spotPhotos, onOpenPhoto)
            }
        }
    }

    // 阶段 3 G1：单字段编辑对话框（选中要素 → 属性页 → 点字段行 → 改/保存）
    val editingField = mainDbEditField
    val modelForEdit = mainDbModel
    if (editingField != null && modelForEdit != null) {
        MainDbAttrEditDialog(
            model = modelForEdit,
            field = editingField,
            saving = mainDbSaving,
            error = mainDbSaveError,
            onCancel = {
                if (!mainDbSaving) {
                    mainDbEditField = null
                    mainDbSaveError = null
                }
            },
            onSave = { raw ->
                if (!mainDbSaving && onSaveMainDbAttr != null) {
                    mainDbSaving = true
                    mainDbSaveError = null
                    onSaveMainDbAttr(
                        layerName,
                        spotId,
                        modelForEdit.rev,
                        editingField.fieldId,
                        raw,
                    ) { ok, err ->
                        mainDbSaving = false
                        if (ok) {
                            mainDbEditField = null
                            mainDbSaveError = null
                            mainDbTick++
                            Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                        } else {
                            mainDbSaveError = err ?: "保存失败"
                        }
                    }
                }
            },
        )
    }
}

/**
 * 阶段 3 G1：主库层属性 tab 渲染（JONYID 行 + 字段原值）。
 * 只读层/不可编字段不给点击入口，只读原因在顶部与行尾明示。
 */
@Composable
private fun MainDbAttrContent(
    model: MainDbAttrEditModel?,
    error: String?,
    saveError: String?,
    onEdit: (MainDbAttrField) -> Unit,
) {
    when {
        error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(error, color = MaterialTheme.colorScheme.error)
        }
        model == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "JONYID",
                            modifier = Modifier.width(128.dp),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            "JONY${model.jonyid}",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (!model.editable) {
                        Text(
                            "只读：${model.blockReason ?: "只读"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (saveError != null) {
                        Text(
                            saveError,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
            itemsIndexed(model.fields, key = { _, field -> field.fieldId }) { index, field ->
                val clickable = model.editable && field.editable
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (index % 2 == 0) MaterialTheme.colorScheme.surface
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        )
                        .then(if (clickable) Modifier.clickable { onEdit(field) } else Modifier)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        field.name,
                        modifier = Modifier.width(128.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            field.value?.takeIf { it.isNotEmpty() } ?: "—",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        if (!field.editable && field.readOnlyReason != null) {
                            Text(
                                "只读：${field.readOnlyReason}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 阶段 3 G1：单字段编辑框（文本/整数/小数/日期/字典单选/布尔单选；保存失败框内红字不关框）。 */
@Composable
private fun MainDbAttrEditDialog(
    model: MainDbAttrEditModel,
    field: MainDbAttrField,
    saving: Boolean,
    error: String?,
    onCancel: () -> Unit,
    onSave: (String?) -> Unit,
) {
    var input by remember(field.fieldId) { mutableStateOf(field.value ?: "") }
    AlertDialog(
        onDismissRequest = { if (!saving) onCancel() },
        title = { Text(field.name) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                when {
                    field.fieldType == "DICT" -> {
                        val options = if (field.required) field.options else listOf("") + field.options
                        options.forEach { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { input = option }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = input == option,
                                    onClick = { input = option },
                                )
                                Text(option.ifEmpty { "（清空）" })
                            }
                        }
                    }
                    field.fieldType == "BOOLEAN" -> {
                        val options = if (field.required) listOf("T", "F") else listOf("", "T", "F")
                        options.forEach { option ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { input = option }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = input == option,
                                    onClick = { input = option },
                                )
                                Text(option.ifEmpty { "（清空）" })
                            }
                        }
                    }
                    else -> {
                        OutlinedTextField(
                            value = input,
                            onValueChange = { input = it },
                            label = { Text(field.name) },
                            supportingText = {
                                val hint = when {
                                    field.fieldType == "DATE" && field.required -> "yyyy-MM-dd；必填，不能为空"
                                    field.fieldType == "DATE" -> "yyyy-MM-dd"
                                    field.required -> "必填，不能为空"
                                    else -> ""
                                }
                                if (hint.isNotEmpty()) Text(hint)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (!model.nameField.isNullOrBlank() && field.name == model.nameField) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "提示：修改名称后，旧 F 号照片目录不再合并显示（JONY 照片目录不受影响）",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (error != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(input) }, enabled = !saving) {
                Text(if (saving) "保存中…" else "保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !saving) {
                Text("取消")
            }
        },
    )
}

/** 全字段两列表格（字段名 + 值，DBF 原序全列）。 */
@Composable
private fun AttributeTable(
    attributes: List<Pair<String, String?>>?,
    loadingError: String?,
) {
    when {
        loadingError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(loadingError, color = MaterialTheme.colorScheme.error)
        }
        attributes == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        attributes.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("无属性记录", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(attributes) { index, (name, value) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (index % 2 == 0) MaterialTheme.colorScheme.surface
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        name,
                        modifier = Modifier.width(128.dp),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        // v0.2.1 收尾第 1 件：数值展示层格式化（原始数据不动，文本字段原样）
                        value?.let { com.example.xiaofucamera.core.NumericDisplayFormatter.format(it) } ?: "—",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

/** 照片网格：3 列缩略图，点开大图（复用全局 PhotoViewer）。 */
@Composable
private fun PhotoGrid(
    photos: List<Photo>,
    onOpenPhoto: (Photo) -> Unit,
) {
    if (photos.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("本图斑暂无照片", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        itemsIndexed(photos, key = { _, p -> p.uri.toString() + "#" + p.path }) { _, photo ->
            AsyncImage(
                model = photo.uri,
                contentDescription = photo.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .clickable { onOpenPhoto(photo) }
            )
        }
    }
}
