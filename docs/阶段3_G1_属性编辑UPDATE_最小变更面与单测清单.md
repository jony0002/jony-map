# 阶段 3 G1 属性编辑（UPDATE）— 最小变更面与单测清单（纸面）

> 状态：**已关账（d021 落码验收 + d022 收口，2026-12-25）**：包 1.1.3(5)，quality gate 254 suites / 2399 例 / 0 失败，LYA-AL00 真机 + 模拟器 Medium_Phone_API_36 冒烟通过；残留授权清理已执行；G1-06 改名提示真机/模拟器 UI dump 均命中（无需补）；**未覆盖字段类型（DICT 选项 Radio / DATE / INTEGER / DECIMAL / BOOLEAN / rev CAS 并发）如实记「单测覆盖、真机待抽验」，下趟连机抽验 DATE 或 DICT/INTEGER 其一**（decisions §2.45/§2.46）。以下原文为 12-25 12:52 用户拍板范围：
> 只改现有要素属性值，不增删字段/不改几何/不做批量；校验沿用 `LayerFieldRules`（类型/字典/必填/日期 yyyy-MM-dd/
> UTF-8 字节长度拒绝不截断）；写 `c_<field_id>`；事务内 `rev:<layerId>` CAS + audit UPDATE（记 field/jonyid，不存大 diff）
> + 写后回读自检 + 失败回滚；主库层只读/混合/Z·M/非 4490 不可编；改 NAME 不影响 JONYID/照片键；`photo_ref` 仍不启用；
> 入口先做选中要素 → 属性面板 → 单字段改/保存，不顺手做属性表/规则批量/字段增删。UI 集中打磨留阶段收口。
>
> 行号锚点：main `275714b`（1.1.2(4) 后），2026-12-25 实读。

---

## 0. 范围与不做

### 0.1 范围内（逐条写死）

| # | 项 | 落点 |
|---|---|---|
| 1 | 单字段改值：按 `fieldId` 写 `feat_<lid>.c_<fieldId>` + `updated_at`，一次保存 = 一个事务 | §2.1 / §2.4 |
| 2 | 校验复用 `LayerFieldRules`：类型（TEXT/INTEGER/DECIMAL/DATE/DICT/BOOLEAN）、字典选项、必填、日期严格 `yyyy-MM-dd`、UTF-8 字节长度**拒绝不截断** | §2.2 |
| 3 | 事务内：写前 `rev:<layerId>` CAS 比对；`meta[rev]+=1`；`audit` 记 `op=UPDATE`（field/jonyid/fid/rev，不存大 diff）；写后回读自检；任一步失败整体回滚 | §2.4 |
| 4 | 主库层 只读 / 混合（MIXED）/ Z·M / 非 4490 → **不可编**（复用 `MapCollectRules.mainDbBlockReason`），属性页仍可看、无编辑入口 + 顶部只读原因 | §2.5 |
| 5 | 改 `NAME`（nameField）不影响 JONYID 与照片键：`spotId` 仍 `JONY<n>`，照片目录键不变；卡片业务名/`rawSpotId` 随值刷新 | §2.5 |
| 6 | `photo_ref` 仍不启用；schema 保持 v1（不增列、不改 DDL） | §2.4 / §4.3 |
| 7 | 入口：选中要素 → 底栏「属性」→ 图斑属性页 → 属性 tab → 点字段行 → 单字段编辑框 → 保存 | §2.5 |
| 8 | 只做主库层；SHP/DBF、KML、GeoJSON、任务包属性**保持只读** | §0.2 |

### 0.2 不做（写死，防蔓延）

- 不增删字段、不改字段类型/长度/字典定义（G2 字段管理）；
- 不改几何、不动 `minx/maxx/miny/maxy`（G4 几何编辑）；
- 不做批量改值、不做多要素属性表/排序/搜索/筛选、不做撤销栈（G5）；
- 不做规则引擎批量校验（G6）；
- 不启用 `photo_ref`（G7）；不迁移/不改写旧 F 号照片目录；
- 不做 SHP/DBF 属性写回（SHP 层属性页保持现状只读）；
- 不写 `map_layers.json`（主库层不落盘，既有纪律）；
- 不新增独立页面（只改 `SpotAttributeScreen` + 一个编辑对话框）；不做字段级历史快照；
- 不做 UI 集中打磨（留阶段收口）。

---

## 1. 现状锚点（只读盘点，main `275714b`）

### 1.1 数据层

| 文件 | 锚点 |
|---|---|
| `data/store/MainDbApi.kt` | 接口 10；`findFeatureByJonyId` 48；`deleteFeatureByJonyId` 55；`FieldDefRow` 96-105（fieldId/name/alias/type/length/required/defaultValue/ord，**无 dictId**）；`FeatureRow` 127-132（`attrs: Map<Long, String?>` = field_id→值）；`AuditEntry` 136-145；`AuditDetailPolicy.MAX_BYTES=4KB` 152、`clamp` 155-170 |
| `data/store/MainDbSchema.kt` | `SCHEMA_VERSION=1` 12；`field_def.dict_id` 41；`dict(dict_id, layer_id, code, label, ord)` 45-52（UNIQUE(dict_id, code)）；`featureTableDdl` 109-130（列 `c_<field_id>` 111、`minx..maxy` 117-120、`updated_at` 122）；`sqlTypeOf` 136-140（INTEGER→INTEGER，REAL/DOUBLE/FLOAT→REAL，其余 TEXT） |
| `data/store/ProjectDb.kt` | `setMeta` 81-86（`INSERT OR REPLACE`，A10 兼容）；`listFieldDefs` 175-192（SQL 未选 dict_id）；`insertFeatureBatch` 194-229（值一律 `bindString` 219）；`queryViewport` 237-266（attrs 走 `typedValue` 262）；`findFeatureByJonyId` 268-278（attrs 走 `typedValue` 275）；`deleteFeatureByJonyId` 280-291（`compileStatement().executeUpdateDelete()`）；`insertAudit` 313-322；`beginTransaction/endTransaction` 371-376；`typedValue` 389-395（INTEGER→Long、FLOAT→Double） |
| `data/store/MainDbFeatureEditor.kt` | 类 36-41；`Outcome` 43-51（Appended/Deleted/Rejected）；`append` 60-148；`delete` 154-220；CAS 91-98 / 161-168（文案「图层已被其他操作修改（rev=$curRev，内存=$expectRev），请刷新后重试」）；事务 103-136 / 172-212；audit detail 118-131 / 189-207；回读自检 137-147 / 213-218；`OP_APPEND/OP_DELETE` 241-242 |
| `core/geometry/EditGeometry.kt` | `EditGeometryCode` 21-40：`FIELD_INVALID` 30、`NOT_COLLECTABLE` 29、`NOT_FOUND` 36、`CONCURRENT_MODIFIED` 39、`IO_ERROR` 33（G1 全部复用，不改枚举） |

### 1.2 可编边界与层元数据

- `core/MapCollectRules.kt`：`HINT_MAINDB_NOT_4490/UNSUPPORTED_GEOM/ZM` 57-59；`mainDbBlockReason(geomType, srid)` 72-79（srid≠4490 → 非 4490；`MIXED` → 混合；以 `Z`/`M`/`ZM` 结尾 → Z·M；其余非 `POINT/LINE/POLYGON` → 混合/不支持）。
- `domain/model/MainDbLayerMeta.kt` 21-37：`layerId/geomType/srid/nameField/featureCount/collectable/blockReason/rev`；`layerKey` 33（`maindb:<layerId>`）；`revMetaKey` 36（`rev:<layerId>`）。
- `data/store/MainDbBridge.kt`：`loadMainDbLayers` 383-407；`loadMainDbLayer` 415-432（写后单层重读，稳定 id 替换）；`buildMapLayer` 441-486（attrs 键 = 字段名 452-454；`name = nameField 值 ?: JONY<n>` 455-456）；`readLayer` 488-503。

### 1.3 字段规则（`core/layer/`）

- `LayerFieldRules.kt`：`validateValue(field, value)` 280-328 —— **空串/null 直接返回 null（允许）** 281；TEXT 仅查 UTF-8 字节 `284-289`；DICT 字节 + `value in field.options` `290-299`；INTEGER 正则/位数/`toLongOrNull` `300-308`；DECIMAL 正则/小数位/总长 `309-318`；DATE `isValidIsoDate` `319-321`；BOOLEAN `T/F/true/false` `322-326`；`isValidIsoDate` 331-344；`utf8ByteLength` 255；`truncateUtf8AtCharBoundary` 261-277（仅显式确认用，写入不截断）。
- `LayerFieldDef.kt`：`displayName/dbfName/type/length/decimals/options/system`；`LayerFieldType.kt` 17-30（TEXT/INTEGER/DECIMAL/DATE/DICT/BOOLEAN；`fromName` 40-41）。
- **现状缺口（G1 要补）**：
  1. `validateValue` 不查 `required`（必填为空目前放行）；
  2. `FieldDefRow` 不带 `dictId`，`listFieldDefs` 未读 `field_def.dict_id`；
  3. `dict` 表无任何读写 API（`FieldDefRow` 也无 options 来源）；
  4. `ProjectDb.findFeatureByJonyId/queryViewport` 的 attrs 用 `typedValue` 再 `as String?` → 遇 INTEGER/REAL 列会 ClassCastException（现网字段全是 `type="TEXT"`（`ShpImporter.kt:89`），未暴露；G1 顺带收口，见 §2.3）。

### 1.4 界面 / 编排

| 文件 | 锚点 |
|---|---|
| `presentation/screen/SpotAttributeScreen.kt` | 签名 71-88（只读：`onLoadAttributes` 81-82）；属性加载 `LaunchedEffect` 125-134；`TabRow` 192-203；内容分派 205-208；`AttributeTable` 215-262（LazyColumn 两列行**不可点**） |
| `presentation/navigation/AppNavHost.kt` | 831-833 `attrAllowLegacy`（主库层 true）；834-841 `attrRawSpotId`；842-856 `SpotAttributeScreen(...)`（850 `onLoadAttributes = appViewModel::readVectorAttributes`） |
| `presentation/screen/MapScreen.kt` | 2427-2428 `hasAttributeLayer`（主库层凭 `attrMapLayer.features.isNotEmpty()` 成立）；2446-2478 底栏「属性」动作 → 2475 `onOpenSpotAttributes(sel.packName, sel.spotId, idx)` |
| `presentation/viewmodel/AppViewModel.kt` | `readVectorAttributes` 1357-1399+（非 SHP 分支 1362-1383：`mapLayers` + `extendedData` 合成「名称/图斑 ID 字段/属性行」）；`appendFeatureToMainDb` 3646-3729（Editor 构造 3663-3667、写后重读 3696-3713）；`deleteFeatureFromMainDb` 3734-3799；`jonyidOf` 3802-3805；`appVersionName` 3807-3809；`vectorWorkMutex` 串行写回 |
| 测试资产 | `testsupport/FakeMainDb.kt` 16-166（内存库 + 快照回滚；`failNextInsert/failNextDelete` 注入；**无 update**）；样板 `MainDbFeatureEditorTest.kt`、`Phase2WriteBackRefreshTest.kt`；源码钉 `Phase2SourcePinTest.kt`（238 行读 `SpotAttributeScreen.kt`） |

---

## 2. 设计（编号 G1-Dxx，对应 §6 待拍项）

### 2.1 更新语义（G1-D01）

- 一律按 **`fieldId`（Long）** 定位列 `c_<fieldId>`，不按字段名拼列（防注入/名重复）；调用前先确认 `fieldId ∈ listFieldDefs(layerId)`。
- 值归一：输入 `raw` 先 `trimEnd()`？——**统一建议**（待拍 G1-01）：判空用 `raw.trim().isEmpty()` → 视为「清空」写 NULL；非空**原样写**（不自动 trim 内容，避免静默改用户输入）。
- 只动 `c_<fieldId>`、`updated_at`；`fid/jonyid/geom/minx..maxy/created_at` 恒不动。`trg_<lid>_u`（rtree AFTER UPDATE 触发器，`ProjectDb.kt:125-130`）会在每次属性 UPDATE 时删/插同 bbox 一行（幂等、无害，代价 1 次 rtree 替换；**不改触发器**）。

### 2.2 校验规则（G1-D02）：只调 `LayerFieldRules`，不写第二份实现

新增纯函数对象 `core/layer/MainDbAttrRules.kt`（**不改 `LayerFieldRules` 本体**，SHP/DBF 既有调用与测试零波及）：

```kotlin
object MainDbAttrRules {
    /** 主库 field_def 行 → LayerFieldRules 的字段模型（type 映射 + 长度 + 必填 + DICT 选项）。 */
    fun toLayerFieldDef(row: FieldDefRow, dictLabels: List<String>?): LayerFieldDef?
    //   type = LayerFieldType.fromName(row.type) ?: return null（未知类型 → 不可编）
    //   length = row.length ?: type.defaultLength；decimals = type.defaultDecimals
    //   displayName = row.name；options = if (type == DICT) dictLabels.orEmpty() else emptyList()

    /** 单字段编辑校验：null = 通过；非 null = 可直接展示的文案（LayerFieldRules 原文或必填文案）。 */
    fun validateEdit(field: LayerFieldDef, raw: String?, required: Boolean): String?
    //   1) raw.trim().isEmpty()：required → "「${field.displayName.trim()}」为必填，不能为空"；否则 null（允许清空）
    //   2) 否则 → LayerFieldRules.validateValue(field, raw)（类型/字典/日期/UTF-8 字节长度，原样透传）

    /** 不可编原因（字段级）：null = 可编。 */
    fun fieldReadOnlyReason(row: FieldDefRow, layerEditable: Boolean, layerReason: String?): String?
    //   layerEditable == false → layerReason ?: "只读"
    //   type 未识别 → "字段类型不受支持（只读）"
    //   DICT 且 dict 选项为空 → "字典选项缺失（只读）"
    //   否则 null

    /** 回读比较用的规范值（写什么、读回来什么算一致）。 */
    fun canonical(field: LayerFieldDef, value: String?): String?
    //   TEXT/DICT/DATE/BOOLEAN：value?.takeIf { it.isNotEmpty() }
    //   INTEGER：value?.toLongOrNull()?.toString()
    //   DECIMAL：BigDecimal(value).stripTrailingZeros().toPlainString()（"12.30"≡"12.3"；"12"≡"12.0"）
    //   null/"" 一律归一为 null
}
```

口径要点：
- **必填空拒绝、非必填空通过（写 NULL）**；`required` 取 `field_def.required`；
- **UTF-8 字节长度拒绝不截断**（`validateValue` TEXT/DICT 原文「超过 N 字节（当前 M 字节），不自动截断」）；
- **日期严格 `yyyy-MM-dd`**（`isValidIsoDate`，拒 2026-02-30 / 2026-2-3 / 2026/01/01）；
- **DICT**：选项 = `dict` 表里 `dict_id = field_def.dict_id` 的行（按 `ord` 排序）取 **label**（待拍 G1-02）；`dict_id` 空或无条目 → 该字段不可编（不瞎放行）；
- ⚠️ **dict 多选项（d026 拍板：待改 schema；未修前如实记）**：schema v1 `dict` 表 `dict_id INTEGER PRIMARY KEY` 是**单列主键**（`UNIQUE(dict_id, code)` 冗余）→ 同一 `dict_id` 只能存 1 行、**一个字典仅单选项**；**真实库多选项 DICT 不支持**（`listDict(dictId)` 只返回 1 条），当前**多选项仅 FakeMainDb 单测覆盖**（真机/模拟器只验了单选项）。待改 PK 为 `(dict_id, code)` 或 `id + UNIQUE(dict_id, code)`（需 `SCHEMA_VERSION` 升级/迁移 + 补多选项真机/模拟器验证）；d026 批次未改；
- 校验错误码统一 `EditGeometryCode.FIELD_INVALID`，文案 = `LayerFieldRules` 原文透传给 UI（不二次包装）。

### 2.3 类型绑定与回读（G1-D03）

- **写**（`ProjectDb.updateFeatureAttr`）：`UPDATE feat_<lid> SET c_<fid>=?, updated_at=? WHERE jonyid=?`，用 `compileStatement` + `executeUpdateDelete() > 0`（同 `deleteFeatureByJonyId` 280-291 写法，A10 SQLite 3.22 兼容：无 PRAGMA / UPSERT / RETURNING）。
  - 绑定按 `MainDbSchema.sqlTypeOf(field.type)`：TEXT/DICT/DATE/BOOLEAN → `bindString`；INTEGER → `bindLong(canonical.toLong())`；**DECIMAL → 列类型 TEXT（`sqlTypeOf` 仅把 `INTEGER→INTEGER`、`REAL/DOUBLE/FLOAT→REAL`，DECIMAL 落入 `else→TEXT`）→ `bindString(canonical)`**（存规范十进制字符串如 `12.75`）；清空 → `bindNull`。
  - ✅ **d026 修正（2026-12-26 拍板：以现实现为准、不改 schema）**：原纸面「REAL（DECIMAL）→ bindDouble」有误（d025 模拟器 G1 未覆盖字段补证发现，原记录见 decisions §2.49）——`feat_*` 的 DECIMAL 列实际为 TEXT、`updateFeatureAttr` 走 `bindString`，读回 `getString` 相同。证据：`tem/d025/emu_g1/EVIDENCE_G1_TYPES.md`（`g1_db_check.txt`：`c_13 TEXT`、值 `12.75`）。DECIMAL 列改 REAL 需 schema 升级，本轮不做。
- **读**（顺带收口潜在缺陷）：`findFeatureByJonyId` 275 与 `queryViewport` 262 的 attrs 值改 `c.isNull(i) ? null : c.getString(i)`（SQLite `getString` 对 INTEGER/REAL 也返回十进制文本）。影响：TEXT 字段逐位不变；INTEGER/REAL 字段从「`typedValue`→Long/Double 再 `as String?` 会崩」变「正常字符串」；`buildMapLayer` 的 `?: ""` 展示不变。
- **回读自检**：保存后 `findFeatureByJonyId(layerId, jonyid)` 必命中，且 `canonical(field, stored.attrs[fieldId]) == canonical(field, expected)`（expected = 写入规范值），不等 → `IO_ERROR "更新后回读自检失败（字段值不一致）"`（**不静默成功**）。
- **已有测试影响**：`ProjectDbPragmaSourceTest`（新 SQL 无 PRAGMA）、`ProjectDbSqlCompatSourceTest`（无新语法）需保持全绿；无既有测试断言 `typedValue` 细节（已核：仅源码钉）。

### 2.4 事务内编排（G1-D04）：`MainDbFeatureEditor.updateField`

```kotlin
fun updateField(layerId: Long, expectRev: Long, jonyid: Long, fieldId: Long, rawValue: String?): Outcome
```

| 步 | 动作 | 失败返回 |
|---|---|---|
| 1 | `db.listLayers().firstOrNull{layerId}` | `Rejected(NOT_COLLECTABLE, "主库图层不存在（只读）")` |
| 2 | `MapCollectRules.mainDbBlockReason(layer.geomType, layer.srid)` | `Rejected(NOT_COLLECTABLE, reason)`（只读/混合/Z·M/非 4490 不可编） |
| 3 | `defs = listFieldDefs(layerId)`；`row = defs.firstOrNull{fieldId}` | `Rejected(FIELD_INVALID, "字段不存在")` |
| 4 | `field = toLayerFieldDef(row, dict)`；`fieldReadOnlyReason(...)` | `Rejected(FIELD_INVALID, 原因)`（如「字典选项缺失（只读）」） |
| 5 | `validateEdit(field, rawValue, row.required)` | `Rejected(FIELD_INVALID, 文案)`（**零写入**） |
| 6 | `curRev = getMeta(revMetaKey(layerId)) ?: 0`；`curRev != expectRev` | `Rejected(CONCURRENT_MODIFIED, 同 append 文案)`（**零写入**，事务外判，与 append/delete 同口径） |
| 7 | `beginTransaction()` → `row2 = findFeatureByJonyId(layerId, jonyid)`（null → `end(false)` + `Rejected(NOT_FOUND, "要素不存在（JONY$jonyid 可能已被删除）")`）→ `updateFeatureAttr(layerId, jonyid, fieldId, typedValueOrNull, ts)`（false/异常 → `end(false)` + `Rejected(NOT_FOUND / IO_ERROR)`）→ `setMeta(revKey, curRev+1)` → `insertAudit(AuditEntry(ts, op="UPDATE", layerId, fid=row2.fid, jonyid, detail, appVersion, device))` → `endTransaction(true)` | `catch → end(false) → Rejected(IO_ERROR, "写入失败：…")`（特征/属性/rev/audit 全回滚） |
| 8 | 回读自检（§2.3） | `Rejected(IO_ERROR, …)` |
| 9 | `Outcome.Updated(jonyid, fieldId, fieldName = row.name, newValue = canonical)` | — |

- **audit detail**（≤4KB，`AuditDetailPolicy.clamp` 兜底）：`{"jonyid":<n>,"fid":<f>,"field":"<row.name>","fieldId":<id>,"rev":<curRev+1>,"source":"attr-edit"}`；**不存新旧值大 diff**（待拍 G1-04：是否附短新值）。`fid` 也可只放列字段（AuditEntry.fid 已有列）——建议 detail 仍带 jonyid/field/fieldId/rev，fid 走列。
- 常量：`OP_UPDATE = "UPDATE"`；`Outcome` 新增 `data class Updated(val jonyid: Long, val fieldId: Long, val fieldName: String, val newValue: String?)`（不改既有子类字段；`AppViewModel` 两个既有 `when` 需补分支——落码时编译会强制，见 §4.4 影响清单）。
- 事务失败注入可测：`FakeMainDb.failNextUpdate`（新开关）→ 回滚断言。

### 2.5 读取模型与界面入口（G1-D05）

新增 `domain/model/MainDbAttrEditModel.kt`：

```kotlin
data class MainDbAttrField(
    val fieldId: Long, val name: String, val typeLabel: String,
    val value: String?, val required: Boolean,
    val options: List<String>,          // DICT 非空；其余 empty
    val editable: Boolean, val readOnlyReason: String?,
)
data class MainDbAttrEditModel(
    val layerName: String, val layerId: Long, val jonyid: Long, val rev: Long,
    val nameField: String?, val nameValue: String?,
    val editable: Boolean, val blockReason: String?,   // true 时 blockReason = "只读：..." 前缀
    val fields: List<MainDbAttrField>,
)
```

- `AppViewModel.loadMainDbAttrModel(layerName: String, spotId: String): MainDbAttrEditModel?`（IO + `vectorWorkMutex`；`openMainDb` → `findLayerByName` → `listFieldDefs` + `dict` → `findFeatureByJonyId(jonyidOf(spotId))` → `rev`；`editable = mainDbBlockReason == null`；逐字段 `fieldReadOnlyReason`）。只读，不写库；日志 `XC_Append: 主库属性模型加载 layer=.. jonyid=.. fields=.. editable=..`。
- `AppViewModel.saveMainDbAttrField(layerName, spotId, expectRev, fieldId, rawValue, onDone: (saved: Boolean, error: String?) -> Unit)`：
  - 注入 `MainDbFeatureEditor(db, appVersionName(), Build.MODEL)`（同 3663-3667）；
  - 成功：`loadMainDbLayer(layerName)` 单层重读 → `updateMapLayers` 替换同 id（**采集态 `collectTargetId` 不丢**，同 3696-3713 模式）；若 `fieldId` 命中 `nameField` 且当前 `selectedSpot` 是该 `spotId` → 更新 `selectedSpot.rawSpotId` 并 `settingsRepository.saveSelectedSpot`（**`spotId` 保持 `JONY<n>` 不变**）；日志 `主库属性更新成功 layer=.. jonyid=.. field=.. value=.. rev=..`；
  - 失败：日志 `主库属性更新失败 layer=.. code=.. reason=..`；`onDone(false, error.message)`；内存/选中态不动。
- `SpotAttributeScreen` 新增可选参数（默认值保证**非主库层逐位不变**）：
  - `isMainDbLayer: Boolean = false`、
  - `onLoadMainDbAttr: (suspend (layerName: String, spotId: String) -> MainDbAttrEditModel?)? = null`、
  - `onSaveMainDbAttr: ((layerName: String, spotId: String, expectRev: Long, fieldId: Long, raw: String?, onDone: (Boolean, String?) -> Unit) -> Unit)? = null`。
- 界面行为（只动属性 tab，照片 tab/拍照/浏览照片零改动）：
  - `isMainDbLayer && model != null`：属性 tab 用 `model` 渲染——顶部一行 `JONYID`（`JONY<n>`）+ 如 `editable=false` 显示 `只读：<blockReason>`；字段行 = 全字段两列（字段名 + 值，值空显示 `—`）；`editable && field.editable` 的行可点 → `AlertDialog`：
    - 标题 = 字段名；输入 = `OutlinedTextField`（DATE 提示 `yyyy-MM-dd`）；DICT → 单选列表（`field.options`）；BOOLEAN → `T/F` 单选；必填字段置提示「必填，不能为空」；
    - 按钮「保存」/「取消」；保存 → `onSaveMainDbAttr(...)`：`onDone(true, null)` → 关框 + `refreshTick++` → `LaunchedEffect` 重读 `onLoadMainDbAttr`（拿到新 rev，二次保存不误触 CAS 拒）；`onDone(false, err)` → 框内红字显示 `err`、不关框；
    - 成功后 Toast/提示「已保存」（待拍 G1-07）。
  - `editable=false` 或字段 `editable=false`：不给可点入口；只读原因在顶部（或行尾小字）。
  - 非主库层（`isMainDbLayer=false`）：`LaunchedEffect` 与 `AttributeTable` 原样（**源码钉**：不得删除/改写 `onLoadAttributes` 路径）。
  - 注意：`allowLegacyPhotoKeys` 已表示"主库层"，但语义是照片键，不复用它当可编判据；新增显式 `isMainDbLayer`。
- `AppNavHost`：`SpotAttributeScreen(...)` 增传 `isMainDbLayer = attrLayer?.type == LayerType.MAIN_DB`、`onLoadMainDbAttr = appViewModel::loadMainDbAttrModel`、`onSaveMainDbAttr = appViewModel::saveMainDbAttrField`。
- 主库属性 tab 数据源二选一（待拍 G1-05）：甲 = 换用 `MainDbAttrEditModel`（JONYID 行 + 字段原值；`名称` 空值显示 `—`）；乙 = 保留 `readVectorAttributes` 合成表，仅对可编字段行挂编辑。**建议甲**（单一来源，避免"显示值"与"编辑值"两处不一致）。

### 2.6 不改的东西（摘要）

- `LayerFieldRules` 本体、`MapCollectRules.mainDbBlockReason`、`EditGeometryCode` 枚举、`MainDbSchema`、`MapSpotKey`/`JONY<n>` 键、照片目录键与旧 F 只读合并、`photo_ref`、SHP 三写回器、导出器、`LayerRegistry`。

---

## 3. 数据层接口扩展汇总

| 类别 | 文件 | 新增 / 修改 |
|---|---|---|
| 接口 | `data/store/MainDbApi.kt` | +`updateFeatureAttr(layerId, jonyid, fieldId, value: String?, updatedAt: String): Boolean`；+`listDict(dictId: Long): List<DictEntryRow>`（或 `listDictForLayer(layerId)`）；+`data class DictEntryRow(dictId, code, label, ord)`；`FieldDefRow` +`dictId: Long? = null`（默认值兼容全部既有构造点） |
| 真实现 | `data/store/ProjectDb.kt` | 实现 3 处：`updateFeatureAttr`（`compileStatement` UPDATE + `executeUpdateDelete()>0`）、`listDict`（`SELECT dict_id,code,label,ord FROM dict WHERE dict_id=? ORDER BY ord`）、`listFieldDefs` SQL 补 `dict_id` 列；`findFeatureByJonyId`/`queryViewport` attrs 改 `c.getString` / null 判定 |
| 假实现 | `testsupport/FakeMainDb.kt` | 实现 3 处 + `updateCalls`/`failNextUpdate` 注入；`updateFeatureAttr` 需 **替换整条 `FeatureRow`（copy attrs）**，不能原地改 map（否则事务快照回滚失效）；`dicts` 存储 + `registerDict` 辅助 |
| 规则 | `core/layer/MainDbAttrRules.kt`（**新增**） | `toLayerFieldDef` / `validateEdit` / `fieldReadOnlyReason` / `canonical` + 文案常量 |
| 模型 | `domain/model/MainDbAttrEditModel.kt`（**新增**） | `MainDbAttrField` / `MainDbAttrEditModel`（内存态，不落盘） |
| 编排 | `data/store/MainDbFeatureEditor.kt` | +`updateField(...)`、`Outcome.Updated`、`OP_UPDATE="UPDATE"`；不动 append/delete |
| 视图模型 | `presentation/viewmodel/AppViewModel.kt` | +`loadMainDbAttrModel`、+`saveMainDbAttrField`；既有两处 `when(outcome)` 补 `Updated` 分支（编译强制）；日志走 `XC_Append` |
| 界面 | `presentation/screen/SpotAttributeScreen.kt` | +3 可选参数；主库分支渲染 + 编辑对话框 + 只读条；旧 `AttributeTable` 路径保留 |
| 导航 | `presentation/navigation/AppNavHost.kt` | `SpotAttributeScreen` 调用处传 `isMainDbLayer` 与新回调（842-856 区域） |

---

## 4. 最小变更面（新增 / 修改 / 不动）

### 4.1 新增（2 主代码 + 3 测试，另 1 测试文件增补）

| # | 文件 | 量级 | 说明 |
|---|---|---|---|
| 1 | `core/layer/MainDbAttrRules.kt` | ~120 行 | §2.2 |
| 2 | `domain/model/MainDbAttrEditModel.kt` | ~40 行 | §2.5 |
| 3 | `test/.../core/layer/MainDbAttrRulesTest.kt` | ~160 行 | T-G1-01~14 |
| 4 | `test/.../data/store/MainDbFeatureEditorUpdateTest.kt` | ~220 行 | T-G1-15~28 |
| 5 | `test/.../presentation/screen/MainDbAttrEditSourceTest.kt` | ~80 行 | T-G1-35~38 源码钉 |
| 6 | `FakeMainDb.kt` 增补 | ~40 行 | 三方法 + 注入 |

### 4.2 修改（7 主代码 + 2 既有测试）

| # | 文件 | 改点 | 风险 / 缓解 |
|---|---|---|---|
| 1 | `MainDbApi.kt` | +2 方法 + `DictEntryRow` + `FieldDefRow.dictId` | 接口扩 → 仅 `ProjectDb`/`FakeMainDb` 两实现须补（编译强制） |
| 2 | `ProjectDb.kt` | 3 处实现 + attrs 读 `getString` | **PRAGMA 纪律不破**（`ProjectDbPragmaSourceTest`）；无新 SQL 语法（`ProjectDbSqlCompatSourceTest`）；attrs 读改影响全主库读路径（TEXT 列逐位不变，单测钉） |
| 3 | `FakeMainDb.kt` | 3 处 + 注入 | 快照回滚必须真实生效（copy attrs） |
| 4 | `MainDbFeatureEditor.kt` | +`updateField`/`Updated`/`OP_UPDATE` | `Outcome` 新增子类 → 既有 `when` 必须补分支（编译强制，§4.4） |
| 5 | `AppViewModel.kt` | +2 方法 + 2 处 `when` 分支 + 重读替换/`rawSpotId` 更新 | 写后刷新按 id 替换（同 3696-3713），采集态不丢；**rev 刷新**（见 §4.4） |
| 6 | `SpotAttributeScreen.kt` | +3 参数 + 主库渲染 + 编辑框 | 非主库层默认分支逐位不变（源码钉）；`Phase2SourcePinTest:238` 复核 |
| 7 | `AppNavHost.kt` | 传参 | 纯接线 |

### 4.3 不动（白名单）

`LayerFieldRules.kt`（不改本体）、`LayerFieldType.kt`、`LayerFieldDef.kt`、`MapCollectRules.kt`（只调 `mainDbBlockReason`）、`EditGeometry.kt`（枚举不改）、`MainDbSchema.kt`（**schema 仍 v1，DDL 零改动**）、`MainDbExporter.kt`、`MainDbBridge.kt`（读取/写后重读复用既有 `loadMainDbLayer`）、`SeqAllocator.kt`、`WkbCodec.kt`、`ShpLayerAppender/Deleter/Importer`、`ManageAccessGuide`、`StoragePolicy`、`MapSpotKey`、`PhotoLegacyKeyResolver`、`ArchivePathResolver`、`SpotPhotoDirectory`、`MapScreen.kt`（属性按钮/导航已通，零改动）、`LayerRegistry`、`photo_ref` 表、旧仓 0.8.16 / RTK / ARCore。

### 4.4 **影响清单**（落码前必须逐条拍板/知会）

| # | 影响对象 | 变化 | 处置 |
|---|---|---|---|
| I-1 | 主库层属性 tab 展示 | 数据源从 `readVectorAttributes` 合成表（「名称/图斑 ID 字段/属性行」）→ `MainDbAttrEditModel`（JONYID 行 + 字段原值；`名称` 空值显示 `—`；SHP/KML 路径不变） | **待拍 G1-05**（甲建议）；`readVectorAttributes` 本体不动，SHP/KML 仍用 |
| I-2 | `ProjectDb` 读 attrs（`findFeatureByJonyId` 275 / `queryViewport` 262） | `typedValue` → `c.getString`：INTEGER/REAL 列从「潜在 ClassCastException」变「正常字符串」；TEXT 列逐位不变；主库层 `MapLayer.features.extendedData` 值仍 String | 单测钉；回归既有 `MainDbBridgeIdentityTest`/`Phase2SourcePinTest` |
| I-3 | `MainDbFeatureEditor.Outcome` | 新增 `Updated` 子类 → `AppViewModel` 里两处 `when(outcome)`（append/delete 调用处）必须补分支，否则编译失败 | 落码时编译强制；补分支不得改变既有行为 |
| I-4 | `rev:<layerId>` | 每次属性更新 rev+1 → 内存 `mainDbMeta.rev` 变旧；不刷新就再追加/删除/保存会 CAS 拒（「图层已被其他操作修改」） | 保存成功必走 `loadMainDbLayer` 单层重读（同 id 替换）；属性页保存后重读模型（新 rev）；单测 T-G1-31/T-G1-33 |
| I-5 | **改 NAME 对旧 F 号照片目录只读合并的影响** | 旧 F 目录合并键 = `rawSpotId`（`AppNavHost` 834-841 → `PhotoLegacyKeyResolver.listPhotos(..., rawSpotId, allowLegacyPhotoKeys)`）；改 NAME 后 `rawSpotId` 变新值 → **旧 F 目录不再被合并展示**（`JONY<n>` 目录与照片键本身不受影响） | **待拍 G1-06**（甲 接受并写明 / 乙 用 audit 历史保留 legacy 键）；推荐甲（最小变更、不迁移不双写），但必须在属性页保存 NAME 时提示或文档明示 |
| I-6 | audit 新增 `op=UPDATE` | 导出 db 会出现 UPDATE 行；既有按 op 统计/阅读的脚本若只认 APPEND/DELETE 需知会 | 文档/注册表写明；审计回读（d018 A4 等）不受影响 |
| I-7 | `FieldDefRow` 加 `dictId` | 所有 `FieldDefRow(...)` 构造点（`ShpImporter.kt:86`、`ProjectDb.kt:181`、测试）默认值兼容，不改调用 | 编译自检 |
| I-8 | `dict` 表读取 | 纯读，不写；schema 不变；`dict` 目前全空 → 任何 `type="DICT"` 字段会被判「字典选项缺失（只读）」 | 待拍 G1-02；不因空字典放行 |
| I-9 | 写耗时 | 每次保存 = 1 事务（UPDATE + meta + audit）+ 回读 + 单层重读（`queryViewport` 上限 5000）→ 与追加同量级（追加实测 55ms 量级） | 复用 `vectorWorkMutex` 串行；不新开并发路径 |
| I-10 | A10 / SQLite 3.22 | 新增 SQL 仅 `UPDATE … WHERE jonyid=?` 与 `SELECT … FROM dict WHERE dict_id=?`；`setMeta` 仍 `INSERT OR REPLACE`；无 UPSERT/RETURNING/PRAGMA | `ProjectDbSqlCompatSourceTest`/`ProjectDbPragmaSourceTest` 全绿；A10 真机/固定模拟器复核 |
| I-11 | `Phase2SourcePinTest:238` 读 `SpotAttributeScreen.kt` | 该测试可能断言属性页结构/只读文案 | 落码时读原文核对，必要时按新语义补例（不改旧断言含义） |
| I-12 | 导出（db/shp/kml） | 不解析 UPDATE；导出取当前值 → 改后的属性随导出体现（预期） | 无需改导出器 |
| I-13 | `map_layers.json` | 主库层仍不落盘；属性页保存不触发任何 layer 持久化 | 既有 `MainDbLayerPersistSourceTest` 回归 |
| I-14 | 照片 / 照片标记 / 相册 | 键仍是 `JONY<n>`；不写 `photo_ref`；旧 F 合并见 I-5 | 单测钉 `spotId` 不变；A7 场景回归 |

---

## 5. 单测清单（JVM，FakeMainDb；编号 T-G1-xx；基线 251 suites / 2354 例 → 预计 +32~40）

### 5.1 规则（T-G1-01 ~ 14）

| 编号 | 用例 | 断言 |
|---|---|---|
| T-G1-01 | `validateEdit` 非必填空值 | `""` / `"  "` / null → 通过（写 NULL 语义） |
| T-G1-02 | `validateEdit` 必填空值 | 返回「「xx」为必填，不能为空」 |
| T-G1-03 | TEXT UTF-8 字节边界 | 254 ASCII 通过；"中"×85（255B）拒绝（文案含「不自动截断」）；255B 不截断（值不被改短） |
| T-G1-04 | DICT 选项 | 值 ∈ options 通过；不在 → 「不在字典选项中」；超字节拒 |
| T-G1-05 | INTEGER | `"12"`/`"-3"` 通过；`"1.2"`/`"abc"` 拒；位数超 length 拒；溢出 Long 拒 |
| T-G1-06 | DECIMAL | 小数位 > decimals 拒；总长 > length 拒；负数通过 |
| T-G1-07 | DATE | `2026-02-28` 过；`2026-02-30`/`2026-2-3`/`2026/01/01`/`20260228` 拒 |
| T-G1-08 | BOOLEAN | `T`/`F`/`true`/`false` 过；`X`/`1` 拒 |
| T-G1-09 | `toLayerFieldDef` | type/length/required 映射；length=null 取默认；未知 type → null |
| T-G1-10 | `toLayerFieldDef` DICT | options = dict labels 按 ord；空 → 空列表 |
| T-G1-11 | `fieldReadOnlyReason` | 层不可编 → blockReason；未知类型 → 「字段类型不受支持（只读）」；DICT 无选项 → 「字典选项缺失（只读）」；可编 → null |
| T-G1-12 | `canonical` | `"12.30"`≡`"12.3"`；`"12"`≡`"12.0"`；`"007"`↔`"7"`；`""`≡null；TEXT 原样 |
| T-G1-13 | 空值归一 | 必填+空 → 拒（不进入写库）；非必填+空 → `typedValue=null` |
| T-G1-14 | 校验只调 `LayerFieldRules` | 源码钉：`MainDbAttrRules` 内 `validateValue(`/`isValidIsoDate` 调用存在且**不复制**正则（如不出现第二份 `\d{4}-\d{2}-\d{2}`） |

### 5.2 编排（T-G1-15 ~ 28，`MainDbFeatureEditorUpdateTest`）

| 编号 | 用例 | 断言 |
|---|---|---|
| T-G1-15 | 正常改 TEXT 字段 | attrs 变新值；`updated_at`=ts；`created_at/geom/fid/jonyid/minx..maxy` 不变；count 不变；`rev` 0→1；audit 1 条 op=UPDATE 含 field/fieldId/jonyid/fid/rev |
| T-G1-16 | 改 NAME（nameField） | `jonyid` 不变；只写 `c_<nameFieldId>`；其它字段原值不变 |
| T-G1-17 | 清空非必填字段 | 写 NULL（attrs 值为 null）；回读自检通过 |
| T-G1-18 | 清空必填字段 | Rejected(FIELD_INVALID)；attrs/rev/audit 零变化 |
| T-G1-19 | 校验失败（超长/日期错/整数非法） | Rejected(FIELD_INVALID) + 原文案；零写入、rev 不变、无 audit |
| T-G1-20 | 只读层/混合/Z·M/非 4490 | 四种 `Rejected(NOT_COLLECTABLE, 对应 HINT_* 文案)`；零写入 |
| T-G1-21 | 字段不存在（fieldId 不在 defs） | Rejected(FIELD_INVALID, "字段不存在") |
| T-G1-22 | jonyid 不存在 | Rejected(NOT_FOUND)；事务 rollback；无 audit |
| T-G1-23 | CAS：expectRev≠库内 rev | Rejected(CONCURRENT_MODIFIED)；零写入；rev 不变 |
| T-G1-24 | 事务中途失败（`failNextUpdate`） | Rejected(IO_ERROR)；attrs/updated_at/rev/audit 全回滚（快照一致）；rollback 计数 +1 |
| T-G1-25 | 写入影响 0 行（Fake 模拟 update 返回 false） | Rejected(NOT_FOUND/IO_ERROR 约定)；rev 不变、无 audit |
| T-G1-26 | 回读自检失败注入（Fake 写入但不落 attrs） | Rejected(IO_ERROR, "更新后回读自检失败…")；不静默成功 |
| T-G1-27 | 连续两次更新 | rev 1→2；audit 两条；attrs 为第二次值；第二次 expectRev=1 通过、expectRev=0 拒 |
| T-G1-28 | 更新后 append/delete | 新 append 得新 rev（2→3）且 CAS 用 2 通过；seq 不受 UPDATE 影响（`max_used` 不变） |

### 5.3 写后刷新 / 选中联动（T-G1-29 ~ 34）

| 编号 | 用例 | 断言 |
|---|---|---|
| T-G1-29 | `saveMainDbAttrField` 成功 → 单层重读同 id 替换 | `mapLayers` 长度不变、`id=="maindb:<layerId>"` 不变；采集态 `collectTargetId` 仍命中（不踢出） |
| T-G1-30 | 选中态不变 | `selectedSpot.spotId` 仍 `JONY<n>`、`rawSpotId` 随 NAME 更新；`settingsRepository.saveSelectedSpot` 被调（持久化） |
| T-G1-31 | 保存后 rev 刷新 | 刷新后 `mainDbMeta.rev` = 库内 rev；再次保存用新 rev 通过（不误触 CAS） |
| T-G1-32 | 改非 NAME 字段 | `rawSpotId` 不变；选区/照片键不变 |
| T-G1-33 | 属性模型读取 | `loadMainDbAttrModel`：字段顺序=ord；值=原值；`editable=false` 时带 blockReason；`rev` 与库一致 |
| T-G1-34 | 改 NAME 后旧 F 目录合并键（按 G1-06 拍板写死断言） | 按甲：`rawSpotId` 变后旧 F 目录不再合并且 `JONY<n>` 目录仍显示；按乙：旧 rawSpotId 仍作为 legacy 键传入 |

### 5.4 界面源码钉（T-G1-35 ~ 38，`MainDbAttrEditSourceTest`）

| 编号 | 用例 | 断言 |
|---|---|---|
| T-G1-35 | 只读路径不删 | `SpotAttributeScreen.kt` 仍含 `onLoadAttributes` 调用与 `AttributeTable(`；新增参数默认 `null/false` |
| T-G1-36 | 保存判据 | 保存回调调用处传 `expectRev`（来自模型）且 `isMainDbLayer && model.editable && field.editable` 才渲染入口 |
| T-G1-37 | 只读原因上屏 | `blockReason` 文案渲染存在（`只读` 前缀）；不可编字段行无 `clickable` |
| T-G1-38 | 无 `photo_ref` 写入 | 全仓 grep：G1 新文件/改动不出现 `INSERT INTO photo_ref` / `photo_ref` 写入语句 |

### 5.5 回归与纪律钉（T-G1-39 ~ 44）

| 编号 | 用例 | 断言 |
|---|---|---|
| T-G1-39 | schema 不变 | `SCHEMA_VERSION==1`；`FIXED_DDL` 无改动（`MainDbSchemaTest` 既有断言全绿） |
| T-G1-40 | PRAGMA 纪律 | `ProjectDbPragmaSourceTest` 3 例全绿；新 SQL 无 PRAGMA |
| T-G1-41 | A10 SQL 兼容 | `ProjectDbSqlCompatSourceTest` 全绿；`updateFeatureAttr` 源码只出现普通 `UPDATE`（无 `ON CONFLICT`/`RETURNING`） |
| T-G1-42 | SHP 链路零改动 | `ShpLayerAppenderTest`/`ShpLayerDeleterTest`/`ShpRecordEncoderTest` 全绿；SHP 层属性页仍只读（`isMainDbLayer=false`） |
| T-G1-43 | 主库层不写 `map_layers.json` | `MainDbLayerPersistSourceTest`/`LayerRegistryTest` P-01/P-02 全绿 |
| T-G1-44 | 全量基线 | 251 suites/2354 例 + 新增 ≈ 32~40 例 → 0 失败 0 错误（2 skipped 保持） |

---

## 6. 待拍项（逐项给建议；**不默认填**）

| 编号 | 待拍 | 选项 | 建议 |
|---|---|---|---|
| **G1-01** | 输入归一 | 甲 判空用 trim、非空原样写 / 乙 非空也 trim 后写 | **甲**（不静默改用户输入；空判定一致） |
| **G1-02** | DICT 选项来源与值语义 | 甲 选项=dict 表 `label`（按 ord），值存 label / 乙 选项=code、值存 code / 丙 DICT 字段本期只读 | **甲**（与 `LayerFieldRules.options:List<String>` 语义一致；`dict_id` 空或无条目 → 不可编，绝不空选项放行） |
| **G1-03** | 新增必填规则放哪 | 甲 新 `MainDbAttrRules.validateEdit`（不改 `LayerFieldRules.validateValue`） / 乙 给 `validateValue` 加 `required` 参数 | **甲**（零波及 SHP/DBF 编码与既有单测）——本文档默认甲 |
| **G1-04** | audit detail 记不记新值 | 甲 只记 jonyid/fid/field/fieldId/rev/source / 乙 短值（≤64B）记 `"value"`，超长不记 | **甲**（「不存大 diff」；值可查库） |
| **G1-05** | 主库层属性 tab 数据源 | 甲 换 `MainDbAttrEditModel`（JONYID 行 + 字段原值） / 乙 保留合成表只挂编辑入口 | **甲**（单一来源；展示变化已列 I-1） |
| **G1-06** | 改 NAME 后旧 F 号目录合并键 | 甲 接受 `rawSpotId` 变 → 旧 F 目录不再合并（JONY 键不变） / 乙 用 audit 历史保留 legacy 键 / 丙 另存 legacy 键列（=schema 变更，出界） | **甲**（最小变更、不迁移不双写；影响已列 I-5，落码时在属性页改名时加一句提示） |
| **G1-07** | 保存后页面行为 | 甲 留属性页 + 重读模型 + 提示「已保存」 / 乙 保存即返回地图 | **甲**（不打断连续改字段；返回仍走左上角） |
| **G1-08** | 只读层入口形态 | 甲 不给编辑入口（行不可点）+ 顶部「只读：原因」 / 乙 入口置灰点提示 | **甲**（少一次无效交互） |

---

## 7. 验收口径（落码后）

1. **质量门**：全量单测（约 2390 例）0 失败/0 错误；`assembleDebug` + `assembleRelease`；正式签名 APK（非 `-aligned`）；sha256/证书留档；`LOCAL=REMOTE 0 0`。
2. **固定模拟器 `Medium_Phone_API_36`（不新建 AVD）**：`phase2_a10.db`（md5 `588e3031…957f2`）推 `default.db` → 开主库开关重启 → 点 `p2a10_fb` 要素 → 属性页：改 `NAME`（业务名）→ 保存 → 卡片业务名更新、`spotId` 仍 `JONY1`、属性页/库副本 `c_<nameId>` 新值、`rev` +1、audit `UPDATE`；`seq` 不变、`feat` 行数不变；再改 DATE 错格式/超长文本（>length 字节）/必填清空 → 拒 + `LayerFieldRules` 原文案；改 `p2a10_mixed`/`p2a10_4326`/`p2a10_zm` 层 → 无编辑入口 + 只读原因；杀进程重启恢复（属性为新值）；库副本 `integrity_check ok`、无侧车、`map_layers.json` 无 MAIN_DB、`photo_ref` 空；导出 db 含 UPDATE 行。
3. **真机 LYA-AL00（A10/API29，若连机）**：冒烟同一路径（`UPDATE` 普通 SQL 在 SQLite 3.22 正常；`setMeta` 仍走 `INSERT OR REPLACE`）。
4. **证据**：落 `d0xx/REPORT.md` + `真机/emu_evidence/{screens,dump,db_after}`；日志摘录（`XC_Append: 主库属性模型加载/主库属性更新成功/失败`）。

---

## 8. 风险与回滚

| 风险 | 缓解 |
|---|---|
| `Outcome` 新子类影响既有 `when` | 编译强制补分支；补分支仅处理 `Updated`（既有分支不动）；T-G1 全量回归 |
| attrs 读改 `getString` 影响主库读路径 | TEXT 列逐位不变；INTEGER/REAL 列本来会崩、现正常；`MainDbBridgeIdentityTest` 回归 + T-G1 单测钉 |
| 属性保存后 rev 变旧 → 后续写被 CAS 拒 | 保存成功必 `loadMainDbLayer` 重读 + 属性页重读模型（T-G1-31/33）；CAS 策略本身不改 |
| 改 NAME 破坏旧 F 目录只读合并 | I-5 / G1-06 明示；JONY 键、照片目录、`photo_ref` 均不受影响；落码时属性页给提示 |
| `dict` 表无数据 → DICT 字段不可编 | 如实标「字典选项缺失（只读）」，不空选项放行 |
| 事务/回读失败静默成功 | `MainDbFeatureEditor` 既有纪律：异常回滚 + 回读自检；T-G1-24/26 注入 |
| A10 SQL 兼容 | 只普通 UPDATE/SELECT；`ProjectDbSqlCompatSourceTest`、`ProjectDbPragmaSourceTest` 全绿；真机/模拟器冒烟 |

**回滚**：无 schema 变更（`SCHEMA_VERSION=1` 不变）；回滚 = 回退 commit；已写入的属性值与 `audit op=UPDATE` 对旧包向前兼容（旧包读 `c_<fid>` 照旧、不解析 UPDATE）；`jonyid/seq/geom/照片键` 全不受影响。

---

## 9. 挂账与前后置

- **前置**：无（独立落码）。D-A10-03（旧探针夹具口径）与 G1 无耦合，保持挂账。
- **后置（仍在 Phase 3 队列，本纸面不做）**：G2 字段管理（增删字段/schema v2）、G3 图层管理（删层/重命名）、G4 几何编辑、G5 批量修改/撤销、G6 规则校验、G7 `photo_ref`、G8 视口增量 + 2D LOD、G9 `backup_log`、G10 导入导出收口；UI 集中打磨留阶段收口。
- **不相关挂账**：PLR-AL30 残留（用户自清）；`p2a12_valid2`（下趟连机顺手清，见 `decisions.md` §2.44）；API36 CANTOPEN；AR O-15。
- **文档同步**：落码后 `decisions.md` 追加（拍板+落码+证据）；`目录注册表.md` 占批次号；`文档索引.md` 本文件状态行更新。
