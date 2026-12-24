package com.kkabi.comicviewer.download

import android.content.Context
import com.kkabi.comicviewer.core.ChapterBatchDownloader
import com.kkabi.comicviewer.core.ChapterDownloadStore
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.ComicRepository
import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.download.CookieBridge
import com.kkabi.comicviewer.core.download.DownloadConfig
import com.kkabi.comicviewer.core.download.DownloadEngine
import com.kkabi.comicviewer.core.download.DownloadJobSpec
import com.kkabi.comicviewer.core.download.DownloadProgress
import com.kkabi.comicviewer.core.download.DownloadRepository
import com.kkabi.comicviewer.core.download.DownloadScheduler
import com.kkabi.comicviewer.core.download.DownloadSettingsStore
import com.kkabi.comicviewer.core.download.MutableCookieBridge
import com.kkabi.comicviewer.core.download.MutableDownloadConfig
import com.kkabi.comicviewer.core.download.StorageSpaceProbe
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import com.kkabi.comicviewer.core.source.SourceRegistry
import com.kkabi.comicviewer.core.dig.DigDownloadQueue
import com.kkabi.comicviewer.core.dig.DigEnqueueRequest
import com.kkabi.comicviewer.core.dig.DigItemState
import com.kkabi.comicviewer.core.dig.EnqueueResult
import com.kkabi.comicviewer.core.parser.SiteParserRegistry
import com.kkabi.comicviewer.localapi.ConfiguredSiteSourceSettings
import com.kkabi.comicviewer.core.NovelBatchDownloader
import com.kkabi.comicviewer.core.NovelChapter
import com.kkabi.comicviewer.core.NovelExtractor
import com.kkabi.comicviewer.core.NovelRepository
import com.kkabi.comicviewer.core.NovelStore
import com.kkabi.comicviewer.core.export.ComicShareExports
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.io.File

/**
 * 앱 전체가 함께 쓰는 저장(다운로드) 창구.
 *
 * 화면(ViewModel)이 들고 있던 저장소·묶음 저장기를 **프로세스 하나에 하나씩**으로 옮긴 곳이다.
 * 그래서 화면이 사라져도(홈으로 가거나 액티비티가 정리돼도) 받던 화가 이어지고,
 * 앱이 포그라운드로 돌아오면 화면은 같은 [status]·저장소 흐름을 그대로 다시 구독해 진행률이 맞는다.
 *
 * - 저장은 [DownloadService](포그라운드 서비스)가 살아 있는 동안 계속된다. 작업을 시작하는 모든 함수가
 *   서비스를 함께 깨운다.
 * - 참조는 **applicationContext**만 들고 있어 Activity·View를 붙잡지 않는다(누수 없음).
 * - 저장소·묶음 저장기는 옥Http 클라이언트와 코루틴 스코프를 하나씩만 쓰므로, 화면이 여러 번 만들어져도
 *   중복 클라이언트·중복 다운로드가 생기지 않는다.
 */
class DownloadCenter private constructor(context: Context) {

    /** 앱 컨텍스트(Activity 아님). */
    private val appContext: Context = context.applicationContext

    /** 묶음 저장용 프로세스 스코프. 앱이 끝날 때까지 살아 있다. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 다운로드 동시성·속도 설정 저장소(`SharedPreferences kkabi_download`). */
    private val settingsStore = DownloadSettingsStore.get(appContext)

    /** 지금 적용 중인 다운로드 설정. 화면(까바)이 읽어 설정 시트의 초기값으로 쓴다. */
    val downloadConfig = MutableDownloadConfig(settingsStore.current()) { settingsStore.save(it) }

    /**
     * 브라우저(WebView)가 이미 통과한 세션을 다운로드에 넘기는 통로.
     *
     * 까바는 앱 시작(또는 브라우저 창을 닫을 때) 한 번만 연결하면 된다.
     * ```kotlin
     * val cookies = CookieManager.getInstance()
     * DownloadCenter.get(context).cookieBridge.set(object : CookieBridge {
     *     override fun cookieFor(host: String) = cookies.getCookie("https://$host")
     *     override fun userAgentFor(host: String) = WebSettings.getDefaultUserAgent(context)
     * })
     * ```
     * 연결하지 않으면 지금처럼 익명 요청이다.
     */
    val cookieBridge = MutableCookieBridge()

    /** 이미지 한 장을 받는 엔진(전역·호스트 동시성, 재시도, 응답 검증, 추적 로그). */
    private val engine = DownloadEngine(cookieBridge = cookieBridge, configProvider = downloadConfig)

    init {
        ConfiguredSiteSourceSettings.initialize(appContext)
    }

    /** 기존 파서와 공통 configured parser를 한 registry로 공유한다. */
    val siteParsers: SiteParserRegistry = SiteParserRegistry.create(
        configuredSources = ConfiguredSiteSourceSettings
    )

    /**
     * 다운로드 엔진의 소스 선택기 — 전용 소스 → 기존 3사 파서 어댑터 → 범용 소스 → 미지원 오류.
     * 기존 [siteParsers]와 [ComicSiteSourceRegistry]를 감싸기만 한다(파서 재작성 없음).
     */
    val sourceRegistry: SourceRegistry = SourceRegistry(
        comicSources = ComicSiteSourceRegistry.default(),
        siteParsers = siteParsers
    )

    /** 다운로드 페이지 영구 기록(`filesDir/download_records/records_v1.json`). */
    val downloadRepository: DownloadRepository = DownloadRepository(
        File(appContext.filesDir, DownloadRepository.DIR_NAME)
    )

    /**
     * 다운로드 엔진 스케줄러 — 회차 선택·중복 건너뜀·{title}/{episode}/{page} 저장·진행률·취소·
     * 실패 항목만 재시도. 진행률은 [DownloadProgress]로 구독하며, 백그라운드 알림에도 함께 실린다.
     */
    val downloadScheduler: DownloadScheduler = DownloadScheduler(
        engine = engine,
        sources = sourceRegistry,
        repository = downloadRepository,
        decodeVerifier = AndroidImageDecodeVerifier,
        storageProbe = StorageSpaceProbe.android(),
        scope = scope,
        onJobStarted = { DownloadService.ensureRunning(appContext) }
    )

    /**
     * P1 영속 다운로드 큐(`filesDir/download_queue/queue_v1.json`).
     *
     * 홈·뷰어가 [snapshot]을 구독해 진행률·부분 완료·누락 장을 보여 주고, [events]로 도메인 변경·
     * 저장 공간 부족·브라우저 필요를 받는다. 액션은 [pauseDigQueue]·[resumeDigQueue]·
     * [cancelDigItem]·[retryDigItem]·[retryMissingDigItem]·[removeDigItem]·[setDigChapterConcurrency]를 쓴다.
     */
    val digQueue: DigDownloadQueue = DigDownloadQueue(
        context = appContext,
        parsers = siteParsers,
        engine = engine,
        scope = scope
    )

    /** 오프라인 회차 저장소(만화). */
    val chapterStore = ChapterDownloadStore(
        File(appContext.filesDir, ChapterDownloadStore.DIR_NAME),
        engine = engine
    )

    /** 저장본을 먼저 보는 만화 통로(페이지 요청에도 브라우저 세션을 쓴다). */
    val comicRepository = ComicRepository(
        extractor = ComicExtractor(cookieBridge = cookieBridge, siteParsers = siteParsers),
        downloadStore = chapterStore
    )

    /**
     * 저장한 만화를 ZIP으로 묶어 캐시(`cacheDir/share_exports/`)에 두는 창구.
     * 화면은 저장된 작품 폴더·회차를 이 창구에 넘기고, 결과 파일을 시스템 공유(Quick Share)로 보낸다.
     */
    val comicShare = ComicShareExports(appContext.cacheDir, chapterStore)

    /** 만화 묶음 저장(5·10·20·50·100화). */
    val comicBatch = ChapterBatchDownloader(comicRepository, chapterStore, scope)

    /** 오프라인 작품 저장소(소설). */
    val novelStore = NovelStore(appContext)

    /** 저장본을 먼저 보는 소설 통로. */
    val novelRepository = NovelRepository(extractor = NovelExtractor(), store = novelStore)

    /** 소설 묶음 저장. */
    val novelBatch = NovelBatchDownloader(novelRepository, novelStore, scope)

    /**
     * 지금 도는 저장 작업을 알림 하나로 요약한 값.
     * [DownloadService]가 이것을 구독해 진행률 알림을 그리고, 작업이 없어지면 스스로 끝난다.
     */
    val status: StateFlow<DownloadSnapshot> = combine(
        comicBatch.progress,
        novelBatch.progress,
        chapterStore.states,
        digQueue.snapshot,
        downloadScheduler.latestProgress
    ) { comic, novel, chapters, dig, engineProgress ->
        DownloadSnapshots.of(comic, novel, chapters, dig, engineProgress)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = DownloadSnapshots.of(
            comicBatch.progress.value,
            novelBatch.progress.value,
            chapterStore.states.value,
            digQueue.snapshot.value,
            downloadScheduler.latestProgress.value
        )
    )

    /**
     * 지금 저장 작업이 하나라도 도는지. 흐름([status])이 아직 따라오지 않은 순간에도
     * 서비스가 성급히 끝나지 않도록 값을 직접 보고 확인한다.
     */
    fun isBusy(): Boolean =
        comicBatch.progress.value?.running == true ||
            novelBatch.progress.value?.running == true ||
            chapterStore.states.value.values.any { it is DownloadState.Downloading } ||
            downloadScheduler.latestProgress.value?.running == true ||
            digQueue.snapshot.value.running ||
            digQueue.snapshot.value.items.any {
                it.state == DigItemState.QUEUED || it.state == DigItemState.EXTRACTING ||
                    it.state == DigItemState.DOWNLOADING || it.state == DigItemState.WAITING_RETRY
            }

    init {
        // 앱을 다시 켰을 때 queue_v1.json에서 되살아난 항목이 바로 돌면 포그라운드 서비스도 함께 깨운다.
        if (digQueue.snapshot.value.running) DownloadService.ensureRunning(appContext)
    }

    // ---------------------------------------------------------------- 만화

    /** 화 하나를 저장한다(백그라운드에서도 이어지도록 서비스를 함께 깨운다). */
    fun downloadChapter(chapter: ComicChapter) {
        chapterStore.downloadChapter(chapter)
        DownloadService.ensureRunning(appContext)
    }

    /** 받는 중인 화 하나를 멈춘다. */
    fun cancelChapterDownload(url: String) {
        chapterStore.cancelDownload(url)
    }

    /** 지금 화부터 [count]화를 묶음 저장한다. */
    fun startComicBatch(from: ComicChapter, count: Int) {
        comicBatch.start(from, count)
        DownloadService.ensureRunning(appContext)
    }

    /** 만화 묶음 저장을 멈춘다(이미 받은 화는 남는다). */
    fun cancelComicBatch() {
        comicBatch.cancel()
    }

    // ---------------------------------------------------------------- 소설

    /** 소설 [count]화를 묶음 저장한다. */
    fun startNovelBatch(from: NovelChapter, count: Int) {
        novelBatch.start(from, count)
        DownloadService.ensureRunning(appContext)
    }

    /** 소설 묶음 저장을 멈춘다(이미 저장한 화는 남는다). */
    fun cancelNovelBatch() {
        novelBatch.cancel()
    }

    // ---------------------------------------------------------------- 설정

    /**
     * 다운로드 설정을 바꾼다(범위를 벗어난 값은 코어가 잘라 낸다).
     *
     * 저장된 값은 다음 실행에도 남고, 진행 중인 저장은 그대로 끝난다(다음 요청부터 적용).
     * 범위: 전역 동시성 1~8(기본 8), 호스트 동시성 1~4(기본 4), 호스트 초당 요청 0~20(0=사이트 기본값).
     */
    fun updateDownloadSettings(config: DownloadConfig): DownloadConfig = downloadConfig.update(config)

    // ---------------------------------------------------------------- 다운로드 엔진 스케줄러

    /** 다운로드 작업(회차 선택 포함)을 시작하고 작업 ID를 돌려준다. */
    fun startDownload(spec: DownloadJobSpec): String = downloadScheduler.start(spec)

    /** 진행 중인 작업을 취소한다(임시 파일 정리·기록 CANCELLED). */
    fun cancelDownloadJob(jobId: String): Boolean = downloadScheduler.cancel(jobId)

    /** 실패한 페이지 Task만 다시 받는다. */
    fun retryFailedDownload(jobId: String): Boolean = downloadScheduler.retryFailed(jobId)

    /** 작업의 지금 진행 상황. */
    fun downloadProgress(jobId: String): DownloadProgress? = downloadScheduler.progress(jobId)

    // ---------------------------------------------------------------- 알림의 취소 버튼

    /**
     * 도는 저장을 모두 멈춘다(알림의 「취소」 버튼).
     * 만화·소설 묶음과 따로 받던 화, P1 저장 큐를 함께 멈추고, 받다 만 임시 파일은 각 저장소가 지운다.
     */
    fun cancelEverything() {
        comicBatch.cancel()
        novelBatch.cancel()
        val downloading = chapterStore.states.value
            .filterValues { it is DownloadState.Downloading }
            .keys
        for (url in downloading) chapterStore.cancelDownload(url)
        downloadScheduler.cancelAll()
        digQueue.pause()
        val activeDig = digQueue.snapshot.value.items.filter {
            it.state == DigItemState.QUEUED || it.state == DigItemState.EXTRACTING ||
                it.state == DigItemState.DOWNLOADING || it.state == DigItemState.WAITING_RETRY
        }
        for (item in activeDig) digQueue.cancel(item.url)
    }

    // ---------------------------------------------------------------- P1 영속 다운로드 큐

    /** 회차들을 저장 큐에 넣고(중복은 건너뛴다) 포그라운드 서비스를 깨운다. */
    fun enqueueDig(requests: List<DigEnqueueRequest>): EnqueueResult {
        val result = digQueue.enqueue(requests)
        if (result.enqueued.isNotEmpty()) DownloadService.ensureRunning(appContext)
        return result
    }

    /** 저장 큐를 일시정지한다(지금 진행 중인 회차의 현재 패스는 끝낸다). */
    fun pauseDigQueue() {
        digQueue.pause()
    }

    /** 저장 큐를 재개하고(저장 공간 부족으로 멈춘 항목 포함) 서비스를 깨운다. */
    fun resumeDigQueue() {
        digQueue.resume()
        DownloadService.ensureRunning(appContext)
    }

    /** 회차 동시성(화면 선택지 2~3)을 바꾼다. */
    fun setDigChapterConcurrency(value: Int) {
        digQueue.setChapterConcurrency(value)
    }

    /** 항목 하나를 취소한다(받은 검증 파일은 남는다). */
    fun cancelDigItem(url: String) {
        digQueue.cancel(url)
    }

    /** 실패·차단·취소된 항목을 다시 시도한다(검증된 파일은 건너뛴다). */
    fun retryDigItem(url: String): Boolean {
        val ok = digQueue.retry(url)
        if (ok) DownloadService.ensureRunning(appContext)
        return ok
    }

    /** 누락·손상 장만 다시 받는다(정상 파일은 건너뛴다). */
    fun retryMissingDigItem(url: String): Boolean {
        val ok = digQueue.retryMissing(url)
        if (ok) DownloadService.ensureRunning(appContext)
        return ok
    }

    /** 큐에서 항목을 없앤다(완료된 최종 폴더는 남긴다). */
    fun removeDigItem(url: String): Boolean = digQueue.remove(url)

    /** 이미지 디코딩 실패(손상 파일)를 알려 그 장만 다시 받게 한다(인덱스는 0부터). */
    fun reportDigImageDecodeFailure(url: String, index: Int): Boolean =
        digQueue.reportImageDecodeFailure(url, index)

    companion object {

        @Volatile
        private var instance: DownloadCenter? = null

        /** 앱 하나에 하나. 처음 부를 때 만들어 앱이 끝날 때까지 둔다. */
        fun get(context: Context): DownloadCenter {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: DownloadCenter(context.applicationContext).also { instance = it }
            }
        }
    }
}
