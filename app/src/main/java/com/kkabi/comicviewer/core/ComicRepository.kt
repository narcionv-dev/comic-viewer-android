package com.kkabi.comicviewer.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 화면(ui)이 코어에 접근하는 유일한 통로.
 *
 * ui 쪽은 OkHttp나 Jsoup를 몰라도 되고, [loadChapter]만 호출하면 된다.
 * 네트워크는 항상 IO 디스패처에서 돌고, 실패는 [Result.failure]로 돌아온다.
 *
 * [downloadStore]를 넘기면 [loadChapter]가 오프라인 저장본을 먼저 본다(온라인 없이 열기).
 * 넘기지 않으면 예전처럼 항상 네트워크에서 읽는다.
 */
class ComicRepository(
    val extractor: ComicExtractor = ComicExtractor(),
    val downloadStore: ChapterDownloadStore? = null
) {

    /**
     * [url]의 화를 읽어 온다. 호출하는 쪽은 메인 스레드여도 된다.
     *
     * [forceNetwork]가 false면(기본값) 저장해 둔 화가 있을 때 네트워크를 타지 않고 바로 그걸 돌려준다.
     * true면 저장본을 건너뛰고 사이트에서 새로 읽는다. 뷰어의 새로고침 버튼이 이 값을 쓴다.
     */
    suspend fun loadChapter(
        url: String,
        forceNetwork: Boolean = false
    ): Result<ComicChapter> = withContext(Dispatchers.IO) {
        runCatching {
            if (!forceNetwork) {
                // 저장본을 읽다가 생긴 오류는 무시하고 네트워크로 넘어간다(파일이 깨졌을 때 등).
                val local = runCatching { downloadStore?.loadDownloadedChapter(url) }.getOrNull()
                if (local != null) return@runCatching local
            }
            extractor.extract(url)
        }
    }

    /** 다음 화를 미리 읽어 이미지 주소만 확보한다(원하면 미리보기 용도로). */
    suspend fun peekNext(chapter: ComicChapter): ComicChapter? = withContext(Dispatchers.IO) {
        val next = chapter.nextUrl ?: return@withContext null
        extractor.extract(next).let { nextChapter ->
            if (nextChapter.url == chapter.url) null else nextChapter
        }
    }
}
