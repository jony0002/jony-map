# 阶段 3 前置：冻结直读入口与存量 SHP 迁主库 — 最小变更面与单测清单（纸面）

> 状态：**已落码（R1：2026-12-25 d024，decisions §2.48；Q-FD-01~16 全按甲；commit `2747d7a`+`c474e0d`；1.2.0(6) 包 sha256 `07acea26…09ca`；全量单测 2444/0/0/2；模拟器 API36 验收全过，真机 LYA-AL00 因设备脱线待连机补跑）**。原用户 12-25 15:45 指令原文口径：
> 「新建只建主库、导入只进主库、采集选层只列主库层、旧 SHP 只读或一次性迁主库；非法夹具只读；
> 迁移校验后归档；再退役 `ShpLayerStore`/`Appender`/`Deleter` 与 `cacheDir` 派生缓存。
> Phase3 剩余排冻结直读之后；2D LOD 排 Phase2/3；AR O-15 后置；质量门+LOCAL=REMOTE。」
>
> 行号锚点：main `da2970a`（1.1.3(5) 关账后），2026-12-25 实读；落码前按当时 main 重新校准。

---

## 0. 范围与不做

### 0.1 范围内（逐条写死，落点见 §2）

| # | 项 | 落点 |
|---|---|---|
| 1 | **新建只建主库**：图层管理「新建」不再建空 SHP 层，改为在主库 `default.db` 注册空主库层（`layer` 行 + `field_def` + `feat_<lid>` 表，`srid=4490`） | FD-D01 |
| 2 | **导入只进主库**：SHP / 含 SHP 的 ZIP 导入不再问「主库 or SHP 图层」，统一 `MainDbBridge.importShpToMainDb`；`feature_main_db_import` 实验 flag 与问询对话框退役 | FD-D02 |
| 3 | **采集选层只列主库层**：`MapCollectRules.editDropdownLayers` 只含 `MAIN_DB`；`isDrawableTarget` 只认 `MAIN_DB`；SHP 追加/删除后备分支一律拒绝（不只靠 UI 隐藏） | FD-D03 |
| 4 | **旧 SHP 只读或一次性迁主库**：存量 `JonyMap/data/<层>/` 的 SHP 层（含非法夹具）只可看/点选/属性只读，不可追加/删要素/改名/删层，不列为可采层；提供**逐层一次性迁入主库**工作流 | FD-D04 / FD-D05 |
| 5 | **非法夹具只读**：结构非法（`recordNo` 非连续等，D-A10-03 已选 A）→ 迁移预检拒绝并给原文案、保持只读，**不修复、不放宽检查** | FD-D05 §2.5.2 |
| 6 | **迁移校验后归档**：逐层迁移后按 V-FD 校验全通过才归档（复制→两端 md5→删源，三段式）+ `manifest.json`；校验不过不归档、不删源 | FD-D05 §2.5.4~5 |
| 7 | **再退役**：分步退役 `ShpLayerAppender` / `ShpLayerDeleter` / `ShpLayerStore` 写侧（`create`/`deleteLayer`/`renameDisplayName`）/ `ShpLayerImporter` / `ShpEmptyLayerWriter` / `LayerCacheManager` 系与 `cacheDir/layers/layers.db` 派生缓存 | FD-D06 |
| 8 | **顺序**：Phase 3 剩余（G2~G10）排本件之后；2D LOD 排 Phase 2/3；AR O-15 后置 | FD-D07 |

### 0.2 不做（写死，防蔓延）

- 不迁/不改写旧 F 号照片目录（`DCIM/JonyMap/<层>/<F号>/` 原样保留），不新建 `photo_ref`（G7），`DCIM` 只读；
- 不改 schema v1 DDL：新建/迁移只复用现有 `layer` / `field_def` / `feat_<lid>` / `seq` / `audit` / `meta`，不增列新表；
- 不做字段管理（G2：新建层只带最小系统字段，见 Q-FD-01）、不做几何编辑（G4）、批量/撤销（G5）、规则校验（G6）、视口增量 + 2D LOD（G8）、`backup_log`（G9）；
- **不改 `recordNo` 检查口径**（D-A10-03 选 A）；不重生成/替换旧探针 `xiaoban4490`/`wgs84`/`zm4490`；不因迁移自动"修好"非法夹具；
- 不做非 4490 / Z·M / 混合几何旧层的坐标转换或几何降维（保持只读，见 Q-FD-06）；
- 不做 KML/KMZ/GeoJSON/任务包 → 主库迁移（G10 导入导出收口；本件仅冻结 SHP 直读，KML 等路径不动、不进采集——见 Q-FD-03）；
- 不碰旧仓 0.8.x / RTK / ARCore / PLR-AL30；不改 applicationId / namespace；不删用户手机上的 `p2a12_valid2`（原授权：下趟连机顺手清）、旧包 0.8.24、旧探针 7+7；`p2a12_valid2` 与旧探针是否纳入迁移、迁后原文件去留，见 **Q-FD-13 / Q-FD-14**（未拍前一律不动）；
- **旧 F 号照片目录只读合并显示沿用 G1 口径，不迁移**（`DCIM/JonyMap/<层>/<F号>/` 只读；G1-06 改名提示原文不变；不建 `photo_ref`）。

---

## 1. 现状锚点（只读盘点，main `da2970a`）

### 1.1 入口与调用点（冻结对象逐个点名）

| 入口 | 现状锚点 | 现行为 |
|---|---|---|
| 新建 | `MapScreen.kt:2795-2828`（`onNewLayer` → `ShpLayerStore(dataRoot).create(draft)` `:2801`）；`LayerManagerPanel.kt:169/608-617` 底栏「新建/导入/添加/导出」 | 建空 SHP 六件 + sidecar 到 `JonyMap/data/<层>/`，内存加 `MapLayer(SHP)` |
| 导入（SHP） | `MapScreen.kt:684-740` `runSafCopy`：flag 开 → `pendingShpDestination` 问询 `:2684-2741`（「导入为主库」`:2727` / 「导入为 SHP 图层」`:2734`）；flag 关 → `startShpBuild:628` → `ShpLayerImporter(dataRoot).import(...)` 落 `data/<层>/` | 双轨：问询分流；SHP 落 `data/` 进直读注册表；主库走 `AppViewModel.importShpToMainDb:272` / `importShpFileToMainDb:318` → `MainDbBridge.importShpToMainDb:103-160` |
| 导入（ZIP 含 SHP） | `MapScreen.kt:974-1006` `extractFromZip` → `startShpBuild` | 同上，直接落 SHP 层（未经过问询） |
| 采集选层 | `MapScreen.kt:327-331` `collectableShpOptions`；`MapCollectRules.kt:116-125` `editDropdownLayers` | 现列 **SHP 可采层 + 主库可采层**（`SHP \|\| MAIN_DB`） |
| 可绘判定 | `MapCollectRules.kt:161-163` `isDrawableTarget` | 现认 `SHP \|\| MAIN_DB` |
| 追加写回 | `AppViewModel.kt:3417-3440` `appendFeatureToShp`：主库分流，SHP → `ShpLayerAppender(dataRoot).append` | 旧 SHP 层**可手绘追加** |
| 删除要素 | `AppViewModel.kt:3536-3559` `deleteFeatureFromShp`：主库分流，SHP → `ShpLayerDeleter(dataRoot).delete` | 旧 SHP 层**可删要素** |
| 改名 / 删层 | `AppViewModel.kt:4125-4154` `renameMapLayer` → `shpLayerStore.renameDisplayName`；`:3986-4028` `removeMapLayer` → `shpLayerStore.deleteLayer(layer.filePath)` 删 `data/<层>/` | 旧 SHP 层**可改名、删层即删数据目录** |
| 加载 | `AppViewModel.kt:4276-4320` `loadMapLayers`：`LayerRegistry.merge(persisted, layerCacheManager().load() / 失败回退 shpLayerStore.scan())` + `MainDbBridge.loadMainDbLayers` | 旧 SHP 走缓存编排（`cacheDir/layers/layers.db`）+ 纯文件扫描兜底；主库层只进内存、不落 `map_layers.json`（`LayerRegistry.persistable`） |
| 层增删失效 | `AppViewModel.kt:3386-3402` `updateMapLayers`（SHP 目录 diff → `invalidateLayer` + `saveLayers(persistable)`） | 缓存与 JSON 同步 |

### 1.2 路径与规则现状

- **主库路径**：`StoragePolicy.resolve`（`data/store/StoragePolicy.kt:20-53`）→ A10 legacy / A11+ 已授 MANAGE：`/sdcard/JonyMap/data/default/default.db`；A11+ 未授权：`Download/JonyMap/data/default/default.db`（兜底 + 提示授权后迁移）；`MainDbBridge.PROJECT_NAME_DEFAULT = "default"`（`MainDbBridge.kt:37`）；`ProjectDb.registerLayer` 固定 `srid=4490`（`ProjectDb.kt:104`）。
- **SHP 路径**：`ShpDataRoot.from`（`core/layer/ShpDataRoot.kt`）→ 公共根 `JonyMap/data/<层>/`（A10 legacy / A11+ MANAGE）或私有 `getExternalFilesDir(null)/layers/<层>/`（A11+ 无 MANAGE）。
- ⚠️ **同名冲突面**：旧 SHP 层目录与主库工程目录同级（都在 `JonyMap/data/` 下）——旧层若名为 `default` 会与 `data/default/` 冲突；迁移预检必须显式拒绝（见 FD-D05 §2.5.2）。
- **主库层注册**（`MainDbApi.registerLayer(layerName, geomType, nameField, source, fields, createdAt)`，`ProjectDb.kt:88-112`）：建 `layer` 行 + `field_def` 行 + `feat_<lid>` 表（`MainDbSchema.featureTableDdl`）+ 唯一索引；`ShpImporter.import`（`data/store/ShpImporter.kt:56-140`）同名层即续传（几何/字段一致）/字段不一致拒绝；字段一律 `type="TEXT"`（阶段 1 口径）。
- **主库层可采判定**：`MapCollectRules.mainDbBlockReason(geomType, srid)`（`MapCollectRules.kt:72-79`）；`MainDbBridge.buildMapLayer`（`:441-486`）产出 `mainDbMeta.collectable`。
- **新建草稿模型**：`LayerDraft(name, geometryType, fields)`（`core/layer/LayerDraft.kt`）已含系统字段「名称」首位；`LayerFieldRules.prepareDraft`（`LayerFieldRules.kt:233-250`）分配 dbfName、校验名称/几何类型/字段——新建主库层可复用，无需新模型。
- **追加不填业务字段**：`MainDbFeatureEditor.append` 手绘追加 attrs 全 null、`nameValue` 可空（`MainDbFeatureEditor.kt:109,152-156`），`nameField` 缺/空时显示 `JONY<n>`——故新建主库层无名称字段也能采集（Q-FD-01 仍建议带默认 `NAME`）。

### 1.3 缓存与退役对象依赖

- 写侧：`data/layer/ShpLayerStore.kt`（168 行：`scan:48` / `create:116` / `renameDisplayName:126` / `deleteLayer:152`）、`ShpLayerAppender.kt`（824 行，`append:108`）、`ShpLayerDeleter.kt`（757 行，`delete:87`）、`ShpLayerImporter.kt`（293 行）、`data/writer/shp/ShpEmptyLayerWriter.kt`。
- 派生缓存：`data/layer/LayerCacheManager.kt`（320 行）、`LayerCacheStore.kt`（401 行）、`core/layer/LayerCachePlanner.kt`、`LayerCacheFallback.kt`、`LayerCacheModels.kt`、`LayerCacheSchema.kt`；落点 `cacheDir/layers/layers.db`（`LayerDirectory.cacheLayersRoot:35`）。
- 调用点（主代码，共 20 文件引用相关类型）：`AppViewModel.kt:199,205-209,3440,3559`、`MapScreen.kt:74-75,2801,2852` 等。
- 测试依赖（11 个文件）：`ShpLayerStoreTest`、`ShpLayerAppenderTest`、`ShpLayerDeleterTest`、`ShpLayerImporterTest`、`LayerCacheManagerTest`、`LayerCacheFallbackTest`、`LayerCachePlannerTest`、`LayerCacheQueryTest`、`LayerCacheSchemaTest`、`LayerFeatureIndexerTest`、`Phase2SourcePinTest`；另有 `CollectLayerDropdownSourceTest`、`MainDbAttrEditSourceTest`、`MainDbLayerPersistSourceTest` 等源码钉可能钉到入口文案/分支（落码前逐个确认）。
- 当前质量门基线（d021）：**254 suites / 2399 例 / 0 失败 / 0 错误 / 2 skipped**；本件不预测精确新增数，落码时按实际填。

---

## 2. 设计（编号 FD-Dxx）

### 2.1 FD-D01 新建 = 建主库空层

- **入口**：`LayerManagerPanel` 底部「新建」原对话框（只输名称）→ 增加几何类型（点/线/面，复用 `LayerDraft.geometryType` 既有校验）；默认字段沿用「系统字段『名称』首位」的 `LayerDraft`（`LayerFieldRules.prepareDraft`）。
  - 落点：`MapScreen.kt:2795-2828` `onNewLayer` 由 `ShpLayerStore.create(draft)` 改为 `AppViewModel.createMainDbLayer(draft, onDone)`。
- **落库**（新 `MainDbBridge.createEmptyLayer(context, name, geomType, fields, nameField)`）：
  1. `findLayerByName(name)` 已存在 → 拒绝「图层「name」已存在」；
  2. `FieldIdAllocator` 分配 `field_id`（全库递增不复用）→ `registerLayer(name, geomType, nameField=首个系统字段 dbfName, source="create", fields, createdAt)`（`registerLayer` 内已建 `feat_<lid>` 表，无要素）；
  3. `SeqAllocator.initIfAbsent(db, layerId)`；
  4. `insertAudit(AuditEntry(op="CREATE", layerId, detail=`{"layer":"…","geom":"…","srid":4490,"nameField":"…"}`))`——`audit.op` 为 TEXT，**无 DDL 变更**（Q-FD-08：是否接受新 op 值 `CREATE`）；
  5. 失败整体回滚（单事务），不落半成品层。
- **刷新**：`loadMainDbLayers` 重载（或单层追加）→ 图层管理出现 `MAIN_DB` 空层；`mainDbBlockReason(geom,4490)=null` → **可采**（空层手绘首要素走既有 `MainDbFeatureEditor.append`，无需改 append）。
- **不写** `map_layers.json`（`persistable` 已过滤 MAIN_DB）；不建 `cacheDir` 缓存。
- **边界**：不建 SHP 文件、不产生 `data/<层>/` 目录；不改 `ShpLayerStore.create` 代码（退役时一并删）。

### 2.2 FD-D02 导入只进主库

- **SHP（SAF 目录树 / API≤28 直路径）**：`MapScreen.kt:684-740 runSafCopy` 删除 `if (mainDbImportFlag)` 分支 → 拷贝到 staging 后**直接** `importShpFileToMainDb(stagedShp, displayName, remembered)`；暂存目录仍在 `onDone/onError` 清（源 SHP 不进工程目录）。
- **ZIP 含 SHP**：`MapScreen.kt:974-1006` 解压到 staging 后同样走 `importShpFileToMainDb`（不再 `startShpBuild`）。
- **问询对话框退役**：删 `pendingShpDestination`（`MapScreen.kt:527-534,2683-2741`）与 `ShpDestinationChoice`；`feature_main_db_import`（`MainDbBridge.flagEnabled/setFlag` + 设置页「实验：工程主库（SQLite）」开关）一并退役（Q-FD-04 推荐甲），主库成为唯一导入路径。
- **同名冲突**：导入前 `MainDbBridge.findLayerByName(displayName)` 存在 → 明确拒绝「图层「X」已存在主库（不覆盖；请先在图层管理处理）」；不静默续传/不加后缀（Q-FD-02）。
- **导入后**：`loadMainDbLayers()` 进渲染，可采/可编按 `mainDbBlockReason`；进度/耗时沿用 `vectorWorkMutex` + `viewModelScope`。
- **KML/KMZ/GeoJSON/任务包**：本件不动其直读查看路径（非采集层，`isDrawableTarget` 本就不含），是否并入主库留给 G10（Q-FD-03）。

### 2.3 FD-D03 采集选层只列主库层

- `MapCollectRules.editDropdownLayers`（`:116-125`）：过滤条件从 `SHP || MAIN_DB` 改为 **仅 `MAIN_DB`**（`isCollectable` 走 `mainDbMeta.collectable`；空主库层可采；只读原因走 `mainDbBlockReason` 文案不变）。
- `MapCollectRules.isDrawableTarget`（`:161-163`）：仅 `MAIN_DB`。
- `MapScreen.kt:327-331`：`collectableShpOptions` 数据源联动（变量名可保留以减少 diff，但语义=主库可采层；文案「没有可以编辑的图层」不变）。
- **后备防线**（不只靠 UI）：
  - `AppViewModel.appendFeatureToShp`（`:3417-3440`）与 `deleteFeatureFromShp`（`:3536-3559`）的 SHP 分支 → 返回 `Rejected(EditGeometryCode.NOT_COLLECTABLE.name, "旧 SHP 图层只读（请先迁入主库）")`，不触碰任何文件；主库分支不动。
  - `renameMapLayer` / `removeMapLayer` 对 **SHP 层** 一律拒绝（见 FD-D04），不删 `data/<层>/`。
- `MapCollectRules` 的 SHP 分支（`isCollectable`/`unavailableHint`/`featureCountOf`/`geometryTypeOf`）保留给只读展示兼容，退役阶段再清（Q-FD-12）。

### 2.4 FD-D04 旧 SHP 只读

| 能力 | 冻结后 | 落点 |
|---|---|---|
| 加载/显示/点选/缩放定位 | ✅ 保留（读链暂不改，直到退役批次） | `loadMapLayers:4276`、`loadMainDbLayers` 不动 |
| 属性页查看 | ✅ 保留（现有非主库只读页，逐位不变） | `SpotAttributeScreen` 非主库分支不动 |
| 追加/删除要素 | ⛔ 拒绝 `NOT_COLLECTABLE`「旧 SHP 图层只读（请先迁入主库）」 | `appendFeatureToShp` / `deleteFeatureFromShp` SHP 分支 |
| 采集选层 | ⛔ 不列出 | `editDropdownLayers` 仅 MAIN_DB |
| 改层名 | ⛔ 拒绝（避免归档映射/层名断链；显示名与归档目录同名） | `renameMapLayer` SHP 分支 |
| 删层 | ⛔ 不删 `data/<层>/`（Q-FD-05：拒绝 vs 仅移出列表不删文件） | `removeMapLayer` SHP 分支 |
| 非法夹具 `xiaoban4490`/`wgs84`/`zm4490` | 仅只读查看；迁移预检拒绝，原因原文案 | FD-D05 §2.5.2 |

> 旧 SHP 只读在「冻结批」立即生效（不等迁移）；迁移完成后该层变为普通主库层（可采/可编按主库规则）。

### 2.5 FD-D05 一次性迁移（逐层；预检 → 导入 → 校验 → 归档）

#### 2.5.1 触发与入口（Q-FD-10）

- 图层管理面板旧 SHP 层行菜单新增「迁入主库」（逐层；批量后置；范围见 Q-FD-13）；确认框写明：迁入后原 `data/<层>/` 在**校验通过后**归档到 `JonyMap/archive/shp/<层>_<时间戳>/`（源目录删/留按 Q-FD-14），照片目录不动、旧 F 号合并显示沿用 G1。全程 `vectorWorkMutex` 串行 + 进度提示；不在后台静默自动迁移。

#### 2.5.2 预检（只读，不动源；任一项不过 → 拒绝并保持只读）

| # | 检查 | 依据/文案 |
|---|---|---|
| P1 | 源目录 `data/<层>/`（或私有 `layers/<层>/`）存在且 `.shp/.dbf/.shx/.prj/.cpg` 齐套 | 缺件拒绝（沿用 `ShpLayerImporter` 既有规则） |
| P2 | 层名合法且 ≠ `default`（工程目录名）、主库无同名层 | 「层名与工程目录冲突」/「主库已存在同名层」 |
| P3 | `.shp` 结构：`recordNo` 连续 1..N（**不放宽**） | 抽 `ShpLayerAppender.scanShp`/`ShpLayerDeleter.scanShp` 的既有检查为纯函数 `ShpStructureCheck`（判定不变）→ 非法夹具拒：`文件组不一致（.shp 结构异常：recordNo 非连续（期望 2，实际 1））` |
| P4 | `.cpg` 声明 UTF-8 | `ShpImportRules.isUtf8Cpg`（缺 cpg/非 UTF-8 拒绝，不转码） |
| P5 | 几何单一 2D `POINT/LINE/POLYGON`；CRS=EPSG:4490 | 非 4490/Z·M/混合 → 拒绝并保持只读（Q-FD-06；理由与 G1 一致：不转换、不降维） |
| P6 | 空层（0 要素） | 允许迁入（layer+field_def+seq=0，无要素；Q-FD-07） |
| P7 | 无在途导入残留（`meta import_offset_*` 不存在） | 防续传半成品混入 |

> 预检只读：只调 `ShapefileImporter.probe/build` + 纯函数检查；**不在手机上生成任何文件**。

#### 2.5.3 导入主库

- 复用 `MainDbBridge.importShpToMainDb(context, shpFile, layerName, nameField)`（源不复制不删；`ShapefileImporter` 一次 4326 → `WkbCodec.encode` 零变换 → `ShpImporter` 分批事务、seq 同事务、`audit IMPORT` 汇总一条、`import_offset_<lid>` 续传）。
- **失败**：不归档不删源；已写入主库的半成品按 `import_offset_<lid>` 支持续传重试（Q-FD-08 推荐）；UI 明示「迁移未完成，可重试」。
- **成功**：`loadMainDbLayers()` 追加主库层（`MAIN_DB`）；此时磁盘上旧 SHP 仍在（下一步校验）。

#### 2.5.4 校验（V-FD，全过才归档；落 `MainDbBridge` 侧纯编排 + `MainDbApi` 现接口即可读全量，不新增 SQL 方言）

| # | 校验项 | 判据 |
|---|---|---|
| V-FD-01 | 行数 | `countFeatures(lid) == 源 featureCount`；导入 `skippedCount == 0` |
| V-FD-02 | 字段定义 | `listFieldDefs(lid)` 的名称/顺序 == 源 DBF 字段；`name_field` 与源 `idField` 一致（若设） |
| V-FD-03 | JONYID | `queryViewport` 分页读全量：`jonyid` 唯一且为 `1..N` 连续；`readSeq(lid) == (nextId=N+1, maxUsed=N)` |
| V-FD-04 | 几何 | 每行 `WkbCodec.decode(geom)` 与源 `originalRing/simplifiedRing` 顶点**逐位相等**（导入零变换）；bbox（降级列）与顶点包络一致 |
| V-FD-05 | 属性 | 每行 `attrs` 经 `field_def` 名→`c_<fieldId>` 还原，与 `DbfAttributeReader.readRecord(i)` 逐字段逐位相等（空值口径一致） |
| V-FD-06 | 库完整性 | `integrityCheck() == "ok"`；`meta rev:<lid>` 存在且 `>=1`；`audit` 有对应 `IMPORT` 汇总一条 |
| V-FD-07 | 行外无副作用 | 迁移前后 `meta/seq/photo_ref`（0 行）/其他层行数不变；`map_layers.json` 无 MAIN_DB 条目 |

- 校验失败：主库层保留/或 `deleteLayer(lid)` 由 Q-FD-08 口径决定；**不归档、不删源**；原因落 `XC_MainDb` 日志与 UI。
- 校验通过：记录校验摘要（各计数 + 结果 + sha/md5）供 manifest 与 audit。

#### 2.5.5 归档（三段式：复制 → 两端 md5 → 写 manifest → 才删源；**删源与否以 Q-FD-14 拍板为准，建议甲**）

- 归档根：`<data root 同级>/archive/shp/<层名>_<yyyyMMdd_HHmmss>/`（`LayerDirectory` 新增 `ARCHIVE_FOLDER="archive"`；A11+ 无 MANAGE 与 `ShpDataRoot` 私有根同级；Q-FD-09）。
- 内容：源目录全部文件（shp/shx/dbf/prj/cpg + sidecar）逐件复制 → **两处 md5 逐件核对** → 写 `manifest.json`（层名、源路径、目标路径、文件清单+md5、要素数、字段数、主库 `layer_id`、V-FD 校验摘要、时间、`app_version`）→ 校验 manifest 可读 → **才按 Q-FD-14 处置源目录**（建议甲=此步才删源；乙=保留源且加载须跳过；丙=不归档不删）；任一步失败保留源与主库层并报错（不丢数据第一）。
- 归档后同步：`map_layers.json` 移除该 SHP 条目 → `vectorLayer` 运行时移除 → `LayerCacheManager.invalidateLayer(dir)` → 图表层以 `MAIN_DB` 出现（同名）。旧 `DCIM/JonyMap/<层>/<F号>/` 照片目录**不动**。
- audit：迁移成功写一条 `op="MIGRATE"`（detail 含 `layerId/from/to/files/md5/校验摘要`；Q-FD-08）。

### 2.6 FD-D06 退役（分批，每批独立质量门）

| 批次 | 退役对象 | 说明 |
|---|---|---|
| R1（随冻结批） | 入口接线：`MapScreen` 新建/导入 SHP/问询分支、`MapCollectRules` 仅 MAIN_DB、`AppViewModel` SHP 写分支拒绝、`ShpLayerImporter` 调用点 | 代码文件先保留（编译通过），后续批删 |
| R2（迁移工具上线后） | 删除 `ShpLayerAppender.kt`、`ShpLayerDeleter.kt`、`ShpLayerImporter.kt`、`ShpEmptyLayerWriter.kt`；`ShpLayerStore` 删除 `create/deleteLayer/renameDisplayName`，只留只读 `scan`（或整类退役，视 Q-FD-11 非法夹具去留） | 同步删/改 11 个测试文件；`Phase2SourcePinTest` 等源码钉重钉 |
| R3（旧 SHP 不再加载后） | 删除 `LayerCacheManager/Store/Planner/Fallback/Models/Schema` 与 `cacheDir/layers/layers.db`；`loadMapLayers` 仅读 `map_layers.json`（旧 SHP 条目已随迁移清空）；`LayerDirectory.cacheLayersRoot`/`ensureBaseDirs` 调整 | `ShpDataRoot` 仅剩归档路径或裁掉 |

> 退役不是"一次性大删"：**R1 / R2 / R3 每批单独质量门**（全量单测 0 失败 + 真机/模拟器回归）后才进下一批；旧 SHP **只读过渡窗** = 冻结批生效起至 R3 落地前（期间旧 SHP 可看/可点选/属性只读、不可采不可编）；R2/R3 落地前旧 SHP 读链仍在（只读）。
>
> **永久保留（不在任何退役批的删除名单）**：`ShpParser`（SHP 解析）、`DbfHeader`（DBF 头/字段解析）、`PrjTransform`（投影/4490 识别）、**导出器**（`MainDbExporter` 与 SHP/KML/GeoJSON 导出链）——只读查看与导出仍需要，退役只删除写侧与派生缓存。`ShpLayerAppender/Deleter/Importer/ShpEmptyLayerWriter`、`ShpLayerStore` 写侧、`LayerCacheManager` 系与 `cacheDir/layers/layers.db` 才在 R2/R3 删除名单。

### 2.7 FD-D07 顺序与版本

- 实施建议三批：**① 冻结入口 + 旧 SHP 只读**（bump 1.2.0(6)）→ **② 迁移工具 + 归档**（1.2.x）→ **③ 退役清理**（1.3.0）；具体版本号/是否合并批次待拍（Q-FD-12）。
- 回滚：每批独立 commit；冻结批回滚=revert（SHP 文件未动，数据无损）；迁移批回滚 = 归档目录搬回 `data/<层>/` + 删主库层（`deleteLayer` 已有）+ 还原 `map_layers.json`（manifest 即回滚清单）。
- 顺序：Phase 3 剩余（G2 字段管理 / G3 图层管理 / G4 几何编辑 / G5 批量撤销 / G6 规则校验 / G7 photo_ref / G8 视口增量 + 2D LOD / G10 导入导出收口）排冻结直读之后；2D LOD 仍排 Phase 2/3；AR O-15 后置。

---

## 3. 最小变更面（预计，落码前按 main 校准）

**新增（预计 4~5 主代码 + 3~4 测试）**：
- `core/layer/ShpStructureCheck.kt`：`recordNo` 连续等结构检查纯函数（从 Appender/Deleter 抽取，判定不改）
- `core/layer/ShpMigrationRules.kt`：预检 P1~P7 / 校验 V-FD 的纯规则（JVM 可测）
- `data/layer/ShpToMainDbMigrator.kt`（或 `data/store/MainDbMigration.kt`）：迁移编排（预检→导入→校验→归档三段式→列表/缓存同步）
- `core/layer/LayerArchive.kt`：归档路径/manifest/md5 纯函数
- 测试：`ShpMigrationRulesTest`、`ShpToMainDbMigratorTest`（FakeMainDb + 假文件）、`LayerArchiveTest`、源码钉 `ShpFreezeSourceTest`

**修改（预计 8~10 文件）**：
- `MapScreen.kt`：新建 → `createMainDbLayer`；`runSafCopy`/ZIP → 只进主库；删 `pendingShpDestination` 问询；`collectableShpOptions` 语义；SHP 编辑/删除按钮隐藏；旧 SHP 行菜单「迁入主库」
- `LayerManagerPanel.kt`：新建对话框（几何类型）+ `MAIN_DB` 空层展示 + 旧 SHP 行只读标识与「迁入主库」
- `AppViewModel.kt`：+`createMainDbLayer` / `migrateShpLayerToMainDb`；SHP 写分支拒绝；`renameMapLayer`/`removeMapLayer` SHP 拒绝；`loadMapLayers` 迁移后同步
- `MapCollectRules.kt`：`editDropdownLayers` 仅 MAIN_DB；`isDrawableTarget` 仅 MAIN_DB
- `MainDbBridge.kt`：+`createEmptyLayer`、导入同名检查、迁移调用点
- `LayerDirectory.kt`：+`ARCHIVE_FOLDER`
- 既有测试：`Phase2SourcePinTest`（追加/删除 SHP 分支行号/文案）、`CollectLayerDropdownSourceTest`、`MainDbLayerPersistSourceTest`、`MainDbAttrEditSourceTest` 等按实际重钉

**不动（白名单）**：`MainDbSchema.kt`（DDL v1 不变）、`ProjectDb.kt` SQL 方言、`MainDbFeatureEditor.kt` 主库 append/delete/update、`SpotAttributeScreen.kt` 主库属性页、`MainDbExporter.kt`、照片链（`SpotPhotoDirectory`/`CameraRepository`）、`StoragePolicy`、`ShpImporter.kt`、KML/GeoJSON/任务包导入链、AR/RTK。

### 3.1 影响清单（落码前逐条知会/拍板）

| # | 影响 | 处置 |
|---|---|---|
| I-1 | 旧 SHP 层不能再追加/删要素/改名/删层（行为收缩，预期） | FD-D03/D04；文案写死；改动进 release note |
| I-2 | 旧层名 `default` 与主库工程目录冲突 | 预检 P2 拒绝；提示改名/先处理 |
| I-3 | 非法夹具 `xiaoban4490/wgs84/zm4490` 迁不了 | 预检 P3 拒绝原文案；保持只读；不自动修 |
| I-4 | `feature_main_db_import` flag/设置开关删除 | Q-FD-04；设置页文案/单测同步 |
| I-5 | `map_layers.json` 旧 SHP 条目迁移后移除；缓存行失效 | FD-D05 §2.5.5；漏移会导致重启"层重复/复活" |
| I-6 | 旧 F 号照片目录与改名合并键 | 不迁不动；沿用 G1-06 提示 |
| I-7 | 旧 SHP 只读查看回归（点选/属性/缩放） | 冻结批真机/模拟器回归必测 |
| I-8 | 11 个 SHP/cache 测试文件改造或删除 | R2/R3 分批；每批全量 0 失败 |
| I-9 | 旧 SHP 层导出（GeoJSON 行菜单）是否保留 | Q-FD-11 / 待拍 |
| I-10 | KML/KMZ/GeoJSON/任务包导入路径 | Q-FD-03 不动（G10 收口） |
| I-11 | 新建空主库层无默认字段 → 追加后全显示 `JONY<n>` | Q-FD-01 建议带系统字段 `NAME` |

---

## 4. 待拍项（逐项给建议；**不默认填**）

| 编号 | 待拍 | 选项 | 影响 | 建议（对照你的预判原则） |
|---|---|---|---|---|
| **Q-FD-01** | 新建主库层默认字段 | 甲 复用 `LayerDraft` 系统字段「名称」（`NAME` TEXT，`name_field=NAME`） / 乙 无字段（`name_field=null`，只显示 `JONY<n>`） | 甲：新建层立即可改 NAME、卡片显示业务名，与旧新建/SHP 口径一致；建层多 1 条 `field_def`（消耗 1 个 `field_id`）。乙：层无业务名，卡片恒 `JONY<n>`，G1 改名入口无字段可改（属性页只剩 JONYID）。两者都不改 DDL。 | **甲**；与预判「新建只建主库」一致 |
| **Q-FD-02** | 导入同名冲突 | 甲 拒绝并提示 / 乙 自动后缀 `_2` / 丙 字段一致即续传 | 甲：不覆盖不静默合并，用户先处理同名层；文案「图层「X」已存在主库（不覆盖；请先在图层管理处理）」。乙：改名层与原层并存，后续难辨。丙：与阶段 1 续传语义混用，无法区分「中断恢复」与「重复导入」，有把两次不同导入拼进一层风险。 | **甲**；与预判「导入只进主库」一致（续传只服务中断恢复） |
| **Q-FD-03** | 非 SHP 导入（KML/KMZ/GeoJSON/任务包） | 甲 路径不动（只读查看、不进采集），G10 收口 / 乙 暂时禁用并提示 | 甲：现网 KML/KMZ 查看不受影响，本件只冻结 SHP 直读；这些路径本就不进采集（`isDrawableTarget` 不含）。乙：用户现有 KML 查看不可用，收益小。 | **甲**；与预判「导入只进主库」不冲突（冻结对象=SHP） |
| **Q-FD-04** | `feature_main_db_import` flag | 甲 删除 flag + 设置开关（主库唯一路径） / 乙 保留开关作应急回退 | 甲：删 flag、设置页「实验：工程主库（SQLite）」开关、问询对话框 `pendingShpDestination`/`ShpDestinationChoice`；设置页少一项、相关单测源码钉改；回滚=revert。乙：双轨分支保留，开关态下行为分叉、测试面翻倍。 | **甲**；与预判「导入只进主库删 flag 问询」一致 |
| **Q-FD-05** | 旧 SHP 改名/删层 | 甲 迁移前均拒绝（删层提示先迁移） / 乙 允许「仅移出列表不删文件」 | 甲：保归档映射与层名证据链，用户先迁移再处理；文案写死。乙：移出列表后 `map_layers.json`/缓存条目要清，否则 `scan` 兜底会「复活」；且与「迁入主库」双入口并存。 | **甲**；与预判「旧 SHP 只读过渡窗」一致 |
| **Q-FD-06** | 非 4490 / Z·M / 混合几何旧层 | 甲 拒绝迁入、保持只读 / 乙 转换/降维后迁 | 甲：`wgs84`(4326)、`zm4490`(Z·M)、`p2a10_mixed` 类层预检 P5 拒绝、永久只读；零代码变换面。乙：引入坐标转换/几何降维（新算法面+精度/形状责任），与 G1「不转换」红线冲突。 | **甲**；与预判「非 4490/Z·M/混合拒迁只读」一致 |
| **Q-FD-07** | 空层（0 要素）迁移 | 甲 允许（layer+fields+seq=0） / 乙 跳过不迁 | 甲：`empty4490` 类层可迁，迁后成可采空层（手绘首要素走既有 `MainDbFeatureEditor.append`）；乙：空层永久留在直读列表。 | **甲** |
| **Q-FD-08** | 迁移失败处理 & 新 audit op | 甲 失败保留半成品按 `import_offset_<lid>` 续传重试；成功写 `MIGRATE`；新建层写 `CREATE` / 乙 失败 `deleteLayer` 重头来 | 甲：复用阶段 1 续传；半成品层在校验通过前必须不可采/不可编（按「无 `IMPORT` 完成标记」或中间态判定），UI 明示「迁移未完成，可重试」；`audit.op` 为 TEXT，新增 `MIGRATE`/`CREATE` **无 DDL 变更**。乙：无堆积但大层失败要全量重导。 | **甲**；与预判「迁移中断续传」一致（细节与双机验收项见 Q-FD-16） |
| **Q-FD-09** | 归档位置/命名 | 甲 `JonyMap/archive/shp/<层>_<时间戳>/` + `manifest.json` / 乙 `export/` 下 | 甲：archive 与用户导出区分离，不会被「导出/清理」误搬；A11+ 无 MANAGE 时与 `ShpDataRoot` 私有根同级需验证可写；manifest 可回滚可审计。乙：混在导出目录，可能被用户整目录删/分享。 | **甲**；与预判「归档 archive/shp + manifest」一致 |
| **Q-FD-10** | 迁移触发入口 | 甲 图层管理旧 SHP 行「迁入主库」逐层（+设置页批量后置） / 乙 首次启动引导一键全迁 | 甲：逐层可控、失败不连坐、不自动迁；手机现存 8 个旧 SHP 层（7 探针 + `p2a12_valid2`）逐个由用户点。乙：启动即问、误触全迁风险、批量失败回滚复杂。 | **甲**；与预判「保留旧 SHP 只读过渡窗」一致（不自动迁） |
| **Q-FD-11** | 非法夹具最终去向 | 甲 保持只读常驻、不归档 / 乙 单独授权后归档下线 | 甲：`xiaoban4490`(P3 recordNo)、`wgs84`/`zm4490`(P5) 预检拒迁原文案并留在列表只读；列表长期有 3 个不可迁层。乙：需单独授权、归档后从列表消失，但 D-A10-03 复核夹具不再可复现。 | **甲**；与预判「非法夹具预检拒绝迁移保持只读（D-A10-03 选 A）」一致 |
| **Q-FD-12** | 退役批次/版本与 SHP 读侧去留 | 甲 三批 R1/R2/R3（1.2.0 / 1.2.x / 1.3.0），**每批单独质量门**；R3 前保留只读 `scan`；保留白名单见 §2.6 / 乙 一次性合并 | 甲：每批可单独回滚、单独出包验收；旧 SHP 只读过渡窗跨 1.2.0~1.3.0；`ShpParser`/`DbfHeader`/`PrjTransform`/导出器保留，只删写侧与缓存。乙：一次大改，测试面与回滚面不可控。 | **甲**；与预判「退役分 R1~R3 每批单独质量门；ShpParser/DbfHeader/PrjTransform/导出器保留」一致 |
| **Q-FD-13** | **存量迁移范围：`p2a12_valid2` 与旧探针 7 层是否全迁** | 甲 规则一视同仁、不按名字排除：合法层（`p2a12_valid2`、`big1500`、`empty4490`、`newpoint`、`noname4490`）均可由用户按 Q-FD-10 逐层手迁；非法 3 个（`xiaoban4490`/`wgs84`/`zm4490`）预检拒迁只读；`p2a12_valid2` 若本轮连机验收中已迁（归档入 `archive/shp/`）则不再单独清，未迁则仍按原授权顺手清 / 乙 夹具排除：`p2a12_valid2` 与旧探针 7 个一律不迁（旧的只读保留，`p2a12_valid2` 按原计划删） / 丙 全迁：8 层全部纳入迁移流程（合法 5 迁入、非法 3 拒迁只读），`p2a12_valid2` 不再删 | 甲：规则不写死夹具名，真机可直接拿 `p2a12_valid2`（证据已归档）当合法样本；非法 3 个行为与预判一致；验收后手机剩 4 个合法探针 + 3 个非法探针（只读）或已迁/已清，需在报告列清单。乙：真机只能用 4 个合法探针验迁移；`p2a12_valid2` 只验证「清」不验证「迁」。丙：夹具变主库层，DCIM 旧 F 目录仍为孤儿目录需另说明；与「下趟连机顺手清」原授权冲突，需你显式改口。 | **甲**（未拍前：不迁、不删，一律不动） |
| **Q-FD-14** | **迁移成功后原 SHP 文件去留** | 甲 归档三段式后删源：复制 `data/<层>/` → `archive/shp/<层>_<时间戳>/` → 两端逐件 md5 → 写 `manifest.json` → **才删** `data/<层>/`；乙 归档后保留源目录（双份不删）；丙 不归档不删源（只迁主库） | 甲：`data/` 下无旧层 → 重启不复活、R2/R3 可收口；空间≈原大小；删源只发生在 V-FD 全过 + 归档 + 双端 md5 之后（**不是直接删**）。乙：最保险但双份占空间，且必须额外让 `scan`/加载识别「已归档源目录」并跳过，否则旧层复活且与主库层重复。丙：空间不变但失去归档与回滚清单，旧 SHP 永久在列表、退役无法收口。⚠️ **对照预判**：若「不直接删」= 删只发生在校验+归档+双端 md5 之后 → 甲；若本意 = 归档后也保留源 → 乙。 | **甲**（请确认「不直接删」的所指；未拍前不删任何源 SHP） |
| **Q-FD-15** | **ZIP 导入是否本轮一并改走主库** | 甲 本轮一并改：解压到 staging → 直接 `importShpFileToMainDb`（与 SHP 同一唯一路径，不再落 `data/<层>/`）；乙 本轮不动 ZIP（仍 `startShpBuild` 落 SHP 层，下一批再改）；丙 本轮禁 ZIP 并提示（G10 再开） | 甲：现有 ZIP 路径未经问询直接落 SHP（`MapScreen.kt:974-1006`），若不改则留一条绕过主库的活路径，与「导入只进主库」冻结语义冲突；改动仅分流一行 + T-FD-09。乙：冻结不彻底，ZIP 产出的层不可采但入口还在，需至少加提示。丙：功能收缩。 | **甲**（仅改去向分流，不动解压/命名/校验逻辑） |
| **Q-FD-16** | **迁移中断续传与双机验收口径** | 甲 续传=中断/失败保留半成品层 + `import_offset_<lid>`，重点「迁入主库」从 offset 续传（不重头、不删源）；双机验收=模拟器 `Medium_Phone_API_36` 全路径 **+** LYA-AL00 真机同趟冒烟含「强杀进程后中断续传」六项（见右「影响」列）/ 乙 续传同甲但真机只核对已迁/只读状态（不造中断）/ 丙 失败删层重头来（联动 Q-FD-08 乙）+ 双机同甲 | 甲：真机验收六项写死——① 合法层迁入（`p2a12_valid2` 或 `big1500`）V-FD 全过+归档目录+按 Q-FD-14 处置源；② 中断续传：迁 `big1500` 中途 `force-stop` → 重开再点「迁入主库」从 offset 续传成功、无重复行；③ 非法 3 个预检拒原文案+保持只读；④ 重启列表不复活/不重复；⑤ 库回读 `integrity ok`+audit `MIGRATE`+`map_layers.json` 无 MAIN_DB+`DCIM` 旧 F 目录未动；⑥ 同趟 G1 抽验其一 + `p2a12_valid2` 处置（Q-FD-13）。代价：真机需制造一次中断；半成品层须有「不可采/不可编」中间态。乙：真机成本低，但续传只在模拟器有证据，A10 上杀进程恢复记「真机待验」。丙：无半成品但大层失败重导全量。 | **甲**（若真机时间紧选乙，并在报告记「真机续传待验」） |

> **预判原则对照（你 15:45 后的口径 → 本表落点）**：冻结直读入口+旧 SHP 只读过渡窗 → Q-FD-05/10/12 一致；导入只进主库删 flag 问询 → Q-FD-04/15 一致；非法夹具预检拒绝迁移保持只读（D-A10-03 选 A）→ Q-FD-11 一致；非 4490/Z·M/混合拒迁只读 → Q-FD-06 一致；迁移成功校验后原 SHP 归档 `archive/shp` + manifest 不直接删 → Q-FD-09 一致、**Q-FD-14 需确认「不直接删」所指（建议甲=校验+归档+双端 md5 后才删；若指归档后仍保留源则乙）**；退役 R1~R3 每批单独质量门 + `ShpParser`/`DbfHeader`/`PrjTransform`/导出器保留 → Q-FD-12 已写进白名单（§2.6）；照片旧 F 只读合并沿用不迁移 → §0.2 已写死、I-6 不变；**新增待你拍**：Q-FD-13（`p2a12_valid2` 与旧探针 7 层是否全迁）、Q-FD-14（迁后原文件去留）、Q-FD-15（ZIP 是否本轮）、Q-FD-16（中断续传与双机验收）。

---

## 5. 单测清单（JVM，编号 T-FD-xx；基线 254 suites / 2399 例 → 预计 +30~40）

### 5.1 冻结规则 / 入口（T-FD-01 ~ 10）
| # | 断言 |
|---|---|
| T-FD-01 | `editDropdownLayers` 只返回 MAIN_DB 可采层（SHP 可采层即使可见也不列出） |
| T-FD-02 | `isDrawableTarget` 对 SHP=false、MAIN_DB=true |
| T-FD-03 | `appendFeatureToShp`/`deleteFeatureFromShp` 对 SHP 层返回 `NOT_COLLECTABLE` 且不调 Appender/Deleter |
| T-FD-04 | `renameMapLayer`/`removeMapLayer` 对 SHP 层拒绝且不删 `data/<层>/`（文件真存在） |
| T-FD-05 | `createEmptyLayer` 成功：layer 行 + field_def + 空 feat 表 + seq(0) + audit CREATE；同名拒绝 |
| T-FD-06 | `createMainDbLayer` 字段/几何/名称校验沿用 `LayerFieldRules.prepareDraft`（名非法/几何非法拒绝） |
| T-FD-07 | 导入路径：flag 删除后 SHP 只调主库导入（源码钉：无「导入为 SHP 图层」文案/无 `startShpBuild` 调用点） |
| T-FD-08 | 导入同名冲突 → 拒绝文案、无新增层、库不变 |
| T-FD-09 | ZIP 含 SHP 走主库导入（不再落 `data/<层>/`）（按 Q-FD-15；若拍乙改为「ZIP 路径仍在但层不可采且提示」） |
| T-FD-10 | 新建/导入后 `map_layers.json` 无 MAIN_DB 条目（persistable 回归） |

### 5.2 预检与迁移（T-FD-11 ~ 24）
| # | 断言 |
|---|---|
| T-FD-11 | P1 缺 `.dbf` / 缺件 → 拒绝原因 |
| T-FD-12 | P2 层名 `default` → 拒绝；主库同名 → 拒绝 |
| T-FD-13 | P3 `recordNo=[1,1]`（xiaoban4490 同结构）→ 拒绝且文案含「recordNo 非连续」；**不放宽**（对照 `[1,2]` 通过） |
| T-FD-14 | P4 cpg 缺失/非 UTF-8 → 拒绝 |
| T-FD-15 | P5 4326 / 带 Z / 混合 → 拒绝并保持只读 |
| T-FD-16 | P6 空层允许：迁移后 layer 存在、count=0、seq=0、无 audit IMPORT 或汇总 0 |
| T-FD-17 | 迁移成功：count/字段/JONYID 1..N/seq N+1 全等（V-FD-01~03） |
| T-FD-18 | V-FD-04 几何逐位相等（点/线/面样本）；bbox（降级）一致 |
| T-FD-19 | V-FD-05 属性逐位相等（含空串/含前导空格值） |
| T-FD-20 | V-FD-06 校验失败（注入 `failNextInsert` 或篡改）→ 不归档、不删源、无 MIGRATE audit |
| T-FD-21 | 迁移中断（模拟 `force-stop`/注入失败）后按 `import_offset_<lid>` 续传重试成功、无重复行；半成品层在续传完成前不可采/不可编（Q-FD-08 + Q-FD-16） |
| T-FD-22 | 归档三段式：成功→manifest 文件清单+md5 全对；**源目录去留按 Q-FD-14**（甲=已删；乙=保留但加载不复活）；复制失败/md5 不一致→源保留、报错 |
| T-FD-23 | 归档后 `map_layers.json` 移除 SHP 条目、缓存 `invalidateLayer(dir)` 被调、主库层同名出现 |
| T-FD-24 | 迁移前旧 F 照片目录未被触碰（DCIM 路径无写调用；源码钉） |

### 5.3 退役与回归钉（T-FD-25 ~ 32）
| # | 断言 |
|---|---|
| T-FD-25 | R2 后 `ShpLayerAppender`/`ShpLayerDeleter`/`ShpLayerImporter` 不存在（源码/文件钉）；相关测试已改 |
| T-FD-26 | R3 后 `layerCacheManager()`/`cacheDir/layers` 无调用（源码钉）；`loadMapLayers` 不建缓存 |
| T-FD-27 | 旧 SHP 只读回归：加载/点选/属性页只读文本不变（非主库分支逐位） |
| T-FD-28 | 主库层 append/delete/update 在冻结后逐位不变（既有 `MainDbFeatureEditor*` 全回归） |
| T-FD-29 | 导出 db/SHP/KML 在冻结后不受影响（`MainDbExporterTest` 回归） |
| T-FD-30 | `LayerDirectory` 新 `ARCHIVE_FOLDER` 常量与 `ensureBaseDirs` 回归 |
| T-FD-31 | 无 `main_db` 相关 SQL 方言回归（`ProjectDbSqlCompatSourceTest`/`ProjectDbPragmaSourceTest` 全绿） |
| T-FD-32 | 源码钉：旧 SHP 只读拒写文案、导入唯一去向、新建唯一去向 |

---

## 6. 验收口径（落码后）

1. **质量门**：全量单测 0 失败 / 0 错误；`assembleDebug` + `assembleRelease`；正式签名 APK（非 aligned）；sha256/证书/aapt2 留档；dex 抽查（`旧 SHP 图层只读`、`迁入主库`、`archive`、`主库已存在同名层` 等）；`LOCAL=REMOTE 0 0`。
2. **固定模拟器 `Medium_Phone_API_36`（不新建 AVD）**：推夹具库 + 合法 SHP 夹具层 + 非法夹具 `xiaoban4490`：
   - 新建 → 空主库层出现（`主库层加载` 层数 +1），可采、手绘追加成功；
   - 导入 SHP → 无问询直接主库层，属性 G1 可改 NAME，`audit IMPORT/UPDATE` 正常；
   - 采集选层只列主库层（旧 SHP 不出现）；旧 SHP 点选/属性只读、追加/删除被拒原文案；
   - 旧合法 SHP 迁入主库 → V-FD 全过 → 归档目录 `archive/shp/<层>_<时间戳>/` 有 manifest+文件、`data/<层>/` 消失、列表变 MAIN_DB；
   - 旧非法 SHP `xiaoban4490` → 预检拒 `recordNo 非连续` 原文案、保持只读；
   - 杀进程重启：主库层/只读层/列表状态一致；库副本 `integrity_check ok`、audit 含 `MIGRATE`、无 `photo_ref`、`map_layers.json` 无 MAIN_DB。
3. **真机 LYA-AL00（A10/API29，若连机）**：同一路径冒烟 + **迁移中断续传**（迁 `big1500` 中途 `force-stop` → 重开再点「迁入主库」从 offset 续传，无重复行；按 Q-FD-16）；同趟抽验 G1 未覆盖类型其一（DATE 或 DICT/INTEGER）；`p2a12_valid2` 处置按 Q-FD-13（甲：已迁则不再单独清、未迁则顺手清）。
4. **退役批**：每批单测全绿 + 上一批验收项回归；R3 后模拟器/真机启动无旧 SHP 层也不崩。
5. **双机验收项（按 Q-FD-16 甲写死，落码后照单执行）**：① 合法层迁入（`p2a12_valid2` 或 `big1500`）V-FD 全过 + 归档目录 `archive/shp/<层>_<时间戳>/` 有 manifest 与文件 + 源目录按 Q-FD-14 处置；② 中断续传（真机造一次 `force-stop`，模拟器至少一次失败注入）；③ 非法 3 个（`xiaoban4490`/`wgs84`/`zm4490`）预检拒原文案 + 保持只读；④ 重启后列表不复活不重复；⑤ 库回读 `integrity ok` + audit `MIGRATE` + `map_layers.json` 无 MAIN_DB + `DCIM` 旧 F 目录未动；⑥ 同趟 G1 抽验其一 + `p2a12_valid2` 处置（Q-FD-13）。

---

## 7. 风险与回滚

| 风险 | 缓解 |
|---|---|
| 迁移校验不全 → 少迁/错迁进主库 | V-FD-01~07 逐项写死；校验不过不归档不删源；manifest 可回滚 |
| 归档删源后才发现坏层 | 三段式复制→双端 md5→才删源；失败保留源；归档保留不清理 |
| 旧 SHP 只读断了用户追加习惯 | 预期行为；文案明确「请先迁入主库」；迁移后主库可采可编 |
| 同名冲突（层名 `default`/主库同名） | 预检 P2 拒绝；不静默覆盖/改层名 |
| `map_layers.json` 残留旧 SHP 条目 → 重启复活/重复 | 归档后显式移条目 + 缓存失效；真机重启必验（I-5） |
| 测试大面积退役导致回归漏网 | 分批退役；每批全量单测 + 真机冒烟；R3 前保留只读读链 |
| 迁移中断留下半成品层 | offset 续传/重试（Q-FD-08 + Q-FD-16）；半成品层不可采/不可编；不归档源 |
| 改 flag 导致旧包回退不可用 | 回滚=revert 冻结批；数据无损（SHP 未动） |

---

## 8. 挂账与前后置

- **本轮已办（d022）**：G1 关账（质量门 254/2399/0/0/2、真机+模拟器、文档收口）；残留授权清理完成（`DCIM/JonyMap/p2a10_{fb,mixed,4326,zm}`、`window_dump.xml`、`JonyMap/data/default`（仅 default.db，原库备份 `d021/phone/db_after/backup_default_d019.db`））；G1-06 提示真机/模拟器 UI dump 均命中（已确认，无需补）；未覆盖类型口径 = **单测覆盖、真机待抽验**，下趟连机抽验 DATE 或 DICT/INTEGER 其一。
- **下趟连机顺手清**：`/sdcard/JonyMap/data/p2a12_valid2/`（**前提：Q-FD-13 未拍前不动**；若拍丙「全迁」则不再删，拍甲则已迁入归档后不再单独清）；旧探针 7+7 与旧包 0.8.24 不动（是否迁按 Q-FD-13/14）；PLR-AL30 用户自清。
- **Phase 3 剩余（排本件之后）**：G2 字段管理、G3 图层管理、G4 几何编辑、G5 批量/撤销、G6 规则校验、G7 `photo_ref`、G8 视口增量 + 2D LOD（2D LOD 排 Phase 2/3）、G9 `backup_log`、G10 导入导出收口。
- **其他挂账不变**：API36 CANTOPEN 前置调研；AR O-15 后置；旧仓 0.8.x/RTK/ARCore 不碰。
- **文档同步**：落码后 decisions 追加（拍板+落码+证据）；目录注册表占批次号；文档索引本文件状态行更新。
