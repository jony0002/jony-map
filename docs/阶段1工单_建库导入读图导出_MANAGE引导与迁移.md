# 阶段 1 工单：主库建库/导入/读图/导出 + MANAGE 引导与迁移

> 2026-12-22 晚·十一 纸面（先确认后落码）。上游：`自研SQLite主库_schema定稿纸面.md`（§2.24 全拍板）、`主库建库参考映射表.md`。本工单范围写死，只做下述 7 项；落码走质量门（全量单测 0 失败→dex 抽查→签名→SHA-256→LOCAL=REMOTE→执行单）。
> 边界：不改 namespace/包名/applicationId；不引 GDAL 运行时；不复制私有 so/源码；不反编；不碰旧仓 0.8.16/RTK/ARCore；照片 DCIM/JonyMap 不动。

## 0. 范围写死（只做）

1. **主库 schema 与建库**：工程路径 `/sdcard/JonyMap/data/<工程>/<工程名>.db`（方案甲）；表含 meta（schema_version/工程信息/批量进度批号）、layer（图层注册）、field_def（c_<field_id>，field_id 不复用）、feat_<lid>（WKB+属性+JONYID 唯一索引+created/updated_at，合表）、photo_ref（相对路径）、rule/dict（随 v1 建好阶段 4 激活）、audit、backup_log、seq（每层独立序列）；user_version pragma 钉版本；rtree 可用则虚表+触发器，不可用 bbox 列降级（设备 SQLite 3.28 无 rtree 的降级路径已有 d006 先例）。
2. **导入 SHP → 主库**：用现有 ShpParser/DbfHeader 读源（不引 GDAL）；逐要素分批事务写库（每批 2000 起调）；JONYID 每层 seq 初始化与持久化；field_def 映射（源字段名→field_id 列）；**源 SHP 不复制进工程目录**；批量导入只记一条汇总 audit（批号+要素数+结果）；进度批号记 meta 表续传；异步+进度回调。
3. **读图/加载**：视口/分页/按范围查询（rtree/bbox SQL），不全表进内存；渲染上限与简化沿用现有链；与 SpotGeometryStore/AR 读链的对接点=主库层不建 cacheDir 派生缓存（库内索引即索引）；SHP 层维持现状双轨。
4. **导出 SHP/GeoJSON**：主库→SHP（沿用现有 writer 改造为导出器）/GeoJSON；GPKG 导出（标准三元表+8 字节头 WKB，EPSG:4490）供桌面端 pyogrio 直读（桌面白名单=桌面仓独立工单）。
5. **MANAGE 引导 UX（A11+）**：首次建库/启动引导授"所有文件访问"；未授权时 Download/JonyMap/data 临时兜底+状态提示"授权后迁移"；授权成功后**复制→两端校验（行数/表清单/integrity_check）→删旧**三段式；防中途杀进程（迁移状态+临时库名约定，中断后任一时刻只有一个运行态主库），失败保留旧库不丢数据；A10 走 legacy 直用根路径。
6. **单测 T-D01~T-D15**（清单见 §2）。
7. **真机验证**：LYA-AL00（A10 legacy 根路径）+ Mate 70 Pro（API≥31 MANAGE+FUSE WAL 并发/性能）；FUSE 与模拟器差异实测；SAF/Android/data 未实测项列验证记录、不默认使用。

## 1. 最小变更面

**新增（全在 `data/store/` 新包，约 8 文件 ≈1300 行）**：
- `StoragePolicy.kt`：路径裁决（A10 legacy / A11 MANAGE / Download 兜底）、迁移三段式状态机
- `ManageAccessGuide.kt`：MANAGE 引导 UX（设置页跳转+状态确认）
- `ProjectDb.kt`：开库/PRAGMA（busy_timeout/foreign_keys/WAL 真机降级）/integrity_check/VACUUM INTO 备份
- `ProjectSchema.kt`：DDL 模板（feat_<lid> 动态建）+user_version 迁移骨架
- `LayerDao.kt` / `FeatureDao.kt`：注册/分页视口查询（rtree/bbox 双路径）
- `SeqAllocator.kt`：每层发号/持久化/不复用
- `ShpImporter.kt`：异步分批导入/续传/汇总 audit
- `Exporters.kt`：SHP/GeoJSON/GPKG 三出口

**接入点（改，最小）**：LayerRegistry 注册"主库层"（走既有渲染提取链）；图层管理器导入入口加"导入为工程主库"；导出入口。
**不动**：SHP 读取链、ShpLayerAppender/Deleter（阶段 2 才对主库层退役）、2a-2 缓存（仅 SHP 层）、照片链、UI 其他。

## 2. 单测清单 T-D01~T-D15

| # | 断言 |
|---|---|
| T-D01 | 建库幂等（重复执行不破坏，schema_version 不回退） |
| T-D02 | user_version 迁移骨架（v1→v2 占位升级可跑） |
| T-D03 | JONYID 每层独立发号：中断/并发一致；删除不复用；跨层 (layer_id,jonyid) 复合键查询 |
| T-D04 | WKB 往返（Point/Line/Polygon/Multi，EPSG:4490，无 GPKG 头） |
| T-D05 | rtree 触发器同步与 bbox 降级**同断言集**（同一批查询两种索引结果一致） |
| T-D06 | 批量导入中途异常全回滚（要素/seq 一致，audit 仅一条汇总不逐要素） |
| T-D07 | 导入续传按 meta 批号（中断重跑跳过已完成批） |
| T-D08 | 导出 GPKG/SHP/GeoJSON 往返：字段/几何/坐标系一致（GPKG 含 8 字节头+三元表） |
| T-D09 | 坏库检测（篡改页头）→ integrity_check 失败 → .bak 恢复 → audit 记 RESTORE |
| T-D10 | photo_ref 相对路径与 DCIM/JonyMap/<层>/<唯一值>/ 现状层级一致 |
| T-D11 | busy_timeout=30s 双连接并发写不互杀（WAL 单写多读） |
| T-D12 | integrity_check 例行（开库快速模式）+ detail JSON 4KB 截断记 truncated 标记 |
| T-D13 | MANAGE 引导/兜底切换：未授权→Download 兜底+提示；授权→根路径（状态机两分支） |
| T-D14 | Download→根路径三段式迁移：复制→行数/表/integrity_check 两端校验→删旧；**中断注入**（各阶段杀进程模拟）后任一时刻只有一个运行态主库、失败保留旧库 |
| T-D15 | field_id 不复用 + field_def 映射还原业务名（改名不动列） |

## 3. 真机验证项

| # | 机型 | 项 |
|---|---|---|
| V-1 | LYA-AL00（A10） | legacy 根路径建库/导入/读图/导出全链路；SQLite 版本；WAL 复测 |
| V-2 | Mate 70 Pro（API≥31） | MANAGE 引导 UX 走查；授权前后兜底切换；迁移三段式实机（含中途杀进程）；FUSE WAL 并发/性能（10 万要素导入+视口查询耗时） |
| V-3 | 两机 | rtree 编译项实测（`sqlite_compileoption_used('RTREE')`）；导出 GPKG 抽样 PC 端 pyogrio 加载 |

## 4. 回滚与未覆盖项

- **回滚**：主库层为纯新增包+最小接入点，异常时关闭"导入为工程主库"入口即回到纯 SHP 双轨现状，无数据破坏面；迁移三段式失败保留旧库（不丢数据是第一优先级）。**flag 关 = SHP 双轨原路径不变**（导入去向问询不出现、主库层不加载、map_layers.json 不动，行为与升级前逐位一致）。
- **存量数据口径（12-23 补，用户指示）**：**阶段 1 不做 42 层旧数据迁移，主库只服务新导入层**——存量 SHP 层维持"文件即真相+SHP 链"原路径；批量迁移策略留在池 P-Z，待阶段 2+ 再议。
- **坐标链核实（12-23 落账）**：源 SHP（.prj）→ `PrjTransform.toWgs84` **一次**（`ShapefileImporter.build` / `SpotGeometryStore.readOriginalRing` 内，4326 经纬度）→ `originalRing`（缺失回退 `simplifiedRing`）→ `WkbCodec.encode` **纯几何构造零变换** → 原样 WKB 入库；库层 `srid` 按拍板声明 4490（CGCS2000 与 WGS84 经纬度互用为既有 SHP/渲染/定位链现状语义，椭球差异厘米级，低于源数据与定位精度，不构成新误差源）。**无二次转换，确认成立**。
- **未覆盖（如实列）**：真机 FUSE WAL 并发性能未压测（V-2 才验）；SAF/Android/data 未实测（不默认用）；**GPKG 导出未实测，不宣称可直读**（V-3 抽样 pyogrio/QGIS 实机加载前，GPKG 导出件仅供存档、桌面可用性待证）；桌面端 .gpkg 白名单未改（桌面仓独立工单）；42 层存量 SHP 迁移策略=双轨过渡（池 P-Z 保留，阶段 1 不批量迁）。
- **不做（排阶段 2+）**：追加/删除/属性编辑/分割/合并/修边/属性表 UI/规则批量校验、AR 大数据 O-15、旧仓 0.8.16、RTK/ARCore。

## 5. 开工确认（2026-12-22 晚·十二已拍板，decisions §2.26）

1. 版本号：**bump 1.1.0**（主库阶段 1），versionCode 递增；执行单标"1.1.0 主库阶段 1"。
2. 入口：**feature flag 默认关闭**（`feature_main_db_import`，设置/实验功能入口），阶段 1 仅调试/实验开启，双轨过渡，关 flag 即回纯 SHP；真机验证通过再议默认开。
3. Mate 70 Pro：可用则排 V-2（与旧仓 0.8.16 验证另线跑、证据分开、不混场）；不可用先交 V-1+模拟器、V-2 挂账写清；**模拟器不得替代 MANAGE/FUSE 结论**。
