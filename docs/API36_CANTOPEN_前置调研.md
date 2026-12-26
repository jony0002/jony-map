# API36 CANTOPEN 前置调研：无 MANAGE 时 Download 直读 .db 被拒（根因 + 候选方案，挂 Phase 2 前置）

> 状态：**拍板已定（2026-12-26 d026；decisions §2.50；未落码）**：采纳**方案甲**（无 MANAGE 时私有兜底根 `getExternalFilesDir(null)/db` + 授权后既有三段式迁移回 `/sdcard/JonyMap/data` + 无 MANAGE 桌面直读改导出副本/分享）；Q-C-01 甲 / 02 甲 / 03 甲 / 04 甲 / 05 甲（**Phase 2 前置小批次**）。本调研不改存储路径/不改码；拍板后另开批次（不阻塞 R1 真机补验/R2/R3 纸面）。
> 复现环境：`api33_verify`（Android 13 / API 33 / SQLite 3.32.2）与 `Medium_Phone_API_36`（Android 16 / API 36）；对照 `api29_verify`（Android 10 / API 29 legacy 公共根）。APK `JonyMap-1.2.0.apk`（versionCode 6 / 1.2.0）。证据在 `D:/work/tem/d025/emu_api33/nomanage/`、`emu_api36/nomanage/`。

## 1. 结论摘要

1. **CANTOPEN 已复现且根因明确**：无 MANAGE 时，主库兜底路径 `/sdcard/Download/JonyMap/data/default/default.db` 若文件**不是本 app 创建的**（adb push / 桌面拷贝 / 别的安装/别的应用放入），app 用 `SQLiteDatabase.openDatabase` 直读被 **MediaProvider/FUSE 作用域存储所有权校验拒绝**（`MediaProvider: Permission to access file ... is denied` → `File ... is not readable` → SQLite `SQLITE_CANTOPEN (code 14)`），**不是库损坏、不是 SQL 兼容、不是 SQLite 版本问题**。
2. **不是「Download 一律被拒」**：同一 API33/API36 无 MANAGE 环境，**app 自己通过 File 路径创建**的 Download 库可正常建层/写入/重启再读（`nomanage33`/`nomanage36` 实测）；只有**外部来源/非本 app 所有**的 .db 直读被拒。此前 d010（A11/A12 真机）与 V-2（API31 真机）「Download 兜底可用/未复现」对应的是 app 自建库场景；d012（API36 模拟器）复现对应的是外部/既有库直读场景——两者不矛盾，**统一根因 = 所有权**。
3. **影响面**：无 MANAGE 兜底契约包含「主库落 Download，电脑可直读 / 授权后迁移 / 备份恢复」。一旦外部把工程 `.db` 放进 Download（桌面拷回、换机恢复、旧安装残留），app 无法直接打开，现场会表现为「主库层全部消失 / 打开失败」，只能靠 MANAGE。**该缺陷在 Phase 2 前解决**（建议方案甲：兜底根改私有目录，见 §4）。
4. **API29 legacy 不受影响**：legacy 走公共根 `/sdcard/JonyMap/data/`（非 Download 跨所有权），R1 模拟器验收迁移/导出/重启全过。

## 2. 复现实验与证据

### 2.1 API36（Android 16）无 MANAGE

设置：`pm clear com.jony.map` → `cmd appops set com.jony.map MANAGE_EXTERNAL_STORAGE deny`（`MANAGE_EXTERNAL_STORAGE: deny`），启动后 `XC_Storage: SHP 数据根走私有兜底（无 MANAGE）：/storage/emulated/0/Android/data/com.jony.map/files/layers`（证明 `Environment.isExternalStorageManager()==false`）。

| 子场景 | 操作 | 结果 |
|---|---|---|
| ① app 自建 Download 库 | UI 新建主库空层 `nomanage36`（点） | **成功**：`XC_MainDb: 主库图层注册：nomanage36 → layer_id=1`、`新建主库空层「nomanage36」`；库 `/sdcard/Download/JonyMap/data/default/default.db` 由 app 进程创建；force-stop 重启后 `主库层加载：1 层`，列表可见 `nomanage36`（`emu_api36/nomanage/new_layer_logcat.txt`、`restart_logcat.txt`） |
| ② 外部放入 Download 库 | 先删除 Download 兜底库 → `adb push` 一个已有工程 db（`emu_api33/exp.db`，含 p2a12 层）到 `/sdcard/Download/JonyMap/data/default/default.db`（owner 10165，当前 app uid 10174；`mkdirs -p` 已建目录）→ 启动 | **失败**：`SQLiteDatabase: SQLiteCantOpenDatabaseException: Cannot open database [unable to open database file (code 14 SQLITE_CANTOPEN): Permission denied] '.../Download/JonyMap/data/default/default.db' with flags 0x10000000: File ... is not readable`；`XC_MainDb: 主库打开失败（恢复链跳过）`；图层管理无主库层（`emu_api36/nomanage/pushed_db_logcat.txt`、截图 `api36_nomanage_pushed_db.jpg`） |

### 2.2 API33（Android 13）无 MANAGE（对照）

| 子场景 | 操作 | 结果 |
|---|---|---|
| ① app 自建 Download 库 | `pm clear` + appops deny → 新建 `nomanage33` | **成功**：`XC_MainDb 主库图层注册 nomanage33 → layer_id=1`；库落 `/sdcard/Download/JonyMap/data/default/default.db`（`emu_api33/nomanage/new_layer_logcat.txt`） |
| ② 外部放入 Download 库 | 同上 adb push 既有 db 到 Download 兜底路径（owner 10165 vs 当前 app uid 10174）→ 启动 | **失败**：`MediaProvider: Permission to access file: /storage/emulated/0/Download/JonyMap/data/default/default.db is denied` → `SQLiteDatabase: SQLiteCantOpenDatabaseException ... code 14 SQLITE_CANTOPEN ... File ... is not readable`；`XC_MainDb: 主库打开失败（恢复链跳过）`（`emu_api33/nomanage/pushed_db_logcat.txt`） |

### 2.3 对照与边界

- **API29 legacy（public root）**：`/sdcard/JonyMap/data/default/default.db` 建库/迁入/导出/重启全过（见 `emu_api29/EVIDENCE_API29.md`），不经 Download。
- **API31 真机（V-2，PLR-AL30/A12）**：d016 记录「API31 CANTOPEN 未复现（兜底可用）」——当时验证的是 app 自建兜底库；**外部放入 .db 的子场景未在 API31 真机测过**，按根因推断同样受 MediaProvider 所有权限制（Android 11+ scoped storage 机制一致），连机后可 5 分钟补测确认（放一个 db 到 `Download/JonyMap/data/default/` 再启）。
- **错误文本差异**：API36 把 `Permission denied` 并入 SQLite 异常；API33 先见 MediaProvider `Permission denied` 再 SQLite `is not readable`；两者 code 14 一致。

## 3. 根因链

1. 无 MANAGE → `StoragePolicy.resolve` 返回 Download 兜底根 `Download/JonyMap/data`（`StoragePolicy.kt:33,50`）。
2. Android 11+ 作用域存储：`/sdcard/Download` 由 **MediaProvider + FUSE** 管理；app 通过 File 路径创建的文件会登记归属本 app，**可读写**；但**非本 app 创建/不归属本 app** 的既有文件（adb push、其它应用、桌面拷贝、旧 UID 残留）在 FUSE 层被判无权访问（MediaProvider 日志 `Permission to access file ... is denied`）。
3. `ProjectDb.open` → `SQLiteDatabase.openOrCreateDatabase(dbFile, null)` 以 `File ... is not readable` 失败 → `SQLiteCantOpenDatabaseException: ... (code 14 SQLITE_CANTOPEN): Permission denied`。
4. 上层 `MainDbBridge.loadMainDbLayers`/`openMainDb` 捕获后记「主库打开失败（恢复链跳过）」，返回空层列表/抛错——表现为数据「消失」。**不是** SQLite 版本、SQL 语法、文件损坏或迁移逻辑问题（文件本身 md5/完整性都正常；同文件在同 API33 公共根/授权后路径可读）。

## 4. 候选方案对比

| 方案 | 做法 | 优点 | 缺点/风险 | 改动面 |
|---|---|---|---|---|
| **甲（推荐）私有兜底根** | 无 MANAGE 时主库兜底从 `Download/JonyMap/data` 改为应用私有目录（`getExternalFilesDir(null)/db` 或 `filesDir/db`，与 `ShpDataRoot` 私有兜底 `getExternalFilesDir(null)/layers` 同思路）；授予 MANAGE 后沿用既有三段式迁移搬到公共根 `/sdcard/JonyMap/data` | ①无权限恒可写（含外部/恢复/换机场景）；②卸载自动清理、不残留公共目录；③与 SHP 兜底一致；④不依赖 FUSE 归属；⑤授权迁移机制现成（只需改源路径） | 无 MANAGE 时**电脑不能直读 .db**（需导出/分享或先授权 MANAGE）；路径/文案/单测改动；`StoragePolicy.resolve` 需 context/私有根参数（现纯函数只收 extRoot）；`migrateFallbackDbIfNeeded` 找旧库路径要改 | `StoragePolicy`、`MainDbBridge.resolveLocation/migrateFallbackDbIfNeeded`、`ManageAccessGuide`（文案/源路径）、UI 提示文案、`StoragePolicyTest` 等 |
| 乙 保持 Download，外部库走 SAF/MediaStore 导入 | Download 位置不变；app 自建库可直用；外部 db 要求用户通过 SAF 选择→复制到 app 自有文件或私有目录再开；导出/桌面传输走 MediaStore | 保留「Download 兜底 + MANAGE 迁移」既有链路；外部恢复有入口 | SQLite 不能直接 open content:// URI；需「私有工作库 + Download 快照」双副本，违背「不长期双路径/单一运行态」；导入流程复杂、现场多一步；传输与同步要维护 | 中~大：导入 UI + 拷贝/校验/离线状态 + 迁移规则 |
| 丙 保持 Download，仅修错误提示/引导授权 | 捕获 CANTOPEN → Toast「主库需授权完整存储后打开」并跳 MANAGE 引导；外部 db 场景不再宣称可直读 | 改动最小；把不可用状态说清楚 | 未授权期无法使用主库（违「未授权不阻塞作业」）；外部 restore 仍不能读；电脑直读契约仍破 | 小：错误处理 + UI 引导 |
| 丁 无 MANAGE 禁用主库仅只读 + 强引导 | 无 MANAGE 不建主库、不写，只读旧 SHP；必须授权 MANAGE 才能主库作业 | 状态最简、无双路径 | 被拒授权/无法授权环境不可作业；与 d010「Download 兜底继续可用」拍板冲突；体验倒退 | 中 |
| 戊 其他（自定义 VFS / 直接 fd SQLite / 关闭 scoped） | 自研 SQLite VFS 走 MediaStore fd、或降 targetSdk/legacy 标志 | 理论上可直读 Download 外部库 | Android SQLiteDatabase 不开放自定义 VFS；targetSdk 降到 29 不现实且商店/系统限制；复杂度不成比例 | 不可行/不推荐 |

**建议：方案甲**（私有兜底根 + 既有 MANAGE 迁移 + 导出/分享作为桌面交互出口）。理由：
- CANTOPEN 的本质是「无 MANAGE 时公共 Download 不是 app 的可靠可写位置」，继续在 Download 打补丁（乙/丙）都绕不开归属校验；
- 私有目录已被 SHP 链验证（`ShpDataRoot` d013 落码、模拟器/真机通过），复用同一思想与 `getExternalFilesDir(null)` 根；
- 授权后迁移三段式（`ManageAccessGuide.migrateIfNeeded` + `MigrationPlan` + `vacuumInto`）已有，改源路径即可保留「授权后回公共根、单运行态、audit MIGRATE」；
- 桌面直读诉求在无 MANAGE 时本就不可靠，用「导出 db 到 Download（MediaStore）/分享」替代更诚实；有 MANAGE 时仍公共根直读。

## 5. 方案甲落码前设计草案（仅纸面，不落码）

1. **路径裁决**：`StoragePolicy.MainDbLocation` 增加/替换兜底根：`sdkInt<30 && legacyAccess` → 公共根；`sdkInt>=30 && manageGranted` → 公共根；否则 → `getExternalFilesDir(null)/db`（或 `filesDir/db`，见待拍 Q-C01）；返回 `preferred=false, migrationPending=true` 不变。
   - `StoragePolicy.resolve` 需加 `privateRoot: File?` 参数（与 `ShpDataRoot.resolve` 同形）；`MainDbBridge.resolveLocation(context)` 传 `context.getExternalFilesDir(null)`；纯 JVM 单测传临时目录。
2. **迁移**：`migrateFallbackDbIfNeeded` 找旧库路径改 `StoragePolicy.fallbackRoot(context)`；找到后用现有 `migrateIfNeeded` 复制→两端校验→晋升→删旧（旧库在私有根，删旧/侧车清理同样适用）。**旧版（1.1.x/1.2.0）遗留在 `Download/JonyMap/data` 的兜底库**需不需要一次性搬迁识别？建议：若旧 Download 兜底库存在且可读（app 旧版自建的才可读；外部放入的本来就打不开）→ 作为迁移源候选；或提示用户重新授权/导入。列为待拍 Q-C03。
3. **文案/引导**：`AppViewModel`/`MapScreen` 中「主库暂存于 Download（未授权完整存储），授权后自动迁移」改为「主库暂存于应用私有目录（未授权完整存储），授权后自动迁移」；`ManageAccessGuide` 注释/状态同步；空层/主库位置提示不变其他逻辑。
4. **失败可观测**：`MainDbBridge` 捕获 `SQLiteCantOpenDatabaseException` 时补日志 `XC_MainDb` 含绝对路径/errno 文案，UI 给可行动提示（不静默空列表）。
5. **单测**：`StoragePolicyTest` 增加无 MANAGE→私有根断言（含 API29 legacy 不受影响、MANAGE→公共根）、`migrateFallbackDbIfNeeded` 源路径改私有根后的迁移/T-M1 用例、源码钉（`FALLBACK_ROOT_SEGMENT` 不再指 Download / 文案无「Download」残留）；`ShpFreezeSourceTest` 相关文案钉重核。
6. **验收（模拟器 + 连机）**：
   - API33/36 无 MANAGE：新建/采集/属性编辑/导出/重启全过，主库落私有根且 `integrity ok`；
   - 把外部 db 放入私有目录（或替换）可读（无 FUSE 归属问题）；放 Download 的旧外部 db 不再作为运行库；
   - 授 MANAGE → 自动迁移到 `/sdcard/JonyMap/data/default/default.db`（audit MIGRATE，旧私有库删、侧车清），重启不复活；
   - API29 legacy 路径零变化（R1 验收回归）；
   - 导出 db 到 Download 的 MediaStore 路径仍可用；
   - 连机真机（A12/A16）补验外部 db 场景与私有根迁移。
7. **回滚**：单批 revert；私有根内旧库在回滚到旧版后不被识别（旧版只认 Download）→ 回滚前先导出/授权迁移到公共根；数据无损坏。

## 6. 待拍项（Q-C-01~05）

> **d026 已拍（2026-12-26；decisions §2.50）**：方案甲；01 甲 / 02 甲 / 03 甲 / 04 甲 / 05 甲（Phase 2 前置小批次，未落码）。

| 编号 | 问题 | 选项 | 影响/建议 |
|---|---|---|---|
| Q-C-01 | 私有兜底根选型 | 甲 `getExternalFilesDir(null)/db`（与 SHP `.../files/layers` 同级）；乙 `filesDir/db`（内部存储，最稳不可被文件管理器/电脑任何方式看到） | 甲与现有外置私有路径风格一致、adb pull 可取证；乙更私密但更难人工取库，且占用内部存储。**建议甲**（沿用 ShpDataRoot 先例） |
| Q-C-02 | 桌面直读替代 | 甲 无 MANAGE 时仅导出副本到 Download（MediaStore，已有 Csv/Log 导出范式）；乙 只做分享 Intent；丙 不提供 | 甲延续「归档/传电脑」习惯且不要求权限；乙依赖分享目标；丙现场没法取库。**建议甲** |
| Q-C-03 | 旧版 Download 兜底库处理 | 甲 启动检测到 `Download/JonyMap/data/default/default.db` 且 app 可读（旧版自建）→ 迁到私有根后清旧；乙 不自动读旧 Download（避免再踩 CANTOPEN），提示用户授权或手工导入 | 甲无感升级但多一段兼容代码；乙简单但旧兜底数据可能像「丢失」。**建议甲（只在可读时迁，失败保留不删）** |
| Q-C-04 | 兜底期是否保留「Download 兜底」字样 | 甲 全部改「应用私有暂存（授权后自动迁移至 JonyMap）」；乙 不改（文案误导） | 甲诚实；注意 `ShpDataRoot`/`StoragePolicy` 注释与 `ShpFreezeSourceTest` 源码钉同步。**建议甲** |
| Q-C-05 | 排期 | 甲 Phase 2 前置首件（与 G2 文档/性能同批）；乙 并入 R3 后；丙 暂不修仅标签 | CANTOPEN 影响无 MANAGE 期间整个主库可用性与「不阻塞作业」承诺；**建议甲**，约 1 个小批次（改路径+文案+单测+模拟器/真机验收） |

> 备注：本调研未改任何产品代码；证据 `d025/emu_api33/nomanage/`、`d025/emu_api36/nomanage/`；模拟器测试完成后关闭无残留（见 d025 报告）。
