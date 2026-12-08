package com.kkabi.comicviewer.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kkabi.comicviewer.core.ChapterDownloadStore
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ComicRepository
import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.DownloadedChapterSummary
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.core.ImageSize
import com.kkabi.comicviewer.core.NextChapterPreloader
import com.kkabi.comicviewer.core.ReaderPositionStore
import com.kkabi.comicviewer.ui.data.AppSettings
import com.kkabi.comicviewer.ui.data.SettingsStore
import com.kkabi.comicviewer.ui.i18n.AppLanguage
import com.kkabi.comicviewer.ui.theme.ThemeMode
import com.kkabi.comicviewer.ui.viewer.ReaderMode
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 만화 화면의 상태와 동작을 담당한다. 홈(보관함)과 뷰어가 같은 인스턴스를 함께 쓴다.
 *
 * - 화면은 [state]로 뷰어를, [settings]로 테마·언어·기본 모드를, [favorites]·[library]·[recent]로 목록을 그린다.
 * - 코어(추출·프리로드·이어보기·즐겨찾기)는 모두 여기서 처리하므로 ui는 신경 쓰지 않아도 된다.
 * - 이미지 크기는 뷰어가 받은 대로 [onImageSize]로 알려 주고, 반반 모드는 [imageSizes]로 분할을 계산한다.
 */
class ReaderViewModel(application: Application) : AndroidViewModel(application) {

    /**
     * 화 하나를 앱 내부 저장소에 받아 두는 저장소(오프라인 보관함).
     * [ComicRepository]에 넘겨서, 저장해 둔 화는 네트워크 없이 바로 열린다.
     */
    private val downloadStore = ChapterDownloadStore(application)
    private val repository = ComicRepository(downloadStore = downloadStore)
    private val positionStore = ReaderPositionStore(application)
    private val preloader = NextChapterPreloader(application, repository)
    private val favoritesStore = FavoritesStore(application)
    private val settingsStore = SettingsStore(application)

    var state by mutableStateOf(ReaderUiState())
        private set

    /** 테마·언어·기본 읽기 모드·반반모드 방향. DataStore 값이 바뀌면 자동으로 따라간다. */
    var settings by mutableStateOf(AppSettings())
        private set

    var favorites by mutableStateOf<List<FavoritesStore.Favorite>>(emptyList())
        private set

    var library by mutableStateOf<List<FavoritesStore.LibraryEntry>>(emptyList())
        private set

    var recent by mutableStateOf<List<ReaderPositionStore.RecentChapter>>(emptyList())
        private set

    /** 지금 화에서 크기를 확인한 이미지들(번호 → 픽셀 크기). 반반 모드 분할과 소형 이미지 판정에 쓴다. */
    val imageSizes = mutableStateMapOf<Int, ImageSize>()

    /** 화 주소별 저장(다운로드) 진행 상태. 없으면 처음 받기 상태다. */
    val downloadStates: StateFlow<Map<String, DownloadState>> = downloadStore.states

    /** 저장해 둔 화 목록(최근에 받은 것부터). 홈의 "저장됨" 탭이 그대로 그린다. */
    val downloadedChapters: StateFlow<List<DownloadedChapterSummary>> = downloadStore.downloadedList

    /**
     * 이번 실행에서 마지막으로 고른 읽기 모드. 뷰어에서 모드를 바꾸면 다음 화도 이 모드로 연다.
     * 저장하지는 않는다 — 앱을 다시 켜면 저장된 [AppSettings.defaultMode]로 시작하고,
     * 홈 설정의 "기본 읽기 모드"를 뷰어 조작이 조용히 덮어쓰지 않게 하기 위해서다.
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
        viewModelScope.launch {
            state = state.copy(urlInput = target, loading = true, error = null)
            repository.loadChapter(target, forceNetwork = forceNetwork)
                .onSuccess { chapter ->
                    imageSizes.clear()
                    state = state.copy(loading = false, chapter = chapter, error = null)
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
                        }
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
        if (state.error != null) state = state.copy(error = null)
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
        state = state.copy(loading = false, error = null, chapter = chapter)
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
     * 뷰어 안에서 고른 모드는 [sessionMode]에만 남아 이번 실행 동안 이어진다.
     */
    fun setDefaultMode(mode: ReaderMode) {
        viewModelScope.launch { settingsStore.setDefaultMode(mode) }
    }

    /** 뷰어에서 고른 읽기 모드. 새 화를 열 때 이 모드로 시작한다(저장은 하지 않는다). */
    fun chooseModeForSession(mode: ReaderMode) {
        sessionMode = mode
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

    /** 지금 화를 앱 안에 저장한다. 이미 받는 중이면 코어가 무시한다. */
    fun downloadChapter(chapter: ComicChapter) {
        downloadStore.downloadChapter(chapter)
    }

    /** 받는 중인 화를 멈춘다(반쯤 받은 임시 파일은 코어가 지운다). */
    fun cancelDownload(url: String) {
        downloadStore.cancelDownload(url)
    }

    /** 저장해 둔 화를 지운다. */
    fun deleteDownload(url: String) {
        downloadStore.deleteChapter(url)
    }

    /** [url]의 화를 다 받아 두었는지. */
    fun isDownloaded(url: String?): Boolean =
        !url.isNullOrBlank() && downloadStore.isDownloaded(url)

    // ------------------------------------------------------------ 이미지 크기

    /** 이미지를 받았을 때 뷰어가 알려 준다. 반반 모드 분할과 소형 이미지 판정에 쓴다. */
    fun onImageSize(index: Int, size: ImageSize) {
        if (!size.isValid) return
        if (imageSizes[index] != size) imageSizes[index] = size
    }
}
