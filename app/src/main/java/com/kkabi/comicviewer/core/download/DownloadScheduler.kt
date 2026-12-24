package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.source.ComicPageImage
import com.kkabi.comicviewer.core.source.ComicUrls
import com.kkabi.comicviewer.core.source.Episode
import com.kkabi.comicviewer.core.source.EpisodeSelection
import com.kkabi.comicviewer.core.source.SourceRegistry
import com.kkabi.comicviewer.core.source.SourceResult
import com.kkabi.comicviewer.core.source.SourceSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext

/**
 * 다운로드 작업 하나의 요청.
 *
 * @property pageUrl 회차(또는 작품) 페이지 주소.
 * @property title 작품명(저장 폴더 `{title}/`). 없으면 페이지에서 찾은 제목·회차 제목을 쓴다.
 * @property selection 다운로드할 회차 범위(기본: 지금 회차 하나).
 * @property outputRoot 저장 루트 폴더(`{outputRoot}/{title}/{episode}/{page}`).
 * @property workId 작품 ID(모르면 주소에서 뽑는다).
 * @property maxAttempts 요청별 최대 시도 수(없으면 엔진 정책 — 기본 4).
 * @property minBodySize 이보다 작은 이미지는 오류로 본다(사이트·엔진 설정).
 * @property bytesPerPageEstimate 저장 공간 사전 검사에 쓸 장당 예상 크기.
 * @property challengeMarkers 응답 본문에서 보이면 브라우저가 필요하다고 볼 표식(없으면 소스 기본).
 */
data class DownloadJobSpec(
    val pageUrl: String,
    val title: String? = null,
    val selection: EpisodeSelection = EpisodeSelection.Current,
    val outputRoot: File,
    val workId: String? = null,
    val maxAttempts: Int? = null,
    val minBodySize: Long = ImageValidation.MIN_BYTES,
    val bytesPerPageEstimate: Long = StorageGuard.DEFAULT_BYTES_PER_PAGE,
    val challengeMarkers: List<String>? = null
)

/** 작업의 큰 단계. */
enum class DownloadJobPhase {
    IDLE,
    /** 소스 고르기·회차 목록·이미지 목록을 만드는 중. */
    PREPARING,
    /** 이미지를 받는 중. */
    DOWNLOADING,
    /** 사용자가 잠시 멈췄다. */
    PAUSED,
    /** 모두 받았다. */
    COMPLETED,
    /** 실패한 장이 있다. */
    FAILED,
    /** 사용자가 취소했다. */
    CANCELLED,
    /** 브라우저에서 한 번 통과해야 받을 수 있다. */
    NEEDS_BROWSER;

    val isRunning: Boolean get() = this == PREPARING || this == DOWNLOADING
}

/** 페이지 한 장의 진행 상태. [index]는 작업 안에서 0부터 센다. */
data class PageTaskState(
    val index: Int,
    val imageUrl: String,
    val status: DownloadStatus,
    val error: DownloadError? = null,
    val bytes: Long = 0L
)

/**
 * 다운로드 작업 하나의 진행 상황.
 *
 * [totalEpisodes]·[currentEpisodeIndex]·[currentEpisodeTitle]·[totalPages]·[completedPages]·
 * [bytesPerSecond]·[etaSeconds]·[successCount]·[failedCount]·[skippedCount]를 한 눈에 보여 준다.
 */
data class DownloadProgress(
    val jobId: String,
    val phase: DownloadJobPhase = DownloadJobPhase.IDLE,
    val totalEpisodes: Int = 0,
    val currentEpisodeIndex: Int = 0,
    val currentEpisodeTitle: String? = null,
    val totalPages: Int = 0,
    val completedPages: Int = 0,
    val successCount: Int = 0,
    val failedCount: Int = 0,
    val skippedCount: Int = 0,
    val bytesDownloaded: Long = 0L,
    val bytesPerSecond: Long = 0L,
    val etaSeconds: Long? = null,
    val pages: List<PageTaskState> = emptyList(),
    val errors: List<DownloadError> = emptyList(),
    val storageShortfall: StorageShortfallInfo? = null
) {
    /** 진행 중인지. */
    val running: Boolean get() = phase.isRunning

    /** 0~100 진행률(건너뜀 포함). */
    val percent: Int
        get() = if (totalPages <= 0) 0 else ((completedPages.coerceIn(0, totalPages)) * 100 / totalPages)

    /** 실패한 페이지 번호(1부터, 화면 표시용). */
    val failedPageNumbers: List<Int>
        get() = pages.filter { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.NEEDS_BROWSER }
            .map { it.index + 1 }

    /** 다시 받을 수 있는 실패 페이지가 있는지. */
    val canRetryFailed: Boolean get() = !running && failedPageNumbers.isNotEmpty()
}

/** 제출된 다운로드 작업의 정보. */
data class DownloadJob(
    val id: String,
    val spec: DownloadJobSpec,
    val createdAt: Long
)

/**
 * 다운로드 스케줄러 — 작품(회차들) → 회차(페이지들) 순서로 받는다.
 *
 * ```
 * DownloadJob(작품·회차 선택)
 *   └─ 회차마다: 페이지 목록(소스가 추출) → 페이지 Task들
 *        ├─ 이미 받은 파일(신원 + 파일 검증)은 건너뛴다(SKIPPED)
 *        ├─ DownloadEngine이 전역 8 / 호스트 4 안에서 동시에 받는다
 *        ├─ 한 장이 실패해도 다른 장은 계속 받는다(전체 취소는 부모 Job을 취소했을 때만)
 *        └─ 저장 이름은 {title}/{episode}/{page} — 완료 순서와 관계없이 쪽 순서가 보장된다
 * ```
 *
 * - **취소**: 진행 중인 OkHttp 호출을 끊고(`DownloadEngine`의 취소 감시), 임시 `.download` 파일을 지우고,
 *   기록을 `CANCELLED`로 남긴다(취소된 파일을 완료로 표시하지 않는다).
 * - **재시도**: [retryFailed]는 실패·브라우저 필요 페이지 Task만 다시 실행한다.
 * - **저장 공간**: 시작 전에 [StorageGuard]로 확인하고 모자라면 한 장도 요청하지 않고 `STORAGE_ERROR`로 끝낸다.
 * - **기록**: 페이지마다 [DownloadRepository]에 신원(source·workId·episodeId·pageIndex·urlHash)·상태·
 *   경로·크기·시각을 저장한다. 다음 실행 때 [DuplicateResolver]가 그 기록과 실제 파일을 함께 본다.
 *
 * 진행 상황은 [latestProgress]·[progress(jobId)]로 본다. 화면은 이 StateFlow만 구독하면 된다.
 */
class DownloadScheduler(
    private val engine: DownloadEngine,
    private val sources: SourceRegistry,
    private val repository: DownloadRepository,
    private val session: SourceSession = OkHttpSourceSession(engine.httpClient, engine.cookieBridge),
    private val fileNameResolver: FileNameResolver = FileNameResolver(),
    private val decodeVerifier: ImageDecodeVerifier = ImageDecodeVerifier.MagicBytes,
    private val storageProbe: StorageSpaceProbe = StorageSpaceProbe.AlwaysAvailable,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: () -> Long = System::currentTimeMillis,
    private val onJobStarted: (() -> Unit)? = null
) {

    private class JobHandle(
        val job: DownloadJob,
        @Volatile var coroutine: Job? = null,
        @Volatile var pauseRequested: Boolean = false,
        @Volatile var cancelRequested: Boolean = false,
        @Volatile var runStartedAt: Long = 0L,
        val inFlight: MutableSet<File> = ConcurrentHashMap.newKeySet(),
        val inFlightIdentities: MutableMap<Int, DownloadIdentity> = ConcurrentHashMap()
    )

    private val lock = Any()
    private val handles = LinkedHashMap<String, JobHandle>()
    private val progresses = LinkedHashMap<String, DownloadProgress>()
    private var latestJobId: String? = null
    private val sequence = AtomicLong(0L)

    private val _latestProgress = MutableStateFlow<DownloadProgress?>(null)

    /** 가장 최근에 제출한 작업의 진행 상황(없으면 null). */
    val latestProgress: StateFlow<DownloadProgress?> = _latestProgress.asStateFlow()

    private val _allProgress = MutableStateFlow<Map<String, DownloadProgress>>(emptyMap())

    /** 작업 ID별 진행 상황. */
    val allProgress: StateFlow<Map<String, DownloadProgress>> = _allProgress.asStateFlow()

    private val duplicateResolver = DuplicateResolver(repository, decodeVerifier = decodeVerifier)

    // ---------------------------------------------------------------- 공개 API

    /** 작업을 제출하고 바로 돌리기 시작한다([DownloadJob.id]). */
    fun start(spec: DownloadJobSpec): String {
        val id = "job-" + sequence.incrementAndGet()
        val job = DownloadJob(id, spec, clock())
        val handle = JobHandle(job)
        synchronized(lock) {
            handles[id] = handle
            progresses[id] = DownloadProgress(jobId = id, phase = DownloadJobPhase.PREPARING)
            latestJobId = id
            _allProgress.value = LinkedHashMap(progresses)
            _latestProgress.value = progresses[id]
        }
        launchRun(handle, onlyFailedIndices = null)
        onJobStarted?.invoke()
        return id
    }

    /** [jobId] 작업의 진행 상황. */
    fun progress(jobId: String): DownloadProgress? = synchronized(lock) { progresses[jobId] }

    /** [jobId] 작업 정보. */
    fun job(jobId: String): DownloadJob? = synchronized(lock) { handles[jobId]?.job }

    /** 진행 중인 작업을 잠시 멈춘다(받은 파일은 남고, 이어받기는 [resume]). */
    fun pause(jobId: String): Boolean {
        val handle = synchronized(lock) { handles[jobId] } ?: return false
        if (handle.coroutine?.isActive != true) return false
        handle.pauseRequested = true
        handle.coroutine?.cancel()
        return true
    }

    /** 멈춘 작업을 이어받는다(이미 받은 정상 파일은 건너뛴다). */
    fun resume(jobId: String): Boolean {
        val handle = synchronized(lock) { handles[jobId] } ?: return false
        val progress = synchronized(lock) { progresses[jobId] } ?: return false
        if (progress.phase != DownloadJobPhase.PAUSED) return false
        if (handle.coroutine?.isActive == true) return false
        handle.pauseRequested = false
        handle.cancelRequested = false
        update(jobId) { it.copy(phase = DownloadJobPhase.PREPARING, errors = emptyList()) }
        launchRun(handle, onlyFailedIndices = null)
        onJobStarted?.invoke()
        return true
    }

    /** 진행 중인 작업을 취소한다(임시 파일을 지우고 기록을 `CANCELLED`로 남긴다). */
    fun cancel(jobId: String): Boolean {
        val handle = synchronized(lock) { handles[jobId] } ?: return false
        if (handle.coroutine?.isActive != true) {
            return false
        }
        handle.pauseRequested = false
        handle.cancelRequested = true
        handle.coroutine?.cancel()
        return true
    }

    /**
     * 실패한(또는 브라우저가 필요했던) 페이지 Task만 다시 실행한다.
     * 이미 완료된 페이지·건너뛴 페이지는 다시 받지 않는다.
     */
    fun retryFailed(jobId: String): Boolean {
        val handle = synchronized(lock) { handles[jobId] } ?: return false
        val progress = synchronized(lock) { progresses[jobId] } ?: return false
        if (handle.coroutine?.isActive == true) return false
        val failedIndices = progress.pages
            .filter { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.NEEDS_BROWSER }
            .map { it.index }
            .toSet()
        if (failedIndices.isEmpty()) return false
        handle.pauseRequested = false
        handle.cancelRequested = false
        // 실패 상태였던 페이지만 QUEUED로 돌리고 나머지 진행 상황은 유지한다.
        update(jobId) { current ->
            current.copy(
                phase = DownloadJobPhase.PREPARING,
                errors = emptyList(),
                storageShortfall = null,
                pages = current.pages.map {
                    if (it.index in failedIndices) {
                        it.copy(status = DownloadStatus.QUEUED, error = null)
                    } else it
                }
            ).recount()
        }
        launchRun(handle, onlyFailedIndices = failedIndices)
        onJobStarted?.invoke()
        return true
    }

    /** 진행 중인 모든 작업을 취소한다(스코프는 닫지 않는다). */
    fun cancelAll() {
        val ids = synchronized(lock) { handles.keys.toList() }
        for (id in ids) cancel(id)
    }

    // ---------------------------------------------------------------- 실행

    private fun launchRun(handle: JobHandle, onlyFailedIndices: Set<Int>?) {
        handle.runStartedAt = clock()
        handle.coroutine = scope.launch {
            try {
                runJob(handle, onlyFailedIndices)
            } catch (cancelled: CancellationException) {
                val paused = handle.pauseRequested
                finalizeAfterCancel(handle, paused)
            } catch (error: Throwable) {
                publishFailure(handle.job.id, DownloadErrors.fromThrowable(error))
            }
        }
    }

    private suspend fun runJob(handle: JobHandle, onlyFailedIndices: Set<Int>?) {
        val jobId = handle.job.id
        val spec = handle.job.spec
        coroutineContext.ensureActive()

        // 앱이 비정상 종료돼 남은 오래된 `.download` 임시 파일을 먼저 치운다(지금 받는 파일은 보호).
        runCatching { TempFileManager.cleanupOrphanTemps(spec.outputRoot, minAgeMillis = ORPHAN_TEMP_MIN_AGE_MS) }

        // 1) 소스 고르기(전용 → 기존 파서 → 범용 → 미지원 오류).
        val source = when (val resolution = sources.resolve(spec.pageUrl)) {
            is SourceRegistry.Resolution.Unsupported -> {
                publishFailure(jobId, resolution.error)
                return
            }

            is SourceRegistry.Resolution.Resolved -> resolution.source
        }
        val normalizedUrl = source.normalizeUrl(spec.pageUrl)
        val workId = spec.workId?.takeIf { it.isNotBlank() }
            ?: source.getWorkId(normalizedUrl)
            ?: ComicUrls.dedupeKey(normalizedUrl)
        val currentEpisode = Episode(
            id = ComicUrls.episodeId(normalizedUrl) ?: ComicUrls.dedupeKey(normalizedUrl),
            title = spec.title.orEmpty(),
            url = normalizedUrl
        )

        // 2) 회차 선택.
        val allEpisodes = if (spec.selection == EpisodeSelection.Current) {
            listOf(currentEpisode)
        } else {
            runCatching { source.getEpisodes(normalizedUrl, session) }.getOrDefault(emptyList())
                .ifEmpty { listOf(currentEpisode) }
        }
        val selected = spec.selection.resolve(allEpisodes, currentUrl = normalizedUrl, currentEpisode = currentEpisode)
        if (selected.isEmpty()) {
            publishFailure(jobId, DownloadErrors.parse("선택한 회차가 없어요."))
            return
        }
        update(jobId) {
            it.copy(
                phase = DownloadJobPhase.DOWNLOADING,
                totalEpisodes = selected.size,
                errors = emptyList(),
                storageShortfall = null
            )
        }

        val runErrors = ArrayList<DownloadError>()
        val runNeedsBrowser = ArrayList<DownloadError>()
        var pageOffset = 0
        var failedEpisodeError: DownloadError? = null

        for ((episodeIndex0, episode) in selected.withIndex()) {
            coroutineContext.ensureActive()
            update(jobId) {
                it.copy(
                    phase = DownloadJobPhase.DOWNLOADING,
                    currentEpisodeIndex = episodeIndex0 + 1,
                    currentEpisodeTitle = episode.title.takeIf { title -> title.isNotBlank() }
                )
            }

            // 3) 회차 페이지에서 이미지 목록을 뽑는다(기존 파서는 어댑터가 그대로 쓴다).
            val pages = when (val result = source.getPages(episode, session)) {
                is SourceResult.NeedsBrowser -> {
                    val error = DownloadError(
                        type = if (result.reason.contains("login", ignoreCase = true)) {
                            DownloadErrorType.LOGIN_REQUIRED
                        } else {
                            DownloadErrorType.NEEDS_BROWSER
                        },
                        retryable = false,
                        userMessage = DownloadErrors.userMessageFor(
                            if (result.reason.contains("login", ignoreCase = true)) {
                                DownloadErrorType.LOGIN_REQUIRED
                            } else {
                                DownloadErrorType.NEEDS_BROWSER
                            }
                        ),
                        detail = "needs browser: ${result.reason}",
                        httpStatus = result.statusCode
                    )
                    runNeedsBrowser.add(error)
                    failedEpisodeError = error
                    update(jobId) { it.copy(errors = runErrors + runNeedsBrowser, currentEpisodeTitle = episode.title.ifBlank { null }) }
                    pageOffset += 0
                    continue
                }

                is SourceResult.Failure -> {
                    runErrors.add(result.error)
                    failedEpisodeError = result.error
                    update(jobId) { it.copy(errors = runErrors + runNeedsBrowser) }
                    continue
                }

                is SourceResult.Success -> result
            }

            val episode = pages.episode
            val titleForWork = spec.title?.takeIf { it.isNotBlank() }
                ?: pages.title?.takeIf { it.isNotBlank() }
                ?: episode.title.takeIf { it.isNotBlank() }
                ?: currentEpisode.title.takeIf { it.isNotBlank() }
                ?: "만화"
            val episodeTitle = episode.title.takeIf { it.isNotBlank() && it != titleForWork }
            val episodeName = fileNameResolver.episodeSegment(episodeIndex0, episodeTitle)
            val episodeUrl = episode.url.ifBlank { normalizedUrl }
            val sourceInterval = if (source.maxPerSecond > 0.0) {
                (1000.0 / source.maxPerSecond).toLong().coerceAtLeast(0L)
            } else 0L
            val markers = spec.challengeMarkers ?: source.browserRequirement().challengeMarkers

            val tasks = pages.pages.mapIndexed { index, image ->
                PageTask(
                    globalIndex = pageOffset + index,
                    episode = episode,
                    episodeUrl = episodeUrl,
                    pageIndex = index,
                    image = image,
                    identity = DownloadIdentity.of(source.id, workId, episode.id, index, image.url),
                    target = fileNameResolver.resolve(
                        root = spec.outputRoot,
                        title = titleForWork,
                        episode = episodeName,
                        pageIndex = index,
                        extension = fileNameResolver.extensionFor(image.url)
                    )
                )
            }
            pageOffset += pages.pages.size

            // 진행 페이지 목록을 확보(이어받기·재시도는 기존 항목을 유지한다).
            ensurePageSlots(jobId, tasks)

            val activeTasks = if (onlyFailedIndices == null) tasks else tasks.filter { it.globalIndex in onlyFailedIndices }
            if (activeTasks.isEmpty()) continue

            // 4) 저장 공간 사전 검사 — 모자라면 한 장도 요청하지 않는다.
            val requiredBytes = StorageGuard.estimateBytes(activeTasks.size, spec.bytesPerPageEstimate)
            when (val check = StorageGuard.check(spec.outputRoot, requiredBytes, storageProbe)) {
                is StorageCheck.Insufficient -> {
                    val error = StorageGuard.errorFor(check.shortfall)
                    update(jobId) {
                        it.copy(
                            phase = DownloadJobPhase.FAILED,
                            storageShortfall = check.shortfall,
                            errors = (it.errors + error).distinct()
                        )
                    }
                    return
                }

                StorageCheck.Enough -> Unit
            }

            // 5) 페이지들을 동시에 받는다. 엔진의 전역 8·호스트 4 제한을 함께 지난다.
            val outcomes = coroutineScope {
                activeTasks.map { task ->
                    async {
                        downloadPage(handle, spec, source, task, markers, sourceInterval, episodeName, titleForWork)
                    }
                }.awaitAll()
            }
            for (outcome in outcomes) {
                if (outcome.needsBrowser) runNeedsBrowser.add(outcome.error!!)
                else if (outcome.status == DownloadStatus.FAILED && outcome.error != null) {
                    if (outcome.error.type != DownloadErrorType.NEEDS_BROWSER &&
                        outcome.error.type != DownloadErrorType.LOGIN_REQUIRED
                    ) {
                        runErrors.add(outcome.error)
                    }
                }
            }
            update(jobId) { it.copy(errors = (runErrors + runNeedsBrowser).toList()) }
        }

        // 6) 마감 단계 — 한 장 실패가 전체를 죽이지 않고, 결과를 상태로 정리한다.
        coroutineContext.ensureActive()
        val latest = progress(jobId) ?: return
        val phase = when {
            runNeedsBrowser.isNotEmpty() && runErrors.isEmpty() -> DownloadJobPhase.NEEDS_BROWSER
            runNeedsBrowser.isNotEmpty() -> DownloadJobPhase.NEEDS_BROWSER
            runErrors.isNotEmpty() || failedEpisodeError != null -> DownloadJobPhase.FAILED
            latest.failedCount > 0 -> DownloadJobPhase.FAILED
            else -> DownloadJobPhase.COMPLETED
        }
        update(jobId) { current ->
            current.copy(
                phase = phase,
                currentEpisodeTitle = null,
                errors = (runErrors + runNeedsBrowser).distinctBy { it.type to it.httpStatus },
                bytesPerSecond = 0L
            )
        }
    }

    private data class PageOutcome(
        val index: Int,
        val status: DownloadStatus,
        val error: DownloadError? = null,
        val bytes: Long = 0L
    ) {
        val needsBrowser: Boolean
            get() = status == DownloadStatus.NEEDS_BROWSER ||
                error?.type == DownloadErrorType.NEEDS_BROWSER ||
                error?.type == DownloadErrorType.LOGIN_REQUIRED
    }

    private data class PageTask(
        val globalIndex: Int,
        val episode: Episode,
        val episodeUrl: String,
        val pageIndex: Int,
        val image: ComicPageImage,
        val identity: DownloadIdentity,
        val target: File
    )

    companion object {
        /** 시작할 때 치울 임시 파일의 최소 나이(지금 다른 작업이 받는 파일은 건드리지 않는다). */
        const val ORPHAN_TEMP_MIN_AGE_MS: Long = 10 * 60 * 1000L
    }

    private suspend fun downloadPage(
        handle: JobHandle,
        spec: DownloadJobSpec,
        source: com.kkabi.comicviewer.core.source.ComicSiteSource,
        task: PageTask,
        markers: List<String>,
        sourceIntervalMillis: Long,
        episodeName: String,
        workTitle: String
    ): PageOutcome {
        val jobId = handle.job.id
        coroutineContext.ensureActive()

        // 이미 정상 저장된 파일은 다시 받지 않는다(신원 5가지 + 실제 파일 존재·크기·디코딩 검증).
        when (val duplicate = duplicateResolver.check(task.identity, task.target)) {
            is DuplicateDecision.Skip -> {
                val size = File(duplicate.record.filePath).takeIf { it.isFile }?.length() ?: duplicate.record.sizeBytes
                setPageState(
                    jobId,
                    PageTaskState(task.globalIndex, task.image.url, DownloadStatus.SKIPPED, bytes = size)
                )
                return PageOutcome(task.globalIndex, DownloadStatus.SKIPPED, bytes = size)
            }

            is DuplicateDecision.Download -> Unit
        }

        handle.inFlight.add(task.target)
        handle.inFlightIdentities[task.globalIndex] = task.identity
        setPageState(jobId, PageTaskState(task.globalIndex, task.image.url, DownloadStatus.DOWNLOADING))
        repository.mark(task.identity, DownloadStatus.DOWNLOADING, task.target.absolutePath)
        try {
            val referer = task.image.referer?.takeIf { it.isNotBlank() } ?: task.episodeUrl
            val baseHeaders = source.buildRequest(task.episodeUrl, task.image.url).headers
            val headers = baseHeaders + ("Referer" to referer)
            // 소스가 허용한 도메인에만 쿠키를 보낸다(모든 사이트·CDN에 무조건 보내지 않는다).
            val cookieDomains = source.allowedCookieDomains(task.episodeUrl)
            val result = engine.download(
                DownloadRequest(
                    url = task.image.url,
                    referer = referer,
                    headers = headers,
                    hostConcurrency = source.maxConcurrent,
                    minIntervalMillis = sourceIntervalMillis,
                    maxAttempts = spec.maxAttempts,
                    challengeMarkers = markers,
                    target = task.target,
                    label = workTitle,
                    minBodySize = spec.minBodySize,
                    cookieDomains = cookieDomains
                )
            )
            return when (result) {
                is DownloadResult.Success -> {
                    repository.mark(
                        task.identity,
                        DownloadStatus.COMPLETED,
                        task.target.absolutePath,
                        sizeBytes = result.size
                    )
                    setPageState(
                        jobId,
                        PageTaskState(task.globalIndex, task.image.url, DownloadStatus.COMPLETED, bytes = result.size)
                    )
                    PageOutcome(task.globalIndex, DownloadStatus.COMPLETED, bytes = result.size)
                }

                is DownloadResult.Cancelled -> throw CancellationException("다운로드가 취소됐어요.")

                is DownloadResult.NeedsBrowser -> {
                    val error = DownloadErrors.from(result)!!
                    repository.mark(task.identity, DownloadStatus.NEEDS_BROWSER, task.target.absolutePath)
                    setPageState(jobId, PageTaskState(task.globalIndex, task.image.url, DownloadStatus.NEEDS_BROWSER, error))
                    PageOutcome(task.globalIndex, DownloadStatus.NEEDS_BROWSER, error)
                }

                else -> {
                    val error = DownloadErrors.from(result) ?: DownloadErrors.fromReason(
                        DownloadFailureReason.UNKNOWN, detail = "알 수 없는 실패"
                    )
                    TempFileManager.cleanupTemp(task.target)
                    repository.mark(task.identity, DownloadStatus.FAILED, task.target.absolutePath)
                    setPageState(jobId, PageTaskState(task.globalIndex, task.image.url, DownloadStatus.FAILED, error))
                    PageOutcome(task.globalIndex, DownloadStatus.FAILED, error)
                }
            }
        } catch (cancelled: CancellationException) {
            // 취소된 장은 완료로 표시하지 않는다.
            repository.mark(task.identity, DownloadStatus.CANCELLED, filePath = null)
            throw cancelled
        } catch (error: Throwable) {
            val mapped = DownloadErrors.fromThrowable(error)
            TempFileManager.cleanupTemp(task.target)
            repository.mark(task.identity, DownloadStatus.FAILED, task.target.absolutePath)
            setPageState(jobId, PageTaskState(task.globalIndex, task.image.url, DownloadStatus.FAILED, mapped))
            return PageOutcome(task.globalIndex, DownloadStatus.FAILED, mapped)
        } finally {
            handle.inFlight.remove(task.target)
            handle.inFlightIdentities.remove(task.globalIndex)
        }
    }

    /** 취소·일시정지로 멈췄을 때 정리한다 — 임시 파일 삭제 · 기록 CANCELLED · 상태 발행. */
    private fun finalizeAfterCancel(handle: JobHandle, paused: Boolean) {
        val jobId = handle.job.id
        val rootPath = handle.job.spec.outputRoot.absolutePath
        for (target in handle.inFlight.toList()) {
            TempFileManager.cleanupTemp(target)
            handle.inFlight.remove(target)
        }
        // 이 작업 폴더 아래에서 아직 진행 중(DOWNLOADING)으로 남은 기록은 모두 CANCELLED로 정리한다.
        for (record in repository.all()) {
            if (record.status == DownloadStatus.DOWNLOADING && record.filePath.startsWith(rootPath)) {
                repository.mark(record.identity, DownloadStatus.CANCELLED, filePath = null)
            }
        }
        for (identity in handle.inFlightIdentities.values.toList()) {
            repository.mark(identity, DownloadStatus.CANCELLED, filePath = null)
        }
        handle.inFlightIdentities.clear()
        update(jobId) { current ->
            val pages = current.pages.map { page ->
                if (page.status == DownloadStatus.QUEUED || page.status == DownloadStatus.DOWNLOADING) {
                    page.copy(status = DownloadStatus.CANCELLED)
                } else page
            }
            pages.let { updated ->
                current.copy(
                    pages = updated,
                    phase = if (paused) DownloadJobPhase.PAUSED else DownloadJobPhase.CANCELLED,
                    currentEpisodeTitle = null,
                    bytesPerSecond = 0L
                ).recount()
            }
        }
    }

    private fun publishFailure(jobId: String, error: DownloadError) {
        update(jobId) {
            it.copy(
                phase = DownloadJobPhase.FAILED,
                currentEpisodeTitle = null,
                errors = (it.errors + error).distinct(),
                bytesPerSecond = 0L
            )
        }
    }

    // ---------------------------------------------------------------- 진행 상황 갱신

    private fun ensurePageSlots(jobId: String, tasks: List<PageTask>) {
        update(jobId) { current ->
            val pages = current.pages.toMutableList()
            for (task in tasks) {
                while (pages.size <= task.globalIndex) {
                    pages.add(PageTaskState(pages.size, "", DownloadStatus.QUEUED))
                }
                if (pages[task.globalIndex].imageUrl.isEmpty()) {
                    pages[task.globalIndex] = PageTaskState(task.globalIndex, task.image.url, DownloadStatus.QUEUED)
                }
            }
            current.copy(pages = pages, totalPages = maxOf(current.totalPages, pages.size)).recount()
        }
    }

    private fun setPageState(jobId: String, state: PageTaskState) {
        update(jobId) { current ->
            val pages = current.pages.toMutableList()
            while (pages.size <= state.index) {
                pages.add(PageTaskState(pages.size, "", DownloadStatus.QUEUED))
            }
            pages[state.index] = state
            current.copy(pages = pages, totalPages = maxOf(current.totalPages, pages.size)).recount()
        }
    }

    private fun update(jobId: String, transform: (DownloadProgress) -> DownloadProgress): DownloadProgress? {
        synchronized(lock) {
            val current = progresses[jobId] ?: return null
            val next = withRates(jobId, transform(current))
            progresses[jobId] = next
            _allProgress.value = LinkedHashMap(progresses)
            if (latestJobId == jobId) _latestProgress.value = next
            return next
        }
    }

    private fun withRates(jobId: String, progress: DownloadProgress): DownloadProgress {
        val handle = handles[jobId] ?: return progress
        if (handle.runStartedAt <= 0L) return progress
        val elapsed = (clock() - handle.runStartedAt).coerceAtLeast(1L)
        val bps = if (progress.bytesDownloaded > 0L) progress.bytesDownloaded * 1000L / elapsed else 0L
        val remaining = (progress.totalPages - progress.completedPages).coerceAtLeast(0)
        val eta = when {
            remaining <= 0 -> 0L.takeIf { progress.totalPages > 0 }
            bps > 0L && progress.completedPages > 0 -> {
                val average = progress.bytesDownloaded / progress.completedPages.coerceAtLeast(1)
                if (average > 0L) remaining * average / bps else null
            }

            else -> null
        }
        return progress.copy(bytesPerSecond = bps, etaSeconds = eta)
    }

    /** 페이지 목록에서 성공·실패·건너뜀 수와 진행률을 다시 센다. */
    private fun DownloadProgress.recount(): DownloadProgress {
        val success = pages.count { it.status == DownloadStatus.COMPLETED }
        val skipped = pages.count { it.status == DownloadStatus.SKIPPED }
        val failed = pages.count { it.status == DownloadStatus.FAILED || it.status == DownloadStatus.NEEDS_BROWSER }
        val bytes = pages.sumOf { it.bytes }
        return copy(
            successCount = success,
            skippedCount = skipped,
            failedCount = failed,
            completedPages = (success + skipped).coerceAtMost(maxOf(totalPages, pages.size)),
            totalPages = maxOf(totalPages, pages.size),
            bytesDownloaded = bytes
        )
    }
}
