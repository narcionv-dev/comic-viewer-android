package com.kkabi.comicviewer.ui.home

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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.DownloadedChapterSummary
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.ReaderPositionStore
import com.kkabi.comicviewer.core.SeriesFolder
import com.kkabi.comicviewer.core.SeriesFolders
import com.kkabi.comicviewer.core.dig.DigQueueSnapshot
import com.kkabi.comicviewer.core.export.ShareExportResult
import com.kkabi.comicviewer.core.library.LibraryFilterState
import com.kkabi.comicviewer.core.library.LibraryItemMapper
import com.kkabi.comicviewer.localapi.CookTap
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.browser.BrowserState
import com.kkabi.comicviewer.ui.browser.BrowserWindow
import com.kkabi.comicviewer.ui.browser.DownloadSession
import com.kkabi.comicviewer.ui.components.AppGlyphs
import com.kkabi.comicviewer.ui.components.CardIconButton
import com.kkabi.comicviewer.ui.components.ChapterCard
import com.kkabi.comicviewer.ui.components.EmptyState
import com.kkabi.comicviewer.ui.components.InfoPill
import com.kkabi.comicviewer.ui.components.ViewerErrorCard
import com.kkabi.comicviewer.ui.components.PillTabRow
import com.kkabi.comicviewer.ui.components.Thumbnail
import com.kkabi.comicviewer.ui.components.UrlChip
import com.kkabi.comicviewer.ui.components.UrlOpenCard
import com.kkabi.comicviewer.ui.components.hostOf
import com.kkabi.comicviewer.ui.components.rememberPressScale
import com.kkabi.comicviewer.ui.displayText
import com.kkabi.comicviewer.ui.dig.DigNoticeCard
import com.kkabi.comicviewer.ui.dig.DigQueueActions
import com.kkabi.comicviewer.ui.dig.DigQueueBadge
import com.kkabi.comicviewer.ui.dig.DigQueueSheet
import com.kkabi.comicviewer.ui.error.ErrorUi
import com.kkabi.comicviewer.ui.i18n.DigUiStrings
import com.kkabi.comicviewer.ui.i18n.ErrorUiStrings
import com.kkabi.comicviewer.ui.i18n.LibraryUiStrings
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.ShareStrings
import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.i18n.formatBytes
import com.kkabi.comicviewer.ui.i18n.pageCounter
import com.kkabi.comicviewer.ui.i18n.relativeTime
import com.kkabi.comicviewer.ui.novel.NovelHome
import com.kkabi.comicviewer.ui.novel.NovelViewModel
import com.kkabi.comicviewer.ui.share.ExportProgressDialog
import com.kkabi.comicviewer.ui.share.QuickShare
import com.kkabi.comicviewer.ui.theme.Amber300
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.Teal300
import kotlinx.coroutines.delay

/** 홈의 두 구역. 위쪽 세그먼트로 만화와 소설을 오간다(브라우저는 두 구역이 함께 쓴다). */
enum class HomeSection { COMIC, NOVEL }

/** 만화 구역의 알약 탭 수(최근·즐겨찾기·보관함·저장됨·브라우저). */
private const val COMIC_TAB_COUNT = 5

/**
 * 보관함(홈).
 *
 * 맨 위의 **만화 / 소설** 세그먼트로 두 구역을 오가고, 구역마다 주소를 넣어 열고 아래 알약 탭으로
 * 목록을 바꾼다. 브라우저 탭과 그 WebView는 두 구역이 함께 쓴다(보던 페이지가 유지된다).
 *
 * 만화 구역은 기존 흐름 그대로다: 최근 기록·즐겨찾기·보관함·저장됨·브라우저.
 * 소설 구역은 [NovelHome]이 맡는다: 최근 소설·저장된 소설(작품별 폴더)·브라우저.
 *
 * **브라우저** 칸은 목록 탭이 아니라 화면 전체를 덮는 큰 창([BrowserWindow])으로 열린다 — 홈의 머리말과
 * 주소 카드에 가리지 않고 WebView가 화면을 최대한 쓴다. 창을 닫으면 직전 목록 탭으로 돌아온다.
 */
@Composable
fun HomeScreen(
    vm: ReaderViewModel,
    novel: NovelViewModel,
    browser: BrowserState,
    onOpenReader: () -> Unit,
    onOpenNovelReader: () -> Unit,
    notify: (String) -> Unit
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val state = vm.state
    val clipboard = LocalClipboardManager.current

    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sectionName by rememberSaveable { mutableStateOf(HomeSection.COMIC.name) }
    val section = HomeSection.entries.firstOrNull { it.name == sectionName } ?: HomeSection.COMIC
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var digSheetOpen by rememberSaveable { mutableStateOf(false) }
    var pendingOpen by remember { mutableStateOf(false) }
    // 브라우저 탭의 "뷰어로 열기"로 연 경우에만 실패 문구를 브라우저 안에 보여 준다.
    var pendingFromBrowser by remember { mutableStateOf(false) }
    var browserNotice by remember { mutableStateOf<String?>(null) }
    // 큰 브라우저 창이 열려 있는지. 창은 홈 화면을 다 덮으므로 회전해도 그대로 열려 있게 저장한다.
    var browserOpen by rememberSaveable { mutableStateOf(false) }
    // 목록 탭으로 쓸 수 있는 값(브라우저 칸·범위 밖 값이면 마지막 목록 탭).
    val listTab = HomeTabNavigation.listTab(tab, COMIC_TAB_COUNT)

    // 오프라인으로 저장한 화 목록(코어 저장소의 StateFlow).
    val downloads by vm.downloadedChapters.collectAsState()
    // P1 영속 다운로드 큐 스냅샷(DownloadCenter.digQueue). 배지·시트가 구독한다.
    val digSnapshot by vm.digSnapshot.collectAsState()

    // 공유(Quick Share)로 내보내는 동안 창을 띄운다. 파일 만들기가 끝나면 결과에 따라
    // 시스템 공유 시트를 열거나(Ready) 스낵바로 이유를 보여 준다(Empty·Failed).
    val context = LocalContext.current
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
    val shareComicFolder: (SeriesFolder) -> Unit = { folder ->
        if (!shareRunning) {
            shareRunning = true
            vm.exportComicSeries(folder, finishShare)
        }
    }
    val shareComicChapter: (DownloadedChapterSummary) -> Unit = { chapter ->
        if (!shareRunning) {
            shareRunning = true
            vm.exportComicChapter(chapter, finishShare)
        }
    }

    // 소설 리더에서 "브라우저에서 열기"를 눌렀다면 소설 구역으로 돌려놓는다. 실제로 그 주소를 여는 것은
    // 소설 구역([NovelHome])의 브라우저 탭이다(리더에서 돌아오면 구역 선택이 처음으로 돌아갈 수 있다).
    LaunchedEffect(novel.browserRequest) {
        if (novel.browserRequest != null) sectionName = HomeSection.NOVEL.name
    }

    // 주소를 열어 화가 도착하면 그때 뷰어로 넘어간다(로딩·오류는 홈에서 보여 준다).
    LaunchedEffect(pendingOpen, state.loading, state.error, state.chapter?.url) {
        if (!pendingOpen || state.loading) return@LaunchedEffect
        if (state.error == null && state.chapter != null) {
            pendingOpen = false
            pendingFromBrowser = false
            browserNotice = null
            // 브라우저에서 넘긴 페이지로 뷰어가 열렸으니 큰 창은 접는다.
            browserOpen = false
            onOpenReader()
        } else if (state.error != null && pendingFromBrowser) {
            // 브라우저에서 넘긴 페이지를 추출하지 못했다 — 뷰어로 가지 않고 브라우저에 머문다.
            pendingOpen = false
            pendingFromBrowser = false
            browserNotice = strings.browserCannotOpen
            browserOpen = true
            vm.clearError()
        }
    }

    val open: (String) -> Unit = { url ->
        if (url.isBlank()) {
            notify(strings.openEmpty)
        } else {
            pendingOpen = true
            pendingFromBrowser = false
            if (!CookTap.tryOpen(url)) vm.load(url)
        }
    }

    val openFromBrowser: (String) -> Unit = { url ->
        pendingOpen = true
        pendingFromBrowser = true
        browserNotice = null
        if (!CookTap.tryOpen(url)) vm.load(url)
    }

    // 브라우저는 탭 안의 목록이 아니라 화면을 덮는 큰 창으로 연다. 창을 닫으면 보던 목록 탭으로 돌아간다.
    val openBrowserWindow: (String?) -> Unit = { url ->
        browserNotice = null
        if (!url.isNullOrBlank()) browser.open(url, strings)
        browserOpen = true
    }

    // P1 저장 큐 동작 — DownloadCenter.digQueue의 공개 API를 ViewModel을 통해 그대로 부른다.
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
            openBrowserWindow(browserUrl)
        },
        onCopyDiagnostics = { text ->
            clipboard.setText(AnnotatedString(text))
            notify(ErrorUiStrings.copied)
        }
    )

    // 뷰어에서 저장이 브라우저 확인에 막혀 「브라우저로 열기」를 누르면, 그 주소가 뷰모델에 담겨
    // 홈으로 돌아온다. 만화 구역으로 옮겨 큰 브라우저 창으로 그 주소를 연다(사용자가 직접 통과하게).
    LaunchedEffect(vm.browserRequest) {
        val url = vm.consumeBrowserRequest() ?: return@LaunchedEffect
        sectionName = HomeSection.COMIC.name
        openBrowserWindow(url)
    }

    // 소설 열기. 브라우저에서 눌러도 소설 구역으로 옮겨 가며 연다(오류 문구도 그 구역에 보인다).
    // [renderedHtml]은 브라우저가 그린 DOM — 있으면 SPA 사이트도 그 자리에서 본문을 뽑는다.
    val openNovel: (String, String?) -> Unit = { url, renderedHtml ->
        if (url.isBlank()) {
            notify(strings.openEmpty)
        } else {
            sectionName = HomeSection.NOVEL.name
            // 브라우저 창에서 넘어왔으면 창을 먼저 닫는다(리더에서 돌아오면 홈이 그대로 보이게).
            browserOpen = false
            novel.onUrlChange(url)
            if (renderedHtml.isNullOrBlank()) {
                novel.open(url) { onOpenNovelReader() }
            } else {
                novel.openFromBrowser(url, renderedHtml) { onOpenNovelReader() }
            }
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        colors.background,
                        colors.surfaceContainer.copy(alpha = 0.55f)
                    )
                )
            )
    ) {
        HomeGlow()

        Column(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(10.dp))
            HomeHeader(
                strings = strings,
                digSnapshot = digSnapshot,
                onOpenDigQueue = { digSheetOpen = true },
                onOpenSettings = { settingsOpen = true }
            )

            Spacer(Modifier.height(12.dp))
            // 만화 / 소설 — 이 홈의 가장 큰 갈림길. 브라우저는 두 구역에 함께 있다.
            PillTabRow(
                labels = listOf(strings.tabComic, strings.tabNovel),
                selectedIndex = section.ordinal,
                onSelect = { index ->
                    sectionName = HomeSection.entries.getOrElse(index) { HomeSection.COMIC }.name
                },
                height = 40.dp
            )

            Spacer(Modifier.height(12.dp))

            // P1 저장 큐 안내(도메인 변경·저장 공간 부족·누락·브라우저 필요·복원 경고).
            // 설정 시트를 닫은 뒤에도 보이도록 홈 구역 위에 둔다.
            vm.digNotice?.let { notice ->
                Spacer(Modifier.height(10.dp))
                DigNoticeCard(
                    notice = notice,
                    onDismiss = vm::dismissDigNotice,
                    onContinueDomain = { vm.resumeDigQueue() },
                    onResumeStorage = { vm.resumeDigQueue() },
                    onRetryItem = { url -> vm.retryDigItem(url) },
                    onOpenBrowser = { chapterUrl, browserUrl ->
                        vm.requestBrowserForDigQueue(chapterUrl, browserUrl)
                        openBrowserWindow(browserUrl)
                    },
                    onCopyDiagnostics = { text ->
                        clipboard.setText(AnnotatedString(text))
                        notify(ErrorUiStrings.copied)
                    }
                )
                Spacer(Modifier.height(10.dp))
            }

            if (section == HomeSection.NOVEL) {
                NovelHome(
                    vm = novel,
                    onOpenNovel = openNovel,
                    onOpenBrowser = openBrowserWindow,
                    notify = notify,
                    modifier = Modifier.weight(1f)
                )
            } else {
                UrlOpenCard(
                    url = state.urlInput,
                    loading = state.loading,
                    recent = vm.recent.map {
                        UrlChip(
                            label = it.title.ifBlank { hostOf(it.url).ifBlank { it.url } },
                            url = it.url
                        )
                    },
                    onUrlChange = vm::onUrlChange,
                    onOpen = { open(state.urlInput) },
                    onPaste = paste,
                    onClear = {
                        vm.onUrlChange("")
                        notify(strings.clearInput)
                    },
                    onPickRecent = { url ->
                        vm.onUrlChange(url)
                        notify(strings.fillInput)
                    }
                )

                state.error?.let { error ->
                    Spacer(Modifier.height(10.dp))
                    val message = error.displayText(strings)
                    // P0-2: 원인 분류(errorInfo)로 원인별 안내·재시도·브라우저 열기·진단 요약을 고른다.
                    // 분류가 없으면(기존 상태) 화면 문구로 분류해 같은 카드를 그린다.
                    val info = state.errorInfo ?: ErrorUi.viewerErrorOfMessage(message, state.urlInput)
                    val model = ErrorUi.model(
                        error = info,
                        browserUrl = state.urlInput,
                        allowBrowserFallback = true
                    )
                    ViewerErrorCard(
                        model = model,
                        detail = message,
                        onRetry = {
                            // 1.0.82 기준선: 재시도 경로에도 CookTap 연결(주소 없이 호출되면 false → vm.load).
                            if (!CookTap.tryOpen(null)) vm.load()
                        },
                        onOpenBrowser = { url ->
                            vm.clearError()
                            openBrowserWindow(url)
                        },
                        onCopyDiagnostics = { text ->
                            clipboard.setText(AnnotatedString(text))
                            notify(ErrorUiStrings.copied)
                        },
                        onClose = { vm.clearError() }
                    )
                }

                Spacer(Modifier.height(16.dp))
                PillTabRow(
                    labels = listOf(
                        strings.tabRecent,
                        strings.tabFavorites,
                        strings.tabLibrary,
                        strings.tabOffline,
                        strings.tabBrowser
                    ),
                    selectedIndex = listTab,
                    onSelect = { index ->
                        // 마지막 칸(브라우저)은 목록이 아니라 큰 창을 연다.
                        if (HomeTabNavigation.opensBrowserWindow(index, COMIC_TAB_COUNT)) {
                            openBrowserWindow(null)
                        } else {
                            tab = HomeTabNavigation.listTab(index, COMIC_TAB_COUNT)
                        }
                    },
                    counts = listOf(vm.recent.size, vm.favorites.size, vm.library.size, downloads.size),
                    compact = true
                )
                Spacer(Modifier.height(10.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    Crossfade(
                        targetState = listTab,
                        animationSpec = tween(200),
                        label = "homeTab"
                    ) { current ->
                        when (current) {
                            0 -> RecentList(
                                items = vm.recent,
                                onOpen = open,
                                onRemove = { url ->
                                    vm.forget(url)
                                    notify(strings.removed)
                                }
                            )

                            1 -> FavoriteList(
                                items = vm.favorites,
                                onOpen = open,
                                onRemove = { url ->
                                    vm.removeFavorite(url)
                                    notify(strings.removed)
                                }
                            )

                            2 -> LibraryList(
                                library = vm.library,
                                favorites = vm.favorites,
                                downloads = downloads,
                                recents = vm.recent,
                                filter = vm.libraryFilter,
                                onQueryChange = vm::setLibraryQuery,
                                onFilterChange = vm::updateLibraryFilter,
                                onResetFilter = {
                                    vm.resetLibraryFilter()
                                    notify(LibraryUiStrings.filtersReset)
                                },
                                onOpen = open,
                                onRemove = { url ->
                                    vm.removeFromLibrary(url)
                                    notify(strings.removed)
                                },
                                onClear = {
                                    vm.clearLibrary()
                                    notify(strings.libraryCleared)
                                }
                            )

                            3 -> OfflineFolderList(
                                items = downloads,
                                onOpen = open,
                                onDeleteChapter = { summary ->
                                    vm.deleteDownload(summary.url)
                                    notify(strings.downloadRemoved)
                                },
                                onDeleteFolder = { folder ->
                                    vm.deleteDownloadFolder(folder.chapters.map { it.url })
                                    notify(strings.folderDeleted.format(folder.chapterCount))
                                },
                                onShareChapter = shareComicChapter,
                                onShareFolder = shareComicFolder
                            )

                            // 브라우저는 목록 탭이 아니라 큰 창으로 열리므로 여기에 오지 않는다.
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
                    Box(
                        Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(colors.primary.copy(alpha = 0.55f))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = strings.libraryHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.75f),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // 브라우저 큰 창: 홈 머리말·주소 카드·알약 탭을 모두 덮고 WebView가 화면을 꽉 쓴다.
        if (browserOpen) {
            BrowserWindow(
                state = browser,
                strings = strings,
                notice = browserNotice,
                onClose = {
                    browserOpen = false
                    browserNotice = null
                    tab = HomeTabNavigation.tabAfterClose(tab, COMIC_TAB_COUNT)
                    // 브라우저에서 통과한 쿠키를 디스크로 확정한 뒤,
                    // 차단됐던 화가 있으면 그 세션으로 한 번 다시 저장한다.
                    DownloadSession.flush()
                    if (vm.retryDownloadAfterBrowser() != null) notify(strings.needsBrowserReturned)
                    if (vm.retryDigAfterBrowser() != null) notify(DigUiStrings.browserRetryStarted)
                },
                onOpenInReader = { url ->
                    // 뷰어가 실제로 열릴 때까지 창은 열어 둔다(추출 중 로딩을 보여 주고,
                    // 실패하면 원래대로 이 화면에 머물며 안내를 띄운다).
                    openFromBrowser(url)
                },
                onOpenInNovel = { url, html ->
                    browserOpen = false
                    openNovel(url, html)
                }
            )
        }
    }

    if (settingsOpen) {
        HomeSettingsSheet(
            vm = vm,
            onDismiss = { settingsOpen = false },
            onOpenDigQueue = {
                settingsOpen = false
                digSheetOpen = true
            }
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

    if (shareRunning) {
        ExportProgressDialog(message = ShareStrings.sharePreparing)
    }
}

/** 홈 뒤쪽의 은은한 빛무리. 화면 위쪽에만 색을 얹어 카드가 떠 보이게 한다. */
@Composable
private fun HomeGlow() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .drawBehind {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Coral400.copy(alpha = 0.20f), Color.Transparent),
                        center = Offset(size.width * 0.18f, size.height * 0.05f),
                        radius = size.width * 0.95f
                    )
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Teal300.copy(alpha = 0.10f), Color.Transparent),
                        center = Offset(size.width * 0.92f, size.height * 0.30f),
                        radius = size.width * 0.75f
                    )
                )
            }
    )
}

@Composable
private fun HomeHeader(
    strings: UiStrings,
    digSnapshot: DigQueueSnapshot,
    onOpenDigQueue: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(width = 4.dp, height = 18.dp)
                        .clip(CircleShape)
                        .background(Brush.verticalGradient(listOf(Coral400, Amber300)))
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = strings.appName,
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.onBackground,
                    fontWeight = FontWeight.ExtraBold
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = strings.tagline,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        HomeDigQueueBadge(digSnapshot = digSnapshot, onOpenDigQueue = onOpenDigQueue)
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(colors.surfaceContainer.copy(alpha = 0.85f))
                .clickable(onClick = onOpenSettings),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = strings.settings,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

/** 홈 머리말의 큐 배지 — 큐가 비어 있으면 아무것도 그리지 않는다. */
@Composable
private fun HomeDigQueueBadge(digSnapshot: DigQueueSnapshot, onOpenDigQueue: () -> Unit) {
    DigQueueBadge(
        snapshot = digSnapshot,
        onClick = onOpenDigQueue,
        modifier = Modifier.padding(end = 6.dp)
    )
}

@Composable
private fun RecentList(
    items: List<ReaderPositionStore.RecentChapter>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val strings = LocalStrings.current
    if (items.isEmpty()) {
        EmptyState(
            icon = Icons.AutoMirrored.Filled.List,
            title = strings.emptyRecentTitle,
            body = strings.emptyRecentBody
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(items = items, key = { it.url }) { item ->
            val total = item.total.coerceAtLeast(0)
            val current = (item.index + 1).coerceAtMost(if (total > 0) total else item.index + 1)
            val fraction = if (total > 0) current.toFloat() / total.toFloat() else 0f
            ChapterCard(
                title = item.title,
                subtitle = "${pageCounter(current, total)} · ${relativeTime(item.updatedAt, strings)}",
                seed = item.url,
                fraction = fraction,
                badgeText = strings.continueReading,
                onOpen = { onOpen(item.url) },
                onRemove = { onRemove(item.url) }
            )
        }
    }
}

@Composable
private fun FavoriteList(
    items: List<FavoritesStore.Favorite>,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val strings = LocalStrings.current
    if (items.isEmpty()) {
        EmptyState(
            icon = Icons.Filled.Favorite,
            title = strings.emptyFavoriteTitle,
            body = strings.emptyFavoriteBody
        )
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        items(items = items, key = { it.url }) { item ->
            ChapterCard(
                title = item.title,
                subtitle = hostOf(item.url).ifBlank { item.url },
                seed = item.url,
                fraction = null,
                onOpen = { onOpen(item.url) },
                onRemove = { onRemove(item.url) }
            )
        }
    }
}

@Composable
private fun LibraryList(
    library: List<FavoritesStore.LibraryEntry>,
    favorites: List<FavoritesStore.Favorite>,
    downloads: List<DownloadedChapterSummary>,
    recents: List<ReaderPositionStore.RecentChapter>,
    filter: LibraryFilterState,
    onQueryChange: (String) -> Unit,
    onFilterChange: (LibraryFilterState) -> Unit,
    onResetFilter: () -> Unit,
    onOpen: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit
) {
    val strings = LocalStrings.current
    // "보관함 비우기"는 되돌릴 수 없으므로 확인 창을 거친다(즐겨찾기·저장본은 지우지 않는다는 것도 함께 알린다).
    var pendingClear by remember { mutableStateOf(false) }

    // P2-2: 저장소 네 곳(보관함·즐겨찾기·저장본·최근 기록)을 주소 기준으로 합친 뒤
    // LibraryQueryEngine.apply로 검색·필터·정렬한 목록을 그린다(계산은 순수 모델이 맡는다).
    val merged = remember(library, favorites, downloads, recents) {
        LibraryItemMapper.merge(library, favorites, downloads, recents)
    }
    val result = remember(merged, filter) { LibraryUiModel.query(merged, filter) }

    if (merged.isEmpty()) {
        EmptyState(
            icon = Icons.Filled.Home,
            title = strings.emptyLibraryTitle,
            body = strings.emptyLibraryBody
        )
        return
    }

    // 검색어 입력: 글자는 바로 보여 주되 상태 반영은 잠깐(디바운스) 뒤에 한다. 비우면 즉시 반영.
    var queryInput by rememberSaveable { mutableStateOf(filter.query) }
    // 디바운스가 끝난 뒤 비교할 최신 적용 검색어(기다리는 사이 초기화·복원으로 바뀌었는지 확인).
    val appliedQuery by rememberUpdatedState(filter.query)
    val filterActiveNow = LibraryUiModel.filterActive(filter)

    // 「필터 초기화」: 입력칸과 대기 중인 디바운스를 같은 순간에 비운다.
    // 다른 필터가 켜진 상태에서 검색어를 입력한 직후 220ms 안에 눌러도,
    // 입력 중이던 검색어가 뒤늦게 setLibraryQuery로 되살아나지 않게 한다.
    val resetFilters: () -> Unit = {
        queryInput = ""
        onResetFilter()
    }

    LaunchedEffect(queryInput) {
        val applied = filter.query
        if (queryInput != applied) {
            val wait = LibraryUiModel.debounceMillis(applied, queryInput)
            if (wait > 0L) delay(wait)
            // 기다리는 사이 적용 검색어가 바뀌었으면 지금 입력칸 값을 덮어쓰지 않는다.
            if (LibraryUiModel.shouldApplyDebouncedQuery(queryInput, applied, appliedQuery)) {
                onQueryChange(queryInput)
            }
        }
    }
    // 「필터 초기화」·복원처럼 밖에서 바뀐 검색어를 입력칸에 맞춘다.
    // 검색어가 이미 ""인 상태에서 필터만 초기화돼도 놓치지 않도록,
    // 활성 필터가 풀리는 순간(true→false)을 함께 본다.
    var wasFilterActive by remember { mutableStateOf(filterActiveNow) }
    var lastAppliedQuery by remember { mutableStateOf(filter.query) }
    LaunchedEffect(filter.query, filterActiveNow) {
        val resetToDefault = wasFilterActive && !filterActiveNow
        val queryChangedExternally = filter.query != lastAppliedQuery
        wasFilterActive = filterActiveNow
        lastAppliedQuery = filter.query
        val next = LibraryUiModel.syncedQueryInput(
            input = queryInput,
            appliedQuery = filter.query,
            appliedQueryChanged = queryChangedExternally,
            resetToDefault = resetToDefault
        )
        if (next != queryInput) queryInput = next
    }

    Column(modifier = Modifier.fillMaxSize()) {
        LibraryFilterBar(
            state = filter,
            queryInput = queryInput,
            summary = result.summary,
            onQueryInputChange = { queryInput = it },
            onStateChange = onFilterChange,
            onReset = resetFilters
        )
        Spacer(Modifier.height(8.dp))
        if (result.items.isEmpty()) {
            // 항목은 있지만 검색·필터로 모두 걸러진 경우: 안내 + 「필터 초기화」 버튼
            LibraryEmptyResultView(
                empty = result.emptyResult,
                onReset = resetFilters,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            )
        } else {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                item(key = "library-clear") {
                    LibraryClearRow(count = library.size, onClick = { pendingClear = true })
                }
                items(items = result.items, key = { it.url }) { item ->
                    val time = if (item.lastReadAtMillis > 0L) relativeTime(item.lastReadAtMillis, strings) else ""
                    ChapterCard(
                        title = item.title,
                        subtitle = LibraryUiModel.cardSubtitle(item, time),
                        seed = item.url,
                        fraction = null,
                        badgeText = LibraryUiModel.cardBadgePill(item),
                        onOpen = { onOpen(item.url) },
                        onRemove = { onRemove(item.url) }
                    )
                }
            }
        }
    }

    if (pendingClear) {
        AlertDialog(
            onDismissRequest = { pendingClear = false },
            title = { Text(strings.libraryClearTitle) },
            text = { Text(strings.libraryClearBody.format(library.size)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingClear = false
                        onClear()
                    }
                ) {
                    Text(strings.libraryClearConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingClear = false }) {
                    Text(strings.close)
                }
            }
        )
    }
}

/**
 * 보관함 탭 맨 위의 "보관함 비우기" 줄. 담긴 작품 수를 먼저 보여 주고 오른쪽에 버튼을 둔다.
 * 한 번에 지우는 줄이라 다른 삭제 줄([FolderDeleteRow])과 같은 오류 색을 쓴다.
 */
@Composable
private fun LibraryClearRow(count: Int, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = strings.libraryItems.format(count),
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.weight(1f))
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = null,
            tint = colors.error.copy(alpha = 0.85f),
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = strings.libraryClear,
            style = MaterialTheme.typography.labelMedium,
            color = colors.error,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/**
 * 저장된 화(오프라인 보관함) 목록을 **작품별 폴더**로 보여 준다.
 *
 * 작품 한 칸은 작품명·저장한 화 수·총 용량을 보여 주고, 누르면 화 목록이 펼쳐진다.
 * 펼친 안에서는 회차를 열거나 지울 수 있고, 맨 아래에서 폴더 전체를 지울 수 있다.
 * 폴더 묶기는 코어의 [SeriesFolders]가 정한다(작품 정보가 없는 예전 저장본도 제목·주소로 묶인다).
 *
 * 펼침 상태는 **작품 키**로만 기억한다([FolderExpansion]). 예전처럼 `folders.size`에 묶어 두면
 * 화를 하나 더 저장하는 순간 목록이 바뀌어 펼쳐 둔 폴더가 전부 접혔다.
 */
@Composable
private fun OfflineFolderList(
    items: List<DownloadedChapterSummary>,
    onOpen: (String) -> Unit,
    onDeleteChapter: (DownloadedChapterSummary) -> Unit,
    onDeleteFolder: (SeriesFolder) -> Unit,
    onShareChapter: (DownloadedChapterSummary) -> Unit,
    onShareFolder: (SeriesFolder) -> Unit
) {
    val strings = LocalStrings.current
    if (items.isEmpty()) {
        EmptyState(
            icon = AppGlyphs.Download,
            title = strings.emptyOfflineTitle,
            body = strings.emptyOfflineBody
        )
        return
    }

    val folders = remember(items) { SeriesFolders.group(items) }
    val folderKeys = remember(folders) { folders.map { it.key } }

    // 펼친 작품 키만 저장한다(회전·재진입에도 유지, 목록이 바뀌어도 접히지 않음).
    val openKeysSaver = remember {
        Saver<Set<String>, ArrayList<String>>(
            save = { ArrayList(FolderExpansion.toList(it)) },
            restore = { FolderExpansion.fromList(it) }
        )
    }
    var openKeys by rememberSaveable(stateSaver = openKeysSaver) { mutableStateOf(emptySet()) }
    // 처음 목록이 도착했을 때 한 번만 "폴더가 하나면 펼치기"를 판단한다.
    var seeded by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(folderKeys) {
        if (!seeded && folderKeys.isNotEmpty()) {
            openKeys = FolderExpansion.seed(openKeys, folderKeys, seeded = false)
            seeded = true
        }
    }

    var pendingDelete by remember { mutableStateOf<SeriesFolder?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 16.dp)
    ) {
        folders.forEach { folder ->
            val isOpen = FolderExpansion.isOpen(openKeys, folder.key)
            item(key = "folder:${folder.key}") {
                FolderCard(
                    folder = folder,
                    expanded = isOpen,
                    onToggle = { openKeys = FolderExpansion.toggle(openKeys, folder.key) },
                    onShare = { onShareFolder(folder) }
                )
            }
            if (isOpen) {
                items(items = folder.chapters, key = { "chapter:${it.url}" }) { chapter ->
                    val parts = listOf(
                        strings.chapterPages.format(chapter.pageCount),
                        formatBytes(chapter.totalBytes),
                        relativeTime(chapter.savedAtMillis, strings)
                    )
                    ChapterCard(
                        title = chapter.title.ifBlank { hostOf(chapter.url).ifBlank { chapter.url } },
                        subtitle = parts.joinToString(" · "),
                        seed = chapter.url,
                        fraction = null,
                        badgeText = strings.offlineBadge,
                        onOpen = { onOpen(chapter.url) },
                        onRemove = { onDeleteChapter(chapter) },
                        modifier = Modifier.padding(start = 12.dp),
                        onShare = { onShareChapter(chapter) }
                    )
                }
                item(key = "folder-delete:${folder.key}") {
                    FolderDeleteRow(onClick = { pendingDelete = folder })
                }
            }
        }
    }

    pendingDelete?.let { folder ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(strings.folderDeleteTitle) },
            text = {
                Text(
                    text = strings.folderDeleteBody + "\n" +
                        strings.folderTotalSize.format(formatBytes(folder.totalBytes))
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        openKeys = FolderExpansion.close(openKeys, folder.key)
                        onDeleteFolder(folder)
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

/** 작품 폴더 한 칸. 탭하면 화 목록이 펼쳐지고 접힌다. 오른쪽 공유 버튼은 폴더 전체를 ZIP 하나로 보낸다. */
@Composable
private fun FolderCard(
    folder: SeriesFolder,
    expanded: Boolean,
    onToggle: () -> Unit,
    onShare: () -> Unit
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
            Thumbnail(seed = folder.key, title = folder.title)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = folder.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOf(
                        strings.folderChapterCount.format(folder.chapterCount),
                        strings.folderTotalSize.format(formatBytes(folder.totalBytes))
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            CardIconButton(
                icon = Icons.Filled.Share,
                contentDescription = ShareStrings.shareComicZip,
                onClick = onShare
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onToggle)
                    .semantics {
                        contentDescription = if (expanded) strings.folderCollapse else strings.folderExpand
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/** 펼친 폴더 맨 아래의 "폴더 삭제" 줄. */
@Composable
private fun FolderDeleteRow(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp)
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Close,
            contentDescription = null,
            tint = colors.error.copy(alpha = 0.85f),
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = strings.folderDelete,
            style = MaterialTheme.typography.labelMedium,
            color = colors.error,
            fontWeight = FontWeight.SemiBold
        )
    }
}
