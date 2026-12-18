package com.example.xiaofucamera.core.ar

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 朝向模式持久化（调试开关要跨启动保持，否则每次重启都得重新点）。
 *
 * 与 [HeadingCalibrationPrefs] 分开存：那是"值"，这是"模式"。
 * 混在一个键空间里会让"归零"顺手把模式也清了——归零不该改变走哪条路径。
 */
class HeadingModePrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _mode = MutableStateFlow(
        HeadingMode.fromName(prefs.getString(KEY_MODE, null))
    )

    /** 当前模式。 */
    val mode: StateFlow<HeadingMode> = _mode.asStateFlow()

    /** 写入模式（幂等；值不变时不重复写盘）。 */
    fun set(mode: HeadingMode) {
        if (_mode.value == mode) return
        prefs.edit().putString(KEY_MODE, mode.name).apply()
        _mode.value = mode
    }

    private companion object {
        const val PREFS_NAME = "ar_heading_mode"
        const val KEY_MODE = "mode"
    }
}
