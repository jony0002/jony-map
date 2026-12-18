package com.example.xiaofucamera.core

/**
 * 地图首屏（栈底）系统返回键规则（块1，R1 补：不误退）。
 *
 * 口径：地图首屏按系统返回键 = **双击退出确认**（2 秒内再按一次才真正退出）；
 * 首次只提示不退出；其它页面/导航栈中有上一页时返回仍走系统默认回退，不受本规则影响。
 */
object MapExitRules {

    /** 双击确认窗口（毫秒）：首按与第二按间隔 <= 该值才退出。 */
    const val DOUBLE_BACK_WINDOW_MS: Long = 2000L

    /** 首次返回提示文案。 */
    const val EXIT_HINT: String = "再按一次退出 JonyMap"

    /** 是否满足退出条件：必须已有首按（>0）且间隔在 [0, window] 内（时钟回拨不误判为退出）。 */
    fun shouldExit(
        lastPressAt: Long,
        now: Long,
        windowMs: Long = DOUBLE_BACK_WINDOW_MS,
    ): Boolean = lastPressAt > 0L && now >= lastPressAt && now - lastPressAt <= windowMs
}
