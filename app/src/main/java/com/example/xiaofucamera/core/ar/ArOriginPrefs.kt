package com.example.xiaofucamera.core.ar

import android.content.Context

/**
 * 世界原点的**持久化**（任务 1.2，2026-12-07）。
 *
 * ## 为什么原点必须跨启动保持
 *
 * 12-07 桥上实测：原点 12:44:36 设上后，整个下午的几何都相对它表达（738 行在用）。
 * 但只要进程被杀，[ArOriginManager] 是纯内存的，原点就没了——重开 app 只能重采。
 * 而重采恰恰是当天最脆的一环：桥上钢构多径 → 芯片解算粘滞 → 采原点卡 30% 死锁超 5 分钟。
 * 也就是说"每次启动都要重采"= "每次启动都可能卡死"。
 *
 * 与朝向偏移（[HeadingCalibrationPrefs]）的区别：那个是**设备/环境属性**，
 * 换了场地就不该沿用，所以配了 12 小时/200m/磁档位三道门槛；
 * 原点是**这一场作业的基准**，沿用与否由用户按「原点」重设决定——
 * 用户的裁定是"默认沿用，手动重设入口保留"，所以这里不做自动失效判定，
 * 只把"上次是什么时候设的、精度多少"原样写进日志与面板，让人自己判断。
 *
 * ## 为什么用 `toRawBits` 而不是 `putFloat`
 *
 * `HeadingCalibrationPrefs` 存经纬度用 `putFloat`——float 只有 ~7 位有效数字，
 * 经度 114.4973868 转 float 后误差约 1e-5°（≈1m）。朝向偏移存 float 无所谓（0.1° 级），
 * 但**原点错 1m 就是全线错 1m**，所以这里按 double 原始位存 long，逐位无损。
 */
class ArOriginPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * 读上次持久化的原点；没有/不合法 → `null`。
     *
     * 合法性用 [ArOrigin.isValid] 判（经纬度有限且在范围内）——坏数据只该导致
     * "回到未设原点"，不该让 AR 页崩掉。
     */
    fun load(): ArOrigin? {
        if (!prefs.contains(KEY_LON_BITS)) return null
        val fields = ArOriginCodec.ArOriginFields(
            lonBits = prefs.getLong(KEY_LON_BITS, 0L),
            latBits = prefs.getLong(KEY_LAT_BITS, 0L),
            altBits = prefs.getLong(KEY_ALT_BITS, Double.NaN.toRawBits()),
            accBits = prefs.getLong(KEY_ACC_BITS, Double.NaN.toRawBits()),
            sampleCount = prefs.getInt(KEY_SAMPLE_COUNT, 1),
            establishedAtMillis = prefs.getLong(KEY_ESTABLISHED_AT, 0L),
            sourceName = prefs.getString(KEY_SOURCE, null) ?: ""
        )
        val origin = ArOriginCodec.fromFields(fields)
        return if (origin.isValid) origin else null
    }

    /** 写一个已接受的原点（手动/自动都走这里）。 */
    fun save(origin: ArOrigin) {
        if (!origin.isValid) return
        val f = ArOriginCodec.toFields(origin)
        prefs.edit()
            .putLong(KEY_LON_BITS, f.lonBits)
            .putLong(KEY_LAT_BITS, f.latBits)
            .putLong(KEY_ALT_BITS, f.altBits)
            .putLong(KEY_ACC_BITS, f.accBits)
            .putInt(KEY_SAMPLE_COUNT, f.sampleCount)
            .putLong(KEY_ESTABLISHED_AT, f.establishedAtMillis)
            .putString(KEY_SOURCE, f.sourceName)
            .apply()
    }

    /** 清空（用户点「清空原点」→ 退回纯 GPS 行为，下次启动也不该再恢复）。 */
    fun clear() {
        prefs.edit().clear().apply()
    }

    private companion object {
        const val PREFS_NAME = "ar_origin"
        const val KEY_LON_BITS = "lon_bits"
        const val KEY_LAT_BITS = "lat_bits"
        const val KEY_ALT_BITS = "alt_bits"
        const val KEY_ACC_BITS = "acc_bits"
        const val KEY_SAMPLE_COUNT = "sample_count"
        const val KEY_ESTABLISHED_AT = "established_at"
        const val KEY_SOURCE = "source"
    }
}

/**
 * 原点的**存储编解码**（纯 JVM，可单测）。
 *
 * 抽出来的原因：`SharedPreferences` 要 `Context`，JVM 单测碰不到，而"恢复后圆点不出现"
 * 恰恰可能是这里丢字段/丢精度造成的（例如误用 `putFloat`）。把编解码摊成纯函数后，
 * 「写 → 读 → 接受 → 可投影」整条恢复链路都能在单测里跑完。
 */
internal object ArOriginCodec {

    /** 一份原点的落库形态（字段与 `SharedPreferences` 的键一一对应）。 */
    internal data class ArOriginFields(
        val lonBits: Long,
        val latBits: Long,
        val altBits: Long,
        val accBits: Long,
        val sampleCount: Int,
        val establishedAtMillis: Long,
        val sourceName: String
    )

    fun toFields(origin: ArOrigin): ArOriginFields = ArOriginFields(
        lonBits = origin.lonDeg.toRawBits(),
        latBits = origin.latDeg.toRawBits(),
        altBits = origin.altM.toRawBits(),
        accBits = origin.accuracyM.toRawBits(),
        sampleCount = origin.sampleCount,
        establishedAtMillis = origin.establishedAtMillis,
        sourceName = origin.source.name
    )

    fun fromFields(f: ArOriginFields): ArOrigin = ArOrigin(
        lonDeg = Double.fromBits(f.lonBits),
        latDeg = Double.fromBits(f.latBits),
        altM = Double.fromBits(f.altBits),
        accuracyM = Double.fromBits(f.accBits),
        sampleCount = f.sampleCount,
        establishedAtMillis = f.establishedAtMillis,
        // 未知来源只降级为 MANUAL，不让整条恢复失败：来源是诊断信息，不是几何
        source = runCatching { ArOriginSource.valueOf(f.sourceName) }
            .getOrDefault(ArOriginSource.MANUAL)
    )
}
