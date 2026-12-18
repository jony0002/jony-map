package com.example.xiaofucamera.data.persistence

import android.content.Context

/**
 * 分桶渲染开关（r56c）——**现场回退用**，默认开。
 *
 * ## 为什么要有它
 *
 * 分桶把「同样式要素合并成一条 Path」后，绘制语义与 r55 的逐要素路径**应该**
 * 逐像素一致，但这是"应该"，不是"必然"：桶键漏一个样式字段、子路径没 `moveTo`
 * 起新段，都会表现成"线连错了/颜色串了"。现场一旦发现图斑画错，
 * 关掉这个开关就立刻回到 r55 的逐要素绘制（慢，但一定对），
 * 不必等新包——这是方案 §5 的回退判据，也是保真 A/B 对比的手段。
 *
 * 与 `MapLayerFormatPrefs`（v1/v2 落盘格式）同一套路：SharedPreferences + 设置页开关。
 */
object MapRenderPrefs {

    private const val PREF_NAME = "app_settings"
    private const val KEY_BUCKETS = "map_render_buckets"

    /** true = 分桶渲染（默认）；false = 逐要素绘制（r55 行为）。 */
    fun isBucketsEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_BUCKETS, true)

    fun setBucketsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(KEY_BUCKETS, enabled).apply()
    }
}
