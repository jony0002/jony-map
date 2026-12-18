package com.example.xiaofucamera.core

/**
 * 专业版功能门占位（R59 拍板：授权管理最后做；块1 只做占位，未授权不初始化 AR/RTK 数据流）。
 *
 * 标准版 / 专业版同包同版本号；标准版点击 AR / RTK 入口提示购买专业版，且**不启动**
 * AR 叠加 / RTK 链路（无 `XC_Rtk`）。授权轮接入真实授权后，只改这一处判据。
 */
object FeatureGate {
    /** 标准版提示文案（购买引导）。 */
    const val PRO_ONLY_HINT = "该功能为专业版功能，请购买专业版"

    /** 未授权时点击 AR 入口但还没选图斑的提示（UQ-14：先选图斑再进 AR）。 */
    const val SELECT_SPOT_FIRST_HINT = "请先选择图斑"

    /** 块1 恒未授权（授权管理最后做；debug/release 开关细节随授权轮再定）。 */
    fun isProUnlocked(): Boolean = false
}
