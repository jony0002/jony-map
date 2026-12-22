# 自研 SQLite 主库 —— Schema 定稿纸面

> 2026-12-22 晚·十 **定稿已拍板**（decisions §2.24）。前置拍板：①主库=纯自研明文 SQLite schema（**GPKG 只作导出兼容，不当主库**）；②主库位置=**方案甲**：`/sdcard/JonyMap/data/<工程>/<工程名>.db`，单一事实源、所见即所拷；③照片维持 `DCIM/JonyMap/<层>/<唯一值>/` 不动，库里只存引用；④同名 txt 取消（EXIF 已写）；⑤T-D01~T-D05 全部拍板（见 §7）。
> 可写性已实测（探针证据 `tem/JonyMap/d010/`，targetSdk 34 复刻，WAL/SHM 三组合补测全过），见 §1。**阶段 1 工单按本定稿出，确认后落码**；零代码、零迁移、零提交。

## 1. 路径可写性实测矩阵（探针：app-debug.apk sha256 前 16 位 ba1486f00b4ba48d…7ce20fc451）

探针复刻 JonyMap 关键前提：targetSdk 34 + `requestLegacyExternalStorage=true` + WRITE 运行时授权。日志：
`d010/PROBE_LOG_android10_api29.txt`（api29_verify）、`d010/PROBE_LOG_android11_api30.txt`（ttcj_api30）。

| 测试 | Android 10（无 MANAGE） | Android 11+（无 MANAGE） | Android 11+（授 MANAGE_EXTERNAL_STORAGE） |
|---|---|---|---|
| legacy 标记 | **生效**（legacyAccess=true） | **被忽略**（legacyAccess=false） | 同左 |
| File 直写 `/sdcard/JonyMap/data/` | **✅ OK** | ❌ EPERM/EACCES | **✅ OK（翻盘实测）** |
| File 直写 `/sdcard/Download/JonyMap/data/` | ✅ | **✅ 零权限 OK**（A11+ 对 Download/Documents 直路径放行） | ✅ |
| 真 SQLite 在目标目录（建库/插/查/重开/journal 侧车） | ✅ `/JonyMap/data` 下过 | ✅ `/Download/JonyMap/data` 下过 | ✅ `/JonyMap/data` 下过 |
| MediaStore.Downloads 贡献 | ✅ | ✅ | ✅ |

**WAL/SHM 补测（T7，三组合全过）**：A10 根路径 / A11 Download 兜底 / A11+MANAGE 根路径——默认 `journal_mode=truncate`；`PRAGMA journal_mode=WAL` 切换成功返回 wal；开着库时 `.db-wal+.db-shm` 正常存在；干净关库自动 checkpoint（侧车消失）；重开读数持久。日志 `d010/PROBE_LOG_a10_root_wal.txt`（sha `a7d168e1…`）、`d010/PROBE_LOG_a11_download_wal.txt`（sha `901e2812…`）。意外收获：A10 SQLite 数据跨模拟器重启+重装持久（rows 累计 5→6）。真机（LYA-AL00/Mate 70 Pro）复测列阶段 1 验证项。

**结论（定稿=方案甲）**：
- Android 10：legacy 标记 + WRITE 运行时授权直用根路径（现状权限模型不变）。
- Android 11+：**MANAGE_EXTERNAL_STORAGE 为主路径**；**未授权时允许临时 `Download/JonyMap/data/` 兜底并提示"授权后迁移"**；授权成功后**复制→两端校验→删旧**三段式迁移，**不长期双路径、不静默双库**（任一时刻只有一个运行态主库）。MANAGE 引导 UX 阶段 1 做；侧载可接受，上架审核风险记档（本应用为侧载分发，不进商店）。
- **SAF 与 Android/data 未实测、不默认使用**（SAF 仅作平台备选记录；Android/data 因 A11+ MTP 不可见不满足桌面拷贝需求）。
- 阶段 1 真机必验：**LYA-AL00（A10 legacy 直写+SQLite/WAL）**与 **Mate 70 Pro（API≥31 MANAGE+FUSE WAL）**。

**选库型（已定）**：**单库** `<工程名>.db`——自包含=拷贝即完整备份、事务/journal 只有一套、崩溃恢复面最小。

## 2. Schema 定稿草案（schema_version=1）

PRAGMA 基线：`busy_timeout=30000`；`foreign_keys=ON`；`user_version` 钉 schema 版本；`journal_mode=WAL` 为**真机验证项**（/sdcard FUSE 上 WAL 若异常回退 DELETE/TRUNCATE，代码按失败自动降级）。JONYID=系统唯一数值 ID（独立列+唯一索引，删除不复用）；NAME=业务名，与 JONYID 分离。

```sql
CREATE TABLE meta (key TEXT PRIMARY KEY, value TEXT NOT NULL);
-- 行：schema_version=1 / app_version / project_name / crs_epsg=4490 / created_at / last_opened_at

CREATE TABLE layer (
  layer_id INTEGER PRIMARY KEY,
  name TEXT NOT NULL UNIQUE,          -- 业务名，可改名不动列
  geom_type TEXT NOT NULL,            -- POINT/POLYLINE/POLYGON
  srid INTEGER NOT NULL DEFAULT 4490,
  name_field TEXT,                    -- 作显示名/唯一值业务名的 field_def.name
  sort INTEGER DEFAULT 0, visible INTEGER DEFAULT 1,
  created_at TEXT NOT NULL,
  source TEXT NOT NULL DEFAULT 'import'   -- import/manual
);

CREATE TABLE field_def (
  field_id INTEGER PRIMARY KEY,
  layer_id INTEGER NOT NULL REFERENCES layer(layer_id),
  name TEXT NOT NULL,                 -- 业务字段名（允许中文；列名用 c_<field_id> 规避编码/关键字）
  -- 拍板 T-D01：列名=c_<field_id>；**field_id 不复用**；提供 field_def 映射/只读视图，桌面端可还原业务名
  alias TEXT,
  type TEXT NOT NULL,                 -- TEXT/INTEGER/REAL/DATE
  length INTEGER,
  required INTEGER NOT NULL DEFAULT 0,
  default_value TEXT,
  dict_id INTEGER,                    -- 引用 dict
  ord INTEGER NOT NULL DEFAULT 0,     -- 列顺序
  UNIQUE(layer_id, name)
);

CREATE TABLE dict (
  dict_id INTEGER PRIMARY KEY,
  layer_id INTEGER REFERENCES layer(layer_id),  -- NULL=全局字典
  code TEXT NOT NULL, label TEXT NOT NULL, ord INTEGER NOT NULL DEFAULT 0,
  UNIQUE(dict_id, code)
);

-- 每图层一张要素表，导入时按固定模板动态建（DDL 模板写死在代码，单测钉）：
CREATE TABLE feat_<lid> (
  fid INTEGER PRIMARY KEY,
  jonyid INTEGER NOT NULL,
  geom BLOB NOT NULL,                 -- ISO WKB 小端，EPSG:4490；不用通图 SYS_GEO、不带 GPKG 39 字节头
  c_1 TEXT, c_2 REAL, ... ,           -- 按 field_def 顺序映射 c_<field_id>，语义查 field_def（桌面端共享契约）
  created_at TEXT NOT NULL, updated_at TEXT NOT NULL
);
CREATE UNIQUE INDEX ux_<lid>_jonyid ON feat_<lid>(jonyid);    -- 唯一值键
CREATE TABLE seq (
  layer_id INTEGER PRIMARY KEY REFERENCES layer(layer_id),
  next_id INTEGER NOT NULL, max_used_id INTEGER NOT NULL      -- 持久化；删除不复用，发号只增
);

CREATE TABLE photo_ref (
  photo_id INTEGER PRIMARY KEY,
  layer_id INTEGER NOT NULL,
  fid INTEGER NOT NULL,               -- 删要素时引用行级联删（照片文件不动）
  rel_path TEXT NOT NULL,             -- 相对 DCIM/JonyMap：<层>/<唯一值>/xxx.jpg，与现状一致
  taken_at TEXT, created_at TEXT NOT NULL
);

CREATE TABLE rule (                   -- 阶段 4 激活，建表随 v1 一次建好
  rule_id INTEGER PRIMARY KEY,
  layer_id INTEGER NOT NULL REFERENCES layer(layer_id),
  type TEXT NOT NULL,                 -- required/range/enum/regexp/geom_valid/unique_name
  target TEXT,                        -- field_id 或 'geom'
  expression TEXT,                    -- JSON 参数
  message TEXT, enabled INTEGER NOT NULL DEFAULT 1
);

CREATE TABLE audit (
  audit_id INTEGER PRIMARY KEY,
  ts TEXT NOT NULL,
  op TEXT NOT NULL,                   -- INSERT/UPDATE/DELETE/IMPORT/EXPORT/BACKUP/SCHEMA_MIGRATE
  layer_id INTEGER, fid INTEGER, jonyid INTEGER,
  detail TEXT,                        -- JSON（变更摘要/导入批号/导出目标）
  -- 拍板 T-D05：全量保留、**操作级审计**（不逐要素）；**批量导入只记一条汇总**（批号+要素数+结果）；
  -- **不存 diff**；detail JSON 尺寸上限 4KB（超限截断并记 truncated 标记）；滚动归档阶段 4 再议。
  app_version TEXT, device TEXT
);

CREATE TABLE backup_log (
  backup_id INTEGER PRIMARY KEY, ts TEXT NOT NULL,
  kind TEXT NOT NULL,                 -- vacuum_into/manual_copy/restore
  target_path TEXT, result TEXT, db_pages INTEGER
);

-- 空间索引二选一（阶段 1 真机定）：RTREE 编译项在则用虚表+触发器，否则降级 bbox 列+复合索引
CREATE VIRTUAL TABLE rtree_<lid> USING rtree(id, minx, maxx, miny, maxy);
-- 降级：feat_<lid> 加 minx/maxx/miny/maxy REAL 列 + INDEX(minx,maxx,miny,maxy)
```

## 3. 写回 / 事务 / 恢复设计

- **追加/删除/分割/合并全部单事务**：要素行 + rtree/bbox 同步 + seq 更新 + audit 同事务提交，替代 SHP 六件组全量重写。
- 打开库固定动作：`integrity_check`（快速模式）→ 异常走坏库恢复：优先 `.bak`（最近 `VACUUM INTO` 产物，每次关闭或按备份间隔生成），恢复后写 audit。
- 批量导入：分批事务（每批 N 要素，N=2000 起调）→ **audit 只记一条汇总**（IMPORT 批号+要素数+结果，不逐要素写）；中断重跑按批号续传（批号进度记 meta 表）。
- 并发：单写多读（WAL）+ busy_timeout 30s；双写冲突由事务串行化，不做跨进程锁。

## 4. 导入 / 导出

- 导入 SHP：异步建库（GDAL 等价解析沿用现有 ShpLayerStore 的读取代码），原 SHP **不复制不删除**，留在原位；工程目录只见 `<工程名>.db`。
- 导出：**GPKG（pyogrio/QGIS 直读的兼容出口）+ SHP + GeoJSON** 三种，均为导出动作产物不回写主库；GPKG 导出器只写标准元表（gpkg_contents/gpkg_geometry_columns/gpkg_spatial_ref_sys）+ 要素表。
- 与现有链路关系：阶段 1 只建"导入→读图→导出"；追加/删除（阶段 2）起 ShpLayerAppender/Deleter 对主库层关闭，走 FeatureDao 事务；SHP 层双轨保留现状不动。

## 5. 数据层影响面

| 类别 | 件 | 处置 |
|---|---|---|
| 复用 | ShpLayerStore 读取/解析、JTS 校验、字段模型、唯一值键源（spotId 三处同键）、坐标系工具、照片 DCIM 链、UI | 不动 |
| 新增 | StoragePolicy（A10 legacy / A11 MANAGE / Download 降级）、ProjectDb、Schema+迁移、FeatureDao、SeqAllocator、ShpImporter、GpkgExporter | 阶段 1 新建 |
| 退役（阶段 2 起） | ShpLayerAppender/Deleter（仅对主库层）、DBF 编解码写入路径、sidecar | SHP 层路径保留 |
| 缓存 | cacheDir 2a-2 派生缓存：主库层**不建**（rtree 内置即索引），SHP 层维持现状；AR 侧临时索引后置议 | 不删现有 |

## 6. 阶段 1 最小变更面 + 单测清单（确认后才动工）

新增（全在 `data/store/` 新包）：StoragePolicy.kt（A10 legacy / A11 MANAGE 主路径 / Download 临时兜底+提示迁移 / 授权后三段式搬库）、ProjectDb.kt（开库/PRAGMA/integrity/备份）、ProjectSchema.kt（DDL+user_version 迁移）、FeatureDao/LayerDao、SeqAllocator、ShpImporter.kt（异步分批续传）、GpkgExporter.kt、**ManageAccessGuide.kt（MANAGE 引导 UX，阶段 1 内）**。读图：LayerRegistry 注册"主库层"走既有渲染提取链。不动：SHP 读取、旧仓、RTK、ARCore。

单测 T-D01~T-D15：①建库幂等 ②user_version 迁移骨架 ③发号中断/并发一致+删除不复用（每层独立序列）④WKB 往返（Point/Line/Polygon/Multi）⑤rtree 触发器同步与 bbox 降级同断言集 ⑥批量导入中途异常全回滚（seq 一致，audit 仅一条汇总）⑦导入续传按批号 ⑧导出 GPKG/SHP 往返字段/几何/坐标一致 ⑨坏库检测+恢复 .bak ⑩photo_ref 相对路径与 DCIM 现状层级一致 ⑪busy_timeout 双连接并发写 ⑫integrity_check 例行 ⑬MANAGE 引导/兜底切换（未授权→Download 兜底+提示；授权→根路径）⑭**Download→根路径三段式迁移**（复制→两端校验→删旧；中断后任一时刻只有一个运行态主库，不双库）⑮field_id 不复用+field_def 映射还原业务名。

真机验证项（阶段 1 工单）：RTREE 编译项（`sqlite_compileoption_used('RTREE')`）、**LYA-AL00（A10 legacy 直写+SQLite/WAL 复测）**、**Mate 70 Pro（API≥31 MANAGE+FUSE WAL 压测）**、MANAGE 授权引导 UX 实机走查、10 万/50 万要素分页渲染。SAF/Android/data 不默认使用。

## 7. 拍板记录（2026-12-22 晚·十，全部 Accepted，decisions §2.24）

| # | 项 | 拍板 |
|---|---|---|
| 主库位置 | 方案甲 vs 方乙 | **方案甲**：`/sdcard/JonyMap/data/<工程>/<工程名>.db` 单一事实源、所见即所拷；A11+ MANAGE 主路径，未授权临时 Download 兜底+提示"授权后迁移"，授权后复制→两端校验→删旧，**不长期双路径、不静默双库**；MANAGE UX 阶段 1 做；侧载可接受、上架审核风险记档；SAF/Android/data 未实测不默认用 |
| T-D01 | 列名方案 | **① `c_<field_id>`**，field_id 不复用；提供 field_def 映射/只读视图，桌面端可还原业务名 |
| T-D02 | 合表 vs 分表 | **① 合表 feat_<lid>**；阶段 4 字段变更走迁移表/批处理控制 ALTER 风险 |
| T-D03 | JONYID 序列粒度 | **① 每层独立序列**；跨层用 (layer_id, jonyid) 复合键；seq 持久化删除不复用 |
| T-D04 | A11+ 路径 | 同主库位置（MANAGE 主路径；Download 仅未授权临时兜底+提示迁移；不做长期双路径） |
| T-D05 | audit 保留 | **全量操作级审计**，但**批量导入只记一条汇总**（不逐要素写 audit）；不存 diff；detail JSON 尺寸上限（4KB，超限截断记标记）；滚动归档阶段 4 再议 |

口径不变：照片 DCIM/JonyMap 不动、库 photo_ref 相对路径；cacheDir 主库层不建派生缓存；WKB EPSG:4490；JONYID 独立+唯一索引+seq；rule/dict/audit/backup_log；GPKG 仅导出。

## 8. 工程量粗估（阶段 1）

新增约 8 文件 ≈ 1200~1500 行 + 单测约 15 文件 ≈ 1500 行；双轨并存不改旧链，风险集中在 StoragePolicy 与渲染接入两处联调。阶段 2~4 依事务链复用递减。
