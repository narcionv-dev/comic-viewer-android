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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.localapi.ApiSettings
import com.kkabi.comicviewer.ui.components.SectionLabel
import com.kkabi.comicviewer.ui.components.ToggleRow
import com.kkabi.comicviewer.ui.i18n.ApiSettingsStrings

/**
 * 홈 설정 시트의 「API·링크 수정」 구역 — Material 3 Compose UI.
 *
 * 기존 `ApiSettings.createView(Context)` AndroidView가 만들던 것을 그대로 Compose로 옮겼다.
 * 기존 동작 100% 유지:
 * - 주소 4개(소설 사이트·소설 회차 API·쿡마나·K만화) 변경·기본값 복원·이전 주소 불러오기
 * - 소설 회차 웹으로 열기 · 쿡마나 회차 웹으로 열기
 * - 주소 설정 백업 보기(선택 복사·전체 복사) · 백업에서 복원
 * - Firecrawl로 열기 사용 스위치 · API 키 설정(KeyStore 암호화 저장)·삭제
 * - P0-3: 스위치 ON·요청 전 외부 전송 사전 고지/동의 대화상자, 설정에서 안내 다시 보기·동의 철회
 *
 * RAM: `LocalContext.current`는 버튼을 눌렀을 때 짧게 쓰는 대화상자 안에서만 읽고, remember나
 * 정적 필드에 저장하지 않는다. 웹 화면은 기존 `NovelWeb`·`CookWeb`·`CookViewer`의 약참조·정리 흐름을 그대로 탄다.
 *
 * 주소 저장·복원으로 `ApiSettings.originRevision()`이 바뀌면 [onOriginChanged]를 부른다 —
 * 대기 중인 저장 큐 항목에 도메인 변경 안내를 띄우는 연결 지점이다.
 */
@Composable
fun ApiSettingsSection(onOriginChanged: () -> Unit = {}) {
    val context = LocalContext.current
    val s = ApiSettingsStrings

    // 주소는 ApiSettings의 정적 원본이 맞고, 화면은 저장·복원 뒤 이 목록을 다시 읽어 갱신한다.
    var origins by remember { mutableStateOf(ApiSettings.targetOrigins().toList()) }
    var originRevision by remember { mutableLongStateOf(ApiSettings.originRevision()) }
    val noteOriginChange: () -> Unit = {
        val next = ApiSettings.originRevision()
        if (next != originRevision) {
            originRevision = next
            onOriginChanged()
        }
    }
    var editing by remember { mutableStateOf<Int?>(null) }
    var showNovelWeb by remember { mutableStateOf(false) }
    var showCookWeb by remember { mutableStateOf(false) }
    var showBackup by remember { mutableStateOf(false) }
    var showRestore by remember { mutableStateOf(false) }
    var firecrawlOn by remember { mutableStateOf(ApiSettings.firecrawlEnabled(context)) }
    var firecrawlKeySet by remember { mutableStateOf(ApiSettings.firecrawlHasKey(context)) }
    var firecrawlConsent by remember { mutableStateOf(ApiSettings.firecrawlConsent(context)) }
    var showFirecrawlKey by remember { mutableStateOf(false) }
    var showFirecrawlNotice by remember { mutableStateOf(false) }
    var showFirecrawlReview by remember { mutableStateOf(false) }

    SectionLabel(s.sectionTitle)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (index in 0 until ApiSettings.targetCount()) {
            AddressRow(
                label = ApiSettings.targetLabel(index),
                origin = origins.getOrElse(index) { ApiSettings.targetOrigin(index) },
                changeLabel = s.change,
                onClick = { editing = index }
            )
        }
    }

    ApiActionRow(label = s.novelWebButton, onClick = { showNovelWeb = true })
    ApiActionRow(label = s.cookWebButton, onClick = { showCookWeb = true })
    ApiActionRow(label = s.backupViewButton, onClick = { showBackup = true })
    ApiActionRow(label = s.restoreButton, onClick = { showRestore = true })

    ConfiguredSiteSourcesSection(onSourcesChanged = { noteOriginChange() })

    ToggleRow(
        title = s.firecrawlTitle,
        hint = s.firecrawlHint,
        checked = firecrawlOn,
        onCheckedChange = { on ->
            if (on && !ApiSettings.firecrawlConsent(context)) {
                // P0-3: 동의 전에는 스위치를 켜지 않고 사전 고지 대화상자를 먼저 띄운다.
                showFirecrawlNotice = true
            } else {
                firecrawlOn = on
                ApiSettings.setFirecrawlEnabled(context, on)
            }
        }
    )
    ApiActionRow(
        label = s.firecrawlKeyButton,
        trailing = if (firecrawlKeySet) s.firecrawlKeyHas else s.firecrawlKeyNone,
        trailingStrong = firecrawlKeySet,
        onClick = { showFirecrawlKey = true }
    )
    ApiActionRow(
        label = s.firecrawlNoticeButton,
        trailing = if (firecrawlConsent) s.firecrawlConsentOn else s.firecrawlConsentOff,
        trailingStrong = firecrawlConsent,
        onClick = { showFirecrawlReview = true }
    )

    editing?.let { index ->
        AddressEditDialog(
            index = index,
            initialOrigin = origins.getOrElse(index) { ApiSettings.targetOrigin(index) },
            onDismiss = { editing = null },
            onSaved = {
                origins = ApiSettings.targetOrigins().toList()
                editing = null
                noteOriginChange()
                Toast.makeText(context, s.appliedToast, Toast.LENGTH_SHORT).show()
            }
        )
    }
    if (showNovelWeb) {
        NovelWebDialog(onDismiss = { showNovelWeb = false })
    }
    if (showCookWeb) {
        CookWebDialog(onDismiss = { showCookWeb = false })
    }
    if (showBackup) {
        BackupViewDialog(onDismiss = { showBackup = false })
    }
    if (showRestore) {
        RestoreDialog(
            onDismiss = { showRestore = false },
            onRestored = {
                origins = ApiSettings.targetOrigins().toList()
                showRestore = false
                noteOriginChange()
                Toast.makeText(context, s.restoreDone, Toast.LENGTH_LONG).show()
            }
        )
    }
    if (showFirecrawlKey) {
        FirecrawlKeyDialog(
            hasKey = firecrawlKeySet,
            onDismiss = { showFirecrawlKey = false },
            onKeyState = {
                firecrawlKeySet = it
                // 키를 삭제하면 동의·스위치도 초기화된다(FirecrawlUi.deleteKey 정책).
                firecrawlConsent = ApiSettings.firecrawlConsent(context)
                firecrawlOn = ApiSettings.firecrawlEnabled(context)
            }
        )
    }
    if (showFirecrawlNotice) {
        FirecrawlNoticeDialog(
            onAgree = {
                ApiSettings.grantFirecrawlConsent(context)
                ApiSettings.setFirecrawlEnabled(context, true)
                firecrawlConsent = true
                firecrawlOn = true
                showFirecrawlNotice = false
            },
            onCancel = {
                // 「취소(사용 안 함)」: 스위치 ON 전환을 중단하고 꺼진 상태를 유지한다.
                ApiSettings.setFirecrawlEnabled(context, false)
                firecrawlOn = false
                showFirecrawlNotice = false
            }
        )
    }
    if (showFirecrawlReview) {
        FirecrawlNoticeReviewDialog(
            consented = firecrawlConsent,
            onDismiss = { showFirecrawlReview = false },
            onRevoke = {
                ApiSettings.revokeFirecrawlConsent(context)
                firecrawlConsent = false
                firecrawlOn = false
                showFirecrawlReview = false
            }
        )
    }
}

/** 주소 한 칸 — 항목 이름·현재 주소·변경 배지. 누르면 변경 대화상자가 열린다. */
@Composable
private fun AddressRow(
    label: String,
    origin: String,
    changeLabel: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = colors.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = origin,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.padding(horizontal = 6.dp))
            Surface(
                shape = RoundedCornerShape(50),
                color = colors.primary.copy(alpha = 0.14f),
                contentColor = colors.primary
            ) {
                Text(
                    text = changeLabel,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/** 누르면 대화상자가 열리는 한 줄 동작 버튼. */
@Composable
private fun ApiActionRow(
    label: String,
    onClick: () -> Unit,
    trailing: String? = null,
    trailingStrong: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = colors.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface
            )
            if (trailing != null) {
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (trailingStrong) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** 주소 하나를 바꾸는 대화상자 — 저장·기본값 복원·이전 주소 불러오기(기존 edit와 같은 규칙). */
@Composable
private fun AddressEditDialog(
    index: Int,
    initialOrigin: String,
    onDismiss: () -> Unit,
    onSaved: () -> Unit
) {
    val context = LocalContext.current
    val s = ApiSettingsStrings
    val colors = MaterialTheme.colorScheme
    var text by remember(index) { mutableStateOf(initialOrigin) }
    var error by remember(index) { mutableStateOf<String?>(null) }
    val previous = remember(index) { ApiSettings.previousOrigin(context, index) }

    fun apply(raw: String) {
        val normalized = try {
            ApiSettings.normalizeTargetOrigin(index, raw)
        } catch (e: IllegalArgumentException) {
            error = s.invalidOrigin
            return
        }
        if (ApiSettings.isComicConflict(index, normalized)) {
            error = s.comicConflict
            return
        }
        if (!ApiSettings.saveTargetOrigin(context, index, normalized)) {
            error = s.saveFailed
            return
        }
        error = null
        onSaved()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(ApiSettings.targetLabel(index)) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = ApiSettings.targetGuide(index),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(ApiSettings.targetBase(index)) },
                    isError = error != null,
                    supportingText = error?.let { message -> { Text(message) } },
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Done
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surface.copy(alpha = 0.75f),
                        unfocusedContainerColor = colors.surface.copy(alpha = 0.45f),
                        cursorColor = colors.primary
                    )
                )
                if (previous != null) {
                    TextButton(
                        onClick = {
                            text = previous
                            error = null
                        }
                    ) { Text(s.loadPrevious) }
                }
                Text(
                    text = s.editSafety,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                TextButton(onClick = { apply(ApiSettings.targetBase(index)) }) {
                    Text(s.resetDefault)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { apply(text) }) { Text(s.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

/** 소설 회차 링크를 입력받아 기존 웹 보기(NovelWeb.open)를 연다. */
@Composable
private fun NovelWebDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val s = ApiSettingsStrings
    val colors = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val entry = ApiSettings.novelEntry(text)
        if (entry == null) {
            error = s.novelWebError
            return
        }
        onDismiss()
        ApiSettings.openNovelEntry(context, entry)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.novelWebTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = s.novelWebMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(s.novelWebHint) },
                    isError = error != null,
                    supportingText = error?.let { message -> { Text(message) } },
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surface.copy(alpha = 0.75f),
                        unfocusedContainerColor = colors.surface.copy(alpha = 0.45f),
                        cursorColor = colors.primary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) { Text(s.open) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

/** 쿡마나 회차 링크를 입력받아 기존 웹 보기(CookWeb.open)를 연다. */
@Composable
private fun CookWebDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val s = ApiSettingsStrings
    val colors = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        val entry = ApiSettings.cookEntry(text)
        if (entry == null) {
            error = s.cookWebError
            return
        }
        onDismiss()
        ApiSettings.openCookEntry(context, entry)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.cookWebTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = s.cookWebMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(ApiSettings.cookEntryHint()) },
                    isError = error != null,
                    supportingText = error?.let { message -> { Text(message) } },
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri,
                        imeAction = ImeAction.Go
                    ),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surface.copy(alpha = 0.75f),
                        unfocusedContainerColor = colors.surface.copy(alpha = 0.45f),
                        cursorColor = colors.primary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) { Text(s.open) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

/** 주소 설정 백업 문자열 보기 — 길게 눌러 선택 복사, 또는 전체 복사. */
@Composable
private fun BackupViewDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val s = ApiSettingsStrings
    val colors = MaterialTheme.colorScheme
    val backup = ApiSettings.backupText()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.backupDialogTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                SelectionContainer {
                    Text(
                        text = s.backupDialogBody + "\n\n" + backup,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(s.close) }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    clipboard.setText(AnnotatedString(backup))
                    Toast.makeText(context, s.backupCopied, Toast.LENGTH_SHORT).show()
                }
            ) { Text(s.backupCopy) }
        }
    )
}

/** 붙여넣은 주소 설정 백업으로 주소 4개를 복원한다(기존 importAddresses와 같은 규칙). */
@Composable
private fun RestoreDialog(
    onDismiss: () -> Unit,
    onRestored: () -> Unit
) {
    val context = LocalContext.current
    val s = ApiSettingsStrings
    val colors = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    fun submit() {
        if (!ApiSettings.restoreBackup(context, text)) {
            error = s.restoreError
            return
        }
        error = null
        onRestored()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.restoreTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = s.restoreNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 5,
                    maxLines = 8,
                    placeholder = { Text(s.restoreHint) },
                    isError = error != null,
                    supportingText = error?.let { message -> { Text(message) } },
                    shape = RoundedCornerShape(16.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surface.copy(alpha = 0.75f),
                        unfocusedContainerColor = colors.surface.copy(alpha = 0.45f),
                        cursorColor = colors.primary
                    )
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { submit() }) { Text(s.restoreConfirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

/** Firecrawl API 키 저장(암호화)·삭제 대화상자. 기존 키는 표시하지 않는다. */
@Composable
private fun FirecrawlKeyDialog(
    hasKey: Boolean,
    onDismiss: () -> Unit,
    onKeyState: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val s = ApiSettingsStrings
    val colors = MaterialTheme.colorScheme
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.firecrawlKeyTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = s.firecrawlKeyMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (hasKey) s.firecrawlKeyHas else s.firecrawlKeyNone,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasKey) colors.primary else colors.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = {
                        text = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(s.firecrawlKeyHint) },
                    isError = error != null,
                    supportingText = error?.let { message -> { Text(message) } },
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done
                    ),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = colors.surface.copy(alpha = 0.75f),
                        unfocusedContainerColor = colors.surface.copy(alpha = 0.45f),
                        cursorColor = colors.primary
                    )
                )
                TextButton(
                    onClick = {
                        if (!ApiSettings.deleteFirecrawlKey(context)) {
                            error = s.firecrawlKeyDeleteFailed
                        } else {
                            text = ""
                            error = null
                            onKeyState(false)
                            onDismiss()
                        }
                    }
                ) { Text(s.firecrawlKeyDelete, color = colors.error) }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val key = text.trim()
                    if (!ApiSettings.validFirecrawlKey(key)) {
                        error = s.firecrawlKeyInvalid
                        return@TextButton
                    }
                    if (!ApiSettings.saveFirecrawlKey(context, key)) {
                        error = s.firecrawlKeySaveFailed
                        return@TextButton
                    }
                    text = ""
                    error = null
                    onKeyState(true)
                    Toast.makeText(context, s.firecrawlKeySaved, Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            ) { Text(s.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

/** P0-3 Firecrawl 외부 전송 사전 고지 — 스위치 ON 전에 동의를 묻는다. */
@Composable
private fun FirecrawlNoticeDialog(
    onAgree: () -> Unit,
    onCancel: () -> Unit
) {
    val s = ApiSettingsStrings
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(s.firecrawlNoticeTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = s.firecrawlNoticeMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onAgree) { Text(s.firecrawlNoticeConfirm) }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text(s.firecrawlNoticeCancel) }
        }
    )
}

/** 설정에서 언제든 고지 문구를 다시 보고, 동의한 상태면 동의를 철회하는 대화상자. */
@Composable
private fun FirecrawlNoticeReviewDialog(
    consented: Boolean,
    onDismiss: () -> Unit,
    onRevoke: () -> Unit
) {
    val s = ApiSettingsStrings
    val colors = MaterialTheme.colorScheme
    val revokeButton: (@Composable () -> Unit)? = if (consented) {
        {
            TextButton(onClick = onRevoke) {
                Text(s.firecrawlNoticeRevoke, color = colors.error)
            }
        }
    } else null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(s.firecrawlNoticeTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = s.firecrawlNoticeMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = s.firecrawlConsentStatusPrefix +
                        if (consented) s.firecrawlConsentOn else s.firecrawlConsentOff,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (consented) colors.primary else colors.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(s.close) }
        },
        dismissButton = revokeButton
    )
}
