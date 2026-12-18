package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 水印设置。
 * 还原自 jadx 反编译产物 WatermarkSettings.java（componentN 顺序即字段顺序，默认值取自 write$Self 与合成构造器）。
 * itemOrder 默认顺序：CUSTOM_TEXT → DEVICE_INFO（与原产物一致）。
 */
@Serializable
data class WatermarkSettings(
    val enabled: Boolean = false,
    val saveOriginalCopy: Boolean = false,
    val text: String = "JONY外业相机",
    val showCustomText: Boolean = true,
    val showDateTime: Boolean = true,
    val showLocation: Boolean = false,
    val showAddress: Boolean = false,
    val showAltitude: Boolean = false,
    val showDirection: Boolean = false,
    val showAzimuth: Boolean = false,
    val showPitch: Boolean = false,
    val showRoll: Boolean = false,
    val showDeviceInfo: Boolean = false,
    val fontSize: Float = 14.0f,
    val textColor: WatermarkColor = WatermarkColor.WHITE,
    val backgroundColor: WatermarkColor = WatermarkColor.TRANSPARENT,
    val opacity: Float = 0.8f,
    /** 水平锚点（LEFT 对齐时即整块水印的左边缘占比，0~1）。默认与相机页小地图左边框（12dp）对齐。 */
    val positionX: Float = DEFAULT_POSITION_X,
    /** 竖直位置：整块水印的「底边」占比（0~1）。锚底边后，行数变化不会改变与画面下缘的距离。 */
    val positionY: Float = 0.84f,
    val addressLineLength: Int = 20,
    /**
     * 渲染顺序，**只负责排序**：决定各内容项谁先谁后，**不决定是否显示**。
     * 可见性 100% 由各自的 `showXxx` 开关控制（历史语义是「白名单 + 排序」，
     * 即不在列表里的项即使 showXxx=true 也不渲染，导致开关静默失效——已改掉）。
     *
     * 缺项（枚举新增过 AZIMUTH / PITCH / ROLL）由
     * [WatermarkLineBuilder.renderOrder] 在运行时按枚举顺序补到末尾，**不写回存储**。
     * 反序列化走宽松策略：已删除的枚举值会被跳过，不会拖垮整块设置。
     */
    @Serializable(with = LenientWatermarkItemTypes::class)
    val itemOrder: List<WatermarkItemType> = listOf(
        WatermarkItemType.CUSTOM_TEXT,
        WatermarkItemType.DATE_TIME,
        WatermarkItemType.LOCATION,
        WatermarkItemType.ADDRESS,
        WatermarkItemType.ALTITUDE,
        WatermarkItemType.DIRECTION,
        WatermarkItemType.AZIMUTH,
        WatermarkItemType.PITCH,
        WatermarkItemType.ROLL,
        WatermarkItemType.DEVICE_INFO
    ),
    val fontStyle: WatermarkFontStyle = WatermarkFontStyle.BOLD,
    val textEffect: WatermarkTextEffect = WatermarkTextEffect.SHADOW,
    val alignment: WatermarkAlignment = WatermarkAlignment.LEFT,
    val dateFormat: WatermarkDateFormat = WatermarkDateFormat.FULL,
    val borderStyle: WatermarkBorderStyle = WatermarkBorderStyle.NONE,
    val borderColor: WatermarkColor = WatermarkColor.WHITE,
    val shadowColor: WatermarkColor = WatermarkColor.BLACK,
    val letterSpacing: Float = 0.0f,
    val lineSpacing: Float = 1.2f,
    val cornerRadius: Float = 8.0f
) {
    companion object {
        /**
         * positionX 默认值：与相机页缩略图面板（小地图）的左边框对齐。
         * 面板 start = 12dp，取 12dp / 360dp（1080px @ density 3.0 的屏宽）≈ 0.0333；
         * 在非 360dp 屏宽的设备上与 12dp 会有 1~2dp 的偏差，属可接受范围。
         */
        const val DEFAULT_POSITION_X = 12f / 360f
    }
}
