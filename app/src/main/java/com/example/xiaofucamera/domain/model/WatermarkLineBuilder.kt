package com.example.xiaofucamera.domain.model

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 水印文本行构建器（拍照渲染与取景预览共用）。
 *
 * 之所以抽出来：预览和成片必须严格一致，否则用户调完设置拍出来不是看到的样子。
 * 这里只做纯计算，不依赖 Android 类型，两处传入同一份参数即可得到同一批文本行。
 */
object WatermarkLineBuilder {

    fun build(
        settings: WatermarkSettings,
        nowMillis: Long = System.currentTimeMillis(),
        latitude: Double? = null,
        longitude: Double? = null,
        altitude: Double? = null,
        /** true = 海拔来自气压计估算（无卫星高度），文案写成「海拔约 xx 米」。 */
        altitudeEstimated: Boolean = false,
        azimuth: Float = 0f,
        pitch: Float = 0f,
        roll: Float = 0f,
        address: String? = null,
        deviceLabel: String? = null
    ): List<String> {
        val lines = mutableListOf<String>()
        renderOrder(settings.itemOrder).forEach { item ->
            when (item) {
                WatermarkItemType.CUSTOM_TEXT -> {
                    if (settings.showCustomText && settings.text.isNotBlank()) lines += settings.text
                }

                WatermarkItemType.DATE_TIME -> {
                    if (settings.showDateTime) {
                        lines += SimpleDateFormat(settings.dateFormat.pattern, Locale.CHINA)
                            .format(Date(nowMillis))
                    }
                }

                WatermarkItemType.LOCATION -> {
                    if (settings.showLocation && latitude != null && longitude != null) {
                        // 经纬度各占一行：挤在一行会有 30 多个字符，四行水印里最长的一段，
                        // 很容易横向顶到画面边缘（地址行同理会自动折行）。
                        lines += String.format(Locale.CHINA, "经度 %.6f", longitude)
                        lines += String.format(Locale.CHINA, "纬度 %.6f", latitude)
                    }
                }

                WatermarkItemType.ADDRESS -> {
                    if (settings.showAddress) {
                        address?.takeIf { it.isNotBlank() }?.let { raw ->
                            lines += wrapAddress(raw, settings.addressLineLength)
                        }
                    }
                }

                WatermarkItemType.ALTITUDE -> {
                    if (settings.showAltitude && altitude != null) {
                        lines += if (altitudeEstimated) {
                            // 气压计换算（已 GNSS 校准则很准，未校准只能算量级）→ 不冒充精确值
                            String.format(Locale.CHINA, "海拔约 %d 米", Math.round(altitude))
                        } else {
                            String.format(Locale.CHINA, "海拔 %.1f 米", altitude)
                        }
                    }
                }

                WatermarkItemType.DIRECTION -> {
                    if (settings.showDirection) {
                        lines += "方位 " + formatAzimuth(azimuth)
                    }
                }

                WatermarkItemType.AZIMUTH -> {
                    if (settings.showAzimuth) {
                        lines += "方位角 " + formatAzimuth(azimuth)
                    }
                }

                WatermarkItemType.PITCH -> {
                    if (settings.showPitch) {
                        lines += String.format(Locale.CHINA, "俯仰角 %.1f°", pitch)
                    }
                }

                WatermarkItemType.ROLL -> {
                    if (settings.showRoll) {
                        lines += String.format(Locale.CHINA, "横滚角 %.1f°", roll)
                    }
                }

                WatermarkItemType.DEVICE_INFO -> {
                    if (settings.showDeviceInfo) {
                        deviceLabel?.takeIf { it.isNotBlank() }?.let { lines += it }
                    }
                }
            }
        }
        return lines
    }

    /**
     * 把存储的 [WatermarkSettings.itemOrder] 补全成完整的渲染顺序。
     *
     * **语义（自本条起生效）**：`itemOrder` 只管「排序」，不管「有没有」。
     * 某个内容项是否出现在水印里，100% 由对应的 `showXxx` 开关决定。
     *
     * 为什么要补：枚举历史上删过也加过值（AZIMUTH / PITCH / ROLL 是后加的），
     * 老数据里 `itemOrder` 可能只有 8 项甚至更少。若照原样迭代，用户明明打开了
     * `showPitch`，水印却一行都不出——开关失效且毫无提示，比「顺序不对」更难排查。
     * 补全后这类数据会自动恢复，且不需要再写一次存储迁移。
     *
     * **只在运行时补，绝不落盘**（这是本方案与「迁移里补 itemOrder」的关键区别）：
     * - 序列化往返后 `itemOrder` 仍是存储时的原样，[LenientWatermarkItemTypes] 行为不变；
     * - 设置面板按存储原样展示，不会因为这里补全而凭空多出用户从未启用的条目。
     *
     * 补齐项一律**追加到末尾**（而不是按枚举顺序插回「原位」）：原位无法可靠还原，
     * 而追加至少保证已有条目的相对顺序纹丝不动 —— 用户调过的顺序不会被覆盖。
     *
     * 对已经齐全的 `itemOrder`（当前发布的默认值即 10 项齐全），
     * `entries.filterNot { it in itemOrder }` 为空，返回的序列与入参逐项相同，
     * 渲染结果与引入本函数之前完全一致。
     */
    internal fun renderOrder(itemOrder: List<WatermarkItemType>): List<WatermarkItemType> {
        val missing = WatermarkItemType.entries.filterNot { it in itemOrder }
        return if (missing.isEmpty()) itemOrder else itemOrder + missing
    }

    /**
     * 方位角 → 显示文本（带 ° 号）。
     *
     * **先按显示精度四舍五入，再归一到 [0,360)**，顺序不能反：
     * 设备静止在真北附近时读数常落在 359.95~359.999，直接 `%.1f` 会打出「360.0°」；
     * 先取模再舍入等于没做（359.96 取模还是 359.96，照样舍成 360.0）。
     * 360° 与 0° 是同一个方向，但读起来像越界值，且与相机页底栏
     * （`Math.round(azimuth) % 360`）显示的 0° 不一致。
     *
     * 预览与成片都走 [build]，这里改一次两处就同时对。
     */
    private fun formatAzimuth(azimuth: Float): String {
        val roundedTenth = Math.round(azimuth * 10f) / 10f
        val normalized = ((roundedTenth % 360f) + 360f) % 360f
        return String.format(Locale.CHINA, "%.1f°", normalized)
    }

    /**
     * 地址按每行字数折行。
     * 地址是整段文字，太长会横向溢出画面，故按 [WatermarkSettings.addressLineLength] 切分；
     * 尽量在标点处断开，读起来更自然。
     */
    fun wrapAddress(address: String, lineLength: Int): List<String> {
        val size = lineLength.coerceIn(6, 60)
        if (address.length <= size) return listOf(address)
        val result = mutableListOf<String>()
        var start = 0
        while (start < address.length) {
            var end = (start + size).coerceAtMost(address.length)
            if (end < address.length) {
                // 在窗口内最后一个标点后断开，找不到就硬切
                val window = address.substring(start, end)
                val breakAt = window.indexOfLast { it in "省市县区镇乡村路街道巷号栋楼室" }
                if (breakAt in 0 until window.lastIndex) end = start + breakAt + 1
            }
            result += address.substring(start, end)
            start = end
        }
        return result
    }
}
