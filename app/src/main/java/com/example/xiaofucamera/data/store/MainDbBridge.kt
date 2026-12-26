package com.example.xiaofucamera.data.store

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.data.parser.dbf.DbfAttributeReader
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MainDbLayerMeta
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import java.io.File

/**
 * 主库接入桥（阶段 1，1.1.0）：导入编排/主库层加载的单一入口。
 *
 * - 阶段 3 R1（Q-FD-04）：**`feature_main_db_import` 实验 flag 已退役**——导入/新建唯一走主库；
 * - 导入：SHP+DBF → [ShpImporter]（分批事务/续传/汇总 audit）；源 SHP 不复制不删除；
 * - 新建：`LayerDraft` → [MainDbLayerCreator]（空主库层，不建 SHP 文件）；
 * - 加载：ProjectDb → 每层视口查询（上限 [MAX_RENDER_FEATURES]）→ MapLayer(type=MAIN_DB)，
 *   渲染走 features（同 KML 链）；**不建 cacheDir 派生缓存**（库内索引即索引）。
 */
object MainDbBridge {

    const val TAG = "XC_MainDb"
    const val PREFS_NAME = "main_db_prefs"

    /**
     * 单工程名（拍板 §2.24：**单库**——所有图层进同一个 `<工程名>.db`，图层以 layer 表
     * 分行、seq 按 layer_id 独立发号）。⚠️ 12-23 真机修正：导入路径此前误用 displayName
     * 当工程名（每层一个库），与加载链的 "default" 不一致 → 主库层永远加载不出来；
     * 统一收敛到本常量，导入/加载/MANAGE 迁移三处同源。
     */
    const val PROJECT_NAME_DEFAULT = "default"

    // ---- 主库层显隐记忆（阶段 2，P2-05）----
    // 主库层不落 map_layers.json（hotfix10：库即真相，persistable 过滤），显隐偏好存独立 prefs
    // 键（main_db_prefs 的 StringSet），**绝不写回 map_layers.json 生成副本**。

    private const val KEY_HIDDEN_LAYERS = "main_db_hidden_layers"

    /** 当前被隐藏（眼睛关闭）的主库层名集合。 */
    fun hiddenLayers(context: Context): Set<String> =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getStringSet(KEY_HIDDEN_LAYERS, emptySet())?.toSet() ?: emptySet()

    /** 设置某主库层显隐（hidden=true 表示眼睛关闭），只写 prefs，不碰 map_layers.json。 */
    fun setLayerHidden(context: Context, layerName: String, hidden: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val current = prefs.getStringSet(KEY_HIDDEN_LAYERS, emptySet())?.toMutableSet() ?: mutableSetOf()
        val changed = if (hidden) current.add(layerName) else current.remove(layerName)
        if (changed) {
            prefs.edit().putStringSet(KEY_HIDDEN_LAYERS, current).apply()
        }
    }

    // ---- 位置 ----

    fun resolveLocation(context: Context): StoragePolicy.MainDbLocation = StoragePolicy.resolve(
        sdkInt = Build.VERSION.SDK_INT,
        manageGranted = ManageAccessGuide.isManageGranted(context),
        legacyAccess = Build.VERSION.SDK_INT < 29 || (Build.VERSION.SDK_INT < 30 && Environment.isExternalStorageLegacy()),
        extRoot = Environment.getExternalStorageDirectory(),
    )

    // ---- 导入编排 ----

    data class ImportOutcome(
        val layerId: Long,
        val layerName: String,
        val importedCount: Int,
        val dbFile: File,
    )

    /**
     * SHP(+DBF) → 主库。异步（调用方在 IO 协程里跑）。
     *
     * 源解析走**既有 SHP 链**（[ShapefileImporter]）：probe（CRS/字段清单/要素数）
     * + build（.prj 变换到 4326 + 抽稀 + 内存预算护栏）——本仓无独立 ShpParser，
     * 工单"用现有解析链读源"落地为 build+store。几何取 [SpotGeometryStore.originalRing]
     * （4326 原始环，未抽稀）优先，缺失回退 [SpotGeometryStore.simplifiedRing]；
     * 点要素 rings[i]=2 float（lon,lat）直取。
     *
     * 阶段 3 R1：
     * - 同名冲突（Q-FD-02 甲）：主库已有同名层且**非半成品** → 拒绝
     *   「图层「X」已存在主库（不覆盖；请先在图层管理处理）」；半成品（`import_offset_<lid>` 非空）
     *   允许续传（只服务中断恢复，Q-FD-08）；
     * - 空层（0 要素）允许导入（Q-FD-07）：只注册层/字段/seq，无要素。
     *
     * @param shpFile 源 .shp（同目录找 .dbf；源不复制不删除）
     * @param displayName 图层业务名
     * @param idField 业务唯一值字段名（可 null）
     */
    fun importShpToMainDb(context: Context, shpFile: File, displayName: String, idField: String?): ImportOutcome {
        val probe = ShapefileImporter.probe(shpFile)
        val built = ShapefileImporter.build(shpFile, idField)
        val store = built.store
        val geomType = when (probe.shapeType) {
            1, 11, 21 -> "POINT"
            3, 13, 23 -> "LINE"
            else -> "POLYGON"
        }
        val isPoint = geomType == "POINT"
        val dbf = probe.dbfPath?.takeIf { it.exists() }
        val sourceFields: List<String> = probe.fields.map { it.name }

        val db = openMainDb(context, PROJECT_NAME_DEFAULT)
        try {
            val existing = db.findLayerByName(displayName)
            if (existing != null && !ShpImporter.isIncomplete(db, existing.layerId)) {
                throw IllegalStateException("图层「$displayName」已存在主库（不覆盖；请先在图层管理处理）")
            }
            val importer = ShpImporter(
                db = db,
                appVersion = appVersion(context),
                device = Build.MODEL ?: "unknown",
                now = { java.time.OffsetDateTime.now().toString() },
            )
            val reader = dbf?.let { runCatching { DbfAttributeReader.open(it) }.getOrNull() }
            val result = importer.import(
                layerName = displayName,
                geomType = geomType,
                sourceFields = sourceFields,
                nameField = idField?.takeIf { sourceFields.contains(it) },
                total = store.featureCount,
                source = { index ->
                    val coordinates = geometryOf(store, isPoint, index) ?: return@import null
                    val attrs = HashMap<String, String?>()
                    if (reader != null) {
                        val record = runCatching { reader.readRecord(index) }.getOrNull()
                        record?.forEachIndexed { i, v ->
                            val name = sourceFields.getOrNull(i) ?: return@forEachIndexed
                            attrs[name] = v
                        }
                    }
                    ShpImporter.SourceFeature(
                        type = when (geomType) {
                            "POINT" -> FeatureType.POINT
                            "LINE" -> FeatureType.LINE
                            else -> FeatureType.POLYGON
                        },
                        coordinates = coordinates,
                        attrs = attrs,
                    )
                },
            )
            Log.i(
                TAG,
                "主库导入完成「$displayName」：imported=${result.importedCount} skipped=${result.skippedCount} " +
                    "resumed=${result.resumedFromOffset} db=${db.dbFile.absolutePath}"
            )
            return ImportOutcome(result.layerId, displayName, result.importedCount, db.dbFile)
        } finally {
            db.close()
        }
    }

    /** 第 index 要素 → 4326 顶点序列（WKB 喂值）；无几何返回 null（导入侧跳过）。 */
    private fun geometryOf(
        store: com.example.xiaofucamera.data.spot.SpotGeometryStore,
        isPoint: Boolean,
        index: Int,
    ): List<com.example.xiaofucamera.domain.model.GeoCoordinate>? {
        // 原始环优先（Double 精度，直接读 .shp 首环）：点要素以前走 FloatArray（~7 位有效
        // 数字），经纬度会丢到米级；导入是逐位搬运，统一走 originalRing。
        store.originalRing(index)?.takeIf { it.isNotEmpty() }?.let { return it }
        if (isPoint) {
            val r = store.ringArray(index) ?: return null
            if (r.size < 2) return null
            return listOf(
                com.example.xiaofucamera.domain.model.GeoCoordinate(r[1].toDouble(), r[0].toDouble())
            )
        }
        return store.simplifiedRing(index)
    }

    // ---- 新建（阶段 3 R1 / FD-D01：新建只建主库） ----

    /** 新建主库空层（名称/几何/字段校验沿用 [MainDbLayerCreator]；不建 SHP 文件、不写 map_layers.json）。 */
    fun createEmptyLayer(
        context: Context,
        draft: com.example.xiaofucamera.core.layer.LayerDraft,
    ): MainDbLayerCreator.Created {
        val db = openMainDb(context, PROJECT_NAME_DEFAULT)
        try {
            return MainDbLayerCreator.createEmptyLayer(
                db = db,
                draft = draft,
                appVersion = appVersion(context),
                device = Build.MODEL ?: "unknown",
            )
        } finally {
            db.close()
        }
    }

    // ---- 导出 ----

    /**
     * 导出格式（12-23 拍板收敛，MapZone 式策略参考）：**db / SHP / KML**。
     * - db：整库干净副本（VACUUM INTO——电脑端 SQLite 直读，整工程，选层忽略）；
     * - SHP：每选中层一组五件（shp/shx/dbf/prj/cpg），落 `export/<文件名>/` 子目录；
     * - KML：选中层 Placemark 合成单 .kml（层间 Folder 分组）。
     */
    object ExportFormat {
        const val DB = "db"
        const val SHP = "shp"
        const val KML = "kml"
        val ALL = listOf(DB, SHP, KML)
    }

    /** 导出文件名默认值：`默认工程_yyyyMMddHHmm`（MapZone 同款命名口径）。 */
    fun suggestedExportFileName(now: java.time.LocalDateTime = java.time.LocalDateTime.now()): String {
        val ts = "%04d%02d%02d%02d%02d".format(now.year, now.monthValue, now.dayOfMonth, now.hour, now.minute)
        return "${PROJECT_NAME_DEFAULT}_$ts"
    }

    /** 附件摘要（拍板 4：Toast/日志按层列 层名/照片数/孤儿目录数）。 */
    data class LayerAttachSummary(
        val layerName: String,
        val photoCount: Int,
        /** 层下存在唯一值子目录但无任何图片文件的目录数（照片被手动删除后的残壳）。 */
        val orphanDirCount: Int,
    )

    /** 导出结果：数据文件清单 + 每层附件摘要（attachPhotos=false 时 summaries 为空表）。 */
    data class ExportResult(
        val files: List<File>,
        val summaries: List<LayerAttachSummary>,
        /** 附件根目录（未勾选附件时 null）。 */
        val attachRoot: File?,
    )

    /**
     * 主库导出（12-23，MapZone 式多选 + 分层目录结构，拍板 d013；契约=docs/主库导出契约.md）：
     *
     * ```
     * export/<格式>/<导出名>/<工程名>/{数据/…, 附件/<图层>/<唯一值>/照片.jpg}
     * ```
     *
     * - db：整库干净副本（VACUUM INTO，电脑端直读，整工程、选层忽略）→ `数据/<名>.db`；
     *   **生成契约**：执行期间主库无写事务（vectorWorkMutex 互斥）+ 副本即时
     *   integrity_check 必须 ok（异常直接抛，不给半截副本）；
     * - SHP：每选中层一组五件 → `数据/<图层名>.shp` 等；
     * - KML：选中层 Placemark 平铺合单文件 → `数据/<名>.kml`；
     * - attachPhotos=true（勾选「导出附件」）：按勾选图层**复制**（非移动——App 归档链不断）
     *   `DCIM/JonyMap/<图层>/<唯一值>/` 照片到 `附件/`，保持层/唯一值目录形态。
     *
     * 导出产物不回写主库、不记 audit（只读动作；VACUUM INTO 是只读生成副本）。
     *
     * @throws IllegalStateException 无图层/无要素/导出目录不可建/integrity 非-ok（消息可直接给现场）
     */
    fun exportLayers(
        context: Context,
        layerNames: List<String>?,
        format: String,
        fileName: String,
        attachPhotos: Boolean = false,
    ): ExportResult {
        val exportDir = com.example.xiaofucamera.core.layer.LayerDirectory
            .exportRoot(android.os.Environment.getExternalStorageDirectory())
        if (!com.example.xiaofucamera.core.layer.LayerDirectory.ensureDir(exportDir)) {
            throw IllegalStateException("导出目录不可用（检查存储授权）：${exportDir.absolutePath}")
        }
        val safeName = safeFileName(fileName.trim().ifBlank { suggestedExportFileName() })
        // 分层目录：export/<格式>/<导出名>/<工程名>/
        val projectRoot = File(File(exportDir, format), safeName).let { File(it, PROJECT_NAME_DEFAULT) }
        val dataDir = File(projectRoot, "数据")
        if (!com.example.xiaofucamera.core.layer.LayerDirectory.ensureDir(dataDir)) {
            throw IllegalStateException("导出数据目录不可建：${dataDir.absolutePath}")
        }
        val db = openMainDb(context, PROJECT_NAME_DEFAULT)
        try {
            val all = db.listLayers()
            val chosen = if (layerNames.isNullOrEmpty()) all else {
                val set = layerNames.toSet()
                all.filter { it.name in set }
            }
            if (chosen.isEmpty()) throw IllegalStateException("没有可导出的主库图层")
            val files = when (format) {
                ExportFormat.DB -> {
                    // 整库干净副本：VACUUM INTO 事务一致 + 无 journal/wal 残留，电脑端直读
                    val target = File(dataDir, "$safeName.db")
                    if (target.exists()) target.delete()
                    db.vacuumInto(target.absolutePath)
                    // 契约（docs/主库导出契约.md §2.1）：生成后即时 integrity_check，非-ok 不交付
                    val copy = android.database.sqlite.SQLiteDatabase.openDatabase(
                        target.absolutePath, null, android.database.sqlite.SQLiteDatabase.OPEN_READONLY,
                    )
                    try {
                        val check = copy.rawQuery("PRAGMA integrity_check", null).use { c ->
                            if (c.moveToFirst()) c.getString(0) ?: "error" else "error"
                        }
                        if (check != "ok") {
                            throw IllegalStateException("db 副本 integrity_check 非-ok（$check），已拒绝交付")
                        }
                    } finally {
                        copy.close()
                    }
                    listOf(target)
                }
                ExportFormat.SHP -> {
                    val exporter = MainDbExporter(db)
                    // Q-PERF-02：流式化前前置校验（单层 > 20 万拒绝）——在写任何文件前拒绝，避免半套产物
                    val counts = chosen.map { it.name to db.countFeatures(it.layerId) }
                    MainDbExporter.exportLimitError(ExportFormat.SHP, counts)?.let {
                        Log.w(TAG, "主库导出拒绝 format=shp：$it")
                        throw IllegalStateException(it)
                    }
                    val out = ArrayList<File>()
                    for (layer in chosen) {
                        val features = exporter.readAll(layer.layerId)
                        if (features.isEmpty()) continue // 空层跳过（不静默发通行证，行为=少一组文件）
                        out += exporter.writeShp(
                            features, db.listFieldDefs(layer.layerId),
                            File(dataDir, safeFileName(layer.name)),
                        )
                    }
                    if (out.isEmpty()) throw IllegalStateException("选中图层全部没有要素可导出")
                    out
                }
                ExportFormat.KML -> {
                    val exporter = MainDbExporter(db)
                    // Q-PERF-02：流式化前前置校验（所选图层合计 > 10 万拒绝）
                    val counts = chosen.map { it.name to db.countFeatures(it.layerId) }
                    MainDbExporter.exportLimitError(ExportFormat.KML, counts)?.let {
                        Log.w(TAG, "主库导出拒绝 format=kml：$it")
                        throw IllegalStateException(it)
                    }
                    val groups = chosen.map { layer ->
                        layer.name to exporter.readAll(layer.layerId)
                    }.filter { it.second.isNotEmpty() }
                    if (groups.isEmpty()) throw IllegalStateException("选中图层全部没有要素可导出")
                    listOf(
                        File(dataDir, "$safeName.kml")
                            .apply { writeText(exporter.toKmlDocument(groups)) },
                    )
                }
                else -> throw IllegalArgumentException("未知导出格式：$format（支持 db/shp/kml）")
            }
            // 附件（勾选时）：按勾选图层复制 DCIM/JonyMap/<图层>/ → 附件/<图层>/…
            // 摘要（拍板 4）：每层列 照片数/孤儿目录数（唯一值子目录存在但无图片）。
            val summaries = ArrayList<LayerAttachSummary>()
            var attachRoot: File? = null
            if (attachPhotos) {
                val attachDir = File(projectRoot, "附件")
                if (!com.example.xiaofucamera.core.layer.LayerDirectory.ensureDir(attachDir)) {
                    throw IllegalStateException("附件目录不可建：${attachDir.absolutePath}")
                }
                attachRoot = attachDir
                val photoRoot = com.example.xiaofucamera.core.SpotPhotoDirectory
                    .photoRoot(android.os.Environment.getExternalStorageDirectory())
                for (layer in chosen) {
                    val pairs = photoAttachmentPairs(photoRoot, layer.name)
                    for ((src, destRel) in pairs) {
                        val dest = File(attachDir, destRel)
                        dest.parentFile?.let { if (!it.isDirectory) it.mkdirs() }
                        src.copyTo(dest, overwrite = true)
                    }
                    // 孤儿目录：层下子目录（唯一值）存在但目录内无任何图片
                    val layerDir = File(photoRoot, layer.name)
                    val orphan = if (layerDir.isDirectory) {
                        layerDir.listFiles { f -> f.isDirectory }?.count { d ->
                            d.listFiles { f -> f.isFile && f.extension.lowercase() in
                                com.example.xiaofucamera.core.SpotPhotoDirectory.IMAGE_EXTENSIONS }
                                .isNullOrEmpty()
                        } ?: 0
                    } else 0
                    summaries += LayerAttachSummary(layer.name, pairs.size, orphan)
                    if (pairs.isNotEmpty()) {
                        Log.i(TAG, "附件导出「${layer.name}」：${pairs.size} 个文件，孤儿目录 $orphan → ${attachDir.name}/")
                    }
                }
            }
            return ExportResult(files, summaries, attachRoot)
        } finally {
            db.close()
        }
    }

    /**
     * 附件收集（纯 File 逻辑，JVM 可测）：`<photoRoot>/<图层名>/` 递归收图片
     * （jpg/jpeg/png），返回 (源文件, 相对 `附件/` 的目标路径)——保持
     * `<图层名>/<唯一值>/<文件名>` 归档形态。层目录不存在 = 空表（无照片，不报错）。
     */
    fun photoAttachmentPairs(photoRoot: File, layerName: String): List<Pair<File, String>> {
        val layerDir = File(photoRoot, layerName)
        if (!layerDir.isDirectory) return emptyList()
        val exts = com.example.xiaofucamera.core.SpotPhotoDirectory.IMAGE_EXTENSIONS
        val out = ArrayList<Pair<File, String>>()
        layerDir.walkTopDown().filter { it.isFile && it.extension.lowercase() in exts }
            .forEach { f ->
                val rel = f.relativeToOrNull(layerDir)?.invariantSeparatorsPath
                if (rel != null) out += f to "$layerName/$rel"
            }
        return out
    }

    /** 图层名 → 安全文件名（Windows/Android 文件名非法字符 → '_'）。 */
    private fun safeFileName(name: String): String =
        name.map { if (it in "\\/:*?\"<>|".toSet() || it.code < 32) '_' else it }.take(80)
            .joinToString("").ifBlank { "layer" }

    // ---- 加载 ----

    private const val MAX_RENDER_FEATURES = 5000

    /**
     * 加载主库工程全部图层为 [MapLayer]（type=MAIN_DB，features=视口要素）。
     * 库不存在/无层返回空列表；不抛异常（恢复链幂等）。
     */
    fun loadMainDbLayers(context: Context, projectName: String): List<MapLayer> {
        // M1（执行单 §11）：迁移挂在**防呆之前**——授权切换后当前裁决位置（公共根）尚无库，
        // 防呆分支会直接返回空导致 openMainDb 永不被调、迁移死代码（12-23 模拟器实证）。
        // 迁移幂等：未授权/无兜底库 → null 不动现场；失败保留旧库并记 audit/日志。
        migrateFallbackDbIfNeeded(context, projectName)
        // 防呆：库文件不存在 → 直接返回空。不走 openMainDb（它会建库+写 meta），
        // 避免"从未导入/新建"时每次启动凭空造一个空库。
        val dbFile = runCatching {
            StoragePolicy.dbFile(resolveLocation(context), projectName)
        }.getOrNull()
        if (dbFile == null || !dbFile.isFile) return emptyList()
        val db = runCatching { openMainDb(context, projectName) }.getOrElse {
            Log.w(TAG, "主库打开失败（恢复链跳过）：${it.message}")
            return emptyList()
        }
        try {
            val hidden = hiddenLayers(context)
            return db.listLayers().map { layer ->
                readLayer(db, layer).let { if (layer.name in hidden) it.copy(isVisible = false) else it }
            }.also { Log.i(TAG, "主库层加载：${it.size} 层（视口上限 $MAX_RENDER_FEATURES）") }
        } finally {
            db.close()
        }
    }

    /**
     * 只重读一个主库层（阶段 2 写后刷新）：**不整体重建列表**——返回同一稳定 id
     * （`maindb:<layerId>`）的新 [MapLayer]，由调用方按 id 替换内存元素，
     * 采集态 `collectTargetId` 与选中态不丢失（P2-05 钉死①）。
     * 库不存在 / 层不存在 / 打开失败 → null。
     */
    fun loadMainDbLayer(context: Context, layerName: String): MapLayer? {
        val dbFile = runCatching {
            StoragePolicy.dbFile(resolveLocation(context), PROJECT_NAME_DEFAULT)
        }.getOrNull()
        if (dbFile == null || !dbFile.isFile) return null
        val db = runCatching { openMainDb(context, PROJECT_NAME_DEFAULT) }.getOrElse {
            Log.w(TAG, "主库打开失败（单层重读跳过）：${it.message}")
            return null
        }
        try {
            val layer = db.findLayerByName(layerName) ?: return null
            val hidden = layer.name in hiddenLayers(context)
            return readLayer(db, layer).let { if (hidden) it.copy(isVisible = false) else it }
        } finally {
            db.close()
        }
    }

    /**
     * 库层 → 内存层（加载与单层重读共用；阶段 2 抽成纯函数便于 JVM 单测 T-P2-39）。
     *
     * 身份（P2-01）：`MapFeature.jonyid = row.jonyid`，身份键统一 `JONY<n>`（`MapSpotKey`）；
     * `MapFeature.name` 仍放业务名（缺失回退 `JONY<n>`，只作显示）。
     * `MapLayer.id = maindb:<layerId>`（稳定键，不随加载变化）；`mainDbMeta` 带几何/要素数/修订号/可采结论。
     */
    fun buildMapLayer(
        layer: LayerRow,
        defs: List<FieldDefRow>,
        rows: List<FeatureRow>,
        featureCount: Int,
        rev: Long,
        hidden: Boolean = false,
        /** 阶段 3 R1（Q-FD-08）：迁移半成品层不可采不可编（默认 false 保既有调用/单测）。 */
        incomplete: Boolean = false,
    ): MapLayer {
        val nameFieldIdx = defs.firstOrNull { it.name == layer.nameField }?.fieldId
        val features = rows.mapNotNull { row ->
            val decoded = WkbCodec.decode(row.geom) ?: return@mapNotNull null
            val attrs = row.attrs.mapKeys { en ->
                defs.firstOrNull { it.fieldId == en.key }?.name ?: "c_${en.key}"
            }.mapValues { it.value ?: "" }
            val name = nameFieldIdx?.let { row.attrs[it] }?.takeIf { it.isNotBlank() }
                ?: "JONY${row.jonyid}"
            MapFeature(
                name = name,
                type = decoded.first,
                coordinates = decoded.second,
                extendedData = attrs,
                jonyid = row.jonyid,
            )
        }
        val baseBlock = MapCollectRules.mainDbBlockReason(layer.geomType, layer.srid)
        val blockReason = baseBlock ?: if (incomplete) MapCollectRules.HINT_MAINDB_INCOMPLETE else null
        val meta = MainDbLayerMeta(
            layerId = layer.layerId,
            geomType = layer.geomType,
            srid = layer.srid,
            nameField = layer.nameField,
            featureCount = featureCount,
            collectable = blockReason == null,
            blockReason = blockReason,
            rev = rev,
        )
        return MapLayer(
            id = MainDbLayerMeta.layerKey(layer.layerId),
            name = layer.name,
            type = LayerType.MAIN_DB,
            filePath = null,
            isVisible = !hidden,
            features = features,
            idField = layer.nameField,
            mainDbMeta = meta,
        )
    }

    private fun readLayer(db: ProjectDb, layer: LayerRow): MapLayer {
        val defs = db.listFieldDefs(layer.layerId)
        val bbox = currentViewportOrGlobal()
        val rows = db.queryViewport(
            layer.layerId,
            bbox[0], bbox[1], bbox[2], bbox[3],
            limit = MAX_RENDER_FEATURES,
        )
        return buildMapLayer(
            layer = layer,
            defs = defs,
            rows = rows,
            featureCount = db.countFeatures(layer.layerId),
            rev = db.getMeta(MainDbLayerMeta.revMetaKey(layer.layerId))?.toLongOrNull() ?: 0L,
            incomplete = ShpImporter.isIncomplete(db, layer.layerId),
        ).copy(filePath = db.dbFile.absolutePath)
    }

    /** 当前视口 bbox（[minLon,minLat,maxLon,maxLat]）；阶段 1 默认全域（增量刷新挂账 V-1）。 */
    private fun currentViewportOrGlobal(): DoubleArray =
        doubleArrayOf(-1e9, -1e9, 1e9, 1e9)

    // ---- 内部 ----

    /**
     * M1 接线（执行单 §11，12-23 拍板：授权切换不丢库）：无 MANAGE 期间主库落
     * Download 兜底（`migrationPending=true`）；授 MANAGE 后经 [ManageAccessGuide.migrateIfNeeded]
     * 三段式迁移（vacuumInto 复制 → 表清单/feat 行数/integrity_check 两端校验 →
     * 原子晋升 + 旧库退役删除，[MigrationPlan] 状态机兜中断）搬到公共根。
     *
     * 触发点=[openMainDb]（启动恢复/导入/导出全经此口，一次性自动迁移）；幂等：
     * 未授权（兜底库即运行态，不迁）或无兜底库 → null 不动现场。
     * 语义拍板（decisions §2.33）：Download 库是未授权期的**唯一运行态**——公共根若残留
     * 授权切换前的历史正式名库，迁移以 Download 库为准晋升覆盖（任一时刻只有一个运行态主库；
     * audit MIGRATE 记 from/to）。失败保留旧库不静默（返回 [ManageAccessGuide.MigrationOutcome.Failed]）。
     */
    fun migrateFallbackDbIfNeeded(
        context: Context,
        projectName: String = PROJECT_NAME_DEFAULT,
        now: () -> String = { java.time.OffsetDateTime.now().toString() },
    ): ManageAccessGuide.MigrationOutcome? {
        val current = resolveLocation(context)
        if (!current.preferred) return null // 未授权：兜底库就是运行态，不迁
        val fallbackLocation = StoragePolicy.MainDbLocation(
            File(Environment.getExternalStorageDirectory(), StoragePolicy.FALLBACK_ROOT_SEGMENT),
            preferred = false,
            migrationPending = false,
        )
        val fallbackDbFile = StoragePolicy.dbFile(fallbackLocation, projectName) ?: return null
        if (!fallbackDbFile.isFile) return null // 无兜底库：无事可迁
        var outcome: ManageAccessGuide.MigrationOutcome? = null
        try {
            val oldDb = ProjectDb.open(fallbackDbFile)
            outcome = try {
                ManageAccessGuide.migrateIfNeeded(
                    oldDb = oldDb,
                    oldLocation = fallbackLocation,
                    projectName = projectName,
                    newManageGranted = true,
                    appVersion = appVersion(context),
                    now = now,
                )
            } finally {
                oldDb.close()
            }
            if (outcome is ManageAccessGuide.MigrationOutcome.Migrated) {
                // M4 侧车清理：旧库退役后同步清 wal/shm/journal——vacuumInto 打开兜底库的
                // 副产物（12-23 模拟器实证 wal 0B+shm 32KB 残留，数据零损失但违反
                // "Download 侧无 active 库残留"判据）。仅在迁移成功后清（失败态旧库保留含侧车）。
                listOf("-wal", "-shm", "-journal").forEach { sfx ->
                    val sidecar = File(fallbackDbFile.parentFile, fallbackDbFile.name + sfx)
                    if (sidecar.isFile) sidecar.delete()
                }
            }
        } catch (failure: Exception) {
            outcome = ManageAccessGuide.MigrationOutcome.Failed("迁移编排异常（旧库保留）：${failure.message}")
        }
        Log.i(TAG, "授权切换迁移：outcome=$outcome")
        return outcome
    }

    /** 打开工程主库（位置按 StoragePolicy 裁决；工程名="default"=单工程延续现有 data 目录语义）。 */
    fun openMainDb(context: Context, projectName: String = "default"): ProjectDb {
        // M1：已授权且存在 Download 兜底库 → 先迁移再打开（一次性；失败保留旧库，
        // 打开仍按当前裁决位置走——失败态下兜底库不被读到属已知边界，audit/UI 有记录）
        migrateFallbackDbIfNeeded(context, projectName)
        val location = resolveLocation(context)
        val dbFile = StoragePolicy.dbFile(location, projectName)
            ?: throw IllegalStateException("工程名非法")
        val db = ProjectDb.open(dbFile)
        db.setMeta(
            "app_version", appVersion(context),
        )
        return db
    }

    private fun appVersion(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")
}
