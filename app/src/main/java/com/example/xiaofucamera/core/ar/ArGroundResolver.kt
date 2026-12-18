package com.example.xiaofucamera.core.ar

/**
 * 地面/桥面高程来源决策（D2.5 第二包，任务 4）。
 *
 * ## 为什么必须显式决策
 *
 * 现有 AR 链把一切要素都压到"相机高程 − 机高"这个水平面上。这在平地上是
 * 正确的（图斑本来就没有高程），但一旦要素**自带顶点 z**（设计类/实测类，
 * 例如桥面纵断），再套 `GroundHeightUpdater` 就是**主动改写 3D 几何**：
 * 桥面比地面高 8m，贴地会把整条线拽回地面，看起来像"3D 导入没生效"。
 *
 * 所以分两路：
 * - 有顶点 z → [GroundSource.VERTEX_Z]，高程直接来自 `基准高程 + z`，**跳过**
 *   [GroundHeightUpdater]（它只服务"无 z 的地面类要素"）；
 * - 无顶点 z → [GroundSource.GROUND_PLANE]，走原有逻辑，一字不改。
 *
 * ## 基准高程从哪来
 *
 * `vertical_datum` 记录的是"z 相对什么"。真值由用户在桥面标定一次（基准点 GPS 高程），
 * 未标定时退化为"相对地面平面"（= 相机高程 − 机高），此时 z 就是"离地多高"，
 * 平直桥只要一个常数偏移即可贴桥面（本桥验收口径）。
 *
 * 纯 JVM。
 */
object ArGroundResolver {

    /** 高程来源。 */
    enum class GroundSource { VERTEX_Z, GROUND_PLANE }

    /**
     * @property datumAltM 顶点 z 的零点高程（米，与 [CameraPose.altM] 同基准）
     * @property useHeightUpdater 是否让 [GroundHeightUpdater] 参与（有 z 时必须 false）
     */
    data class Decision(
        val source: GroundSource,
        val datumAltM: Double,
        val useHeightUpdater: Boolean,
        val note: String
    )

    /**
     * @param hasVertexZ 选中要素是否带顶点高程
     * @param explicitDatumAltM 用户标定的基准点高程；null = 未标定
     * @param groundAltM 现有地面平面高程（`GroundPlane.groundElevationForArM` 的结果，**已含**高度偏移）
     * @param heightOffsetM 面板高度旋钮的偏移（米，**正 = 线在画面里上升**，v0.2.7 翻转）
     *
     * ## 高度偏移为什么必须进这个函数（12-06 核查修的一处静默失效）
     *
     * 面板 `高度 +` 的语义是"线要比默认位置更高"，效果是**世界整体上移**：
     * `地面 = 相机高程 − (基准机高 − 偏移)`，所以 `+` 让地面/线在画面里往上走。
     *
     * 未标定基准时 `datumAltM = groundAltM`，偏移自然带着走；但**一旦标定了
     * `bridgeDatumAltM`**，基准就变成那个常数，与 `groundAltM` 无关了——于是旋钮
     * 拧到底画面一动不动（界面照常响应、日志照常打印）。这正是 r47 在机高夹取上
     * 遇到过的同一类"静默失效"，只不过这次是整条 3D 路径。
     *
     * 所以标定分支里显式加一次 `heightOffsetM`，让三条路径（地面平面 / 3D 未标定 /
     * 3D 已标定）的**方向与幅度完全一致**：`+` 一律让线往上。
     * 只加这一次，别再在投影里加第二次。
     *
     * ⚠️ v0.2.7 符号翻转：原来是 `datum − offset`（offset 是"机位更高"），
     * 现在 offset 是"线上升"，等价于把基准**抬高**，故为 `datum + offset`。
     * 两个符号都对应"相机相对更低"这同一个物理事实。
     */
    fun resolve(
        hasVertexZ: Boolean,
        explicitDatumAltM: Double?,
        groundAltM: Double,
        heightOffsetM: Double = 0.0
    ): Decision {
        if (!hasVertexZ) {
            return Decision(
                source = GroundSource.GROUND_PLANE,
                datumAltM = groundAltM,
                useHeightUpdater = true,
                note = "无顶点高程，按地面平面"
            )
        }
        val datum = explicitDatumAltM?.takeIf { it.isFinite() }
        val offset = if (heightOffsetM.isFinite()) heightOffsetM else 0.0
        return if (datum != null) {
            Decision(
                source = GroundSource.VERTEX_Z,
                datumAltM = datum + offset,
                useHeightUpdater = false,
                note = "顶点高程，基准=${"%.1f".format(datum)}m" +
                    if (offset != 0.0) "（高度偏移 ${"%+.1f".format(offset)}m）" else ""
            )
        } else {
            Decision(
                source = GroundSource.VERTEX_Z,
                datumAltM = groundAltM,
                useHeightUpdater = false,
                note = "顶点高程，未标定基准（按地面零点解释 z）"
            )
        }
    }
}
