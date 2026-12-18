package com.example.xiaofucamera.core.ar

/**
 * 原点门单一会话（V1.5-004 / P0-2 §4.3；12-15 R30 拍板）。
 *
 * 持有三样**会话级**状态，由 ViewModel 唯一持有、界面只读同一份结论：
 *
 * - [fixHistory]：最近的新解样本（R7 质量门输入；窗口按"最近 5 个新解"截取）；
 * - [latch]：质量门保持期（甲，12-14 / R12）；
 * - [renderGuard]：渲染侧跳变冻结守卫（P0-1，Q7）——含"上个好位置"缓存，
 *   **切页/组合重建不丢**（R24 收口：重建首帧不再一次性放行残差）；
 *   进程重启即清空（不持久化）。
 *
 * ⛔ 防两裁判：`ArSpotOverlay` 的本地 `remember { FixSampleHistory() }` /
 * `remember { OriginQualityLatch() }` / `remember { ThawRenderGuard() }` 已删除——
 * remember 会在切页时清零，那正是 R24"切回地图再回来首帧跳 9.9m"的根源。
 * `setArOriginHere()` 写入前也读同一份 [fixHistory] 结论（不另起判定）。
 *
 * 换原点/清原点：**不调 [renderGuard].reset**——缓存存的是绝对经纬度，
 * 不依赖世界系（§3.4 自查表）；估计器/稳定器按各自的原点变更键单独 reset。
 */
class OriginGateSession {

    /** 最近的新解样本（R7 质量门输入；`add` 按 wallMillis 去重）。 */
    val fixHistory = FixSampleHistory()

    /** 质量门保持期（甲）。 */
    val latch = OriginQualityLatch()

    /** 渲染侧跳变冻结守卫（P0-1）+ 会话级"上个好位置"缓存。 */
    val renderGuard = ThawRenderGuard()
}
