package com.kkabi.comicviewer.core

import android.content.Context
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/**
 * 다음 화 이미지를 미리 받아 둔다.
 *
 * 별도의 임시 폴더를 관리하지 않고, 화면이 쓰는 것과 같은 Coil 이미지 로더로 요청해서
 * Coil의 디스크 캐시에 넣는다. 그래서 사용자가 다음 화로 넘어가면 같은 주소 요청이
 * 캐시에서 즉시 끝난다. 다음 화를 벗어나면 [cancel]로 진행 중인 작업을 멈추고,
 * 이미 받아 둔 것은 Coil 캐시 정책(기본 2% 디스크)에 따라 자연히 정리된다.
 */
class NextChapterPreloader internal constructor(
    private val repository: ComicRepository,
    private val imageLoader: PreloadImageLoader,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {

    /** 앱에서 쓰는 기본 생성자. 화면과 같은 Coil 이미지 로더로 받고, 캐시도 Coil 것으로 지운다. */
    constructor(context: Context, repository: ComicRepository) : this(
        repository = repository,
        imageLoader = CoilPreloadImageLoader(context),
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    )

    /** [job]·[cacheJob]·[generation]을 함께 지키는 잠금. */
    private val gate = Any()

    private var job: Job? = null

    /** 캐시 비우기 작업. 새로 비우면 이전 것은 취소한다. */
    private var cacheJob: Job? = null

    /**
     * 프리로드 세대. [prefetch]가 시작할 때마다, 그리고 [clearTempCache]가 불릴 때마다 1씩 오른다.
     * 비우기 작업은 자기가 맡은 세대가 그대로일 때만 캐시를 지운다(그 사이 새 프리로드가
     * 시작됐다면 그 작업이 방금 채운 이미지를 지워 버리게 되므로 건너뛴다).
     */
    private var generation = 0L

    /**
     * 미리 받은 화 주소. 폴링하는 쪽(아침 화면)과 받는 쪽(IO 스레드)이 같이 만지므로
     * 모든 접근을 `synchronized(fetched)`로 감싼다(그러지 않으면 순회 중 수정으로 죽는다).
     */
    private val fetched = LinkedHashSet<String>()

    /** 지금까지 미리 받은 화 주소(최근 [HISTORY_LIMIT]개). */
    val prefetchedChapters: Set<String>
        get() = synchronized(fetched) { LinkedHashSet(fetched) }

    /**
     * [nextUrl]의 화를 읽고 앞쪽 [limit]장을 캐시에 넣는다.
     * 이미 받은 화면 다시 하지 않고, 새 요청이 오면 진행 중이던 요청은 취소한다.
     */
    fun prefetch(nextUrl: String?, limit: Int = DEFAULT_LIMIT) {
        if (nextUrl.isNullOrBlank()) return
        if (synchronized(fetched) { nextUrl in fetched }) return
        cancel()
        synchronized(gate) {
            generation += 1
            job = scope.launch {
                val chapter = repository.loadChapter(nextUrl).getOrNull() ?: return@launch
                if (chapter.url != nextUrl) return@launch
                markFetched(chapter.url)
                for (image in chapter.images.take(limit)) {
                    coroutineContext.ensureActive()
                    imageLoader.load(image.url, image.referer)
                }
            }
        }
    }

    /** 다른 화로 넘어갈 때 진행 중인 프리로드를 멈춘다. */
    fun cancel() {
        synchronized(gate) {
            job?.cancel()
            job = null
        }
    }

    /** 기억해 둔 "이미 받은 화" 목록을 비운다(캐시 자체를 지우지는 않는다). */
    fun forgetAll() {
        synchronized(fetched) { fetched.clear() }
    }

    /**
     * 미리 받아 둔 임시 캐시를 모두 비운다(저장 공간이 부족하거나, 설정에서 "캐시 비우기"를 눌렀을 때).
     *
     * 진행 중인 프리로드를 멈추고, [prefetchedChapters] 기록과 Coil의 메모리·디스크 캐시를 지운다.
     * Coil 캐시만 비우므로 앱 내부 저장소의 오프라인 다운로드 회차
     * (`filesDir/downloaded_chapters/`, [ChapterDownloadStore])는 그대로 남는다.
     *
     * 뷰어 이탈·`ON_STOP`·`ViewModel.onCleared()`처럼 **메인 스레드**에서 불리므로 이 함수는
     * 바로 돌아오고, 실제로는(디스크 캐시 clear는 블로킹이다) 아래 순서로 IO 스레드에서 한다.
     *
     * 1. 부른 자리에서 프리로드를 취소하고 기록을 비운다(순서 유지).
     * 2. IO 스레드에서 방금 취소한 프리로드가 완전히 멈출 때까지 기다린다(쓰던 파일과 부딪히지 않게).
     * 3. 그 뒤에 캐시를 지운다. 기다리는 사이 새 프리로드가 시작됐다면 지우지 않는다
     *    (새로 받은 이미지를 지워 버리면 안 되므로). 그 캐시는 다음 비우기에서 정리된다.
     */
    fun clearTempCache() {
        val cancelled: Job?
        val clearGeneration: Long
        synchronized(gate) {
            cancelled = job
            job = null
            generation += 1
            clearGeneration = generation
        }
        cancelled?.cancel()
        forgetAll()
        synchronized(gate) {
            cacheJob?.cancel()
            cacheJob = scope.launch {
                cancelled?.join()
                val stillWanted = synchronized(gate) { generation == clearGeneration }
                if (!stillWanted) return@launch
                imageLoader.clearCaches()
            }
        }
    }

    private fun markFetched(url: String) {
        synchronized(fetched) {
            fetched.add(url)
            while (fetched.size > HISTORY_LIMIT) {
                val first = fetched.firstOrNull() ?: break
                fetched.remove(first)
            }
        }
    }

    companion object {
        /** 한 화에서 미리 받을 장수. 너무 많으면 데이터를 낭비한다. */
        const val DEFAULT_LIMIT = 20

        /** "이미 받은 화"로 기억하는 최근 화 수. 넘으면 오래된 것부터 잊는다. */
        private const val HISTORY_LIMIT = 2
    }
}

/**
 * 프리로드가 이미지를 요청하고 캐시를 비우는 통로.
 *
 * 앱에서는 Coil을 쓰지만([CoilPreloadImageLoader]) 단위 테스트에서는 안드로이드 Context 없이
 * [NextChapterPreloader]를 돌릴 수 있도록 이 경계를 둔다.
 */
internal interface PreloadImageLoader {

    /** [url]을 미리 받아 캐시에 넣는다. 실패해도 예외를 던지지 않는다. */
    suspend fun load(url: String, referer: String)

    /** 메모리·디스크 캐시를 지운다. 디스크 쪽은 블로킹이므로 IO 스레드에서만 부른다. */
    fun clearCaches()
}

/** 화면과 같은 Coil 이미지 로더를 쓰는 [PreloadImageLoader]. */
internal class CoilPreloadImageLoader(private val context: Context) : PreloadImageLoader {

    override suspend fun load(url: String, referer: String) {
        val request = ImageRequest.Builder(context)
            .data(url)
            .setHeader("Referer", referer)
            .setHeader("User-Agent", ComicExtractor.UA)
            .size(PREFETCH_SIZE_PX)
            .memoryCachePolicy(CachePolicy.ENABLED)
            .diskCachePolicy(CachePolicy.ENABLED)
            .build()
        runCatching { context.imageLoader.execute(request) }
    }

    override fun clearCaches() {
        context.imageLoader.memoryCache?.clear()
        runCatching { context.imageLoader.diskCache?.clear() }
    }

    private companion object {
        /** 미리 받을 때 요청하는 이미지 크기(px). 뷰어가 쓰는 크기와 맞춘다. */
        const val PREFETCH_SIZE_PX = 1080
    }
}
