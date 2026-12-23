package com.example.xiaofucamera.data.layer

import android.content.Context
import com.example.xiaofucamera.core.layer.LayerCrsRules
import com.example.xiaofucamera.core.layer.LayerDirectory
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.core.layer.ShpImportRules
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.data.parser.shp.ShpShapeScanner
import com.example.xiaofucamera.data.writer.shp.ShxBuilder
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * SHP 导入落盘器（块2a-3，2026-12-21 拍板）：
 *
 * 源件（SAF/zip 暂存目录或直读文件，只读不改源）
 * → 校验与分类（[ShpImportRules] + [LayerCrsRules]，缺 shx 由 [ShxBuilder] 重建）
 * → 写入 `dataRoot/.tmp-<uuid>/`（shp/shx/dbf/prj?/cpg? + sidecar）
 * → 回读自检（probe 要素数/DBF 字段逐项/sidecar 校验）
 * → 重名决策（覆盖=旧目录先改名再换新、失败回滚；另存=`_2/_3`）
 * → 原子改名到 `dataRoot/<base>/`。
 *
 * ⛔ 不写任何 SHP/DBF 记录（块3 才写回）；⛔ 不改源字段结构/不改 DBF 内容；
 * ⛔ `.prj`/`.cpg` 原样复制（缺失不伪造，`.prj` 不重写、不转换坐标）。
 */
class ShpLayerImporter(
    private val dataRoot: File,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {

    enum class Policy { OVERWRITE, SAVE_AS }

    sealed class Outcome {
        data class Imported(
            val dir: File,
            val base: String,
            val shpFile: File,
            val sidecar: LayerSidecar,
            val meta: ShpLayerMeta,
        ) : Outcome()

        /** 同名目录已存在且调用方未指定策略 → 弹窗让用户选 覆盖 / 另存 / 取消。 */
        data class NeedsDecision(
            val existingBase: String,
            val displayName: String,
            val existingShpPath: String,
        ) : Outcome()

        data class Rejected(val reason: String) : Outcome()
    }

    /**
     * 新建导入暂存目录（d012 修复 C1-C3：落点由调用方给——**应用私有根**
     * `getExternalFilesDir/staging/`（首选）或 `cacheDir/staging/`（备选），A11+ 无
     * MANAGE 也恒可写；⛔ 不再建在公共根 dataRoot）。隐藏名 `.stage-<uuid>`
     * （防御性保留——私有根本无扫描器）。调用方导入完成/取消后负责 [cleanupStaging]。
     */
    fun newStagingDir(root: File): File {
        LayerDirectory.ensureDir(root)
        val dir = File(root, ".stage-${UUID.randomUUID()}")
        dir.mkdirs()
        return dir
    }

    /**
     * 暂存根选择顺序（纸面 §3.1）：外部私有（SHP 五件套可能几十 MB，内部 cache 怕挤）
     * → 建失败回退 cacheDir → 两者皆失败返回 null（调用方给现有 Toast 报错）。
     */
    fun stagingRoot(context: Context): File? {
        val ext = context.getExternalFilesDir(null)?.let { File(it, "staging") }
        if (ext != null && LayerDirectory.ensureDir(ext)) return ext
        val cache = File(context.cacheDir, "staging")
        if (LayerDirectory.ensureDir(cache)) return cache
        return null
    }

    fun cleanupStaging(dir: File?) {
        if (dir == null) return
        runCatching { dir.deleteRecursively() }
    }

    /**
     * 导入 [sourceShp] 到 `dataRoot/<base>/`。
     *
     * @param displayName 期望显示名/目录基名（null = 源 `.shp` 基名）
     * @param policy 同名时策略：null = 返回 [Outcome.NeedsDecision]；OVERWRITE=原子覆盖；SAVE_AS=`_2/_3` 另存
     */
    fun import(
        sourceShp: File,
        displayName: String? = null,
        policy: Policy? = null,
    ): Outcome {
        if (!sourceShp.isFile) return Outcome.Rejected("找不到 .shp 文件：${sourceShp.name}")
        val srcBase = sourceShp.nameWithoutExtension
        val srcDir = sourceShp.parentFile ?: return Outcome.Rejected("源文件路径非法")
        val srcDbf = File(srcDir, "$srcBase.dbf")
        if (!srcDbf.isFile) return Outcome.Rejected("缺少 .dbf 属性文件，无法导入（请补齐同名 .dbf 后重试）")
        if (!LayerDirectory.ensureDir(dataRoot)) {
            return Outcome.Rejected("无法创建图层目录：${dataRoot.absolutePath}")
        }

        val requested = LayerFileNaming.sanitize(displayName?.takeIf { it.isNotBlank() } ?: srcBase)
        LayerFieldRules.validateLayerName(requested)?.let { return Outcome.Rejected(it) }
        val existingDir = File(dataRoot, requested)
        val exists = existingDir.exists()
        if (exists && policy == null) {
            val existingShp = File(existingDir, "$requested.shp")
            logI("同名冲突 base=$requested：等待用户选择 覆盖/另存/取消")
            return Outcome.NeedsDecision(requested, requested, existingShp.absolutePath)
        }
        val targetBase: String
        val finalName: String
        if (exists && policy == Policy.SAVE_AS) {
            targetBase = LayerFileNaming.uniqueDirName(dataRoot, requested)
            finalName = targetBase
        } else {
            targetBase = requested
            finalName = requested
        }
        LayerFieldRules.validateLayerName(finalName)?.let { return Outcome.Rejected(it) }

        // ---- 校验与分类（只读源） ----
        val probe = try {
            ShapefileImporter.probe(sourceShp)
        } catch (e: Exception) {
            return Outcome.Rejected("SHP 读取失败：${e.message}")
        }
        val sourceFields = (probe.dbfSchema?.fields ?: emptyList()).map {
            ShpImportRules.SourceField(it.name, it.type, it.length, it.decimalCount)
        }
        if (sourceFields.isEmpty()) return Outcome.Rejected("缺少 .dbf 字段定义，无法导入")
        val fields = ShpImportRules.mapFields(sourceFields)
        LayerFieldRules.validateImportedFields(fields)?.let { return Outcome.Rejected(it) }
        val nameField = ShpImportRules.nameFieldOf(fields, sourceFields)
        val recordTypes = ShpShapeScanner.scanRecordShapeTypes(sourceShp)
        val crsClass = LayerCrsRules.classify(probe.prjWkt)
        val classification = ShpImportRules.classify(
            shapeType = probe.shapeType,
            recordShapeTypes = recordTypes,
            featureCount = probe.featureCount,
            crsClass = crsClass,
            nameField = nameField,
            cpgText = probe.cpgEncoding,
        )
        val meta = classification.toMeta(LayerSidecar.ORIGIN_IMPORTED)

        val srcShx = File(srcDir, "$srcBase.shx")
        val srcPrj = File(srcDir, "$srcBase.prj").takeIf { it.isFile }
        val srcCpg = File(srcDir, "$srcBase.cpg").takeIf { it.isFile }
        // 拍板 B：坐标系/可采集判定必须落日志（logcat 可追溯，便于现场判读只读原因）
        val policyText = when {
            !exists -> "NEW"
            policy == Policy.OVERWRITE -> "OVERWRITE"
            policy == Policy.SAVE_AS -> "SAVE_AS"
            else -> "NONE"
        }
        logI(
            "导入判定 src=${sourceShp.name} srcBase=$srcBase target=$targetBase policy=$policyText " +
                "crs=${crsClass.sidecarValue} shape=${probe.shapeType} count=${probe.featureCount} " +
                "nameField=${nameField ?: "-"} collectable=${classification.collectable} " +
                "reason=${classification.blockReason ?: "-"} hasPrj=${probe.prjWkt != null} hasCpg=${srcCpg != null} " +
                "shx=${if (srcShx.isFile) "source" else "rebuilt"}"
        )

        val tempDir = File(dataRoot, LayerFileNaming.TEMP_DIR_PREFIX + UUID.randomUUID())
        try {
            if (!tempDir.mkdirs()) throw IOException("无法创建临时目录：${tempDir.absolutePath}")
            val shpName = LayerFileNaming.fileName(targetBase, "shp")
            val shxName = LayerFileNaming.fileName(targetBase, "shx")
            val dbfName = LayerFileNaming.fileName(targetBase, "dbf")
            val prjName = LayerFileNaming.fileName(targetBase, "prj")
            val cpgName = LayerFileNaming.fileName(targetBase, "cpg")
            val sidecarName = LayerFileNaming.sidecarName(targetBase)

            sourceShp.copyTo(File(tempDir, shpName), overwrite = true)
            if (srcShx.isFile) {
                srcShx.copyTo(File(tempDir, shxName), overwrite = true)
            } else {
                ShxBuilder.rebuild(File(tempDir, shpName), File(tempDir, shxName))
            }
            srcDbf.copyTo(File(tempDir, dbfName), overwrite = true)
            val presentFiles = ArrayList<String>()
            presentFiles.add(shpName)
            presentFiles.add(shxName)
            presentFiles.add(dbfName)
            if (srcPrj != null) {
                srcPrj.copyTo(File(tempDir, prjName), overwrite = true)
                presentFiles.add(prjName)
            }
            if (srcCpg != null) {
                srcCpg.copyTo(File(tempDir, cpgName), overwrite = true)
                presentFiles.add(cpgName)
            }
            val timestamp = formatIsoOffset(nowMillis())
            val sidecar = LayerSidecar(
                schema = LayerSidecar.SCHEMA,
                name = finalName,
                geometryType = classification.geometryType,
                crs = classification.crsClass.sidecarValue,
                dbfEncoding = probe.cpgEncoding?.takeIf { it.isNotBlank() }
                    ?: com.example.xiaofucamera.core.layer.LayerCrs.DBF_ENCODING,
                files = presentFiles,
                fields = fields,
                createdAt = timestamp,
                updatedAt = timestamp,
                origin = LayerSidecar.ORIGIN_IMPORTED,
                nameField = nameField,
            )
            val sidecarText = LayerSidecar.encode(sidecar)
            File(tempDir, sidecarName).writeText(sidecarText, Charsets.UTF_8)

            // ---- 回读自检（reader 即规格） ----
            val tmpShp = File(tempDir, shpName)
            val check = ShapefileImporter.probe(tmpShp)
            if (check.featureCount != probe.featureCount) {
                throw IOException("自检失败：要素数 ${check.featureCount} ≠ ${probe.featureCount}")
            }
            if (check.shapeType != probe.shapeType) {
                throw IOException("自检失败：shapeType ${check.shapeType} ≠ ${probe.shapeType}")
            }
            val checkFields = check.dbfSchema?.fields ?: throw IOException("自检失败：DBF schema 缺失")
            if (checkFields.size != fields.size) {
                throw IOException("自检失败：字段数 ${checkFields.size} ≠ ${fields.size}")
            }
            checkFields.zip(fields).forEach { (actual, expect) ->
                if (actual.name != expect.dbfName ||
                    actual.type != expect.type.dbfType ||
                    actual.length != expect.length ||
                    actual.decimalCount != expect.decimals
                ) {
                    throw IOException("自检失败：字段 ${expect.displayName} 与 DBF 不一致")
                }
            }
            if (!File(tempDir, shxName).isFile || File(tempDir, shxName).length() < 100) {
                throw IOException("自检失败：.shx 未生成")
            }
            if (LayerSidecar.decode(sidecarText) != sidecar) {
                throw IOException("自检失败：sidecar 回读不一致")
            }

            // ---- 提交（原子） ----
            val targetDir = File(dataRoot, targetBase)
            var backup: File? = null
            if (targetDir.exists()) {
                if (policy != Policy.OVERWRITE) throw IOException("目标目录已存在：${targetDir.name}")
                backup = File(dataRoot, LayerFileNaming.TEMP_DIR_PREFIX + "old-" + UUID.randomUUID())
                if (!targetDir.renameTo(backup)) throw IOException("旧目录改名失败（无法覆盖）")
                if (!tempDir.renameTo(targetDir)) {
                    // 回滚旧目录
                    backup.renameTo(targetDir)
                    throw IOException("临时目录改名失败：${targetDir.absolutePath}")
                }
                backup.deleteRecursively()
            } else {
                if (!tempDir.renameTo(targetDir)) {
                    throw IOException("临时目录改名失败：${targetDir.absolutePath}")
                }
            }
            logI("导入完成 dir=${targetDir.name} files=${presentFiles.joinToString(",")}")
            return Outcome.Imported(
                dir = targetDir,
                base = targetBase,
                shpFile = File(targetDir, shpName),
                sidecar = sidecar,
                meta = meta,
            )
        } catch (e: Exception) {
            tempDir.deleteRecursively()
            val reason = e.message ?: e.javaClass.simpleName
            logW("导入失败 src=${sourceShp.name} target=$targetBase：$reason")
            return Outcome.Rejected(reason)
        }
    }

    private fun logI(message: String) {
        runCatching { android.util.Log.i("XC_Import", message) }
    }

    private fun logW(message: String) {
        runCatching { android.util.Log.w("XC_Import", message) }
    }

    private fun formatIsoOffset(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date(millis))
}
