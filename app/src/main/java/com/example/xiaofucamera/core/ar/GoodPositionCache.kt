package com.example.xiaofucamera.core.ar

/**
 * 会话级"上个好位置"缓存（V1.5-004 / P0-1，§3.4 自查表）。
 *
 * - 持有位置：由 ViewModel 的 [ArSession] 持有，**跨切页/组合重建不丢**；进程重启不保留。
 * - 只在未冻结且通过显示级口径（[DisplayQualityGate.OK]）时更新；冻结期间不改写。
 * - 换原点/清原点：保留缓存（绝对经纬度不依赖世界系），估计器单独 reset。
 */
data class GoodPositionFix(
    val lonDeg: Double,
    val latDeg: Double,
    val accuracyM: Double,
    val elapsedMillis: Long
)

class GoodPositionCache {

    private var good: GoodPositionFix? = null

    val current: GoodPositionFix? get() = good

    val hasFix: Boolean get() = good != null

    fun accept(
        lonDeg: Double,
        latDeg: Double,
        accuracyM: Double,
        elapsedMillis: Long
    ) {
        if (!lonDeg.isFinite() || !latDeg.isFinite()) return
        good = GoodPositionFix(lonDeg, latDeg, accuracyM, elapsedMillis)
    }

    fun clear() {
        good = null
    }
}
