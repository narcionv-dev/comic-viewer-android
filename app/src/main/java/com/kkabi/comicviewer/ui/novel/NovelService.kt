package com.kkabi.comicviewer.ui.novel

import android.content.Context
import android.net.Uri
import com.kkabi.comicviewer.core.NovelBatchDownloader
import com.kkabi.comicviewer.core.NovelChapter
import com.kkabi.comicviewer.core.NovelExtractor
import com.kkabi.comicviewer.core.NovelSeries
import com.kkabi.comicviewer.core.NovelStore
import com.kkabi.comicviewer.core.TxtExporter
import com.kkabi.comicviewer.core.export.NovelShareExports
import com.kkabi.comicviewer.core.export.NovelShareFormat
import com.kkabi.comicviewer.core.export.ShareExportResult
import com.kkabi.comicviewer.download.DownloadCenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 소설 기능이 ui에 필요로 하는 동작. **core 연동 지점은 이 파일 하나다.**
 *
 * ui는 core/의 `NovelExtractor`·`NovelStore`·`NovelRepository`·`NovelBatchDownloader`·`TxtExporter`를
 * 직접 부르지 않고, [NovelServices.current]가 돌려주는 이 인터페이스 너머로만 이야기한다(각 메서드가 core API와 1:1).
 *
 * | 여기 | core |
 * | --- | --- |
 * | [extract] | `NovelRepository.loadChapter(url)` (앱에선 `NovelExtractor().extract(url)`) |
 * | [openFromRenderedHtml] | `NovelExtractor.parseHtml(html, url)` → 없으면 `NovelRepository.loadChapter(url)` |
 * | [library] | `NovelStore.library` |
 * | [loadSaved] | `NovelStore.loadChapter(url)` |
 * | [save] | `NovelStore.saveChapter(chapter)` |
 * | [deleteChapter] | `NovelStore.deleteChapter(seriesKey, url)` |
 * | [deleteSeries] | `NovelStore.deleteSeries(seriesKey)` |
 * | [seriesText] | `NovelStore.seriesText(seriesKey)` (블로킹 → IO로 감싼다) |
 * | [suggestFileName] | `TxtExporter.suggestFileName(seriesTitle, chapterCount)` |
 * | [writeText] | `TxtExporter.write(context, uri, text)` |
 * | [exportForShare] | `NovelShareExports.export(seriesKey, title, chapterUrls, format)` (`core/export/`) |
 * | [progress]·[startBatch]·[cancelBatch] | `NovelBatchDownloader` |
 *
 * 실제 구현은 [CoreNovelService]다. 무거운 일(추출·파일 읽기/쓰기)은 구현 안에서 IO로 돌린다.
 */
interface NovelService {

    /** 저장된 작품 폴더 목록(최근에 저장한 것부터). */
    val library: StateFlow<List<NovelSeriesView>>

    /** 묶음 저장(5·10·20·50·100화) 진행 상황. 아직 시작하지 않았으면 null. */
    val progress: StateFlow<NovelBatchProgress?>

    /** 회차 주소에서 본문을 뽑는다. 실패하면 core가 준 한국어 `message`를 가진 예외를 던진다. */
    suspend fun extract(url: String): NovelChapterView

    /**
     * 브라우저(WebView)가 그려 둔 [renderedHtml]에서 화를 연다.
     *
     * 1. [renderedHtml]에 본문다운 글자가 충분(60자 이상)하면 core `NovelExtractor.parseHtml`로
     *    바로 [NovelChapterView]를 만들어 돌려준다(SPA 사이트도 이 길로 열린다).
     * 2. 비었거나 본문이 부족하면 [extract]와 같은 경로(저장본 → 사이트 원본 HTML)로 넘어간다.
     *    그마저 실패하면 core가 준 한국어 `message`를 가진 예외를 던진다.
     */
    suspend fun openFromRenderedHtml(url: String, renderedHtml: String?): NovelChapterView

    /** 저장해 둔 회차를 읽는다. 없으면 null(이때는 [extract]로 넘어간다). */
    suspend fun loadSaved(url: String): NovelChapterView?

    suspend fun save(chapter: NovelChapterView)

    suspend fun deleteChapter(seriesKey: String, url: String)

    suspend fun deleteSeries(seriesKey: String)

    /** 작품의 저장된 화들을 이어 붙인 텍스트(내보내기 본문). 저장된 화가 없으면 빈 문자열. */
    suspend fun seriesText(seriesKey: String): String

    /** 내보낼 파일 이름(`.txt` 포함). */
    fun suggestFileName(seriesTitle: String?, chapterCount: Int): String

    /** SAF로 고른 [uri]에 텍스트를 쓴다. 실패하면 `TxtExportException`을 던지고, 그 `message`는 화면에 그대로 보여 줄 한국어 문장이다. */
    suspend fun writeText(uri: Uri, text: String)

    /**
     * 저장된 작품(또는 고른 회차)을 [format] 파일로 만들어 캐시에 둔다(공유용).
     *
     * 기기 저장(SAF, [writeText])과 달리 위치를 고르지 않고 앱 캐시 폴더에 만든 뒤, 화면이 그 파일을
     * 시스템 공유 시트(삼성 Quick Share 포함)로 넘긴다.
     *
     * @param chapterUrls 넣을 회차 주소. null이면 저장된 모든 화.
     */
    suspend fun exportForShare(
        seriesKey: String,
        title: String,
        chapterUrls: Set<String>?,
        format: NovelShareFormat
    ): ShareExportResult

    /** [from]부터 [count]화를 저장한다(최대 [MAX_BATCH]화). */
    fun startBatch(from: NovelChapterView, count: Int)

    fun cancelBatch()

    /** 묶음 저장이 지금 돌고 있는지. 서비스를 닫아도 되는지 판단하는 데 쓴다. */
    val batchRunning: Boolean

    /** 홈 폴더에서 시작한 묶음의 시작점(본문)을 준비하는 중인지. */
    val startPreparing: Boolean

    /**
     * 프로세스 범위 코루틴을 멈춘다. 화면이 모두 사라졌고 진행 중인 작업이 없을 때만
     * [NovelServices.shutdown]이 부른다(직접 부르지 않는다).
     */
    fun close()

    companion object {
        /** 한 번에 저장할 수 있는 최대 화 수(core의 `NovelBatchDownloader.MAX_COUNT`와 같다). */
        const val MAX_BATCH = 100
    }
}

/** core의 소설 API가 연결되지 않았을 때 던진다. 화면은 "아직 연결 전" 안내로 바꾼다. */
class NovelNotReadyException : IllegalStateException("novel core not connected")

/**
 * core의 소설 API(`com.kkabi.comicviewer.core`)를 ui 값으로 옮겨 주는 구현.
 *
 * - 저장소는 `filesDir/novels/` 아래 작품별 폴더([NovelStore]) 하나만 쓰고, 목록·진행 상황은 core의
 *   `StateFlow`를 ui 값으로 매핑해 그대로 흘려보낸다(Compose는 `collectAsState()`로 구독).
 * - 추출·저장·삭제·본문 읽기는 모두 IO 스레드에서 돈다. `NovelStore.seriesText`는 블로킹 함수라
 *   반드시 `withContext(Dispatchers.IO)`로 감싼다.
 * - 묶음 저장은 리더에서 넘어온 화를 그대로 시작점으로 쓴다(이미 본문·다음 화를 알고 있으므로 다시 받지 않는다).
 *   홈의 작품 폴더에서 시작할 때는 넘어온 화에 본문이 없으므로 저장본 → 사이트 순서로 시작점을 채운 뒤 시작한다.
 */
class CoreNovelService(context: Context) : NovelService {

    private val appContext: Context = context.applicationContext

    /** 소설 저장소·묶음 저장기도 앱 전체가 함께 쓰는 하나([DownloadCenter])를 쓴다. */
    private val downloads = DownloadCenter.get(appContext)

    private val store = downloads.novelStore
    private val extractor = NovelExtractor()
    private val repository = downloads.novelRepository
    private val batches = downloads.novelBatch

    /** 공유용 TXT·EPUB을 앱 캐시(`cacheDir/share_exports/`)에 만드는 창구. */
    private val shareExporter = NovelShareExports(appContext.cacheDir, store)

    /** core 흐름을 ui 값으로 매핑해 두는 스코프(앱 프로세스 범위). */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val library: StateFlow<List<NovelSeriesView>> = store.library
        .map { series -> series.map(::seriesView) }
        .stateIn(scope, SharingStarted.Eagerly, store.library.value.map(::seriesView))

    override val progress: StateFlow<NovelBatchProgress?> = batches.progress
        .map { batch -> batch?.let(::batchView) }
        .stateIn(scope, SharingStarted.Eagerly, batches.progress.value?.let(::batchView))

    /** 홈 폴더에서 시작한 묶음의 시작점을 채우는 중인 작업(취소할 수 있게 들고 있는다). */
    private var pendingStart: Job? = null

    // ---------------------------------------------------------------- 읽기

    override suspend fun extract(url: String): NovelChapterView {
        val chapter = repository.loadChapter(url).getOrElse { error -> throw error }
        return chapterView(chapter)
    }

    /**
     * 브라우저가 그린 DOM을 먼저 본다. 본문이 충분하면 그것으로 열고, 아니면 [extract]로 넘긴다.
     *
     * 렌더링 DOM 파싱은 큰 HTML에서 무거울 수 있어 IO에서 돈다. core의 [NovelExtractor.parseHtml]이
     * 주소 정리·최소 본문 길이·예외 처리를 맡고, 여기서는 그 실패를 "DOM에서 못 뽑았다"로 받아
     * 저장본 → 사이트 원본 순서의 [extract]로 넘긴다(막다른 길이 되지 않게).
     */
    override suspend fun openFromRenderedHtml(url: String, renderedHtml: String?): NovelChapterView =
        withContext(Dispatchers.IO) {
            val target = url.trim()
            val fromDom = renderedHtml
                ?.takeIf { it.isNotBlank() }
                ?.let { html -> runCatching { extractor.parseHtml(html, target) }.getOrNull() }
            val chapter = fromDom ?: repository.loadChapter(target).getOrElse { error -> throw error }
            chapterView(chapter)
        }

    override suspend fun loadSaved(url: String): NovelChapterView? =
        withContext(Dispatchers.IO) { store.loadChapter(url) }?.let(::chapterView)

    // ---------------------------------------------------------------- 저장·삭제

    override suspend fun save(chapter: NovelChapterView) {
        val saved = withContext(Dispatchers.IO) { store.saveChapter(chapter.toCore()) }
        if (!saved) throw IllegalStateException("저장하지 못했어요")
    }

    override suspend fun deleteChapter(seriesKey: String, url: String) {
        withContext(Dispatchers.IO) { store.deleteChapter(seriesKey, url) }
    }

    override suspend fun deleteSeries(seriesKey: String) {
        withContext(Dispatchers.IO) { store.deleteSeries(seriesKey) }
    }

    // ---------------------------------------------------------------- .txt 내보내기

    override suspend fun seriesText(seriesKey: String): String =
        withContext(Dispatchers.IO) { store.seriesText(seriesKey) }

    override fun suggestFileName(seriesTitle: String?, chapterCount: Int): String =
        TxtExporter.suggestFileName(seriesTitle, chapterCount)

    /**
     * SAF로 고른 [uri]에 텍스트를 쓴다.
     *
     * core의 `TxtExporter.write`가 던지는 `TxtExportException.message`는 사용자에게 그대로 보여 줄 수 있는
     * 문장이라 잡아서 버리지 않고 그대로 올려 보낸다(화면이 스낵바에 그 문장을 쓴다).
     */
    override suspend fun writeText(uri: Uri, text: String) {
        TxtExporter.write(appContext, uri, text)
    }

    /** 캐시 폴더에 공유용 TXT·EPUB을 만든다(core의 [NovelShareExports]). */
    override suspend fun exportForShare(
        seriesKey: String,
        title: String,
        chapterUrls: Set<String>?,
        format: NovelShareFormat
    ): ShareExportResult = shareExporter.export(seriesKey, title, chapterUrls, format)

    // ---------------------------------------------------------------- 묶음 저장

    override fun startBatch(from: NovelChapterView, count: Int) {
        pendingStart?.cancel()
        pendingStart = scope.launch {
            val start = resolveBatchStart(from) ?: return@launch
            // 묶음 저장은 앱 전체가 함께 쓰는 하나를 쓴다(백그라운드에서도 이어지게 서비스가 깨어난다).
            downloads.startNovelBatch(start, count)
        }
    }

    override fun cancelBatch() {
        pendingStart?.cancel()
        pendingStart = null
        downloads.cancelNovelBatch()
    }

    override val batchRunning: Boolean
        get() = batches.progress.value?.running == true

    override val startPreparing: Boolean
        get() = pendingStart?.isActive == true

    /**
     * 프로세스 범위 코루틴([scope])을 멈춘다. `stateIn` 구독과 시작점 준비가 함께 끝난다.
     * 묶음 저장이 도는 중이면 부르지 않는다([NovelServices.shutdown]).
     */
    override fun close() {
        pendingStart?.cancel()
        pendingStart = null
        scope.cancel()
    }

    /**
     * 묶음 저장의 시작점 화. 넘어온 화에 본문·다음 화가 있으면(리더에서 시작) 그대로 쓴다.
     *
     * 홈의 작품 폴더처럼 본문 없이 주소만 넘어오면, 저장본에서 다음 화까지 아는 화를 먼저 찾고,
     * 없으면 사이트에서 새로 읽는다. 어느 쪽도 본문을 얻지 못하면 시작하지 않는다(빈 화를 저장하지 않는다).
     */
    private suspend fun resolveBatchStart(from: NovelChapterView): NovelChapter? {
        if (from.url.isBlank()) return null
        val seriesTitle = from.seriesTitle?.trim()?.takeIf { it.isNotEmpty() }

        if (from.paragraphs.isNotEmpty() && from.hasNext) {
            return from.toCore().let { if (it.seriesTitle == null) it.copy(seriesTitle = seriesTitle) else it }
        }

        val stored = runCatching { store.loadChapter(from.url) }.getOrNull()
        if (stored != null && !stored.nextUrl.isNullOrBlank()) {
            return if (stored.seriesTitle == null) stored.copy(seriesTitle = seriesTitle) else stored
        }

        val fresh = repository.loadChapter(from.url, forceNetwork = true).getOrNull()
        if (fresh != null) {
            val withTitle = if (fresh.seriesTitle == null) fresh.copy(seriesTitle = seriesTitle) else fresh
            return withTitle
        }

        return stored
    }

    // ---------------------------------------------------------------- ui 값 매핑

    private fun seriesView(series: NovelSeries): NovelSeriesView = NovelSeriesView(
        key = series.key,
        title = series.title,
        chapters = series.chapters.map { chapter ->
            NovelChapterSummary(
                title = chapter.title,
                url = chapter.url,
                charCount = chapter.charCount,
                savedAt = chapter.savedAtMillis
            )
        },
        lastSavedAt = series.lastSavedAtMillis
    )

    private fun batchView(progress: NovelBatchDownloader.BatchProgress): NovelBatchProgress =
        NovelBatchProgress(
            total = progress.total,
            done = progress.done,
            currentTitle = progress.currentTitle,
            failedCount = progress.failedCount,
            failedTitles = progress.failedTitles,
            running = progress.running,
            preparing = progress.running && progress.phase == NovelBatchDownloader.Phase.Preparing,
            stoppedReason = progress.stoppedReason,
            remaining = progress.remaining
        )

    private fun chapterView(chapter: NovelChapter): NovelChapterView = NovelChapterView(
        title = chapter.title,
        url = chapter.url,
        prevUrl = chapter.prevUrl,
        nextUrl = chapter.nextUrl,
        seriesTitle = chapter.seriesTitle,
        seriesKey = NovelStore.seriesKeyOf(chapter.url),
        paragraphs = chapter.paragraphs
    )

    private fun NovelChapterView.toCore(): NovelChapter = NovelChapter(
        title = title,
        url = url,
        prevUrl = prevUrl,
        nextUrl = nextUrl,
        seriesTitle = seriesTitle,
        paragraphs = paragraphs
    )
}

/**
 * 지금 앱이 쓰는 소설 서비스.
 *
 * 화면 코드는 [NovelService]만 알고 있으므로, 구현을 바꾸려면 이 한 줄만 바꾸면 된다.
 */
object NovelServices {

    @Volatile
    private var instance: NovelService? = null

    fun current(context: Context): NovelService {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: CoreNovelService(context.applicationContext).also { instance = it }
        }
    }

    /**
     * 화면(ViewModel)이 완전히 사라졌을 때 프로세스 범위 코루틴을 닫는다.
     *
     * **묶음 저장이 돌고 있으면 닫지 않는다** — 홈으로 나갔다고 받던 화가 끊기면 안 된다.
     * 닫은 뒤 다시 필요해지면 [current]가 새로 만든다.
     *
     * @return 닫았으면 true, 진행 중인 작업이 있어 그대로 뒀으면 false.
     */
    fun shutdown(): Boolean {
        val held = synchronized(this) {
            val current = instance ?: return false
            if (!NovelServiceLifetime.canShutdown(current.batchRunning, current.startPreparing)) {
                return false
            }
            instance = null
            current
        }
        held.close()
        return true
    }

    /** 테스트용: 들고 있는 서비스를 바꾸고 이전 것을 돌려준다. */
    internal fun swap(service: NovelService?): NovelService? = synchronized(this) {
        val previous = instance
        instance = service
        previous
    }
}
