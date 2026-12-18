# V2 RTK 接入 — 接口清单与单测用例表（草案 · 纸面）

> **版本**：12-18 修订 3（按用户 16:50 拍板落档：Q1=B / Q2=B / Q3=A / Q7=A / §8#3=C；补两处口径澄清：`timeMillis` 不简单=到达时刻、GeoFix 不携带 fixType 且 hRMS 缺失不得写 0；§7 改已拍、§8 开口项销号；**17:05 补交付/授权口径与关联文档更名，接口/用例/已拍口径不变**）
> **评审状态**：**设计输入已拍，可交主研发纸面评审**；**编码归主研发（R35），不得自行落码**——本稿仅作设计输入与验收清单，不构成 agent 侧开工/实现依据。
> **性质**：纸面协助稿（**零代码**）。接口名/类名/字段名均为草案占位，**以主研发设计定稿为准**。
> **边界（引 `docs/总路线图_三版本.md` §0 附）**：RTK 全链条（协议 / UI / 参数 / 常驻预置）**只属 V2**；V1 / V1.5 零涉及。
> **交付/授权（12-18 17:01 追加口径，decisions R55）**：标准版/专业版**同一个 APK、同一版本号**；**RTK 归专业版授权解锁**——标准版 RTK 入口可见、点击**提示购买专业版**、**未授权不初始化 RTK 数据流**（不只灰按钮）；先跑通 AR/RTK 模块、**授权管理最后做**（FeatureGate 占位 = `docs/版本线与授权策略_草案.md` §4 **待拍-B**，不填默认）。本稿的接口/用例/已拍口径（Q1=B / Q2=B / Q3=A / Q7=A / §8#3=C）不受影响。
> **分工（decisions R35）**：RTK 接入的**设计定稿与编码由主软件研发本人执行**；agent 职责 = 协助（checklist 整理 / 资料补充 / 评审稿），**本稿不替代研发定稿**。
> **本稿范围（写死）**：① 接口清单（D1 四件套 → V2 设计输入：接口边界 / 数据流 / 状态机 / 重连超时 / 与 `FixSourcePolicy` 对接点）；② 单测用例表（只标 JVM / 串口 / 真机，不写实现）；③ 已拍板项与仍开口项分列（不自行填默认值）；④ 末尾开口项清单（已销号/仍开口）。
> **不做**：不落码、不出包、不改 `core/` 或 `app/`；不重新抓包；不替主研发定协议细节；不碰 T1~T4（等连机）、不碰 GMS / VIO。

**设计输入（D1 四件套，12-16 实测收官）**

| 输入件 | 路径 | 本稿取用 |
|---|---|---|
| ASDK 指令协议实测 | `D:/work/shoubu/分析文档/ASDK指令协议实测_20261216.md` | **ASDK 串口协议层输入**：指令帧/响应帧格式、CRC16-CCITT-QX、握手时序（WIFI.AUTH→AUTH.HELLO→AUTH.CHALLENGE→轮询）、指令表（含 GNSS.NMEA 输出配置）；与 NMEA 定位帧分层见 §2.1 |
| NMEA 与私有语句字段表 | `D:/work/shoubu/分析文档/NMEA与私有语句字段表.md` | 分帧/校验/GGA/GST/GNPOS/GNDEV 字段口径 |
| 质量字段映射表 | `D:/work/shoubu/分析文档/质量字段映射表.md` | fixType 0~7、hRMS 来源、高程合成 |
| X Plus 通信协议摘要 | `D:/work/shoubu/分析文档/X Plus通信协议摘要.md` | SPP UUID、TCP 端口、语句清单、待验项 |

> 关联文档：`docs/V2-RTK接入设计稿_协助稿.md`（模块/状态机/验收点原稿）、`docs/V2-RTK_Q1-Q8_拍板建议表.md`（Q1~Q8 选项/建议）、`docs/decisions.md`（R35 / R40 / R41 / R52 / R54）、`docs/acceptance_protocol.md`（33 列契约）、`docs/标准版UI定型_地图页首屏.md` 与 `docs/专业版授权与RTK入口_草案.md`（UI 定型）。
> **本稿只做纸面整理，不改判定链**：`OriginRecordWindow` / `DisplayQualityGate` / `ThawRenderGuard` / `ArOriginGate` / `NewFixGate` 的行为与阈值一律不动；RTK 只以更好的 `GeoFix` 来源进入既有链路。

**拍板结果速查（12-18，用户拍板，decisions R54）**

| 项 | 拍板 | 一句话落地口径 |
|---|---|---|
| Q1 通道 | **B 经典蓝牙 SPP** | v1 只做 SPP；SC-01 不出 NMEA → 按 SC-05 启用握手/配置或切 A（WiFi TCP），由主研发重评；**v1 不做 C 双通道** |
| Q2 接入形态 | **B 并行第二流 + 合流** | 合流器只做「RTK 优先 / 手机 GPS 回退」；准入唯一走 `FixSourcePolicy`；有效 RTK 在线时 NETWORK 帧 DROP、不触发/不被 G1 覆盖；回退按 §8#3=C |
| Q3 CSV | **A 不加列** | 只写 FieldLog `XC_Rtk`，必须含 `provider / fixType / hRMS / age / 回退原因`；**CSV 33 列契约不动** |
| Q7 入口 | **A 设置页手动** | 「RTK 接入」开关 + 通道/地址/端口；v1 不做自动发现/常驻预置 |
| §8#3 断连回退 | **C 宽限窗口** | 先等重连，**超时才回落手机单点**；宽限初值与 RTK 数据龄**同一常量**（当前建议 3s / 待实测）；超时回落屏显 + FieldLog + CSV 同源「RTK 断连，回退手机单点低精度」；AR 按既有跳变守卫/冻结规则，**不得静默切源** |

**表列口径（全稿统一）**

- **状态**（三值）：`设计输入` = 不依赖未决拍板/实测，可直接评审；`待拍板` = 仅剩未拍的开口项（如 EXIF 是否接 RTK），**不预设默认值**；`待实测` = 依赖里程碑 1 串口自验或真机趟回填；**阈值类项**统一加注「建议值/待实测」，**不写死数值**，拍定/实测后回填。
- **单测类型**（三值）：`JVM` = 纯 JVM 离线单测（无 Android 依赖、注入 fake transport/clock）；`串口` = 里程碑 1（X Plus 串口/通道直连自验）；`真机` = 手机 + X Plus 真机趟（里程碑 1 之后）。

---

## 1 接口边界（做什么 / 不做什么）

| 边界 | 本稿口径 | 依据 |
|---|---|---|
| **输入** | X Plus 同一串口/链路字节流，分两层：**① ASDK 串口协议（控制层）**——握手（`WIFI.AUTH`→`AUTH.HELLO`→`AUTH.CHALLENGE`）/ CRC16-CCITT-QX 校验 / 指令表（含 `GNSS.NMEA` 输出配置、设备与链路状态轮询），**进 Framer/Parser 与 NMEA 同管**；**② NMEA/定位帧（定位层）**——`GxGGA`（必需，多星座）、`GxGST`（精度，可选）、`$GNPOS` / `$GNDEV`（私有，可选增强）；`GSV/GSA/VTG/RMC` 仅识别/日志，不作依赖。两类帧分层解析（§2.1），定位解只由 NMEA 定位帧产出 | D1 ASDK 实测 §1~§5、字段表 §1/§2 |
| **输出** | 只产出 `RtkFix`（fixType∈{4,5}）→ `GeoFix`（`provider="rtk"`、`degraded=false`、`accuracyMeters=hRMS`），经 **Q2=B 合流器**（`RtkFixMerger` 占位）进入既有链路；准入唯一走 `FixSourcePolicy.admit` | 协助稿 §3/§6；Q2=B 已拍 |
| **不做（v1）** | ⛔ NTRIP/CORS 账号管理（X Plus 内置 CORS）；⛔ 天线高/杆高改正（Q5）；⛔ 坐标转换库（Q6）；⛔ **CSV 加列**（Q3=A 已拍）；⛔ 自动发现 / 常驻多型号预置（Q7=A 已拍）；⛔ **双通道**（Q1=B 已拍：v1 不做 C，WiFi TCP 只留证伪后备选）；⛔ **私有 SDK 替代**（不反编/不引入千寻测呗 auth APK、`libqxsignature`/`libAmagic` 等私有库；ASDK 协议按 D1 实测自研 Framer/Parser，握手/指令取舍由主研发定稿） | 协助稿 §1/§9、Q1~Q8 表、D1 ASDK 实测、R54 |
| **不碰** | 判定链（`OriginRecordWindow` / `DisplayQualityGate` / `ThawRenderGuard` / `ArOriginGate` / `NewFixGate`）与任何阈值；`ArPositionEstimator` / EMA / 平移稳定器；AR 朝向与配准/渲染；T1~T4；GMS / VIO | R40 / R44 / R46 / R52 红线 |
| **版本归属** | RTK 全链条只属 **V2 / 专业版**；本稿不进入 V1 / V1.5 / 标准版任何工单、不夹带进外业包；**交付授权=专业版解锁**（同 APK 同版本号；标准版点击入口提示购买专业版、未授权不初始化 RTK 数据流） | 路线图 §0 附、§3；`docs/专业版授权与RTK入口_草案.md`、`docs/版本线与授权策略_草案.md`、R55 |
| **单实例/生命周期** | 链路管理单例、`start()` 幂等；引用计数随页面释放（沿用 `LocationRepository` 规则）；一次只开一条通道（v1 仅 SPP 一条） | 协助稿 §5；Q1=B |

---

## 2 协议分层与数据流（纸面）

### 2.1 分层：ASDK 指令帧（控制层） vs NMEA 定位帧（定位层）

> 依据 D1 四件套：`ASDK指令协议实测_20261216.md`（帧格式/CRC/指令表/握手时序）与 `NMEA与私有语句字段表.md`（GGA/GST/GNPOS/GNDEV 字段）。**两类帧都从同一物理链路进来，都进 `RtkFramer` → 行首分类 → 各自 Parser**；但只有 NMEA 定位帧产出定位解。

| 层 | 帧格式 | 负责模块（占位） | 关键要素（D1 实测） | 产出 / 去向 | 错误处理 |
|---|---|---|---|---|---|
| **控制层：ASDK 串口协议** | 指令帧 `<+\|@><动作>,<KEY>[,<参数>...]*<CRC16 4位大写HEX>\r\n`；响应帧 `@<KEY>,OK,<数据>*<CRC16>\r\n`（错时 `OK`→`ERROR`）；动作 `+get`/`+set`/`+exe` | `RtkAsdkParser` → `RtkLinkManager`（占位） | **CRC16-CCITT-QX**：多项式 `0x1021`、初值 `0x1D0F`、MSB first、无反射/无异或输出；范围=起始符 `+`/`@` 起至 `*` 前；输出 4 位大写 HEX。**指令表**（节选）：`DEV.STATUS`(0)/`DEV.WORKMODE`(11)/`LINK.CURRENT`(200)/`LINK.NETWORK.COORD`(204)/`BASESTATION.POSITION`(604) 10s 轮询；`GNSS.POSITION`(103)/`GNSS.NMEA`(105，NMEA 语句输出配置)；握手 `WIFI.AUTH`(211)→`AUTH.HELLO`(213)→`AUTH.CHALLENGE`(214)；其余（IMU/WiFi/基准站/OTA 等）仅识别不实现 | 只产「链路/设备/配置状态」与 NMEA 输出配置（`+get,GNSS.NMEA` schema 如 `{"GGA":"1000",…}` ⇒ GGA 1Hz），**不产出定位解、不写 `GeoFix`、不进 `admit`**；供状态机/`XC_Rtk` 日志/可选频率配置 | CRC 错 / 未知 KEY / `ERROR` 响应 / 残帧：丢该帧并计数、写 `XC_Rtk`，**不打断 NMEA 流**；握手失败按连接失败处理（是否启用握手由主研发按 SC-01/SC-05 定） |
| **定位层：NMEA / 定位帧** | 以 `$` 起始：`GxGGA`（必需，多星座 GP/GN/GL/GB/BD）、`GxGST`（精度）、`$GNPOS`/`$GNDEV`（私有，可选增强）；`GSV/GSA/VTG/RMC` 仅识别/日志 | `RtkNmeaParser` → `RtkFixAssembler` → `RtkAdapter`（占位） | 标准 NMEA 异或校验（`$` 与 `*` 间 XOR，2 位大写 HEX）；`fixType` = GGA field6（4 固定 / 5 浮点 / 1 单点 / 2 差分 / 0 无解 / 6 推算 / 7 人工）；`hRMS` = `$GNPOS` field7 直读优先，否则 `GST` field6/7 合成 `sqrt(σlat²+σlon²)`；度分→十进制度；高程 = 椭球高 + 正高改正 | **仅 `fixType∈{4,5}` 且 hRMS 存在** 才产出 `RtkFix` → `GeoFix`（`provider="rtk"`、`degraded=false`、`accuracyMeters=hRMS`）；`timeMillis` 按 §4.1（优先帧内/接收机时间）→ `FixSourcePolicy.admit` → 合流器 → 既有链路/消费者 | 校验失败**整句丢弃并计数**、不更新最新解；私有句缺失退回标准 GGA/GST；无 GGA 不产 `RtkFix`；hRMS 缺失不写 0（不产 GeoFix / 显式未知，见 §4.1）；`STALE` 不续投最后值 |

**分层原则（设计输入）**

1. **同一帧入口，两类分支**：`RtkFramer` 统一按 `\r\n` 分帧 + 跨包残句缓存（建议上限 4KB/待实测）→ 行首分类：`$` → NMEA 定位层；`+` / `@` → ASDK 控制层；其他行丢弃计数。两类解析器互不依赖、各自计数。
2. **定位解唯一来源 = NMEA 定位帧**：ASDK 帧不产 `GeoFix`、不参与 `admit`/判定链；只做握手、状态轮询与 NMEA 输出配置。
3. **控制层可选、定位层必需**：D1 推断（待 SC-01/SC-05 实测）——林调通 SPP 裸连直收 NMEA 无 auth，握手大概率只把守 `+` 帧通道；若裸连即出 NMEA，v1 最小对接可不实现 `AUTH.HELLO`/`CHALLENGE`，仅按需 `+get` 读状态/`GNSS.NMEA`。**SC-01 若裸连不出 NMEA → 按 SC-05 结果启用 ASDK 握手/配置，或切 A（WiFi TCP），由主研发重评**（Q1=B 已拍，不是 agent 现在做）；即使启用，ASDK 解析失败也不得影响 NMEA 定位与最新解。
4. **控制层不做的事**：⛔ 不替代私有 SDK（不引入测呗 auth APK / `libqxsignature` / `libAmagic` 等私有库）；⛔ NTRIP/CORS 账号管理、杆高改正、坐标转换（§1 不做项）。

### 2.2 数据流（纸面）

```
 X Plus 接收机（v1 唯一通道：经典蓝牙 SPP，Q1=B 已拍）
   │  字节流（ASDK 指令/响应帧 + NMEA 定位帧混合）
   ▼
┌─────────────┐  bytes  ┌───────────┐  lines  ┌────────────────────────┐
│ RtkTransport│ ──────▶ │ RtkFramer │ ──────▶ │ 行首分类：$ / + / @     │
│ (SPP only)  │         │ 分帧+残句  │         └───────┬────────┬───────┘
└─────────────┘         └───────────┘                 │$       │+/@
                                              ┌────────▼───┐  ┌─▼────────────┐
                                              │ NMEA 定位层 │  │ ASDK 控制层   │
                                              │ Parser+校验 │  │ Parser+CRC16  │
                                              │ GGA/GST/   │  │ 握手/指令表/   │
                                              │ GNPOS/GNDEV│  │ GNSS.NMEA 配置 │
                                              └─────┬──────┘  └──────┬───────┘
                                                    │ RtkFix         │ 状态/配置
                                                    ▼                ▼（不产 GeoFix）
                                             ┌─────────────┐  ┌────────────────┐
                                             │ RtkAssembler│  │ RtkLinkManager │
                                             │ →RtkAdapter │  │ 状态机/重连/日志 │
                                             └──────┬──────┘  └────────────────┘
                                                    │ 仅 fixType∈{4,5} 且 hRMS 存在
                                                    │ GeoFix(provider=rtk, degraded=false)
                                                    ▼
                                   ┌──────────────────────────────┐
                                   │ 合流器 RtkFixMerger（Q2=B）   │
                                   │ 只做 RTK 优先 / 手机 GPS 回退  │
                                   │ 准入唯一走 FixSourcePolicy    │
                                   └───────────────┬──────────────┘
                                                   │ StateFlow<GeoFix?>
   ┌──────────────┐  StateFlow<GeoFix?>  ┌─────────▼─────────────┐
   │ 既有消费者    │ ◀─────────────────── │ LocationRepository /  │
   │ 屏显 / CSV /  │                      │ FixSourcePolicy 准入  │
   │ FieldLog /    │                      └───────────────────────┘
   │ OriginGate /  │
   │ NewFixGate /  │
   │ ThawGuard / AR│
   └──────────────┘
```

**数据流约束（设计输入级）**

1. **单一准入**：任何来源（手机 GPS / NETWORK / RTK）进入位置流前都必须经 `FixSourcePolicy` 的唯一判据位置；⛔ 不在 ViewModel / UI / 采样器 / EXIF / 合流器另写 `if (provider == ...)`（`FixSourcePolicy` 文件头纪律）。**合流器只做「RTK 优先 / 手机 GPS 回退」，不另设门槛、不另写 provider 分支**。
2. **只加来源、不加门**：RTK 精度只经 `GeoFix.accuracyMeters = hRMS` 进入，`OriginRecordWindow` 的 `acc≤5m` 唯一硬上限自动生效；⛔ 不新增门、不新开阈值、不另设 acc 准入门槛；**hRMS 缺失不得写 0**（0 会过 acc≤5m），按 §4.1 处理并由 `admit` 以证据不足拒。
3. **不投缓存解**：`STALE` 后不把最后值当新解继续投递；重复 GGA/GST 不产生新解（`NewFixGate`/`cachedSkip` 照常生效，⛔ 不因 `provider=rtk` 绕过；另加帧序号/重复检测，见 §4.1）。
4. **日志同源**：关键事件走 FieldLog（tag `XC_Rtk`），与屏显/状态行同源；关键行遵守 decisions §3.13（拔线后 logcat 不可用仍可取证）；`XC_Rtk` 必含 `provider/fixType/hRMS/age/回退原因`（Q3=A）。
5. **不自动动原点**：断链/降级/STALE 只改后续 `GeoFix` 的来源与精度标识，⛔ 不自动清原点、不自动失效（R1 红线，只人点）。
6. **分层不越界**：ASDK 控制帧不产定位解、不进 `admit`/`GeoFix`；NMEA 定位帧不依赖 ASDK 握手是否启用（直收前提待实测）；控制层解析失败不得影响定位层解析/最新解。
7. **切源不静默**：RTK ↔ 手机单点/降级帧之间的任何切源（含宽限超时回落、恢复切回）必须同时落屏显/FieldLog/CSV 同源文案，不得静默切换（§3.2、IF-37）。

---

## 3 状态机 / 重连 / 超时（纸面）

### 3.1 状态迁移

| 状态 | 含义 | 进入条件 | 出口 |
|---|---|---|---|
| `DISCONNECTED` | 未连/已停 | 初始；`stop()`；主动断开 | `CONNECTING`（`start()`） |
| `CONNECTING` | 建链中（SPP `connect()`） | `start()` / 重连 | `CONNECTED`（连上）；`RETRY_WAIT`（失败/超时，建议 3~5s/待实测） |
| `CONNECTED` | 链路通，但无有效解或 `fixType∈{0,1,2,6,7}` | 连上；GGA 非 4/5 | `HAS_FIX`（GGA 4/5 且 hRMS 存在）；`STALE`（数据龄>阈值，建议 3s/待实测）；`RETRY_WAIT`（断链） |
| `HAS_FIX` | 有效解（`fixType∈{4,5}` 且 hRMS 存在） | GGA `fixType=4/5` 且 hRMS 存在 | `CONNECTED`（GGA 0/1/2/6/7 或 hRMS 缺失）；`STALE`（数据龄>阈值，建议 3s/待实测）；`RETRY_WAIT`（断链） |
| `STALE` | 曾收到过，但超过阈值（建议 3s/待实测）无新 NMEA 定位帧（GGA 必需） | 数据龄>阈值 / 断流 | `HAS_FIX` / `CONNECTED`（收到新 GGA/定位帧）；`RETRY_WAIT`（断链） |
| `RETRY_WAIT` | 退避等待重连 | 连接失败/超时/断链 | `CONNECTING`（退避到点）；`DISCONNECTED`（`stop()` 或连续失败达上限，标灰不自动换通道） |

- **STALE 只标记**：不伪造值、不补 0；`fixType` 与精度显示保持原义并追加「…s 未更新」。
- **解状态文案（与 fixType 透传无关，仅渲染层映射）**：4→「RTK固定解」/ 5→「RTK浮点解」/ 2→「差分」/ 1→「单点」/ 0→「无解」/ 6→「推算」/ 7→「人工固定」。
- **重连清态**：每次重连清 framer 缓冲/半句、重置 `fixType`（新连接首帧重新判定）；旧连接迟到回调不得串入新连接。
- **不自动切换通道**：v1 只一条通道（SPP）；WiFi TCP 只按 Q1 备注作证伪备选（SC-01 不出 NMEA 时由主研发按 SC-05 重评，是否启用另定），避免双流交错。

### 3.2 超时与重连常量（**建议值 / 待实测**，不写死；以研发定稿与里程碑 1 实测回填为准）

> 本节所有数值均为**建议起点**，非锁死口径；里程碑 1（SC-01~06）与真机趟回填后再由主研发定稿。对应单测按「拍定阈值」断言，不钉死具体秒数。

| 项 | 建议值（待实测） | 错误处理 / 日志 | 状态 |
|---|---|---|---|
| 单次 `connect()` 超时 | 建议 3~5s 上限（放 IO 线程 + 可取消/超时） | 超时→失败事件→`RETRY_WAIT`；取消路径必关 socket | 建议 / 待实测 |
| 重连退避 | 建议 1 → 2 → 5 → 10s（封顶 10s），连上清零 | 每次失败写 `XC_Rtk`（原因/次数） | 建议 / 待实测 |
| 数据龄超时 `STALE` | 建议 3s | 只标记不补值；`XC_Rtk` 记 STALE 变化（不刷屏） | 建议 / 待实测 |
| **断连回退宽限窗口（§8#3=C 已拍）** | **与「数据龄超时」同一常量**（当前建议 3s / 待实测；`// 同源`，改一处两处生效，⛔ 不另立第二常量） | 窗口内不回落、继续等重连；超时才回落手机单点并写复合提示（见下） | 已拍（C）；数值=建议 / 待实测 |
| 残句缓存上限 | 建议 4KB（超限丢弃并计数） | 丢最旧/清空 + 计数；不爆内存 | 建议 / 待实测 |
| 连续失败 N 次 | 标灰态、停止自动重连、不自动换通道（N 待定） | UI 灰态不冒充固定解；用户手动重连 | 待研发定 / 待实测 |
| 合流「RTK 新解优先」判据（Q2=B 已拍） | 建议「在线且 HAS_FIX 且 hRMS 存在 且 距上次已用 < 阈值（建议 3s/待实测）」 | 不满足则按 §8#3=C 宽限/回落；不把旧解当新解 | 已拍（B）；数值=建议 / 待实测 |

**断连回退顺序（§8#3 = C 已拍，12-18 R54）**：

1. **宽限窗口**：RTK 断链 / `STALE` 后先给一个宽限窗口（**与 RTK 数据龄同一常量**，当前建议 3s / 待实测），窗口内**不回落**、继续等重连；窗口内 RTK 恢复 → 继续用 RTK，清零宽限计时（记 `XC_Rtk` 恢复行）。
2. **超时回落**：宽限超时 → 回落**手机单点 GPS**（新鲜时）；若手机单点亦不新鲜，按既有「G1 强制刷新（现状 10s 冷却 / 3s 超时）→ NETWORK 降级 → 无解」链（不改）。
3. **提示同源**：超时回落时，**屏显 + FieldLog（`XC_Rtk`）+ CSV 同源**写同一句「**RTK 断连，回退手机单点低精度**」。屏显落状态行渲染字符串（CSV 末两列为 `origin_status` / `loc_status` 状态栏原文，`loc_status` 即定位段原文，Q3=A 不加列即可同源回放；具体前缀/拼接位置由主研发定）。
4. **AR 处理**：按既有 `ThawRenderGuard` 跳变守卫/冻结规则与 `NewFixGate`/`cachedSkip`，⛔ 不为切源新增门或阈值；⛔ 不自动清原点/不自动失效（R1）。
5. **不得静默切源**：超时回落与恢复切回 RTK 都必须同时落屏显/FieldLog/CSV 同源文案（Q2=B 已拍「合流器只做 RTK 优先/手机 GPS 回退」，切换必留痕）。
6. **有效 RTK 在线期间**：视为「有新鲜主解」——手机 NETWORK 降级帧 DROP、不发布降级帧、不触发 G1、也不被 G1 强制刷新覆盖；手机单点 GPS 不顶掉有效 RTK（详见 §4.2、IF-21、IF-36）。

### 3.3 首句/频率口径

- **流式消费，不假设固定频率**（GGA 约 1Hz 仅推算值；实测频率=里程碑 1 ④）；**帧时间戳不简单=手机到达时刻**：优先帧内/接收机时间；无则到达时刻 + 帧序号/重复检测（详见 §4.1 与 SC-06；口径由里程碑 1 实测确认）。
- 连接成功 ≠ 有解：`CONNECTED` 后以首帧 GGA 判 `fixType`；首个 GGA（且 hRMS 存在）前不产出 `GeoFix`。

---

## 4 与 `FixSourcePolicy` 对接点（关键）

> 现状事实（只引用、不改）：`domain/location/FixSourcePolicy.kt` 是位置来源与新鲜度的**唯一策略**——`admit(provider, hasFreshPrimary)` 只认 `gps`/`gnss` 主解；`network` 仅在「无新鲜主解（>30s 或会话内未收到主解）」时作为降级候选（`degraded=true`）；`passive`/未知来源 `DROP`。`MAX_FIX_AGE_MILLIS = 30_000` 是唯一数值定义（`ArOriginGate.MAX_FIX_AGE_MILLIS` 直接引用）；`G1` 强制刷新冷却 10s、超时 3s。`GeoFix` 现有字段含 `provider` / `degraded` / `accuracyMeters`（Float，**0 = 设备未提供**）/ `timeMillis` 等，**无 `fixType` 字段**（RTK 解状态由 `RtkFix`/`RtkState` 携带，见 §4.1）。

### 4.1 GeoFix 契约（RTK 解 —— 写清，不改现有结构）

> `GeoFix` 现有字段（`latitude/longitude/altitudeMeters/accuracyMeters/speedMps/bearingDegrees/timeMillis/provider/degraded`）**不新增字段**（沿用 IF-17 / UT-23）；RTK 解各字段口径如下，解状态由 `RtkFix`/`RtkState` 携带、屏显 / FieldLog / admit 请求同源读取。

| 项 | RTK 解口径（设计输入） | 约束 / 防误伤 |
|---|---|---|
| `provider` | 固定 `"rtk"`（草案常量名，研发定稿） | 与手机 `gps`/`gnss`（单点 GPS 主解）、`network`（降级）、`passive`（丢弃）并列；⛔ 不得改写成 `"gps"` 混入手机主解 |
| `degraded` | 恒 `false` | RTK 不是降级兜底；固定/浮点都不置 `true`；`degraded=true` 仍只属 NETWORK 回落 |
| 解状态（固定/浮点/单点/差分/无解/推算/人工） | `fixType`：4 固定解 / 5 浮点解 / 1 单点 / 2 差分 / 0 无解 / 6 推算 / 7 人工；**有效 RTK 解只认 4/5**。**`GeoFix` 不携带 fixType**；`RtkFix`/`RtkState` 携带，屏显/FieldLog 读取；**`admit` 必须能区分固定(4)/浮点(5)/单点(1)**——通过准入请求的显式参数/伴随解状态传入（不入 `GeoFix` 新增字段，签名由主研发定稿）。**`RtkAdapter` 只把 `fixType∈{4,5}` 封装为 `provider="rtk"` 的 `GeoFix`**；`fixType=1` 及其他非 4/5：**不产 RTK GeoFix** 或「产单点但 `admit` 拒」（实现择一，主研发定稿；本稿建议不产 RTK GeoFix、只在 `RtkState` 显示）；无论哪种，**不得进 RTK 主解、不得冒充固定/浮点/手机单点**；`RtkState` 只显示 | `STALE` / 单点 / 无精度不得向上冒充；⛔ 不得把单点标成固定/浮点，也不得用 `gps` 名混入 |
| `accuracyMeters` | `hRMS`：`$GNPOS` f7 直读优先，否则 `GST` f6/f7 合成 `sqrt(σlat²+σlon²)`；**hRMS 缺失不得写 0**——0 会过既有 `acc≤5m`；用**未知/null/哨兵**或**直接不产 `GeoFix`**（由主研发定稿，本稿建议不产），并由 `admit` 按「证据不足」拒 | 唯一精度入链口径；⛔ 不补常数、⛔ 不写 0、⛔ 不把缺失当「高精度」；缺失解不进主解、不参与判定链 |
| `timeMillis` / 解龄 `age` | **不得简单 = 手机到达时刻**：**优先帧内/接收机时间**（GGA/私有句携带的时间，必要时由帧序/日期消解整日翻转）；**无则到达时刻 + 帧序号/重复检测**（重复句不刷新最新解）。`age = now − timeMillis`（时钟基一致由主研发定；`AGE_UNKNOWN` 语义沿用）；**仍走 `NewFixGate`/`cachedSkip`，⛔ 不得因 `provider=rtk` 绕过**；里程碑 1 实测确认（SC-06） | 重复/缓存句不刷新；`STALE` 后不续投最后值、不补 0；解龄上限沿既有 `MAX_FIX_AGE_MILLIS`（30s）口径；`NewFixGate` 既有规则只认 `timeMillis` 单调性，不因 RTK 改判据 |

### 4.2 `admit` 分流：RTK 与单点 GPS 分开（纸面，不改现状）

**现状**：`admit(provider, hasFreshPrimary)` 只有 `gps/gnss → ACCEPT_PRIMARY`、`network → ACCEPT_DEGRADED`、其余 `DROP`。

**RTK 接入后的唯一策略扩展（只在 `FixSourcePolicy` 内写，⛔ 调用方不得另写 provider 分支）**：

| 来源 | 判定条件 | 准入结论 | `degraded` | 说明 |
|---|---|---|---|---|
| RTK 有效解 | `provider="rtk"` 且 `fixType∈{4,5}` 且 hRMS 存在且非 `STALE` 且新鲜 | `ACCEPT_PRIMARY` | `false` | **与手机单点 GPS 同级、分支独立**；固定/浮点按解状态区分，均不置降级；`hRMS` 缺失 → 证据不足 `DROP` |
| 手机单点 GPS | `provider∈{gps,gnss}`（现状） | `ACCEPT_PRIMARY` | `false` | 逐位保持现状；不因 RTK 存在而改判；合流回退时作为回退目标 |
| 网络降级 | `provider="network"` 且无新鲜**任何主解**（含有效 RTK） | `ACCEPT_DEGRADED` | `true` | 仅当手机主解与 RTK 均不新鲜（含宽限超时且手机主解亦不新鲜）；**有效 RTK 在线期间 `DROP`** |
| RTK 非有效解 | `provider="rtk"` 且 `fixType∉{4,5}`（单点/差分/推算/人工/无解）或 `STALE` 或 hRMS 缺失 | **不进 RTK 主解分支** → `DROP`（`fixType=1` 若由 `RtkAdapter` 产出单点 `GeoFix`，`admit` 同样按解状态拒；见 §4.1） | — | ⛔ 不得把单点标成固定/浮点，也不得用 `gps` 名混入；`RtkState` 只显示 |
| `passive` / 未知 | 现状 | `DROP` | — | 逐位保持现状 |

**避免三类误伤（设计输入级约束）**：

1. **acc≤5m**：RTK 固定/浮点以 hRMS 作 `accuracyMeters` 进既有门，hRMS<5m 自然过线，**不新增/不另设 acc 准入门槛**；**hRMS 缺失不写 0**（0 会过 acc≤5m）——不产 GeoFix 或显式未知标记，`admit` 按证据不足拒，不算误伤，⛔ 不补值放行；单点解不以 0 冒充。
2. **降级**：RTK 帧 `degraded` 恒 `false`；手机 NETWORK 降级帧不得覆盖有效 RTK；RTK 有效在线期间不发布降级帧（NETWORK 帧 DROP）。
3. **G1**：有效 RTK 视为「有新鲜主解」→ 不触发 G1 强制刷新（G1 只服务手机主解超时路径），网络帧不顶掉 RTK；RTK 断链/`STALE` 按 §8#3=C 宽限窗口 → 超时回落手机单点，回到手机主解后 G1 恢复既有行为；⛔ 任何情况不清原点/不自动失效（R1）。

| 对接点 | 现状 | RTK 接入需满足的约束（纸面） | 状态 |
|---|---|---|---|
| **① 唯一准入入口 `FixSourcePolicy.admit`** | 只认 gps/gnss/network/passive 四类 provider 字符串 | 在**唯一判据位置**扩展 `provider="rtk"` 独立分支（§4.2）：准入请求携带解状态（固定/浮点/单点）与 hRMS 是否已知；仅 `fixType∈{4,5}` 且 hRMS 存在且新鲜非 `STALE` → `ACCEPT_PRIMARY`（`degraded=false`），与手机单点 GPS（gps/gnss）**区分但同级**；⛔ 不在调用方另写 provider 分支；⛔ 不把 RTK 改名成 `gps`；`STALE`/无新解/非有效解/hRMS 缺失不得判为有效 RTK 主解；未知来源仍 `DROP`。**provider 命名/判定写法/签名由主研发定稿** | 设计输入（Q2=B 已拍） |
| **② 新鲜度/新解语义** | `AGE_UNKNOWN` 不算新鲜；`isFreshForCoordinate` 以 30s 封顶；`NewFixGate` 按 `timeMillis` 单调性判新解 | RTK 解**优先帧内/接收机时间，无则到达时刻+帧序号/重复检测**；重复/缓存句不刷新；仍走 `NewFixGate`/`cachedSkip`、⛔ 不因 `provider=rtk` 绕过；`STALE` 后不续投最后值；`AGE_UNKNOWN` 语义不伪装成 0 | 设计输入（口径按 16:50 拍板） |
| **③ 与手机单点/网络降级/G1 的关系** | 主解超 30s 收 NETWORK 帧 → 先 G1 强制一次 GPS 刷新（3s/10s 冷却），失败才发布降级帧 | 有效 RTK 在线期间视为「有新鲜主解」：手机 NETWORK 降级帧与 G1 强制刷新**不得抢占/覆盖** RTK 流（也不触发 G1）；手机单点 GPS 不顶掉有效 RTK；RTK 断链/`STALE` → **§8#3=C**：宽限窗口（与数据龄同一常量）内等重连，超时回落手机单点并写同源提示「RTK 断连，回退手机单点低精度」；回落/恢复必写日志、不静默切源 | 设计输入（Q2=B + §8#3=C 已拍） |
| **④ 判定链零改动** | `OriginGate` 拒因顺序 `LOCATION_DISABLED→LOCATION_DEGRADED→FIX_TOO_OLD→ACCURACY`；记录制 `acc≤5m` 唯一硬上限；`ThawRenderGuard`、`NewFixGate`、`DisplayQualityGate` 既有阈值 | RTK 只经 `GeoFix.accuracyMeters = hRMS` 进入；⛔ 不改上述任何判据/阈值/顺序、**不另加 acc 门槛**；固定/浮点解 hRMS<5m 自动过线（不新增门），**hRMS 缺失不写 0**、由 `admit` 以证据不足拒、⛔ 不补值冒充；不接 RTK 时主链路行为逐位一致；断链不清原点（R1） | 设计输入 |
| **⑤ 拍照 EXIF / `CaptureMetadataProvider` 单次定位** | 拍照瞬间 `requestSingleUpdate`（3s 超时）+ `FixSourcePolicy` 判 provider/新鲜度 | v1 是否让拍照 EXIF 吃 RTK **仍未拍板**（§8 #6）；若接，必须走 `FixSourcePolicy` 同源，⛔ 不许在 `CaptureMetadataProvider` 另写一套 | 待拍板（EXIF 开口项） |
| **⑥ CSV / 状态行同源性** | 33 列契约；末两列 `origin_status`/`loc_status` 为状态栏实际渲染字符串 | **Q3=A 已拍**：不加列，只写 FieldLog `XC_Rtk`（必含 provider/fixType/hRMS/age/回退原因）；状态行常显「连接态 + 解状态 + 精度」且不冒充固定解；回退提示「RTK 断连，回退手机单点低精度」走状态行 → 自动进 `loc_status` 原文列，与 FieldLog 同源；`check_csv.py` 33 列契约继续 PASS | 设计输入（Q3=A 已拍） |

---

## 5 接口清单（主表）

> 项号 = 本稿永久引用号；括号内为**草案占位**类/方法名（以研发定稿为准，不构成实现要求）。

### 5.1 传输 / 分帧 / 解析 / 适配

| 项号 | 接口行为 | 输入输出 | 错误处理 | 验收点 | 单测类型 | 状态 |
|---|---|---|---|---|---|---|
| IF-01 | **传输抽象边界**（`RtkTransport` 占位）：只做字节流开/关/读写，不解析 | 输入：无/字节；输出：`connect(): Result`、`read(): bytes?`、`write(bytes)`、`close()` | IO 异常上抛链路层，传输层不重试、不吞 | 替换 fake transport 即可驱动全链 JVM 测试；不持有定位语义 | JVM | 设计输入 |
| IF-02 | **通道实现：经典蓝牙 SPP（Q1=B 已拍，v1 唯一通道）**：RFCOMM，UUID `00001101-0000-1000-8000-00805F9B34FB`；连接即收字节流（NMEA 定位帧 + 可能的 ASDK 帧，分层 §2.1；无握手直收**待里程碑 1 实测**；SC-01 不出 NMEA → 按 SC-05 启用握手/配置或切 A，由主研发重评） | 输入：蓝牙设备；输出：字节流 | `connect()` 阻塞放 IO 线程 + 超时/取消；取消必关 socket；失败写 `XC_Rtk` | SC-01 直收 GGA、SC-05 ASDK 帧观测；取消路径无泄漏 | 串口 | 设计输入（SC-01 待实测） |
| IF-03 | **通道实现：WiFi TCP（Q1=B 已拍：v1 不做；仅作 SC-01 证伪后备选）**：X Plus 热点 `1.1.1.1:15160`（`15158` 未验证，不纳入） | 输入：host/port；输出：字节流（`BufferedReader` 按行） | 若评审后启用：连接/读超时→失败事件；断链可检测 | v1 不验收；仅当主研发按 SC-01/SC-05 重评启用才纳入 | 串口 | 设计输入（v1 范围外·备选） |
| IF-04 | **连接超时**：单次 `connect()` 超时上限（建议 3~5s/待实测，不写死） | 输入：超时值；输出：成功/超时/取消结果 | 超时→`RETRY_WAIT`+退避；取消/超时均释放 socket | 模拟挂起 connect 在拍定超时内返回失败；无泄漏 | JVM | 待实测（数值为建议） |
| IF-05 | **通道唯一**：一次只开一条（v1 只有 SPP）；不自动切换通道；不存在第二条并存 | 输入：通道选择（手动）；输出：单链路 | 重复 `start()` 不建第二条；重连先 `close()` 再开 | 不存在两条 socket 并存/双流交错 | JVM | 设计输入 |
| IF-06 | **权限与生命周期**：目标机 Android 10；蓝牙权限（12+ `BLUETOOTH_CONNECT`，<12 旧模型）；进程内单例，`start()` 幂等；引用计数随页释放 | 输入：页面 acquire/release；输出：链路启停 | 无权限/适配器关闭→明确状态+`XC_Rtk` 日志，不崩、不弹系统错 | 重复 acquire/release 幂等；`stop()` 后不再重连 | JVM | 设计输入 |
| IF-07 | **分帧与行首分类**（`RtkFramer` 占位）：按 `\r\n` 拆行 + 跨包残句缓存（建议上限 4KB/待实测）；行首分类 `$`→NMEA 定位层、`+`/`@`→ASDK 控制层（§2.1） | 输入：任意切分 bytes；输出：完整行 + 层标记 | 残句超限→丢弃并计数；半句/空行容错；不爆内存；行首不明丢弃计数 | UT-04~07、UT-46 通过 | JVM | 设计输入 |
| IF-08 | **NMEA 校验**：`$` 与 `*` 之间逐字节 XOR，2 位大写 HEX | 输入：一行；输出：通过/失败 | 校验失败**整句丢弃并计数**，不更新最新解 | UT-01~03、UT-17 通过 | JVM | 设计输入 |
| IF-09 | **标准句头识别**：`GxGGA`（GP/GN/GL/GB/BD）；`GxGST`；`GSV/GSA/VTG/RMC` 仅识别/日志；未知句跳过 | 输入：完整行；输出：句类型枚举/跳过 | 未知/短句跳过计数、不崩 | UT-08/16 通过 | JVM | 设计输入 |
| IF-10 | **私有句可选解析** `$GNPOS` / `$GNDEV`：「有就用，缺了就退回标准 GGA/GST」；`GNPOS` 字段不足 17 丢弃不崩 | 输入：完整行；输出：`GNPOS` 聚合字段/`GNDEV` 设备信息（可选） | 字段不足/解析失败只丢该句并计数 | SC-03 回填是否白送；缺失时 SC 路径正常 | JVM + 串口 | 待实测（里程碑 1 ③） |
| IF-11 | **GGA 解析**：度分→十进制度（ddmm→deg+min/60, dddmm 同理）；S/W 取负；field6 fixType、7 卫星数、8 HDOP、9 椭球高、11 正高改正、13 差分龄期；时间字段供 IF-15 取帧内时间 | 输入：GGA 行；输出：字段对象 | 空字段/短句不崩（按无解或 hRMS 未知处理，不补 0 冒充有效） | UT-08~10、15 通过 | JVM | 设计输入 |
| IF-12 | **精度装配**：`hRMS = $GNPOS.field7 直读优先；否则 GST field6/7 合成 sqrt(σlat²+σlon²)`；GST 与 GGA 配对容差（如 ±1.5s）写死可测；两者皆无 → `hRms=未知`（不得写 0；不产 GeoFix 或显式未知，见 IF-17/18） | 输入：GGA+GST/GNPOS；输出：`hRMS`/`vRMS`/`hdop` 可空或显式未知 | 配对超容差/缺句→hRMS 未知，⛔ 不补常数、⛔ 不写 0 | UT-11/12/19/51 通过；SC-02/03 回填字段下标 | JVM | 设计输入 |
| IF-13 | **解状态透传**：`fixType` int 0~7 原样透传，不自造枚举；供 RtkState 显示与 admit 请求区分固定/浮点/单点 | 输入：GGA field6 / GNPOS field5；输出：int | 非法/缺失值当 0/无效处理，不崩 | UT-14 通过 | JVM | 设计输入 |
| IF-14 | **高程**：`Elevation = Altitude + AltitudeCorr`（GGA f9+f11 或 GNPOS f3+f4）；v1 不做杆高改正（Q5） | 输入：字段；输出：`altitudeMeters` | 缺失→null（不写 0 冒充）；改正缺失按 0 处理并记录原值 | UT-15 通过；日志保留原值可回溯 | JVM | 设计输入 |
| IF-15 | **帧时间戳（口径已拍）**：`timeMillis` **不得简单=到达时刻**；优先帧内/接收机时间（GGA/私有句时间，必要时由帧序/日期消解翻转）；无则到达时刻 + 帧序号/重复检测；`age = now − timeMillis`（时钟基一致由主研发定）；里程碑 1 实测确认 | 输入：帧内时间/到达时刻/帧序号；输出：时间戳 | 重复/回退时间戳不刷新最新解；时钟异常不造时间 | UT-18/26/49 通过；SC-06 回填 | JVM + 串口 | 设计输入（实测 SC-06） |
| IF-16 | **RtkFix 装配**（`RtkFixAssembler` 占位）：GGA 必需 + GST/GNPOS 可选 → `RtkFix` | 输入：句序列；输出：`RtkFix?` | 无 GGA→null；有 GGA 无精度句→hRMS 未知（不补 0）；不把缺失当合格 | UT-12/16/19 通过 | JVM | 设计输入 |
| IF-17 | **RtkFix → GeoFix 映射**（`RtkAdapter` 占位）：**只把 `fixType∈{4,5}` 且 hRMS 存在**的 `RtkFix` 封装为 `GeoFix`（`provider="rtk"`、`degraded=false`、`accuracyMeters=hRMS`）；`timeMillis` 按 IF-15；lat/lon/alt/speed/bearing 照映射；**不新增 `GeoFix` 字段**；解状态留 `RtkFix`/`RtkState` 并伴随准入请求（§4.1） | 输入：`RtkFix`；输出：`GeoFix?` | `fixType=1` 及其他非 4/5：不产 RTK GeoFix（或产单点但 admit 拒，实现择一）；hRMS 缺失：不产（或显式未知，admit 拒）——**⛔ 不写 0**；不抛异常 | UT-18/19/23/47/50/51 通过 | JVM | 设计输入 |
| IF-18 | **hRMS 缺失语义（口径已拍）**：**不得写 0**（0 会过 acc≤5m）；用未知/null/哨兵或直接不产 `GeoFix`，由 `admit` 按「证据不足」拒；屏显/日志写明「无精度字段」，⛔ 不得称「精度 0m」 | 输入：hRMS 未知的 RtkFix；输出：不产 GeoFix 或被 admit 拒 | 0 值不特判放行；缺失不伪装成高精度；不补常数 | UT-19/20/21/51 通过；RT-09 观察 | JVM + 真机 | 设计输入 |
| IF-19 | **`FixSourcePolicy` 唯一准入扩展**：`provider="rtk"` 独立主解分支，与手机单点 GPS 区分但同级；准入请求携带解状态（固定/浮点/单点）与 hRMS 是否已知；仅 `fixType∈{4,5}` 且 hRMS 存在且新鲜非 `STALE` → `ACCEPT_PRIMARY`(degraded=false)（§4.2） | 输入：provider 标识 + 解状态 + hRMS 已知性 + 新鲜度；输出：`Admission` | 未知来源 `DROP`；STALE/无新解/非有效解/hRMS 缺失不判有效 RTK 主解；⛔ 不把 RTK 改名成 gps | UT-35/36/48/50/51 通过；源码闸门：调用方无第二处 provider 分支 | JVM | 设计输入（Q2=B 已拍） |
| IF-20 | **新解/新鲜度兼容**：RTK 解按 IF-15 时间戳判新解；重复/缓存句不刷新；`NewFixGate`/`cachedSkip` 照常生效、⛔ 不因 `provider=rtk` 绕过；STALE 后不续投最后值 | 输入：时间戳/帧序序列；输出：是否新解 | 重复句/旧句忽略并计数（不刷屏）；cachedSkip 正常累计 | UT-26/27/38/49 通过 | JVM | 设计输入 |
| IF-21 | **有效 RTK 不被手机 NETWORK/G1 覆盖**：RTK 有效在线期间视为有新鲜主解，手机网络降级帧 DROP、不触发 G1、不被 G1 强制刷新覆盖；手机单点 GPS 不顶掉有效 RTK | 输入：并行来源帧；输出：准入结果 | 冲突时保留有效 RTK；不静默丢单点状态（日志记录） | UT-38/40/48 通过；RT-07 观察 | JVM + 真机 | 设计输入（Q2=B 已拍） |
| IF-22 | **回落策略（Q2=B 已拍）**：RTK `STALE`/断链按 §8#3=C 宽限窗口等重连，超时回落手机单点；回落/恢复必写 `XC_Rtk` 与同源提示；不把旧解当新解；不静默切源 | 输入：RTK 状态 + 单点帧；输出：当前生效来源 | 宽限/回落/恢复均写日志；超时判据可测（与数据龄同一常量，建议 3s/待实测） | UT-36/37/52 通过；RT-06 真机 | JVM + 真机 | 设计输入 |
| IF-23 | **判定链零改动约束**：不动 `OriginRecordWindow`/`DisplayQualityGate`/`ThawRenderGuard`/`ArOriginGate`/`NewFixGate` 及阈值；不接 RTK 行为逐位一致；断链不清原点（R1） | 输入：GeoFix；输出：既有判定结果 | 无新门/无默认放行；异常不污染既有流 | UT-38~41/43 通过；RT-01 真机冒烟 | JVM + 真机 | 设计输入 |
| IF-24 | **EXIF/拍照单次定位**（`CaptureMetadataProvider`）：v1 是否吃 RTK 未拍板；若接必须走 `FixSourcePolicy` 同源 | 输入：拍照时刻定位；输出：EXIF 坐标/解龄 | 未拍板前不改；不得另写 provider 判定 | 开口项，评审后另列 | JVM + 真机 | 待拍板（EXIF 开口项） |

### 5.1a ASDK 控制层（IF-34~35；分层见 §2.1，定位解不由本层产出）

| 项号 | 接口行为 | 输入输出 | 错误处理 | 验收点 | 单测类型 | 状态 |
|---|---|---|---|---|---|---|
| IF-34 | **ASDK 控制帧解析**（`RtkAsdkParser` 占位）：识别 `<+\|@>` 起始帧；CRC16-CCITT-QX（poly `0x1021`/init `0x1D0F`/MSB first/范围起始符~`*` 前/4 位大写 HEX）；按 KEY 分发指令/响应（`@KEY,OK,<data>`、`ERROR`）；只产状态/配置事件，**不产 `GeoFix`、不进 `admit`** | 输入：完整行；输出：`AsdkEvent`（KEY/动作/参数/OK-ERROR） | CRC 错/未知 KEY/`ERROR`/残帧→丢帧计数+写 `XC_Rtk`；不影响 NMEA 解析与最新解 | UT-44~46 通过；SC-05 回填实际帧 | JVM（+串口观测） | 设计输入（SC-05 待实测） |
| IF-35 | **ASDK 握手与 NMEA 输出配置（可选）**：按 D1 实测时序 `WIFI.AUTH`→`AUTH.HELLO`→`AUTH.CHALLENGE`→10s 稳态轮询；`+get,GNSS.NMEA` 读语句频率 schema（如 `{"GGA":"1000",…}`⇒1Hz），按需 `+set` 配置；是否握手/轮询取舍由主研发按 SC-01/SC-05 定稿 | 输入：设备 SN/时间戳/通道；输出：握手结果/频率配置/状态轮询 | 握手失败按连接失败处理；控制层失败不阻塞已可用的 NMEA 直收；⛔ 不引入私有 SDK/签名库替代 | SC-05 回填；UT-46 通过（控制帧不串层） | 串口 + JVM | 设计输入（SC-05 待实测） |

### 5.2 状态机 / 重连 / 日志 / 界面入口 / 合流

| 项号 | 接口行为 | 输入输出 | 错误处理 | 验收点 | 单测类型 | 状态 |
|---|---|---|---|---|---|---|
| IF-25 | **状态机**（`RtkLinkManager`/`RtkStateMachine` 占位）：`DISCONNECTED/CONNECTING/CONNECTED/HAS_FIX/STALE/RETRY_WAIT` 迁移按 §3.1 | 输入：连接事件/GGA/时间；输出：`StateFlow<RtkState>` | 非法迁移忽略并记日志；状态只降不假升 | UT-24~27 通过 | JVM | 设计输入 |
| IF-26 | **数据龄超时 → STALE**（阈值建议 3s/待实测，不写死）：只标记，不伪造值、不补 0；新定位帧到恢复 | 输入：时间；输出：STALE/恢复 | 超时只写一次变化日志（不刷屏）；不产生 GeoFix | UT-26/27 通过 | JVM | 待实测（数值为建议） |
| IF-27 | **重连退避**：建议 1→2→5→10s 封顶（不写死，待实测/研发定稿），成功清零；失败写 `XC_Rtk` | 输入：失败次数/时间；输出：下次重连时刻 | 不忙等/不无限快速重试；`stop()` 后不再重试 | UT-28/31 通过 | JVM | 待实测（数值为建议） |
| IF-28 | **重连清态**：清 framer 缓冲/半句、重置 `fixType`；旧连接回调不串新连接 | 输入：重连事件；输出：干净会话 | 旧会话迟到帧丢弃（世代号/会话标识） | UT-29/34 通过 | JVM | 设计输入 |
| IF-29 | **事件日志 `XC_Rtk`**：连接成功/失败、断链、重连、首句、解状态变化、精度缺失、STALE、回落/恢复；与 FieldLog 同源；**Q3=A：必含 provider/fixType/hRMS/age/回退原因** | 输入：事件；输出：logcat+FieldLog 行 | 写日志失败不影响主流程；关键行遵守 §3.13 双写 | UT-42/53 源码闸门通过；RT-08 真机拔线核对 | JVM + 真机 | 设计输入（Q3=A 已拍） |
| IF-30 | **相机页/地图页状态条（专业版）**：只读显示「连接态 + 解状态 + 精度」；灰态不冒充固定解；`STALE` 追加「…s 未更新」；无精度写「无精度字段」；回落提示见 IF-37 | 输入：RtkState；输出：状态行字符串（与 CSV `loc_status` 原文同源） | 无数据/断开时文案不冒充有解 | 文案映射单测（fixType→文字）；RT-03/09 真机 | JVM + 真机 | 设计输入（Q7=A 已拍） |
| IF-31 | **入口/触发（Q7=A 已拍）**：设置页手动「RTK 接入」开关 + 通道/地址/端口；v1 不做自动发现/常驻预置 | 输入：用户配置；输出：启停链路 | 配错/未配对→明确提示+日志；不崩溃 | 设置页可启停；重启后配置保持 | 真机 | 设计输入 |
| IF-32 | **CSV 列（Q3=A 已拍）**：不加列，只写 FieldLog `XC_Rtk`（必含 provider/fixType/hRMS/age/回退原因）；CSV 33 列契约不动 | 输入：帧字段；输出：仅 FieldLog | 若未来改加列须同批改 `acceptance_protocol.md`/`check_csv.py`/分析脚本/单测，⛔ 不可只改一处；v1 不做 | `check_csv.py` 33 列仍 PASS；UT-53 | JVM + 真机 | 设计输入 |
| IF-33 | **不假设频率**：流式消费、任意句频；GGA 频率仅作实测回填项 | 输入：任意间隔句流；输出：逐帧处理 | 稀疏/突发句流不崩；长间隔按数据龄规则走 STALE | UT-26 通过；SC-04 回填 | JVM + 串口 | 设计输入（频率=待实测） |
| IF-36 | **合流器（Q2=B 已拍）**：只做「RTK 优先 / 手机 GPS 回退」；准入唯一走 `FixSourcePolicy.admit`（含 RTK 解状态参数），⛔ 不另写 provider 分支、不另设门槛/阈值；有效 RTK 在线时手机 NETWORK 帧 DROP、不触发/不被 G1 覆盖；输出当前生效 `GeoFix` 与来源标识 | 输入：RTK 流 + 手机位置流；输出：`StateFlow<GeoFix?>`（+来源） | 冲突/切换必写日志；不静默丢帧；回落规则委托 §8#3=C（IF-37） | UT-36/37/48/52 通过；源码闸门：合流器无第二套准入分支 | JVM | 设计输入 |
| IF-37 | **断连回退 C（§8#3=C 已拍）**：RTK 断链/`STALE` 后宽限窗口（**与 RTK 数据龄同一常量**，建议 3s/待实测）内不回落、等重连；超时回落手机单点；**屏显 + FieldLog + CSV 同源**「RTK 断连，回退手机单点低精度」；恢复切回亦同源留痕；AR 按既有跳变守卫/冻结规则；不静默切源、不清原点（R1） | 输入：RtkState + 时间 + 手机单点帧；输出：回退状态/提示串 | 宽限超时前不回落；手机单点亦不新鲜走既有 G1→NETWORK 链；提示不刷屏（状态变化才写） | UT-52/37 通过；RT-06 真机；CSV `loc_status` 可见同句 | JVM + 真机 | 设计输入 |
| IF-38 | **`XC_Rtk` 字段契约（Q3=A 已拍）**：FieldLog 行必含 `provider`、`fixType`、`hRMS`（缺失写「无精度字段/未知」，⛔ 不写 0）、`age`、`回退原因`（仅回落/恢复事件必填，非回落事件可写 `-`）；与屏显同源 | 输入：解状态/精度/解龄/回退事件；输出：`XC_Rtk` 行 | 缺字段按「未知」如实写，不补 0/默认合格值 | UT-53 通过；RT-08 拔线后 FieldLog 可读 | JVM + 真机 | 设计输入 |
| IF-39 | **帧序号/重复检测与时间戳协同**：按 IF-15 维护帧序与重复判定；重复/回退时间戳不刷新最新解、不产新 `GeoFix`；`NewFixGate`/`cachedSkip` 仍照常过、⛔ 不因 `provider=rtk` 绕过 | 输入：帧序/时间戳；输出：新解/重复判定 | 重复帧计数不刷屏；时钟回拨按重复/缓存处理 | UT-49 通过 | JVM | 设计输入 |

---

## 6 单测用例表（不写实现）

> 用例号即永久引用号；期望列只写**可判定结论**，不写实现步骤。`状态` 三值同前。

### 6.1 JVM 单测（离线可跑，必须先有）

| 用例号 | 项号 | 用例名 | 前置 / 输入 | 期望（验收点） | 类型 | 状态 |
|---|---|---|---|---|---|---|
| UT-01 | IF-08 | 校验和通过 | 合法 GGA 句（手工样例） | 校验通过，解析出入字段 | JVM | 设计输入 |
| UT-02 | IF-08 | 校验和错 1 字符 | 同上改 1 字符 | 整句丢弃 + 丢弃计数 +1；不更新最新解 | JVM | 设计输入 |
| UT-03 | IF-08 | 缺 `*`/超长/空行 | 畸形行 | 不抛异常；丢句计数；后续合法句正常 | JVM | 设计输入 |
| UT-04 | IF-07 | 拆包残句拼接 | 一行拆成两次 `feed()` | 拼出完整一行后在第二次产出 | JVM | 设计输入 |
| UT-05 | IF-07 | 一次多句 | 一个 buffer 含多行（`\r\n`/`\n`） | 按顺序全部产出，不吞行 | JVM | 设计输入 |
| UT-06 | IF-07 | 残句缓存有界 | 连续投喂无换行垃圾 > 上限 | 超限丢弃并计数，内存不无限增长 | JVM | 设计输入 |
| UT-07 | IF-07 | 混合分隔/半行尾 | `\r\n` 与 `\n` 混用、末尾无换行 | 行切分正确；尾残句不丢错拼 | JVM | 设计输入 |
| UT-08 | IF-09/11 | 多星座 GGA 全识别 | `GPGGA/GNGGA/GLGGA/GBGGA/BDGGA` | 全部识别并解析 | JVM | 设计输入 |
| UT-09 | IF-11 | 度分换算与半球 | 北纬/南纬、东经/西经样例 | 十进制度数值正确，S/W 取负 | JVM | 设计输入 |
| UT-10 | IF-11 | 空字段/短句不崩 | 字段缺失/截断 GGA | 不抛异常；按无效/缺精度处理，不补 0 到合格侧 | JVM | 设计输入 |
| UT-11 | IF-12 | GST 合成 hRMS | 含 σlat/σlon 的 GST | `hRMS = sqrt(σlat²+σlon²)` 误差在浮点精度内 | JVM | 设计输入 |
| UT-12 | IF-12 | GNPOS 优先于 GST | 同刻两者皆有 | hRMS 取 `$GNPOS` field7 直读；GST 不覆盖 | JVM | 设计输入 |
| UT-13 | IF-10 | 私有句缺失/字段不足 | 无 GNPOS；或字段 <17 的 GNPOS | 标准 GGA/GST 路径正常；坏句丢弃不崩 | JVM | 设计输入 |
| UT-14 | IF-13 | fixType 原样透传 | fixType 0~7 各一例 | 输出与输入一致（不映射漂移、不自造枚举） | JVM | 设计输入 |
| UT-15 | IF-14 | 高程合成 | 样例 GGA f9/f11（或 GNPOS f3/f4） | Elevation = Altitude + AltitudeCorr；缺失→null | JVM | 设计输入 |
| UT-16 | IF-09/16 | 无关/未处理句跳过 | RMC/GSV/GSA 行、未知句头 | 不产出 RtkFix、不崩、计数 | JVM | 设计输入 |
| UT-17 | IF-08 | 校验失败不污染最新解 | 先一帧好解，后一帧坏校验 | 最新解保持前一帧；丢弃计数增 | JVM | 设计输入 |
| UT-18 | IF-17 | GeoFix 字段逐一对齐 | 一份完整 RtkFix（fixType=4/5 且 hRMS 存在） | lat/lon/alt/acc/speed/bearing/time/provider 全部按映射落位；`provider="rtk"`、`degraded=false` | JVM | 设计输入 |
| UT-19 | IF-12/16/17/18 | hRMS 缺失不写 0 | GGA 有解、无 GST/GNPOS | 不产出 `accuracyMeters=0` 的 GeoFix；hRMS 记为未知/不产 GeoFix；不抛、不补常数 | JVM | 设计输入 |
| UT-20 | IF-18 | 缺失精度不得进记录制 | 构造 hRMS 缺失的 RTK 解，并对照 `accuracyMeters=0` 的帧喂既有门 | 缺失解被 `admit` 以证据不足拒、不进 `OriginRecordWindow`；断言既有门对 acc=0 会过 acc≤5m（证明为何不能写 0） | JVM | 设计输入 |
| UT-21 | IF-17/23 | 固定解精度自动过记录制上限 | hRMS=0.02m 的 `fixType=4` GeoFix | 满足 `acc≤5m`（既有判定原样，不新增门）；低精度标识按 acc 口径判 | JVM | 设计输入 |
| UT-22 | IF-17/29 | 来源标识同源 | RtkFix→GeoFix | `provider`/来源字段可供屏显/日志/判定同源读取（不丢、不改写） | JVM | 设计输入 |
| UT-23 | IF-17 | GeoFix 结构不变 | 源码/结构断言 | 未新增 RTK 专属字段到 `GeoFix`（含不新增 fixType）；既有字段语义不变 | JVM | 设计输入 |
| UT-24 | IF-25 | 连接成功迁移 | fake transport 连上 | `CONNECTING→CONNECTED` | JVM | 设计输入 |
| UT-25 | IF-25 | 解状态驱动迁移 | GGA fixType 4/5 与 0/1/2/6/7（hRMS 存在/缺失各一） | 4/5 且 hRMS 存在→`HAS_FIX`；其余或 hRMS 缺失→`CONNECTED` | JVM | 设计输入 |
| UT-26 | IF-26 | 数据龄超阈值 → STALE（建议 3s/待实测） | fake clock 推进超过拍定阈值（建议 3s） | 进入 `STALE`；不产新 GeoFix；不补值 | JVM | 待实测（数值为建议） |
| UT-27 | IF-26 | 新句恢复 | STALE 后投新 GGA（4/5 且 hRMS 存在） | 回到 `HAS_FIX`/`CONNECTED`（按 fixType） | JVM | 设计输入 |
| UT-28 | IF-27 | 退避序列（按拍定序列，建议 1/2/5/10s 封顶） | 连续失败 5 次 | 间隔按拍定序列与封顶（建议 1/2/5/10/10s）；成功清零 | JVM | 待实测（数值为建议） |
| UT-29 | IF-28 | 重连清残句/清旧解 | 半句残留 + 重连 | 新会话不受旧半句/旧 fixType 污染 | JVM | 设计输入 |
| UT-30 | IF-05/06 | `start()` 幂等 | 连续两次 `start()` | 只建一条连接（fake 计数=1） | JVM | 设计输入 |
| UT-31 | IF-06/27 | `stop()` 停止重连 | 处于 `RETRY_WAIT` 调 `stop()` | 不再发起连接；状态 `DISCONNECTED` | JVM | 设计输入 |
| UT-32 | IF-04/06 | 超时/取消释放 | 挂起 connect 后超时或取消 | 返回失败；底层连接关闭；无泄漏计数 | JVM | 设计输入 |
| UT-33 | IF-06 | 无权限/适配器关闭 | 权限拒/蓝牙关 | 明确状态 + 日志；不崩、不重试刷屏 | JVM | 设计输入 |
| UT-34 | IF-28 | 旧连接回调隔离 | 旧会话迟到帧在新会话后到达 | 不更新新会话状态/最新解 | JVM | 设计输入 |
| UT-35 | IF-19 | 现有准入口径回归 | `FixSourcePolicy.admit` 既有用例集 | gps/gnss→主解；network 仅无新鲜主解→降级；passive/未知→DROP（逐位一致） | JVM | 设计输入 |
| UT-36 | IF-19/22/36 | RTK 新解优先（Q2=B 已拍） | RTK HAS_FIX + hRMS 存在 + 到达−上次已用<阈值（建议 3s/待实测） | 选用 RTK；来源标记正确；合流器调用 `admit` 而非自判 | JVM | 设计输入 |
| UT-37 | IF-22/37 | 超时回落并写同源提示 | RTK STALE/断链超宽限 + 手机单点帧 | 回落单点；屏显/FieldLog/CSV 同句「RTK 断连，回退手机单点低精度」；恢复后切回并留痕 | JVM | 设计输入 |
| UT-38 | IF-20 | 重复/缓存句不产生新解 | 重复投同刻 GGA/GST | 不刷新最新解时间戳；不顶掉有效 RTK | JVM | 设计输入 |
| UT-39 | IF-23 | 无 RTK 回归闸门 | 全量既有单测 + 新模块关闭 | 既有单测零新增失败；主链路行为一致 | JVM | 设计输入 |
| UT-40 | IF-21/23 | 降级帧不进判定并 不覆盖 RTK | NETWORK 降级帧与有效 RTK 并存 | 降级帧不进 AR 估计器/NewFixGate/OriginRecordWindow/OriginSampler/原点判定；不覆盖 RTK | JVM | 设计输入 |
| UT-41 | IF-23 | 断链不清原点 | 已设原点 + RTK 断链/STALE | 原点保留、不自动失效/清除（R1） | JVM | 设计输入 |
| UT-42 | IF-29 | `XC_Rtk` 关键行双写 | 模拟 logcat 写失败 | FieldLog 仍有 `XC_Rtk` 关键行；不抛异常（§3.13） | JVM | 设计输入 |
| UT-43 | IF-23 | 判定链源码闸门 | 源码扫描 | `OriginRecordWindow/DisplayQualityGate/ThawRenderGuard/ArOriginGate/NewFixGate` 未新增 RTK 分支/阈值（或经评审的例外白名单） | JVM | 设计输入 |
| UT-44 | IF-34 | ASDK 帧 CRC/字段解析 | 实测样例 `+get,DEV.STATUS*7C1E`、`@KEY,OK,<数据>*<CRC>`（CRC16-CCITT-QX：poly 0x1021/init 0x1D0F） | 通过校验并解析动作/KEY/参数；响应 OK/ERROR 分流正确 | JVM | 设计输入 |
| UT-45 | IF-34 | 控制层坏帧不伤定位层 | 先一帧好 GGA，再投 CRC 错 ASDK 帧 / 未知 KEY / `@…,ERROR` | 坏帧丢弃计数并写事件；最新 RtkFix/GeoFix 保持；后续 NMEA 仍正常 | JVM | 设计输入 |
| UT-46 | IF-07/34/35 | 行首分类不串层 | 同一字节流混入 `$GNGGA…`、`+get,…*CRC`、`@…,OK,…*CRC`、跨包残句 | `$` 行只进 NMEA 层、`+`/`@` 行只进 ASDK 层；ASDK 帧不产 GeoFix、不进 admit；残句按层正确拼接 | JVM | 设计输入 |
| UT-47 | IF-17 | GeoFix 契约：RTK 三态（口径澄清版） | 固定(4)/浮点(5)/单点(1) 三份 RtkFix（hRMS 均存在） | 固定/浮点→provider="rtk"、degraded=false、acc=hRMS；单点(1)不产 RTK GeoFix（或产单点但 `admit` 拒）；解状态不由 GeoFix 新增字段承载 | JVM | 设计输入 |
| UT-48 | IF-19/21/36 | admit 分流与防误伤 | RTK 有效解、手机单点 `gps`、NETWORK 帧、RTK STALE/单点并存 | RTK 与手机单点各自 `ACCEPT_PRIMARY`（provider 不混）；有效 RTK 在线时 NETWORK 帧 `DROP`、不触发 G1/不覆盖；RTK 单点/STALE 不进 RTK 主解分支；手机单点不顶掉有效 RTK | JVM | 设计输入 |
| UT-49 | IF-15/20/39 | 时间戳与重复检测不绕过 NewFixGate | 帧内时间递增/重复/缺失三组样例；fake `NewFixGate` | 帧内时间优先；重复/回退时间戳被 `NewFixGate` 判缓存并 `cachedSkip++`，不产新 `GeoFix`；缺时间走到达时刻+帧序；`provider=rtk` 不跳过 gate | JVM | 设计输入 |
| UT-50 | IF-13/17/19 | fixType 4/5/1 在 admit 的区分 | 4/5/1 三维（含 1 若产出单点 GeoFix） | 准入请求能区分固定/浮点/单点；仅 4/5 且 hRMS 存在 → `ACCEPT_PRIMARY`；1/2/6/7 → 拒；`RtkState` 仅显示不改判定 | JVM | 设计输入 |
| UT-51 | IF-12/17/18/19 | hRMS 缺失：不写 0、admit 拒 | hRMS 缺失的 fixType=4 RtkFix | 不产生 `accuracyMeters=0` 的 GeoFix（或产出则带显式未知且 `admit` 拒）；不进入既有 `acc≤5m` 门；⛔ 不补常数 | JVM | 设计输入 |
| UT-52 | IF-22/36/37 | 断连回退 C：宽限窗口 + 同源提示 + 不静默 | fake clock 推进：断链后窗口内、超窗口、恢复；同时观察屏显串/FieldLog/CSV 列映射 | 窗口内不回落、继续等重连；超时回落手机单点并输出同句「RTK 断连，回退手机单点低精度」至屏显/FieldLog/CSV `loc_status` 同源；宽限阈值与数据龄同一常量（单测钉关系不钉秒数）；AR 跳变守卫/冻结按既有规则、不清原点 | JVM | 设计输入 |
| UT-53 | IF-29/32/38 | Q3=A：FieldLog 字段齐全 + CSV 33 列不动 | 连接/解变化/精度缺失/回落四类事件 | `XC_Rtk` 行含 provider/fixType/hRMS（缺失写未知不写 0）/age/回退原因；CSV 列数仍 33（`check_csv.py` 契约不变） | JVM | 设计输入 |

### 6.2 串口（里程碑 1，X Plus 直连自验）

| 用例号 | 项号 | 用例名 | 前置 / 输入 | 期望（验收点） | 类型 | 状态 |
|---|---|---|---|---|---|---|
| SC-01 | IF-02 | SPP 零配置直出 GGA（是/否） | X Plus + 安卓机/手簿串口直连（既有设备，不抓包） | 记「是/否」；**否 → 按 SC-05 启用 ASDK 握手/配置或切 A（WiFi TCP），由主研发重评**（Q1=B 已拍） | 串口 | 待实测 |
| SC-02 | IF-12/13 | fixType 固定=4 / 浮点=5 实测 | 开阔处、有固定解条件 | 实测 GGA field6 值=4（固定）/5（浮点） | 串口 | 待实测 |
| SC-03 | IF-10/12 | `$GNPOS`/`$GNDEV` 是否白送 | 同一串口流静置观察 | 记「有/无」+ 字段数 + 输出周期；无则退回标准 GGA/GST | 串口 | 待实测 |
| SC-04 | IF-15/33 | GGA 实测频率 | 连续收句 ≥60s | 记录实测频率/间隔分布（不假设 1Hz） | 串口 | 待实测 |
| SC-05 | IF-34/35 | ASDK 帧/握手/NMEA 输出配置实测 | 串口助手/安卓直连 X Plus，观察原始字节流 | 记「是否出现 `+`/`@` 帧；裸连是否直出 NMEA；若需握手记录 `WIFI.AUTH`→`AUTH.HELLO`→`AUTH.CHALLENGE` 实际时序；`+get,GNSS.NMEA` 实际 schema/频率；其余仅记录不实现」 | 串口 | 待实测 |
| SC-06 | IF-15/39 | 帧内/接收机时间与重复检测实测 | 串口连续收句 ≥60s（含静置/暂停输出/恢复） | 记录帧内时间字段是否有/单调性/整日翻转与手机时钟基准差；重复句可被帧序/时间识别；无时间字段时到达时刻+帧序方案可行；结论回填 IF-15 | 串口 | 待实测 |

### 6.3 真机（手机 + X Plus，里程碑 1 之后）

| 用例号 | 项号 | 用例名 | 前置 / 输入 | 期望（验收点） | 类型 | 状态 |
|---|---|---|---|---|---|---|
| RT-01 | IF-23 | 不接 RTK 主链路回归 | 不启用 RTK 冒烟 | 与现包行为逐项一致；既有逻辑零新增失败 | 真机 | 待实测 |
| RT-02 | IF-02/25 | 连通性 | 按 Q1=B（SPP）连 X Plus | `XC_Rtk` 连接成功行；1 分钟内无断链（或断链有重连记录） | 真机 | 待实测 |
| RT-03 | IF-25/30 | 解状态显示 | 室外开阔/遮挡变化 | 固定解 `fixType=4` 可见；降级/浮点同步变化；灰态不冒充固定解 | 真机 | 待实测 |
| RT-04 | IF-17 | 精度入链 | 固定解期间 | `accuracy` 与 hRMS 量级一致（cm 级）；记录制 `acc≤5m` 可记；低精度标识按 acc 实际判 | 真机 | 待实测 |
| RT-05 | IF-27/28 | 断链重连 | 拔电/出范围再回来 | 3~10s 内自动重连；不重复建第二条连接；不把旧解当新解 | 真机 | 待实测 |
| RT-06 | IF-22/37 | 断连回退 C | RTK 断链/STALE（宽限窗口内与超时两段） | 窗口内不回落；超时回落手机单点，屏显/FieldLog/CSV 同句「RTK 断连，回退手机单点低精度」；重连后切回并留痕；无冻结缓存解当新解；原点不清 | 真机 | 待实测 |
| RT-07 | IF-21/23 | 原点安全与不覆盖 | 已设原点 + 断链/网络降级帧 | 原点不被清/不自动失效；有效 RTK 不被网络降级帧覆盖 | 真机 | 待实测 |
| RT-08 | IF-29/38 | 日志/FieldLog 同源 | 录屏+FieldLog 同段 | `XC_Rtk` 事件齐全且含 provider/fixType/hRMS/age/回退原因；拔线后 FieldLog 仍可取证 | 真机 | 待实测 |
| RT-09 | IF-18/30 | 精度缺失语义 | GGA 有解但无 GST/GNPOS | 不产 `accuracy=0` 的 RTK 主解；被 `admit` 拒；屏显/日志注明「无精度字段」，不称精度 0m | 真机 | 待实测 |

---

## 7 已拍板项（Q1 / Q2 / Q3 / Q7 + §8#3 —— 12-18 16:50，decisions R54）

> 下表 **均已拍板**，不再列选项；落地影响与关联项照录。仍开口项见 §8。

| 项 | 拍板结论 | 落地口径（接口/单测/验收影响） | 关联项号 |
|---|---|---|---|
| **Q1** 通道 | **B 经典蓝牙 SPP** | v1 只做 SPP（IF-02）；WiFi TCP（IF-03）v1 不做、只留 SC-01 证伪后备选；**v1 不做 C 双通道**（IF-05 通道唯一）；SC-01 裸连不出 NMEA → 按 SC-05 启用 ASDK 握手/配置或切 A，由主研发重评；权限/生命周期按 IF-06 | IF-02/03/05/06/34/35、SC-01/SC-05、RT-02 |
| **Q2** 接入形态 | **B 并行第二流 + 合流** | 合流器 IF-36 只做「RTK 优先 / 手机 GPS 回退」，准入唯一 `FixSourcePolicy.admit`（IF-19/§4.2）；有效 RTK 在线时 NETWORK 帧 DROP、不触发/不被 G1 覆盖（IF-21）；回退按 §8#3=C（IF-37）；合流判据阈值建议/待实测（UT-36）；UT-37/48/52、RT-06 | IF-19/21/22/36/37、UT-36/37/48/52、RT-06 |
| **Q3** CSV | **A 不加列** | CSV 33 列契约不动（`check_csv.py` 继续 PASS）；只写 FieldLog `XC_Rtk`，**必含 provider / fixType / hRMS / age / 回退原因**（IF-29/38）；回退提示走状态行 → 进 `loc_status` 原文列（同源、不加列）；UT-42/53、RT-08 | IF-29/32/38、UT-42/53、RT-08 |
| **Q7** 入口 | **A 设置页手动** | 设置页「RTK 接入」开关 + 通道/地址/端口（IF-31）；v1 不做自动发现/常驻预置；相机页/地图页状态条只读显示（IF-30）；UT/RT-03；专业版 UI 见 `docs/专业版授权与RTK入口_草案.md` | IF-30/31、RT-03 |
| **§8#3** 断连回退 | **C 宽限窗口** | 断链/`STALE` 后宽限窗口先等重连，**超时才回落**手机单点；**宽限初值 = RTK 数据龄同一常量**（当前建议 3s / 待实测；⛔ 不另立第二常量）；超时回落 **屏显 + FieldLog + CSV 同源**「RTK 断连，回退手机单点低精度」；AR 按既有跳变守卫/冻结规则；**不得静默切源**；⛔ 不清原点（R1）；手机单点亦不新鲜则走既有 G1→NETWORK 链（IF-37、UT-52、RT-06） | IF-21/22/36/37、UT-37/52、RT-06 |

> 本节所有阈值（STALE 3s / 宽限 3s / 退避 1-2-5-10s / connect 3~5s / 合流 3s）仍为**建议/待实测，不写死**；拍板只定方向，数值由里程碑 1 与真机趟回填、主研发定稿。
> 其余 Q4（精度入链用 hRMS 实际值）、Q5（v1 不做杆高）、Q6（直用 + 记录声明）、Q8（`$GNPOS` 有就用）见 `docs/V2-RTK_Q1-Q8_拍板建议表.md`，不属本次最小拍板集、不阻塞本清单。
> 里程碑 1 六项（SC-01~06）在回填前，「SPP 无握手直收」「`$GNPOS` 白送」「是否需 ASDK 握手」「帧内时间可用性」均为待实测推断。

---

## 8 开口项清单（已销号 / 仍开口）

> 12-18 R54：Q1/Q2/Q3/Q7 与 §8#3 已拍，对应开口项**销号**；以下保留完整条目并逐条标状态，便于审计。仍开口项**不填默认值**。

1. **【已销号 12-18 R54】Q1 / Q2 / Q3 / Q7** —— 已拍为 B / B / A / A，见 §7 与拍板速查。相关接口行状态已从 `待拍板` 改为 `设计输入`。
2. **【仍开口 · 待实测】里程碑 1 六项（SC-01~06）**：SPP 直收 GGA、fixType 4/5、`$GNPOS`/`$GNDEV` 白送、GGA 频率、ASDK 帧/握手/NMEA 配置、帧内/接收机时间与重复检测；未回填前 Q1=B 的「SC-01 否 → 按 SC-05 启用握手/配置或切 A」与 IF-15 时间戳实现细节均为待实测推断。
3. **【已销号 12-18 R54】RTK 断连回退顺序** —— 拍板 **C 宽限窗口**（宽限初值与 RTK 数据龄同一常量，建议 3s/待实测；超时回落手机单点；屏显+FieldLog+CSV 同源「RTK 断连，回退手机单点低精度」；AR 按跳变守卫/冻结规则；不得静默切源）。落 IF-37/UT-52/RT-06。
4. **【仍开口 · 研发定稿】有效 RTK 与手机 NETWORK 降级帧 / G1 交互细则**（IF-21/IF-36）：设计输入已定为「有效 RTK 视为有新鲜主解，不被 NETWORK 降级帧/G1 覆盖、不触发 G1」；具体实现方式由主研发定稿。
5. **【已销号 12-18 R54】RTK 非有效解（单点/差分/推算/人工）处置** —— 口径已拍清：`RtkAdapter` 只把 `fixType∈{4,5}` 封装为 `provider="rtk"` 的 GeoFix；`fixType=1` 不产 GeoFix 或产单点但 `admit` 拒（实现择一，主研发定稿）；`admit` 必须区分固定/浮点/单点并拒非 4/5；`RtkState` 只显示。落 IF-17/IF-19/UT-47/UT-50。
6. **【仍开口 · 待拍板】EXIF / 拍照一次性定位是否接入 RTK**（IF-24）：不在本次拍板集，需主研发评审后再定；约束：若接必须走 `FixSourcePolicy` 同源，⛔ 不另写 provider 判定。
7. **【仍开口 · 文案待定稿】精度缺失的屏显/日志文案**（IF-18/IF-30）：口径已定「hRMS 缺失不得写 0；不产 GeoFix 或显式未知；admit 按证据不足拒」；文案「有解但无精度字段」待定稿，⛔ 不得称「精度 0m」。
8. **【仍开口 · 主研发定稿】ASDK 协议层细节边界**：只定「ASDK 指令帧 + NMEA 定位帧都进 Framer/Parser、分层解析、定位解只由 NMEA 出」；**握手是否启用 / `AUTH.CHALLENGE` 签名算法是否实现 / 10s 轮询指令取舍 / `WIFI.AUTH` 与 SN 处理 / `GNSS.NMEA` 是否写配置**由主研发按 SC-01/SC-05 定；本稿不重新抓包、不反编参考包、不引入私有 SDK。
9. **【仍开口 · 范围外】v1 之外**：UDP/组网/多设备并发、坐标系转换库、天线高改正、常驻预置、自动发现、CSV 加列、双通道——均为 v1 之外或已拍不做，本稿不展开。
10. **【评审标注 · 已更新】交主研发纸面评审**：**设计输入已拍（Q1/Q2/Q3/Q7 + §8#3），编码归主研发，不得自行落码**；评审结论以研发定稿为准（R35）。

---

## 附录 A 参考项目（只作纸面参考，不新抓包、不替研发定协议）

> 用户 12-18 指定参考 `D:\work\ttcj`、`D:\work\林地通`（截图=林地通工具面板）；**12-18 晚 R56 三项目只读调研**补齐 `D:\work\SurveyOnUCMap`，逐项证据/判定/待拍项见 `docs/RTK_三项目借鉴调研.md`（本节只留摘要，不占接口/用例号）。仅作**界面形态/连接流程/状态机/权限流程**参考，不采用其私有实现；**不推翻已拍 Q1=B/Q2=B/Q3=A/Q7=A/§8#3=C 与 timeMillis、hRMS 两处口径**。

| 参考 | 可借鉴（纸面） | 不采 / 边界 |
|---|---|---|
| `D:\work\林地通`（4.3.40，ReArk 分析） | **RTK 连接页形态**：`RTK型号：请选择RTK设备 [更换]` + `已连接设备：` + 蓝牙「扫描 / 连接 / 断开 / 已配对设备 / 可用设备」；型号预置列表（海星达 iRTK10、中海达 RTK-V300、合众思壮 G970II Pro/G950III/G960 林业版、千寻 Xmini、北斗定位棒、北斗星探-H11Pro、Lite-RTK）→ 对应远期形态（v1 按 Q7=A 不做）；证据：`ldt_build/out/v4_evidence/v41_r5_rtk_page.png`、`v41_r5_rtk_models.png`，layout `activity_rtk_connect.xml` / `fragment_bluetooth_rtk_connect.xml` / `fragment_qx_rtk_connect.xml` / `gps_rtk_statistic_panel.xml`（状态面板字段：经度/纬度/状态/坐标系/卫星数/时间/误差） | ⛔ 不采用 `libqxrtk_hal.so` 与私有实现；⛔ 不照搬其多型号私有协议；⛔ 不反编、不抓包 |
| `D:\work\ttcj`（通图采集 v1.62，反编译源码） | 连接流程参考：`lkmap.ZRoadMap.Cors`（`CorsService` 等）——CORS/RTK 作为独立连接服务与界面入口的组织方式；地图页「工具」面板形态（测量/定位/导航/轨迹/设置/… 分组）作为 UI 收纳旁支参考；**12-18 R56 补**：连接重试/失败文案（`ZRoadMap/c/c.java`「正在尝试(第 N 次)连接」「经过多次尝试，蓝牙连接失败，请重新扫描蓝牙设备后重试」）、状态文案（`GPS/a.java p()`「单点解/差分解/基站差分/固定解/浮点解/WAAS/未知」）；⚠️ 其 BLE 扫描（`getBluetoothLeScanner().startScan`）不采（Q1=B 是经典 SPP）；5s 超时发假 GGA（`GPS/h.java`）为反例 | ⛔ 不采用其授权/补丁/私有代码；⛔ 不把它当协议依据（协议以 D1 四件套为准）；⛔ v1 不采 CORS/NTRIP |
| `D:\work\SurveyOnUCMap`（6.4.4，反编译源码；**12-18 R56 新增**） | **可参考 UI**：`com/mijia/rtkdemo/bluetooth/DeviceListDialogFragment.java`（「请选择连接设备:」+ 空态「没有搜索到蓝牙设备」）；**可参考状态机**：`com/beidou/BDServer/ui/connect/ConnectSetting.java`（连接参数枚举 + SharedPreferences、`emLastCnnDev` 记住上次设备、`emAutoCnn` 自动重连开关）、`DiffConnectManager.java`（重连计时器 + 状态枚举）；**可参考权限流程**：`MainActivity.java` 约 371-372 行 `bI={BLUETOOTH_SCAN, BLUETOOTH_CONNECT}` + `requestPermissions(bI, 99)`（约 8471-8480 行）；**只参考**：`com/mijia/rtk/BluetoothService.java`（SPP UUID `00001101-…` 同 D1，读流 → `ParseNMEAStream`；`sendGga` 为 NTRIP 上行不采）；**不可用**：`com/beidou/BDServer/GnssService` 外部服务绑定、`com/woncan`/`com/qxwz` 私有 SDK、`com/example/ntriptooldemo` | ⛔ 不采用其私有 SDK / 外部 GNSS 服务绑定 / NTRIP 广播配置（`S()`）；⛔ 不照搬其工具栏「按 key 显隐」（授权口径按 R55：入口可见、点击提示购买、未授权不初始化数据流）；⛔ 不把它当协议依据 |

> **12-18 晚 R56 三项目借鉴调研摘要**（详版 `docs/RTK_三项目借鉴调研.md`）：① **ASDK 控制层三项目零参考**（均只有 NMEA 直读或私有协议/外部 SDK），仍以 D1 四件套为唯一依据；② 可参考 = 连接页形态（林地通）、设备选择对话框（SurveyOnUCMap）、重试/状态文案（ttcj）、经典蓝牙发现 + 已配对/可用双列表（林地通）、权限分组与 API31+ 分支（SurveyOnUCMap）；③ 不可采 = 所有协议/串口实现、CORS/NTRIP、私有 so/SDK、哨兵值（林地通 GST 缺失 `-1.0d`、ttcj `acc` 默认 `99.99d`）与假 GGA；④ 新增待拍项单列（RT-待拍-1~5：已配对/可用双列表、回退提示呈现形式、权限被拒引导、扫描/连接重试上限与退避、远期型号预置清单），**不填默认值**，详见调研报告 §5；⑤ 已拍口径 Q1=B/Q2=B/Q3=A/Q7=A/§8#3=C 与 timeMillis、hRMS 修正**不变**。

> **12-18 18:2x R57 用户拍板（RT-待拍-1~5，只入纸面、不改接口/用例/已拍口径）**：① 同意「已配对 / 可用」双列表 + 运行时权限（`BLUETOOTH_SCAN/CONNECT`）；② 断连回退用**状态 chip + 短 toast + `XC_Rtk` 同源**，不弹阻塞框；③ 权限被拒**一次性说明 + 设置入口**，不循环弹；④ 扫描/连接重试按 **1/2/5/10s 退避并设上限**，超限转手动；⑤ v1 **不做常驻型号预置**，清单仅远期占位。与已拍 Q1=B/Q2=B/Q3=A/Q7=A/§8#3=C、`timeMillis` 优先帧内/接收机时间、hRMS 缺失不写 0 并行不变；编码仍归主研发 R35，本稿只纸面。

> 地图页「工具」按钮收纳与首屏 UI 定型已单独立项纸面：`docs/标准版UI定型_地图页首屏.md`、`docs/专业版授权与RTK入口_草案.md`（不占本稿接口/用例号）；本条只记参考来源。

---

## 附录 B 图例 / 引用对照

- **状态**：`设计输入`（可直接评审/已拍）｜`待拍板`（仅剩 EXIF 等开口项）｜`待实测`（里程碑 1 串口或真机趟）。
- **单测类型**：`JVM`（离线单测，无 Android 依赖）｜`串口`（里程碑 1 直连自验）｜`真机`（手机 + X Plus）。
- **引用关系**：
  - D1 四件套 → `D:/work/shoubu/分析文档/`（`ASDK指令协议实测_20261216.md` / `NMEA与私有语句字段表.md` / `质量字段映射表.md` / `X Plus通信协议摘要.md`）
  - 模块/状态机原稿 → `docs/V2-RTK接入设计稿_协助稿.md` §3~§7
  - Q1~Q8 选项/建议 → `docs/V2-RTK_Q1-Q8_拍板建议表.md`（Q1/Q2/Q3/Q7 已拍，见 §7）
  - 分工与红线 → `docs/decisions.md` R35（分工）、R40（记录制/不新增门）、R44/R46/R47（数据卫生/G1）、R52（§3.13 日志双写）、R54（本稿拍板）
  - 判定链/契约 → `docs/acceptance_protocol.md`（33 列）、`app/src/main/java/com/example/xiaofucamera/domain/location/FixSourcePolicy.kt`、`domain/model/GeoFix.kt`、`core/ar/NewFixGate.kt`、`core/ar/ArSyncCsv.kt`（只引用现状，不改）
  - 版本边界 → `docs/总路线图_三版本.md` §0 附（RTK 全链条只属 V2）；`docs/专业版授权与RTK入口_草案.md`

---

*本稿为纸面草案，零代码；任何接口名/常量/字段下标以主研发定稿与里程碑 1 实测回填为准。设计输入已拍，编码归主研发，不得自行落码。*
