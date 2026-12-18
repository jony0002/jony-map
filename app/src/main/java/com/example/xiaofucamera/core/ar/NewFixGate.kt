package com.example.xiaofucamera.core.ar

/**
 * 新解判据（0.8.2-①，12-16 破案产物）。
 *
 * ## 事故背景（`tem/d88/field_1216/`）
 *
 * GNSS 停产新解后，LocationManager 会以 ~2Hz **交替重投递两份冻结缓存解**
 * （A=NETWORK acc30.0 / B=GPS acc4.9，各自 [android.location.Location.getTime] 不变）。
 * 旧链路把每一帧都当新解喂给站定采样器——若现场站够 30s，同一份缓存解会以
 * spread=0 通过全部条件，把缓存解焊进世界原点（红线级；12-16 纯靠用户没等够才没触发）。
 *
 * ## 判据
 *
 * 以 `Location.time`（设备 UTC 毫秒）单调性为准：严格大于上一次才认新解。
 * 缓存重投递的 time 冻结 → 判缓存。两份缓存交替时各自 time 都不前进 → 全判缓存。
 *
 * - `timeMillis <= 0`（设备没给时间）：按新解放行，**不更新基准**——
 *   与 [ColdStartGate] 的 UNKNOWN_AGE 同一纪律：缺值不能伪装成确定结论。
 * - 时钟小幅回拨（混合星座/多源时间抖动）：按缓存跳过——漏吃一帧真解是安全的
 *   （下一帧会再来），把缓存当新解是危险的（原点焊死）。
 */
class NewFixGate {

    private var lastMillis: Long = Long.MIN_VALUE

    /** 判为缓存的帧数（自 [reset] 起）。站定采集日志/提示条据此报 `cachedSkip=N`。 */
    var cachedSkip: Int = 0
        private set

    /** 这份解是不是新解。`true` = 可以喂采样器/更新显示基准。 */
    fun onFix(timeMillis: Long): Boolean {
        if (timeMillis <= 0L) return true // 无时间戳：按新解放行，但不建立基准
        val isNew = timeMillis > lastMillis
        if (isNew) {
            lastMillis = timeMillis
        } else {
            cachedSkip++
        }
        return isNew
    }

    /** 站定采集启动时归零（样本/计时/缓存计数一个口径）。 */
    fun reset() {
        lastMillis = Long.MIN_VALUE
        cachedSkip = 0
    }
}
