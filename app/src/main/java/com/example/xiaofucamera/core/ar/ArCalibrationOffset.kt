package com.example.xiaofucamera.core.ar

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/**
 * 现场微调偏移（朝向 / 高度）。
 *
 * ## 为什么是偏移而不是"改配置"
 *
 * 现场看到的偏差有三种来源，靠屏幕上的像素永远分不清：
 * 1. **设备级系统偏差**：罗盘本身偏（不同机型能差好几度）、安装角标错；
 * 2. **本地磁异常**：靠近钢结构、车辆、矿体时磁力计读数跑偏（会随位置变化）；
 * 3. **几何假设偏差**：`GroundPlane` 的「脚下是一块水平面 + 1.5m 机高」不成立。
 *
 * ## 持久化：朝向存、高度不存（12-05 D2 补全批改口径）
 *
 * 本类自身仍是纯数据（不碰存储），存不存由调用方决定。实际口径：
 * - **朝向**由 [HeadingCalibrationPrefs] 持久化——其中占大头的是设备级系统偏差，
 *   同一台机器到哪都偏同样多，重启就丢等于每次开机都要重走一遍校准；
 * - **高度**只在会话内——它是"地块与站位的高差"，换块地必变，存下来只会在下一场
 *   变成新的错误（把环整体画高/画低 1~5m，现场会直接判成"投影坏了"）。
 *
 * 早期版本两条轴都不持久化（理由是"偏移只对当前这一场有意义"）。该理由对高度
 * 仍然成立，对朝向**不成立**——这正是本次改成只存一个轴的原因，不是全盘推翻。
 *
 * ## 偏移怎么进管线（三处，都不改剔除算法）
 *
 * | 量 | 作用点 | 公式 | 正号效果 |
 * |---|---|---|---|
 * | 朝向 | [CameraPose.fromDeviceOrientation] 的 `azimuthDeg` | `yaw = 原始方位角 − 偏移` | 环整体**右移** |
 * | 高度 | [GroundPlane.groundElevationM] 的机高 | `地面 = 相机高程 − (基准机高 − 偏移)` | 环整体**上移** |
 * | 平移 | [CameraPose.fromDeviceOrientation] 的 `lonDeg`/`latDeg` | `相机 += (东, 北)` | 环整体**沿该向量反向移动** |
 *
 * 「正号右移 / 正号上移」的由来：朝向减一点 = 认为相机比实际更偏左 = 世界里的点相对
 * 相机更偏右；高度加一点 = 认为相机离地更矮 = 同一个地理点在画面里更高。
 *
 * ## 高度符号在 v0.2.7 翻转（现场 UX 问题①）
 *
 * 原实现把 `+` 定义为"机位更高"，物理上没错，效果却是**线往下走**——现场 8 次实测里
 * 每次都要先想一下"我要线往哪走、该按加还是减"，第 3 次上桥明确要求改。
 * 现在 `+` = **线在画面里上升**，与直觉一致；代价是内部机高要减（见
 * [adjustedHandheldHeightM]），投影链的符号已同步（[ArGroundResolver.resolve]）。
 *
 * ⚠️ **跨版本对照**：≤ v0.2.6 的 CSV 里 `height_offset_m` 是旧语义（正 = 线降），
 * 与 v0.2.7 的同一数值物理效果相反，比对前必须先取负号。
 *
 * 因为偏移是**在构建位姿与地面平面时**消化掉的，后续的 6 面视锥裁剪看到的已经是
 * 调整后的几何——裁剪逻辑本身一行没改，不会出现"环被移走了但按原位置剔除"的分裂。
 *
 * ## 两套朝向范围（人工微调 ≠ 走线解算）
 *
 * | 入口 | 范围 | 理由 |
 * |---|---|---|
 * | 人工步进器 [stepHeading] | ±[HEADING_RANGE_DEG]（±10°） | 人眼对着地块边界拧，超出 10° 说明不是"微调"而是基准错了，拧也白拧 |
 * | 走线解 [withHeading] | ±[WALK_HEADING_RANGE_DEG]（±30°） | 解算值有 GNSS 轨迹与 σ 背书；真实罗盘偏差 15°~25° 并不罕见，用 ±10 夹会把"算得对"的结果夹成"总是差几度"——现场表现正是"应用了还是不平行" |
 *
 * ## 精度与手感
 *
 * 步进 0.1° / 0.1m 是外业可分辨的粒度（1° 在 50m 处约 1m 横向偏差，肉眼一看就过）。
 * 取值用十进制定点量化（`round(v*10)/10`），避免 `0.1+0.1+0.1 = 0.30000000000000004`
 * 在界面上显示成 `0.30000000000000004`、也让单测能按字符串断言。
 *
 * @property headingDeg 朝向偏移（度），正 = 把环往右拧
 * @property heightM 高度偏移（米），正 = **线在画面里上升**（v0.2.7 翻转；内部机高 = 基准 − 本值）
 * @property shiftEastM 相机在世界坐标里的东向位移（米，v0.2.8）；环看起来向**西**移动
 * @property shiftNorthM 相机在世界坐标里的北向位移（米，v0.2.8）；环看起来向**南**移动
 */
data class ArCalibrationOffset(
    val headingDeg: Double = 0.0,
    val heightM: Double = 0.0,
    val shiftEastM: Double = 0.0,
    val shiftNorthM: Double = 0.0
) {

    /** 是否为默认态（所有轴都为 0）。 */
    val isZero: Boolean
        get() = headingDeg == 0.0 && heightM == 0.0 && shiftEastM == 0.0 && shiftNorthM == 0.0

    /** 是否有水平平移（渲染链路据此决定要不要多算一次经纬度换算）。 */
    val hasShift: Boolean
        get() = shiftEastM != 0.0 || shiftNorthM != 0.0

    /**
     * 改变朝向偏移。
     *
     * @param steps 步数（正 = 增大）。界面点按传 ±1，长按传 ±10；
     *   越界自动夹到 `range`，不是回绕——回绕会让"一直按住"
     *   从上限跳到下限，现场看到的是环突然翻到另一边。
     * @param range 允许范围。默认 [HEADING_RANGE_DEG]（±10°，磁力计人工微调）；
     *   无磁模式必须传 [GYRO_HEADING_RANGE_DEG]（±180°），理由见该常量注释。
     * @param stepDeg 单步度数。默认 [HEADING_STEP_DEG]（0.1°，磁力计微调粒度）；
     *   无磁模式传 [GYRO_HEADING_STEP_DEG]（1.0°），理由见该常量注释。
     */
    fun stepHeading(
        steps: Int = 1,
        range: ClosedFloatingPointRange<Double> = HEADING_RANGE_DEG,
        stepDeg: Double = HEADING_STEP_DEG
    ): ArCalibrationOffset = copy(
        headingDeg = quantize(headingDeg + steps * stepDeg, range)
    )

    /** 改变高度偏移，语义同 [stepHeading]。 */
    fun stepHeight(steps: Int = 1): ArCalibrationOffset = copy(
        heightM = quantize(heightM + steps * HEIGHT_STEP_M, HEIGHT_RANGE_M)
    )

    /**
     * 叠加一次**世界坐标**位移（米）。界面按"线往左/右移"换算出来的向量喂进来。
     *
     * ⚠️ 这里**不做十进制定点量化**，与朝向/高度不同。
     *
     * 原因是量化会累积误差：界面每按一次是"线右移 0.2m"，在航向 45° 上对应的世界向量是
     * `(−0.1414, +0.1414)`；如果每步都把分量舍到 0.1，按 10 次得到 `(−1.0, +1.0)`
     * 而不是 `(−1.41, +1.41)`——**实际只走了 71%**，而界面显示的是"10 步 = 2.0m"。
     * 朝向/高度是"加一个标量再显示同一个标量"，量化不会失真；平移是"加向量再按模长显示"，
     * 量化会失真。所以这里只夹范围，量化留给 [shiftDisplay]。
     */
    fun addShift(eastM: Double, northM: Double): ArCalibrationOffset = copy(
        shiftEastM = clampShift(shiftEastM + eastM),
        shiftNorthM = clampShift(shiftNorthM + northM)
    )

    /**
     * 平移后的相机经纬度（`[lon, lat]`）。
     *
     * 作用在**相机**而不是要素上：投影只看相对位置，两者在数学上等价，
     * 但改相机只有一处、且距离读数/视锥剔除会一起跟着变，不会出现"线移走了、
     * 距离还是旧的"这种分裂。
     */
    fun shiftedLonLat(lonDeg: Double, latDeg: Double): DoubleArray {
        if (!hasShift) return doubleArrayOf(lonDeg, latDeg)
        return GeoMath.offsetMeters(
            lonDeg = lonDeg,
            latDeg = latDeg,
            eastM = shiftEastM,
            northM = shiftNorthM
        )
    }

    /**
     * 直接把朝向偏移设成解算值（D2 行走校准的落点）。
     *
     * 与 [stepHeading] 的区别有两条：
     * 1. **入口不同**（解算 vs 人拧）；
     * 2. **范围不同**——本方法走 [WALK_HEADING_RANGE_DEG]（±30°），不是人工步进器的
     *    ±[HEADING_RANGE_DEG]（±10°）。原因见类注释的"两套朝向范围"。
     *
     * 量化仍与步进器共用 [quantize]，所以"界面能按出的值"与"解算写进来的值"同一口径，
     * 不会出现「步进器显示 +2.3° 但管线吃的是 +2.34°」。
     *
     * ⚠️ 超出 ±30° 时**仍会被夹取**：超过 30° 已经不是罗盘偏差而是基准错了
     * （磁异常极强 / 走线解算指错方向），此时夹取只是兜底，界面与日志会同时显示
     * 解算原值与生效值，便于现场判定要不要重走。
     *
     * @param headingDegrees 解算出的朝向偏移（度，正 = 把环往右拧）
     */
    fun withHeading(headingDegrees: Double): ArCalibrationOffset = copy(
        headingDeg = quantize(headingDegrees, WALK_HEADING_RANGE_DEG)
    )

    /**
     * 调整后的方位角 = 原始 − 偏移，归一到 `[0, 360)`。
     *
     * ⚠️ **只在这里减一次**。投影链路里任何第二个消费点再减一次，误差就翻倍且不报错
     * （与磁偏角"只修正一次"是同一条纪律）。
     *
     * 非有限输入（传感器偶发 NaN）**原样返回**，不伪造 0°：0° 会让环指向正北且照常
     * 绘制，现场看到的是"位置错误的环"，比"不画环 + 日志说视锥内顶点=0"糟糕得多。
     */
    fun adjustedAzimuthDeg(rawAzimuthDeg: Double): Double {
        if (!rawAzimuthDeg.isFinite()) return rawAzimuthDeg
        val v = rawAzimuthDeg - headingDeg
        if (!v.isFinite()) return rawAzimuthDeg
        return (v % 360.0 + 360.0) % 360.0
    }

    /**
     * 调整后的有效机高 = 基准机高 **−** 偏移（已按 [GroundPlane.AR_GROUND_HEIGHT_RANGE_M] 收敛）。
     *
     * 减号来自 v0.2.7 的符号翻转：`heightM` 现在是"线上升"，而线上升 = 相机相对更矮。
     * 这是**唯一**做这个减法的地方，[ArGroundResolver.resolve] 的标定分支另有一次性补偿
     * （两处都改是因为那里绕过了本函数，见该函数的注释）。
     *
     * 返回收敛后的值而不是原始和，是为了让界面与日志显示**实际参与计算**的那个数——
     * 否则用户把偏移拧到越界，界面还在显示一个没生效的量。
     *
     * ⚠️ 收敛范围是 **AR 口径**（机高 ±5m 地形修正），不是物理机高 0.3~3.0：
     * 用后者会把 |偏移| > 1.2/1.5 的部分夹平，旋钮静默失效（r47 实测，见
     * `ArHeightOffsetRangeScanTest`）。
     */
    fun adjustedHandheldHeightM(
        baseHandheldM: Double = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
    ): Double = GroundPlane.effectiveArGroundHeightM(baseHandheldM - heightM)

    /**
     * 朝向日志段：`朝向偏移=+2.3° 原始方位角=123.4° 调整后=121.1°`。
     *
     * 原始值与调整值必须同时出现：只记调整值就分不清"是设备本来就偏"还是"人拧出来的"，
     * 而校准报告要判的正是这件事。
     */
    fun headingLog(rawAzimuthDeg: Double): String {
        val adjusted = adjustedAzimuthDeg(rawAzimuthDeg)
        return "朝向偏移=${signed(headingDeg, "°", 1)}" +
            " 原始方位角=${fixed(rawAzimuthDeg, 1)}°" +
            " 调整后=${fixed(adjusted, 1)}°"
    }

    /**
     * 高度日志段：`高度偏移=+0.3m 原始机高=1.5m 调整后=1.2m 原始地面=512.3m 调整后=512.6m`。
     *
     * 带上地面高程是因为 GPS 海拔本身有系统性偏差（椭球高 vs 正高差十几米），
     * 现场看到"环整体偏高 2m"时，需要在报告里能指出"偏移吃掉了多少地面高差"。
     *
     * ⚠️ v0.2.7 起 `高度偏移` 是**线升**口径（正 = 线上升 = 机高变小 = 地面抬高），
     * 所以 `+0.3` 的"调整后机高"比原始**小**。这是有意的，不是笔误。
     */
    fun heightLog(
        cameraAltM: Double,
        baseHandheldM: Double = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
    ): String {
        val adjusted = adjustedHandheldHeightM(baseHandheldM)
        val rawGround = GroundPlane.groundElevationM(cameraAltM, baseHandheldM)
        // 「调整后地面」必须与投影实际用的地面**逐位相同**：走 AR 口径（不再二次夹取），
        // 否则偏移超过 ±1.5m 时日志里的地面高程会和画面不匹配。
        val adjustedGround = GroundPlane.groundElevationForArM(cameraAltM, adjusted)
        return "高度偏移=${signed(heightM, "m", 1)}" +
            " 原始机高=${fixed(baseHandheldM, 1)}m" +
            " 调整后=${fixed(adjusted, 1)}m" +
            " 原始地面=${fixed(rawGround, 1)}m" +
            " 调整后=${fixed(adjustedGround, 1)}m"
    }

    /** 界面显示值：`+2.3°` / `-0.4°` / `0.0°`（0 不带正号，避免"零还在生效"的错觉）。 */
    fun headingDisplay(): String = signed(headingDeg, "°", 1)

    /** 界面显示值：`+0.3m` / `0.0m`。 */
    fun heightDisplay(): String = signed(heightM, "m", 1)

    /**
     * 平移显示值：**模长**，`1.5m` / `0.0m`。
     *
     * 显示模长而不是东西分量：现场的心智是"我把线推回来多少米"，
     * 不是"相机往东挪了多少"。方向分量进日志（[shiftLog]），不占角标的地方。
     */
    fun shiftDisplay(): String =
        if (!hasShift) "0.0m" else fixed(kotlin.math.hypot(shiftEastM, shiftNorthM), 1) + "m"

    /** 平移日志段：`平移=东+1.2m 北-0.9m 模长1.5m`。 */
    fun shiftLog(): String =
        "平移=东${signed(shiftEastM, "m", 1)} 北${signed(shiftNorthM, "m", 1)}" +
            " 模长=${shiftDisplay()}"

    /** 两项合并成一行（角标里省空间用）。 */
    fun displayText(): String = "${headingDisplay()} / ${heightDisplay()}"

    companion object {

        /** 朝向步进（度）。 */
        const val HEADING_STEP_DEG: Double = 0.1

        /** 高度步进（米）。 */
        const val HEIGHT_STEP_M: Double = 0.1

        /**
         * 朝向偏移允许范围（度）。
         *
         * ±10° 覆盖了实测到的最大场景：Mate 20 Pro 的磁偏角约 −5°，
         * 加上靠车钢铁导致的磁异常，再大就不是"偏移"而是"投影坏了"。
         */
        val HEADING_RANGE_DEG: ClosedFloatingPointRange<Double> = -10.0..10.0

        /**
         * 走线解算允许的朝向偏移范围（度）：**±30.0**（D2 补全批，用户裁定）。
         *
         * ### 为什么与人工步进器不同
         *
         * 步进器的 ±10° 是"人眼细调"的语义边界；走线解是**测量值**，有 GNSS 轨迹
         * 与 σ 背书，不该用同一个语义上限去夹。实测反馈的现场症状正是：解算出来了、
         * 点了应用、画面仍然差几度——因为 15° 的解被夹成了 10°。
         *
         * ### 为什么到 30 就够
         *
         * 民用磁力计 + 未标定的硬磁偏差典型 10°~25°；超过 30° 更可能是
         * **基准错了**（走线时手机没朝行进方向 / 磁异常极强 / 解算方向反了 180°），
         * 此时夹取只是兜底，现场应按日志判读后重走，而不是继续放大范围。
         */
        val WALK_HEADING_RANGE_DEG: ClosedFloatingPointRange<Double> = -30.0..30.0

        /**
         * 无磁（陀螺）模式下人工步进器允许的范围（度）：**±180.0**（v0.2.6 / P0-1）。
         *
         * ### 为什么磁力计是 ±10、陀螺必须 ±180
         *
         * 磁力计的读数**已经是绝对航向**，人工拧的是"设备还差多少"，10° 足够覆盖
         * 磁偏角与轻度硬磁偏差；超出 10° 说明不是微调而是基准错了。
         *
         * 陀螺的读数是**相对启动瞬间的任意零点**。一旦磁罗盘不可用（或用户先点了
         * 定基准但磁环境很差），需要的偏移可以落在 0~360° 的任何地方。现场实测：
         * 一次启动需要 +156.1°，而步进器上限只有 ±10° —— **既无一键对齐、手动又不够量，
         * 双重封死**。这就是本批放开到 ±180 的原因。
         *
         * ### 为什么不是 ±360
         *
         * `(−180, 180]` 已经覆盖整圈（多转一圈没有额外含义，只会让同一个朝向有两个
         * 显示值，日志对不上）。超过 180 时用另一端表示即可。
         */
        val GYRO_HEADING_RANGE_DEG: ClosedFloatingPointRange<Double> = -180.0..180.0

        /**
         * 无磁模式下朝向步进的单步度数：**1.0°**（v0.2.6 / P0-1）。
         *
         * ### 为什么不是 0.1
         *
         * 0.1° 是给磁力计微调用的：那里只需补几度，0.1 的粒度正好。
         * 陀螺模式的偏移可以到 156°，用 0.1° 的步进意味着**要按 1560 次**
         * （长按 ×10 也要 156 次，约十几秒）——放开范围却没放开粒度，等于没放开。
         *
         * 1.0° 的代价可以接受：陀螺模式的基准本来由磁罗盘/行走校准给到"几度级"，
         * 剩余残差用手调 1° 完全够；而且 1° 在 20m 处约 35cm，肉眼可辨。
         */
        const val GYRO_HEADING_STEP_DEG: Double = 1.0

        /**
         * 高度偏移允许范围（米）：**±5.0**，由数值实验定值（r47 批复一：先实验后定值）。
         *
         * ### 为什么不是更小（今天的 ±1.0）
         *
         * 原值 ±1.0m 只覆盖了"蹲下/举高"这种机高变化。场景 C 真正要补的是**地块与站位的高差**：
         * 校方案 §2.3 的参考量级是 Δh=2m/5m，20m 处 5m 就足以把环推出画面。
         * 站坡下看坡上的地，2~3m 高差是常态，±1.0 当场就不够用。
         *
         * ### 为什么不是更大（批复里点名的 ±10）
         *
         * 数值实验（`ArHeightOffsetRangeScanTest` + `docs/ar_height_offset_range.md`）扫了
         * −10..+10（步长 0.5）× 300/500/800m 三档 × 两种尺度 × 两种俯角，结论是
         * **几何在 ±10 内全程"完全有效"**：顶点有限、4 点不截断、环心在画布、无横/纵比剔除。
         * 也就是说几何不是上限，能卡住旋钮的是下面两条：
         *
         * 1. **可分辨性**：环的位移 = `fy·Δh/d`，本机 fy≈764。300m 档 1m→2.5px，
         *    800m 档 1m→1.0px。±5m 在 300m 是 12.7px（一眼看得出）、800m 是 4.8px（还看得出）；
         *    再往上到 ±10，800m 档也只挪 9.5px——拧了半分钟换来不到 10px，现场会以为旋钮坏了。
         * 2. **语义边界**：`机高 = 1.5 + offset`。±5m ⇒ −3.5~6.5m，仍可以解释为
         *    "人站在坡下/坡上、地面平面跟着平移"；再大就不是"地面高差"而是"我在算另一块地"，
         *    那正是 §C 组要判的**基准问题**，不该由旋钮兜住（批复一.3 的处置口径）。
         *
         * ### 为什么必须同时放宽 [GroundPlane] 的夹取
         *
         * 实验还抓到一个隐性缺陷：投影链原来用 `HANDHELD_HEIGHT_RANGE_M`（0.3~3.0）收敛，
         * 偏移超过 **−1.2 / +1.5** 就被夹死——界面照常步进、日志照常打印、画面一动不动。
         * 所以本批把 AR 链改成 [GroundPlane.AR_GROUND_HEIGHT_RANGE_M]（机高 ±5m），
         * 否则把范围改成 ±5 只是"能拧但没用"。
         */
        val HEIGHT_RANGE_M: ClosedFloatingPointRange<Double> = -5.0..5.0

        /**
         * 水平平移步进（米）：**0.2**。
         *
         * 现场要补的量级是 1~3m（民用 GPS 平移 + 要素绘制误差），0.1 的粒度意味着
         * 一次对齐要按十几次；0.2 配长按 ×10（= 2m）两下就能到位。
         * 1m 在 5m 处约 11°，0.2m 约 2.3°——比朝向残差（实测 1~3°）还细，够用。
         */
        const val SHIFT_STEP_M: Double = 0.2

        /**
         * 平移范围（米，单轴）：**±5.0**。
         *
         * 上限按"误差源上限"定：民用 GPS 水平误差 95% 在 5m 内，要素绘制误差在同一量级，
         * 两者叠加极少超过 5m。超出这个量说明**选错图斑或基准错了**，不该由旋钮兜住
         * ——与高度 ±5m 的取值理由同源（那里是"地块与站位高差"，这里是"位置偏差"）。
         */
        val SHIFT_RANGE_M: ClosedFloatingPointRange<Double> = -5.0..5.0

        /**
         * 把「线在画面里左右移 [steps] 步」换算成**相机**需要位移的 ENU 向量 `[东, 北]`。
         *
         * ## 为什么是"相机往反方向动"
         *
         * 视差：观察者右移，画面里的物体左移。现场说"线右偏了 1.5m、我要把它推回右边"，
         * 等价于**相机左移 1.5m**。
         *
         * ## 为什么存世界向量而不是存"左右"
         *
         * 现场是站在线前面调的，此时"左右"≈线的法向；但调完人会转身（掉头复测）。
         * 若存成"左右 1.5m"，掉头后线会跑到另一边——而 GPS 偏差与要素绘制误差都是
         * **世界坐标**里的固定量，不随人转身改变。所以按当时的航向换算一次、存 ENU，
         * 之后转手机仍然对。这与"磁偏角只修正一次"是同一类决定。
         *
         * @param yawDeg 当前**渲染**航向（真北，顺时针），用 `pose.yawDeg` 而不是原始值：
         *   用户看到的是渲染后的画面，"左/右"必须以画面为准。
         */
        fun cameraShiftForLateral(
            yawDeg: Double,
            steps: Int,
            stepM: Double = SHIFT_STEP_M
        ): DoubleArray {
            val d = steps * stepM
            val rad = Math.toRadians(yawDeg)
            // 相机右向量（东, 北）= (cos yaw, −sin yaw)；线右移 d ⇒ 相机位移 = −d·右向量
            return doubleArrayOf(-d * kotlin.math.cos(rad), d * kotlin.math.sin(rad))
        }

        /** 夹范围 + 非有限值归零（`NaN` 传进来不该把整条管线弄脏）。 */
        internal fun clampShift(value: Double): Double {
            if (!value.isFinite()) return 0.0
            val clamped = value.coerceIn(SHIFT_RANGE_M.start, SHIFT_RANGE_M.endInclusive)
            return if (abs(clamped) < 1e-9) 0.0 else clamped
        }

        /** 十进制定点量化 + 夹范围；`-0.0` 归零，避免显示成 `-0.0°`。 */
        internal fun quantize(value: Double, range: ClosedFloatingPointRange<Double>): Double {
            if (!value.isFinite()) return 0.0
            val clamped = value.coerceIn(range.start, range.endInclusive)
            val rounded = round(clamped * 10.0) / 10.0
            return if (abs(rounded) < 1e-9) 0.0 else rounded
        }

        /** `+2.3` / `-0.4` / `0.0`。 */
        internal fun signed(value: Double, unit: String, decimals: Int): String {
            val text = fixed(value, decimals)
            val withSign = if (value > 0.0) "+$text" else text
            return withSign + unit
        }

        internal fun fixed(value: Double, decimals: Int): String =
            String.format(Locale.ROOT, "%.${decimals}f", value)
    }
}

/** 微调的两个轴（界面步进回调用，避免用 Boolean 形参）。 */
enum class ArCalibrationAxis {
    HEADING,
    HEIGHT
}
