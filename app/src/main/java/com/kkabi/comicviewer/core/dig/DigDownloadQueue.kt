package com.kkabi.comicviewer.core.dig

import android.content.Context
import com.kkabi.comicviewer.core.SeriesInfo
import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.download.DownloadEngine
import com.kkabi.comicviewer.core.download.DownloadRequest
import com.kkabi.comicviewer.core.download.DownloadResult
import com.kkabi.comicviewer.core.download.ImageValidation
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.RetryPolicy
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import com.kkabi.comicviewer.core.parser.CountSource
import com.kkabi.comicviewer.core.parser.DigImage
import com.kkabi.comicviewer.core.parser.FamilyHtml
import com.kkabi.comicviewer.core.parser.GenericConfiguredSiteParser
import com.kkabi.comicviewer.core.parser.ParseOutcome
import com.kkabi.comicviewer.core.parser.SiteHttp
import com.kkabi.comicviewer.core.parser.SiteParserRegistry
import com.kkabi.comicviewer.core.parser.browserChallengeFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * P1 공통 영속 다운로드 큐(`AI/specs/P1_IMAGE_DIGGING_PARSER.md` §3 · §4.2).
 *
 * - **회차 동시성** 기본 2 · 범위 1~3([chapterConcurrency]).
 * - **이미지 동시성** 기본 3 · 범위 2~3([imageConcurrency]) — `DownloadRequest.hostConcurrency`로도 넘겨
 *   엔진의 전역 8·호스트 4 상한 안에서 사이트별 상한을 더 좁힌다.
 * - 이미지 한 장은 [DownloadEngine]([RetryPolicy.download] · `ErrorClassifier`)이 받고, `.tmp`에 받아
 *   검증을 통과해야 `%03d.<ext>`로 rename한다(검증된 것만 확정).
 * - 진행·검증 지점은 `{해시}.partial/progress.json`, 완료된 회차는 `{해시}/meta.json`(형식 3 — 기존
 *   `ChapterDownloadStore`가 읽는 형식 2 필드를 그대로 포함)에 기록한다.
 * - 중단(앱 종료·취소) 뒤 재시작하면 `download_queue/queue_v1.json`을 읽어 `.partial`의 검증 파일은 건너뛰고
 *   누락·손상 파일만 다시 받는다. 부분 완료는 [DigItemState.PARTIAL]이며 **완료로 표시하지 않는다**.
 * - 429는 `ViewerError.suggestedWaitMs`를 지켜 [DigItemState.WAITING_RETRY]([DigQueueItem.waitUntilMillis])로
 *   기다리고, 회차 재시도는 최대 [maxItemRetries]회다. 401/403/캡차/Cloudflare는 재시도 없이
 *   [DigItemState.NEEDS_BROWSER] + [BrowserChallenge]로 알린다.
 * - 수집 장 수 vs 기대 장 수를 대조해 [MissingImagesReport]와 [DigQueueItem.missingIndices](0부터)로 보고한다.
 */
class DigDownloadQueue(
    /** 회차 폴더 루트 — 보통 `filesDir/downloaded_chapters`. */
    private val chaptersDir: File,
    /** 큐 상태 파일 폴더 — 보통 `filesDir/download_queue`. */
    private val stateDir: File = File(chaptersDir.parentFile ?: chaptersDir, DIR_NAME),
    private val parsers: SiteParserRegistry = SiteParserRegistry.default(),
    private val engine: DownloadEngine = DownloadEngine(retryPolicy = RetryPolicy.download()),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    chapterConcurrency: Int = DEFAULT_CHAPTER_CONCURRENCY,
    imageConcurrency: Int = DEFAULT_IMAGE_CONCURRENCY,
    private val spaceChecker: StorageSpaceChecker = StorageSpaceChecker.AlwaysAvailable,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val bytesPerImageEstimate: Long = DEFAULT_BYTES_PER_IMAGE,
    private val maxItemRetries: Int = DEFAULT_MAX_ITEM_RETRIES,
    private val minIntervalMillis: Long = 0L,
    private val uuid: () -> String = { UUID.randomUUID().toString().replace("-", "").take(8) }
) {

    /** 앱 내부 저장소 기본값(`filesDir/downloaded_chapters` · `filesDir/download_queue`). */
    constructor(
        context: Context,
        parsers: SiteParserRegistry = SiteParserRegistry.default(),
        engine: DownloadEngine = DownloadEngine(retryPolicy = RetryPolicy.download()),
        scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    ) : this(
        chaptersDir = File(context.applicationContext.filesDir, CHAPTERS_DIR_NAME),
        stateDir = File(context.applicationContext.filesDir, DIR_NAME),
        parsers = parsers,
        engine = engine,
        scope = scope,
        spaceChecker = StorageSpaceChecker.android()
    )

    private val lock = Any()

    /** Lazily indexes completed metadata once; all reads and updates are serialized independently of queue state. */
    private val completedIdentityLock = Any()
    private var completedIdentityIndex: MutableMap<CompletedIdentity, MutableList<CachedCompletedChapter>>? = null
    /** Successful metadata parses only. A failed parse is deliberately not recorded, so the next lookup retries it. */
    private val completedDirectoryStates = LinkedHashMap<String, MetadataFingerprint>()

    /** 회차 동시성(1~3) — `setChapterConcurrency`로 바꿀 수 있다. */
    @Volatile
    private var chapterConcurrencyLimit: Int = chapterConcurrency.coerceIn(MIN_CHAPTER_CONCURRENCY, MAX_CHAPTER_CONCURRENCY)

    /** 이미지 동시성(2~3). */
    val imageConcurrency: Int = imageConcurrency.coerceIn(MIN_IMAGE_CONCURRENCY, MAX_IMAGE_CONCURRENCY)

    private val records = LinkedHashMap<String, ItemRecord>()
    private val active = HashMap<String, Job>()
    private val waitJobs = HashMap<String, Job>()
    private var paused = false
    private var storageWarning: StorageShortfall? = null
    private var restoreWarning: String? = null
    private var closed = false

    private val queueRetryPolicy: RetryPolicy = RetryPolicy.download()

    private val stateFile: File get() = File(stateDir, STATE_FILE)

    private val _snapshot = MutableStateFlow(
        DigQueueSnapshot(
            items = emptyList(),
            running = false,
            paused = false,
            activeChapters = 0,
            chapterConcurrency = chapterConcurrencyLimit
        )
    )

    /** 화면(ui)이 구독하는 큐 전체 스냅샷. */
    val snapshot: StateFlow<DigQueueSnapshot> = _snapshot.asStateFlow()

    private val _events = MutableSharedFlow<DigQueueEvent>(extraBufferCapacity = 128)

    /** 도메인 변경·저장 공간·누락 보고·브라우저 필요·항목 종료 사건. */
    val events: SharedFlow<DigQueueEvent> = _events.asSharedFlow()

    init {
        restoreFromDisk()
    }

    // ---------------------------------------------------------------- 공개 API

    /**
     * 회차들을 큐에 넣는다. 이미 완료된 회차·이미 큐에 있는 회차는 건너뛰고 [EnqueueResult.skipped]로 알린다.
     * 넣은 뒤 일시정지 상태가 아니면 바로 처리를 시작한다.
     */
    fun enqueue(requests: List<DigEnqueueRequest>): EnqueueResult {
        val skipped = ArrayList<EnqueueSkipped>()
        val newIds = ArrayList<String>()
        synchronized(lock) {
            if (closed) return EnqueueResult(emptyList(), emptyList())
            for (raw in requests) {
                val normalized = normalizeRequest(raw) ?: continue
                val parser = resolveParser(normalized)
                val parserId = parser?.id ?: normalized.parserId ?: GENERIC_PARSER_ID
                val origin = parser?.let { parsers.originOf(it) }.orEmpty()
                val resolvedUrl = if (parser != null) SiteHttp.rewriteOrigin(normalized.url, origin) else normalized.url
                val workId = normalized.workId?.takeIf { it.isNotBlank() }
                val episodeId = normalized.episodeId?.takeIf { it.isNotBlank() }
                val id = if (workId != null && episodeId != null) "$parserId:$workId:$episodeId" else idFor(resolvedUrl, parserId)
                val existing = records[id] ?: records.values.firstOrNull {
                    workId != null && episodeId != null && it.workId == workId && it.episodeId == episodeId
                }
                if (existing != null) {
                    skipped.add(
                        EnqueueSkipped(
                            normalized.url,
                            if (existing.state == DigItemState.COMPLETED) SkippedReason.ALREADY_COMPLETED
                            else SkippedReason.DUPLICATE_IN_QUEUE
                        )
                    )
                    continue
                }
                if (isCompletedOnDisk(resolvedUrl) || isCompletedIdentity(workId, episodeId)) {
                    skipped.add(EnqueueSkipped(normalized.url, SkippedReason.ALREADY_COMPLETED))
                    continue
                }
                val now = clock()
                val record = ItemRecord(
                    id = id,
                    request = normalized.copy(url = resolvedUrl),
                    parserId = parserId,
                    siteTargetKey = parser?.siteTargetKey.orEmpty(),
                    originAtEnqueue = origin,
                    resolvedUrl = resolvedUrl,
                    state = DigItemState.QUEUED,
                    title = normalized.title.orEmpty(),
                    seriesTitle = normalized.seriesTitle,
                    seriesKey = normalized.chapter?.seriesKey,
                    images = normalized.images,
                    expectedImages = normalized.expectedCount ?: normalized.images?.size,
                    expectedCountSource = normalized.expectedCountSource,
                    collectedImages = normalized.images?.size ?: 0,
                    prevUrl = normalized.prevUrl ?: normalized.chapter?.prevUrl,
                    nextUrl = normalized.nextUrl ?: normalized.chapter?.nextUrl,
                    workId = normalized.workId,
                    episodeId = normalized.episodeId,
                    createdAt = now,
                    updatedAt = now
                )
                records[id] = record
                newIds.add(id)
            }
            persistStateLocked()
            if (!paused) dispatchLocked() else publishLocked()
            val enqueued = newIds.mapNotNull { records[it] }.map(::toItem)
            return EnqueueResult(enqueued, skipped)
        }
    }

    /** 지금 진행 중인 회차의 현재 패스를 끝낸 뒤 새 회차를 시작하지 않는다. */
    fun pause() {
        synchronized(lock) {
            paused = true
            persistStateLocked()
            publishLocked()
        }
    }

    /** 일시정지를 풀고 (저장 공간 부족으로 멈춘 항목을 포함해) 대기 중 항목을 다시 시작한다. */
    fun resume() {
        synchronized(lock) {
            paused = false
            storageWarning = null
            for (record in records.values) {
                if (record.state == DigItemState.PAUSED) {
                    record.state = DigItemState.QUEUED
                    record.storageShortfall = null
                    record.updatedAt = clock()
                }
            }
            persistStateLocked()
            dispatchLocked()
        }
    }

    /** [url](또는 id) 항목을 취소한다. 받은 검증 파일(`.partial`)은 남긴다. */
    fun cancel(url: String) {
        val record = synchronized(lock) { findRecordLocked(url) } ?: return
        synchronized(lock) {
            record.state = DigItemState.CANCELLED
            record.waitUntilMillis = null
            record.updatedAt = clock()
            waitJobs.remove(record.id)?.cancel()
            active[record.id]?.cancel()
            persistStateLocked()
            publishLocked()
            emit(DigQueueEvent.ItemFinished(record.resolvedUrl, DigItemState.CANCELLED))
        }
    }

    /** 실패·차단·취소된 항목을 처음부터 다시 시도한다(검증된 파일은 건너뛴다). */
    fun retry(url: String): Boolean {
        val record = synchronized(lock) { findRecordLocked(url) } ?: return false
        synchronized(lock) {
            if (record.state == DigItemState.COMPLETED) return false
            waitJobs.remove(record.id)?.cancel()
            active[record.id]?.cancel()
            record.state = DigItemState.QUEUED
            record.retryCount = 0
            record.waitUntilMillis = null
            record.error = null
            record.browser = null
            record.storageShortfall = null
            record.missingOnly = false
            record.updatedAt = clock()
            persistStateLocked()
            if (!paused) dispatchLocked() else publishLocked()
            return true
        }
    }

    /** 누락·손상 장만 다시 받는다(정상 파일은 건너뛴다). 누락 목록이 없으면 false. */
    fun retryMissing(url: String): Boolean {
        val record = synchronized(lock) { findRecordLocked(url) } ?: return false
        synchronized(lock) {
            if (record.state == DigItemState.COMPLETED) return false
            if (record.missingIndices.isEmpty()) return false
            waitJobs.remove(record.id)?.cancel()
            active[record.id]?.cancel()
            record.state = DigItemState.QUEUED
            record.missingOnly = true
            record.retryCount = 0
            record.waitUntilMillis = null
            record.error = null
            record.browser = null
            record.storageShortfall = null
            record.updatedAt = clock()
            persistStateLocked()
            if (!paused) dispatchLocked() else publishLocked()
            return true
        }
    }

    /** 큐에서 항목을 없앤다. `.partial` 임시 폴더는 지우고 완료된 최종 폴더는 남긴다. */
    fun remove(url: String): Boolean {
        val record = synchronized(lock) { findRecordLocked(url) } ?: return false
        synchronized(lock) {
            waitJobs.remove(record.id)?.cancel()
            active.remove(record.id)?.cancel()
            records.remove(record.id)
            persistStateLocked()
            publishLocked()
        }
        runCatching { partialDirFor(record.resolvedUrl).deleteRecursively() }
        return true
    }

    /** 이미지 디코딩 실패(손상 파일)를 알려 그 인덱스만 검증 취소하고 다시 받는다([index]는 0부터). */
    fun reportImageDecodeFailure(url: String, index: Int): Boolean {
        val record = synchronized(lock) { findRecordLocked(url) } ?: return false
        val images = record.images ?: return false
        if (index !in images.indices) return false
        synchronized(lock) {
            waitJobs.remove(record.id)?.cancel()
            active.remove(record.id)?.cancel()
        }
        val partialDir = partialDirFor(record.resolvedUrl)
        val finalDir = finalDirFor(record.resolvedUrl)
        // 이미 완료된 회차의 장이 손상됐다면 완료 폴더를 부분 작업 폴더로 되돌려 그 장만 다시 받게 한다.
        if (finalDir.isDirectory && !partialDir.exists()) {
            invalidateCompletedDirectory(finalDir)
            // 복사까지 실패했으면 유일한 정상 저장본인 완료 폴더를 지우지 않는다.
            val moved = finalDir.renameTo(partialDir) ||
                runCatching { finalDir.copyRecursively(partialDir, overwrite = true) }.getOrDefault(false)
            if (moved) {
                runCatching { finalDir.deleteRecursively() }
                runCatching { File(partialDir, META_NAME).delete() }
            }
        }
        // progress.json이 없으면 남은 파일·매직바이트로 검증 지점을 먼저 재구성해 둔다(다른 정상 장 보호).
        if (!File(partialDir, PROGRESS_NAME).isFile) {
            val rebuilt = reconcilePartial(record, images, partialDir)
            writeProgress(record, rebuilt.values.toList(), clock())
        }
        val remaining = invalidateVerified(partialDir, index)
        synchronized(lock) {
            record.verifiedImages = remaining
            record.missingIndices = (record.missingIndices + index).distinct().sorted()
            record.missing = MissingImagesReport(
                expected = record.expectedImages ?: images.size,
                collected = images.size,
                missingIndices = record.missingIndices,
                pageDisplayed = record.expectedImages
            )
            record.state = DigItemState.QUEUED
            record.missingOnly = true
            record.error = null
            record.browser = null
            record.waitUntilMillis = null
            record.retryCount = 0
            record.updatedAt = clock()
            persistStateLocked()
            if (!paused) dispatchLocked() else publishLocked()
        }
        return true
    }

    /** 회차 동시성(1~3)을 바꾼다. 범위를 벗어나면 잘라 적용한다. */
    fun setChapterConcurrency(value: Int) {
        synchronized(lock) {
            chapterConcurrencyLimit = value.coerceIn(MIN_CHAPTER_CONCURRENCY, MAX_CHAPTER_CONCURRENCY)
            publishLocked()
            if (!paused) dispatchLocked()
        }
    }

    /** 지금 항목 스냅샷 하나. */
    fun item(urlOrId: String): DigQueueItem? = synchronized(lock) { findRecordLocked(urlOrId)?.let(::toItem) }

    /** 대기·진행 중 항목이 모두 끝날 때까지 기다린다(테스트·진단용). 시간 안에 끝나면 true. */
    suspend fun awaitIdle(timeoutMillis: Long = 30_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMillis
        while (System.currentTimeMillis() < deadline) {
            val idle = synchronized(lock) {
                active.isEmpty() && (paused || records.values.none {
                    it.state == DigItemState.QUEUED || it.state == DigItemState.EXTRACTING ||
                        it.state == DigItemState.DOWNLOADING || it.state == DigItemState.WAITING_RETRY
                })
            }
            if (idle) return true
            delay(15)
        }
        return false
    }

    /** 진행·대기 작업을 모두 취소하고 닫는다(테스트의 앱 종료 시뮬레이션용). 상태 파일은 유지된다. */
    fun close() {
        val toCancel = synchronized(lock) {
            persistStateLocked()
            closed = true
            val jobs = active.values.toList() + waitJobs.values.toList()
            active.clear()
            waitJobs.clear()
            jobs
        }
        toCancel.forEach { it.cancel() }
        runCatching { scope.cancel() }
    }

    // ---------------------------------------------------------------- 복원

    private fun restoreFromDisk() {
        synchronized(lock) {
            val file = stateFile
            if (!file.isFile) {
                publishLocked()
                return
            }
            val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
            val state = text?.let { DigQueueJson.stateFromJson(it) }
            if (state == null) {
                val backup = File(stateDir, "${STATE_FILE}.broken-${clock()}")
                runCatching {
                    if (backup.exists()) backup.delete()
                    if (!file.renameTo(backup)) {
                        file.copyTo(backup, overwrite = true)
                        file.delete()
                    }
                }
                restoreWarning = "큐 상태 파일이 손상돼 백업하고 빈 큐로 시작했어요."
                publishLocked()
                emit(DigQueueEvent.RestoreWarning(restoreWarning!!, backup.takeIf { it.exists() }?.name))
                return
            }
            paused = state.paused
            for (stored in state.items) {
                val record = ItemRecord(
                    id = stored.id,
                    request = stored.request,
                    parserId = stored.parserId,
                    siteTargetKey = stored.siteTargetKey,
                    originAtEnqueue = stored.originAtEnqueue,
                    resolvedUrl = stored.url,
                    // 중단된(EXTRACTING/DOWNLOADING/WAITING_RETRY) 항목은 QUEUED로 되돌려 이어받는다.
                    state = when (stored.state) {
                        DigItemState.EXTRACTING, DigItemState.DOWNLOADING, DigItemState.WAITING_RETRY -> DigItemState.QUEUED
                        else -> stored.state
                    },
                    title = stored.title,
                    seriesTitle = stored.seriesTitle,
                    seriesKey = null,
                    images = stored.images,
                    expectedImages = stored.expectedImages,
                    expectedCountSource = stored.expectedCountSource,
                    collectedImages = stored.collectedImages,
                    verifiedImages = stored.verifiedImages,
                    missingIndices = stored.missingIndices,
                    retryCount = stored.retryCount,
                    waitUntilMillis = null,
                    error = stored.error,
                    browser = stored.browser,
                    domainNotice = stored.domainNotice,
                    storageShortfall = stored.storageShortfall,
                    prevUrl = stored.prevUrl,
                    nextUrl = stored.nextUrl,
                    workId = stored.workId,
                    episodeId = stored.episodeId,
                    sourceUrl = stored.sourceUrl,
                    sourceCollectedAtMillis = stored.sourceCollectedAtMillis,
                    createdAt = stored.createdAt,
                    updatedAt = stored.updatedAt,
                    missingOnly = stored.missingOnly
                )
                // .partial에 남은 검증 파일과 대조해 진행량을 되살린다(이미지 목록이 있을 때만).
                val images = record.images
                if (images != null && record.state != DigItemState.COMPLETED) {
                    val sorted = reconcilePartial(record, images, partialDirFor(record.resolvedUrl))
                    val total = expectedTotal(record, images)
                    record.verifiedImages = sorted.size
                    record.collectedImages = images.size
                    record.missingIndices = computeMissing(sorted.keys, total)
                }
                records[record.id] = record
            }
            publishLocked()
            if (!paused) dispatchLocked() else publishLocked()
        }
    }

    // ---------------------------------------------------------------- 디스패치

    private fun dispatchLocked() {
        if (closed || paused) {
            publishLocked()
            return
        }
        var slots = chapterConcurrencyLimit - active.size
        for (record in records.values) {
            if (slots <= 0) break
            if (record.state != DigItemState.QUEUED || active.containsKey(record.id)) continue
            slots--
            val id = record.id
            val job = scope.launch {
                try {
                    processItem(id)
                } catch (_: CancellationException) {
                    // cancel/retry/remove가 상태를 정리한다.
                } finally {
                    synchronized(lock) {
                        active.remove(id)
                        dispatchLocked()
                    }
                }
            }
            active[id] = job
        }
        publishLocked()
    }

    // ---------------------------------------------------------------- 처리

    private suspend fun processItem(id: String) {
        val record = synchronized(lock) { records[id] } ?: return
        if (synchronized(lock) { paused || record.state != DigItemState.QUEUED }) return

        checkDomainChange(record)

        // 1) 이미지 목록이 없으면 파서로 추출
        var images = record.images
        if (images == null) {
            synchronized(lock) {
                if (record.state != DigItemState.QUEUED) return
                record.state = DigItemState.EXTRACTING
                record.updatedAt = clock()
                persistStateLocked()
                publishLocked()
            }
            val parser = parsers.parserById(record.parserId)
            if (parser == null) {
                finishFailure(
                    record,
                    ErrorClassifier.unsupportedSite(url = record.request.url, causeCode = "UNSUPPORTED_SITE"),
                    null
                )
                return
            }
            when (val outcome = parser.extractImageUrls(record.request.url, parsers.contextFor(parser))) {
                is ParseOutcome.Failure -> {
                    finishFailure(record, outcome.error, null)
                    return
                }
                is ParseOutcome.Success -> {
                    val value = outcome.value
                    if (isCompletedIdentity(value.workId, value.episodeId)) {
                        synchronized(lock) {
                            record.workId = value.workId ?: record.workId
                            record.episodeId = value.episodeId ?: record.episodeId
                            record.sourceUrl = value.sourceUrl ?: record.sourceUrl
                            record.sourceCollectedAtMillis = value.collectedAtMillis ?: record.sourceCollectedAtMillis
                            record.state = DigItemState.COMPLETED
                            record.updatedAt = clock()
                            persistStateLocked()
                            publishLocked()
                            emit(DigQueueEvent.ItemFinished(record.resolvedUrl, DigItemState.COMPLETED))
                        }
                        return
                    }
                    synchronized(lock) {
                        record.images = value.images
                        record.title = value.title?.takeIf { it.isNotBlank() } ?: record.title
                        record.seriesTitle = value.seriesTitle ?: record.seriesTitle
                        record.seriesKey = value.seriesKey ?: record.seriesKey
                        record.expectedImages = value.expectedCount ?: record.expectedImages
                        if (value.expectedCountSource != CountSource.UNKNOWN) {
                            record.expectedCountSource = value.expectedCountSource
                        }
                        record.state = DigItemState.QUEUED
                        record.resolvedUrl = value.pageUrl
                        record.prevUrl = value.prevUrl ?: record.prevUrl
                        record.nextUrl = value.nextUrl ?: record.nextUrl
                        record.workId = value.workId ?: record.workId
                        record.episodeId = value.episodeId ?: record.episodeId
                        record.sourceUrl = value.sourceUrl ?: record.sourceUrl
                        record.sourceCollectedAtMillis = value.collectedAtMillis ?: record.sourceCollectedAtMillis
                        record.collectedImages = value.images.size
                        record.request = record.request.copy(url = value.pageUrl)
                        record.updatedAt = clock()
                        persistStateLocked()
                        publishLocked()
                    }
                    images = value.images
                }
            }
        }
        val imageList = images
        if (imageList.isEmpty()) {
            finishFailure(
                record,
                ErrorClassifier.parseOrEmpty(
                    url = record.resolvedUrl,
                    causeCode = "NO_IMAGES",
                    scope = ViewerErrorScope.CHAPTER_IMAGE
                ),
                null
            )
            return
        }

        // 2) 시작 전 저장 공간 체크(§3.3)
        val estimateCount = record.expectedImages ?: imageList.size
        val requiredBytes = requiredBytesFor(estimateCount)
        val available = runCatching { spaceChecker.availableBytes(chaptersDir) }.getOrDefault(Long.MAX_VALUE)
        if (available < requiredBytes) {
            val shortfall = StorageShortfall(requiredBytes, available)
            synchronized(lock) {
                record.storageShortfall = shortfall
                record.state = DigItemState.PAUSED
                record.updatedAt = clock()
                paused = true
                storageWarning = shortfall
                persistStateLocked()
                publishLocked()
                emit(DigQueueEvent.StorageBlocked(shortfall))
            }
            return
        }

        // 3) .partial 폴더와 검증 지점 대조
        val partialDir = partialDirFor(record.resolvedUrl)
        if (!partialDir.isDirectory && !partialDir.mkdirs() && !partialDir.isDirectory) {
            finishFailure(record, storageError("작업 폴더를 만들지 못했어요."), null)
            return
        }
        val progressLock = Any()
        val verified: LinkedHashMap<Int, VerifiedEntry> = synchronized(lock) {
            reconcilePartial(record, imageList, partialDir)
        }
        val totalExpected = expectedTotal(record, imageList)
        publishProgress(record, verified, imageList, totalExpected)
        val missingOnly = record.missingOnly
        val wanted = record.missingIndices.toSet()
        synchronized(lock) {
            if (record.state != DigItemState.QUEUED) return
            if (paused) return
            record.state = DigItemState.DOWNLOADING
            record.error = null
            record.browser = null
            record.missingOnly = false
            record.updatedAt = clock()
            persistStateLocked()
            publishLocked()
        }

        // 4) 받을 인덱스(검증된 것은 건너뛴다)
        val toFetch = imageList.indices.filter { index ->
            !verified.containsKey(index) && (!missingOnly || index in wanted)
        }

        // 5) 이미지 동시성 2~3 안에서 내려받기
        val semaphore = Semaphore(imageConcurrency)
        val failures = ConcurrentHashMap<Int, FailureInfo>()
        coroutineScope {
            toFetch.map { index ->
                async {
                    semaphore.withPermit {
                        currentCoroutineContext().ensureActive()
                        val image = imageList[index]
                        val failure = downloadIndex(
                            record = record,
                            index = index,
                            image = image,
                            partialDir = partialDir,
                            verified = verified,
                            verifiedLock = progressLock,
                            imageList = imageList,
                            totalExpected = totalExpected
                        )
                        if (failure != null) failures[index] = failure
                    }
                }
            }.awaitAll()
        }
        currentCoroutineContext().ensureActive()
        if (synchronized(lock) { record.state == DigItemState.CANCELLED || closed }) return

        // 6) 장 수 대조
        val verifiedCount = synchronized(progressLock) { verified.size }
        val missing = synchronized(progressLock) {
            computeMissing(verified.keys, totalExpected)
        }
        writeProgress(record, synchronized(progressLock) { verified.values.toList() }, clock())
        synchronized(lock) {
            record.verifiedImages = verifiedCount
            record.missingIndices = missing
            record.collectedImages = imageList.size
            record.updatedAt = clock()
        }

        if (missing.isEmpty() && (record.expectedImages == null || verifiedCount >= (record.expectedImages ?: 0))) {
            completeItem(record, synchronized(progressLock) { verified.values.sortedBy { it.index } }, imageList)
            return
        }

        val report = MissingImagesReport(
            expected = record.expectedImages,
            collected = imageList.size,
            missingIndices = missing,
            pageDisplayed = record.expectedImages
        )
        val firstBrowserFailure = failures.values.filter { it.browser != null }.minByOrNull { it.index }
        if (firstBrowserFailure != null) {
            synchronized(lock) {
                record.missing = report
                record.missingIndices = missing
                record.verifiedImages = verifiedCount
                record.browser = firstBrowserFailure.browser
                record.error = firstBrowserFailure.error
                record.state = DigItemState.NEEDS_BROWSER
                record.waitUntilMillis = null
                record.updatedAt = clock()
                persistStateLocked()
                publishLocked()
                emit(DigQueueEvent.MissingReported(record.resolvedUrl, report))
                emit(DigQueueEvent.BrowserRequired(record.resolvedUrl, firstBrowserFailure.browser!!, firstBrowserFailure.error))
                emit(DigQueueEvent.ItemFinished(record.resolvedUrl, DigItemState.NEEDS_BROWSER))
            }
            return
        }

        val sortedFailures = failures.values.sortedBy { it.index }
        val retryableFailure = sortedFailures.firstOrNull { it.retryable }
        val anyError: ViewerError = retryableFailure?.error
            ?: sortedFailures.firstOrNull()?.error
            ?: ErrorClassifier.parseOrEmpty(
                url = record.resolvedUrl,
                causeCode = "MISSING_URL",
                scope = ViewerErrorScope.CHAPTER_IMAGE
            )

        if (retryableFailure != null && record.retryCount < maxItemRetries) {
            val nextRetry = record.retryCount + 1
            val waitMs = queueWaitMillis(retryableFailure.error, nextRetry)
            synchronized(lock) {
                record.missing = report
                record.missingIndices = missing
                record.verifiedImages = verifiedCount
                record.error = anyError
                record.retryCount = nextRetry
                record.waitUntilMillis = clock() + waitMs
                record.state = DigItemState.WAITING_RETRY
                record.updatedAt = clock()
                persistStateLocked()
                publishLocked()
                emit(DigQueueEvent.MissingReported(record.resolvedUrl, report))
            }
            scheduleRetry(record.id, waitMs)
            return
        }

        synchronized(lock) {
            record.missing = report
            record.missingIndices = missing
            record.verifiedImages = verifiedCount
            record.error = anyError
            record.waitUntilMillis = null
            record.state = if (verifiedCount > 0) DigItemState.PARTIAL else DigItemState.FAILED
            record.updatedAt = clock()
            persistStateLocked()
            publishLocked()
            emit(DigQueueEvent.MissingReported(record.resolvedUrl, report))
            emit(DigQueueEvent.ItemFinished(record.resolvedUrl, record.state))
        }
    }

    private fun scheduleRetry(id: String, waitMillis: Long) {
        synchronized(lock) {
            waitJobs.remove(id)?.cancel()
            val job = scope.launch {
                if (waitMillis > 0L) runCatching { sleeper(waitMillis) }
                synchronized(lock) {
                    waitJobs.remove(id)
                    val record = records[id]
                    if (record != null && record.state == DigItemState.WAITING_RETRY) {
                        record.state = DigItemState.QUEUED
                        record.waitUntilMillis = null
                        record.updatedAt = clock()
                        persistStateLocked()
                        dispatchLocked()
                    }
                }
            }
            waitJobs[id] = job
        }
    }

    // ---------------------------------------------------------------- 한 장 받기

    private suspend fun downloadIndex(
        record: ItemRecord,
        index: Int,
        image: DigImage,
        partialDir: File,
        verified: LinkedHashMap<Int, VerifiedEntry>,
        verifiedLock: Any,
        imageList: List<DigImage>,
        totalExpected: Int
    ): FailureInfo? {
        val ext = FamilyHtml.imageExtension(image.url) ?: "jpg"
        val fileName = "%03d.%s".format(index + 1, ext)
        val tmp = File(partialDir, "$fileName.tmp")
        val isConfiguredSource = record.parserId == GenericConfiguredSiteParser.ID
        val headers = if (isConfiguredSource) {
            // Empty explicit Cookie suppresses DownloadEngine's existing browser CookieBridge.
            mapOf("User-Agent" to DEFAULT_UA, "Cookie" to "")
        } else {
            mapOf("User-Agent" to DEFAULT_UA)
        }

        val first = engine.download(
            DownloadRequest(
                url = image.url,
                // 사이트가 요구할 때만 Referer를 보낸다(쿡마나·kmana·마루마루는 실측상 불필요).
                referer = image.referer,
                headers = headers,
                hostConcurrency = imageConcurrency,
                minIntervalMillis = if (isConfiguredSource) {
                    maxOf(minIntervalMillis, GenericConfiguredSiteParser.DEFAULT_IMAGE_PACING_MS)
                } else minIntervalMillis,
                maxAttempts = if (isConfiguredSource) 3 else null,
                target = tmp,
                label = record.title
            )
        )
        when (first) {
            is DownloadResult.Success -> {
                return finalizeImage(record, index, image, fileName, image.url, first, tmp, partialDir, verified, verifiedLock, imageList, totalExpected)
            }
            is DownloadResult.Cancelled -> throw CancellationException("이미지 저장이 취소됐어요.")
            else -> Unit
        }

        var result: DownloadResult = first
        val fallbackUrl = image.fallbackUrl
        if (fallbackUrl != null && shouldTryFallback(result)) {
            runCatching { tmp.delete() }
            val second = engine.download(
                DownloadRequest(
                    url = fallbackUrl,
                    referer = image.referer,
                    headers = headers,
                    hostConcurrency = imageConcurrency,
                    minIntervalMillis = if (isConfiguredSource) {
                        maxOf(minIntervalMillis, GenericConfiguredSiteParser.DEFAULT_IMAGE_PACING_MS)
                    } else minIntervalMillis,
                    maxAttempts = if (isConfiguredSource) 3 else null,
                    target = tmp,
                    label = record.title
                )
            )
            when (second) {
                is DownloadResult.Success -> {
                    return finalizeImage(record, index, image, fileName, fallbackUrl, second, tmp, partialDir, verified, verifiedLock, imageList, totalExpected)
                }
                is DownloadResult.Cancelled -> throw CancellationException("이미지 저장이 취소됐어요.")
                else -> result = second
            }
        }
        runCatching { tmp.delete() }
        val error = ErrorClassifier.fromDownloadResult(result, url = image.url, retryPolicy = RetryPolicy.download())
            ?: ErrorClassifier.parseOrEmpty(
                url = image.url,
                causeCode = "DOWNLOAD_FAILED",
                scope = ViewerErrorScope.CHAPTER_IMAGE
            )
        val browser = (result as? DownloadResult.NeedsBrowser)?.let { challenge ->
            BrowserChallenge(
                chapterUrl = record.resolvedUrl,
                imageUrl = challenge.originalUrl,
                host = challenge.host,
                reason = challenge.reason,
                retryToken = challenge.retryToken
            )
        }
        val retryable = result is DownloadResult.RetryableError && error.retryable
        return FailureInfo(index, error, browser, retryable)
    }

    private fun finalizeImage(
        record: ItemRecord,
        index: Int,
        image: DigImage,
        fileName: String,
        usedUrl: String,
        success: DownloadResult.Success,
        tmp: File,
        partialDir: File,
        verified: LinkedHashMap<Int, VerifiedEntry>,
        verifiedLock: Any,
        imageList: List<DigImage>,
        totalExpected: Int
    ): FailureInfo? {
        val dest = File(partialDir, fileName)
        try {
            if (dest.exists() && !dest.delete()) {
                throw IOException("이미지 파일을 덮어쓸 수 없어요: $fileName")
            }
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                // 정리하지 못한 .tmp는 다음 검증 지점 재구성에서도 지운다.
                tmp.delete()
            }
        } catch (error: IOException) {
            // 검증에 실패한 부분 파일을 남기지 않고, 이 장만 저장 실패로 보고한다.
            runCatching { tmp.delete() }
            return FailureInfo(index, storageError("이미지 파일을 확정하지 못했어요."), browser = null, retryable = false)
        }
        val entry = VerifiedEntry(
            index = index,
            file = fileName,
            sourceUrl = usedUrl,
            originalUrl = image.url,
            cdnHost = SiteHttp.hostOf(usedUrl),
            bytes = success.size,
            referer = record.resolvedUrl
        )
        synchronized(verifiedLock) {
            verified[index] = entry
            writeProgress(record, verified.values.toList(), clock())
            val total = totalExpected
            val missing = computeMissing(verified.keys, total)
            synchronized(lock) {
                record.verifiedImages = verified.size
                record.missingIndices = missing
                record.collectedImages = imageList.size
                record.updatedAt = clock()
                publishLocked()
            }
        }
        return null
    }

    private fun shouldTryFallback(result: DownloadResult): Boolean = when (result) {
        is DownloadResult.RetryableError -> result.reason != com.kkabi.comicviewer.core.download.DownloadFailureReason.RATE_LIMITED
        else -> false
    }

    // ---------------------------------------------------------------- 완료·실패

    private fun completeItem(record: ItemRecord, ordered: List<VerifiedEntry>, imageList: List<DigImage>) {
        val partialDir = partialDirFor(record.resolvedUrl)
        val finalDir = finalDirFor(record.resolvedUrl)
        val now = clock()
        val totalBytes = ordered.sumOf { it.bytes }
        val series = SeriesInfo.resolve(record.title, record.resolvedUrl, record.seriesTitle, record.seriesKey)
        val metaJson = DigQueueJson.buildMetaJson(
            url = record.resolvedUrl,
            title = record.title.ifBlank { record.resolvedUrl },
            prevUrl = record.prevUrl,
            nextUrl = record.nextUrl,
            seriesTitle = series.title,
            seriesKey = series.key,
            savedAtMillis = now,
            collectedAtMillis = now,
            totalBytes = totalBytes,
            verified = ordered,
            originalUrls = ordered.map { it.originalUrl },
            cdnHosts = ordered.mapNotNull { it.cdnHost }.distinct(),
            expectedCount = record.expectedImages ?: imageList.size,
            expectedCountSource = record.expectedCountSource,
            parserId = record.parserId,
            sourceUrl = record.sourceUrl,
            workTitle = record.seriesTitle ?: series.title,
            workId = record.workId,
            episodeId = record.episodeId,
            sourceCollectedAtMillis = record.sourceCollectedAtMillis
        )
        var stage = "작업 폴더를 만들지 못했어요."
        var canCleanFinalDir = false
        val completed = try {
            if (!partialDir.isDirectory && !partialDir.mkdirs() && !partialDir.isDirectory) {
                throw IOException(stage)
            }
            stage = "완료 정보를 쓰지 못했어요."
            val metaFile = File(partialDir, META_NAME)
            DigQueueJson.writeAtomic(metaFile, metaJson)
            if (!metaFile.isFile) throw IOException(stage)
            File(partialDir, PROGRESS_NAME).delete()
            if (finalDir.exists()) {
                invalidateCompletedDirectory(finalDir)
                stage = "기존 완료 폴더를 정리하지 못했어요."
                if (!finalDir.deleteRecursively() && finalDir.exists()) throw IOException(stage)
            }
            canCleanFinalDir = true
            stage = "완료 폴더로 옮기지 못했어요."
            if (!partialDir.renameTo(finalDir)) {
                partialDir.copyRecursively(finalDir, overwrite = true)
                // 복사가 끝났으면 원본 정리는 실패해도 완료 폴더는 유효하다.
                runCatching { partialDir.deleteRecursively() }
            }
            if (!File(finalDir, META_NAME).isFile) throw IOException(stage)
            true
        } catch (error: Exception) {
            // 일부만 만들어진 완료 폴더를 남기지 않는다. .partial의 검증 파일은 재시도용으로 남긴다.
            if (canCleanFinalDir) runCatching { if (finalDir.exists()) finalDir.deleteRecursively() }
            finishFailure(record, storageError(stage), null)
            false
        }
        if (!completed) return
        registerCompletedDirectory(finalDir)
        synchronized(lock) {
            record.verifiedImages = ordered.size
            record.missingIndices = emptyList()
            record.missing = null
            record.collectedImages = imageList.size
            record.error = null
            record.browser = null
            record.waitUntilMillis = null
            record.storageShortfall = null
            record.state = DigItemState.COMPLETED
            record.updatedAt = clock()
            persistStateLocked()
            publishLocked()
            emit(DigQueueEvent.ItemFinished(record.resolvedUrl, DigItemState.COMPLETED))
        }
    }

    /**
     * 기기의 저장소에 쓰거나 옮기지 못했을 때의 오류. 네트워크 오류와 구분되도록 [ViewerErrorCategory.UNKNOWN]과
     * 전용 원인 코드를 쓰고, 자동 재시도로 디스크를 반복해서 두드리지 않도록 retryable은 false로 둔다.
     */
    private fun storageError(detail: String): ViewerError = ViewerError(
        category = ViewerErrorCategory.UNKNOWN,
        retryable = false,
        suggestedWaitMs = null,
        safeSummary = "기기에 저장하지 못했어요. $detail",
        causeCode = CAUSE_STORAGE_WRITE_FAILED,
        scope = ViewerErrorScope.CHAPTER_IMAGE
    )

    private fun finishFailure(record: ItemRecord, error: ViewerError, browser: BrowserChallenge?) {
        synchronized(lock) {
            val challenge = browser ?: if (error.isBlocked || error.suggestsBrowser) {
                browserChallengeFor(record.resolvedUrl, error)
            } else null
            record.error = error
            record.browser = challenge
            record.state = if (challenge != null) DigItemState.NEEDS_BROWSER else DigItemState.FAILED
            record.waitUntilMillis = null
            record.updatedAt = clock()
            persistStateLocked()
            publishLocked()
            if (challenge != null) emit(DigQueueEvent.BrowserRequired(record.resolvedUrl, challenge, error))
            emit(DigQueueEvent.ItemFinished(record.resolvedUrl, record.state))
        }
    }

    // ---------------------------------------------------------------- 도메인 변경

    private fun checkDomainChange(record: ItemRecord) {
        val parser = parsers.parserById(record.parserId) ?: return
        if (record.state == DigItemState.COMPLETED) return
        val current = parsers.originOf(parser)
        if (current.isEmpty() || record.originAtEnqueue.isEmpty()) return
        if (SiteHttp.sameOrigin(current, record.originAtEnqueue)) return

        val oldOrigin = record.originAtEnqueue
        val newUrl = SiteHttp.rewriteOrigin(record.request.url, current)
        synchronized(lock) {
            val affected = records.values.count {
                it.parserId == record.parserId && it.state != DigItemState.COMPLETED && it.state != DigItemState.CANCELLED
            }
            val notice = DomainChangeNotice(
                siteLabel = parser.displayName,
                siteTargetKey = parser.siteTargetKey,
                oldOrigin = oldOrigin,
                newOrigin = current,
                affectedItems = affected
            )
            record.domainNotice = notice
            record.originAtEnqueue = current
            record.resolvedUrl = newUrl
            record.request = record.request.copy(url = newUrl)
            record.updatedAt = clock()
            persistStateLocked()
            publishLocked()
            emit(DigQueueEvent.DomainChanged(notice))
        }
    }

    // ---------------------------------------------------------------- 진행·검증 파일

    private fun reconcilePartial(
        record: ItemRecord,
        images: List<DigImage>,
        partialDir: File
    ): LinkedHashMap<Int, VerifiedEntry> {
        val map = LinkedHashMap<Int, VerifiedEntry>()
        if (!partialDir.isDirectory) return map
        val progressFile = File(partialDir, PROGRESS_NAME)
        val saved = if (progressFile.isFile) {
            runCatching { DigQueueJson.progressFromJson(progressFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else null
        if (saved != null) {
            for (entry in saved.verified) {
                if (entry.index !in images.indices) {
                    runCatching { File(partialDir, entry.file).delete() }
                    continue
                }
                val img = images[entry.index]
                val urlMatches = entry.sourceUrl == img.url ||
                    (img.fallbackUrl != null && entry.sourceUrl == img.fallbackUrl)
                if (!urlMatches) {
                    // 목록이 바뀌었다 — 그 인덱스는 검증을 취소하고 새 URL로 다시 받는다.
                    runCatching { File(partialDir, entry.file).delete() }
                    continue
                }
                val file = File(partialDir, entry.file)
                if (!isValidImageFile(file, entry.bytes.takeIf { it > 0 })) {
                    runCatching { file.delete() }
                    continue
                }
                map[entry.index] = entry
            }
        } else {
            // progress.json이 없거나 깨졌다 — 폴더의 파일 이름·매직바이트로 검증 지점을 재구성한다.
            for (file in partialDir.listFiles().orEmpty().sortedBy { it.name }) {
                if (!file.isFile) continue
                if (file.name.endsWith(".tmp")) {
                    runCatching { file.delete() }
                    continue
                }
                if (file.name == META_NAME || file.name == PROGRESS_NAME) continue
                val match = NUMBERED_FILE.find(file.name) ?: continue
                val index = match.groupValues[1].toIntOrNull()?.minus(1) ?: continue
                if (index !in images.indices) {
                    runCatching { file.delete() }
                    continue
                }
                if (!isValidImageFile(file, null)) {
                    runCatching { file.delete() }
                    continue
                }
                val img = images[index]
                map[index] = VerifiedEntry(
                    index = index,
                    file = file.name,
                    sourceUrl = img.url,
                    originalUrl = img.url,
                    cdnHost = SiteHttp.hostOf(img.url),
                    bytes = file.length(),
                    referer = record.resolvedUrl
                )
            }
        }
        // 검증되지 않은 숫자 파일·임시 파일 정리
        val keep = map.values.map { it.file }.toSet()
        for (file in partialDir.listFiles().orEmpty()) {
            if (!file.isFile) continue
            if (file.name == META_NAME || file.name == PROGRESS_NAME) continue
            if (file.name.endsWith(".tmp") || (NUMBERED_FILE.matches(file.name) && file.name !in keep)) {
                runCatching { file.delete() }
            }
        }
        return map
    }

    private fun isValidImageFile(file: File, expectedBytes: Long?): Boolean {
        if (!file.isFile) return false
        val length = file.length()
        if (length <= 0L) return false
        if (expectedBytes != null && expectedBytes > 0L && length != expectedBytes) return false
        val head = runCatching {
            file.inputStream().use { input ->
                val buffer = ByteArray(ImageValidation.SNIFF_BYTES)
                val read = input.read(buffer)
                if (read <= 0) ByteArray(0) else buffer.copyOf(read)
            }
        }.getOrDefault(ByteArray(0))
        if (head.isEmpty()) return false
        return ImageValidation.inspect(head, length, null, finished = true) is ImageValidation.Verdict.Accepted
    }

    private fun writeProgress(record: ItemRecord, verified: Collection<VerifiedEntry>, updatedAt: Long) {
        val partialDir = partialDirFor(record.resolvedUrl)
        if (!partialDir.exists()) partialDir.mkdirs()
        val ordered = verified.sortedBy { it.index }
        val doc = ProgressDoc(
            chapterUrl = record.request.url,
            resolvedUrl = record.resolvedUrl,
            parserId = record.parserId,
            title = record.title,
            seriesTitle = record.seriesTitle,
            expectedCount = record.expectedImages,
            expectedCountSource = record.expectedCountSource,
            verified = ordered,
            lastVerifiedIndex = ordered.maxOfOrNull { it.index } ?: -1,
            updatedAt = updatedAt
        )
        runCatching {
            DigQueueJson.writeAtomic(File(partialDir, PROGRESS_NAME), DigQueueJson.progressToJson(doc))
        }
    }

    private fun invalidateVerified(partialDir: File, index: Int): Int {
        if (!partialDir.isDirectory) return 0
        val progressFile = File(partialDir, PROGRESS_NAME)
        val saved = if (progressFile.isFile) {
            runCatching { DigQueueJson.progressFromJson(progressFile.readText(Charsets.UTF_8)) }.getOrNull()
        } else null
        val remaining = ArrayList<VerifiedEntry>()
        if (saved != null) {
            for (entry in saved.verified) {
                if (entry.index == index) {
                    runCatching { File(partialDir, entry.file).delete() }
                } else {
                    remaining.add(entry)
                }
            }
        } else {
            for (file in partialDir.listFiles().orEmpty()) {
                val match = NUMBERED_FILE.find(file.name) ?: continue
                if (match.groupValues[1].toIntOrNull() == index + 1) runCatching { file.delete() }
            }
        }
        runCatching {
            val doc = ProgressDoc(
                chapterUrl = saved?.chapterUrl.orEmpty(),
                resolvedUrl = saved?.resolvedUrl.orEmpty(),
                parserId = saved?.parserId.orEmpty(),
                title = saved?.title.orEmpty(),
                seriesTitle = saved?.seriesTitle,
                expectedCount = saved?.expectedCount,
                expectedCountSource = saved?.expectedCountSource ?: CountSource.UNKNOWN,
                verified = remaining,
                lastVerifiedIndex = remaining.maxOfOrNull { it.index } ?: -1,
                updatedAt = clock()
            )
            DigQueueJson.writeAtomic(progressFile, DigQueueJson.progressToJson(doc))
        }
        return remaining.size
    }

    private fun publishProgress(
        record: ItemRecord,
        verified: Map<Int, VerifiedEntry>,
        imageList: List<DigImage>,
        totalExpected: Int
    ) {
        val missing = computeMissing(verified.keys, totalExpected)
        synchronized(lock) {
            record.verifiedImages = verified.size
            record.collectedImages = imageList.size
            record.missingIndices = missing
            record.updatedAt = clock()
            publishLocked()
        }
    }

    private fun computeMissing(verifiedKeys: Set<Int>, totalExpected: Int): List<Int> =
        (0 until totalExpected).filter { it !in verifiedKeys }

    private fun expectedTotal(record: ItemRecord, images: List<DigImage>): Int =
        maxOf(record.expectedImages ?: 0, images.size)

    private fun requiredBytesFor(expectedImages: Int): Long {
        val estimate = expectedImages.coerceAtLeast(1).toLong() * bytesPerImageEstimate
        val margin = maxOf(SAFETY_MARGIN_MIN_BYTES, estimate / 10L)
        return estimate + margin
    }

    private fun queueWaitMillis(error: ViewerError, retryIndex: Int): Long {
        val suggested = error.suggestedWaitMs?.takeIf { it > 0L }
        val backoff = queueRetryPolicy.backoffMillis(retryIndex)
        val wait = suggested ?: backoff
        return wait.coerceIn(0L, queueRetryPolicy.maxSuggestedWaitMs)
    }

    // ---------------------------------------------------------------- 스냅샷·상태 파일

    private fun publishLocked() {
        val items = records.values.map(::toItem)
        val running = active.isNotEmpty() || (!paused && records.values.any { it.state == DigItemState.QUEUED })
        _snapshot.value = DigQueueSnapshot(
            items = items,
            running = running,
            paused = paused,
            activeChapters = active.size,
            chapterConcurrency = chapterConcurrencyLimit,
            storageWarning = storageWarning,
            restoreWarning = restoreWarning
        )
    }

    private fun persistStateLocked() {
        if (closed) return
        val stored = records.values.map { record ->
            StoredQueueItem(
                id = record.id,
                request = record.request,
                parserId = record.parserId,
                siteTargetKey = record.siteTargetKey,
                originAtEnqueue = record.originAtEnqueue,
                url = record.resolvedUrl,
                title = record.title,
                seriesTitle = record.seriesTitle,
                state = record.state,
                expectedImages = record.expectedImages,
                expectedCountSource = record.expectedCountSource,
                verifiedImages = record.verifiedImages,
                collectedImages = record.collectedImages,
                missingIndices = record.missingIndices,
                retryCount = record.retryCount,
                waitUntilMillis = record.waitUntilMillis,
                error = record.error,
                browser = record.browser,
                domainNotice = record.domainNotice,
                storageShortfall = record.storageShortfall,
                prevUrl = record.prevUrl,
                nextUrl = record.nextUrl,
                workId = record.workId,
                episodeId = record.episodeId,
                sourceUrl = record.sourceUrl,
                sourceCollectedAtMillis = record.sourceCollectedAtMillis,
                images = record.images,
                missingOnly = record.missingOnly,
                createdAt = record.createdAt,
                updatedAt = record.updatedAt
            )
        }
        val json = DigQueueJson.stateToJson(paused, stored)
        runCatching { DigQueueJson.writeAtomic(stateFile, json) }
    }

    private fun emit(event: DigQueueEvent) {
        _events.tryEmit(event)
    }

    private fun toItem(record: ItemRecord): DigQueueItem {
        val expected = record.expectedImages
        val percent = if (expected != null && expected > 0) {
            ((record.verifiedImages.toLong() * 100L) / expected.toLong()).toInt().coerceIn(0, 100)
        } else null
        val missing = if (record.missingIndices.isNotEmpty()) {
            MissingImagesReport(
                expected = expected,
                collected = record.collectedImages,
                missingIndices = record.missingIndices,
                pageDisplayed = record.missing?.pageDisplayed ?: expected
            )
        } else record.missing
        return DigQueueItem(
            id = record.id,
            url = record.resolvedUrl,
            parserId = record.parserId,
            title = record.title.ifBlank { record.resolvedUrl },
            seriesTitle = record.seriesTitle,
            state = record.state,
            expectedImages = expected,
            collectedImages = record.collectedImages,
            verifiedImages = record.verifiedImages,
            missingIndices = record.missingIndices,
            percent = percent,
            waitUntilMillis = record.waitUntilMillis,
            retryCount = record.retryCount,
            error = record.error,
            browser = record.browser,
            missing = missing,
            domainNotice = record.domainNotice,
            expectedCountSource = record.expectedCountSource,
            originAtEnqueue = record.originAtEnqueue,
            storageShortfall = record.storageShortfall
        )
    }

    private fun findRecordLocked(urlOrId: String): ItemRecord? {
        val key = urlOrId.trim()
        if (key.isEmpty()) return null
        records[key]?.let { return it }
        return records.values.firstOrNull { it.id == key || it.resolvedUrl == key || it.request.url == key }
    }

    private fun resolveParser(request: DigEnqueueRequest): com.kkabi.comicviewer.core.parser.SiteParser? {
        request.parserId?.takeIf { it.isNotBlank() }?.let { id -> parsers.parserById(id)?.let { return it } }
        return parsers.parserFor(request.url)
    }

    private fun normalizeRequest(raw: DigEnqueueRequest): DigEnqueueRequest? {
        val base = raw.chapter?.let { chapter ->
            raw.copy(
                url = raw.url.ifBlank { chapter.url },
                title = raw.title ?: chapter.title,
                seriesTitle = raw.seriesTitle ?: chapter.seriesTitle,
                images = raw.images ?: chapter.images.mapIndexed { index, image ->
                    DigImage(
                        index = index,
                        url = image.url,
                        cdnHost = SiteHttp.hostOf(image.url),
                        referer = image.referer.ifBlank { chapter.url }.takeIf { it.isNotBlank() }
                    )
                },
                expectedCount = raw.expectedCount ?: chapter.images.size.takeIf { it > 0 },
                expectedCountSource = if (raw.expectedCountSource == CountSource.UNKNOWN && chapter.images.isNotEmpty()) {
                    CountSource.PAGE_DISPLAYED
                } else raw.expectedCountSource,
                prevUrl = raw.prevUrl ?: chapter.prevUrl,
                nextUrl = raw.nextUrl ?: chapter.nextUrl
            )
        } ?: raw
        val url = base.url.trim()
        if (url.isEmpty()) return null
        val images = base.images?.sortedBy { it.index }?.mapIndexed { i, image -> image.copy(index = i) }
        return base.copy(
            url = url,
            images = images,
            expectedCount = base.expectedCount ?: images?.size,
            parserId = base.parserId ?: parsers.parserFor(url)?.id
        )
    }

    private fun idFor(url: String, parserId: String): String {
        val path = SiteHttp.originOf(url)?.let { origin ->
            if (url.startsWith(origin)) url.removePrefix(origin) else url
        } ?: url
        val clean = path.substringBefore('?').substringBefore('#').trim('/')
        return if (clean.isEmpty()) "$parserId:${hashPrefix(url)}" else "$parserId:$clean"
    }

    // ---------------------------------------------------------------- 파일 경로·디스크 확인

    private fun partialDirFor(url: String): File = File(chaptersDir, hashPrefix(url) + PARTIAL_SUFFIX)

    private fun finalDirFor(url: String): File = File(chaptersDir, hashPrefix(url))

    private fun hashPrefix(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.trim().toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (byte in digest) hex.append("%02x".format(byte.toInt() and 0xFF))
        return hex.substring(0, HASH_CHARS)
    }

    /** 완료 폴더에 `meta.json`이 있고 기대 장 수만큼 모든 파일이 검증되는지(§3.4 중복 건너뛰기). */
    private fun isCompletedOnDisk(resolvedUrl: String): Boolean {
        val dir = finalDirFor(resolvedUrl)
        val metaFile = File(dir, META_NAME)
        if (!metaFile.isFile) return false
        val root = runCatching { DigQueueJson.parse(metaFile.readText(Charsets.UTF_8)) }.getOrNull() as? Map<*, *>
            ?: return false
        return hasCompleteFiles(dir, root)
    }

    private fun isCompletedIdentity(workId: String?, episodeId: String?): Boolean {
        val expectedWork = workId?.takeIf { it.isNotBlank() } ?: return false
        val expectedEpisode = episodeId?.takeIf { it.isNotBlank() } ?: return false
        val identity = CompletedIdentity(expectedWork, expectedEpisode)
        synchronized(completedIdentityLock) {
            val index = completedIdentityIndexLocked()
            refreshCompletedIdentityIndexLocked(index)
            val matches = index[identity] ?: return false
            val iterator = matches.listIterator()
            while (iterator.hasNext()) {
                val cached = iterator.next()
                val metadataFile = File(cached.directory, META_NAME)
                if (!metadataFile.isFile) {
                    iterator.remove()
                    completedDirectoryStates.remove(cached.directory.absolutePath)
                    continue
                }
                if (!hasCompleteFiles(cached.directory, cached.metadata)) {
                    // Do not evict incomplete files from the cache: a later image repair must be visible.
                    continue
                }
                return true
            }
            if (matches.isEmpty()) index.remove(identity)
            return false
        }
    }

    /** Loads metadata once per queue instance. Image files are checked only for matching identities. */
    private fun completedIdentityIndexLocked(): MutableMap<CompletedIdentity, MutableList<CachedCompletedChapter>> {
        completedIdentityIndex?.let { return it }
        val index = LinkedHashMap<CompletedIdentity, MutableList<CachedCompletedChapter>>()
        completedIdentityIndex = index
        return index
    }

    /**
     * Reconciles external changes before every identity lookup. The directory listing scan is still O(N);
     * only new/changed meta.json files are parsed. Partial directories are intentionally excluded.
     */
    private fun refreshCompletedIdentityIndexLocked(
        index: MutableMap<CompletedIdentity, MutableList<CachedCompletedChapter>>
    ) {
        val directories = chaptersDir.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.endsWith(PARTIAL_SUFFIX) }
        val seen = HashSet<String>()
        for (directory in directories) {
            val absolute = directory.absoluteFile
            val path = absolute.absolutePath
            seen += path
            val fingerprint = metadataFingerprint(File(absolute, META_NAME))
            val previous = completedDirectoryStates[path]
            if (previous != null && previous == fingerprint) continue

            removeCompletedDirectoryLocked(index, absolute)
            completedDirectoryStates.remove(path)
            if (fingerprint == null) continue
            val metadata = readCompletedMetadata(absolute) ?: continue // retry on the next lookup
            if (fingerprint != metadataFingerprint(File(absolute, META_NAME))) continue
            completedDirectoryStates[path] = fingerprint
            val workId = (metadata["workId"] as? String)?.takeIf { it.isNotBlank() }
            val episodeId = (metadata["episodeId"] as? String)?.takeIf { it.isNotBlank() }
            if (workId != null && episodeId != null) {
                index.getOrPut(CompletedIdentity(workId, episodeId)) { ArrayList() }
                    .add(CachedCompletedChapter(absolute, metadata))
            }
        }
        completedDirectoryStates.keys.toList().filter { it !in seen }.forEach { path ->
            removeCompletedDirectoryLocked(index, File(path))
            completedDirectoryStates.remove(path)
        }
    }

    private fun registerCompletedDirectory(directory: File) {
        synchronized(completedIdentityLock) {
            val index = completedIdentityIndexLocked()
            removeCompletedDirectoryLocked(index, directory)
            completedDirectoryStates.remove(directory.absoluteFile.absolutePath)
            val fingerprint = metadataFingerprint(File(directory, META_NAME)) ?: return
            val metadata = readCompletedMetadata(directory) ?: return
            if (fingerprint != metadataFingerprint(File(directory, META_NAME))) return
            completedDirectoryStates[directory.absoluteFile.absolutePath] = fingerprint
            val workId = (metadata["workId"] as? String)?.takeIf { it.isNotBlank() } ?: return
            val episodeId = (metadata["episodeId"] as? String)?.takeIf { it.isNotBlank() } ?: return
            index.getOrPut(CompletedIdentity(workId, episodeId)) { ArrayList() }
                .add(CachedCompletedChapter(directory.absoluteFile, metadata))
        }
    }

    private fun invalidateCompletedDirectory(directory: File) {
        synchronized(completedIdentityLock) {
            val index = completedIdentityIndex ?: return
            removeCompletedDirectoryLocked(index, directory)
            completedDirectoryStates.remove(directory.absoluteFile.absolutePath)
        }
    }

    private fun removeCompletedDirectoryLocked(
        index: MutableMap<CompletedIdentity, MutableList<CachedCompletedChapter>>,
        directory: File
    ) {
        val path = directory.absolutePath
        val iterator = index.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            entry.value.removeAll { it.directory.absolutePath == path }
            if (entry.value.isEmpty()) iterator.remove()
        }
    }

    private fun readCompletedMetadata(directory: File): Map<*, *>? {
        val metadataFile = File(directory, META_NAME)
        if (!metadataFile.isFile) return null
        return runCatching { DigQueueJson.parse(metadataFile.readText(Charsets.UTF_8)) as? Map<*, *> }
            .getOrNull()
    }

    private fun metadataFingerprint(file: File): MetadataFingerprint? {
        if (!file.isFile) return null
        val attributes = runCatching {
            Files.readAttributes(file.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        }.getOrNull()
        val lastModifiedNanos = attributes?.lastModifiedTime()?.to(java.util.concurrent.TimeUnit.NANOSECONDS)
            ?: file.lastModified() * 1_000_000L
        val fileKey = attributes?.fileKey()?.toString()
        return MetadataFingerprint(file.length(), lastModifiedNanos, fileKey)
    }

    private fun hasCompleteFiles(dir: File, root: Map<*, *>): Boolean {
        val images = (root["images"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.get("file") as? String }
        val expected = (root["imageCount"] as? Number)?.toInt() ?: (root["expectedCount"] as? Number)?.toInt() ?: images.size
        if (images.size < expected || expected <= 0) return false
        var valid = 0
        for (name in images) {
            if (isValidImageFile(File(dir, name), null)) valid++
        }
        return valid >= expected && valid == images.size
    }

    // ---------------------------------------------------------------- 내부 값

    private data class CompletedIdentity(val workId: String, val episodeId: String)

    private data class CachedCompletedChapter(
        val directory: File,
        val metadata: Map<*, *>
    )

    private data class MetadataFingerprint(
        val length: Long,
        val lastModifiedNanos: Long,
        val fileKey: String?
    )

    private class ItemRecord(
        val id: String,
        @Volatile var request: DigEnqueueRequest,
        @Volatile var parserId: String,
        @Volatile var siteTargetKey: String,
        @Volatile var originAtEnqueue: String,
        @Volatile var resolvedUrl: String,
        @Volatile var state: DigItemState,
        @Volatile var title: String,
        @Volatile var seriesTitle: String?,
        @Volatile var seriesKey: String?,
        @Volatile var images: List<DigImage>?,
        @Volatile var expectedImages: Int?,
        @Volatile var expectedCountSource: CountSource,
        @Volatile var collectedImages: Int,
        @Volatile var verifiedImages: Int = 0,
        @Volatile var missingIndices: List<Int> = emptyList(),
        @Volatile var retryCount: Int = 0,
        @Volatile var waitUntilMillis: Long? = null,
        @Volatile var error: ViewerError? = null,
        @Volatile var browser: BrowserChallenge? = null,
        @Volatile var domainNotice: DomainChangeNotice? = null,
        @Volatile var storageShortfall: StorageShortfall? = null,
        @Volatile var prevUrl: String? = null,
        @Volatile var nextUrl: String? = null,
        @Volatile var workId: String? = null,
        @Volatile var episodeId: String? = null,
        @Volatile var sourceUrl: String? = null,
        @Volatile var sourceCollectedAtMillis: Long? = null,
        val createdAt: Long,
        @Volatile var updatedAt: Long,
        @Volatile var missingOnly: Boolean = false,
        @Volatile var missing: MissingImagesReport? = null
    )

    private data class FailureInfo(
        val index: Int,
        val error: ViewerError,
        val browser: BrowserChallenge?,
        val retryable: Boolean
    )

    companion object {
        const val DIR_NAME = "download_queue"
        const val CHAPTERS_DIR_NAME = "downloaded_chapters"
        const val STATE_FILE = "queue_v1.json"
        const val PROGRESS_NAME = "progress.json"
        const val META_NAME = "meta.json"
        const val QUEUE_VERSION = 1

        const val DEFAULT_CHAPTER_CONCURRENCY = 2
        const val MIN_CHAPTER_CONCURRENCY = 1
        const val MAX_CHAPTER_CONCURRENCY = 3

        const val DEFAULT_IMAGE_CONCURRENCY = 3
        const val MIN_IMAGE_CONCURRENCY = 2
        const val MAX_IMAGE_CONCURRENCY = 3

        const val DEFAULT_MAX_ITEM_RETRIES = 3
        const val DEFAULT_BYTES_PER_IMAGE = 1_500_000L
        const val SAFETY_MARGIN_MIN_BYTES = 20L * 1024 * 1024

        const val GENERIC_PARSER_ID = "generic"
        const val CAUSE_STORAGE_WRITE_FAILED = "STORAGE_WRITE_FAILED"
        private const val PARTIAL_SUFFIX = ".partial"
        private const val HASH_CHARS = 16
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Mobile Safari/537.36"
        private val NUMBERED_FILE = Regex("""^(\d{3})\.(jpg|jpeg|png|webp|gif|bmp|avif)$""", RegexOption.IGNORE_CASE)
    }
}
