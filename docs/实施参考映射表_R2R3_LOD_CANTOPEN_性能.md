# 实施参考映射表（R2/R3 · 2D LOD · CANTOPEN · 性能/导出 · 桌面契约）

> 2026-12-25 晚（d025 追加，零代码/零产品改动）。用途：**拍板前**把「能力项 → 参考项目/文件/类/行号 → 沿用/适配/不可用 → 理由」与全部待拍 Q 项逐条定清。原则：**未拍不改码；具体实施一律参照已有项目，不从 0 设计**。
> **2026-12-26 d026 更新**：Q-R2-01~06 / Q-LOD-01~10 / Q-C-01~05 / Q-PERF-01~08 / W-01~03 共 32 项**均已拍板**（结果见 `decisions.md §2.50`）；本表保留为拍板依据，内容不再改。
> 参考源本机实读：①`D:/work/林地通/recovered_src/jadx_out/sources/`（jadx 反编译 Java）；②`D:/work/ttcj/ttcj-ReArk-Analysis-complete/Source code/lkmap/`（反编译 Java）；③`D:/work/勘测助手/analysis/engine/terra_engine_api_map.md` + `D:/work/tem/d80/勘测助手_策略与引擎_对照分析.md`（mapcore/terra 仅 APK 符号取证，**无源码树**）；④`docs/主库建库参考映射表.md §1`（TongshanForest 桌面端证据存档，本机无桌面端源码树）；⑤本仓 `app/src/main/java/com/example/xiaofucamera/`（本轮行号实读）；⑥d025 实测证据 `D:/work/tem/d025/emu_perf/`、`emu_g1/`、`emu_api29/`、`emu_api33/`、`emu_api36/`。
> 对应纸面：`阶段3_R2R3退役纸面方案.md`、`2D_LOD_渲染分级_纸面方案.md`、`API36_CANTOPEN_前置调研.md`、`性能前置_100万可行性分项数据.md`、`主库导出契约.md`。

---

## §1 实施参考映射表

### 1.A R2/R3 退役 · 图层只读与入口

| 能力项 | 参考项目 | 文件/类:行号 | 处置 | 理由/落码约束 |
|---|---|---|---|---|
| 图层注册状态列（Visible/Selectable/Editable/LabelField/唯一值） | ttcj | `ZRoadMap/aa/c.java:133-134`、`ZRoadMap/aa/e.java:115-116`、`ZRoadMap/f/p.java:106-107,144-145`（Editable/Selectable 读写）；写 `ZRoadMap/aa/ad.java:1161,1172`、`ZRoadMap/aa/ch.java:321`；`T_Layer` 30 列实测（`build/apk_work/res/raw/project.dbx`） | **沿用（适配）** | 我们的 `layer` 表已有等价字段；UniqueValue 四件套不搬作渲染符号化；R2/R3 只读=沿用现有层只读态/合法性预检（Q-FD-11），不新增列 |
| 图层入口分区（属性/字段/显示；新建独立向导） | 林地通 MapZone | `cn/forestar/mapzone/activity/LayerPropertiesActivity.java:27`（3 tab：`LayerBaseInfoFragment`/`LayerFieldInfoFragment`/`LayerShowSettingFragment`）、`LayerManagerActivity.java`、`LayersActivity.java`、`CreateLayerActivity.java:58-59`（字段列表 `structFields`） | **沿用（入口分区思想）** | 入口形态不再重设计；R2/R3 只摘旧 SHP 写侧，入口不改；新建/导入唯一入口 R1 已定（Q-FD-04） |
| 图层级只读门 | 林地通 MapZone | 只查到**表单单元格级**只读 `com/forestar/mzsurvey/base/view/panel/MzCell.java:51`（`STATE_NON_EDITABLE`）、`MzCellView.java:440-442`；**图层级可编辑门在反编译 Java 中不存在**（ZDB/native 管） | **不可用（图层级）** | 图层只读门用本仓现成（`MapLayer` 只读态 + `fieldReadOnlyReason`）；不从 MapZone 找等价类 |
| 只读层查看/不写回（旧 SHP 只读窗口） | 林地通 MapZone | `no/FeatureLayer.java:403-475`（`F0`：游标逐要素、每 5 条查取消、`GeometryDrawablesCache`、`q0(..., 2.5d)` 简化/裁剪） | **适配（只取「只读仍走查看链、不落写」）** | 不搬 native 游标/缓存；R2 保留 `ShpLayerStore.scan` 只读，R3 只删派生缓存 |
| 旧 SHP 写侧摘除面 | 本仓（主参考） | `data/layer/ShpLayerImporter.kt:34,66,77,85,96`（staging 三助手 `newStagingDir/stagingRoot/cleanupStaging`）；`data/layer/ShpLayerStore.kt:32,48`（scan）；`data/layer/LayerCacheManager.kt:33,59,80,230`（`:80` `ShpLayerAppender.recoverPendingSwaps`、`:230` `invalidateLayer`） | **沿用自资产（最小变更）** | R2=只摘 SHP 写侧、保留只读 scan；R3=删 `LayerCacheManager`/`cacheDir/layers`；白名单 `ShpParser`/`DbfHeader`/`PrjTransform` 与导出器保留（Q-R2-02/04/05） |
| 保留白名单（解析/导出不再挪） | 本仓 | `data/parser/ShpParser.kt`、`data/parser/dbf/DbfHeader.kt:22`、`core/geo/PrjTransform.kt:22`、`data/store/MainDbExporter.kt`、`data/store/MainDbBridge.kt:256` | **沿用** | R3 不得连带删除（纸面 §2 白名单）；旧 SHP 写侧退役与导出/解析器解耦 |
| 导出器逐记录写盘（作为 Q-PERF-01 参照） | ttcj | `ZRoadMap/k/k.java:339`（`ShpTemp.temp`）、`:345`（逐记录写 `BufferedOutputStream`）、`:501`（改名 `.shp`）、`:520`（SHX 逐条写）、`:621-668`（`.list`/属性）；`k/b.java`（DBF 导出；注意其 GB2312 11 字节截断**不照搬**） | **沿用作流式参照** | 我们导出器现为整份拼内存（见 1.D）；ttcj 的「逐记录写临时文件→改名」可作参照，但字节格式/编码按我们契约与现单测 |

### 1.B 2D LOD / 渲染上限

| 能力项 | 参考项目 | 文件/类:行号 | 处置 | 理由/落码约束 |
|---|---|---|---|---|
| 视口按需取数/分页窗口 | mapcore/terra | `terra_engine_api_map.md:51`（`ChunkedFeatureStore` 46 方法：open/`ensure_block_spatial_index`/`ensure_loaded`/`evict_if_needed`/`RankedQueryCache`）、`:56`（`ProjectContainer` 27）、`:106`（`GdalVectorCursor` 6：next/reset_window/set_simplify_tolerance/set_should_cancel）；`tem/d80/勘测助手_策略与引擎_对照分析.md:117`（分页游标 `offset=page×128,count=129`）、`:168`（游标按窗口读） | **沿用思想（不搬容器/GDAL）** | 主库已有 `ProjectDb.queryViewport` 视口分页（1.D 实测 OFFSET 1M 尾 0.198s / keyset 0.006s）；Q-LOD-02 取 keyset 即可，不引分块容器 |
| 格网索引（RIndex/CIndex + bbox） | ttcj | `lkmap/c/b.java:82`（`_I` 建表：`SYS_ID/SYS_OID/RIndex/CIndex/MinX..MaxY` + 复合索引）、`lkmap/c/c.java:108,448,466-467,501,508`（写/重算/读格网列） | **适配（已有等价能力，不新建）** | 本仓主库 bbox SQL + `SpotGeometryStore` 按需读（1.B 下两行）；不引 ttcj 第二套格网 |
| 原始几何按需读（不驻留全量顶点） | 本仓 `SpotGeometryStore` | `data/spot/SpotGeometryStore.kt:23,30`（`recordOffsets`）、`:221,530`（每行 `RandomAccessFile` 重开）、`:461`（`simplifiedRing`）、`:490`（`forEachMbrIntersecting`）、`:535,549-550`（`readOriginalRing`/`readRawFirstRing` seek） | **沿用（现状；LOD 复用其索引）** | 点选 PIP 用原始环、抽稀只进绘制层；行 :221/:530 每环重开文件是 perf30k 慢因之一，Q-PERF-03 若复用流可顺带受益（不改判定） |
| 渲染预算/截断/快照 | 本仓 | `data/spot/VectorLayerOverlay.kt:39,50`（`MAX_VISIBLE=4000`）、`:117,131,154`（超限 return 截断）；`presentation/screen/FeatureOverlay.kt:37,209,216,250`（分桶快照 `drawSnapshot` vs legacy）；`data/store/MainDbBridge.kt:397,509-515`（`MAX_RENDER_FEATURES=5000` 加载上限占位）、`:511,528`（`currentViewportOrGlobal` 现恒全域） | **沿用并扩展** | 主库层走 `FeatureOverlay` 快照管线扩 LOD 钩子（Q-LOD-09）；旧 SHP `VectorLayerOverlay` 只读层随 R3 退役，不扩功能；`currentViewportOrGlobal` 占位改为真视口（Q-LOD-01） |
| 尺度假回/调度（√2 滞回、50ms 轮、帧泵三态） | terra | `tem/d80/勘测助手_策略与引擎_对照分析.md:187-204`（50ms 轮 deadline；尺度变化 ≥√2 才重建）、`:213-228`（`TerraMapFramePumpPolicy.nextFrame` = Stop/Immediate/Delayed(16ms)）、`:173-185`（`DirectDrawMeshCache.drop_cell_back` LRU + 字节预算） | **沿用思想（首版只做档位滞回，不搬帧泵/Vulkan/四级预算）** | 用户预判「先运行时简化，预计算后置」；√2 滞回用于 tier 切换防抖（Q-LOD-03/10）；帧泵三态归 O-09 远期 |
| 简化/裁剪阈值 | 林地通 MapZone | `no/FeatureLayer.java:410-470`（`q0(..., 2.5d)` 简化 + `i0(geometry, envelope)` 视口裁剪） | **沿用思想** | 阈值以屏幕像素（建议 1.5px/4px，Q-LOD-03）而非 2.5d 地图单位；不搬 native |
| 点密度抽稀/聚合 | — | 三参考项目均未找到点抽稀实现（MapZone/ttcj 直绘、terra 容器无抽稀证据） | **不可用（不编造）** | Q-LOD-04 首版用本仓已有截断雏形改等间隔抽样；网格去重/簇聚合后置，待实测 |
| 属性懒加载 | 本仓 | `MainDbBridge.kt:509-515`（`readLayer` 一次取全列构建 `MapFeature`） | **适配** | Q-LOD-06 甲：渲染只取 `nameField` 一列（`queryViewport` 投影裁剪）；属性页仍按需读全列 |
| AR 隔离 | 本仓 | `docs/对照可优化项台账.md` O-15（AR 60/140/340m 半径阶梯 + 35m 锚点；LOD 只管 2D 视口） | **沿用约束** | 不把 2D LOD 抽样/预算混入 AR 链；`AR O-15` 独立 |

### 1.C CANTOPEN / 兜底与根策略

| 能力项 | 参考项目 | 文件/类:行号 | 处置 | 理由/落码约束 |
|---|---|---|---|---|
| 主库根三态裁决 | 本仓（d010/d016/d024） | `data/store/StoragePolicy.kt:17`（object）、`:20`（`MainDbLocation(root, preferred, migrationPending)`）、`:30`（`PREFERRED_ROOT_SEGMENT="JonyMap/data"`）、`:33`（`FALLBACK_ROOT_SEGMENT="Download/JonyMap/data"`）、`:42-51`（A10 legacy / A11+ MANAGE→公共根；否则 Download 兜底 preferred=false/migrationPending=true）、`:64`（`dbFile`）、`:71`（`needsMigration`）；`MainDbBridge.kt:62`（`resolveLocation`）、`:591`（`openMainDb`） | **沿用骨架；Q-C-01/02/03 改「未授权时落点」与直读替代** | 预检实锤无 MANAGE 时外部 .db 被 FUSE/MediaProvider 拒（CANTOPEN）；**不硬改公共根语义**，只把 `preferred=false` 的落点改为应用私有根 + 导出副本 |
| 三段式迁移/中断状态机 | 本仓 | `StoragePolicy.kt:93`（`MigrationStage` IDLE/COPYING/VERIFYING/PROMOTING/DONE/FAILED）、`:120`（`Recovery`）；`data/store/ManageAccessGuide.kt:55-61`（引导/迁移判定） | **沿用** | Q-C-03 旧 Download 库可读→迁私有根后清旧，失败保留不删；判定沿用三段式（复制→校验→删旧），不双库 |
| SHP 私有根先例（同构给主库） | 本仓 | `core/layer/ShpDataRoot.kt:22`（object）、`:25`（`PRIVATE_SEGMENT="layers"` → `getExternalFilesDir(null)/layers`）、`:34-48`（三态 `resolve`）、`:54-63`（`from`） | **沿用（Q-C-01 甲：`.../files/db`）** | 与 SHP 外置私有路径同级风格一致、adb pull 可取证；不选内部 `filesDir`（难人工取库） |
| 桌面直读替代（导出副本） | 本仓 | `MainDbBridge.kt:256-330`（`exportLayers`：DB `:284-304` VACUUM INTO+`integrity_check`；SHP `:305-317`；KML `:319-328`）；`MainDbExporter.kt`（见 1.D） | **沿用（Q-C-02 甲）** | 无 MANAGE 时把 DB 副本导出到 Download（MediaStore/现有导出范式）；1M 库 DB 导出实测 29.1s 可行 |
| 工程根组织（数据集中应用根子目录） | ttcj | `ZRoadMap/aa/i.java:47-56`（`b()+"/Data/<工程名>"`、`Project.dbx`/`TAData.dbx`）、`ZRoadMap/aa/h.java`（建工程复制 SysFile）、`Tools/j.java:1773-1777`（首启复制资源） | **不可用（根降级路径不存在）** | ttcj 根固定/用户选，无「不可写→降级」逻辑；仅参考其「根下按工程分目录」组织，我们的 `StoragePolicy.projectDir` 已覆盖 |
| 兜底文案/源码钉同步 | 本仓 | `StoragePolicy.kt:33` 常量、`ShpDataRoot.kt:16` 注释、`ShpFreezeSourceTest`（源码钉） | **适配（Q-C-04）** | 「Download 兜底」改「应用私有暂存（授权后自动迁移至 JonyMap）」，测试同批改 |
| API 分档记录 | 本仓预检 | `tem/d025/emu_api29/EVIDENCE_API29.md`、`emu_api33/EVIDENCE_API33_MANAGE.md`、`emu_api36/nomanage/NOMANAGE_API36.md`、`emu_api33/nomanage/NOMANAGE_API33.md` | **沿用** | API29 legacy / API30+ MANAGE / A11+ scoped storage 分档写清；API31 无镜像按 API33 代测的注记保留 |

### 1.D 性能 / 流式导出

| 能力项 | 参考项目 | 文件/类:行号 / 证据 | 处置 | 理由/落码约束 |
|---|---|---|---|---|
| 全量读/导出上限（`readAll`） | 本仓 | `MainDbExporter.kt:37`（`readAll`）、`:57`（`if (offset > MAX_EXPORT_ROWS) break`）、`:381`（`MAX_EXPORT_ROWS=500_000`） | **适配（Q-PERF-02/05）** | 实测：先装 ~50.5 万对象再**静默截断**；须改「上限前置明示拒绝 + 提示」；分页改 keyset 或保留 OFFSET 并设页上限 |
| SHP 导出内存形态 | 本仓 | `MainDbExporter.kt:251`（`writeShp`）、`:274`（`ByteArrayOutputStream(100 + records.size * 256)`）；`MainDbBridge.kt:311`（调用）；证据 `emu_perf/shp_300k_crash.txt`（`writeShp:274` 76.8MB OOM） | **适配（Q-PERF-01）**：按记录/页写 `FileOutputStream` | 现全量 `records` + 整份 byte[]；1M 不可行；流式化需单测钉字节一致 |
| KML 导出内存形态 | 本仓 | `MainDbExporter.kt:107`（`toKmlDocument` `buildString`）、`:117`（`appendKmlPlacemarks` `StringBuilder`）；`MainDbBridge.kt:319-328`（`writeText`）；证据 `emu_perf/kml_100k_crash.txt`（`:139` 99.6MB OOM） | **适配（Q-PERF-01）**：`XmlSerializer`/`BufferedWriter` 边读边写 | 10 万点即 OOM；先设 5~10 万上限+提示，流式化后放宽 |
| 导出规模分阶段 | 用户预判 + 本仓实测 | 100k SHP 4.701s 成功 / 300k 12.873s OOM / 1M DB 29.119s 成功（`emu_perf/export_*.timing.json`、`db_1m_export_verify.out`） | **沿用**：先 3 万/10 万→100 万分期，阈值实测后定 | 模拟器口径，不代表真机；真机复测 Q-PERF-08 |
| 迁移 VFD 校验批量化 | 本仓 | `data/store/ShpToMainDbMigrator.kt:165`（`migrate`）、`:411`（`verify`）、`:453`（`readAllRows`）、`:584`（分页读）；`data/parser/dbf/DbfAttributeReader.kt:69,87,93,114,138`（每行 `RandomAccessFile` 重开）；`emu_perf/perf30k_anr.txt`（VFD-05 `readRecordOnce:93` 栈） | **沿用判定语义，适配实现（Q-PERF-03）**：复用单流/批读 | perf30k 30k 点迁移 ≈625s（IMPORT 342.8s + VFD/归档 276.2s）；V-FD-01~07 判定不变（单测钉死） |
| 批量写入/索引/分页 SQL 基准 | 本仓 | `emu_perf/sql/{write,query,vacuum}_*.sql`、`write_*.out`、`q_summary.txt`、`vac_*.out`；`data/store/MainDbSchema.kt:12`（`SCHEMA_VERSION`）、`:109`（`featureTableDdl`）、`:136`（`sqlTypeOf`）、`:148`（`viewportWhere`）；`ProjectDb.kt:238`（`queryViewport`）、`:422`（`vacuumInto`） | **不改码（数据充分）** | 单事务写入+双索引 100k/300k/1M=0.52/1.87/5.82s；1M `VACUUM INTO` 1.013s；`EXPLAIN` 见 `SCAN TABLE`（Q-PERF-06 先观察） |
| DB 导出（VACUUM INTO+integrity） | 本仓 | `MainDbBridge.kt:284-304`；`ProjectDb.kt:422`（`vacuumInto`，A10 <3.27 兜底副本） | **沿用（Q-PERF-07 维持现状）** | 1M 29.1s 中主要为 FUSE 写 208MB；可选优化不改默认 |
| 导入分批 | 本仓 | `data/store/ShpImporter.kt:24`（`batchSize`）、`:56`（`import`）、`:151`（`insertFeatureBatch`）、`:185`（`DEFAULT_BATCH_SIZE=2000`）、`:187`（`import_offset_<lid>`） | **沿用** | R1 已验中断续传；perf30k 每批 ≈22.9s（含 VFD 外导入），Q-PERF-03 后应显著降 |

### 1.E 桌面契约 W-01~03（TongshanForest / 主库导出契约）

| 能力项 | 参考项目 | 文件/类:行号 / 证据 | 处置 | 理由/落码约束 |
|---|---|---|---|---|
| 桌面端伴生索引定性（非主库） | TongshanForest | `docs/主库建库参考映射表.md §1`（`config/spatial_index/toy-*.spatial-index.sqlite`：`meta`+`rt_`+`cen_`+`props_`+`wkb_`；`spatial_index.py:19/1319/1679`，`data_loader.py`，`attribute_table.py`，`build_index:1118`，`query_ids:1314`，`ensure_wkb_table:1388`） | **沿用结论**：桌面读我们导出 DB/GPKG 副本；**不把桌面索引当主库、不造伴生索引** | 其 rowid=要素顺序号绑定 shp 管线；我们主库 JONYID/`c_<fid>` 自主；桌面端 .gpkg 白名单属其独立工单 |
| 本仓导出契约 v1（冻结） | 本仓 | `docs/主库导出契约.md`；`tem/d025/paper/文档治理与桌面契约复核.md`（逐项一致，W-01~03 待拍） | **冻结；按拍板改文字/补边界，不改格式/不改码（W-03 除流式化另批）** | 导出副本结构已被 G1/G2 桌面契约依赖；W 仅文字/边界说明 |
| 固定表 9 张 vs 每层 `feat_<layer_id>` | 本仓 | `MainDbSchema.kt`（固定表 9：audit/backup_log/dict/field_def/layer/meta/photo_ref/rule/seq；层表 `feat_<id>`）；d025 导出副本 `sqlite_master` 实测 | **W-01：改契约文字（不改码）** | 不是功能变更，消除「10 张表」误读 |
| 空层跳过 / 全空报错 | 本仓 | `MainDbBridge.kt:310`（`if (features.isEmpty()) continue`）、`:316`（SHP 全空）、`:324`（KML 全空） | **W-02：契约补行为说明** | 实现已存在，契约未写 |
| 导出规模上限/大层 OOM | 本仓 + 实测 | `MainDbExporter.kt:57,107,117,274,381`；`emu_perf/*_crash.txt`、`export_*.timing.json` | **W-03：契约补「已知限制」+ 与 Q-PERF-01/02 同批拍** | 1M DB 可、KML 100k / SHP 300k OOM、1M SHP >4min 未完成；契约未承诺规模，但事实须写明 |
| 桌面读法（schema 版本/WKB/`c_<field_id>`/`field_def`/JONYID/表名） | 本仓 | `docs/主库导出契约.md §2`、`MainDbSchema.kt:12`（user_version=1）、`:136`（`sqlTypeOf`） | **冻结不变** | 桌面端只能直读契约内结构；W-01~03 不触碰字段/编码/命名 |

---

## §2 待拍项（逐条：问题 / 选项 / 影响 / 建议）

### 2.1 Q-R2-01~06（`阶段3_R2R3退役纸面方案.md`）

| 编号 | 问题 | 选项 | 影响 | 建议（含原则预判对照） |
|---|---|---|---|---|
| Q-R2-01 | R2 摘除 `ShpLayerImporter` 写侧时，staging 三助手（`newStagingDir/stagingRoot/cleanupStaging`）落点？ | 甲 新 `core/layer/ShpStaging.kt`；乙 并入 `ShpDataRoot` | 甲职责清晰（staging 仅服务 ZIP/SAF 导入，与存储根裁决分离）；乙少一文件但与根裁决耦合 | **建议甲**（与预判「R2 只摘 SHP 写侧、最小变更面」一致） |
| Q-R2-02 | R2 删写侧后 `recoverPendingSwaps` 旧 swap 恢复是否保留？ | 甲 迁入 `ShpSwapRecovery`/`ShpLayerStore` 保留；乙 随写侧删除 | 旧版本可能留 `.tmp/.bak/journal`；保留可避免只读窗口扫描出半套目录/脏残留；删则残留不回收 | **建议甲**（代码搬迁移，不改判定） |
| Q-R2-03 | R3 前残留**不可迁**旧层（`xiaoban4490/wgs84/zm4490`、旧探针、非法夹具）去留？ | 甲 R3 前人工授权归档/删除（`E:\archive`+本地）；乙 R3 仍保留只读 scan/迁移入口（R3 只删缓存不删 scan）；丙 R3 直接不加载（残留仍在盘上不可见） | Q-FD-11 只拍「拒迁只读」；R3「旧 SHP 不再加载」需先定残留。甲先归档后收口；乙最保守但留写侧入口延续；丙留不可见孤儿目录 | **建议甲**（若暂不授权则乙；**不推荐丙**） |
| Q-R2-04 | `map_layers.json` 旧 SHP 条目在 R3 的处置？ | 甲 只内存过滤 SHP 条目、不写回 JSON；乙 加载后写回清理（保留备份）；丙 不动 JSON | 甲回滚最安全、无数据丢失；乙彻底但回滚靠 scan/备份；丙可能渲染/列表幽灵行 | **建议甲**（补单测：过滤仅内存、保存仍不含 MAIN_DB） |
| Q-R2-05 | 遗留 `cacheDir/layers` 清理时机？ | 甲 首次启动一次性删除（幂等、失败忽略）；乙 不主动删（系统/用户清缓存自然回收） | 甲不留残留；纯派生缓存可重建，风险极低；乙简单但盘上残留 | **建议甲**（R3 批内，随删 `LayerCacheManager`） |
| Q-R2-06 | R2/R3 版本号与开工次序？ | 甲 R2=1.2.x(7)、R3=1.3.0(8)；先 R1 真机 9 项全过再开 R2；乙 合并一次 | 甲每批独立质量门/回滚（Q-FD-12 甲）；乙少一次出包但回滚面大、R1 未关就动 R2 | **建议甲**（R2 真机验收可与 R1 补验同趟连机顺跑；**R1 未关不开 R2 代码**） |

### 2.2 Q-LOD-01~10（`2D_LOD_渲染分级_纸面方案.md`）

| 编号 | 问题 | 选项 | 影响 | 建议（含原则预判对照） |
|---|---|---|---|---|
| Q-LOD-01 | 视口驱动主库层取数方式？ | 甲 `MapLayer` 增分页 provider/回调，主库层不再一次性拿全 `features`；乙 保持 `MapLayer.features` 列表但随视口变化重查替换 | 甲彻底、内存可控，但触及 `FeatureOverlay`/点选/AR/导出选中多消费方；乙改动小、仍受 `MAX_RENDER_FEATURES` 限制 | **建议甲为主，分步**：先 provider 只替换主库层查询，其他层不动（与预判「先视口 bbox+分页+渲染上限」一致） |
| Q-LOD-02 | 分页策略与页大小？ | 甲 keyset(`fid>last`)+页 1000~2000；乙 沿用 OFFSET+页 2000~5000；页大小待实测 | keyset 稳但需验证 SQLite 计划；OFFSET 现成简单；d025 1M 实测 keyset 0.006s vs OFFSET 尾 0.198s | **建议甲**，先以实测两种 SQL 耗时再定页大小（数据已支持 keyset） |
| Q-LOD-03 | LOD 档位与阈值（首版）？ | 甲 zoom≤11/12~13/≥14 + 1.5px/4px；乙 只做 LOD0/1 两档；丙 先只接视口分页+预算抽样不加抽稀 | 甲效果最全但验收多；丙最快见效且不引入视觉风险 | **建议先丙（分页+预算）→ 再加甲（3 档）**，以现场 p90 帧率数据驱动（与预判「先运行时简化、预计算后置」一致） |
| Q-LOD-04 | 点要素过密处理？ | 甲 沿用等间隔抽样（可能丢局部密度）；乙 屏幕网格去重/首点保留；丙 簇聚合数字标 | 甲最简、日志可证；外业点层通常稀疏；乙均匀但实现稍多；丙复杂度高、无参考实现 | **建议甲首版**，密度层实测后再议乙（不编造参考） |
| Q-LOD-05 | 抽样/截断是否 UI 提示？ | 甲 仅日志（`XC_Render`）；乙 轻提示「已抽样，请放大」；丙 层角标数量 | 甲零打扰但现场可能误认丢数据；乙明确但打扰；丙常驻信息多 | **建议甲+乙**（仅在发生抽样时一次 Toast/条，不常驻；与预判「不默认全隐/明示」一致） |
| Q-LOD-06 | 属性懒加载边界？ | 甲 渲染只取 `nameField` 一列；乙 渲染连 `nameField` 都不取（选中时再查）；丙 不做（保持全列） | 甲少取列且标题正确；乙最省但选中标题异步闪；丙内存压不住百万 | **建议甲** |
| Q-LOD-07 | 预计算 LOD 是否立项/门控？ | 甲 不立项，仅 A（运行时）；乙 设数据门控（按需 DP 占帧>阈值 或 单层>30 万）再立项；丙 直接做 B（预计算） | 甲简单；乙可预期但需先写死指标；丙风险高、改动面大 | **建议乙**：先写死门控指标（本轮/真机实测），未触发不写码（与预判「预计算后置」一致） |
| Q-LOD-08 | LOD 缓存策略？ | 甲 LRU 按 `(layerId,rev,tier)` 缓存简化后 `FloatArray`；乙 只缓存当前视口一帧；丙 不缓存每次重算 | 甲省重复计算（拖回同处/切档返回）；乙内存最小；丙最慢 | **建议甲**（上限 8~16 层×档，超限淘汰） |
| Q-LOD-09 | 与 r56c 管线/旧 SHP 层关系？ | 甲 主库层走 `FeatureOverlay`+r56c 管线并扩 LOD 钩子；乙 另接新渲染器 | 甲复用裁剪/预算/抽样/线程池；乙重复建设 | **建议甲**（`VectorLayerOverlay` 旧 SHP 只读层不扩功能，随 R3 退役） |
| Q-LOD-10 | 验收指标口径（量化门）？ | 建议值：首屏视口加载 p90 ≤300ms；拖/缩放 p90 帧 ≤22ms（或 jank%）；单帧顶点≤预算；`sampled/culledOut/lodTier` 日志可查；LOD2 边界目视可辨；点选/编辑/导出逐位不变 | 不拍数字则无法验收；真机实测后才能校准；硬门槛「点选/编辑/导出不受 LOD 影响」不可退 | **建议：纸面只给建议值，真机实测后校准；硬门槛先拍**（与预判「先测再定阈值」一致） |

### 2.3 Q-C-01~05（`API36_CANTOPEN_前置调研.md`）

| 编号 | 问题 | 选项 | 影响 | 建议（含原则预判对照） |
|---|---|---|---|---|
| Q-C-01 | 私有兜底根选型？ | 甲 `getExternalFilesDir(null)/db`（与 SHP `.../files/layers` 同级）；乙 `filesDir/db`（内部存储） | 甲与现有外置私有路径风格一致、adb pull 可取证；乙更私密但更难人工取库、占内部存储 | **建议甲**（沿用 `ShpDataRoot` 先例；预判「候选私有兜底」） |
| Q-C-02 | 桌面直读替代？ | 甲 无 MANAGE 时仅导出副本到 Download（MediaStore，已有 Csv/Log 导出范式）；乙 只做分享 Intent；丙 不提供 | 甲延续「归档/传电脑」习惯、不要求权限；乙依赖分享目标；丙现场没法取库 | **建议甲**（不硬改公共根；预判「明确降级提示」） |
| Q-C-03 | 旧版 Download 兜底库处理？ | 甲 启动检测到 `Download/JonyMap/data/default/default.db` 且 app 可读 → 迁到私有根后清旧；乙 不自动读旧 Download，提示授权或手工导入 | 甲无感升级但多兼容代码；乙简单但旧兜底数据可能像「丢失」 | **建议甲**（只在可读时迁，失败保留不删；沿用三段式不双库） |
| Q-C-04 | 兜底期是否保留「Download 兜底」字样？ | 甲 全改「应用私有暂存（授权后自动迁移至 JonyMap）」；乙 不改（文案误导） | 甲诚实；需同步 `ShpDataRoot`/`StoragePolicy` 注释与 `ShpFreezeSourceTest` 源码钉 | **建议甲**（与预判「明确降级提示」一致） |
| Q-C-05 | 排期？ | 甲 Phase 2 前置首件（与 G2 文档/性能同批）；乙 并入 R3 后；丙 暂不修仅标签 | CANTOPEN 影响无 MANAGE 期间整个主库可用性与「不阻塞作业」承诺 | **建议甲**：约 1 小批次（改路径+文案+单测+模拟器/真机验收；预判「API36 CANTOPEN 挂 Phase 2 前置调研」） |

### 2.4 Q-PERF-01~08（`性能前置_100万可行性分项数据.md`）

| 编号 | 问题 | 选项 | 影响 | 建议（含原则预判对照） |
|---|---|---|---|---|
| Q-PERF-01 | 导出器流式化？ | 甲 SHP：`ShpRecordEncoder/DbfRecordEncoder/ShxBuilder` 按页写 `FileOutputStream`，不再累积 `ByteArrayOutputStream`；KML：`XmlSerializer`/`BufferedWriter` 边读边写；乙 不流式，仅限规模 | 甲落地批次另开；需单测钉「输出字节与现实现一致 + 1M 不 OOM」；乙保留 OOM 风险 | **建议甲**（预判「导出流式/分页避免全表进内存」） |
| Q-PERF-02 | 导出规模上限与前置拒？ | SHP 单层上限（实测 100k 4.7s 成功、300k OOM；建议先设 20 万/层或按字节预估拒并提示）；KML 先设 5~10 万上限；同时核实 `MAX_EXPORT_ROWS` 语义 | 上限值须先定口径（用户确认）；不改码也可先在 UI 提示；不改则 50 万静默截断继续误导 | **建议：设上限+前置拒绝明示**；`readAll` 50 万上限改「拒绝不静默截断」（预判「超上限明示不静默截断」） |
| Q-PERF-03 | 迁移 VFD 批量化？ | 甲 `DbfAttributeReader` 复用打开流/按批读，`readFeatureBbox`/`originalRing` 复用 SHP 流，VFD-04/05 合并为一次顺序扫描；乙 不改 | 甲 30k 10 分钟→目标分钟级；须保持 V-FD-01~07 判定语义不变（单测钉死） | **建议甲**（perf30k ANR 栈已定位 VFD-05 每行重开 DBF） |
| Q-PERF-04 | 迁移后台化/降主线程负载？ | 甲 迁移期间暂停/降采样该层渲染（LOD/抽稀）或后台线程 verify；乙 不改 | 甲避免 ANR（perf30k 实测 ANR：主线程 `VectorLayerOverlay.draw` 30k 全量绘制 + GC 14.5GB）；乙保留风险 | **建议甲**（与 LOD 纸面联动） |
| Q-PERF-05 | 分页 keyset？ | 甲 `fid > lastFid ORDER BY fid LIMIT n` 替代 OFFSET；乙 保持 OFFSET | 1M 尾部 0.198s → 0.006s（约 30×）；改 `MainDbExporter.readAll`/视口分页，需契约回归 | **建议甲**（预判「先测再定」已测：keyset 明显优） |
| Q-PERF-06 | bbox 索引利用？ | 甲 评估 `ix_bbox` 复合列序/覆盖索引或真机 RTREE 可用性；乙 只观察不改码 | `EXPLAIN` 显示 `SCAN TABLE feat_10`（narrow/mid 也未走 bbox 索引）；只观察不改码，与 R1 bboxFallback 策略一致 | **建议乙（先只观察/真机复测，暂不改码）**，入优化池 |
| Q-PERF-07 | db 导出 FUSE 写成本？ | 甲 先写 app 私有缓存再复制；乙 维持现状（可接受即不改） | 1M 208MB 写 `/sdcard` 29s；甲可能改路径/留两份；乙简单 | **建议乙（维持现状）**，除非真机测出不可接受 |
| Q-PERF-08 | 真机复测？ | 连机后复测：1M 写入/分页/db 导出、30k 迁移耗时、导出 OOM 阈值（堆上限/FUSE 速度与模拟器不同） | 与 R1 真机 9 项执行卡同趟可顺带；模拟器口径不代表真机 | **建议做**（连机顺带，不单独排期） |

### 2.5 契约 W-01~03（`主库导出契约.md`）

| 编号 | 问题 | 选项 | 影响 | 建议（含原则预判对照） |
|---|---|---|---|---|
| W-01 | §2.2「固定表（9）」把 `feat_<layer_id>` 混排同一串，易被读成 10 张表 | 甲 改文字：「固定表 9 张：meta/layer/field_def/photo_ref/rule/dict/audit/backup_log/seq；每层另有 `feat_<layer_id>`」；乙 不改 | 非功能/不影响读程序；改后语义准确 | **建议甲**（只改契约文字，不改码/不冻结内容；预判「冻结桌面读取契约」） |
| W-02 | SHP/KML 空层跳过（`MainDbBridge.kt:310`）、全空抛「选中图层全部没有要素可导出」未写入契约 | 甲 契约补一句行为说明；乙 不改 | 桌面/现场对空层结果预期；实现已有 | **建议甲** |
| W-03 | 契约未写导出规模上限/已知 OOM 限制（1M DB 可、KML 100k OOM、SHP 300k OOM、1M SHP >4min 未完成；`readAll` 50 万静默截断） | 甲 契约补「已知限制」段；乙 不改契约仅性能纸面记录；丙 补限制并同批改实现（流式化 Q-PERF-01） | 1M DB 29.1s 可交付，大层 SHP/KML 不可；不写清会误导桌面/现场；丙改动最大 | **建议：甲+丙同批**——先按 Q-PERF-02 定上限写「已知限制」，流式化完成后更新；**未流式化前先写已知限制；不改格式/字段**（与预判「冻结桌面契约 schema/WKB/c_field_id/field_def/JONYID/表名」一致） |

---

## §3 不可用 / 未取证（如实标注）

1. **mapcore/terra**：本机无源码树，只有 APK 符号清单（`terra_engine_api_map.md`）与 d80 反汇编分析（`:168-228`）；类名/方法存在可用，**方法内部行号无**；GDAL/Vulkan/容器/四级内存预算不可搬。
2. **TongshanForest**：本机无桌面端源码树，`spatial_index.py`/`data_loader.py` 行号来自既有存档（`主库建库参考映射表.md §1`），本轮未重新打开桌面端仓；`.gpkg` 白名单属桌面仓独立工单。
3. **林地通 MapZone 图层级只读门**：反编译 Java 中无图层级 `Editable` 门（只有表单单元格 `STATE_NON_EDITABLE`）；图层可编辑性由 ZDB/native 管理。只读门用本仓现成实现，不硬造参照。
4. **点抽稀/聚合**：三参考项目均未见实现；Q-LOD-04 首版用本仓 `MAX_VISIBLE` 截断改等间隔抽样，不宣称有外部参照。
5. **模拟器口径**：d025 性能/导出/G1 数据均为 API33/API36 模拟器（x86_64、堆 192MB、FUSE `/sdcard`），不代表真机绝对值；真机复测见 Q-PERF-08 / `R1真机9项执行卡.md` T8。

---

## §4 约束

- 本表为**拍板前**纸面：不改产品源码、不落 R2/R3 码、不迁/删旧层、不碰旧仓 0.8.16/RTK/ARCore/旧探针/旧包 0.8.24。
- 拍板后按「每批最小变更面→全量单测→出包→dex/SHA-256→模拟器回归→连机真机→LOCAL=REMOTE」推进；R1 真机 9 项全过前不开 R2。
