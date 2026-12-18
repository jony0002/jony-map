package com.example.xiaofucamera.data.repository

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.util.SizeF
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.core.ZoomState
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import com.example.xiaofucamera.core.CameraOptics
import com.example.xiaofucamera.core.ExifCaptureTime
import com.example.xiaofucamera.core.ExifFieldCatalog
import com.example.xiaofucamera.core.ExifGpsDirection
import com.example.xiaofucamera.core.ExifTagPreserver
import com.example.xiaofucamera.core.SpotIdSanitizer
import com.example.xiaofucamera.core.ExifLocationComment
import com.example.xiaofucamera.core.XmpInjector
import com.example.xiaofucamera.core.ar.CameraProfile
import com.example.xiaofucamera.core.computeFocal35
import com.example.xiaofucamera.core.geomag.WatermarkAzimuth
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.PhotoMetadata
import com.example.xiaofucamera.domain.model.SpotPhotoNaming
import com.example.xiaofucamera.domain.model.PhotoNamingRule
import com.example.xiaofucamera.domain.model.WatermarkAlignment
import com.example.xiaofucamera.domain.model.WatermarkBorderStyle
import com.example.xiaofucamera.domain.model.WatermarkColor
import com.example.xiaofucamera.domain.model.WatermarkFontStyle
import com.example.xiaofucamera.domain.model.WatermarkLineBuilder
import com.example.xiaofucamera.domain.model.WatermarkSettings
import com.example.xiaofucamera.domain.model.WatermarkTextEffect
import com.example.xiaofucamera.domain.repository.CameraRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import com.example.xiaofucamera.core.SpotPhotoDirectory
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 相机仓储实现。
 *
 * 还原自 jadx 反编译产物 CameraRepositoryImpl.java + CameraRepositoryImplKt.java：
 * - 反编译中的 `Object xxx(..., InterfaceC1032rb)` 一律还原为 suspend fun；
 * - `AbstractC1077sb` 为 Continuation 状态机基类、`AbstractC1132tl.o(...)` 为 null 检查，均已删除；
 * - CameraX 部分还原为 ProcessCameraProvider 体系下的 ImageCapture / CameraControl / CameraInfo 调用，
 *   camera 与 imageCapture 由 UI 层 bindToLifecycle 后通过 updateCamera()/updateImageCapture() 注入；
 * - 照片写入：API 29+ 走 MediaStore（relative_path = DCIM/JONY外业相机/...），API 28- 走公共目录文件；
 * - 写 EXIF 使用 androidx.exifinterface.media.ExifInterface，含拍摄时间 / 设备型号 / 经纬度 / 拍摄方向。
 */
@Singleton
class CameraRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : CameraRepository {

    companion object {
        private const val TAG = "XC_Camera"

        /** 来自反编译 CameraRepositoryImplKt.ROOT_FOLDER。 */
        /** P2 HARD-1：唯一来源 [SpotPhotoDirectory.ROOT_FOLDER]。 */
        private const val ROOT_FOLDER = SpotPhotoDirectory.ROOT_FOLDER
        private const val MIME_TYPE_JPEG = "image/jpeg"
        private const val ORIGINAL_SUFFIX = "_原图"
        private const val WATERMARK_SUFFIX = "_水印"
        private const val MAX_WATERMARK_BITMAP = 2048
    }

    private var camera: Camera? = null
    private var imageCapture: ImageCapture? = null

    /**
     * 当前相机的光学参数（拍摄时实时读取 CameraCharacteristics，禁止硬编码机型数值）。
     * 在 updateCamera() 时解析；为 null 表示读不到（回抄链里原生值兜底）。
     */
    @Volatile
    private var cameraOptics: CameraOptics? = null

    /**
     * 当前相机的 AR 物理档案，在 updateCamera() 时与 [cameraOptics] 一起解析。
     * null = 读不到（叠加层不绘制，见 [cameraProfile]）。
     */
    @Volatile
    private var arCameraProfile: CameraProfile? = null

    private val zoomStateFlow = MutableStateFlow<ZoomState>(
        ZoomStateValue(ratio = 1f, minRatio = 1f, maxRatio = 1f, linear = 0f)
    )

    override suspend fun capturePhoto(
        metadata: Deferred<PhotoMetadata>,
        settings: AppSettings,
        folderPath: String,
        spotId: String?
    ): Uri? = withContext(Dispatchers.Main) {
        val capture = imageCapture ?: return@withContext null

        val safeFolderPath = sanitizeFolderPath(folderPath)
        val displayName = generatePhotoName(settings, safeFolderPath, spotId)
        val relativePath = mediaRelativePath(safeFolderPath)

        val legacyFile = if (Build.VERSION.SDK_INT < 29) {
            if (!hasLegacyWritePermission(context)) return@withContext null
            createLegacyOutputFile(safeFolderPath, displayName) ?: return@withContext null
        } else {
            null
        }

        val outputOptions = if (legacyFile != null) {
            ImageCapture.OutputFileOptions.Builder(legacyFile).build()
        } else {
            ImageCapture.OutputFileOptions.Builder(
                context.contentResolver,
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                buildImageValues(displayName, relativePath, true)
            ).build()
        }

        val savedUri = suspendCancellableCoroutine<Uri?> { continuation ->
            capture.takePicture(
                outputOptions,
                ContextCompat.getMainExecutor(context),
                object : ImageCapture.OnImageSavedCallback {
                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                        // 内联自 CameraRepositoryImpl$capturePhoto$2$1$onImageSaved$1
                        val uri = outputFileResults.savedUri ?: legacyFile?.let { Uri.fromFile(it) }
                        continuation.resumeIfActive(uri)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        continuation.resumeIfActive(null)
                    }
                }
            )
        } ?: return@withContext null

        processCapturedPhoto(
            uri = savedUri,
            photoFile = legacyFile,
            isPending = legacyFile == null,
            safeFolderPath = safeFolderPath,
            displayName = displayName,
            metadata = metadata,
            settings = settings
        )
    }

    /**
     * 拍照后的统一后处理：写 EXIF →（可选）保存原图副本 →（可选）叠加水印 → 解除 pending。
     * 还原自 jadx 反编译产物 CameraRepositoryImpl.processCapturedPhoto。
     */
    private suspend fun processCapturedPhoto(
        uri: Uri,
        photoFile: File?,
        isPending: Boolean,
        safeFolderPath: String,
        displayName: String,
        metadata: Deferred<PhotoMetadata>,
        settings: AppSettings
    ): Uri? {
        if (!shouldRunPostProcessing(uri, photoFile ?: File(""))) {
            publishMediaStoreUri(uri)
            return uri
        }

        // 元数据在快门走完、进入后处理时才收口：拍照不等定位/地址解析（快门延迟的元凶）。
        // 采集失败（定位异常/网络断）**不丢照片**——降级为空元数据，只是没坐标/水印缺行。
        val resolvedMetadata = runCatching { metadata.await() }
            .onFailure { Log.w(TAG, "元数据采集失败，按空元数据保存", it) }
            .getOrDefault(PhotoMetadata())

        // 原生 EXIF 快照（V0.15 的 42 标签策略恢复，见 ExifTagPreserver）：必须在**任何
        // 重压之前**抓取——水印重压会整段清空 EXIF，第二次 writeExifData 只能靠这份
        // 快照恢复原生标签（FocalLength/ISO/曝光参数…）。首写不重压，原生标签天然存活。
        val exifSnapshot = if (settings.watermarkSettings.enabled) {
            runCatching { readExifSnapshot(uri, photoFile) }
                .onFailure { Log.w(TAG, "原生 EXIF 快照失败，水印重存将只写受控标签", it) }
                .getOrNull()
        } else {
            null
        }

        runCatching { writeExifData(uri, photoFile, resolvedMetadata, settings) }

        val watermark = settings.watermarkSettings
        if (watermark.enabled) {
            if (watermark.saveOriginalCopy) {
                // 叠加水印前先复制一份未加水印的原始副本
                runCatching {
                    duplicateMediaStoreImage(
                        uri,
                        displayName + ORIGINAL_SUFFIX,
                        mediaRelativePath(safeFolderPath)
                    )
                }
            }
            val applied = runCatching {
                applyWatermarkToMediaStoreUri(uri, watermark, resolvedMetadata)
            }.onFailure { Log.w(TAG, "水印叠加失败", it) }
                .getOrDefault(false)
            if (applied) {
                // 重写像素后 JPEG 里的 EXIF 已被清空，必须补写一次；
                // 此时像素已按原 EXIF 转正，Orientation 固定为 1。
                // 快照 + 光学参数随行：原生标签回抄 + 焦距兜底链（HFOV/VFOV 来源）。
                runCatching {
                    writeExifData(
                        uri,
                        photoFile,
                        resolvedMetadata,
                        settings,
                        forceUpright = true,
                        snapshot = exifSnapshot
                    )
                }.onFailure { Log.w(TAG, "重写 EXIF 失败", it) }
            }
        }

        // XMP（Oriented Imagery 姿态角）必须在像素定稿之后写：水印重写会整文件重压、
        // 连 XMP 一起清掉。放在两次 writeExifData 之后只写一次。
        runCatching { writeXmp(uri, photoFile, resolvedMetadata) }
            .onFailure { Log.w(TAG, "XMP 写入失败", it) }

        if (isPending) publishMediaStoreUri(uri)
        return uri
    }

    /**
     * 写 XMP APP1 段（drone-dji 命名空间，ArcGIS Pro Oriented Imagery 可读）：
     * 姿态角 Pitch/Roll + Heading + 拍摄时间 + GPS。符号约定见 [XmpInjector] 类 KDoc
     * （App 内部 pitch 与 DJI 云台角同约定，直通不转换）。
     * 失败只打日志——XMP 是增强信息，绝不能让照片保存失败。
     */
    private suspend fun writeXmp(uri: Uri, photoFile: File?, metadata: PhotoMetadata) =
        withContext(Dispatchers.IO) {
            val data = XmpInjector.OrientedImagery(
                pitch = metadata.pitch,
                roll = metadata.roll,
                heading = metadata.orientation,
                latitude = metadata.latitude.takeIf { metadata.hasLocation },
                longitude = metadata.longitude.takeIf { metadata.hasLocation },
                // 与 EXIF GPSAltitude 同纪律：气压估算高度不冒充大地高
                altitude = metadata.altitude.takeIf { metadata.hasAltitude && !metadata.altitudeEstimated },
                // 与 EXIF 时间三标签同源（拍摄时刻），不再是注入时刻——
                // ArcGIS 链路上 XMP CreateDate 与 EXIF DateTimeOriginal 必须能对上
                captureTimeIso = ExifCaptureTime.isoFormat(
                    if (metadata.capturedAtMillis > 0L) metadata.capturedAtMillis else System.currentTimeMillis()
                )
            )
            when (uri.scheme) {
                "content" -> {
                    val original = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@withContext
                    val injected = XmpInjector.inject(original, data)
                    if (!injected.contentEquals(original)) {
                        context.contentResolver.openOutputStream(uri, "wt")?.use {
                            it.write(injected)
                        }
                    }
                }
                else -> {
                    val file = photoFile ?: File(uri.path ?: return@withContext)
                    if (!file.exists()) return@withContext
                    val original = FileInputStream(file).use { it.readBytes() }
                    val injected = XmpInjector.inject(original, data)
                    if (!injected.contentEquals(original)) {
                        FileOutputStream(file).use { it.write(injected) }
                    }
                }
            }
        }

    /** 写 EXIF：content:// 走文件描述符，file:// 走绝对路径。
     *  [snapshot] 非空表示这是水印重存（第二次写入）：追加原生标签回抄 + 焦距兜底链
     *  + 重压后实际尺寸四件套（ExifTagPreserver 策略，见其 KDoc）。 */
    private suspend fun writeExifData(
        uri: Uri,
        photoFile: File?,
        metadata: PhotoMetadata,
        settings: AppSettings,
        forceUpright: Boolean = false,
        snapshot: ExifTagPreserver.Snapshot? = null
    ) = withContext(Dispatchers.IO) {
        if (uri.scheme == "content") {
            val descriptor = context.contentResolver.openFileDescriptor(uri, "rw")
                ?: throw IllegalStateException("无法打开照片 EXIF")
            descriptor.use {
                val exif = ExifInterface(it.fileDescriptor)
                applyExif(exif, metadata, settings, forceUpright, snapshot, uri, photoFile)
                exif.saveAttributes()
            }
        } else {
            val file = photoFile ?: File(uri.path ?: return@withContext)
            val exif = ExifInterface(file.absolutePath)
            applyExif(exif, metadata, settings, forceUpright, snapshot, uri, photoFile)
            exif.saveAttributes()
        }
    }

    /** EXIF 写入总装：受控标签（权威）→ 原生回抄（快照非空时）→ 尺寸四件套。 */
    private fun applyExif(
        exif: ExifInterface,
        metadata: PhotoMetadata,
        settings: AppSettings,
        forceUpright: Boolean,
        snapshot: ExifTagPreserver.Snapshot?,
        uri: Uri,
        photoFile: File?
    ) {
        setExifAttributes(exif, metadata, settings, forceUpright)
        snapshot?.let { ExifTagPreserver.restore(exif, it, cameraOptics) }
        if (snapshot != null) {
            writeWatermarkedDimensions(exif, uri, photoFile)
        }
    }

    /** 水印重存后像素尺寸可能变化：按最终文件实际尺寸写尺寸四件套（旧版行为）。 */
    private fun writeWatermarkedDimensions(exif: ExifInterface, uri: Uri, photoFile: File?) {
        runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (uri.scheme == "content") {
                context.contentResolver.openInputStream(uri)?.use {
                    BitmapFactory.decodeStream(it, null, bounds)
                }
            } else {
                val file = photoFile ?: File(uri.path ?: return)
                BitmapFactory.decodeFile(file.absolutePath, bounds)
            }
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                val width = bounds.outWidth.toString()
                val height = bounds.outHeight.toString()
                exif.setAttribute("ImageWidth", width)
                exif.setAttribute("ImageLength", height)
                exif.setAttribute("PixelXDimension", width)
                exif.setAttribute("PixelYDimension", height)
            }
        }.onFailure { Log.w(TAG, "写入尺寸标签失败，跳过", it) }
    }

    /** 从当前照片（任何重压发生前）快照原生 EXIF 标签；打开失败抛给调用方 runCatching 兜底。 */
    private fun readExifSnapshot(uri: Uri, photoFile: File?): ExifTagPreserver.Snapshot =
        when (uri.scheme) {
            "content" -> context.contentResolver.openInputStream(uri)!!.use {
                ExifTagPreserver.capture(ExifInterface(it))
            }

            else -> {
                val file = photoFile ?: File(uri.path ?: throw IllegalArgumentException("无照片路径"))
                ExifTagPreserver.capture(ExifInterface(file.absolutePath))
            }
        }

    /**
     * 写入 EXIF 属性：经纬度（GPS）、拍摄/目标方位、拍摄时间、设备型号、拍摄方向。
     * 还原自 jadx 反编译产物 CameraRepositoryImpl.setExifAttributes（标签为字符串字面量）。
     */
    private fun setExifAttributes(
        exif: ExifInterface,
        metadata: PhotoMetadata,
        settings: AppSettings,
        forceUpright: Boolean = false
    ) {
        if (settings.writeGpsCoordinates) {
            if (metadata.hasLocation) {
                exif.setLatLong(metadata.latitude, metadata.longitude)
                // 气压计估算的高度不写进 GPSAltitude：EXIF 里这个字段语义是卫星高度，
                // 混进估算值会让 GIS 侧当成实测高程用。
                if (metadata.hasAltitude && !metadata.altitudeEstimated) {
                    exif.setAltitude(metadata.altitude)
                }
            }
            // 0.8.7（R44 G3）：坐标来源/解龄（写入）或拒写原因（gnss=none;reason=...）
            // 与经纬度同源落盘；UserComment 为 EXIF 受控标签（ExifFieldCatalog 零交集）。
            ExifLocationComment.write(exif, metadata)
        }
        if (metadata.hasLocation && settings.writeOrientation) {
            // 存储口径 = **磁北**（metadata.orientation 直通姿态源）：EXIF/XMP 按行业惯例存磁北，
            // 改成真北就要迁移存量数据。Ref 声明写 "M" 与值自洽（此前写 "T" 是错误的，
            // 读端按真北理解会整批偏一个磁偏角）。App 内**显示**统一真北，见 TrueNorth。
            // 写入细节与往返断言见 [ExifGpsDirection]（抽出去才做得了单测）。
            ExifGpsDirection.write(exif, metadata.orientation)
        }
        // 时间三标签同源于快门时刻（PhotoMetadata.capturedAtMillis，采集侧在 collect
        // 开头记录）。DateTimeOriginal 是 ArcGIS Pro「Add Images To Oriented Imagery」
        // 读 Acquisition Date 的字段——此前从未写过，导致数据集里 Acquisition Date 为空。
        // DateTime 同值写入：水印重压后 EXIF 整段清空、这里是从空白重建的唯一写入点，
        // 文件修改时间语义让位给全链路时间一致性。
        // 受控标签清单见 ExifFieldCatalog（对表/防漂移用）。
        val capturedAt = if (metadata.capturedAtMillis > 0L) {
            metadata.capturedAtMillis
        } else {
            System.currentTimeMillis()
        }
        val exifTime = ExifCaptureTime.exifFormat(capturedAt)
        exif.setAttribute(ExifFieldCatalog.DATE_TIME, exifTime)
        exif.setAttribute(ExifFieldCatalog.DATE_TIME_ORIGINAL, exifTime)
        exif.setAttribute(ExifFieldCatalog.OFFSET_TIME_ORIGINAL, ExifCaptureTime.utcOffset(capturedAt))
        exif.setAttribute("Make", Build.MANUFACTURER)
        exif.setAttribute("Model", Build.MODEL)
        // Orientation 不再由本方法臆测：CameraX 写入的传感器方向才是准确的。
        // 只有在水印重写像素、且已按原方向把画面转正之后，才固定为 1。
        if (forceUpright) {
            exif.setAttribute(ExifInterface.TAG_ORIENTATION, "1")
        }
    }

    /**
     * 把 MediaStore 中的照片复制到临时文件、叠加水印后写回。
     * 还原自 jadx 反编译产物 CameraRepositoryImpl.applyWatermarkToMediaStoreUri
     * （原实现调用外部水印渲染器 ID.d(absolutePath, watermarkSettings, photoMetadata, rotation)，
     * 此处内联为等价的最小实现）。
     */
    private fun applyWatermarkToMediaStoreUri(
        uri: Uri,
        watermarkSettings: WatermarkSettings,
        metadata: PhotoMetadata?
    ): Boolean {
        val tempFile = File.createTempFile("xiaofu-watermark-", ".jpg", context.cacheDir)
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("无法读取照片")
            input.use { source ->
                FileOutputStream(tempFile).use { target -> source.copyTo(target, 8192) }
            }

            val success = drawWatermark(tempFile, watermarkSettings, metadata)
            if (success) {
                val output = context.contentResolver.openOutputStream(uri, "wt")
                    ?: throw IllegalArgumentException("无法写入照片")
                FileInputStream(tempFile).use { source ->
                    output.use { target -> source.copyTo(target, 8192) }
                }
            }
            tempFile.delete()
            return success
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    /**
     * 在 JPEG 文件上绘制水印（按 itemOrder 顺序逐行）。
     *
     * 与取景预览共用 [WatermarkLineBuilder]，保证「看到什么就拍出什么」。
     * 相比旧实现补齐了三件事：
     * 1. 五种文字效果全部实现（阴影 / 描边 / 浮雕 / 发光 / 无）；
     * 2. 整块防裁切：文字超出画面右/下边界时整体内收，避免多行水印被切掉；
     * 3. 背景色 + 边框 + 圆角按设置真实绘制。
     */
    private fun drawWatermark(
        file: File,
        settings: WatermarkSettings,
        metadata: PhotoMetadata?
    ): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val sampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight)
        // inMutable 必须为 true：BitmapFactory 默认返回不可变位图，
        // 直接 new Canvas(immutable) 会抛 IllegalStateException，旧实现的水印因此静默失败。
        val decoded = BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inMutable = true
            }
        ) ?: return false

        // 先按原 EXIF 方向把像素转正，水印才能以“用户看到的方向”绘制
        val exifOrientation = runCatching {
            ExifInterface(file.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val bitmap = uprightBitmap(decoded, exifOrientation)

        val lines = buildWatermarkLines(settings, metadata)
        if (lines.isEmpty()) {
            bitmap.recycle()
            return false
        }

        // 字号要与取景预览「看起来一样大」：预览里 1sp 是按屏幕密度换算的，
        // 而照片分辨率（如华为 1488px 宽）通常不等于屏幕宽（1080px）。
        // 直接用 scaledDensity 会让成片字号相对画面偏小，所以再乘一个「照片宽 / 屏幕宽」。
        val screenWidth = context.resources.displayMetrics.widthPixels.toFloat()
        val widthScale = if (screenWidth > 0f) bitmap.width / screenWidth else 1f

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = settings.textColor.colorValue.toInt()
            alpha = (settings.opacity.coerceIn(0f, 1f) * 255).toInt()
            textSize = settings.fontSize * context.resources.displayMetrics.scaledDensity * widthScale
            textAlign = when (settings.alignment) {
                WatermarkAlignment.CENTER -> Paint.Align.CENTER
                WatermarkAlignment.RIGHT -> Paint.Align.RIGHT
                WatermarkAlignment.LEFT -> Paint.Align.LEFT
            }
            typeface = resolveTypeface(settings.fontStyle)
            letterSpacing = settings.letterSpacing * 0.1f
        }

        val canvas = Canvas(bitmap)
        val lineHeight = paint.textSize * settings.lineSpacing.coerceAtLeast(1f)
        val maxWidth = lines.maxOf { paint.measureText(it) }
        val padH = paint.textSize * 0.35f
        val padV = paint.textSize * 0.28f
        // 安全边距：至少半个字高，且不小于画面高度的 5%。
        // 少于 5% 时，勾上「地址信息」变成 5 行后整块会一路长到照片最下缘（贴边很难看）。
        val margin = maxOf(paint.textSize * 0.5f, bitmap.height * 0.05f)
        // 背景矩形下沿比末行基线还要多出的部分，内收时必须算进去
        val blockBottomPad = paint.textSize * 0.3f + padV

        // ---- 水平：锚点 → 左边框，再整体内收 ----
        val anchorFactor = when (settings.alignment) {
            WatermarkAlignment.CENTER -> 0.5f
            WatermarkAlignment.RIGHT -> 1f
            WatermarkAlignment.LEFT -> 0f
        }
        var left = settings.positionX.coerceIn(0f, 1f) * bitmap.width - maxWidth * anchorFactor
        left = left.coerceIn(
            margin,
            (bitmap.width - maxWidth - margin).coerceAtLeast(margin)
        )

        // ---- 竖直：positionY 是整块水印的「底边」----
        // 用底边而不是首行基线：勾不勾「地址信息」行数会变（3~5 行），
        // 锚底边才能保证不管几行，离画面下缘的距离都一样，不会贴边。
        val blockBottom = (settings.positionY.coerceIn(0f, 1f) * bitmap.height)
            .coerceAtMost(bitmap.height - margin)
        var baseline = blockBottom - blockBottomPad - (lines.size - 1) * lineHeight
        baseline = baseline.coerceAtLeast(paint.textSize + padV)

        val drawX = when (settings.alignment) {
            WatermarkAlignment.LEFT -> left
            WatermarkAlignment.CENTER -> left + maxWidth / 2f
            WatermarkAlignment.RIGHT -> left + maxWidth
        }

        // ---- 背景 / 边框 / 圆角 ----
        // 圆角与预览保持同一口径：dp → px（乘 density），再按「照片宽 / 屏幕宽」缩放
        val cornerRadius = settings.cornerRadius.coerceAtLeast(0f) *
            context.resources.displayMetrics.density * widthScale
        val rect = RectF(
            left - padH,
            baseline - paint.textSize - padV,
            left + maxWidth + padH,
            baseline + (lines.size - 1) * lineHeight + blockBottomPad
        )

        if (settings.backgroundColor != WatermarkColor.TRANSPARENT) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = settings.backgroundColor.colorValue.toInt()
                alpha = (settings.opacity.coerceIn(0f, 1f) * 255).toInt()
                style = Paint.Style.FILL
            }
            canvas.drawRoundRect(rect, cornerRadius, cornerRadius, bgPaint)
        }

        if (settings.borderStyle != WatermarkBorderStyle.NONE) {
            val strokeWidth = paint.textSize * 0.06f
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = settings.borderColor.colorValue.toInt()
                alpha = (settings.opacity.coerceIn(0f, 1f) * 255).toInt()
                style = Paint.Style.STROKE
                this.strokeWidth = strokeWidth
            }
            when (settings.borderStyle) {
                WatermarkBorderStyle.DASHED -> borderPaint.pathEffect = DashPathEffect(
                    floatArrayOf(strokeWidth * 4f, strokeWidth * 3f), 0f
                )

                WatermarkBorderStyle.DOUBLE -> borderPaint.strokeWidth = strokeWidth * 2f
                else -> Unit
            }
            val inset = borderPaint.strokeWidth / 2f
            val borderRect = RectF(
                rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset
            )
            val borderRadius = if (settings.borderStyle == WatermarkBorderStyle.ROUNDED) {
                cornerRadius
            } else {
                0f
            }
            canvas.drawRoundRect(borderRect, borderRadius, borderRadius, borderPaint)
        }

        // ---- 文字（含效果）----
        var y = baseline
        lines.forEach { line ->
            drawWatermarkLine(canvas, line, drawX, y, paint, settings)
            y += lineHeight
        }

        FileOutputStream(file).use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 95, output)
        }
        bitmap.recycle()
        return true
    }

    /** 按设置绘制单行文字效果。 */
    private fun drawWatermarkLine(
        canvas: Canvas,
        line: String,
        x: Float,
        y: Float,
        paint: Paint,
        settings: WatermarkSettings
    ) {
        val effectColor = settings.shadowColor.colorValue.toInt()
        val shift = (paint.textSize * 0.06f).coerceAtLeast(1f)
        when (settings.textEffect) {
            WatermarkTextEffect.NONE -> canvas.drawText(line, x, y, paint)

            WatermarkTextEffect.SHADOW -> {
                paint.setShadowLayer(
                    paint.textSize * 0.12f,
                    shift * 0.4f,
                    shift * 0.4f,
                    effectColor
                )
                canvas.drawText(line, x, y, paint)
                paint.clearShadowLayer()
            }

            WatermarkTextEffect.GLOW -> {
                paint.setShadowLayer(paint.textSize * 0.45f, 0f, 0f, effectColor)
                canvas.drawText(line, x, y, paint)
                canvas.drawText(line, x, y, paint)
                paint.clearShadowLayer()
            }

            WatermarkTextEffect.OUTLINE -> {
                val outline = Paint(paint).apply {
                    clearShadowLayer()
                    style = Paint.Style.STROKE
                    strokeWidth = (paint.textSize * 0.08f).coerceAtLeast(1.5f)
                    color = effectColor
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawText(line, x, y, outline)
                canvas.drawText(line, x, y, paint)
            }

            WatermarkTextEffect.EMBOSS -> {
                val dark = Paint(paint).apply {
                    clearShadowLayer()
                    color = effectColor
                    alpha = (paint.alpha * 0.55f).toInt()
                }
                val light = Paint(paint).apply {
                    clearShadowLayer()
                    color = 0xFFFFFFFF.toInt()
                    alpha = (paint.alpha * 0.45f).toInt()
                }
                canvas.drawText(line, x + shift, y + shift, dark)
                canvas.drawText(line, x - shift, y - shift, light)
                canvas.drawText(line, x, y, paint)
            }
        }
    }

    /**
     * 按 EXIF 方向把位图转正（只处理 90/180/270 旋转，镜像方向原样返回）。
     * 不转正的话，水印会以传感器原始方向绘制，在相册里看就是歪的甚至倒的。
     */
    private fun uprightBitmap(src: Bitmap, orientation: Int): Bitmap {
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return src
        }
        return runCatching {
            val matrix = Matrix().apply { postRotate(degrees) }
            val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            if (rotated !== src) src.recycle()
            rotated
        }.getOrElse {
            Log.w(TAG, "位图转正失败，按原始方向绘制", it)
            src
        }
    }

    /** 字体样式 → Typeface。 */    private fun resolveTypeface(style: WatermarkFontStyle): Typeface = when (style) {
        WatermarkFontStyle.NORMAL -> Typeface.DEFAULT
        WatermarkFontStyle.BOLD -> Typeface.DEFAULT_BOLD
        WatermarkFontStyle.ITALIC -> Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
        WatermarkFontStyle.BOLD_ITALIC -> Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        WatermarkFontStyle.MONOSPACE -> Typeface.MONOSPACE
        WatermarkFontStyle.SERIF -> Typeface.SERIF
        WatermarkFontStyle.HANDWRITING -> Typeface.create(Typeface.SANS_SERIF, Typeface.ITALIC)
    }

    /** 组装水印文本行（与取景预览共用 [WatermarkLineBuilder]，顺序与开关完全一致）。 */
    private fun buildWatermarkLines(
        settings: WatermarkSettings,
        metadata: PhotoMetadata?
    ): List<String> = WatermarkLineBuilder.build(
        settings = settings,
        latitude = metadata?.takeIf { it.hasLocation }?.latitude,
        longitude = metadata?.takeIf { it.hasLocation }?.longitude,
        altitude = metadata?.takeIf { it.hasAltitude }?.altitude,
        altitudeEstimated = metadata?.altitudeEstimated == true,
        // 水印是**给人看的**（印在照片上），与十字标同口径 = 真北。
        // 注意与 EXIF 分开：EXIF 仍存磁北（[ExifGpsDirection]），水印显示真北。
        // 按**照片自己的坐标**取磁偏角，与预览同走 [WatermarkAzimuth] 一个函数，
        // 保证「看到什么就拍出什么」。
        azimuth = WatermarkAzimuth.resolve(
            magneticAzimuthDeg = metadata?.orientation ?: 0f,
            latitude = metadata?.takeIf { it.hasLocation }?.latitude,
            longitude = metadata?.takeIf { it.hasLocation }?.longitude,
            altitudeM = metadata?.takeIf { it.hasAltitude }?.altitude
        ),
        pitch = metadata?.pitch ?: 0f,
        roll = metadata?.roll ?: 0f,
        address = metadata?.address,
        deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}"
    )

    private fun calculateInSampleSize(width: Int, height: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sampleSize = 1
        while (width / sampleSize > MAX_WATERMARK_BITMAP || height / sampleSize > MAX_WATERMARK_BITMAP) {
            sampleSize *= 2
        }
        return sampleSize
    }

    /** 复制一份 MediaStore 中的照片（用于保存水印前的原始副本）。 */
    private fun duplicateMediaStoreImage(uri: Uri, displayName: String, relativePath: String): Uri {
        val fileName = if (displayName.endsWith(".jpg", ignoreCase = true)) {
            displayName
        } else {
            "$displayName.jpg"
        }
        val target = context.contentResolver.insert(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            buildImageValues(fileName, relativePath, true)
        ) ?: throw IllegalStateException("无法创建水印照片")
        try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("无法读取原始照片")
            val output = context.contentResolver.openOutputStream(target, "w")
                ?: throw IllegalArgumentException("无法写入水印照片")
            input.use { source -> output.use { sink -> source.copyTo(sink, 8192) } }
            // 还原推断：原产物插入时 is_pending=1 但未解除，此处补解除以免副本不可见
            publishMediaStoreUri(target)
            return target
        } catch (e: Exception) {
            context.contentResolver.delete(target, null, null)
            throw e
        }
    }

    override fun getZoomState(): StateFlow<ZoomState> = zoomStateFlow

    override fun setFlashMode(mode: Int) {
        imageCapture?.setFlashMode(mode)
    }

    override fun setTorchMode(enabled: Boolean) {
        camera?.cameraControl?.enableTorch(enabled)
    }

    override fun setZoomRatio(ratio: Float) {
        try {
            camera?.cameraControl?.setZoomRatio(ratio)
        } catch (t: Throwable) {
            // 还原自 setZoomRatio 的 runCatching 包装：变焦失败不影响后续操作
        }
        val current = zoomStateFlow.value
        val clamped = ratio.coerceIn(current.minZoomRatio, current.maxZoomRatio)
        val span = (current.maxZoomRatio - current.minZoomRatio).takeIf { it > 0f }
        zoomStateFlow.value = ZoomStateValue(
            ratio = clamped,
            minRatio = current.minZoomRatio,
            maxRatio = current.maxZoomRatio,
            linear = if (span != null) ((clamped - current.minZoomRatio) / span) else 0f
        )
    }

    override fun startFocusAndMetering(x: Float, y: Float, width: Int, height: Int): Boolean {
        val control = camera?.cameraControl ?: return false
        return try {
            val factory = SurfaceOrientedMeteringPointFactory(width.toFloat(), height.toFloat())
            val point = factory.createPoint(x, y)
            control.startFocusAndMetering(
                FocusMeteringAction.Builder(point).addPoint(point).build()
            )
            true
        } catch (t: Throwable) {
            false
        }
    }

    override fun switchCamera() {
        // 还原推断：原产物中为空实现；切换前后置由 UI 层通过 ProcessCameraProvider 重新绑定并回调 updateCamera()
    }

    override fun updateCamera(camera: Camera?) {
        this.camera = camera
        cameraOptics = resolveCameraOptics(camera)
        arCameraProfile = resolveCameraProfile(camera)
        refreshZoomState()
    }

    /** 预览流实际分辨率（由 UI 绑定处回报，见 `CameraRepository.updatePreviewResolution`）。 */
    private var previewWidthPx: Int = 0
    private var previewHeightPx: Int = 0

    /** FOV 行是否已写进现场日志首段（整个进程只写一次，避免首段出现两行 FOV）。 */
    private var fovWrittenToFieldLog: Boolean = false

    override fun updatePreviewResolution(width: Int, height: Int) {
        previewWidthPx = width
        previewHeightPx = height
        // 档案已建好时补一次 FOV 校验：绑定顺序是 updateCamera → 拿到 preview 分辨率，
        // 不补这一枪，FOV 结论会一直停在"预览分辨率未知"。
        arCameraProfile?.let { profile ->
            logFovAudit(profile, profile.intrinsicsForPreview())
        }
    }

    override fun cameraProfile(): CameraProfile? = arCameraProfile

    /**
     * 运行时读取相机光学参数（用户约束：禁止硬编码机型数值）：
     * LENS_INFO_AVAILABLE_FOCAL_LENGTHS（毫米）+ SENSOR_INFO_PHYSICAL_SIZE
     * （传感器物理尺寸毫米）→ 按全画幅对角线公式换算 35mm 等效焦距。
     * 任何一步读不到都返回 null，焦距由回抄链里的原生 EXIF 兜底。
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun resolveCameraOptics(camera: Camera?): CameraOptics? {
        val info = camera?.cameraInfo ?: return null
        return runCatching {
            val camera2Info = Camera2CameraInfo.from(info)
            val focalMm = camera2Info.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
            )?.firstOrNull() ?: return@runCatching null
            val sensor: SizeF? = camera2Info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE
            )
            CameraOptics(
                focalLengthMm = focalMm,
                focalLength35mm = sensor?.let { computeFocal35(focalMm, it.width, it.height) }
            )
        }.onFailure { Log.w(TAG, "相机光学参数读取失败，焦距走原生 EXIF 兜底", it) }
            .getOrNull()
    }

    /**
     * 读取 AR 投影需要的物理量：焦距 + 传感器物理尺寸 + 传感器安装角。
     *
     * 与 [resolveCameraOptics] 分开读而不是复用：那个函数把传感器尺寸当场折算成
     * 35mm 等效焦距就丢掉了，而投影需要的是**原始毫米值**（宽度基）。
     * 两处各自 try-catch，任一失败只让对应功能降级，不互相牵连。
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun resolveCameraProfile(camera: Camera?): CameraProfile? {
        val info = camera?.cameraInfo ?: return null
        return runCatching {
            val camera2Info = Camera2CameraInfo.from(info)
            val focalMm = camera2Info.getCameraCharacteristic(
                CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS
            )?.firstOrNull() ?: return@runCatching null
            val sensor: SizeF = camera2Info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE
            ) ?: return@runCatching null
            val orientation = camera2Info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_ORIENTATION
            ) ?: 0
            val profile = CameraProfile(
                focalLengthMm = focalMm.toDouble(),
                sensorWidthMm = sensor.width.toDouble(),
                sensorHeightMm = sensor.height.toDouble(),
                sensorOrientationDegrees = orientation
            )
            // 现场排查「叠加对不齐」的第一手证据：焦距/传感器尺寸/安装角/隐含视场/换算后的 fx。
            // 只有这一行日志，不带任何用户数据。
            // P2 补记（12-05 已批）：加物理镜头集合 + 生效阵列。标准 Camera2 拿不到厂商私有的
            // activePhysicalId（dumpsys 里才看得到），只能记本逻辑相机对外暴露的集合；换机型后
            // 若真切了多摄，内参会在切档时失效而档案行只在绑定时打一次——靠这两项才能回溯。
            // 生效阵列是裁剪区的坐标系（cropRegion 的基准），实际变焦比 = 阵列宽 ÷ 裁剪宽。
            val intrinsics = profile.intrinsicsForPreview()
            // ---- D2.5 任务 1：FOV 校验（物理 vs 虚拟）----
            // 现场"线歪"必须先把"渲染视场 ≠ 实际镜头视场"这条排除掉：
            // 那类偏差与朝向无关、掉头后照样歪，肉眼与磁偏差无法区分。
            logFovAudit(profile, intrinsics)
            Log.i(
                TAG,
                "AR 相机档案 focal=${profile.focalLengthMm}mm " +
                    "sensor=${profile.sensorWidthMm}x${profile.sensorHeightMm}mm " +
                    "rot=${profile.sensorOrientationDegrees} " +
                    "fov=${"%.1f".format(profile.baseHorizontalFovDeg)}° " +
                    "image=${intrinsics?.let { "${it.imageWidth}x${it.imageHeight}" }} " +
                    "fx=${intrinsics?.fx} " +
                    "phys=" + runCatching {
                        if (Build.VERSION.SDK_INT >= 28) {
                            val manager =
                                context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                            manager.getCameraCharacteristics(camera2Info.cameraId)
                                .physicalCameraIds.sorted().joinToString(",")
                        } else "-"
                    }.getOrDefault("-") +
                    " activeArray=" + runCatching {
                        camera2Info.getCameraCharacteristic(
                            CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE
                        )?.let { "${it.width()}x${it.height()}" } ?: "-"
                    }.getOrDefault("-")
            )
            // 不合理就明确说出来，而不是让叠加层"悄悄不出现"。
            // 两类原因处置不同：读不到 → 查机型；读到了但不像真的 → 查多摄镜头选择。
            profile.opticsRejectionReason()?.let {
                Log.w(TAG, "AR 相机档案不可用，叠加层不绘制：$it")
            }
            profile.takeIf { it.isOpticsPlausible }
        }.onFailure { Log.w(TAG, "AR 相机档案读取失败，叠加层将不绘制", it) }
            .getOrNull()
    }

    /**
     * FOV 校验一行日志（D2.5 任务 1）。
     *
     * 拆成独立函数是因为它要在两个时刻各跑一次：档案建立时（此时预览分辨率可能还没回报）
     * 与预览分辨率回报时。两次结论都会打，后者才是权威值。
     */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun logFovAudit(
        profile: CameraProfile,
        intrinsics: com.example.xiaofucamera.core.ar.CameraIntrinsics?
    ) {
        runCatching {
            val info = camera?.cameraInfo ?: return@runCatching
            val camera2Info = Camera2CameraInfo.from(info)
            val activeArray = camera2Info.getCameraCharacteristic(
                CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE
            )
            val audit = com.example.xiaofucamera.core.ar.CameraFovAudit.audit(
                focalLengthMm = profile.focalLengthMm,
                sensorWidthMm = profile.sensorWidthMm,
                sensorHeightMm = profile.sensorHeightMm,
                sensorOrientationDegrees = profile.sensorOrientationDegrees,
                previewWidth = previewWidthPx,
                previewHeight = previewHeightPx,
                activeArrayWidth = activeArray?.width() ?: 0,
                activeArrayHeight = activeArray?.height() ?: 0,
                intrinsics = intrinsics
            )
            Log.i(TAG, audit.logText())
            // 落盘到现场日志的首段（12-06 补充包）：logcat 十几分钟就被 AR 日志冲掉了，
            // 而"FOV 到底排除没有"是回来判"线歪"的第一分叉，必须能带回来。
            // 只在**拿到实测预览分辨率**之后写一次：之前那次是 0×0 的占位值，
            // 写进去会让首段出现两行 FOV，现场分不清哪行算数。
            if (previewWidthPx > 0 && previewHeightPx > 0 && !fovWrittenToFieldLog) {
                fovWrittenToFieldLog = true
                com.example.xiaofucamera.core.log.FieldLog.fov(audit.logText())
            }
        }.onFailure { Log.w(TAG, "FOV 校验失败（不影响叠加）", it) }
    }

    override fun updateImageCapture(imageCapture: ImageCapture?) {
        this.imageCapture = imageCapture
    }

    override fun clearImageCaptureIf(capture: ImageCapture?) {
        // 只有槽位还指着这张"地图页的"用例才清空，避免把相机页刚绑定的新用例一起抹掉
        if (capture != null && imageCapture === capture) {
            imageCapture = null
        }
    }

    private fun refreshZoomState() {
        val state = camera?.cameraInfo?.zoomState?.value
        zoomStateFlow.value = if (state != null) {
            ZoomStateValue(state.zoomRatio, state.minZoomRatio, state.maxZoomRatio, state.linearZoom)
        } else {
            ZoomStateValue(1f, 1f, 1f, 0f)
        }
    }

    /** 组装 MediaStore 插入用的 ContentValues。 */
    private fun buildImageValues(displayName: String, relativePath: String, isPending: Boolean): ContentValues =
        ContentValues().apply {
            put("_display_name", displayName)
            put("mime_type", MIME_TYPE_JPEG)
            put("datetaken", System.currentTimeMillis())
            if (Build.VERSION.SDK_INT >= 29) {
                put("relative_path", relativePath)
                put("is_pending", if (isPending) 1 else 0)
            }
        }

    /** API 28-：在 DCIM/JONY外业相机/<子目录> 下创建输出文件。 */
    private fun createLegacyOutputFile(safeFolderPath: String, displayName: String): File? {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            listOf(ROOT_FOLDER, safeFolderPath).filter { it.isNotBlank() }.joinToString(File.separator)
        )
        if ((dir.exists() || dir.mkdirs()) && dir.isDirectory) {
            return File(dir, "$displayName.jpg")
        }
        return null
    }

    /**
     * 按命名规则生成照片名（不含扩展名）。
     * 选定图斑时走图斑照片命名设置（v0.2 R4：settings.spotPhotoNaming，
     * 当前唯一值即契约 {spotId}_{yyyyMMdd_HHmmss_SSS}，docs/spotpack_contract_v1.md §7，
     * 图斑归档的文件名是桌面端回收的解析依据——扩展新值前必须双端联动）。
     */
    private fun generatePhotoName(settings: AppSettings, safeFolderPath: String, spotId: String?): String {
        if (!spotId.isNullOrBlank()) {
            return when (settings.spotPhotoNaming) {
                SpotPhotoNaming.SPOT_ID_TIME ->
                    SpotIdSanitizer.spotPhotoName(spotId, System.currentTimeMillis())
            }
        }
        val rule = settings.photoNamingRule
        return when (rule) {
            PhotoNamingRule.DATE_TIME -> "JonyMap_" + SimpleDateFormat(
                "yyyy-MM-dd-HH-mm-ss-SSS",
                Locale.CHINA
            ).format(Date())

            PhotoNamingRule.FOLDER_NUMBER -> "${folderName(safeFolderPath)}-${nextSequence(safeFolderPath, true)}"

            PhotoNamingRule.FOLDER_LETTER -> "${folderName(safeFolderPath)}-${nextSequence(safeFolderPath, false)}"
        }
    }

    /** 文件夹名：路径最后一段，根路径时为 "JonyMap"。 */
    private fun folderName(folderPath: String): String =
        folderPath.substringAfterLast('/', "JonyMap")

    /** MediaStore relative_path。 */
    private fun mediaRelativePath(folderPath: String): String {
        val builder = StringBuilder()
        builder.append(Environment.DIRECTORY_DCIM)
        builder.append("/").append(ROOT_FOLDER).append("/")
        if (folderPath.isNotBlank()) {
            builder.append(folderPath.replace('\\', '/')).append('/')
        }
        return builder.toString()
    }

    /**
     * 清理归档路径：统一分隔符，滤掉空段与相对段（. / ..），逐段按契约清洗
     * （非法字符 → _、80 字符截断，规则见 [SpotIdSanitizer] / docs/spotpack_contract_v1.md §4）。
     * 图斑目录名（spotId/packName）与用户手建的文件夹名走同一套规则。
     */
    private fun sanitizeFolderPath(folderPath: String): String =
        folderPath.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .joinToString("/") { SpotIdSanitizer.sanitizeSegment(it) }

    /**
     * 取当前文件夹内下一个序号。
     * @param useNumbers true 用数字编号，false 用字母编号（A、B ... Z、AA）
     */
    private fun nextSequence(folderPath: String, useNumbers: Boolean): String {
        val prefix = "${folderName(folderPath)}-"
        val suffixes: List<String> = if (Build.VERSION.SDK_INT >= 29) {
            queryFolderFileNameSuffixes(prefix, mediaRelativePath(folderPath))
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
                listOf(ROOT_FOLDER, folderPath).filter { it.isNotBlank() }.joinToString(File.separator)
            )
            (dir.listFiles() ?: emptyArray())
                .filter { file ->
                    file.isFile &&
                        file.name.startsWith(prefix) &&
                        file.extension.equals("jpg", ignoreCase = true)
                }
                .map { file ->
                    file.name.substringBeforeLast('.').removePrefix(prefix)
                }
        }

        return if (useNumbers) {
            val max = suffixes.mapNotNull { it.toIntOrNull() }.maxOrNull() ?: 0
            (max + 1).toString()
        } else {
            val max = suffixes.filter { it.matches(Regex("[A-Z]+")) }.maxOrNull()
            nextLetterSequence(max)
        }
    }

    /** 字母序列自增：A → B → ... → Z → AA。 */
    private fun nextLetterSequence(current: String?): String {
        if (current == null || current.isEmpty()) return "A"
        val chars = current.toCharArray()
        var carry = true
        for (index in chars.size - 1 downTo 0) {
            if (!carry) break
            val c = chars[index]
            if (c == 'Z') {
                chars[index] = 'A'
            } else {
                chars[index] = c + 1
                carry = false
            }
        }
        val next = String(chars)
        return if (carry) "A$next" else next
    }

    /** 查询指定 MediaStore 目录下同名前缀文件的编号后缀（跳过已加水印的照片）。 */
    private fun queryFolderFileNameSuffixes(prefix: String, relativePath: String): List<String> {
        val suffixes = mutableListOf<String>()
        val cursor = context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf("_display_name"),
            "relative_path = ? AND _display_name LIKE ?",
            arrayOf(relativePath, "$prefix%"),
            null
        ) ?: return suffixes
        try {
            val nameIndex = cursor.getColumnIndexOrThrow("_display_name")
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIndex) ?: continue
                if (!name.endsWith(".jpg", ignoreCase = true)) continue
                if (name.endsWith("$WATERMARK_SUFFIX.jpg", ignoreCase = true)) continue
                suffixes.add(name.substringBeforeLast('.').removePrefix(prefix))
            }
        } finally {
            cursor.close()
        }
        return suffixes
    }

    /** 解除 MediaStore 的 is_pending 标记，使照片对其他应用可见。 */
    private fun publishMediaStoreUri(uri: Uri) {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply { put("is_pending", 0) }
            context.contentResolver.update(uri, values, null, null)
        }
    }

    /** 仅在 continuation 仍处于活动状态时恢复（对应反编译的 resumeIfActive）。 */
    private fun <T> CancellableContinuation<T>.resumeIfActive(value: T) {
        if (isActive) resumeWith(Result.success(value))
    }

    /**
     * 变焦状态快照。
     * CameraX 的 ZoomState 为接口（getZoomRatio/getMinZoomRatio/getMaxZoomRatio/getLinearZoom），
     * 反编译产物 getZoomState() 原返回 Triple(zoomRatio, minZoomRatio, maxZoomRatio)，
     * domain 接口要求 StateFlow<ZoomState>，故用本快照承载同样的三个数值。
     */
    private class ZoomStateValue(
        private val ratio: Float,
        private val minRatio: Float,
        private val maxRatio: Float,
        private val linear: Float
    ) : ZoomState {
        override fun getZoomRatio(): Float = ratio

        override fun getMinZoomRatio(): Float = minRatio

        override fun getMaxZoomRatio(): Float = maxRatio

        override fun getLinearZoom(): Float = linear
    }
}

/** API 28-29 写公共目录的授权判断（v0.2.1 第 7 件：29 加入 legacy File 管线，须查 WRITE）。
 * 还原自 CameraRepositoryImplKt.hasLegacyWritePermission。 */
private fun hasLegacyWritePermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < 30 &&
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.WRITE_EXTERNAL_STORAGE
        ) != PackageManager.PERMISSION_GRANTED
    ) {
        return false
    }
    return true
}

/** 是否需要跑后处理。还原自 CameraRepositoryImplKt.shouldRunPostProcessing。 */
private fun shouldRunPostProcessing(uri: Uri?, photoFile: File): Boolean =
    (uri != null && uri != Uri.EMPTY) || photoFile.exists()
