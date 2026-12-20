package com.kkabi.comicviewer.ui.novel

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kkabi.comicviewer.ui.components.AppGlyphs
import com.kkabi.comicviewer.ui.components.BatchSaveCard
import com.kkabi.comicviewer.ui.components.RoundIconButton
import com.kkabi.comicviewer.ui.components.ViewerErrorCard
import com.kkabi.comicviewer.ui.components.rememberDownloadNotificationPermission
import com.kkabi.comicviewer.ui.error.ErrorUi
import com.kkabi.comicviewer.ui.i18n.ErrorUiStrings
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.theme.HudScrim
import com.kkabi.comicviewer.ui.viewer.AutoNextChapter
import com.kkabi.comicviewer.ui.viewer.BatchSaveView
import com.kkabi.comicviewer.ui.viewer.ChapterViewGuard
import com.kkabi.comicviewer.ui.viewer.ScreenOrientationEffect
import com.kkabi.comicviewer.ui.viewer.batchSaveCounts
import kotlinx.coroutines.delay

/**
 * 소설 리더.
 *
 * - 본문은 [NovelReaderSettings]의 글자 크기·줄 간격·여백·배경으로 그리고, 값을 바꾸면 바로 저장된다.
 * - 읽기 방식이 스크롤이면 세로 목록으로, 페이지면 화면에 맞춰 나눈 페이지를 한 장씩 넘긴다
 *   ([NovelPageReader]). 방식을 바꾸거나 글자 설정을 바꿔도 읽던 문단·자리로 돌아온다.
 * - 본문을 탭하면 위아래 HUD가 나타나고 숨는다(만화 뷰어와 같은 방식). 페이지 모드에서는
 *   가운데 탭이 HUD, 좌·우 탭이 이전·다음 페이지다.
 * - 위아래 HUD에서 이전 화·다음 화로 넘기고, 지금 화를 저장하거나 5~100화를 묶어 저장한다.
 * - 끝까지 보고 사용자가 실제로 움직인 화는 저장본이면 화를 벗어날 때 지운다([ChapterViewGuard]).
 * - 스크롤 모드에서 맨 아래에 머물면 만화의 세로 웹툰과 같이 [AutoNextChapter.DWELL_MILLIS] 뒤 다음 화로 넘어간다.
 *   사용자가 실제로 스크롤·탭하기 전([userInteracted])에는, 짧은 화를 열자마자 저절로 넘어가지 않는다.
 */
@Composable
fun NovelReaderScreen(
    vm: NovelViewModel,
    onBack: () -> Unit,
    onOpenInBrowser: (String) -> Unit,
    notify: (String) -> Unit
) {
    val strings = LocalStrings.current
    val clipboard = LocalClipboardManager.current
    val chapter = vm.state.chapter
    if (chapter == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    val settings = vm.settings
    val palette = settings.theme.palette()
    val pageMode = settings.readMode == NovelReadMode.PAGE

    // 화면 방향 고정을 액티비티에 반영한다(리더를 벗어나면 자동으로 복구). 만화 뷰어와 같은 값이다.
    ScreenOrientationEffect(vm.screenOrientation)

    /** 저장을 시작할 때 알림 권한(Android 13+)이 없으면 그 자리에서 한 번 물어본다. */
    val requestNotificationPermission = rememberDownloadNotificationPermission()

    var barsVisible by remember { mutableStateOf(settings.readMode.barsVisibleOnEnter) }
    var settingsOpen by remember { mutableStateOf(false) }
    var restored by remember(chapter.url) { mutableStateOf(false) }
    var userInteracted by remember(chapter.url) { mutableStateOf(false) }
    var nextRequested by remember(chapter.url) { mutableStateOf(false) }
    var saving by remember(chapter.url) { mutableStateOf(false) }

    // 이어보기 위치는 소설에서 저장하지 않는다 — 화를 열면 맨 위부터 읽는다.
    LaunchedEffect(chapter.url) {
        nextRequested = false
        restored = true
    }

    val listState = key(chapter.url) { rememberLazyListState() }
    val entries = chapter.paragraphs
    // 제목 줄 하나 + 문단들 (+ 다음 화 안내 줄)
    val itemCount = 1 + entries.size + if (chapter.hasNext) 1 else 0

    // 스크롤 목록의 항목 번호와 페이지의 블록 번호를 잇는 본문 순서(제목·구분선·문단).
    val content = remember(chapter.url, chapter.seriesTitle, chapter.title, entries) {
        NovelContent.of(chapter)
    }

    // 읽던 자리. 스크롤 ↔ 페이지를 오가거나 글자 설정이 바뀌어도 이 자리로 돌아온다.
    var anchor by remember(chapter.url) { mutableStateOf(NovelAnchor.START) }
    var pageIndex by remember(chapter.url) { mutableIntStateOf(0) }
    var pageTotal by remember(chapter.url) { mutableIntStateOf(1) }

    // 읽기 방식을 바꿀 때: 스크롤 → 페이지는 지금 보던 목록의 첫 문단을 읽던 자리로 삼고,
    // 페이지 → 스크롤은 읽던 자리의 문단으로 목록을 맞춘다. 페이지 리더는 처음 그려질 때
    // 넘겨받은 자리로 pager를 열므로, 1페이지(제목)로 튀지 않는다.
    fun changeReadMode(mode: NovelReadMode) {
        if (mode == NovelReadMode.PAGE && settings.readMode == NovelReadMode.SCROLL) {
            anchor = content.anchorOfScrollItem(listState.firstVisibleItemIndex)
        }
        vm.setReadMode(mode)
    }

    // 읽기 방식이 바뀌면: 페이지 모드는 본문 첫 줄을 가리지 않도록 위아래 메뉴를 닫고 시작한다.
    LaunchedEffect(settings.readMode) {
        barsVisible = settings.readMode.barsVisibleOnEnter
    }

    // 페이지 → 스크롤로 돌아올 때: 읽던 문단이 목록 맨 위에 오게 맞춘다.
    LaunchedEffect(settings.readMode) {
        if (settings.readMode == NovelReadMode.SCROLL) {
            val item = content.scrollItemOf(anchor)
            if (item != listState.firstVisibleItemIndex) listState.scrollToItem(item)
        }
    }

    // 맨 끝(마지막 페이지 또는 목록의 마지막 항목)에 닿았는지. 손을 대기 전에도 참일 수 있다.
    val atContentEnd by remember(pageMode, pageIndex, pageTotal, itemCount, listState) {
        derivedStateOf {
            if (pageMode) {
                pageTotal <= 1 || pageIndex >= pageTotal - 1
            } else {
                !listState.canScrollForward &&
                    (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= itemCount - 1
            }
        }
    }

    // 스크롤 모드에서 맨 아래(다음 화 안내 줄까지)에 머무는 상태. 손을 대기 전에는 발동하지 않는다.
    // 페이지 모드에서는 좌우로 한 장씩 넘기므로 시간이 지나도 저절로 넘어가지 않는다.
    val holdingAtEnd = !pageMode && restored && userInteracted && atContentEnd

    // 끝까지 보고 사용자가 실제로 움직인 화만 "다 봤다"로 표시한다(저장본 자동 삭제의 가드).
    LaunchedEffect(chapter.url, atContentEnd, userInteracted, restored) {
        if (ChapterViewGuard.shouldNoteViewed(restored, atContentEnd, userInteracted)) {
            vm.noteChapterViewed(chapter.url)
        }
    }

    fun noteAtEnd() {
        if (ChapterViewGuard.shouldNoteViewed(restored, atContentEnd, userInteracted = true)) {
            vm.noteChapterViewed(chapter.url)
        }
    }

    fun goNext() {
        if (!chapter.hasNext) {
            notify(strings.lastChapter)
            return
        }
        if (vm.state.loading || nextRequested) return
        noteAtEnd()
        vm.leaveChapter(chapter.url) { notify(strings.purgedOne) }
        nextRequested = true
        vm.openNext()
    }

    fun goPrev() {
        if (nextRequested || vm.state.loading) return
        noteAtEnd()
        vm.leaveChapter(chapter.url) { notify(strings.purgedOne) }
        vm.openPrev()
    }

    LaunchedEffect(chapter.url, holdingAtEnd, nextRequested, vm.state.loading) {
        if (!holdingAtEnd) return@LaunchedEffect
        if (!AutoNextChapter.canOpenNext(chapter.hasNext, nextRequested, vm.state.loading)) return@LaunchedEffect
        delay(AutoNextChapter.DWELL_MILLIS)
        noteAtEnd()
        vm.leaveChapter(chapter.url) { notify(strings.purgedOne) }
        nextRequested = true
        vm.openNext()
    }

    // 다음 화·이전 화를 열지 못하면 안내 카드를 보여 준다([NovelFailureCard]).
    // 브라우저로 열어 「소설로 열기」를 누르면 이어서 읽을 수 있으므로 막다른 길이 되지 않는다.
    LaunchedEffect(vm.state.error, chapter.url) {
        if (vm.state.error != null) {
            nextRequested = false
            barsVisible = true
        }
    }

    // 저장(오프라인) 상태: 저장된 작품 폴더에 이 화가 있는지로 보여 준다.
    val library by vm.library.collectAsState()
    val saved = remember(library, chapter.url) {
        library.any { series -> series.chapters.any { it.url == chapter.url } }
    }

    val batchProgress by vm.batchProgress.collectAsState()
    val batchView = novelBatchView(batchProgress, strings)
    val batchCounts = batchSaveCounts(strings)
    var batchClosed by remember { mutableStateOf(false) }
    var lastBatchCount by remember { mutableIntStateOf(5) }

    LaunchedEffect(batchProgress?.running) {
        if (batchProgress?.running == true) {
            batchClosed = false
            barsVisible = true
        }
    }

    fun startBatch(count: Int) {
        lastBatchCount = count
        batchClosed = false
        requestNotificationPermission()
        vm.saveBatch(chapter, count)
    }

    val userScroll = remember(chapter.url) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source == NestedScrollSource.UserInput) userInteracted = true
                return Offset.Zero
            }
        }
    }

    val batchForBar = if (batchClosed && !batchView.running) {
        BatchSaveView(
            idle = true,
            preparing = false,
            running = false,
            progressText = "",
            resultText = null,
            stoppedReason = null,
            failedTitles = emptyList(),
            showProgress = false,
            percent = null,
            showCancel = false,
            showRetry = false,
            showDismiss = false,
            note = batchView.note
        )
    } else {
        batchView
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
    ) {
        if (pageMode) {
            NovelPageReader(
                chapter = chapter,
                settings = settings,
                palette = palette,
                anchor = anchor,
                restored = restored,
                onAnchorChanged = { anchor = it },
                onPageChanged = { index, total ->
                    pageIndex = index
                    pageTotal = total
                },
                onToggleBars = { barsVisible = !barsVisible },
                onPrevChapter = ::goPrev,
                onNextChapter = ::goNext,
                onLastChapter = { notify(strings.lastChapter) },
                onUserInteract = { userInteracted = true }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(chapter.url) {
                        detectTapGestures {
                            userInteracted = true
                            barsVisible = !barsVisible
                        }
                    }
            ) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .nestedScroll(userScroll),
                    contentPadding = PaddingValues(
                        start = settings.marginDp.dp,
                        end = settings.marginDp.dp,
                        top = 34.dp,
                        bottom = 120.dp
                    )
                ) {
                    item(key = "title") {
                        NovelTitle(
                            chapter = chapter,
                            settings = settings,
                            palette = palette
                        )
                    }
                    if (entries.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                text = strings.novelEmptyBody,
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.secondary,
                                modifier = Modifier.padding(top = 12.dp)
                            )
                        }
                    }
                    itemsIndexed(
                        items = entries,
                        key = { index, _ -> "p:$index" }
                    ) { _, paragraph ->
                        NovelParagraph(paragraph = paragraph, settings = settings, palette = palette)
                    }
                    if (chapter.hasNext) {
                        item(key = "next") {
                            NovelNextFooter(
                                label = strings.nextChapter,
                                tapLabel = strings.autoNextTap,
                                loading = vm.state.loading,
                                onTap = ::goNext
                            )
                        }
                    }
                }
            }
        }

        // 화를 여는 동안의 작은 진행 표시(다음 화로 넘어갈 때).
        AnimatedVisibility(
            visible = vm.state.loading,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 66.dp),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            Surface(shape = CircleShape, color = HudScrim, border = BorderStroke(1.dp, HudOutline)) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = Coral400
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = strings.loading,
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.9f)
                    )
                }
            }
        }

        // 위 HUD
        AnimatedVisibility(
            visible = barsVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it }
        ) {
            NovelTopBar(
                chapter = chapter,
                saved = saved,
                saving = saving,
                onBack = onBack,
                onSave = {
                    if (!saving) {
                        saving = true
                        vm.saveChapter(chapter) { ok ->
                            saving = false
                            notify(if (ok) strings.novelSaveDone else strings.novelSaveFailed)
                        }
                    }
                },
                onOpenSettings = { settingsOpen = true }
            )
        }

        // 화를 열지 못했을 때: 막다른 길이 되지 않게 브라우저로 넘어가는 길을 보여 준다.
        // P0-2 분류(errorInfo)가 있으면 원인별 안내·재시도·브라우저 열기·진단 요약 카드를 그린다.
        val failedUrl = vm.state.failedUrl
        val failure = vm.state.error
        if (failedUrl != null && failure != null) {
            val message = failure.displayText(strings)
            val info = vm.state.errorInfo
            if (info != null) {
                val model = ErrorUi.model(
                    error = info,
                    browserUrl = failedUrl,
                    allowBrowserFallback = true
                )
                Box(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    ViewerErrorCard(
                        model = model,
                        detail = message,
                        dark = true,
                        onRetry = { vm.retryFailed() },
                        onOpenBrowser = { url -> onOpenInBrowser(url) },
                        onCopyDiagnostics = { text ->
                            clipboard.setText(AnnotatedString(text))
                            notify(ErrorUiStrings.copied)
                        },
                        onClose = { vm.dismissFailure() }
                    )
                }
            } else {
                NovelFailureCard(
                    message = message,
                    hint = if (vm.state.failedNeedsBrowser) strings.novelBrowserNeeded else null,
                    detail = if (vm.state.failedNeedsBrowser) strings.novelBrowserNeededHint else null,
                    openLabel = strings.novelOpenInBrowser,
                    closeLabel = strings.close,
                    onOpen = { onOpenInBrowser(ErrorUi.safeBrowserUrl(failedUrl) ?: failedUrl) },
                    onClose = { vm.dismissFailure() }
                )
            }
        }

        // 아래 HUD
        AnimatedVisibility(
            visible = barsVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color(0xB305050A), Color(0xF205050A))
                        )
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp)
                    .padding(top = 18.dp, bottom = 8.dp)
            ) {
                BatchSaveCard(
                    view = batchForBar,
                    counts = batchCounts,
                    onStart = ::startBatch,
                    onCancel = {
                        vm.cancelBatch()
                        notify(strings.downloadCancelled)
                    },
                    onRetry = { startBatch(lastBatchCount) },
                    onDismiss = { batchClosed = true }
                )
                Spacer(Modifier.height(8.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = HudScrim,
                    border = BorderStroke(1.dp, HudOutline)
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                        if (pageMode) {
                            Text(
                                text = strings.novelPageIndicator.format(pageIndex + 1, pageTotal),
                                modifier = Modifier.fillMaxWidth(),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = Coral400,
                                textAlign = TextAlign.Center,
                                maxLines = 1
                            )
                            Spacer(Modifier.height(2.dp))
                        }
                        Text(
                            text = if (pageMode) strings.novelPageHint else strings.novelReaderHint,
                            modifier = Modifier.fillMaxWidth(),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.42f),
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            NovelChapterStep(
                                label = strings.prevChapter,
                                enabled = chapter.hasPrev,
                                forward = false,
                                onClick = ::goPrev
                            )
                            NovelChapterStep(
                                label = strings.nextChapter,
                                enabled = chapter.hasNext,
                                forward = true,
                                onClick = ::goNext
                            )
                        }
                    }
                }
            }
        }
    }

    if (settingsOpen) {
        NovelSettingsSheet(
            settings = settings,
            orientation = vm.screenOrientation,
            onReadMode = ::changeReadMode,
            onFontSize = vm::setFontSize,
            onLineHeight = vm::setLineHeight,
            onMargin = vm::setMargin,
            onTheme = vm::setTheme,
            onOrientation = vm::chooseScreenOrientation,
            onDismiss = { settingsOpen = false }
        )
    }
}

/** 본문 맨 위의 작품명·화 제목. */
@Composable
private fun NovelTitle(
    chapter: NovelChapterView,
    settings: NovelReaderSettings,
    palette: NovelPalette
) {
    Column(Modifier.padding(bottom = 18.dp)) {
        val series = chapter.seriesTitle?.trim().orEmpty()
        if (series.isNotEmpty()) {
            Text(
                text = series,
                style = MaterialTheme.typography.labelMedium,
                color = palette.secondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(6.dp))
        }
        Text(
            text = chapter.displayTitle,
            fontSize = (settings.fontSizeSp + 3f).sp,
            lineHeight = ((settings.fontSizeSp + 3f) * settings.lineHeight).sp,
            fontWeight = FontWeight.Bold,
            color = palette.content
        )
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.divider)
        )
    }
}

/** 문단 한 줄. */
@Composable
private fun NovelParagraph(
    paragraph: String,
    settings: NovelReaderSettings,
    palette: NovelPalette
) {
    Text(
        text = paragraph,
        modifier = Modifier.padding(bottom = 14.dp),
        fontSize = settings.fontSizeSp.sp,
        lineHeight = (settings.fontSizeSp * settings.lineHeight).sp,
        color = palette.content
    )
}

/** 화를 열지 못했을 때 본문 위에 띄우는 안내 카드. "브라우저에서 열기"로 빠져나갈 수 있다. */
@Composable
private fun NovelFailureCard(
    message: String,
    hint: String?,
    detail: String?,
    openLabel: String,
    closeLabel: String,
    onOpen: () -> Unit,
    onClose: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = HudScrim,
            border = BorderStroke(1.dp, HudOutline)
        ) {
            Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                if (hint != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
                if (detail != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.55f)
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = closeLabel,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onClose)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White.copy(alpha = 0.7f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(onClick = onOpen),
                        shape = RoundedCornerShape(16.dp),
                        color = Coral400,
                        contentColor = Color(0xFF1A0B08)
                    ) {
                        Text(
                            text = openLabel,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

/** 목록 맨 아래의 다음 화 안내. 탭하면 기다리지 않고 바로 넘어간다. */
@Composable
private fun NovelNextFooter(
    label: String,
    tapLabel: String,
    loading: Boolean,
    onTap: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap)
            .padding(vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, HudOutline)
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = Coral400
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
                if (!loading) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = Coral400,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = tapLabel,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White.copy(alpha = 0.55f),
            maxLines = 1
        )
    }
}

/** 위 HUD: 뒤로 · 작품/화 제목 · 저장 · 읽기 설정. */
@Composable
private fun NovelTopBar(
    chapter: NovelChapterView,
    saved: Boolean,
    saving: Boolean,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xF205050A), Color(0xB305050A), Color.Transparent)
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 6.dp)
            .padding(top = 6.dp, bottom = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = strings.back,
                onClick = onBack,
                tint = Color.White,
                background = Color.White.copy(alpha = 0.12f)
            )
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                val series = chapter.seriesTitle?.trim().orEmpty()
                if (series.isNotEmpty()) {
                    Text(
                        text = series,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.6f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = chapter.displayTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(4.dp))
            NovelSaveChip(saved = saved, saving = saving, onClick = onSave)
            Spacer(Modifier.width(2.dp))
            RoundIconButton(
                icon = Icons.Filled.Settings,
                contentDescription = strings.novelDisplay,
                onClick = onOpenSettings,
                tint = Color.White,
                background = Color.White.copy(alpha = 0.12f)
            )
        }
    }
}

/** 위 HUD의 저장 칩. 이미 저장했으면 체크로 바뀐다. */
@Composable
private fun NovelSaveChip(saved: Boolean, saving: Boolean, onClick: () -> Unit) {
    val strings = LocalStrings.current
    val container = if (saved) Coral400.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.14f)
    val contentColor = if (saved) Color(0xFF1A0B05) else Color.White
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(shape = CircleShape, color = container, contentColor = contentColor) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when {
                    saving -> CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.5.dp,
                        color = contentColor
                    )

                    saved -> Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )

                    else -> Icon(
                        imageVector = AppGlyphs.Download,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = if (saved) strings.novelSavedBadge else strings.download,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

/** 이전 화·다음 화 버튼. */
@Composable
private fun NovelChapterStep(
    label: String,
    enabled: Boolean,
    forward: Boolean,
    onClick: () -> Unit
) {
    val alpha = if (enabled) 1f else 0.35f
    Row(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!forward) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = null,
                tint = Color.White.copy(alpha = alpha),
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(5.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White.copy(alpha = alpha),
            maxLines = 1
        )
        if (forward) {
            Spacer(Modifier.width(5.dp))
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = Color.White.copy(alpha = alpha),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
