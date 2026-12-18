package com.example.xiaofucamera.domain.location

import com.example.xiaofucamera.domain.model.GeoFix

/**
 * 定位来源与新鲜度的**唯一策略**（0.8.7 数据卫生 G2/G3，R44）。
 *
 * ## 为什么必须收敛成这一份
 *
 * 12-17 外业（`tem/d93/`）：`LocationRepositoryImpl` 把 GPS(4.9m) 与 NETWORK(30m)
 * 挂同一 listener 写进同一个 `_location`，网络帧触发精度门冻结/解冻守卫，相机位置
 * 被拉偏 15.3m；`CaptureMetadataProvider` 又各写一套「谁先回用谁」，EXIF 落过
 * 15s / 63s 前的旧解。
 *
 * 修复只准有一个判据位置：位置流（显示/日志/原点/AR）与 EXIF 都调本类，
 * ⛔ 不许在 ViewModel/UI/采样器/EXIF 再写 `if (provider == ...)`。
 *
 * ## 口径
 *
 * - **主解**：GPS/GNSS（"gps" / "gnss"）。默认只接受主解。
 * - **降级候选**：NETWORK。只有在**没有新鲜主解**（距上次主解超过
 *   [MAX_FIX_AGE_MILLIS]（30s），或本次会话从未收到主解）时才接收，并显式标记
 *   `degraded=true`、保留 provider/acc；主解一到立即恢复主解，网络帧重新丢弃。
 * - **PASSIVE**：来源不明，不进入合格流（G2 前它会兜底点亮界面，现已去掉）。
 * - **解龄**：`now - timeMillis`；`timeMillis <= 0` 记为 [AGE_UNKNOWN]，
 *   不伪装成 0（"不知道"不能装成"确定的新鲜"）。
 * - **新鲜**：`AGE_UNKNOWN` 不算新鲜（用于 EXIF 写点前拦截）；超 [MAX_FIX_AGE_MILLIS] 算陈旧。
 *
 * ## MAX_FIX_AGE_MILLIS 单一来源（用户确认 A）
 *
 * 本常量是唯一数值定义；[com.example.xiaofucamera.core.ar.ArOriginGate.MAX_FIX_AGE_MILLIS]
 * 直接引用本值（`const val`），不再各写一份 30_000。改这里即全链路生效。
 */
object FixSourcePolicy {

    const val PROVIDER_GPS: String = "gps"
    const val PROVIDER_GNSS: String = "gnss"
    const val PROVIDER_NETWORK: String = "network"
    const val PROVIDER_PASSIVE: String = "passive"

    /**
     * 位置/解龄统一上限（毫秒，30s）：外业规程「超过30秒未更新」、原点门解龄上限、
     * 主解→网络降级窗口共用这一处。
     */
    const val MAX_FIX_AGE_MILLIS: Long = 30_000L

    /** 解龄未知（`Location.time <= 0`）。 */
    const val AGE_UNKNOWN: Long = -1L

    /** 主解→网络降级窗口：与新鲜度上限同一口径，不另立常量。 */
    const val PRIMARY_FRESH_WINDOW_MILLIS: Long = MAX_FIX_AGE_MILLIS

    /**
     * 0.8.10（R46 / G1 拍板）：主解超时且收到 NETWORK 帧时，先**强制一次 GPS 单次刷新**
     * 的冷却（毫秒）。两次强制刷新至少间隔 10s，避免网络帧刷屏时反复拉起 GPS。
     *
     * 只有「主解已超时 + 收到 NETWORK 帧」这一条路径会触发；GPS 主解正常时永不触发。
     */
    const val FORCE_REFRESH_COOLDOWN_MILLIS: Long = 10_000L

    /**
     * 0.8.10（R46）：强制 GPS 单次刷新的等待上限（毫秒，3s，与拍照单次定位超时同口径）。
     * 超时仍未拿到合格新解 → 才按降级规则发布挂起的 NETWORK 帧。
     */
    const val FORCE_REFRESH_TIMEOUT_MILLIS: Long = 3_000L

    /** 位置流准入结论。 */
    enum class Admission {
        /** 主解（GPS/GNSS）：直接接收，`degraded=false`。 */
        ACCEPT_PRIMARY,

        /** 网络降级解：只在无新鲜主解时接收，`degraded=true`。 */
        ACCEPT_DEGRADED,

        /** 丢弃：不允许进入位置流（宁缺毋滥）。 */
        DROP
    }

    /** 是否主解 provider（GPS/GNSS）。 */
    fun isPrimaryProvider(provider: String?): Boolean =
        provider == PROVIDER_GPS || provider == PROVIDER_GNSS

    /** 是否降级候选 provider（仅 NETWORK）。 */
    fun isFallbackProvider(provider: String?): Boolean = provider == PROVIDER_NETWORK

    /**
     * 主解是否仍新鲜（用于决定网络帧能不能当降级候选）。
     *
     * @param lastPrimaryElapsedMillis 上次主解到达的单调时钟（`elapsedRealtime`）；
     *   `< 0` 表示本次会话还没收到过主解
     */
    fun hasFreshPrimary(lastPrimaryElapsedMillis: Long, nowElapsedMillis: Long): Boolean =
        lastPrimaryElapsedMillis >= 0L &&
            nowElapsedMillis - lastPrimaryElapsedMillis <= PRIMARY_FRESH_WINDOW_MILLIS

    /**
     * 位置流准入（唯一入口）。
     *
     * @param provider 平台 provider（`Location.getProvider()`）
     * @param hasFreshPrimary 当前是否仍有新鲜主解
     */
    fun admit(provider: String?, hasFreshPrimary: Boolean): Admission = when {
        isPrimaryProvider(provider) -> Admission.ACCEPT_PRIMARY
        isFallbackProvider(provider) && !hasFreshPrimary -> Admission.ACCEPT_DEGRADED
        else -> Admission.DROP
    }

    /**
     * 0.8.10（R46 / G1）：此刻能否发起强制 GPS 单次刷新。
     *
     * @param lastForceElapsedMillis 上次发起强制刷新的单调时钟；`< 0` = 本次会话未发起过
     */
    fun canForcePrimaryRefresh(lastForceElapsedMillis: Long, nowElapsedMillis: Long): Boolean =
        lastForceElapsedMillis < 0L ||
            nowElapsedMillis - lastForceElapsedMillis >= FORCE_REFRESH_COOLDOWN_MILLIS

    /**
     * 0.8.10（R46 / G1）：强制刷新回来的 GPS 帧是否算**真正的新解**（非缓存）。
     *
     * 四条必须同时满足（唯一判据，不得在调用方另写 if）：
     * 1. provider 是主解（GPS/GNSS）；
     * 2. `timeMillis > 0`（未知时间戳不算新解）；
     * 3. **非缓存**：`timeMillis > lastPrimaryTimeMillis`（同一帧/更早 = 缓存或重复回调，
     *    不能拿它解除降级；`lastPrimaryTimeMillis <= 0` 表示尚无记录，只看新鲜度）；
     * 4. 解龄不超 [MAX_FIX_AGE_MILLIS]（复用 [isFreshForCoordinate]）。
     *
     * ⛔ 本判据只管"刷新是否成功"；成功后的帧照常走原位置流与 NewFixGate/cachedSkip，
     * 不绕过任何下游门，也不改位置语义。
     */
    fun isFreshPrimaryRefresh(
        provider: String?,
        timeMillis: Long,
        lastPrimaryTimeMillis: Long,
        nowMillis: Long
    ): Boolean {
        if (!isPrimaryProvider(provider)) return false
        if (timeMillis <= 0L) return false
        if (lastPrimaryTimeMillis > 0L && timeMillis <= lastPrimaryTimeMillis) return false
        return isFreshForCoordinate(ageMillis(timeMillis, nowMillis))
    }

    /** 解龄（毫秒）；`timeMillis <= 0` → [AGE_UNKNOWN]；时钟回拨夹到 0。 */
    fun ageMillis(timeMillis: Long, nowMillis: Long): Long {
        if (timeMillis <= 0L) return AGE_UNKNOWN
        val age = nowMillis - timeMillis
        return if (age < 0L) 0L else age
    }

    /** 是否超过 [MAX_FIX_AGE_MILLIS]（"未知"不算超龄：与既有门禁同纪律，缺值不装结论）。 */
    fun isStale(ageMillis: Long): Boolean =
        ageMillis != AGE_UNKNOWN && ageMillis > MAX_FIX_AGE_MILLIS

    /**
     * 是否足以写坐标（EXIF 用）：必须是已知且不超 [MAX_FIX_AGE_MILLIS] 的新鲜解。
     *
     * ⛔ 未知解龄不能过：旧解最典型的就是没带可靠时间戳，不能静默写点。
     */
    fun isFreshForCoordinate(ageMillis: Long): Boolean =
        ageMillis != AGE_UNKNOWN && ageMillis >= 0L && ageMillis <= MAX_FIX_AGE_MILLIS

    /**
     * 这一帧能不能参与门/守卫/AR 位姿的**合格判定**。
     *
     * 降级帧（`degraded=true`）只进 `_location` 供屏显，绝不进 AR 估计器、
     * NewFixGate、OriginRecordWindow、OriginSampler（用户确认 1）。
     */
    fun qualifiesForGate(fix: GeoFix?): Boolean =
        fix != null && !fix.degraded && isPrimaryProvider(fix.provider)

    /**
     * 状态行/CSV/AR 同源判据（用户确认 B）：由同一帧算出"是否降级、是否可参与
     * 合格/位姿判定"两个结论，显示层与 CSV 都从 [ArOriginReadiness] 的同一字段取。
     */
    fun isDegraded(fix: GeoFix?): Boolean = fix?.degraded == true
}
