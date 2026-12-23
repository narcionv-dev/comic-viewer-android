package com.kkabi.comicviewer.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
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
import androidx.compose.foundation.gestures.scrollBy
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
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
import com.kkabi.comicviewer.core.dig.DigQueueSnapshot
import com.kkabi.comicviewer.core.translation.TranslationMode
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.components.AppGlyphs
import com.kkabi.comicviewer.ui.components.BatchSaveCard
import com.kkabi.comicviewer.ui.components.NeedsBrowserCard
import com.kkabi.comicviewer.ui.components.RoundIconButton
import com.kkabi.comicviewer.ui.components.ViewerErrorCard
import com.kkabi.comicviewer.ui.components.rememberDownloadNotificationPermission
import com.kkabi.comicviewer.ui.displayText
import com.kkabi.comicviewer.ui.dig.DigQueueActions
import com.kkabi.comicviewer.ui.dig.DigQueueBadge
import com.kkabi.comicviewer.ui.dig.DigQueueSheet
import com.kkabi.comicviewer.ui.error.ErrorUi
import com.kkabi.comicviewer.ui.error.ErrorUiModel
import com.kkabi.comicviewer.ui.home.modeShortLabel
import com.kkabi.comicviewer.ui.i18n.DigUiStrings
import com.kkabi.comicviewer.ui.i18n.ErrorUiStrings
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.ReaderUiStrings
import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.i18n.pageCounter
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.theme.HudScrim
import com.kkabi.comicviewer.ui.translation.TranslationModePill
import com.kkabi.comicviewer.ui.translation.TranslationRenderSpec
import com.kkabi.comicviewer.ui.translation.TranslationSession
import com.kkabi.comicviewer.ui.translation.TranslationStatusBadge
import com.kkabi.comicviewer.ui.translation.TranslationUiModels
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
 * - 화면 방향(자동·세로 고정·가로 고정)은 액티비티에 그대로 반영된다. 위 HUD의 방향 알약을 누르면
 *   지금 화면 방향으로 붙잡거나(자동 → 고정) 다시 자동으로 풀고, 뷰어를 닫으면 자동으로 돌아간다.
 * - 첫 진입(또는 설정이 켜져 있을 때)에는 좌·중앙·우 탭 존 안내를 잠깐 보여 준다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    vm: ReaderViewModel,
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

    // P2-4 리더 이미지 프리로더(현재 화 전용). 화면([ChapterImage])과 같은 Coil 로더를 쓰고,
    // applicationContext만 보관한다. 화면 이탈·백그라운드(ON_STOP)에서 모두 취소한다.
    val appContext = LocalContext.current.applicationContext
    val readerPreloader = remember(appContext) { ReaderImagePreloader(appContext) }
    // 일본어 만화 OCR·번역 세션(현재 페이지 우선·이전 작업 취소·캐시·모델 관리).
    // applicationContext만 들고 있으며 화면을 떠날 때 코루틴·엔진을 정리한다.
    val translationSession = remember(appContext) { TranslationSession(appContext) }
    DisposableEffect(translationSession) {
        onDispose { translationSession.dispose() }
    }

    // 읽기 모드·반반 방향·회전은 **화(회차)가 아니라 사용자 설정**이다. 그래서 chapter.url을 키로 잡지 않는다.
    // (키를 잡으면 다음 화로 넘어갈 때마다 기본값으로 되돌아간다.)
    // 화면에서 고른 값이 있으면 그것을, 없으면 저장된 설정(마지막 모드·방향·회전)을 그대로 쓴다.
    var modeName by rememberSaveable { mutableStateOf<String?>(null) }
    val mode = modeName
        ?.let { name -> ReaderMode.entries.firstOrNull { it.name == name } }
        ?: ReaderModePreference.resolve(vm.sessionMode, vm.settings.lastMode, vm.settings.defaultMode)
    var orderName by rememberSaveable { mutableStateOf<String?>(null) }
    val order = orderName
        ?.let { name -> HalfOrder.entries.firstOrNull { it.name == name } }
        ?: vm.settings.splitOrder

    // 회전도 같은 이유로 화 키를 쓰지 않는다. 저장된 각도가 늦게 도착해도 화면이 바로 따라간다.
    var rotationDegrees by rememberSaveable { mutableStateOf<Int?>(null) }
    val rotation = Rotation.ofDegrees(rotationDegrees ?: vm.settings.rotation)

    // P2-1 리더 UX: 자동 스크롤 켜짐 상태는 회차마다 꺼진 상태로 시작한다(다음 화에서 저절로 내려가지 않게).
    // 속도·터치 영역·야간 색온도는 사용자 설정이라 저장본(vm)에서 읽는다.
    var autoScrollOn by remember(chapter.url) { mutableStateOf(ReaderUxModel.autoScrollOnChapterChange()) }
    // 세로 웹툰 확대(핀치 줌) 상태. 확대 중에는 자동 스크롤을 멈춘다(WebtoonReader가 알려 준다).
    var webtoonZoomed by remember(chapter.url) { mutableStateOf(false) }
    // 앱이 앞에 있는지(ON_STOP이면 자동 스크롤 루프를 즉시 멈춘다).
    var appForeground by remember { mutableStateOf(true) }

    var barsVisible by remember { mutableStateOf(true) }
    var imageIndex by rememberSaveable(chapter.url) { mutableIntStateOf(0) }
    var restored by remember(chapter.url) { mutableStateOf(false) }
    // 복원이 끝난 직후의 페이지 번호. 이 번호에서 벗어나면 사용자가 직접 넘긴 것으로 본다.
    var restoredIndex by remember(chapter.url) { mutableIntStateOf(-1) }
    // 이 화에 들어온 뒤 사용자가 실제로 스크롤·탭·드래그했는지. 복원 직후 손대기 전에
    // "다 봤다"로 표시돼 저장본이 곧바로 지워지는 일을 막는다([ChapterViewGuard]).
    var userInteracted by remember(chapter.url) { mutableStateOf(false) }
    var sheetOpen by remember { mutableStateOf(false) }
    var digSheetOpen by remember { mutableStateOf(false) }
    var guideVisible by rememberSaveable(chapter.url) { mutableStateOf(vm.settings.tapZoneGuide) }
    var readerError by remember { mutableStateOf<ErrorUiModel?>(null) }
    var readerErrorDetail by remember { mutableStateOf<String?>(null) }
    var retryAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    // 다음 화를 여는 중인지(자동 넘김·탭이 겹쳐 부르지 않도록 화당 한 번만 연다).
    var nextRequested by remember(chapter.url) { mutableStateOf(false) }

    // 화 전체 새로고침 값. 올리면 실패한 이미지까지 모든 이미지가 다시 요청된다.
    var refreshNonce by rememberSaveable(chapter.url) { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()

    /** 저장을 시작할 때 알림 권한(Android 13+)이 없으면 그 자리에서 한 번 물어본다. */
    val requestNotificationPermission = rememberDownloadNotificationPermission()

    /**
     * 마지막 페이지까지 왔고 사용자가 실제로 손을 댔을 때만 "다 봤다"로 남긴다.
     * 저장본을 다시 열어 복원 위치가 이미 마지막 페이지여도, 스크롤·탭·드래그 전에는 찍지 않는다.
     */
    val markViewedIfDue: (Int) -> Unit = { index ->
        val atEnd = index >= chapter.pageCount - 1
        if (ChapterViewGuard.shouldNoteViewed(restored, atEnd, userInteracted)) {
            vm.noteChapterViewed(chapter.url)
            if (!chapter.hasNext) vm.markFinishedIfNeeded(chapter.url, chapter.title)
        }
    }

    // 화를 열면 저장해 둔 자리로 돌아간다.
    LaunchedEffect(chapter.url) {
        val saved = vm.loadPosition(chapter.url)
        if (saved != null) {
            imageIndex = saved.index.coerceIn(0, (chapter.pageCount - 1).coerceAtLeast(0))
        }
        restoredIndex = imageIndex
        restored = true
        readerError = null
        readerErrorDetail = null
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

    // P2-1 자동 스크롤: 웹툰 모드에서만, 화면이 살아 있고 앱이 앞에 있을 때만 돈다.
    // 루프는 이 LaunchedEffect 안에서만 돌고, 화면을 나가거나(컴포지션 해제) · 백그라운드(ON_STOP) ·
    // 확대 · 설정 시트 열림 · 화면 탭 일시정지로 조건이 꺼지면 즉시 취소된다(백그라운드 루프·RAM 누수 없음).
    val autoScrollDensity = LocalDensity.current.density
    val autoScrollRunning = ReaderUxModel.shouldAutoScroll(
        enabled = autoScrollOn,
        webtoonMode = mode == ReaderMode.WEBTOON,
        restored = restored,
        zoomed = webtoonZoomed,
        foreground = appForeground,
        loading = vm.state.loading,
        hudOpen = sheetOpen || digSheetOpen
    )
    val autoScrollListState = listState
    LaunchedEffect(chapter.url, autoScrollRunning, vm.autoScrollSpeed, autoScrollListState) {
        if (!autoScrollRunning) return@LaunchedEffect
        val state = autoScrollListState ?: return@LaunchedEffect
        var lastFrame = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val elapsedMs = ((now - lastFrame) / 1_000_000L)
                .coerceIn(0L, ReaderUxModel.AUTO_SCROLL_MAX_FRAME_MS)
            lastFrame = now
            val delta = ReaderUxModel.autoScrollDeltaPx(vm.autoScrollSpeed, autoScrollDensity, elapsedMs)
            if (delta <= 0f) continue
            val consumed = state.scrollBy(delta)
            if (!state.canScrollForward && consumed < delta) {
                // 맨 아래에 닿으면 자동 스크롤을 멈춘다(다음 화 넘김은 기존 자동 넘김 규칙에 맡긴다).
                autoScrollOn = false
                notify(ReaderUiStrings.autoScrollAtEnd)
                break
            }
        }
    }

    val currentPage = pagerState?.currentPage ?: imageIndex
    val currentImageIndex =
        if (pagerState != null) PageMapping.imageOf(mode, currentPage, halfPages) else imageIndex

    // ---- 일본어 번역 ----
    // 설정은 세션의 Compose 상태라 설정 시트에서 바꾸면 여기까지 바로 반영된다.
    val translationSettings = translationSession.settings
    val translationPageUi = translationSession.pageUi
    val translationModelStatus = translationSession.modelStatus
    val translationModelBusy = translationSession.modelBusy
    val translationSpec = remember(translationPageUi, translationSettings) {
        TranslationRenderSpec.from(translationPageUi, translationSettings)
    }
    // 지금 보고 있는 장에만 번역을 그린다(웹툰 모드 여러 장 중 현재 장 우선).
    val translationFor: (Int) -> TranslationRenderSpec? = { index ->
        if (index == currentImageIndex) translationSpec else null
    }
    // 현재 페이지·설정이 바뀌면 이전 작업을 취소하고 새로 번역한다(백그라운드·복원 전에는 쉰다).
    LaunchedEffect(
        chapter.url,
        currentImageIndex,
        translationSettings,
        translationSession.modelNonce,
        restored,
        appForeground
    ) {
        val image = chapter.images.getOrNull(currentImageIndex)
        if (
            image == null ||
            !translationSettings.enabled ||
            translationSettings.mode == TranslationMode.ORIGINAL ||
            !restored ||
            !appForeground
        ) {
            translationSession.clear()
        } else {
            translationSession.requestPage(chapter.url, currentImageIndex, image, translationSettings)
        }
    }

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
                // 복원 위치에서 벗어나 페이지가 바뀌었다면 사용자가 직접 넘긴 것이다.
                if (restoredIndex >= 0 && index != restoredIndex) userInteracted = true
                // 마지막 페이지까지 봤다 — 저장본이면 이 화를 벗어날 때 정리할 수 있게 표시한다.
                // 다만 사용자가 손대기 전(복원 직후)에는 표시하지 않는다.
                markViewedIfDue(index)
            }
    }

    // 이미 마지막 페이지에 있는 상태에서 탭·스크롤하면(페이지 번호가 그대로여도) 한 번 표시한다.
    LaunchedEffect(chapter.url, restored, userInteracted) {
        if (restored && userInteracted) markViewedIfDue(currentImageIndex)
    }

    // 이전화/다음화를 여는 데 실패하면 화면 위 배너 하나로 알린다(같은 문장을 스낵바로 또 띄우지 않는다).
    // 실패했을 때는 다음 화 요청 표시를 풀어, 푸터·탭으로 다시 시도할 수 있게 한다.
    // P0-2: 오류 분류(errorInfo)로 원인별 안내·재시도·브라우저 열기·진단 요약을 고른다.
    LaunchedEffect(vm.state.error, chapter.url) {
        val error = vm.state.error ?: return@LaunchedEffect
        nextRequested = false
        val message = error.displayText(strings)
        val info = vm.state.errorInfo ?: ErrorUi.viewerErrorOfMessage(message, vm.state.urlInput)
        readerErrorDetail = message
        readerError = ErrorUi.model(
            error = info,
            browserUrl = vm.state.urlInput,
            allowBrowserFallback = true
        )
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

    // 저장이 브라우저 확인(차단) 때문에 막혔는지. 코어가 남긴 issues를 그대로 보고 안내 카드를 띄운다.
    // 지금 화의 문제를 먼저 보여 주고, 없으면 다른 화의 차단 안내를 하나 보여 준다(사용자는 알아야 한다).
    val downloadIssues by vm.downloadIssues.collectAsState()
    val browserHint = needsBrowserHint(downloadIssues, chapter.url)
    // 안내를 닫으면 같은 문제(token)로는 다시 띄우지 않는다. 새 문제가 생기면 토큰이 달라 다시 보인다.
    var dismissedHint by remember(chapter.url) { mutableStateOf<String?>(null) }
    val shownHint = browserHint?.takeIf { it.token != dismissedHint }

    // 회차 묶음 저장(5·10·20·50·100화) 진행 상황. 코어가 마지막 결과를 들고 있어 끝난 뒤에도 보여 줄 수 있다.
    val batchProgress by vm.batchProgress.collectAsState()
    val batchView = batchSaveView(batchProgress, strings)
    val batchCounts = batchSaveCounts(strings)
    // 결과 카드의 닫힘은 화가 아니라 "그 묶음"에 붙인다. chapter.url로 키를 잡으면 다음 화로 넘어갈 때
    // 닫힘이 풀려 직전 묶음의 결과 카드가 다시 떠 버린다. 새 묶음이 시작될 때만 아래 효과가 다시 연다.
    var batchClosed by remember { mutableStateOf(false) }
    var lastBatchCount by remember { mutableIntStateOf(5) }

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
                // P0-2: 이미지 저장 실패에도 권장 대기 시간 같은 원인 안내를 덧붙인다.
                val issue = vm.downloadIssues.value[chapter.url]
                notify(ErrorUi.downloadFailureMessage(issue, current.message))
            }

            DownloadState.Idle, null -> saving = false
        }
    }

    val onDownloadClick: () -> Unit = {
        when (downloadChipModel(downloadState, strings).action) {
            DownloadChipAction.DOWNLOAD, DownloadChipAction.RETRY -> {
                requestNotificationPermission()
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

    // P1 영속 다운로드 큐 — 상단 바 배지를 누르면 시트를 연다. 지금 화는 보기 설정에서 큐에 넣을 수 있다.
    val digSnapshot by vm.digSnapshot.collectAsState()
    val digActions = DigQueueActions(
        onPause = vm::pauseDigQueue,
        onResume = { vm.resumeDigQueue() },
        onSetConcurrency = vm::setDigChapterConcurrency,
        onCancel = vm::cancelDigItem,
        onRetry = { url -> vm.retryDigItem(url) },
        onRetryMissing = { url -> vm.retryMissingDigItem(url) },
        onRemove = vm::removeDigItem,
        onOpenBrowser = { chapterUrl, browserUrl ->
            digSheetOpen = false
            vm.requestBrowserForDigQueue(chapterUrl, browserUrl)
            onOpenInBrowser(browserUrl)
        },
        onCopyDiagnostics = { text ->
            clipboard.setText(AnnotatedString(text))
            notify(ErrorUiStrings.copied)
        }
    )
    // 오프라인 저장본(로컬 파일 이미지)을 읽다 디코딩에 실패하면 손상 장 복구를 큐에 알린다.
    val offlineChapter = remember(chapter.url, chapter.images) {
        chapter.images.any { it.url.startsWith("file:") }
    }

    // 앱이 백그라운드로 가면(ON_STOP) 미리 받아 둔 임시 캐시를 비우고,
    // 다시 돌아오면(ON_START) 지금 화 기준으로 다음 화 미리 받기를 다시 시작한다.
    // 이웃 화로 넘어가는 것만으로는 화면이 그대로라 여기가 불리지 않으므로,
    // 2화 이내 이동은 캐시를 그대로 쓰고 진짜로 앱을 벗어날 때만 정리된다.
    val cacheCleared = remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        cacheCleared.value = true
        appForeground = false
        // 리더 프리로드를 먼저 멈춘 뒤 캐시를 비운다(진행 중 요청이 쓰는 중에 지우지 않도록).
        readerPreloader.cancelAll()
        // 번역 작업도 바로 멈춘다(화면이 없을 때 리소스를 쓰지 않도록).
        translationSession.onBackground()
        vm.clearTempCache()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        appForeground = true
        if (cacheCleared.value) {
            cacheCleared.value = false
            vm.prefetchNext(chapter.nextUrl)
        }
    }
    // 뷰어를 떠나 홈으로 돌아갈 때도 임시 캐시를 비운다(저장해 둔 화는 그대로 남는다).
    DisposableEffect(Unit) {
        onDispose { vm.clearTempCache() }
    }
    // 화면이 사라지면 이 화면이 만든 리더 프리로드 요청과 대기열을 모두 정리한다.
    DisposableEffect(readerPreloader) {
        onDispose { readerPreloader.dispose() }
    }

    ReaderWindowEffects(barsVisible = barsVisible, keepScreenOn = vm.settings.keepScreenOn)
    // 화면 방향 고정을 액티비티에 반영한다(뷰어를 벗어나면 자동으로 복구).
    ScreenOrientationEffect(vm.screenOrientation)

    // 빠른 버튼이 "지금 화면 방향으로 잠그기"를 하려면 현재 화면 모양을 알아야 한다.
    // 회전하면 구성이 바뀌어 다시 컴포지션되므로, 여기서 읽은 값은 늘 지금 화면을 가리킨다.
    val landscapeNow =
        LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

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
        requestNotificationPermission()
        vm.startBatchDownload(chapter, count)
    }

    fun changeMode(next: ReaderMode) {
        if (next == mode) return
        imageIndex = currentImageIndex
        modeName = next.name
        // 자동 스크롤은 세로 웹툰 전용이다 — 다른 모드로 바꾸면 꺼 둔다.
        if (next != ReaderMode.WEBTOON) autoScrollOn = false
        // 홈 설정의 "기본 읽기 모드"는 건드리지 않고, 마지막으로 쓴 모드만 저장한다.
        // 다음 화·새 화·앱 재실행에서도 같은 모드로 이어진다.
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

    /** 화면 방향을 바꾼다. 고른 즉시 액티비티 방향이 바뀌고(또는 고정되고) 기기에 저장된다. */
    fun changeOrientation(next: ScreenOrientation) {
        vm.chooseScreenOrientation(next)
        notify(strings.orientationChanged.format(orientationLabel(next, strings)))
    }

    /**
     * 위 HUD의 방향 알약. 고정 상태면 자동으로 풀고, 자동이면 **지금 화면 방향**으로 붙잡는다
     * (누워서 한 손으로 읽다가 한 번에 잠그는 흐름). 가로·세로를 직접 고르는 것은 설정 시트에서 한다.
     */
    fun toggleOrientationQuick() {
        changeOrientation(vm.screenOrientation.quickToggle(landscapeNow))
    }

    /** 자동 스크롤을 켜거나 끈다(설정 시트 토글). 켜짐은 세로 웹툰 모드에서만 유효하다. */
    fun setAutoScroll(on: Boolean) {
        if (!on) {
            if (autoScrollOn) {
                autoScrollOn = false
                notify(ReaderUiStrings.autoScrollPaused)
            }
            return
        }
        if (mode != ReaderMode.WEBTOON) {
            notify(ReaderUiStrings.autoScrollWebtoonOnly)
            return
        }
        autoScrollOn = true
        notify(ReaderUiStrings.autoScrollStarted)
    }

    /** HUD 알약의 자동 스크롤 빠른 토글. */
    fun toggleAutoScroll() {
        setAutoScroll(!autoScrollOn)
    }

    /** 세로 웹툰 화면 탭: 자동 스크롤 중이면 멈추고 바를 보여 준다. 그렇지 않으면 바를 토글한다. */
    fun onWebtoonTap() {
        if (autoScrollOn) {
            autoScrollOn = false
            barsVisible = true
            notify(ReaderUiStrings.autoScrollPaused)
        } else {
            barsVisible = !barsVisible
        }
    }

    /** 터치 영역 프리셋을 바꾼다. 기본값은 기존 좌·중앙·우 동작 그대로다. */
    fun changeTapZonePreset(next: TapZonePreset) {
        if (next == vm.tapZonePreset) return
        vm.chooseTapZonePreset(next)
        notify(ReaderUiStrings.tapZoneChangedFormat.format(ReaderUiStrings.tapZoneLabel(next)))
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
                        sharpening = vm.sharpeningLevel,
                        restored = restored,
                        nextChapterLoading = vm.state.loading,
                        nextChapterLabel = strings.autoNextHint,
                        nextChapterTapLabel = strings.autoNextTap,
                        nextChapterLoadingLabel = strings.autoNextLoading,
                        preloader = readerPreloader,
                        preloadActive = appForeground && restored,
                        onZoomChange = { webtoonZoomed = it },
                        onNextChapter = ::requestNextChapter,
                        onLastChapter = { notify(strings.lastChapter) },
                        onToggleBars = ::onWebtoonTap,
                        onReportSize = vm::onImageSize,
                        onImageDecodeFailure = if (offlineChapter) {
                            { index -> vm.reportDigImageDecodeFailure(chapter.url, index) }
                        } else null,
                        onUserInteract = { userInteracted = true },
                        translationFor = translationFor
                    )

                    paged != null -> PagedReader(
                        mode = mode,
                        chapter = chapter,
                        halfPages = halfPages,
                        pagerState = paged,
                        hideSmallImages = vm.settings.hideSmallImages,
                        reversed = order == HalfOrder.RL,
                        refreshNonce = refreshNonce,
                        sharpening = vm.sharpeningLevel,
                        hasNextChapter = chapter.hasNext,
                        nextChapterLoading = vm.state.loading,
                        restored = restored,
                        tapZonePreset = vm.tapZonePreset,
                        preloader = readerPreloader,
                        preloadActive = appForeground && restored,
                        onNextChapter = ::requestNextChapter,
                        onLastPage = { notify(strings.lastChapter) },
                        onToggleBars = { barsVisible = !barsVisible },
                        onReportSize = vm::onImageSize,
                        onImageDecodeFailure = if (offlineChapter) {
                            { index -> vm.reportDigImageDecodeFailure(chapter.url, index) }
                        } else null,
                        onUserInteract = { userInteracted = true },
                        translationFor = translationFor
                    )
                }
            }
        }

        // 야간 색온도: 0%면 아무것도 그리지 않는다(원본 그대로). > 0%일 때만 따뜻한 색조를 덧입히고,
        // 터치 입력을 받지 않아 스크롤·탭·핀치에 간섭하지 않는다.
        NightWarmOverlay(percent = vm.nightWarmth)

        // 좌·중앙·우 탭 존 안내(페이지 단위 모드에서만 의미가 있다)
        if (mode != ReaderMode.WEBTOON) {
            TapZoneGuide(
                visible = guideVisible,
                preset = vm.tapZonePreset,
                reversed = AutoNextChapter.tapReversed(mode, order == HalfOrder.RL),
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

        // 일본어 번역 진행 상태 배지(작은 비차단 알약). 모델 미설치일 때만 눌러서 내려받는다.
        if (translationSettings.enabled) {
            val translationStatus = translationPageUi.status
            val badgeVisible = TranslationUiModels.badgeText(translationStatus, translationModelBusy) != null
            AnimatedVisibility(
                visible = badgeVisible,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 116.dp),
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150))
            ) {
                TranslationStatusBadge(
                    status = translationStatus,
                    downloadingModel = translationModelBusy,
                    onClick = { translationSession.downloadModel(notify) }
                )
            }
        }

        // 열기에 실패했을 때: 원인별 안내 + 재시도·브라우저 열기·진단 요약 복사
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
            val model = readerError
            if (model != null) {
                ViewerErrorCard(
                    model = model,
                    detail = readerErrorDetail,
                    dark = true,
                    onRetry = {
                        val action = retryAction
                        readerError = null
                        readerErrorDetail = null
                        if (action != null) action() else vm.reload()
                    },
                    onOpenBrowser = { url ->
                        readerError = null
                        readerErrorDetail = null
                        // 이 화를 다시 저장할 대상으로 기억하지 않고(로딩 실패), 홈의 브라우저 창으로만 연다.
                        vm.requestBrowserForDownload(chapter = null, url = url)
                        onOpenInBrowser(url)
                    },
                    onCopyDiagnostics = { text ->
                        clipboard.setText(AnnotatedString(text))
                        notify(ErrorUiStrings.copied)
                    },
                    onClose = {
                        readerError = null
                        readerErrorDetail = null
                    }
                )
            }
        }

        // 저장이 차단 페이지에 막혔을 때: 브라우저로 열어 직접 통과하고, 돌아와 이어서 저장한다.
        // (캡차를 자동으로 풀지 않는다. 사용자가 브라우저에서 통과한 세션만 다시 쓴다.)
        AnimatedVisibility(
            visible = shownHint != null,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 14.dp)
                .padding(bottom = if (barsVisible) 186.dp else 20.dp),
            enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { it / 2 },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(160)) { it / 2 }
        ) {
            val hint = shownHint
            if (hint != null) {
                NeedsBrowserCard(
                    hint = hint,
                    onOpenBrowser = {
                        dismissedHint = hint.token
                        notify(strings.needsBrowserOpened)
                        // 홈이 이 주소를 큰 브라우저 창으로 연다. 차단된 화가 지금 화일 때만
                        // 돌아온 뒤 다시 저장할 대상으로 기억한다(다른 화면 그 화를 열어 저장해야 한다).
                        vm.requestBrowserForDownload(
                            chapter = if (hint.canRetryHere) chapter else null,
                            url = hint.openUrl
                        )
                        onOpenInBrowser(hint.openUrl)
                    },
                    onRetry = {
                        dismissedHint = hint.token
                        requestNotificationPermission()
                        vm.retryDownload(chapter)
                        notify(strings.downloadStarted)
                    },
                    diagnostics = hint.viewerError?.let { ErrorUi.diagnostics(it) },
                    onCopyDiagnostics = { text ->
                        clipboard.setText(AnnotatedString(text))
                        notify(ErrorUiStrings.copied)
                    },
                    onDismiss = { dismissedHint = hint.token }
                )
            }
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
                orientation = vm.screenOrientation,
                autoScrollVisible = mode == ReaderMode.WEBTOON,
                autoScrollOn = autoScrollOn,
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
                onToggleOrientation = ::toggleOrientationQuick,
                onToggleAutoScroll = ::toggleAutoScroll,
                onOpenSettings = { sheetOpen = true },
                onDownload = onDownloadClick,
                digSnapshot = digSnapshot,
                onOpenDigQueue = { digSheetOpen = true },
                translationVisible = translationSettings.enabled,
                translationMode = translationSettings.effectiveMode(),
                onCycleTranslationMode = { translationSession.cycleMode() }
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
                    BatchSaveCard(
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
            orientation = vm.screenOrientation,
            isFinished = isFinished,
            keepScreenOn = vm.settings.keepScreenOn,
            tapZoneGuide = vm.settings.tapZoneGuide,
            hideSmallImages = vm.settings.hideSmallImages,
            sharpening = vm.sharpeningLevel,
            autoScroll = autoScrollOn,
            autoScrollSpeed = vm.autoScrollSpeed,
            tapZonePreset = vm.tapZonePreset,
            nightWarmth = vm.nightWarmth,
            onMode = ::changeMode,
            onOrder = ::changeOrder,
            onRotation = ::changeRotation,
            onOrientation = ::changeOrientation,
            onToggleAutoScroll = ::setAutoScroll,
            onAutoScrollSpeed = vm::chooseAutoScrollSpeed,
            onTapZonePreset = ::changeTapZonePreset,
            onNightWarmth = vm::chooseNightWarmth,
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
            onSharpening = vm::chooseSharpeningLevel,
            digSnapshot = digSnapshot,
            onAddToDigQueue = {
                vm.enqueueDigChapter(chapter)
                notify(DigUiStrings.addedToQueue)
            },
            onOpenDigQueue = {
                sheetOpen = false
                digSheetOpen = true
            },
            translationSettings = translationSettings,
            translationModel = translationModelStatus,
            translationModelBusy = translationModelBusy,
            onTranslationChange = { next -> translationSession.updateSettings { next } },
            onTranslationDownloadModel = { translationSession.downloadModel(notify) },
            onTranslationDeleteModel = { translationSession.deleteModel(notify) },
            onDismiss = { sheetOpen = false }
        )
    }

    if (digSheetOpen) {
        DigQueueSheet(
            snapshot = digSnapshot,
            actions = digActions,
            onDismiss = { digSheetOpen = false },
            notice = vm.digNotice,
            onDismissNotice = vm::dismissDigNotice
        )
    }
}

// ---------------------------------------------------------------- 야간 색온도

/**
 * 야간 색온도 오버레이.
 *
 * - 0%([ReaderUxModel.nightWarmthOverlay]가 null)면 **아무것도 그리지 않는다** — 원본과 픽셀이 같다.
 * - > 0%일 때만 화면을 덮는 따뜻한 색조 상자를 하나 그린다.
 * - 이 상자에는 `pointerInput`·`clickable`를 붙이지 않아 터치·스크롤·핀치 입력이 그대로 아래 본문으로 통과한다.
 */
@Composable
private fun NightWarmOverlay(percent: Int) {
    val overlay = ReaderUxModel.nightWarmthOverlay(percent) ?: return
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Color(
                    red = overlay.red / 255f,
                    green = overlay.green / 255f,
                    blue = overlay.blue / 255f,
                    alpha = overlay.alpha
                )
            )
    )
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
    orientation: ScreenOrientation,
    autoScrollVisible: Boolean,
    autoScrollOn: Boolean,
    refreshLabel: String,
    downloadState: DownloadState?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRotate: () -> Unit,
    onToggleOrientation: () -> Unit,
    onToggleAutoScroll: () -> Unit,
    onOpenSettings: () -> Unit,
    onDownload: () -> Unit,
    digSnapshot: DigQueueSnapshot,
    onOpenDigQueue: () -> Unit,
    translationVisible: Boolean = false,
    translationMode: TranslationMode = TranslationMode.ORIGINAL,
    onCycleTranslationMode: () -> Unit = {}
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
            Spacer(Modifier.width(6.dp))
            // 화면 방향: 누를 때마다 지금 방향으로 고정 ↔ 자동. (고정 중에는 색으로 표시한다)
            OrientationPill(
                orientation = orientation,
                onClick = onToggleOrientation
            )
            if (autoScrollVisible) {
                Spacer(Modifier.width(6.dp))
                AutoScrollPill(active = autoScrollOn, onClick = onToggleAutoScroll)
            }
            if (translationVisible) {
                Spacer(Modifier.width(6.dp))
                TranslationModePill(mode = translationMode, onClick = onCycleTranslationMode)
            }
            Spacer(Modifier.weight(1f))
            DigQueueBadge(
                snapshot = digSnapshot,
                onClick = onOpenDigQueue,
                dark = true
            )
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
                    is DownloadState.Downloading -> {
                        // 장 단위 진행([DownloadChipModel.progress])을 알아오면 그만큼 링을 채운다.
                        val progress = model.progress
                        if (progress != null) {
                            CircularProgressIndicator(
                                progress = { progress.coerceIn(0f, 1f) },
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.5.dp,
                                color = contentColor,
                                trackColor = contentColor.copy(alpha = 0.28f)
                            )
                        } else {
                            CircularProgressIndicator(
                                modifier = Modifier.size(11.dp),
                                strokeWidth = 1.5.dp,
                                color = contentColor
                            )
                        }
                    }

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

/**
 * 위 HUD의 화면 방향 알약(자동·세로 고정·가로 고정).
 *
 * 누르면 [ScreenOrientation.quickToggle]로 자동 ↔ 고정을 오간다. 지금 상태를 글자로 보여 주고,
 * 고정 중에는 조금 밝게 칠해 한눈에 알 수 있게 한다(아이콘 대신 글자만 두어 좁은 화면에서도 자리를 적게 쓴다).
 */
@Composable
private fun OrientationPill(
    orientation: ScreenOrientation,
    onClick: () -> Unit
) {
    val strings = LocalStrings.current
    val label = orientationLabel(orientation, strings)
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = strings.screenOrientation, onClick = onClick)
            .semantics { contentDescription = "${strings.screenOrientation} $label" },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = if (orientation.isLocked) Color.White.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.12f),
            contentColor = Color.White
        ) {
            Text(
                text = label,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (orientation.isLocked) FontWeight.Bold else FontWeight.Medium,
                color = if (orientation.isLocked) Color.White else Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * 위 HUD의 자동 스크롤 알약(세로 웹툰 모드에서만 보인다).
 * 켜져 있으면 강조 색으로 표시하고, 누르면 켜기/일시정지를 오간다.
 */
@Composable
private fun AutoScrollPill(active: Boolean, onClick: () -> Unit) {
    val description = ReaderUiStrings.autoScrollPillDescription(active)
    val actionLabel = if (active) {
        ReaderUiStrings.autoScrollActionPause
    } else {
        ReaderUiStrings.autoScrollActionStart
    }
    Box(
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = actionLabel, onClick = onClick)
            .semantics {
                contentDescription = description
                stateDescription = if (active) {
                    ReaderUiStrings.autoScrollStateOn
                } else {
                    ReaderUiStrings.autoScrollStateOff
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = CircleShape,
            color = if (active) Coral400.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f),
            contentColor = if (active) Color(0xFF1A0B05) else Color.White
        ) {
            Text(
                text = ReaderUiStrings.autoScrollPill,
                modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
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
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = ReaderUiStrings.pageScrubberDescription
                        stateDescription = ReaderUiStrings.pageScrubberState(safePage + 1, safeCount)
                    },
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
 * 탭 존 안내. 화면을 한 번 탭하면(또는 잠시 뒤) 스스로 사라진다.
 *
 * - [TapZonePreset.DEFAULT]·[TapZonePreset.SIDE_HALVES]: 좌·중앙·우 세 칸. 일본 만화(우→좌)로 읽는 중이면
 *   좌우 화살표 방향을 바꿔 보여 준다. 반반 보기는 반쪽 순서가 읽는 순서를 이미 정하므로 뒤집지 않는다
 *   ([AutoNextChapter.tapReversed]).
 * - [TapZonePreset.TOP_BOTTOM]: 위·가운데·아래 세 칸.
 * - [TapZonePreset.ONE_HAND]: 위쪽 왼편 이전 · 오른편 메뉴, 아래 넓은 칸 다음.
 */
@Composable
private fun TapZoneGuide(
    visible: Boolean,
    preset: TapZonePreset,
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
            when (preset) {
                TapZonePreset.TOP_BOTTOM -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 90.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ZonePanel(
                        label = strings.tapZonePrev,
                        arrowRight = null,
                        modifier = Modifier.weight(1f)
                    )
                    ZonePanel(
                        label = strings.tapZoneCenter,
                        arrowRight = null,
                        modifier = Modifier.weight(1f)
                    )
                    ZonePanel(
                        label = strings.tapZoneNext,
                        arrowRight = null,
                        modifier = Modifier.weight(1f)
                    )
                }

                TapZonePreset.ONE_HAND -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 10.dp, vertical = 90.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.weight(0.45f),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ZonePanel(
                            label = strings.tapZonePrev,
                            arrowRight = null,
                            modifier = Modifier.weight(1f)
                        )
                        ZonePanel(
                            label = strings.tapZoneCenter,
                            arrowRight = null,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    ZonePanel(
                        label = strings.tapZoneNext,
                        arrowRight = null,
                        modifier = Modifier.weight(0.55f)
                    )
                }

                TapZonePreset.DEFAULT, TapZonePreset.SIDE_HALVES -> Row(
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
            .semantics(mergeDescendants = true) {
                contentDescription = ReaderUiStrings.tapZoneDescription(label)
            }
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
