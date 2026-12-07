package com.kkabi.comicviewer.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 화면(ui)이 코어에 접근하는 유일한 통로.
 *
 * ui 쪽은 OkHttp나 Jsoup를 몰라도 되고, [loadChapter]만 호출하면 된다.
 * 네트워크는 항상 IO 디스패처에서 돌고, 실패는 [Result.failure]로 돌아온다.
 */
class ComicRepository(
    val extractor: ComicExtractor = ComicExtractor()
) {

    /** [url]의 화를 읽어 온다. 호출하는 쪽은 메인 스레드여도 된다. */
    suspend fun loadChapter(url: String): Result<ComicChapter> = withContext(Dispatchers.IO) {
        runCatching { extractor.extract(url) }
    }

    /** 다음 화를 미리 읽어 이미지 주소만 확보한다(원하면 미리보기 용도로). */
    suspend fun peekNext(chapter: ComicChapter): ComicChapter? = withContext(Dispatchers.IO) {
        val next = chapter.nextUrl ?: return@withContext null
        extractor.extract(next).let { nextChapter ->
            if (nextChapter.url == chapter.url) null else nextChapter
        }
    }
}
