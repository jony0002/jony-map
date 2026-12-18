package com.example.xiaofucamera.core.ar

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 位置锁定模式的持久化（任务 7 / 7.4 的「锁线」开关）。
 *
 * ## 为什么这个要跨启动保持，而平移/高度不保持
 *
 * - 平移与高度是**这一场、这一块地**的偏差，换地必变，存下来只会变成新的错误；
 * - 锁定模式是**使用习惯**（"我习惯站着看时把线锁住"），与地块无关，
 *   每次重启都要重新点一遍等于没做这个开关。
 *
 * 默认 [PositionLockMode.HYBRID]：它是唯一"既不动手也不丢精度"的模式，
 * 也是任务书 7.4 的默认口径。
 */
class PositionLockPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(fromName(prefs.getString(KEY_MODE, null)))

    val mode: StateFlow<PositionLockMode> = _mode.asStateFlow()

    fun set(mode: PositionLockMode) {
        if (_mode.value == mode) return
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _mode.value = mode
    }

    companion object {
        private const val PREFS_NAME = "ar_position_lock"
        private const val KEY_MODE = "mode"

        /** 名字 → 枚举；未知/空 → HYBRID（不抛异常：旧版本的键值不该让 AR 页崩）。 */
        fun fromName(name: String?): PositionLockMode =
            PositionLockMode.entries.firstOrNull { it.name == name } ?: PositionLockMode.HYBRID
    }
}
