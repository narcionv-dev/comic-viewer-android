package com.kkabi.comicviewer.ui.novel

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.export.NovelShareFormat
import com.kkabi.comicviewer.core.export.ShareExportResult
import com.kkabi.comicviewer.ui.components.AppGlyphs
import com.kkabi.comicviewer.ui.components.BatchSaveCard
import com.kkabi.comicviewer.ui.components.ChapterCard
import com.kkabi.comicviewer.ui.components.EmptyState
import com.kkabi.comicviewer.ui.components.ErrorLine
import com.kkabi.comicviewer.ui.components.PillTabRow
import com.kkabi.comicviewer.ui.components.ViewerErrorCard
import com.kkabi.comicviewer.ui.components.Thumbnail
import com.kkabi.comicviewer.ui.components.UrlChip
import com.kkabi.comicviewer.ui.components.UrlOpenCard
import com.kkabi.comicviewer.ui.components.hostOf
import com.kkabi.comicviewer.ui.components.rememberDownloadNotificationPermission
import com.kkabi.comicviewer.ui.components.rememberPressScale
import com.kkabi.comicviewer.ui.error.ErrorUi
import com.kkabi.comicviewer.ui.i18n.ErrorUiStrings
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.ShareStrings
import com.kkabi.comicviewer.ui.i18n.relativeTime
import com.kkabi.comicviewer.ui.share.ExportProgressDialog
import com.kkabi.comicviewer.ui.share.NovelShareFormatDialog
import com.kkabi.comicviewer.ui.share.QuickShare
import com.kkabi.comicviewer.ui.home.HomeTabNavigation
import com.kkabi.comicviewer.ui.viewer.batchSaveCounts

/** 소설 구역의 알약 탭 수(최근 소설·저장된 소설·브라우저). */
private const val NOVEL_TAB_COUNT = 3

/**
 * 홈의 **소설** 구역.
 *
 * 위의 주소 카드로 회차를 열고, 아래 알약 탭으로 최근 소설·저장된 소설·브라우저를 오간다.
 * 브라우저 칸은 화면을 덮는 큰 창을 연다([onOpenBrowser]). 만화 구역과 같은 WebView를 쓰므로,
 * 보던 페이지에서 "소설로 열기"를 누르면 그 주소로 소설 리더가 열린다.
 *
 * 저장된 소설은 작품별 폴더로 묶여 있고, 펼치면 회차 목록과 함께
 * 5~100화 묶음 저장, `.txt` 내보내기(SAF), 폴더 삭제가 있다.
 */
@Composable
fun NovelHome(
    vm: NovelViewModel,
    onOpenNovel: (url: String, renderedHtml: String?) -> Unit,
    onOpenBrowser: (url: String?) -> Unit,
    notify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val clipboard = LocalClipboardManager.current

    /** 저장을 시작할 때 알림 권한(Android 13+)이 없으면 그 자리에서 한 번 물어본다. */
    val requestNotificationPermission = rememberDownloadNotificationPermission()

    var tab by rememberSaveable { mutableIntStateOf(0) }
    // 목록 탭으로 쓸 수 있는 값(브라우저 칸·범위 밖 값이면 마지막 목록 탭).
    val listTab = HomeTabNavigation.listTab(tab, NOVEL_TAB_COUNT)
    val library by vm.library.collectAsState()
    val batch by vm.batchProgress.collectAsState()

    // 리더에서 "브라우저에서 열기"를 눌러 돌아온 요청 — 큰 브라우저 창으로 그 화를 연다.
    LaunchedEffect(vm.browserRequest) {
        val url = vm.consumeBrowserRequest() ?: return@LaunchedEffect
        vm.dismissFailure()
        onOpenBrowser(url)
    }

    // SAF 런처는 파일 이름을 먼저 정해 띄우고, 사용자가 고른 uri가 돌아온 뒤에 쓴다.
    // 그 사이에 들고 있을 계획(이름+본문)이다.
    var pendingExport by remember { mutableStateOf<NovelExportPlan?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val plan = pendingExport
        pendingExport = null
        if (uri == null || plan == null) return@rememberLauncherForActivityResult
        vm.writeExport(uri, plan) { result ->
            notify(
                when (result) {
                    NovelExportResult.Done -> strings.novelExportDone.format(plan.fileName)
                    // core(TxtExporter)가 준 문장을 그대로 쓴다. 비었을 때만 기본 문구.
                    is NovelExportResult.Failed ->
                        novelExportErrorText(result.message, strings.novelExportFailed)
                }
            )
        }
    }

    val startExport: (NovelSeriesView) -> Unit = { series ->
        vm.prepareExport(series) { plan ->
            if (plan.isEmpty) {
                notify(strings.novelExportEmpty)
            } else {
                pendingExport = plan
                exportLauncher.launch(plan.fileName)
            }
        }
    }

    // ---------------------------------------------------------------- 공유(Quick Share) 내보내기
    // 폴더·회차의 공유 버튼은 먼저 TXT/EPUB 형식 선택창을 띄우고, 고른 형식으로 파일을 만들어
    // 시스템 공유 시트(삼성 Quick Share 포함)를 연다. 기기 저장(SAF, 위 startExport)은 그대로 둔다.
    val context = LocalContext.current
    var shareTarget by remember { mutableStateOf<NovelShareTarget?>(null) }
    var shareRunning by remember { mutableStateOf(false) }
    val finishShare: (ShareExportResult) -> Unit = { result ->
        shareRunning = false
        when (result) {
            is ShareExportResult.Ready -> {
                if (!QuickShare.share(context, result.file, result.mimeType, ShareStrings.shareChooserTitle)) {
                    notify(ShareStrings.shareNoApp)
                }
            }

            is ShareExportResult.Empty -> notify(result.message)
            is ShareExportResult.Failed -> notify(result.message)
        }
    }
    val startShare: (NovelShareFormat) -> Unit = { format ->
        val target = shareTarget
        shareTarget = null
        if (target != null) {
            shareRunning = true
            val urls = target.chapter?.let { chapter -> setOf(chapter.url) }
            vm.exportNovelForShare(target.series, format, urls, finishShare)
        }
    }

    val paste: () -> Unit = {
        val text = clipboard.getText()?.text?.trim().orEmpty()
        if (text.isBlank()) {
            notify(strings.pasteEmpty)
        } else {
            vm.onUrlChange(text)
            notify(strings.pasteDone)
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        UrlOpenCard(
            url = vm.state.urlInput,
            loading = vm.state.loading,
            recent = vm.recent.map { UrlChip(it.displayTitle, it.url) },
            onUrlChange = vm::onUrlChange,
            onOpen = { onOpenNovel(vm.state.urlInput, null) },
            onPaste = paste,
            onClear = {
                vm.onUrlChange("")
                notify(strings.clearInput)
            },
            onPickRecent = { url ->
                vm.onUrlChange(url)
                notify(strings.fillInput)
            },
            label = strings.novelUrlLabel,
            placeholder = strings.novelUrlPlaceholder,
            openLabel = strings.novelOpen,
            openingLabel = strings.novelOpening,
            recentLabel = strings.novelRecentLinks,
            hint = strings.novelOpenHint
        )

        // 자동 추출이 안 되는 화가 있다는 것을, 주소를 넣기 전에 짧게 알린다.
        Text(
            text = strings.novelLimitNotice,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 8.dp)
        )

        vm.state.error?.let { error ->
            Spacer(Modifier.height(10.dp))
            // 자동 추출이 안 되는 사이트(예: SCRIPT_ONLY_MESSAGE)에서 막다른 길이 되지 않게,
            // 같은 주소를 작은 브라우저 탭으로 바로 열어 볼 수 있게 한다.
            val failedUrl = vm.state.urlInput.trim()
            val openInBrowser: () -> Unit = {
                vm.clearError()
                onOpenBrowser(ErrorUi.safeBrowserUrl(failedUrl) ?: failedUrl)
            }
            val message = error.displayText(strings)
            val info = vm.state.errorInfo
            if (info != null) {
                // P0-2: 원인별 안내·재시도·브라우저 열기·진단 요약(안전 검증된 http(s) 주소만 연다).
                val model = ErrorUi.model(
                    error = info,
                    browserUrl = failedUrl,
                    allowBrowserFallback = true
                )
                ViewerErrorCard(
                    model = model,
                    detail = message,
                    onRetry = { onOpenNovel(vm.state.urlInput, null) },
                    onOpenBrowser = { url ->
                        vm.clearError()
                        onOpenBrowser(url)
                    },
                    onCopyDiagnostics = { text ->
                        clipboard.setText(AnnotatedString(text))
                        notify(ErrorUiStrings.copied)
                    },
                    onClose = { vm.clearError() }
                )
            } else {
                ErrorLine(
                    message = message,
                    onRetry = { onOpenNovel(vm.state.urlInput, null) },
                    retryLabel = strings.retry,
                    secondaryLabel = if (failedUrl.isEmpty()) null else strings.novelOpenInBrowser,
                    onSecondary = if (failedUrl.isEmpty()) null else openInBrowser
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        PillTabRow(
            labels = listOf(strings.novelTabRecent, strings.novelTabSaved, strings.tabBrowser),
            selectedIndex = listTab,
            onSelect = { index ->
                // 마지막 칸(브라우저)은 목록이 아니라 화면을 덮는 큰 창을 연다.
                if (HomeTabNavigation.opensBrowserWindow(index, NOVEL_TAB_COUNT)) {
                    onOpenBrowser(null)
                } else {
                    tab = HomeTabNavigation.listTab(index, NOVEL_TAB_COUNT)
                }
            },
            counts = listOf(vm.recent.size, library.size),
            compact = true
        )
        Spacer(Modifier.height(10.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            Crossfade(targetState = listTab, animationSpec = tween(200), label = "novelTab") { current ->
                when (current) {
                    0 -> NovelRecentList(
                        items = vm.recent,
                        onOpen = { url -> onOpenNovel(url, null) },
                        onRemove = { url ->
                            vm.forgetRecent(url)
                            notify(strings.removed)
                        }
                    )

                    1 -> NovelSavedList(
                        seriesList = library,
                        batch = batch,
                        onOpen = { url -> onOpenNovel(url, null) },
                        onExport = startExport,
                        onShareSeries = { series -> shareTarget = NovelShareTarget(series, null) },
                        onShareChapter = { series, chapter ->
                            shareTarget = NovelShareTarget(series, chapter)
                        },
                        onBatch = { series, count ->
                            // 폴더의 마지막 저장 화부터 이어 받는다(첫 화부터면 이미 저장된 화만 훑고 끝난다).
                            val from = novelBatchStart(series)
                            if (from == null) {
                                notify(strings.emptyNovelSavedTitle)
                            } else {
                                requestNotificationPermission()
                                vm.saveBatch(from, count)
                            }
                        },
                        onDeleteChapter = { series, chapter ->
                            vm.deleteChapter(series.key, chapter.url)
                            notify(strings.downloadRemoved)
                        },
                        onDeleteSeries = { series ->
                            vm.deleteSeries(series)
                            notify(strings.folderDeleted.format(series.chapterCount))
                        },
                        onCancelBatch = vm::cancelBatch
                    )

                    else -> Unit
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = strings.novelHomeHint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = TextAlign.Center
            )
        }
    }

    // 형식 선택창(TXT·EPUB). 고르면 바로 파일을 만들어 공유 시트를 연다.
    shareTarget?.let { target ->
        NovelShareFormatDialog(
            chapterCount = target.chapter?.let { 1 } ?: target.series.chapterCount,
            onPick = startShare,
            onDismiss = { shareTarget = null }
        )
    }

    if (shareRunning) {
        ExportProgressDialog(message = ShareStrings.sharePreparing)
    }
}

/**
 * 공유(Quick Share) 대상 — 작품 폴더 전체거나, 펼쳐서 고른 회차 하나.
 * 회차가 있으면 그 화만 넣고, 없으면 저장된 모든 화를 한 파일로 만든다.
 */
private data class NovelShareTarget(
    val series: NovelSeriesView,
    val chapter: NovelChapterSummary?
)

/** 최근에 연 소설 회차 목록. 누르면 그 회차로 바로 들어간다(저장본이 있으면 네트워크 없이). */
@Composable
private fun NovelRecentList(
    items: List<NovelRecent>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val strings = LocalStrings.current
    if (items.isEmpty()) {
        EmptyState(
            icon = Icons.AutoMirrored.Filled.List,
            title = strings.emptyNovelRecentTitle,
            body = strings.emptyNovelRecentBody
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(items = items, key = { it.url }) { item ->
            val subtitle = listOf(
                item.seriesTitle?.trim().orEmpty().ifBlank { hostOf(item.url) },
                relativeTime(item.updatedAt, strings)
            ).filter { it.isNotBlank() }.joinToString(" · ")
            ChapterCard(
                title = item.displayTitle,
                subtitle = subtitle,
                seed = item.url,
                fraction = null,
                badgeText = strings.tabNovel,
                onOpen = { onOpen(item.url) },
                onRemove = { onRemove(item.url) }
            )
        }
    }
}

/** 저장된 소설 목록. 작품별 폴더를 펼치면 회차·묶음 저장·내보내기가 나온다. */
@Composable
private fun NovelSavedList(
    seriesList: List<NovelSeriesView>,
    batch: NovelBatchProgress?,
    onOpen: (String) -> Unit,
    onExport: (NovelSeriesView) -> Unit,
    onShareSeries: (NovelSeriesView) -> Unit,
    onShareChapter: (NovelSeriesView, NovelChapterSummary) -> Unit,
    onBatch: (NovelSeriesView, Int) -> Unit,
    onDeleteChapter: (NovelSeriesView, NovelChapterSummary) -> Unit,
    onDeleteSeries: (NovelSeriesView) -> Unit,
    onCancelBatch: () -> Unit
) {
    val strings = LocalStrings.current
    if (seriesList.isEmpty()) {
        EmptyState(
            icon = AppGlyphs.Download,
            title = strings.emptyNovelSavedTitle,
            body = strings.emptyNovelSavedBody
        )
        return
    }

    // 펼침은 작품 키로 기억한다 — 목록이 바뀌어도 펼쳐 둔 폴더가 접히지 않는다.
    val expanded = remember { mutableStateMapOf<String, Boolean>() }
    var pendingDelete by remember { mutableStateOf<NovelSeriesView?>(null) }
    // 묶음 저장 화 수 버튼(5·10·20·50·100화). 리더 카드와 같은 목록을 쓴다.
    val batchCounts = batchSaveCounts(strings)

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        seriesList.forEach { series ->
            val isOpen = expanded[series.key] == true
            item(key = "series:${series.key}") {
                NovelSeriesCard(
                    series = series,
                    expanded = isOpen,
                    onToggle = { expanded[series.key] = !isOpen }
                )
            }
            if (isOpen) {
                items(items = series.chapters, key = { "chapter:${it.url}" }) { chapter ->
                    val subtitle = listOf(
                        strings.novelChapterChars.format(NovelExport.charCountText(chapter.charCount)),
                        relativeTime(chapter.savedAt, strings)
                    ).filter { it.isNotBlank() }.joinToString(" · ")
                    ChapterCard(
                        title = chapter.title.ifBlank { hostOf(chapter.url).ifBlank { chapter.url } },
                        subtitle = subtitle,
                        seed = chapter.url,
                        fraction = null,
                        badgeText = strings.novelSavedBadge,
                        onOpen = { onOpen(chapter.url) },
                        onRemove = { onDeleteChapter(series, chapter) },
                        modifier = Modifier.padding(start = 12.dp),
                        onShare = { onShareChapter(series, chapter) }
                    )
                }
                item(key = "series-actions:${series.key}") {
                    Column(modifier = Modifier.padding(start = 12.dp)) {
                        Text(
                            text = strings.batchSaveTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        // 5·10·20화 / 50·100화 — 좁은 화면에서도 넘치지 않게 두 줄로 나눈다.
                        batchCounts.rows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { option ->
                                    NovelActionPill(
                                        label = option.label,
                                        emphasized = true,
                                        onClick = { onBatch(series, option.count) }
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        Spacer(Modifier.height(2.dp))
                        // 공유(Quick Share)와 기기 저장(SAF)은 나란히, 되돌릴 수 없는 삭제는 아래 줄에 둔다.
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NovelActionPill(
                                label = ShareStrings.share,
                                emphasized = true,
                                onClick = { onShareSeries(series) }
                            )
                            NovelActionPill(
                                label = strings.novelExport,
                                onClick = { onExport(series) }
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            NovelActionPill(
                                label = strings.folderDelete,
                                danger = true,
                                onClick = { pendingDelete = series }
                            )
                        }
                    }
                }
            }
        }

        // 다른 화면(리더)에서 시작한 묶음 저장이 아직 돌고 있으면 홈에서도 진행률과 취소를 보여 준다.
        if (batch?.running == true) {
            item(key = "novel-batch") {
                BatchSaveCard(
                    view = novelBatchView(batch, strings),
                    counts = batchSaveCounts(strings),
                    onStart = {},
                    onCancel = onCancelBatch,
                    onRetry = {},
                    onDismiss = {}
                )
            }
        }
    }

    pendingDelete?.let { series ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(strings.folderDeleteTitle) },
            text = {
                Text(
                    text = strings.folderDeleteBody + "\n" +
                        strings.folderChapterCount.format(series.chapterCount)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        expanded.remove(series.key)
                        onDeleteSeries(series)
                    }
                ) {
                    Text(strings.downloadDeleteConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(strings.close)
                }
            }
        )
    }
}

/** 작품 폴더 한 칸. 탭하면 회차 목록이 펼쳐지고 접힌다. */
@Composable
private fun NovelSeriesCard(
    series: NovelSeriesView,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val strings = LocalStrings.current
    val shape = RoundedCornerShape(22.dp)
    val interaction = remember { MutableInteractionSource() }
    val pressScale = rememberPressScale(interaction, pressedScale = 0.98f)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .scale(pressScale)
            .clip(shape)
            .clickable(
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = onToggle
            ),
        shape = shape,
        color = colors.surfaceContainer,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Thumbnail(seed = series.key, title = series.title)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = series.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOf(
                        strings.novelSeriesChapters.format(series.chapterCount),
                        strings.novelChapterChars.format(NovelExport.charCountText(series.charCount)),
                        if (series.lastSavedAt > 0L) relativeTime(series.lastSavedAt, strings) else ""
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggle),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = if (expanded) strings.folderCollapse else strings.folderExpand,
                    tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** 폴더 안쪽의 작은 동작 알약(5·10·20·50·100화 저장, 내보내기, 폴더 삭제). */
@Composable
private fun NovelActionPill(
    label: String,
    onClick: () -> Unit,
    emphasized: Boolean = false,
    danger: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        emphasized -> colors.primary
        else -> colors.surfaceVariant.copy(alpha = 0.55f)
    }
    val content = when {
        emphasized -> colors.onPrimary
        danger -> colors.error
        else -> colors.onSurfaceVariant
    }
    Surface(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        shape = CircleShape,
        color = container,
        contentColor = content,
        border = if (emphasized) null else BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (danger) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
