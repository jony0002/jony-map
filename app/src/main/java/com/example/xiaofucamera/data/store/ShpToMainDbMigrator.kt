package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.layer.LayerArchive
import com.example.xiaofucamera.core.layer.LayerCrsRules
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.core.layer.ShpMigrationRules
import com.example.xiaofucamera.core.layer.ShpStructureCheck
import com.example.xiaofucamera.data.parser.dbf.DbfAttributeReader
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.data.parser.shp.ShpShapeScanner
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import java.io.File

/**
 * 阶段 3 R1（Q-FD-05~16）：存量旧 SHP 层**逐层一次性迁入主库**（预检 → 导入 → V-FD 校验 → 三段式归档）。
 *
 * 只吃 [MainDbApi] + 文件系统（JVM 可直接用 [FakeMainDb] + 临时 SHP 夹具测），Android 侧由
 * `AppViewModel.migrateShpLayerToMainDb` 注入 `MainDbBridge.openMainDb(appContext)`。
 *
 * 纪律（每条都能在纸面 §2.5 找到出处）：
 * - **预检只读**（[precheck]）：不过 → `Outcome.Rejected(原文案)`，保持旧 SHP 只读、不动任何文件；
 * - **导入失败**：保留半成品层（`import_offset_<lid>` 非空）+ 源目录；重试由用户再点「迁入主库」
 *   从 offset 续传（不重头、不删源）；
 * - **校验 V-FD-01~07 全过才归档**：任一项失败 → 不归档、不删源、无 `MIGRATE` audit；
 * - **归档三段式（Q-FD-14 甲）**：复制全部文件 → 源/归档逐件 md5 一致 → 写 `manifest.json`
 *   并回读校验 → **才删** `data/<层>/`；任一步失败保留源与归档；
 * - 成功后写 `audit(op="MIGRATE")`（detail 含 layerId/from/to/files/md5/校验摘要；DDL 不变）。
 *
 * 照片目录 `DCIM/JonyMap/<层>/` 不在本类任何写入路径内（只读不动）。
 */
class ShpToMainDbMigrator(
    private val db: MainDbApi,
    private val appVersion: String = "?",
    private val device: String = "?",
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val now: () -> String = { java.time.OffsetDateTime.now().toString() },
    private val batchSize: Int = ShpImporter.DEFAULT_BATCH_SIZE,
) {

    sealed class Outcome {
        /** 预检拒绝（保持只读；不动源/不动库）。 */
        data class Rejected(val reason: String) : Outcome()

        /** 迁移成功（V-FD 全过 + 归档完成 + 源目录已删 + MIGRATE audit）。 */
        data class Migrated(
            val layerId: Long,
            val layerName: String,
            val importedCount: Int,
            val featureCount: Int,
            val fieldCount: Int,
            val archiveDir: File,
            val manifestFile: File,
            val vfd: ShpMigrationRules.VfdResult,
        ) : Outcome()

        /** 导入/校验/归档任一步失败：保留源（半成品层保留，可重试）。 */
        data class Failed(
            val reason: String,
            val layerId: Long?,
            val halfComplete: Boolean,
            val vfd: ShpMigrationRules.VfdResult? = null,
            val archiveDir: File? = null,
        ) : Outcome()
    }

    data class Precheck(
        val ok: Boolean,
        val reason: String? = null,
        val existingLayerId: Long? = null,
        /** true = 主库已有同名半成品层（`import_offset_<lid>` 非空），本次为续传重试。 */
        val resumable: Boolean = false,
    )

    private data class Prepared(
        val sidecar: LayerSidecar,
        val probe: ShapefileImporter.Probe,
        val built: VectorSpotLayer,
        val geomType: String,
        val sourceFields: List<String>,
        val nameField: String?,
        val featureCount: Int,
    )

    private data class Baseline(
        val otherCounts: Map<Long, Int>,
        val otherSeqs: Map<Long, SeqRow?>,
        val otherMeta: Map<String, String?>,
        val metaKeys: List<String>,
    )

    // ---- 预检（只读，P1~P7） ----

    fun precheck(layerName: String, sourceDir: File): Precheck {
        val nameError = ShpMigrationRules.checkLayerName(layerName)
        if (nameError != null) return Precheck(false, nameError)
        if (!sourceDir.isDirectory) {
            return Precheck(false, "源图层目录不存在：${sourceDir.absolutePath}")
        }
        val dirName = sourceDir.name
        ShpMigrationRules.checkProjectDirConflict(layerName, dirName)?.let { return Precheck(false, it) }
        val base = dirName
        val sidecarFile = File(sourceDir, LayerFileNaming.sidecarName(base))
        if (!sidecarFile.isFile) return Precheck(false, "sidecar 缺失或不可读（${sidecarFile.name}）")
        val sidecar = runCatching { LayerSidecar.decode(sidecarFile.readText(Charsets.UTF_8)) }.getOrNull()
            ?: return Precheck(false, "sidecar 缺失或不可读（${sidecarFile.name}）")

        // P1 文件齐套
        ShpMigrationRules.checkFileSet(sourceDir, base)?.let { return Precheck(false, it) }

        // P2 层名合法且 ≠ default（上面已查）；主库无同名层（半成品可续传）
        val existing = db.findLayerByName(layerName)
        if (existing != null && !ShpImporter.isIncomplete(db, existing.layerId)) {
            return Precheck(false, ShpMigrationRules.HINT_DUPLICATE_LAYER)
        }

        // P3 .shp 结构（recordNo 严格 1..N 不放宽）+ .shx 记录数一致
        ShpMigrationRules.checkStructure(sourceDir, base)?.let { return Precheck(false, it) }

        val shpFile = File(sourceDir, LayerFileNaming.fileName(base, "shp"))
        val probe = runCatching { ShapefileImporter.probe(shpFile) }.getOrElse {
            return Precheck(false, "SHP 读取失败：${it.message}")
        }

        // P4 .cpg 声明 UTF-8（缺 / 非 UTF-8 拒绝，不转码）
        val cpgText = File(sourceDir, LayerFileNaming.fileName(base, "cpg"))
            .takeIf { it.isFile }
            ?.let { runCatching { it.readText(Charsets.UTF_8) }.getOrNull() }
            ?: probe.cpgEncoding
        ShpMigrationRules.checkCpg(cpgText)?.let { return Precheck(false, it) }

        // P5 几何单一 2D POINT/LINE/POLYGON + CRS=EPSG:4490（非 4490 / Z·M / 混合拒）
        val recordTypes = runCatching { ShpShapeScanner.scanRecordShapeTypes(shpFile) }
            .getOrElse { return Precheck(false, "SHP 结构读取失败：${it.message}") }
        ShpMigrationRules.checkGeometry(probe.shapeType, recordTypes, probe.featureCount)
            ?.let { return Precheck(false, it) }
        val crsClass = LayerCrsRules.resolveForSidecar(sidecar.origin, probe.prjWkt, sidecar.crs)
        ShpMigrationRules.checkCrs(crsClass)?.let { return Precheck(false, it) }

        // 续传兼容检查（同名半成品层必须是本源的半成品：几何/字段一致；ShpImporter 还会再校验）
        if (existing != null) {
            val geomType = geomTypeOf(probe.shapeType)
            val existingFields = db.listFieldDefs(existing.layerId).map { it.name }.toSet()
            val sourceFields = probe.fields.map { it.name }
            if (existing.geomType != geomType || sourceFields.any { it !in existingFields }) {
                return Precheck(false, ShpMigrationRules.HINT_DUPLICATE_LAYER)
            }
        }

        // P7 无其他在途导入残留
        val othersInFlight = db.listLayers()
            .filter { it.layerId != existing?.layerId && ShpImporter.isIncomplete(db, it.layerId) }
            .map { it.name }
        ShpMigrationRules.checkOtherInFlight(othersInFlight)?.let { return Precheck(false, it) }

        // P6 空层允许（无额外检查）
        return Precheck(true, null, existing?.layerId, resumable = existing != null)
    }

    // ---- 迁移主流程 ----

    fun migrate(layerName: String, sourceDir: File): Outcome {
        val pre = precheck(layerName, sourceDir)
        if (!pre.ok) return Outcome.Rejected(pre.reason ?: "迁移预检未通过")

        val prepared = runCatching { prepare(layerName, sourceDir) }.getOrElse { failure ->
            return Outcome.Failed(
                "读取源 SHP 失败：${failure.message ?: failure.javaClass.simpleName}",
                pre.existingLayerId,
                halfComplete = pre.existingLayerId?.let { ShpImporter.isIncomplete(db, it) } ?: false,
            )
        }

        val baseline = runCatching { captureBaseline(existingLayerId = pre.existingLayerId) }
            .getOrElse { failure ->
                return Outcome.Failed("迁移前快照失败：${failure.message}", pre.existingLayerId, false)
            }

        // 1) 导入主库（失败保留半成品 + offset 续传）
        val result = try {
            importToMainDb(layerName, prepared, sourceDir)
        } catch (failure: Exception) {
            val lid = runCatching { db.findLayerByName(layerName)?.layerId }.getOrNull() ?: pre.existingLayerId
            val half = lid != null && runCatching { ShpImporter.isIncomplete(db, lid) }.getOrDefault(false)
            return Outcome.Failed(
                "导入中断：${failure.message ?: failure.javaClass.simpleName}（可重试续传）",
                lid,
                halfComplete = half,
            )
        }
        val layerId = result.layerId

        // 首轮导入成功后初始化 rev（V-FD-06 要求 rev 存在且 >=1；无 DDL 变更）
        val revKey = com.example.xiaofucamera.domain.model.MainDbLayerMeta.revMetaKey(layerId)
        val curRev = db.getMeta(revKey)?.toLongOrNull() ?: 0L
        if (curRev < 1L) db.setMeta(revKey, "1")

        // 2) V-FD 校验（全过才归档；任一失败不归档不删源）
        val vfd = verify(layerId, layerName, prepared, result, baseline)
        if (!vfd.passed) {
            return Outcome.Failed(
                "V-FD 校验未通过：${vfd.failures.joinToString("；")}",
                layerId,
                halfComplete = ShpImporter.isIncomplete(db, layerId),
                vfd = vfd,
            )
        }

        // 3) 三段式归档：复制 → 两端逐件 md5 → manifest → 才删源
        val dataRoot = sourceDir.parentFile
            ?: return Outcome.Failed("源目录父路径缺失", layerId, false, vfd)
        val archiveDir = LayerArchive.archiveDir(dataRoot, layerName, nowMillis())
        val rels = try {
            LayerArchive.copyAll(sourceDir, archiveDir)
        } catch (failure: Exception) {
            return Outcome.Failed(
                "归档复制失败：${failure.message}（源保留）",
                layerId, false, vfd, archiveDir,
            )
        }
        val (mismatches, archivedFiles) = LayerArchive.verifyMd5(sourceDir, archiveDir, rels)
        if (mismatches.isNotEmpty()) {
            return Outcome.Failed(
                "归档 md5 校验不一致：${mismatches.joinToString("、")}（源保留）",
                layerId, false, vfd, archiveDir,
            )
        }
        val featureCount = prepared.featureCount
        val manifest = LayerArchive.Manifest(
            layerName = layerName,
            sourceDir = sourceDir.absolutePath,
            archiveDir = archiveDir.absolutePath,
            files = archivedFiles,
            featureCount = featureCount,
            fieldCount = prepared.sourceFields.size,
            fields = prepared.sourceFields,
            nameField = prepared.nameField,
            mainDbLayerId = layerId,
            jonyidStart = if (featureCount == 0) 0L else 1L,
            jonyidEnd = featureCount.toLong(),
            jonyidMapping = "源要素序号i(0基) → JONY(i+1)",
            vfd = vfd.checks,
            vfdSummary = vfd.summary,
            createdAt = now(),
            appVersion = appVersion,
            device = device,
        )
        val back = LayerArchive.writeManifest(archiveDir, manifest)
            ?: return Outcome.Failed(
                "manifest 写入/回读校验失败（源保留）",
                layerId, false, vfd, archiveDir,
            )
        if (!LayerArchive.verifyArchive(archiveDir, back)) {
            return Outcome.Failed(
                "归档目录回读校验失败（源保留）",
                layerId, false, vfd, archiveDir,
            )
        }

        // 4) 才删源（Q-FD-14 甲：V-FD 全过 + 归档 + 双端 md5 + manifest 回读全过之后）
        runCatching { sourceDir.deleteRecursively() }
        if (sourceDir.exists()) {
            return Outcome.Failed(
                "归档已就绪但源目录删除失败：${sourceDir.absolutePath}",
                layerId, false, vfd, archiveDir,
            )
        }

        // 5) audit MIGRATE（汇总一条；detail 含 layerId/from/to/files/md5/校验摘要）
        val md5Detail = archivedFiles.joinToString(",") {
            "${AuditDetailPolicy.jsonString(it.name)}:${AuditDetailPolicy.jsonString(it.md5)}"
        }
        val detail = "{\"layer\":${AuditDetailPolicy.jsonString(layerName)}," +
            "\"layerId\":$layerId," +
            "\"from\":${AuditDetailPolicy.jsonString(sourceDir.absolutePath)}," +
            "\"to\":${AuditDetailPolicy.jsonString(archiveDir.absolutePath)}," +
            "\"files\":[${archivedFiles.joinToString(",") { AuditDetailPolicy.jsonString(it.name) }}]," +
            "\"md5\":{$md5Detail}," +
            "\"imported\":${result.importedCount},\"featureCount\":$featureCount," +
            "\"fieldCount\":${prepared.sourceFields.size}," +
            "\"jonyid\":\"${manifest.jonyidStart}..${manifest.jonyidEnd}\"," +
            "\"vfd\":${vfd.summary}}"
        db.insertAudit(
            AuditEntry(
                ts = now(),
                op = ShpMigrationRules.OP_MIGRATE,
                layerId = layerId,
                detail = AuditDetailPolicy.clamp(detail),
                appVersion = appVersion,
                device = device,
            )
        )
        return Outcome.Migrated(
            layerId = layerId,
            layerName = layerName,
            importedCount = result.importedCount,
            featureCount = featureCount,
            fieldCount = prepared.sourceFields.size,
            archiveDir = archiveDir,
            manifestFile = File(archiveDir, LayerArchive.MANIFEST_NAME),
            vfd = vfd,
        )
    }

    // ---- 源准备 ----

    private fun prepare(layerName: String, sourceDir: File): Prepared {
        val base = sourceDir.name
        val sidecarFile = File(sourceDir, LayerFileNaming.sidecarName(base))
        val sidecar = LayerSidecar.decode(sidecarFile.readText(Charsets.UTF_8))
        val shpFile = File(sourceDir, LayerFileNaming.fileName(base, "shp"))
        val probe = ShapefileImporter.probe(shpFile)
        val sourceFields = probe.fields.map { it.name }
        val nameField = sidecar.nameField?.takeIf { it in sourceFields }
            ?: run {
                val fallback = if (sidecar.origin != LayerSidecar.ORIGIN_IMPORTED &&
                    sidecar.fields.any { it.system }
                ) LayerFieldRules.SYSTEM_DBF_NAME else null
                fallback?.takeIf { it in sourceFields }
            }
        val geomType = geomTypeOf(probe.shapeType)
        val built = ShapefileImporter.build(shpFile, nameField)
        return Prepared(
            sidecar = sidecar,
            probe = probe,
            built = built,
            geomType = geomType,
            sourceFields = sourceFields,
            nameField = nameField,
            featureCount = probe.featureCount,
        )
    }

    // ---- 导入（复用 ShpImporter 分批事务/续传/汇总 audit） ----

    private fun importToMainDb(layerName: String, prepared: Prepared, sourceDir: File): ShpImporter.Result {
        val shpFile = File(sourceDir, LayerFileNaming.fileName(sourceDir.name, "shp"))
        val dbf = prepared.probe.dbfPath?.takeIf { it.exists() }
        val reader = dbf?.let { runCatching { DbfAttributeReader.open(it) }.getOrNull() }
        val isPoint = prepared.geomType == "POINT"
        val featureType = featureTypeOf(prepared.geomType)
        val sourceFields = prepared.sourceFields
        return ShpImporter(
            db = db,
            appVersion = appVersion,
            device = device,
            now = now,
            batchSize = batchSize,
        ).import(
            layerName = layerName,
            geomType = prepared.geomType,
            sourceFields = sourceFields,
            nameField = prepared.nameField,
            total = prepared.featureCount,
            source = { index ->
                val coordinates = geometryOf(prepared.built.store, isPoint, index) ?: return@import null
                val attrs = HashMap<String, String?>()
                if (reader != null) {
                    val record = runCatching { reader.readRecord(index) }.getOrNull()
                    record?.forEachIndexed { i, v ->
                        val name = sourceFields.getOrNull(i) ?: return@forEachIndexed
                        attrs[name] = v
                    }
                }
                ShpImporter.SourceFeature(type = featureType, coordinates = coordinates, attrs = attrs)
            },
        ).also {
            android.util.Log.i(
                MainDbBridge.TAG,
                "迁移导入完成「$layerName」：imported=${it.importedCount} skipped=${it.skippedCount} " +
                    "resumed=${it.resumedFromOffset} shp=${shpFile.name}"
            )
        }
    }

    private fun geometryOf(
        store: com.example.xiaofucamera.data.spot.SpotGeometryStore,
        isPoint: Boolean,
        index: Int,
    ): List<GeoCoordinate>? {
        // 原始环优先（Double 精度，直接读 .shp 首环）：迁移是「逐位搬运」，
        // 不能走 FloatArray 简化环（Float 只有 ~7 位有效数字，经纬度会丢到米级）。
        store.originalRing(index)?.takeIf { it.isNotEmpty() }?.let { return it }
        if (isPoint) {
            val r = store.ringArray(index) ?: return null
            if (r.size < 2) return null
            return listOf(GeoCoordinate(r[1].toDouble(), r[0].toDouble()))
        }
        return store.simplifiedRing(index)
    }

    // ---- V-FD 校验 ----

    private fun captureBaseline(existingLayerId: Long?): Baseline {
        val otherIds = db.listLayers().map { it.layerId }.filter { it != existingLayerId }
        val counts = otherIds.associateWith { db.countFeatures(it) }
        val seqs = otherIds.associateWith { db.readSeq(it) }
        val keys = buildList {
            for (id in otherIds) {
                add(com.example.xiaofucamera.domain.model.MainDbLayerMeta.revMetaKey(id))
                add(ShpImporter.offsetKey(id))
            }
        }
        val metas = keys.associateWith { db.getMeta(it) }
        return Baseline(counts, seqs, metas, keys)
    }

    private fun verify(
        layerId: Long,
        layerName: String,
        prepared: Prepared,
        importResult: ShpImporter.Result,
        baseline: Baseline? = null,
    ): ShpMigrationRules.VfdResult {
        val checks = LinkedHashMap<String, String>()
        val failures = ArrayList<String>()
        fun record(id: String, ok: Boolean, message: String = "") {
            if (ok) {
                checks[id] = ShpMigrationRules.PASS
            } else {
                checks[id] = ShpMigrationRules.FAIL
                failures += if (message.isBlank()) "$id 未通过" else "$id $message"
            }
        }

        val expectedCount = prepared.featureCount
        val defs = db.listFieldDefs(layerId)
        val layer = db.listLayers().firstOrNull { it.layerId == layerId }

        // V-FD-01 行数
        val actualCount = db.countFeatures(layerId)
        record(
            ShpMigrationRules.VFD_01,
            actualCount == expectedCount && importResult.skippedCount == 0,
            "行数不一致（库=$actualCount 源=$expectedCount skipped=${importResult.skippedCount}）",
        )

        // V-FD-02 字段定义（名称/顺序 == 源 DBF 字段；name_field 一致）
        val defNames = defs.map { it.name }
        val fieldsOk = defNames == prepared.sourceFields && layer != null &&
            layer.nameField == prepared.nameField
        record(
            ShpMigrationRules.VFD_02,
            fieldsOk,
            "字段定义不一致（库=$defNames 源=${prepared.sourceFields} nameField=" +
                "${layer?.nameField}/${prepared.nameField}）",
        )

        // 读全量行（分页）
        val rows = readAllRows(layerId, expectedCount)

        // V-FD-03 JONYID 1..N 连续 + seq(N+1, N)
        val expectedIds = if (expectedCount == 0) emptyList() else (1L..expectedCount.toLong()).toList()
        val actualIds = rows.map { it.jonyid }
        val seq = db.readSeq(layerId)
        val seqOk = seq != null && seq.nextId == (expectedCount + 1).toLong() && seq.maxUsedId == expectedCount.toLong()
        val idsOk = rows.size == expectedCount && actualIds.sorted() == expectedIds && actualIds.toSet().size == actualIds.size
        record(
            ShpMigrationRules.VFD_03,
            idsOk && seqOk,
            "JONYID/seq 不一致（行=${rows.size} seq=$seq 期望=${expectedCount + 1}/$expectedCount）",
        )

        // V-FD-04 几何逐位相等 + bbox（降级列）一致
        val byId = rows.associateBy { it.jonyid }
        val featureType = featureTypeOf(prepared.geomType)
        val isPoint = prepared.geomType == "POINT"
        val bboxCheck = !db.rtreeAvailable()
        var geomFailure: String? = null
        var bboxFailure: String? = null
        for (index in 0 until expectedCount) {
            val jonyid = (index + 1).toLong()
            val row = byId[jonyid]
            if (row == null) {
                geomFailure = "缺 JONY$jonyid"
                break
            }
            val expectedCoords = geometryOf(prepared.built.store, isPoint, index)
            if (expectedCoords == null) {
                geomFailure = "源要素 $index 无几何"
                break
            }
            val decoded = WkbCodec.decode(row.geom)
            if (decoded == null || decoded.first != featureType) {
                geomFailure = "JONY$jonyid 几何类型不一致"
                break
            }
            val expectedNormalized = normalizeRing(expectedCoords, featureType)
            if (!sameCoords(decoded.second, expectedNormalized)) {
                geomFailure = "JONY$jonyid 几何顶点不一致"
                break
            }
            if (bboxCheck) {
                val actualBbox = db.readFeatureBbox(layerId, jonyid)
                val expectedBbox = ShpImporter.bboxOf(expectedCoords)
                if (actualBbox == null || !actualBbox.contentEquals(expectedBbox)) {
                    bboxFailure = "JONY$jonyid bbox 不一致"
                    break
                }
            }
        }
        record(
            ShpMigrationRules.VFD_04,
            geomFailure == null && bboxFailure == null,
            geomFailure ?: bboxFailure ?: "",
        )

        // V-FD-05 属性逐位相等（含空值/空串/前导空格）
        val dbf = prepared.probe.dbfPath?.takeIf { it.exists() }
        val reader = dbf?.let { runCatching { DbfAttributeReader.open(it) }.getOrNull() }
        var attrFailure: String? = null
        if (reader == null && expectedCount > 0) {
            attrFailure = "源 DBF 不可读"
        } else if (reader != null) {
            for (index in 0 until expectedCount) {
                val jonyid = (index + 1).toLong()
                val row = byId[jonyid]
                if (row == null) {
                    attrFailure = "缺 JONY$jonyid"
                    break
                }
                val expectedRecord = runCatching { reader.readRecord(index) }.getOrNull()
                if (expectedRecord == null) {
                    attrFailure = "源记录 $index 读取失败"
                    break
                }
                for (i in defs.indices) {
                    val expectedValue = expectedRecord.getOrNull(i)
                    val actualValue = row.attrs[defs[i].fieldId]
                    if (expectedValue != actualValue) {
                        attrFailure = "JONY$jonyid 字段「${defs[i].name}」不一致（库=$actualValue 源=$expectedValue）"
                        break
                    }
                }
                if (attrFailure != null) break
            }
        }
        record(ShpMigrationRules.VFD_05, attrFailure == null, attrFailure ?: "")

        // V-FD-06 库完整性：integrity ok + rev>=1 + audit IMPORT 汇总一条
        val revOk = (db.getMeta(com.example.xiaofucamera.domain.model.MainDbLayerMeta.revMetaKey(layerId))
            ?.toLongOrNull() ?: 0L) >= 1L
        val integrity = db.integrityCheck()
        val auditOk = db.listAudit(layerId, ShpMigrationRules.OP_IMPORT).isNotEmpty()
        record(
            ShpMigrationRules.VFD_06,
            integrity == "ok" && revOk && auditOk,
            "完整性异常（integrity=$integrity revOk=$revOk importAudit=$auditOk）",
        )

        // V-FD-07 行外无副作用（其他层行数/seq/rev/offset 不变；photo_ref 0 行）
        var sideEffect: String? = null
        if (baseline != null) {
            for ((id, count) in baseline.otherCounts) {
                if (db.countFeatures(id) != count) {
                    sideEffect = "其他层行数变化（layerId=$id）"
                    break
                }
                if (db.readSeq(id) != baseline.otherSeqs[id]) {
                    sideEffect = "其他层 seq 变化（layerId=$id）"
                    break
                }
            }
            if (sideEffect == null) {
                for (key in baseline.metaKeys) {
                    if (db.getMeta(key) != baseline.otherMeta[key]) {
                        sideEffect = "其他层 meta 变化（$key）"
                        break
                    }
                }
            }
        }
        record(ShpMigrationRules.VFD_07, sideEffect == null, sideEffect ?: "")

        // 保证 7 项都有记录（顺序固定）
        val ordered = LinkedHashMap<String, String>()
        for (id in ShpMigrationRules.VFD_IDS) ordered[id] = checks[id] ?: ShpMigrationRules.FAIL
        return ShpMigrationRules.VfdResult(ordered, failures)
    }

    private fun readAllRows(layerId: Long, expectedCount: Int): List<FeatureRow> {
        val out = ArrayList<FeatureRow>(expectedCount)
        val page = 1000
        var offset = 0
        while (true) {
            val chunk = db.queryViewport(
                layerId,
                -1e9, -1e9, 1e9, 1e9,
                limit = page,
                offset = offset,
            )
            if (chunk.isEmpty()) break
            out += chunk
            if (chunk.size < page) break
            offset += chunk.size
            if (expectedCount > 0 && out.size > expectedCount + page) break
        }
        return out
    }

    private fun normalizeRing(coords: List<GeoCoordinate>, type: FeatureType): List<GeoCoordinate> {
        if (type != FeatureType.POLYGON || coords.size < 2) return coords
        val first = coords.first()
        val last = coords.last()
        return if (first.latitude == last.latitude && first.longitude == last.longitude) coords
        else coords + first
    }

    private fun sameCoords(a: List<GeoCoordinate>, b: List<GeoCoordinate>): Boolean {
        if (a.size != b.size) return false
        for (i in a.indices) {
            if (a[i].latitude != b[i].latitude || a[i].longitude != b[i].longitude) return false
        }
        return true
    }

    companion object {
        fun geomTypeOf(shapeType: Int): String = when (shapeType) {
            1, 11, 21 -> "POINT"
            3, 13, 23 -> "LINE"
            else -> "POLYGON"
        }

        fun featureTypeOf(geomType: String): FeatureType = when (geomType) {
            "POINT" -> FeatureType.POINT
            "LINE" -> FeatureType.LINE
            else -> FeatureType.POLYGON
        }

        /** 迁移预检只读标签（供 UI/日志引用，避免散落字符串）。 */
        const val HINT_RECORD_NO_SAMPLE = "recordNo 非连续（期望 2，实际 1）"
    }
}
