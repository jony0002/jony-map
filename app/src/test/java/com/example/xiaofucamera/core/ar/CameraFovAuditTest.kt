package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FOV 校验（D2.5 任务 1）。
 *
 * 锚定两件事：
 * 1. **同比例预览**（4:3 传感器 + 4:3 预览）时虚拟视场必须与物理视场逐位相等 —— 差 0；
 * 2. **被裁切的预览**（16:9）必须被识别出来，且结论行写明"裁切"。
 *
 * 这条判据的意义：视场不一致的表现是"整层缩放"，与朝向无关、掉头后照样歪，
 * 肉眼无法与磁偏差区分。没有这条数字，现场会把 FOV 问题误判成"磁异常"。
 */
class CameraFovAuditTest {

    private companion object {
        /** 典型手机主摄：4:3、安装角 90°（竖屏）。 */
        val PROFILE = CameraProfile(
            focalLengthMm = 4.0,
            sensorWidthMm = 5.6,
            sensorHeightMm = 4.2,
            sensorOrientationDegrees = 90
        )

        const val ACTIVE_W = 4032
        const val ACTIVE_H = 3024
    }

    @Test
    fun `4比3预览_视场一致且差为零`() {
        val intrinsics = PROFILE.intrinsicsForPreview(1.0)!!
        val audit = CameraFovAudit.audit(
            focalLengthMm = PROFILE.focalLengthMm,
            sensorWidthMm = PROFILE.sensorWidthMm,
            sensorHeightMm = PROFILE.sensorHeightMm,
            sensorOrientationDegrees = PROFILE.sensorOrientationDegrees,
            previewWidth = 1632,
            previewHeight = 1224,
            activeArrayWidth = ACTIVE_W,
            activeArrayHeight = ACTIVE_H,
            intrinsics = intrinsics
        )
        assertFalse(audit.croppedAt1x)
        assertTrue(audit.consistent)
        assertEquals(0.0, audit.fovDeltaDeg, 1e-6)
        // 竖屏虚拟水平视场 = 传感器短边视场
        assertEquals(audit.physicalVerticalFovDeg, audit.virtualHorizontalFovDeg, 1e-6)
        // 4:3 传感器短边 4.2mm、焦距 4.0mm → 2·atan(4.2/8) ≈ 55.41°
        assertEquals(55.408, audit.virtualHorizontalFovDeg, 0.01)
        assertTrue(audit.verdictText().startsWith("FOV 已排除"))
    }

    @Test
    fun `16比9预览被判为裁切`() {
        val intrinsics = PROFILE.intrinsicsForPreview(1.0)!!
        val audit = CameraFovAudit.audit(
            focalLengthMm = PROFILE.focalLengthMm,
            sensorWidthMm = PROFILE.sensorWidthMm,
            sensorHeightMm = PROFILE.sensorHeightMm,
            sensorOrientationDegrees = PROFILE.sensorOrientationDegrees,
            previewWidth = 1920,
            previewHeight = 1080,
            activeArrayWidth = ACTIVE_W,
            activeArrayHeight = ACTIVE_H,
            intrinsics = intrinsics
        )
        assertTrue(audit.croppedAt1x)
        assertFalse(audit.consistent)
        assertTrue(audit.verdictText().contains("裁切"))
        // 日志行必须带结论与两个比例，现场一条 logcat 就能判
        val line = audit.logText()
        assertTrue(line.contains("1x裁切=是"))
        assertTrue(line.contains("结论="))
    }

    @Test
    fun `内参不可用时不谎称一致`() {
        val audit = CameraFovAudit.audit(
            focalLengthMm = PROFILE.focalLengthMm,
            sensorWidthMm = PROFILE.sensorWidthMm,
            sensorHeightMm = PROFILE.sensorHeightMm,
            sensorOrientationDegrees = PROFILE.sensorOrientationDegrees,
            previewWidth = 0,
            previewHeight = 0,
            activeArrayWidth = 0,
            activeArrayHeight = 0,
            intrinsics = null
        )
        assertTrue(audit.fovDeltaDeg.isNaN())
        assertFalse(audit.consistent)
        assertTrue(audit.verdictText().contains("无法校验"))
    }
}
