package com.example.xiaofucamera.domain.model

import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.TimeZone

/**
 * [WatermarkLineBuilder] 的纯 JVM 单测（不依赖 Robolectric / 模拟器）。
 *
 * 覆盖本轮 itemOrder 语义变更：
 * - 缺项的数据要能在运行时补全（缺什么开什么就必须渲染出来）；
 * - 齐全的数据渲染结果必须与「改造前逐项一致」——用写死的期望值当金标准；
 * - 补全只发生在运行时，序列化往返后 itemOrder 保持存储原样。
 */
class WatermarkLineBuilderTest {

    private lateinit var originalZone: TimeZone

    /** 固定时间戳 = 2023-11-15 06:13:20 (UTC+8)，配合固定时区让日期行可写死。 */
    private val fixedNow = 1_700_000_000_000L

    /** 当前发布的默认顺序：10 项齐全。 */
    private val fullOrder: List<WatermarkItemType> = WatermarkItemType.entries.toList()

    @Before
    fun pinTimeZone() {
        originalZone = TimeZone.getDefault()
        // 日期行的字符串依赖默认时区，不固定的话同一份断言在 CI / 本机结果不同。
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
    }

    @After
    fun restoreTimeZone() {
        TimeZone.setDefault(originalZone)
    }

    /** 全部开关打开，且所有可选入参都给满：保证「开了就有行」，断言才有意义。 */
    private fun allOn(itemOrder: List<WatermarkItemType>) = WatermarkSettings(
        enabled = true,
        text = "JONY外业相机",
        showCustomText = true,
        showDateTime = true,
        showLocation = true,
        showAddress = true,
        showAltitude = true,
        showDirection = true,
        showAzimuth = true,
        showPitch = true,
        showRoll = true,
        showDeviceInfo = true,
        itemOrder = itemOrder
    )

    private fun build(settings: WatermarkSettings): List<String> = WatermarkLineBuilder.build(
        settings = settings,
        nowMillis = fixedNow,
        latitude = 29.123456,
        longitude = 113.654321,
        altitude = 123.4,
        azimuth = 45.0f,
        pitch = 1.5f,
        roll = -2.5f,
        address = "湖北省咸宁市通山县九宫山镇船埠村",
        deviceLabel = "HUAWEI MHA-AL00"
    )

    // ------------------------------------------------------------------
    // 用例 1：itemOrder 缺 2 项 + 对应 showXxx=true → 缺项追加到末尾
    // ------------------------------------------------------------------
    @Test
    fun `缺项时按 showXxx 渲染出全部内容且缺项追加末尾`() {
        val missing = listOf(WatermarkItemType.ADDRESS, WatermarkItemType.DEVICE_INFO)
        val partial = fullOrder.filterNot { it in missing }
        assertEquals("预置条件：itemOrder 应为 8 项", 8, partial.size)

        val lines = build(allOn(partial))

        // 11 行：10 个内容项里 LOCATION 占 2 行（经纬度各一行）。
        assertEquals(11, lines.size)
        assertEquals(
            listOf(
                "JONY外业相机",
                "2023-11-15 06:13:20",
                "经度 113.654321",
                "纬度 29.123456",
                "海拔 123.4 米",
                "方位 45.0°",
                "方位角 45.0°",
                "俯仰角 1.5°",
                "横滚角 -2.5°",
                // ↓ 这两项 itemOrder 里没有，但 showAddress / showDeviceInfo 是 true，
                //   必须补出来，且按枚举声明顺序追加在末尾。
                "湖北省咸宁市通山县九宫山镇船埠村",
                "HUAWEI MHA-AL00"
            ),
            lines
        )
    }

    @Test
    fun `renderOrder 只追加缺失项且保持原有相对顺序`() {
        val partial = listOf(
            WatermarkItemType.ROLL,          // 故意反着放，验证原有顺序不被重排
            WatermarkItemType.CUSTOM_TEXT,
            WatermarkItemType.LOCATION,
            WatermarkItemType.PITCH
        )

        assertEquals(
            partial + listOf(
                WatermarkItemType.DATE_TIME,
                WatermarkItemType.ADDRESS,
                WatermarkItemType.ALTITUDE,
                WatermarkItemType.DIRECTION,
                WatermarkItemType.AZIMUTH,
                WatermarkItemType.DEVICE_INFO
            ),
            WatermarkLineBuilder.renderOrder(partial)
        )
    }

    // ------------------------------------------------------------------
    // 用例 1.5：方位角显示（360.0° → 0.0° 的取整瑕疵）
    // ------------------------------------------------------------------
    /** 只留方位/方位角两行，方便断言格式化结果。 */
    private fun azimuthOnly(azimuth: Float): List<String> = WatermarkLineBuilder.build(
        settings = allOn(fullOrder).copy(
            showCustomText = false,
            showDateTime = false,
            showLocation = false,
            showAddress = false,
            showAltitude = false,
            showPitch = false,
            showRoll = false,
            showDeviceInfo = false
        ),
        azimuth = azimuth
    )

    @Test
    fun `真北附近的 359_96 度显示为 0_0 而不是 360_0`() {
        // 设备静止朝北时读数常落在 359.95~359.999：先四舍五入成 360.0，再归一成 0.0。
        // 这一步必须「先舍入后取模」——反过来（先取模再舍入）359.96 依然会舍成 360.0。
        assertEquals(listOf("方位 0.0°", "方位角 0.0°"), azimuthOnly(359.96f))
        // 边界：正好 360.0 同样落到 0.0
        assertEquals(listOf("方位 0.0°", "方位角 0.0°"), azimuthOnly(360f))
    }

    @Test
    fun `未到 360 的读数不会被误绕回 0`() {
        // 护栏：不能为了消 360.0 就把 359.9 也抹成 0.0（那是 0.1° 的真实偏差）
        assertEquals(listOf("方位 359.9°", "方位角 359.9°"), azimuthOnly(359.9f))
        assertEquals(listOf("方位 359.4°", "方位角 359.4°"), azimuthOnly(359.44f))
    }

    @Test
    fun `极小的负读数显示为 0_0 而不是负零`() {
        // -0.04 舍入后是 -0.0，归一后再格式化不得出现「-0.0°」
        assertEquals(listOf("方位 0.0°", "方位角 0.0°"), azimuthOnly(-0.04f))
    }

    // ------------------------------------------------------------------
    // 用例 2：itemOrder 齐全 → 输出与改造前逐项一致（金标准）
    // ------------------------------------------------------------------
    @Test
    fun `齐全的 itemOrder 渲染结果与改造前完全一致`() {
        // 这份期望值就是改造前（直接 forEach(itemOrder)、不做补全）的输出，
        // 逐字符写死，用来证明本次改动对现有数据零影响。
        val expected = listOf(
            "JONY外业相机",
            "2023-11-15 06:13:20",
            "经度 113.654321",
            "纬度 29.123456",
            "湖北省咸宁市通山县九宫山镇船埠村",
            "海拔 123.4 米",
            "方位 45.0°",
            "方位角 45.0°",
            "俯仰角 1.5°",
            "横滚角 -2.5°",
            "HUAWEI MHA-AL00"
        )

        assertEquals(expected, build(allOn(fullOrder)))
        // 齐全时补全逻辑必须完全不介入（连新列表都不该造）。
        assertEquals(fullOrder, WatermarkLineBuilder.renderOrder(fullOrder))
    }

    @Test
    fun `齐全但自定义过顺序时仍严格按用户顺序渲染`() {
        val customOrder = listOf(
            WatermarkItemType.DATE_TIME,
            WatermarkItemType.CUSTOM_TEXT,
            WatermarkItemType.DEVICE_INFO
        ) + fullOrder.filterNot {
            it == WatermarkItemType.DATE_TIME ||
                it == WatermarkItemType.CUSTOM_TEXT ||
                it == WatermarkItemType.DEVICE_INFO
        }

        val lines = build(
            allOn(customOrder).copy(
                showLocation = false,
                showAddress = false,
                showAltitude = false,
                showDirection = false,
                showAzimuth = false,
                showPitch = false,
                showRoll = false
            )
        )

        assertEquals(listOf("2023-11-15 06:13:20", "JONY外业相机", "HUAWEI MHA-AL00"), lines)
    }

    @Test
    fun `空 itemOrder 不再导致水印一行都不渲染`() {
        val lines = build(allOn(emptyList()))
        assertEquals(11, lines.size)
        // 顺序退化为枚举声明顺序
        assertEquals(WatermarkItemType.entries.toList(), WatermarkLineBuilder.renderOrder(emptyList()))
    }

    // ------------------------------------------------------------------
    // 用例 3：设置面板的显示列表（WatermarkSettingsPanel 里 displayOrder 用的就是这一行）
    // ------------------------------------------------------------------
    @Test
    fun `面板显示列表补全后为 10 项且缺项排在末尾`() {
        val missing = listOf(WatermarkItemType.ADDRESS, WatermarkItemType.DEVICE_INFO)
        val partial = fullOrder.filterNot { it in missing }
        assertEquals("预置条件：存储的 itemOrder 只有 8 项", 8, partial.size)

        // 与面板完全同源的一行：val displayOrder = WatermarkLineBuilder.renderOrder(draft.itemOrder)
        val displayOrder = WatermarkLineBuilder.renderOrder(partial)

        // 面板行数 = displayOrder.size（原先是 draft.itemOrder.size = 8，缺的两项根本没有行可勾）。
        assertEquals("缺 2 项也必须凑齐 10 行，否则那两项永远勾不上", 10, displayOrder.size)
        assertEquals("原有 8 行的相对顺序不能变", partial, displayOrder.take(8))
        assertEquals("缺项按枚举声明顺序追加到末尾", missing, displayOrder.takeLast(2))
    }

    // ------------------------------------------------------------------
    // 用例 4：补全只在运行时，绝不落盘
    // ------------------------------------------------------------------
    @Test
    fun `序列化往返后 itemOrder 保持存储原样不被补全`() {
        val partial = fullOrder.filterNot {
            it == WatermarkItemType.ADDRESS || it == WatermarkItemType.DEVICE_INFO
        }
        val settings = allOn(partial)
        val json = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }

        val text = json.encodeToString(WatermarkSettings.serializer(), settings)
        val restored = json.decodeFromString(WatermarkSettings.serializer(), text)

        // 8 项原样回来，不会变成 10 项——否则等于偷偷改写了用户数据。
        assertEquals(partial, restored.itemOrder)
        assertEquals(8, restored.itemOrder.size)
    }
}
