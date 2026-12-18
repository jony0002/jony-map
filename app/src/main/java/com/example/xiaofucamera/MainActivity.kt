package com.example.xiaofucamera

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.compose.rememberNavController
import com.example.xiaofucamera.presentation.navigation.AppNavHost
import com.example.xiaofucamera.presentation.viewmodel.AppViewModel
import com.example.xiaofucamera.ui.theme.XiaofuCameraTheme
import dagger.hilt.android.AndroidEntryPoint

/**
 * 唯一 Activity，Compose 单 Activity 架构。
 * 还原自反编译产物 MainActivity.java：
 * - 调用 setDecorFitsSystemWindows(window, false) 开启边缘到边缘
 * - setContent 挂载 Compose 内容树
 */
@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        enableEdgeToEdge()

        setContent {
            XiaofuCameraTheme {
                val navController = rememberNavController()
                val appViewModel: AppViewModel = hiltViewModel()

                AppNavHost(
                    navController = navController,
                    appViewModel = appViewModel
                )
            }
        }
    }
}
