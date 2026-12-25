package com.example.xiaofucamera.core.layer

import android.content.Context
import android.os.Build
import android.os.Environment
import java.io.File

/**
 * SHP 双轨数据根裁决（d012 staging 修复 C5，拍板纸面 §3.4；12-23 落码）。
 *
 * - **A10 legacy / A11+ 已授 MANAGE** → 公共根 `JonyMap/data/`（现状契约，逐位回归）；
 * - **A11+ 无 MANAGE** → 应用私有 `getExternalFilesDir(null)/layers/`（无需任何权限；
 *   ⛔ 不进 Download——SHP 层目录是 app 自管数据，仅主库因"电脑直读 .db"才走 Download 兜底）。
 *
 * 裁决逻辑与 [com.example.xiaofucamera.data.store.StoragePolicy.resolve] 同源同判
 * （preferred=false 即未授权态），但**不复用其返回值**——SHP 与主库落点语义不同
 * （主库兜底=Download，SHP 兜底=私有），只共享"是否已授权公共根"这一判定。
 *
 * 调用点（10 处，全仓唯一入口）：导入暂存后的落层、新建空层、扫描、缓存指纹、
 * SHP 采集选层——全部经 [from]，⛔ 不再直接拼 LayerDirectory.dataRoot。
 */
object ShpDataRoot {

    /** A11+ 无 MANAGE 时 SHP 层私有根（相对 getExternalFilesDir(null)）。 */
    const val PRIVATE_SEGMENT = "layers"

    data class Decision(
        val root: File,
        /** true=公共根（现状契约）；false=私有根（未授权兜底）。 */
        val preferred: Boolean,
    )

    /** 纯裁决（JVM 可测；与 StoragePolicy.resolve 同判）。 */
    fun resolve(
        sdkInt: Int,
        manageGranted: Boolean,
        legacyAccess: Boolean,
        extRoot: File,
        privateFilesRoot: File?,
    ): Decision {
        val preferredRoot = File(extRoot, LayerDirectory.PUBLIC_DATA_SEGMENT)
        return when {
            sdkInt < 30 && legacyAccess -> Decision(preferredRoot, preferred = true)
            sdkInt >= 30 && manageGranted -> Decision(preferredRoot, preferred = true)
            // 未授权兜底：私有根（不可用时最后回退 extRoot——不吞错，调用方感知 preferred=false）
            else -> Decision(
                privateFilesRoot?.let { File(it, PRIVATE_SEGMENT) } ?: File(extRoot, PRIVATE_SEGMENT),
                preferred = false,
            )
        }
    }

    /** Android 便捷入口（全仓 10 处调用点统一走这里）。 */
    fun from(context: Context): File {
        val extRoot = Environment.getExternalStorageDirectory()
        val decision = resolve(
            sdkInt = Build.VERSION.SDK_INT,
            manageGranted = com.example.xiaofucamera.data.store.ManageAccessGuide.isManageGranted(context),
            legacyAccess = Build.VERSION.SDK_INT < 29 || (Build.VERSION.SDK_INT < 30 && Environment.isExternalStorageLegacy()),
            extRoot = extRoot,
            privateFilesRoot = context.getExternalFilesDir(null),
        )
        if (!decision.preferred) {
            android.util.Log.w(
                "XC_Storage", "SHP 数据根走私有兜底（无 MANAGE）：${decision.root.absolutePath}"
            )
        }
        return decision.root
    }
}
