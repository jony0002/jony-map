package com.example.xiaofucamera.data.store

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import com.example.xiaofucamera.data.parser.dbf.DbfAttributeReader
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import java.io.File

/**
 * 主库接入桥（阶段 1，1.1.0）：flag/导入编排/主库层加载的单一入口。
 *
 * - flag `feature_main_db_import` **默认关闭**（拍板 §2.26：仅实验入口开启，
 *   关 flag 即回纯 SHP 双轨；真机验证通过再议默认开）；
 * - 导入：SHP+DBF → [ShpImporter]（分批事务/续传/汇总 audit）；源 SHP 不复制不删除；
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

    // ---- flag ----

    fun flagEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(ManageAccessGuide.FLAG_MAIN_DB_IMPORT, false)

    fun setFlag(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(ManageAccessGuide.FLAG_MAIN_DB_IMPORT, enabled).apply()
        Log.i(TAG, "主库导入 flag → $enabled")
    }

    // ---- 位置 ----

    fun resolveLocation(context: Context): StoragePolicy.MainDbLocation = StoragePolicy.resolve(
        sdkInt = Build.VERSION.SDK_INT,
        manageGranted = ManageAccessGuide.isManageGranted(context),
        legacyAccess = Build.VERSION.SDK_INT < 30 && Environment.isExternalStorageLegacy(),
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
     * @param shpFile 源 .shp（同目录找 .dbf；源不复制不删除）
     * @param displayName 图层业务名
     * @param idField 业务唯一值字段名（可 null）
     */
    fun importShpToMainDb(context: Context, shpFile: File, displayName: String, idField: String?): ImportOutcome {
        val probe = ShapefileImporter.probe(shpFile)
        val built = ShapefileImporter.build(shpFile, idField)
        val store = built.store
        if (store.featureCount <= 0) throw IllegalStateException("SHP 无可用要素：${shpFile.name}")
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
        if (isPoint) {
            val r = store.ringArray(index) ?: return null
            if (r.size < 2) return null
            return listOf(
                com.example.xiaofucamera.domain.model.GeoCoordinate(r[1].toDouble(), r[0].toDouble())
            )
        }
        return store.originalRing(index) ?: store.simplifiedRing(index)
    }

    // ---- 加载 ----

    private const val MAX_RENDER_FEATURES = 5000

    /**
     * 加载主库工程全部图层为 [MapLayer]（type=MAIN_DB，features=视口要素）。
     * 库不存在/无层返回空列表；不抛异常（恢复链幂等）。
     */
    fun loadMainDbLayers(context: Context, projectName: String): List<MapLayer> {
        if (!flagEnabled(context)) return emptyList()
        // 防呆：库文件不存在 → 直接返回空。不走 openMainDb（它会建库+写 meta），
        // 避免"flag 开但从未导入"时每次启动凭空造一个空库。
        val dbFile = runCatching {
            StoragePolicy.dbFile(resolveLocation(context), projectName)
        }.getOrNull()
        if (dbFile == null || !dbFile.isFile) return emptyList()
        val db = runCatching { openMainDb(context, projectName) }.getOrElse {
            Log.w(TAG, "主库打开失败（恢复链跳过）：${it.message}")
            return emptyList()
        }
        try {
            val bbox = currentViewportOrGlobal(context)
            return db.listLayers().map { layer ->
                val defs = db.listFieldDefs(layer.layerId)
                val nameFieldIdx = defs.firstOrNull { it.name == layer.nameField }?.fieldId
                val rows = db.queryViewport(
                    layer.layerId,
                    bbox[0], bbox[1], bbox[2], bbox[3],
                    limit = MAX_RENDER_FEATURES,
                )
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
                    )
                }
                MapLayer(
                    name = layer.name,
                    type = LayerType.MAIN_DB,
                    filePath = db.dbFile.absolutePath,
                    features = features,
                    idField = layer.nameField,
                )
            }.also { Log.i(TAG, "主库层加载：${it.size} 层（视口上限 $MAX_RENDER_FEATURES）") }
        } finally {
            db.close()
        }
    }

    /** 当前视口 bbox（[minLon,minLat,maxLon,maxLat]）；阶段 1 默认全域（增量刷新挂账 V-1）。 */
    private fun currentViewportOrGlobal(context: Context): DoubleArray =
        doubleArrayOf(-1e9, -1e9, 1e9, 1e9)

    // ---- 内部 ----

    /** 打开工程主库（位置按 StoragePolicy 裁决；工程名="default"=单工程延续现有 data 目录语义）。 */
    fun openMainDb(context: Context, projectName: String = "default"): ProjectDb {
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
