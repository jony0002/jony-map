package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 水印配色（ARGB 打包成 Long 的颜色值）。
 * 还原自 jadx 反编译产物 WatermarkColor.java（原类带 $cachedSerializer，故标注 @Serializable）。
 */
@Serializable
enum class WatermarkColor(val displayName: String, val colorValue: Long) {
    WHITE("白色", 4294967295L),
    BLACK("黑色", 4278190080L),
    RED("红色", 4294901760L),
    GREEN("绿色", 4278255360L),
    BLUE("蓝色", 4278190335L),
    YELLOW("黄色", 4294967040L),
    ORANGE("橙色", 4294936576L),
    CYAN("青色", 4278255615L),
    MAGENTA("品红", 4294902015L),
    PINK("粉色", 4294948545L),
    PURPLE("紫色", 4287852763L),
    GOLD("金色", 4294956800L),
    SILVER("银色", 4290822336L),
    GRAY("灰色", 4286611584L),
    TRANSPARENT("透明", 0L)
}
