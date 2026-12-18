package com.example.xiaofucamera.core

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 运行时权限的判定与清单的唯一来源。
 *
 * 合并前散在三处：相机页一份 `all` 组合判定 + 一份 RequestMultiplePermissions，
 * 地图页一份 `any` 判定 + 另一份 RequestMultiplePermissions，拍照元数据再手写一遍 `any`。
 *
 * ## 两个判定方法刻意并存，不要合并
 *
 * [allGranted] 与 [anyGranted] 回答的是两个不同的问题，混用会出行为错误：
 *
 * | 语义 | 回答的问题 | 用在哪 | 判据 |
 * |---|---|---|---|
 * | all | 「这个页面能不能用」 | 相机页的必需权限门 | 相机（+API28- 写存储）缺一个就不可用 |
 * | any | 「这个能力有没有」 | 定位是否可用 | FINE 或 COARSE **任一**即可 |
 *
 * 定位必须用 any：用户只给「大致位置」时，经纬度行照样该出现（精度低而已）。
 * 用 all 判定会把这类用户的水印坐标整个抹掉——那是功能缺失，不是权限收紧。
 *
 * ## 与「必需 vs 可选」是两件事
 *
 * all/any 是**同一能力的门槛高低**；「必需 vs 可选」是**该能力缺席要不要挡住页面**。
 * 相机页把定位从必需改成可选（见 [requiredCameraPermissions]），
 * 定位的判定依旧是 any —— 两处改动互不影响。
 */
@Singleton
class PermissionManager @Inject constructor(
    @ApplicationContext private val context: Context
) {

    /**
     * 相机页的**必需**权限：只有这些缺了才挡住整页。
     *
     * 定位**不在**其中：拒绝定位只让水印的经纬度/海拔行消失，相机照常可用。
     * （阶段 2 T6 的原始预期语义；此前定位被误列入必需，拒绝后整页不可用。）
     */
    fun requiredCameraPermissions(): List<String> = buildList {
        add(Manifest.permission.CAMERA)
        // v0.2.1 第 7 件：API 28-29 写公共 DCIM 走 File 管线（requestLegacyExternalStorage
        // 已开启，API 29 仍需 WRITE 运行时授权）；30+ 靠 MANAGE_EXTERNAL_STORAGE，不需要
        if (Build.VERSION.SDK_INT <= 29) {
            add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    /** 定位权限组：申请时两个一起要，判定时按 [anyGranted]。 */
    fun locationPermissions(): List<String> = listOf(
        Manifest.permission.ACCESS_FINE_LOCATION,
        Manifest.permission.ACCESS_COARSE_LOCATION
    )

    /** all 语义：全部授予才为 true。用于「必需权限门」。 */
    fun allGranted(permissions: List<String>): Boolean = permissions.all(::isGranted)

    /** any 语义：任一授予即为 true。用于「单能力是否可用」。 */
    fun anyGranted(permissions: List<String>): Boolean = permissions.any(::isGranted)

    fun isGranted(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    /** 定位能力是否可用（any：FINE 或 COARSE 任一）。 */
    fun isLocationAvailable(): Boolean = anyGranted(locationPermissions())
}
