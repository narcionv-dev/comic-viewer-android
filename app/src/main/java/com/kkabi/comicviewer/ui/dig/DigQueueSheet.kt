package com.kkabi.comicviewer.ui.dig

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.dig.DigItemState
import com.kkabi.comicviewer.core.dig.DigQueueSnapshot
import com.kkabi.comicviewer.ui.components.AppGlyphs
import com.kkabi.comicviewer.ui.components.InfoPill
import com.kkabi.comicviewer.ui.components.PillChoiceGrid
import com.kkabi.comicviewer.ui.components.SheetHeader
import com.kkabi.comicviewer.ui.components.ViewerErrorCard
import com.kkabi.comicviewer.ui.i18n.DigUiStrings
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.theme.HudScrim
import kotlinx.coroutines.delay

/**
 * 다운로드 큐 UI가 화면(ViewModel)에 보내는 동작 모음.
 *
 * `DigDownloadQueue`의 공개 API를 그대로 호출한다 — 일시정지/재개, 회차 동시성 2·3 선택,
 * 항목별 취소·재시도·누락 장 다시 받기·큐에서 지우기. 브라우저 열기는 (회차 주소, 브라우저로 열 주소)를
 * 함께 넘긴다(브라우저에서 통과한 뒤 같은 회차를 다시 시도할 수 있게).
 */
data class DigQueueActions(
    val onPause: () -> Unit,
    val onResume: () -> Unit,
    val onSetConcurrency: (Int) -> Unit,
    val onCancel: (String) -> Unit,
    val onRetry: (String) -> Unit,
    val onRetryMissing: (String) -> Unit,
    val onRemove: (String) -> Unit,
    val onOpenBrowser: (chapterUrl: String, browserUrl: String) -> Unit,
    val onCopyDiagnostics: (String) -> Unit
)

/**
 * 429 대기 남은 시간("약 N초 후 재시도")을 1초마다 다시 계산하기 위한 시계.
 * [ticking]이 false면 처음 값 한 번만 읽고 멈춘다(화면을 불필요하게 다시 그리지 않는다).
 */
@Composable
fun rememberDigClock(ticking: Boolean, periodMs: Long = 1000L): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(ticking, periodMs) {
        now = System.currentTimeMillis()
        if (!ticking) return@LaunchedEffect
        while (true) {
            delay(periodMs)
            now = System.currentTimeMillis()
        }
    }
    return now
}

/**
 * 저장 큐 바텀시트. 홈과 뷰어에서 배지를 눌러 연다.
 * 최근 큐 이벤트 안내([notice])가 있으면 시트 맨 위에 함께 보여 준다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DigQueueSheet(
    snapshot: DigQueueSnapshot,
    actions: DigQueueActions,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    notice: DigNotice? = null,
    onDismissNotice: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SheetHeader(
                title = DigUiStrings.queueTitle,
                onClose = onDismiss,
                closeDescription = DigUiStrings.dismiss
            )
            if (notice != null) {
                DigNoticeCard(
                    notice = notice,
                    onDismiss = onDismissNotice,
                    onContinueDomain = actions.onResume,
                    onResumeStorage = actions.onResume,
                    onRetryItem = actions.onRetry,
                    onOpenBrowser = actions.onOpenBrowser,
                    onCopyDiagnostics = actions.onCopyDiagnostics
                )
            }
            DigQueueSection(snapshot = snapshot, actions = actions)
        }
    }
}

/**
 * 큐 전체(제어 + 항목 목록). 시트 안이나 설정 화면에 그대로 끼워 넣을 수 있다.
 *
 * - 큐 전체: 일시정지/재개, 회차 동시성 2·3 선택
 * - 항목별: 확정/불확정 진행률, 부분 완료(`PARTIAL`은 완료로 표시하지 않음), 누락 장 목록과
 *   「누락 장 다시 받기」, 429 대기 안내, `ErrorUiModel`/`ViewerErrorCard`(브라우저 열기·진단 복사)
 * - 도메인 변경·저장 공간 부족·복원 경고 안내
 */
@Composable
fun DigQueueSection(
    snapshot: DigQueueSnapshot,
    actions: DigQueueActions,
    modifier: Modifier = Modifier,
    nowMillis: Long? = null
) {
    val ticking = snapshot.items.any { it.waitUntilMillis != null }
    val clock = rememberDigClock(ticking)
    val now = nowMillis ?: clock
    val ui = remember(snapshot, now) { DigUiModel.toUi(snapshot, now) }
    val colors = MaterialTheme.colorScheme

    var hiddenDomainKey by remember { mutableStateOf<String?>(null) }
    var restoreHidden by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        QueueControlCard(ui = ui, actions = actions)

        ui.storageWarning?.let { warning ->
            DigWarningCard(
                title = DigUiStrings.noticeTitle,
                text = warning.message + "\n" + DigUiStrings.storagePausedHint,
                actionLabel = warning.resumeLabel,
                onAction = actions.onResume
            )
        }

        if (!restoreHidden) {
            ui.restoreWarning?.let { warning ->
                DigWarningCard(
                    title = DigUiStrings.restoreWarningTitle,
                    text = warning,
                    onDismiss = { restoreHidden = true }
                )
            }
        }

        val domain = ui.domainNotice
        if (domain != null && hiddenDomainKey != domain.key) {
            DigNoticeCard(
                notice = DigNotice.DomainChanged(domain),
                onDismiss = { hiddenDomainKey = domain.key },
                onContinueDomain = {
                    hiddenDomainKey = domain.key
                    actions.onResume()
                },
                onResumeStorage = actions.onResume,
                onRetryItem = actions.onRetry,
                onOpenBrowser = actions.onOpenBrowser,
                onCopyDiagnostics = actions.onCopyDiagnostics
            )
        }

        if (ui.isEmpty) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = colors.surfaceVariant.copy(alpha = 0.3f)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = DigUiStrings.empty,
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface
                    )
                    Text(
                        text = DigUiStrings.emptyHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }
        }

        ui.items.forEach { item ->
            key(item.id) {
                DigQueueItemCard(item = item, actions = actions)
            }
        }
    }
}

/** 큐 전체 제어 카드 — 요약·일시정지/재개·회차 동시성(2·3) 선택. */
@Composable
private fun QueueControlCard(ui: DigQueueUi, actions: DigQueueActions) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceVariant.copy(alpha = 0.35f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = DigUiStrings.queueTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface
                    )
                    if (ui.summaryText.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = ui.summaryText,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (ui.total > 0) {
                    Spacer(Modifier.width(8.dp))
                    DigPillButton(
                        label = if (ui.paused) DigUiStrings.resume else DigUiStrings.pause,
                        onClick = if (ui.paused) actions.onResume else actions.onPause,
                        primary = ui.paused
                    )
                }
            }
            Text(
                text = DigUiStrings.concurrencyTitle,
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface
            )
            Text(
                text = DigUiStrings.concurrencyHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant
            )
            PillChoiceGrid(
                options = ui.concurrencyChoices,
                selected = ui.selectedConcurrency,
                onSelect = actions.onSetConcurrency,
                columns = ui.concurrencyChoices.size.coerceAtLeast(1),
                label = { value -> DigUiModel.concurrencyLabel(value) }
            )
        }
    }
}

/** 큐 항목 한 칸. 진행률·부분 완료·누락 장·오류 카드·항목 버튼을 담는다. */
@Composable
private fun DigQueueItemCard(item: DigItemUi, actions: DigQueueActions) {
    val colors = MaterialTheme.colorScheme
    val attention = colors.error
    val accent = if (item.needsAttention) attention else colors.primary
    val shape = RoundedCornerShape(20.dp)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = colors.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (item.needsAttention) attention.copy(alpha = 0.35f) else colors.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    item.seriesTitle?.takeIf { it.isNotBlank() }?.let { series ->
                        Spacer(Modifier.height(1.dp))
                        Text(
                            text = series,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                InfoPill(
                    text = item.stateLabel,
                    contentColor = accent,
                    containerColor = accent.copy(alpha = 0.12f)
                )
            }

            if (item.state == DigItemState.EXTRACTING ||
                item.state == DigItemState.DOWNLOADING ||
                item.state == DigItemState.WAITING_RETRY ||
                item.state == DigItemState.PARTIAL ||
                item.state == DigItemState.PAUSED
            ) {
                if (item.progressIndefinite) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = accent,
                        trackColor = colors.onSurface.copy(alpha = 0.1f)
                    )
                } else {
                    val percent = (item.progressPercent ?: 0).coerceIn(0, 100)
                    LinearProgressIndicator(
                        progress = { percent / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape),
                        color = accent,
                        trackColor = colors.onSurface.copy(alpha = 0.1f)
                    )
                }
            }

            Text(
                text = item.progressText,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (item.isPartial || item.isCompleted) FontWeight.SemiBold else FontWeight.Normal,
                color = colors.onSurface
            )

            item.waitText?.let { wait ->
                Text(
                    text = wait,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Coral400
                )
            }

            item.missingText?.let { missing ->
                Text(
                    text = missing,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = attention
                )
                item.missingPageMismatchText?.let { mismatch ->
                    Text(
                        text = mismatch,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
                if (item.canRetryMissing) {
                    Text(
                        text = DigUiStrings.retryMissingHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            item.domainNotice?.let { notice ->
                Text(
                    text = notice.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }

            item.storageShortfall?.let { shortfall ->
                Text(
                    text = shortfall.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = attention
                )
            }

            if (item.showErrorCard) {
                val model = item.error
                if (model != null) {
                    // 큐 항목은 사용자가 언제든 수동 재시도(queue.retry)할 수 있으므로 버튼을 연다.
                    ViewerErrorCard(
                        model = model.copy(showRetry = model.showRetry || item.canRetry),
                        detail = item.errorDetail,
                        onRetry = { actions.onRetry(item.url) },
                        onOpenBrowser = { browserUrl -> actions.onOpenBrowser(item.url, browserUrl) },
                        onCopyDiagnostics = actions.onCopyDiagnostics
                    )
                }
            }

            if (!item.showErrorCard && (item.canRetryMissing || item.canRetry || item.canCancel)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (item.canRetryMissing) {
                        DigPillButton(
                            label = DigUiStrings.retryMissing,
                            onClick = { actions.onRetryMissing(item.url) },
                            primary = true
                        )
                    }
                    if (item.canRetry) {
                        DigPillButton(
                            label = DigUiStrings.retry,
                            onClick = { actions.onRetry(item.url) },
                            primary = !item.canRetryMissing
                        )
                    }
                    if (item.canCancel) {
                        DigPillButton(
                            label = DigUiStrings.cancel,
                            onClick = { actions.onCancel(item.url) }
                        )
                    }
                }
            }

            if (item.canRemove) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DigPillButton(
                        label = DigUiStrings.remove,
                        onClick = { actions.onRemove(item.url) }
                    )
                }
            }
        }
    }
}

/** 홈 머리말·뷰어 상단 바에 띄우는 큐 배지. 큐가 비었으면 아무것도 그리지 않는다. */
@Composable
fun DigQueueBadge(
    snapshot: DigQueueSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    dark: Boolean = false
) {
    val ui = remember(snapshot) { DigUiModel.toUi(snapshot, 0L) }
    val text = ui.shortBadgeText ?: return
    val colors = MaterialTheme.colorScheme
    val container = if (dark) Color.White.copy(alpha = 0.14f) else colors.primary.copy(alpha = 0.14f)
    val content = if (dark) Color.White else colors.primary

    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = DigUiStrings.openQueue, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(shape = CircleShape, color = container, contentColor = content) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = AppGlyphs.Download,
                    contentDescription = null,
                    modifier = Modifier.size(13.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = text,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

/** 설정 시트에서 저장 큐 시트를 여는 한 줄. 요약과 배지를 함께 보여 준다. */
@Composable
fun DigQueueEntryRow(
    snapshot: DigQueueSnapshot,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ui = remember(snapshot) { DigUiModel.toUi(snapshot, 0L) }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = colors.surfaceVariant.copy(alpha = 0.4f)
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = DigUiStrings.queueTitle,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = if (ui.isEmpty) DigUiStrings.empty else ui.summaryText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = ui.badgeText ?: DigUiStrings.openQueue,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.primary,
                maxLines = 1
            )
        }
    }
}

/** 설정 시트의 한 줄 동작 버튼(저장 큐 열기·현재 화를 큐에 넣기). */
@Composable
fun DigQueueActionRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = modifier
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
                style = MaterialTheme.typography.labelLarge,
                color = colors.onSurface
            )
        }
    }
}

/**
 * 큐 이벤트·도메인 변경·저장 공간 부족 안내 카드.
 *
 * - 도메인 변경: 「새 주소로 계속」 / 「나중에」
 * - 저장 공간 부족: 「공간 확보 후 다시 시작」 / 「닫기」
 * - 브라우저 필요: `ErrorUiModel`을 그대로 `ViewerErrorCard`로 그린다(브라우저 열기·다시 시도·진단 복사)
 */
@Composable
fun DigNoticeCard(
    notice: DigNotice,
    onDismiss: () -> Unit,
    onContinueDomain: () -> Unit,
    onResumeStorage: () -> Unit,
    onRetryItem: (String) -> Unit,
    onOpenBrowser: (chapterUrl: String, browserUrl: String) -> Unit,
    onCopyDiagnostics: (String) -> Unit,
    modifier: Modifier = Modifier,
    dark: Boolean = false
) {
    when (notice) {
        is DigNotice.BrowserRequired -> {
            val model = notice.error.copy(showRetry = true)
            ViewerErrorCard(
                model = model,
                detail = notice.title,
                dark = dark,
                modifier = modifier,
                onRetry = { onRetryItem(notice.url) },
                onOpenBrowser = { browserUrl -> onOpenBrowser(notice.url, browserUrl) },
                onCopyDiagnostics = onCopyDiagnostics,
                onClose = onDismiss
            )
        }

        is DigNotice.DomainChanged -> {
            DigInfoCard(
                text = notice.domain.message,
                badge = DigUiStrings.noticeTitle,
                dark = dark,
                modifier = modifier
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DigPillButton(
                        label = notice.domain.continueLabel,
                        onClick = onContinueDomain,
                        primary = true,
                        dark = dark
                    )
                    DigPillButton(
                        label = notice.domain.laterLabel,
                        onClick = onDismiss,
                        dark = dark
                    )
                }
            }
        }

        is DigNotice.StorageBlocked -> {
            DigInfoCard(
                text = notice.shortfall.message + "\n" + DigUiStrings.storagePausedHint,
                badge = DigUiStrings.noticeTitle,
                dark = dark,
                modifier = modifier
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DigPillButton(
                        label = notice.shortfall.resumeLabel,
                        onClick = onResumeStorage,
                        primary = true,
                        dark = dark
                    )
                    DigPillButton(
                        label = DigUiStrings.dismiss,
                        onClick = onDismiss,
                        dark = dark
                    )
                }
            }
        }

        is DigNotice.RestoreWarning -> {
            DigInfoCard(
                text = notice.message,
                badge = DigUiStrings.restoreWarningTitle,
                dark = dark,
                modifier = modifier
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    DigPillButton(
                        label = DigUiStrings.dismiss,
                        onClick = onDismiss,
                        dark = dark
                    )
                }
            }
        }

        is DigNotice.MissingReported -> {
            DigInfoCard(
                text = DigUiStrings.missingReported.format(
                    notice.title,
                    notice.missing.count,
                    notice.missing.pageNumbers.joinToString(", ")
                ),
                badge = DigUiStrings.statePartial,
                dark = dark,
                modifier = modifier
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    DigPillButton(
                        label = DigUiStrings.dismiss,
                        onClick = onDismiss,
                        dark = dark
                    )
                }
            }
        }

        is DigNotice.ItemFinished -> {
            DigInfoCard(
                text = notice.text,
                badge = DigUiStrings.noticeTitle,
                dark = dark,
                modifier = modifier
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    DigPillButton(
                        label = DigUiStrings.dismiss,
                        onClick = onDismiss,
                        dark = dark
                    )
                }
            }
        }
    }
}

/** 큐 경고 한 줄(저장 공간 부족·복원 경고)을 담는 카드. */
@Composable
private fun DigWarningCard(
    title: String,
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null
) {
    DigInfoCard(text = text, badge = title, modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (actionLabel != null && onAction != null) {
                DigPillButton(label = actionLabel, onClick = onAction, primary = true)
            }
            Spacer(Modifier.weight(1f))
            if (onDismiss != null) {
                DigPillButton(label = DigUiStrings.dismiss, onClick = onDismiss)
            }
        }
    }
}

@Composable
private fun DigInfoCard(
    text: String,
    badge: String,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
    actions: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = if (dark) HudScrim else colors.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(1.dp, if (dark) HudOutline else colors.primary.copy(alpha = 0.25f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = if (dark) Coral400 else colors.primary
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (dark) Color.White.copy(alpha = 0.9f) else colors.onSurface
            )
            actions()
        }
    }
}

/** 카드·시트 안의 작은 알약 버튼(터치 높이 40dp 이상). */
@Composable
private fun DigPillButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean = false,
    dark: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val background = when {
        primary && dark -> Coral400
        primary -> colors.primary
        dark -> Color.White.copy(alpha = 0.14f)
        else -> colors.onSurface.copy(alpha = 0.08f)
    }
    val content = when {
        primary && dark -> Color(0xFF1A0B05)
        primary -> colors.onPrimary
        dark -> Color.White
        else -> colors.onSurface
    }
    Surface(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = background,
        contentColor = content
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
