package com.example.xiaofucamera.core.ar

/**
 * 朝向来源模式（D2.5 任务 2 的调试开关）。
 *
 * | 模式 | 传感器 | 绝对基准 | 抗磁干扰 | 长期稳定性 |
 * |---|---|---|---|---|
 * | [MAGNETIC] | `TYPE_ROTATION_VECTOR`（磁+陀螺+加速度） | 磁北（全局绝对） | 差（钢结构/车辆） | 无漂移 |
 * | [GYRO] | `TYPE_GAME_ROTATION_VECTOR`（陀螺+加速度） | 启动时任意 → 需初始对齐 | **强** | 缓慢漂移（用 GNSS 轨迹校） |
 *
 * 现场"桥上歪、开阔处正"指向磁畸变，因此默认推荐 [GYRO]；但**默认值不改**，
 * 仍由用户/调试开关选择——旧路径行为必须保持不变（任务 2 的硬约束）。
 */
enum class HeadingMode(
    /** 界面完整名。 */
    val label: String,
    /** 角标一行短名（角标宽度只有约 110dp）。 */
    val badgeLabel: String
) {
    MAGNETIC("磁力计（旧路径）", "磁"),
    GYRO("无磁陀螺（推荐）", "陀螺");

    companion object {
        fun fromName(raw: String?): HeadingMode =
            values().firstOrNull { it.name == raw } ?: MAGNETIC
    }
}
