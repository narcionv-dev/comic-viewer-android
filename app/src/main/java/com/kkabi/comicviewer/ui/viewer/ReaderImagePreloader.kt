package com.kkabi.comicviewer.ui.viewer

import android.content.Context
import coil.ImageLoader
import coil.request.CachePolicy
import coil.request.Disposable
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.ComicImage

/**
 * 프리로드 요청 한 건의 결과.
 *
 * Coil의 [SuccessResult]·[ErrorResult]를 이 작은 값으로 바꿔, 실패는 조용히 넘기고
 * 같은 계획에서 다시 시도하지 않는다(재시도 폭주 방지).
 */
internal sealed interface ReaderPreloadOutcome {
    data object Success : ReaderPreloadOutcome
    data class Failure(val message: String? = null) : ReaderPreloadOutcome
    data object Skipped : ReaderPreloadOutcome
}

/**
 * 프리로드 요청 하나. Android 타입을 담지 않아 JVM 테스트에서 그대로 검사할 수 있다.
 *
 * - [memoryCache]가 false면 `memoryCachePolicy(CachePolicy.DISABLED)`로 메모리에는 남기지 않고
 *   디스크 캐시만 채운다([ReaderPreloadTier.DISK_ONLY]).
 * - [memoryCacheKey]는 화면의 [ChapterImage]가 쓰는 것과 같은 키라, 프리로드가 채운 그림을
 *   화면이 바로 메모리 캐시에서 그린다.
 */
internal data class ReaderPreloadRequest(
    val key: String,
    val url: String,
    val referer: String,
    val tier: ReaderPreloadTier,
    val memoryCache: Boolean,
    val diskCache: Boolean,
    val memoryCacheKey: String?,
    val sizePx: Int = DEFAULT_PRELOAD_SIZE_PX
) {
    companion object {
        /** 프리로드 요청 크기(px). 뷰어가 쓰는 너비와 맞춘다([NextChapterPreloader]와 같은 값). */
        const val DEFAULT_PRELOAD_SIZE_PX = 1080
    }
}

/** 프리로드 한 건을 취소하는 핸들. Coil [Disposable]을 감싼다. */
internal fun interface ReaderPreloadHandle {
    /** 진행 중인 요청을 취소한다. 이미 끝난 요청에 불러도 안전하다. */
    fun dispose()
}

/**
 * 프리로드 실행 경계.
 *
 * 앱에서는 Coil 2.7.0 [ImageLoader]를 쓰는 [CoilReaderPreloadDispatcher]가 구현하고,
 * 단위 테스트에서는 가짜 구현으로 동시 요청 상한·범위 밖 취소·실패 가드를 확인한다.
 */
internal interface ReaderPreloadDispatcher {
    fun enqueue(
        request: ReaderPreloadRequest,
        onFinished: (ReaderPreloadOutcome) -> Unit
    ): ReaderPreloadHandle
}

/**
 * Coil **2.7.0** 기반 프리로드 실행기.
 *
 * 화면([ChapterImage])과 같은 Coil 로더([ComicImages.imageLoader])를 쓴다.
 * `ImageLoader.enqueue(request)`가 돌려주는 [Disposable]을 [ReaderPreloadHandle]로 감싸
 * 범위 밖 요청을 `dispose()`로 취소하고, `ImageRequest.Builder.listener`의
 * [SuccessResult]·[ErrorResult]로 결과를 확인한다. (Coil 3 API를 쓰지 않는다.)
 */
internal class CoilReaderPreloadDispatcher(
    context: Context,
    private val imageLoader: ImageLoader = ComicImages.imageLoader(context.applicationContext)
) : ReaderPreloadDispatcher {

    /** applicationContext만 보관한다(Activity를 붙잡지 않는다). */
    private val appContext: Context = context.applicationContext

    override fun enqueue(
        request: ReaderPreloadRequest,
        onFinished: (ReaderPreloadOutcome) -> Unit
    ): ReaderPreloadHandle {
        val imageRequest = ImageRequest.Builder(appContext)
            .data(request.url)
            .setHeader("Referer", request.referer)
            .setHeader("User-Agent", ComicExtractor.UA)
            .size(request.sizePx)
            .apply {
                request.memoryCacheKey?.let { memoryCacheKey(it) }
                memoryCachePolicy(
                    if (request.memoryCache) CachePolicy.ENABLED else CachePolicy.DISABLED
                )
                diskCachePolicy(
                    if (request.diskCache) CachePolicy.ENABLED else CachePolicy.DISABLED
                )
            }
            .listener(
                onSuccess = { _, _: SuccessResult -> onFinished(ReaderPreloadOutcome.Success) },
                onError = { _, result: ErrorResult ->
                    // 실패는 조용히 넘긴다(앱을 죽이거나 재시도 폭주를 만들지 않는다).
                    onFinished(ReaderPreloadOutcome.Failure(result.throwable.message))
                }
            )
            .build()

        val disposable: Disposable = try {
            imageLoader.enqueue(imageRequest)
        } catch (error: Throwable) {
            onFinished(ReaderPreloadOutcome.Failure(error.message))
            return ReaderPreloadHandle { }
        }
        return ReaderPreloadHandle { runCatching { disposable.dispose() } }
    }
}

/**
 * P2-4 리더 전용 이미지 프리로더(현재 회차).
 *
 * [NextChapterPreloader]가 **다음 화 첫 20장**을 미리 받는 것과 역할이 다르다.
 * 이 프리로더는 **지금 읽는 화**의 [ReaderPreloadPlanner] 계획을 실행한다:
 * - 현재 화면 최우선(첫 진입이면 첫 3장) → 메모리+디스크
 * - 앞 1장·뒤 3장 → 메모리+디스크
 * - 그 너머 뒤 5장 → 디스크 캐시만(`memoryCachePolicy(DISABLED)`, OOM 방지)
 *
 * 동작 규칙:
 * - 동시에 최대 [ReaderPreloadPlanner.MAX_CONCURRENT_REQUESTS]건만 진행하고 나머지는 대기열에 둔다.
 * - [preload]가 새 계획을 받으면 **새 범위에 없는 진행 중 요청만** `dispose()`하고,
 *   새 범위에 남은 요청·이미 받은 요청은 그대로 둔다.
 * - 실패한 요청은 같은 계획에서 다시 시도하지 않는다(재시도 폭주 방지).
 * - 오프라인(`file:` 등)·빈 주소는 건너뛴다.
 * - [cancelAll]은 진행 중·대기 중인 리더 프리로드만 모두 취소한다. `DigDownloadQueue` 같은
 *   영속 다운로드 큐와는 아무 상태도 공유하지 않는다(별도 Coil 요청·별도 작업).
 * - Activity/Context를 보관하지 않는다. Context는 [CoilReaderPreloadDispatcher]가
 *   applicationContext로만 들고 있다.
 */
class ReaderImagePreloader internal constructor(
    private val dispatcher: ReaderPreloadDispatcher,
    private val maxConcurrent: Int = ReaderPreloadPlanner.MAX_CONCURRENT_REQUESTS
) {

    /** 앱에서 쓰는 생성자. applicationContext로만 만든다. */
    constructor(context: Context) : this(
        dispatcher = CoilReaderPreloadDispatcher(context.applicationContext)
    )

    /** 진행 중인 요청 하나. 핸들은 `enqueue`가 돌려주는 순간 채워진다(동기 콜백 대비). */
    private class ActiveEntry(
        val request: ReaderPreloadRequest,
        val token: Long,
        var handle: ReaderPreloadHandle? = null
    )

    private val lock = Any()

    private var plan: ReaderPreloadPlan = ReaderPreloadPlan.EMPTY
    private var chapterUrl: String = ""
    private var currentKeys: Set<String> = emptySet()
    private var signature: String = ""
    private var nextToken: Long = 0L
    private var dispatching: Boolean = false

    /** 요청 키 → 진행 중 요청. 넣은 순서를 유지해 우선순위 확인에 쓴다. */
    private val active = LinkedHashMap<String, ActiveEntry>()

    /** 아직 시작하지 않은 요청(우선순위 순). */
    private val pending = ArrayDeque<ReaderPreloadRequest>()
    private val queuedKeys = HashSet<String>()
    private val completedKeys = HashSet<String>()
    private val failedKeys = HashSet<String>()

    /**
     * [chapterUrl] 화의 [images]에서 [currentIndex] 장 기준으로 프리로드 계획을 세워 실행한다.
     *
     * 같은 계획(같은 화·같은 위치·같은 이미지·같은 새로고침 값)을 다시 부르면 아무 일도 하지 않는다.
     * [firstEntry]는 첫 장(0)일 때 true로 두면 첫 3장을 최우선으로 채운다.
     */
    fun preload(
        chapterUrl: String,
        images: List<ComicImage>,
        currentIndex: Int,
        firstEntry: Boolean = currentIndex == 0,
        refreshNonce: Int = 0
    ) {
        if (images.isEmpty()) {
            cancelAll()
            return
        }
        val toDispose = ArrayList<ReaderPreloadHandle>()
        synchronized(lock) {
            val nextPlan = ReaderPreloadPlanner.plan(
                currentIndex = currentIndex,
                totalCount = images.size,
                chapterUrl = chapterUrl,
                firstEntry = firstEntry
            )
            val nextKeys = nextPlan.keys(chapterUrl)
            val nextSignature = buildString {
                append(chapterUrl).append('|')
                append(images.size).append('|')
                append(images.hashCode()).append('|')
                append(nextPlan.currentIndex).append('|')
                append(firstEntry).append('|')
                append(refreshNonce).append('|')
                append(nextPlan.immediate).append('|')
                append(nextPlan.adjacent).append('|')
                append(nextPlan.diskOnly)
            }
            if (nextSignature == signature) return@synchronized

            signature = nextSignature
            plan = nextPlan
            this.chapterUrl = chapterUrl

            // 1) 새 범위 밖으로 밀려난 진행 중 요청만 취소한다(범위 안에 남은 요청은 유지).
            val staleActiveKeys = active.keys.filter { it !in nextKeys }
            for (key in staleActiveKeys) {
                active.remove(key)?.handle?.let { toDispose.add(it) }
            }
            pending.clear()
            queuedKeys.clear()
            currentKeys = nextKeys
            completedKeys.retainAll(nextKeys)
            failedKeys.retainAll(nextKeys)

            // 2) 새 계획을 우선순위(즉시 → 인접 → 원거리 디스크) 순으로 다시 대기열에 넣는다.
            for (entry in nextPlan.entries()) {
                val image = images.getOrNull(entry.index) ?: continue
                val key = nextPlan.keyOf(chapterUrl, entry.index)
                if (key in active || key in completedKeys || key in failedKeys) continue
                if (!isPreloadableUrl(image.url)) {
                    // 오프라인 저장본(file:)처럼 디스크 프리로드가 필요 없는 주소는 건너뛴다.
                    completedKeys.add(key)
                    continue
                }
                pending.addLast(buildRequest(nextPlan, chapterUrl, entry, image, refreshNonce))
                queuedKeys.add(key)
            }

            // 3) 빈 자리만큼 대기열에서 꺼내 실행한다(최대 maxConcurrent).
            dispatchLocked()
        }
        toDispose.forEach { handle -> runCatching { handle.dispose() } }
    }

    /**
     * 리더 프리로드를 모두 취소하고 계획을 비운다.
     * `ON_STOP`·화면 이탈 때 부른다. 부른 뒤 다시 [preload]하면 같은 자리에서 새로 시작한다.
     */
    fun cancelAll() {
        val toDispose = ArrayList<ReaderPreloadHandle>()
        synchronized(lock) {
            for (entry in active.values) entry.handle?.let { toDispose.add(it) }
            active.clear()
            pending.clear()
            queuedKeys.clear()
            completedKeys.clear()
            failedKeys.clear()
            currentKeys = emptySet()
            signature = ""
            plan = ReaderPreloadPlan.EMPTY
            chapterUrl = ""
        }
        toDispose.forEach { handle -> runCatching { handle.dispose() } }
    }

    /** 화면이 완전히 사라질 때(dispose) 정리한다. */
    fun dispose() = cancelAll()

    // ------------------------------------------------------------ 내부

    private fun dispatchLocked() {
        if (dispatching) return
        dispatching = true
        try {
            while (active.size < maxConcurrent && pending.isNotEmpty()) {
                val request = pending.removeFirst()
                queuedKeys.remove(request.key)
                if (request.key !in currentKeys) continue
                if (request.key in active || request.key in completedKeys || request.key in failedKeys) continue

                val token = ++nextToken
                active[request.key] = ActiveEntry(request, token)
                val handle: ReaderPreloadHandle? = try {
                    dispatcher.enqueue(request) { outcome -> onRequestFinished(request.key, token, outcome) }
                } catch (error: Throwable) {
                    onRequestFinished(request.key, token, ReaderPreloadOutcome.Failure(error.message))
                    null
                }
                val entry = active[request.key]
                if (entry != null && entry.token == token) {
                    entry.handle = handle
                } else if (request.key !in completedKeys && request.key !in failedKeys) {
                    // 동기 콜백으로 끝나지 않았는데 항목이 사라졌다면 이미 취소된 것이다.
                    runCatching { handle?.dispose() }
                }
            }
        } finally {
            dispatching = false
        }
    }

    private fun onRequestFinished(key: String, token: Long, outcome: ReaderPreloadOutcome) {
        synchronized(lock) {
            val entry = active[key] ?: return
            if (entry.token != token) return
            active.remove(key)
            if (key in currentKeys) {
                when (outcome) {
                    ReaderPreloadOutcome.Success, ReaderPreloadOutcome.Skipped -> completedKeys.add(key)
                    // 실패는 조용히 넘기고 같은 계획에서는 다시 시도하지 않는다(재시도 폭주 방지).
                    is ReaderPreloadOutcome.Failure -> failedKeys.add(key)
                }
            }
            dispatchLocked()
        }
    }

    private fun buildRequest(
        preloadPlan: ReaderPreloadPlan,
        chapterUrl: String,
        entry: ReaderPreloadEntry,
        image: ComicImage,
        refreshNonce: Int
    ): ReaderPreloadRequest {
        val url = image.url.trim()
        val memory = entry.tier != ReaderPreloadTier.DISK_ONLY
        return ReaderPreloadRequest(
            key = preloadPlan.keyOf(chapterUrl, entry.index),
            url = url,
            referer = image.referer.ifBlank { chapterUrl },
            tier = entry.tier,
            memoryCache = memory,
            diskCache = true,
            memoryCacheKey = if (memory) readerImageMemoryCacheKey(url, refreshNonce, 0) else null,
            sizePx = ReaderPreloadRequest.DEFAULT_PRELOAD_SIZE_PX
        )
    }

    private fun isPreloadableUrl(url: String): Boolean {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return false
        val lower = trimmed.lowercase()
        return lower.startsWith("http://") || lower.startsWith("https://")
    }

    // ------------------------------------------------------------ 테스트·진단용 읽기 전용

    internal fun activeKeys(): Set<String> = synchronized(lock) { LinkedHashSet(active.keys) }

    internal fun pendingKeys(): Set<String> = synchronized(lock) {
        pending.mapTo(LinkedHashSet()) { it.key }
    }

    internal fun completedKeys(): Set<String> = synchronized(lock) { LinkedHashSet(completedKeys) }

    internal fun failedKeys(): Set<String> = synchronized(lock) { LinkedHashSet(failedKeys) }

    internal fun currentPlan(): ReaderPreloadPlan = synchronized(lock) { plan }

    internal fun maxConcurrentRequests(): Int = maxConcurrent
}
