package com.example.xiaofucamera.presentation.permission

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * 权限申请的单一入口。
 *
 * 合并前相机页与地图页各写一份 `rememberLauncherForActivityResult(RequestMultiplePermissions)`，
 * 连回调里的 `result.values.all/any` 都各判一次。现在申请动作只有这一份，
 * **判定交给 [com.example.xiaofucamera.core.PermissionManager]**，调用方按问题选 all 或 any。
 */
class PermissionRequester internal constructor(
    private val launchBlock: (List<String>) -> Unit
) {
    fun launch(permissions: List<String>) = launchBlock(permissions)
}

/**
 * 记住一个权限申请器。
 *
 * 回调里**不要直接相信 result map**：用户可能只授予 COARSE（此时 `FINE=false`、
 * `COARSE=true`），按 `values.all` 判会把可用状态误判成不可用。
 * 统一做法是回调里重新问 PermissionManager 当前系统状态。
 */
@Composable
fun rememberPermissionRequester(
    onResult: (Map<String, Boolean>) -> Unit
): PermissionRequester {
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result -> onResult(result) }
    return remember(launcher) {
        PermissionRequester { permissions -> launcher.launch(permissions.toTypedArray()) }
    }
}
