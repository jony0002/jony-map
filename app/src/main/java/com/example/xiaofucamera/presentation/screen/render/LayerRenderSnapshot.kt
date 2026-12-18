package com.example.xiaofucamera.presentation.screen.render

import android.graphics.Path
import com.example.xiaofucamera.core.render.DrawMode
import com.example.xiaofucamera.core.render.PointShapeGeometry
import com.example.xiaofucamera.core.render.RenderPlan
import com.example.xiaofucamera.core.render.RenderStyleKey
import com.example.xiaofucamera.core.render.ScreenGeometry
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LabelSpec

/**
 * 一个「合并桶」的成品 Path（同键要素全部合进一条路径）。
 *
 * 建好之后**只读**：绘制线程只读、后台线程只写新实例，整体 swap。
 * 这是「不做逐条替换、永不出现半新半旧」的前提（方案 §6.4）。
 */
class BucketPaths(
    val key: RenderStyleKey,
    val path: Path,
    val features: Int,
)

/**
 * 虚线桶：每个要素一条独立 Path（虚线相位不能跨要素连续）。
 */
class DashedPaths(
    val key: RenderStyleKey,
    val paths: List<Path>,
    val features: Int,
)

/**
 * 点位桶：圆心/图标中心坐标（x,y 交替）。
 *
 * 圆必须 `drawCircle`、图标必须 `Drawable.draw`，都不进 Path（方案 §5.2）。
 */
class PointMarks(
    val key: RenderStyleKey,
    val xs: FloatArray,
    val ys: FloatArray,
    val features: Int,
) {
    val count: Int get() = xs.size
}

/**
 * 一层要素的**不可变渲染快照**（r56c）。
 *
 * 全部坐标是**屏幕像素**，且以构建时的地图中心为原点基准（构建时中心正好落在
 * 画布中心）。于是平移时不需要重投影：只要把整块 `canvas.translate(dx,dy)`，
 * 就是逐像素等价的（方案 §6.5「平移是纯位移」）。
 *
 * 快照绑定构建时的 `zoom` / `center` / 画布尺寸：绘制端据此算位移与缩放补偿，
 * 一旦发现偏离超过阈值就请求重建（防抖 250ms）。
 */
class LayerRenderSnapshot(
    val requestId: Long,
    val centerLat: Double,
    val centerLon: Double,
    val zoom: Double,
    val widthPx: Int,
    val heightPx: Int,
    val buckets: List<BucketPaths>,
    val dashed: List<DashedPaths>,
    val marks: List<PointMarks>,
    /** 快照覆盖的要素数（逐块构建时是累计值）。 */
    val featureCount: Int,
    /** 被视口裁掉的要素数。 */
    val culledOut: Int,
    /** 被抽样丢掉的要素数（0 = 未抽样）。 */
    val sampledOut: Int,
    /** 本块（或累计）构建耗时。 */
    val buildMs: Long,
    /** 是否已覆盖全部可见要素（false = L2 还在补）。 */
    val complete: Boolean,
    /** 快照绑定的标注配置：变了必须重建（否则标注会沿用旧模板/旧颜色）。 */
    val label: LabelSpec?,
    /** 快照绑定的图层符号配置：同上。 */
    val symbolHash: Int,
) {
    val bucketCount: Int get() = buckets.size + dashed.size + marks.size
}

/**
 * 把纯 JVM 的 [RenderPlan] 编译成 Android `Path`。
 *
 * **必须在后台线程调用**：Path 的构建是 O(顶点数) 的实打实工作，
 * 1 万图斑 240 万顶点在主线程做就是 840ms 的来源本身。
 */
object SnapshotCompiler {

    fun compileBuckets(plan: RenderPlan): List<BucketPaths> =
        plan.buckets.map { geometry ->
            val path = Path()
            if (geometry.key.type == FeatureType.POINT) {
                appendPointShapes(path, geometry)
            } else {
                appendSubPaths(path, geometry, closeEach = geometry.key.type == FeatureType.POLYGON)
            }
            BucketPaths(geometry.key, path, geometry.featureCount)
        }

    fun compileDashed(plan: RenderPlan): List<DashedPaths> =
        plan.dashed.map { geometry ->
            val paths = ArrayList<Path>(geometry.subPathCount)
            for (s in geometry.starts.indices) {
                val from = geometry.starts[s]
                val to = if (s + 1 < geometry.starts.size) geometry.starts[s + 1] else geometry.coords.size
                if (to - from < 4) continue // 少于两个顶点画不出线
                val path = Path()
                path.moveTo(geometry.coords[from], geometry.coords[from + 1])
                var i = from + 2
                while (i + 1 < to) {
                    path.lineTo(geometry.coords[i], geometry.coords[i + 1])
                    i += 2
                }
                if (geometry.key.type == FeatureType.POLYGON) path.close()
                paths.add(path)
            }
            DashedPaths(geometry.key, paths, geometry.featureCount)
        }

    fun compileMarks(plan: RenderPlan): List<PointMarks> =
        plan.marks.map { geometry ->
            val n = geometry.vertexCount
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            for (i in 0 until n) {
                xs[i] = geometry.coords[i * 2]
                ys[i] = geometry.coords[i * 2 + 1]
            }
            PointMarks(geometry.key, xs, ys, geometry.featureCount)
        }

    /** 面/线：逐子路径 moveTo + lineTo，**绝不跨要素 lineTo**（会连出假线）。 */
    private fun appendSubPaths(path: Path, geometry: ScreenGeometry, closeEach: Boolean) {
        val coords = geometry.coords
        for (s in geometry.starts.indices) {
            val from = geometry.starts[s]
            val to = if (s + 1 < geometry.starts.size) geometry.starts[s + 1] else coords.size
            if (to - from < 2) continue
            path.moveTo(coords[from], coords[from + 1])
            var i = from + 2
            while (i + 1 < to) {
                path.lineTo(coords[i], coords[i + 1])
                i += 2
            }
            if (closeEach) path.close()
        }
    }

    /** 方/长方/三角点：每个点一个闭合子路径（圆与图标不走这里）。 */
    private fun appendPointShapes(path: Path, geometry: ScreenGeometry) {
        val radius = geometry.key.pointRadiusPx
        if (geometry.key.drawMode == DrawMode.BUCKET) {
            // 只有 BUCKET 形状点会进来；这里再兜一层，防止将来有人把 CIRCLE 误分类
            for (i in 0 until geometry.vertexCount) {
                val cx = geometry.coords[i * 2]
                val cy = geometry.coords[i * 2 + 1]
                val v = PointShapeGeometry.vertices(geometry.key.pointShape, cx, cy, radius)
                if (v.isEmpty()) continue
                path.moveTo(v[0], v[1])
                var k = 2
                while (k + 1 < v.size) {
                    path.lineTo(v[k], v[k + 1])
                    k += 2
                }
                path.close()
            }
        }
    }
}
