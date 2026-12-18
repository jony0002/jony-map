package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.GeoFix
import kotlinx.coroutines.flow.StateFlow

/**
 * 实时定位的唯一来源。
 *
 * 合并前相机页与地图页各写了一份 `LocationManager` 注册 + 最后已知位置回填，
 * 两段代码逐字相同、全靠「改一处记得改另一处」维持一致。
 *
 * **生命周期用引用计数，不是常驻监听**：与 DeviceOrientationSource 同一套规则
 * （那边 2026-10 起也是 0→1 订阅 / 1→0 退订，不再「App 启动即常驻」）——
 * 没有任何界面需要时应彻底停掉；定位是耗电大头，姿态传感器同样是。
 * 首个 [acquire] 开始监听，最后一个 [release] 停止；预览页与地图页同时活着也只注册一份。
 *
 * 与 CaptureMetadataProvider 的关系：那边取的是**拍摄瞬间**的一次性定位
 * （`requestSingleUpdate` + 3s 超时），时刻语义不同，刻意不共用本仓储的实时流。
 */
interface LocationRepository {

    /** 当前实时定位；从未拿到过定位时为 null。 */
    val location: StateFlow<GeoFix?>

    /**
     * 定位权限是否可用。
     *
     * 判据是 **FINE 或 COARSE 任一即可**（any 语义）——这与「相机页必需权限全集」
     * 的 all 语义是两套东西：只要用户给了大致位置，经纬度行就该出现（只是精度低）。
     */
    fun isPermitted(): Boolean

    /** 订阅：引用计数 +1，从 0 到 1 时真正向系统注册监听。必须在主线程调用。 */
    fun acquire()

    /** 退订：引用计数 -1，归零时注销监听。必须在主线程调用。 */
    fun release()

    /**
     * 系统定位总开关是否打开（0.8.11 / R47 陈旧解硬门）。
     *
     * 关闭时最后留在 [location] 里的 GPS 解不再更新，属陈旧解：设原点必须直接拒写，
     * 不能凭 acc≤5m 把一份定位源已关闭期间的旧坐标当世界基准。
     */
    fun isLocationSourceEnabled(): Boolean
}
