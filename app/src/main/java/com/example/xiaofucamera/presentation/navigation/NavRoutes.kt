package com.example.xiaofucamera.presentation.navigation

sealed class NavRoutes(val route: String) {
    data object Splash : NavRoutes("splash")
    data object Camera : NavRoutes("camera")
    data object Gallery : NavRoutes("gallery")
    data object PhotoViewer : NavRoutes("photo_viewer/{photoIndex}") {
        fun createRoute(photoIndex: Int): String = "photo_viewer/$photoIndex"
    }
    data object Settings : NavRoutes("settings")
    data object About : NavRoutes("about")
    data object PrivacyPolicy : NavRoutes("privacy_policy")
    data object UserAgreement : NavRoutes("user_agreement")
    data object PermissionDesc : NavRoutes("permission_desc")
    data object MapView : NavRoutes("map_view")

    /**
     * 外业自检（v0.5.0，**临时脚手架**）。
     *
     * 用途单一：让 ⑥ / E-1 / D 三项跑通一遍实测。测过即撤——删掉这条路由、
     * 设置页的那个入口项、`core/test/` 与 `TestModePanel.kt` 即可，
     * 普通使用路径一行都不依赖它。
     */
    data object TestMode : NavRoutes("test_mode")

    /**
     * 图斑属性页（v0.2 R2）：全字段表格 + 拍照/浏览照片。
     * layerName / spotId 已是清洗后的目录名（无 `/` 等路径字符），
     * 但可含中文/下划线——构建路由时调用方须 [android.net.Uri.encode]。
     */
    data object SpotAttribute : NavRoutes(
        "spot_attribute/{layerName}/{spotId}/{featureIndex}"
    ) {
        fun createRoute(layerName: String, spotId: String, featureIndex: Int): String =
            "spot_attribute/" +
                android.net.Uri.encode(layerName) + "/" +
                android.net.Uri.encode(spotId) + "/$featureIndex"
    }
}
