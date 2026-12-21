# 块2a-1 最小变更面与单测清单（新建 = SHP，文件为真相）

> 依据：2026-12-18 R3 拍板（用户 22:58；见 `docs/decisions.md` §2.5）；R4 拍板（用户 23:15；见 `docs/decisions.md` §2.6）定稿。
> 状态：**已落码并关账（2026-12-21）**：`54bc17b`（照片链独立提交）+ `8341357`（2a-1 SHP）+ `2d819ee`（照片回退 `DCIM/JonyMap`）+ 收口提交（矢量组折叠 + 单测 + 文档，见 §13）；落码清单见 §12，证据 `D:/work/tem/JonyMap/d002/`、`d003/`、`d004/`。⚠️ §2.7 的「导入 SHP 不进采集选层」口径已由 decisions §2.8 更正作废。
> 边界：不跨 2a-2 缓存 / 2a-3 SHP 导入 / 块3 编辑 / 2b 大数据 / RTK / ARCore；不改 `namespace` / 包名 / `applicationId`；不引 GDAL 运行时；不复制三项目源码/私有 so、不反编。

---

## §1 口径（R3 拍板摘要）

1. **内部真相 = SHP 文件组**（`.shp/.shx/.dbf/.prj/.cpg`）+ 同目录 **sidecar `<图层>.jony.json`**（字段显示名/字典/图层类型/系统字段映射/坐标系/编码）。**不把 GeoJSON 当新建内部格式**；块1 的 GeoJSON 导出保留为兼容，不删。
2. **SQLite / R-tree 是派生缓存**，放 `cacheDir/layers/` 或私有 db，可重建、坏库回退、删缓存不丢图层（**归 2a-2**；2a-1 不建库，见 §5.2 评估）。
3. 新建空层只支持 **点 / 线 / 面**（混合后置），只建空层不画要素（手绘归块3）。
4. 字段：文本/整数/小数/日期/字典五类 + 布尔可选；系统字段「名称」固定文本、不可删/改类型/改名；保留名 `id/fid/geometry`；新层默认带「名称」；日期 `yyyy-MM-dd`；字典层内静态选项；**DBF 列名 10 字节限制**必须用「DBF 列名 ↔ 显示名」映射，不截断乱码；编码/CPG 与导入链一致。
5. 坐标系只声明不转换：只读 `CGCS2000经纬度 EPSG:4490`；`.prj` 与 sidecar 写声明；内部坐标契约不动；38带不重开、投影/配准另立项。
6. 照片路径：`Documents/JonyMap/photos`（项目路径下），MediaStore 写入/插入保证相册可见；真机验证；若 Android 10 真机不可见则**回退 `DCIM/JonyMap` 并回报拍板，不静默改**；关于页说明同步更新。
7. 真机挂账 4 项（共存 / 旧包可开 / 旧照片不可见 / 真机 Splash 不闪黑）并入 2a 首趟，执行单单列（§10）。

---

## §2 前置只读调研（三项目 + 本仓）

> 只读核对；仅记录**可借鉴项 / 不可用项**，不复制源码、不反编、不引 native。

### 2.1 三项目

| 项目 | 新建图层方式 | SHP 写能力 | 字段模型 | 可借鉴 | 不可用 |
|---|---|---|---|---|---|
| **林地通（MapZone 4.3.40）** | `CreateLayerActivity`：坐标系默认 `4490`、图层类型、字段表（名/类型/长度/字典项目列表）；落私有 **ZDB**（`go.ZDBFeatureClass` 等） | 导出走 **native** `mzShapeIO_ZdbPointerToShape`（`ExportShapeActivity`，五件套 `.cpg/.dbf/.prj/.shp/.shx`）；**无纯 Java/Kotlin writer** | `StructField` + `DataTypes3`（STRING/INTEGER/DOUBLE/DATE/TIME/DICT 等）+ `StructFieldActivity`「字典项目列表」 | 新建对话框字段表形态、字典静态选项、坐标系默认 4490、导出五件套清单 | 私有 ZDB / native `mzShapeIO`；反编代码不复制 |
| **ttcj** | 「新建图层」走模板（`T_LayerTemplate`）+ **GDAL native** `Dataset_CreateLayer` | **有纯 Java 导出 writer**：`DataExport_SHP`（`k/k.java`）、`DataExport_DBF`（`k/b.java`）、`TrackLog_Export_SHP` | 导出字段名 `GB2312` 硬截 11 字节；值 `GB2312` 硬截；`.cpg` 写 `OEM`；LDID=77；SHP 类型 11/13/15 | 纯 Java 二进制布局顺序（头→描述符→终止符→记录）；五件套；DBF 记录删除标记 0x20 | ⛔ 字段名/值按字节硬截（会截断多字节字符）、`.cpg=OEM` 歧义、LDID 固定 77、Z 类型（11/13/15）；新建依赖 GDAL |
| **SurveyOnUCMap** | `MainActivity`「新建图层 / 复制图层结构并创建图层」→ **GDAL/OGR** `CreateDataSource.CreateLayer` + `CreateField`；`org.jeo.ogr.Shapefile` 包装 | 依赖 native OGR/GDAL；**无独立 writer** | OGR `FieldDefn` | 新建/复制结构入口命名与字段定义流程 | 依赖 native GDAL/OGR，本项目不引 GDAL 运行时 |

**结论**：三项目**均无可复用的纯 Kotlin SHP writer**（林地通/UC 靠 native 引擎，ttcj 纯 Java 但截断/CPG 有缺陷）。→ 按 ESRI Shapefile 白皮书自写**最小空层 writer**，并用本仓现有 reader（`ShapefileImporter.probe` / `ShpParser` / `DbfHeader` / `ShpEncodingDetector` / `PrjTransform`）做**回读契约校验**（reader 即规格）。

### 2.2 本仓现状（JonyMap）

| 能力 | 现状 | 复用/改动 |
|---|---|---|
| SHP 读 | 完整：`ShpParser`、`ShpRecordReader`、`ShpPolygonRings`、`ShpBytes`、`ShapefileImporter.probe`（magic/bbox/featureCount/cpg/prj/dbfSchema） | 直接复用做回读校验 |
| DBF 读 | 完整：`DbfHeader`（32B 头 + 32B 描述符）、`DbfSchema`（字段偏移/类型归类/编码降级链/空值语义）、`ShpEncodingDetector`（cpg 权威 → LDID → UTF-8/GBK/IBM437 链） | 编码/列名口径与其对齐 |
| .prj | `PrjTransform`：`GEOGCS` 直通（CGCS2000/WGS84 不转换）、投影才转换、未知抛错 | 写 ESRI WKT，回读走 `GEOGCS` 直通 |
| SHP 写 | **无**（仅块1 的 `GeoJsonLayerExporter` 导出 GeoJSON，保留兼容） | 2a-1 新增最小 writer |
| 图层持久化 | `MapLayerRepositoryImpl`（MapLayerFileCodec，DataStore/私有文件）；`MapLayer.type = SHP` 已存在；`filePath` 可存 `.shp` 路径 | 新层走现有 `onLayersChanged` 持久化，空 features 可存 |
| 采集选层 | `MapCollectRules.editableLayers` 目前只列 `LayerType.GEOJSON` | 2a-1 调整（见 §7 待确认 D） |
| 照片路径 | `SpotPhotoDirectory.ROOT_FOLDER="JonyMap"`，基目录 `Environment.DIRECTORY_DCIM`（约 10 处 `DIRECTORY_DCIM`） | 2a-1 改为单源 `Documents/JonyMap/photos`（§6） |

---

## §3 最小 SHP writer 方案（空层）

### 3.1 目录与文件组

```
/sdcard/JonyMap/data/<安全图层名>/
    <安全图层名>.shp      # 100 B 头，0 记录
    <安全图层名>.shx      # 100 B 头，0 记录
    <安全图层名>.dbf      # 32 B 头 + 32 B×n 字段描述符 + 0x0D + 0x1A
    <安全图层名>.prj      # CGCS2000 经纬度 ESRI WKT
    <安全图层名>.cpg      # UTF-8
    <安全图层名>.jony.json # sidecar（真相的一部分）
```

- 图层基名：`LayerFileNaming.sanitize`（去首尾空白/点号、非法字符 `\ / : * ? " < > |` 与控制字符 → `_`、空名兜底 `layer`）；目录已存在 → `_2`、`_3`…。
- 写入**原子化**：先写 `data/.tmp-<uuid>/`，全部成功后再 `renameTo(data/<base>)`；失败清理临时目录，不留半成品。
- ⛔ 新建**不生成 GeoJSON**、不生成 SQLite/R-tree（2a-2 才做）。

### 3.2 SHP 空层（100 字节头，大端/小端混合）

| 偏移 | 长度 | 内容 | 值（空层） |
|---|---|---|---|
| 0 | 4 | File Code（BE int） | `9994` |
| 4 | 20 | Unused（BE int×5） | `0` |
| 24 | 4 | File Length（BE int，16-bit word 数） | `50`（=100 B / 2） |
| 28 | 4 | Version（LE int） | `1000` |
| 32 | 4 | Shape Type（LE int） | 点 `1` / 线 `3` / 面 `5`（**2D**；Z/M 后置） |
| 36 | 32 | BBox Xmin/Ymin/Xmax/Ymax（LE double×4） | `0.0`（空层无范围） |
| 68 | 32 | Zmin/Zmax/Mmin/Mmax（LE double×4） | `0.0` |

无记录。SHX 同结构：File Length = `50`，Shape Type 同上，无记录（SHX 记录 = 8 B/条：offset BE int + content length BE int，单位 word；空层 0 条）。

> 未来块3 写要素时：记录头 8 B（记录号 BE int 从 1 起 + 内容长度 BE int，单位 word）；内容首 4 B 为 shapeType（LE int）；Point 内容 20 B；PolyLine/Polygon = box(32B)+numParts(LE int)+numPoints(LE int)+parts(LE int×n)+points(LE double×2×m)，Polygon 环顺时针外环/逆时针洞（与 `ShpPolygonRings` 读口径一致）。**2a-1 不写记录**。

### 3.3 DBF（dBase III，空表）

**文件头 32 字节**：

| 偏移 | 长度 | 内容 | 值 |
|---|---|---|---|
| 0 | 1 | Version | `0x03` |
| 1 | 3 | Last Update YY/MM/DD | 写入当天（YY=年-1900） |
| 4 | 4 | Record Count（LE uint32） | `0` |
| 8 | 2 | Header Length（LE uint16） | `32 + 32×n + 1` |
| 10 | 2 | Record Length（LE uint16） | `1 + Σ(字段 length)` |
| 12 | 16 | Reserved | `0` |
| 28 | 1 | Transaction flag | `0x00` |
| 29 | 1 | LDID | `0x00`（编码由 `.cpg` 权威声明 UTF-8） |
| 30 | 2 | Reserved | `0` |

**字段描述符 32 字节 × n**：

| 偏移 | 长度 | 内容 | 规则 |
|---|---|---|---|
| 0 | 11 | Field Name | ASCII，≤10 字节，NUL 填充；**不含中文**（映射见 §4.3） |
| 11 | 1 | Field Type | `C` / `N` / `D` / `L` |
| 12 | 4 | Field Data Address | `0` |
| 16 | 1 | Field Length | 1 字节（C 100 / N 10 或 19 / D 8 / L 1） |
| 17 | 1 | Decimal Count | N 用（整数 0 / 小数 6），其余 0 |
| 18 | 14 | Reserved | `0` |

**结尾**：字段描述符后 `0x0D`；记录区（空层 0 条）；文件末尾 `0x1A`。

**记录布局（块3 用，2a-1 只定规则不写记录）**：
- 每条记录首字节删除标记：`0x20`（空格）= 有效，`0x2A`（`*`）= 删除；之后为定长字段值，顺序 = 字段描述符顺序；无行结束符。
- `C`：左对齐、右侧补 `0x20`；UTF-8 字节数 ≤ length；超长时**只在完整字符边界截断**（不产生半个多字节字符）。
- `N`：右对齐、左侧补 `0x20`；ASCII 数字。
- `D`：8 字节 `YYYYMMDD`；空值 8 个空格。
- `L`：1 字节 `T` / `F` / `?`（空）。
- 空值：`C` = 全空格；`N` = 全空格；`D` = 全空格；`L` = `?`。

### 3.4 字段 → DBF 映射（R3 拍板 3）

| 字段类型 | DBF 类型 | length | decimals | 值 | sidecar 额外 |
|---|---|---|---|---|---|
| 文本 TEXT | `C` | **254（可配 1..254，按字节）** | 0 | UTF-8 字符串；超长拒绝不静默截断 | — |
| 整数 INTEGER | `N` | 10 | 0 | 十进制整数字符串 | — |
| 小数 DECIMAL | `N` | 19 | 6 | 十进制小数（定点 6 位） | — |
| 日期 DATE | `D` | 8 | 0 | `yyyy-MM-dd` ↔ `YYYYMMDD` | — |
| 字典 DICT | `C` | **254（可配 1..254，按字节）** | 0 | 选中项文本（UTF-8）；超长拒绝 | `options: [...]`（层内静态） |
| 布尔 BOOLEAN（可选） | `L` | 1 | 0 | `T`/`F` | — |
| 系统字段「名称」 | `C` | **254** | 0 | 要素名称 | `system: true` |

> R4 拍板 C：TEXT/DICT 默认长度 `C(254)` 或可配置，按字节校验，超长**不静默截断**（`LayerFieldRules.validateValue` 报错含「不自动截断」）；记录长度 `1+Σlength` 与头长度 `32+32n+1` 写前校验 ≤65535。

### 3.5 编码 / CPG 策略

- `.cpg` 写 **`UTF-8`**（ASCII 文本，无 BOM）；DBF 头 LDID = `0x00`。
- 与导入链对齐：`ShpEncodingDetector.detect("UTF-8", 0)` → `cpgAuthoritative=true` → 链 `[UTF-8, GBK, IBM437]`，中文值严格 UTF-8 解码不降级乱码。
- 外部兼容：`.cpg=UTF-8` 为 QGIS/ArcGIS 通用声明；若后续现场要求 GBK，只改 writer 单源常量（`LayerCrs.DBF_ENCODING` + `.cpg` 文本同步），reader 无需改。

### 3.6 .prj（只声明不转换）

写 ESRI WKT（CGCS2000 经纬度，EPSG:4490）：

```
GEOGCS["GCS_China_Geodetic_Coordinate_System_2000",DATUM["D_China_2000",SPHEROID["CGCS2000",6378137.0,298.257222101]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]]
```

- 回读：`PrjTransform` 识别 `GEOGCS` → 直通（不转换）；sidecar `crs: "EPSG:4490"`。
- ⛔ 不写 38 带 / 投影 WKT；不引入坐标转换；不宣称严密转换。

### 3.7 sidecar `<base>.jony.json`（真相的一部分，必写）

```json
{
  "schema": "jony.layer.v1",
  "name": "小班边界",
  "geometryType": "POLYGON",
  "crs": "EPSG:4490",
  "dbfEncoding": "UTF-8",
  "files": ["小班边界.shp", "小班边界.shx", "小班边界.dbf", "小班边界.prj", "小班边界.cpg"],
  "fields": [
    { "displayName": "名称", "dbfName": "NAME", "type": "TEXT", "length": 254, "decimals": 0, "system": true },
    { "displayName": "小班号", "dbfName": "F001", "type": "TEXT", "length": 254, "decimals": 0 },
    { "displayName": "面积", "dbfName": "F002", "type": "DECIMAL", "length": 19, "decimals": 6 },
    { "displayName": "调查日期", "dbfName": "F003", "type": "DATE", "length": 8, "decimals": 0 },
    { "displayName": "地类", "dbfName": "F004", "type": "DICT", "length": 254, "decimals": 0, "options": ["乔木林地", "灌木林地"] }
  ],
  "createdAt": "2026-12-18T23:10:00+08:00",
  "updatedAt": "2026-12-18T23:10:00+08:00"
}
```

- 显示名（中文/长名）只存在 sidecar 与 DBF 记录值；DBF 字段名恒 ASCII ≤10 字节（见 §4.3）。
- `fields` 顺序 = DBF 字段描述符顺序；`system: true` 仅「名称」。
- 解析：未知 `schema` 拒绝；`files` 缺项/与目录不符告警；sidecar 缺失时图层只读展示（不回退猜列名）。

### 3.8 回读校验（writer 自检，落码时写进单测 + 写后自检）

1. `ShapefileImporter.probe(shp)`：`magic=9994`、`featureCount=0`、`shapeType` 与所选几何一致、`cpgEncoding="UTF-8"`、`prjWkt` 非空、`dbfSchema.fields` 与 sidecar `fields` 一一对应（`dbfName/type/length/decimals`）。
2. `ShpParser.parse`：返回空列表不抛错。
3. `DbfHeader.read`：`version=0x03`、`recordCount=0`、`headerLength=32+32n+1`、`recordLength=1+Σlength`。
4. `PrjTransform.create(prjWkt)`：`GEOGCS` 直通。
5. sidecar 解码结果 == 写入模型；文件大小 = 期望字节数（shp 100 / shx 100 / dbf `headerLength+1` / prj 文本 / cpg 5 字节）。

---

## §4 字段规则（与前置纸面一致，落到 DBF/sidecar）

### 4.1 类型与默认字段

- 六类：`TEXT` / `INTEGER` / `DECIMAL` / `DATE` / `DICT` / `BOOLEAN`（布尔可选，默认不出现在选择器）。
- 新层默认字段：`[名称 TEXT system]`；**不强制**用户添加字段。
- 保留名（用户不可用/不可重名）：`名称`、`id`、`fid`、`geometry`（英文大小写不敏感）。
- 校验：去空白后非空；非保留名；层内不重名；不含 `\ / : * ? " < > |` 与控制字符（拒绝并提示）；显示名长度上限 64 字符。
- 字典：层内静态 `options`（非空、去重、每项 ≤ 64 字符，建议 ≤ 50 项）；不建全局字典表。
- 日期：严格 `yyyy-MM-dd`（拒 `2026-02-30`、`2026/01/01`）。
- 变更纪律：已有要素禁改字段类型；改类型/删字段/字典改选项后置；系统字段「名称」不可删/改类型/改名。

### 4.2 图层类型

新建必选 点 / 线 / 面（`FeatureType.POINT/LINE/POLYGON`）；创建后不可改类型；空层类型即已定（B1-8「首要素定类型」废止）。

### 4.3 DBF 列名 ↔ 显示名映射（10 字节硬限制）

- 系统字段：`名称` → `NAME`。
- 用户字段：按声明顺序生成 `F001`、`F002`…（4 位足够；`F999` 后 `G001` 兜底；全 ASCII ≤10 字节）。
- sidecar `fields[].displayName ↔ fields[].dbfName` 为**唯一映射**；⛔ 不把中文显示名直接写 DBF 字段名、不按字节截断。
- 回读/导入（2a-3）时，`dbfName` 反查 `displayName`；无 sidecar 的存量 SHP 走现有导入链（不改）。

---

## §5 目录与数据库

### 5.1 路径契约

| 路径 | 可见性 | 用途 | 2a-1 是否落 |
|---|---|---|---|
| `/sdcard/JonyMap/data/<图层>/` | 外部可见 | SHP 组 + sidecar（真相） | ✅ 新建层写 |
| `/sdcard/JonyMap/export/` | 外部可见 | 导出默认落点 | 仅常量 + 幂等建目录 |
| `context.cacheDir/layers/` | 内部 | 2a-2 索引/R-tree/缩略图 | 仅常量（**不建库**） |
| `context.filesDir/logs/` | 内部 | 运行日志 | 仅常量 |
| `Documents/JonyMap/photos/` | 外部可见 | 照片归档（新） | ✅ §6 |
| `DCIM/JonyMap/` | 外部可见 | 照片回退目录（仅当真机验证不通过时切换） | 常量保留 |

### 5.2 2a-1 是否带最小 SQLite/R-tree 骨架：**不带**（评估结论）

- 2a-1 只建空层（0 要素），无空间对象可索引；图层数量个位数；现有 `MapLayerRepositoryImpl` 已能持久化 `MapLayer`（含 `filePath`），重启可恢复列表。
- 带「最小索引骨架」只会产生半成品 db 文件与双写口径（文件 + db 未收敛），且坏库回退/删缓存重建/外部变更检测都在 2a-2 —— 这正是「只写 db」的风险。
- 2a-2 一次做全：扫 `data/` → SQLite 元数据表 + R-tree → 坏库回退 → 删 `cacheDir/layers` 可重建 → mtime/size 失效重扫。
- 2a-1 仅保证：**删掉 `cacheDir/layers` 不影响新建图层**（因为根本没写 db）。

---

## §6 照片路径（R3 拍板 5；R4 补条 3 已落码）

- 单源改为：`SpotPhotoDirectory`（实际实现）：
  - `RELATIVE_ROOT = "Documents/JonyMap/photos"`（相对公共存储根）；
  - `FALLBACK_RELATIVE_ROOT = "DCIM/JonyMap"`（回退常量，仅常量保留）；
  - `ACTIVE_RELATIVE_ROOT = RELATIVE_ROOT`（**单点开关**：回退只改这一行并回报拍板）；
  - `photoRoot(publicRoot)` = `File(publicRoot, ACTIVE_RELATIVE_ROOT)`（调用方传 `Environment.getExternalStorageDirectory()`）；
  - `mediaRelativePathPrefix()` = `Documents/JonyMap/photos/`；`mediaRelativePath(archiveFolderPath)` 与 `spotPhotoDir(...)` 共用同一套段清洗。
- 写入（API 29+）：MediaStore `Images` insert：`RELATIVE_PATH = "Documents/JonyMap/photos/<layerBase>/<spotId>/"`、`DISPLAY_NAME`、`MIME_TYPE=image/jpeg`；API 28- 走 `File(photoRoot(), ...)`。
- 查询：`relative_path = ?` / `LIKE "Documents/JonyMap/photos/%"` 同步（`GalleryRepositoryImpl.ROOT_RELATIVE_PATH` 由单源派生）；扫描/相册/照片标记/备份根同源。
- 展示：`FolderSelectionDrawer` 路径前缀用 `ACTIVE_RELATIVE_ROOT`；关于页 `about_photo_dir_note` 改为 `Documents/JonyMap/photos`（保留旧版隔离/不迁移说明）。
- **回退纪律**：真机（含 Android 10）验证相册可见性；若不可见或 MediaStore insert 失败 → 仅切换单源常量为 `DCIM/JonyMap`，回报用户拍板，⛔ 不静默改、不双写两处。
- 实际改动文件（18 个，独立 commit `54bc17b`）：
  `SpotPhotoDirectory.kt`、`CameraRepositoryImpl.kt`、`PhotoMarkRepository.kt`、`GalleryRepositoryImpl.kt`、`FolderRepositoryImpl.kt`、`HwbkBackupStore.kt`、`SpotRepositoryImpl.kt`、`AppViewModel.kt`（仅 `disposeArchiveDir`）、`SpotAttributeScreen.kt`、`FolderSelectionDrawer.kt`、`AppNavHost.kt`、`ArchiveLayerPath.kt`、`SpotArchiveNaming.kt`、`AboutScreen.kt` + `strings.xml`；测试 `PhotoStorageRulesTest.kt`（新增）、`ArchiveLayerPathTest.kt`、`SpotPhotoDirectoryTest.kt`。
- 模拟器实证（Android 11，`d002/`）：拍照落 `/sdcard/Documents/JonyMap/photos/直接拍照/JonyMap_2026-12-18-15-43-59-757.jpg`（61,995 B），MediaStore 行 `relative_path=Documents/JonyMap/photos/直接拍照/`；旧 `DCIM/JonyMap/直接拍照/` 仅留 14:14 旧文件未被写入。真机相册可见性仍挂账。

---

## §7 2a-1 最小变更面

### 7.1 新增（core，纯 Kotlin 可单测）

| 文件 | 职责 |
|---|---|
| `core/layer/LayerFieldType.kt` | 六类枚举 + 中文标签 + DBF 类型/长度/小数映射 |
| `core/layer/LayerFieldDef.kt` | `displayName / dbfName / type / length / decimals / options / isSystem` |
| `core/layer/LayerFieldRules.kt` | 默认字段、保留名、显示名校验、字典校验、值校验、`dbfName` 生成（NAME/F001…）、有要素禁改类型 |
| `core/layer/LayerCrs.kt` | 展示串 `CGCS2000经纬度 EPSG:4490`、`EPSG:4490`、ESRI WKT、`DBF_ENCODING="UTF-8"`、`CPG_TEXT="UTF-8"`、`LDID=0x00` |
| `core/layer/LayerFileNaming.kt` | 图层基名清洗、唯一目录名 `_2/_3`、组内文件名 |
| `core/layer/LayerDirectory.kt` | `JonyMap/data`、`JonyMap/export`、`cacheDir/layers`、`filesDir/logs` 路径与幂等创建 |
| `core/layer/LayerSidecar.kt` | `jony.layer.v1` 模型 + JSON 编/解码（`kotlinx.serialization`，不引新库） |
| `core/layer/LayerDraft.kt` | 新建草稿（名称 / 几何类型 / 字段表），UI → writer 的入参 |
| `core/layer/LayerRegistry.kt` | 持久化图层列表 + 扫描结果合并（SHP 以磁盘为准；缺失/半套移除；扫描到的新层追加） |

### 7.2 新增（writer / 存储，java.io 纯函数，JVM 可测）

| 文件 | 职责 |
|---|---|
| `data/writer/shp/ShpEmptyLayerWriter.kt` | 写 100B SHP/SHX 头、DBF 头+描述符+0x0D+0x1A、`.prj`、`.cpg`、sidecar；临时目录 `.tmp-<uuid>` 写 6 件 → 回读自检（`ShapefileImporter.probe`/`ShpParser.parse`/`PrjTransform`/字段逐项）→ 原子改名；失败清理、同名 `_2/_3` |
| `data/layer/ShpLayerStore.kt` | `JonyMap/data/` 最小文件扫描/内存注册（2a-1 无 SQLite/R-tree）：`scan()`/`inspect(dir)`/`create(draft)`/`renameDisplayName`（只改 sidecar）/`deleteLayer`（仅 dataRoot 直接子目录）；完整六件+sidecar 且字段/文件集一致才收；半套不进列表 |

### 7.3 新增（UI）

| 文件 | 职责 |
|---|---|
| `presentation/screen/NewLayerDialog.kt` | 新建对话框：图层名 / 坐标系只读 `CGCS2000经纬度 EPSG:4490` / 类型 点·线·面 单选 / 字段表（显示名、类型、字典选项，+ 行 / 删行；系统「名称」行锁定） |

### 7.4 修改

| 文件 | 改动 |
|---|---|
| `LayerManagerBar.kt` | 「新建」打开 `NewLayerDialog`；回调 `onNewLayer(draft: LayerDraft)`（名称/几何类型/字段表） |
| `LayerManagerBarRules.kt` | 新建校验补 `LayerFieldRules.validateLayerName`（非法字符/保留名）；导出仅对非空 GEOJSON 可用（SHP 导出后置，按钮保持灰） |
| `MapScreen.kt` | 新建：`LayerDirectory.dataRoot/ensureDir(exportRoot)` → `ShpLayerStore.create(draft)` → `onLayersChanged(layers + MapLayer(type=SHP, filePath=<shp>, features=empty))`；失败 Toast 原因；不生成 GeoJSON；采集选层 `onUnavailable` Toast 提示 |
| `AppViewModel.kt` | `loadMapLayers` 扫描 `data/` 合并（`LayerRegistry.merge`，变化时回写持久化）；`renameMapLayer` 对 SHP 只改 sidecar 后 `applyMapLayerRename`；`removeMapLayer` 对 SHP 删本层目录；`disposeArchiveDir` 照片链改单源（照片 commit） |
| `CollectLayerPicker.kt` | 空 SHP 层置灰 + 右侧「空层 · 块3手绘开放」，点击只回调 `onUnavailable(hint)` 不进入采集；可选层 `onPick(layer)`；副标题「只列点 / 线 / 面图层（GeoJSON 与新建 SHP 层）」 |
| `LayerManagerPanel.kt` | 空 SHP 层「图层信息」增行 `状态 = 空层（块3手绘开放）` |
| `MapCollectRules.kt` | 可编辑层 = 兼容 GEOJSON + 新建 SHP 层；`isCollectable`（GEOJSON 恒可 / SHP 非空可选）、`unavailableHint`（空 SHP → `HINT_SHP_EMPTY`） |
| `NewLayerDialog.kt` | 图层名 / 只读坐标系 / 点线面单选 / 字段表（系统「名称」锁定；用户字段：字段名、类型下拉、可配长度（字节）、字典选项）/ 校验与错误文案 |
| `SpotPhotoDirectory.kt` + 照片链（§6，独立 commit） | 路径单源切 `Documents/JonyMap/photos`，回退常量保留 |
| `AboutScreen.kt` + `strings.xml` | `about_photo_dir_note` 改新照片路径（仍注明与旧版隔离、v1 不迁移） |
| `docs/decisions.md` / `docs/文档索引.md` / `docs/目录注册表.md` | 落码后同步记录（§12） |

### 7.5 明确不做（2a-1）

- ⛔ 2a-2：SQLite/R-tree、坏库回退、删缓存重建、外部变更检测（2a-1 只有最小文件扫描/内存注册 + 现有 `map_layers.json` 持久化）。
- ⛔ 2a-3：SHP 直接导入、存量 SHP 字段映射回填。
- ⛔ SHP 导出（多文件打包/目录策略后置）；块1 GeoJSON 导出保留不动。
- ⛔ 块3 手绘/轨迹落要素；混合几何；字段改类型/删除；字典改选项。
- ⛔ 大数据、RTK、ARCore、namespace/包名/`applicationId`。

---

## §8 单测清单（落码时逐条建测试类）

### 8.1 目录 / 命名（`LayerDirectoryTest` / `LayerFileNamingTest`）
- D-01 路径常量：`JonyMap/data`、`JonyMap/export`、`cacheDir/layers`、`filesDir/logs`、`Documents/JonyMap/photos`
- D-02 目录创建幂等；外部存储不可用返回失败不崩
- D-03 图层基名清洗（中文保留、非法字符 `_`、首尾点/空格裁剪、空名兜底 `layer`）
- D-04 唯一目录 `_2/_3`；不覆盖已有图层
- D-05 组内 5 文件名 + sidecar 名一致（同基名）
- D-06 新建后目录内**只有** 6 个文件（无 GeoJSON、无 db）

### 8.2 字段 / 映射（`LayerFieldRulesTest` / `LayerFieldTypeTest`）
- F-01 默认字段 `[名称 TEXT system]`；不强制用户字段
- F-02 保留名 `名称/id/fid/geometry` 拒绝（大小写不敏感）
- F-03 空名/重复名/非法字符/超长拒绝
- F-04 类型 → DBF：TEXT→C(254,0)、INTEGER→N(10,0)、DECIMAL→N(19,6)、DATE→D(8,0)、DICT→C(254,0)、BOOLEAN→L(1,0)（R4 拍板 C：TEXT/DICT 默认 254）
- F-05 字典选项：空/重复/超长拒绝；值必须在选项内
- F-06 日期严格 `yyyy-MM-dd`（拒 `2026-02-30`、`2026/1/1`）
- F-07 INTEGER/DECIMAL/TEXT/BOOLEAN 值校验
- F-08 `dbfName` 生成：系统→`NAME`；用户→`F001`… 顺序稳定；全 ASCII ≤10 字节；不重复
- F-09 显示名中文不进入 `dbfName`（映射只在 sidecar）
- F-10 系统字段不可删/不可改类型/不可改名
- F-11 有要素禁改类型；空层可加字段；有要素字段表只读
- F-12 记录长度公式 `1 + Σlength`（含六类型混合）
- F-13 超长不静默截断：TEXT/DICT 按字节校验超长拒绝（文案含「不自动截断」）；`truncateUtf8AtCharBoundary` 仅显式确认 API 按字符边界截断（UTF-8 中文不产生半个字符）
- F-14 记录删除标记常量：有效 `0x20` / 删除 `0x2A`
- F-15 记录值编码：C 左对齐空格补 / N 右对齐空格补 / D `YYYYMMDD` / L `T/F/?`
- F-16 `LayerFieldDef` 顺序与 sidecar/DBF 描述符顺序一致

### 8.3 sidecar（`LayerSidecarTest`）
- S-01 编/解码往返（六类型 + 字典 + system）字段顺序与内容一致
- S-02 `schema != jony.layer.v1` 拒绝
- S-03 `dbfName ↔ displayName` 映射唯一
- S-04 `crs="EPSG:4490"`、`dbfEncoding="UTF-8"`、`files` 5 项
- S-05 缺字段/未知字段容错策略（未知忽略并保留？按实现定，测试钉住）
- S-06 中文图层名/中文显示名往返不乱码

### 8.4 SHP/DBF writer + 回读（`ShpEmptyLayerWriterTest`）
- W-01 SHP 头 100 B：magic 9994（BE）、file length 50（BE）、version 1000（LE）、shapeType 1/3/5（LE）
- W-02 SHP bbox/Z/M 全 0；文件大小恒 100 B
- W-03 SHX 头 100 B：file length 50、shapeType 同 SHP；文件大小恒 100 B
- W-04 DBF 头：version 0x03、recordCount 0、headerLength=32+32n+1、recordLength=1+Σ
- W-05 DBF 字段描述符：name 11 B NUL 填充、type、length、decimals、终止符 0x0D、EOF 0x1A
- W-06 DBF 文件大小 = headerLength + 1
- W-07 列名：名称→`NAME`、用户→`F001…`；≤10 B ASCII
- W-08 `.prj` 内容 = CGCS2000 ESRI WKT；`PrjTransform` 解析为 GEOGCS 直通
- W-09 `.cpg` 内容 = `UTF-8`（无 BOM）；`ShpEncodingDetector.detect("UTF-8",0)` 判 cpg 权威且链首 UTF-8
- W-10 全量写入 → 6 文件齐；再 `ShapefileImporter.probe`：featureCount=0、shapeType、fields 与 sidecar 一致
- W-11 `ShpParser.parse` 读空 SHP 返回空列表不抛
- W-12 `DbfHeader.read` 读回字段数/名/类型/长度/小数与 sidecar 一致
- W-13 `DbfSchema.read` 读回 recordCount=0、recordLength 自洽
- W-14 点/线/面三类型各写一遍均通过 W-10~W-13
- W-15 写入失败（目录不可写/模拟 IO 异常）→ 不留下半成品临时目录，返回错误
- W-16 同名层 `_2` 写入不覆盖首层文件
- W-17 外部工具（python `struct` 校验脚本，tem 证据）解析生成文件头一致（模拟器验收用）
- W-18 新建流程不产生 GeoJSON/db（与 D-06 呼应）

### 8.5 照片路径（`PhotoStorageRulesTest` / 既有测试更新）
- P-01 `RELATIVE_ROOT = "Documents/JonyMap/photos"`；回退常量 = `"DCIM/JonyMap"`
- P-02 `spotPhotoDir` 以 `Documents/JonyMap/photos` 为根推导 `<layerBase>/<spotId>`
- P-03 MediaStore relative_path 生成 = `Documents/JonyMap/photos/...`（含尾斜杠）
- P-04 查询 LIKE 前缀同源（不再出现 `DCIM/JonyMap` 硬编码）
- P-05 关于页文案 `about_photo_dir_note` 指向新路径（含隔离/不迁移说明）
- P-06 回退开关：切换常量后所有派生路径/查询同源变化（单点）
- P-07 既有 `ArchiveLayerPathTest`/`SpotPhotoDirectoryTest`/`PhotoMarkScannerTest` 更新后全绿
- P-08 全仓 grep：`DIRECTORY_DCIM` 仅出现在回退常量/旧版说明处（门禁）

### 8.6 回归
- 全量 `testDebugUnitTest`（基线 1993 例）保持 0 失败；块1 GeoJSON 导出/回读、AR/相机 CSV 33 列零改动。
- **实际落码（R4 后）**：210 文件 / **2066 例** / 0 失败 / 0 错误 / 2 skipped（基线 1993 + 73）；新增 9 个测试类：`LayerFieldRulesTest`、`LayerCrsTest`、`LayerFileNamingTest`、`LayerDirectoryTest`、`LayerSidecarTest`、`LayerRegistryTest`、`ShpEmptyLayerWriterTest`（W-01~W-18 含 W-15 注入失败清理 / W-15b 非法草稿不落盘 / W-16 `_2` 不覆盖 / W-17 时间戳）、`ShpLayerStoreTest`（S-01~S-11 含半套/坏 sidecar/旧 schema/坏 prj 兜底/字段不一致/越界删除）、`PhotoStorageRulesTest`（P-01~P-08）；更新 `MapCollectRulesTest`（C-01/C-09）、`LayerManagerBarRulesTest`（L-07）、`ArchiveLayerPathTest`、`SpotPhotoDirectoryTest`。证据 `d002/unit_test_summary.txt`。

---

## §9 落码顺序（确认后执行）

1. core：`LayerFieldType/Def/Rules`、`LayerCrs`、`LayerFileNaming`、`LayerDirectory`、`LayerSidecar` + 单测。
2. writer：`ShpEmptyLayerWriter` + 单测（含回读）。
3. UI：`NewLayerDialog`、`LayerManagerBar`/`LayerManagerBarRules`、`MapScreen` 新建落盘。
4. 照片路径切换（§6）+ 关于页文案 + 相关测试。
5. 全量单测 → `assembleRelease` → 签名 → SHA-256 → dex 抽查 → 模拟器新建点/线/面（拉文件到 PC 用 python 校验）→ commit/push → LOCAL=REMOTE 核对。
6. 证据落 `D:/work/tem/JonyMap/d002/`（先占号，再建目录）；真机挂账 4 项 + 相册可见性写进 2a 首趟执行单。

---

## §10 真机挂账（并入 2a 首趟执行单）

1. 与旧包 0.8.13 共存；2. 旧包可开；3. 相册 UI 旧照片不可见；4. 真机 Splash 不闪黑；5. **新增**：`Documents/JonyMap/photos` 拍照后系统相册可见（Android 10 真机若不通过 → 回退 `DCIM/JonyMap` 并回报拍板）；6. 文件管理器可见 `JonyMap/data/<图层>/` 六件。

---

## §11 R4 拍板（2026-12-18，已定稿；原待确认点作废）

- **A（目录形态）**：同意成组目录 `JonyMap/data/<sanitized图层名+唯一后缀>/<base>.{shp,shx,dbf,prj,cpg}` + `<base>.jony.json`；目录名创建后固定，改名**只改 sidecar 显示名**不迁移；非法字符/Windows 保留名/同名 `_2/_3` 由 `LayerFileNaming` 处理。
- **B（DBF 列名）**：同意统一 `NAME` + `F001…`，显示名全进 sidecar；v1 不做 ASCII 直通；字段名 ≤10 字节 / 字段数 ≤255 / 总记录长度 ≤65535 写前校验。
- **C（编码与长度）**：同意 `UTF-8` + `.cpg=UTF-8` + LDID `0x00`；**TEXT/DICT 默认长度改 `C(254)` 或可配置**，按字节校验，超长不静默截断；校验 DBF 总记录长度。
- **D（采集选层）**：2a-1 采集选层兼容 GEOJSON + 新建 SHP 层；空 SHP 层可见并标注「空层 · 块3手绘开放」（置灰 + 点击提示），非空可选，不假可用。
- **补条 1**：空 SHP 层必须被现有导入 probe / 图层管理 / 采集选层 / 扫描 data/ 容忍，0 要素不消失，补单测。
- **补条 2**：2a-1 不做 SQLite/R-tree，但要有最小文件扫描/内存注册（`ShpLayerStore` + `LayerRegistry`），新建后立即出现、重启扫描出现；2a-2 再升级缓存。
- **补条 3**：照片链改 `Documents/JonyMap/photos` + MediaStore 插入 + 回退 `DCIM/JonyMap`，单源 `SpotPhotoDirectory`；**独立提交/单测，不混 SHP writer**；真机验相册可见，不可见回退并回报。
- **补条 4**：`.prj` 写 CGCS2000 WKT 供外部；sidecar `crs=EPSG:4490` 为权威；`PrjTransform` 不识别时 sidecar 兜底，不静默当 WGS84，补单测。
- **补条 5**：临时目录写完原子改名；半套文件不进列表；失败清理。

---

## §12 落码清单（R4 执行结果，证据 `D:/work/tem/JonyMap/d002/`）

| 项 | 结果 |
|---|---|
| 照片链独立 commit | `54bc17b`（18 文件；`SpotPhotoDirectory` 单源 + 照片链 13 main + strings + 3 test；`AppViewModel` 仅 `disposeArchiveDir`） |
| 2a-1 代码 commit | `8341357`（29 文件；core/layer 9 新 + `ShpEmptyLayerWriter` + `ShpLayerStore` + `NewLayerDialog` + UI/规则改动 + 8 新测试 + 2 更新测试） |
| 全量单测 | 210 文件 / 2066 例 / 0 失败 / 0 错误 / 2 skipped（`unit_test_summary.txt`） |
| Release 构建 | `assembleRelease` 成功；`zipalign -f -p 4` + `apksigner`（cert SHA-256 `2eec4ccb…8efb6`） |
| APK | `d002/JonyMap-1.0.0-block2a1.apk` 16,064,052 B sha256 `cac4f8d35ea4db67ab90ff7a005aedbe28c875f5beaa66ecd645724117f7eed5` |
| 包信息 | `aapt2 dump badging`：`com.jony.map` / versionCode 1 / versionName 1.0.0 / label `JonyMap` |
| dex 抽查 | `ShpEmptyLayerWriter`/`ShpLayerStore`/`LayerSidecar`/`LayerFieldRules`/`LayerFileNaming`/`LayerCrs`/`LayerRegistry`/`LayerDraft`/`NewLayerDialog`/`jony.layer.v1`/`Documents/JonyMap/photos`/`DCIM/JonyMap`/`EPSG:4490`/`CGCS2000`/`GCS_China_Geodetic_Coordinate_System_2000`/`空层 · 块3手绘开放`/`新建空矢量图层` 全 HIT；`JONY外业相机` 0 残留；`F001` 为运行时拼接（`F%03d`）dex 无字面量属预期（`dex_check.txt`） |
| 模拟器验收（ttcj_api30 / Android 11） | 新建面层 `xiaoban`（字段 xiaobanhao TEXT 254 + dilei DICT 254 options）→ 六件落盘；`verify_shp_files.py` 41 项全 PASS（`w17_python_check.txt`）；重启仍在；删 `map_layers.json` 重启由扫描重建（`map_layers_after_scan.json`）；图层信息「状态=空层（块3手绘开放）」；改名 `xiaoban→xiaoban_ren` 只改 sidecar（目录仍 `xiaoban/`，`updatedAt` 变）；采集选层空 SHP 置灰 + Toast「空层 · 块3手绘开放」不进入采集；关于页新路径文案命中；拍照落 `Documents/JonyMap/photos/直接拍照/` 且 MediaStore 行可见 |
| 模拟器未覆盖（转真机趟） | SAF 列表项点击在本模拟器无响应 → 导入 `t1500.shp` 的非空 SHP 可选性未走 UI 实测（由 `MapCollectRulesTest` C-09 覆盖）；真机相册可见性；六件文件管理器可见；共存/旧包可开/真机 Splash |
| 执行单 | `d002/执行单_块2a-1.md`（含真机挂账） |
| 远端 | commit + push 后 `git rev-parse HEAD` == `git ls-remote origin refs/heads/main`（见 `d002/remote_check.txt`） |

---

## §13 2a-1 收口（2026-12-21，用户拍板 2；见 `docs/decisions.md` §2.8）

- **新增改动**：JonyMap 图层管理「矢量和影像」组支持点击标题/箭头折叠展开——新增纯规则 `LayerPanelRules.GroupExpansion`（`toggle`/`isExpanded`/`rowsVisible`）与 `vectorGroupCount`；`LayerManagerPanel` 用 `rememberSaveable(listSaver)` 保状态，组内行（矢量层/任务包/在线影像/空态）整体 `AnimatedVisibility`；**只做展开/折叠，不改图层列表/顺序/计数/数据逻辑**；照片标记层组同一套状态（原 `photoExpanded` 迁移，行为不变）。
- **单测**：`LayerPanelRulesTest` 新增 6 例（默认展开 / 矢量折叠只影响本组 / 可逆 / 照片折叠不影响矢量 / 两组互不覆盖 / 计数与折叠无关）；全量单测 2067 + 6 = **2073 例 / 0 失败 / 0 错误 / 2 skipped**（证据 `D:/work/tem/JonyMap/d004/`，以实跑日志为准）。
- **同批文档**：decisions §2.8（照片统一 `DCIM/JonyMap`、旧仓状态、导入 SHP 口径更正、采集按钮 UI、分块与约束）；目录注册表 d004；文档索引新增 2a-3 / 2a-2 纸面并改 2a-1 状态。
- **口径更正**：§2.7 的「导入 SHP 不进采集选层 / 仅 `VectorSpotLayer`」作废；导入 SHP 应进采集选层（见 `docs/块2a-3_..._纸面方案.md`，待确认不落码）。
- **关账**：2a-1 关账；后续 2a-3 纸面待确认，2a-2 纸面并行（`docs/块2a-2_..._纸面方案.md`，不落码）。
- **收口 commit / APK**：见 `D:/work/tem/JonyMap/d004/remote_check.txt` 与 `report_2a1_close.md`。
