package com.example.xiaofucamera.presentation.screen

import android.app.Activity
import android.graphics.drawable.ColorDrawable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 启动引导页：应用图标 + 应用名。
 *
 * 背景色与窗口背景（@color/splash_background）、
 * Android 12+ 系统启动画面（windowSplashScreenBackground）三者同色，
 * 冷启动全程没有任何黑屏或桌面闪现：
 *   窗口底色(浅蓝) → 系统启动画面(浅蓝+图标) → 本页(浅蓝渐变+图标+文字) → 相机页(黑)
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity

    // 状态栏图标不在这里设：v0.2.3 r35 起统一由 AppNavHost 按路由设值，各页不再自行设置/还原。

    // 入场动画：从 0.6 淡入到 1，避免首帧一片空白；缩放从 0.94 到 1
    val alpha = remember { Animatable(0.6f) }
    val scale = remember { Animatable(0.94f) }

    LaunchedEffect(Unit) {
        launch {
            alpha.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
        }
        launch {
            scale.animateTo(1f, tween(durationMillis = 520, easing = FastOutSlowInEasing))
        }

        delay(1500L)
        // 进入相机页前把窗口底色切回黑色：相机页本身是纯黑底，切换瞬间不会闪浅色
        runCatching {
            activity?.window?.setBackgroundDrawable(ColorDrawable(0xFF000000.toInt()))
        }
        onFinished()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFFF6FAFE), Color(0xFFE7EFF8), Color(0xFFE1EBF7))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.graphicsLayer {
                this.alpha = alpha.value
                scaleX = scale.value
                scaleY = scale.value
            }
        ) {
            // 图标：透明底，球体直接浮在渐变背景上，不再垫一块白色画布
            Image(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = "JONY外业相机",
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(168.dp)
            )

            Spacer(Modifier.height(30.dp))

            // 主标题：品牌蓝 + 超粗 + 放宽字距，与图标的立体蓝色呼应
            // padding 补偿 letterSpacing 在末字符后多出的一格，保证视觉真正居中
            Text(
                text = "JONY",
                color = Color(0xFF1550A8),
                fontSize = 30.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 4.sp,
                modifier = Modifier.padding(start = 4.dp)
            )

            Spacer(Modifier.height(8.dp))

            // 副标题：深灰蓝 + 中等字重 + 更宽字距，中文疏朗稳重
            Text(
                text = "外业相机",
                color = Color(0xFF3E4E64),
                fontSize = 19.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 7.sp,
                modifier = Modifier.padding(start = 7.dp)
            )
        }
    }
}
