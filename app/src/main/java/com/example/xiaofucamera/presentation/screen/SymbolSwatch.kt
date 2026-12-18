package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.core.LayerPanelRules
import com.example.xiaofucamera.core.symbol.SymbolResolver
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.PointShape
import com.example.xiaofucamera.domain.model.SymbolStyle

/**
 * 符号小样（r55c）：分类表「样式」列、默认符号行、图例共用的**唯一**预览组件。
 *
 * 三条口径：
 * 1. **颜色与形状从解析层取**（[SymbolResolver.fromStyle]），预览与地图不会出现
 *    第二套配色/形状规则——图例说蓝色、地图画绿色这种事故，一处都不允许；
 * 2. **尺寸不按 mm 还原**：1.8mm 的点在 28dp 的格子里只有 2px，什么都看不见。
 *    预览按"看得清"的固定像素画（点半径约 7dp、线宽 2dp），只表达"什么形状/什么颜色"；
 *    真实粗细由地图页按 mm 决定，两者不冲突；
 * 3. 线型（虚线/点划线）在预览里**要能看出来**，否则三选一在设置面板里等于三选一
 *    没有区别。
 */
@Composable
fun SymbolSwatch(
    style: SymbolStyle,
    kind: LayerPanelRules.ShapeKind,
    modifier: Modifier = Modifier,
) {
    val type = when (kind) {
        LayerPanelRules.ShapeKind.LINE -> FeatureType.LINE
        LayerPanelRules.ShapeKind.POINT -> FeatureType.POINT
        // 面 / 未知（空层、混合层并列）按面预览：分类符号的主体场景就是图斑
        else -> FeatureType.POLYGON
    }
    val context = LocalContext.current
    val sym = remember(style, type) {
        SymbolResolver.fromStyle(style, type, context.resources.displayMetrics.density)
    }
    val dash = remember(sym.lineType) {
        when (sym.lineType) {
            LineType.SOLID -> null
            LineType.DASHED -> PathEffect.dashPathEffect(floatArrayOf(6f, 4f))
            LineType.DASH_DOT -> PathEffect.dashPathEffect(floatArrayOf(7f, 3f, 1.5f, 3f))
        }
    }
    val icon = remember(sym.pointIconId) {
        val id = sym.pointIconId ?: return@remember null
        val resId = context.resources.getIdentifier(id, "drawable", context.packageName)
        if (resId == 0) null else context.getDrawable(resId)?.mutate()
    }

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w / 2f
        val cy = h / 2f
        when (type) {
            FeatureType.POLYGON -> {
                val inset = maxOf(2.dp.toPx(), w * 0.12f)
                val rectSize = Size(w - inset * 2, h - inset * 2)
                if (sym.filled) {
                    drawRoundRect(
                        color = Color(sym.fillColor),
                        topLeft = Offset(inset, inset),
                        size = rectSize,
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )
                }
                drawRoundRect(
                    color = Color(sym.strokeColor),
                    topLeft = Offset(inset, inset),
                    size = rectSize,
                    cornerRadius = CornerRadius(2.dp.toPx()),
                    style = Stroke(width = previewStroke(w), pathEffect = dash),
                )
            }

            FeatureType.LINE -> {
                val stroke = previewStroke(w)
                val y = cy
                val path = Path().apply {
                    moveTo(2.dp.toPx(), y)
                    lineTo(w - 2.dp.toPx(), y)
                }
                drawPath(path, Color(sym.strokeColor), style = Stroke(width = stroke, pathEffect = dash))
            }

            FeatureType.POINT -> {
                // 预览半径：半个画布减内边距，最大 7dp —— 图例行高 28dp 时正好铺满
                val r = minOf(w, h) / 2f - 3.dp.toPx()
                when (sym.pointShape) {
                    PointShape.ICON -> {
                        if (icon == null) {
                            drawCircle(Color(sym.pointFillColor), radius = r, center = Offset(cx, cy))
                        } else {
                            icon.setTint(sym.pointFillColor)
                            icon.setBounds(
                                (cx - r).toInt(), (cy - r).toInt(),
                                (cx + r).toInt(), (cy + r).toInt(),
                            )
                            drawIntoCanvas { icon.draw(it.nativeCanvas) }
                        }
                    }

                    PointShape.CIRCLE -> {
                        drawCircle(Color(sym.pointFillColor), radius = r, center = Offset(cx, cy))
                        if (sym.drawPointBorder) {
                            drawCircle(
                                Color(sym.pointBorderColor),
                                radius = r,
                                center = Offset(cx, cy),
                                style = Stroke(width = previewStroke(w)),
                            )
                        }
                    }

                    PointShape.SQUARE -> {
                        drawRect(
                            Color(sym.pointFillColor),
                            topLeft = Offset(cx - r, cy - r),
                            size = Size(r * 2, r * 2),
                        )
                        if (sym.drawPointBorder) {
                            drawRect(
                                Color(sym.pointBorderColor),
                                topLeft = Offset(cx - r, cy - r),
                                size = Size(r * 2, r * 2),
                                style = Stroke(width = previewStroke(w)),
                            )
                        }
                    }

                    PointShape.RECTANGLE -> {
                        val halfH = r * 0.6f
                        drawRect(
                            Color(sym.pointFillColor),
                            topLeft = Offset(cx - r, cy - halfH),
                            size = Size(r * 2, halfH * 2),
                        )
                        if (sym.drawPointBorder) {
                            drawRect(
                                Color(sym.pointBorderColor),
                                topLeft = Offset(cx - r, cy - halfH),
                                size = Size(r * 2, halfH * 2),
                                style = Stroke(width = previewStroke(w)),
                            )
                        }
                    }

                    PointShape.TRIANGLE -> {
                        val path = Path().apply {
                            moveTo(cx, cy - r)
                            lineTo(cx + r * 0.866f, cy + r * 0.5f)
                            lineTo(cx - r * 0.866f, cy + r * 0.5f)
                            close()
                        }
                        drawPath(path, Color(sym.pointFillColor))
                        if (sym.drawPointBorder) {
                            drawPath(
                                path,
                                Color(sym.pointBorderColor),
                                style = Stroke(width = previewStroke(w)),
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 预览描边：细但有下限，0.3mm 的边框在 28dp 格子里不能消失。 */
private fun previewStroke(w: Float): Float = (w * 0.08f).coerceIn(1.5f, 3.5f)
