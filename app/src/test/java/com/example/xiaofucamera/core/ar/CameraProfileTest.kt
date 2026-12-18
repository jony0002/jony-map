package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 相机档案：内参换算口径 + 竖直帧约定 + 变焦等效 + 非法输入降级。
 *
 * 锚点数值全部手算（不复制实现里的表达式），避免「实现改了口径、断言跟着一起错」。
 */
class CameraProfileTest {

    /** 典型手机主摄：f=4.0mm、1/2.9" 传感器 5.6×4.2mm、竖屏安装角 90°。 */
    private val phone = CameraProfile(
        focalLengthMm = 4.0,
        sensorWidthMm = 5.6,
        sensorHeightMm = 4.2,
        sensorOrientationDegrees = 90
    )

    @Test
    fun portraitIntrinsics_areExpressedInUprightFrame() {
        val intrinsics = phone.intrinsicsForPreview()!!
        // 竖屏：宽=短边 750、高=长边 1000（**不是**传感器的 1000×750）
        assertEquals(750, intrinsics.imageWidth)
        assertEquals(1000, intrinsics.imageHeight)
        // fx = focal/传感器短边·图像宽 = 4.0/4.2*750 = 714.2857
        assertEquals(714.2857, intrinsics.fx, 1e-3)
        // 方像素：fy 必须等于 fx（桌面端 fy=fl35/24·H 的口径只适用 3:2，禁用）
        assertEquals(intrinsics.fx, intrinsics.fy, 0.0)
        assertEquals(375.0, intrinsics.cx, 0.0)
        assertEquals(500.0, intrinsics.cy, 0.0)
    }

    @Test
    fun landscapeIntrinsics_useSensorWidthAsImageWidth() {
        val landscape = phone.copy(sensorOrientationDegrees = 0).intrinsicsForPreview()!!
        assertEquals(1000, landscape.imageWidth)
        assertEquals(750, landscape.imageHeight)
        // 同一颗镜头：像素尺度（mm/px）不变 → fx 与竖屏完全相同
        assertEquals(714.2857, landscape.fx, 1e-3)
    }

    @Test
    fun focal35MustNotBeUsed() {
        // 反向锚点：若误用对角线基 35mm 等效（本例 fl35≈27），fx 会是 27/36*1000=750。
        // 与正确的 714.29 相差 5%，50m 处偏 ~25px——这正是"图斑整体缩水"的症状。
        val intrinsics = phone.intrinsicsForPreview()!!
        assertTrue("fx 不应落在 35mm 宽度基换算式上", kotlin.math.abs(intrinsics.fx - 750.0) > 30.0)
    }

    @Test
    fun zoomScalesFocalLengthButNotImageSize() {
        val base = phone.intrinsicsForPreview(1.0)!!
        val doubled = phone.intrinsicsForPreview(2.0)!!
        assertEquals(base.imageWidth, doubled.imageWidth)
        assertEquals(base.imageHeight, doubled.imageHeight)
        assertEquals(base.fx * 2.0, doubled.fx, 1e-6)
        // 主点不变：变焦是裁切，不是重采样
        assertEquals(base.cx, doubled.cx, 0.0)
    }

    @Test
    fun invalidZoomFallsBackToOne() {
        val base = phone.intrinsicsForPreview()!!
        assertEquals(base.fx, phone.intrinsicsForPreview(0.0)!!.fx, 0.0)
        assertEquals(base.fx, phone.intrinsicsForPreview(-3.0)!!.fx, 0.0)
        assertEquals(base.fx, phone.intrinsicsForPreview(Double.NaN)!!.fx, 0.0)
    }

    @Test
    fun sensorOrientationNormalizedToQuarterTurns() {
        assertEquals(90, phone.copy(sensorOrientationDegrees = 450).normalizedSensorOrientation)
        assertEquals(270, phone.copy(sensorOrientationDegrees = -90).normalizedSensorOrientation)
        assertEquals(0, phone.copy(sensorOrientationDegrees = 45).normalizedSensorOrientation)
        assertEquals(180, phone.copy(sensorOrientationDegrees = 180).normalizedSensorOrientation)
    }

    @Test
    fun unusableProfileReturnsNull() {
        assertNull(phone.copy(focalLengthMm = 0.0).intrinsicsForPreview())
        assertNull(phone.copy(sensorWidthMm = -1.0).intrinsicsForPreview())
        assertNull(phone.copy(sensorHeightMm = Double.NaN).intrinsicsForPreview())
        assertFalse(phone.copy(sensorWidthMm = 0.0).isUsable)
        assertNotNull(phone.intrinsicsForPreview())
        assertTrue(phone.isUsable)
    }

    // ---------- 光学参数合理性护栏（隐含水平视场 30°~110°） ----------

    @Test
    fun impliedHorizontalFov_matchesHandComputation() {
        // 竖屏：图像宽对应传感器短边 4.2mm → 2·atan(4.2 / (2·4.0)) = 55.40°
        assertEquals(55.40, phone.baseHorizontalFovDeg, 0.01)
        // 横屏：图像宽对应长边 5.6mm → 2·atan(5.6 / 8.0) = 69.98°
        assertEquals(69.98, phone.copy(sensorOrientationDegrees = 0).baseHorizontalFovDeg, 0.01)
    }

    @Test
    fun plausibleOptics_isAccepted() {
        assertTrue(phone.isOpticsPlausible)
        assertNull(phone.opticsRejectionReason())
        assertNotNull(phone.intrinsicsForPreview())
    }

    @Test
    fun dirtyShortFocal_isRejected() {
        // 焦距读到 0.4mm（脏数据 / 参数错位）→ 视场 158°，必须判不可用而不是照画
        val dirty = phone.copy(focalLengthMm = 0.4)
        assertEquals(158.4, dirty.baseHorizontalFovDeg, 0.2)
        assertFalse(dirty.isOpticsPlausible)
        assertNull(dirty.intrinsicsForPreview())
        assertTrue(
            "拒绝原因要说清是视场越界",
            dirty.opticsRejectionReason()!!.contains("视场")
        )
    }

    @Test
    fun teleLens_isRejected() {
        // 多摄 logical camera 的焦距数组里取到长焦（12mm）→ 视场 19.9°，而预览是主摄
        val tele = phone.copy(focalLengthMm = 12.0)
        assertEquals(19.85, tele.baseHorizontalFovDeg, 0.05)
        assertFalse(tele.isOpticsPlausible)
        assertNull(tele.intrinsicsForPreview())
    }

    @Test
    fun fovBoundary_isInclusive() {
        // 恰好 30.0° 落在闭区间内（f = 4.2/(2·tan15°) ≈ 7.8371mm）
        val atMin = phone.copy(focalLengthMm = 7.837)
        assertEquals(30.0, atMin.baseHorizontalFovDeg, 0.01)
        assertTrue("恰好 30° 应判可用", atMin.isOpticsPlausible)
        // 略微超过下界即不可用
        assertFalse(phone.copy(focalLengthMm = 7.845).isOpticsPlausible)
    }

    @Test
    fun guardJudgesBaseFov_notZoomed() {
        // 变焦是数字裁切，8x 后等效视场只有约 7.6°——若护栏拿变焦后的值去判，
        // 每一次放大都会把正常的相机判成"不可用"。这里同时钉住两件事：
        val zoomedHalfTan = kotlin.math.tan(Math.toRadians(phone.baseHorizontalFovDeg / 2)) / 8.0
        val zoomedFov = Math.toDegrees(2.0 * kotlin.math.atan(zoomedHalfTan))
        assertTrue(
            "8x 后等效视场 $zoomedFov° 已低于 ${
                CameraProfile.MIN_HORIZONTAL_FOV_DEG
            }°，所以护栏必须只看基准值",
            zoomedFov < CameraProfile.MIN_HORIZONTAL_FOV_DEG
        )
        // 而基准值合理 → 8x 下仍然必须给出内参（不得被误杀）
        assertNotNull(phone.intrinsicsForPreview(8.0))
    }

    @Test
    fun rejectionReason_distinguishesMissingFromImplausible() {
        // 读不到：说"物理量"
        val missing = phone.copy(sensorWidthMm = 0.0)
        assertTrue(missing.opticsRejectionReason()!!.contains("物理量"))
        // 读到了但不像真的：说"视场"
        assertTrue(phone.copy(focalLengthMm = 0.4).opticsRejectionReason()!!.contains("视场"))
    }
}
