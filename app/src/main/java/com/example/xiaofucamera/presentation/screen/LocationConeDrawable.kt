package com.example.xiaofucamera.presentation.screen

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.example.xiaofucamera.core.BarometerAltitude
import com.example.xiaofucamera.core.DeviceOrientationSource
import com.example.xiaofucamera.domain.model.DeviceOrientation
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * 地图定位指示器：蓝色定位点 + 相机方位视锥（扇形）。
 *
 * 替代 osmdroid 默认的 MyLocationNewOverlay 小人图标：
 * - 中心圆点表示当前位置；
 * - 半透明扇形表示手机镜头朝向（0°=正北=屏幕上方），随罗盘实时旋转。
 */
class LocationConeDrawable(
    private val density: Float,
    private val drawCone: Boolean = true
) : Drawable() {

    /** 方位角（度，0=北，顺时针）。设置后自动重绘。 */
    var azimuth: Float = 0f
        set(value) {
            field = value
            invalidateSelf()
        }

    private val dotOuterRadius = 8f * density
    private val dotInnerRadius = 5.5f * density
    private val coneRadius = 36f * density
    private val coneHalfAngle = 26f

    private val coneFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x552196F3
        style = Paint.Style.FILL
    }
    private val coneStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x882196F3.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val dotRing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val dotCore = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2196F3.toInt()
        style = Paint.Style.FILL
    }

    override fun getIntrinsicWidth(): Int = (96f * density).toInt()

    override fun getIntrinsicHeight(): Int = (96f * density).toInt()

    override fun draw(canvas: Canvas) {
        val cx = bounds.exactCenterX()
        val cy = bounds.exactCenterY()
        if (drawCone) {
            val path = Path().apply {
                moveTo(cx, cy)
                listOf(azimuth - coneHalfAngle, azimuth + coneHalfAngle).forEach { angle ->
                    val radians = Math.toRadians(angle.toDouble())
                    lineTo(
                        cx + (coneRadius * sin(radians)).toFloat(),
                        cy - (coneRadius * cos(radians)).toFloat()
                    )
                }
                close()
            }
            canvas.drawPath(path, coneFill)
            canvas.drawPath(path, coneStroke)
        }
        canvas.drawCircle(cx, cy, dotOuterRadius, dotRing)
        canvas.drawCircle(cx, cy, dotInnerRadius, dotCore)
    }

    override fun setAlpha(alpha: Int) {
        coneFill.alpha = alpha
        coneStroke.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        coneFill.colorFilter = colorFilter
        coneStroke.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

/**
 * 气压计海拔快照，每 2 秒取一次。
 *
 * 传感器回调本身不触发 Compose 重组（[BarometerAltitude] 是普通单例），所以这里用低频轮询
 * 把最新估算搬进状态。
 *
 * **校准不在这里做**：该不该拿卫星海拔去校准，由 `AltitudeResolver` 统一判定。
 * 之前本函数自己也判一次（`if (gnssAltitude != null) calibrate(...)`），与成片那份策略
 * 并列存在，正是「两处同时改对才算对」的来源。
 *
 * @return 气压计估算海拔（米）；无气压计或尚无读数时为 null
 */
@Composable
fun rememberBarometricSnapshot(): Double? {
    var value by remember { mutableStateOf<Double?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            value = BarometerAltitude.estimateMeters()
            delay(2000L)
        }
    }
    return value
}

/**
 * 订阅设备姿态（方位角 / 俯仰角 / 横滚角）。
 *
 * 监听与 remap 换算都在 [DeviceOrientationSource] 单例里，这里只做「订阅 → Compose 状态」。
 * 相机页与地图页订阅的是**同一个**实例，不再各自 registerListener。
 *
 * **生命周期跟着 composable 走**：进页面 acquire（0→1 注册传感器），
 * 离开页面 release（1→0 注销）。这正是本次补课的重点——旧写法只 `start` 不 `release`，
 * 传感器从 App 启动起就一直按 UI 速率出数，设置页/相册页待着时白耗电。
 *
 * 副作用：退订后 [DeviceOrientationSource.orientation] 保留最后一帧（不重置），
 * 所以重进页面时会先看到上一次的旧方位角，等首帧到达后被覆盖——见该类的「退订空窗」说明。
 */
@Composable
fun rememberDeviceOrientation(): DeviceOrientation {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        // start 只记 Context（幂等），真正的注册在 acquire 里按引用计数决定
        DeviceOrientationSource.start(context)
        DeviceOrientationSource.acquire()
        onDispose { DeviceOrientationSource.release() }
    }
    return DeviceOrientationSource.orientation.collectAsState().value
}
