package com.kkabi.comicviewer.core

import android.content.Context
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 다음 화 이미지를 미리 받아 둔다.
 *
 * 별도의 임시 폴더를 관리하지 않고, 화면이 쓰는 것과 같은 Coil 이미지 로더로 요청해서
 * Coil의 디스크 캐시에 넣는다. 그래서 사용자가 다음 화로 넘어가면 같은 주소 요청이
 * 캐시에서 즉시 끝난다. 다음 화를 벗어나면 [cancel]로 진행 중인 작업을 멈추고,
 * 이미 받아 둔 것은 Coil 캐시 정책(기본 2% 디스크)에 따라 자연히 정리된다.
 */
class NextChapterPreloader(
    private val context: Context,
    private val repository: ComicRepository
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val fetched = LinkedHashSet<String>()

    /** 지금까지 미리 받은 화 주소(최근 [HISTORY_LIMIT]개). */
    val prefetchedChapters: Set<String> get() = fetched.toSet()

    /**
     * [nextUrl]의 화를 읽고 앞쪽 [limit]장을 캐시에 넣는다.
     * 이미 받은 화면 다시 하지 않고, 새 요청이 오면 진행 중이던 요청은 취소한다.
     */
    fun prefetch(nextUrl: String?, limit: Int = DEFAULT_LIMIT) {
        if (nextUrl.isNullOrBlank()) return
        if (nextUrl in fetched) return
        cancel()
        job = scope.launch {
            val chapter = repository.loadChapter(nextUrl).getOrNull() ?: return@launch
            if (chapter.url != nextUrl) return@launch
            markFetched(chapter.url)
            for (image in chapter.images.take(limit)) {
                val request = ImageRequest.Builder(context)
                    .data(image.url)
                    .setHeader("Referer", image.referer)
                    .setHeader("User-Agent", ComicExtractor.UA)
                    .size(PREFETCH_SIZE_PX)
                    .memoryCachePolicy(CachePolicy.ENABLED)
                    .diskCachePolicy(CachePolicy.ENABLED)
                    .build()
                runCatching { context.imageLoader.execute(request) }
            }
        }
    }

    /** 다른 화로 넘어갈 때 진행 중인 프리로드를 멈춘다. */
    fun cancel() {
        job?.cancel()
        job = null
    }

    /** 기억해 둔 "이미 받은 화" 목록을 비운다(캐시 자체를 지우지는 않는다). */
    fun forgetAll() {
        fetched.clear()
    }

    private fun markFetched(url: String) {
        fetched.add(url)
        while (fetched.size > HISTORY_LIMIT) {
            val first = fetched.firstOrNull() ?: break
            fetched.remove(first)
        }
    }

    companion object {
        /** 한 화에서 미리 받을 장수. 너무 많으면 데이터를 낭비한다. */
        const val DEFAULT_LIMIT = 20
        private const val HISTORY_LIMIT = 3
        private const val PREFETCH_SIZE_PX = 1080
    }
}
