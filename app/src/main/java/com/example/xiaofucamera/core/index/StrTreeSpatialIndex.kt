package com.example.xiaofucamera.core.index

import com.example.xiaofucamera.domain.model.MapFeature
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 自实现 STRtree（Sort-Tile-Recursive 打包 R 树）——r56b 夜 A/B 候选二。
 *
 * ## 为什么自己写
 *
 * 方案红线：**不引入 JTS / 任何新依赖**。STR 打包是 R 树里最简单的一种：
 * 没有分裂/合并/删除，只有"排序 + 切块 + 上收"，约 170 行就能写完，
 * 而且查询路径短、结构紧凑——正是点选这种"只查不改"的场景需要的。
 *
 * ## 打包步骤（`nodeCapacity = 10`）
 *
 * 1. 要素按**中心 x** 排序，切成 `ceil(sqrt(ceil(n/cap)))` 个竖条；
 * 2. 条内按**中心 y** 排序，每 `cap` 个打成一叶；
 * 3. 叶节点的 MBR 作为上一层条目，重复 1~2 直到只剩一个根。
 *
 * ## 半静态红线（方案 §4.1）
 *
 * `build()` 之后**不允许再插入**：STR 的打包顺序就是查询正确性的前提，
 * 插一个要素要么重建整棵树、要么让节点超出容量，两种都会让"树"变成"链表"。
 * 所以 [insert] 在 `build()` 后直接抛 `IllegalStateException`（单测钉住）。
 * 图层数据变化时走**整体重建**（r56c 的防抖 200~300ms 就是为它准备的）。
 *
 * ## 与网格的分工
 *
 * 网格 O(1) 定位、无构建成本，但"大小差异极大"时会被超限表拖住；
 * 树对巨要素友好（MBR 天然包含），代价是构建要排序（n log n）与节点对象。
 * 谁更快由 A/B 的真实数字决定，不在这里预设。
 */
class StrTreeSpatialIndex(
    private val nodeCapacity: Int = 10,
) : SpatialIndex {

    init {
        require(nodeCapacity >= 2) { "nodeCapacity 至少为 2（1 会让每层只减少 1 个节点）" }
    }

    private var bboxes: DoubleArray = DoubleArray(0)
    /** 槽位 → 原始 `features` 下标（空几何被过滤后槽位会压缩，回调必须还原成原始下标）。 */
    private var srcIndex: IntArray = IntArray(0)
    private var count: Int = 0
    private var root: Node? = null
    private var built: Boolean = false
    private val pending = ArrayList<MapFeature>(0)

    override var size: Int = 0
        private set

    override val memoryBytes: Long
        get() {
            var bytes = bboxes.size * 8L + srcIndex.size * 4L
            val r = root ?: return bytes
            val stack = ArrayDeque<Node>()
            stack.addLast(r)
            while (stack.isNotEmpty()) {
                val node = stack.removeLast()
                // 对象头 + 4 个 double + 两个引用 ≈ 56B；条目数组另算
                bytes += 56L
                val kids = node.children
                if (kids != null) {
                    bytes += kids.size * 8L
                    kids.forEach { stack.addLast(it) }
                }
                node.items?.let { bytes += 16L + it.size * 4L }
            }
            return bytes
        }

    override fun build(features: List<MapFeature>) {
        val all = if (pending.isEmpty()) features else features + pending
        pending.clear()
        val boxes = ArrayList<DoubleArray>(all.size)
        val sources = ArrayList<Int>(all.size)
        all.forEachIndexed { index, f ->
            val b = f.bbox() ?: return@forEachIndexed
            boxes.add(b)
            sources.add(index)
        }
        count = boxes.size
        size = count
        bboxes = DoubleArray(count * 4)
        boxes.forEachIndexed { i, b -> b.copyInto(bboxes, i * 4) }
        srcIndex = IntArray(count) { sources[it] }
        root = if (count == 0) null else pack((0 until count).toList())
        built = true
    }

    /**
     * 插入——**只允许在 [build] 之前**。
     *
     * 现在没有业务调用方（图层是全量替换语义），但"半静态"不能只写在注释里：
     * build 前插入的要素会参与下一次打包（真的生效），build 后插入直接抛
     * `IllegalStateException`——两条都由单测钉住。
     */
    fun insert(feature: MapFeature) {
        check(!built) { "STRtree 已 build，禁止插入（半静态）：请重建整棵树" }
        pending.add(feature)
    }

    /** 从下标集合打包出一棵树；递归上收。 */
    private fun pack(indices: List<Int>): Node {
        if (indices.size <= nodeCapacity) {
            val items = indices.toIntArray()
            return leafNode(items)
        }
        // 叶层/中间层统一处理：把"条目"抽象成 (下标, bbox)
        val sliceCount = max(1, ceil(sqrt(ceil(indices.size.toDouble() / nodeCapacity))).toInt())
        val sliceSize = ceil(indices.size.toDouble() / sliceCount).toInt()
        val sortedByX = indices.sortedBy { centerX(it) }
        val nodes = ArrayList<Node>(sliceCount * 2)
        var at = 0
        while (at < sortedByX.size) {
            val end = minOf(at + sliceSize, sortedByX.size)
            val slice = sortedByX.subList(at, end).sortedBy { centerY(it) }
            var i = 0
            while (i < slice.size) {
                val chunk = slice.subList(i, minOf(i + nodeCapacity, slice.size))
                nodes.add(leafNode(chunk.toIntArray()))
                i += nodeCapacity
            }
            at = end
        }
        // 上收：把叶节点当条目继续打包
        return packNodes(nodes)
    }

    private fun packNodes(nodes: List<Node>): Node {
        if (nodes.size == 1) return nodes[0]
        val sliceCount = max(1, ceil(sqrt(ceil(nodes.size.toDouble() / nodeCapacity))).toInt())
        val sliceSize = ceil(nodes.size.toDouble() / sliceCount).toInt()
        val sortedByX = nodes.sortedBy { it.centerX() }
        val parents = ArrayList<Node>(sliceCount * 2)
        var at = 0
        while (at < sortedByX.size) {
            val end = minOf(at + sliceSize, sortedByX.size)
            val slice = sortedByX.subList(at, end).sortedBy { it.centerY() }
            var i = 0
            while (i < slice.size) {
                val chunk = slice.subList(i, minOf(i + nodeCapacity, slice.size))
                parents.add(internalNode(chunk.toTypedArray()))
                i += nodeCapacity
            }
            at = end
        }
        return packNodes(parents)
    }

    private fun centerX(i: Int): Double = (bboxes[i * 4] + bboxes[i * 4 + 2]) / 2.0
    private fun centerY(i: Int): Double = (bboxes[i * 4 + 1] + bboxes[i * 4 + 3]) / 2.0

    private fun leafNode(items: IntArray): Node {
        var minLon = Double.MAX_VALUE
        var minLat = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        for (i in items) {
            val b = i * 4
            if (bboxes[b] < minLon) minLon = bboxes[b]
            if (bboxes[b + 1] < minLat) minLat = bboxes[b + 1]
            if (bboxes[b + 2] > maxLon) maxLon = bboxes[b + 2]
            if (bboxes[b + 3] > maxLat) maxLat = bboxes[b + 3]
        }
        return Node(minLon, minLat, maxLon, maxLat, null, items)
    }

    private fun internalNode(children: Array<Node>): Node {
        var minLon = Double.MAX_VALUE
        var minLat = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        for (c in children) {
            if (c.minLon < minLon) minLon = c.minLon
            if (c.minLat < minLat) minLat = c.minLat
            if (c.maxLon > maxLon) maxLon = c.maxLon
            if (c.maxLat > maxLat) maxLat = c.maxLat
        }
        return Node(minLon, minLat, maxLon, maxLat, children, null)
    }

    override fun forEachCandidate(
        latitude: Double,
        longitude: Double,
        toleranceMeters: Double,
        action: (Int) -> Unit,
    ) {
        val r = root ?: return
        val rect = QueryRect.of(latitude, longitude, toleranceMeters)
        search(r, rect, action)
    }

    private fun search(node: Node, rect: DoubleArray, action: (Int) -> Unit) {
        // 直接比 4 个 double，不 new doubleArrayOf：search 是点选主路径，
        // 每访问一个节点分配一次，在密集区就是每点击几十次 GC 压力。
        if (node.minLon > rect[2] || node.maxLon < rect[0] ||
            node.minLat > rect[3] || node.maxLat < rect[1]
        ) return
        val kids = node.children
        if (kids != null) {
            for (k in kids) search(k, rect, action)
            return
        }
        val items = node.items ?: return
        for (i in items) {
            val b = i * 4
            if (bboxes[b] <= rect[2] && bboxes[b + 2] >= rect[0] &&
                bboxes[b + 1] <= rect[3] && bboxes[b + 3] >= rect[1]
            ) {
                action(srcIndex[i])
            }
        }
    }

    private class Node(
        @JvmField val minLon: Double,
        @JvmField val minLat: Double,
        @JvmField val maxLon: Double,
        @JvmField val maxLat: Double,
        @JvmField val children: Array<Node>?,
        @JvmField val items: IntArray?,
    ) {
        fun centerX(): Double = (minLon + maxLon) / 2.0
        fun centerY(): Double = (minLat + maxLat) / 2.0
    }
}
