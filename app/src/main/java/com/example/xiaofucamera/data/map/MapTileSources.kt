package com.example.xiaofucamera.data.map

import com.example.xiaofucamera.domain.model.MapBaseLayer
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.MapTileIndex

/**
 * 卫星影像底图源（v0.2.3 第 2 件：谷歌源退役，仅留天地图与 ArcGIS）。
 *
 * 还原说明：反编译产物里只剩枚举与 UI 入口，瓦片解析层被 R8 混淆丢失，
 * URL 按底图名称与连通性实测推断（2026-10-12 实测：ArcGIS 本机可达 http=200，
 * 天地图服务器可达但需要真实 tk）。
 */
object MapTileSources {

    /** 按枚举与天地图 API Key 解析底图源；key 缺失时回退 ArcGIS（与原 App fromString 回退一致）。 */
    fun resolve(baseLayer: MapBaseLayer, tiandituApiKey: String): OnlineTileSourceBase =
        when (baseLayer) {
            MapBaseLayer.TIANDITU_IMAGERY ->
                if (tiandituApiKey.isNotBlank()) tianditu(tiandituApiKey) else arcgis()
            MapBaseLayer.ARCGIS_WAYBACK -> arcgis()
        }

    /**
     * 天地图卫星影像（WMTS 瓦片）。
     * 申请地址：https://console.tianditu.gov.cn/api/key（免费，浏览器端类型 key）。
     */
    fun tianditu(apiKey: String): OnlineTileSourceBase = object : OnlineTileSourceBase(
        "天地图影像",
        3, 18, 256, ".png",
        arrayOf("https://t0.tianditu.gov.cn/", "https://t1.tianditu.gov.cn/")
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            // 天地图 WMTS：LAYER=img 为卫星影像，TILEMATRIXSET=w 为 Web 墨卡托
            return baseUrl + "img_w/wmts" +
                "?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=img" +
                "&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles" +
                "&TILEMATRIX=$z&TILEROW=$y&TILECOL=$x&tk=$apiKey"
        }
    }

    /**
     * 天地图影像注记（v0.2.3 第 2 件：「天地图影像标注」条目）。
     *
     * LAYER=cia 为中文注记层，透明 PNG，作为**叠加层**盖在影像之上，
     * 不替换底图源。与 [tianditu] 同 tk、同瓦片矩阵。
     */
    fun tiandituAnnotation(apiKey: String): OnlineTileSourceBase = object : OnlineTileSourceBase(
        "天地图影像注记",
        3, 18, 256, ".png",
        arrayOf("https://t0.tianditu.gov.cn/", "https://t1.tianditu.gov.cn/")
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            return baseUrl + "cia_w/wmts" +
                "?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=cia" +
                "&STYLE=default&TILEMATRIXSET=w&FORMAT=tiles" +
                "&TILEMATRIX=$z&TILEROW=$y&TILECOL=$x&tk=$apiKey"
        }
    }

    /**
     * ArcGIS World Imagery（Wayback 的同域名当前版，稳定可达，作为默认回退底图）。
     * 注意 ArcGIS 的瓦片顺序是 z / y / x。
     */
    fun arcgis(): OnlineTileSourceBase = object : OnlineTileSourceBase(
        "ArcGIS影像",
        3, 19, 256, ".jpg",
        arrayOf("https://server.arcgisonline.com/")
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            val y = MapTileIndex.getY(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            return baseUrl + "ArcGIS/rest/services/World_Imagery/MapServer/tile/$z/$y/$x"
        }
    }
}
