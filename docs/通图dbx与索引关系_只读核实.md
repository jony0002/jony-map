# 通图 dbx 与索引关系_只读核实

> 2026-12-22 只读核实（零代码/零提交/零迁移）。起因：上一轮《存储与工程管理_三项目只读调研.md》§2.3 结论「ttcj=SQLite 注册＋SHP 数据混合（要素=SHP 本身）」与用户真机观察「工程 data 目录下只有 dbx 和 journal、没有复制的 shp」**冲突**。本轮在 ttcj ReArk 反编译源码上把导入/读取/导出/合并全链路走完，**旧结论被推翻，以此文档为准**。

## §0 结论一句话

**通图工程 `Data/<工程名>/` 里的 dbx 就是运行时真相主库（不是索引/缓存，也不是交换包）；`Project.dbx` 存工程与图层注册（T_Layer），`TAData.dbx` 存全部要素（每图层 `_D` 要素表 SYS_GEO BLOB + `_I` 自定义格网索引 + `_M` 字段模板）；SHP 只在两个瞬间出现——导入时作为 GDAL 读取源、导出时作为写到用户指定目录的产物——导入后 SHP 既不复制进工程目录也不被保留，工程目录里本来就没有 shp。**

用户真机观察「只有 dbx 和 journal、没有 shp」与代码完全一致；上一轮「要素=SHP 文件本身」是把**导出代码**（`DataExport_SHP`）误读成了存储形态。

## §1 工程目录真实结构（代码证据）

| 成员 | 证据 |
|---|---|
| `<root>/Data/<工程名>/Project.dbx` | `aa/i.java`（v1_ProjectExplorer）:52 `b()+"/Project.dbx"`；建工程复制 `aa/h.java`（v1_ProjectDB 段）`SysFile/Project.dbx → <工程>/Project.dbx` |
| `<root>/Data/<工程名>/TAData.dbx` | `aa/i.java` :51 `b()+"/TAData.dbx"`；建工程复制 `aa/h.java` `SysFile/Template.dbx → <工程>/TAData.dbx` |
| `*.dbx-journal` | SQLite 运行时事务日志；数据修复模块 `ZRoadMap/m/c.java`（v1_DataRepair_Project）:104-105 显式处理 `Project.dbx-journal` / `TAData.dbx-journal`（备份改名互换恢复）——**与真机观察到 journal 的现象吻合** |
| 备份 `Project_<yyyyMMddHHmmss>.dbx` / `TAData_<…>.dbx` | `aa/i.java` :53-54；`Tools/j.java`（工程枚举 :2845 附近）`Project_<时间>.dbx` rename |
| `Photo/`（工程级） | `ZRoadMap/Data/ae.java` :~`d.l+"/Data/"+工程名+"/Photo"`，TempPhoto.jpg/mp4 归档于此 |
| **shp：不存在** | 工程目录无任何 shp 复制/落盘逻辑（导入读源文件、导出写用户目录，见 §3） |

工程识别判据 = 目录里同时有 Project.dbx + TAData.dbx（`Tools/j.java` `A(dir+"/Project.dbx") && A(dir+"/TAData.dbx")`）。

## §2 dbx 的真实定位（sqlite3 只读实测 + 建表代码）

### 2.1 出厂模板（res/raw）与运行时是同一种 dbx

res/raw 下 8 个 dbx 头 16 字节逐个实测均为 `SQLite format 3\0`（明文，非加密非自定义格式）。首启解压到 `<root>/SysFile/`（`Tools/j.java` :1773-1777 按资源 ID 复制 Config/Project/Template/UserConfig.dbx），建工程时再复制成工程的两个 dbx。**同一格式、三种角色：出厂模板 → SysFile 工作模板 → 工程实例。**

res/raw 各文件实测表清单：

| 文件 | 表 | 角色 |
|---|---|---|
| `project.dbx`(27KB) | T_Layer / T_Project / T_Config / T_Config2 / T_BKLayer | 工程注册模板 |
| `template.dbx`(27KB) | T_LayerExtend | 图层字段模板（TAData 侧） |
| `er_project.dbx` | T_Layer / T_Project / T_BKLayer | 备用工程模板 |
| `mapbase.dbx` | t_Sat/t_Str/o_Sat/g_* 等 | 底图瓦片配置 |
| `userconfig.dbx` | T_LayerTemplate / T_MyCoordinateSystem / T_TransformationParam / T_UserParam | 用户配置 |
| `contactus.dbx` | 非 SQLite（实测报错） | 联系方式资源 |
| `config.dbx`/`projecttemplate.dbx` | T_Layer/T_Project 等（同 project） | 同上 |

（注：上一轮文档写 `project.dbx` 1.87MB / `proj.db` 6.2MB，本轮实测 `build/apk_work/res/raw` 下 project.dbx=27KB、无 proj.db——那是另一 APK 变体目录的数字，量级差异不影响定性。）

### 2.2 Project.dbx = 注册库（无要素几何）

`T_Layer` 30 列实测（sqlite3 pragma）：`LayerId/Name/Type/Visible/FieldList/LabelField/Selectable/Editable/RenderType/SimpleRender/**UniqueValueField/UniqueValueList/UniqueSymbolList/UniqueDefaultSymbol**` + F1~F10 扩展。运行时增改图层直接 update/insert 此表（`aa/ad.java` :1161-1184，含 UniqueValue 全家桶）。`T_Project` 存工程名/坐标系/中央经线/转换参数。**没有任何要素几何表。**

### 2.3 TAData.dbx = 要素主库（三表/图层）

建表代码 `lkmap/c/b.java`（DataSource.java）:

- **`<图层名>_D` 要素表**：`SYS_ID integer primary key autoincrement` + `SYS_GEO Blob`（自研几何序列化）+ `SYS_DATE/SYS_STATUS('0'=有效)/SYS_TYPE('SHP'=导入来源标记)/SYS_OID/SYS_Length/SYS_Area` + 属性列 + **`SYS_PHOTO Text`**（照片文件名弱关联）+ 唯一索引。
- **`<图层名>_I` 自定义格网索引表**：`SYS_ID INTEGER PRIMARY KEY, SYS_OID, RIndex int, CIndex int, MinX/MinY/MaxX/MaxY double`，`CREATE INDEX on (RIndex ASC, CIndex ASC)`（:b.java 建索引行）。要素写入时同步 INSERT/UPDATE 索引（`lkmap/c/c.java` :108,466-467；几何变更时重算 RIndex/CIndex :448）。
- **`<图层名>_M` 字段模板表**：T_Field/T_List 结构（导出侧 `k/k.java` :626-668 ATTACH 写入）。

**不是 rtree/spatialite，是行-列格网（RIndex/CIndex 由几何 bbox 反算，`lkmap/j/b.java` 计算）+ bbox 列**——与我们的「rtree 降级 bbox」思路同源，粒度是格网单元而非 R树节点。

## §3 运行链路：读 dbx，不读 shp

| 环节 | 实现 | 证据 |
|---|---|---|
| **SHP 导入** | GDAL OGR 打开源 shp → 逐要素 `insert into <图层>_D (SYS_GEO,SYS_STATUS,SYS_TYPE='SHP',…)` + 同步 `insert into <图层>_I (RIndex,CIndex,MinX…)`；**源 shp 不复制、不删除、不留副本** | `l/m.java`（v1_DataImport_GDAL_Shp）:65 `org.gdal.ogr.q.a(str,0)`；`l/l.java`（v1_DataImport_GDAL_ImportTools）:55、:64 两条 INSERT |
| **读图/渲染** | 全部 SQL 直查 TAData.dbx：`select SYS_GEO,SYS_ID from <图层>_D where SYS_STATUS='0'`；图层总范围 = `_D ⋈ _I` 聚合 `min(B.MinX)…max(B.MaxY)` | `lkmap/c/c.java` 多处（:c.java select SYS_GEO 行）；`lkmap/c/b.java` :199 |
| **要素选取/标注** | `select … from <图层>_D where SYS_ID in (…)` / `SYS_PHOTO like '…'` / 属性 WHERE 由 T_Layer 配置拼出 | `lkmap/p/b.java`、`p/c.java`、`Tools/c.java`（照片字段查询）、`ZRoadMap/ab/a.java`（SQL_WHERE） |
| **SHP 导出** | 从 `_D` 读全部 SYS_ID → 分批读 SYS_GEO → Java 手写 shp 二进制（先写同目录 `ShpTemp.temp` 再整理成 .shp/.shx/.cpg/.prj/.list）→ **写到用户选定的导出目录**（`f5190b = strE2+"/"+图层名`），不落回工程目录 | `k/k.java`（DataExport_SHP）整文件；目标路径 `k/r.java` f5190b 赋值段 |
| **工程合并/分发** | 交换格式 `.imp` = **dbx 改名**：对方 `Project.dbx→Merge_Project.imp`、`TAData.dbx→Merge_Data.imp`，自己 → `To_Project.imp`/`To_Data.imp`；合并走 SQLite ATTACH 抽 T_Layer/要素 | `aa/a/a.java`（ProjectMeger）:39-40,102-103,134；`aa/a/b.java`（v1_Project_Meger）:247 `select * from T_Layer` |
| **损坏修复** | journal 互换 + 备份 dbx rename | `ZRoadMap/m/c.java` :83,:104-105 |

**判定：dbx（TAData）是运行时唯一真相；SHP 是导入源/导出产物；`ShpTemp.temp` 只是导出过程的临时文件（写完即改名/删除），不是运行时组件。**「导入后把 SHP 转进 dbx、shp 可删不留副本」= 就是通图的实际行为。

## §4 对比我们：学不学？

- 通图形态 = **「导入即转库」的 SQLite 主库**：要素进 `_D`+格网索引 `_I`，运行期一切读写走 SQL。适合它是采集型 app（外业新建/编辑为主，工程自包含分发 .imp）。
- 我们 2a-2 = **SHP 真相 + cacheDir/layers/layers.db 派生索引**（rtree，坏库降级 bbox）。读侧能力与通图 `_I` 等价；且我们保留「shp 文件即真相」的外业兜底与桌面 GIS 直开。
- **结论：不学 dbx 主库，维持已拍板方案（SHP 真相 + 2a-2 派生缓存 + 工程注册层）。** 理由：① 用户已拍板 A~H；② 转 dbx 主库需自研 SYS_GEO 级几何序列化 + 全套写回安全链，等于作废 Appender/Deleter 重写（旧调研 §4 已论证，结论不变）；③ 我们是「图层查看 + 标注 + 照片归档」，没有通图那种「工程自包含分发」诉求，SHP 直开反而是硬需求。
- **本轮唯一被推翻的是论据不是结论**：旧调研推荐方案甲的理由之一「ttcj 同构已验证」**作废**——ttcj 实为主库形态，不是我们的同构。方案甲的成立理由只剩三条，依然足够：SHP 直开硬需求 / 追加·删除·缓存三链是已验证资产 / 不引库边界。工程注册层（P-J）借鉴对象改为「T_Layer 的表结构与 UniqueValue 全家桶字段设计」仍成立（那是 Project.dbx 注册库的部分，与要素存哪无关）。

## §5 证据清单

- 反编译源码根：`D:\work\ttcj\ttcj-ReArk-Analysis-complete\Source code\lkmap\`
  - `ZRoadMap/aa/i.java`（v1_ProjectExplorer）：工程目录三路径 :47-56
  - `ZRoadMap/aa/h.java`（v1_ProjectDB）：建工程复制 SysFile 两 dbx
  - `ZRoadMap/m/c.java`（v1_DataRepair_Project）：journal/备份恢复 :83,:104-105
  - `ZRoadMap/l/m.java`（v1_DataImport_GDAL_Shp）：GDAL 读源 :65
  - `ZRoadMap/l/l.java`（v1_DataImport_GDAL_ImportTools）：落库 INSERT :55（_D）、:64（_I）
  - `lkmap/c/b.java`（DataSource）：建表/建索引 SQL、范围聚合 :199
  - `lkmap/c/c.java`（图层对象）：`_D/_I/_M` 表名方法 g()/h()/i() :270-279；要素与索引写 :108,:448,:466-467
  - `ZRoadMap/k/k.java`（DataExport_SHP）：导出全流程 + ShpTemp.temp :339,:501；`.list` 属性库 :621-668
  - `ZRoadMap/k/r.java`：导出目标路径 f5190b（用户目录）
  - `ZRoadMap/aa/a/a.java`（ProjectMeger）:39-40,:102-103,:134；`aa/a/b.java`（v1_Project_Meger）:247：合并=.imp（dbx 改名）
  - `Tools/j.java` :1773-1777 首启复制 SysFile；工程识别判据（Project.dbx+TAData.dbx）
- dbx 实物：`D:\work\ttcj\build\apk_work\res\raw\*.dbx`（头 16 字节 + sqlite_master + T_Layer 30 列 pragma，python sqlite3 只读实测）

## §6 未实测项（如实标注）

1. **真机工程目录未抓取**：本轮未连机，`Data/<工程名>/` 实物清单没取证；结论基于全链路代码推演，与用户真机观察（只有 dbx+journal）一致。下次连机可顺手 `ls` 一个真实工程目录归档。
2. res/raw 文件大小量级与上轮记录不一致（project.dbx 27KB vs 上轮 1.87MB）——上轮可能量的是 `ttcj_归档_v1.62` 或另一变体，不影响定性（同为 SQLite 明文模板），未逐目录复查。
3. `SYS_GEO` Blob 的几何序列化格式未解（自研二进制，反编译侧只见读写不见编码规范）——对我们无影响，我们不学它。

## §7 既有文档修正（不改历史，加修订注）

- 《存储与工程管理_三项目只读调研.md》§2.3「要素数据 = SHP 文件本身」+ §0 结论一句话 + §4 方案甲理由① → 本文档为准，已加修订注。
- 《导入策略_三项目借鉴调研.md》§1.2 摘要行「模板新建 + native 导入」措辞不改变结论，不动。
- decisions §2.19 方案甲理由①「ttcj 同构已验证」作废 → §2.21 记录反转；P-I 选项集不变，理由修正。
