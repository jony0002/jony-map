package com.example.xiaofucamera.core.layer

import java.io.File

/**
 * 阶段 3 R1（Q-FD-06~14）：存量 SHP 迁主库的预检规则（P1~P7）与 V-FD 校验结果模型（纯函数，JVM 可测）。
 *
 * 预检**只读**（不在手机上生成任何文件）；任一项不过 → 拒绝并保持旧 SHP 只读、给原文案：
 * - P1 文件齐套（shp/shx/dbf/prj/cpg）；
 * - P2 层名合法且 ≠ `default`（工程目录名）/ 主库同名层（未完成续传除外，由编排判定）；
 * - P3 `.shp` 结构：recordNo 连续 1..N（**不放宽**，`xiaoban4490` 原文案复现）+.shx 记录数一致；
 * - P4 `.cpg` 声明 UTF-8（缺/非 UTF-8 拒绝，不转码）；
 * - P5 几何单一 2D POINT/LINE/POLYGON + CRS=EPSG:4490（非 4490 / Z·M / 混合拒绝，不转换不降维）；
 * - P6 空层（0 要素）允许迁入；
 * - P7 无其他在途导入残留（`import_offset_<lid>` 非空属于其他层时拒绝）。
 *
 * 名称字段缺失（`noname4490`）**不拒**：迁移不要求 nameField（身份是 JONYID，Q-FD-13 一视同仁）。
 */
object ShpMigrationRules {

    const val PROJECT_DIR_NAME = "default"

    const val HINT_NAME_CONFLICT = "层名与工程目录冲突"
    const val HINT_DUPLICATE_LAYER = "主库已存在同名层"
    const val HINT_OTHER_IN_FLIGHT_PREFIX = "存在未完成的导入（层「"

    const val VFD_01 = "V-FD-01"
    const val VFD_02 = "V-FD-02"
    const val VFD_03 = "V-FD-03"
    const val VFD_04 = "V-FD-04"
    const val VFD_05 = "V-FD-05"
    const val VFD_06 = "V-FD-06"
    const val VFD_07 = "V-FD-07"
    val VFD_IDS: List<String> = listOf(VFD_01, VFD_02, VFD_03, VFD_04, VFD_05, VFD_06, VFD_07)

    const val PASS = "PASS"
    const val FAIL = "FAIL"

    /** audit op（TEXT 列，无 DDL 变更；Q-FD-08）。 */
    const val OP_CREATE = "CREATE"
    const val OP_IMPORT = "IMPORT"
    const val OP_MIGRATE = "MIGRATE"

    /** V-FD 校验结果（7 项逐项结果 + 汇总）。 */
    data class VfdResult(
        val checks: Map<String, String>,
        val failures: List<String>,
    ) {
        val passed: Boolean get() = failures.isEmpty()
        val summary: String get() = if (passed) "PASS" else "FAIL"
    }

    // ---- P1 文件齐套 ----

    fun checkFileSet(dir: File, base: String): String? {
        val required = listOf("shp", "shx", "dbf", "prj", "cpg").map { LayerFileNaming.fileName(base, it) }
        val missing = required.filterNot { File(dir, it).isFile }
        if (missing.isEmpty()) return null
        return "文件组不完整（缺：${missing.joinToString("、")}）"
    }

    // ---- P2 层名 ----

    fun checkLayerName(layerName: String): String? = LayerFieldRules.validateLayerName(layerName)

    /** 层名/目录名与主库工程目录冲突（`data/default`）。 */
    fun checkProjectDirConflict(layerName: String, dirName: String): String? {
        val name = layerName.trim()
        if (name == PROJECT_DIR_NAME || dirName == PROJECT_DIR_NAME) return HINT_NAME_CONFLICT
        return null
    }

    // ---- P3 结构 ----

    fun checkStructure(dir: File, base: String): String? {
        val shp = File(dir, LayerFileNaming.fileName(base, "shp"))
        val scan = ShpStructureCheck.scanShp(shp)
        if (!scan.valid) {
            return "文件组不一致（.shp 结构异常：${scan.reason}）"
        }
        val shx = File(dir, LayerFileNaming.fileName(base, "shx"))
        val shxCount = ShpStructureCheck.scanShxCount(shx)
        if (shxCount < 0) return "文件组不一致（.shx 结构异常）"
        if (shxCount != scan.count) {
            return "文件组不一致（.shx 记录数 $shxCount 与 .shp 记录数 ${scan.count} 不一致）"
        }
        return null
    }

    // ---- P4 cpg ----

    fun checkCpg(cpgText: String?): String? {
        if (cpgText.isNullOrBlank()) return ShpImportRules.HINT_CPG_MISSING
        if (!ShpImportRules.isUtf8Cpg(cpgText)) return ShpImportRules.HINT_CPG_NOT_UTF8
        return null
    }

    // ---- P5 几何 + 坐标系 ----

    fun checkGeometry(shapeType: Int, recordShapeTypes: Set<Int>, featureCount: Int): String? {
        val hasZm = ShpImportRules.isZm(shapeType) || recordShapeTypes.any { ShpImportRules.isZm(it) }
        if (hasZm) return ShpImportRules.HINT_GEOM_ZM
        val nonNull = recordShapeTypes.filter { it != 0 }.toSet()
        val nullMixed = recordShapeTypes.contains(0) && nonNull.isNotEmpty()
        val homogeneous = if (featureCount == 0) {
            ShpImportRules.is2DSupported(shapeType)
        } else {
            ShpImportRules.is2DSupported(shapeType) && !nullMixed &&
                nonNull.size == 1 && nonNull.first() == shapeType
        }
        if (!homogeneous) return ShpImportRules.HINT_GEOM_MIXED
        return null
    }

    fun checkCrs(crsClass: LayerCrsRules.CrsClass): String? = when (crsClass) {
        LayerCrsRules.CrsClass.NOT_4490 -> ShpImportRules.HINT_CRS_NOT_4490
        LayerCrsRules.CrsClass.UNKNOWN -> ShpImportRules.HINT_CRS_UNKNOWN
        LayerCrsRules.CrsClass.EPSG_4490 -> null
    }

    // ---- P7 在途导入 ----

    fun checkOtherInFlight(inFlightLayerNames: List<String>): String? {
        if (inFlightLayerNames.isEmpty()) return null
        val joined = inFlightLayerNames.joinToString("」「")
        return "$HINT_OTHER_IN_FLIGHT_PREFIX$joined」），请先完成或重试"
    }
}
