package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 「持久化原点 → 恢复 → 渲染」整条链路的组合回归（v0.3.4）。
 *
 * ## 这条链路是新的，也是没跑过的
 *
 * 原点持久化（任务 1.2，v0.3.3）和圆点渲染（渲染批，v0.3.4）是两批独立做的。
 * 它们拼在一起才产生一条此前不存在、也从没验证过的路径：
 *
 * ```
 * 冷启动 → ArOriginPrefs.load() → ArOriginManager.updateOriginLocation()
 *        → VM.arOrigin(StateFlow) → ArSpotOverlay.origin
 *        → ArMarkerProjection.buildMarkers() → project() → 画布
 * ```
 *
 * 任何一段断了，现场看到的现象都是同一句「原点✓但圆点不出现」——
 * 而这正是花坛和桥上两次反馈的原话。所以要逐段钉：
 *
 * 1. **编解码不丢字段/不丢精度**（`ArOriginPrefs` 走 `ArOriginCodec`，纯函数可测）
 * 2. **恢复的原点被唯一写入口接受**（`isValid` 不过就会被静默拒绝，界面却仍显示沿用）
 * 3. **恢复的原点真的能进标记表并投出视锥内的点**（渲染层不再自己拼 list）
 *
 * 数值用 12-07 桥上真实设定的原点（114.4973868, 29.6074961，acc 4.07，样本 1），
 * 与 `ArOriginGateTest` 的回放数据同源——现场出问题时能直接对上 CSV。
 */
class ArOriginRestoreChainTest {

    private val lon0 = 114.4973868
    private val lat0 = 29.6074961

    /** 桥上 12:44:36 那次手动设定的原点（CSV 里 738 行在用的就是它）。 */
    private fun bridgeOrigin() = ArOrigin(
        lonDeg = lon0,
        latDeg = lat0,
        altM = 58.4,
        accuracyM = 4.07,
        sampleCount = 1,
        establishedAtMillis = 1_800_000_000_000L,
        source = ArOriginSource.MANUAL
    )

    /** 4000×3000、f=3000、主点居中。 */
    private val intrinsics = CameraIntrinsics(
        imageWidth = 4000,
        imageHeight = 3000,
        fx = 3000.0,
        fy = 3000.0,
        cx = 2000.0,
        cy = 1500.0
    )

    /** 站在原点正南 [southM] 米、朝正北、水平、相机高 100m（地面 98.5m）。 */
    private fun poseSouthOf(southM: Double) = CameraPose(
        lonDeg = lon0,
        latDeg = lat0 - southM / 111_320.0,
        altM = 100.0,
        yawDeg = 0.0,
        pitchDeg = 0.0,
        rollDeg = 0.0
    )

    // ---------------------------------------------------------------- 第 1 段：编解码

    /**
     * 落库 → 读回的每个字段必须逐位一致。
     *
     * 精度不是"差不多就行"：原点错 1m 就是全线错 1m，所以这里断言的是**位相等**
     * （`toRawBits` 往返），不是 `assertEquals(expected, actual, 1e-6)` 那种容差。
     */
    @Test
    fun `原点落库再读回逐位一致`() {
        val original = bridgeOrigin()
        val restored = ArOriginCodec.fromFields(ArOriginCodec.toFields(original))

        assertEquals(original.lonDeg.toRawBits(), restored.lonDeg.toRawBits())
        assertEquals(original.latDeg.toRawBits(), restored.latDeg.toRawBits())
        assertEquals(original.altM.toRawBits(), restored.altM.toRawBits())
        assertEquals(original.accuracyM.toRawBits(), restored.accuracyM.toRawBits())
        assertEquals(original.sampleCount, restored.sampleCount)
        assertEquals(original.establishedAtMillis, restored.establishedAtMillis)
        assertEquals(original.source, restored.source)
    }

    /**
     * 海拔/精度缺失（`NaN`）时往返仍然"缺失"。
     *
     * 用 `NaN != NaN` 的语言特性做哨兵很容易踩坑：`assertEquals(Double.NaN, x)` 永远失败。
     * 这里断言的是 `isNaN`，同时确认经纬度没被 NaN 污染——缺海拔只该影响站心高程。
     */
    @Test
    fun `缺失的海拔与精度往返后仍为缺失`() {
        val original = ArOrigin(
            lonDeg = lon0,
            latDeg = lat0,
            altM = Double.NaN,
            accuracyM = Double.NaN,
            sampleCount = 8,
            establishedAtMillis = 0L,
            source = ArOriginSource.AUTO_STATIC
        )
        val restored = ArOriginCodec.fromFields(ArOriginCodec.toFields(original))

        assertTrue("海拔应保持缺失", restored.altM.isNaN())
        assertTrue("精度应保持缺失", restored.accuracyM.isNaN())
        assertTrue("经纬度不该受影响", restored.isValid)
        assertEquals(ArOriginSource.AUTO_STATIC, restored.source)
    }

    /** 未知来源名只降级为 MANUAL，不让整条恢复失败（来源是诊断信息，不是几何）。 */
    @Test
    fun `未知来源降级为手动而不影响坐标`() {
        val restored = ArOriginCodec.fromFields(
            ArOriginCodec.toFields(bridgeOrigin()).copy(sourceName = "FUTURE_SOURCE")
        )
        assertEquals(ArOriginSource.MANUAL, restored.source)
        assertEquals(lon0.toRawBits(), restored.lonDeg.toRawBits())
    }

    /** 坏数据（经纬度 NaN）读回后 `isValid=false` → `ArOriginPrefs.load()` 会返回 null。 */
    @Test
    fun `坏坐标读回后判定为不可用`() {
        val broken = ArOriginCodec.fromFields(
            ArOriginCodec.toFields(bridgeOrigin()).copy(lonBits = Double.NaN.toRawBits())
        )
        assertFalse("NaN 经度必须判为不可用", broken.isValid)
    }

    // ---------------------------------------------------------------- 第 2 段：唯一写入口

    /**
     * 恢复必须走 `updateOriginLocation`（唯一写入口），且读回的值与落库一致。
     *
     * 若这里返回 false，`restoreArOrigin()` 会静默 `return`——面板不显示「沿用上次原点」，
     * 圆点也不会出现，但 prefs 里明明有数据。这是最难查的一种断链。
     */
    @Test
    fun `恢复的原点被唯一写入口接受`() {
        val manager = ArOriginManager()
        val restored = ArOriginCodec.fromFields(ArOriginCodec.toFields(bridgeOrigin()))

        assertTrue("合法原点必须被接受", manager.updateOriginLocation(restored))
        val current = manager.getOriginLocation()
        assertNotNull(current)
        assertEquals(lon0.toRawBits(), current!!.lonDeg.toRawBits())
        assertEquals(lat0.toRawBits(), current.latDeg.toRawBits())
    }

    /** 无效原点被拒绝，且**不覆盖**已有值（宁可保留旧原点，也不要被一次坏帧弄乱）。 */
    @Test
    fun `无效原点被拒绝且不覆盖已有值`() {
        val manager = ArOriginManager()
        assertTrue(manager.updateOriginLocation(bridgeOrigin()))

        val bad = ArOrigin(lonDeg = Double.NaN, latDeg = lat0)
        assertFalse(manager.updateOriginLocation(bad))
        assertEquals(lon0.toRawBits(), manager.getOriginLocation()!!.lonDeg.toRawBits())
    }

    // ---------------------------------------------------------------- 第 3 段：进投影

    /**
     * 恢复的原点必须真的进标记表，并投出一个**视锥内**的点。
     *
     * 站原点正南 12m、朝正北 → 原点应在正前方 12m、水平居中（u≈2000, v 在主点下方，
     * 因为标记落地面、相机高 1.5m）。断言用宽松区间：这里验的是"进了视锥、位置合理"，
     * 精确像素由 `ArMarkerProjectionTest` 负责。
     */
    @Test
    fun `恢复的原点能投影为视锥内标记`() {
        val restored = ArOriginCodec.fromFields(ArOriginCodec.toFields(bridgeOrigin()))

        val markers = ArMarkerProjection.buildMarkers(origin = restored, anchor = null)
        assertEquals("恢复的原点必须进标记表", 1, markers.size)
        assertEquals(ArMarkerKind.ORIGIN, markers[0].first)

        val screens = ArMarkerProjection.project(
            markers = markers,
            pose = poseSouthOf(12.0),
            intrinsics = intrinsics
        )
        assertEquals(1, screens.size)
        val m = screens[0]
        assertTrue("原点应判定在视锥内", m.inView)
        assertTrue("距离应≈12m，实际 ${m.distanceM}", abs(m.distanceM - 12.0) < 1.0)
        assertTrue("正北方向偏角应≈0，实际 ${m.relativeDeg}", abs(m.relativeDeg) < 3.0)
        // 水平居中：地面点比相机低 1.5m，12m 处俯角 7.1°，f=3000 → 约 373px
        assertTrue("u 应接近主点，实际 ${m.u}", abs(m.u - 2000f) < 60f)
        assertTrue("v 应在主点下方，实际 ${m.v}", m.v > 1500f && m.v < 2200f)
    }

    /** 没有原点（首次安装 / 已清空）时标记表为空——渲染层据此不画任何点。 */
    @Test
    fun `没有原点时标记表为空`() {
        assertTrue(ArMarkerProjection.buildMarkers(null, null).isEmpty())
    }

    /** 清空原点后管理器读回 null → 标记表重新为空（清空同时落库，见 clearArOrigin）。 */
    @Test
    fun `清空原点后不再有标记`() {
        val manager = ArOriginManager()
        manager.updateOriginLocation(bridgeOrigin())
        assertEquals(1, ArMarkerProjection.buildMarkers(manager.getOriginLocation(), null).size)

        manager.clear()
        assertNull(manager.getOriginLocation())
        assertTrue(ArMarkerProjection.buildMarkers(manager.getOriginLocation(), null).isEmpty())
    }

    /**
     * 原点 + 锚点同时存在时两枚都在，且**远的先画**（重合时顺序必须确定，否则会闪）。
     */
    @Test
    fun `原点与锚点共存时两枚都在且按距离排序`() {
        val origin = bridgeOrigin()
        // 锚点在原点北侧 30m：比原点（南侧 12m 看过去）更远
        val anchor = ArAnchor(
            lonDeg = lon0,
            latDeg = lat0 + 30.0 / 111_320.0,
            biasEastM = 1.0,
            biasNorthM = -1.0,
            headingDeg = 0.0,
            savedAtMillis = 1_800_000_100_000L
        )

        val markers = ArMarkerProjection.buildMarkers(origin, anchor)
        assertEquals(2, markers.size)

        val screens = ArMarkerProjection.project(
            markers = markers,
            pose = poseSouthOf(12.0),
            intrinsics = intrinsics
        )
        val ordered = ArMarkerProjection.drawOrder(screens)
        assertEquals(2, ordered.size)
        assertTrue(
            "远的必须先画，实际 ${ordered.map { it.kind to it.distanceM }}",
            ordered[0].distanceM >= ordered[1].distanceM
        )
    }
}
