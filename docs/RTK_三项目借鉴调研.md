# RTK 三项目借鉴调研（只读调研 · 纸面 · 零代码）

> **12-18 起草（R56）。性质：只读调研报告；并入 `docs/V2_RTK接入_接口清单与单测用例表_草案.md` 附录 A「参考项目」节（摘要指针），不推翻已拍口径。**
> 参考项目（本轮一次性只读扫描）：`D:\work\林地通`、`D:\work\ttcj`、`D:\work\SurveyOnUCMap`。
> 边界：只调研**可借鉴**的入口/连接页、蓝牙 SPP 扫描/已配对、型号预置/参数组织、状态显示、回退提示、权限流程、串口/NMEA 数据流组织；**不反编、不复制私有 so、不引入新依赖、不抓包**；**RTK 编码归主研发（R35），本报告只入纸面，等主研发评审，不落码**。
> 已拍口径（**不替代、不推翻**）：Q1=B 经典蓝牙 SPP 单一通道 / Q2=B 并行第二流 + 合流 / Q3=A 不加 CSV 列只写 FieldLog `XC_Rtk` / Q7=A 设置页手动「RTK 接入」/ §8#3=C 断连宽限回退（屏显+FieldLog+CSV 同源「RTK 断连，回退手机单点低精度」，不静默切源）；`timeMillis` 优先帧内/接收机时间（不绕过 NewFixGate）；hRMS 缺失不得写 0；**v1 不采 NTRIP**；RTK 归专业版授权解锁（标准版入口可见、点击提示购买专业版、未授权不初始化 RTK 数据流，R55）。
> **唯一协议依据 = D1 四件套**（`D:/work/shoubu/分析文档/`：`ASDK指令协议实测_20261216.md`、`NMEA与私有语句字段表.md`、`质量字段映射表.md`、`X Plus通信协议摘要.md`）；三项目**只作流程/界面/状态机参考**。

## §0 结论摘要（先看这里）

1. **三项目都只做 NMEA 直读或私有协议，没有一家实现 D1 的 ASDK 控制层**（握手/CRC16-CCITT-QX/指令表）→ **ASDK 部分零参考**，仍以 D1 四件套为唯一依据（`V2_RTK接入_接口清单与单测用例表_草案.md` §2.1 分层不变）。
2. **可参考 UI**：林地通 `RTKConnectActivity`（「RTK 型号：… [更换]」+「已连接设备：」+ 蓝牙「扫描 / 连接 / 断开 / 已配对列表 / 可用列表」）；SurveyOnUCMap `DeviceListDialogFragment`（「请选择连接设备:」+ 空态「没有搜索到蓝牙设备」）；ttcj 连接重试/失败文案（「正在尝试(第 N 次)连接」「经过多次尝试，蓝牙连接失败，请重新扫描蓝牙设备后重试」）。
3. **可参考状态机/文案**：ttcj `GPS/a.java p()`（「单点解/差分解/基站差分/固定解/浮点解/WAAS/未知」）与 `GPS/g.java` 状态枚举（`enNormal/enDGPS/enDGPS_Base/enFix/enFloat/enWAAS/enUnkonw`）；SurveyOnUCMap `MainActivity` 状态后缀（`_码差分/_固定解/_浮点解/_WAAS差分/_RTK固定定位/_RTK浮点定位`）；林地通 `gps_rtk_statistic_panel.xml` 状态面板字段（经度/纬度/高度/状态/平面坐标系/projX/projY/卫星数/gps时间/经度误差/纬度误差/高度误差）。
4. **可参考权限流程**：SurveyOnUCMap `MainActivity` 用 `bI = {"android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"}` + `ActivityCompat.checkSelfPermission` / `requestPermissions(..., 99)`（约 8471-8480 行）——与本项目「Android 12+ 运行时申请 SCAN/CONNECT」需求一致；林地通 `TopDeviceManage` 声明 `BLUETOOTH/BLUETOOTH_ADMIN` 与 API31+ `BLUETOOTH_CONNECT/BLUETOOTH_SCAN`。
5. **不可采（明确排除）**：所有协议/串口实现——林地通 `HCRtkMsg` 反射 `createRfcommSocket` 自解 `$GPGGA/$GPGST`；ttcj `GPS/a.java` 用 `LocationManager` 反造 GGA（**且 5s 超时发假 GGA `$GPGGA,000000,,N,,E,0,,,,M,,M,,*8B` → 违反「不补默认值/不迁就判定器」红线，列为反例**）；SurveyOnUCMap 绑定外部 `com.beidou.BDServer.GnssService` 服务 + `com.mijia.rtk`/`com.woncan`/`com.qxwz` 私有 SDK + `com/example/ntriptooldemo`；林地通 `RTKQXConnectFragment`（WebView 引导千寻）/ `libqxrtk_hal.so`；ttcj `lkmap/ZRoadMap/Cors/CorsService.java`（前台服务 + 绑定，CORS/NTRIP 思路）——**v1 不采 NTRIP**。
6. **两个容易踩的细节（本轮新发现）**：
   - ① **ttcj 用 `getBluetoothLeScanner().startScan`（BLE 扫描）**，而 Q1=B 是**经典蓝牙 SPP**；林地通/SurveyOnUCMap 用 `startDiscovery()`/广播（经典发现）→ 实现参考**取经典发现**，不照 ttcj 的 BLE 扫描（BLE 扫描常与 SPP 设备不匹配）。
   - ② **林地通 GST 缺失写 `-1.0d`**（`HCRtkMsg.g()` 对 σlat/σlon/σh 缺失写 `-1.0d`）是**哨兵值**，与已拍「hRMS 缺失不得写 0」同精神但不能照搬为 `-1` 落进 CSV/FieldLog——本项目 hRMS 缺失走「不写值/精度未知」（`GeoFix` 不携带 fixType；`RtkState` 只显示）。

---

## §1 调研范围与方法

**路径缩写**（同 `docs/L1点线面编辑_三项目借鉴调研.md` §1）：

| 缩写 | 绝对路径 | 形态 |
|---|---|---|
| `LDT` | `D:\work\林地通\recovered_src\jadx_out\sources\`（另 `apktool_out` 资源、`ldt_build/out/v4_evidence/` 截图） | 4.3.40，360 加固脱壳 jadx 源码 |
| `TTCJ` | `D:\work\ttcj\ttcj-ReArk-Analysis-complete\Source code\`（另 `build/smali_main`、`build/apk_work`） | v1.62，百度加固脱壳重建 |
| `UC` | `D:\work\SurveyOnUCMap\restored\jadx\sources\` | 6.4.4，反编译源码 |
| `APP` | `D:\work\JONY外业相机\app\src\main\java\com\example\xiaofucamera\` | 本项目（**只读核对，未改**） |

**判定档**（按用户口径，四档）：**可参考 UI** / **可参考状态机**（含文案/枚举映射）/ **只参考**（仅作旁证或反例）/ **不可用**（私有实现、外部服务、与 D1/已拍口径冲突）。
**方法**：只读类/方法/资源字符串/布局字段；不新抓包、不新反编、不运行对方程序、不复制源码。

---

## §2 能力项 × 三项目 借鉴映射表

### 2.1 RTK 入口（设置页 / 地图页）

| 项目 | 证据（路径 / 类·方法） | 判定 | 理由与风险 |
|---|---|---|---|
| 林地通 | `LDT com/mz_baseas/mapzone/rtk/RTKConnectActivity.java`（`MzTitleBarActivity` 子类；`onCreate_try` 加载 `R.layout.activity_rtk_connect`；标题「RTK连接」）；`LDT qj/TopDeviceManage.java`（`CONNECT_RTK_TYPE` 持久化型号） | 可参考 UI | 独立连接页 + 标题栏返回；本项目入口已拍 **Q7=A 设置页手动「RTK 接入」**（`docs/专业版授权与RTK入口_草案.md` §3），入口位置**不照搬**，只借页面结构 |
| SurveyOnUCMap | `UC cn/creable/surveyOnUCMap/MainActivity.java`（工具栏按 key 显隐按钮；`am()` 弹 `DeviceListDialogFragment` 选设备；`S()` 发广播 `com.smartSpace.setRtkServer.action` 配 CORS） | 只参考 | 工具栏按 key 显隐是**其自身授权模型**，与本项目标准版/专业版授权（R55：入口可见、点击提示购买）不同；CORS 广播配置 = NTRIP 路径，**v1 不采** |
| ttcj | `TTCJ lkmap/ZRoadMap/Cors/CorsService.java`（前台 Service `startForeground(23232323, notification)` + Binder）、`TTCJ lkmap/ZRoadMap/Cors/c.java`（`bindService` 绑定，`onServiceConnected` 取 `b`） | 不可用（实现）/ 只参考（形态） | 前台服务常驻连接是其 CORS 形态；v1 不采 NTRIP、不建常驻服务；仅记「RTK 连接是独立模块」这一组织方式 |
| 本项目 | `docs/专业版授权与RTK入口_草案.md` §3（设置页「RTK 接入」；状态 chip 仅专业版显示；标准版不显示且不初始化） | 已拍（纸面） | 入口与授权边界不再讨论 |

### 2.2 连接页结构（型号 / 已连接设备 / 按钮区）

| 项目 | 证据（路径 / 类·方法 / 资源） | 判定 | 理由与风险 |
|---|---|---|---|
| 林地通 | `LDT com/mz_baseas/mapzone/rtk/RTKConnectActivity.java`：`rtk_type` TextView「RTK型号：…」+ `rtk_type_change` 按钮「更换」弹型号单选（`AlertDialogs2.y(this, "RTK型号", strArr, …)`，约 131 行）；`connect_name`「已连接设备：」；按型号替换 fragment：`RTKBlueToothConnectFragment` / `RTKQXConnectFragment` / `LiteRTKBlueToothConnectFragment`；布局 `LDT apktool_out/res/layout/activity_rtk_connect.xml`、`fragment_bluetooth_rtk_connect.xml`、`fragment_qx_rtk_connect.xml`、`fragment_bluetooth_lite_rtk_connect.xml`；截图 `D:\work\林地通\ldt_build\out\v4_evidence\v41_r5_rtk_page.png`、`v41_r5_rtk_models.png` | 可参考 UI | 「型号 + 已连接设备 + 按型号换连接面板」结构清晰；**v1 按 Q7=A 手动配置、不做型号预置**（型号栏只作远期参考，不落 v1）；千寻面板（`RTKQXConnectFragment` WebView 引导 `qxConnectGuide.pdf`）**不可用**（v1 不采 NTRIP/千寻） |
| SurveyOnUCMap | `UC com/mijia/rtkdemo/bluetooth/DeviceListDialogFragment.java`（183 行：DialogFragment 标题「请选择连接设备:」，广播扫设备，空态「没有搜索到蓝牙设备」）；`UC com/beidou/BDServer/ui/connect/ConnectSetting.java`（299 行：`enum EmUiParaCnn{emCurDev, emVeision, devProtocol, emProductionName, emCnnType, emAutoCnn, emSelectedWifiSsid, emSelectedBluetoothMac, emSelectedBluetoothName, emLastCnnDev, emDesignatedBlh}` + SharedPreferences；`getConnectionMode()/isConnected()/isRtk()/isBtEnable()/isBtMacBonded()/getLastCnnDevName()`） | 可参考 UI / 可参考状态机（参数持久化） | 「设备选择对话框 + 记住上次设备（`emLastCnnDev`）+ 自动重连开关（`emAutoCnn`）」可参考；⚠️ 其参数项过多（WiFi/串口/蓝牙/指定 BLH/协议/厂商型号），v1 按 Q7=A 只保留必要项（通道/地址/端口/设备） |
| ttcj | `TTCJ lkmap/ZRoadMap/c/a.java`（309 行：`BluetoothAdapter`、`getBondedDevices()`、`getBluetoothLeScanner().startScan`、`isEnabled()`）；`TTCJ lkmap/ZRoadMap/c/c.java`（284 行：`createInsecureRfcommSocketToServiceRecord` / `createRfcommSocketToServiceRecord(UUID 00001101-0000-1000-8000-00805F9B34FB)`；重试线程 `a extends Thread` 打印「正在尝试(第 N 次)连接」「经过多次尝试，蓝牙连接失败，请重新扫描蓝牙设备后重试」；读线程 `b extends Thread`） | 可参考 UI（文案）/ 只参考（重试状态机） | 重试文案可直接借语义；⚠️ 重试**无上限**需自定上限与退避（研发定稿）；⚠️ BLE 扫描 ≠ SPP，见 §0-6①；⚠️ 使用标准 SPP UUID `00001101-…`（与 D1 一致）可作交叉印证，但**不替代 D1** |

### 2.3 蓝牙 SPP 扫描 / 已配对

| 项目 | 证据（路径 / 类·方法） | 判定 | 理由与风险 |
|---|---|---|---|
| 林地通 | `LDT qj/RTKBlueToothConnectFragment.java`（301 行：按钮 `bluetooth_connect`「连接」/`bluetooth_close`「断开」/`checkbox_saomiao`「扫描」；两个 ListView `bluetooth_list` 已配对、`bluetooth_list_keyong` 可用；扫描线程 `d extends Thread` 循环 `startDiscovery()` + sleep；BroadcastReceiver `e` 监听 `android.bluetooth.device.action.FOUND` 过滤 `BluetoothClass` 加入 `RTKBlueToothBean(address,name,device)`；约 184 行 `startDiscovery()`、250 行 `getBondedDevices()`）；`LDT qj/RTKBlueToothAdapter.java`（122 行）、`LDT qj/RTKBlueToothBean.java`；`LDT qj/TopDeviceManage.java`（`h(activity)` 按型号 new 协议类；`p(TopDeviceManage.c)` 连接状态回调） | 可参考 UI / 可参考状态机 | **经典蓝牙发现（`startDiscovery` + `ACTION_FOUND` 广播）正是 Q1=B 的路径**；「已配对 / 可用」双列表 + 扫描勾选最贴近外业习惯；⚠️ 扫描线程循环 `startDiscovery()` 需注意系统限频与生命周期（页面销毁要取消发现）；其 `TopDeviceManage` 单例 + 型号工厂**只作远期参考** |
| SurveyOnUCMap | `UC com/mijia/rtk/BluetoothService.java`（557 行：`MY_UUID_SECURE = 00001101-…`；`createRfcommSocketToServiceRecord`；`ConnectedThread` 读流 → `handevice.ParseNMEAStream(new String(copyOf))`；`connectGatt`；`RtcmSDKManager.sendGga(BluetoothService.GGA)`）；`UC com/mijia/rtkdemo/bluetooth/DeviceListDialogFragment.java`（广播扫设备，空态文案「没有搜索到蓝牙设备」）；`DeviceListDialogFragment2.java` | 可参考 UI / 只参考（数据流） | 设备选择对话框 + 空态文案可借；⚠️ 其 `handevice`/`RtcmSDKManager` 属私有 SDK（`com.beidou`/`com.woncan`），**不可采**；`sendGga` 是 NTRIP 上行，v1 不采 |
| ttcj | `TTCJ lkmap/ZRoadMap/c/a.java`（`getBondedDevices` + `getBluetoothLeScanner().startScan`）；`TTCJ lkmap/GPS/j.java`（蓝牙设备匹配已配对） | 只参考（已配对列表）/ 不采 BLE 扫描 | 见 §0-6① |
| 本项目 | `V2_RTK接入_接口清单与单测用例表_草案.md` §2、§5.1（`RtkTransport`/`RtkFramer`/`RtkNmeaParser`/`RtkAdapter`/`RtkLinkManager`）；Q1=B | 纸面已定 | 扫描/已配对只是 `RtkTransport` 的选设备前置；实现归主研发 |

### 2.4 型号预置 / 参数组织

| 项目 | 证据（路径 / 类·方法） | 判定 | 理由与风险 |
|---|---|---|---|
| 林地通 | `LDT qj/TopDeviceManage.java`（256 行：单例；型号常量 `BDDWB 北斗定位棒`、`BDXTH11PRO 北斗星探-H11Pro`、`G950III/G960/G97OII` 合众思壮林业版、`HCRTK 华测RTK`、`HXD_IRTK10 海星达 IRTK10`、`ZHDV300 中海达 RTK-V300`、`QXRTK 千寻 Xmini 测地型RTK`、`LITERTK Lite-RTK`；`h(activity)` 按型号 new `SZRtkMsg/BDDWBRtkMsg/HCRtkMsg/XHDIRtkXMsg/QXRtkMsg/LiteRTKMsg`；权限 `BLUETOOTH/BLUETOOTH_ADMIN` + API31+ `BLUETOOTH_CONNECT/BLUETOOTH_SCAN`；`b` implements `RTKLocationListener` 把 `RTKLocationBean` 转 `MzLocation2(RTK_PROVIDER)` 回调 `MzLocationCallBack`；`n(callback)/q(callback)` 订阅管理） | 只参考（远期） | 8 种型号各一套协议类 = 多私有协议维护成本；**v1 按 Q7=A 不做型号预置**；远期若做「常驻预置」可参考「型号 → 协议参数表」组织方式（路线图 §3 占位已有记录） |
| SurveyOnUCMap | `UC com/beidou/BDServer/ui/connect/ConnectSetting.java`（`EmUiParaCnn` 枚举 + SharedPreferences 持久化）；`UC com/beidou/BDServer/data/device/EmDeviceProtocol/EmProductionName`（多厂商手簿/接收机型号枚举）；`UC com/beidou/BDServer/device/protocol/DiffConnectManager.java`（370 行：单例，重连计时器 `startReConnTimer/startReConnect`，`connect(DiffDataInfo)/disConnect/addGga`，`getEmDiffSourceType/getEnumPdaDiffStatus`，`onEventBackgroundThread(GGADataEventArgs/ToDiffConnectEventArgs)`，`saveBx2DiffInfo/saveData` XML 序列化） | 只参考 | 「连接参数枚举 + 持久化 + 重连计时器 + 状态枚举」结构可参考；其实现绑定 `com.beidou` 服务，**不可采** |
| ttcj | `TTCJ lkmap/ZRoadMap/c/c.java`（SPP 连接 + 重试）；`TTCJ lkmap/ZRoadMap/Cors/*`（CORS 参数） | 不可用 | 无型号预置体系；CORS/NTRIP 不采 |
| 本项目 | 已拍 Q7=A（设置页手动配置）；Q1=B（经典 SPP 单一通道） | 已拍 | v1 连接页字段按 `docs/专业版授权与RTK入口_草案.md` §3（开关/通道/蓝牙设备/地址/端口/只读状态） |

### 2.5 状态显示（固定 / 浮点 / 单点 / 断连）

| 项目 | 证据（路径 / 类·方法 / 资源） | 判定 | 理由与风险 |
|---|---|---|---|
| ttcj | `TTCJ lkmap/GPS/a.java`（529 行：`LocationManager` + `GpsStatus.NmeaListener`/`OnNmeaMessageListener`；`p()` 状态文案「单点解/差分解/基站差分/固定解/浮点解/WAAS/未知」；`r()` 速度 km/h；`a(Location)` 反造 `$GPGGA/$GPRMC`）；`TTCJ lkmap/GPS/g.java`（300 行 `LocationEx`：`fixStatus` 枚举 `q enNormal/enDGPS/enDGPS_Base/enFix/enFloat/enWAAS/enUnkonw`、`r enNoFix/enFix`、`acc` 默认 `99.99d`、时间解析+8 小时）；`TTCJ lkmap/GPS/h.java`（390 行 `NEMALocate`：5s 超时发假 GGA `$GPGGA,000000,,N,,E,0,,,,M,,M,,*8B`、卫星列表 `List<i>`） | 可参考状态机（文案映射）/ 只参考（反例） | 「单点解/固定解/浮点解/差分解/未知」中文文案可借语义；⚠️ `acc` 默认 `99.99d`、5s 超时发假 GGA、时间 +8h 硬编码——**三处均为反例**：本项目 hRMS 缺失不写 0、断连不造假解、时间不硬编码偏移（`timeMillis` 按已拍口径） |
| 林地通 | `LDT apktool_out/res/layout/gps_rtk_statistic_panel.xml`（字段：经度/纬度/高度/状态/平面坐标系/projX/projY/卫星数/gps时间/经度误差/纬度误差/高度误差）；`LDT sj/HCRtkMsg.java`（278 行：`$GPGGA` → `f(strArr)` 解析 lat/lon/alt/fixQuality `strArr[6]`/satellite `strArr[7]`；`$GPGST` → `g(strArr)` 解析 σlat `strArr[6]`/σlon `strArr[7]`/σh `strArr[8]`，**缺失写 `-1.0d`**；每读回调 `RTKLocationListener.a(RTKLocationBean)`；`Thread.sleep(1000L)`）；`LDT rj/RTKLocationBean.java`（lat/lon/alt/accuracy/status/fixQuality/date 等）；`LDT qj/RTKLocationListener.java` | 可参考 UI（状态面板字段）/ 只参考（GST 计算口径） | 状态面板 11 字段可作远期「RTK 详情页」字段对照（v1 只要 chip：状态/精度/年龄，见 `专业版授权与RTK入口_草案.md` §3）；`fixQuality 4=固定/5=浮点/1=单点` 与 D1 质量字段映射一致可作交叉印证；⚠️ `-1.0d` 哨兵**不得照搬进 CSV/FieldLog**；⚠️ 每秒 `Thread.sleep(1000L)` 轮询读流非事件驱动，不采 |
| SurveyOnUCMap | `UC cn/creable/surveyOnUCMap/MainActivity.java`（约 6797-6924 行状态后缀 `_码差分/_固定解/_浮点解/_WAAS差分/_RTK固定定位/_RTK浮点定位`）；`UC cn/creable/location/GnssLocation.java`（500 行：绑定 `com.beidou.BDServer.GnssService` AIDL 服务，`GnssInfo`、`CHCGetCORSInfoEventArgs`、`GGADataEventArgs`、`CORS/NMEA` 回调） | 只参考（文案）/ 不可用（服务绑定） | 后缀拼接方式老旧；状态映射可借；⚠️ 绑定外部 GNSS 服务 = 依赖厂商服务，**不可采** |
| 本项目 | `V2_RTK接入_接口清单与单测用例表_草案.md` §3（状态机）、§4.1（`GeoFix` 不携带 fixType；`RtkState` 携带 fixType 只显示；hRMS 缺失不写 0）、UT-50（fixType 4/5/1 分流）、UT-51（hRMS 缺失不写 0）；`docs/专业版授权与RTK入口_草案.md` §3（chip：hRMS 缺失显示「精度未知」，不写 0、不冒充固定解、不拼进两行状态行、不静默切源） | 已拍（纸面） | 三项目只提供文案/字段对照，**判定逻辑以本项目已拍为准** |

### 2.6 回退提示（断连回退 C）

| 项目 | 证据（路径 / 类·方法） | 判定 | 理由与风险 |
|---|---|---|---|
| 林地通 | 未定位到「RTK 断连宽限后回退手机单点」的显式提示文案；`TopDeviceManage.p(TopDeviceManage.c)` 只有连接状态回调 | 只参考（缺口） | 无直接可借文案 |
| ttcj | `GPS/a.java`、`GPS/h.java`（5s 超时发假 GGA） | 不可用（反例） | 用「假解」代替回退提示 = 伪造数据，违反「判定器不迁就数据」红线 |
| SurveyOnUCMap | `MainActivity` 状态后缀（见 2.5）；`DiffConnectManager` 重连计时器/状态枚举 | 只参考（形态） | 有状态显示但无「宽限窗口 + 回退原因」提示 |
| 本项目 | 已拍 §8#3=C：断连宽限窗口（与数据龄同一常量，建议 3s **待实测**）超时才回落手机单点；屏显 + FieldLog + CSV 同源「RTK 断连，回退手机单点低精度」，不静默切源；IF-37、UT-52 | 已拍（纸面） | **回退提示文案/呈现形式（chip 文案 vs toast）为待拍-2，本轮不填默认** |

### 2.7 权限流程

| 项目 | 证据（路径 / 类·方法） | 判定 | 理由与风险 |
|---|---|---|---|
| SurveyOnUCMap | `UC cn/creable/surveyOnUCMap/MainActivity.java`：约 371-372 行 `bH = {READ_EXTERNAL_STORAGE, WRITE_EXTERNAL_STORAGE, ACCESS_FINE_LOCATION, …}`、`bI = {"android.permission.BLUETOOTH_SCAN", "android.permission.BLUETOOTH_CONNECT"}`；约 5666/5675 行 `ActivityCompat.checkSelfPermission` → `requestPermissions(activity, bH, 88)`；约 8471/8480 行同法请求 `bI`（requestCode 99）；约 8111-8114 行相机权限（77） | 可参考状态机（权限分组 + 运行时请求） | 与本项目「Android 12+ 需动态申请 `BLUETOOTH_SCAN`/`BLUETOOTH_CONNECT`，旧版本用 `BLUETOOTH/BLUETOOTH_ADMIN`」一致；⚠️ 其 requestCode 硬编码、无拒绝后引导；本项目权限被拒后的引导方式 = **待拍-4** |
| 林地通 | `LDT qj/TopDeviceManage.java`（权限常量 `BLUETOOTH/BLUETOOTH_ADMIN` 与 API31+ `BLUETOOTH_CONNECT/BLUETOOTH_SCAN`）；`RTKBlueToothConnectFragment` 扫描/已配对调用（未见逐行运行时请求代码，判定按 manifest/常量声明） | 只参考 | 只作「API 分支声明」旁证 |
| ttcj | 未逐行核对（`ZRoadMap/c/a.java` 只看到 `isEnabled()` 判断） | 只参考 | 不列为主证据 |
| 本项目 | 现有定位/相机权限流程（`标准版UI定型_地图页首屏.md` §6.2 首启权限） | 可直接复用（现有流程） | RTK 权限申请挂在「设置页 → RTK 接入」进入/点击扫描时；**不扩首启权限弹窗**（避免首启多弹窗）——此为设计建议，非拍板 |

### 2.8 串口 / NMEA 数据流组织

| 项目 | 证据（路径 / 类·方法） | 判定 | 理由与风险 |
|---|---|---|---|
| 林地通 | `LDT sj/RTKMsg.java`（44 行 abstract extends Thread：`a(activity)` 断开、`b(activity, IDevice)` 连接、`c()` 连接态、`d(c)`、`e(listener)`、`RTKLocationBean f39699a`）；`LDT sj/HCRtkMsg.java`（278 行：反射 `createRfcommSocket` 连接；`run()` 读 `InputStream` 按 `\n` split；`$GPGGA` → `f()`、`$GPGST` → `g()`；每读回调 `RTKLocationListener.a(RTKLocationBean)`）；`LDT sj/SZRtkMsg/BDDWBRtkMsg/XHDIRtkXMsg/QXRtkMsg/LiteRTKMsg.java` | 只参考（分层） | 「连接线程 → 行分帧 → 语句分发（GGA/GST）→ 回调监听」四层与本项目 `RtkTransport/RtkFramer/RtkNmeaParser/RtkAdapter` 同构，可作**结构旁证**；实现（反射 socket、字符串 split、无校验和校验、sleep 轮询）**不采** |
| ttcj | `TTCJ lkmap/GPS/GPSService.java`（107 行）、`TTCJ lkmap/GPS/a.java`（`LocationManager` + `NmeaListener`/`OnNmeaMessageListener`；`a(Location)` 反造 GGA）；`TTCJ lkmap/GPS/h.java`（`NEMALocate`：5s 超时假 GGA） | 只参考（旁证）/ 不可用（反例） | 其 NMEA 来自系统 `LocationManager` 而非外接 SPP 串口，**不是**本项目 RTK 通道模型 |
| SurveyOnUCMap | `UC com/mijia/rtk/BluetoothService.java`（`ConnectedThread` 读流 → `handevice.ParseNMEAStream(new String(copyOf))` → `RtcmSDKManager.sendGga(BluetoothService.GGA)`）；`UC com/beidou/BDServer/device/protocol/DiffConnectManager.java`（`onEventBackgroundThread(GGADataEventArgs)`） | 不可用（实现） | 解析在私有 SDK/外部服务内，无法复用；仅作「读流 → 整段 NMEA 文本 → 解析」旁证 |
| 本项目 | `docs/V2_RTK接入_接口清单与单测用例表_草案.md` §2.1（ASDK 指令帧控制层 vs NMEA 定位层）、§2.2 数据流、§5.1（IF-01~IF-39） | 已拍（纸面） | **ASDK 控制层三项目零参考**；NMEA 层只借字段/状态映射 |

---

## §3 与 D1 ASDK 四件套对照

| 环节 | D1 四件套（**唯一依据**） | 三项目对应 | 判定 |
|---|---|---|---|
| 传输通道 | 经典蓝牙 SPP（Q1=B；`X Plus通信协议摘要.md`：SPP UUID `00001101-0000-1000-8000-00805F9B34FB`） | ttcj `ZRoadMap/c/c.java` 同 UUID（`createRfcommSocketToServiceRecord`）；SurveyOnUCMap `BluetoothService.MY_UUID_SECURE` 同 UUID；林地通 `HCRtkMsg` 反射 `createRfcommSocket` | **可交叉印证 SPP 通道**；实现不可采（各自私有 socket/重试/读流代码） |
| 握手 / 控制指令 | `ASDK指令协议实测_20261216.md`：指令帧格式、CRC16-CCITT-QX（poly 0x1021 / init 0x1D0F，4 样本验证）、握手时序、指令表全文 | **三项目均无**（林地通按型号各写私有协议类；ttcj/UC 只有 NMEA 或外部 SDK） | **零参考**，按 D1 与研发定稿（IF-34~35、§5.1a、UT-49~53 中控制层部分） |
| 定位解语句 | `NMEA与私有语句字段表.md`：GGA/GST/GSA/GSV/VTG/RMC + 私有 `$GNPOS`（20 字段）/`$GNDEV` | 林地通 `HCRtkMsg` 解析 `$GPGGA`/`$GPGST`；ttcj `GPS/a.java` 用 `LocationManager`；SurveyOnUCMap `ParseNMEAStream`（SDK 内） | 只参考字段/状态映射；`$GNPOS`/`$GNDEV` 三项目无 → 零参考 |
| 质量字段 | `质量字段映射表.md`：fix quality 4=固定 / 5=浮点 / 1=单点；hRMS = sqrt(σlat²+σlon²)；三源对照 | 林地通 `HCRtkMsg.g()` 读 GST σlat/σlon/σh（缺失写 `-1.0d`）；ttcj `LocationEx.acc` 默认 `99.99d` | 只参考「GST 算 hRMS」口径；哨兵/默认值**不采**（已拍 hRMS 缺失不得写 0，UT-51） |
| 时间 | 已拍：`timeMillis` 优先帧内/接收机时间，无则到达时刻 + 帧序号/重复检测；仍走 NewFixGate/cachedSkip | 林地通 `RTKLocationBean.date`；ttcj `GPS/g.java` 时间解析 +8 小时 | 只参考字段；+8h 硬编码**不采** |
| 差分源 / NTRIP | v1 不采 NTRIP（Q7=A 手动配置；Q1=B 单一 SPP；D1 无 NTRIP 设计输入） | 林地通 `RTKQXConnectFragment`（WebView 千寻引导）、`libqxrtk_hal.so`；ttcj `CorsService` 前台服务；SurveyOnUCMap `S()` 广播配置 CORS + `ThreadGetSourceList` + `com/qxwz/sdk` + `com/example/ntriptooldemo` | **全部不采**（v1 不做 NTRIP） |
| 合流 / 回退 | 已拍 Q2=B 并行合流（RTK 优先/手机 GPS 回退；准入唯一走 `FixSourcePolicy`；有效 RTK 在线时 NETWORK 帧 DROP）；§8#3=C 断连宽限回退 | 三项目均无「并行合流/宽限回退」实现（SurveyOnUCMap `DiffConnectManager` 只有重连计时器） | **零参考**，按本项目已拍（IF-36/37、UT-52） |
| 日志字段 | 已拍 Q3=A 不加 CSV 列只写 FieldLog `XC_Rtk`（provider/fixType/hRMS/age/回退原因） | 无对应 | **零参考**，按已拍（IF-38、UT-53） |

---

## §4 已拍口径对照（不推翻）

| 已拍项 | 口径 | 本轮三项目调研是否动摇 |
|---|---|---|
| Q1=B | 经典蓝牙 SPP 单一通道（不做双通道；SC-01 不出 NMEA → 按 SC-05 启用握手/配置或切 A 由主研发重评） | 否；反而由 ttcj/SurveyOnUCMap 同 UUID 交叉印证 SPP 是行业通用通道 |
| Q2=B | 并行第二流 + 合流（RTK 优先/手机 GPS 回退；准入唯一走 `FixSourcePolicy`） | 否；三项目无此实现，零参考 |
| Q3=A | 不加 CSV 列，只写 FieldLog `XC_Rtk` | 否 |
| Q7=A | 设置页手动「RTK 接入」（v1 不做自动发现/常驻预置） | 否；林地通型号预置只作远期参考，**不进 v1** |
| §8#3=C | 断连宽限回退（同一常量，建议 3s 待实测）超时回落手机单点；屏显+FieldLog+CSV 同源「RTK 断连，回退手机单点低精度」，不静默切源 | 否；ttcj 假 GGA 为反例 |
| `timeMillis` | 优先帧内/接收机时间；无则到达时刻 + 帧序号/重复检测；不绕过 NewFixGate | 否；ttcj +8h 为反例 |
| hRMS | 缺失不得写 0（`RtkState` 只显示、`GeoFix` 不带 fixType） | 否；林地通 `-1.0d`、ttcj `99.99d` 均为哨兵/默认值，不采 |
| 授权（R55） | RTK 归专业版授权解锁；标准版入口可见、点击提示购买专业版、未授权不初始化 RTK 数据流 | 否；SurveyOnUCMap 按 key 显隐不采 |
| 边界 | 不采 NTRIP、不引私有 so、不反编、不抓包、编码归主研发 R35 | 否 |

---

## §5 待拍项 / 需主研发评审项（单列，**不填默认值**）

> **12-18 18:2x 用户拍板（R57，两份调研已认可）**：**RT-待拍-1 已拍** = 同意「已配对 / 可用」双列表 + 运行时权限；**RT-待拍-2 已拍** = 回退用状态 chip + 短 toast + `XC_Rtk` 同源，不弹阻塞框；**RT-待拍-3 已拍** = 权限被拒一次性说明 + 设置入口，不循环弹；**RT-待拍-4 已拍** = 重试按 1/2/5/10s 退避并设上限转手动；**RT-待拍-5 已拍** = v1 不做常驻预置，清单仅远期占位。已同步并入 `docs/V2_RTK接入_接口清单与单测用例表_草案.md` 参考节；**已拍 Q1=B/Q2=B/Q3=A/Q7=A/回退=C 与 timeMillis、hRMS 修正不变**；RTK 只入纸面等主研发评审，编码归主研发 R35，不落码。

| # | 项 | 背景 | 选项 | 说明 |
|---|---|---|---|---|
| RT-待拍-1 | **连接页是否保留「已配对 / 可用」双列表** | 林地通双列表（`bluetooth_list` / `bluetooth_list_keyong`）；SurveyOnUCMap 单对话框列表；ttcj 只列已配对 + 扫描 | A. 双列表（已配对在上、扫描结果在下）；B. 单列表（合并去重）；C. 其他 | 只影响 UI，不影响 Q1=B/Q7=A 口径；不填默认 |
| RT-待拍-2 | **断连回退提示的呈现形式与文案** | 已拍回退=C，但「chip 文案 / 顶部提示条 / toast」未定；三项目无直接可借 | A. 仅状态 chip 变文案；B. chip + 一次性 toast；C. 常驻提示条直到恢复；D. 其他 | 文案不得写「已回退」而实际未回退；与 `专业版授权与RTK入口_草案.md` §3 chip 口径联动 |
| RT-待拍-3 | **权限被拒后的引导** | SurveyOnUCMap 只做 `requestPermissions` 无拒绝引导；林地通只有声明 | A. 弹窗说明 + 跳系统设置；B. 仅文案提示；C. 其他 | Android 12+ 拒绝 `BLUETOOTH_SCAN` 后扫描恒空；需产品口径 |
| RT-待拍-4 | **扫描/连接重试上限与退避** | ttcj 重试无上限；林地通扫描线程循环 `startDiscovery()` 无退避；本项目 §3.2 超时/重连常量为「建议值/待实测」 | 交主研发定稿（重试次数、间隔、退避） | 属编码细节，纸面不写死；本轮不填默认 |
| RT-待拍-5 | **远期型号预置清单是否沿用林地通 8 型号口径** | 林地通 `TopDeviceManage` 8 型号；路线图 §3 占位「主流几款常驻预置」只记不排 | 只记不排（v1 不做） | 若 V2 后期要做，需主研发按 D1 实测覆盖度重评（D1 只测 X Plus） |

> 与已拍项/研发定稿重叠的不重复列：超时常量（§3.2）、首句/频率（§3.3）、EXIF 等开口项（§8）均以 `V2_RTK接入_接口清单与单测用例表_草案.md` 为准。

---

## §6 证据索引（路径清单）

- **林地通**（`D:\work\林地通\`）：
  - 入口/连接页：`recovered_src/jadx_out/sources/com/mz_baseas/mapzone/rtk/RTKConnectActivity.java`；`.../qj/RTKBlueToothConnectFragment.java`、`RTKBlueToothAdapter.java`、`RTKBlueToothBean.java`、`RTKQXConnectFragment.java`、`LiteRTKBlueToothConnectFragment.java`、`TopDeviceManage.java`、`RTKLocationListener.java`
  - 协议/数据流：`.../sj/RTKMsg.java`、`HCRtkMsg.java`（及 `SZRtkMsg/BDDWBRtkMsg/XHDIRtkXMsg/QXRtkMsg/LiteRTKMsg`）；`.../rj/RTKLocationBean.java`
  - 布局/资源：`apktool_out/res/layout/activity_rtk_connect.xml`、`fragment_bluetooth_rtk_connect.xml`、`fragment_qx_rtk_connect.xml`、`fragment_bluetooth_lite_rtk_connect.xml`、`gps_rtk_statistic_panel.xml`；`apktool_out/res/values/strings.xml`
  - 截图：`ldt_build/out/v4_evidence/v41_r5_rtk_page.png`、`v41_r5_rtk_models.png`
- **ttcj**（`D:\work\ttcj\`）：
  - 蓝牙/SPP：`ttcj-ReArk-Analysis-complete/Source code/lkmap/ZRoadMap/c/a.java`、`c.java`
  - GPS/状态：`.../lkmap/GPS/GPSService.java`、`a.java`、`g.java`、`h.java`、`j.java`
  - CORS/NTRIP（不采）：`.../lkmap/ZRoadMap/Cors/CorsService.java`、`c.java`
  - native（不采）：`.../lkmap/jni/lkmaplib.java`
- **SurveyOnUCMap**（`D:\work\SurveyOnUCMap\`）：
  - 蓝牙/SPP：`restored/jadx/sources/com/mijia/rtk/BluetoothService.java`；`.../com/mijia/rtkdemo/bluetooth/DeviceListDialogFragment.java`、`DeviceListDialogFragment2.java`
  - GNSS/连接设置：`.../cn/creable/location/GnssLocation.java`；`.../com/beidou/BDServer/ui/connect/ConnectSetting.java`；`.../com/beidou/BDServer/device/protocol/DiffConnectManager.java`；`.../com/beidou/BDServer/data/device/EmDeviceProtocol/EmProductionName`；`.../com/beidou/BDServer/gnss/PdaDiffOperate`、`gnss/data/*`
  - 入口/权限/状态：`.../cn/creable/surveyOnUCMap/MainActivity.java`（权限 `bH/bI` 约 371-372 行、请求约 5666/5675 与 8471/8480 行；状态后缀约 6797-6924 行；CORS 广播 `S()`）
  - 不采的私有 SDK：`com/woncan/device/*`（`BDPJni`）、`com/qxwz/sdk`、`com/example/ntriptooldemo`
- **D1 四件套**（唯一协议依据）：`D:/work/shoubu/分析文档/ASDK指令协议实测_20261216.md`、`NMEA与私有语句字段表.md`、`质量字段映射表.md`、`X Plus通信协议摘要.md`
- **本项目关联文档**：`docs/V2_RTK接入_接口清单与单测用例表_草案.md`（§2/§3/§4/§5/§7/§8/附录 A/B）、`docs/V2-RTK接入设计稿_协助稿.md`、`docs/V2-RTK_Q1-Q8_拍板建议表.md`、`docs/专业版授权与RTK入口_草案.md`、`docs/标准版UI定型_地图页首屏.md`

---

*本报告为纸面只读调研，零代码、零复制、零抓包、零新反编；调研已获用户认可、RT-待拍-1~5 已拍（R57）；RTK 编码归主研发（R35），本报告只入纸面等评审，不落码。*
