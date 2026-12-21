# 块2a-3 最小变更面与单测清单（SHP 导入注册 · 采集选层 · 采集入口改左下悬浮 · 只读不写回）

> 依据：2026-12-21 11:40 用户拍板（`docs/decisions.md` §2.8）。**2a-3 提前**，2a-2 纸面并行不阻塞。
> 状态：**已拍板并落码（2026-12-21，证据 `D:/work/tem/JonyMap/d005/`）**；拍板结论与落码记录见 §10、`docs/decisions.md` §2.9。
> 边界：不跨 2a-2 缓存（SQLite/R-tree）/ 块3 写回实现 / 块2b / RTK 编码 / ARCore；不改 `namespace` / 包名 / `applicationId`；不隐式转换坐标系；不引 GDAL 运行时；不复制三项目源码/私有 so。

---

## §1 口径（2026-12-21 拍板原文落账）

1. **导入 SHP = 复制五件套（`shp/shx/dbf/prj/cpg`）+ sidecar 到 `JonyMap/data/<层名>/` + 注册 `MapLayer(SHP)`**，进**图层管理**与**采集选层**；
2. **只读查看与采集选层共用同一份 `data/`，不双份**；`VectorSpotLayer` **不再**作为导入 SHP 唯一归属（降为运行时读模型，从同一 `data/` 文件解析）；
3. 采集选层：**空层置灰**「空层 · 块3手绘开放」；**非空层可选**；进入采集态**先只读展示已有要素**，点「手绘」仍提示「块3开放」；**2a-3 不做写回**；
4. **采集按钮**：不是放在最底层；放**左下悬浮按钮、高度与右下「拍照」按钮一致**；选择采集图层后，在采集按钮原位置做成**采集功能菜单（多个按钮）**；
5. 约束：
   - **同类型追加**；混合类型 / 几何不匹配 → **拒绝或只读**（本纸面建议只读，见 §8 待拍 C）；
   - **坐标系必须 `EPSG:4490` 一致**；非 4490 或无法识别 → **只读不可采集**，**不隐式转换**；
   - **字段沿用导入 SHP 原字段**，DBF 列名 → 显示名进 sidecar；
   - **缺名称字段**：「选第一个文本字段映射」或「新增 `NAME`」**二选一，待用户拍板**（§8 待拍 A）；
   - **字典无选项先按文本**，不丢值；
   - **同名 `_2/_3` 不覆盖**；重复导入提示**覆盖 / 另存**；
6. 照片目录：全版本统一 `DCIM/JonyMap`（拍板 1，本块不碰）；
7. 旧仓 0.8.14/0.8.15 收口与本块无关（拍板补记 ①）。

---

## §2 现状只读盘点（事实，落码前以此为准）

| 现状 | 位置 | 影响 |
|---|---|---|
| 导入 SHP 现走：SAF/zip → 私有 `filesDir/vector_import/<base>/`（只拷 shp/dbf/prj/cpg，**不拷 shx**）→ `ShapefileImporter.build` → `VectorSpotLayer` → `SpotRepository.importVectorLayer` + `VectorLayerManifest` | `MapScreen.kt`（`startShpBuild`/`runSafCopy`/zip 分支）、`SafShpCopier.kt`、`ShapefileImporter.kt`、`AppViewModel.kt`（`importVectorLayer`/`restoreVectorLayers`） | 导入层**不在 `JonyMap/data/`**、**不注册 `MapLayer(SHP)`**、**不进采集选层**（§2.7 旧口径作废的根源） |
| 新建 SHP 走 `JonyMap/data/<base>/` 六件套 + sidecar；启动 `ShpLayerStore.scan()` → `LayerRegistry.merge` 得 `MapLayer(SHP, features=emptyList())` | `ShpEmptyLayerWriter.kt`、`ShpLayerStore.kt`、`LayerRegistry.kt` | 非空导入 SHP 若只按 `features.isNotEmpty()` 判，仍会被当空层置灰 |
| `MapCollectRules.isCollectable`：SHP 仅 `layer.features.isNotEmpty()` 可选；空层 `HINT_SHP_EMPTY` | `core/MapCollectRules.kt` | 需改为按「磁盘实况/元数据」判定（非空 + 4490 + 单一几何 + 可读） |
| `LayerSidecar.validate` 写死：首个字段必须是 system「名称」、`crs` 只能 `EPSG:4490`、`files` 必须 5 项、字段走新建层规则（长度/decimals 固定等） | `core/layer/LayerSidecar.kt`、`LayerCrs.kt`、`LayerFieldRules.kt` | **导入 SHP 原字段（任意列名/长度/小数位、可能无系统字段、非 4490 只读层）写不进现行 sidecar 校验** |
| `LayerCrs.resolve`：GEOGCS 直通（**WGS84 也算直通**）、投影 `PrjTransform` 可转也 `accepted=true` | `core/layer/LayerCrs.kt`、`core/geo/PrjTransform.kt` | 与「必须 EPSG:4490 一致、非 4490 只读」冲突，需新增**严格 4490 判定**（只声明不转换） |
| 图层管理面板同时列 `vectorLayers`（SHP 直读运行时）与 `layers`（MapLayer，含 SHP 空层） | `LayerManagerPanel.kt` | 导入 SHP 若既注册 `MapLayer(SHP)` 又留在 `vectorLayers`，**会显示两行** → 需单行规则 |
| 底栏常驻 `[属性, 采集]`；采集态隐藏全部悬浮按钮，底部整条 `CollectToolbar`（手绘/轨迹/中心/回退/完成） | `MapBottomBarRules.kt`、`MapBottomBar.kt`、`MapScreen.kt`、`CollectToolbar.kt` | 与拍板 4 不符：采集按钮改左下悬浮、采集态改原位置多按钮菜单 |
| 2a-1 已冻结的六件套契约 / 扫描 / 注册 / `_2/_3` / 原子改名 | `ShpEmptyLayerWriter.kt`、`ShpLayerStore.kt`、`LayerFileNaming.kt` | 2a-3 复用，不重写一套写盘逻辑 |

> 结论：2a-3 的核心不是「再写一个导入器」，而是**把现成 SHP 直读链的落点从私有目录搬到 `data/` 统一真相，并让注册/选层/只读展示读同一份**。

---

## §3 目标数据流与规则

### 3.1 目标流程（2a-3）

```
用户选 .shp / .zip / 旧路径直读
  → 取源件（SAF 目录树 / zip 解包 / API≤28 直读；只读源，不改源）
  → 暂存到 data/.tmp-<uuid>/（shp/shx/dbf/prj[若有]/cpg）
  → 校验与分类（ShpImportRules + LayerCrs 严格判定 + 字段/几何探测）
  → 缺 shx → 由 shp 记录头重建（ShxBuilder）；缺 cpg → 写探测到的编码声明；缺 prj → 不伪造，记 UNKNOWN
  → 写 sidecar（origin=IMPORTED、原始字段映射、crs 结论、files 实际清单）
  → 回读自检（ShapefileImporter.probe + ShpParser.parse 记录数 + DBF schema 对 sidecar）
  → 重名决策（弹窗：覆盖 / 另存为 _2/_3；不静默覆盖）
  → 原子改名到 JonyMap/data/<base>/
  → 注册 MapLayer(SHP)（map_layers.json）+ 标记缓存待刷新（2a-2 接）
  → 图层管理单行显示；采集选层按状态（空/非空/只读）呈现
  → 选层进入采集态：只读展示该层已有要素；手绘仍 Toast「块3开放」；不写任何文件
```

### 3.2 目录与六件套（与 2a-1 同口径，仅导入补齐差异）

- 目录：`JonyMap/data/<base>/`，`base = LayerFileNaming.sanitize(源 .shp 基名)`，重名走 `uniqueDirName` → `_2/_3`；创建后固定，改名只改 sidecar（沿用 2a-1）。
- 文件：`<base>.shp/.shx/.dbf/.prj/.cpg` + `<base>.jony.json`。
  - `shp/shx/dbf`：**必有**（缺 dbf → 拒绝导入，提示补 .dbf；纯几何层在 2a-3 不进采集选层）。`shx` 源缺失 → 由 `ShxBuilder` 按 `.shp` 记录头重建；无法重建 → 拒绝导入。
  - `prj`：源有则**原样复制**（不改一个字节）；源缺失 → **不生成假 `.prj`**，sidecar 记 `crs=UNKNOWN`，图层**只读不可采集**（待拍 B）。
  - `cpg`：源有则原样复制；源缺失 → 写探测结论（`ShpEncodingDetector`/DBF LDID）；**不转码 DBF 内容**（字段/字节保持源样）。
  - sidecar：必写；`files` 记录**实际存在**的组文件（导入层允许缺 `prj`/`cpg` 中至多一项；新建层仍要求五件齐）。
- 原子性：全部在 `data/.tmp-<uuid>/` 写好并回读自检通过，才 `renameTo(data/<base>)`；失败清理临时目录；半套不进列表（沿用 2a-1 扫描器）。
- **覆盖导入**（用户选「覆盖」）：
  1. 新内容先建 `.tmp-<uuid>` 并自检通过；
  2. 旧目录改名为 `.tmp-old-<uuid>` → 新目录改名到 `<base>` → 再删旧目录；
  3. 任一步失败回滚旧目录；**不先删后写**；
  4. 覆盖后 `MapLayer.id` 保留（同一路径），显示名/字段/要素数由新 sidecar 刷新；若该层已有照片归档，弹窗注明「照片目录不删除，但字段变化可能导致照片对不上」（待拍 E）。
- **另存**（用户选「另存」）：`base = uniqueDirName(...)`（`_2/_3`），显示名 = `<原名>_2`（与目录同源，不覆盖）。
- **重复判定**：同 `data/<base>` 目录存在，或 `map_layers.json` 里已有同名/同路径的 SHP 层 → 弹「覆盖 / 另存 / 取消」；**不静默覆盖**。

### 3.3 字段映射（沿用导入 SHP 原字段）

| 项 | 规则 |
|---|---|
| 源 | 直接读 `.dbf`（`DbfSchema` + 编码链，UTF-8/CPG/LDID 既有链），**不重排、不改列名、不改长度/小数位** |
| sidecar `fields` | 顺序 = DBF 描述符原序；`dbfName` = 源 DBF 列名（解码后，≤10 字节 ASCII/原字节约束）；`displayName` = 源列名解码（去首尾空白；空/重复时按「原列名_2」去重，不回写 DBF） |
| 类型映射 | `C`→`TEXT`；`N(dec=0)`→`INTEGER`；`N(dec>0)`→`DECIMAL`；`D`→`DATE`；`L`→`BOOLEAN`；`F`→`DECIMAL`；未知类型 → 保留原始 DBF 类型信息、按 `TEXT` 只读展示（不丢值；待拍/落码前补矩阵） |
| 字典 | 导入层**不产生 `DICT`**（DBF 无选项来源）→ 一律 `TEXT`，值原样保留；不丢值 |
| 系统字段 | 新建层仍是「名称」系统字段；**导入层不强行造系统字段**（原字段顺序不动）；`LayerSidecar` 增可选 `nameField`（选定的名称字段 `dbfName`），块3 追加/显示用；缺名称字段见待拍 A |
| 校验分支 | `LayerFieldRules.validateImportedFields(sidecar)`：允许无系统字段、允许原列名（非 `F001`）、允许源长度/小数位；仍校验：列名唯一（大小写不敏感）、≤10 字节、字段数 ≤255、记录长度 ≤65535、与 DBF 描述符逐项一致（与 `ShpLayerStore.inspect` 同口径） |
| 兼容 | `LayerSidecar` 增 `origin: String = "NEW"` 可选字段（旧 sidecar 缺省 = NEW，行为逐位不变）；`nameField: String? = null`；`validate` 按 `origin` 分流 |

> ⛔ **不做**：不把 DBF 列名改成 `F001`、不新增/删除列（待拍 A 若选「新增 NAME」才加一列）、不改 DBF 编码/内容（除非用户拍板转换，本块不转）。

### 3.4 坐标系严格 EPSG:4490（只声明不转换）

- 新增纯规则 `LayerCrs.classify(prjWkt)` → `EPSG_4490` / `NOT_4490` / `UNKNOWN` + 原因文案：
  - `EPSG_4490`：`.prj` 为 **GEOGCS**（无 `PROJCS`），且 datum/spheroid/authority 命中 CGCS2000（`CGCS2000`、`China_Geodetic_Coordinate_System_2000`、`D_China_2000`、`EPSG.*4490`、椭球 `298.257222101`）；或 `.prj` 不可识别但 sidecar 明确 `crs=EPSG:4490` 且来自同源（新建层兜底路径，沿用 2a-1）。
  - `NOT_4490`：可识别但非 4490——**WGS84 / GCS_WGS_1984 / 4326**、投影（Gauss-Krüger / WebMercator / 38 带等）、其他地理坐标系。
  - `UNKNOWN`：无 `.prj`、空、损坏、识别不出。
- 结果写入 sidecar `crs`：`EPSG:4490` / `NOT_4490` / `UNKNOWN`（导入层允许三值；新建层仍只能 `EPSG:4490`）；**`.prj` 原样保留**，不重写、不转坐标、不隐式按 WGS84 处理。
- `ShpLayerStore.inspect`：`EPSG_4490` → 可采集候选；`NOT_4490`/`UNKNOWN` → **仍进图层管理（只读行）**，不进可采集；不再像 2a-1 那样直接 `accepted=false` 丢弃（2a-1 对新层仍拒绝；行为按 sidecar `crs` 分流，保持 2a-1 测试不变，新增导入分支）。
- 原因文案：`非 EPSG:4490（只读，不转换）`、`坐标系无法识别（只读）`；侧栏/选层/图层信息都可读。

### 3.5 几何类型 / 混合类型

- 以 `.shp` 头 `shapeType` 为准（1/3/5 及 Z/M 变体 11/13/15/21/23/25 → 点/线/面）；读 `.shp` 记录头扫描实际 shapeType 集合：
  - 单一类型且为 2D 1/3/5 → `geometryOk=true`，可采集（非空 + 4490）；
  - Z/M 变体（11/13/15/21/23/25）→ 2a-3 **只读可展示、不可采集**（块3 写回不处理 Z/M；若要采集需另拍）——列入待拍 C；
  - 混合类型（同层出现多种 shapeType，含 NullShape 0 与实体混杂）、MultiPoint(8)/MultiPatch(31)/未知 → **只读不可采集**（reason：`混合/不支持的几何类型（只读）`）；不拒绝导入（保留可看）——待拍 C；
  - 空层（0 要素）→ 置灰「空层 · 块3手绘开放」（沿用 2a-1；导入空 SHP 也可注册为只读空层？本纸面：**空 SHP 导入后按空层注册**，可采集选层里置灰，不拒绝导入）。
- `ShpImportRules` 产出 `ImportClassification(geometryType, featureCount, homogeneous, supportedForCollect, crsClass, nameField, reasons)` 纯函数，单测覆盖。

### 3.6 注册与「同一份 data/」

- **`MapLayer(SHP)` 新增可选元数据**（`MapLayer` 增 `shpMeta: ShpLayerMeta? = null`，`@Serializable` 默认 null，旧 `map_layers.json` 兼容）：
  - `ShpLayerMeta(featureCount, geometryType, shapeType, crsClass, crsLabel, origin, collectable, blockReason, nameField?)`；
  - 由 `ShpLayerStore.inspect`（+ 扫描缓存）产出，`LayerRegistry.merge` 写入新建/导入的 `MapLayer(SHP)`；`features` 仍保持空（**不把几何塞进 `map_layers.json`**，防大文件 JSON 爆炸）。
- **单一展示行**：`LayerManagerPanel` 中 SHP 层只由 `layers` 里的 `MapLayer(SHP)` 出一行；`vectorLayers` 中与某个 `MapLayer(SHP)` 同 `shpPath`/同名（运行时读模型）的条目**不再重复渲染**；行菜单按 SHP 分支：图层信息（类型/要素数/坐标系/状态「空层/只读原因」）、图斑 ID 字段、定位、改名（只改 sidecar，有照片锁定沿用）、移除（删本层 `data/` 目录 + 清缓存）。
- **运行时读模型**：`VectorSpotLayer` 继续负责渲染/点选/属性（`VectorLayerOverlay`、`SpotGeometryStore`），但其来源改为 `JonyMap/data/<base>/<base>.shp`（由 `ShapefileImporter.build` 解析），**不再有私有 `files/vector_import` 副本**。
- **`VectorLayerManifest`**：新建/导入不再写私有清单；启动恢复改为「`layers` 里 SHP 层 → 从 data 路径解析运行时 `VectorSpotLayer`」（解析失败该层标只读错误，不崩）。
- **存量导入层迁移**（待拍 D）：老版本用户在 `filesDir/vector_import/` + `VectorLayerManifest` 的层，2a-3 首次启动自动复制到 `data/<base>/`（补 shx/sidecar + 注册 `MapLayer(SHP)`），校验成功后移除旧私有副本；失败保留旧路径只读并打日志，不丢数据。
- **只读展示**：进入采集态选中非空 SHP 层后，强制该层 overlay 可见（用户此前关显隐也不影响本次只读展示；退出恢复），不产生任何写入；手绘/轨迹按钮仍 Toast「块3开放」。
- **只读＝不写**：2a-3 全链不调用 SHP/SHX/DBF/sidecar 写接口（除导入时新建层）；单测钉「进入采集态前后 data 目录文件 mtime/sha 不变」。

### 3.7 采集选层与采集入口 UI（拍板 4）

**采集选层（`CollectLayerPicker`）**
- 列表 = `MapCollectRules.editableLayers(layers)`（GEOJSON + 全部 SHP 层，含导入）；
- 可选：GEOJSON 恒可（块1 行为）；SHP = `shpMeta != null && featureCount > 0 && collectable`；
- 置灰 + 原因：空层 `HINT_SHP_EMPTY`（「空层 · 块3手绘开放」）；非 4490/未知「非 EPSG:4490 · 只读」/「坐标系未知 · 只读」；混合几何「混合/不支持的几何 · 只读」；点击只 Toast 原因，不进采集态；
- 副标题改为「只列点 / 线 / 面图层（GeoJSON 与 SHP 层）」；右侧显示「N 个要素」或只读原因。

**底部栏与悬浮按钮（`MapBottomBar` / `MapScreen`）**
- `MapBottomBarRules.actions` **去掉采集**：未选中 → 空清单（底栏不渲染）；选中 → `[属性]`（属性可用性不变）；`ACTION_COLLECT` 常量保留/迁移到新规则（供测试与图标复用，不留在底栏）；
- 常态：**左下悬浮「采集」按钮**，与右下「拍照」按钮**同一高度**（同一 `bottom` padding、同一按钮规格；建议 `Alignment.BottomStart` + `padding(start=12.dp, bottom=72.dp)`，白底 92% 圆角容器，与右侧拍照组同规格）；点击打开采集选层底弹；
- 采集态：隐藏定位/工具/图层/拍照与左下「采集」；在**原左下采集按钮位置**换成**采集功能菜单**（多按钮）：手绘 / 轨迹 / 中心 / 回退 / 完成（顺序沿用 `MapCollectRules.toolbar`）；2a-3 中 手绘/轨迹仍提示「块3开放」、回退禁用、中心=回当前定位、完成=退出采集态；
- 底部整条 `CollectToolbar` 在采集态**不再渲染**（其纯规则与图标映射可复用/迁移到 `CollectMenuRules`；`CollectToolbar.kt` 退休或改为左下菜单组件，落码时二选一，不动 `MapCollectRules.toolbar` 的项/顺序/可用性语义）；
- 采集态顶部小标签「采集中 · 层名」（可放原 toolbar 文案到菜单上方或顶部，不挡地图）；具体竖排/网格见待拍 F。

---

## §4 最小变更面（预估）

### 4.1 新增（core，纯 Kotlin，JVM 可测）

| 文件 | 职责 |
|---|---|
| `core/layer/ShpImportRules.kt` | 导入分类：几何类型/混合检测结果、字段映射（`DbfSchema`→`LayerFieldDef`，类型映射、显示名去重）、缺名称字段策略（按拍板 A）、重名决策（覆盖/另存）、导入错误文案；纯函数 |
| `core/layer/LayerCrsRules.kt`（或并入 `LayerCrs`） | 严格 `classify(prjWkt)`→`EPSG_4490/NOT_4490/UNKNOWN` + 原因文案；`isEpsg4490Wkt`；不转换 |
| `core/CollectMenuRules.kt`（或 `MapCollectRules` 扩展） | 采集菜单项/位置规则：常态左下采集单钮、采集态多按钮、禁用/提示语义；纯规则 |
| `core/ShpLayerMeta.kt`（或在 `MapLayer.kt` 内） | `ShpLayerMeta` 数据类 + 状态/原因枚举（纯模型，`@Serializable`） |

### 4.2 新增（data，文件/写盘，可 JVM 测）

| 文件 | 职责 |
|---|---|
| `data/writer/shp/ShxBuilder.kt` | 由 `.shp` 记录头生成/重建 `.shx`（大端记录偏移/长度；与 `ShpRecordReader` 同源）；块3 追加时复用更新索引 |
| `data/layer/ShpLayerImporter.kt` | 导入落 `data/`：源拷贝→临时目录→校验→补 shx/cpg→sidecar→回读自检→重名策略（覆盖原子替换 / `_2` 另存）→原子改名；失败清理；不写记录 |

### 4.3 修改

| 文件 | 改动 |
|---|---|
| `core/layer/LayerSidecar.kt` | 增可选 `origin`(默认 `"NEW"`)/`nameField`；`validate` 按 origin 分流（导入层允许缺 prj/cpg 中至多一项、允许无系统字段、允许原字段表） |
| `core/layer/LayerFieldRules.kt` | 新增 `validateImportedFields`（原字段校验）；不改新建层既有校验/规则 |
| `data/parser/shp/SafShpCopier.kt` | `ShpSet` 带 `shx`；`copyShpSet`/zip 解包支持 `.shx`（旧调用保留兼容）；目标目录改为导入器临时目录（或提供流式拷贝 API） |
| `data/layer/ShpLayerStore.kt` | `inspect` 产出 `ShpLayerMeta`（featureCount/geometry/crs 分类/collectable/原因）；允许导入层只读（非 4490 不再丢弃）；`create`/rename/delete 不变 |
| `core/layer/LayerRegistry.kt` | `ScannedRef` 带 `meta`；合并时写入 `MapLayer(shpMeta=...)`；保留 id/颜色/显隐、显示名以 sidecar 为准（不变） |
| `data/layer/LayerFileNaming.kt` / `LayerDirectory.kt` | 导入层文件清单辅助（实际存在文件校验）；不改既有命名 |
| `domain/model/MapLayer.kt` | 增可选 `shpMeta: ShpLayerMeta? = null`（默认 null，旧 JSON 兼容） |
| `core/MapCollectRules.kt` | `isCollectable`：SHP 改按 `shpMeta`（非空 + 4490 + 单一支持几何 + 可读）；`unavailableHint` 增只读原因；GEOJSON 不变；`toolbar` 项/顺序/文案不变（2a-3 手绘/轨迹仍占位） |
| `presentation/screen/MapScreen.kt` | 导入 `.shp`/zip→ `ShpLayerImporter`（弹窗覆盖/另存）；注册后 zoom 到 bbox；启动恢复读 data 路径；左下悬浮「采集」；采集态左下菜单；不渲染 `CollectToolbar`；只读展示目标层 |
| `presentation/screen/MapBottomBarRules.kt` / `MapBottomBar.kt` | 底栏去采集（空时隐藏）；图标映射保留 |
| `presentation/screen/CollectLayerPicker.kt` | 副标题、只读原因/要素数、点击不可用只 Toast |
| `presentation/screen/LayerManagerPanel.kt` | SHP 单行（`layers` 的 SHP 行承接，过滤重复 `vectorLayers` 行）；SHP 行菜单分支（信息/ID 字段/定位/改名/移除）；信息行显示坐标系/要素数/只读原因；**折叠逻辑不动** |
| `presentation/screen/CollectToolbar.kt` | 改为左下悬浮菜单（或新增 `CollectMenu.kt` 并停用本组件；二选一，落码时定） |
| `presentation/viewmodel/AppViewModel.kt` | 导入完成 → 注册/更新 `MapLayer(SHP)` + `map_layers.json`；启动从 `layers` 的 SHP 层解析运行时 `VectorSpotLayer`（data 路径）；`VectorLayerManifest` 迁移/停写；改名/移除/ID 字段沿用既有并同步 meta；`removeMapLayer` 删 data 目录（已有） |
| `data/repository` / `SpotRepository` | 仅兼容读取（旧 `VectorLayerManifest`），不再作为导入归属；不改照片链 |
| `docs/*` / `目录注册表` / `文档索引` | 落码后同步 |

### 4.4 明确不做（2a-3）

- ⛔ 不写回：不新建/修改 SHP/SHX/DBF/sidecar 中的要素记录（手绘仍「块3开放」）；不写 SHP 记录；
- ⛔ 不做选择/顶点/移动/修边/拓扑（块3 之后另议）；
- ⛔ 不做 2a-2 SQLite/R-tree（缓存接口预留，本块不建库）；
- ⛔ 不做 2b 大数据、块4 RTK UI、ARCore；不改包名/namespace/applicationId；
- ⛔ 不改照片链（`DCIM/JonyMap` 不动）、不改旧仓。

---

## §5 单测清单（确认后落码逐条建测试类）

> 全部为 JVM 单测（`testDebugUnitTest`）；文件 IO 用 `TemporaryFolder`；几何/SHP 测试件沿用 `ShpEmptyLayerWriterTest` 的构造方式或最小字节构造器。

### 5.1 导入注册（`ShpImportRulesTest` / `ShpLayerImporterTest` / `ShxBuilderTest`）
- I-01 导入普通点/线/面 SHP → `data/<base>/` 六件齐，文件内容与源一致（prj 字节不改、dbf 不改）
- I-02 sidecar 写入：`origin=IMPORTED`、`fields` 顺序/列名/类型/长度/小数位与源 DBF 一致、`files` 实际清单、`crs` 分类正确、`updatedAt` 非空
- I-03 注册结果：`MapLayer(type=SHP, filePath=data/...shp, shpMeta.featureCount=N, features=empty)`
- I-04 缺 `shx` → `ShxBuilder` 重建后六件齐，`ShapefileImporter.probe`/`ShpParser` 记录数一致
- I-05 缺 `dbf` → 拒绝导入，不落任何目录，错误文案可读
- I-06 缺 `prj` → 导入成功但 `crs=UNKNOWN`、`collectable=false`、原因「坐标系无法识别（只读）」
- I-07 重复导入同名 → 策略函数返回 `NEED_CHOICE`（不直接写）；覆盖=先临时自检再原子替换旧目录，旧数据不先删、失败回滚；另存=目录 `_2`、显示名 `_2`、原目录不受影响
- I-08 另存再同名 → `_3`，`_2` 不被覆盖
- I-09 导入中途写失败/自检失败 → 临时目录清理，`data/` 无残留半套
- I-10 导入 0 要素 SHP → 注册为空层（`featureCount=0`、选层置灰 `HINT_SHP_EMPTY`）
- I-11 导入不写 `filesDir/vector_import`（旧私有副本不再产生）
- I-12 覆盖后 `MapLayer.id` 保留、名称/要素数/字段刷新；照片归档目录不被删（只提示）

### 5.2 字段与 sidecar（`ShpImportRulesTest` / `LayerSidecarTest` 增补）
- F-01 原字段映射：C→TEXT、N(0)→INTEGER、N(>0)→DECIMAL、D→DATE、L→BOOLEAN、F→DECIMAL；未知类型按文本不丢值
- F-02 DBF 列名→显示名进 sidecar；`displayName` 去空白、空/重复去重；`dbfName` 原样（≤10 字节校验）
- F-03 字典无选项 → TEXT（不产生 DICT、不校验选项、值原样）
- F-04 缺名称字段：按拍板 A 的映射/新增结果断言（二选一，两套用例保留一套）
- F-05 导入层 `validateImportedFields`：无系统字段可通过；列名重复/超长/字段数/记录长度超限拒绝
- F-06 旧 sidecar（无 `origin`/`nameField`）解码 = `NEW`，2a-1 既有校验/测试全绿（行为不变）
- F-07 `origin=IMPORTED` 允许 `files` 少 prj 或 cpg；`NEW` 仍必须 5 项

### 5.3 坐标系严格 4490（`LayerCrsRulesTest` / `LayerCrsTest` 增补）
- R-01 CGCS2000 ESRI WKT（新建层 `LayerCrs.ESRI_WKT`）→ `EPSG_4490`
- R-02 CGCS2000 WKT 无 AUTHORITY（datum/spheroid 命中）→ `EPSG_4490`
- R-03 WGS84（`GCS_WGS_1984`/4326）→ `NOT_4490`，只读原因命中
- R-04 投影（CGCS2000 Gauss-Kruger / WebMercator）→ `NOT_4490`（**不转换**，只读）
- R-05 无 prj / 空 / 乱码 / 不可识别 → `UNKNOWN`
- R-06 sidecar 兜底仅 `EPSG:4490` 认可（沿用 2a-1），导入层不因 sidecar 硬写 4490 而放行非 4490 `.prj`
- R-07 导入断言 `.prj` 字节完全不变（无隐式转换）；坐标值/渲染坐标不被改写

### 5.4 采集选层 / 空层 / 只读（`MapCollectRulesTest` / `ShpImportRulesTest`）
- C-01 GEOJSON 空层仍可选（块1 行为不变）
- C-09 非空 SHP（`shpMeta` 可采集）可选（原 C-09 更新到 metas 口径）
- C-10 空 SHP（0 要素）置灰 + `HINT_SHP_EMPTY`，点击只回提示
- C-11 非 4490 SHP（有要素）置灰 + 只读原因，不进采集
- C-12 混合几何 / Z-M / 不支持类型 SHP（有要素）置灰 + 只读原因（待拍 C 定拒绝或只读；默认只读）
- C-13 `shpMeta=null` 的旧 SHP（扫描前兼容）按原 `features` 逻辑降级判定，不假可用
- C-14 选层栏列表包含导入 SHP + 新建 SHP + GEOJSON；KML/KMZ/PHOTO/任务包不列

### 5.5 同一份 data/ 与只读不写（`ShpLayerImporterTest` / `ShpLayerStoreTest` 增补 / 读取规则测试）
- S-01 导入后 `MapLayer.filePath`、`VectorSpotLayer.store.shpPath` 指向同一个 `data/` 文件（路径相等）
- S-02 全盘不存在第二份副本（无 `filesDir/vector_import` 新文件；统计 `*.shp` 只有 data 一份）
- S-03 解析运行时 `VectorSpotLayer` 得到要素数 = `shpMeta.featureCount`，bbox/几何可读
- S-04 采集态进入/退出（纯规则 + 文件快照）：不修改/新建任何 `data/` 文件（mtime/sha/文件集不变）
- S-05 单行规则：同一 SHP 同时存在 `MapLayer(SHP)` 与 `vectorLayers` 时，面板模型只输出 1 行（`LayerPanelRules` 过滤函数单测）
- S-06 图层信息状态：空层→「空层（块3手绘开放）」；非 4490→「只读：非 EPSG:4490」；可采→要素数/坐标系
- S-07 移除 SHP 层 → `data/<base>/` 删除 + 注册移除（沿用 2a-1/`removeMapLayer` 行为不变）
- S-08 改名只改 sidecar 显示名，`data/` 目录/文件不变，注册/选层显示新名

### 5.6 采集入口 UI 规则（`MapBottomBarRulesTest` / `CollectMenuRulesTest`）
- U-01 底栏常态未选中 → 空清单（不渲染）；选中 → 仅 `[属性]`；采集不再在底栏
- U-02 属性可用性判据不变（选中 + 有属性来源）
- U-03 常态左下「采集」单钮规则：位置锚点=左下、垂直高度与拍照按钮一致（常量断言）、可点
- U-04 采集态菜单 = 5 项（手绘/轨迹/中心/回退/完成），顺序/可用性/占位提示沿用 `MapCollectRules.toolbar`；回退空草稿禁用
- U-05 采集态手绘/轨迹仍返回占位提示「块3开放」；完成退出；中心=定位
- U-06 采集态目标层只读展示：可见性强制规则（进入强制可见、退出恢复原显隐）
- U-07 选层不可用点击只提示不进入采集态

### 5.7 回归
- 全量 `testDebugUnitTest`：基线 **210 文件 / 2067 例 / 0 失败 / 0 错误 / 2 skipped** 保持 0 失败（新增用例数落码后填）；
- 2a-1 既有测试 `ShpEmptyLayerWriterTest`/`ShpLayerStoreTest`/`LayerRegistryTest`/`LayerFieldRulesTest`/`LayerSidecarTest`/`LayerCrsTest` 全绿（新建层行为不变）；
- 旧仓相机链、照片链（`PhotoStorageRulesTest`）、块1 GeoJSON 导出/回读零改动。

---

## §6 落码顺序（确认后执行）

1. core 规则先落：`ShpImportRules`、`LayerCrsRules`、`CollectMenuRules`、`ShpLayerMeta`、`LayerSidecar`/`LayerFieldRules` 分支 + 单测（R/F/C/U/I 纯规则部分）。
2. 文件层：`ShxBuilder` → `ShpLayerImporter`（临时目录/自检/覆盖/另存）+ 单测（I/S 文件部分）。
3. 注册与运行时：`MapLayer.shpMeta`、`ShpLayerStore.inspect`、`LayerRegistry`、`AppViewModel` 恢复/注册；`LayerManagerPanel` 单行 + 菜单；`CollectLayerPicker`。
4. UI：`MapBottomBar` 去采集、`MapScreen` 左下悬浮「采集」+ 采集态左下菜单 + 只读展示；`CollectToolbar` 退休/改造。
5. 存量迁移（若拍板 D 选迁移）。
6. 全量单测 → `assembleRelease` → 签名 → SHA-256 → dex 抽查 → 模拟器/真机验收（导入真实 SHP：`xqban` / `t1500` 等；看采集选层、只读展示、不写回）→ 证据 `D:/work/tem/JonyMap/d005/`（先占号）→ 文档 → commit/push → LOCAL=REMOTE。
7. ⛔ 落码前不写 SHP 记录；块3 写回另行纸面/确认。

---

## §7 验收口径（落码后跑）

- 导入 `t1500.shp` 类面层 → `JonyMap/data/<base>/` 六件齐（PC python struct 校验）；图层管理只 1 行；采集选层可见「N 个要素」，选中进入采集态看到已有面要素（只读）；手绘 Toast「块3开放」；退出后 `data/` 文件 sha256 前后不变。
- 导入空 SHP → 采集选层置灰「空层 · 块3手绘开放」。
- 导入 WGS84/投影/无 prj 的 SHP → 图层管理可见（只读状态），采集选层置灰 + 只读原因。
- 同名重复导入 → 弹覆盖/另存；另存生成 `_2` 不动首层；覆盖原子替换。
- 采集按钮：常态左下与右侧拍照同高；采集态原位置出现 5 项菜单，底栏整条工具栏不再出现。

---

## §8 待用户拍板（确认后才落码）

| 编号 | 问题 | 选项 / 建议 |
|---|---|---|
| **A** | 缺名称字段（导入 SHP 无可用文本字段时）二选一 | **A1（推荐）**：选**第一个文本字段（`C` 类型）映射为名称字段**（sidecar `nameField` 指向其 `dbfName`，不改 DBF 结构；无文本字段才在追加时再议）；**A2**：导入时给 DBF **新增 `NAME` 列**（C254，空值，写回 DBF 增列，影响源字段结构/DBF 字节） |
| **B** | 坐标系严格判定边界 | 建议：仅 `.prj` 明确 CGCS2000 GEOGCS（或 2a-1 新建层的 sidecar 兜底）算 `EPSG_4490`；WGS84/投影/缺失/乱码一律 `NOT_4490/UNKNOWN` 只读；`.prj` 不重写、不转换。确认 CGCS2000 无 AUTHORITY 时按 datum/椭球 `298.257222101` 识别是否可接受 |
| **C** | 混合类型 / Z·M / 不支持几何 | 建议：**只读可展示、不可采集**（不拒绝导入）；若要求**拒绝导入**请拍板；Z/M 是否允许只读展示也一并确认 |
| **D** | 存量 `filesDir/vector_import` 导入层 | 建议：2a-3 首次启动**自动迁移**到 `data/`（补 shx/sidecar + 注册），校验成功后移除私有副本；失败保留旧只读链，不丢数据。备选：不迁移，旧层保持只读、不进采集选层 |
| **E** | 覆盖导入语义 | 建议：弹「覆盖 / 另存 / 取消」；覆盖=临时目录自检通过后原子换目录、保留 `MapLayer.id`；该层有照片时提示「照片不删但字段变化可能对不上」；另存=`_2/_3` 且显示名同后缀 |
| **F** | 采集态菜单布局 | 建议：左下**竖排 5 钮**（手绘/轨迹/中心/回退/完成），底部钮与拍照钮同高，上方小字「采集中 · 层名」；备选：2 列网格/圆钮。底栏 `CollectToolbar` 退休 |
| **G** | 2a-3 是否包含「图层管理/选层列表切换读缓存」 | 建议：不包含（仍用 `ShpLayerStore.scan()` 内存扫描），2a-2 纸面单独做；2a-3 仅预留 `shpMeta` 字段（与 2a-2 兼容） |

---

## §9 风险与回退

- 导入层与运行时 `VectorSpotLayer` 同名/同路径去重失误 → 双行或漏行：单行规则单测 S-05 钉死；面板按 `shpPath` 优先匹配、其次显示名。
- `MapLayer.features` 仍为空，凡旧代码用 `features.isEmpty()` 判 SHP 的地方（面板信息、选层、属性按钮）必须改读 `shpMeta`；全仓 grep `LayerType.SHP` 逐处核对（落码前清单）。
- 旧 `VectorLayerManifest` 与新 `layers` 并存窗口：迁移未完成时保持旧链只读，避免丢层。
- sidecar 校验放宽仅限 `origin=IMPORTED`；新建层 2a-1 测试全部保留作门禁，防放宽误伤。
- 任何失败回退：保留 2a-1 行为（导入回私有目录 + VectorSpotLayer）需用户拍板才回退；⛔ 不静默降级为旧口径。

---

## §10 拍板结果与落码记录（2026-12-21，d005）

- **用户拍板（A~G，原文见 `docs/decisions.md` §2.9）**：A 缺名称字段 → 优先映射首个文本字段（sidecar `nameField`）；无文本字段 → 只读置灰「缺名称字段，块3追加时新增NAME」，不改 SHP/DBF 结构；B 4490 严格判定 + 判定写日志；C 混合/Z·M 可导入查看、只读置灰、不拒绝；D 存量 `files/vector_import` 不自动迁移、旧数据只读；E 同名默认另存 `_2/_3`，弹窗 覆盖/另存/取消，覆盖原子替换；F 采集按钮左下悬浮 + 采集态竖排 5 钮，2a-3 只做菜单/选层不落点；G 不走 SQLite/R-tree，文件扫描 + 内存注册。
- **已落码**（清单与质量门见 `docs/decisions.md` §2.9）：单测 216 文件 / 2110 例 / 0 失败 / 2 skipped；APK `d005/JonyMap-1.0.0-2a3.apk` sha256 `932e9e70…ed5a6c`；模拟器（ttcj_api30）验收：导入 4490 面 → data 六件+sidecar、采集选层可选、只读展示 2 面、手绘 Toast「块3开放」；另存 `_2` / 覆盖原子替换；空层/WGS84/Z·M/缺名称字段四项置灰带原因；重启 `XC_Restore` 恢复 7 层。
- **未做（按拍板）**：写回 SHP/SHX/DBF、改 DBF 结构、SQLite/R-tree、存量迁移、混合几何拒绝导入。
- **未覆盖**：真机本轮未连（模拟器验收）；`t1500` 1500 要素未重导；覆盖后 `MapLayer.id` 保留未做 UI 断言。
