package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.SelectedSpot

/**
 * 拍照归档路径决策（v0.2.2 子项①：二分支收紧，单一来源）。
 *
 * 契约（v0.2.2 批复，锁死）——**只有两条路径**：
 * - **有图斑上下文** → `{归档根}/{layerBase}/{spotId}/`（layerBase = packName/图层基名）；
 *   路径由 [SelectedSpot] 直接推导，**不读文件夹选择状态流**——消灭
 *   「selectedSpot 与 selectedFolderPath 失步」窗口（重启恢复竞态/时序）。
 * - **无图斑上下文** → `{归档根}/{DIRECT_CAPTURE_DIR}/`（直接拍照子目录）。
 *
 * v0.2.2 变更（原契约 v1 §95「自选文件夹逻辑不变」**作废**）：
 * - 手选文件夹分支删除：文件夹抽屉退化为纯浏览/搜索，不再产生归档目标；
 * - `knownLayerBases` 残留检测删除：手选不再存在，防线失去输入源；
 * - 未选图斑拍照一律落「直接拍照/」，不再落历史手选目录。存量手选目录里的
 *   旧照片由 PhotoMarkScanner 段数兼容天然承接（0/1 段归直接拍照组），不迁移。
 *
 * 路径清洗（非法字符/截断）统一由 CameraRepositoryImpl.sanitizeFolderPath 在
 * 落盘前执行，本函数不做清洗、只做决策。
 */
object ArchivePathResolver {

    /** 直接拍照子目录名（= PhotoMarkScanner.GROUP_DIRECT，组间契约同名）。 */
    const val DIRECT_CAPTURE_DIR = "直接拍照"

    /**
     * 归档相对路径决策（相对 `DCIM/JONY外业相机/`）。
     *
     * @param spot 当前选定图斑（null = 无图斑上下文 → 直接拍照）
     */
    fun resolve(spot: SelectedSpot?): String {
        return if (spot != null) {
            "${spot.packName}/${spot.spotId}"
        } else {
            DIRECT_CAPTURE_DIR
        }
    }
}
