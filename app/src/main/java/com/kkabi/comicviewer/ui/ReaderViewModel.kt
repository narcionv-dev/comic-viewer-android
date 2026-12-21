package com.kkabi.comicviewer.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kkabi.comicviewer.core.ChapterBatchDownloader
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.DownloadIssue
import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.DownloadedChapterSummary
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.core.ImageSize
import com.kkabi.comicviewer.core.NextChapterPreloader
import com.kkabi.comicviewer.core.ReadPurgeController
import com.kkabi.comicviewer.core.ReaderPositionStore
import com.kkabi.comicviewer.core.SeriesFolder
import com.kkabi.comicviewer.core.download.DownloadConfig
import com.kkabi.comicviewer.core.dig.DigDownloadQueue
import com.kkabi.comicviewer.core.dig.DigEnqueueRequest
import com.kkabi.comicviewer.core.dig.DigQueueSnapshot
import com.kkabi.comicviewer.core.export.ShareExportResult
import com.kkabi.comicviewer.core.library.LibraryFilterState
import com.kkabi.comicviewer.core.library.LibraryReadFilter
import com.kkabi.comicviewer.core.library.LibrarySort
import com.kkabi.comicviewer.download.DownloadCenter
import com.kkabi.comicviewer.localapi.ApiSettings
import com.kkabi.comicviewer.ui.dig.DigNotice
import com.kkabi.comicviewer.ui.dig.DigUiModel
import com.kkabi.comicviewer.ui.error.ErrorUi
import com.kkabi.comicviewer.ui.data.AppSettings
import com.kkabi.comicviewer.ui.data.SettingsStore
import com.kkabi.comicviewer.ui.home.LibraryFilterSettings
import com.kkabi.comicviewer.ui.home.LibraryToggle
import com.kkabi.comicviewer.ui.home.LibraryUiModel
import com.kkabi.comicviewer.ui.i18n.AppLanguage
import com.kkabi.comicviewer.ui.theme.ThemeMode
import com.kkabi.comicviewer.ui.viewer.AutoScrollSpeed
import com.kkabi.comicviewer.ui.viewer.ReaderMode
import com.kkabi.comicviewer.ui.viewer.ReaderUxModel
import com.kkabi.comicviewer.ui.viewer.ReaderUxSettings
import com.kkabi.comicviewer.ui.viewer.ScreenOrientation
import com.kkabi.comicviewer.ui.viewer.ScreenOrientationSettings
import com.kkabi.comicviewer.ui.viewer.SharpeningLevel
import com.kkabi.comicviewer.ui.viewer.SharpeningSettings
import com.kkabi.comicviewer.ui.viewer.TapZonePreset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 만화 화면의 상태와 동작을 담당한다. 홈(보관함)과 뷰어가 같은 인스턴스를 함께 쓴다.
 *
 * - 화면은 [state]로 뷰어를, [settings]로 테마·언어·기본 모드를, [favorites]·[library]·[recent]로 목록을 그린다.
 * - 코어(추출·프리로드·이어보기·즐겨찾기)는 모두 여기서 처리하므로 ui는 신경 쓰지 않아도 된다.
 * - 이미지 크기는 뷰어가 받은 대로 [onImageSize]로 알려 주고, 반반 모드는 [imageSizes]로 분할을 계산한다.
 */
class ReaderViewModel(application: Application) : AndroidViewModel(application) {

    /**
     * 앱 전체가 함께 쓰는 저장 창구. 화면이 사라져도(홈으로 가거나 백그라운드로 가도) 받던 화가
     * 이어지도록, 저장소·묶음 저장기를 프로세스 하나에 하나씩만 둔다([DownloadCenter]).
     */
    private val downloads = DownloadCenter.get(application)

    /** P1 영속 다운로드 큐(DownloadCenter 공유). snapshot·events를 화면이 구독한다. */
    val digQueue: DigDownloadQueue get() = downloads.digQueue

    /** P1 저장 큐 스냅샷 흐름. 홈·뷰어가 collectAsState로 구독한다. */
    val digSnapshot: StateFlow<DigQueueSnapshot> = downloads.digQueue.snapshot

    /**
     * 화 하나를 앱 내부 저장소에 받아 두는 저장소(오프라인 보관함).
     * [ComicRepository]에 넘겨서, 저장해 둔 화는 네트워크 없이 바로 열린다.
     */
    private val downloadStore = downloads.chapterStore
    private val repository = downloads.comicRepository
    private val positionStore = ReaderPositionStore(application)
    private val preloader = NextChapterPreloader(application, repository)
    private val favoritesStore = FavoritesStore(application)
    private val settingsStore = SettingsStore(application)

    /**
     * 화면 선명화 단계의 저장 창구. 뷰어 설정 시트에서 고른 값을 기기에 남긴다
     * (`SharedPreferences("kkabi_reader")`의 `reader_sharpening_level`).
     */
    private val sharpeningStore = SharpeningSettings.create(application)

    /**
     * 화면 방향 고정(자동·세로·가로)의 저장 창구. 선명화와 같은 `SharedPreferences("kkabi_reader")`를 쓴다
     * (`reader_screen_orientation`). 소설 리더도 같은 값을 읽는다.
     */
    private val orientationStore = ScreenOrientationSettings.create(application)

    /**
     * P2-1 리더 UX 설정(자동 스크롤 속도·터치 영역 프리셋·야간 색온도)의 저장 창구.
     * 선명화·화면 방향과 같은 `SharedPreferences("kkabi_reader")`에 키 3개만 더한다.
     */
    private val readerUxStore = ReaderUxSettings.create(application)

    /**
     * P2-2 보관함 검색·필터·정렬 상태의 저장 창구.
     * 선명화·화면 방향·리더 UX와 같은 `SharedPreferences("kkabi_reader")`의 키 하나(`library_filter_state`)만
     * 쓴 JSON 문자열 상태를 앱을 다시 켜거나 화면을 돌아와도 되살린다.
     */
    private val libraryFilterStore = LibraryFilterSettings.create(application)

    /**
     * 회차 묶음 저장(지금 화부터 5·10·20·50·100화). 앱 전체가 함께 쓰는 하나이고,
     * 백그라운드에서도 이어지도록 포그라운드 서비스가 함께 깨어난다.
     */
    private val batchDownloader = downloads.comicBatch

    /** 다 본 저장 회차를 자동으로 지우는 코어. 남길 화는 즐겨찾기로 알려 준다. */
    private val purge = ReadPurgeController(
        context = application,
        store = downloadStore,
        isProtected = { url -> favorites.any { it.url == url } }
    )

    var state by mutableStateOf(ReaderUiState())
        private set

    /** 테마·언어·기본 읽기 모드·반반모드 방향. DataStore 값이 바뀌면 자동으로 따라간다. */
    var settings by mutableStateOf(AppSettings())
        private set

    /**
     * 화면 선명화 단계(끔·약함·보통·강함). 기본값은 저장된 값, 없으면 보통이다.
     * 바꾸면 뷰어 그림이 바로 따라오고, 같은 값이 기기에 저장돼 다음 실행에도 이어진다.
     */
    var sharpeningLevel by mutableStateOf(sharpeningStore.currentLevel())
        private set

    /**
     * 화면 방향 고정(자동·세로 고정·가로 고정). 기본값은 저장된 값, 없으면 자동이다.
     * 뷰어가 이 값을 액티비티 `requestedOrientation`에 그대로 반영하고, 뷰어를 닫으면 자동으로 돌아간다.
     */
    var screenOrientation by mutableStateOf(orientationStore.current())
        private set

    /**
     * 자동 스크롤 속도(느리게·보통·빠르게). 기본값은 저장된 값, 없으면 보통이다.
     * 켜짐 상태는 회차마다 초기화하므로 여기서 들고 있지 않는다(화면 상태).
     */
    var autoScrollSpeed by mutableStateOf(readerUxStore.autoScrollSpeed())
        private set

    /** 터치 영역 프리셋. 기본값은 저장된 값, 없으면 [TapZonePreset.DEFAULT](기존 동작)다. */
    var tapZonePreset by mutableStateOf(readerUxStore.tapZonePreset())
        private set

    /** 야간 색온도(0~100%). 0%면 오버레이를 그리지 않아 원본 그대로다. */
    var nightWarmth by mutableStateOf(readerUxStore.nightWarmth())
        private set

    var favorites by mutableStateOf<List<FavoritesStore.Favorite>>(emptyList())
        private set

    var library by mutableStateOf<List<FavoritesStore.LibraryEntry>>(emptyList())
        private set

    /**
     * P2-2 보관함 검색·필터·정렬 상태(검색어·읽음 필터·다운로드/즐겨찾기 토글·정렬).
     * 바꾸면 [libraryFilterStore]에 바로 저장되어 앱을 다시 켜거나 화면에 돌아와도 이어진다.
     */
    var libraryFilter by mutableStateOf(libraryFilterStore.current())
        private set

    var recent by mutableStateOf<List<ReaderPositionStore.RecentChapter>>(emptyList())
        private set

    /** 지금 화에서 크기를 확인한 이미지들(번호 → 픽셀 크기). 반반 모드 분할과 소형 이미지 판정에 쓴다. */
    val imageSizes = mutableStateMapOf<Int, ImageSize>()

    /** 화 주소별 저장(다운로드) 진행 상태. 없으면 처음 받기 상태다. */
    val downloadStates: StateFlow<Map<String, DownloadState>> = downloadStore.states

    /** 저장해 둔 화 목록(최근에 받은 것부터). 홈의 "저장됨" 탭이 작품별 폴더로 묶어 그린다. */
    val downloadedChapters: StateFlow<List<DownloadedChapterSummary>> = downloadStore.downloadedList

    /** 지금 묶음(또는 마지막으로 끝난 묶음)의 진행 상황. 아직 시작하지 않았으면 null. */
    val batchProgress: StateFlow<ChapterBatchDownloader.BatchProgress?> = batchDownloader.progress

    /**
     * 화 주소별로 마지막 저장이 왜 실패했는지(브라우저 확인이 필요하면 그 안내도 함께).
     *
     * 코어의 [com.kkabi.comicviewer.core.ChapterDownloadStore.issues]를 그대로 구독한다.
     * 뷰어는 여기서 [`browser`][DownloadIssue.browser]를 보고 「브라우저로 열기」 카드를 띄운다.
     */
    val downloadIssues: StateFlow<Map<String, DownloadIssue>> = downloadStore.issues

    /**
     * 앱이 지금 쓰는 저장 속도 설정(전역·호스트 동시성, 호스트 초당 요청).
     *
     * 설정 시트가 [updateDownloadConfig]로 바꾸면 코어가 `kkabi_download`에 저장하고,
     * 다음 요청부터 적용된다(진행 중인 저장은 그대로 끝난다).
     */
    var downloadConfig by mutableStateOf(downloads.downloadConfig.current())
        private set

    /**
     * 뷰어에서 「브라우저로 열기」를 눌러 홈에 넘긴 주소. 홈이 한 번 읽고 [consumeBrowserRequest]로 지운다.
     * (소설 리더의 [com.kkabi.comicviewer.ui.novel.NovelViewModel.browserRequest]와 같은 방식)
     */
    var browserRequest by mutableStateOf<String?>(null)
        private set

    /**
     * 브라우저에서 통과한 뒤 다시 저장할 화. 「브라우저로 열기」를 누를 때 기억해 두고,
     * 브라우저 창을 닫으면 [retryDownloadAfterBrowser]가 한 번 써먹는다.
     */
    private var browserRetryChapter: ComicChapter? = null

    /**
     * P1 저장 큐 항목에서 「브라우저로 열기」를 누를 때 기억해 두는 회차 주소.
     * 브라우저 창을 닫으면 [retryDigAfterBrowser]가 그 회차를 한 번 다시 시도한다.
     */
    private var browserRetryDigChapter: String? = null

    /**
     * 큐에서 올라온 최근 사건 안내(도메인 변경·저장 공간 부족·누락 장·브라우저 필요·항목 종료·복원 경고).
     * 홈·큐 시트가 배너로 보여 주고 [dismissDigNotice]로 닫는다.
     */
    var digNotice by mutableStateOf<DigNotice?>(null)
        private set

    /** 다 본 저장 회차 자동 삭제 스위치. 바꾸면 바로 저장된다(기본값은 켜짐). */
    var autoDeleteOn by mutableStateOf(purge.autoDeleteEnabled)
        private set

    /**
     * 이번 실행에서 마지막으로 고른 읽기 모드. 뷰어에서 모드를 바꾸면 다음 화도 이 모드로 연다.
     * 이 값은 [settingsStore]에 **바로 저장**되어([AppSettings.lastMode]) 앱을 다시 켜거나 뷰어를
     * 나갔다 와도 같은 모드로 시작한다. 홈 설정의 "기본 읽기 모드"([AppSettings.defaultMode])는
     * 따로 남아 있어, 뷰어에서 고른 모드가 그 값을 조용히 덮어쓰지 않는다.
     */
    var sessionMode by mutableStateOf<ReaderMode?>(null)
        private set

    init {
        viewModelScope.launch {
            settingsStore.settingsFlow.collect { settings = it }
        }
        viewModelScope.launch {
            favoritesStore.favoritesFlow.collect { favorites = it }
        }
        viewModelScope.launch {
            favoritesStore.libraryFlow.collect { library = it }
        }
        viewModelScope.launch { refreshRecent() }
        // P1 저장 큐 이벤트를 화면 안내로 바꿔 들고 있는다. ViewModel 스코프에서만 돌고 끝나면 취소된다.
        viewModelScope.launch {
            downloads.digQueue.events.collect { event ->
                digNotice = DigUiModel.notice(event, downloads.digQueue.snapshot.value)
            }
        }
    }

    fun onUrlChange(value: String) {
        state = state.copy(urlInput = value)
    }

    /**
     * [url]을 열어 이미지 목록을 받는다. 비어 있으면 [state]의 입력값을 쓴다.
     * [forceNetwork]가 true면 저장해 둔 화가 있어도 사이트에서 새로 읽는다(새로고침).
     * [onLoaded]는 성공했을 때만 메인 스레드에서 불린다(홈에서 뷰어로 넘어갈 때 사용).
     */
    fun load(
        url: String = state.urlInput,
        forceNetwork: Boolean = false,
        onLoaded: (ComicChapter) -> Unit = {}
    ) {
        val target = url.trim()
        if (target.isEmpty() || state.loading) return
        preloader.cancel()
        // 다른 화로 넘어가면 이전 화를 벗어난 것으로 본다(다 본 저장 회차는 여기서 정리된다).
        val leavingUrl = state.chapter?.url?.takeIf { it.trim() != target }
        viewModelScope.launch {
            state = state.copy(urlInput = target, loading = true, error = null, errorInfo = null)
            if (leavingUrl != null) {
                withContext(Dispatchers.IO) { runCatching { purge.onLeaveChapter(leavingUrl) } }
            }
            repository.loadChapter(target, forceNetwork = forceNetwork)
                .onSuccess { chapter ->
                    imageSizes.clear()
                    state = state.copy(loading = false, chapter = chapter, error = null, errorInfo = null)
                    onLoaded(chapter)
                    // 다음 화는 뒤에서 미리 받아 둔다(실패해도 화면에는 영향 없음).
                    preloader.prefetch(chapter.nextUrl)
                    // 읽던 작품으로 보관함에 올린다(실패해도 화면에는 영향 없음).
                    runCatching { favoritesStore.touchLibrary(chapter.url, chapter.title) }
                }
                .onFailure { e ->
                    // 읽던 화면이 있으면 그대로 두고 오류만 알린다.
                    // 원인 문구가 없으면 화면이 언어에 맞는 기본 문구를 고른다(UiStrings.openFailed).
                    val detail = e.message?.trim()?.takeIf { it.isNotEmpty() }
                    state = state.copy(
                        loading = false,
                        error = if (detail != null) {
                            ReaderError.Detail(detail)
                        } else {
                            ReaderError.ChapterOpenFailed
                        },
                        // P0-2 분류: 예외가 들고 있으면 그대로, 아니면 예외 종류·메시지로 분류한다.
                        errorInfo = ErrorUi.viewerErrorOf(e, target)
                    )
                }
        }
    }

    fun openPrev() {
        state.chapter?.prevUrl?.let { load(it) }
    }

    fun openNext() {
        state.chapter?.nextUrl?.let { load(it) }
    }

    /** 뷰어의 새로고침(↻). 저장본을 건너뛰고 사이트에서 이 화를 다시 읽는다. */
    fun reload() {
        state.chapter?.url?.let { load(it, forceNetwork = true) }
    }

    fun clearError() {
        if (state.error != null || state.errorInfo != null) state = state.copy(error = null, errorInfo = null)
    }

    // ------------------------------------------------------------ 이어보기 · 최근 기록

    suspend fun loadPosition(chapterUrl: String): ReaderPositionStore.Position? =
        positionStore.load(chapterUrl)

    /** 이어보기 위치와 최근 기록을 함께 남긴다. */
    suspend fun savePosition(chapterUrl: String, title: String, index: Int, total: Int) {
        positionStore.save(chapterUrl, index, total)
        positionStore.remember(chapterUrl, title, index, total)
        refreshRecent()
    }

    suspend fun recentChapters(): List<ReaderPositionStore.RecentChapter> = positionStore.recent()

    suspend fun refreshRecent() {
        recent = positionStore.recent()
    }

    /** 최근 기록에서 한 화를 지운다(이어보기 위치도 함께). */
    fun forget(chapterUrl: String) {
        viewModelScope.launch {
            positionStore.forget(chapterUrl)
            refreshRecent()
        }
    }

    /** 화면 테스트나 ui 작업용으로 현재 화를 직접 넣을 때. */
    fun showChapter(chapter: ComicChapter) {
        imageSizes.clear()
        state = state.copy(loading = false, error = null, errorInfo = null, chapter = chapter)
    }

    // ------------------------------------------------------------ 즐겨찾기 · 보관함

    /** 지금 화가 즐겨찾기에 있는지. [favorites]를 읽으므로 바뀌면 화면도 다시 그려진다. */
    fun isFavorite(chapterUrl: String?): Boolean =
        chapterUrl != null && favorites.any { it.url == chapterUrl }

    fun isFinished(chapterUrl: String?): Boolean =
        chapterUrl != null && library.any { it.url == chapterUrl && it.finished }

    /** 즐겨찾기를 켜고 끈다. [onResult]로 지금 상태(true=담김)를 알려 준다. */
    fun toggleFavorite(url: String, title: String, onResult: (Boolean) -> Unit = {}) {
        if (url.isBlank()) return
        viewModelScope.launch {
            val nowFavorite = runCatching { favoritesStore.toggleFavorite(url, title) }.getOrDefault(false)
            onResult(nowFavorite)
        }
    }

    fun removeFavorite(url: String) {
        viewModelScope.launch { runCatching { favoritesStore.removeFavorite(url) } }
    }

    /** 보관함에서 지운다(즐겨찾기는 그대로). */
    fun removeFromLibrary(url: String) {
        viewModelScope.launch { runCatching { favoritesStore.removeFromLibrary(url) } }
    }

    /**
     * 보관함을 통째로 비운다. **즐겨찾기와 오프라인 저장 화는 지우지 않는다.**
     *
     * [alsoClearRecent]가 true면 최근 기록(최근 탭)도 함께 비운다. 이어보기 위치(`pos_*`)는 코어가
     * 남겨 두므로, 비운 뒤 그 화를 다시 열면 보던 자리에서 이어진다. 비운 뒤 새로 읽는 작품만
     * 다시 보관함에 쌓인다(코어 `touchLibrary`).
     */
    fun clearLibrary(alsoClearRecent: Boolean = true) {
        viewModelScope.launch {
            runCatching { favoritesStore.clearLibrary() }
            if (alsoClearRecent) {
                runCatching { positionStore.clearRecent() }
                refreshRecent()
            }
        }
    }

    // ------------------------------------------------------------ P2-2 보관함 검색·필터·정렬

    /** 보관함 필터 상태를 통째로 바꾸고 바로 저장한다(검색어는 다듬어서 보관). */
    fun updateLibraryFilter(state: LibraryFilterState) {
        val normalized = LibraryUiModel.normalize(state)
        if (libraryFilter == normalized) return
        libraryFilter = normalized
        libraryFilterStore.set(normalized)
    }

    /** 보관함 검색어만 바꾼다(빈 값·공백뿐이면 검색 없음). */
    fun setLibraryQuery(query: String) {
        updateLibraryFilter(LibraryUiModel.withQuery(libraryFilter, query))
    }

    /** 보관함 읽음 상태 필터를 고른다(전체·안 읽음·읽음·읽는 중·완결). */
    fun chooseLibraryReadFilter(filter: LibraryReadFilter) {
        updateLibraryFilter(LibraryUiModel.withReadFilter(libraryFilter, filter))
    }

    /** 「다운로드 완료」 토글을 켜고 끈다. */
    fun toggleLibraryDownloadedOnly() {
        updateLibraryFilter(LibraryUiModel.withToggle(libraryFilter, LibraryToggle.DOWNLOADED))
    }

    /** 「즐겨찾기」 토글을 켜고 끈다. */
    fun toggleLibraryFavoritesOnly() {
        updateLibraryFilter(LibraryUiModel.withToggle(libraryFilter, LibraryToggle.FAVORITES))
    }

    /** 보관함 정렬을 바꾼다(최근 읽은 순·제목 순). */
    fun chooseLibrarySort(sort: LibrarySort) {
        updateLibraryFilter(LibraryUiModel.withSort(libraryFilter, sort))
    }

    /** 보관함 검색어·필터·정렬을 모두 기본값으로 되돌린다(빈 결과의 「필터 초기화」). */
    fun resetLibraryFilter() {
        updateLibraryFilter(LibraryUiModel.reset())
    }

    fun setFinished(url: String, title: String, finished: Boolean, onResult: () -> Unit = {}) {
        if (url.isBlank()) return
        viewModelScope.launch {
            runCatching { favoritesStore.setFinished(url, finished, title) }
            onResult()
        }
    }

    /** 끝까지 읽었을 때 보관함에 완독으로 남긴다(이미 완독이면 아무 일도 하지 않는다). */
    fun markFinishedIfNeeded(url: String, title: String) {
        if (url.isBlank() || isFinished(url)) return
        viewModelScope.launch { runCatching { favoritesStore.markFinished(url, title) } }
    }

    override fun onCleared() {
        // 앱(액티비티)을 벗어날 때 미리 받아 둔 임시 캐시도 함께 비운다.
        // 오프라인 저장 화(filesDir/downloaded_chapters)는 그대로 남는다.
        preloader.clearTempCache()
        super.onCleared()
    }

    // ------------------------------------------------------------ 설정

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsStore.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsStore.setLanguage(language) }
    }

    /**
     * 다음에 열 화의 기본 읽기 모드로 저장한다(홈 설정에서만 바꾼다).
     * 마지막으로 쓴 모드([AppSettings.lastMode])도 함께 바꿔, 홈에서 고른 기본 모드가
     * 바로 다음에 여는 화부터 적용되게 한다.
     */
    fun setDefaultMode(mode: ReaderMode) {
        viewModelScope.launch {
            settingsStore.setDefaultMode(mode)
            settingsStore.setLastReaderMode(mode)
        }
    }

    /**
     * 뷰어에서 고른 읽기 모드. 새 화·다음 화·앱을 다시 켠 뒤에도 이 모드로 시작하도록
     * 메모리([sessionMode])와 저장소([AppSettings.lastMode])에 함께 남긴다.
     */
    fun chooseModeForSession(mode: ReaderMode) {
        sessionMode = mode
        viewModelScope.launch { settingsStore.setLastReaderMode(mode) }
    }

    fun setSplitOrder(order: HalfOrder) {
        viewModelScope.launch { settingsStore.setSplitOrder(order) }
    }

    fun setHideSmallImages(hide: Boolean) {
        viewModelScope.launch { settingsStore.setHideSmallImages(hide) }
    }

    /** 본문 회전을 저장한다. 다음 화를 열거나 앱을 다시 켜도 같은 각도로 시작한다. */
    fun setRotation(degrees: Int) {
        viewModelScope.launch { settingsStore.setRotation(degrees) }
    }

    fun setKeepScreenOn(keep: Boolean) {
        viewModelScope.launch { settingsStore.setKeepScreenOn(keep) }
    }

    fun setTapZoneGuide(show: Boolean) {
        viewModelScope.launch { settingsStore.setTapZoneGuide(show) }
    }

    /**
     * 화면 선명화 단계를 바꾸고 바로 저장한다. 설정 시트에서 고른 즉시 뷰어에 반영된다
     * (이미지를 다시 받지 않고 GPU가 그릴 때 처리하므로 화를 다시 열 필요가 없다).
     */
    fun chooseSharpeningLevel(level: SharpeningLevel) {
        if (sharpeningLevel == level) return
        sharpeningLevel = level
        // apply()는 메모리에 먼저 반영하고 디스크 쓰기는 백그라운드로 넘긴다(화면 끊김 없음).
        sharpeningStore.setLevel(level)
    }

    /**
     * 화면 방향을 바꾸고 바로 저장한다. 뷰어가 즉시 `requestedOrientation`에 반영하므로
     * 화면이 그 자리에서 돌아가고(또는 고정되고), 다음 화·앱을 다시 켠 뒤에도 같은 방향으로 시작한다.
     */
    fun chooseScreenOrientation(orientation: ScreenOrientation) {
        if (screenOrientation == orientation) return
        screenOrientation = orientation
        orientationStore.set(orientation)
    }

    /** 자동 스크롤 속도를 바꾸고 바로 저장한다(돌고 있는 자동 스크롤은 다음 프레임부터 새 속도를 쓴다). */
    fun chooseAutoScrollSpeed(speed: AutoScrollSpeed) {
        if (autoScrollSpeed == speed) return
        autoScrollSpeed = speed
        readerUxStore.setAutoScrollSpeed(speed)
    }

    /** 터치 영역 프리셋을 바꾸고 바로 저장한다(기본값은 기존 동작 그대로). */
    fun chooseTapZonePreset(preset: TapZonePreset) {
        if (tapZonePreset == preset) return
        tapZonePreset = preset
        readerUxStore.setTapZonePreset(preset)
    }

    /**
     * 야간 색온도를 바꾸고 바로 저장한다. 범위는 0~100%로 잘라 저장하고,
     * 0%면 뷰어가 오버레이를 아예 그리지 않는다(원본과 픽셀 동일).
     */
    fun chooseNightWarmth(percent: Int) {
        val clamped = ReaderUxModel.clampNightWarmth(percent)
        if (nightWarmth == clamped) return
        nightWarmth = clamped
        readerUxStore.setNightWarmth(clamped)
    }

    // ------------------------------------------------------------ 다음 화 미리 받기

    /**
     * 다음 화를 미리 받아 두었는지. 코어의 [NextChapterPreloader.prefetchedChapters]를 읽기만 한다
     * (코어는 건드리지 않는다). 값이 바뀌어도 자동으로 다시 그려지지는 않으므로 뷰어가 가끔 확인한다.
     */
    fun isChapterPrefetched(url: String?): Boolean =
        !url.isNullOrBlank() && url in preloader.prefetchedChapters

    /** 다음 화를 다시 미리 받아 둔다(임시 캐시를 비운 뒤 뷰어로 돌아왔을 때). */
    fun prefetchNext(url: String?) {
        preloader.prefetch(url)
    }

    /**
     * 미리 받아 둔 임시 캐시를 모두 비운다(프리로드 취소 + Coil 메모리·디스크 캐시).
     * 뷰어를 떠나거나 앱이 백그라운드로 갈 때 부른다. 저장해 둔 화는 지우지 않는다.
     */
    fun clearTempCache() {
        preloader.clearTempCache()
    }

    // ------------------------------------------------------------ 화 저장(오프라인)

    /**
     * 지금 화를 앱 안에 저장한다. 이미 받는 중이면 코어가 무시한다.
     * 백그라운드에서도 이어지도록 저장 창구가 포그라운드 서비스를 함께 깨운다.
     */
    fun downloadChapter(chapter: ComicChapter) {
        downloads.downloadChapter(chapter)
    }

    /** 받는 중인 화를 멈춘다(반쯤 받은 임시 파일은 코어가 지운다). */
    fun cancelDownload(url: String) {
        downloads.cancelChapterDownload(url)
    }

    /**
     * 차단(브라우저 확인) 때문에 실패한 화를 **지금 다시** 저장한다.
     *
     * 실패 기록을 먼저 지우고(코어 `clearIssue`) 저장을 걸어, 안내 카드가 같은 문제로 다시 뜨지 않게 한다.
     * 사용자가 브라우저에서 이미 통과했으면 코어가 쿠키 브리지로 그 세션을 실어 보낸다.
     */
    fun retryDownload(chapter: ComicChapter) {
        val url = chapter.url.trim()
        if (url.isEmpty()) return
        downloadStore.clearIssue(url)
        downloads.downloadChapter(chapter)
    }

    /**
     * 뷰어의 「브라우저로 열기」. 그 주소를 홈의 브라우저 창으로 넘기고, 이 화를 다시 저장할 대상으로 기억한다.
     *
     * 캡차를 자동으로 풀지 않는다 — 사용자가 브라우저에서 **직접** 통과한 세션을 다시 쓰는 흐름이다.
     * [chapter]가 null이면 브라우저만 연다(다른 화의 차단 안내라 다시 저장할 화를 들고 있지 않을 때).
     */
    fun requestBrowserForDownload(chapter: ComicChapter?, url: String) {
        val target = url.trim().takeIf { it.isNotEmpty() } ?: chapter?.url?.trim().orEmpty()
        if (target.isEmpty()) return
        browserRetryChapter = chapter
        browserRetryDigChapter = null
        browserRequest = target
    }

    /** 홈이 브라우저 열기 요청을 한 번 처리하고 지운다. */
    fun consumeBrowserRequest(): String? {
        val url = browserRequest
        browserRequest = null
        return url
    }

    /**
     * 브라우저 창을 닫았을 때, 차단됐던 화가 있으면 세션을 새로 쓰게 한 번 다시 저장한다.
     *
     * @return 실제로 다시 저장을 걸었으면 그 화(안내 문구를 띄우는 데 쓴다), 아니면 null.
     */
    fun retryDownloadAfterBrowser(): ComicChapter? {
        val chapter = browserRetryChapter ?: return null
        browserRetryChapter = null
        downloadStore.clearIssue(chapter.url)
        downloads.downloadChapter(chapter)
        return chapter
    }

    /**
     * 저장 속도를 바꾼다(코어가 범위를 잘라 내고 `kkabi_download`에 저장한다).
     * 넘기지 않은 값은 그대로 둔다.
     */
    fun updateDownloadConfig(
        globalConcurrency: Int? = null,
        hostConcurrency: Int? = null,
        hostRequestsPerSecond: Double? = null
    ) {
        val current = downloads.downloadConfig.current()
        downloadConfig = downloads.updateDownloadSettings(
            current.copy(
                globalConcurrency = globalConcurrency ?: current.globalConcurrency,
                hostConcurrency = hostConcurrency ?: current.hostConcurrency,
                hostRequestsPerSecond = hostRequestsPerSecond ?: current.hostRequestsPerSecond
            )
        )
    }

    /** 설정 시트를 열 때처럼, 저장된 값을 다시 읽어 화면을 맞춘다. */
    fun refreshDownloadConfig() {
        downloadConfig = downloads.downloadConfig.current()
    }

    /**
     * P0-1 전체 데이터 백업/복원이 끝난 뒤 화면 상태를 다시 읽는다.
     *
     * 설정·즐겨찾기·보관함은 DataStore 흐름([settings]·[favorites]·[library])이 자동 반영되지만,
     * 최근 기록([recent])은 따로 읽어야 해서 여기서 한 번 새로 읽는다.
     */
    fun reloadAfterBackup() {
        viewModelScope.launch { refreshRecent() }
    }

    /** 저장해 둔 화를 지운다. */
    fun deleteDownload(url: String) {
        downloadStore.deleteChapter(url)
    }

    // ------------------------------------------------------------ P1 영속 다운로드 큐

    /** 최근 큐 안내 배너를 닫는다. */
    fun dismissDigNotice() {
        digNotice = null
    }

    /** 큐를 일시정지한다(지금 진행 중인 회차의 현재 패스는 끝낸다). */
    fun pauseDigQueue() {
        downloads.pauseDigQueue()
    }

    /** 큐를 다시 시작한다(저장 공간을 비운 뒤·도메인 변경 뒤 「계속」에서 부른다). */
    fun resumeDigQueue() {
        digNotice = null
        downloads.resumeDigQueue()
    }

    /** 회차 동시성(화면 선택지 2~3)을 바꾼다. */
    fun setDigChapterConcurrency(value: Int) {
        downloads.setDigChapterConcurrency(value)
    }

    /** 큐 항목 하나를 취소한다(받은 검증 파일은 남는다). */
    fun cancelDigItem(url: String) {
        downloads.cancelDigItem(url)
    }

    /** 실패·차단·취소된 항목을 다시 시도한다. */
    fun retryDigItem(url: String) {
        if (downloads.retryDigItem(url)) digNotice = null
    }

    /** 누락·손상 장만 다시 받는다(정상 파일은 건너뛴다). */
    fun retryMissingDigItem(url: String) {
        if (downloads.retryMissingDigItem(url)) digNotice = null
    }

    /** 큐에서 항목을 없앤다(완료된 최종 폴더는 남긴다). */
    fun removeDigItem(url: String) {
        downloads.removeDigItem(url)
    }

    /** 지금 화를 P1 저장 큐에 넣는다(중복 회차는 코어가 건너뛴다). */
    fun enqueueDigChapter(chapter: ComicChapter) {
        downloads.enqueueDig(listOf(DigEnqueueRequest(url = chapter.url, chapter = chapter)))
    }

    /** 저장해 둔 이미지의 디코딩 실패(손상 파일)를 큐에 알려 그 장만 다시 받게 한다(인덱스는 0부터). */
    fun reportDigImageDecodeFailure(url: String, index: Int) {
        downloads.reportDigImageDecodeFailure(url, index)
    }

    /**
     * 설정에서 주소가 바뀐 뒤, 옛 주소로 대기 중인 항목이 있으면 도메인 변경 안내를 띄운다.
     * `ApiSettings.originRevision()`이 올라간 시점에 설정 시트가 부른다.
     */
    fun onApiOriginChanged() {
        val pending = DigUiModel.pendingDomainChanges(downloads.digQueue.snapshot.value) { parserId, targetKey ->
            when {
                parserId.equals("cookmana", true) || targetKey == "comic_cook_page_origin" ->
                    ApiSettings.cookOrigin()

                parserId.equals("kmana", true) || targetKey == "comic_k_page_origin" ->
                    ApiSettings.kmanaOrigin()

                parserId.equals("marumaru", true) || targetKey == "novel_site_origin" ->
                    ApiSettings.marumaruOrigin()

                else -> null
            }
        }
        pending.firstOrNull()?.let { digNotice = DigNotice.DomainChanged(it) }
    }

    /**
     * 큐 항목의 「브라우저로 열기」. 브라우저 창을 연 뒤 돌아오면 같은 회차를 다시 시도하도록 기억한다.
     * [chapterUrl]은 큐 항목 주소, [browserUrl]은 브라우저로 열어 확인을 통과할 주소다.
     */
    fun requestBrowserForDigQueue(chapterUrl: String, browserUrl: String) {
        val target = browserUrl.trim().ifEmpty { chapterUrl.trim() }
        if (target.isEmpty()) return
        browserRetryChapter = null
        browserRetryDigChapter = chapterUrl.trim()
        browserRequest = target
    }

    /** 브라우저 창을 닫았을 때, 큐 항목이었으면 그 회차를 한 번 다시 시도한다. */
    fun retryDigAfterBrowser(): String? {
        val chapterUrl = browserRetryDigChapter ?: return null
        browserRetryDigChapter = null
        val item = downloads.digQueue.snapshot.value.items.firstOrNull {
            it.url == chapterUrl || it.id == chapterUrl
        }
        val target = item?.url ?: chapterUrl
        return if (downloads.retryDigItem(target)) target else null
    }

    /** 작품 폴더의 저장본을 한 번에 지운다. */
    fun deleteDownloadFolder(urls: List<String>) {
        downloadStore.deleteChapters(urls)
    }

    /** [url]의 화를 다 받아 두었는지. */
    fun isDownloaded(url: String?): Boolean =
        !url.isNullOrBlank() && downloadStore.isDownloaded(url)

    // ------------------------------------------------------------ 공유(Quick Share) 내보내기

    /**
     * 저장된 작품 폴더를 ZIP 하나로 만들어 [onResult]로 넘긴다.
     *
     * 화면은 결과가 [ShareExportResult.Ready]면 시스템 공유 시트(삼성 Quick Share 포함)를 열고,
     * [ShareExportResult.Empty]·[ShareExportResult.Failed]면 그 문장을 스낵바에 그대로 쓴다.
     *
     * 파일은 앱 캐시(`cacheDir/share_exports/`)에 만들고, 이미지는 원본 파일에서 ZIP으로 그대로 흘려보낸다
     * (다시 받지 않고, 메모리에 통째로 올리지도 않는다). 회차 순서는 폴더가 보여 준 순서 그대로다.
     */
    fun exportComicSeries(folder: SeriesFolder, onResult: (ShareExportResult) -> Unit = {}) {
        viewModelScope.launch {
            val result = runCatching {
                downloads.comicShare.exportSeries(folder.title, folder.chapters.map { it.url })
            }.getOrElse { error ->
                ShareExportResult.Failed(error.message?.takeIf { it.isNotBlank() } ?: "ZIP 파일을 만들지 못했어요.")
            }
            onResult(result)
        }
    }

    /** 저장된 회차 하나를 ZIP으로 만든다(이미지 이름은 `001.jpg`처럼 번호만). */
    fun exportComicChapter(chapter: DownloadedChapterSummary, onResult: (ShareExportResult) -> Unit = {}) {
        viewModelScope.launch {
            val result = runCatching {
                downloads.comicShare.exportChapter(chapter.url)
            }.getOrElse { error ->
                ShareExportResult.Failed(error.message?.takeIf { it.isNotBlank() } ?: "ZIP 파일을 만들지 못했어요.")
            }
            onResult(result)
        }
    }

    // ------------------------------------------------------------ 회차 묶음 저장(5·10·20·50·100화)

    /**
     * 지금 화부터 [count]화를 한 번에 저장한다.
     * 이미 같은 화·같은 화 수로 받고 있으면 코어가 무시하고, 다른 화 수면 앞 묶음을 멈추고 새로 시작한다.
     */
    fun startBatchDownload(chapter: ComicChapter, count: Int) {
        downloads.startComicBatch(chapter, count)
    }

    /** 받던 묶음을 멈춘다(이미 받은 화는 남는다). */
    fun cancelBatchDownload() {
        downloads.cancelComicBatch()
    }

    // ------------------------------------------------------------ 다 본 저장 회차 자동 삭제

    /** 자동 삭제 스위치를 바꾼다(코어가 저장하고, 화면이 바로 따라간다). */
    fun setAutoDeleteChapters(enabled: Boolean) {
        purge.autoDeleteEnabled = enabled
        autoDeleteOn = purge.autoDeleteEnabled
    }

    /** 뷰어가 마지막 페이지에 닿았을 때 부른다(다 본 저장 회차를 벗어날 때 지우기 위해 표시). */
    fun noteChapterViewed(url: String?) {
        val key = url?.trim()
        if (key.isNullOrEmpty()) return
        purge.noteViewed(key)
    }

    /**
     * 뷰어를 닫는다. 지금 화를 벗어나고 미뤄 둔 화를 한 번 더 정리한 뒤,
     * 이번에 지운 회차 제목들을 메인 스레드에서 [onDone]으로 돌려준다.
     */
    fun leaveReader(onDone: (List<String>) -> Unit = {}) {
        val current = state.chapter?.url
        viewModelScope.launch {
            val purged = withContext(Dispatchers.IO) {
                val titles = ArrayList<String>()
                purge.onLeaveChapter(current)?.let { titles.add(it) }
                titles.addAll(purge.purgePending())
                titles
            }
            onDone(purged)
        }
    }

    // ------------------------------------------------------------ 이미지 크기

    /** 이미지를 받았을 때 뷰어가 알려 준다. 반반 모드 분할과 소형 이미지 판정에 쓴다. */
    fun onImageSize(index: Int, size: ImageSize) {
        if (!size.isValid) return
        if (imageSizes[index] != size) imageSizes[index] = size
    }
}
