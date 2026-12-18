package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.R

@Composable
fun UserAgreementScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                // 还原推断：现有资源未包含独立用户协议标题，复用应用名避免硬编码文案。
                title = { Text(stringResource(R.string.app_name)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, stringResource(R.string.app_name))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(24.dp)
        ) {
            Text(stringResource(R.string.settings_about_desc))
            Text(
                stringResource(R.string.permission_camera_required),
                modifier = Modifier.padding(top = 16.dp)
            )
            Text(
                stringResource(R.string.permission_location_required),
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                stringResource(R.string.permission_storage_required),
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
