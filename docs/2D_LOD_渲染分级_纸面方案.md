# 2D LOD 渲染分级纸面方案（视口分页 / 比例尺分级 / 抽稀 / 渲染上限 / 属性懒加载 / 预计算取舍）

> 状态：**拍板已定（2026-12-26 d026；decisions §2.50；未落码）**：Q-LOD-01 甲分步（先只替换主库层查询）/ 02 甲（keyset，页大小实测定）/ 03 先丙（分页+预算抽样）后甲（3 档）/ 04 甲 / 05 甲+乙（抽样时一次轻提示）/ 06 甲 / 07 乙（写死门控指标，未触发不写码）/ 08 甲（LRU 上限 8~16 层×档）/ 09 甲 / 10 接受建议值（真机实测校准）+ 硬门槛「点选/编辑/导出逐位不变」。不落码、不改 DDL、不改现有 r56c 渲染管线；待拍项单列 §8。
> 目标场景：主库矢量层（`MAIN_DB`，1 万~ 100 万要素，点/线/面混有）在手机外业现场（离线、摇杆/手指拖动、户外强光、并不追求花哨）仍能「拖得动、点得中、看得清」。**不改数据真相**：主库几何/属性是唯一真相，LOD 只服务屏上渲染与选中，点选/编辑/导出/量算/迁移校验一律用原始几何与原始属性（与 r56 红线一致）。

## 0. 现状锚点（已落码事实，不重复造轮子）

| 能力 | 现状（代码位置） | 对 LOD 的含义 |
|---|---|---|
| 主库视口 SQL | `ProjectDb.queryViewport(layerId,minLon,minLat,maxLon,maxLat,limit,offset)`（`ProjectDb.kt:238`）：rtree JOIN 或 bbox 四列降级；参数同序 `maxLon,minLon,maxLat,minLat`；`ORDER BY fid LIMIT ? OFFSET ?`；`MainDbSchema.viewportWhere` | **分页 SQL 已具备**；但 `MainDbBridge.currentViewportOrGlobal()` 仍返回全域（`:527-529`），`readLayer` 只按 `MAX_RENDER_FEATURES=5000` 一次性拉前 5000 条 → 视口驱动重查/翻页未接 |
| 主库查询列 | `queryViewport` 取 `fid,jonyid,geom + c_<fieldId>×N` 全列，逐行构造 `attrs`/`MapFeature.extendedData`（`ProjectDb.kt:238-275`、`MainDbBridge.kt:470+`） | 几何与属性同查同驻留，内存随字段数线性涨；**属性懒加载**空间明确 |
| 点选/属性回查 | `findFeatureByJonyId` 已存在（`:276+`）；`loadMainDbAttrModel` 按层/要素读 `field_def`+值；`MainDbFeatureEditor` 按 jonyid 写 | 属性懒加载可复用单行回查，不需新存储 |
| 渲染上限（osmdroid 矢量层） | `VectorLayerOverlay.MAX_VISIBLE=4000`（`:50`）；`VectorLayerOverlay` 另走网格 MBR 索引，18.6 万要素绘制 ~1ms（r56/O-08 台账） | 旧 SHP 直读层的经验值；主库层走 `FeatureOverlay`+r56c 管线 |
| r56c 三级管线 | `LayerRenderPipeline`：视口外扩 `VIEWPORT_EXPAND_RATIO=0.10`、`CHUNK_FEATURES=4000`、后台线程 build、`ViewportCuller.visibleIndices` 视口裁剪、`VisibleSampler.vertexBudget(zoom)`=**≤11: 60k / 12~13: 150k / ≥14: 400k 顶点**、超预算等间隔抽样（`MIN_KEEP_FEATURES=200`）、`MAX_QUEUED_TASKS=40`；`VisibleSampler` 注释实测 `0.19ms/千顶点`（Mate20Pro 1 万图斑） | **LOD 的预算/抽样/裁剪已有单项实现**，但作用于内存 `MapFeature` 列表；**未按 zoom/要素数做几何抽稀分级**，也**未与主库分页查询接成闭环** |
| 导入抽稀 | `ShapefileImporter` 导入期用 `DouglasPeucker` 默认 1m（投影）/经纬度按度折算（`ShapefileImporter.kt:27,488`）；`DouglasPeucker` 注释明确「抽稀仅用于渲染，PointInPolygon/归档走原始」 | 导入期抽稀只作用于旧 SHP 展示副本；**主库迁移/导入走 `originalRing` 原始环（R1 精度修复）→ 主库里是完整原始环，没有 LOD 副本** |
| 标签比例档 | `core/label/ScaleTiers`（注记显示比例档，注释/标注专用） | **名称冲突勿复用**：LOD 档另起名 `RenderLodPolicy`/`RenderLodTier`，不改 `ScaleTiers` |
| 属性面板分页 | O-14 台账：UI 层 64 行/页，仅 UI 分页（`@1万 dropdown_all 109ms / search 42ms`，非当前痛点） | 属性懒加载与 UI 分页是两件事，先做取数懒加载 |

**一句话缺口**：主库层「几何/属性全量一次拉进内存（封顶 5000）+ 渲染端只有顶点预算抽样、没有 zoom 分级抽稀 + 没有随视口重查/翻页」；要做 LOD，不是另造引擎，而是把**已有 `queryViewport` 分页、r56c `ViewportCuller/VisibleSampler` 预算、`DouglasPeucker`** 三者接成「视口→分页取数→按档抽稀→按预算裁/样→属性懒取」闭环。

## 1. 设计原则（红线）

1. **渲染专用**：抽稀/抽样/LOD 缓存只进渲染快照或内存副本，**绝不回写主库**；`findFeatureByJonyId`、点选 `SpotHitTester`、属性编辑 `MainDbFeatureEditor`、导出 `MainDbExporter`、迁移校验用原始几何/属性。
2. **不静默丢数据**：任何抽样/截断/降档必须可观测（日志 `XC_Render` 含 `layer/zoom/features/sampledOut/lodTier` + 必要时 UI 轻提示「已抽样/请放大」），延续 r56「抽样必须打日志、不做取前 N」纪律。
3. **先复用后新增**：复用 `queryViewport`（已有 limit/offset + rtree/bbox 双形态）、`ViewportCuller`、`VisibleSampler.vertexBudget`、`VisibleSampler`、`SamplePlanner`、`DouglasPeucker`；新代码只做编排/分级/懒加载。
4. **不预设数值为准**：r56c 的顶点预算/实测系数可作首版初值，但最终阈值必须用 d025 性能数据（任务 6）与真机实测校准；⚠️ 改常量遵守「一个判据两个常量」排查（全仓搜同名/同源）。
5. **回滚单纯**：本方案分阶段、各阶段可单独 revert；不涉及主库 DDL 变更（预计算 LOD 表除外，见 §6 取舍）。

## 2. 视口 bbox 分页

### 2.1 目标流程

```
地图视口变化（onScroll/onZoom，250ms 防抖，已有）
  → 拍视口 bbox（外扩 10%，复用 VIEWPORT_EXPAND_RATIO）
  → 主库层按 bbox 查询：WHERE 空间相交（rtree 优先 / bbox 降级）
       ORDER BY fid  keyset 分页（或 LIMIT/OFFSET）
       LIMIT pageSize
  → 首页先回屏（目标 ≤300ms，r56 经验值）；后续页后台补齐（可取消）
  → ViewportCuller 二次裁剪 → LOD 抽稀 → VisibleSampler 顶点预算/等间隔抽样
  → 构建 FeatureOverlay 快照（只重建受影响层/请求号）
```

### 2.2 关键取舍

- **分页键**：甲 `LIMIT/OFFSET`（现成，改动最小，但深 OFFSET 线性扫描、翻页期间写入会漂移）；乙 `fid > :lastFid ORDER BY fid LIMIT :n` keyset（分页稳定、适合大层；需确认 SQLite 路径能利用 `fid` 主键顺序，避免临时排序；rtree JOIN 下可能仍排序，需 d025 性能实测）。**建议乙（keyset）作为主库层默认，OFFSET 仅兼容旧接口**。
- **页大小**：首屏页建议 1000~2000 要素（与 `MAX_RENDER_FEATURES=5000`/`MAX_VISIBLE=4000` 上限一致但不一次拉满）；后台补齐页可 2000~5000；具体值以任务 6 的 30k/100k 分页耗时与内存实测定。
- **总上限**：单层单帧要素仍受 `MAX_VISIBLE`/顶点预算约束；视口内查询结果总数可用 `COUNT(*)` 估（只读、不建缓存）或首页多取 1 条判断还有下一页；**不一次 COUNT 全表**（大层 COUNT 也扫表）；如需总数，放后台低优先级。
- **预取与取消**：沿用 r56c `requestId`/generation 语义，视口每变 +1，旧页结果到达即丢；预取只预取下一屏邻域 1 页，不无限预取；`MAX_QUEUED_TASKS=40` 复用；层不可见不查。
- **与 `MainDbBridge.readLayer` 的关系**：当前 `currentViewportOrGlobal()` 恒全域只是阶段占位（注释自认 V-1 挂账）。分页闭环需要把「视口提供者」传进加载/刷新（或主库层改为按需 provider，不再一次性 `MapLayer.features` 静态列表）——这是**结构性改动点**，落码前需评估对 `FeatureOverlay`/点选/AR 环/导出选中态的影响（见 Q-LOD-01/Q-LOD-09）。
- **写入/编辑后刷新**：`appendFeatureToMainDb`/`delete/update` 写后只重读该层（稳定 id 替换）；接分页后改为「重拉当前视口分页 + 清该层 LOD 缓存」，不清空/不重建其他层；rev 变更即失效缓存键。

## 3. 比例尺分级（zoom → LOD 档）

沿用 r56c 缩放级边界（有实测背书），但 LOD 档位独立命名 `RenderLodTier`，避免与注记 `ScaleTiers` 混淆：

| LOD 档 | 触发条件（首版建议，待实测校准） | 几何处理 | 显示目标 |
|---|---|---|---|
| **LOD0 全量** | zoom ≥14 或视口内要素 ≤200（或顶点≤预算） | 不抽稀，原始环直接投影绘制 | 现场作业：边界/拐点可辨、可点选编辑 |
| **LOD1 轻抽稀** | zoom 12~13，或视口要素 >200 且顶点超预算 | `DouglasPeucker` 屏幕容差 ≈1.5px（按当前纬度/zoom 折算米或度，**统一换算，禁止把米当度**）；顶点数目标 ≥50% | 市域：图斑色块仍可辨边界轮廓 |
| **LOD2 重抽稀** | zoom ≤11，或 LOD1 后仍超顶点预算 | 容差 ≈4px；顶点 ≥20%，且**边界目视可辨（红线）**；退化（<3 点）保留原始或最小环 | 省域/世界：看分布/密度，不看细节 |

- 档位与 r56c `VisibleSampler.vertexBudget(zoom)`（60k/150k/400k）叠加使用：先按 zoom 定 LOD 档抽稀，再按顶点预算抽样兜底（抽样是最后防线）。
- 点要素不抽稀：密度过高改「网格去重/聚集」或等间隔抽样（见待拍 Q-LOD-04），避免低 zoom 一片糊；线/面按顶点预算与 DP 容差处理。
- 缩放变化只重算受影响层（`onZoom` 防抖 250ms），同一 `(layerId, rev, tier)` 结果可短期内存缓存（LRU 有上限，不无限增长）。

## 4. 抽稀阈值（抽稀算法与单位）

- 算法沿用 `DouglasPeucker`（迭代栈，无递归爆栈；`DouglasPeucker.simplify(xy, tolerance)` 已有单测）。
- **容差单位**：`DouglasPeucker` 输入坐标系决定单位——若在主库经纬度（WGS84 度）上做，必须按纬度把像素容差换算成度：`metersPerPx = 156543.03392 * cos(lat) / 2^zoom`，`tolDeg = px * metersPerPx / (111320 * cos(lat))`（合并后 `≈ px * 156543.03392 / (111320 * 2^zoom)`，纬度项抵消为近似值，落码用 `GeoConstants` 已有换算）。⚠️ 禁止把「米」直接喂给经纬度环（历史坑：1m 容差=1° 抽成 2 点）。
- **保拓扑/保边界**：DP 不保拓扑、不保面积（r56 调研已列红线）；仅渲染用，不用于面积量算/导出。闭环面抽稀后须满足 `ring.size>=6`（与 `VectorLayerOverlay`/`ShapefileImporter` 护栏一致），不足回退未抽稀原环，不允许「整层图斑消失」。
- **抽稀触发时机**：后台构建快照线程内做（不占主线程），按 `(layerId, rev, tier, bbox)` 缓存结果；编辑 rev 变更失效。
- 阈值（1.5px/4px、≥50%/≥20%）是 r56d 纸面批复初值，**不直接定死**；落码后用「统一像素对照」验收：同图斑 LOD2 vs LOD0 最大偏移目测可辨、不破面（r56 验收方法）。

## 5. 渲染上限

| 限制 | 现值/来源 | 2D LOD 下建议 |
|---|---|---|
| 单帧顶点预算 | `VisibleSampler.vertexBudget(zoom)` 60k/150k/400k；实测 0.19ms/千顶点 → 400k ≈ 75ms（p50） | 保留并按设备档位/帧率目标校准；现场作业 zoom≥14 目标 p90 ≤22ms（r56 口径）；若仍超 → 先 LOD 抽稀再抽样 |
| 单帧要素上限 | `VectorLayerOverlay.MAX_VISIBLE=4000`（旧 SHP 直读层）；主库 `MAX_RENDER_FEATURES=5000`（查询上限） | 两处语义分开：主库查询「拉多少」≠ 渲染「画多少」；渲染上限与顶点预算二选一更紧者生效；查询页大小不应大于渲染上限太多 |
| 抽样算法 | `SamplePlanner.keepIndices` 等间隔（禁止取前 N）；`MIN_KEEP_FEATURES=200` | 沿用；抽样必打日志（`XC_Render sampled=...`）+ 可选 UI 轻提示；选中要素/编辑中要素**无条件保留绘制**（即使被抽样截断） |
| 分块 | `CHUNK_FEATURES=4000`；`MAX_QUEUED_TASKS=40` | 保留；若主库页改 1k~2k，分块粒度按页对齐或沿用 4000 按批合块 |
| 渲染管线负载 | r56c 三级管线仅覆盖 `FeatureOverlay`；`VectorLayerOverlay` 独立 | 主库层统一走 `FeatureOverlay`+r56c 管线（若仍有走 VectorLayerOverlay 的旧路径，落码时确认） |

## 6. 属性懒加载

- **问题**：当前 `queryViewport` 每行取全列属性并构造 `MapFeature.extendedData: Map<String,String>`；1M 要素 × 10 字段 × 平均 8 字节是数百 MB 级，且属性只在点选/属性面板/编辑时用。
- **做法**：
  1. 渲染取数只取 `fid, jonyid, geom, minx,miny,maxx,maxy`（+ 可选 `nameField` 一列做选中标题/标记；名称列走 `c_<nameFieldId>`），**不取其余业务列**；`MapFeature` 渲染副本 `extendedData` 留空/仅名称。
  2. 点选/属性面板打开时按 `findFeatureByJonyId(layerId, jonyid)` 懒取完整单行属性（现有 API）；属性模型 `buildEditModel` 也只在打开时读 `field_def` + 单行值（`loadMainDbAttrModel` 已按需）。
  3. 小 LRU（如最近 64~256 行属性）避免同一要素反复开关面板重查；rev 变更清空。
  4. 列表/搜索/下拉（O-14）以后若需全字段过滤，另行 SQL 查询/索引，不靠把全列加载进内存。
- **收益**：内存/传输/GC 与字段数解耦；查找/选中行为不变（用 jonyid 单行查）。
- **风险**：渲染 `MapFeature.name` 若依赖业务名称字段（非 nameField）可能变化——需确认 `buildMapLayer` 命名逻辑只用 `nameField`（`nameFieldIdx` 为 nameField 字段），否则补取该一列；导出/属性/编辑读原始库，不受影响。

## 7. 预计算 LOD 取舍

| 方案 | 做法 | 磁盘/写放大 | 复杂度/风险 | 结论 |
|---|---|---|---|---|
| **A 运行时按需 LOD（推荐先做）** | 视口分页取原始几何 → 后台线程按 tier DP 抽稀 → 快照缓存（内存 LRU，键含 layerId/rev/tier/bbox） | 0 额外磁盘；每次缩放/平移有 CPU 成本（DP + 投影）；写放大 0 | 低：不动 DDL，可单独回滚；CPU 成本由后台线程/抽样兜底吸收 | **首推**；与 §2 分页/§3 分级闭环即可覆盖万级~十万级 |
| **B 导入/写入时预计算多档几何** | 建 `feat_<lid>_lod1/lod2` 表或 `geom_lod1/2` 列（WKB），写入/编辑同步维护；查询直接按档取 | 磁盘约 +30%~80%（视压缩率）；每次 append/update 写放大 ×档数；历史库需一次性回填 | 高：`MainDbSchema` v1 固定、DDL/升级/回填/双写一致性/导出兼容（导出用原始，别误用 LOD）；回滚难 | **不先做**；设门控：仅当任务 6/真机实测显示「按需 DP 成为帧时主瓶颈」且 A 的缓存仍不够时才立项 |
| **C 预计算单档概览几何** | 仅存一份最粗（≈LOD2）几何/点表，低 zoom 用 | 磁盘 +~10%~20%；写放大 ×2 | 中：两套几何双写易漂移；中 zoom 仍要原始几何 | 折中备选；只在低频低 zoom 场景值得，外业作业多在 LOD0（zoom≥14），收益有限 |
| **D 预渲染矢量切片/瓦片** | 像底图一样切 XYZ 矢量/栅格瓦片 | 生成时间/工具链/存储大 | 高；与主库实时编辑、离线、单层导出契约冲突 | **不推荐**（外业手改频繁 + 无自研切片栈） |

**建议**：先 A（分页 + LOD0/1/2 运行时抽稀 + 顶点预算/抽样 + 属性懒加载），用任务 6 的 30k/100k 实测与真机帧率数据决定是否启动 B；B 若立项必须单独立项（schema v2、回填、双写与回滚单列），**不在本轮/不在 R2/R3 混做**。

## 8. 待拍项（Q-LOD-01~10，落码前逐条拍）

> **d026 已拍（2026-12-26；decisions §2.50）**：01 甲分步 / 02 甲 / 03 先丙后甲 / 04 甲 / 05 甲+乙 / 06 甲 / 07 乙 / 08 甲（8~16 层×档）/ 09 甲 / 10 建议值+硬门槛；未落码。

| 编号 | 问题 | 选项 | 影响/建议 |
|---|---|---|---|
| Q-LOD-01 | 视口驱动主库层取数的方式 | 甲 `MapLayer` 增加分页 provider/回调，主库层不再一次性拿全 `features`；乙 保持 `MapLayer.features` 列表但随视口变化重查替换 | 甲彻底、内存可控，但触及 `FeatureOverlay/点选/AR/导出选中` 多个消费方；乙改动小、仍受 `MAX_RENDER_FEATURES` 限制。**建议甲为主，分步：先 provider 只替换主库层查询，其他层不动** |
| Q-LOD-02 | 分页策略与页大小 | 甲 keyset(`fid>last`)+页 1000~2000；乙 沿用 OFFSET+页 2000~5000；页大小待任务 6 实测 | keyset 稳但需验证 SQLite 计划；OFFSET 现成简单。**建议甲，先以任务 6 测两种 SQL 耗时再定** |
| Q-LOD-03 | LOD 档位与阈值（首版） | 甲 zoom≤11/12~13/≥14 + 1.5px/4px；乙 只做 LOD0/1 两档；丙 先只接视口分页+预算抽样不加抽稀 | 甲效果最全但验收工作多；丙最快见效。**建议先丙（分页+预算）→ 再加甲（3 档）**，以现场 p90 帧率数据驱动 |
| Q-LOD-04 | 点要素过密处理 | 甲 沿用等间隔抽样（可能丢局部密度）；乙 屏幕网格去重/首点保留；丙 簇聚合数字标 | 甲最简、日志可证；外业点层通常稀疏；乙均匀但实现稍多；丙复杂度高。**建议甲首版，密度层实测后议乙** |
| Q-LOD-05 | 抽样/截断是否 UI 提示 | 甲 仅日志（`XC_Render`）；乙 轻提示「已抽样，请放大」；丙 层角标数量 | 甲零打扰但现场可能误认丢数据；乙明确。**建议甲+乙（仅在发生抽样时一次 Toast/条，不常驻）** |
| Q-LOD-06 | 属性懒加载边界 | 甲 渲染只取 nameField 一列；乙 渲染连 nameField 都不取（选中时再查）；丙 不做（保持全列） | 甲少一列且标题正确；乙更省但选中标题异步闪；丙内存压不住百万。**建议甲** |
| Q-LOD-07 | 预计算 LOD 是否立项/门控 | 甲 不立项，仅 A；乙 设数据门控（如按需 DP 占帧时 >阈值 或 单层 >30 万）；丙 直接做 B | 甲简单；乙可预期；丙风险高。**建议乙：先写死门控指标（任务 6/实测定），未触发不写码** |
| Q-LOD-08 | LOD 缓存策略 | 甲 LRU 按 `(layerId,rev,tier)` 缓存简化后 FloatArray；乙 只缓存当前视口一帧；丙 不缓存每次重算 | 甲省重复计算（拖回同处/切档返回）；乙内存最小；丙最慢。**建议甲（上限如 8~16 层×档，超限淘汰）** |
| Q-LOD-09 | 与 r56c 管线/旧 SHP 层关系 | 甲 主库层走 `FeatureOverlay`+r56c 管线并扩展 LOD 钩子；乙 另接新渲染器 | 甲复用裁剪/预算/抽样/线程池，改造成本小；乙重复建设。**建议甲**（`VectorLayerOverlay` 旧 SHP 只读层不再扩功能，随 R3 退役） |
| Q-LOD-10 | 验收指标口径（量化门） | 建议：首屏视口加载 p90 ≤300ms；拖/缩放 p90 帧 ≤22ms（或 jank%） ；单帧顶点≤预算；`sampled`/`culledOut`/`lodTier` 日志可查；LOD2 边界目视可辨；点选/编辑/导出逐位不变 | 不预设通过数字？→ 需→用户拍「达标线」；纸面只给建议值（沿用 r56 22ms 口径），真机实测后校准；**至少「点选/编辑/导出不受 LOD 影响」为硬门槛** |

## 9. 分阶段落地建议（不落码）

1. **Phase L1（先接闭环，最小改动）**：视口驱动 `queryViewport` 分页（keyset，暂不抽稀）+ `VisibleSampler` 预算/抽样沿用 + 属性列裁剪/懒取；验证大层拖动不卡、点选/编辑/导出不变。
2. **Phase L2（比例尺分级抽稀）**：3 档 LOD（DP 像素容差）+ 内存 LRU 缓存 + 抽样提示；用真机像素对照验收 LOD2 边界。
3. **Phase L3（可选，门控触发）**：只有任务 6/现场数据显示 DP CPU 成为瓶颈时才评估预计算 LOD（另立 schema v2 工单）；否则不做。

> 本纸面不落任何代码；待拍项拍板后另开批次。与 R2/R3 退役互不阻塞：LOD 依赖主库层与分页，R2/R3 删的是旧 SHP 写侧与派生缓存，二者边界清晰（若 R3 删 `LayerCache`，主库层 LOD 缓存是新内存 LRU，不依赖 `cacheDir/layers/layers.db`）。
