package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerCrsRules
import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.core.layer.ShpImportRules
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.data.parser.shp.ShpShapeScanner
import com.example.xiaofucamera.data.writer.shp.ShpEmptyLayerWriter
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import java.io.File

/**
 * SHP 图层的文件扫描 / 最小注册（块2a-1，R4 补条 2、5；块2a-3 增导入层与元数据）。
 *
 * 2a-1 **不建 SQLite/R-tree**：这里只做纯文件层的最小能力——
 * - [create]：写空层（委托 [ShpEmptyLayerWriter]，临时目录原子改名）；
 * - [scan]：扫 `JonyMap/data/` 下完整六件套的图层目录（半套/坏 sidecar/不可读
 *   SHP → 不进列表）；`.tmp-*` 与隐藏目录跳过；
 * - [inspect]：产出 [ShpLayerMeta]（要素数/几何/坐标系分类/可采集状态/原因/名称字段）；
 *   `NEW` 层行为与 2a-1 一致（`.prj`/sidecar 都不可信 → 不进列表）；
 *   `IMPORTED` 层允许缺 prj/cpg、允许非 4490/未知坐标系（只读可看、不可采集）；
 * - [renameDisplayName]：只改 sidecar 的 `name`/`updatedAt`，**不迁移目录、不改文件名**；
 * - [deleteLayer]：删除本层目录（仅限 dataRoot 的直接子目录）。
 *
 * `dataRoot` 由调用方传入（Android 侧 = `Environment.getExternalStorageDirectory()/JonyMap/data`），
 * JVM 单测用 TemporaryFolder。
 */
class ShpLayerStore(
    private val dataRoot: File,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {

    data class ScannedLayer(
        val dirName: String,
        val dir: File,
        val shpFile: File,
        val sidecar: LayerSidecar,
        val featureCount: Int,
        val crs: LayerCrs.Resolution,
        val meta: ShpLayerMeta = ShpLayerMeta(),
    )

    /** 扫描 dataRoot：返回按目录名排序的完整有效图层；dataRoot 不存在返回空列表。 */
    fun scan(): List<ScannedLayer> {
        if (!dataRoot.isDirectory) return emptyList()
        // 块3：扫描前先做一次启动恢复（残留 .tmp/.bak/journal 清理或回滚；幂等）
        ShpLayerAppender.recoverPendingSwaps(dataRoot)
        val children = dataRoot.listFiles() ?: return emptyList()
        return children.filter { it.isDirectory }
            .filterNot { it.name.startsWith(".") || it.name.startsWith(LayerFileNaming.TEMP_DIR_PREFIX) }
            .sortedBy { it.name }
            .mapNotNull { inspect(it) }
    }

    /** 校验单个图层目录；任何一项不完整/不合法返回 null（半套文件不进列表）。 */
    fun inspect(dir: File): ScannedLayer? {
        if (!dir.isDirectory) return null
        val dirName = dir.name
        if (dirName.startsWith(".") || dirName.startsWith(LayerFileNaming.TEMP_DIR_PREFIX)) return null
        val expected = LayerFileNaming.groupFileNames(dirName)
        val sidecarFile = File(dir, LayerFileNaming.sidecarName(dirName))
        if (!sidecarFile.isFile) return null
        val sidecar = runCatching { LayerSidecar.decode(sidecarFile.readText(Charsets.UTF_8)) }
            .getOrNull() ?: return null
        if (LayerSidecar.validate(sidecar) != null) return null
        val imported = sidecar.origin == LayerSidecar.ORIGIN_IMPORTED
        val present = expected.filter { File(dir, it).isFile }
        if (imported) {
            // 导入层：必有 shp/shx/dbf；prj/cpg 可有可无；files 必须与磁盘实际组文件一致
            if (!present.containsAll(listOf(expected[0], expected[1], expected[2]))) return null
            if (sidecar.files.toSet() != present.toSet()) return null
        } else {
            if (present.size != expected.size) return null
            if (sidecar.files.toSet() != expected.toSet()) return null
        }
        val shpFile = File(dir, expected[0])
        val probe = runCatching { ShapefileImporter.probe(shpFile) }.getOrNull() ?: return null
        val schemaFields = probe.dbfSchema?.fields ?: return null
        if (schemaFields.size != sidecar.fields.size) return null
        for (i in schemaFields.indices) {
            val actual = schemaFields[i]
            val expect = sidecar.fields[i]
            if (actual.name != expect.dbfName ||
                actual.type != expect.type.dbfType ||
                actual.length != expect.length ||
                actual.decimalCount != expect.decimals
            ) return null
        }
        val legacyCrs = if (imported) null else LayerCrs.resolve(probe.prjWkt, sidecar.crs)
        if (legacyCrs != null && !legacyCrs.accepted) {
            // 新建层（2a-1 行为不变）：.prj/sidecar 都拿不到可信声明 → 不进列表
            return null
        }
        val crsClass = LayerCrsRules.resolveForSidecar(sidecar.origin, probe.prjWkt, sidecar.crs)
        val crs = legacyCrs ?: LayerCrsRules.toResolution(crsClass)
        val recordTypes = ShpShapeScanner.scanRecordShapeTypes(shpFile)
        val nameField = sidecar.nameField
            ?: if (!imported && sidecar.fields.any { it.system }) LayerFieldRules.SYSTEM_DBF_NAME else null
        val classification = ShpImportRules.classify(
            shapeType = probe.shapeType,
            recordShapeTypes = recordTypes,
            featureCount = probe.featureCount,
            crsClass = crsClass,
            nameField = nameField,
            cpgText = probe.cpgEncoding,
        )
        val meta = classification.toMeta(sidecar.origin)
        return ScannedLayer(dirName, dir, shpFile, sidecar, probe.featureCount, crs, meta)
    }

    /** 新建空 SHP 图层（校验 → 临时目录 → 自检 → 原子改名）。 */
    fun create(draft: LayerDraft): ScannedLayer {
        val written = ShpEmptyLayerWriter.write(draft, dataRoot, nowMillis())
        return inspect(written.dir)
            ?: throw IllegalStateException("新建图层落盘后自检失败：${written.dir.absolutePath}")
    }

    /**
     * 改名只改 sidecar 显示名（不迁移目录、不改文件名）。成功返回 true。
     * 校验失败/文件缺失返回 false。
     */
    fun renameDisplayName(shpPath: String, newDisplayName: String): Boolean {
        val dir = File(shpPath).parentFile ?: return false
        if (!isDirectChild(dir)) return false
        if (LayerFieldRules.validateLayerName(newDisplayName) != null) return false
        val sidecarFile = File(dir, LayerFileNaming.sidecarName(dir.name))
        val sidecar = runCatching { LayerSidecar.decode(sidecarFile.readText(Charsets.UTF_8)) }
            .getOrNull() ?: return false
        val updated = sidecar.copy(name = newDisplayName.trim(), updatedAt = formatNow())
        val tmp = File(dir, "${sidecarFile.name}.tmp")
        return runCatching {
            tmp.writeText(LayerSidecar.encode(updated), Charsets.UTF_8)
            if (!tmp.renameTo(sidecarFile)) {
                tmp.copyTo(sidecarFile, overwrite = true)
                tmp.delete()
            }
            true
        }.getOrElse {
            tmp.delete()
            false
        }
    }

    /**
     * 移除图层：删除本层目录（仅允许 dataRoot 的直接子目录，防路径穿越误删）。
     * 成功返回 true。
     */
    fun deleteLayer(shpPath: String): Boolean {
        val dir = File(shpPath).parentFile ?: return false
        if (!isDirectChild(dir)) return false
        return dir.deleteRecursively()
    }

    private fun isDirectChild(dir: File): Boolean {
        val parent = dir.parentFile ?: return false
        return runCatching {
            parent.canonicalPath == dataRoot.canonicalPath && dir.canonicalFile.parentFile?.canonicalPath == dataRoot.canonicalPath
        }.getOrDefault(false)
    }

    private fun formatNow(): String =
        java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)
            .format(java.util.Date(nowMillis()))
}
