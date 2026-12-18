package com.example.xiaofucamera.presentation.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiaofucamera.core.LayerManagerBarRules
import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFieldType
import com.example.xiaofucamera.domain.model.FeatureType

/** 新建对话框里可编辑的用户字段（[optionsText] 保留原始输入，便于逗号连续输入）。 */
private data class EditableField(
    val def: LayerFieldDef,
    val optionsText: String = "",
)

private fun parseOptions(text: String): List<String> =
    text.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }

private val GEOMETRY_OPTIONS = listOf(
    FeatureType.POINT to "点",
    FeatureType.LINE to "线",
    FeatureType.POLYGON to "面",
)

/**
 * 新建空 SHP 图层对话框（块2a-1，R3 拍板 / R4 拍板 A~D）。
 *
 * 内容：图层名 / 坐标系只读 `CGCS2000经纬度 EPSG:4490` / 几何类型点·线·面（必选）/
 * 字段表（系统「名称」锁定；用户字段可加/删，类型五类 + 字典选项 + 文本长度）。
 * 只建空层不画要素（手绘归块3）；确认后由调用方落 SHP 文件组 + sidecar。
 */
@Composable
fun NewLayerDialog(
    existing: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (LayerDraft) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var geometry by remember { mutableStateOf<FeatureType?>(null) }
    var userFields by remember { mutableStateOf(listOf<EditableField>()) }
    var attempted by remember { mutableStateOf(false) }

    val userDefs = userFields.map { it.def.copy(options = parseOptions(it.optionsText)) }
    val draft = LayerDraft(
        name = name.trim(),
        geometryType = geometry ?: FeatureType.POINT,
        fields = LayerFieldRules.defaultFields() + userDefs,
    )
    val nameError = LayerManagerBarRules.validateNewLayerName(name, existing)
        ?: LayerFieldRules.validateLayerName(name)
    val geometryError = if (geometry == null) "请选择几何类型（点 / 线 / 面）" else null
    val fieldError = runCatching { LayerFieldRules.prepareDraft(draft) }
        .exceptionOrNull()?.message
    val error = nameError ?: geometryError ?: fieldError
    val visibleError = error?.takeIf { attempted || name.isNotBlank() || userFields.isNotEmpty() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建图层", fontSize = 15.sp) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    label = { Text("图层名称", fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "坐标系：${LayerCrs.DISPLAY}（只声明不转换）",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text("几何类型（必选）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GEOMETRY_OPTIONS.forEach { (type, label) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable { geometry = type }
                        ) {
                            RadioButton(
                                selected = geometry == type,
                                onClick = { geometry = type }
                            )
                            Text(label, fontSize = 12.sp)
                            Spacer(Modifier.width(6.dp))
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text("字段（系统字段不可删改）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    text = "名称（文本 · 系统字段）",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 6.dp)
                )
                userFields.forEachIndexed { index, editable ->
                    UserFieldRow(
                        editable = editable,
                        onChange = { updated ->
                            userFields = userFields.toMutableList().also { it[index] = updated }
                        },
                        onRemove = {
                            userFields = userFields.toMutableList().also { it.removeAt(index) }
                        },
                    )
                }
                TextButton(onClick = {
                    userFields = userFields + EditableField(
                        def = LayerFieldDef(displayName = "", type = LayerFieldType.TEXT)
                    )
                }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("添加字段", fontSize = 12.sp)
                }
                if (visibleError != null) {
                    Text(
                        text = visibleError,
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                attempted = true
                val prepared = runCatching { LayerFieldRules.prepareDraft(draft) }.getOrNull()
                if (prepared != null && geometry != null && nameError == null) {
                    onConfirm(prepared)
                }
            }) { Text("确定", fontSize = 13.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", fontSize = 13.sp) }
        }
    )
}

@Composable
private fun UserFieldRow(
    editable: EditableField,
    onChange: (EditableField) -> Unit,
    onRemove: () -> Unit,
) {
    val def = editable.def
    var typeMenuOpen by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = def.displayName,
                onValueChange = { onChange(editable.copy(def = def.copy(displayName = it))) },
                singleLine = true,
                label = { Text("字段名", fontSize = 10.sp) },
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "删除字段",
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box {
                TextButton(onClick = { typeMenuOpen = true }) {
                    Text("${def.type.label} ▾", fontSize = 12.sp)
                }
                DropdownMenu(expanded = typeMenuOpen, onDismissRequest = { typeMenuOpen = false }) {
                    LayerFieldType.pickerValues.forEach { type ->
                        DropdownMenuItem(
                            text = { Text(type.label, fontSize = 12.sp) },
                            onClick = {
                                typeMenuOpen = false
                                val next = def.copy(
                                    type = type,
                                    length = type.defaultLength,
                                    decimals = type.defaultDecimals,
                                    options = if (type.supportsOptions) parseOptions(editable.optionsText) else emptyList(),
                                )
                                onChange(
                                    editable.copy(
                                        def = next,
                                        optionsText = if (type.supportsOptions) editable.optionsText else "",
                                    )
                                )
                            }
                        )
                    }
                }
            }
            if (def.type.lengthConfigurable) {
                OutlinedTextField(
                    value = if (def.length > 0) def.length.toString() else "",
                    onValueChange = { text ->
                        val digits = text.filter { it.isDigit() }.take(3)
                        onChange(editable.copy(def = def.copy(length = digits.toIntOrNull() ?: 0)))
                    },
                    singleLine = true,
                    label = { Text("长度(字节)", fontSize = 10.sp) },
                    modifier = Modifier.width(96.dp)
                )
            }
        }
        if (def.type.supportsOptions) {
            OutlinedTextField(
                value = editable.optionsText,
                onValueChange = { onChange(editable.copy(optionsText = it)) },
                singleLine = true,
                label = { Text("字典选项（用逗号分隔）", fontSize = 10.sp) },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
