package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.BuildConfig
import com.example.xiaofucamera.R
import com.example.xiaofucamera.ui.theme.XiaofuCameraTheme

@Composable
fun AboutScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_about)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.settings_about))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium)
            Text(
                // 版本号只认构建产物（versionName），不在资源里写死字面量——
                // 曾出现 strings 里「版本 0.1」与 versionName 0.2.3 不一致的残留。
                stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                stringResource(R.string.settings_about_desc),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 12.dp)
            )
            // 块2a-1（R3 拍板 5 / R4 补条 3）：照片单源 SpotPhotoDirectory（2026-12-21 Android 10 真机回退为 DCIM/JonyMap；旧版 DCIM/JONY外业相机，v1 不迁移）
            Text(
                stringResource(R.string.about_photo_dir_note),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 16.dp)
            )
        }
    }
}

/**
 * IDE 静态预览：Android Studio 打开本文件后，右侧 Split/Design 窗格直接渲染界面，
 * 不需要模拟器，也不需要安装 APK；改代码后预览自动刷新。
 */
@Preview(showBackground = true, widthDp = 360, heightDp = 720, name = "关于页预览")
@Composable
private fun AboutScreenPreview() {
    XiaofuCameraTheme {
        AboutScreen(onBack = {})
    }
}
