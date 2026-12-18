package com.example.xiaofucamera.presentation.screen

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.example.xiaofucamera.domain.model.Photo
import com.example.xiaofucamera.domain.model.PhotoExif
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 照片预览页（对齐原版样式）：
 * - 顶部：返回 + 拍摄时间（标题）+ 来源文件夹（小字），不再显示冗长文件名；
 * - 中部：黑底完整显示照片（Fit），两侧翻页箭头；
 * - 底部：发送 / 重命名 / 删除 / 详情 四个操作。
 */
@Composable
fun PhotoViewerScreen(
    photos: List<Photo>,
    initialIndex: Int,
    exif: PhotoExif?,
    onBack: () -> Unit,
    onDelete: (Photo) -> Unit,
    onRename: (Photo, String) -> Unit,
    onPhotoChanged: (Photo) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // 索引只在首次进入时取 initialIndex；之后列表收缩（删除当前张）**不**重置回 initialIndex，
    // 而是在展示时同步钳制（displayIndex）：
    // - 删除非最后一张 → 同索引显示原来的下一张；
    // - 删除最后一张 → 越界钳到新最后一张（即倒数第 2 张）；
    // - 删到空 → photo == null → onBack 回相册（「暂无照片」）。
    // 旧实现 remember(initialIndex, photos.size) 会在 size 变化时把索引拽回 initialIndex，
    // 翻页后删除会跳回进入时的位置，一并修掉。
    var currentIndex by remember { mutableStateOf(initialIndex) }
    val displayIndex = currentIndex.coerceIn(0, photos.lastIndex.coerceAtLeast(0))
    var showDetail by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val photo = photos.getOrNull(displayIndex)

    LaunchedEffect(photo?.path) {
        photo?.let(onPhotoChanged)
    }

    if (photo == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 顶部：返回箭头 + 时间标题 + 来源文件夹（替代原来的长文件名大标题）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(start = 4.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.Default.ArrowBack,
                    contentDescription = "返回",
                    tint = Color.White
                )
            }
            Spacer(Modifier.width(4.dp))
            Column {
                Text(
                    text = formatViewerTime(photo.timestamp),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    text = sourceFolderName(photo.path),
                    color = Color(0xFF9E9E9E),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // 图片区：黑底、完整显示（不裁切）
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            AsyncImage(
                model = photo.uri,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
            // 左右翻页（半透明圆底，避免压在图上不好点）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                PageArrow(
                    icon = Icons.Default.ChevronLeft,
                    enabled = displayIndex > 0
                ) { currentIndex = displayIndex - 1 }
                PageArrow(
                    icon = Icons.Default.ChevronRight,
                    enabled = displayIndex < photos.lastIndex
                ) { currentIndex = displayIndex + 1 }
            }
        }

        // 底部操作栏：发送 / 重命名 / 删除 / 详情
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ViewerAction(Icons.Default.Share, "发送") { sharePhoto(context, photo) }
            ViewerAction(Icons.Default.Edit, "重命名") { showRename = true }
            ViewerAction(
                icon = Icons.Default.Delete,
                label = "删除",
                tint = Color(0xFFE53935)
            ) { showDeleteConfirm = true }
            ViewerAction(Icons.Default.Info, "详情") { showDetail = true }
        }
    }

    if (showDetail) {
        PhotoDetailDialog(photo = photo, exif = exif, onDismiss = { showDetail = false })
    }

    // r36：删除二次确认（真机实测：视图里单击「删除」立即生效且自动跳下一张，
    // 极易在连续看图时误删；网格多选删除早有确认，这里补齐同一口径）。
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("删除照片") },
            text = {
                Text(
                    "确定删除这张照片吗？删除后无法恢复。\n" +
                        "（照片会进入系统「最近删除」，本应用不会再动它。）"
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(photo)
                    }
                ) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    if (showRename) {
        var name by remember(photo.path) { mutableStateOf(photo.name.substringBeforeLast('.')) }
        AlertDialog(
            onDismissRequest = { showRename = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRename(photo, name)
                        showRename = false
                    },
                    enabled = name.isNotBlank()
                ) {
                    Text("重命名")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRename = false }) { Text("取消") }
            },
            title = { Text("重命名") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true
                )
            }
        )
    }
}

/** 圆形半透明翻页按钮。 */
@Composable
private fun PageArrow(
    icon: ImageVector,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .padding(horizontal = 6.dp)
            .background(
                if (enabled) Color.Black.copy(alpha = 0.35f) else Color.Transparent,
                CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        IconButton(onClick = onClick, enabled = enabled) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) Color.White else Color.Transparent
            )
        }
    }
}

/** 底部操作项：图标 + 文字。 */
@Composable
private fun ViewerAction(
    icon: ImageVector,
    label: String,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .padding(horizontal = 8.dp)
    ) {
        IconButton(onClick = onClick) {
            Icon(icon, contentDescription = label, tint = tint)
        }
        Text(
            text = label,
            color = tint,
            style = MaterialTheme.typography.labelMedium
        )
    }
}

/** 照片详情弹窗（深色卡片，分组展示完整 EXIF 信息）。 */
@Composable
private fun PhotoDetailDialog(
    photo: Photo,
    exif: PhotoExif?,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFF1E1E20),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 22.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = "照片详情",
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "EXIF 元数据信息",
                    color = Color(0xFF8E8E93),
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(Modifier.height(18.dp))

                DetailSection("基本信息")
                DetailRow("文件名", photo.name)
                DetailRow("大小", formatSize(photo.size))
                DetailRow("拍摄时间", formatDetailTime(exif?.dateTime, photo.timestamp))
                DetailRow(
                    "分辨率",
                    if (exif?.width != null && exif.height != null) {
                        "${exif.width} × ${exif.height} 像素"
                    } else {
                        null
                    }
                )

                DetailSection("设备信息")
                DetailRow("制造商", exif?.make?.trim())
                DetailRow("型号", exif?.model?.trim())

                DetailSection("位置信息")
                DetailRow("纬度", exif?.latitude?.let { formatDegree(it) })
                DetailRow("经度", exif?.longitude?.let { formatDegree(it) })
                DetailRow("拍摄方位", formatBearing(exif))

                DetailSection("方向信息")
                DetailRow("图片方向", exif?.imageOrientation)

                DetailSection("相机参数")
                DetailRow("焦距", exif?.focalLength)
                DetailRow("光圈", exif?.aperture?.let { "f/$it" })
                DetailRow("ISO", exif?.iso)

                Spacer(Modifier.height(10.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text("关闭", color = Color(0xFF4A9EFF))
                }
            }
        }
    }
}

@Composable
private fun DetailSection(title: String) {
    Spacer(Modifier.height(16.dp))
    Text(
        text = title,
        color = Color(0xFF4A9EFF),
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.Medium
    )
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun DetailRow(label: String, value: String?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = Color(0xFFB0B0B5),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value?.takeIf { it.isNotBlank() } ?: "未知",
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1.4f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

/** 预览页标题：拍摄时间 "yyyy-MM-dd HH:mm"。 */
private fun formatViewerTime(timestamp: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(Date(timestamp))

/** 详情里的拍摄时间：优先 EXIF（"yyyy:MM:dd HH:mm:ss"），回退文件时间。 */
private fun formatDetailTime(exifDateTime: String?, timestamp: Long): String {
    val fallback = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(Date(timestamp))
    if (exifDateTime.isNullOrBlank()) return fallback
    return runCatching {
        val parsed = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.getDefault())
            .parse(exifDateTime) ?: return@runCatching exifDateTime
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(parsed)
    }.getOrDefault(exifDateTime)
}

/** 文件大小：统一按 KB 显示（与原版详情一致）。 */
private fun formatSize(bytes: Long): String =
    if (bytes <= 0L) "未知" else "${bytes / 1024} KB"

/** 经纬度：6 位小数 + 度符号。 */
private fun formatDegree(value: Double): String =
    String.format(Locale.CHINA, "%.6f°", abs(value))

/** 拍摄方位：中文方位名 + 取整角度（如 "北 19°"）。 */
private fun formatBearing(exif: PhotoExif?): String? {
    val degrees = exif?.directionDegrees ?: return exif?.gpsDirection
    val name = exif.gpsDirection ?: bearingName(degrees)
    return "$name ${degrees.roundToInt() % 360}°"
}

private fun bearingName(degrees: Float): String = when {
    degrees >= 337.5f || degrees < 22.5f -> "北"
    degrees < 67.5f -> "东北"
    degrees < 112.5f -> "东"
    degrees < 157.5f -> "东南"
    degrees < 202.5f -> "南"
    degrees < 247.5f -> "西南"
    degrees < 292.5f -> "西"
    else -> "西北"
}

/** 照片所在文件夹名（预览页副标题）；取不到时回退归档根名（P2 HARD-1：单一来源）。 */
private fun sourceFolderName(path: String): String =
    File(path).parentFile?.name?.takeIf { it.isNotBlank() }
        ?: com.example.xiaofucamera.core.SpotPhotoDirectory.ROOT_FOLDER

/** 调起系统分享。 */
private fun sharePhoto(context: Context, photo: Photo) {
    runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            File(photo.path)
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "发送照片"))
    }
}
