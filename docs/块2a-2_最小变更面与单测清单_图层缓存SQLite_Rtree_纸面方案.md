# 块2a-2 最小变更面与单测清单（扫描 data/ · SQLite/R-tree 派生缓存 · 坏库回退 · 删缓存重建）

> 依据：2026-12-21 11:40 用户拍板（`docs/decisions.md` §2.8）；2a-1 关账后开启；与 2a-3 纸面并行、**不阻塞 2a-3**。
> 状态：**已落码（2026-12-21，拍板 A~G 见 `docs/decisions.md` §2.9；落码清单/差异/设备验收见 §2.10；证据批次 d006，质量门与设备验收 PASS）**。2a-4/块3 未开始；R-tree 点选接入、手动重建、异步两段式建库后置。
> 边界：不碰 2a-3 导入实现 / 块3 手绘写回 / 块2b 大数据 / RTK 编码 / ARCore；不改 `namespace` / 包名 / `applicationId`；不改照片链；不引 GDAL 运行时/第三方 Java 库（离线环境）。

---

## §1 口径

1. **真相 = `JonyMap/data/<图层>/` 的五件套 + sidecar**（2a-1/2a-3 口径不变）。SQLite/R-tree **只是派生缓存**；
2. 缓存位置：`{cacheDir}/layers/`（`LayerDirectory.CACHE_LAYERS_FOLDER` 已定，2a-1 只给常量）→ 本块落 `{cacheDir}/layers/layers.db`；
3. 可删、可重建：删 `cacheDir/layers/` 或库文件 / 清应用缓存 → 下次启动从 `data/` 全量重建，**不丢图层、不丢显示名、不丢字段**；
4. 坏库回退：库损坏/打开失败/schema 版本不符/R-tree 不可用 → 自动删除重建或降级，**不崩、不动 `data/`**；
5. 外部变更检测：`data/` 目录被文件管理器/其它进程改动（新增层、删层、改 sidecar、半套文件）→ 按层指纹（mtime+size）失效重扫；
6. 本块交付：**扫描 `data/` → SQLite 元数据表 + 字段表 + 要素 bbox 表 + R-tree → 启动走缓存（失效层重扫）→ 坏库回退 → 删缓存重建 + 查询 API**；
7. **不改现有渲染/点选/采集链**（仍走 `VectorSpotLayer`/`SpotGeometryStore`）；R-tree 先作为可单测/可验收的查询 API 提供（是否立刻接点选见 §8 待拍 A）。

---

## §2 现状只读盘点

| 现状 | 位置 | 2a-2 关系 |
|---|---|---|
| 每次启动 `ShpLayerStore.scan()`：枚举 `data/` 每个目录，读 sidecar、`ShapefileImporter.probe`（读 shp 头 + DBF schema + 流式数记录）、逐字段比对 | `data/layer/ShpLayerStore.kt` | 层的完整性/合法性判定**保留为真相校验器**；缓存只存已校验结果；失效层仍回调它重扫 |
| `LayerRegistry.merge(persisted, scanned)`：列表与扫描合并（SHP 以磁盘为准，缺失/半套移除；新层追加） | `core/layer/LayerRegistry.kt` | 2a-2 给 `ScannedRef` 增加缓存元数据（featureCount/字段/bbox），合并规则不变 |
| `LayerDirectory.cacheLayersRoot(cacheDir)` 已定义但未使用 | `core/layer/LayerDirectory.kt` | 直接用作缓存根 |
| 内存索引已有 `core/index/SpatialIndex.kt`、`GridSpatialIndex.kt`、`StrTreeSpatialIndex.kt`（JTS） | `core/index/` | 仅作 R-tree 不可用时的兜底参考/降级选项，不是本块主存储 |
| 全仓无 SQLite/`SQLiteOpenHelper`/`RTree` 使用 | grep 仅注释提及 | 全新增加，Android 框架 `android.database.sqlite.SQLiteDatabase`（不引 Room/新依赖） |
| 测试环境：JVM 单测无 Robolectric / sqlite-jdbc / androidx.test 离线缓存 | `app/build.gradle.kts`、Gradle 缓存核查 | **SQLite 真跑只能模拟器/真机**：纯决策逻辑全部抽到 JVM 可测的 core/adapter 外层；SQL 层验收用「模拟器生成库 → `run-as` 拉库 → PC Python `sqlite3` 独立核对」+ 真机复核 |

> 结论：2a-2 要防的最大坑不是 SQL 写错，而是**把缓存做成第二个事实源**（只写 db 不扫盘、坏库直接崩、删缓存丢层）。设计上把「扫描/校验」「计划（新/旧/删/重建）」「SQL 执行」「回退决策」拆开，前两者纯 Kotlin 单测，后两者模拟器/真机实测 + Python 独立审库。

---

## §3 设计

### 3.1 缓存文件与生命周期

- 文件：`{cacheDir}/layers/layers.db`（默认 journal 模式；不启用 WAL，减少 `-wal/-shm` 残留判断复杂度；如落码实测需要再议）。
- Schema 版本：`PRAGMA user_version = 1`（常量 `LayerCacheSchema.VERSION`）；版本不符 → 删除重建。
- 生命周期：
  - 启动 `loadMapLayers()` → `LayerCacheManager.load(persisted)`：
    1. 打开/校验库（`open`、`user_version`、`PRAGMA quick_check`、必需表存在）；
    2. 枚举 `data/` 顶层子目录（仅目录名+mtime+size 指纹，**不读文件内容**）；
    3. 纯规则 `plan(previousRows, diskFingerprints)` → `{upsert, delete, reuse}`；
    4. `delete` 直接删缓存行；`upsert` 对每层调 `ShpLayerStore.inspect()` 校验并读元数据/要素 bbox（**只读记录头/偏移，不建全量几何对象**）；
    5. 事务写库；返回 `List<ScannedLayer+Meta>` 给 `LayerRegistry.merge`；
    6. 任一步 DB 异常 → 回退 §3.4。
  - 新建/导入/改名/移除/覆盖（2a-3 调用）→ 调用 `LayerCacheManager.refreshDir(dirName)` 或直接 `invalidateLayer(dirName)`；最迟下次启动按指纹修复；
  - 缓存文件名/位置全部由 `LayerDirectory.cacheLayersRoot` 派生；**任何删除操作都先校验目标在 `cacheDir/layers` 之内**（路径穿越守卫，沿用 2a-1 `deleteLayer` 的 `isDirectChild` 思路）。

### 3.2 表结构（`user_version=1`）

```sql
-- 每层一行（与 data/<dirName>/ 一一对应）
CREATE TABLE layers (
  dir_name          TEXT PRIMARY KEY,   -- 目录名（创建后固定）
  display_name      TEXT NOT NULL,      -- sidecar name（显示名以 sidecar 为准）
  geometry_type     TEXT NOT NULL,      -- POINT / LINE / POLYGON
  shape_type        INTEGER NOT NULL,   -- SHP 头 shapeType
  feature_count     INTEGER NOT NULL,
  crs               TEXT NOT NULL,      -- EPSG:4490 / NOT_4490 / UNKNOWN
  origin            TEXT NOT NULL DEFAULT 'NEW', -- NEW / IMPORTED
  files_json        TEXT NOT NULL,      -- 实际组文件清单（导入层允许缺 prj）
  fingerprint       TEXT NOT NULL,      -- 目录指纹（见 3.3）
  indexed_at        INTEGER NOT NULL
);

-- 字段（与 sidecar 同步，供列表/属性/后续块用）
CREATE TABLE fields (
  dir_name     TEXT NOT NULL,
  ordinal      INTEGER NOT NULL,        -- 0 起，= DBF 描述符顺序
  dbf_name     TEXT NOT NULL,
  display_name TEXT NOT NULL,
  type         TEXT NOT NULL,           -- LayerFieldType.name
  length       INTEGER NOT NULL,
  decimals     INTEGER NOT NULL,
  options_json TEXT NOT NULL,           -- JSON 数组；空 = []
  is_system    INTEGER NOT NULL DEFAULT 0,
  PRIMARY KEY (dir_name, ordinal),
  FOREIGN KEY (dir_name) REFERENCES layers(dir_name) ON DELETE CASCADE
);

-- 要素（fid = SHP 记录序号 0 起；只存定位/范围，不存几何/属性）
CREATE TABLE features (
  id          INTEGER PRIMARY KEY AUTOINCREMENT, -- 全局行 id，供 rtree 关联
  dir_name    TEXT NOT NULL,
  fid         INTEGER NOT NULL,
  minx REAL NOT NULL, miny REAL NOT NULL,
  maxx REAL NOT NULL, maxy REAL NOT NULL,
  offset      INTEGER NOT NULL,         -- 记录头起始字节偏移（SpotGeometryStore 同口径）
  content_len INTEGER NOT NULL,
  UNIQUE (dir_name, fid),
  FOREIGN KEY (dir_name) REFERENCES layers(dir_name) ON DELETE CASCADE
);

-- R-tree 空间索引（Android SQLite 内置 rtree 模块；建失败走 3.4 降级）
CREATE VIRTUAL TABLE feature_rtree USING rtree(
  id,              -- = features.id
  minx, maxx, miny, maxy
);

CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT NOT NULL); -- schema/生成时间/降级标记等
```

- 要素 bbox 来源：读 `.shp` 记录头（`ShpRecordReader` 同口径的 offset/contentLen）+ 对每条记录解析其坐标范围（点/线/面）；坐标**保持文件原值**（与 2a-1 一致，只声明不转换；EPSG:4490 图层原值即经纬度）；⚠️ 不改 `ShapefileImporter` 的抽稀结果/渲染链。
- 性能考量：建要素表是顺序读一遍 `.shp` 头 + 记录内容算 bbox（不建对象图）；大层在首建时耗时，落码前用现有 `t1500` 等样本量测并在日志打 `XC_LayerCache` 建库耗时/行数；**不在主线程建库**（`Dispatchers.IO` + 启动异步，Splash 不阻塞；落码时验证首屏不被拖慢）。
- 后续如需列表排序/显示，只用 `layers/fields` 表；不改 `map_layers.json` 的持久化职责（仍是注册表持久化 + 缓存元数据 `shpMeta` 来自扫描/缓存）。

### 3.3 指纹与变更判定

- 目录指纹 = 确定性字符串（hash 或拼接）：`dirName | sidecar mtime+size | 每个组文件 name+mtime+size（按名排序）`；
- 纯规则 `LayerFingerprint.compute(entries)` 可单测：
  - sidecar 改了（改名/改字段）→ 指纹变 → 该层重扫 upsert；
  - 任一文件 mtime/size 变（外部替换/2a-3 覆盖/块3 写回）→ 指纹变 → 重扫；
  - 新增目录 → 不在缓存 → upsert；
  - 目录消失/变半套/坏 sidecar → `ShpLayerStore.inspect` 返回 null → 删除该层缓存行（与 `LayerRegistry.merge` 丢层一致）；
  - 未变 → 直接复用缓存行（**不打开 shp/dbf**，只做目录 stat）。
- `mtime` 精度坑：同秒内修改可能 mtime 相同 → 指纹同时含 `size`；落码时若发现风险可加 sidecar `updatedAt`；**不做大文件 hash**（1GB 级 SHP 哈希代价高，违背缓存目标）。
- 指纹不匹配但该层 `inspect` 失败（半套/坏文件）：删缓存行并记日志；下次启动重试（数据修好后自动恢复）。

### 3.4 坏库回退 / 降级矩阵（纯决策函数 `LayerCacheFallback.decide(error)` 单测）

| 情形 | 判定 | 动作 | 用户可见影响 |
|---|---|---|---|
| 库文件不存在 | `MISSING` | 建库 + 全量扫 `data/` 建缓存 | 无（首次/删缓存后重建） |
| 打开失败 / `SQLiteException` / `SQLiteDatabaseCorruptException` / `quick_check` 非 `ok` / 表缺失 / `user_version` 不符 | `CORRUPT` / `SCHEMA_MISMATCH` | 关闭 → **只删 `cacheDir/layers/layers.db`(+journal)** → 重建 → 重建仍失败转 `DISABLED` | 无；日志 `XC_LayerCache` 记原因；**`data/` 一个字节不动** |
| `CREATE VIRTUAL TABLE ... rtree` 失败（模块缺失） | `RTREE_UNAVAILABLE` | 不建 rtree，`meta.rtree=0`；`queryBbox` 降级为 `features` 表 bbox 扫描（SQL `minx<=? AND maxx>=? ...`）；其余功能不受影响 | 无；日志记降级 |
| 运行中查询/写入异常 | `RUNTIME_ERROR` | 关闭实例、标记本轮 `cacheEnabled=false`、回退 `ShpLayerStore.scan()` 纯文件扫描（2a-1 既有路径） | 无；功能正常，仅无缓存加速；下次启动再试重建 |
| 建库 IO 失败（空间不足/权限） | `IO_ERROR` | 不写半成品；本轮 `cacheEnabled=false`，走纯文件扫描 | 无；不崩 |
| `data/` 不存在/不可读 | `NO_DATA` | 空列表（与现有 `scan()` 行为一致），不建无效层 | 无 |

> 铁律：**回退路径必须不需要缓存也能完整列层**（2a-1 的 `ShpLayerStore.scan()` + `LayerRegistry.merge` 原样保留，作为一切失败的兜底）。

### 3.5 删缓存重建

- 触发：用户/系统清应用缓存、`cacheDir/layers/` 被删、`layers.db` 被删、schema 版本升级。
- 结果：下次启动检测 `MISSING` → 建库 → 从 `data/` 全量重扫；**图层列表、显示名（sidecar）、字段映射、要素数、只读/可采状态必须与删前一致**（证据：删前/删后导出的 `layers/fields/features` 行数/内容 diff 为空，`data/` 文件 md5 前后不变）。
- 不依赖任何私有清单：`VectorLayerManifest` 不再参与（2a-3 已迁）。

### 3.6 对外接口（供 2a-3/块3/2b 后续消费，本块不改消费者）

```kotlin
data class CachedLayer(val dirName, displayName, geometryType, shapeType, featureCount,
                       crs, origin, files, fingerprint)   // 纯数据
data class CachedFeatureRef(val fid: Int, val minx, miny, maxx, maxy, val offset: Int, val contentLen: Int)

interface LayerCache {
    fun layers(): List<CachedLayer>
    fun fields(dirName: String): List<CachedField>
    fun queryBbox(dirName: String, minX: Double, minY: Double, maxX: Double, maxY: Double): List<CachedFeatureRef>
    fun stats(): LayerCacheStats            // 行数/rtree 可用/建库耗时/是否降级（日志与验收用）
    fun invalidate(dirName: String? = null) // null = 整库失效重建
}
```
- `queryBbox` 语义：与 bbox 相交（`minx <= maxX AND maxx >= minX AND miny <= maxY AND maxy >= minY`），按 `fid` 升序；R-tree 表 join `features` 取行；无 rtree 时走 `features` 表同条件扫描；结果一致（单测/验收对比）。
- 接口放 `core/layer/LayerCache.kt`（纯模型）+ `data/layer/LayerCacheStore.kt`（Android SQLite 实现）；`LayerCacheManager` 负责 scan/plan/fallback。

---

## §4 最小变更面（预估）

### 4.1 新增（纯 Kotlin，JVM 单测）

| 文件 | 职责 |
|---|---|
| `core/layer/LayerCacheModels.kt` | `CachedLayer`/`CachedField`/`CachedFeatureRef`/`LayerCacheStats`/`LayerCacheState` 纯数据模型 |
| `core/layer/LayerFingerprint.kt` | 目录指纹计算（输入=目录名 + 文件(name,size,mtime) 列表）与比较；纯函数 |
| `core/layer/LayerCachePlanner.kt` | `plan(previous, disk)` → `reuse/upsert/delete`；纯函数（不碰 SQL/文件） |
| `core/layer/LayerCacheFallback.kt` | 错误分类 → 回退动作（`MISSING/CORRUPT/SCHEMA_MISMATCH/RTREE_UNAVAILABLE/IO_ERROR/NO_DATA`）；纯枚举决策 |
| `core/layer/LayerCacheQuery.kt` | bbox 相交/规范化/参数校验（`queryBbox` 入参非法→空结果不放行）纯函数 |
| `core/layer/LayerCache.kt` | 对外接口 + 纯数据类 |

### 4.2 新增（Android SQLite 适配，模拟器/真机验）

| 文件 | 职责 |
|---|---|
| `data/layer/LayerCacheSchema.kt` | 建表/建 rtree/版本号 SQL 常量；`createSchema(db)`、`validateSchema(db)` |
| `data/layer/LayerCacheStore.kt` | SQLite 实现：`open/create/rebuild/upsert/delete/queryBbox/stats/invalidate`；事务；关闭；异常抛出给上层回退；路径守卫（只删缓存根内） |
| `data/layer/LayerCacheManager.kt` | 编排：`load(persisted) -> Result`：开库→计划→重扫失效层→写库→返回扫描元数据；异常走 `LayerCacheFallback` → 纯 `ShpLayerStore.scan()` 兜底；日志 `XC_LayerCache` |
| `data/layer/LayerFeatureIndexer.kt` | 读 `.shp` 记录头/内容算每要素 bbox/offset/contentLen（只读，不建几何对象；与 `ShpRecordReader` 同口径）；纯 File IO 可 JVM 测 |

### 4.3 修改

| 文件 | 改动 |
|---|---|
| `data/layer/ShpLayerStore.kt` | 保留 `scan()/inspect()` 作为真相校验器与回退；`ScannedLayer` 可带 `meta`（2a-3 的 `ShpLayerMeta`，无则 2a-2 独立字段）；不改 2a-1 行为/测试口径 |
| `viewmodel/AppViewModel.kt` | `loadMapLayers` 由直接 `shpLayerStore.scan()` 改为 `LayerCacheManager.load(...)`（失败自动回退，返回同形数据）；新建/导入/改名/移除/覆盖后调用 `invalidate/refresh`（2a-3 落码接口对齐）；其余逻辑不动 |
| `core/layer/LayerRegistry.kt` | 入参 `ScannedRef` 可带缓存元数据（featureCount/字段等）；合并规则不变 |
| `docs/*` / `目录注册表` / `文档索引` | 落码后同步（新批次号落码前占） |

### 4.4 明确不做（2a-2）

- ⛔ 不改 `ShapefileImporter`/渲染/点选/属性读取链（仍走 `VectorSpotLayer`/`SpotGeometryStore`）；R-tree 接入点选/视口过滤 = 待拍 A 若要求才做；
- ⛔ 不碰 2a-3 导入/R-tree 写回/块3 编辑/2b 大数据/RTK/ARCore；不改包名/namespace/applicationId；
- ⛔ 不引 Room/第三方 SQLite 库/新 Gradle 依赖（离线环境 + 避免依赖膨胀）；
- ⛔ 不缓存 KML/KMZ/GeoJSON/任务包（缓存对象仅 `data/` 的 SHP 层）；
- ⛔ 不做大文件 hash 内容校验（只用 mtime+size 指纹）；不做增量记录级同步（层级重建）。

---

## §5 单测清单（确认后落码逐条建测试类）

### 5.1 指纹与计划（JVM）
`LayerFingerprintTest` / `LayerCachePlannerTest`
- P-01 指纹：同一文件集(name,size,mtime) → 稳定相同（顺序无关/排序后一致）
- P-02 sidecar mtime 变 → 指纹变；组文件 size 变 → 指纹变；mtime 变 → 指纹变
- P-03 新增目录（previous 无）→ `UPSERT`
- P-04 目录消失 → `DELETE`；半套/坏 sidecar 由 `inspect` 返回 null → `DELETE`
- P-05 指纹未变 → `REUSE`（不触发重扫）
- P-06 指纹变 → `UPSERT`（该层重扫，其它层仍 `REUSE`）
- P-07 空 `data/` / 首次启动 → 全部 `UPSERT` 或空
- P-08 计划确定性/顺序稳定（重复计算结果一致）
- P-09 schema 版本不符 → `REBUILD_ALL`（不是增量）

### 5.2 回退决策（JVM）
`LayerCacheFallbackTest`
- F-01 各错误码 → 规定动作矩阵（`MISSING→CREATE`、`CORRUPT→DELETE_REBUILD`、`SCHEMA_MISMATCH→DELETE_REBUILD`、`RTREE_UNAVAILABLE→FALLBACK_BBOX`、`RUNTIME_ERROR→DISABLE_CACHE`、`IO_ERROR→DISABLE_CACHE`、`NO_DATA→EMPTY`）
- F-02 `DELETE_REBUILD` 的删除目标仅允许 `cacheRoot/layers.db`(+journal)；路径穿越/外部目录被拒（纯路径守卫）
- F-03 任何回退动作都**不包含**对 `data/` 的删除/写入（断言动作枚举只涉及 cache）
- F-04 连续失败降级 `cacheEnabled=false` 后仍返回纯扫描结果（编排层可测部分）

### 5.3 查询规则（JVM）
`LayerCacheQueryTest`
- Q-01 bbox 相交边界：相接/包含/相交/相离；零面积 bbox 不丢
- Q-02 入参反向（min>max）→ 规范化或拒绝（测试钉一种）；NaN/无限 → 空结果
- Q-03 结果按 fid 升序约定（纯排序器测试）

### 5.4 要素索引器（JVM，文件 IO）
`LayerFeatureIndexerTest`（用 `ShpEmptyLayerWriter`/最小字节构造点/线/面样本）
- E-01 点/线/面各 1 层：featureCount/offset/contentLen 与 `ShpRecordReader` 一致
- E-02 bbox 值 = 记录坐标 min/max（点=自身；线/面=环）
- E-03 空层 → 0 行不报错
- E-04 截断/坏记录 → 报错/跳过策略与 `ShapefileImporter` 同口径（不静默错位）
- E-05 不修改源 `.shp`（mtime/sha 前后一致）

### 5.5 SQLite 实跑（模拟器/真机 + PC Python 独立审库，不伪装成 JVM 单测）
> 旧例：2a-1 用 `verify_shp_files.py` 独立解析 SHP；本块用 Python 标准库 `sqlite3` 独立查库。
- L-01 建库：空 `data/` + 新建空层 + 导入非空层 → `layers/fields/features/feature_rtree` 行数正确；`user_version=1`；`quick_check=ok`
- L-02 字段表与 sidecar 逐项一致；features 行数 = `ShapefileImporter.probe.featureCount`；fid 连续 0..N-1
- L-03 R-tree 查询：随机/固定 bbox 与 Python 暴力扫描结果集合一致；`EXPLAIN QUERY PLAN` 命中 `feature_rtree`
- L-04 外部改 sidecar `name` → 重启 → `display_name` 更新、其余行不重建（`indexed_at` 仅该层变）
- L-05 外部删 `data/<layer>/` → 重启 → 该层缓存行及 features/rtree 级联删除，图层列表消失
- L-06 外部放半套目录 → 不进缓存/不进列表
- L-07 **坏库回退**：`run-as` 覆写 `layers.db` 为垃圾/截断 → 重启 → 应用不崩、库自动重建、图层列表与正常一致、日志 `XC_LayerCache` 有回退原因
- L-08 **schema 不符**：`PRAGMA user_version=99` → 重启 → 重建
- L-09 **删缓存重建**：`run-as rm -rf cache/layers`（或清缓存）→ 重启 → 全量重建；删前/删后 `layers` 行内容 diff 空；`data/` 文件 md5 前后一致
- L-10 R-tree 降级：模拟 `rtree` 建表失败（测试开关/注入）→ `meta.rtree=0`、`queryBbox` 结果与 rtree 版一致
- L-11 启动耗时日志：`XC_LayerCache` 首次建库/后续命中耗时（仅记录观察，不预设门槛）
- L-12 真机（LYA-AL00 / Android 10）复跑 L-01/03/07/09 关键项

### 5.6 回归
- 全量 `testDebugUnitTest` 基线 **2067 例 / 0 失败 / 2 skipped** 保持 0 失败（新增用例数落码后填）；
- `ShpLayerStoreTest`/`LayerRegistryTest`/`LayerPanelRulesTest` 等 2a-1/2a-1 收口测试全绿；
- 现有新建/导入/改名/移除/采集选层/照片链行为不变。

---

## §6 落码顺序（确认后执行）

1. **落码前探针**（模拟器 + 真机）：`SELECT sqlite_version()` + `CREATE VIRTUAL TABLE temp.x USING rtree(id,minx,maxx,miny,maxy)` 是否可用 → 记录结果（决定降级分支是否必须）；结果进证据目录。
2. core 纯规则：`LayerCacheModels/Fingerprint/Planner/Fallback/Query` + 单测（P/F/Q 全绿）。
3. `LayerFeatureIndexer` + 单测（E 全绿）。
4. `LayerCacheSchema/Store/Manager` + `AppViewModel.loadMapLayers` 接线（失败自动回退 `ShpLayerStore.scan()`）；2a-1 回归。
5. 模拟器建库/查库/坏库/删缓存/外部改 → 拉库 Python `sqlite3` 核对 → 真机复核关键项。
6. 全量单测 → `assembleRelease` → 签名 → SHA-256 → dex 抽查 → 证据 `D:/work/tem/JonyMap/d006/`（先占号）→ 文档 → commit/push → LOCAL=REMOTE。

---

## §7 验收口径（落码后）

- 删 `cacheDir/layers`（或清缓存）重启：图层列表与删前一致、无丢失；`data/` 文件 md5 不变；
- 覆写坏 `layers.db` 重启：应用正常打开、库自动重建、图层列表正常、日志有回退记录；
- 外部改 sidecar 显示名 → 重启后新名生效；外部删层目录 → 重启后该层消失且无残留缓存行；
- R-tree 查询与暴力扫描结果一致（Python 独立核对）；
- 首建/命中耗时记日志，无 ANR/首屏阻塞；
- 所有 2a-1/2a-3 相关测试与功能不回归。

---

## §8 待用户拍板

| 编号 | 问题 | 选项 / 建议 |
|---|---|---|
| **A** | 2a-2 是否只做缓存（建库 + 元数据读取切换 + `queryBbox` API），还是同时把地图点选/视口加载切到 R-tree | **推荐 A1**：只做缓存 + API，渲染/点选链不动（不阻塞 2a-3，不碰大数据红线）；点选切换另评。**A2**：同步接点选（变更面/回归面大增，需另估） |
| **B** | 缓存范围 | 建议仅 `data/` 的 SHP 层（2a-1/2a-3 真相）；KML/KMZ/GeoJSON/任务包不入库。确认 |
| **C** | 库位置/模式 | 建议 `{cacheDir}/layers/layers.db`、默认 journal、`user_version=1`；不用 WAL（少残留状态）。确认或指定 WAL |
| **D** | 失效判定 | 建议 `mtime+size` 目录指纹（不做大文件 hash）；同秒修改靠 size/`updatedAt` 兜底。确认可接受「极端同秒同 size 修改可能漏检」 |
| **E** | R-tree 不可用降级 | 建议：自动降级为 `features` 表 bbox 扫描 + 日志 `rtree=0`，功能不损（不报错/不阻断启动）。确认 |
| **F** | 坏库处理提示 | 建议：静默自动删除重建 + 日志 `XC_LayerCache`（不弹窗、不打扰外业）；若要求提示用户请拍板 |
| **G** | 建库时机 | 建议：启动异步建/刷新（不阻塞 Splash/首屏；列表先出缓存或空态后补）；确认允许「首次打开稍后片刻列表才齐」或要求同步建库后进图 |

---

## §9 风险与回退

- 大 SHP 首建 bbox 表耗时/IO 重：只读记录头+坐标不建对象；建库全在 IO 线程；日志计时；如样本（t1500 等）耗时不可接受 → 可后置建库（先只做元数据表，features 异步补）——落码前量测后回报。
- 缓存与 sidecar/注册表不一致：指纹（mtime+size）+ 每轮 `inspect` 兜底；`data/` 永远真相，缓存可随时整库重建。
- 迁移/升级：`user_version` 变化即整库删建；不保留旧 schema 数据。
- 若落码中发现 Android SQLite 的 R-tree 不支持（探针第 1 步）→ 按 F-01 `RTREE_UNAVAILABLE` 降级分支落，不擅改方案；结果落 decisions。
- 任何不可控失败 → 关闭缓存回退 2a-1 `ShpLayerStore.scan()` 纯文件路径，功能不回退。
