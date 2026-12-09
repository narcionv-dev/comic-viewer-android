package com.kkabi.comicviewer.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowLeft
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.core.HalfSplitHelper
import com.kkabi.comicviewer.core.ImageSize
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.components.AppGlyphs
import com.kkabi.comicviewer.ui.components.RoundIconButton
import com.kkabi.comicviewer.ui.displayText
import com.kkabi.comicviewer.ui.home.modeShortLabel
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.i18n.pageCounter
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.theme.HudScrim
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ReaderBackdrop = Color(0xFF05050A)

/**
 * 뷰어 화면.
 *
 * - 읽기 모드 4종(세로 웹툰·가로 1장·가로 2장·반반)을 보기 설정에서 바꾼다.
 * - 본문을 한 번 탭하면 상·하단 HUD가 슬라이드+페이드로 숨고 나타난다.
 *   HUD가 숨으면 시스템 바(상태바·내비게이션 바)까지 함께 숨겨 화면을 가득 채운다.
 * - 페이지를 넘길 때마다 이어보기 위치를 자동 저장하고, 열 때 마지막 위치로 돌아간다.
 * - 90° 단위 회전은 본문만 돌리고, HUD는 항상 똑바로 둔다. 회전 값은 저장돼 다음 화에도 이어진다.
 * - 첫 진입(또는 설정이 켜져 있을 때)에는 좌·중앙·우 탭 존 안내를 잠깐 보여 준다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    vm: ReaderViewModel,
    onBack: () -> Unit,
    notify: (String) -> Unit
) {
    val strings = LocalStrings.current
    val chapter = vm.state.chapter

    if (chapter == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var modeName by rememberSaveable(chapter.url) {
        mutableStateOf((vm.sessionMode ?: vm.settings.defaultMode).name)
    }
    val mode = ReaderMode.entries.firstOrNull { it.name == modeName } ?: ReaderMode.WEBTOON
    var orderName by rememberSaveable(chapter.url) { mutableStateOf(vm.settings.splitOrder.name) }
    val order = HalfOrder.entries.firstOrNull { it.name == orderName } ?: HalfOrder.LR

    var rotationDegrees by rememberSaveable(chapter.url) { mutableIntStateOf(vm.settings.rotation) }
    val rotation = Rotation.ofDegrees(rotationDegrees)

    var barsVisible by remember { mutableStateOf(true) }
    var imageIndex by rememberSaveable(chapter.url) { mutableIntStateOf(0) }
    var restored by remember(chapter.url) { mutableStateOf(false) }
    var sheetOpen by remember { mutableStateOf(false) }
    var guideVisible by rememberSaveable(chapter.url) { mutableStateOf(vm.settings.tapZoneGuide) }
    var readerError by remember { mutableStateOf<String?>(null) }
    var retryAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // 다음 화를 여는 중인지(자동 넘김·탭이 겹쳐 부르지 않도록 화당 한 번만 연다).
    var nextRequested by remember(chapter.url) { mutableStateOf(false) }

    // 화 전체 새로고침 값. 올리면 실패한 이미지까지 모든 이미지가 다시 요청된다.
    var refreshNonce by rememberSaveable(chapter.url) { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()

    // 화를 열면 저장해 둔 자리로 돌아간다.
    LaunchedEffect(chapter.url) {
        val saved = vm.loadPosition(chapter.url)
        if (saved != null) {
            imageIndex = saved.index.coerceIn(0, (chapter.pageCount - 1).coerceAtLeast(0))
        }
        restored = true
        readerError = null
    }

    // 좌·중앙·우 안내는 잠깐만 띄우고 스스로 사라진다(첫 탭으로도 닫힌다).
    LaunchedEffect(guideVisible) {
        if (guideVisible) {
            delay(6000)
            guideVisible = false
        }
    }

    // 반반 모드는 이미지 크기를 알아야 좌/우로 나눌 수 있다(크기를 받는 대로 다시 계산된다).
    val sizes: List<ImageSize?> = List(chapter.pageCount) { vm.imageSizes[it] }
    val halfPages = remember(chapter.url, sizes, order) {
        HalfSplitHelper.pages(chapter.pageCount, sizes, order)
    }
    val pageCount = PageMapping.pageCount(mode, chapter.pageCount, halfPages).coerceAtLeast(1)

    val pagerState = if (mode == ReaderMode.WEBTOON) {
        null
    } else {
        key(mode, order, chapter.url, restored) {
            rememberPagerState(
                initialPage = PageMapping.pageOf(mode, imageIndex, halfPages)
                    .coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            ) { pageCount }
        }
    }
    val listState = if (mode == ReaderMode.WEBTOON) {
        key(chapter.url, restored) {
            rememberLazyListState(
                initialFirstVisibleItemIndex = imageIndex
                    .coerceIn(0, (chapter.pageCount - 1).coerceAtLeast(0))
            )
        }
    } else {
        null
    }

    // 세로 웹툰에서 스크롤한 자리를 이미지 번호로 따라간다.
    LaunchedEffect(listState) {
        val state = listState ?: return@LaunchedEffect
        snapshotFlow { state.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { imageIndex = it }
    }

    val currentPage = pagerState?.currentPage ?: imageIndex
    val currentImageIndex =
        if (pagerState != null) PageMapping.imageOf(mode, currentPage, halfPages) else imageIndex

    // 페이지가 멈춘 뒤 잠깐 기다렸다 저장한다(넘기는 동안 계속 쓰지 않도록).
    LaunchedEffect(chapter.url, restored, mode, halfPages) {
        if (!restored) return@LaunchedEffect
        snapshotFlow {
            // 페이지 상태를 직접 읽어야 페이지를 넘길 때마다 흘러간다.
            val pager = pagerState
            if (pager != null) PageMapping.imageOf(mode, pager.currentPage, halfPages) else imageIndex
        }
            .distinctUntilChanged()
            .collectLatest { index ->
                delay(450)
                vm.savePosition(chapter.url, chapter.title, index, chapter.pageCount)
                // 마지막 페이지까지 봤다 — 저장본이면 이 화를 벗어날 때 정리할 수 있게 표시한다.
                // 다음 화 유무와 상관없이 표시해, 마지막 화를 다 보고 닫을 때도 지워지게 한다.
                if (index >= chapter.pageCount - 1) {
                    vm.noteChapterViewed(chapter.url)
                    if (!chapter.hasNext) {
                        vm.markFinishedIfNeeded(chapter.url, chapter.title)
                    }
                }
            }
    }

    // 이전화/다음화를 여는 데 실패하면 화면 위 배너 하나로 알린다(같은 문장을 스낵바로 또 띄우지 않는다).
    // 실패했을 때는 다음 화 요청 표시를 풀어, 푸터·탭으로 다시 시도할 수 있게 한다.
    LaunchedEffect(vm.state.error, chapter.url) {
        val error = vm.state.error ?: return@LaunchedEffect
        nextRequested = false
        readerError = error.displayText(strings)
        vm.clearError()
    }

    // 다음 화를 미리 받아 뒀는지 가끔 확인한다(코어가 알려 주는 값은 화면 상태가 아니라서 직접 확인한다).
    var nextReady by remember(chapter.url) { mutableStateOf(vm.isChapterPrefetched(chapter.nextUrl)) }
    LaunchedEffect(chapter.url) {
        val next = chapter.nextUrl
        if (next.isNullOrBlank()) {
            nextReady = false
            return@LaunchedEffect
        }
        var tries = 0
        while (!vm.isChapterPrefetched(next) && tries < 30) {
            delay(1000)
            tries++
        }
        nextReady = vm.isChapterPrefetched(next)
    }

    val isFavorite = vm.isFavorite(chapter.url)
    val isFinished = vm.isFinished(chapter.url)

    // 이 화의 저장(오프라인) 상태. 코어 저장소의 StateFlow를 그대로 구독한다.
    val downloadStates by vm.downloadStates.collectAsState()
    val downloadState = downloadStates[chapter.url]
    var deleteDownloadOpen by remember(chapter.url) { mutableStateOf(false) }

    // 회차 묶음 저장(5·10화) 진행 상황. 코어가 마지막 결과를 들고 있어 끝난 뒤에도 보여 줄 수 있다.
    val batchProgress by vm.batchProgress.collectAsState()
    val batchView = batchSaveView(batchProgress, strings)
    val batchCounts = batchSaveCounts(strings)
    var batchClosed by remember(chapter.url) { mutableStateOf(false) }
    var lastBatchCount by remember(chapter.url) { mutableIntStateOf(5) }

    // 묶음을 시작하면 결과 카드를 다시 열고, 결과가 보이도록 위아래 바를 켜 준다.
    LaunchedEffect(batchProgress?.running) {
        if (batchProgress?.running == true) {
            batchClosed = false
            barsVisible = true
        }
    }

    // 받기 시작 → 완료/실패로 바뀔 때만 한 번 알린다(이미 저장된 화를 열었을 때는 조용히).
    var saving by remember(chapter.url) { mutableStateOf(false) }
    LaunchedEffect(downloadState) {
        when (val current = downloadState) {
            is DownloadState.Downloading -> saving = true
            is DownloadState.Completed -> if (saving) {
                saving = false
                notify(strings.downloadDone)
            }

            is DownloadState.Failed -> if (saving) {
                saving = false
                notify(current.message)
            }

            DownloadState.Idle, null -> saving = false
        }
    }

    val onDownloadClick: () -> Unit = {
        when (downloadChipModel(downloadState, strings).action) {
            DownloadChipAction.DOWNLOAD, DownloadChipAction.RETRY -> {
                vm.downloadChapter(chapter)
                notify(strings.downloadStarted)
            }

            DownloadChipAction.CANCEL -> {
                vm.cancelDownload(chapter.url)
                notify(strings.downloadCancelled)
            }

            DownloadChipAction.DELETE -> deleteDownloadOpen = true
        }
    }

    // 앱이 백그라운드로 가면(ON_STOP) 미리 받아 둔 임시 캐시를 비우고,
    // 다시 돌아오면(ON_START) 지금 화 기준으로 다음 화 미리 받기를 다시 시작한다.
    // 이웃 화로 넘어가는 것만으로는 화면이 그대로라 여기가 불리지 않으므로,
    // 2화 이내 이동은 캐시를 그대로 쓰고 진짜로 앱을 벗어날 때만 정리된다.
    val cacheCleared = remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        cacheCleared.value = true
        vm.clearTempCache()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (cacheCleared.value) {
            cacheCleared.value = false
            vm.prefetchNext(chapter.nextUrl)
        }
    }
    // 뷰어를 떠나 홈으로 돌아갈 때도 임시 캐시를 비운다(저장해 둔 화는 그대로 남는다).
    DisposableEffect(Unit) {
        onDispose { vm.clearTempCache() }
    }

    ReaderWindowEffects(barsVisible = barsVisible, keepScreenOn = vm.settings.keepScreenOn)

    fun seekTo(page: Int) {
        val target = page.coerceIn(0, pageCount - 1)
        val pager = pagerState
        val list = listState
        when {
            pager != null -> scope.launch { pager.scrollToPage(target) }
            list != null -> scope.launch { list.scrollToItem(target) }
        }
    }

    /**
     * 다음 화를 연다. 마지막 화면 마지막 화라고 알린다.
     * 화를 여는 중이거나 이 화에서 이미 열었으면 겹쳐 부르지 않는다("맨 아래에 머물러도 한 번만").
     */
    fun requestNextChapter() {
        if (!chapter.hasNext) {
            notify(strings.lastChapter)
            return
        }
        if (nextRequested || vm.state.loading) return
        nextRequested = true
        retryAction = vm::openNext
        vm.openNext()
    }

    /**
     * 회차 묶음 저장을 시작한다(지금 화 포함 [count]화).
     * 결과 카드를 닫아 두었으면 다시 열고, 화 수는 재시도에 쓰려고 기억해 둔다.
     */
    fun startBatch(count: Int) {
        lastBatchCount = count
        batchClosed = false
        vm.startBatchDownload(chapter, count)
    }

    fun changeMode(next: ReaderMode) {
        if (next == mode) return
        imageIndex = currentImageIndex
        modeName = next.name
        // 홈 설정의 "기본 읽기 모드"는 건드리지 않고, 이번 실행에서만 이 모드로 이어 간다.
        vm.chooseModeForSession(next)
    }

    fun changeOrder(next: HalfOrder) {
        if (next == order) return
        imageIndex = currentImageIndex
        orderName = next.name
        vm.setSplitOrder(next)
        notify(if (next == HalfOrder.RL) strings.splitRtl else strings.splitLtr)
    }

    fun changeRotation(next: Rotation) {
        rotationDegrees = next.degrees
        vm.setRotation(next.degrees)
        notify(strings.rotated.format(next.degrees))
    }

    // 화 전체 새로고침. 실패한 이미지까지 모두 다시 받고, 회차(이미지 목록)도 다시 읽어 온다.
    fun refreshChapter() {
        refreshNonce++
        retryAction = vm::reload
        vm.reload()
        notify(strings.refreshed)
    }

    // 결과 카드를 닫았으면 화 수 버튼만 남긴다(진행 중에는 닫아도 진행 상태를 보여 준다).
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
            .background(ReaderBackdrop)
    ) {
        // 본문(회전은 여기에만 적용한다)
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val quarter = rotation.isQuarterTurn
            val bodyWidth = if (quarter) maxHeight else maxWidth
            val bodyHeight = if (quarter) maxWidth else maxHeight
            Box(
                modifier = Modifier
                    .size(width = bodyWidth, height = bodyHeight)
                    .align(Alignment.Center)
                    .rotate(rotation.degrees.toFloat())
            ) {
                val webtoonState = listState
                val paged = pagerState
                when {
                    webtoonState != null -> WebtoonReader(
                        chapter = chapter,
                        listState = webtoonState,
                        hideSmallImages = vm.settings.hideSmallImages,
                        refreshNonce = refreshNonce,
                        restored = restored,
                        nextChapterLoading = vm.state.loading,
                        nextChapterLabel = strings.autoNextHint,
                        nextChapterTapLabel = strings.autoNextTap,
                        nextChapterLoadingLabel = strings.autoNextLoading,
                        onNextChapter = ::requestNextChapter,
                        onLastChapter = { notify(strings.lastChapter) },
                        onToggleBars = { barsVisible = !barsVisible },
                        onReportSize = vm::onImageSize
                    )

                    paged != null -> PagedReader(
                        mode = mode,
                        chapter = chapter,
                        halfPages = halfPages,
                        pagerState = paged,
                        hideSmallImages = vm.settings.hideSmallImages,
                        reversed = order == HalfOrder.RL,
                        refreshNonce = refreshNonce,
                        hasNextChapter = chapter.hasNext,
                        nextChapterLoading = vm.state.loading,
                        restored = restored,
                        onNextChapter = ::requestNextChapter,
                        onLastPage = { notify(strings.lastChapter) },
                        onToggleBars = { barsVisible = !barsVisible },
                        onReportSize = vm::onImageSize
                    )
                }
            }
        }

        // 좌·중앙·우 탭 존 안내(페이지 단위 모드에서만 의미가 있다)
        if (mode != ReaderMode.WEBTOON) {
            TapZoneGuide(
                visible = guideVisible,
                reversed = order == HalfOrder.RL,
                strings = strings,
                onDismiss = { guideVisible = false }
            )
        }

        // 페이지를 한 장씩 넘기는 모드에서만 뜨는 좌우 빠른 이동 버튼
        AnimatedVisibility(
            visible = barsVisible && pagerState != null,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(120))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickPageOrb(
                    icon = Icons.Filled.KeyboardArrowLeft,
                    contentDescription = strings.prevPage,
                    enabled = currentPage > 0,
                    onClick = { seekTo(currentPage - 1) }
                )
                QuickPageOrb(
                    icon = Icons.Filled.KeyboardArrowRight,
                    contentDescription = if (currentPage < pageCount - 1) strings.nextPage else strings.nextChapter,
                    enabled = currentPage < pageCount - 1 || chapter.hasNext,
                    onClick = {
                        if (currentPage < pageCount - 1) seekTo(currentPage + 1) else requestNextChapter()
                    }
                )
            }
        }

        // 화를 여는 동안(다음 화 등)의 진행 표시
        AnimatedVisibility(
            visible = vm.state.loading,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 70.dp),
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(150))
        ) {
            Surface(
                shape = CircleShape,
                color = HudScrim,
                border = BorderStroke(1.dp, HudOutline)
            ) {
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

        // 열기에 실패했을 때: 메시지 + 다시 시도
        AnimatedVisibility(
            visible = readerError != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(bottom = if (barsVisible) 186.dp else 20.dp),
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 2 }
        ) {
            ErrorBanner(
                message = readerError.orEmpty(),
                retryLabel = strings.retry,
                closeLabel = strings.close,
                onRetry = {
                    val action = retryAction
                    readerError = null
                    if (action != null) action() else vm.reload()
                },
                onClose = { readerError = null }
            )
        }

        AnimatedVisibility(
            visible = barsVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it }
        ) {
            TopReaderBar(
                title = chapter.title,
                modeBadge = modeShortLabel(mode, strings),
                pageText = pageCounter(currentPage + 1, pageCount),
                isFavorite = isFavorite,
                rotation = rotation,
                refreshLabel = strings.refresh,
                downloadState = downloadState,
                onBack = onBack,
                onRefresh = ::refreshChapter,
                onToggleFavorite = {
                    vm.toggleFavorite(chapter.url, chapter.title) { favorite ->
                        notify(if (favorite) strings.favoriteAdded else strings.favoriteRemoved)
                    }
                },
                onRotate = { changeRotation(rotation.next()) },
                onOpenSettings = { sheetOpen = true },
                onDownload = onDownloadClick
            )
        }

        AnimatedVisibility(
            visible = barsVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it }
        ) {
            BottomReaderBar(
                chapter = chapter,
                page = currentPage,
                pageCount = pageCount,
                nextPrefetched = nextReady,
                batch = {
                    BatchSaveBar(
                        view = batchForBar,
                        counts = batchCounts,
                        onStart = ::startBatch,
                        onCancel = {
                            vm.cancelBatchDownload()
                            notify(strings.downloadCancelled)
                        },
                        onRetry = { startBatch(lastBatchCount) },
                        onDismiss = { batchClosed = true }
                    )
                },
                onSeek = ::seekTo,
                onPrevChapter = {
                    retryAction = vm::openPrev
                    vm.openPrev()
                },
                onNextChapter = {
                    retryAction = vm::openNext
                    requestNextChapter()
                }
            )
        }
    }

    if (deleteDownloadOpen) {
        AlertDialog(
            onDismissRequest = { deleteDownloadOpen = false },
            title = { Text(strings.downloadDeleteTitle) },
            text = { Text(strings.downloadDeleteBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteDownloadOpen = false
                        vm.deleteDownload(chapter.url)
                        notify(strings.downloadRemoved)
                    }
                ) {
                    Text(strings.downloadDeleteConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteDownloadOpen = false }) {
                    Text(strings.close)
                }
            }
        )
    }

    if (sheetOpen) {
        ViewSettingsSheet(
            strings = strings,
            mode = mode,
            order = order,
            rotation = rotation,
            isFinished = isFinished,
            keepScreenOn = vm.settings.keepScreenOn,
            tapZoneGuide = vm.settings.tapZoneGuide,
            hideSmallImages = vm.settings.hideSmallImages,
            onMode = ::changeMode,
            onOrder = ::changeOrder,
            onRotation = ::changeRotation,
            onToggleFinished = {
                vm.setFinished(chapter.url, chapter.title, !isFinished) {
                    notify(if (!isFinished) strings.markedFinished else strings.unmarkedFinished)
                }
            },
            onToggleKeepScreenOn = vm::setKeepScreenOn,
            onToggleTapZoneGuide = { show ->
                vm.setTapZoneGuide(show)
                if (show) guideVisible = true
            },
            onToggleHideSmallImages = vm::setHideSmallImages,
            onDismiss = { sheetOpen = false }
        )
    }
}

// ---------------------------------------------------------------- 창(시스템 바·화면 유지)

/**
 * 읽는 동안의 창 설정.
 * - HUD가 숨으면 상태바·내비게이션 바도 숨겨 몰입 모드로 들어간다(가장자리 스와이프로 잠깐 꺼낼 수 있다).
 * - 화면 꺼짐 방지가 켜져 있으면 읽는 동안 화면이 꺼지지 않는다.
 * - 뷰어를 벗어나면 둘 다 원래대로 돌려놓는다.
 */
@Composable
private fun ReaderWindowEffects(barsVisible: Boolean, keepScreenOn: Boolean) {
    val view = LocalView.current
    val window = remember(view) { view.context.findActivity()?.window }

    DisposableEffect(window) {
        onDispose {
            window?.let {
                WindowCompat.getInsetsController(it, view).show(WindowInsetsCompat.Type.systemBars())
                it.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    DisposableEffect(window, barsVisible) {
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            if (barsVisible) {
                controller.show(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose { }
    }

    DisposableEffect(window, keepScreenOn) {
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (keepScreenOn) window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}

/** Compose의 View 컨텍스트에서 실제 Activity를 찾는다(테마 래퍼로 감싸여 있을 수 있다). */
private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}

// ---------------------------------------------------------------- 상단 HUD

@Composable
private fun TopReaderBar(
    title: String,
    modeBadge: String,
    pageText: String,
    isFavorite: Boolean,
    rotation: Rotation,
    refreshLabel: String,
    downloadState: DownloadState?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRotate: () -> Unit,
    onOpenSettings: () -> Unit,
    onDownload: () -> Unit
) {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color(0xF205050A),
                        Color(0xB305050A),
                        Color.Transparent
                    )
                )
            )
            .statusBarsPadding()
            .padding(horizontal = 6.dp)
            .padding(top = 6.dp, bottom = 14.dp)
    ) {
        // 버튼 간격을 2dp로 좁혀(각 버튼의 44dp 터치 영역은 그대로) 320dp 좁은 화면에서도
        // 제목이 최대한 남도록 한다. 저장 버튼은 아래 줄에 두어 제목 폭을 더 잡아 먹지 않는다.
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundIconButton(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = strings.back,
                onClick = onBack,
                tint = Color.White,
                background = Color.White.copy(alpha = 0.12f)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = title,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 4.dp),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // 화 전체 새로고침: 지금 화의 모든 이미지를 다시 받고, 회차도 저장본을 건너뛰고 새로 읽는다.
            RoundIconButton(
                icon = Icons.Filled.Refresh,
                contentDescription = refreshLabel,
                onClick = onRefresh,
                tint = Color.White,
                background = Color.White.copy(alpha = 0.12f)
            )
            Spacer(Modifier.width(2.dp))
            RoundIconButton(
                icon = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = strings.favorite,
                onClick = onToggleFavorite,
                tint = if (isFavorite) Coral400 else Color.White,
                background = Color.White.copy(alpha = 0.12f)
            )
            Spacer(Modifier.width(2.dp))
            // 회전은 지금 각도를 글자로 보여 준다(새로고침 아이콘과 헷갈리지 않도록).
            RotateDegreeButton(
                rotation = rotation,
                contentDescription = strings.rotation,
                onClick = onRotate
            )
            Spacer(Modifier.width(2.dp))
            RoundIconButton(
                icon = Icons.Filled.Settings,
                contentDescription = strings.viewSettings,
                onClick = onOpenSettings,
                tint = Color.White,
                background = Color.White.copy(alpha = 0.12f)
            )
        }
        // 모드·페이지는 둘째 줄에 두어, 버튼이 많아도 제목과 서로 밀리지 않게 한다.
        // 이 화의 저장(오프라인) 상태는 오른쪽 끝 칩으로 두어 진행률까지 보여 준다.
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HudPill(text = modeBadge, emphasized = true)
            Spacer(Modifier.width(6.dp))
            HudPill(text = pageText)
            Spacer(Modifier.weight(1f))
            DownloadChip(state = downloadState, onClick = onDownload)
        }
    }
}

/**
 * 상단 바의 저장 칩. 상태에 따라 "저장 / 3/20 / 저장됨 / 다시 시도"로 바뀌고,
 * 누르면 받기 시작·취소·지우기 확인·다시 시도로 이어진다.
 */
@Composable
private fun DownloadChip(
    state: DownloadState?,
    onClick: () -> Unit
) {
    val strings = LocalStrings.current
    val model = downloadChipModel(state, strings)
    val container = if (model.active) Coral400.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.14f)
    val contentColor = if (model.active) Color(0xFF1A0B05) else Color.White
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = model.actionLabel, onClick = onClick)
            .padding(horizontal = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(shape = CircleShape, color = container, contentColor = contentColor) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (state) {
                    is DownloadState.Downloading -> CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.5.dp,
                        color = contentColor
                    )

                    is DownloadState.Completed -> Icon(
                        imageVector = Icons.Filled.Check,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )

                    is DownloadState.Failed -> Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )

                    DownloadState.Idle, null -> Icon(
                        imageVector = AppGlyphs.Download,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp)
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = model.label,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * 회전 버튼. 아이콘 대신 지금 각도(0° · 90° · 180° · 270°)를 보여 주어
 * 바로 옆 새로고침(↻) 버튼과 구분되고, 지금 상태도 한눈에 보인다.
 */
@Composable
private fun RotateDegreeButton(
    rotation: Rotation,
    contentDescription: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "${rotation.degrees}°",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1
        )
    }
}

/** HUD 위에 얹는 작은 알약(모드·페이지). 어두운 바탕에서도 읽히도록 흰 계열만 쓴다. */
@Composable
private fun HudPill(text: String, emphasized: Boolean = false) {
    Surface(
        shape = CircleShape,
        color = if (emphasized) Coral400.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.14f),
        contentColor = Color.White
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ---------------------------------------------------------------- 하단 HUD

@Composable
private fun BottomReaderBar(
    chapter: ComicChapter,
    page: Int,
    pageCount: Int,
    nextPrefetched: Boolean,
    batch: @Composable () -> Unit,
    onSeek: (Int) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit
) {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.Transparent,
                        Color(0xB305050A),
                        Color(0xF205050A)
                    )
                )
            )
            .navigationBarsPadding()
            .padding(horizontal = 10.dp)
            .padding(top = 18.dp, bottom = 8.dp)
    ) {
        batch()
        Spacer(Modifier.height(8.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = HudScrim,
            border = BorderStroke(1.dp, HudOutline)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                PageScrubber(page = page, pageCount = pageCount, onSeek = onSeek)
                Spacer(Modifier.height(4.dp))
                // 힌트는 이전화·다음화 사이에 끼우지 않고 자기 줄에 둔다 — 좁은 화면에서 잘리지 않도록.
                Text(
                    text = strings.readerHint,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.42f),
                    maxLines = 2,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChapterStep(
                        label = strings.prevChapter,
                        enabled = chapter.hasPrev,
                        forward = false,
                        onClick = onPrevChapter
                    )
                    ChapterStep(
                        label = strings.nextChapter,
                        enabled = chapter.hasNext,
                        forward = true,
                        prefetched = nextPrefetched,
                        prefetchedLabel = strings.prefetchReady,
                        onClick = onNextChapter
                    )
                }
            }
        }
    }
}

/**
 * 페이지 스크러버. 끌고 있는 동안 현재 페이지 알약이 손가락 위에 떠오른다.
 */
@Composable
private fun PageScrubber(page: Int, pageCount: Int, onSeek: (Int) -> Unit) {
    val safeCount = pageCount.coerceAtLeast(1)
    val safePage = page.coerceIn(0, safeCount - 1)
    val interaction = remember { MutableInteractionSource() }
    val dragging by interaction.collectIsDraggedAsState()
    val fraction = if (safeCount > 1) safePage.toFloat() / (safeCount - 1).toFloat() else 0f

    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val pillWidth = 80.dp
            val maxShift = (maxWidth - pillWidth).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
            ) {
                SeekBubble(
                    visible = dragging && safeCount > 1,
                    offsetX = maxShift * fraction,
                    text = pageCounter(safePage + 1, safeCount),
                    width = pillWidth
                )
            }
        }
        if (safeCount > 1) {
            Slider(
                value = safePage.toFloat(),
                onValueChange = { value -> onSeek(value.roundToInt()) },
                valueRange = 0f..(safeCount - 1).toFloat(),
                interactionSource = interaction,
                modifier = Modifier.fillMaxWidth(),
                colors = SliderDefaults.colors(
                    thumbColor = Coral400,
                    activeTrackColor = Coral400,
                    inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                )
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "1",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.4f)
                )
                Text(
                    text = pageCounter(safePage + 1, safeCount),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.7f),
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = safeCount.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.4f)
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = pageCounter(safePage + 1, safeCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.7f),
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

/**
 * 페이지 스크러버를 끄는 동안 손가락 위치에 뜨는 페이지 알약.
 * (Column/Row 안쪽 깊이 들어가 있어도 되도록 별도 composable로 뺐다.)
 */
@Composable
private fun SeekBubble(visible: Boolean, offsetX: Dp, text: String, width: Dp) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.offset(x = offsetX),
        enter = fadeIn(tween(100)) + scaleIn(tween(140), initialScale = 0.85f),
        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.9f)
    ) {
        Surface(
            modifier = Modifier.width(width),
            shape = CircleShape,
            color = Coral400,
            contentColor = Color(0xFF1A0B05)
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(vertical = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1
            )
        }
    }
}

/** 이전화/다음화 버튼. 다음 화를 미리 받아 뒀으면 ⚡ 배지를 붙인다. */
@Composable
private fun ChapterStep(
    label: String,
    enabled: Boolean,
    forward: Boolean,
    onClick: () -> Unit,
    prefetched: Boolean = false,
    prefetchedLabel: String = ""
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
        if (forward && prefetched) {
            Spacer(Modifier.width(5.dp))
            Text(
                text = "\u26A1",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.85f),
                modifier = Modifier.semantics { contentDescription = prefetchedLabel }
            )
        }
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

/** ⚡ 배지에 화면 읽기용 설명을 붙인다. */

// ---------------------------------------------------------------- 탭 존 안내

/**
 * 좌·중앙·우 탭 존 안내. 화면을 한 번 탭하면(또는 잠시 뒤) 스스로 사라진다.
 * 일본 만화(우→좌)로 읽는 중이면 좌우 화살표 방향을 바꿔 보여 준다.
 */
@Composable
private fun TapZoneGuide(
    visible: Boolean,
    reversed: Boolean,
    strings: UiStrings,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)),
        exit = fadeOut(tween(200))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.45f))
                .pointerInput(Unit) {
                    detectTapGestures { onDismiss() }
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 90.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ZonePanel(
                    label = if (reversed) strings.tapZoneNext else strings.tapZonePrev,
                    arrowRight = reversed,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                ZonePanel(
                    label = strings.tapZoneCenter,
                    arrowRight = null,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(10.dp))
                ZonePanel(
                    label = if (reversed) strings.tapZonePrev else strings.tapZoneNext,
                    arrowRight = !reversed,
                    modifier = Modifier.weight(1f)
                )
            }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                shape = RoundedCornerShape(22.dp),
                color = HudScrim,
                border = BorderStroke(1.dp, HudOutline)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = strings.tapGuideTitle,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = strings.tapGuideBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.75f)
                    )
                    Spacer(Modifier.height(10.dp))
                    Box(
                        modifier = Modifier
                            .align(Alignment.End)
                            .heightIn(min = 44.dp)
                            .clip(CircleShape)
                            .background(Coral400)
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = strings.tapGuideGotIt,
                            style = MaterialTheme.typography.labelLarge,
                            color = Color(0xFF1A0B05),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZonePanel(
    label: String,
    arrowRight: Boolean?,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(vertical = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = Color.White,
            maxLines = 2,
            textAlign = TextAlign.Center
        )
        if (arrowRight != null) {
            Spacer(Modifier.height(4.dp))
            Icon(
                imageVector = if (arrowRight) {
                    Icons.Filled.KeyboardArrowRight
                } else {
                    Icons.Filled.KeyboardArrowLeft
                },
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

// ---------------------------------------------------------------- 실패 알림

@Composable
private fun ErrorBanner(
    message: String,
    retryLabel: String,
    closeLabel: String,
    onRetry: () -> Unit,
    onClose: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = Color(0xF21A1012),
        border = BorderStroke(1.dp, Color(0x33FFB4AB))
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = Color(0xFFFFB4AB),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = retryLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = closeLabel,
                    tint = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 회차 묶음 저장 바

/**
 * 뷰어 하단의 회차 묶음 저장 줄.
 *
 * - 아무 것도 받지 않을 때: "5화 저장"·"10화 저장" 버튼 두 개
 * - 받는 중: "준비 중" 또는 "3/5화 · 원피스 12화" + 진행률 + 취소
 * - 끝났을 때: "5화 중 3화 저장 · 2화 실패" + 실패 목록 + 다시 받기·닫기
 *
 * 진행 상태는 메모리에만 있다는 짧은 안내를 함께 둔다.
 */
@Composable
private fun BatchSaveBar(
    view: BatchSaveView,
    counts: BatchSaveCounts,
    onStart: (Int) -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    val strings = LocalStrings.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = HudScrim,
        border = BorderStroke(1.dp, HudOutline)
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
            when {
                view.running -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = view.progressText,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        BatchTextButton(label = strings.downloadCancel, onClick = onCancel)
                    }
                    Spacer(Modifier.height(6.dp))
                    val percent = view.percent
                    if (percent == null) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = Coral400,
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { percent.coerceIn(0, 100) / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(CircleShape),
                            color = Coral400,
                            trackColor = Color.White.copy(alpha = 0.18f)
                        )
                    }
                    view.stoppedReason?.let { reason ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = strings.batchStopped.format(reason),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFB4AB),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = view.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.42f),
                        maxLines = 2
                    )
                }

                view.resultText != null -> {
                    Text(
                        text = view.resultText,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    view.stoppedReason?.let { reason ->
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = strings.batchStopped.format(reason),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFFFB4AB),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (view.failedTitles.isNotEmpty()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = "${strings.batchFailedTitle}: ${view.failedTitles.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.65f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (view.showRetry) {
                            BatchTextButton(label = strings.batchRetryFailed, onClick = onRetry)
                            Spacer(Modifier.width(4.dp))
                        }
                        if (view.showDismiss) {
                            BatchTextButton(label = strings.batchDismiss, onClick = onDismiss)
                        }
                    }
                }

                else -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BatchCountChip(label = counts.five, onClick = { onStart(5) })
                        Spacer(Modifier.width(6.dp))
                        BatchCountChip(label = counts.ten, onClick = { onStart(10) })
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = view.note,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.42f),
                        maxLines = 2
                    )
                }
            }
        }
    }
}

/** 묶음 저장 바의 화 수 버튼(5화 저장·10화 저장). */
@Composable
private fun BatchCountChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .clip(CircleShape)
            .background(Coral400.copy(alpha = 0.92f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFF1A0B05),
            maxLines = 1
        )
    }
}

/** 묶음 저장 바의 글자 버튼(취소·다시 받기·닫기). 터치 높이는 40dp 이상으로 둔다. */
@Composable
private fun BatchTextButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/** 본문 위에 떠 있는 작은 원형 페이지 이동 버튼. */
@Composable
private fun QuickPageOrb(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = if (enabled) 0.32f else 0.12f))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White.copy(alpha = if (enabled) 0.85f else 0.3f),
            modifier = Modifier.size(24.dp)
        )
    }
}
