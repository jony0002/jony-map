# 决策日志 + 待裁定池（JonyMap）

> **状态口径（2026-12-22 治理拍板 §2.17 生效）**：每条决策具五态之一——**Proposed**（待拍，只进文末「待裁定池」）/ **Accepted**（已拍板）/ **Superseded**（被取代，旧条不改、新条写明取代对象）/ **Deprecated**（不再适用无替代）/ **Rejected**（明确否掉，记「不做」列）。**本口径生效前已关账条目一律视同 Accepted，不在旧条上补标。** 完整定义见 `docs/项目治理与追溯说明.md` §2；块级追溯链见 `docs/追溯表.md`。
> **fork 注**：JonyMap 基线 = jony-field-camera 0.8.13(73) / `9653af7`（docs 封板提交），2026-12-18 R58 分叉 / R59 修订；**本仓账本 R 号独立，从 R1 起**；引用旧项目决策写 `旧:Rxx`（旧账本只读副本 `docs/inherited/旧项目_decisions_R1-R59.md`）。
> 格式：表格 6 列：**编号 | 裁定 | 理由/触发 | 落档/证据 | 不做 | 下一步**。`不做` 记被否掉的选项与原因。

| 编号 | 裁定 | 理由/触发 | 落档/证据 | 不做 | 下一步 |
|---|---|---|---|---|---|
| **R1：分叉执行 + 块1 拍板落定——复制 `D:\work\JonyMap`（576 文件 5.0MB）、applicationId=`com.jony.map`、显示名 `JonyMap`、版本 1.0.0(1)、相册目录隔离 `DCIM/JonyMap`、新账本 R1 起；块1 剩余拍板全部落定（待拍-A/UQ-04/07/09/10/B1-6~B1-10）** | **12-18 20:58 用户确认（承旧:R58/R59）**：分叉与块1 修订认可；执行口径 ① 按方案复制到 `D:\work\JonyMap`，首 commit + 封板 tag `v0.8.13-camera-final`（注代码基线 9653af7），新库构建/单测基线通过后再报；② F-10 显示名=`JonyMap`；③ 共享相册 `DCIM/JONY外业相机` 新项目改 `DCIM/JonyMap` 隔离（MediaStore relative_path/LIKE 同步），不宜扩则记已知风险 v1 不改；④ namespace 暂留，块1 不改包名/import；⑤ 旧项目封板后只相机链小修记封板维护记录不用 R 号。**块1 拍板**：待拍-A 标准版保留地图手绘点/线/面 + 普通 GNSS 采点/轨迹（低精度标识），AR 原点采集/AR 虚线归专业版，单点记录制原点沿用但标准版不作主入口；UQ-04 图例进工具 BottomSheet；UQ-07 图层管理沿用现有形态只改底部四项；UQ-09 导入归图层管理底部；UQ-10 工具面板只放图例/设置/关于/授权说明、AR/RTK 不重复放；B1-6 中心=定位居中、回退=空态禁用/有草稿撤销上一步、完成=退出采集态回普通底栏，手绘/轨迹占位提示「块3开放」不落点；B1-7 选层空态提示「暂无可编辑矢量图层，请先新建或导入」+去图层管理；B1-8 新建不选类型/首要素定类型/空层导出禁用，块1 落新建/导出、导入/添加接现有入口或占位、缓存落块2a；B1-10 采集态隐藏定位/图层/拍照/工具常驻只留采集工具栏+退出；B1-9 显示名同 F-10=JonyMap | **落档**：`docs/项目分叉与封板方案.md`（继承，头部 R1 执行注）、`docs/块1_地图首屏与图层加载_纸面方案.md`（继承，头部 R1 拍板注）、本表、`docs/文档索引.md`、`docs/目录注册表.md`；旧仓库 `docs/封板说明.md` + tag `v0.8.13-camera-final` | 不改 core/app 相机链（除相册目录常量）；不改 namespace/包名；不碰编辑内核/图层库缓存/大数据/RTK 编码/ARCore；不跨块 | 新库构建 + 全量单测基线（应 1954/0）→ 报基线 → 落块1 代码（按《块1》§3 最小变更面 + §5 单测清单），走质量门 |

## 1 2026-12-18 分叉执行（R1）

- **复制**：`D:\work\JONY外业相机` → `D:\work\JonyMap`，576 文件 5.0MB（`app/src` 542 文件 4.4MB：main 349 + test 193；`gradle/` 3；`docs/` 继承 20 件）；排除 `.git/.gradle/.kotlin/.idea/build/tem/design/spike-*/.workbuddy`。
- **参数**：`applicationId = "com.jony.map"`、`namespace` 保持 `com.example.xiaofucamera`、`versionCode = 1` / `versionName = "1.0.0"`、`rootProject.name = "JonyMap"`、`settings.gradle.kts` 仅 `include(":app")`；`app_name` = `JonyMap`。
- **相册目录隔离**：`SpotPhotoDirectory.ROOT_FOLDER = "JonyMap"`（单一来源；`CameraRepositoryImpl`/`FolderRepositoryImpl`/`GalleryRepositoryImpl`/`PhotoMarkRepository` 均引用它，MediaStore `relative_path` 与 `LIKE` 自动跟随）；同步 3 个测试文件目录字面量（`ArchiveLayerPathTest`/`SpotPhotoDirectoryTest`/`PhotoMarkScannerTest`）。`WatermarkLineBuilderTest` 的 "JONY外业相机" 是水印文案输入，不改；`FieldLogFormat.HEADER_BEGIN` 运行日志头保留不改（分析脚本依赖）。
- **封板 tag**：旧仓库 `v0.8.13-camera-final` 打在封板文档提交（代码基线 `9653af7`）。
- **证据**：`D:/work/tem/JonyMap/d001/`（本仓号段起点）。

## 2 2026-12-18 块1 落码与质量门（R1 执行）

- **基线**：分叉首 commit `dd804a5`；`testDebugUnitTest` 1954/0/2（195 文件）通过后报基线。
- **块1 范围**：首屏/入口/采集骨架/图层管理底部四项。新增 9 源码 + 5 测试；改 11 文件（`SplashScreen`/`AppNavHost`/`SettingsScreen`/`MapBottomBar`/`LayerManagerPanel`/`MapScreen`/`MapBottomBarRules`/`FolderSelectionDrawer`/`SpotArchiveNaming`/`strings.xml`/`MapBottomBarRulesTest`）。
  - core：`FeatureGate`（专业版占位，`isProUnlocked()=false`）、`MapCollectRules`、`LayerManagerBarRules`、`MapToolSheetRules`、`GeoJsonLayerExporter`、`MapBottomBarRules`（常驻采集）。
  - UI：`MapToolSheet`（图例/设置/关于/授权说明）、`CollectLayerPicker`、`CollectToolbar`、`LayerManagerBar`（新建/导入/添加/导出）。
  - `MapScreen`：删返回/照片范围/刷新/放大/缩小 + TopEnd 图例条；常驻入口=定位/工具/图层/拍照；底栏常驻采集；采集态隐藏常驻只留采集工具栏；新建空 GEOJSON 层 / 导出 SAF（`CreateDocument("application/json")`）/ 添加占位；目标层被删自动退采集态。
  - 分叉一致性小补：`FolderSelectionDrawer` 路径前缀改用 `SpotPhotoDirectory.ROOT_FOLDER`；`SpotArchiveNaming` 描述、`strings.xml` 的 `folder_root`/权限文案改为 JonyMap。
  - 未碰：编辑内核、图层库缓存、大数据、RTK 编码、ARCore、namespace/包名、CSV 33 列、AR 记录制/门参数。
- **质量门**：单测 199 文件 / **1980** 例 / 0 失败 / 0 错误 / 2 skipped（基线 +26）；`assembleRelease` 成功；`zipalign -f -p 4` + `apksigner` 签名（cert SHA-256 `2eec4ccb…8efb6`）；APK `D:/work/tem/JonyMap/d001/JonyMap-1.0.0-block1.apk` 16,014,900 B sha256 `b4fe1d01a72db3ab113ebf4383da19e91adcf7fc9879e147421650d733dbc9b2`；`aapt2` 确认 `com.jony.map` / 1.0.0(1) / label `JonyMap`；dex 抽查 9 新类全命中、`DCIM/JonyMap` 命中、旧 `DCIM/JONY外业相机` 0 残留、占位文案命中。
- **证据**：`D:/work/tem/JonyMap/d001/`（`block1_test.log`/`block1_gate.log`/`block1_assemble.log`/`dex_check.txt`/`unit_test_summary.txt`/`执行单_块1.md`）。
- **LOCAL=REMOTE**：新库无 GitHub 远端（`git@github.com:jony0002/jony-map.git` → Repository not found）→ 本批仅 LOCAL，待建库后补推。

### 2.1 2026-12-18 21:27 块1 复核补丁（R1 补）
- **地图首屏系统返回键**：原实现（无 BackHandler，MapView 为栈底）按系统返回 = 直接 finish 退出；改为**双击退出确认**（首次 Toast「再按一次退出 JonyMap」，2 秒内再按才 `finish()`），仅在 MapView 为栈底时拦截，其它页面/栈中返回仍走系统默认回退。规则 `core/MapExitRules`（`DOUBLE_BACK_WINDOW_MS=2000`、`shouldExit`），单测 5 例。
- **关于页**：新增照片目录隔离说明（`about_photo_dir_note`：DCIM/JonyMap 与旧版 DCIM/JONY外业相机 隔离、v1 不迁移旧照片）。
- **复核数字**：单测 200 文件 / 1985 例 / 0 失败 / 0 错误 / 2 skipped；APK 16,031,284 B sha256 `1838e5ae8fb1f0045265e96628d97b7abf5fd4749ab80fa9355d746aa48bd9cb`（重签，cert 同）；dex 抽查新增 `MapExitRules` / `再按一次退出 JonyMap` 命中。
- **当时阻塞**：GitHub `jony0002/jony-map` 尚未创建（Repository not found，remote 已加、push 待建库）；真机 `adb devices` 无设备 → 真机验收待连机。
- **后续（21:40 已解）**：远端建库完成，见 §2.2。

### 2.2 2026-12-18 21:40 远端建库与 LOCAL=REMOTE
- 首次建库为 **SHA-256 对象格式**（GitHub 建库页 Hash algorithm 选项）→ 本地/旧相机库均为 SHA-1，push 报 `fatal: the receiving end does not support this repository's hash algorithm`（探测远端 `object-format=sha256`）。
- 用户删库重建为 **SHA-1**（探测 `object-format=sha1`）；`git push -u origin main` 成功（`main -> main`，tracking 已设）。
- **LOCAL=REMOTE=`cc15c750c0a5a041a64d2b7eded419d25677c84f`**（块1 代码头；`git rev-parse HEAD` 与 `git ls-remote origin refs/heads/main` 一致）；随后仅 docs 同步提交再推一次（不改代码），最终 HEAD 以 `D:/work/tem/JonyMap/d001/remote_check.txt` 为准；远端分支仅 `main`，无 tag。
- 说明：建库页 Hash algorithm 选 **SHA-1**（默认）；上一条对话里的「选 SHA-256」指的是 SSH 主机指纹，不是对象格式。
- 证据：`D:/work/tem/JonyMap/d001/remote_check.txt`。

### 2.3 2026-12-18 22:05 旧显示名残留清理（块1 内修正）
- 全仓扫旧名（`JONY外业相机` / `JONY_`），除注释与关于页「旧版目录说明」外清零：
  - `WatermarkSettings.text` 默认值 `JONY外业相机` → `JonyMap`；
  - `FieldLogFormat.HEADER_BEGIN` `# ===== JONY外业相机 运行日志 =====` → `# ===== JonyMap 运行日志 =====`；
  - `CameraRepositoryImpl` 日期时间命名前缀 `JONY_` → `JonyMap_`、根目录兜底 `JONY` → `JonyMap`；`PhotoNamingRule.DATE_TIME` 示例与 `strings.xml settings_naming_datetime_desc` 同步 `JonyMap_`；
  - `AndroidManifest` `android:label` 两处均引 `@string/app_name`（=JonyMap）；`Theme.JONYCamera` 为内部 style 名（非显示名），未动；`about_photo_dir_note` 保留旧版名（说明旧目录隔离用）。
- 复核：单测 200 文件 / **1985** 例 / 0 失败 / 0 错误 / 2 skipped；`assembleRelease` 成功；APK `D:/work/tem/JonyMap/d001/JonyMap-1.0.0-block1.apk` 16,031,284 B sha256 `f9bc4d3ee1d0eb4e242a3d3c235d01a5f18a1edc51a65b72fea86fae67cc0845`；dex 抽查 `JonyMap`/`JonyMap_`/`JonyMap 运行日志` 命中，`JONY外业相机`/`JONY_` 0 残留。
- 模拟器（ttcj_api30 / Android 11）块1 验收 15 条已过（Splash→地图 / 常驻入口 / 工具面板 / 图层管理四项 / 新建校验 / 采集态 / 导入 / 导出内容 / 相机默认 AR 关 / AR·RTK 专业版提示 / 关于页说明 / 双击返回 / DCIM/JonyMap），详见 `执行单_块1.md` §9；**待真机**：共存、旧包可开、相册 UI 旧照片不可见、真机 Splash；**待修**：导出 SAF 文件名被系统追加 `.json`（`<图层名>.geojson.json`）。

### 2.4 2026-12-18 22:30 R2 拍板 + 块1 关账（导出文件名修复）
- **用户 22:18 拍板六条**：①导出文件名修复并入块1（`application/geo+json` + `<图层名>.geojson`，系统仍追加 `.json` 则保存后 rename 去重；内容/回读不变）；②先关块1、不单列块1.5 代码，真机 4 项挂账并入块2a 首趟；R2 需求（字段/坐标系/目录）只作块2a 前置纸面不落码；③字段=文本/整数/小数/日期/字典五类（布尔可选）、建层不强制用户字段、系统自动带「名称（文本）」、字典层内静态选项、日期 ISO `yyyy-MM-dd`、系统字段保留名、已有数据禁改类型、改类型/删除后置；④坐标系固定只读展示 `CGCS2000经纬度 EPSG:4490`，内部/导出沿用现有契约不隐式转换，GeoJSON 存 CGCS2000 需明确 `crs` 元数据，38带不重开、投影/配准另立项；⑤目录 `JonyMap/` 下 `data/`、`export/` 外部可见，cache 用 `cacheDir`、logs 用 `filesDir/logs`，照片仍 `DCIM/JonyMap`，cache 不进公共根；⑥再确认旧名 0 残留（关于页旧目录说明除外）。
- **导出修复落地**：新增 `core/GeoJsonExportNaming`（`MIME_TYPE="application/geo+json"`、`suggestedName`、`isDuplicateJsonSuffix`、`dedupedName`）+ `GeoJsonExportNamingTest` 8 例；`MapScreen` 导出 launcher 改 MIME/建议名 + 保存后按显示名判断并 `DocumentsContract.renameDocument` 去重。单测 **201 文件 / 1993 例 / 0 失败 / 0 错误 / 2 skipped**；模拟器复验导出落 `/sdcard/Download/block1_sample.geojson`（1550 B sha256 `a9aca1f4…3c5c`，与旧导出逐字节一致）；重签 APK 16,031,284 B sha256 `e1d32756…c2ca`。
- **旧名复核**：`app/src/main` 仅 KDoc 注释与 `about_photo_dir_note` 含旧版名（说明旧目录用），其余 0 残留；`AndroidManifest` label 引 `app_name`（JonyMap）；dex `JONY外业相机`/`JONY_` 0 命中。
- **块1 关账**：功能项内业+模拟器全过；**真机 4 项挂账**（共存/旧包可开/旧照片不可见/真机 Splash）并入块2a 首趟。
- **块2a 前置纸面**：`docs/块2a前置_字段模型坐标系目录_纸面方案.md`（目录契约/字段模型/坐标系/最小变更面/单测清单/待确认 A~D），**待确认、不落码**。

### 2.5 2026-12-18 23:00 R3 拍板（2a-1 新建=SHP）+ 前置只读调研 + 2a-1 纸面
- **用户 22:58 拍板**：块1 关账确认（真机4项挂账并入 2a 首趟，执行单单列）；2a-1 新建口径改为 **SHP 文件组为内部真相**（不先做 GeoJSON 再改；块1 GeoJSON 导出保留兼容，SHP 导出后置）；新建空层只支持点/线/面、只建空层不画要素；先只读核对三项目 + 本仓 SHP 现状，不复制源码/私有 so、不反编、不引 GDAL 运行时；字段系统「名称」固定文本不可删改、保留名 `id/fid/geometry`、五类+布尔可选、DBF 映射 C/N/D/L、字段名 10 字节限制须有「DBF 列名↔显示名」映射不截断乱码、编码/CPG 与导入一致；**sidecar `<图层>.jony.json` 必写**（字段显示名/字典/图层类型/系统字段映射）；目录 `JonyMap/data/` + `export/`、cacheDir/layers、filesDir/logs；SQLite/R-tree 派生归 2a-2（2a-1 评估不带骨架）；坐标系只声明不转换；照片改 `Documents/JonyMap/photos`（MediaStore 写入，真机验证；Android 10 不可见则回退 `DCIM/JonyMap` 并回报，不静默改）；先出 2a-1 最小变更面+单测清单确认后落码。
- **三项目只读调研结论**：林地通（MapZone）新建走 `CreateLayerActivity`（坐标系默认 4490 + 字段表含字典项目列表）+ 私有 ZDB，导出走 native `mzShapeIO_ZdbPointerToShape`；ttcj 新建走模板 + GDAL native，**导出 SHP/DBF 有纯 Java writer**（`DataExport_SHP`/`DataExport_DBF`，但字段名/值 GB2312 硬截 11 字节、`.cpg=OEM`、LDID 77、Z 类型 11/13/15）；SurveyOnUCMap 走 GDAL/OGR `CreateLayer/CreateField` + `org.jeo.ogr.Shapefile`。**三项目均无可复用纯 Kotlin writer** → 自写最小空层 writer，以本仓现有 reader（`ShapefileImporter.probe`/`ShpParser`/`DbfHeader`/`ShpEncodingDetector`/`PrjTransform`）做回读契约校验。
- **本仓现状**：SHP 只读链完整（ShpParser/ShpRecordReader/ShpPolygonRings/DbfHeader/DbfSchema/ShpEncodingDetector/PrjTransform），**无 SHP/DBF writer**；`MapLayer.type=SHP` 已存在；`MapCollectRules.editableLayers` 目前只列 GEOJSON；照片路径约 10 处 `DIRECTORY_DCIM`。
- **2a-1 纸面**：`docs/块2a-1_最小变更面与单测清单_SHP新建_纸面方案.md`（§3 最小 SHP writer：SHP/SHX 100B 头、DBF 头/描述符/0x0D/0x1A、记录删除标记 0x20/0x2A、C/N/D/L 映射、UTF-8+CPG、CGCS2000 ESRI WKT `.prj`、sidecar v1、回读校验；§7 变更面；§8 单测 D/F/S/W/P 共 60+ 例；§11 待确认 A~D）；**待确认不落码**；证据批次 d002 已占号。

### 2.6 2026-12-18 23:45 R4 拍板 + 块2a-1 落码与质量门（新建=SHP + 照片路径单源）
- **用户 R4 拍板（四点 + 5 条硬要求）**：A 成组目录（`sanitized图层名+唯一后缀`，创建后固定，改名只改 sidecar 不迁移；非法字符/保留名/同名 `_2/_3`）；B 统一 `NAME`+`F001…`，显示名全进 sidecar，v1 不做 ASCII 直通，字段名 10 字节/字段数/总记录长度校验；C UTF-8+`.cpg=UTF-8`+LDID `0x00`，**TEXT/DICT 默认 `C(254)` 或可配置**，按字节校验，超长不静默截断，校验 DBF 总记录长度；D 采集选层兼容 GEOJSON+新建 SHP，空 SHP 可见并标注「空层 · 块3手绘开放」（置灰/点击提示），非空可选不假可用。补条：1) 空 SHP 被 probe/图层管理/选层/扫描容忍、0 要素不消失、补单测；2) 2a-1 不做 SQLite/R-tree，但最小文件扫描/内存注册（新建立即出现、重启扫描出现），2a-2 升级缓存；3) 照片链改 `Documents/JonyMap/photos`+MediaStore 插入+回退 `DCIM/JonyMap`，单源 `SpotPhotoDirectory`，**独立提交/单测不混 SHP writer**，真机验相册可见（不可见回退并回报）；4) `.prj` 写 CGCS2000 WKT 供外部，sidecar `crs=EPSG:4490` 权威，`PrjTransform` 不识别时 sidecar 兜底不静默当 WGS84；5) 临时目录写完原子改名，半套不进列表，失败清理。不跨 2a-2/2a-3/块3/大数据/RTK/ARCore；不改 namespace/包名/applicationId。
- **落码（两个 commit，照片链独立）**：
  - `54bc17b` **照片链独立提交**（18 文件）：`SpotPhotoDirectory` 单源（`RELATIVE_ROOT=Documents/JonyMap/photos`、`FALLBACK_RELATIVE_ROOT=DCIM/JonyMap`、单点开关 `ACTIVE_RELATIVE_ROOT`）；`CameraRepositoryImpl` 删本地 `ROOT_FOLDER`/DCIM 拼接改走 MediaStore `relative_path` 单源 + API 28- `spotPhotoDir`；Gallery/Folder/HwbkBackup/PhotoMark/SpotRepository/SpotAttribute/FolderSelectionDrawer/AppNavHost/ArchiveLayerPath/SpotArchiveNaming/AboutScreen/strings/AppViewModel(`disposeArchiveDir`) 全改单源；`PhotoStorageRulesTest`（P-01~P-08 含 main 源码 `DIRECTORY_DCIM` 门禁，排除 `core/ar/`）；更新 `ArchiveLayerPathTest`/`SpotPhotoDirectoryTest`。
  - `8341357` **2a-1 SHP**（29 文件）：`core/layer/` 9 件（`LayerFieldType/Def/Rules`、`LayerCrs`、`LayerFileNaming`、`LayerDirectory`、`LayerSidecar`、`LayerDraft`、`LayerRegistry`）；`ShpEmptyLayerWriter`（临时 `.tmp-<uuid>` 写 6 件 → `ShapefileImporter.probe`/`ShpParser.parse`/`PrjTransform`/字段逐项回读自检 → 原子改名；失败清理；`_2/_3` 不覆盖）；`ShpLayerStore`（扫描仅收完整六件+sidecar 且文件集/字段一致；坏 sidecar/旧 schema/坏 prj 无 sidecar 兜底/字段不一致 → 不进列表；改名只改 sidecar；删除限 dataRoot 直接子目录）；`NewLayerDialog` + `LayerManagerBar`/`LayerManagerBarRules`/`MapScreen`/`AppViewModel`(扫描合并/改名/移除删目录)/`CollectLayerPicker`/`LayerManagerPanel`/`MapCollectRules`（空 SHP 置灰+`HINT_SHP_EMPTY`，非空可选）。新增 8 测试类 + 更新 `MapCollectRulesTest`(C-01/C-09)/`LayerManagerBarRulesTest`(L-07)。
- **质量门**：单测 **210 文件 / 2066 例 / 0 失败 / 0 错误 / 2 skipped**（基线 1993 + 73）；`assembleRelease` 成功；`zipalign -f -p 4` + `apksigner`（cert SHA-256 `2eec4ccb…8efb6`）；APK `D:/work/tem/JonyMap/d002/JonyMap-1.0.0-block2a1.apk` 16,064,052 B sha256 `cac4f8d35ea4db67ab90ff7a005aedbe28c875f5beaa66ecd645724117f7eed5`；`aapt2`：`com.jony.map` / 1.0.0(1) / label `JonyMap`；dex 抽查 16 项 HIT、旧名 `JONY外业相机` 0 残留（`F001` 运行时拼接无字面量属预期）。
- **模拟器验收（ttcj_api30 / Android 11，证据 `d002/`）**：新建面层 `xiaoban`（`xiaobanhao` TEXT 254 + `dilei` DICT 254 options）→ `/sdcard/JonyMap/data/xiaoban/` 六件齐（shp 100 / shx 100 / dbf 130 / prj 176 / cpg 5 / sidecar 1122 B）；PC 侧 `verify_shp_files.py`（python struct 独立解析）**41 项全 PASS**（`w17_python_check.txt`）；重启仍在；**删 `map_layers.json` 后重启由 `ShpLayerStore.scan()` 重建并回写**（`map_layers_after_scan.json`，1 层 0 要素 170 B）；图层信息显示「类型 SHP / 要素 0 / 状态 空层（块3手绘开放）」；改名 `xiaoban→xiaoban_ren` 只改 sidecar `name/updatedAt`，目录仍 `xiaoban/`；采集选层列出 xiaoban_ren 置灰+「空层 · 块3手绘开放」，点击只 Toast 不进入采集；关于页文案命中新路径；拍照落 `/sdcard/Documents/JonyMap/photos/直接拍照/JonyMap_2026-12-18-15-43-59-757.jpg`（61,995 B）且 MediaStore 行 `relative_path=Documents/JonyMap/photos/直接拍照/` 可见，旧 `DCIM/JonyMap` 旧文件未被写入。
- **未覆盖/挂账**：模拟器 SAF 列表项点击无响应 → 导入 `t1500.shp` 的非空 SHP 可选性未走 UI 实测（单测 C-09 覆盖）；真机相册可见性、文件管理器可见六件、共存/旧包可开/真机 Splash 并入 2a 首趟真机执行单（`d002/执行单_块2a-1.md`）。
- **文档**：`docs/块2a-1_最小变更面与单测清单_SHP新建_纸面方案.md` 头部状态改「已落码」+ §3.4/§3.7/§6/§7/§8 同步 + §11 改 R4 拍板记录 + §12 落码清单；`docs/目录注册表.md` d002 状态更新；`docs/文档索引.md` 2a-1 状态更新。

### 2.7 2026-12-21 真机验收（LYA-AL00 / Android 10）+ 照片路径回退 DCIM/JonyMap（d003）
- **触发**：用户「手机已连接」→ 先旧仓 0.8.15 真机补验（见旧仓 `tem/d105/report_0.8.15.md`），再 JonyMap 2a-1 真机挂账（执行单 `d002/执行单_块2a-1.md` §7 八项）。
- **P0 发现**：原 2a-1 包（`54bc17b` 照片链）在 Android 10 真机点快门不落盘（`ImageCapture.onError` 被静默 resume null）；系统根因：
  `IllegalArgumentException: Primary directory Documents not allowed for content://media/external/images/media; allowed directories are [DCIM, Pictures]`
  （`d003/mediastore_documents_denied.txt`；Android 11 模拟器 API 30 可写 Documents，故内业未暴露）。
- **回退（按 R4 补条 3 / 纸面 §6：只切单点开关、不静默、不双写）**：
  - `core/SpotPhotoDirectory.kt`：`ACTIVE_RELATIVE_ROOT = FALLBACK_RELATIVE_ROOT`（`DCIM/JonyMap`）；`RELATIVE_ROOT` 常量保留；KDoc 记依据；
  - `AppNavHost.hwbkTreeInitialUri()` 改由 `ACTIVE_RELATIVE_ROOT` 编码派生（去 Documents 硬编码）；
  - `strings.xml about_photo_dir_note` 改 `DCIM/JonyMap`（保留旧版 `DCIM/JONY外业相机` 隔离 + v1 不迁移）；`AboutScreen` 注释同步；
  - 测试：`PhotoStorageRulesTest` P-01/P-02/P-03/P-04/P-05 改断言 + 新增 **P-09**（回退已生效且单源）；`SpotPhotoDirectoryTest`、`ArchiveLayerPathTest` 改 DCIM 路径（`Documents/JonyMap` 不再是归档根）。
- **质量门**：单测 **210 文件 / 2067 例 / 0 失败 / 0 错误 / 2 skipped**（+P-09）；APK `d003/JonyMap-1.0.0-block2a1b.apk` sha256 `ca64bf69c94e3c6a6587ed3d532391a121229415ca6f46e6023878c6ab12c80d`（cert `2eec4ccb…8efb6`）。
- **回退后真机复验 PASS**：拍照落 `/sdcard/DCIM/JonyMap/直接拍照/JonyMap_2026-12-21-10-57-04-712.jpg`（5,802,477 B）；MediaStore `_id=110663 relative_path=DCIM/JonyMap/直接拍照/ is_pending=0`；系统相册 `SinglePhotoActivity` 打开成功、相册主页封面即该照片；JonyMap 应用内相册 1 张显示该照片；关于页文案命中（`d003/rd_02~06`、`photo_evidence.txt`）。
- **真机八项挂账**：①共存 PASS ②旧包 0.8.15 可开 PASS ③应用内相册旧照片不可见 PASS（仅新目录 1 张）④Splash 不闪黑 PASS ⑤相册可见 = 回退后 PASS ⑥文件管理器六件 PASS（`/sdcard/JonyMap/data/xqban/` shp100/shx100/dbf66/prj176/cpg5/sidecar602；PC python struct 32 项 PASS）⑦导入 `t1500.shp` PASS（SAF 选 shp → `OPEN_DOCUMENT_TREE` 授权 Download → 1500 要素，地图渲染橙色面）⑧移除图层 `xqban2` 后 data 目录为空、日志 `数据目录删除=true` PASS。
- **修正一条挂账口径**：导入的 SHP 属 `VectorSpotLayer`（层内 selectable 复选框），**不进「采集选层」底部弹层**（该弹层只列 `MapLayer`=GEOJSON+新建 SHP 层）；执行单原第 7 条「导入 SHP 在采集选层可选」在当前实现不成立；非空 `MapLayer(SHP)` 可选由单测 `MapCollectRulesTest` C-09 覆盖（2a-1 无 UI 造法）。
- **同趟额外 PASS**：图层面板新建立即出现/重启仍在、图层信息「状态=空层（块3手绘开放）」、改名只改 sidecar（目录不变）、空 SHP 采集选层置灰+点击只 Toast、升装 `-r` 保留数据。
- **未覆盖**：真机无 root 无法删 `map_layers.json` 验扫描重建（沿用模拟器）；拍照时室内 GPS 无主解（`XC_Photo reject:timeout`）照片按既有规则降级空元数据保存，与 2a-1 无关。
- **待用户拍板**：是否接受全版本统一 `DCIM/JonyMap`；若要求 Android 11+ 回 `Documents/JonyMap/photos` 需按 API 分支（破坏「单点/不双写两路径」口径）。证据 `d003/REPORT.md`；旧仓证据 `D:/work/tem/d105/`。

### 2.8 2026-12-21 11:40 用户拍板 + 口径更正（2a-1 收口 / 2a-3 提前 / 2a-2 纸面）

- **照片目录（拍板 1）**：全版本统一 `DCIM/JonyMap`，**不按 API 分支**；单点单一来源 `SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT` 保持不动（`2d819ee` 口径定稿，§2.7 待拍项①关闭）。
- **矢量组折叠（拍板 2）**：JonyMap 图层管理「矢量和影像」组同步旧仓 0.8.15 的展开/折叠（点标题或箭头）；**只做展开/折叠，不动数据逻辑**；并入 2a-1 收口提交 + 单测（`LayerPanelRules.GroupExpansion` + `LayerPanelRulesTest`）。
- **采集按钮 UI（拍板 3）**：采集按钮不再放在底部底栏，改为**左下悬浮按钮、高度与右下「拍照」按钮一致**；选择采集图层后，在采集按钮原位置做成**采集功能菜单（多个按钮）**；随 2a-3 纸面细化、确认后随 2a-3 落码（不混入 2a-1 收口提交）。
- **补记 ①**：旧仓（`D:/work/JONY外业相机`）封板后已完成 0.8.14(74)/0.8.15(75) UI 收口，目前在另一个窗口继续修其他问题；本仓与旧仓互不改对方文件。
- **口径更正 ②（append-only，⛔ 推翻 §2.7「修正一条挂账口径」）**：此前「导入 SHP 不进采集选层 / 导入的 SHP 属 `VectorSpotLayer`、不进采集选层」**作废**。新口径：**导入 SHP = 复制五件套（shp/shx/dbf/prj/cpg）+ sidecar 到 `JonyMap/data/<层名>/` + 注册 `MapLayer(SHP)`，进图层管理与采集选层；只读查看与采集选层共用同一份 `data/`，不双份；`VectorSpotLayer` 不再作为导入 SHP 唯一归属。**
- **分块顺序**：2a-3 提前；块3 最小追加随后；2a-2 缓存纸面可并行、不阻塞 2a-3，未确认前不落码。
  - **2a-3（提前，先纸面、确认后落码）**：SHP 导入 → 注册可采集层 → 采集选层可见；空层置灰「块3手绘开放」，非空层可选；进入采集态先只读展示已有要素，手绘追加仍提示「块3开放」；**不做写回**；落码前不写 SHP 记录。
  - **块3 最小追加**：非空 SHP 选层 → 手绘点/线/面追加新要素 → 写回 SHP/SHX/DBF/sidecar，保留原要素、更新 SHX 索引与 sidecar `updatedAt`；不做选择/顶点/移动/修边/拓扑。
  - **2a-2**：扫描 `data/` + SQLite/R-tree + 坏库回退 + 删缓存重建；先纸面确认后落码，不碰 2a-3/块3/2b/RTK 编码/ARCore，不改包名。
- **约束（用户原话落账）**：同类型追加，混合类型/几何不匹配拒绝或只读；坐标系必须 `EPSG:4490` 一致，非 4490 或无法识别 → 只读不可采集，不隐式转换；字段沿用导入 SHP 原字段，DBF 列名 → 显示名进 sidecar；缺名称字段「选第一个文本字段映射」或「新增 NAME」二选一报用户拍板；字典无选项先按文本不丢值；同名 `_2/_3` 不覆盖，重复导入提示覆盖/另存。
- **2a-1 收口**：本次提交 = 矢量组折叠 + 单测 + 文档（本节 / 目录注册表 d004 / 文档索引 / 2a-1 纸面 §13）；**2a-1 关账**。证据 `D:/work/tem/JonyMap/d004/`。
- **待用户拍板（纸面见 `docs/块2a-3_...` 与 `docs/块2a-2_...`，均未落码）**：2a-3 纸面待拍 A~F（缺名称字段二选一、坐标系严格判定边界、混合几何处理、存量导入层迁移、重复导入覆盖/另存交互、采集菜单布局）；2a-2 缓存纸面待拍项。

### 2.9 2026-12-21 用户拍板 2a-3/2a-2（A~G）+ 2a-3 落码 · 质量门 · 模拟器验收（d005）

- **2a-3 拍板 A~G（用户原话落账）**：
  - **A 缺名称字段**：优先映射**首个文本字段**，sidecar 记 `nameField`；无文本字段 → 2a-3 只读/采集置灰「缺名称字段，块3追加时新增NAME」，2a-3 不改 SHP/DBF 结构。
  - **B 4490 判定**：`.prj` 为 CGCS2000 地理坐标系或 sidecar 显式 4490 → 可采；WGS84(4326)/投影/缺失/无法解析 → 只读不可采；不隐式转换；**判定写日志**。
  - **C 混合/Z·M**：可导入查看但只读、采集置灰，**不拒绝导入**。
  - **D 存量 `files/vector_import`**：不自动迁移，旧数据只读；新导入走 `JonyMap/data/<层>/`；手动迁移后置。
  - **E 同名**：默认另存 `_2/_3`；冲突弹窗 覆盖/另存/取消，默认另存；覆盖原子替换更新 sidecar，不双份。
  - **F 采集按钮**：左下悬浮，点击展开竖排 5 钮（手绘/轨迹/中心/回退/完成），采集态隐藏常驻，避让右下拍照/左侧定位，可收起；2a-3 只做菜单/选层不落点。
  - **G**：2a-3 不含 SQLite/R-tree 切换，走文件扫描 + 内存注册；2a-2 并行但先不接选层。
- **2a-2 拍板 A~G（用户原话落账）**：A 只做缓存 + API，不接点选/选层，文件为真相；B 仅 SHP，空层也入 layers/fields，GeoJSON 后置；C `cacheDir/layers/layers.db`，可删可重建，WAL 或简单 journal，R-tree 可用则用、不可用降级 bbox 表，坏库删除重建不碰 `data/`；D 指纹 = mtime+size+文件集合(shp/shx/dbf/prj/cpg/sidecar)+sidecar hash，不只 mtime；E R-tree 不支持降级 bbox/全表，不因 R-tree 失败坏整库；F 坏库自动删除重建但不静默：写日志/FieldLog 记录原因，不弹阻塞，不碰 `data/`；G 异步建库，首屏不等；先文件扫描/内存注册，后台建索引；大库分页；手动重建后置。
- **执行顺序**：先落 2a-3；2a-2 可并行只做缓存 API/表/坏库回退/单测（不接 UI/选层）；块3 最小追加写回排 2a-3 之后；不碰 2b/RTK/ARCore，不改包名；每步质量门 + LOCAL=REMOTE；旧仓 0.8.16 另线不混做。
- **2a-3 落码清单（全部工作区文件，`d005/` 构建证据）**：
  - core 新增：`domain/model/ShpLayerMeta.kt`、`core/layer/LayerCrsRules.kt`（三值 CrsClass + `resolveForSidecar`）、`core/layer/ShpImportRules.kt`（字段映射/名称字段/分类原因优先级/`toMeta`）、`core/CollectMenuRules.kt`（左下悬浮与 5 钮菜单/标题/同高常量）。
  - 文件层新增：`data/parser/shp/ShpShapeScanner.kt`（记录头 shapeType 扫描）、`data/writer/shp/ShxBuilder.kt`（按 .shp 记录头重建 SHX）、`data/layer/ShpLayerImporter.kt`（`dataRoot/.stage-*` 暂存 → `.tmp-*` 写五件套+sidecar → probe/DBF 字段/shx/sidecar 回读自检 → 同名 NeedsDecision/OVERWRITE 原子换目录回滚/SAVE_AS `_2/_3` → `XC_Import` 判定日志含 `crs/shape/count/nameField/collectable/reason/policy`）。
  - 规则/模型修改：`LayerSidecar`（`origin=NEW/IMPORTED` 分流校验、`nameField`、导入层 crs 三值/3~5 文件）、`LayerFieldRules.validateImportedFields`、`MapLayer.shpMeta`、`MapCollectRules`（SHP 可采集读 `shpMeta.collectable` / 原因 / `featureCountOf`）、`MapBottomBarRules`（底栏仅选中时 `[属性]`）、`LayerPanelRules`（运行时层去重）、`MapLayerFileCodec`（v2 `shpMeta` 透传）、`SafShpCopier`（`.shx` 一并拷贝 + zip 解包目录可指定）。
  - 存储/注册/恢复：`ShpLayerStore.inspect` 按 origin 分流（导入层允许缺 prj/cpg、非 4490/UNKNOWN、files 与磁盘组文件一致；NEW 行为与 2a-1 一致），产出 `meta`；`LayerRegistry` 携带 `meta`；`AppViewModel`（`importVectorLayer` 不再写旧 manifest；启动 `loadMapLayers` 后 `restoreDataShpLayers` 从 `data/` 重建运行时层；移除/改名同步运行时层）。
  - UI：`CollectToolbar.kt` 改 `CollectMenu`（竖排 5 钮）；`CollectLayerPicker` 文案与要素数读 `featureCountOf`；`MapScreen`（采集态目标层强制可见+退出恢复、`ShpLayerImporter` 接入、冲突弹窗 覆盖/另存/取消、左下悬浮「采集」钮、底栏采集移除、Toast 含只读原因）；`LayerManagerPanel`（SHP 行用 `shpMeta`、菜单 图层信息/ID 字段/定位/重命名/移除、状态可采/空层/只读原因、单行去重）。
  - 测试 6 新文件 + 2 改写：`ShpImportRulesTest`、`LayerCrsRulesTest`、`CollectMenuRulesTest`、`MapCollectRulesMetaTest`、`ShpLayerImporterTest`、`ShxBuilderTest`、`testsupport/ShpTestFiles.kt`；`MapBottomBarRulesTest` 重写（未选中空清单/选中仅属性）。修两处测试期缺陷：`ShxBuilder` 头文件长度应为 `50+4×n`（不是 SHP 偏移）；`ShpLayerStore` 新建层保留 `LayerCrs.resolve` 的 `SIDECAR_FALLBACK` 来源。
- **质量门**：定向 11 类全绿；全量单测 **216 文件 / 2110 例 / 0 失败 / 0 错误 / 2 skipped**（基线 210/2073 → +6 文件 +37 例）；`assembleRelease` 成功；`zipalign -f -p 4` + `apksigner`（cert SHA-256 `2eec4ccb…8efb6`）→ `d005/JonyMap-1.0.0-2a3.apk` sha256 `932e9e70b1cd6ecc4010ff06e6c319a4f587100b46eb2ffb576f9e37e4ed5a6c`；dex 抽查命中 `ShpLayerImporter/CollectMenuRules/ShpImportRules/LayerCrsRules/ShxBuilder/ShpShapeScanner/ShpLayerMeta/XC_Import/NOT_4490/nameField/collectable/blockReason/缺名称字段/坐标系无法识别/只读，不转换/采集中/混合/不支持的几何类型/空层 · 块3手绘开放`（`d005/dex_spotcheck.txt`）。
- **模拟器验收（ttcj_api30 / Android 11，emulator-5554；样本 `d005/samples/` 生成脚本 `make_samples.py`）**：
  - 导入 4490 面样本 `xiaoban4490`（2 要素，名称字段 NAME）→ `data/xiaoban4490/` 五件套 + `xiaoban4490.jony.json`（`origin=IMPORTED`、`nameField=NAME`、`crs=EPSG:4490`、字段 NAME/CODE/MJ 保留原名）；日志 `导入判定 … crs=EPSG:4490 shape=5 count=2 nameField=NAME collectable=true reason=-`；图层管理单行；图层信息「类型 SHP 面 / 要素 2 / CGCS2000 经纬度（EPSG:4490）/ 可采集（2a-3 只读展示，块3 写回开放）/ ID 字段 NAME」。
  - 采集选层：非空 `xiaoban4490`、`xiaoban4490_2` 可选且「2 个要素」；进入采集态地图只读显示 2 个面；左下竖排 5 钮 + 「采集中 · xiaoban4490」；点「手绘」Toast「块3开放」；「回退」灰；「完成」退出后恢复左下「采集」悬浮钮与右下拍照钮；采集全程 `data/` 旧层 md5 不变。
  - 同名冲突：弹「图层「xiaoban4490」已存在」（覆盖/另存为/取消）；另存为 → `data/xiaoban4490_2/`（文件名与 sidecar `name` 均 `_2`、原层未动、日志 `policy=SAVE_AS`）；覆盖 → 单目录无第二份、`updatedAt` `04:39:50Z`→`04:44:44Z`、日志 `policy=OVERWRITE`；`data/` 无 `.stage-*`/`.tmp-*` 残留。
  - 只读/置灰四类：`empty4490`（0 要素）→ `空层 · 块3手绘开放`；`wgs84`（4326）→ `crs=NOT_4490`、`非 EPSG:4490（只读，不转换）`；`zm4490`（shapeType 11）→ `Z/M 几何（只读，暂不支持采集）`；`noname4490`（无文本字段）→ `nameField=-`、`缺名称字段，块3追加时新增NAME`；四层在采集选层均置灰带原因。wgs84 图层信息「状态：只读：非 EPSG:4490（只读，不转换）」。
  - 重启恢复：force-stop 后重开 → `XC_Restore: 恢复数据层「…」：…ms，N 要素，idField=…` 7 个数据层全部恢复；面板「矢量和影像(12)」；`wgs84` 等只读层可见。
  - ⚠️ 模拟器 SAF 交互局限（非产品缺陷，真机 2a-1 SAF 已通）：DocumentsUI 文件项触摸点击常不响应，改走键盘焦点（TAB/方向键）+ ENTER 可选；OpenDocumentTree 进入子目录后底部「USE THIS FOLDER」未显示（后退/切入根目录出现）；SHP 导入实际通过 GetContent 选 `.shp` + 上次授权树（`xiaoban4490`）拷贝完成。误选 `.cpg` 时既有附属文件分诊 Toast 命中（「请选择同名的 .shp 文件…」）。
- **未覆盖/挂账**：本轮真机未连（LYA-AL00 未接入），仅模拟器验收；1500 要素 `t1500` 未重导（用 2 要素面样本）；覆盖后 `MapLayer.id`/颜色/照片目录保留只由代码 `copy` 保留保证（无 UI 断言）；无文本字段样本无 `nameField` 写入（sidecar `nameField=null` 符合拍板 A）。
- **下一步**：2a-2 落码（只做缓存 API/表/坏库回退/单测，不接 UI/选层；证据批次 d006）；块3 最小追加写回另起纸面/确认。证据 `D:/work/tem/JonyMap/d005/`（`report_2a3.md`、`final_gate.log`、`unit_test_counts.txt`、`dex_spotcheck.txt`、`device_data_final.txt`、截图 `a1~a5/b1/k1/k2/r1`）。

### 2.10 2026-12-21 2a-2 落码（缓存 API/表/坏库回退/单测，不接 UI/选层）· 质量门 · 设备验收（d006）

- **范围（拍板 A~G 落码）**：只做派生缓存 + 查询 API；**不接点选/选层/渲染**；文件仍是真相；仅 SHP；空层也入 layers/fields；GeoJSON 后置。
- **新增文件（core 纯 Kotlin + data Android SQLite）**：
  - `core/layer/LayerCacheModels.kt`（`CachedLayer/CachedField/CachedFeatureRef/LayerCacheStats`、`LayerCacheState(MISSING/OK/SCHEMA_MISMATCH/CORRUPT)`、`LayerCacheSchemaVersion=1`）；
  - `core/layer/LayerCache.kt`（`layers()/fields()/queryBbox()/stats()/invalidate()` 接口）；
  - `core/layer/LayerFingerprint.kt`（`FileStamp(name,size,mtime)`；`compute` = SHA-256(`dirName` + 排序 `name|size|mtime` + sidecar 全文 hash)；`computeForDir`）；
  - `core/layer/LayerCachePlanner.kt`（`plan(previous, disk, schemaMatches)` → `reuse/upsert/delete/rebuildAll`，按 dirName 排序）；
  - `core/layer/LayerCacheFallback.kt`（`LayerCacheErrorCode/LayerCacheAction/decide/classifyFailure`、`CACHE_DB_FILE_NAMES` 白名单、`isCacheOwnedFile` 路径守卫、`deleteCacheDbFiles`）；
  - `core/layer/LayerCacheQuery.kt`（`Bbox.normalize` NaN/±Inf→null 反向交换、`intersects` 闭区间、`filterSorted` 按 fid 升序、`expandForRtree` 外扩预筛）；
  - `data/layer/LayerFeatureIndexer.kt`（RandomAccessFile 读 .shp 100B 头 + 记录头/几何前缀：点 1/11/21 读 X/Y，box 3/5/8/13/15/18/23/25/28/31 读 bbox；NullShape/未知类型 `skippedNoBbox`；截断 `truncated`；`offset=记录头起始`、`contentLen` 与 `ShpRecordReader.records` 一致；坏 magic/<100B 抛 `IllegalArgumentException`；不改源文件）；
  - `data/layer/LayerCacheSchema.kt`（`layers/fields/features/meta` + `feature_rtree`；**R-tree 独立事务建表**失败回滚并 `Log.w`；`validate()`：`user_version`→`SCHEMA_MISMATCH`、`quick_check`/缺表→`CORRUPT`、**`feature_rtree` 在但 `feature_rtree_node` 不在→`CORRUPT`「残留虚拟表条目」**；`meta.rtree=1` 且表在才 `rtreeAvailable`）；
  - `data/layer/LayerCacheStore.kt`（`LayerCacheBackend` 实现：`open()` 无库建/坏库返回 CORRUPT 不抛；`upsertLayer` 事务删旧行→写 layers/fields/features→rtree 写失败只降级不改整库；`queryBbox` rtree 可用走 `expandForRtree` 预筛 + `filterSorted`，否则 `features` 表 bbox 扫描 `ORDER BY fid ASC`；`invalidate(dir)`；`NO_RTREE_MARKER=.no_rtree` 测试开关）；
  - `data/layer/LayerCacheManager.kt`（`load()`：`NO_DATA` 不建库→校验旧库（CORRUPT/SCHEMA_MISMATCH→日志→只删白名单缓存文件→重建，再失败抛）→`plan`→删除/复用/重扫（`store.inspect` null → 删缓存行）→返回 `LoadResult(layers, stats, cacheEnabled, fallbackReason, elapsedMs)`；异常→`classifyFailure`→日志→`store.scan()` 纯扫描兜底（`cacheEnabled=false`）不崩；`invalidateLayer(dir|null)` 只删缓存行/文件，不碰 `data/`）。
  - 接入：`AppViewModel.loadMapLayers()` 走 `LayerCacheManager.load()`（IO 线程；失败兜底 `shpLayerStore.scan()`）；`removeMapLayer/renameMapLayer/updateMapLayers` 增删/改名/覆盖后按受影响 dir 调 `invalidateLayer`。
- **与纸面的差异（如实落账）**：
  1. `layers` 表比纸面多 4 列：`crs_label / name_field / collectable / block_reason` —— 为从缓存还原 `ShpLayerMeta`（否则删缓存重建后只读/可采状态与文件侧不一致）；
  2. `features` 偏移列命名 `rec_offset`（避开 SQL 关键字），语义 = 记录头起始偏移（与 `SpotGeometryStore/ShapefileImporter` 的 offsets 一致，= `ShpRecordReader.record.offset - 8`）；
  3. **设备 SQLite 无 rtree 模块**（Android 11 模拟器 SQLite 3.28 → `no such module: rtree`）：设备上实际走的是 `features` 表降级 bbox 扫描（`meta.rtree=0`，无 `feature_rtree` 表）；PC SQLite 独立验证 rtree 分支与暴力扫描等价（`d006/verify_L01_L03.txt`）；
  4. **Android 虚拟表残留坑（本轮设备实测发现并修）**：无 rtree 模块时 `CREATE VIRTUAL TABLE … USING rtree` 抛错但会在 `sqlite_master` 留下 `feature_rtree` 条目；若吞异常并在同一事务提交，新版 SQLite `quick_check` 会报 `no such table: main.feature_rtree_node`（PC 3.53 复现），设备 3.28 `quick_check` 查不出 → 每次启动误判损坏重建。修复：① rtree 建表独立事务、失败回滚；② `validate()` 残留守卫；设备上由「坏库自动删重建」路径真实触发并验证通过；
  5. **坏库删除日志**：Android 默认 `DatabaseErrorHandler` 在 open 判损坏时会先删损坏库文件，故 `deleteCacheDbFiles` 可能返回 `[]`；日志补注「文件已不存在…」避免误读；`user_version=99` 场景（不触发系统删除）由我们白名单删除，日志 `[layers.db]`；
  6. **异步建库口径**：当前 `loadMapLayers()` 在 `Dispatchers.IO` 同步建库（不在主线程，但列表返回等待建库完成：首次 ~1.1~1.4s、命中 ~0.5~0.6s，`Indexed` 7 层/1507 要素）；未拆「先文件扫描立即上屏 + 后台建索引」两段，作为后续优化项挂账；大库分页/手动重建/GeoJSON 缓存后置；
  7. `t1500` 用 `big1500`（1500 点）替代。
- **单测（7 新文件 +31 例，JVM 纯逻辑 + 内存 FakeBackend；SQL 由设备+Python 独立审）**：`LayerFingerprintTest`(3)、`LayerCachePlannerTest`(7)、`LayerCacheFallbackTest`(3)、`LayerCacheQueryTest`(3)、`LayerFeatureIndexerTest`(5)、`LayerCacheSchemaTest`(2)、`LayerCacheManagerTest`(8)。
- **质量门**：全量单测 **223 文件 / 2141 例 / 0 失败 / 0 错误 / 2 skipped**（基线 216/2110 → +7 文件 +31 例）；`assembleRelease`+`assembleDebug` 成功；`zipalign -f -p 4` + `apksigner`（cert SHA-256 `2eec4ccb…8efb6`）→ `d006/JonyMap-1.0.0-2a2.apk` sha256 `6e6ad5e6b54cad46de78056a2017da167e3df97b66c2baa148b52ae050cd085e`；dex 抽查 16 项全 HIT（`d006/dex_check.txt`）。
- **设备验收（ttcj_api30 / Android 11 / emulator-5554；证据 `d006/device_L04_L11.txt`、审库 `verify_L01_L03.txt`）**：
  - L-01~L-03：设备库 `quick_check=ok`、`user_version=1`、7 层/14 字段/1507 要素、空层/缺名称/非4490/Z·M 状态与 2a-3 一致；降级 bbox 查询 80 组与暴力扫描一致（`EXPLAIN` 走 `idx_features_dir`）；PC rtree 分支 168 组一致；data md5 前后不变。
  - L-04 改 sidecar `name` → 日志「缓存命中 复用 6/重扫 1」、仅该层 `display_name/fingerprint/indexed_at` 变；L-05 删层目录 → 级联删行（14→12 字段、1507→1505 要素、orphan=0）；L-06 半套目录 → 不入缓存不崩；L-07 垃圾库文件 → `CORRUPT → DELETE_REBUILD` 自动重建、data md5 不变；L-08 `user_version=99` → `SCHEMA_MISMATCH → DELETE_REBUILD`、删 `[layers.db]`、重建；L-09 删整个 `cache/layers` → 首次建库、重建前后 layers/fields/features 逐行相同、data md5 不变；L-10 rtree 降级（设备自然 + `.no_rtree` 开关复核）；L-11 耗时记录（首次 1105~1393ms / 命中 526~617ms）。
  - 收尾：设备 data 恢复 7 层，42 文件 md5 与基线一致；`.no_rtree`/测试目录已清。
- **遗留/后置**：R-tree 接点选/视口不做（拍板 A1）；手动重建 UI、GeoJSON 缓存、异步两段式建库（首屏不等）后置；`store.scan()` 兜底与 `inspect` 半套判定的既有 2a-3 行为未改。
- **下一步**：块3 最小追加写回另起纸面/确认（排 2a-3/2a-2 之后）；旧仓 0.8.16 不碰。
- 证据：`D:/work/tem/JonyMap/d006/`（`report_2a2.md`、`final_gate.log`、`unit_test_counts.txt`、`dex_check.txt`、`apk_sha256.txt`、`apk_certs.txt`、`device_L04_L11.txt`、`verify_L01_L03.txt`、`L04~L11_*`、审库 `layers_*.db`、`db_diff.py`）。

### 2.11 2026-12-21 2a-2 关账确认（三点）+ 块3 纸面（待确认不落码）

- **2a-2 确认与关账**：用户 15:20 认可 2a-2 质量门与 L 系列 PASS，特别认可 rtree 残留条目修复；2a-2 正式关账（证据 `d006/`）。
- **确认①（2a-2「接入加载入口」范围）**：`LayerCacheManager` 仅被 `AppViewModel.loadMapLayers()` 调用（启动/刷新数据加载内部编排：返回 `ScannedRef(shpPath, displayName, meta)`），以及删/改名/覆盖后的 `invalidateLayer(dir)` 点（`AppViewModel.kt:3228/3285/3407/3537`）；`presentation/` 下无任何文件 import `LayerCache*`，无 `queryBbox/LayerCacheQuery/expandForRtree/rtree` 调用。**未接点选/选层/渲染 UI**——点选仍走既有 `hitTestSpot` + `VectorSpotLayer`，采集选层仍走 2a-3 `MapCollectRules.isCollectable(layer)` 读 `MapLayer.shpMeta`。唯一数据流影响：`shpMeta`（可采/只读原因/要素数/crs/nameField）现在由缓存加载结果还原（与文件扫描同值；`layers` 表 14 列即为还原 `ShpLayerMeta` 而设），属数据加载内部实现，UI 代码零改动。结论：**不退回、不归 2a-3 验收**。
- **确认②（L-11 首次建库 1.1~1.4s 是否阻塞首屏）**：**不阻塞首屏**。`MainActivity.setContent` 直接挂 Compose，`loadMapLayers()` 在 `viewModelScope.launch` 内把 `layerCacheManager().load()` 放 `Dispatchers.IO`（`AppViewModel.kt:3529-3562`），`_mapLayers` 初值 `emptyList()`，无 loading 门/无 Splash 等待条件；地图页照常首帧渲染，图层 StateFlow 到达后更新（缓存命中 ~0.5~0.6s / 首次 ~1.1~1.4s）。`restoreDataShpLayers()` 亦另起协程异步。**留观察项**记录（首帧暂无 SHP 图层叠加的延迟 0.5~1.4s，不阻塞、不做门槛；两段式异步建库不前置）。若后续真机大库首次明显变慢再议。
- **确认③（2a-3 最终状态 + 2a-2/2a-3 合流）**：确认 2a-3 终态 = SHP 导入复制五件套+sidecar 到 `JonyMap/data/<层>/` 并注册 `MapLayer(SHP)`，进图层管理与采集选层；非空可选、空层置灰（`空层 · 块3手绘开放`）、混合/Z·M/非 4490/缺名称只读置灰（`ShpImportRules.classify` + `MapCollectRules.isCollectable`）；2a-2 缓存 `LayerCacheManager` 读同一 `dataRoot`（与 `ShpLayerStore` 共用校验器 `inspect/scan`）并把 `meta` 回填 `MapLayer.shpMeta`；**加载链已合流，块3 基于同一份 `JonyMap/data/<层>/` 文件组，不双份**（写回后 `invalidateLayer`，下次加载指纹重扫，内存刷新走 `ShapefileImporter.build` 同源）。
- **块3 纸面（先纸面、确认后落码）**：`docs/块3_最小变更面与单测清单_采集手绘追加写回_纸面方案.md`——只做追加 1 条新要素（手绘点/线/面 → 写回 shp/shx/dbf + sidecar `updatedAt`），保留原要素与字段结构；不做选择/顶点/移动/删除/修边/分割/拓扑；约束同几何类型、混合/Z·M/非4490/无法解析只读拒绝、空几何/自相交/点数不足 `EditGeometry` 拒绝、沿用原字段 `NAME/F001…`、UTF-8+cpg、超长按字节拒绝；写回安全=临时目录写全→回读自检（要素+1、原要素不变）→原子替换（目录交换 .bak/.tmp + journal 启动恢复）→失败回滚清临时；`_2/_3` 不覆盖；写前/提交前双检并发；SHP 头/记录、SHX、DBF（recordCount/0x20/填充/尾 0x1A）字节级规则与单测逐项；纸面 §7 列 6 项待确认（交互手势、空层首要素入口、字段默认值、DBF 头日期、cpg/0x1A 边界、面环方向）附推荐。落码批次拟 `d007`。
- **下一步**：用户确认块3 纸面（尤其 §7 六项）后再落码；旧仓 0.8.16 不碰；2b/RTK/ARCore 不碰。

### 2.12 2026-12-21 块3 拍板落码（d007）+ 验收关账

- **拍板（§7 六项 + 三个写死项，用户 12-21 确认）**：① 交互=地图落点手绘+写回失败保草稿不退采集态；② 空层放开可选/可手绘，置灰只留混合/Z·M/非4490/缺名称/缺cpg；③ 字段=名称自动 F0001 递增（`max(最大F号,已有数)+1` 起步、碰撞忽略大小写递增、按列宽收窄/拒超长），其余空值全空格不弹表单；④ DBF 头日期保留原值只改 recordCount，新记录日期写死旧记录逐字节不变；⑤ 缺 cpg/缺 prj/非 4490/cpg 非 UTF-8 一律只读拒绝不替补不转码，旧 DBF 补 0x1A 只追加尾标；⑥ 面自动闭合+外环顺时针、相邻重合/自接触拒、只追加单外环面、点数/零面积/零长度按 EditGeometry 拒不 buffer(0)。写死：`.bak`+journal 启动恢复（原六件组 md5 不变/半套临时清理/单测注入）；写前+提交前指纹双检（外部改动拒绝写回不覆盖）；写后重建内存层+featureCount+1+invalidateLayer(dir)。
- **落码**：core（`EditGeometry` 面闭合顺时针/线闭合环拒、`CollectAppendRules` 写前门+名称候选、`CollectAppendFlowRules` 手绘状态机、`ShpImportRules` 空层放开+cpg 门）→ data（`ShpRecordEncoder`/`DbfRecordEncoder`/`ShpLayerAppender` 原子交换+自检+指纹双检+启动恢复、`ShpLayerStore/Importer/LayerCacheManager` recoverPendingSwaps 接入）→ UI（`CollectDraftOverlay` 草稿层、`MapScreen` 手绘流程+提交/回退/完成三态、`AppViewModel.appendFeatureToShp` 重建内存层+invalidateLayer、`AppNavHost` 接线）。**零新第三方依赖；包名/namespace 不动。**
- **与纸面的差异（如实落账，4 处修复）**：
  1. `DbfReader.open()` 读头流泄漏（`DbfHeader.read(streamFactory())` 不关）→ Windows 下锁文件导致追加目录改名失败；改 `streamFactory().use { … }`（d007 单测实证）；
  2. `ShpLayerAppender.isSafeJournal` 自相矛盾（`plain()` 的"不以 . 开头"套在 tmp/bak 上 → 所有合法 journal 判坏、恢复永不执行）；重写守卫：base 禁 `.` 开头，tmp/bak 按设计必须 `.` 开头；
  3. `append()` 并发恢复竞态（F-07 实证）：第二个调用者的 recoverPendingSwaps 会删掉第一个调用者正在写的 `.tmp` → 改为 inFlight 先占位、锁内恢复；
  4. `EditGeometry.validateLine` 加线首尾重合检查（JTS isSimple 对闭合环返回 true 会漏拦 → SELF_INTERSECTION「线首尾重合（闭合环），请改用面图层」）；selfCheck 读临时 shp 的流显式关闭（sequence{} 不拥有流）。
  5. **B3-01 阻塞修复（验收实测）**：`SpotTapOverlay` 挂在 `DisposableEffect(vectorLayers, selectedSpot, …)`（key 不含采集态），闭包捕获挂载时组合的 `onMapTap`；`collecting/collectTargetLayer` 是组合期 val（快照）→ 落点读到旧值恒不进手绘分支。修复=`rememberUpdatedState`（tap 回调始终调最新组合 onMapTap）。教训：**effect 里的 lambda 引用组合期 val 时，凡 key 不覆盖的状态一律 rememberUpdatedState**。
- **单测**：新增 6 组 48 例（EditGeometryTest E-01~10、CollectAppendFlowRulesTest A-1~8、CollectAppendRulesTest J-01~09、ShpRecordEncoderTest B-01~06、DbfRecordEncoderTest B-08~12、ShpLayerAppenderTest R/F/C/A 15 例）；旧测更新（ShpImportRulesTest 空层放开、MapCollectRulesTest C-04/C-08、CollectMenuRulesTest U-05、ShpLayerImporterTest I-10、MapCollectRulesMetaTest C-10b）。全量 **229 文件 / 2196 例 / 0 失败 / 0 错误 / 2 skipped**（基线 223/2141 → +6 文件 +55 例）。
- **质量门与出包**：compile → 全量单测 → assembleRelease → zipalign → apksigner（cert `2eec4ccb…8efb6`）→ sha256 `ca2102f7979356e0b4f350d2f2cf403731ffbad9b05d3041653ad6dbef972501`（首包）/ `f250c75427e40c382ab3a6bb0f5a9ef666d10a7f09f2537ffbe83ec69af8d2d3`（B3-01 修复包）→ dex 抽查全 HIT（`dexdump_full.txt`）。
- **模拟器验收（ttcj_api30；证据 `d007/report_block3.md`）**：
  - B3-01 PASS：空层手绘首要素 `ui_append_ok feature=1/0+1 name=F0001`，落点被手绘分支消费（点选链不触发），选层栏要素数同步；
  - B3-02 PASS（23/23）：面层追加 F0003/F0004，PC 独立解析（`b3_02_verify.py`）：旧记录区逐字节不变/头变化仅 fileLength+bbox/新记录闭合顺时针/DBF recordCount+1 头日期保留/新记录全空格字段/无残留。途中：夹具 recordNo 重复被写前门正确拒绝（修数据不修判定器）、SELF_INTERSECTION 正确拒 ×2；
  - B3-03 PASS：wgs84/zm4490/noname4490 置灰不可选；非 SHP 目标 `HINT_ONLY_SHP` 无设备负样本（7 层全 SHP），分支为 UI 直译不构成缺口；
  - B3-04：设备级无法在 446~667ms 写入窗口注入指纹后改动（input 延迟 >450ms）；门由 F-02 单测钉死（afterWrite hook 同窗口注入 → FILE_CHANGED 不覆盖）；设备实证 touch 改 mtime **不误拦**后续追加；
  - B3-05 PASS：崩溃残留两形态（base 在位→清残留 / base 缺失→bak 回滚）日志命中、残留全清、数据完好；
  - B3-06 PASS：追加即 `失效缓存：empty4490`；重启「复用 5/重扫 2」重扫恰为两个被追加层；再重启「复用 7/重扫 0」。
  - 收尾：data 基线 42/42 md5 一致（`md5_final_check.txt`）；模拟器已关。
- **下一步**：真机趟（块3 全流程按模拟器口径）；块4（选择/顶点/删除等编辑）不排期不预研；旧仓 0.8.16 不碰。
- 证据：`D:/work/tem/JonyMap/d007/`（report_block3.md、final_gate.log、unit_test_counts_fix1.txt、apk_sha256_fix1.txt、compile_fix1/test_build_fix1.log、dexdump_full.txt、b3_02_verify.py+result、md5_*、dump_*、截图）。

- **完成钮行为复核（用户拍板块，2026-12-21，commit `9e07c50`）**：d007 报告中 F0003 归因「完成钮未提交草稿触发计划外提交」**系误报**——实况是完成钮被 BLOCK_UNCOMMITTED 正确拦截（toast+保持采集态），F0003 由后续 tap「手绘」（草稿非空态正常 Submit 路径）触发；`ui_submit`/`onAppendFeature` 唯一入口在 DRAW 分支 Submit，DONE 分支无写回路径，行为本就符合 §7-1。按拍板补钉：A-5b（DoneAction 枚举成员集钉死，增写回成员即编译失败）+ A-5c（写回动作仅手绘钮路径）；`HINT_UNCOMMITTED` 文案改拍板口径「有未提交草稿，请先点手绘提交，或回退/取消」。全量单测 229/2198/0/2；模拟器复验拒退分支 PASS（md5 不变、无 ui_submit、采集态保持、清草稿后退出）；APK sha256 `8b9dd6ec…4665`，LOCAL=REMOTE=`9e07c50`。**确认记录**：DbfReader.open/ShpRecordReader 关流属读链小修不影响 2a-2/2a-3；isSafeJournal 与并发恢复修复有单测覆盖；B3-04 设备级窗口由 F-02 单测钉死（用户接受，不阻塞真机）；基线 42/42 已恢复。

- **真机趟关账（2026-12-22，LYA-AL00/Android 10，包 `8b9dd6ec…4665`，零代码改动）**：六项全过——① 空层首要素/非空点·线·面追加（empty4490 0→2、xiaoban4490 2→3、line4490 0→1、newpoint 0→1；夹具 recordNo 重复被写前门正确拒→修数据不修判定器）；② 拉回 PC 独立字节校验 **51/51**（旧记录区逐字节不变唯一差异=recordCount、SHX 偏移逐条对上、DBF 头日期保留/NAME 左对齐/恰一个 0x1A、面 5 点闭合顺时针、prj/cpg 不变、sidecar updatedAt 更新；`real_verify.py`）；③ 置灰层不可选；④ touch 不误拦（F-02 钉死窗口内注入）；⑤ 重启缓存「复用 6/重扫 2」→「复用 8/重扫 0」；⑥ 测试层清理+基线 42/42 恢复（`md5_real_final_check.txt`）。**夹具教训**：sidecar `geometryType` 枚举是 `LINE` 不是 `POLYLINE`，造错会被 LayerSidecar 解析拒→inspect null→不进列表（PC 临时诊断单测二分定位，跑完即删）。**调试教训**：uiautomator dump 对 Compose 滚动列表屏外节点会截断/给 (0,0)，选层栏"缺层"先滚动再断言。

### 2.13 2026-12-22 采集面板改版拍板（完成策略改版 + MapZone 式底栏 + 选层并入图层管理）

- **拍板（用户 12-22，含两次追加批复）**：
  1. **完成策略改版（推翻块3 §7-1「完成遇未提交草稿拒退」）**：删 BLOCK_UNCOMMITTED——「完成」钮草稿非空（点数 > 0）→ **提交写回，成功后退出采集态**；写回失败保草稿、保持采集态；空草稿直接退出。「每次完成前只保证最后一个图斑」：点层再点替换（两点后完成=保存最后一个）；写回入口唯一在「完成」/✕（A-5c 钉死，旧「只有手绘提交才写回」一并作废）。
  2. **手绘钮改两态绘制开关**：进入（草稿非空保留继续追加）/ 暂停（保留草稿不写回），删 Submit/StopNoWrite 三态。
  3. **采集态底部通栏工具面板**（对齐 MapZone `fragment_create_tools`，样式参考 D://work//林地通 反编译源码）：上层行 50dp = 图层选择（几何图标+层名+下拉▼，▼紧跟层名不远离——用户批复；右上角 ✕ 关闭=等同完成语义）；下层行 48dp = 工具横排（手绘/轨迹/中心/回退/完成，图标上文字下）。
  4. **悬浮「采集」钮深色半透明底**（0xFF0C1410/82%，与「属性」底栏同款；MapZone 参照 #99000000），不再白底。
  5. **选层栏灰层过滤**：不可采层（混合/Z·M/非4490/缺名称/缺cpg）不再进「选择采集图层」列表，显示不受影响。
  6. **选层并入图层管理面板（用户追加批复：编辑目标层=图层管理器现有的层，删独立选层弹窗）**：独立 CollectLayerPicker 删除；「采集」钮/底栏采集/面板图层行 ▼ 一律打开图层管理面板；可采层行菜单首位「采集」入口（onCollectLayer → collectTargetId，采集态中点击=换目标层）；置灰层无此项（实测 noname4490 菜单无「采集」）。
  7. **新建只做 SHP**：确认为现状（LayerDraft→ShpLayerStore.create 空 SHP 六件组），无代码改动。
- **落码**：CollectAppendFlowRules（DoneAction=EXIT/STOP_DRAWING_AND_EXIT/SUBMIT_AND_EXIT、DrawAction=Start/Pause）→ MapScreen（finishCollect 统一完成/✕ 入口、CollectPanel 接线、采集入口三处改开图层面板）→ CollectToolbar 重写（CollectPanel+CollectPanelBg+geometryIconOf）→ CollectLayerPicker.kt 删除 → LayerManagerPanel（onCollectLayer 参数+可采层「采集」菜单首位，SHP/GeoJSON 分支）→ CollectMenuRules（面板行高常量 50/48）。
- **单测**：A-1 改两态 / A-5 改「有草稿提交后退出」（含暂停态提交）/ A-5b 值域钉死（枚举成员集=EXIT/STOP_DRAWING_AND_EXIT/SUBMIT_AND_EXIT，n>0 必产 SUBMIT）/ A-5c 写回动作仅完成钮路径（手绘两态钉死）/ A-6 删 HINT_UNCOMMITTED 断言；U-03 面板行高常量。全量 **229 文件 / 2198 例 / 0 失败 / 2 skipped**。⚠️ 教训：单测 JVM 无 kotlin-reflect，`sealedSubclasses` 直接 KotlinReflectionNotSupportedError——枚举/密封类成员集钉死要用显式断言不用反射。
- **模拟器验收（ttcj_api30，包 sha256 `cb192a94…d9f8`）**：采集钮深色半透明 ✓；面板结构（图层行+▼紧跟层名+✕右缘 / 工具横排）✓；点层 2 落点 → 完成 → `ui_submit points=1`（保最后落点）→ F0001 → 自动退出 ✓；✕ 同语义（F0002 提交退出）✓；图层行 ▼ → 图层面板换层（层名即时切换）✓；「采集」钮 → 图层面板 → empty4490 菜单「采集」→ 采集态 → 完成追加 F0001 ✓；noname4490 菜单无「采集」✓；基线 42/42 恢复 ✓。途中误改 LayerManagerPanel 运行时层分支菜单（python 行脚本误伤）→ git diff 全量核对逐处恢复，教训：**批量行脚本改动后必须 git diff 全量核对，不许只看目标区块**。
- **下一步**：真机趟（本轮四项 UI 改版按模拟器口径复验）。

### 2.14 2026-12-22 真机趟现场两条拍板 + 真机复验关账

- **拍板一：采集/编辑只专注 SHP，KML 不做采集编辑入口**（用户 12-22 真机趟现场）：图层管理器里还有 KML 文件，为不做复杂**暂不对 KML 进行采集/编辑**——除非代码全面兼容，否则不做 KML 的编辑。现状核对（零代码改动）：KML/KMZ 运行时层分支行菜单不含「采集」（`采集` 仅 SHP 与 GEOJSON 分支添加，LayerManagerPanel :358-361 / :443-445）——已符合。GeoJSON「采集」系此前拍板既有项，本条不涉及、不动。后续放开 KML 须先补 KML 写回链路评估。
- **拍板二：工具栏高度压低**（用户 12-22 真机目视批复）：「编辑工具栏高度尽量像 MapZone 一样低一点，不要这么高」。落码：PANEL_LAYER_ROW_DP 50→**44**、PANEL_TOOLS_ROW_DP 48→**42**（低于 MapZone 名义 50/48），CollectToolbar 收紧（去工具行行级垂直 padding、item padding 4→0、图标 20→18dp、文字上距 2→1dp）。实测真机（LYA-AL00@4x 密度）面板总高 448px→356px（约 -20%）。U-03 同步钉 44/42。
- **真机复验（LYA-AL00 / Android 10 / 包 panel2 `9eb48c37…0aa77`）**：
  1. 采集钮深色半透明 ✓（像素采样 RGB≈(20,33,20) = 0xFF0C1410@82% 叠地图）；项② 采集钮→直接图层面板（无独立选层弹窗）✓；项③ 可采层行菜单首位「采集」（empty4490/paneltest）✓；项④ 置灰层无「采集」（noname4490/t1500）✓；项⑤ 新建无格式选择仅 SHP 点/线/面 ✓；
  2. 采集态面板结构（压低后）：图层行（▼ 紧跟层名 x=450→458 + ✕ 右缘）+ 工具横排（手绘/轨迹/中心/回退/完成）✓；
  3. **完成自动提交退出**：手绘 Start（`ui_draw_start draft=0`）→ 落点×2（点层替换）→ 完成 → `ui_submit points=1` → `追加成功 F0001 (49ms)` → 自动退出采集态 ✓（shp 100→128B）；
  4. **✕ 同语义**：重进 → 手绘 → 落点 → ✕ → `ui_submit points=1` → `F0002 (37ms)` → 退出 ✓（shp 128→156B）；
  5. **▼ 换层**：采集态点图层行 → 图层面板 → empty4490「采集」→ 目标层即时切换 ✓；空草稿完成 → 直接退出且 empty4490.shp 原样（md5 不变）✓；
  6. **PC 独立字节校验 paneltest 六件组 29 PASS / 0 FAIL**（paneltest_verify.py：shp 头/逐记录/shx 索引对齐/dbf 字段表与逐记录/sidecar/cpg/prj 与基线原件一致）。⚠️ 教训两条：SHP 头 version@28:32、shapeType@32:36（不是 4:8）；EPSG:4490 的 WKT 名不含字面 "4490"（GCS_China_Geodetic_Coordinate_System_2000），prj 校验应比对基线原件；
  7. 基线 42/42 复核 0 diff；测试层 paneltest 经用户拍板删除，设备恢复 7 层 42 文件。
- **质量门**：定向单测过 → 全量 **229 文件 / 2198 例 / 0 失败 / 0 错误 / 2 skipped** → assembleRelease → zipalign → apksigner → sha256 `9eb48c37faf16bfde589f784900d7e089b26bd6596c098387d3a548fc940aa77`（`JonyMap-1.0.0-panel2.apk`）。commit `2d569f7`，LOCAL=REMOTE ✓。
- **真机趟插曲（如实记）**：① 真机 big1500 层 11:29:54 被人工写回 1 个点（上轮跑完后有人用过 app），经用户确认恢复 d006 原件后复验；② 手机两度进 PIN 安全锁屏（screencap 因此 0 字节），解锁后续跑；③ 列表遗留幻影层 t1500（SHP 点/1500 要素/源文件已不在 /sdcard/JonyMap/data，上轮真机趟 dump_real10 已存在）——非本轮改版引入，留观察项。

### 2.15 2026-12-22 下午追加拍板四条（编辑入口对齐 MapZone 最终形态）· 质量门 · 真机复验关账

- **拍板一：编辑下拉只读「地图上眼睛打开」的可采 SHP 层**（用户：不是所有加载的 shp，是眼睛打开的；全关时点编辑提示「没有可以编辑的图层」）。落码：`MapCollectRules.editDropdownLayers(layers, isVisibleOf)`——可见性注入 `VectorLayerPrefs.Flags.visible`（SHP 眼睛按层名存 prefs，不在 MapLayer.isVisible）；空列表 toast=`NO_EDITABLE_LAYER_HINT`（原文「没有可以编辑的图层」）。MapZone 口径对齐：`ShowEditableLayersPopupWindow` 只列 `G()+v()`。
- **拍板二：点「采集」钮直接弹两层工具面板，独立下拉选层面板删除**（用户：单独的选择面板多余；跟 MapZone 一样直接出两层面板，上面一层选编辑图层）。落码：新增 `collectUiOpen` 状态——点采集钮/底栏采集 → 面板打开（未选层时图层行显示 `CollectMenuRules.LABEL_NO_TARGET`=「未设置当前编辑图层」，MapZone `status_layer_none` 原文）；选层经面板图层行 ▼ 的 `CollectLayerDropdown`（MapZone `ShowEditableLayersPopupWindow` 复刻：宽 200dp、行高 45dp、最多 5 项、行=3dp 选中指示条(蓝 0xFF1191CB)+几何图标+层名）；采集态中有草稿换层先确认（MapZone k0 原文案「图形采编中，是否放弃本次正在编辑的图形？」，继续编辑/放弃并切换）；图层管理器行菜单「采集」项删除（onCollectLayer 参数移除）。
- **拍板三：眼睛全关时点编辑只弹提示、不弹编辑面板**（用户追加）：空列表 → 仅 toast，`collectUiOpen` 不置位。
- **拍板四：①下拉/面板图标与图层管理器同一套**（点 Adjust/线 Timeline/面 Square，LayerManagerPanel.shapeIconOfFeatures 同源）——用户：编辑图层图标和图层管理器要一致；**②「未设置当前编辑图层」前面的占位图标去掉**——未选层时图层行只有文字+▼+✕。
- **单测**：C-10 编辑下拉只列眼睛打开的可采 SHP 层（含 prefs 注入口径 + 全关空列表 + 提示文案钉死）；A-7 未选目标层点手绘提示先选层；U-03 追加 LABEL_NO_TARGET。全量 **2200 例 / 0 失败 / 0 错误 / 2 skipped**。
- **真机复验（LYA-AL00 / panel4 sha256 `473c1056…3dc5`）**：眼睛全关 → 采集钮 → toast「没有可以编辑的图层」且面板不弹 ✓（p4_t3 截图）；开眼 → 采集钮 → 两层面板直接弹（图层行「未设置当前编辑图层」、行首无图标节点 dump 实证）✓；图层行 ▼ → 下拉只列眼睛打开的可采层 ✓；选 big1500 → 行=◎图标+层名+▼紧跟+✕右缘 ✓；✕ 空草稿退出 ✓；基线 42/42 零差异 ✓。途中误判记录：眼睛「回弹」系面板列表滚动导致固定坐标点错行，prefs 实现无缺陷（VectorLayerPrefs=SharedPreferences+StateFlow，重启后状态保留已实证）。
- **APK**：`JonyMap-1.0.0-panel4.apk`（最终）为关账包；panel2/panel3/dropdown 为中间迭代包（sha 见 d007/apk_sha256_*.txt）。


### 2.16 2026-12-22 晚拍板三条（手绘默认选中 / 点层落点即写回 / 选中面板加删除钮）· 落码 · 真机验收关账（d008）

- **拍板一：选择编辑图层后手绘默认选中（有选中高亮），不用每次去点**（用户 12-22 晚，参照 MapZone）。MapZone 参考：CreateToolFragment.Q0()（sketch 模式互斥高亮，选中=蓝色渲染）。落码：CollectAppendFlowRules.DEFAULT_DRAW_ON_LAYER_SELECT=true + LaunchedEffect(collectTargetId) drawMode=true；MapCollectRules.CollectTool 加 selected 字段 + toolbar(drawSelected)；CollectToolItem 选中色 = CollectMenuSelectedBar（0xFF1191CB，与下拉选中指示条同一支蓝）。
- **拍板二：点层手绘点地图直接写入，不等「完成」、无写入成功提示**（用户：地图上已经有点了；只有线/面需要「完成」收尾）。落码：CollectAppendFlowRules.autoSubmitOnTap(drawing, type)=drawing&&POINT + needsDoneButton；MapScreen.onMapTap 点层分支直接 onAppendFeature——成功后 drawMode=false、退出采集态（collectTargetId=null）、pendingAutoSelect=图层名 to (featureCount-1)，等内存层重建完成 onSelectVectorSpot 选中新点（「当前点是被选中状态」），失败 toast 不退。线/面仍走草稿+完成（原口径不动）。
- **拍板三：底栏「属性」旁加「删除」钮，可删除选中图斑/点**（用户补充：删除不在编辑工具板，是要素选中后的面板里，和 MapZone 一样）。MapZone 参考同位置策略。落码：MapBottomBarRules.ACTION_DELETE + actions(hasDeletableLayer)（选中 → [属性, 删除]，删除只对 SHP 直读层开放——KML 不做编辑 §2.14 边界）；MapScreen 删除钮 → pendingDelete 确认弹窗（「删除「<id>」？删除后不可恢复。」，误触保护）→ onDeleteFeature；数据层新建 **ShpLayerDeleter**（data/layer/ShpLayerDeleter.kt，与 ShpLayerAppender 同一条安全链：recoverPendingSwaps + 同层单飞 + 写前门 checkWritable + 指纹双检 + 临时六件组 + 回读自检 + journal 原子交换；shp 剩余记录重编号内容逐字节不变、shx ShxBuilder 重建、dbf 头 recordCount-1 删对应行、bbox 取剩余并集/空层全 0）；AppViewModel.deleteFeatureFromShp（删后重建内存层 + featureCount-1 + invalidateLayer + 清选中回调）。DeleteFeatureResult（core/layer，Deleted(featureCount)/Rejected）。
- **随手优化**：lastCollectTargetId——退出采集后重开面板自动恢复上次编辑层（含两处采集入口），不重复选层；完成/✕ 空草稿退出后同样恢复。
- **单测**：A-9 点直写/完成必要性、A-10 默认选中、C-11 toolbar 选中互斥、U-04 删除可用性（KML 灰显）、U-01b/U-02 更新为 [属性,删除]、U-07 menu 透传；**ShpLayerDeleterTest 11 例**（D-01 删首条剩余字节不变+重编号、D-02 删末条、D-03 删到空层仍可再追加、D-04 面层、R-01 下标越界、R-02 缺 cpg、R-03 外部改动、R-04 改名失败、R-05 自检注入、R-06 回滚、R-07 目录穿越、R-08 journal 恢复）。全量 **4434 例（debug+release 双轮=2217×2）/ 0 失败 / 4 skipped**（+17 例）。
- **⚠️ 元教训两条**：① 拷贝工具函数逐字节核对——writeLeInt 第 4 字节误写 (v and 0xFF) 应为 (v shr 24)，DBF recordCount 补丁成 0x01000001，自检把住没出包（自检设计目的达成）；② 测试夹具断言的固定值要按构造器实算（DBF headerLength=32+32×N+1 不是 32；面层 1 环=1 条记录要与 dbf rows 数一致）。
- **真机验收（LYA-AL00 / 3EP0219925005690，包 sha256 d8affabd…a8691）**：选层 newpoint → **手绘默认蓝色高亮** ✓（截图 d008_panel_crop）；点地图 → ui_point_tap_submit → 追加成功 F0001（23ms）→ 面板自动退出、无成功 toast、信息卡 newpoint/F0001/坐标 选中、底栏 [属性|删除] ✓（d008_bar_crop/d008_info_crop）；删除钮 → 确认弹窗 → ui_delete 46ms → shp 128→100B、dbf 321→66B、底栏随选中清空收起、地图点消失 ✓（logcat ui_delete_ok remaining=0）；重开采集钮 → 面板自动恢复 newpoint（不再「未设置当前编辑图层」）✓。沙盒层 newpoint（空点层）验收，big1500 等真数据零触碰。17:16:25 出现一次设备侧并行删除操作（真机在用户手中，链路成功：删除剩 0 → 我方 17:16:45 落点回 1 条），如实记。
- **APK**：JonyMap-1.0.0-delete_point.apk sha256 d8affabd763ecd96ecc51be867519365ecbae981875ffef8999e52cf3eda8691（cert 2eec4ccb…8efb6 与历史一致）。

### 2.17 2026-12-22 治理拍板：账本体系正式命名「软件工程治理体系」并补齐追溯（不改历史）

- **用户拍板六条**：① docs 新增《项目治理与追溯说明》（定义 ADR/路线图/Backlog/质量门/基线/证据索引/分叉继承；单一权威入口 = 本项目 decisions.md + 文档索引 + 目录注册表；旧仓只引用分叉基线，不互写账）；② decisions 增加状态口径 Proposed/Accepted/Superseded/Deprecated/Rejected，临时想法只进 Proposed/待裁定池，拍板后追加 Accepted，旧条不改；③ 建立追溯表：块/子块 → 决策号 → commit → APK sha256 → 证据目录 → 验收结果 → 状态，一行一块；④ 明确 DoD：纸面确认→落码→全量单测→dex/资源抽查→签名/SHA-256→LOCAL=REMOTE→执行单/证据→关账，缺一不关；⑤ 旧仓封板写清：0.8.13(73) / `9653af7` / tag `v0.8.13-camera-final`，旧 decisions 归档只读，JonyMap 引用写「旧:Rxx」；⑥ 后续临时想法先进待拍池，归因更正/误报按 Superseded/更正条追加。
- **落件**：新增 `docs/项目治理与追溯说明.md`（§0 权威入口 / §1 七要素 / §2 状态口径 / §3 DoD / §4 封板与继承 / §5 追溯表挂接 / §6 待拍池工作流）；新增 `docs/追溯表.md`（分叉基线~本条共 13 行，R 号时期写 R1~R4、§2.9 起写节号）；本文件头部加状态口径注 + 文末设「待裁定池」；`docs/文档索引.md` 登记两件。
- **现状核对（拍板前审计）**：治理体系分项目后在 JonyMap **已在执行**——decisions R 账本、文档索引（继承件只读+旧:Rxx 引用）、目录注册表（d001~d008 占号）、封板锚点、对照可优化项台账（Backlog 性质）、质量门逐批实践均在；缺口 = 无治理总纲定义文件、状态口径未成文、追溯链分散无单表、DoD 未成文、待裁定池有名无实（标题有正文无池）。本次拍板补齐五项缺口，历史条目零改写。
- 状态：**Accepted**（拍板即生效）。

### 2.18 2026-12-22 导入前五条现状盘点落账 + 三项目导入策略只读调研 + 纸面草案（d009 · 零代码）

- **性质**：只读调研+纸面；不改 core/app、不出包（边界按用户拍板）。证据 `D:/work/tem/JonyMap/d009/`（research_notes.md 含全部代码行号与参考库行号）。
- **五条确认结论**（现状盘点，代码行号见 d009）：
  1. **唯一值来源**：删除确认里的「F0001」= DBF **名称字段（nameField）自动编号值**，非独立系统ID（生成规则 `max(已有最大F号,要素数)+1`，`CollectAppendRules.kt:29-37`）。**选择图斑、删除、拍照目录三处取同一键** = spotId = nameField 列值（选中 `SelectedFeatureResolver`；删除确认 `MapScreen.kt:1331/2445`；照片目录 `DCIM/JonyMap/<图层>/<spotId>/` `SpotPhotoDirectory.kt`）。导入层 nameField=首个 C 型字段，无则 spotId=null 纯渲染（`ShpImportRules.kt:129-133`）。
  2. **删除编号现状会复用**（缺口确认）：编号每回从 DBF 现值推算，删最大号/删空后回落——sidecar **无** nextId/maxUsedId（`LayerSidecar.kt:23-35`）。本轮拍板：sidecar 增加 nextId/maxUsedId，追加/分割取 maxUsed+1，删除不回收不复用、删空再追加继续递增；补单测（T1/T2/T3，见纸面 §6）。
  3. **删除照片目录现状=保留不级联**：ShpLayerDeleter 触碰面仅矢量六件+tmp/bak/journal，无照片路径引用（`ShpLayerDeleter.kt:37-41/117-128/206-211`）——现状即拍板口径，**无单测钉死**→补 T6（字节级）。孤儿目录清理策略待定。
  4. **点直写无反馈现状**=12-22 拍板②有意为之；风险=误触无感知+无撤销重做。落账风险；轻量反馈形态=待拍 F，撤销重做范围=待拍 G（独立件不进本批变更面）。
  5. **重开面板恢复上次编辑层**确认为 12-22 新增 UX（Accepted）；17:16:25 删除日志定性**设备侧手动操作（设备侧验证）**非误触；d008 数据操作全部限于 newpoint 沙盒，big1500 零触碰，基线 42/42 未变（设备 18:46 未连接，磁盘结论引用 d008 记录）。
- **三项目调研落档**：`docs/导入策略_三项目借鉴调研.md`。核心结论：MapZone = OBJECTID max+1 不复用（`ProcessDataUtil.java:554-561`）+ **MZGUID 要素级唯一值挂接照片**（`DynamicFormActivity.takePhoto` 空值报错不静默；`ToolBoxHelper.H/T` 目录命名+附件设置）+ KML 导入**强制生成 mzguid 列**（`ImportKMLActivity.d0`）+ FS_DELETE_RECORD 删除回收站；ttcj = 导入 native 不可用、照片=无人机 EXIF 坐标匹配（场景不同）、ShpTemp.temp 交换写回与本仓同思路；SUC = GDAL/jeo 直读不入库（依赖 so，不可用）。借鉴判定：口径级可借鉴 5 条（max+1 不复用/无唯一值生成补齐/缺失报错不静默/唯一值字段=设置项/坏记录跳过计数回报），实现全部自研。
- **纸面草案落档**：`docs/导入与系统唯一值_最小变更面与单测清单.md`——已定口径 5 条 + 设计骨架（§4 删/分割/合并 ID 规则表）+ 最小变更面全集 M1~M9 + 单测 T1~T9 + 验收口径；**待拍项 A~G 单列不填默认值**（A 系统ID 形态与存储 / B 存量层兼容 / C 切换后历史照片目录 / D KML 是否开放采集 / E 分割合并规则锁定 / F 点直写反馈形态 / G 撤销重做范围）。**用户确认后才落码**。
- 状态：**Accepted**（五条盘点结论与调研落账即生效；A~G 待拍=Proposed 进待拍池）。

### 2.19 2026-12-22（晚·二）存储与工程管理三项目只读调研 + 大数据缓存对照（零代码，未提交）

- **用户委托**：调研林地通 ZDB / ttcj DBX / mapcore 直读，定「库＋工程＋大数据缓存」方案——回答「继续 SHP 真相＋SQLite 派生缓存，还是转向数据库主库/工程化存储」「大数据是否需要先导入 DB 缓存」。边界：只读、不改码、不出包、**不提交**、不复制源码/私有 so、不反编。
- **三项目核心发现**：
  - **林地通 ZDB = SQLCipher 加密 SQLite 单文件主库**（`bj/MzSQLiteDatabase.java:19-24` openDatabase 带 w.ZDBPASSWORD；一切库皆 .zdb；附件=独立 adjunct.zdb 外链路径非 BLOB `br/AdjunctSqliteDatabaseHelper.java:18,26-28`；工程表 FL_SYS_TABLE/TABLEMETADATA/GEODATASET（S_TABLE_NAME/S_GEOMETRY_COLUMN/L_SRID/L_TYPE）；FS_DELETE_RECORD 回收站；工程=目录+每工程一 zdb；大数据=native 引擎游标流式（`no/FeatureLayer.java:410-470` 每 5 条查取消+Drawable 缓存+2.5d 简化）；mzShapeIO=native SHP↔ZDB 双向桥+libgdaljni）。**判定：不可搬**——SQLCipher/native/GDAL 全踩边界。
  - **ttcj DBX = 明文 SQLite（先核对后下结论）**：res/raw 下 project/config/mapbase/template 等 .dbx 头 16 字节逐个验证 = SQLite format 3；proj.db=EPSG 投影库（30 表）。**工程注册表 T_Layer 最值得抄**（Visible/Selectable/Editable/LabelField/UniqueValueField/渲染配置全在一行），T_Project 存工程级坐标系统七参。**要素数据=SHP 文件本身**（`k/k.java:497,513` .shp/.prj/.cpg + ShpTemp.temp 交换写回）——**注册/状态进 SQLite、数据留 SHP 的混合形态，与我们现状同构**；工程分发=zip 包。
  - **mapcore terra = 导入式分块容器**（GDAL 游标读源→ImportJob 并行导入→ChunkedFeatureStore：GridHash 分块+每块索引+LRU 驱逐→ProjectContainer/BlockDirectory；之后引擎只碰容器不碰 SHP）。「20 万不喘」不是 SHP 直读是容器直读；DirectDraw 四级内存预算 64MB/Vulkan/帧泵三态=引擎层不可搬（`tem/d80` 已裁定）。
- **必答结论**：
  - **A（主库形态）推荐方案甲**＝SHP 真相 + 2a-2 缓存 + 新增工程注册层（ttcj T_Layer 式）——理由：ttcj 同构已验证于同类林业外业产品 / 追加·删除·缓存三链是已验证资产（乙丙全作废重写）/ SHP 直开是「外业数据桌面 GIS 二次利用」硬需求 / 边界合规（乙需引 SQLCipher 或 GPKG 库）。
  - **D（先导入 DB 缓存）不必要**：2a-2 按需指纹缓存读侧等价、免导入等待、外部改动（覆盖另存）自动失效；预导入仅在跨层空间查询/全层 AR 常驻/属性统计场景才需要（当前无需求）；数十万级首扫过慢时可选「导入完成后异步预热」，记入待拍 O 附注不预先实现。
  - mapcore 增量可借鉴 = DeltaIndex 块级失效重建（对照我们整层 invalidateLayer，待拍 O）+「无工作即 Stop」帧思想（远期）。
- **落件**：`docs/存储与工程管理_三项目只读调研.md`（三方案对比表+§5 工程管理+§6 附件+§7 大数据+§8 待拍 A~H）+ `docs/大数据加载与缓存策略_对照分析.md`（附录件）+ 文档索引登记两条 + 待裁定池 P-I~P-P 八项。**零代码、零提交**（边界明示不提交，LOCAL=REMOTE 停在 `32827b3`，commit 待用户确认后补）。
- 状态：**Accepted**（调研结论落账即生效）；存储/工程待拍 A~H（=P-I~P-P）**Proposed**。

### 2.20 2026-12-22（晚·三）通图照片存放策略只读核实（零代码，未提交）

- **用户委托**：核实「通图照片放 photo 路径系统相册也能看到」的真实实现。边界：只读、不提交。
- **核实结论**：通图照片 = `<工程根>/Data/<图层名>/Photo/<时间戳>.jpg`（图层级平铺，无唯一码子目录；时间戳命名 `ae.java:523-525`；归档=rename TempPhoto+同名 .txt 定位数据一起改名 `ae.java:449-461`）。相册可见机制 = **targetSdk 26**（`apktool.yml:8`）不触发分区存储 + 每张照片归档后 `sendBroadcast(MEDIA_SCANNER_SCAN_FILE)`（`Tools/j.java:3950-3958`）；截图场景另有 insertImage 双保险（`a/b.java:102-103`）。照片不入库不 BLOB，属性表 SYS_ID 弱关联（`ae.java:396`）。
- **对照判定**：我们照片在 `DCIM/JonyMap/<层>/<唯一值>/`——**DCIM 下系统天然自动索引，相册本来就能看到，问题不存在，无需照做通图低版本做法**（targetSdk 34 下自定义根直写+旧广播在 Android 11+ 不可靠）。可借鉴仅两条：照片旁同名 .txt 定位数据（P-R）、工程名进相册分组名（P-Q）。远期注意：requestLegacyExternalStorage 在 Android 11+ 对 targetSdk 34 失效，届时照片写入需切 MediaStore RELATIVE_PATH（仍可保持 <层>/<唯一值> 形态），记观察项。
- **落件**：`docs/通图照片存放策略_只读调研.md` + 文档索引登记 + 待裁定池 P-Q~P-T 四项。**零代码、零提交**（LOCAL=REMOTE 停 `32827b3`）。
- 状态：**Accepted**（核实结论落账即生效）；P-Q~P-T **Proposed**。

### 2.21 2026-12-22（晚·四）通图 dbx 与 SHP/索引关系只读核实——**结论反转：推翻 §2.19/存储调研 §2.3**（零代码，未提交）

- **用户委托**：上一轮结论「ttcj=project.dbx 注册 + SHP 存要素」与真机观察「工程 data 只有 dbx+journal、无 shp」冲突，只读查清。边界：只读、不提交。
- **反转结论**：**TAData.dbx = 要素主库**（每图层三表：`_D` SYS_GEO BLOB 要素+SYS_PHOTO、`_I` RIndex/CIndex 自定义格网索引+bbox、`_M` 字段模板；建表 `lkmap/c/b.java`）；**Project.dbx = 注册库**（T_Layer 30 列含 UniqueValue 全家桶 + T_Project 坐标系）；**SHP = 导入源/导出产物**，导入（GDAL `l/m.java`→INSERT `l/l.java`:55/:64）转进 dbx 不留副本，导出（`k/k.java`=DataExport_SHP）写用户目录；工程合并/分发=.imp 即 dbx 改名（ProjectMeger:134）。工程目录 = `Data/<工程名>/` 仅 Project.dbx+TAData.dbx（+journal/备份），**与用户观察吻合**。旧 §2.3 是把导出代码误读为存储形态。
- **对方案的影响**：**存储方案结论不变**（维持 SHP 真相 + 2a-2 派生缓存 + 工程注册层，用户已拍板 A~H），但方案甲理由①「ttcj 同构已验证」**作废**；成立理由剩三条：SHP 直开硬需求 / 追加·删除·缓存三链已验证 / 不引库边界。P-I 选项集不变。工程注册层（P-J）借鉴对象改为 T_Layer 表结构设计（含 UniqueValueField/List/Symbol/DefaultSymbol 四列），仍成立。
- **落件**：`docs/通图dbx与索引关系_只读核实.md`（全链路证据 + 修正清单）+ 存储调研 §2.3 顶部修订注（原文存档不删）+ 文档索引登记。**零代码、零提交**。
- **未实测**：真机工程目录未抓取（推论自代码，与真机观察一致）；SYS_GEO 序列化格式未解（不影响我们）。
- 状态：**Accepted**（反转结论落账即生效，旧 §2.19 论据以本条为准）。

### 2.22 2026-12-22（晚·五）**用户拍板：转向自研明文 SQLite 主库**；桌面端只读调研+选型纸面（零代码，未提交）

- **拍板（Accepted，推翻此前「维持 SHP 真相」口径）**：主库=自研明文 SQLite，库放工程路径可见处，SHP 只作导入源/导出产物，库要能拷给桌面端加载；桌面端参考 `D:/vscode_document/TongshanForest` 的 `*.spatial-index.sqlite`。本轮只读调研+纸面，不落码/不迁移/不删 SHP/cache。
- **桌面端调研结论**：`spatial-index.sqlite` = **伴生空间索引非主库**（rt_<slug> rtree+wkb_<slug> WKB 外置(EPSG:4326)+meta 指纹，props 只建不填，无属性/规则/工程概念；真相仍 SHP，加载=shp+索引）。其价值=工程实践：指纹增量/原子构建/A14 续传/WAL+busy_timeout 锁纪律。**pyogrio 实测原生支持 GPKG**，桌面端 data_loader 加 .gpkg 白名单即可读我们的库。
- **纸面推荐**：单库 **GPKG 兼容子集**（`Projects/<工程>/<工程名>.gpkg`：GPKG 三元表+要素表 geom BLOB('GP'头+ISO WKB，srs 4490，JTS WKBWriter 无新库)+jony_ 扩展表(layer/field_rule/dict/unique_seq/photo/audit)+rtree 虚表触发器，降级 bbox）。与通图 dbx（私有 SYS_GEO 不可互操作=反面教材）和 GeoPackage 全标准（规范重）对比后取中。
- **影响面**：退役 ShpLayerAppender/Deleter/Store/sidecar/DBF 编解码/2a-2 缓存（阶段2 时执行）；复用 JTS 校验/字段模型/唯一值键源/照片 DCIM 链/UI 全部；导入导出=复用 SHP 读侧+块3 writer 改造；存量 42 层双轨迁移。
- **四阶段**：1 建库+导入+读图+导出（真机先验 rtree）→2 追加+删除→3 分割合并修边→4 规则/批量/校验。
- **落件**：`docs/自研明文SQLite主库_调研与选型纸面.md` + 文档索引登记 + 待拍 T1~T9=池 P-U~P-AC。**零代码、零迁移、零提交**。
- 状态：转向决策 **Accepted**（选型细节待拍）；P-U~P-AC **Proposed**。

### 2.23 2026-12-22（晚·八）**用户拍板：纯自研 SQLite schema + 根路径 `/sdcard/JonyMap/data/`**；可写性双机实测 + Schema 定稿纸面（零代码，未提交）

- **拍板（Accepted）**：①主库格式=**纯自研明文 SQLite schema（.db）**，GPKG 只作导出兼容不当主库（理由=规则/属性域/字典/照片引用/编辑/格网索引/工程自包含要最大自由度；§2.22 的 GPKG 兼容子集推荐被此拍板取代，旧纸面已加修订注）；②主库路径=设备根 `/sdcard/JonyMap/data/<工程>/<工程名>.db`；③照片维持 `DCIM/JonyMap/<层>/<唯一值>/` 不动，同名 txt 取消（EXIF 已写），照片层级**不加工程名层**；④单库 vs 双库由我定=**单库**（自包含=拷贝即备份）。
- **可写性实测（探针复刻 targetSdk 34，证据 `tem/JonyMap/d010/`，APK sha 前 16 位 ba1486f00b4ba48d）**：Android 10（api29_verify）legacy 标记生效，`/sdcard/JonyMap/data/` File 直写+SQLite 实弹（journal 侧车+重开）**全过**；Android 11+（ttcj_api30）legacy 被忽略、根路径 EPERM，但**授 MANAGE_EXTERNAL_STORAGE 后翻盘全过**，且 `/sdcard/Download/JonyMap/data/` **零权限全功能**（A11+ 对 Download/Documents 直路径放行）——两条落库路径都实证可行。
- **Schema 定稿纸面**：`docs/自研SQLite主库_schema定稿纸面.md`（meta/layer/field_def/dict/feat_<lid>/seq/photo_ref/rule/audit/backup_log 全 DDL；ISO WKB EPSG:4490 无 SYS_GEO 无 GPKG 头；JONYID 数值列+唯一索引+seq 持久化删除不复用；事务写回+WAL 真机验证项+VACUUM INTO 备份恢复；阶段 1 变更面+单测 T-D01~T-D12+真机验证项）。
- **池清理（拍板终结删除）**：P-A/P-I/P-J/P-K/P-M（存储形态收敛进主库）、P-Q/P-R（照片本轮拍板）、P-U（单库已定）、P-V（纯 WKB 已定）、P-X（命名随定稿）、P-AA（主库层不建缓存已定）、P-AB（photo_ref 表）、P-AC（seq 表）。保留 Proposed：P-B/P-C/P-D/P-E/P-F/P-G/P-H/P-L/P-N/P-P/P-S/P-T/P-W/P-Y。
- **落件**：schema 定稿纸面 + 旧选型纸面修订注 + 索引登记 + 探针工程与日志 `tem/JonyMap/d010/`。**零代码、零迁移、零提交**；确认 §7 待拍（T-D01~T-D05）后落阶段 1。

### 2.24 2026-12-22（晚·十）**T-D01~T-D05+主库位置全拍板**；WAL/SHM 补测闭环；定稿纸面收口（零代码，未提交）

- **主库位置（Accepted，方案甲）**：`/sdcard/JonyMap/data/<工程>/<工程名>.db` 单一事实源、所见即所拷。A11+ 用 MANAGE 根路径；未授权时允许临时 `Download/JonyMap/data/` 兜底并提示"授权后迁移"；授权后**复制→两端校验→删旧**三段式迁移，**不长期双路径、不静默双库**。MANAGE 引导 UX 阶段 1 做；侧载可接受、上架审核风险记档。SAF/Android/data 未实测**不默认使用**。真机必验：LYA-AL00（A10 legacy）+ Mate 70 Pro（API≥31 MANAGE+FUSE WAL）。
- **WAL/SHM 补测（探针 T7，三组合全过）**：A10 根路径 / A11 Download 兜底 / A11+MANAGE 根路径——`journal_mode=WAL` 切换成功，开着库 `.db-wal/.db-shm` 正常存在，干净关库自动 checkpoint，重开持久。默认模式 truncate。证据 `tem/JonyMap/d010/PROBE_LOG_a10_root_wal.txt`（sha `a7d168e1…`）/`PROBE_LOG_a11_download_wal.txt`（sha `901e2812…`）。意外收获：A10 SQLite 数据跨模拟器重启+重装持久。
- **T-D01~T-D05（全 Accepted）**：T-D01=①c_<field_id>，field_id 不复用，field_def 映射/只读视图还原业务名；T-D02=①合表 feat_<lid>，阶段 4 字段变更走迁移表/批处理；T-D03=①每层独立 JONYID 序列，跨层 (layer_id,jonyid) 复合键，seq 持久化删除不复用；T-D04=同主库位置（MANAGE 主路径/Download 临时兜底）；T-D05=全量操作级审计+批量导入只记一条汇总（不逐要素）+不存 diff+detail JSON 4KB 上限截断，滚动归档阶段 4 再议。
- **口径不变**：照片 DCIM/JonyMap 不动、photo_ref 相对路径；cacheDir 主库层不建派生缓存；WKB EPSG:4490；JONYID 独立+唯一索引+seq；rule/dict/audit/backup_log；GPKG 仅导出。
- **落件**：定稿纸面更新（§7 改拍板记录、§3 audit 口径、§6 变更面+单测扩到 T-D01~T-D15+真机两机型）。**零代码、零迁移、零提交**；阶段 1 工单待用户对定稿最终确认后出。

### 2.25 2026-12-22（晚·十一）定稿件推送关账 + 参考映射表 + 阶段 1 工单纸面（零代码）

- **定稿件已提交推送**：commit `2e4a84e`（9 文件 866 行：定稿纸面+decisions §2.23/§2.24+索引+注册表 d010 行+存储调研/dbx 核实/照片策略/大数据缓存对照），SSH 推送成功，**LOCAL=REMOTE=2e4a84e**（fetch 刷新后 rev-list 0 0 核对）。
- **已拍板口径核対**：定稿纸面 §1/§2/§7 无遗漏（路径方案甲/MANAGE+兜底三段式/WKB 4490/JONYID 每层 seq/NAME 与 JONYID 分离/c_<field_id> 不复用/合表/audit 汇总 4KB/meta 批号/photo_ref 相对路径/GPKG 仅导出）；WAL 三组合+A10 跨重启持久已落档（decisions §2.24+定稿 §1+注册表 d010）。
- **新落件**：①《主库建库参考映射表》——桌面端伴生索引定性补实（rowid=要素顺序号 ↔ `_src_idx` 1:1，`spatial_index.py:19/1319/1679`；加载流程 data_loader→query_ids→wkb_→DBF 回查）+ttcj/MapZone/mapcore/本仓资产/GPKG 六节沿用-适配-不可用清单；桌面端读我们库两条契约（推荐导出 GPKG+桌面白名单分支，不造双实现）。②《阶段1工单_建库导入读图导出_MANAGE引导与迁移》——范围写死 7 项+最小变更面（8 新文件）+单测 T-D01~T-D15+真机 LYA-AL00/Mate 70 Pro+回滚与未覆盖项+开工前 3 问。
- **发现与回报**：仓库根有 0 字节垃圾文件「建立：2026-12-22（用户拍板，decisions」（12-22 17:33 事故残留，未提交未删除，**删除待示下**）。
- 状态：**零代码**；阶段 1 落码等用户对工单（含 3 问）确认。

### 2.26 2026-12-22（晚·十二）**三问拍板落账 + 垃圾文件清除 + 阶段 1 开工**（落码开始）

- **确认**：HEAD=`67841cd` 且 fetch 后 rev-list 0 0（LOCAL=REMOTE）✓；仓库根 0 字节垃圾文件「建立：2026-12-22（用户拍板，decisions」已单独 rm（用户批准），删后 git status 干净 ✓。
- **三问拍板（Accepted）**：①版本 **bump 1.1.0**（主库阶段 1），versionCode 按现有规则递增，执行单标"1.1.0 主库阶段 1"，不沿用 1.0.0 混包；②**feature flag 默认关闭**（`feature_main_db_import`，入口放设置/实验功能），阶段 1 仅调试/实验入口开启，双轨过渡，关 flag 即回纯 SHP；真机验证通过再议默认开，不默认暴露给外业；③Mate 70 Pro 本轮可用则排 **V-2（MANAGE+FUSE WAL）**，与旧仓 0.8.16 启动画面验证**另线跑、证据分开、不混场**；不可用则先交 V-1（LYA-AL00）+模拟器、V-2 挂账写清，**不得拿模拟器替代 MANAGE/FUSE 结论**。
- **落码边界（按阶段 1 工单）**：只做 schema/建库/导入/视口读图/导出/MANAGE 引导/三段式迁移/T-D01~T-D15/真机项；不做阶段 2+ 全部、AR O-15、旧仓、RTK/ARCore；不把 LayerCacheManager 接主库层；不改 namespace/包名/applicationId。回滚=flag 关闭回纯 SHP 双轨；迁移失败保留旧库。质量门：全量单测→dex 抽查→签名→SHA-256→LOCAL=REMOTE→执行单（写清 V-1/V-2 与挂账）。

### 2.27 2026-12-22（晚·十三）**阶段 1 落码完成 + 质量门全过**（1.1.0 主库阶段 1）

- **落码**（按 §2.26 边界 + 阶段 1 工单）：库侧 10 文件（StoragePolicy/MainDbSchema/WkbCodec/MainDbApi/SeqAllocator/ShpImporter/MainDbExporter/ProjectDb/ManageAccessGuide/MainDbBridge）+ 单测 41 例（FakeMainDb 内存假实现，编排逻辑 JVM 可测、真 SQLite 留真机验证）；flag 流收尾：loadMapLayers merged 后追加主库层（**不写 map_layers.json，库即真相**；flag 关=空追加零行为变化）、MainDbBridge 加载前库文件存在性防呆（防"flag 开未导入"凭空建空库）、AppViewModel.importShpFileToMainDb（mutex 护栏+成功后重载图层）、MapScreen 导入去向问询对话框（flag 开时「主库/SHP 图层」二选一，暂存目录两去向都导入完清理）、SettingsScreen 实验开关行、AppNavHost 两处接线、versionCode 2/versionName 1.1.0。
- **修正一处工单假设**：本仓**无独立 ShpParser**——主库导入源解析改走既有 `ShapefileImporter.probe+build`（prj→4326 变换+内存预算护栏复用；几何取 originalRing 未抽稀优先/simplifiedRing 兜底，属性走 DbfAttributeReader 编码降级链）。
- **质量门**：编译 RC=0；全量单测 **2258/0 失败/2 skipped**（主库 41 例全绿）；dex 抽查 classes3.dex 命中 MainDbBridge/StoragePolicy（dexdump 对已签名 APK 抽取失败属 Windows 工具问题，改解包 grep 类名字符串）；zipalign+apksigner（ks-pass 同名 pass 文件，未传 key-pass）verify 证书 CN=JONY Field Camera；**APK SHA-256 `7bf722cb…c6e49d`**；产物 `tem/JonyMap/d011/JonyMap-1.1.0.apk`。
- **真机挂账（如实）**：V-1（LYA-AL00 A10 根路径全链路）/V-2（Mate 70 Pro MANAGE+FUSE WAL）/V-3（rtree+GPKG pyogrio 直读）**均未跑**，执行单如实写清，不拿模拟器替代 MANAGE/FUSE 结论。
- 执行单：`tem/JonyMap/d011/执行单_1.1.0主库阶段1.md`；提交与 LOCAL=REMOTE 核对见 commit 记录。

### 2.28 2026-12-23（早）**阶段 1 暂不关账：V-1/V-2/V-3 挂账 + 文档补句 + 坐标链核实**

- **用户指令**：阶段 1 收 `f0729ae`（LOCAL=REMOTE）但暂不关账。①先排 V-1（LYA-AL00/A10 全链路，证据落 d011/V1/，执行单补 V1 结果）；②V-2 与旧仓 0.8.16 分开跑分开证据不混提，设备不可用如实挂账不得模拟器替代；③V-3 挂账但执行单明确"GPKG 导出未实测，不宣称可直读"；④文档补两句+坐标链核实；⑤**V-1 通过后再议阶段 2**（追加/删除/属性编辑），不跨阶段、不碰旧仓 0.8.16/RTK/ARCore，质量门+LOCAL=REMOTE。
- **V-1 现状**：2026-12-23 06:36 `adb devices` 空列表，**设备未连待趟**；趟项清单（T1~T10：装包/开 flag/二选一问询/库文件生成/sqlite 只读查/JONYID seq/续传/WKB+srid/渲染点选/map_layers.json 不含主库层/关 flag 零回归/导出回读/库可拉）已写入执行单 §6，连机当天照单。
- **文档补两句（工单 §4 已落）**：①**flag 关 = SHP 双轨原路径不变**（问询不出现/主库层不加载/map_layers.json 不动，与升级前逐位一致）；②**阶段 1 不做 42 层旧数据迁移，主库只服务新导入层**（存量 SHP 层维持"文件即真相"原路径，批量迁移留池 P-Z）。
- **坐标链核实（代码级确认）**：源 SHP（.prj）→ `PrjTransform.toWgs84` **一次**（`ShapefileImporter.build`/`SpotGeometryStore.readOriginalRing` 内）→ 4326 经纬度 → `originalRing`（缺失回退 `simplifiedRing`）→ `WkbCodec.encode` 纯几何构造+JTS WKBWriter **零变换** → 原样 WKB 入库；库层 `srid` 按拍板声明 4490。**无二次转换，确认成立**；4490（CGCS2000）与 4326（WGS84）经纬度互用为既有 SHP/渲染/定位链现状语义，椭球差异厘米级低于源数据与定位精度，不构成新误差源。
- 文档改动随 doc commit 推送（零代码，无重编需要）。

### 2.29 2026-12-23（早）**V-Fallback 趟（PLR-AL30/A12）+ 真机双缺陷 hotfix1/2 + 单库统一**

- **设备实况与拍板**：连接 PLR-AL30/A12 ≠ V-1 设计对象 LYA-AL00/A10；用户拍板卸旧装新跑兜底分支趟（单独立账 V-Fallback 不冒充 V-1；LYA-AL00 到位后补真 V-1）。⚠️ applicationId 实为 `com.jony.map`。卸 0.8.20（旧仓包 com.example.xiaofucamera，用户批准）→ 装 1.1.0；`appops` 授 MANAGE（等价 V-2 的 MANAGE 分支本机即测）。
- **真机发现①（兜底分支结构性缺口）**：A11+ 无 MANAGE 时 SHP 链 staging（`ShpLayerImporter.newStagingDir()` 建在根路径 `/sdcard/JonyMap/data/`）EPERM，整条导入链（含主库问询入口）死在暂存。d010 兜底只覆盖主库文件路径。修复待拍板，阶段 1 不扩面。
- **真机发现②（hotfix1）**：华为框架**拒收 PRAGMA-via-execSQL**——`execSQL("PRAGMA busy_timeout=30000")` 即抛 `unknown error (Sqlite code 0 SQLITE_OK): Queries can be performed using ... rawQuery methods only, (OS error - 2)`；探针 T6/T7 铁证同设备 SQLite 本体全功能（T7 WAL 甚至成功）。修正：ProjectDb.open 两条 PRAGMA 改 rawQuery（**借鉴通图系源码路线**，用户拍板"可借鉴必借鉴不从头试"）。JVM 单测/模拟器测不出（真机限定）。
- **真机发现③（hotfix2）**：`importShpToMainDb` 误用 displayName 当工程名（每层一库），违反**单库拍板**且与加载链 default 不一致 → 主库层永远加载不出。修正：`PROJECT_NAME_DEFAULT="default"` 导入/加载/迁移三处同源；用户同时确认路径拍板不变（根目录 JonyMap/Data/<工程名>/）。
- **V-Fallback 结果矩阵**：T1~T6/T9/T9b 全过（问询框/库文件/9 表+c_<field_id>/audit 一条汇总/**每层独立 seq**/WKB XDR+srid 4490/关 flag 消失/flag 开重启从库恢复）；T7 部分（进渲染链 ✓ 面板 (5)，画布像素级证据未取得——主库层无 zoomTo 接线挂账）；T8 行为证据替代（release 无 run-as）；T10 导出未实测（UI 入口挂账）。证据 `tem/JonyMap/d011/V-Fallback/`。
- **APK**：hotfix1 `b899a454…0ab7f1` → **hotfix2 `f59eef51…18f740`（当前装机）**，versionCode 2/1.1.0 未变；全量单测复跑 **2258/0**。设备遗留 `/sdcard/JonyMap/data/xiaoban4490/`（hotfix1 错误库残留，删除待示下）。
- **元教训**：①真机华为 FUSE ≠ 模拟器 FUSE（探针结论不可平移，V-2 项必须真机）；②release 包日志被剥离 → 真机判据用"文件+UI dump+行为"，或借用 debug 探针 app 代打日志；③UI 自动化 dump 会因转场期产生空文件——失败先截图再重试，Toast 文本靠 screencap 抓。

### 2.30 2026-12-23（上午）**主库导出接线 + MapZone 式导出（两轮拍板收敛）+ PRAGMA 纪律单测钉**

- **拍板演进（两轮）**：①原阶段 1 三出口（GeoJSON/GPKG/SHP）→ 收敛 **SHP+KML**（"导出只用导出 shp 和 kml 就可以，不需要其他那么多格式"）+「shp 导出文件组完整」；②追加 **保留一个 db 模式**（"这个可以以后在电脑读取"）+ 导出策略改 **MapZone 式**：图层管理器底部「导出」→ 列出所有可导出主库图层**多选**（"所有"全选框）→ 格式下拉（**db/SHP/KML**，与 MapZone 的 zdb/shapeFile/KML 同构）→ 文件名默认 `default_yyyyMMddHHmm`。
- **格式语义落定**：db=整库干净副本 `VACUUM INTO`（事务一致+无 journal 残留，电脑端 sqlite 直读，整工程选层忽略；原 V-3 pyogrio 直读挂账由它替代作废）；SHP=每层一组**五件**（shp/shx/dbf/prj=CGCS2000 WKT/cpg=UTF-8）落 `<文件名>/` 子目录；KML=多层 Placemark **平铺**合单文件（自家 KmlParser 不识别 Folder——"写的要能被自己读回"判据），层名进 ExtendedData「图层」属性。
- **GPKG 撤出导出 UI**：toGpkgModel 保留为建模+单测钉住 DDL 无属性列口径（防"顺手写半截"）；GeoJSON toGeoJson 保留为既有能力不进导出 UI。主库导出统一走底部「导出」入口（MAIN_DB 行菜单不放导出项）；flag 关/无主库层走原 GEOJSON 导出，双轨不变。
- **PRAGMA 纪律单测钉**（用户拍板"确认 rawQuery 的 cursor 已关并补单测钉 PRAGMA 不走 execSQL"）：人工核验 ProjectDb 全部 rawQuery 均 `.use{}` 关闭（6 处 PRAGMA + 6 处查询）后，落 `ProjectDbPragmaSourceTest` 3 例 JVM 源码扫描（execSQL-PRAGMA 禁用/rawQuery-PRAGMA 同行 .use/PRAGMA 基线≥4 不缺失）——行为真机限定测不出，钉源码形态为可机检不变量。
- **真机趟（hotfix4 `9c521c1a…f2578b` 装机）**：导出对话框呈现 ✓；SHP 全选 → 两层五件齐 ✓；KML → 桌面 ET 解析 4 Placemark（图层/jonyid/NAME/CODE/MJ）✓；db → sqlite 直读 12 表/integrity ok/两层各 2 要素/seq 续传状态同步/audit 2 ✓；画布像素级渲染 ✓（行菜单「定位」飞层 bbox，两面图斑渲染于影像——**T7 挂账补证**）。
- **删除授权执行**：`/sdcard/JonyMap/data/xiaoban4490/` 已删（删前 ls 确认仅测试残留一件，删后回报）。
- **staging EPERM 修复纸面**（不落码，用户拍板）：`tem/JonyMap/d012/staging修复_纸面方案.md`——staging 迁 getExternalFilesDir/cacheDir、主库 StoragePolicy 补迁移提示、SHP 双轨私有根、C1~C8 覆盖点。
- **APK**：hotfix3（三出口中间版）被第二轮拍板迭代顶掉，未交付；**hotfix4 为当前装机**。全量单测 **2264/0/2**（+6 例：PRAGMA 3/GPKG 收敛 1/KML 往返 1/文件名 1）。证据 `tem/JonyMap/d012/`。
- **元教训**：①JVM 无 SQLiteDatabase——GPKG/db 真行为必须真机/桌面直读判据，别在 JVM 假实现上自证；②临时校验脚本读错偏移会"造出假缺口"（SHP 主头 shape type 在字节 32 LE 非 8）——报缺口前先复核自己的判据；③连续 5 轮编译失败（const 位置/函数名含 `/`/receiver 丢失/it 遮蔽/缺 import）——UI+数据混合改动的编译面一次跨 5 文件时，先小步编译再全量。

### 2.31 2026-12-23（上午）**导出目录结构分层 + 附件（照片）随导出（复制语义）**

- **拍板**：参考 MapZone（导出对话框「导出附件」开关=用户截图实证）与通图（DataExport_SHP 五件写"用户目录/图层名"；其照片调研曾否掉"导出副本"双写风险，本轮用户明确立项）选最优 → **`export/<格式>/<导出名>_<yyyyMMddHHmm>/<工程名>/{数据/…, 附件/<图层>/<唯一值>/*.jpg}`**。
- **附件语义两问拍板**（AskUserQuestion）：①**复制**非移动（用户原话"移动"，推荐后改拍复制——App 归档链 photo_ref/相册索引/图层照片计数不断；移动=封存语义需改写 photo_ref，另立工单不合并）；②**按勾选图层全带**（MapZone 开关粒度，照片级手选外业太重）。
- **照片收集数据源**：扫 `DCIM/JonyMap/<勾选图层>/` 目录（SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT 契约，现状实有数据；photo_ref 阶段 1 为空——登记发生在照片归档时，成熟后切双源校验）。收集逻辑拆纯函数 `photoAttachmentPairs`（JVM 可测：递归收 jpg/jpeg/png、非图片滤除、空层空表不报错）。
- **格式语义不变**：SHP 五件/KML 平铺合单/db VACUUM 副本——落点全部改到 `数据/`；附件开关对三格式均可用（整工程归档件）。
- **真机趟**（hotfix5 `0d64d7f7…5077c` 当前装机）：新结构落地 ✓；造 2 张测试照片重导 → `附件/xiaoban4490/A001/*.jpg` 复制到位 ✓（源照片留 DCIM，测后清理）；单测 **2265/0/2**。方案文档 `tem/JonyMap/d013/导出目录结构与附件_纸面方案.md`；执行单 §9。

### 2.32 2026-12-23（下午）**四点补 + MapZone zip 调研 + staging EPERM 修复落码**

- **误推旧仓防复发（元教训）**：事故=12-23 手写 push URL 推到 `jony-field-camera.git`（旧仓 160+ 提交另一条历史），被 non-fast-forward 拦下未成灾。根因不是 remote 配置（本就仅 origin=jony-map.git）而是**命令手写 URL 绕过了 remote 名**。防复发三层：①`.git/hooks/pre-push` 拦截 jony-field-camera/TongshanForest/xiaofucamera（本地 hook，实测拦截 ✓/放行 origin ✓）；②push 一律 `git push origin main` 不写 URL；③push 前瞄一眼 remote -v。**教训：危险操作走符号名，别裸写目标。**
- **MapZone 附件 zip 调研（用户问"附带照片导出的是 zip？更省内存？"）**：林地通 jadx 反编译实证 `ExportShapeActivity` ——附件导出=**目录复制**（FS_DOCUMENT 外链表按 main_body_guid 读 ADJUNCT_PATH，照片/视频分目录），**非 zip**；zip 仅 Excel 报表（测蓄积 excel.zip）与导入暂存（importFile.zip）。本仓目录形态与其同构；zip 打包（单文件传输）列后置选项（`docs/主库导出契约.md` §5）。
- **db 契约冻结 v1**：`docs/主库导出契约.md` §2——生成契约（VACUUM INTO 期间无写事务、生成后 integrity_check 必须 ok 否则拒绝交付）+ 结构契约（user_version=1/9 表/feat_<layer_id>/ISO WKB 大端无 GPKG 头/EPSG:4490/c_<field_id>→field_def 映射/jonyid 唯一）+ python 最小读取示例。KML 平铺局限单列 §3（后置：Folder/分文件）。
- **附件导出摘要**：`LayerAttachSummary(layerName, photoCount, orphanDirCount)` → Toast 逐层拼行；孤儿目录数=层下唯一值子目录存在但无图片。移动语义继续挂起（photo_ref 改写另立工单），不悄悄改。
- **staging EPERM 修复落码**（d012 纸面放行）：①`ShpDataRoot` 三态裁决（A10 legacy / A11+ MANAGE → 公共根；A11+ 无 MANAGE → 私有 `getExternalFilesDir(null)/layers/`，⛔ 不进 Download——SHP 层目录是 app 自管数据，仅主库因"电脑直读 .db"才走 Download 兜底）；②`ShpLayerImporter.newStagingDir(root)` 参数化 + `stagingRoot(context)`（外部私有 staging → cacheDir/staging → null），staging 不再建在公共 dataRoot；③全仓 10 处 `LayerDirectory.dataRoot(` 清零（MapScreen 3 + AppViewModel 4 + 落层/扫描链路）；④主库导入成功 Toast 补 `migrationPending` 提示；⑤单测 `ShpDataRootTest` 9 例 + I-11 改新语义，全量 **2274/0/2**。
- **元教训（编译轮次）**：改静态调用前先看目标方法是**实例方法还是 companion/object**（`stagingRoot` 是 ShpLayerImporter 实例方法，静态调用=Unresolved reference）；批量替换后**先编译主代码再写测试**，主代码错误会淹没测试错误。
- **真机无 MANAGE 趟（hotfix6，C3/C4/C5/C8 全过，证据 `d012/`）**：C3 问询框出现（staging 私有根拷贝成功，EPERM 缺口修复实证）；C4 Toast 双行（migrationPending 提示命中）+ 主库落 `Download/JonyMap/data/default/default.db` + staging 清空；C5 新建层六件全落私有 `Android/data/<pkg>/files/layers/`，公共根零新增；C8 恢复 MANAGE 后新建层逐位回公共根。**判据方法论**：release 包 Log 剥离 → 全走文件+UI dump+截图；主库层在兜底态不恢复属预期（迁移语义即此，非缺陷）。

### 2.33 2026-12-23（午后）**残留清理执行 + 迁移缺口核实（Phase 1 必闭环挂账）**

- **残留清理（用户授权后逐条）**：先落证据（截图/ui dump 已在 d012=d014 目录；`default.db` 副本 `c4_default_db_evidence.db` sha256 `b675c52f…3308e`，integrity ok/uv=1/11 表）再删——私有 `layers/probe_d014/`、公共 `data/probe_c8/`、`Download/JonyMap/data/default/`、导入源 `c4probe.*` 五件。清后：私有空、公共根回旧 4 目录、Download/JonyMap/data 剩 09:02 旧探针 3 文件（未授权不动）。
- **迁移缺口核实（修正表述：不是"没实现"而是"没接线"）**：`ManageAccessGuide.migrateIfNeeded` 三段式迁移（vacuumInto 复制→表清单/feat 行数/integrity_check 两端校验→原子晋升+旧库退役删除）+ `MigrationPlan` 中断恢复状态机**代码完整**，但 main 源码**零调用点**（grep 实证）——授权切换后 resolve 直跳新落点，Download 旧库读不到。**C8 只验了新建层回公共根，未验库迁移**；本条列 Phase 1 关账前置：接线（M1）+ 真机必验 M2 全程/M3 中断注入任一时刻只有一个运行态主库/M4 防双库/M5 反向回归（执行单 §11）。V-1 ✚ V-2 ✚ 迁移补验三者全过后 Phase 1 才关账。
- **流程教训**：用户前提"授权切换不自动迁移"经代码核实**成立但表述需精确**——缺口在接线层不在实现层；挂账工单要把"已有什么/缺什么/验什么"三段写清，防止后续重复实现或漏验。

## 待裁定池（Proposed · 未拍板想法，拍板后移入正文）

> 纪律：临时想法只进本池（Proposed），⛔ 不直接写进已定结论；拍板 → 移入正文 Accepted 并从池中删除；否掉 → 标 Rejected 理由后删除；≥30 天无动作定期清理（治理说明 §6）。

| # | 想法/问题 | 日期 | 来源 |
|---|---|---|---|
| P-B | 存量图层（big1500 等 42 个）无系统ID：导入一次性补 / 惰性补 / 不补 | 2026-12-22 | 纸面 §8-B |
| P-C | 唯一值字段切换后历史照片目录：跟随新键 / 旧目录只读 / 迁移改名 | 2026-12-22 | 纸面 §8-C |
| P-D | KML 是否开放采集与删除（维持或推翻 §2.14 边界） | 2026-12-22 | 纸面 §8-D |
| P-E | 分割/合并 ID 规则（§4.4 表）是否本轮锁定为 Accepted | 2026-12-22 | 纸面 §8-E |
| P-F | 点直写轻量反馈形态：状态行 / 短 toast / 震动+状态行 | 2026-12-22 | 纸面 §8-F |
| P-G | 撤销重做优先项范围：仅点追加+删除 / 点线面+删除 / 另立 undo 纸面 | 2026-12-22 | 纸面 §8-G |
| P-H | 删除是否引入回收站（MapZone FS_DELETE_RECORD 思路，现状=硬删+确认弹窗） | 2026-12-22 | 调研 §3.1 对比记录 |
| P-L | 多工程切换入口：图层管理器菜单 / 设置页 / 主页下拉 | 2026-12-22 | 调研 §5 / §8-D |
| P-N | 备份打包范围：仅矢量 / +照片 / 分卷 | 2026-12-22 | 调研 §6 / §8-F |
| P-O | SHP 层缓存失效粒度：整层 invalidateLayer vs 块级增量重建（主库层不建派生缓存已定 §2.23） | 2026-12-22 | 调研 §7 / §2.23 收敛后剩余面 |
| P-P | 照片键迁移：历史目录按旧 nameField 只读保留 vs 映射表迁移 JONYID | 2026-12-22 | 调研 §6 / §8-H |
| P-S | 历史照片迁移 vs 只读保留（与 P-P 合并拍） | 2026-12-22 | 同上 §7 |
| P-T | 相册分组命名：目录名即分组名（现状）vs .nomedia 粒度控制 | 2026-12-22 | 同上 §7 |
| P-W | 空间索引：rtree 虚表+触发器 / bbox 降级（真机先验） | 2026-12-22 | 纸面 §4/§10-T3 |
| P-Y | 桌面端接入：data_loader 加 .gpkg 白名单（桌面仓独立工单） | 2026-12-22 | 纸面 §1.4/§10-T5 |
| P-Z | 存量 42 层迁移：一次性导入 / 双轨回退长期保留 | 2026-12-22 | 纸面 §8/§10-T6（荐双轨过渡） |

### 2.34 2026-12-23（午后）**M1 授权切换迁移接线落码 + 模拟器验证（执行单 §11 闭环第一段）**

- **M1 接线**：`MainDbBridge.migrateFallbackDbIfNeeded` 新增（已授权+Download 兜底库存在 → `migrateIfNeeded` 三段式迁移；幂等；成功后清旧库 `-wal/-shm/-journal` 侧车）。**接线点两处**：openMainDb（导入/导出）+ loadMainDbLayers 防呆分支**之前**（启动恢复）——首次只挂 openMainDb 被防呆挡死（模拟器实证：当前位置无库 → 不走 openMainDb → 迁移零调用），**教训：挂自动行为先盘点"谁会真正调到我"，防呆早退分支是隐形杀手**。
- **修复两处**（模拟器实证驱动）：①migrateIfNeeded 复制段前 mkdirs（目标工程目录不存在=SQLITE_CANTOPEN）；②迁移成功后同步清旧库侧车（wal 0B+shm 32KB 残留违反 M4）。
- **模拟器验证全过**（Medium_Phone_API_36/A16，debug 包保 Log）：M1 触发 ✓ / M2 全程 Migrated+层恢复 ✓ / M3 伪造 `.migrating` 中断现场→RESTART_FROM_COPY 重跑→唯一正式名 ✓ / M4 Download 侧 total 0+双方并存 Download 胜出 ✓ / audit MIGRATE from/to ✓ / 失败路径 Failed(旧库保留) ✓。证据 `d012/`（logcat 摘录+`m2_migrated_db_evidence.db`+两端 ls）。
- **新发现（挂账）**：**API36 无 MANAGE 时 Download 直路径读 .db 被拒**（SQLITE_CANTOPEN）——d010「Download 兜底零权限放行」在 A16 失效（A12 真机可用）。兜底根对 API≥3x 需换方案（候选=getExternalFilesDir 私有兜底，同 ShpDataRoot 思路）→ **Phase 2 前置调研**，本轮不改。
- **hotfix7 `48e81ef1…cda1e`**（含 M1，证书一致，单测 2274/0/0）——下轮真机（V-2/Mate70 Pro）装此包验迁移真机段；模拟器已覆盖功能性验证，真机验的是 FUSE/厂商行为差异。

### 2.35 2026-12-23（下午）**V-1 真机趟（LYA-AL00 / A10 / API 29）+ A10 SQLite 3.22 两处兼容缺陷修复（hotfix8/9）**

- 设备 LYA-AL00：实机 Android 10/API 29（10.1.0.163；预期"鸿蒙4.0"未成立，按 API 判据记 V-1）；旧包 0.8.20 未动。
- **A10 实证缺陷① UPSERT**：`ON CONFLICT DO UPDATE` 需 SQLite ≥3.24（A10=3.22）→ 导入 `near "ON"`。修 hotfix8 `88793751…5abdd`：`setMeta/writeSeq` 改 `INSERT OR REPLACE` + `ProjectDbSqlCompatSourceTest` 源码钉。
- **A10 实证缺陷② VACUUM INTO**：需 ≥3.27 → db 导出 `near "INTO"`。修 hotfix9 `63a7c79c…f949c1`：`vacuumInto` 版本门（<3.27 checkpoint(TRUNCATE)→整文件拷贝→journal_mode=DELETE→清侧车）+ 测试钉。
- **V-1 五步全过**：公共根建库（integrity ok/uv1/WAL/11表）/导入链+WKB XDR POLYGON/4490+field_def/seq/audit/渲染定位重启/三格式导出+附件桌面回读（db 单文件 journal=delete 无侧车）/无 EPERM 未走 Download 兜底。
- **元教训**：API31/36 全过的 SQL 不代表老设备能跑——跨版本 SQL 基线锁 3.22 并源码钉；V-1 的价值正是抓到 A12+A16 都没暴露的语法层断裂。设备残留未授权未删（执行单 §12）。

### 2.36 2026-12-23（15:08）**V-1 设备残留清理 + d015 附件补存**

- 清理前确认 d015 在档：库副本 `v1_default_db.db`、导出回读 `export_db_readback.db`、`readback/v1out/`（SHP 五件+KML）、截图 `v1_dialog.png`/`v1_locate.png`、`v1_ui01..55.xml`、日志（fail/success/session）。**补存**：附件两照片（`小班甲/p1.jpg` 2477403B md5 `4a24abe9…a6faed`、`小班乙/p2.jpg` 2113606B md5 `fa2f07d1…c9148`，与设备 md5 一致）→ `d015/readback/attachments/`。
- 授权后逐条清（LYA-AL00）：`JonyMap/data/default/`、`data/v1xiaoban/`、`Download/{v1probe,v1db,v1out}/`、`DCIM/JonyMap/v1maindb/`、`JonyMap/export/{shp,db,kml}/`（含 hotfix8 失败空目录 `db/default_202612231455`；三子目录清后 export 空→一并删）。
- 清后状态：`JonyMap/data/` 仅剩旧探针层 7 个（big1500/empty4490/newpoint/noname4490/wgs84/xiaoban4490/zm4490）；`DCIM/JonyMap/` 仅剩旧探针 7 个（big1500/empty4490/line4490/newpoint/paneltest/xiaoban4490/直接拍照）；`Download/v1*` 均不存在；`JonyMap/export` 不存在；旧包 `com.example.xiaofucamera` 0.8.20（lastUpdateTime 12-22 10:15:21）未动；`com.jony.map` 1.1.0（hotfix9，12-23 14:59:54）。
- 下一步：V-2（Mate70 Pro/API≥31，装 hotfix9）→ MANAGE 主路径 / FUSE+WAL / M1 迁移真机段 / M5 反向回归 / API≥31 CANTOPEN 复现挂账。

### 2.37 2026-12-23（下午）**V-2 真机（PLR-AL30 / Android 12 / API 31）+ 主库层持久化泄漏修复（hotfix10）**

- **设备**：PLR-AL30（HUAWEI，用户称 Mate70 Pro，按实测记；serial 4ZB0225910069489，Android 12/API 31，HarmonyOS 4.3.0.189）；旧包未装本机；清 C 测试残留（先备份 C8 库到 d012）后净装 hotfix9（`63a7c79c…`；⚠️ `-aligned` 为未签名中间产物，签名包=hotfix9.apk）。
- **五步全过**：①MANAGE 主路径公共根建库/导入 4 层/渲染（v2local buckets=1）/重启 3 层恢复；②FUSE+WAL：db 头 2/2、wal 持久、2000 要素导入窗口 30ms 采样抓到 `-wal/-shm` 出现→关闭清侧车、integrity ok；③M1：无 MANAGE 兜底库落 Download→失败注入（同名目录阻塞，outcome=Failed 旧库保留、伪造侧车清）→清除现场后重启 Migrated（mkdirs、旧库+侧车清净、audit MIGRATE from/to）；④M5：已授权公共根在位时不误走兜底（重启 1 层、导入落公共根、Download 空）；⑤API31 CANTOPEN **未复现**（兜底可用，与 d010 A12 一致；仅 A16 模拟器复现→Phase 2 前置不变）。
- **新缺陷（V-2 真机抓到）**：主库层被写进 `map_layers.json` —— 切显隐/重命名等走 `updateMapLayers` 全量 `saveLayers`，把内存 MAIN_DB 层写成持久化副本；`merge` 对非 SHP 原样保留 → 下次启动副本+库层叠加重复（真机 4→8 行；删库后副本仍渲染）。
- **修复 hotfix10 `d8bdff2b…df71`**：`LayerRegistry.persistable` 过滤 MAIN_DB；三处 saveLayers + loadLayers 读取均经 persistable（旧污染 JSON 启动自愈）；单测 2281/0/0（2 skipped，+LayerRegistryTest P-01/P-02 + MainDbLayerPersistSourceTest 2 钉）；`install -r` 保留污染现场验证：列表自愈 5、显隐+重启仍 5、主库层加载 2 层、integrity ok。
- 文档：执行单 §13；注册表 d016；Phase 1 关账待用户确认残留清理。
### 2.38 2026-12-23（傍晚）**V-2 收下 + 残留清理 + Phase 1 正式关账 + Phase 2 开题（纸面先行）**

- **V-2 收下**：hotfix10「主库层不写 map_layers.json（`LayerRegistry.persistable` 过滤 MAIN_DB + 三处 save/load 自愈 + 源码钉）」修复认定正确，V-2 关账（五步全过见 §2.37）。
- **设备残留清理（PLR-AL30，用户授权）**：清理前核对 d016 在档（9 个库副本/导出回读/截图/dump/日志共 150 件齐全）；设备 `JonyMap/data/default/default.db` md5 `34d68c8467a1657cffd134969b56bed0` == `d016/v2_final_db.db`。逐条清 `JonyMap/data/default/default.db`、`Download/{v2src,v2shift,v2local,v2big,v2fallback,v2m5}/`、`Download/JonyMap/`、`DCIM/JonyMap/v2local/JONY1/`（空，删后空父目录 `v2local` 一并清）。**清后状态（12-23 复核）**：`JonyMap/data/` 仅剩旧探针目录 `probe`/`probe_mgr`/`sqlite_probe`；`JonyMap/` 下仅 `data`；`Download/v2*`、`Download/JonyMap` 不存在；`DCIM/JonyMap/` 为空；`com.jony.map` 1.1.0（hotfix10）与 MANAGE allow 未动。
- **APK 署名口径**：对外签名包 = `JonyMap-1.1.0-hotfix9.apk`（sha256 `63a7c79c…f949c1`）；`*-aligned.apk` 为 zipalign 后**未签名中间产物**（verify 不过），不得对外分发。hotfix10 同样以未带 `-aligned` 的签名包为准。
- **Phase 1 正式关账**：V-1 ✓（A10/A10 兼容修复）✚ V-2 ✓（A12/M1/M5/hotfix10）✚ M1 模拟器全链 ✓ ✚ 残留清理 ✓。
- **Phase 2 开题**（四项范围，**先纸面最小变更面+单测清单，用户确认后再落码**）：①主库层点选/选中态/定位 zoomTo；②采集选层接主库层（只列可采主库层，空层/只读置灰规则沿用）；③照片键改 JONYID（`DCIM/JonyMap/<层>/<JONYID>/`，旧 F 号目录只读映射）；④追加/删除走 SQLite 事务（替换 SHP 字节写回），复用事务/备份/integrity/指纹防并发经验；JONYID 每层独立 seq、删除不复用。纸面件 `docs/阶段2_主库点选采集照片键事务_最小变更面与单测清单.md`。
- **约束不变**：不碰旧仓 0.8.16/RTK/ARCore；2D LOD 纸面排 Phase 2/3；AR O-15 后置；API36 CANTOPEN 挂 Phase 2 前置调研；不改包名（`com.jony.map`）；质量门 + LOCAL=REMOTE。

### 2.39 2026-12-23（傍晚）**Phase 2 拍板（P2-01~10）+ 落码开工（d017）**

- **拍板（用户原文口径）**：
  - P2-01 甲：主库层 `spotId = "JONY<n>"`，NAME 仅业务显示；选中/删除/照片键/追加统一此键，消除 F 号/JONY 双身份。
  - P2-02 新增 `MainDbLayerMeta`，不复用 `shpMeta`。
  - P2-03 主库层可采不要求 nameField；P2-09 补回退：nameField 缺失/空显示 `JONY<n>` 或「未命名」；只读置灰仍保留混合/Z·M/非4490。
  - P2-04 旧 F 目录不进照片标记/相册归并，仅属性页只读合并；新旧照片可分别在 JONYID 与旧 F 号目录，不迁移不双写。
  - P2-05 主库层只读、显隐记忆、重命名/改字段/删层禁用；**显隐不得写回 `map_layers.json` 生成副本**（hotfix10 教训），存独立 prefs/工程 meta，`persistable` 过滤保持。
  - P2-06 不自动整库备份，删除取证进 audit；事务+写后自检。
  - P2-07 删除保留照片目录。
  - P2-08 `photo_ref` 不启用，照片键由 `ArchivePathResolver` 用 JONYID 推导。
  - P2-09 选中显示业务名，缺失/空回退 `JONY<n>`。
  - P2-10 删除传 `SelectedSpot`，需带 layerId+jonyid，不靠层名反查。
- **落码前钉死四条**：①稳定身份（`MapLayer.id` 随机 UUID 不用于采集/选中态 → 改稳定键，写后刷新采集态不丢，补单测）；②SHP 分支一行不动（按 `type==MAIN_DB` 分流走 `MainDbFeatureEditor`，SHP 回归单测保留）；③JONYID 不复用（追加 maxUsed+1 同事务 feat+seq+audit APPEND；删除不回收 seq 不减、同事务 audit DELETE 保留照片；`rev:<layerId>` CAS 防并发；写后回读自检；失败回滚）；④`map_layers.json` 污染防回归（`MainDbLayerPersistSourceTest` 扩到 Phase 2 新入口：选中/追加/删除/显隐后保存都不写 MAIN_DB 进 `map_layers.json`）。
- **本批次**：证据目录 `D:/work/tem/JonyMap/d017/`；单测 T-P2-01~52 及回归；质量门 + LOCAL=REMOTE。
- **挂账不变**：API36 CANTOPEN Phase 2 前置调研；2D LOD 纸面排 Phase 2/3；AR O-15 后置；不碰旧仓 0.8.16/RTK/ARCore。

### 2.40 2026-12-23（晚）**Phase 2 落码（d017）：主库身份键 JONYID + 采集选层接主库层 + 照片键/旧 F 只读合并 + 追加删除 SQLite 单事务**

- **落码范围（P2-01~10 逐条对账，详见 `d017/执行单_阶段2_主库点选采集照片键事务.md` §3）**：
  - P2-01 身份键：新增 `core/MapSpotKey`（主库层恒 `JONY<jonyid>`，`MapFeature.jonyid: Long?` 为 `@Transient` 不落盘、`copy()` 保留）；点选/高亮/AR 环/属性回查/选中恢复/照片键 8 处调用点全部切 `MapSpotKey`（`MapLayerHighlightIndex`/`MapLayerSpotRing`/`SpotHitTester`/`MapScreen`/`AppViewModel`）。
  - P2-02 新增 `domain/model/MainDbLayerMeta`（不复用 `shpMeta`；`layerKey="maindb:<layerId>"`、`revMetaKey="rev:<layerId>"`），挂 `MapLayer.mainDbMeta`（默认 null、不落盘、加载重建）。
  - P2-03/P2-09 采集选层：`MapCollectRules.editDropdownLayers` 含可采 MAIN_DB；`isCollectable/unavailableHint/featureCountOf/geometryTypeOf/isDrawableTarget` 走 meta；不要求 nameField，混合/Z·M/非4490 仍只读置灰（`mainDbBlockReason`）；选中展示取业务名、缺失/空回退 `JONY<n>`（`displaySpotId`/`displayNameOf`）。
  - P2-04/P2-07/P2-08 照片：`ArchivePathResolver` 零改动推导 `DCIM/JonyMap/<层>/JONY<n>/`（`photo_ref` 未启用）；新增 `core/PhotoLegacyKeyResolver`（`readDirs` 新在前旧在后只读不建目录；`listPhotos` lastModified 倒序、同名新目录优先）；属性页只读合并新旧目录（`allowLegacyPhotoKeys`/`rawSpotId`）；删除保留照片目录（不碰文件系统）。
  - P2-05 只读与显隐：`removeMapLayer`/`setMapLayerIdField`/`renameMapLayer` 主库层早退；`LayerManagerPanel` 主库层隐藏三菜单；主库层显隐写 `main_db_prefs` 的 `main_db_hidden_layers`（**不写 map_layers.json**，`persistable` 过滤保持），加载/单层重读按隐藏集恢复 `isVisible=false`。
  - P2-06/P2-10 写回：新增 `data/store/MainDbFeatureEditor`（append/delete 单事务：`SeqAllocator.allocate()` → insert/delete → `setMeta rev` → `insertAudit(APPEND/DELETE)` → commit → 写后回读自检；`rev:<layerId>` 写前 CAS；失败回滚；异常码 `IO_ERROR/CONCURRENT_MODIFIED/NOT_FOUND/NOT_COLLECTABLE/TYPE_MISMATCH`）；`MainDbApi`+`ProjectDb` 新增 `findFeatureByJonyId`/`deleteFeatureByJonyId`（普通 SELECT/DELETE，无 PRAGMA/无 RETURNING/无 UPSERT）；删除入参为 `SelectedSpot`（`AppViewModel.deleteFeatureFromShp(…, selection)` 头部按 `type==MAIN_DB` 分流，`jonyidOf(selection.spotId)` 解析，不靠层名/不读 featureIndex）。
- **钉死四条落点与证据**：①稳定身份 `MapLayer.id = maindb:<layerId>` + 写后单层重读按 id 替换（T-P2-39/41）；②SHP 分支一行未动（`appendFeatureToShp`/`deleteFeatureFromShp` 头部早分流，SHP 仍 `ShpLayerAppender`/`ShpLayerDeleter`/`ShpDataRoot`，既有 SHP 测试全绿）；③JONYID 同事务分配、删除不回收 seq、CAS+回读+回滚（T-P2-04~14）；④`map_layers.json` 防回归——`MainDbLayerPersistSourceTest` 扩围（配对括号解析所有 `saveLayers` 实参必须含 `persistable`；显隐分支只调 `setLayerHidden`；选中写 `settingsRepository`；追加/删除主库路径不含 `saveLayers`/`mapLayerRepository`，+3 例）。
- **质量门**：`compileDebugKotlin`+`compileDebugUnitTestKotlin` 过（JDK17+`--offline`）；全量单测 **249 suites / 2350 例 / 0 失败 / 0 错误 / 2 skipped**（基线 2281 → **+69**：7 新测试文件 66 例 `MainDbFeatureEditorTest 16`/`MapSpotKeyTest 11`/`MapCollectRulesMainDbTest 9`/`PhotoLegacyKeyResolverTest 8`/`MainDbBridgeIdentityTest 7`/`Phase2SourcePinTest 10`/`Phase2WriteBackRefreshTest 5` + `MainDbLayerPersistSourceTest` 2→5）；`assembleDebug`+`assembleRelease` 成功；zipalign+apksigner → `d017/JonyMap-1.1.0-phase2.apk` **16,244,276 B sha256 `336791dd9f87aacc3ce72296ca6081789df3bad6617eb145bd4946cb9bde46db`**（cert `2eec4ccb…8efb6`；`-aligned.apk` 为未签名中间产物不得外发）；aapt2 `com.jony.map`/2/1.1.0；dex 抽查 `MainDbFeatureEditor=14`/`MapSpotKey=7`/`PhotoLegacyKeyResolver=10`/`MainDbLayerMeta=10`/`main_db_hidden_layers=1`/`JONY=6`/`collectTargetId=2`（旧包名 0 命中）。
- **T-P2-01~52 对账**：全编号有落点（执行单 §4 表）；T-P2-41~44/46 为 `AppViewModel` 私有状态机（无 Robolectric）→ 「纯函数/FakeMainDb 同语义行为断言 + 源码钉锁接线」双轨（同既有 SHP 写回源码钉口径）。
- **差异/坑（已处理）**：`MapFeature.id` 默认随机 UUID → T-P2-18 字节比较必须固定 `id`（测试夹具改 `feat(id=…)`）；`MapLayerSpotRing.resolve` 原样返回闭合环（size=5，未改生产代码，改断言）；`ProjectDb.findFeatureByJonyId` 用 `$table` 变量（源码钉找 `FROM $table WHERE jonyid=?`）；删除后的选中清空仍在 UI 层 `MapScreen`（`Deleted` → `onClearSelectedSpot()`，SHP/主库同一路径，源码钉锁）；`apksigner --ks-pass file:` 在 Git Bash 必须写 Windows 盘符路径（`D:/...`，`/d/...` 会被拼成 `D:/d/...`）。
- **未覆盖/挂账（不静默发通行证）**：**真机/模拟器验收趟未跑**（建议趟项 A1~A7 见执行单 §6：点选高亮 AR 环 / 采集只列可采 / 点层写回+自动选中 / 删除按 JONY+照片留存 / 重启按 JONY 恢复 / 显隐记忆且 JSON 无 MAIN_DB / 旧 F 号目录只读合并）；API36 `CANTOPEN` 仍挂 Phase 2 前置调研（未阻塞）；2D LOD 排 Phase 2/3；AR O-15 后置；旧仓 0.8.16/RTK/ARCore 未碰；包名未改。

### 2.41 2026-12-23（晚）**Phase 2 升版 1.1.1 出包 + 真机验收（PLR-AL30/API31）A1~A7 + 模拟器补证 · 验收通过（待重插补清残留后关账）**

- **升版出包（关账前置）**：`app/build.gradle.kts` `versionCode 2→3`、`versionName "1.1.0"→"1.1.1"`（applicationId 仍 `com.jony.map`）；签名包 `d017/JonyMap-1.1.1-phase2.apk` 16,244,276 B sha256 `3be18fd5a0e3714f8d4b5e4ae1e0d1e33d307d3b06f190d81f634a8f3c00f747`（cert `2eec4ccb…8efb6`；`-aligned` 为未签名中间产物）；aapt2 `com.jony.map`/3/1.1.1；dex 抽查 `MainDbFeatureEditor=14/MapSpotKey=7/PhotoLegacyKeyResolver=10/MainDbLayerMeta=10/main_db_hidden_layers=1/JONY=6/collectTargetId=2/rev:=1`；质量门 **249 suites / 2350 / 2 skipped / 0 失败 / 0 错误**（`test_d017_v111.log`、`test_summary_d017_v111.txt`）。
- **真机验收（PLR-AL30 / Android 12 / API 31，净装 1.1.1，MANAGE allow，夹具库 `d017/真机/fixtures/phase2_accept.db` 7 层 + 6 张照片）**：
  - A1 ✅ 点选 (900,300) → `KML命中=1`、`选中 layer=v2fallback spot=JONY1`；卡片 `v2fallback / 小班甲 / 403亩，2079米` + 底栏属性/删除；再点取消选中。**AR 环**：标准版 `FeatureGate.isProUnlocked()=false` → 未覆盖，不判失败。
  - A2 ✅ 采集下拉仅列可采主库层：全可见 `v2fallback,v2m5,empty_ok,v2legacy`；隐藏两层后 `v2fallback,empty_ok`；空层 `empty_ok` 可手绘首要素；`ro_non4490` 更多菜单仅 4 项只读（无改 ID 字段/重命名/移除图层）。口径：不可采层被过滤不列出（非灰显行），只读置灰由 `MapCollectRules.mainDbBlockReason/isCollectable` + 菜单禁用 + 单测 T-P2-26~30 承担；与 Phase 2 追加口径一致。
  - A3 ✅ `empty_ok` 手绘点 → `主库追加成功 … jonyid=1 featureCount=1 autoSelected=true`，`seq(6,2,1)`、`rev:6=1`、audit APPEND（`app_version 1.1.1/device PLR-AL30`）；`v2fallback` 手绘面 → `jonyid=3`（=maxUsed+1）、`seq(1,4,3)`、`rev:1=1`、audit APPEND points=4；自动选中 JONY/业务名；无 F 号/JONY 双身份。
  - A4 ✅ 删除确认原文 `删除「JONY2」？删除后不可恢复。` → `feat_2` 减 1、`seq(2,3,2)` 不减、`rev:2=1`、audit DELETE；照片 `v2m5/JONY2/p_v2m5_jony2.jpg` 留存。**失败回滚** ✅：注入 `t_inject_append_fail` 触发器 → `主库追加失败 code=IO_ERROR reason=…inject_append_audit_fail (SQLITE_CONSTRAINT_TRIGGER)`，seq/feat/rev/audit 全回滚、integrity ok（`db_after/A4_rollback_after.db`）。**CAS 拒绝**：单端真机无法现场构造 → 仅单测 T-P2-12，记未覆盖。
  - A5 ✅ 选中 v2legacy/JONY1（显示 F001）→ 杀进程重启 → 自动恢复选中卡片与属性页（JONY1，照片 2 张）。
  - A6 ✅ 隐藏 3 层 → 重启仍隐藏；删 `default.db` 重启 → 图层管理「矢量和影像(3)」仅天地图/ArcGIS，7 主库层无副本残留。**真机 release 非 debuggable 且无 root、`adb backup` 仅 47B 空包 → `map_layers.json` 不可直读**，改模拟器补证（见下）。
  - A7 ✅ v2legacy/JONY1 属性页 `浏览照片（2）/照片（2）`：JONY1 新图 + F001 旧图（同名新目录优先）；打开后目录文件数不变（不迁移不双写）；旧 F 目录不进相册归并。
  - T-P2-41~44/46 真机对应：采集态不丢 ✓、删除确认 ✓、显隐 ✓、重启恢复 ✓。
- **模拟器补证（`d017/真机/emu_evidence/`）**：Medium_Phone_API_36（API 36）改装 debug 1.1.1（sha256 `46af83e9…9655`，DEBUGGABLE）→ 推夹具库 → 开主库（`主库层加载：7 层`）→ 新建 SHP 用户层 `userp2`（图层管理 11 项 = 7 主库 + 3 默认在线 + 1 用户）。`run-as cat files/map_layers.json` 直读：**仅 userp2，无 MAIN_DB**；隐藏 v2legacy/v2m5 后 `shared_prefs/main_db_prefs.xml` 写 `main_db_hidden_layers={v2m5,v2legacy}`，json 仍仅 userp2；选中 JONY1 → 手绘追加 `empty_ok/JONY1` → 删除 JONY1 三次操作后逐次读取 json 均同内容（297 B）；杀进程重启仍隐藏；模拟器库副本 `seq(6,2,1)` 不回收、`rev:6=2`、audit APPEND(rev1)+DELETE(rev2)、app_version 1.1.1、integrity ok；收尾已清模拟器目录并卸载 debug 包。
- **残留清理未完成（挂账）**：设备 17:31 后被拔出（`adb devices` 空），真机测试库与照片夹具未清：`/sdcard/JonyMap/data/default/`（`default.db`+侧车）、`/sdcard/DCIM/JonyMap/{v2legacy,v2m5,v2fallback}`（6 张 JPG）；旧探针 `JonyMap/data/{probe,probe_mgr,sqlite_probe}` 未动。**待设备重插补清并写 `evidence/99_device_after_cleanup.txt` 后正式关 Phase 2 账。**
- **挂账不变**：API36 `CANTOPEN` 挂 Phase 2 前置调研；2D LOD 排 Phase 2/3；AR O-15 后置；旧仓 0.8.16/RTK/ARCore 未碰；包名未改。

### 2.42 2026-12-25（上午）**设备切换：LYA-AL00（A10/API29）Phase 2 低版本回归（d018）A1~A8 通过 + 新发现采集选层下拉 >5 项不可滚动缺陷（既有，未改码）**

- **设备/包前置**：主开发机切 LYA-AL00（serial `3EP0219925005690`，`ro.build.version.sdk=29` / Android 10 / `10.1.0.163C00`；用户口头"鸿蒙4.0"按 sdk 记 A10 legacy 分支）。`WRITE_EXTERNAL_STORAGE: granted=true`；A10 无 MANAGE 语义、legacy 直写公共根 `/sdcard/JonyMap/data/`。装 `d018/JonyMap-1.1.1-phase2.apk`（sha256 `3be18fd5…f747` / cert `2eec4ccb…8efb6`）→ `versionCode=3 / versionName=1.1.1`。旧包 `com.example.xiaofucamera` 0.8.24(84) 未动、不混证据；PLR-AL30 未碰；旧探针 `JonyMap/data/` 7 目录 + `DCIM/JonyMap/` 7 目录只看不动（测试用新层名 `p2a10_*`）。
- **夹具**：`d018/真机/fixtures/phase2_a10.db`（md5 `588e3031d1e5578e945d6511509957f2`；层名 `p2a10_fb/p2a10_m5/p2a10_mixed/p2a10_4326/p2a10_zm/p2a10_empty/p2a10_legacy`，audit 清空）+ 6 张照片保留 mtime 推入 `p2a10_{fb,m5,legacy}/`。
- **A1~A7 通过（A10 legacy 分支）**：
  - A1 ✅ 点选 `KML命中=1` → 选中 `p2a10_fb/JONY1`；卡片 `小班甲 / 403亩，2079米` + 底栏；再点取消。业务名回退：`p2a10_m5`→`JONY2`、`p2a10_fb` 追加后 NAME 空→`JONY3`；legacy `F001` 仅显示（spot 恒 `JONY1`）。AR 环标准版未开放 → 未覆盖不判失败。
  - A2 ✅ 下拉只列可采（旧探针可采 SHP + 主库可采层；主库只读/混合/4326/Z·M 不列）；空层 `p2a10_empty` 可选并落点走 `MainDbFeatureEditor`（`ui_point_tap_submit`→`主库追加成功`，库写 `feat_6`/`audit APPEND layer_id=6`，未调 SHP 写回）。
  - A3 ✅ `p2a10_empty` 点→JONY1（`seq(6,2,1)`、`rev:6=1`）；`p2a10_fb` 手绘面 4 点→`JONY3`=maxUsed+1（`seq(1,4,3)`、`rev:1=1`、`audit APPEND points=5`、自动选中）；无 F 号/JONY 双身份。
  - A4 ✅ 删除确认原文 `删除「JONY2」？删除后不可恢复。` → `feat_2-1`、`seq(2,3,2)` 不减、`rev:2=1`、audit DELETE、照片 `p2a10_m5/JONY2/p_v2m5_jony2.jpg` 留存；触发器 `t_inject_append_fail` 注入 → `主库追加失败 code=IO_ERROR … SQLITE_CONSTRAINT_TRIGGER`，seq/feat/rev/audit 全回滚、integrity ok。**CAS 现场拒绝**单端无法构造 → 仅单测 T-P2-12（记未覆盖）。
  - A5 ✅ 选 `p2a10_legacy/JONY1`（显示 F001）→ 杀进程重启 → 自动恢复选中与卡片；旧 F 目录不被当新键。
  - A6 ✅ 四层全隐重启仍隐（`主库层加载：7 层`）；删 `default.db` 重启 → `矢量和影像(11)` = 8 旧 SHP（t1500+7 探针）+3 在线，无 `p2a10_*` 残留；**debug 1.1.1 在 A10 `run-as` 直读**（`evidence/05_debug_directread_map_layers.txt`）：`files/map_layers.json` 2310 B 仅 7 个旧探针 SHP 层、无 MAIN_DB；隐藏写 `main_db_prefs.xml` 的 `main_db_hidden_layers={p2a10_m5,p2a10_fb}`；追加 `p2a10_empty/JONY1`→删除后逐次读 JSON 不变（`MAIN_DB_in_json=False`）；库副本 `seq(6,2,1)` 不回收、`rev:6=2`、audit APPEND+DELETE。
  - A7 ✅ `p2a10_legacy/JONY1` 属性页 `浏览照片（2）/照片（2）`（JONY1 新图 + F001 旧图，同名新目录优先）；打开前后目录 `diff` 一致（不迁移不双写、不进相册归并）。
- **A8 A10 兼容复核 ✅**：全流程无 UPSERT/VACUUM INTO 语法报错（仅 `SQLiteLog: (1) no such function: sqlite_compileoption_used` = RTREE 编译项探测降级 bbox）；db 导出单文件 `/sdcard/JonyMap/export/db/default_202612251129/default/数据/default_202612251129.db`（167,936 B、目录无侧车），回读 `journal_mode=delete`、`integrity_check=ok`、7 层/3 要素/seq/audit 与导出前一致（3.22 下 `VACUUM INTO` 版本门走回退路径）。
- **新缺陷 D-A10-01（既有 UI 缺陷，非 Phase 2 引入；先报方案未改码）**：`CollectToolbar.kt:241-301` `CollectLayerDropdown` 的 `Column` 只有 `heightIn(max = 45.dp * 5)`、**无 verticalScroll** → 可见可采层 >5 时第 6 项起被裁且滑动无效。LYA 上实采项 6 个（4 旧探针可采 SHP + `p2a10_fb` + `p2a10_empty`），`p2a10_empty` 排第 6 不可达；隐藏 `p2a10_fb` 后升第 5 可见可选（`screens/a10_a2_dropdown*.png`）。**建议修复**：Column modifier 追加 `.verticalScroll(rememberScrollState())`（1 行，max 高度保留）+ 源码钉锁两 modifier 并存；影响面 1 文件 1 行，随下个包。**待用户批准后落码**；本轮以临时隐藏 `p2a10_fb`（仅写 main_db_prefs）绕过。
- **残留未清（待授权）**：`/sdcard/JonyMap/data/default/default.db`；`/sdcard/DCIM/JonyMap/p2a10_{fb,m5,legacy,empty}`（含追加自动建空目录 `JONY3`/`JONY1`）；`/sdcard/JonyMap/export/db/default_202612251129/…`；旧探针 7+7 目录未动。设备末态：`com.jony.map` 1.1.1(3) fresh install（主库开关默认关；已 `pm grant` WRITE/READ）；旧包 0.8.24 未动（`evidence/06_device_state_after.txt`）。
- **质量门**：本轮零代码改动；`testDebugUnitTest` BUILD SUCCESSFUL（UP-TO-DATE），249 suites / 2350 例 / 0 失败 / 0 错误 / 2 skipped（`d018/test_summary_d018.txt`）。证据：`d018/REPORT.md` + `d018/真机/{evidence,dump,screens,db_after,fixtures,export_readback,logs}`。

### 2.43 2026-12-25（中午）**1.1.2(4) 出包：D-A10-01/D-A10-02 修复 + LYA-AL00 真机与固定模拟器复验 + D-A10-03 旧探针夹具根因 + Phase 2 正式关账**

- **用户拍板（12-25 11:44）**：批准修 D-A10-01（`CollectLayerDropdown` Column 加 `verticalScroll` 并保留 `heightIn(max)`、补源码检查/单测、出 1.1.2(4) 包、LYA-AL00 验 >5 层可滚动选第 6 项后关 Phase 2）；授权清理 `p2a10_*` 照片/导出/window_dump（若马上重测可先留 `default.db` 与可采层）；旧探针 7+7 与旧包 0.8.24 不动；PLR-AL30 用户自清；关 Phase 2 后开 Phase 3 数据功能闭环（UI 集中打磨留阶段收口）。同日用户截图报「新增面图斑 bug：文件组不一致（.shp 结构异常：recordNo 非连续 期望2实际1）」+「画完图斑不需要弹『正在写入』，日志信息不上屏」。
- **升版出包**：`app/build.gradle.kts` versionCode `3→4` / versionName `"1.1.1"→"1.1.2"`；`d019/JonyMap-1.1.2.apk` 16,244,276 B sha256 `10ccdeb61cf75af43265a87b2169050fb7dd5cef5b2bdfd166fdd8b8aec5126e`（cert `2eec4ccb…8efb6`；`-aligned` 中间产物 `94954263…4913`）；aapt2 `com.jony.map`/4/1.1.2；dex 抽查 `ui_finish_busy/ui_point_tap_busy/ui_draw_busy/verticalScroll/rememberScrollState` 命中、`HINT_WRITING` 不存在（`APK_d019_SHA256.txt`、`aapt2_d019.txt`、`apksigner_verify_d019.txt`）。
- **D-A10-01 修复**：`CollectToolbar.kt` `CollectLayerDropdown` 的 Column 链追加 `.verticalScroll(rememberScrollState())`（保留 `.heightIn(max = 45.dp * 5)`）；新增 `CollectLayerDropdownSourceTest` 2 例（两 modifier 并存/顺序/import + 全文件 `45.dp * N` 上限必带滚动防回退）。
- **D-A10-02 修复（「正在写入」不上屏）**：删除 `CollectAppendFlowRules.HINT_WRITING`；`MapScreen` 四处忙碌分支（点落点提交忙 / 完成·✕ 忙 / 手绘钮忙 / 提交前 Toast）改为只记 `XC_Append` 日志（`ui_point_tap_busy`/`ui_finish_busy`/`ui_draw_busy`），成功仍提示「已追加第 N 条要素」、失败仍提示 `result.message`；`CollectAppendFlowRulesTest` A-6 同步 + 新增 `CollectAppendHintSourceTest` 2 例。
- **质量门**：`d019/test_d019.log` BUILD SUCCESSFUL；**251 suites / 2354 例 / 0 失败 / 0 错误 / 2 skipped**（基线 2350 → +4；`test_summary_d019.txt`）。
- **真机 LYA-AL00（A10/API29）复验**（`d019/真机/`）：`install -r` 覆盖装 1.1.1→1.1.2(4)（firstInstall 11:33:12 保留，WRITE/READ granted）；开主库开关重启 `主库层加载：7 层`、面板 `矢量和影像(17)`；**D-A10-01**：8 个可采项初露 5 行（`big1500/empty4490/newpoint/xiaoban4490/p2a10_fb`）→ 上滑 `input swipe 462 2780 462 2260 450` 后滚动为 `xiaoban4490/p2a10_fb/p2a10_m5/p2a10_empty/p2a10_legacy` → 点第 6 项 `p2a10_m5`，面板层行显示 `p2a10_m5`（`screens/d019_dd_open.png`、`d019_dd_scrolled1.png`、`d019_dd_selected_6th.png`）；**D-A10-02**：选 `p2a10_m5` 手绘面 4 点→完成 `ui_submit 12:00:13.373` → `主库追加成功 jonyid=3 featureCount=3`（`ui_append_ok`），完成后 0.35s 截屏仅见「已追加第 3 条要素」、无「正在写入」（`screens/d019_after_done_early.png`）；库副本 `db_after/d019_after_m5_jony3.db`：`feat_2=[(1,1),(2,2),(3,3)]`、`seq(2,4,3)`、`audit#3 APPEND layer=2 jonyid=3`。
- **D-A10-03（用户截图「新增面图斑 bug」）根因 = 旧探针夹具非法，非应用缺陷**：`xiaoban4490.shp`（372 B，mtime 12-21 13:40 未改）两条记录号均为 `1`（应 1,2）；设备副本 md5 `df098e41976cda7248ba6b0c145d94d9` == `d005/samples/xiaoban4490/xiaoban4490.shp`；生成脚本 `d005/make_samples.py:31` `struct.pack('>ii', 1, …)` 记录号写死 1；同批旧探针 `wgs84`/`zm4490` 同为 `[1,1]`，`big1500` 合法（1..N 连续）；写前门 `ShpLayerAppender.scanShp` 按「块3 不修复」拒绝（`NOT_COLLECTABLE 文件组不一致（.shp 结构异常：recordNo 非连续（期望 2，实际 1））`）；应用写号正确（Appender `oldCount+1` / Deleter `newRecordNo` / 导出 `i+1`）。**对照**：新夹具层 `p2a12_valid2`（仅修第 2 条记录号为 2）推送后绘面追加成功（`追加成功 dir=p2a12_valid2 feature=3/2+1 name=F0003 type=POLYGON content=128B elapsed=55ms`；回读 shp len 508 记录 `[1,2,3]`）。**口径待拍（本轮未改前门）**：A 维持严格（推荐，旧探针非法夹具不作追加/删除对象）／B 重生成合法夹具替换旧探针（需单独授权）／C 放宽 recordNo 检查（不推荐）。
- **模拟器复核（固定 `Medium_Phone_API_36`，未新建 AVD；API36 / 1080×2400）**（`d019/emu_evidence/`）：装 1.1.2 + `appops MANAGE` + 推 `phase2_a10.db`（md5 `588e3031…957f2`）+ 非法 `xiaoban4490` + 合法 `p2a12_valid2` + `emu geo fix`；开主库开关重启 `主库层加载：7 层`；下拉 6 可采项初露 5 行 → 上滑后 `xiaoban4490/p2a10_fb/p2a10_m5/p2a10_empty/p2a10_legacy` → 点第 6 项 `p2a10_legacy`，面板显示该层；选 `p2a10_legacy` 手绘面 4 点→完成 `ui_submit 04:06:49.824` → `主库追加成功 jonyid=3`，0.32s 截屏无「正在写入」（`screens/emu_after_done_early.png`），`emu_default_after.db` `feat_7=[(1,1),(2,2),(3,3)]`、`audit#1 APPEND layer=7`、integrity ok；`p2a12_valid2` 追加成功（`feature=3/2+1 … elapsed=1338ms`）；`xiaoban4490` 复现同文案 Toast 拒绝（`screens/emu_invalid_shp_rejected_toast.png`，log `追加被拒 … recordNo 非连续（期望 2，实际 1）`）；收尾清 `data/{default,xiaoban4490,p2a12_valid2}`、`DCIM/JonyMap`、`window_dump.xml`，`uninstall com.jony.map`，`emu kill`；旧包 `com.example.xiaofucamera` 0.8.23(83) 未动。
- **清理（LYA-AL00 授权项）**：已删 `DCIM/JonyMap/p2a10_{fb,m5,legacy,empty}`、`JonyMap/export/db/default_202612251129`、`/sdcard/window_dump.xml`（`evidence/07_cleanup_20261225.txt`）；保留 `default.db`（含主库可采层 `p2a10_*`）；**新增对照夹具层 `/sdcard/JonyMap/data/p2a12_valid2/` 待授权清/留**；旧探针 7+7 与旧包 0.8.24 未动；PLR-AL30 用户自清；真机 12:03 后拔出（`evidence/08_device_state_after.txt`）。
- **Phase 2 正式关账**：四项落码（d017）+ 升版 1.1.1 + 真机 PLR-AL30 A1~A7 / LYA-AL00 A1~A8 + 1.1.2 缺陷修复复验（D-A10-01/D-A10-02）+ 模拟器补证；未覆盖仅 AR 环（标准版未开放）、CAS 真机现场（单测 T-P2-12）、release JSON 直读（debug 补证）；挂账：D-A10-03 旧探针夹具口径待拍、PLR-AL30 残留用户自清、`p2a12_valid2` 待授权、API36 CANTOPEN 前置调研、2D LOD 排 Phase 2/3、AR O-15 后置。
- **Phase 3 开题（下一步）**：数据功能闭环（纸面先行；UI 集中打磨留阶段收口）——范围盘点与待拍项见 `d019/REPORT.md` §7，待用户确认后再落码。

### 2.44 2026-12-25（中午，12:44 用户回复后）**D-A10-03 三选项原文入档待拍 + `p2a12_valid2` 挂下趟顺手清 + Phase 3 G1 属性编辑 UPDATE 纸面出稿（零代码）**

- **用户口径（12-25 12:44）**：D-A10-03 先贴 A/B/C 三项原文（做法/影响/风险/推荐）再拍，**未拍前不落码**；`p2a12_valid2` 核实证据已归档且非下趟必需夹具 → 下趟连机顺手清、不单独连机，旧探针与旧包不动；Phase 3 首批同意先出 **G1 属性编辑 UPDATE** 纸面，范围写死：只改现有要素属性值（不增删字段/不改几何/不做批量）；校验沿用 `LayerFieldRules`（类型/字典/必填/日期 yyyy-MM-dd/UTF-8 字节长度拒绝不截断）；写 `c_<field_id>`；事务内 `rev:<layerId>` CAS + audit UPDATE（记 field/jonyid，不存大 diff）+ 写后回读自检 + 失败回滚；主库层只读/混合/Z·M/非 4490 不可编；改 NAME 不影响 JONYID/照片键；`photo_ref` 仍不启用；入口先做选中要素→属性面板→单字段改/保存，不顺手做属性表/规则批量/字段增删。先出最小变更面 + 单测清单 + 影响清单，**确认后再落码**；旧仓/RTK/ARCore 不碰；质量门 + LOCAL=REMOTE。
- **D-A10-03 三选项原文（待拍；本轮未改前门，代码零改动）**——详见 `d019/REPORT.md` §3.4：
  - **A（推荐）维持严格**：做法＝写前门 `ShpLayerAppender.scanShp`（:608）/`ShpLayerDeleter.scanShp`（:598）的 `recordNo` 连续性检查**不改**，按块3「不修复」口径把 `xiaoban4490/wgs84/zm4490` 当非法夹具，不作为追加/删除测试对象；需要 SHP 追加验证时用合法层（`p2a12_valid2` 夹具或重导出 SHP）。影响＝零代码改动；旧探针层仍可加载/渲染/点选/看属性，只是手绘追加/删除被拒并给原文案。风险＝用户若想在旧探针层上演示追加会再看到同一拒绝（属预期行为，不是 bug）。推荐理由＝守住写前门不放松结构校验，数据安全优先，且对照实验已证明应用写号正确（`p2a12_valid2` 追加成功、记录 [1,2,3]）。
  - **B 重生成合法夹具**：做法＝修 `d005/make_samples.py:31` 的 `rec()` 让 `recordNo` 递增（不再写死 1），重新生成 `xiaoban4490/wgs84/zm4490` 三套探针文件，经单独授权后替换设备 `/sdcard/JonyMap/data/` 旧探针（旧探针默认不动）。影响＝设备侧 3 个探针层的文件被替换（shp 字节变、md5 变、12-21 批次证据对应关系断链，须先留副本+改档）；旧层名仍可做追加演示。风险＝动到"旧探针默认保留"红线的对象（需单独授权）；`d005` 样本与设备旧探针的 md5 等式（`df098e41…4d9`）不再成立，历史证据须注明"已被 B 替换"；重生成后的 shp 需再走一遍加载/渲染/追加验证。
  - **C 放宽 `recordNo` 检查**：做法＝去掉或弱化 `ShpLayerAppender.scanShp:608` + `ShpLayerDeleter.scanShp:598` 两处 `recordNo` 非连续检查（不修复、直接按文件顺序写入）。影响＝`xiaoban4490/wgs84/zm4490` 等非法文件可被追加/删除；两处写回器与相关单测（`ShpLayerAppender`/`ShpLayerDeleter` 的扫描拒绝用例、`Phase2SourcePinTest` 等）需改；**不推荐**：让结构异常文件继续被写入，违背块3「结构异常要拒、不修复」口径，且后续导出/他端读该 shp 可能出现记录号重复的互相覆盖（记录定位按 recordNo）。
- **`p2a12_valid2` 核查结论**：证据已归档 —— `d019/真机/evidence/valid_shp_after_append/p2a12_valid2.{shp,shx,dbf,prj,cpg,jony.json}`（shp 508 B＝追加后记录 [1,2,3]）+ 初始夹具 `d019/真机/fixtures/p2a12_valid2/`（shp 记录 [1,2]）+ 报告 `d019/REPORT.md` §3.4/§4 + 模拟器侧 `d019/emu_evidence/` 资料。**非下趟必需夹具**（G1 是主库属性编辑，与 SHP 无关；再要 SHP 追加验证时从 `fixtures/` 重推即可）⇒ **下趟连机顺手清 `/sdcard/JonyMap/data/p2a12_valid2/`，不单独连机**；旧探针 7+7 与旧包 0.8.24 不动；PLR-AL30 用户自清。
- **G1 纸面出稿**：`docs/阶段3_G1_属性编辑UPDATE_最小变更面与单测清单.md`（状态 = 纸面待确认；零代码）。要点：§0 范围/不做写死；§1 现状锚点（main `275714b`）；§2 设计 G1-D01~D05（按 fieldId 写 `c_<fieldId>`；新纯函数 `MainDbAttrRules` 只调 `LayerFieldRules.validateValue/isValidIsoDate/utf8ByteLength` 不写第二份；DICT 选项=dict 表 label、空选项→不可编；`ProjectDb` 读 attrs 顺带把 `typedValue` 改 `getString` 消除 INTEGER/REAL 列潜在 ClassCastException；`MainDbFeatureEditor.updateField` 事务/CAS/audit UPDATE/回读自检同 append/delete 形态；`MainDbAttrEditModel` + `SpotAttributeScreen` 3 可选参数 + 对话框；只读/混合/Z·M/非 4490 走 `mainDbBlockReason`）；§3 接口扩展（`MainDbApi` +2 方法 + `DictEntryRow` + `FieldDefRow.dictId`）；§4 最小变更面（新增 2 主代码 + 3 测试 + Fake 增补；修改 7 主代码 + 既有测试 2；不动白名单）+ **影响清单 I-1~I-14**（含 I-5「改 NAME 使 `rawSpotId` 变 → 旧 F 号目录只读合并键失效」风险，待拍 G1-06）；§5 单测 T-G1-01~44（规则 14 / 编排 14 / 写后刷新 6 / 源码钉 4 / 回归 6）；§6 待拍 G1-01~08（输入归一/ DICT label vs code / 必填规则落点 / audit detail 是否记短值 / 主库属性 tab 数据源 / 改 NAME 与旧 F 合并键 / 保存后页面行为 / 只读层入口形态，均给推荐）；§7 验收口径；§8 风险与回滚；§9 挂账。
- **本轮改动**：仅文档（decisions §2.44 / 目录注册表 d020 行 / 文档索引 G1 行 / 新建 G1 纸面）；**零代码改动**；质量门沿用 d019 **251 suites / 2354 例 / 0 失败 / 0 错误 / 2 skipped**（`d020/test_summary_d020.txt` 复跑核对 UP-TO-DATE）。

### 2.45 2026-12-25（下午）**D-A10-03 选 A + G1 属性编辑 UPDATE 落码（1.1.3(5)）+ 真机/模拟器 G1 冒烟**

- **用户拍板（本轮）**：① **D-A10-03 选 A**——维持 `recordNo` 严格检查、**不改代码**；`xiaoban4490`/`wgs84`/`zm4490` 作非法夹具仅加载查看、不用于追加删除；`p2a12_valid2` 下趟连机顺手清；旧探针 7+7 与旧包 0.8.24 不动。② **G1-01~08 全部按推荐甲批准**：G1-01 输入归一（`trim()` 判空、非空原样写）/ G1-02 DICT 选项=dict 表 `label`（按 ord；`dict_id` 空或无条目→不可编）/ G1-03 必填规则放 `MainDbAttrRules.validateEdit`（不改 `LayerFieldRules.validateValue`）/ G1-04 audit detail 只记 `jonyid/fid/field/fieldId/rev/source` 不记值 / G1-05 主库属性 tab 数据源=`MainDbAttrEditModel`（非主库页逐位不变）/ G1-06 改 NAME 接受 `rawSpotId` 变（旧 F 目录不再合并，JONY 键不变，属性页提示）/ G1-07 保存后留属性页重读+「已保存」/ G1-08 只读层不给编辑入口+顶部只读原因。③ 同意 attrs 读改 `c.getString` 收口 INTEGER/REAL 崩溃（TEXT 逐位不变）。④ 范围硬提醒：只改现有属性值 `c_<fieldId>`、不增删字段/不改几何/不做批量属性表/不启用 `photo_ref`/schema v1 DDL 不动/SHP 只读；标准 `UPDATE`+`executeUpdateDelete`（无 UPSERT/RETURNING，保留 SQL 兼容源码钉）；事务链「层可编复核→字段校验→rev CAS→单事务（查要素→更新→meta rev+1→audit UPDATE）→写后回读自检→失败回滚」；改 NAME 只刷 `rawSpotId`、`spotId` 仍 `JONY<n>`、照片键不变；保存后单层重读不踢采集态；质量门 T-G1-01~44+全量 0 失败+dex 抽查+签名/SHA-256+LOCAL=REMOTE；**升版本出 1.1.3(5) 正式包**（不用 1.1.1 同版本）；不碰旧仓/RTK/ARCore/PLR-AL30。
- **升版出包**：`app/build.gradle.kts` versionCode `4→5` / versionName `"1.1.2"→"1.1.3"`；`d021/JonyMap-1.1.3.apk` 16,260,660 B sha256 `efdf8b4209b155971af27a38e77abcc8955e98cf5e0d4e851642b1f0697e7805`（cert `2eec4ccb…8efb6`；`-aligned` 中间产物 `489e3e11…3338`）；aapt2 `com.jony.map`/5/1.1.3；dex 抽查 9 项全 FOUND（`主库属性更新成功`/`主库属性模型加载`/`更新后回读自检失败（字段值不一致）`/`"source":"attr-edit"`/`UPDATE feat_`/`字典选项缺失（只读）`/`字段类型不受支持（只读）`/`为必填，不能为空`/`只读：`；`dex_check_d021.txt`、`APK_d021_SHA256.txt`、`apksigner_verify_d021.txt`、`aapt2_d021.txt`）。
- **落码（7 改 + 2 新主代码 + Fake 增补 + 3 新测试）**：`MainDbApi.kt`（+`updateFeatureAttr`/`listDict`/`DictEntryRow`；`FieldDefRow.dictId`）；`ProjectDb.kt`（`listFieldDefs` 带 `dict_id`、attrs 读 `isNull→null:getString`、`updateFeatureAttr` 按 `MainDbSchema.sqlTypeOf` 绑值 `executeUpdateDelete()>0`、`listDict`）；`core/layer/MainDbAttrRules.kt`（新；`toLayerFieldDef`/`validateEdit`/`fieldReadOnlyReason`/`normalizeInput`/`buildEditModel`/`canonical`；必填文案 `「名称」为必填，不能为空`，只读原因 `字段类型不受支持（只读）`/`字典选项缺失（只读）`/`只读`）；`domain/model/MainDbAttrEditModel.kt`（新）；`MainDbFeatureEditor.kt`（+`Outcome.Updated`/`OP_UPDATE`/`updateField`：层复核→字段校验→CAS（同 append 文案）→单事务查要素/UPDATE/rev+1/audit INSERT detail `{"jonyid","fid","field","fieldId","rev","source":"attr-edit"}`→回读自检（`IO_ERROR 更新后回读自检失败（字段值不一致）`）→回滚；两处 `when` 补 `Updated`）；`AppViewModel.kt`（+`loadMainDbAttrModel`（日志 `主库属性模型加载 …`）+`saveMainDbAttrField`（成功单层重读仅替该层→`rawSpotId=rawName` 不动 `spotId`→保存选中态；日志 `主库属性更新成功/失败 … code/reason`）；插在 `appVersionName()` 之后以保持既有 `substringBefore` 源码钉区间）；`SpotAttributeScreen.kt`（+3 可选参数默认 null（SHP/KML 零影响）+ `MainDbAttrContent` + `MainDbAttrEditDialog`（DICT/BOOLEAN 单选、DATE 提示、必填标注、改名提示、成功 Toast「已保存」+`mainDbTick++`、失败红字留框、遮罩取消））；`AppNavHost.kt`（传 `isMainDbLayer`/`onLoadMainDbAttr`/`onSaveMainDbAttr`）；`FakeMainDb.kt`（dicts/registerDict/updateCalls/failNextUpdate/updateReturnsFalse/updateSkipsPersist/lastUpdateUpdatedAt + listDict）；测试 `MainDbAttrRulesTest.kt`（T-G1-01~14+13b 15 例）、`MainDbFeatureEditorUpdateTest.kt`（T-G1-15~34 20 例）、`MainDbAttrEditSourceTest.kt`（T-G1-35~44 10 例）。
- **质量门**：`d021/test_d021.log` BUILD SUCCESSFUL；**254 suites / 2399 例 / 0 失败 / 0 错误 / 2 skipped**（基线 251/2354/0/0/2 → +3 suites +45 tests；`test_summary_d021.txt`）；既有 5 个主库相关测试类（`ProjectDbSqlCompatSourceTest`/`ProjectDbPragmaSourceTest`/`Phase2SourcePinTest`/`Phase2WriteBackRefreshTest`/`MainDbFeatureEditorTest`）回归 RC=0。
- **真机 LYA-AL00（A10/API29，1.1.3(5) 覆盖装，夹具 `g1_emu.db` md5 `fae25426…d0fa`）**（`d021/phone/`）：点选 `p2a10_fb/JONY1` → 属性页 `JONYID=JONY1/NAME=小班甲/CODE=A001/MJ="               12.5"`（前导空格逐位保留）、`主库属性模型加载 … fields=3 editable=true`；改 NAME→`XiaoBanJiaB` 保存 `field=NAME value=XiaoBanJiaB rev=1`、属性页刷新、返回卡片业务名变 `XiaoBanJiaB` 而 `spotId` 仍 JONY1；NAME 输入 300 字节 → 拒 `「NAME」文本超过 254 字节（当前 300 字节），不自动截断`（`FIELD_INVALID`，值未写）；force-stop 重启后属性页仍 `XiaoBanJiaB`；改 CODE `A009` → `field=CODE value=A009 rev=2`；只读层 `p2a10_mixed`→`只读：混合/不支持的几何类型（只读，暂不支持采集）`、`p2a10_zm`→`只读：Z/M 几何（只读，暂不支持采集）`、`p2a10_4326`→`只读：非 EPSG:4490（只读，不转换）`，三者 `fields=0 editable=false`、无字段行无入口；库回读 `after_edit2.db`（md5 `d46b1087…3d15`）：`integrity ok`、`rev:1=2`、audit 2 行（UPDATE NAME rev1 / UPDATE CODE rev2，`app_version=1.1.3 device=LYA-AL00`）、`feat_1` fid1 `('XiaoBanJiaB','A009','               12.5')`、fid2 小班乙未动、seq/各层行数/`field_id_seq=10`/`photo_ref=0` 均未变（`evidence/01_g1_phone_smoke.txt`、`09_db_after_edit2.txt`、`10_device_state_after.txt`）。
- **模拟器 `Medium_Phone_API_36`（全新装，已清并卸载 + `emu kill`）**（`d021/emu_evidence/`）：首启权限「While using the app」；设置里 `实验：工程主库（SQLite）` 默认关→开→重启 `主库层加载：7 层`；`emu geo fix 114.487 29.617` + 定位后点选 `p2a10_fb/JONY1` → 改 NAME `EmuEditName` `rev=1`；⚠️ `input text` 300 个 A 在模拟器只注入 119 字节（<254）→ 合法写入 `rev=2`（原 e09_reject.png 改名 `e09_119A_accepted.png`，记注入丢键非应用缺陷）；为验拒绝路径收紧模拟器夹具（`field_def` NAME `length=5`、MJ `required=1`）→ 输入 49 字节拒 `「NAME」文本超过 5 字节（当前 49 字节），不自动截断`、清空 MJ 拒 `「MJ」为必填，不能为空`（均 `FIELD_INVALID`、无 audit、值未写）；只读层 `p2a10_mixed` 只读文案+`fields=0 editable=false`；重启保持上次选中（`再次点击已选图斑 → 取消选择`）；`emu_default_final.db`：`integrity ok`、`rev:1=2`、audit 2 行（UTC `Z` 微秒、device `sdk_gphone64_x86_64`，平台格式差异非本轮改动）、c_1 119B/c_2 A001/c_3 原样；收尾清 `/sdcard/JonyMap/data/default`、`DCIM/JonyMap/p2a10_fb`·`p2a10_mixed`、`window_dump.xml`（保留遗留 `p2a10_legacy/JONY3`、`export`、`DCIM/JONY外业相机`），卸载 `com.jony.map` Success，`emu kill`；证据 `emu_evidence_d021.txt`、`emu_cleanup_d021.txt`、`emu_db_final_check.txt`、`fixture_d021.txt`。
- **真机残留（本轮产生，未删待授权）**：`/sdcard/DCIM/JonyMap/p2a10_{fb,mixed,4326,zm}/JONY1`（空目录，属性页自动建）、`/sdcard/window_dump.xml`（uiautomator 产物）、`/sdcard/JonyMap/data/default/default.db`=夹具（含两次编辑，原库备份 `phone/db_after/backup_default_d019.db`）；未动：旧包 0.8.24(84)、旧探针 `xiaoban4490/wgs84/zm4490`、`p2a12_valid2`、DCIM 旧目录；1.1.3(5) 已装（force-stop）。
- **未覆盖（单测覆盖）**：DICT 选项 Radio 交互（`dict` 空→只读分支已验）、DATE/INTEGER/DECIMAL/BOOLEAN 字段实例、rev CAS 现场并发。
- **仓库**：报告 `d021/REPORT.md`；commit `2eec187`；LOCAL=REMOTE `0 0`（回填后见下一次提交）。

### 2.46 2026-12-25（下午，15:45 用户回复后）**G1 关账 + 残留授权清理 + G1-06 提示确认 + 《冻结直读入口与存量SHP迁主库》纸面出稿（零代码）**

- **用户拍板（15:45）**：G1 收下（质量门/真机/模拟器/文档收口），**G1 关账**；授权清理真机 d021 残留（确认证据归档后清 `DCIM/JonyMap/p2a10_{fb,mixed,4326,zm}/JONY1` 空目录、`/sdcard/window_dump.xml`、`/sdcard/JonyMap/data/default/default.db` 夹具库；旧探针与旧包 0.8.24 不动；`p2a12_valid2` 下趟连机顺手清）；两点确认：① 未覆盖字段类型（DICT/DATE/INTEGER/DECIMAL/BOOLEAN/CAS 并发）如实记「单测覆盖、真机待抽验」，下趟连机抽验 DATE 或 DICT/INTEGER 其一；② 确认 G1-06 改 NAME 旧 F 号只读合并键变化提示在 UI 真出现（没有则补）；下一步先出《冻结直读入口与存量SHP迁主库》纸面不落码（新建只建主库、导入只进主库、采集选层只列主库层、旧 SHP 只读或一次性迁主库；非法夹具只读；迁移校验后归档；再退役 `ShpLayerStore`/Appender/Deleter 与 `cacheDir` 派生缓存）；Phase3 剩余排冻结直读之后；2D LOD 排 Phase2/3；AR O-15 后置；质量门 + LOCAL=REMOTE。
- **d021 证据归档核对**：`d021/` 共 140 件 / 121,313,637 B 在档（`REPORT.md`、`phone/evidence/01_g1_phone_smoke.txt`、`09_db_after_edit2.txt`、`10_device_state_after.txt`、`phone/db_after/after_edit2.db`、`backup_default_d019.db`、`emu_evidence/*`、`APK_d021_SHA256.txt` 等逐件 OK；`d021/phone/evidence/12_g1_closeout_checks.txt`）。
- **残留授权清理（已执行，`d021/phone/evidence/11_cleanup_d021.txt`）**：删 `DCIM/JonyMap/p2a10_{fb,mixed,4326,zm}`（各仅 `JONY1` 空目录）、`/sdcard/window_dump.xml`、`JonyMap/data/default/`（仅 `default.db` 167,936 B = 本轮夹具；原库备份 `d021/phone/db_after/backup_default_d019.db`，目录随空一并 rmdir）；清理后 `/sdcard/JonyMap/data` 仍为 8 旧目录（含 `p2a12_valid2` 待下趟清、`xiaoban4490/wgs84/zm4490` 旧探针未动），`DCIM/JonyMap` 仍为旧目录（`big1500/empty4490/line4490/newpoint/p2a12_valid2/paneltest/xiaoban4490/直接拍照` 未动）；旧包 0.8.24 未动；1.1.3(5) 留装已 force-stop。
- **确认②（G1-06 提示）**：真机 `d021/phone/dump/ui_edit_dialog.xml` 与模拟器 `d021/emu_evidence/dump/ui_emu_edit_dialog.xml` 均命中原文「修改名称后，旧 F 号照片目录不再合并显示（JONY 照片目录不受影响）」；真机截图 `phone/screens/s04_edit_dialog.png` 在档 → **UI 真出现，无需补**（`12_g1_closeout_checks.txt`）。
- **确认①（未覆盖口径落档）**：DICT 选项 Radio / DATE / INTEGER / DECIMAL / BOOLEAN / rev CAS 现场并发 = **单测覆盖（T-G1-01~44）、真机待抽验**；下趟连机抽验 DATE 或 DICT/INTEGER 其一（G1 纸面状态行与文档索引同步）。
- **纸面出稿**：`docs/阶段3_冻结直读入口与存量SHP迁主库_纸面方案.md`（状态=纸面待确认；零代码；行号锚点 main `da2970a`）。要点：§0 范围/不做写死；§1 现状锚点（新建 `MapScreen:2795-2828` → `ShpLayerStore.create`；导入 `runSafCopy:684-740` + 问询 `:2684-2741` + flag；采集 `MapCollectRules.editDropdownLayers:116-125` 现含 SHP+MAIN_DB、`isDrawableTarget:161-163`；SHP 写回 `AppViewModel.appendFeatureToShp:3417`/`deleteFeatureFromShp:3536`；改名/删层 `:4125`/`:3986`；加载 `:4276`；主库路径 `default/default.db`（`ProjectDb.registerLayer` 固定 srid 4490）；旧层名 `default` 与工程目录冲突；11 个测试文件依赖）；§2 设计 FD-D01~D07（新建=`MainDbBridge.createEmptyLayer`（复用 `LayerDraft`+`prepareDraft`、`registerLayer` 建表、`SeqAllocator.initIfAbsent`、audit `CREATE`）；导入=删 flag/问询、SHP/ZIP 唯一进主库、同名拒绝；采集选层仅 MAIN_DB + 后备拒写；旧 SHP 只读（不可追加/删要素/改名/删层）；一次性迁移 = 预检 P1~P7（recordNo 严格不放宽、非法夹具拒原文案、非4490/Z·M/混合拒、空层允许、层名 `default` 拒）→ 导入（复用 `MainDbBridge.importShpToMainDb` 续传）→ 校验 V-FD-01~07（行数/字段/JONYID/几何逐位相等/属性逐位相等/integrity/audit）→ 归档三段式（`JonyMap/archive/shp/<层>_<时间戳>/` + `manifest.json`，复制→双端 md5→删源）→ 列表/缓存同步；退役 R1~R3 分批（R2 删 Appender/Deleter/Importer/EmptyLayerWriter/Store 写侧，R3 删 LayerCache 系与 `cacheDir/layers/layers.db`）；§3 最小变更面 + 影响清单 I-1~I-11；§4 待拍 Q-FD-01~12 全给建议（默认字段 NAME/同名拒绝/KML 不动/删 flag/旧 SHP 禁改名删层/非4490 拒迁/空层允许/失败续传+`MIGRATE` op/archive 位置/逐层入口/非法夹具常驻只读/三批 1.2.0→1.2.x→1.3.0）；§5 单测 T-FD-01~32；§6 验收；§7 风险回滚；§8 挂账与排序（Phase3 剩余排后、2D LOD 排 Phase2/3、AR O-15 后置）。
- **本轮改动**：仅文档（新建纸面 / decisions §2.46 / 目录注册表 d022 行 / 文档索引本文件行 / G1 纸面状态行 / d021 状态说明）+ 真机清理 + 证据；**零代码改动**；质量门沿用 d021 **254 suites / 2399 例 / 0 失败 / 0 错误 / 2 skipped**（未改码不重跑）。
- **仓库**：报告 `d022/REPORT.md`；commit `549a181`；LOCAL=REMOTE `0 0`。

### 2.47 2026-12-25（15:52 起，用户要求贴 Q-FD 逐条 + 预判对照）**Q-FD 展开至 01~16（问题/选项/影响/建议）+ 预判对照入档（零代码；未拍前不落码）**

- **用户口径**：d022 纸面方向认可，但 Q-FD-01~12 原文未贴 → 先逐条贴（问题/选项/影响/建议）再逐项拍，未拍前不落码；预判原则：冻结直读入口 + 旧 SHP 只读过渡窗；导入只进主库删 flag 问询；非法夹具预检拒绝迁移保持只读（D-A10-03 选 A）；非 4490/Z·M/混合拒迁只读；迁移成功校验后原 SHP 归档 `archive/shp` + manifest 不直接删；退役 R1~R3 每批单独质量门，`ShpParser`/`DbfHeader`/`PrjTransform`/导出器保留；照片旧 F 只读合并沿用不迁移。另确认：`p2a12_valid2` 与旧探针 7+7 是否全迁、迁后是否删原文件、ZIP 导入是否本轮、迁移中断续传与双机验收项，写进 Q-FD 选项。
- **纸面改动（零代码）**：`docs/阶段3_冻结直读入口与存量SHP迁主库_纸面方案.md` §4 表格增「影响」列（5 列：编号/待拍/选项/影响/建议）；新增 4 项——**Q-FD-13** 存量迁移范围（甲 规则一视同仁逐层手迁、非法 3 个拒迁只读、`p2a12_valid2` 已迁则不再单独清/未迁仍顺手清；乙 夹具排除；丙 全迁）；**Q-FD-14** 迁后原文件去留（甲 三段式复制→双端 md5→写 manifest→才删源；乙 留源双份+加载需跳过；丙 不归档不删源），⚠️ 需用户确认「不直接删」所指；**Q-FD-15** ZIP 本轮一并改走主库（甲）/不动（乙）/禁（丙）；**Q-FD-16** 中断续传与双机验收（甲 续传复用 `import_offset_<lid>` + 半成品不可采不可编；双机六项：合法层迁入 / 真机 `force-stop` 中断续传 / 非法 3 个拒原文案只读 / 重启不复活 / 库回读 `integrity ok`+audit `MIGRATE`+`map_layers.json` 无 MAIN_DB+`DCIM` 旧 F 未动 / 同趟 G1 抽验 + `p2a12_valid2` 处置；乙 真机不造中断；丙 失败删层重头来）。同步：§0.2 加「旧 F 只读合并沿用不迁移」与 Q-FD-13/14 引用；§2.5.1/§2.5.5/§6 验收/§7/§8 挂账引用 Q-FD-13~16；§2.6 加「永久保留白名单 = `ShpParser` / `DbfHeader` / `PrjTransform` / 导出器（`MainDbExporter` 与 SHP/KML/GeoJSON 导出链）」，退役只删写侧与 LayerCache 系缓存；T-FD-09/21/22 按 Q-FD-15/16/14 补注。
- **预判对照结论**：Q-FD-01~12 建议与用户预判 9 条原则一致（无冲突）；唯一需确认处 = Q-FD-14「不直接删」的所指（建议甲 = 校验 + 归档 + 双端 md5 后才删源；若指归档后仍保留源目录 → 乙，且必须让 scan/加载识别已归档源目录防复活）；新增 Q-FD-13/15/16 均给了甲建议。
- **未拍前状态**：零代码改动；不迁不删任何存量层（`p2a12_valid2` 暂留；旧探针 7+7 未动）；质量门沿用 d021 **254 suites / 2399 例 / 0 失败 / 0 错误 / 2 skipped**（未改码不重跑）。
- **仓库**：报告 `d023/REPORT.md`；commit `770920a`；LOCAL=REMOTE `0 0`。

### 2.48 2026-12-25（d024）**Q-FD-01~16 全按甲 → 阶段 3 R1 落码（1.2.0/6 出包）+ 模拟器 API36 全验 + API28 兼容缺陷修复；真机 LYA-AL00 验收阻塞待连机补跑**

- **用户拍板（12-25）**：Q-FD-01~16 全部按甲。钉死口径：①Q-FD-14「归档复制→manifest→源/归档逐件 md5 一致→V-FD 校验全过才删 `data/<层>/`；任一步失败保留源和归档不直接删、不长期双份」；②Q-FD-04 删 flag/设置开关/问询框，导入唯一进主库，旧 SHP 只读过渡窗保留到 R3（可查看可迁不可写）；③Q-FD-10 逐层手迁不做一键全迁，Q-FD-13 不按名字排除（`p2a12_valid2` 作合法样本，`xiaoban4490/wgs84/zm4490` 拒迁只读）；④Q-FD-09 归档 `JonyMap/archive/shp/<层>_<时间戳>/`+manifest，路径按 `ShpDataRoot` 三态、无 MANAGE 走私有根同构；⑤Q-FD-08 失败保留半成品 + `import_offset_<lid>` 续传，半成品不可采不可编并 UI 提示，audit CREATE/IMPORT/MIGRATE 不改 DDL；⑥Q-FD-15 ZIP 解压 staging 后直达主库不落 `data/<层>`；⑦Q-FD-16 真机 force-stop 中断→重开从 offset 续传无重复；⑧manifest 记源路径/md5/行数/字段/JONYID 映射/时间/V-FD 结果/归档路径；⑨迁移成功后清/更新 `map_layers.json` 与旧扫描注册/缓存，重启不复活，`map_layers.json` 不得写 MAIN_DB；⑩按 R1 批次出 1.2.0 正式包（全量单测+dex 抽查+签名+SHA-256+LOCAL=REMOTE），LYA-AL00 + API36 双机验收；不碰旧仓 0.8.16/RTK/ARCore/旧包 0.8.24。
- **落码（`2747d7a`）**：新增 5 主代码（`ShpStructureCheck` / `ShpMigrationRules` / `LayerArchive` / `MainDbLayerCreator` / `ShpToMainDbMigrator`）+ 改 14 文件；单测新增 6 类（`ShpStructureCheckTest` 4、`ShpMigrationRulesTest` 7、`LayerArchiveTest` 6、`MainDbLayerCreatorTest` 3、`ShpToMainDbMigratorTest` 14、`ShpFreezeSourceTest` 10）+ 改 5 旧测/Fake。要点：半成品三写入口 `MainDbFeatureEditor` 全拒 `NOT_COLLECTABLE`+`HINT_MAINDB_INCOMPLETE`、`buildEditModel`/`buildMapLayer` 只读原因同源；V-FD-06 rev 由 migrator 首次导入补 `rev:<lid>=1`；点要素几何改 `originalRing` 优先（Double 精度，不再走 FloatArray 7 位有效数字）；V-FD 失败/归档异常均保留源与归档且不删源（md5 校验失败分支在删源前）。
- **质量门**：全量单测 **2444 例 / 0 失败 / 0 错误 / 2 skipped**（基线 2399 +45；`test_summary_d024.txt`）；`assembleRelease` 成功；签名包 `JonyMap-1.2.0.apk` 16,277,044 B sha256 `07acea26035a29cabaada1a3140d5d5d7dbbd2f479856c27de6d44c3cccf09ca`（versionCode 6 / 1.2.0，cert `2eec4ccb…8efb6`；`APK_d024_SHA256.txt`）；dex 抽查 11 项 HIT（`旧 SHP 图层只读`×4、`迁入主库`×9、`旧 SHP 只读（可迁入主库）`、`archive/shp`、`jony.archive.shp.v1`、`迁移未完成，可重试`、`已存在主库（不覆盖`、`存在未完成的导入`、`工程主库`×5）+ 3 项 MISS（`导入为 SHP 图层`/`实验：工程主库`/`mainDbImportFlag`）均符合（`dex_check_d024.txt`）。
- **API<29 兼容缺陷（验收发现，`c474e0d` 修复）**：`ShpDataRoot:59` / `MainDbBridge:65` / `ManageAccessGuide:64` 直调 `Environment.isExternalStorageLegacy()`（API29 才有）→ Android 9(API28) 上 `NoSuchMethodError`，实测 `XC_LayerCache: 缓存加载异常 → 回退纯文件扫描: No static method isExternalStorageLegacy()Z`、`XC_MainDb: 主库层加载失败（跳过，不影响 SHP 层）`，旧层/主库全部加载失败。改 `Build.VERSION.SDK_INT < 29 || (Build.VERSION.SDK_INT < 30 && Environment.isExternalStorageLegacy())`；`StoragePolicyTest` 增 T-D13b 源码钉（基线 2399→2444 含此 +1）。
- **模拟器 API36（Medium_Phone_API_36，sdk=36，MANAGE 已授 → 主库根路径）验收全过**（证据 `d024/emu_evidence/`，报告 `d024/REPORT.md` §3）：设置页无实验开关；旧 SHP 全只读、菜单仅图层信息/定位/迁入主库；新建主库空层 `d024_new1`（POINT/4490/NAME/CREATE audit/seq(1,1,0)/`integrity ok`）；新建重名即时「已有同名图层」不可确定；`xiaoban4490/wgs84/zm4490` 预检拒原文案（`文件组不一致（.shp 结构异常：recordNo 非连续（期望 2，实际 1））`）源保留无归档；`p2a12_valid2` 迁入（imported=4，源删，`archive/shp/p2a12_valid2_20261225_093123/` 6 件+manifest 逐件 md5 OK，V-FD 7 项 PASS，IMPORT+MIGRATE audit，feat 1..4）；`empty4490` 空层迁入（imported=0，归档成功）；ZIP `zipvalid.zip` 直进主库（layer 3，`data/zipvalid` 不落盘，staging 清空）；重复导入同层拒「图层「zipvalid」已存在主库（不覆盖；请先在图层管理处理）」；采集下拉仅 4 个可采主库层（排除半成品）；重启不复活/不重复；`perf10k`(10000 点) 正常全迁（imported=10000，`archive/shp/perf10k_20261225_094019/`）；**Q-FD-16 中断续传**：`perf30k`(30000 点) 启动 12s 后 `am force-stop` → `import_offset_5=4000`、feat_5=4000（jonyid 1..4000）、无 rev:5、无 IMPORT/MIGRATE audit、源保留无归档、`integrity ok`；重开 UI 主库行「迁移未完成」、图层信息「要素总数 4000 / 状态 只读：迁移未完成，可重试」、采集下拉排除；再点迁入主库续传 → `imported=26000 resumed=4000`、最终 feat_5=30000 且 jonyid 1..30000 唯一、seq(5,30001,30000)、offset 清空、`rev:5=1`、audit IMPORT `resumedFrom=4000 imported=26000 total=30000`+MIGRATE、源删、归档 `perf30k_20261225_094539/` 6 件 md5 与中断前源 md5 逐件一致、manifest V-FD 全 PASS；DCIM 旧照片 md5 全程未变；最终库 `integrity ok`、6 主库层、audit CREATE×1/IMPORT×5/MIGRATE×4、归档 4 份、`data/` 仅 6 个未迁/非法旧 SHP + `default/`。
- **真机 LYA-AL00 阻塞**：已 `install -r` 1.2.0(6) 成功、首次启动与图层面板 dump 确认旧 SHP 只读（`d024/phone/`），随后设备从 USB/adb 消失（`adb devices` 仅 emulator，重启 adb server 无效），**真机 9 项（含 Q-FD-16 真机 force-stop）未执行，待重新连机补跑**；手机端标记文件 `DCIM/JonyMap/p2a12_valid2/F0003/IMG_d024_keep.jpg` 与现有数据未清（待连机后按授权处理）。不将模拟器结果冒充真机；#429 保持未完成。
- **未碰**：旧仓 0.8.16 / RTK / ARCore / 旧包 0.8.24；旧探针 7+7 未删（手机端未动；模拟器夹具为拉取副本）。
- **仓库**：报告 `d024/REPORT.md`；commit `2747d7a`+`c474e0d`（文档提交回填）；LOCAL=REMOTE 见回填。

### 2.49 2026-12-25（d025）**R1 不关账/不开 R2R3 码：模拟器预检（API29/API33/API36）+ 三份纸面 + G1 未覆盖字段补证 + 性能前置 100 万数据 + R1 真机执行卡 + 文档治理/契约复核（零代码）**

- **用户口径（12-25）**：手机已拔，R1 不关账、R2 不开码；本轮只做不依赖真机的 8 项（模拟器预检 R1 / R2R3 退役纸面 / 2D LOD 纸面 / API36 CANTOPEN 前置调研 / G1 未覆盖字段模拟器补证 / 性能前置 100 万数据 / R1 真机 9 项执行卡 / 文档治理与桌面契约复核）。边界：不落 R2/R3 码、不做真机 9 项、不碰旧仓 0.8.16/RTK/ARCore/旧探针/旧包；模拟器用完关闭无残留；产品源码未改；LOCAL=REMOTE 照旧。
- **① R1 模拟器预检（`d025/emu_api29`、`emu_api33`、`emu_api36/nomanage`）**：
  - API29（Android 10 / SQLite 3.22.0，无 RTREE）legacy 路径：全仓 0 处 UPSERT/RETURNING；`VACUUM INTO` 仅 `ProjectDb.kt:426` 一处且 `sqliteVersionAtLeast(3,27)` 门控兜底（API29 导出 db 走兜底副本）；PRAGMA 全 rawQuery；legacy 首启公共根 4 层、旧 SHP 只读、`p2a12_valid2` 迁入 layer 1 + archive `p2a12_valid2_20261225_121301` 6 件 md5 全 OK + 源删、导出 db 走兜底、重启不复活、DCIM 未变（`emu_api29/EVIDENCE_API29.md`）。
  - API33（Android 13 / SQLite 3.32.2）**代 API31 跑 MANAGE 路径**（无 API31 镜像）：授 MANAGE、公共根建库、`p2a12_valid2` 迁入 layer 1 + archive `p2a12_valid2_20261225_122331` md5 全 OK、`xiaoban4490` 预检拒原文案源保留、导出 db 走 `VACUUM INTO`、重启不复活（`emu_api33/EVIDENCE_API33_MANAGE.md`）。
  - 无 MANAGE 对照（API33/API36）：app 自建 `Download/JonyMap/data/default/default.db` 可读写；外部 `adb push` 的同路径库被 `SQLiteCantOpenDatabaseException`（`MediaProvider: Permission to access file … is denied`）拒 → `XC_MainDb: 主库打开失败（恢复链跳过）`；根因=Android 11+ scoped storage FUSE/MediaProvider 所有权校验（非 SQLite/SQL/损坏），形成 `docs/API36_CANTOPEN_前置调研.md` 挂 Phase 2 前置（`emu_api33/nomanage/NOMANAGE_API33.md`、`emu_api36/nomanage/NOMANAGE_API36.md`）。
- **② 三份纸面（零代码、均「纸面待拍」）**：`docs/阶段3_R2R3退役纸面方案.md`（R2 删 SHP 写侧保留只读 scan；R3 删 LayerCache/cacheDir；保留白名单 ShpParser/DbfHeader/PrjTransform/导出器；每批最小变更面/单测/回滚/真机验收；Q-R2-01~06）、`docs/2D_LOD_渲染分级_纸面方案.md`（视口 bbox 分页/比例尺分级/抽稀阈值/渲染上限/属性懒加载/预计算 LOD 取舍；Q-LOD-01~10）、`docs/API36_CANTOPEN_前置调研.md`（Q-C-01~05）。
- **③ G1 未覆盖字段模拟器补证（`d025/emu_g1/EVIDENCE_G1_TYPES.md`，API33 + 1.2.0 APK）**：INTEGER `1.2` 拒「须为整数」→`42` rev1；DECIMAL `12.3456789` 拒「小数位超过 6 位」→`12.75` rev2；DATE `2026-02-30` 拒→`2026-12-31` rev3；DICT Radio（清空）→null rev4 /（选项甲）→label rev5（schema v1 `dict_id` 单列 PK → 仅单选项，模拟器只能单选项）；BOOLEAN `T` rev6；CAS：改 `rev:8` 7（内存 6）→ 拒「图层已被其他操作修改（rev=7，内存=6），请刷新后重试」`CONCURRENT_MODIFIED` 零写入，重读重进后写 `43` rev8；force-stop 重启值持久；库回读 audit 7 条 UPDATE rev 1,2,3,4,5,6,8、其他层 hash 全等、`photo_ref` 0、无 `map_layers.json` 持久化 MAIN_DB 迹象；**发现纸面与实现差异**：DECIMAL 实际列类型 `TEXT`（`MainDbSchema.sqlTypeOf`，`bindString`），G1 纸面 §2.3 写 `REAL/bindDouble` → 已在 G1 文档加 d025 补正注（以实现为准），不改码。真机抽验仍待（并入执行卡 T8）。
- **④ 性能前置 100 万实测（`d025/emu_perf/`，API33 模拟器，注释口径=模拟器非真机）**：设备 sqlite3 3.32.2：单事务写入+两索引 100k/300k/1M=**0.522/1.872/5.819s**（插入 0.197/0.850/2.218s + 提交 0.102/0.321/0.484s + ux 0.057/0.179/1.349s + ix 0.166/0.522/1.768s）；视口分页 `ORDER BY fid LIMIT 5000 OFFSET` 尾部 0.026/0.064/**0.198s**，keyset 恒 **0.006s**，窄/中带 bbox 0.012~0.138s 且 `EXPLAIN` 均 `SCAN TABLE`（未走 bbox 索引）；`VACUUM INTO` 0.151/0.347/**1.013s**（写 /data/local/tmp；integrity_check 冷首测 1M 31.171s、热 1.8~1.9s）。应用 1.2.0 APK：db 导出 100k **2.343s** / 1M **29.119s 成功**（产物 207,949,824 B，`integrity ok`、1,000,000 行；FUSE 写 208MB 为主）；SHP 导出 100k **4.701s 成功**（30 文件）/ 300k **12.873s OOM**（`writeShp:274` 76.8MB）/ 1M **>4 分钟未完成强制停止**（136% CPU、369,457 major faults、帧 p50 50ms jank≈99%）；KML 100k **OOM**（`appendKmlPlacemarks:139` 99.6MB）；`readAll` 50 万行保护为 `offset>500_000` break=**先装载 ~50.5 万对象再静默截断**（观察项入 Q-PERF-02）；perf30k 30k 点迁移全流程 **≈10 分 25 秒**（tap→注册 7.29s；IMPORT 342.79s/15 批≈22.9s/批；V-FD+归档 276.24s；ANR 栈 VFD-05 `DbfAttributeReader.readRecordOnce:93` 每行重开 RandomAccessFile + `ShpToMainDbMigrator.verify:525`，主线程 `VectorLayerOverlay.draw` 30k 全量绘制）；1M 库冷启 `主库层加载：9 层（视口上限 5000）` = app_start+6.96s、`first_frame 7015ms`、帧 p50 27ms/p90 59ms/jank 74%。结论分项表与待拍 Q-PERF-01~08 见 `docs/性能前置_100万可行性分项数据.md`；**不改码**。
- **⑤ R1 真机 9 项执行卡（`docs/R1真机9项执行卡.md`，零代码）**：T1 安装/首启只读入口冻结、T2 合法层手迁+归档 md5+库回读、T3 非法三层预检拒、T4 force-stop 中断续传（半成品提示/不重复/归档 md5）、T5 新建+ZIP 唯一入口+重名拒、T6 重启不复活+`map_layers.json` 无 MAIN_DB（不可直读时行为等价口径）、T7 库回读总核+DCIM、T8 G1 抽验（含 DECIMAL=TEXT 口径说明）、T9 收尾清理；含 adb/UI 步骤/预期/留证与 PC 库核对脚本；真机未连机、9 项仍待执行。
- **⑥ 文档治理/契约复核（`d025/paper/文档治理与桌面契约复核.md`）**：`文档索引` 漏登 6 份（5 份 d025 新增 + `主库导出契约.md`）→ 已补；`目录注册表` 补 d025 行 + §0 第 5 条路径注（d024 起证据根 `D:/work/tem/dNN`）；`decisions` 补本节；`主库导出契约` v1 逐项核对**实质一致**（目录结构/单文件无侧车 `journal_mode=delete`/`user_version=1`/9 固定表+`feat_<lid>`/`ux_<lid>_jonyid`/`VACUUM INTO`+`integrity ok`/KML `<Data name="图层">`+`jonyid`/空层跳过）→ 3 处待拍不擅改：W-01「固定表（9）」表述易误读、W-02 空层跳过/全空报错未写、W-03 导出规模上限与大层 OOM 未写（与 Q-PERF-01/02 合并拍板）。
- **未碰**：产品源码零改动（`git diff` 仅 docs）；R2/R3 未开码；真机 9 项未执行；旧仓 0.8.16/RTK/ARCore/旧探针/旧包 0.8.24 未动。
- **收尾**：模拟器测试产物清理（`/sdcard/JonyMap/{perf,export,archive,data}`、`/sdcard/Download/tem`、`/data/local/tmp/*.sql` 等）、卸载 `com.jony.map`、`emu kill`、`adb devices` 无在线设备；报告 `d025/REPORT.md`；docs commit（d025 回填）push 并核对 LOCAL=REMOTE `0 0`。

### 2.50 2026-12-26（d026）**32 项 + 3 项拍板落档 + 批次 1 落码（Q-PERF-02 导出上限/显式拒绝 + Q-PERF-05 keyset 分页）+ 契约 W/G1 修正**

- **拍板（用户 12-26 13:29）**：
  - **Q-R2**：01 甲 / 02 甲 / 03 甲（未授权则乙、不选丙）/ 04 甲 / 05 甲 / 06 甲（R2=1.2.x(7)/R3=1.3.0(8)；**R1 真机 9 项全过前不开 R2 代码**）。
  - **Q-LOD**：01 甲分步（先只替换主库层查询）/ 02 甲（keyset，页大小实测定）/ 03 先丙（分页+预算抽样）后甲（3 档）/ 04 甲 / 05 甲+乙 / 06 甲 / 07 乙（写死门控指标）/ 08 甲（上限 8~16 层×档）/ 09 甲 / 10 同意建议值（真机实测校准）+ 硬门槛「点选/编辑/导出逐位不变」。
  - **Q-C**：01 甲 / 02 甲 / 03 甲 / 04 甲 / 05 甲（Phase 2 前置小批次）。
  - **Q-PERF**：01 甲（流式化另开批次；`readAll` 50 万静默截断**立即改显式拒绝**）/ 02 甲（流式化前 **SHP 单层 20 万 / KML 合计 10 万**，超限拒绝明示，流式化后按实测上调）/ 03 甲 / 04 甲 / 05 甲（keyset）/ 06 乙（只观察不改码）/ 07 乙（维持现状）/ 08 做（连机顺带）。
  - **W**：W-01 甲 / W-02 甲 / W-03 甲+丙同批（先写已知限制，流式化后更新；schema/WKB/`c_<field_id>`/`field_def`/JONYID/表名冻结不动）。
  - **追加三项**：① `dict` 表 `dict_id` 单列主键挡多选项：待改 PK 为 `(dict_id,code)` 或 `id + UNIQUE(dict_id,code)`，需 `SCHEMA_VERSION` 升级/迁移 + 补多选项真机/模拟器验证；**未修前如实记「多选 DICT 仅 Fake 单测、真实库不支持」**。② DECIMAL 落 TEXT 以现实现为准，修正 G1 纸面，不改 schema。③ **R1 真机 9 项仍唯一阻塞**：手机回连优先 T1~T9，顺带 Q-PERF-08 复测与 G1 抽验；R1 未关不开 R2 代码；旧探针/旧包 0.8.24/旧仓 0.8.16 不碰。
  - **边界**：未拍前不改码；改码按批次质量门 + LOCAL=REMOTE；模拟器用完关闭无残留。
- **批次 1 落码（commit `13dac70`；Q-PERF-02 拒绝 + Q-PERF-05 keyset；未出正式包，版本仍 1.2.0/6）**：
  - `MainDbApi` + `ProjectDb`：新增 `queryViewportAfterFid`（keyset：`WHERE … AND feat_<id>.fid > ? ORDER BY feat_<id>.fid LIMIT n`；与 `queryViewport` 共用 `queryViewportRows`，rtree/bbox 同 `viewportWhere`，参数 bbox×4 + afterFid；原 `queryViewport` 语义不变）。
  - `MainDbExporter`：`readAll` 改 keyset 分页 + 超 `maxReadRows`（默认 `MAX_EXPORT_ROWS=500_000`）**抛 `IllegalStateException` 显式拒绝**（原 `offset >` 后 `break` 静默截断废止）；新增 `MAX_EXPORT_SHP_ROWS=200_000` / `MAX_EXPORT_KML_ROWS=100_000` / `READ_PAGE_SIZE=5000` / `exportLimitError(format, layerCounts)`；构造参数 `readPageSize`/`maxReadRows` 默认值兼容既有调用。
  - `MainDbBridge.exportLayers`：SHP 写任何文件前用 `db.countFeatures` + `exportLimitError(SHP)` 前置拒（不产半套）；KML 所选合计 + `exportLimitError(KML)` 前置拒；拒绝 `Log.w(TAG,"主库导出拒绝 format=…")` 并抛原文案（UI Toast「导出失败：…」）；db 不限。
  - 已知边界：KML 上限 10 万 = 仅 `>100000` 拒绝；d025 模拟器 192MB 堆实测 100,000 行即 OOM（等号仍可能 OOM）→ 代码注释与契约 §6 已标注，待 Q-PERF-01 流式化。
  - 质量门：全量单测 **2447 tests / 0 failures / 0 errors / 2 skipped**（260 XML；基线 2444 +3 用例：keyset 跨页、`readAll` 超限拒、上限边界/文案）`tem/d026/evidence/test_full_batch1.log`；`assembleRelease` OK；验收签名 APK `JonyMap-1.2.0-batch1.apk`（sha256 `47ece9b4826bae6837cc945b29dac45623900e8b1a8ce6d273bd495d0d965381`，**非正式出包**）。
  - 模拟器验收（API33 `api33_verify`；夹具 `biglayer_200001.db` md5 `39dc958d…ce12`：layer 9 `biglayer` POINT 200,001 行 + 8 层，共 9 层；evidence `tem/d026/evidence/EVIDENCE_BATCH1.md`、`batch1_simulator*.logcat.txt`、`emu_batch1/b01~b04`）：① 启动 `主库层加载：9 层（视口上限 5000）`、无 RTREE→bbox 降级；② SHP 全选→拒（`主库导出拒绝 format=shp：图层「biglayer」要素数 200001 超过 SHP 单层导出上限 200000（流式导出前限制），已拒绝导出…`），`数据/` 空、无半套；③ KML 全选→拒（合计 200007 > 100000），`数据/` 空；④ 仅选 `p2a10_fb`(2)+`p2a10_mixed`(1) SHP→成功（10 文件；`主库导出完成 format=shp`，真实 SQLite 上 `fid > ?` keyset 执行通过）。**覆盖边界**：模拟器仅验 keyset 单页（所选 <5000 行）；多页翻页由 JVM 单测（12 行/页 5 → 3 次 keyset、0 次 OFFSET）覆盖；`readAll` 超限拒由 JVM 单测（`maxReadRows=10`）覆盖；db 格式未复测（d025 1M 29.1s 成功）。
  - 收尾：清 `/sdcard/JonyMap`、`/sdcard/Download/tem`、`/sdcard/Download/JonyMap`、`/data/local/tmp/big.db`；`pm uninstall com.jony.map`=Success；`emu kill`；`adb devices` 空、emulator/qemu 进程 0。
- **文档（d026 同步，零额外代码）**：`主库导出契约.md` 落 W-01（固定表 9 张 + 每层 `feat_<layer_id>` 表述）/ W-02（空层跳过、全空报错）/ W-03（§6 导出规模上限与已知限制：20 万/10 万、50 万显式拒、模拟器实测与真机复测）+ §2.1 A10 `VACUUM INTO` 回退附注；`阶段3_G1_属性编辑UPDATE_最小变更面与单测清单.md`：DECIMAL 绑定改为 TEXT/`bindString`（原 REAL/`bindDouble` 修正，不改 schema）+ dict 多选项限制记录；四份纸面状态改「拍板已定」并标注各 Q 结果；映射表注明 32 项已拍；索引/注册表补 d026。
- **下一步队列（未落码）**：批次 2 = Q-PERF-01 导出流式化（SHP 按页 `FileOutputStream`、KML `XmlSerializer/Writer`；单测钉字节一致 + 1M 不 OOM）；批次 3 = Q-PERF-03/04（VFD 批量化 / 迁移降主线程负载）；Q-LOD 分步（先丙：视口分页+预算抽样）；Q-C 私有兜底根小批次；dict schema 升级另批；Q-R2/R3 等 R1 真机 9 项全过并关账后才开。R1 真机 9 项仍待 LYA-AL00 连机（`docs/R1真机9项执行卡.md` T1~T9 + Q-PERF-08 复测 + G1 抽验）。
- **边界遵守**：旧仓 0.8.16 / RTK / ARCore / 旧探针 / 旧包 0.8.24 未碰；R2/R3、LOD、CANTOPEN 未落码；改码批次均走质量门 + LOCAL=REMOTE。
