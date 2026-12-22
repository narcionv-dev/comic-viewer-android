package com.kkabi.comicviewer.ui.home

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.parser.ConfiguredSiteSource
import com.kkabi.comicviewer.localapi.ConfiguredSiteSourceSettings
import com.kkabi.comicviewer.ui.components.SectionLabel

@Composable
fun ConfiguredSiteSourcesSection(onSourcesChanged: () -> Unit = {}) {
    val context = LocalContext.current
    var sources by remember { mutableStateOf(ConfiguredSiteSourceSettings.load(context)) }
    var editing by remember { mutableStateOf<ConfiguredSiteSource?>(null) }
    var originalBase by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }

    SectionLabel("통합 사이트 파서")
    Text(
        text = "같은 상세 API 구조를 사용하는 주소를 등록합니다. 활성 주소는 우선순위 순서로 시도하고 연결이 실패하면 다음 주소로 넘어갑니다.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(4.dp))

    if (sources.isEmpty()) {
        Text("등록된 주소가 없습니다.", style = MaterialTheme.typography.bodySmall)
    }
    sources.sortedBy { it.priority }.forEach { source ->
        ConfiguredSourceRow(
            source = source,
            onEdit = {
                originalBase = source.baseUrl
                editing = source
            },
            onEnabledChange = { enabled ->
                val updated = sources.map { if (it.baseUrl == source.baseUrl) it.copy(enabled = enabled) else it }
                if (ConfiguredSiteSourceSettings.save(context, updated)) {
                    sources = ConfiguredSiteSourceSettings.load(context)
                    onSourcesChanged()
                } else Toast.makeText(context, "설정을 저장하지 못했습니다.", Toast.LENGTH_SHORT).show()
            },
            onDelete = {
                val updated = sources.filterNot { it.baseUrl == source.baseUrl }
                if (ConfiguredSiteSourceSettings.save(context, updated)) {
                    sources = ConfiguredSiteSourceSettings.load(context)
                    onSourcesChanged()
                } else Toast.makeText(context, "설정을 저장하지 못했습니다.", Toast.LENGTH_SHORT).show()
            }
        )
    }
    TextButton(
        enabled = sources.size < ConfiguredSiteSourceSettings.MAX_SOURCES,
        onClick = {
            originalBase = null
            adding = true
            editing = ConfiguredSiteSource(
                name = "",
                baseUrl = "",
                enabled = true,
                priority = (sources.maxOfOrNull { it.priority } ?: 0) + 1
            )
        }
    ) { Text("주소 추가") }

    if (adding || editing != null) {
        ConfiguredSourceEditDialog(
            initial = editing ?: ConfiguredSiteSource("", "", true, 1),
            isNew = adding,
            onDismiss = {
                adding = false
                editing = null
                originalBase = null
            },
            onSave = { value ->
                val current = sources.toMutableList()
                val oldBase = originalBase
                if (oldBase != null) current.removeAll { it.baseUrl == oldBase }
                current.add(value)
                if (ConfiguredSiteSourceSettings.save(context, current)) {
                    sources = ConfiguredSiteSourceSettings.load(context)
                    adding = false
                    editing = null
                    originalBase = null
                    onSourcesChanged()
                    Toast.makeText(context, "다음 요청부터 적용됩니다.", Toast.LENGTH_SHORT).show()
                    true
                } else {
                    false
                }
            }
        )
    }
}

@Composable
private fun ConfiguredSourceRow(
    source: ConfiguredSiteSource,
    onEdit: () -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onDelete: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = colors.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onEdit).padding(vertical = 4.dp)
                ) {
                    Text("${source.priority}. ${source.name}", style = MaterialTheme.typography.titleSmall)
                    Text(
                        source.baseUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Switch(checked = source.enabled, onCheckedChange = onEnabledChange)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onEdit) { Text("편집") }
                TextButton(onClick = onDelete) { Text("삭제", color = colors.error) }
            }
        }
    }
}

@Composable
private fun ConfiguredSourceEditDialog(
    initial: ConfiguredSiteSource,
    isNew: Boolean,
    onDismiss: () -> Unit,
    onSave: (ConfiguredSiteSource) -> Boolean
) {
    var name by remember(initial) { mutableStateOf(initial.name) }
    var baseUrl by remember(initial) { mutableStateOf(initial.baseUrl) }
    var priority by remember(initial) { mutableStateOf(initial.priority.toString()) }
    var enabled by remember(initial) { mutableStateOf(initial.enabled) }
    var error by remember(initial) { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isNew) "사이트 주소 추가" else "사이트 주소 편집") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("이름") }
                )
                OutlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Base URL") },
                    placeholder = { Text("HTTPS 주소") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                OutlinedTextField(
                    value = priority,
                    onValueChange = { value -> if (value.all(Char::isDigit)) priority = value; error = null },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("우선순위 (작은 숫자 먼저)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("사용", modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                if (error != null) Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsedPriority = priority.toIntOrNull()
                if (name.trim().isEmpty() || baseUrl.trim().isEmpty() || parsedPriority == null || parsedPriority !in 1..999) {
                    error = "이름, HTTPS Base URL, 1~999 우선순위를 확인하세요."
                } else if (!onSave(ConfiguredSiteSource(name.trim(), baseUrl.trim(), enabled, parsedPriority))) {
                    error = "Base URL은 HTTPS origin 형식이어야 하고, 중복 주소는 등록할 수 없습니다."
                }
            }) { Text("저장") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("취소") } }
    )
}
