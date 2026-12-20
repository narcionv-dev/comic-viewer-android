package com.kkabi.comicviewer.ui.novel

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kkabi.comicviewer.core.NovelExtractor
import com.kkabi.comicviewer.core.ReadPurgeController
import com.kkabi.comicviewer.core.SharedBooleanPrefs
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.export.NovelShareFormat
import com.kkabi.comicviewer.core.export.ShareExportResult
import com.kkabi.comicviewer.ui.error.ErrorUi
import com.kkabi.comicviewer.ui.viewer.ScreenOrientation
import com.kkabi.comicviewer.ui.viewer.ScreenOrientationSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 소설 화면이 그리는 상태. */
data class NovelUiState(
    val urlInput: String = "",
    val loading: Boolean = false,
    val chapter: NovelChapterView? = null,
    val error: NovelError? = null,
    /**
     * 마지막으로 열지 못한 화의 주소. 리더가 "브라우저에서 열기"로 빠져나가는 데 쓴다.
     * 성공하거나 사용자가 오류를 닫으면 null.
     */
    val failedUrl: String? = null,
    /** 그 실패가 "브라우저로 열어야만 하는" 사이트(자바스크립트 전용 뷰어) 때문인지. */
    val failedNeedsBrowser: Boolean = false,
    /** P0-2 오류 분류(원인·재시도 가능 여부·권장 대기·가려진 요약). 오류가 없으면 null. */
    val errorInfo: ViewerError? = null
) {
    val hasChapter: Boolean get() = chapter != null
}

/**
 * 소설 탭과 소설 리더의 상태·동작.
 *
 * 만화 쪽 [com.kkabi.comicviewer.ui.ReaderViewModel]과 나란히 두어, 한 화면이 만화와 소설을
 * 섞지 않게 한다. core 연동은 [NovelService] 하나로만 하므로, core가 들어오면 이 클래스는 그대로다.
 *
 * - [open]은 **저장본을 먼저** 읽고, 없을 때만 사이트에서 뽑는다(오프라인으로도 저장한 화는 열린다).
 * - 표시 설정은 [NovelSettingsStore]에 바로 저장한다(앱을 다시 켜도 유지).
 * - 끝까지 본 화의 저장본은 화를 벗어날 때 지운다([NovelReadTracker], 만화와 같은 자동 삭제 스위치).
 * - 내보내기는 SAF 런처가 이름을 정하는 동안 [prepareExport]로 만든 [NovelExportPlan]을 들고 있다가
 *   `uri`가 돌아오면 [writeExport]로 쓴다.
 */
class NovelViewModel(application: Application) : AndroidViewModel(application) {

    /** 소설 기능의 core 연결 지점. core가 들어오면 [NovelServices] 한 줄만 바뀐다. */
    private val service = NovelServices.current(application)
    private val settingsStore = NovelSettingsStore(application)
    private val recentStore = NovelRecentStore(application)

    /**
     * 화면 방향 고정(자동·세로·가로)의 저장 창구. 만화 뷰어와 같은
     * `SharedPreferences("kkabi_reader")`의 `reader_screen_orientation`을 쓴다.
     */
    private val orientationStore = ScreenOrientationSettings.create(application)

    /** 끝까지 본 화 표시. 화면(페이지 모드의 마지막 페이지)이 알려 준다. */
    private val readTracker = NovelReadTracker()

    /** 만화와 같은 자동 삭제 스위치(`kkabi_reader`). 소설 저장본도 이 스위치를 따른다. */
    private val autoDeletePrefs = SharedBooleanPrefs(application)

    var state by mutableStateOf(NovelUiState())
        private set

    /** 소설 리더 표시 설정(글자 크기·줄 간격·여백·배경). 바꾸면 바로 저장된다. */
    var settings by mutableStateOf(settingsStore.load())
        private set

    /**
     * 화면 방향 고정(자동·세로 고정·가로 고정). 만화 뷰어와 같은 값을 함께 쓴다.
     * 소설 리더가 이 값을 액티비티 `requestedOrientation`에 그대로 반영하고, 리더를 닫으면 자동으로 돌아간다.
     */
    var screenOrientation by mutableStateOf(orientationStore.current())
        private set

    /** 최근에 연 소설 회차. */
    var recent by mutableStateOf(recentStore.load())
        private set

    /**
     * 소설 리더에서 막혔을 때 "브라우저 탭으로 이 주소를 열어 달라"는 요청.
     * 홈(소설 구역)이 한 번 읽고 [consumeBrowserRequest]로 지운다.
     */
    var browserRequest by mutableStateOf<String?>(null)
        private set

    /** 저장된 작품 폴더 목록(core 저장소의 흐름을 그대로 구독한다). */
    val library: StateFlow<List<NovelSeriesView>> = service.library

    /** 묶음 저장(5·10·20·50·100화) 진행 상황. */
    val batchProgress: StateFlow<NovelBatchProgress?> = service.progress

    fun onUrlChange(value: String) {
        state = state.copy(urlInput = value)
    }

    fun clearError() {
        if (state.error != null || state.errorInfo != null) state = state.copy(error = null, errorInfo = null)
    }

    /** 열지 못한 화 안내(리더의 "브라우저에서 열기" 카드)를 닫는다. */
    fun dismissFailure() {
        if (state.error != null || state.failedUrl != null || state.errorInfo != null) {
            state = state.copy(error = null, failedUrl = null, failedNeedsBrowser = false, errorInfo = null)
        }
    }

    /**
     * 열지 못한 화([NovelUiState.failedUrl])를 다시 연다(P0-2 재시도 버튼).
     * 성공하면 [NovelUiState.chapter]가 바뀌어 리더가 그 화를 보여 준다.
     */
    fun retryFailed() {
        val target = state.failedUrl?.trim().orEmpty()
        if (target.isEmpty() || state.loading) return
        open(target)
    }

    /**
     * 회차를 연다. 저장해 둔 화가 있으면 그것을 쓰고(네트워크 없이), 없으면 [NovelService.extract]로 뽑는다.
     * 성공하면 [onReady]에 화를 넘긴다(홈은 리더로 이동).
     */
    fun open(url: String = state.urlInput, onReady: (NovelChapterView) -> Unit = {}) {
        val target = url.trim()
        if (target.isEmpty()) {
            state = state.copy(error = NovelError.EmptyInput)
            return
        }
        if (state.loading) return
        viewModelScope.launch {
            state = state.copy(urlInput = target, loading = true, error = null, failedUrl = null, failedNeedsBrowser = false, errorInfo = null)
            val saved = runCatching {
                withContext(Dispatchers.IO) { service.loadSaved(target) }
            }.getOrNull()

            val chapter = saved ?: runCatching {
                withContext(Dispatchers.IO) { service.extract(target) }
            }.getOrElse { error ->
                state = state.copy(
                    loading = false,
                    error = toNovelError(error),
                    failedUrl = target,
                    failedNeedsBrowser = needsBrowser(error),
                    errorInfo = ErrorUi.viewerErrorOf(error, target)
                )
                return@launch
            }

            state = state.copy(loading = false, chapter = chapter, error = null, failedUrl = null, failedNeedsBrowser = false, errorInfo = null)
            rememberRecent(chapter)
            onReady(chapter)
        }
    }

    /**
     * 브라우저에서 "소설로 열기"를 눌렀을 때.
     *
     * 브라우저가 그린 [renderedHtml]에 본문이 충분하면 그것으로 바로 열고(SPA 사이트도 열린다),
     * 비었거나 부족하면 [open]과 같은 폴백(저장본 → 사이트 원본)으로 넘어간다.
     */
    fun openFromBrowser(
        url: String,
        renderedHtml: String?,
        onReady: (NovelChapterView) -> Unit = {}
    ) {
        val target = url.trim()
        if (target.isEmpty()) {
            state = state.copy(error = NovelError.EmptyInput)
            return
        }
        if (state.loading) return
        viewModelScope.launch {
            state = state.copy(urlInput = target, loading = true, error = null, failedUrl = null, failedNeedsBrowser = false, errorInfo = null)
            val chapter = runCatching {
                withContext(Dispatchers.IO) { service.openFromRenderedHtml(target, renderedHtml) }
            }.getOrElse { error ->
                state = state.copy(
                    loading = false,
                    error = toNovelError(error),
                    failedUrl = target,
                    failedNeedsBrowser = needsBrowser(error),
                    errorInfo = ErrorUi.viewerErrorOf(error, target)
                )
                return@launch
            }

            state = state.copy(loading = false, chapter = chapter, error = null, failedUrl = null, failedNeedsBrowser = false, errorInfo = null)
            rememberRecent(chapter)
            onReady(chapter)
        }
    }

    /** 리더에서 막힌 화를 브라우저 탭으로 넘겨 달라고 요청한다(홈이 받아 연다). */
    fun requestBrowserOpen(url: String) {
        browserRequest = url.trim().takeIf { it.isNotEmpty() }
    }

    /** 홈이 요청을 한 번 처리하고 지운다. */
    fun consumeBrowserRequest(): String? {
        val url = browserRequest
        browserRequest = null
        return url
    }

    /** 이전 화. */
    fun openPrev(onReady: (NovelChapterView) -> Unit = {}) {
        state.chapter?.prevUrl?.let { open(it, onReady) }
    }

    /** 다음 화. */
    fun openNext(onReady: (NovelChapterView) -> Unit = {}) {
        state.chapter?.nextUrl?.let { open(it, onReady) }
    }

    /** 화면 테스트·미리보기용으로 화를 직접 넣는다. */
    fun showChapter(chapter: NovelChapterView) {
        state = state.copy(loading = false, error = null, errorInfo = null, chapter = chapter)
        rememberRecent(chapter)
    }

    // ------------------------------------------------------------ 저장(오프라인)

    /** 지금 화를 저장한다. 성공 여부를 [onResult]로 돌려준다. */
    fun saveChapter(chapter: NovelChapterView, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = runCatching {
                withContext(Dispatchers.IO) { service.save(chapter) }
            }.isSuccess
            onResult(ok)
        }
    }

    /** 지금 화부터 5·10·20·50·100화 묶음 저장. 진행 상황은 [batchProgress]로 흐른다. */
    fun saveBatch(chapter: NovelChapterView, count: Int) {
        service.startBatch(chapter, count.coerceIn(1, NovelService.MAX_BATCH))
    }

    fun cancelBatch() {
        service.cancelBatch()
    }

    fun deleteSeries(series: NovelSeriesView, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { service.deleteSeries(series.key) } }
            onDone()
        }
    }

    fun deleteChapter(seriesKey: String, url: String, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { service.deleteChapter(seriesKey, url) } }
            onDone()
        }
    }

    // ------------------------------------------------------------ .txt 내보내기

    /**
     * 내보낼 본문과 파일 이름을 준비한다. SAF 런처는 이름을 먼저 알아야 하므로,
     * 사용자가 저장 위치를 고르는 동안 [NovelExportPlan]을 화면이 들고 있게 한다.
     */
    fun prepareExport(series: NovelSeriesView, onReady: (NovelExportPlan) -> Unit) {
        viewModelScope.launch {
            val text = runCatching {
                withContext(Dispatchers.IO) { service.seriesText(series.key) }
            }.getOrDefault("")
            val name = runCatching {
                service.suggestFileName(series.title, series.chapterCount)
            }.getOrElse {
                NovelExport.fileName(series.title, series.chapterCount, series.key)
            }
            onReady(NovelExport.plan(name, text, series.chapterCount))
        }
    }

    /**
     * SAF로 고른 [uri]에 본문을 쓴다.
     *
     * 쓰지 못하면 core가 준 한국어 문장을 [NovelExportResult.Failed]에 담아 [onDone]으로 돌려준다
     * (문장이 없는 예외만 `message = null`).
     */
    fun writeExport(uri: Uri, plan: NovelExportPlan, onDone: (NovelExportResult) -> Unit = {}) {
        viewModelScope.launch {
            val error = runCatching {
                withContext(Dispatchers.IO) { service.writeText(uri, plan.text) }
            }.exceptionOrNull()
            onDone(
                if (error == null) NovelExportResult.Done else NovelExportResult.Failed(error.message)
            )
        }
    }

    // ------------------------------------------------------------ 공유(Quick Share) 내보내기

    /**
     * 저장된 작품(또는 고른 회차)을 [format]으로 만들어 [onResult]로 넘긴다(공유용).
     *
     * 기기 저장(SAF)과 달리 위치를 고르지 않는다 — 앱 캐시에 만든 뒤 화면이 시스템 공유 시트
     * (삼성 Quick Share 포함)로 넘긴다. 결과가 [ShareExportResult.Ready]면 화면이 시트를 연다.
     *
     * @param chapterUrls 넣을 회차 주소. null이면 저장된 모든 화(작품 전체).
     */
    fun exportNovelForShare(
        series: NovelSeriesView,
        format: NovelShareFormat,
        chapterUrls: Set<String>? = null,
        onResult: (ShareExportResult) -> Unit = {}
    ) {
        viewModelScope.launch {
            val result = runCatching {
                service.exportForShare(series.key, series.title, chapterUrls, format)
            }.getOrElse { error ->
                ShareExportResult.Failed(
                    error.message?.takeIf { it.isNotBlank() } ?: "내보내기 파일을 만들지 못했어요."
                )
            }
            onResult(result)
        }
    }

    // ------------------------------------------------------------ 표시 설정

    fun setFontSize(value: Float) = updateSettings(settings.withFontSize(value))

    fun setLineHeight(value: Float) = updateSettings(settings.withLineHeight(value))

    fun setMargin(value: Int) = updateSettings(settings.withMargin(value))

    fun setTheme(theme: NovelTheme) = updateSettings(settings.withTheme(theme))

    /** 읽기 방식(스크롤·페이지). 바꾸면 바로 저장되고, [NovelReaderScreen]이 그 자리에서 모드를 바꿔 그린다. */
    fun setReadMode(mode: NovelReadMode) = updateSettings(settings.withReadMode(mode))

    private fun updateSettings(next: NovelReaderSettings) {
        val safe = next.clamped()
        if (safe == settings) return
        settings = safe
        settingsStore.save(safe)
    }

    /**
     * 화면 방향을 바꾸고 바로 저장한다. 소설 리더가 즉시 `requestedOrientation`에 반영하므로
     * 그 자리에서 화면이 고정되고(또는 풀리고), 다음 화·앱을 다시 켜도 같은 방향으로 시작한다.
     */
    fun chooseScreenOrientation(orientation: ScreenOrientation) {
        if (screenOrientation == orientation) return
        screenOrientation = orientation
        orientationStore.set(orientation)
    }

    // ------------------------------------------------------------ 다 본 화 정리

    /** 끝까지 봤다고 표시한다. 페이지 모드에서 마지막 페이지에 닿고 사용자가 실제로 움직였을 때 부른다. */
    fun noteChapterViewed(url: String) {
        readTracker.noteViewed(url)
    }

    fun isChapterViewed(url: String): Boolean = readTracker.isViewed(url)

    /**
     * 화를 벗어난다(다음 화·이전 화·뒤로).
     *
     * 끝까지 본 화이고, 그 화가 작품 폴더에 저장돼 있고, 저장본 자동 삭제가 켜져 있으면 저장본을 지운다.
     * 지웠으면 [onPurged]로 알린다(스낵바 문구). 저장본이 아니거나 자동 삭제가 꺼져 있으면 아무 것도 하지 않는다.
     */
    fun leaveChapter(url: String, onPurged: () -> Unit = {}) {
        val key = url.trim()
        if (key.isEmpty()) return
        val series = library.value.firstOrNull { view ->
            view.chapters.any { it.url.trim() == key }
        }
        val autoDelete = autoDeletePrefs.autoDelete ?: ReadPurgeController.DEFAULT_AUTO_DELETE
        if (!readTracker.onLeave(key, saved = series != null, autoDelete = autoDelete)) return
        if (series == null) return
        viewModelScope.launch {
            val deleted = runCatching {
                withContext(Dispatchers.IO) { service.deleteChapter(series.key, key) }
            }.isSuccess
            if (deleted) onPurged()
        }
    }

    // ------------------------------------------------------------ 최근 소설

    fun forgetRecent(url: String) {
        recent = NovelRecents.forget(recent, url)
        recentStore.save(recent)
    }

    private fun rememberRecent(chapter: NovelChapterView) {
        recent = NovelRecents.remember(
            recent,
            NovelRecent(
                title = chapter.displayTitle,
                url = chapter.url,
                seriesTitle = chapter.seriesTitle,
                updatedAt = System.currentTimeMillis()
            )
        )
        recentStore.save(recent)
    }

    private fun toNovelError(error: Throwable): NovelError = when (error) {
        is NovelNotReadyException -> NovelError.NotReady
        else -> error.message
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { NovelError.Detail(it) }
            ?: NovelError.OpenFailed
    }

    /** 자바스크립트로만 본문을 그리는 사이트라 브라우저로 열어야 하는 실패인지. */
    private fun needsBrowser(error: Throwable): Boolean =
        error.message?.trim() == NovelExtractor.SCRIPT_ONLY_MESSAGE

    /**
     * 화면(Activity)이 완전히 사라졌을 때 소설 서비스의 프로세스 스코프를 놓아준다.
     *
     * 회전처럼 ViewModel이 살아남는 경우에는 불리지 않으므로, 화면 이동 중에 받던 묶음 저장은
     * 끊기지 않는다. 그리고 저장이 돌고 있으면 [NovelServices.shutdown]이 닫기를 거절하므로
     * 앱 화면을 나가도 받던 화는 이어진다.
     */
    override fun onCleared() {
        NovelServices.shutdown()
        super.onCleared()
    }
}
