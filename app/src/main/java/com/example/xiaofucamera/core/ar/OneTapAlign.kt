package com.example.xiaofucamera.core.ar

/**
 * 一键「对齐桥边」的判定（v0.2.6 / P0-1 重写）。
 *
 * ## 旧实现为什么是错的（现场 0.2.5 实测）
 *
 * 旧代码只有一句：
 *
 * ```
 * merged = normalizeSigned(current - compensation)
 * ```
 *
 * `current` 是**当前对齐基准**，未对齐时为 `null`（按 0 处理）。于是未对齐时点一下 =
 * `0 − 0 = 0`：**它不产生任何信息，只是把陀螺随机的零点宣布为真北**。
 *
 * 陀螺零点每次启动都在 0~360° 上均匀分布，只有落在 ±10° 内的启动看着正常——也就是
 * 现场观察到的「大约 5/6 概率进不去」。更糟的是点完之后 `aligned = true`，管线开始画
 * 一条**自信的歪线**，比"不画"更容易误判（现场会以为线本身算错了）。
 *
 * ## 现在怎么定基准
 *
 * 唯一可靠的绝对参考是**磁力计**（磁北 + 磁偏角 = 真北）。渲染式是
 * `渲染 = 陀螺原始 + 对齐偏移 − 补偿`，要让渲染等于真北，就取
 *
 * ```
 * 对齐偏移 = 磁力计真北 − 陀螺原始
 * ```
 *
 * 这一下是**真的产生了信息**：把两路互相独立的姿态源对上了。
 *
 * 拿到磁罗盘读数之前，按钮必须**拒绝**而不是猜——宁可继续不画环。
 *
 * ## 两种点击语义（按是否已对齐自动选）
 *
 * | 状态 | 语义 | 公式 |
 * |---|---|---|
 * | 未对齐 | 用磁罗盘**定基准** | `基准 = 磁真北 − 陀螺原始`，补偿保留 |
 * | 已对齐 | 把手工微调**并入基准** | `基准 = 旧基准 − 补偿`，补偿归零 |
 *
 * 第二行才是"对齐桥边"的原始用意：用户用步进器把线拧到贴住桥边，点一下把这个量
 * 吸收进基准，于是**后面继续转手机时它依然生效**（这正是"对齐一次、掉头仍准"的关键）。
 *
 * 补偿在定基准那一支**保留不清**：用户可能已经在未对齐状态拧过步进器，那是他的
 * 人工意图，不该被一次自动对齐抹掉（角标两个数都显示，日志也一并记）。
 *
 * 纯 JVM。
 */
object OneTapAlign {

    /** 判定结果类型。 */
    enum class Kind {
        /** 未对齐 → 用磁罗盘定基准。 */
        FROM_COMPASS,

        /** 已对齐 → 把手工补偿并入基准。 */
        MERGE_COMPENSATION,

        /** 拒绝（不写任何值）。 */
        REFUSED
    }

    /** 拒绝理由（现场必须能在日志里看到是哪一条）。 */
    enum class Refusal(val label: String) {
        WRONG_MODE("当前不是无磁模式（磁模式下补偿本身就是绝对基准，无需合并）"),
        NO_GYRO_READING("陀螺无读数（姿态源尚未出帧）"),
        NO_COMPASS_READING("磁罗盘无有效读数——无法定基准，宁可继续不画环")
    }

    /**
     * @property kind 判定类型
     * @property offsetDeg 应当写进 `GameRotationSource` 的新对齐基准（拒绝时无意义）
     * @property clearCompensation 是否把标量补偿归零（只有合并那一支才清）
     * @property compensationDeg 判定时刻的标量补偿（日志用）
     * @property compassAzimuthDeg 磁力计真北航向（度；不可用时 NaN）
     * @property gyroRawDeg 陀螺原始航向（度，相对零点）
     * @property refusal 拒绝理由；通过时 null
     * @property note 一行可读说明（直接进日志）
     */
    data class Decision(
        val kind: Kind,
        val offsetDeg: Double,
        val clearCompensation: Boolean,
        val compensationDeg: Double,
        val compassAzimuthDeg: Double,
        val gyroRawDeg: Double,
        val refusal: Refusal?,
        val note: String
    ) {
        val accepted: Boolean get() = kind != Kind.REFUSED
    }

    /**
     * 按钮是否可以点（界面禁用态的唯一判据，与 [decide] 同源）。
     *
     * 未对齐时**必须**有磁罗盘读数才允许：没有绝对参考就无从定基准，
     * 点了只会把陀螺随机零点当真北（旧实现的病根）。
     */
    fun canAlign(
        isGyroMode: Boolean,
        gyroRawDeg: Double,
        compassValid: Boolean,
        currentOffsetDeg: Double?
    ): Boolean {
        if (!isGyroMode || !gyroRawDeg.isFinite()) return false
        return currentOffsetDeg != null || compassValid
    }

    /**
     * 判定一次点击。
     *
     * @param isGyroMode 当前是否无磁（陀螺）模式
     * @param gyroRawDeg 陀螺原始航向（相对零点）；未出帧时为 NaN
     * @param compassAzimuthDeg 磁力计**真北**航向（已含磁偏角）；不可用时 NaN
     * @param compassValid 磁力计是否已收到过有效帧
     * @param currentOffsetDeg 当前对齐基准；`null` = 未对齐
     * @param compensationDeg 当前标量补偿
     */
    fun decide(
        isGyroMode: Boolean,
        gyroRawDeg: Double,
        compassAzimuthDeg: Double,
        compassValid: Boolean,
        currentOffsetDeg: Double?,
        compensationDeg: Double
    ): Decision {
        val safeComp = if (compensationDeg.isFinite()) compensationDeg else 0.0
        if (!isGyroMode) {
            return refused(Refusal.WRONG_MODE, gyroRawDeg, compassAzimuthDeg, safeComp)
        }
        if (!gyroRawDeg.isFinite()) {
            return refused(Refusal.NO_GYRO_READING, gyroRawDeg, compassAzimuthDeg, safeComp)
        }
        // ---- 已对齐：把手工补偿并入基准（老语义，方向不变）----
        val current = currentOffsetDeg
        if (current != null && current.isFinite()) {
            // 渲染 = raw + 基准 − 补偿。要让"并入之后画面不动"：
            // raw + 新基准 = raw + 旧基准 − 补偿 ⇒ 新基准 = 旧基准 − 补偿。
            // 符号写反会让线反向跳 2 倍补偿量。
            val merged = GameRotationMath.normalizeSigned(current - safeComp)
            return Decision(
                kind = Kind.MERGE_COMPENSATION,
                offsetDeg = merged,
                clearCompensation = true,
                compensationDeg = safeComp,
                compassAzimuthDeg = compassAzimuthDeg,
                gyroRawDeg = gyroRawDeg,
                refusal = null,
                note = "并入微调：基准 " + signed(current) + " − 补偿 " + signed(safeComp) +
                    " → " + signed(merged) + "（补偿归零）"
            )
        }
        // ---- 未对齐：用磁罗盘定基准（本批新增的真信息）----
        if (!compassValid || !compassAzimuthDeg.isFinite()) {
            return refused(Refusal.NO_COMPASS_READING, gyroRawDeg, compassAzimuthDeg, safeComp)
        }
        val offset = GameRotationMath.normalizeSigned(compassAzimuthDeg - gyroRawDeg)
        return Decision(
            kind = Kind.FROM_COMPASS,
            offsetDeg = offset,
            clearCompensation = false,
            compensationDeg = safeComp,
            compassAzimuthDeg = compassAzimuthDeg,
            gyroRawDeg = gyroRawDeg,
            refusal = null,
            note = "磁罗盘定基准：磁真北 " + fixed(compassAzimuthDeg) + "° − 陀螺原始 " +
                fixed(gyroRawDeg) + "° → 基准 " + signed(offset) +
                if (safeComp != 0.0) "（补偿 " + signed(safeComp) + " 保留，继续叠加）" else ""
        )
    }

    private fun refused(
        reason: Refusal,
        gyroRawDeg: Double,
        compassAzimuthDeg: Double,
        compensationDeg: Double
    ): Decision = Decision(
        kind = Kind.REFUSED,
        offsetDeg = Double.NaN,
        clearCompensation = false,
        compensationDeg = compensationDeg,
        compassAzimuthDeg = compassAzimuthDeg,
        gyroRawDeg = gyroRawDeg,
        refusal = reason,
        note = "拒绝对齐：" + reason.label
    )

    private fun signed(v: Double): String =
        ArCalibrationOffset.signed(v, "°", 1)

    private fun fixed(v: Double): String =
        ArCalibrationOffset.fixed(v, 1)
}
