package com.example.xiaofucamera.core.ar

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 3D 桥面基准点的持久化（v0.2.6 / P0-2）。
 *
 * ## 为什么必须持久化
 *
 * 基准点标的是"这个桥的桥面在哪"。不持久化的话，每次启动都要重新站到桥面上标一次，
 * 而每次标定都吃一次 GPS 高程噪声（±3~10m）——**同一个桥，每次启动 3D 线的高度都不一样**，
 * 现场会直接判成"3D 管线坏了"。
 *
 * 存下来之后：标一次、当天全天有效，跨启动一致。
 *
 * ## 与 [HeadingCalibrationPrefs] 的区别
 *
 * 朝向补偿带"场地作用域"四道门槛（时长/位置/磁档位/有无定位），因为罗盘偏差会随
 * 磁环境变；基准点**不做这套判定**——它只对当前这座桥有意义，换场地时用户自己会
 * 重新标（面板上显示"距此 X m"，异地一眼就能看出来）。
 *
 * 单独一个 SharedPreferences 文件（`ar_bridge_datum`）：归零朝向不该顺手清掉桥面基准。
 */
class BridgeDatumPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    private val _datum = MutableStateFlow(read())
    val datum: StateFlow<BridgeDatum?> = _datum.asStateFlow()

    private fun read(): BridgeDatum? = BridgeDatumCodec.decode { key ->
        prefs.getString(key, null)
    }

    /** 写入（覆盖）并广播。 */
    fun set(datum: BridgeDatum) {
        if (!datum.isUsable) {
            Log.w(TAG, "3D 桥面基准：拒绝写入非有限高程 ${datum.altitudeM}")
            return
        }
        val encoded = BridgeDatumCodec.encode(datum)
        prefs.edit().apply {
            encoded.forEach { (k, v) -> putString(k, v) }
        }.apply()
        _datum.value = datum
        Log.i(
            TAG,
            "3D 桥面基准：已标定 ${"%+.2f".format(datum.altitudeM)}m" +
                "（${"%.6f".format(datum.latDeg)}, ${"%.6f".format(datum.lonDeg)}）"
        )
    }

    /** 清除（回到"跟随相机高程"的默认口径）。 */
    fun clear() {
        prefs.edit().clear().apply()
        _datum.value = null
        Log.i(TAG, "3D 桥面基准：已清除（3D 线改为跟随相机高程，最稳但不可跨启动对位）")
    }

    private companion object {
        const val TAG = "XC_Render"
        const val FILE_NAME = "ar_bridge_datum"
    }
}
