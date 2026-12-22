# 自研明文SQLite主库_调研与选型纸面

> **⚠️ 2026-12-22 晚·八 修订注（decisions §2.23）**：本文的「推荐单库 GPKG 兼容子集」**已被用户拍板取代**——最终定为**纯自研明文 SQLite schema（.db）**，GPKG 只作导出兼容；主库路径定 `/sdcard/JonyMap/data/<工程>/<工程名>.db`。定稿见 `自研SQLite主库_schema定稿纸面.md`（schema/变更面/单测以定稿为准）。本文的桌面端调研结论与工程实践借鉴部分仍有效。

> 2026-12-22 晚·只读调研+纸面（零代码/零迁移/零删除）。用户拍板：**放弃 SHP 真相，转自研明文 SQLite 主库**，库放工程路径可见处，SHP 只作导入源/导出产物，库要能拷贝给桌面端（TongshanForest）加载。本文先调研桌面端既有格式，再出选型与分阶段纸面；确认后才落码。不碰旧仓 0.8.16 / RTK / ARCore。

## §0 一句话结论

**推荐：单库 GPKG 兼容子集主库**（`Projects/<工程>/<工程名>.gpkg`：GPKG 三张标准元表 + 要素表 WKB 几何 + jony_ 前缀扩展表）——自研可控、无第三方库（JTS WKBWriter + 自写 8 字节 GPKG 头）、**桌面端 pyogrio 实测原生支持 GPKG 驱动，拷过去加一个后缀白名单即可加载**，QGIS 等外部生态天然兼容。桌面端 spatial-index.sqlite 的价值不在 schema 而在**工程实践**（指纹增量/原子替换/WKB 外置/续传/锁纪律），全部可搬。

## §1 桌面端调研（D:/vscode_document/TongshanForest，只读）

### 1.1 实物与表结构

- 盘上样本：`config/spatial_index/toy-*.spatial-index.sqlite` ×4（28KB，同一 schema）；`test.shp.spatial-index.sqlite` 本体未在工作树（meta 里 `source_path` 指向 `D:\tmp\basetemp_tongshan\...\toy.shp`，是测试产物）。命名规则 = `<shp名>.spatial-index.sqlite`（伴生，放源同级）或退化 `config/spatial_index/<stem>-<路径哈希8>.spatial-index.sqlite`。
- 表清单（sqlite_master 实测）：
  | 表 | 结构 | 用途 |
  |---|---|---|
  | `meta` | (key,value) KV | schema/builder 版本、源指纹、CRS WKT、逐层 features/total_rows/skipped |
  | `rt_<slug>` | rtree 虚表 (id,minx,maxx,miny,maxy,+fid) | 空间索引，id=源要素**位置顺序号**(0基) |
  | `cen_<slug>` | (id,cx,cy) | 质心（已停写，点标改由 rt_ bbox 中点现算） |
  | `props_<slug>` | (id,props JSON…) | 属性侧车（只建不填，Phase 4 预留） |
  | `wkb_<slug>`(+`_tmp`续传) | (id,wkb BLOB) | **几何 WKB 外置**（Phase 3.5，统一转 EPSG:4326） |
  | rt_ 附带 `_node/_parent/_rowid` | — | rtree 虚表影子表 |

### 1.2 判定：它是「伴生索引」，不是主库

**几何/属性真相仍是 SHP**。加载方式 = 「shp + sqlite 索引」：`viewport_bridge` 构建/复用索引（指纹=path+mtime+size 含五件套侧车）→ `viewport_query.query_ids(bbox)` 取 id → `wkb_` 表按 id 批量取 WKB（几何已外置可不回 shp）→ 属性回查走 DBF（props Phase 4 未实现）。**所以它回答不了「主库格式直接抄它」——它没存属性、没规则、没工程概念。**

### 1.3 能力盘点与可借鉴性

- 多图层：gdb 按 slug 分表（Q8 预留）；shp 单层 slug=main。**工程/字段规则/唯一值/导出：全无**（规则在应用层 attribute_table 等，不在库）。
- **可借鉴（工程实践，价值最高）**：①指纹增量缓存（命中 ≤1s）；②原子构建（`.building-<pid>-<uuid>.tmp` → os.replace + WinError5 指数退避）；③A14 断点续传（tmp 表跨会话常驻，取消=保留续传点，铁律「指纹未变绝不丢续传点」）；④WAL + busy_timeout=30000 分块事务（A1 锁纪律）；⑤构建锁双因子判死+孤儿抢占（A17/A18）；⑥WKB 外置按 id 批量取。
- **不可照搬**：坐标系（桌面索引期不重投影、WKB 表转 4326——与我们 4490 主库诉求不同）；rowid=顺序号语义（我们要稳定 fid）。

### 1.4 桌面端加载我们的库的成本（实测）

`pyogrio.list_drivers()` 实测 **GPKG/SQLite 均 raw 可用**。桌面端 `data_loader.py` 当前白名单仅 `.shp`/`.gdb`——加 `.gpkg` 分支即可直接读（CRS 由 gpkg_spatial_ref_sys 提供，桌面索引期不重投影的既有约定不受影响）。

## §2 三方对比

| 维度 | 通图 dbx（TAData） | 桌面端 spatial-index | GeoPackage（GPKG 兼容子集） |
|---|---|---|---|
| 几何编码 | 自研 SYS_GEO BLOB（不可解） | 标准 WKB（shapely）+外置表 | **标准 GPKG BLOB（'GP'头+标准 WKB）** |
| 空间索引 | 自研格网 RIndex/CIndex | rtree 虚表 | rtree 虚表+触发器（GPKG RTree 扩展，可选）或 bbox 列降级 |
| 属性 | `_D` 列（DBF 风格） | **无**（props 空表） | 要素表列（标准 SQL 类型） |
| 注册/元数据 | Project.dbx T_Layer 30 列 | meta KV | gpkg_contents/geometry_columns + jony_ 扩展表 |
| 规则/唯一值 | T_Layer UniqueValue 四件套 | 无 | jony_field_rule 自研（借鉴通图字段设计） |
| 互操作 | ✗ 私有 | ✗（仅自家） | **✓ pyogrio/QGIS/ArcGIS** |
| 手机端实现成本 | （参照） | 低 | 中（WKB writer+8字节头+元表，无新库） |
| 多文件/工程 | 两库（Project+TAData） | 每源一库 | **单库自包含** |

**判定**：通图验证了「SQLite 主库+格网索引」在同类外业产品可行，但私有几何编码是反面教材；桌面端验证了 rtree/WKB/工程纪律，但不是主库；**GPKG 兼容子集同时拿到互操作与自研可控**。

## §3 Schema 草案（推荐方案：单库 GPKG 兼容子集）

库：`Android/data/com.jony.map/files/Projects/<工程名>/<工程名>.gpkg`（工程路径可见、可整库拷走；WAL 三件套一起拷）。

```
── GPKG 标准最小集（桌面端/外部识别用）
gpkg_spatial_ref_sys        -- 至少 0(undefined)/4326/4490 三行
gpkg_contents(table_name,data_type='features',identifier,srs_id,last_change,min_x…max_y)
gpkg_geometry_columns(table_name,column_name='geom',geometry_type,srs_id,z,m)
── 要素表（每图层一张，slug 命名）
<layer_slug>( fid INTEGER PRIMARY KEY AUTOINCREMENT,
              geom BLOB NOT NULL,          -- GPKG BLOB: 'GP'头+flags+srs_id=4490+ISO WKB
              <属性列…>)                    -- DBF 字段映射成列，TEXT/REAL/INT
── jony_ 扩展表（GPKG 未定义名不冲突，外部工具自动忽略）
jony_project(key,value)                       -- 工程名/创建时间/版本
jony_layer(layer_id PK,slug,name,geom_type,visible,unique_field,default_symbol,min_scale,max_scale,created_at,updated_at)
jony_field_rule(id PK,layer_id,field_name,type,required,default_value,dict_id,readonly)     -- 阶段4
jony_dict(id PK,layer_id,field_name,code,label,sort)                                        -- 阶段4
jony_unique_seq(layer_id PK,next_id,max_used)                                               -- 系统ID发号器（与池P-A/P-B合拍）
jony_photo(id PK,layer_id,fid,path,taken_at,lon,lat)                                        -- 照片引用（与池P-P/P-Q合拍，待拍T8）
jony_audit(id PK,ts,action,layer_id,fid,detail)                                             -- 审计（阶段4）
── 空间索引（待拍T3）
rt_<layer_slug> rtree(fid,minx,maxx,miny,maxy) + 3 触发器（INSERT/UPDATE/DELETE 维护）
-- 降级：无 rtree 时 bbox 四列 + CREATE INDEX
```

**单库 vs 两库**：推荐**单库**（拷走即完整工程、事务原子、免 ATTACH）；两库（project.db+data.db=通图式）仅当担心「注册表被写坏连累要素」时才有意义，SQLite 事务已覆盖，不推荐为默认。→ 待拍 T1。

## §4 几何编码（待拍 T2）

- **推荐（沿用桌面端既定格式的基础上加 GPKG 头）**：ISO WKB（JTS `WKBWriter`，含 SRID=0、2D）+ 8~32 字节 GPKG 头（`'GP'`+version+flags+srs_id=4490+可选 envelope）。flags 用小端无 envelope 最简形态（头部 8 字节）。
- EPSG:4490（CGCS2000）：实用上与 WGS84 无感差异，与现仓 4490 全局常量一致；桌面端读出后按其 WKT 链路处理。
- 索引：优先 rtree 虚表+触发器（Android 自带 SQLite 含 rtree 模块——**真机可用性需阶段1先验证**，未验证前不确定）；不可用降级 bbox 四列+普通索引（与 2a-2 同思路）。→ 待拍 T3。

## §5 导入导出与既有链路关系

- **SHP→SQLite 导入**：复用现有 SHP/DBF **读侧**解析（ShpLayerReader 的字节解析）→ 分批事务写主库（借鉴桌面端：分块提交/续传/进度/取消）；导入完成**原 SHP 不复制进工程目录**（与通图同行为）。
- **SQLite→SHP 导出**：新导出器=「从主库读全量→字节级写 shp 五件套」，复用块3/Appender 已验证的 writer 改造成读库写 shp；导出走分享目录，不回写工程。
- **与 2a-3 关系**：导入注册链「SHP 落 data/+sidecar+注册」改为「SHP 解析→落库+jony_layer 注册」，解析器保留、落盘链退役。
- **与块3/删除链关系**：追加=单事务 INSERT（保留「写前校验→事务→回读自检」安全链思想，由字节级三件套换成 SQL）；Deleter 整体退役（SQL DELETE+回读自检）；sidecar 读写退役。
- 原则：**不删现有 SHP/cache，迁移期双轨**（见 §8 阶段1）。

## §6 现有数据层影响面

| 处置 | 组件 |
|---|---|
| **退役（阶段2完成时）** | ShpLayerAppender/ShpLayerDeleter、ShpLayerStore 五件套真相、sidecar JSON 读写、DBF 编解码、LayerCacheManager（2a-2 缓存）、LayerRegistry 的 data/ 扫描 |
| **复用** | JTS 几何校验（EditGeometry 拒绝规则）、字段模型/坐标系目录（块2a前置）、唯一值取键逻辑（键源改主库）、照片 DCIM 写入/归档链（**不动**，引用加 jony_photo）、MapLayer/MapScreen/UI 全部、工程注册层思想（P-J→jony_layer） |
| **思想迁移** | 2a-2 的指纹/坏库重建→主库打开自检；桌面端 A14 续传/原子替换/锁纪律→导入与写回链 |

**cacheDir/layers.db 去留**（待拍 T7）：主库自带 rtree 后 2a-2 缓存**建议取消**（真索引在主库）；如 AR 侧需要独立轻索引可保留只读快照，先不做。

## §7 规则能力分期

- **先做（随阶段1/2）**：字段类型映射、必填、默认值、唯一值键（unique_field+jony_unique_seq）。
- **后置（阶段4）**：字典表 jony_dict、几何规则（最小面积/闭合/拓扑）、jony_audit 审计、批量校验器。
- 通图 T_Layer 的 UniqueValue 四件套作为字段设计参照（渲染符号化归 UI 层，不入规则表）。

## §8 分阶段计划（每阶段：最小变更面+单测）

**阶段1 建库+导入+读图+导出**：GPKG writer（头/WKB/元表）+ SHP 导入器 + MapLayer 读路径接主库 + SHP 导出器；迁移工具（data/ 42 层一次性导入，**双轨期**：有库读库、无库回退 shp 扫描）。单测：GPKG 头字节序/flags、WKB 往返（点/线/面/多环）、元表约束、导入幂等、4490 srs_id、空几何/无效几何跳过计数、导出 shp 与源 shp 要素级对比（复用 check 思路）。
**阶段2 追加+删除**：INSERT/DELETE 事务+回读自检+主库备份（整库拷）；UI 接线不变。单测：追加后 rtree 触发器生效、删除后 bbox/计数一致、事务中断回滚、并发 busy_timeout。
**阶段3 分割/合并/修边**：几何编辑落库（UPDATE geom+触发器维护索引）。单测：分割合并的面积守恒/序号连续性、编辑后索引一致。
**阶段4 规则/批量/校验**：jony_field_rule/dict/audit、批量校验器、规则违反 UI 提示。单测：规则 CRUD、校验器命中/放行口径。

## §9 工程量粗估、风险与未覆盖项

- **粗估**（不含真机验收与文档）：阶段1 最重（GPKG writer+导入+读路径+迁移，≈块2a-2/2a-3/块3 三件总量级）；阶段2 ≈ 块3 量级的一半（安全链思想已有）；阶段3 ≈ 1~2 天级；阶段4 按规则项逐个加。合计约等于前述 2a 全系的 1.5~2 倍。
- **崩溃恢复/备份/并发**：WAL+分块事务+导入续传（桌面端 A14 思想）；备份=整库三件套拷贝（阶段2 起）；并发=单写多读 WAL+busy_timeout 30s（桌面端 A1 实证纪律）。
- **未覆盖项/风险**：①真机 SQLite rtree 模块可用性未验证（阶段1 第一件事）；②Android 端无 pyogrio，主库自写——GPKG 规范边界（envelope/扩展字段）按最小子集走，避免规范陷阱；③42 层存量 DBF 字段类型脏数据（长度/编码）导入清洗口径未定；④桌面端 data_loader 加 .gpkg 属**桌面仓改动**，需单独走桌面侧工单，本仓不代改；⑤与桌面端「索引不重投影」约定不同——我们主库声明 srs 4490，桌面端读取即得，无需重投影。

## §10 待拍项（T1~T9，入池 P-U~P-AC）

| # | 问题 | 推荐 |
|---|---|---|
| T1 | 单库 vs project.db+data.db 两库 | **单库** |
| T2 | 几何编码：GPKG BLOB / 纯 WKB / 自研 | **GPKG 兼容子集** |
| T3 | 索引：rtree 虚表+触发器 / bbox 降级 | rtree 优先，真机验证后定 |
| T4 | 库名与扩展表命名空间（jony_） | `<工程名>.gpkg` |
| T5 | 桌面端接入方式：data_loader 加 .gpkg 白名单（桌面仓工单） | 加白名单 |
| T6 | 42 层存量迁移：一次性导入 / 双轨回退长期保留 | 双轨过渡→稳定后收口 |
| T7 | 2a-2 cacheDir 缓存：取消 / 只留 AR 侧 | 取消（阶段2 时执行） |
| T8 | 照片引用：jony_photo 表 vs 要素列；与 P-P/P-Q 合拍 | jony_photo 弱关联 |
| T9 | 系统ID 发号：jony_unique_seq vs DBF 列延续（与 P-A/P-B 合拍） | jony_unique_seq |

> 边界：本文只读调研+纸面；未落码、未迁移、未删 SHP/cache、未提交。T1~T9 与既有 P-A~P-T 池合并拍板后，按 §8 分阶段出工单落码。
