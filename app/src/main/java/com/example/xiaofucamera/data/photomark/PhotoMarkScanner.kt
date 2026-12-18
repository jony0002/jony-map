package com.example.xiaofucamera.data.photomark

import com.example.xiaofucamera.domain.model.PhotoMarkGroup
import com.example.xiaofucamera.domain.model.PhotoMarkGroupType
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import com.example.xiaofucamera.domain.model.PhotoMarkSpotGroup
import java.io.File

/**
 * 照片标记扫描与分组（v0.2.1 第 12 件 + 打磨批次第 2 件两级分组，纯逻辑可测）。
 *
 * 分组规则（批复锁死，勿改）：
 * 1. 递归扫描 DCIM/JONY外业相机/，不设深度上限；
 * 2. 文件父目录相对归档根恰为「{一级}/{二级}」两级契约 → 图层组（组名=一级段=
 *    图层基名）下的图斑组（图斑 ID=二级段）；**跨图层同图斑 ID 天然隔离**
 *    （组 key = (一级段, 二级段) 二元组）；更深或更浅的目录 → 直接拍照组；
 * 3. 无 EXIF GPS 的照片 → 显式「未定位」分组，禁止静默丢弃
 *    （GPS 缺失优先于目录契约——无定位无法渲染箭头，归位独立分组）。
 *
 * 组名常量是 UI 与测试的共同契约；组间排序：图层组（按名）→ 直接拍照 → 未定位。
 */
object PhotoMarkScanner {

    const val GROUP_DIRECT = "直接拍照"
    const val GROUP_UNLOCATED = "未定位"

    /** 参与扫描的图片扩展名（与 SpotPhotoDirectory.IMAGE_EXTENSIONS 同契约）。 */
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png")

    /**
     * 递归收集归档根下全部图片文件（不设深度上限；跳过不可读目录，不抛异常）。
     *
     * r28 口径：**永远整盘扫**。归档契约的照片在 `{图层}/{图斑}/` 两层深，
     * 浅扫（只列举 0/1 段）会让所有图层一张都看不见——旧的「按需浅扫 /
     * 按层扫 / 关层跳过」三条路径已在质检 B 批次删除，不要再加回来。
     */
    fun collectImageFiles(root: File): List<File> {
        if (!root.isDirectory) return emptyList()
        val out = ArrayList<File>(64)
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.add(child)
                } else if (child.isFile && child.extension.lowercase() in IMAGE_EXTENSIONS) {
                    out.add(child)
                }
            }
        }
        return out
    }

    /**
     * 分组判定（对单文件）：
     * [relativeDirSegments] = 父目录相对归档根的段列表。
     * - 段数 >= 2 → 图层组（组名=倒数第二段）下的图斑组（图斑 ID=末段）；
     * - 段数 0/1 → 直接拍照组。
     * 返回 null = 直接拍照。
     */
    fun layerAndSpotFor(relativeDirSegments: List<String>): Pair<String, String>? =
        if (relativeDirSegments.size >= 2) {
            relativeDirSegments[relativeDirSegments.size - 2] to relativeDirSegments.last()
        } else null

    /**
     * 把扫描产物（文件 → EXIF 定位）组装成两级组列表（打磨批复 2-1/2-2）。
     * 图层内图斑组按名排序；组间：图层组按名 → 直接拍照 → 未定位；
     * 组内照片按 capturedAt 倒序。
     */
    fun buildGroups(
        items: List<Pair<File, PhotoMarkItem?>>,
        root: File,
    ): List<PhotoMarkGroup> {
        // (图层基名, 图斑ID) → 照片；跨图层同 ID 不合并
        val spots = HashMap<Pair<String, String>, MutableList<PhotoMarkItem>>()
        val direct = ArrayList<PhotoMarkItem>()
        val unlocated = ArrayList<PhotoMarkItem>()
        val rootPath = root.absolutePath.replace('\\', '/').trimEnd('/')
        for ((file, item) in items) {
            if (item == null) continue
            val located = item.latitude != null && item.longitude != null
            if (!located) {
                unlocated.add(item)
                continue
            }
            // 父目录相对段（统一分隔符——Windows/测试临时目录用反斜杠，防切分失效）
            val parent = (file.parentFile?.absolutePath ?: "").replace('\\', '/').trimEnd('/')
            val rel = if (parent.length > rootPath.length && parent.startsWith(rootPath)) {
                parent.substring(rootPath.length + 1)
            } else ""
            val segments = rel.split('/').filter { it.isNotBlank() }
            val layerSpot = layerAndSpotFor(segments)
            if (layerSpot == null) direct.add(item)
            else spots.getOrPut(layerSpot) { ArrayList() }.add(item)
        }
        val comparator = compareByDescending<PhotoMarkItem> { it.capturedAt }
        // 图层组：按图层基名聚合其全部图斑组
        val byLayer = spots.entries.groupBy { it.key.first }
        val layerGroups = byLayer.keys
            .map { layer ->
                PhotoMarkGroup(
                    name = layer,
                    type = PhotoMarkGroupType.SPOT,
                    spotGroups = (byLayer[layer] ?: emptyList())
                        .map { (key, list) ->
                            PhotoMarkSpotGroup(
                                spotId = key.second,
                                items = list.sortedWith(comparator),
                            )
                        }
                        .sortedBy { it.spotId },
                )
            }
            .sortedBy { it.name }
        return layerGroups + listOf(
            PhotoMarkGroup(
                GROUP_DIRECT, PhotoMarkGroupType.DIRECT,
                directItems = direct.sortedWith(comparator),
            ),
            PhotoMarkGroup(
                GROUP_UNLOCATED, PhotoMarkGroupType.UNLOCATED,
                directItems = unlocated.sortedWith(comparator),
            ),
        )
    }
}
