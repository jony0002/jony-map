package com.example.xiaofucamera.data.photomark

/**
 * 照片标记层「新图层默认态」规则（v0.2.2 子项③，纯函数可单测）。
 *
 * 批复口径：默认规则**在导入完成时算一次**（防面板开关随视角抖动），
 * 判定热点层 = 「最近拍照的层」或「最近选中的层」。
 *
 * 返回 null 表示**不落键**（读默认 false/false，与落键等价，但保留未登记状态，
 * 让该层日后首次成为热点时仍能按规则点亮一次）；返回全开即落键定格。
 */
object PhotoMarkDefaultRule {

    fun defaultFlags(
        layerBase: String,
        lastCaptureLayer: String?,
        selectedLayer: String?,
    ): PhotoMarkLayerKeys.Flags? {
        if (layerBase.isBlank()) return null
        val hot = layerBase == lastCaptureLayer || layerBase == selectedLayer
        return if (hot) PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = true) else null
    }
}
