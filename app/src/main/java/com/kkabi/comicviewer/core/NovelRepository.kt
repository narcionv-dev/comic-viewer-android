package com.kkabi.comicviewer.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 화면(ui)이 소설 코어에 접근하는 통로.
 *
 * ui 쪽은 OkHttp나 Jsoup를 몰라도 되고, [loadChapter]만 호출하면 된다.
 * 네트워크·파일 작업은 항상 IO 디스패처에서 돌고, 실패는 [Result.failure]로 돌아온다
 * ([NovelExtractException]의 message를 그대로 보여 주면 된다).
 *
 * [store]를 넘기면 [loadChapter]가 저장본을 먼저 본다(인터넷 없이 열기).
 *
 * **[siteSources]**는 서버 HTML에 본문이 없는 사이트(SPA)를 그 사이트의 API로 여는 소스다. 화 주소의
 * 호스트가 소스에 해당하면 [NovelExtractor]의 HTML 추출보다 먼저 쓰고, 소스가 실패하면 기존 추출로 넘어간다
 * (그래서 지금까지 열리던 주소는 그대로 열린다). 기본값은 마루마루 소스 하나다.
 *
 * 소스로 화를 열면 그 작품의 회차 목록을 [NovelStore]의 `_series.json`에 남긴다. 다음 실행에서 목록을
 * 다시 받지 않으려는 것이다(마루마루 200화 목록은 100건씩 3번에 나뉘어 온다).
 */
class NovelRepository(
    val extractor: NovelExtractor = NovelExtractor(),
    val store: NovelStore? = null,
    val siteSources: List<NovelSiteSource> = listOf(MarumaruNovelSource())
) {

    /**
     * [url]의 화를 읽어 온다. 호출하는 쪽은 메인 스레드여도 된다.
     *
     * [forceNetwork]가 false면(기본값) 저장해 둔 화가 있을 때 네트워크를 타지 않고 그걸 돌려준다.
     * true면 저장본을 건너뛰고 사이트에서 새로 읽는다(새로고침).
     *
     * 사이트 전용 소스([siteSources])가 있는 호스트면 그 소스를 먼저 쓰고, 실패하면 [extractor]로 폴백한다.
     * 둘 다 실패하면 소스의 실패(더 구체적인 안내 문장)를 돌려준다.
     */
    suspend fun loadChapter(
        url: String,
        forceNetwork: Boolean = false
    ): Result<NovelChapter> = withContext(Dispatchers.IO) {
        runCatching {
            val target = NovelExtractor.normalizeUrl(url)
            if (!forceNetwork) {
                val local = runCatching { store?.loadChapter(target) }.getOrNull()
                if (local != null) return@runCatching local
            }
            val source = sourceFor(target) ?: return@runCatching extractor.extract(target)
            val chapter = loadFromSource(source, target)
            persistEpisodeIndex(source, target)
            chapter
        }
    }

    /** [chapter]를 저장한다. 저장소가 없으면 false. */
    suspend fun saveChapter(chapter: NovelChapter): Boolean {
        val saved = store?.saveChapter(chapter) ?: false
        if (saved) {
            val target = runCatching { NovelExtractor.normalizeUrl(chapter.url) }.getOrNull()
            val source = target?.let { sourceFor(it) }
            if (source != null && target != null) persistEpisodeIndex(source, target)
        }
        return saved
    }

    /** 다음 화를 미리 읽어 둔다(이어 읽기 준비). 실패하면 null. */
    suspend fun peekNext(chapter: NovelChapter): NovelChapter? = withContext(Dispatchers.IO) {
        val next = chapter.nextUrl ?: return@withContext null
        val result = loadChapter(next)
        result.getOrNull()?.takeIf { it.url != chapter.url }
    }

    // ---------------------------------------------------------------- 내부

    /** [url]의 호스트를 여는 사이트 전용 소스. 없으면 null(기존 HTML 추출을 쓴다). */
    private fun sourceFor(url: String): NovelSiteSource? {
        val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return null
        return siteSources.firstOrNull { it.handles(host) }
    }

    /**
     * 사이트 전용 소스로 화를 연다. 소스가 실패하면 기존 추출로 한 번 더 해 보고,
     * 그것도 실패하면 소스의 실패를 올려 보낸다(사용자에게 더 구체적인 문장을 보여 주려고).
     */
    private suspend fun loadFromSource(source: NovelSiteSource, url: String): NovelChapter {
        val savedIndex = try {
            store?.episodeIndex(NovelStore.seriesKeyOf(url)).orEmpty()
        } catch (ignored: Exception) {
            emptyMap()
        }
        return try {
            source.load(url, savedIndex)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (sourceError: Throwable) {
            runCatching { extractor.extract(url) }.getOrNull() ?: throw sourceError
        }
    }

    /**
     * 소스가 받아 둔 회차 목록을 작품 폴더의 `_series.json`에 남긴다. 실패해도 화를 여는 데는 지장이 없으므로
     * 조용히 넘어간다(저장소가 없거나 목록을 받지 않았으면 아무 것도 하지 않는다).
     */
    private suspend fun persistEpisodeIndex(source: NovelSiteSource, url: String) {
        val store = store ?: return
        val indexSource = source as? NovelEpisodeIndexSource ?: return
        val index = try {
            indexSource.episodeIndex(url)
        } catch (ignored: Exception) {
            emptyMap()
        }
        if (index.isEmpty()) return
        try {
            store.saveEpisodeIndex(NovelStore.seriesKeyOf(url), index)
        } catch (ignored: Exception) {
            // 목록을 남기지 못해도 화를 여는 데는 지장이 없다.
        }
    }
}
