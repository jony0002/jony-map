package com.example.xiaofucamera.data.photomark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 照片标记层默认态规则（v0.2.2 子项③）：
 * 只在导入完成/选中/拍照这三个一次性事件上算一次，命中热点层才落键全开，
 * 冷层返回 null（不落键，保留日后点亮的余地）。
 */
class PhotoMarkDefaultRuleTest {

    @Test
    fun hotByCapture_opensBothSwitches() {
        assertEquals(
            PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = true),
            PhotoMarkDefaultRule.defaultFlags("t10", lastCaptureLayer = "t10", selectedLayer = null)
        )
    }

    @Test
    fun hotBySelection_opensBothSwitches() {
        assertEquals(
            PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = true),
            PhotoMarkDefaultRule.defaultFlags("林场", lastCaptureLayer = "t10", selectedLayer = "林场")
        )
    }

    @Test
    fun coldLayer_returnsNull() {
        assertNull(
            PhotoMarkDefaultRule.defaultFlags(
                "t10", lastCaptureLayer = "t1500", selectedLayer = "林场"
            )
        )
    }

    @Test
    fun blankLayer_returnsNull() {
        assertNull(PhotoMarkDefaultRule.defaultFlags("", lastCaptureLayer = "", selectedLayer = ""))
    }
}
