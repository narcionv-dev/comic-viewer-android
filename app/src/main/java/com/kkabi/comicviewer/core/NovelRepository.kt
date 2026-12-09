package com.kkabi.comicviewer.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 화면(ui)이 소설 코어에 접근하는 통로.
 *
 * ui 쪽은 OkHttp나 Jsoup를 몰라도 되고, [loadChapter]만 호출하면 된다.
 * 네트워크·파일 작업은 항상 IO 디스패처에서 돌고, 실패는 [Result.failure]로 돌아온다
 * ([NovelExtractException]의 message를 그대로 보여 주면 된다).
 *
 * [store]를 넘기면 [loadChapter]가 저장본을 먼저 본다(인터넷 없이 열기).
 */
class NovelRepository(
    val extractor: NovelExtractor = NovelExtractor(),
    val store: NovelStore? = null
) {

    /**
     * [url]의 화를 읽어 온다. 호출하는 쪽은 메인 스레드여도 된다.
     *
     * [forceNetwork]가 false면(기본값) 저장해 둔 화가 있을 때 네트워크를 타지 않고 그걸 돌려준다.
     * true면 저장본을 건너뛰고 사이트에서 새로 읽는다(새로고침).
     */
    suspend fun loadChapter(
        url: String,
        forceNetwork: Boolean = false
    ): Result<NovelChapter> = withContext(Dispatchers.IO) {
        runCatching {
            if (!forceNetwork) {
                val local = runCatching { store?.loadChapter(url) }.getOrNull()
                if (local != null) return@runCatching local
            }
            extractor.extract(url)
        }
    }

    /** [chapter]를 저장한다. 저장소가 없으면 false. */
    suspend fun saveChapter(chapter: NovelChapter): Boolean =
        store?.saveChapter(chapter) ?: false

    /** 다음 화를 미리 읽어 둔다(이어 읽기 준비). 실패하면 null. */
    suspend fun peekNext(chapter: NovelChapter): NovelChapter? = withContext(Dispatchers.IO) {
        val next = chapter.nextUrl ?: return@withContext null
        val result = loadChapter(next)
        result.getOrNull()?.takeIf { it.url != chapter.url }
    }
}
