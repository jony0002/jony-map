package com.example.xiaofucamera.domain.model

import com.example.xiaofucamera.core.geomag.MagneticDeclination
import com.example.xiaofucamera.core.geomag.TrueNorth
import kotlinx.serialization.Serializable

/**
 * 照片标记层单条记录（v0.2.1 第 12 件）。
 *
 * 数据源 = 磁盘递归扫描 DCIM/JONY外业相机/（不设深度上限），
 * 拍摄点坐标与朝向来自照片 EXIF（GPS 经纬度 + GPSImgDirection 方位角），
 * EXIF 读取结果随索引缓存持久化（DataStore），重启不再重扫。
 *
 * 序列化仅用于索引缓存（PhotoMarkIndexStore），字段演进须向后兼容
 * （新增字段带默认值；删字段会导致旧索引解析失败 → 缓存作废全量重扫，可接受）。
 */
@Serializable
data class PhotoMarkItem(
    /** 照片绝对路径（MediaStore DATA 同形，如 /storage/emulated/0/DCIM/...）。 */
    val path: String,
    val name: String,
    /** EXIF GPS 纬度；null = 照片无定位（显式进「未定位」分组，禁止静默丢弃）。 */
    val latitude: Double? = null,
    val longitude: Double? = null,
    /** EXIF GPSImgDirection 方位角（度，0=北）；null = 无朝向，箭头不旋转。 */
    val azimuth: Float? = null,
    /** 拍摄时间（文件 lastModified，排序展示用）。 */
    val capturedAt: Long = 0L,
    val size: Long = 0L,
) {

    /**
     * 真北方位角（**显示口径**）——箭头方向、详情页「方位角」都用它。
     *
     * EXIF `GPSImgDirection` 存的是**磁北**（历史照片与行业惯例同口径，数据层保持不动），
     * 这里在**读取时**按照片自己的坐标补上磁偏角，于是：
     * 存量数据零迁移，App 内显示统一真北。
     *
     * 回退顺序：无方位角 → `null`（不画箭头）；有方位角但无坐标 → 原值
     * （没有坐标就无从算磁偏角，只能保留磁北口径）。
     *
     * 计算走 [MagneticDeclination] 的 0.01° 网格缓存，绘制循环里逐帧调用也只是查表。
     * 串行化：本属性是**派生值**（自定义 getter、无 backing field），不参与索引缓存序列化。
     */
    val trueAzimuth: Float?
        get() {
            val magnetic = azimuth ?: return null
            val lat = latitude ?: return magnetic
            val lon = longitude ?: return magnetic
            return TrueNorth.applyDeclination(
                magnetic,
                MagneticDeclination.declinationDeg(lat, lon, 0.0)
            )
        }
}

/** 照片标记一级分组类型（分组规则锁死，见 PhotoMarkScanner）。 */
enum class PhotoMarkGroupType {
    /** 两级契约 {归档根}/{一级}/{二级}/ 命中的图层组（组名=一级段=图层基名）。 */
    SPOT,
    /** 其余有定位照片（含根目录与一级目录），直属照片挂 [PhotoMarkGroup.directItems]。 */
    DIRECT,
    /** 无 EXIF GPS 的照片——显式分组，禁止静默丢弃（批复规则 1.3）。 */
    UNLOCATED,
}

/** 二级图斑组：同图层基名下的图斑 ID → 照片（跨图层同 ID 天然隔离）。 */
data class PhotoMarkSpotGroup(
    /** 图斑 ID = 父目录相对段的末段。 */
    val spotId: String,
    val items: List<PhotoMarkItem>,
)

/**
 * 照片标记一级分组（打磨批次第 2 件：图层基名 → 图斑 ID → 照片 两级结构）。
 *
 * 组间排序：图层组（按名）在前，直接拍照、未定位殿后；
 * 图层内图斑组按名排序；组内照片按拍摄时间倒序（最新在前）。
 */
data class PhotoMarkGroup(
    val name: String,
    val type: PhotoMarkGroupType,
    /** 二级图斑组（仅 [PhotoMarkGroupType.SPOT] 层有）。 */
    val spotGroups: List<PhotoMarkSpotGroup> = emptyList(),
    /** 直属照片（直接拍照 / 未定位组的照片；SPOT 层恒空——契约外目录进 DIRECT）。 */
    val directItems: List<PhotoMarkItem> = emptyList(),
) {
    /** 组内照片总数（图层面板计数）。 */
    val totalCount: Int get() = spotGroups.sumOf { it.items.size } + directItems.size

    /** 组内可定位照片数（定位按钮可用性说明）。 */
    val locatedCount: Int
        get() = (spotGroups.sumOf { g -> g.items.count { it.latitude != null && it.longitude != null } } +
            directItems.count { it.latitude != null && it.longitude != null })
}
