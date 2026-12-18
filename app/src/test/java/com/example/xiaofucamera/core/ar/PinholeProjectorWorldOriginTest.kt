package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 固定世界原点（v0.4.0）的钉子：**换基准不能换结果**。
 *
 * ## 这批测试在防什么
 *
 * 把 ENU 基准从相机换成固定原点，是一次数**学等价**的变换——两种基准必须给出
 * 同一幅画面。既然画面不变，就不能用"看着更准"来验收，只能用**数值等价**来钉。
 * 一旦哪天有人把 `worldToCam` 当成单位阵、或者忘了减 `camEnu`，画面会在
 * "看着差不多"的范围内慢慢歪掉，这类错靠肉眼是抓不住的。
 *
 * 三个判据：
 * 1. **等价性**：同一 pose / 同一几何，两种基准的相机系坐标差 < 1mm；
 * 2. **量级分层**：原点离相机 100m 与 1km 都要成立——1km 那条是专门的杀手测试，
 *    不做旋转修正的话偏差约 0.16m（1km × 1.6e-4 rad），会被它抓出来；
 * 3. **退化**：`worldOrigin = null` 或原点非法时，必须**逐位**回到 v0.3.9 行为。
 */
class PinholeProjectorWorldOriginTest {

    private val intrinsics: CameraIntrinsics =
        CameraIntrinsics.fromPhysical(
            focalMm = 4.0,
            sensorWidthMm = 5.6,
            imageWidth = 1920,
            imageHeight = 1440
        )!!

    private val camLon = 114.0
    private val camLat = 30.0
    private val camAlt = 1.5
    private val groundAlt = 0.0

    private val pose = CameraPose.of(
        lonDeg = camLon, latDeg = camLat, altM = camAlt,
        yawDeg = 0.0, pitchDownDeg = 0.0
    )

    /** 原点在相机正北 [northM] 米处（同经度、同高程基准）。 */
    private fun originNorthOfCamera(northM: Double): ArOrigin {
        val ll = GeoMath.offsetMeters(camLon, camLat, eastM = 0.0, northM = northM)
        return ArOrigin(lonDeg = ll[0], latDeg = ll[1], altM = 0.0, accuracyM = 4.0)
    }

    private fun pointsAroundCamera(): List<GeoPoint> = listOf(
        // 正前方 50m 的图上点
        GeoPoint(camLon, camLat, groundAlt).let {
            val ll = GeoMath.offsetMeters(camLon, camLat, 0.0, 50.0)
            GeoPoint(ll[0], ll[1], groundAlt)
        },
        // 右前方（东 20m、北 30m）
        GeoMath.offsetMeters(camLon, camLat, 20.0, 30.0).let {
            GeoPoint(it[0], it[1], groundAlt)
        },
        // 远处 800m
        GeoMath.offsetMeters(camLon, camLat, 0.0, 800.0).let {
            GeoPoint(it[0], it[1], groundAlt)
        }
    )

    private fun projectorWith(origin: ArOrigin?): PinholeProjector = PinholeProjector(
        pose = pose,
        intrinsics = intrinsics,
        groundAltM = groundAlt,
        worldOrigin = origin
    )

    // ------------------------------------------------------------------
    // 1. 等价性
    // ------------------------------------------------------------------

    /** 原点离相机 100m：两种基准的相机系坐标差必须在毫米以下。 */
    @Test
    fun `百米的原点与相机基准等价到毫米`() {
        val legacy = projectorWith(null)
        val world = projectorWith(originNorthOfCamera(100.0))
        var maxDiff = 0.0
        for (p in pointsAroundCamera()) {
            val a = legacy.toCameraSpace(p)
            val b = world.toCameraSpace(p)
            for (i in 0..2) maxDiff = maxOf(maxDiff, abs(a[i] - b[i]))
        }
        assertTrue("百米处最大偏差 %.6fm 超限".format(maxDiff), maxDiff < 1e-3)
    }

    /**
     * 原点离相机 1km：**杀手测试**。
     *
     * 若 `worldToCam` 退化成单位阵，此处偏差约 `1000m × 1.6e-4 = 0.16m`，
     * 远超 1mm 门槛 → 直接红。这就是"严格旋转"这条实现选择的唯一证据。
     */
    @Test
    fun `千米的原点仍是毫米级_单位阵会被这条抓住`() {
        val legacy = projectorWith(null)
        val world = projectorWith(originNorthOfCamera(1000.0))
        var maxDiff = 0.0
        for (p in pointsAroundCamera()) {
            val a = legacy.toCameraSpace(p)
            val b = world.toCameraSpace(p)
            for (i in 0..2) maxDiff = maxOf(maxDiff, abs(a[i] - b[i]))
        }
        assertTrue("千米处最大偏差 %.6fm 超限（>1mm 说明世界→相机旋转没做）".format(maxDiff), maxDiff < 1e-3)
    }

    /** 最终像素同样要等价：不只是中间量对得上。 */
    @Test
    fun `像素级等价_两种基准投影到同一位置`() {
        val legacy = projectorWith(null)
        val world = projectorWith(originNorthOfCamera(300.0))
        for (p in pointsAroundCamera()) {
            val a = legacy.projectPoint(p)!!
            val b = world.projectPoint(p)!!
            assertEquals("u 差 %.4f".format(abs(a.u - b.u)), a.u, b.u, 0.01f)
            assertEquals("v 差 %.4f".format(abs(a.v - b.v)), a.v, b.v, 0.01f)
            assertEquals("depth 差", a.depthM, b.depthM, 0.01f)
        }
    }

    // ------------------------------------------------------------------
    // 2. 相机是"被投影的对象"
    // ------------------------------------------------------------------

    /** 相机在原点正南 100m → 世界系位置应是 (0, −100, 1.5)，与它在哪无关地可读出。 */
    @Test
    fun `相机在世界系中的位置就是它相对原点的位移`() {
        val enu = projectorWith(originNorthOfCamera(100.0)).cameraEnuMeters()
        assertEquals("东向应为 0", 0.0, enu[0], 0.05)
        assertEquals("北向应为 −100m", -100.0, enu[1], 0.05)
        assertEquals("高程差 1.5m", 1.5, enu[2], 0.05)
    }

    /**
     * 几何在世界系里**不动**，动的只有相机。
     *
     * 场景：图斑就在原点处，相机先站在原点南 100m（朝北看），再移动到南 10m。
     * 两次的沿轴深度应分别是 ≈100m 与 ≈10m——这既是"相机被投影"的证据，
     * 也是 PositionStabilizer 从"冻结经纬度"改成"冻结相机平移量"之后必须成立的前提。
     */
    @Test
    fun `相机靠近时只有相机移动_几何深度按差值缩小`() {
        val origin = originNorthOfCamera(100.0)
        val target = GeoPoint(origin.lonDeg, origin.latDeg, groundAlt)

        val farPose = pose
        // 用 offsetMeters 精确构造"北移 90m"的机位：直接写 lat+0.00081 会带着
        // 纬度每度长度（30°N 约 110852m）的换算误差，实测差 89.79 而不是 90.00，
        // 让人误以为是投影错了。夹具自己先精确，断言才配叫钉子。
        val nearLl = GeoMath.offsetMeters(camLon, camLat, eastM = 0.0, northM = 90.0)
        val nearPose = CameraPose.of(
            lonDeg = nearLl[0], latDeg = nearLl[1], altM = camAlt,
            yawDeg = 0.0, pitchDownDeg = 0.0
        )
        val farDepth = PinholeProjector(farPose, intrinsics, groundAlt, worldOrigin = origin)
            .toCameraSpace(target)[2]
        val nearDepth = PinholeProjector(nearPose, intrinsics, groundAlt, worldOrigin = origin)
            .toCameraSpace(target)[2]

        assertEquals("第一次应距图斑约 100m", 100.0, farDepth, 0.5)
        assertEquals("移近 90m 后应剩约 10m", 10.0, nearDepth, 0.5)
        assertEquals("两次差应等于位移量", 90.0, farDepth - nearDepth, 0.2)
    }

    // ------------------------------------------------------------------
    // 3. 退化：未设原点必须逐位回到 v0.3.9
    // ------------------------------------------------------------------

    /** `worldOrigin = null`：相机恒在原点，且与不带该参数的构造逐位一致。 */
    @Test
    fun `未设原点时相机恒在坐标系原点`() {
        val enu = projectorWith(null).cameraEnuMeters()
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0), enu, 0.0)
        // 逐位：同一输入，新老构造（不传 worldOrigin）必须一模一样
        val legacyCtor = PinholeProjector(pose = pose, intrinsics = intrinsics, groundAltM = groundAlt)
        val p = pointsAroundCamera()[1]
        assertArrayEquals(legacyCtor.toCameraSpace(p), projectorWith(null).toCameraSpace(p), 0.0)
    }

    /**
     * 非法原点（NaN 经纬度）必须当作"没有原点"，不能拿 NaN 去算 ENU。
     *
     * 之所以单独钉：`ArOrigin.isValid` 只看经纬度有限，而库存在恢复路径上
     * 出现过 `latM/lonDeg` 为 NaN 的占位对象；若这里不做退化，
     * 整套投影会静默变成 NaN，画面表现为"图斑消失"而不是报错。
     */
    @Test
    fun `非法原点退化为相机基准而不是产生 NaN`() {
        val broken = ArOrigin(lonDeg = Double.NaN, latDeg = Double.NaN, altM = 0.0)
        val p = pointsAroundCamera()[0]
        val a = projectorWith(null).toCameraSpace(p)
        val b = projectorWith(broken).toCameraSpace(p)
        assertArrayEquals(a, b, 0.0)
        assertTrue("不能出 NaN", b.all { it.isFinite() })
        // 相机位置也要干净
        assertArrayEquals(doubleArrayOf(0.0, 0.0, 0.0), projectorWith(broken).cameraEnuMeters(), 0.0)
    }

    /** 原点缺高程（NaN）时按 0 处理，且水平分量不受影响。 */
    @Test
    fun `原点缺高程时按零处理_水平仍然等价`() {
        val withAlt = originNorthOfCamera(100.0).copy(altM = 0.0)
        val noAlt = originNorthOfCamera(100.0).copy(altM = Double.NaN)
        val p = pointsAroundCamera()[2]
        val u = PinholeProjector(pose, intrinsics, groundAlt, worldOrigin = withAlt).toCameraSpace(p)
        val v = PinholeProjector(pose, intrinsics, groundAlt, worldOrigin = noAlt).toCameraSpace(p)
        // 高程站心取 0，两者应当逐位一致
        assertArrayEquals(u, v, 0.0)
        // 相机相对原点的高程差也应仍是 1.5（相机 1.5 − 原点 0）
        val enu = PinholeProjector(pose, intrinsics, groundAlt, worldOrigin = noAlt).cameraEnuMeters()
        assertEquals(1.5, enu[2], 0.05)
        assertTrue(hypot(enu[0], enu[1]) > 99.0)
    }
}
