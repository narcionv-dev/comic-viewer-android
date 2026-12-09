package com.kkabi.comicviewer.core

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

/**
 * [NovelRepository]의 사이트 전용 소스 배선 검증.
 *
 * - 소스가 실패하면 기존 HTML 추출([NovelExtractor])로 폴백한다.
 * - 둘 다 실패하면 소스의 안내 문장이 남는다(더 구체적인 문장을 사용자에게 보여 주려고).
 * - 소스로 연 화는 그 작품의 회차 목록을 `_series.json`에 남기고, 다음 호출에서 소스에 넘긴다.
 */
class NovelRepositorySiteSourceTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: LocalHttpServer

    @Before
    fun setUp() {
        server = LocalHttpServer()
        server.pageHtml = """
            <html><head><title>1화 시작</title></head>
            <body><div id="novel_text">
              <p>첫 문단입니다. 오래된 저택의 문이 천천히 열렸다.</p>
              <p>둘째 문단입니다. 복도 끝에서 촛불이 흔들렸다.</p>
              <p>셋째 문단입니다. 그는 숨을 죽이고 발소리를 감췄다.</p>
            </div></body></html>
        """.trimIndent()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun extractor(): NovelExtractor = NovelExtractor(
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    )

    @Test
    fun `소스가 실패하면 기존 HTML 추출로 폴백한다`() = runBlocking {
        val source = FakeSource(failWith = NovelExtractException("소스를 못 열었어요"))
        val repository = NovelRepository(extractor(), store = null, siteSources = listOf(source))

        val chapter = repository.loadChapter("${server.baseUrl}/novel/1").getOrThrow()

        assertEquals(1, source.calls.size)
        assertEquals("${server.baseUrl}/novel/1", source.calls.single())
        assertEquals("1화 시작", chapter.title)
        assertEquals(3, chapter.paragraphCount)
    }

    @Test
    fun `소스와 HTML 추출이 모두 실패하면 소스의 안내 문장이 남는다`() = runBlocking {
        val source = FakeSource(failWith = NovelExtractException("소스를 못 열었어요"))
        val repository = NovelRepository(extractor(), store = null, siteSources = listOf(source))

        val error = repository.loadChapter("${server.baseUrl}/missing").exceptionOrNull()

        assertNotNull(error)
        assertEquals("소스를 못 열었어요", error?.message)
    }

    @Test
    fun `저장본이 있으면 소스를 타지 않는다`() = runBlocking {
        val store = NovelStore(temp.newFolder("novels"))
        val saved = NovelChapter(
            title = "3화 저장본",
            url = "${server.baseUrl}/novel/3",
            paragraphs = listOf("저장해 둔 문단입니다. ".repeat(5))
        )
        store.saveChapter(saved)
        val source = FakeSource()
        val repository = NovelRepository(extractor(), store = store, siteSources = listOf(source))

        val chapter = repository.loadChapter("${server.baseUrl}/novel/3").getOrThrow()

        assertEquals("3화 저장본", chapter.title)
        assertTrue("저장본으로 열면 소스를 부르지 않아요", source.calls.isEmpty())
    }

    @Test
    fun `소스로 연 화의 회차 목록을 _series_json에 남기고 다음 호출에 넘긴다`() = runBlocking {
        val root = temp.newFolder("novels")
        val store = NovelStore(root)
        val index = (1..3).associate { it to (9000 + it).toString() }
        val url = "https://marumaru115.com/novel/777/9001"

        val first = NovelRepository(extractor(), store, listOf(FakeSource(index = index))).loadChapter(url).getOrThrow()
        assertEquals("가짜 1화", first.title)

        val key = NovelStore.seriesKeyOf(url)
        assertEquals(index, store.episodeIndex(key))
        // 화를 저장하기 전이라 보관함에는 아직 안 보인다(작품 정보 파일만 있는 폴더는 목록에서 빠진다).
        assertTrue(store.library.value.isEmpty())

        val secondSource = FakeSource(index = emptyMap())
        NovelRepository(extractor(), store, listOf(secondSource)).loadChapter(url, forceNetwork = true).getOrThrow()

        assertEquals(listOf(index), secondSource.receivedIndexes)
    }

    @Test
    fun `저장한 화의 회차 목록도 남는다`() = runBlocking {
        val store = NovelStore(temp.newFolder("novels"))
        val index = mapOf(1 to "9001", 2 to "9002")
        val repository = NovelRepository(extractor(), store, listOf(FakeSource(index = index)))
        val chapter = FakeSource(index = index).load("https://marumaru115.com/novel/777/9001")

        assertTrue(repository.saveChapter(chapter))

        assertEquals(index, store.episodeIndex(NovelStore.seriesKeyOf(chapter.url)))
    }

    @Test
    fun `소스가 없는 호스트는 예전처럼 HTML 추출만 쓴다`() = runBlocking {
        val repository = NovelRepository(extractor(), store = null, siteSources = emptyList())

        val chapter = repository.loadChapter("${server.baseUrl}/novel/1").getOrThrow()

        assertEquals("1화 시작", chapter.title)
    }

    /** 네트워크 대신 고정 값을 돌려주는 사이트 소스. */
    private class FakeSource(
        val index: Map<Int, String> = emptyMap(),
        private val failWith: NovelExtractException? = null
    ) : NovelEpisodeIndexSource {

        /** [load]로 들어온 주소(순서대로). */
        val calls = ArrayList<String>()

        /** [load]로 넘어온 저장 목록(순서대로). */
        val receivedIndexes = ArrayList<Map<Int, String>>()

        override fun handles(host: String): Boolean = true

        override fun episodeIndex(url: String): Map<Int, String> = index

        override fun load(url: String, savedEpisodeIds: Map<Int, String>): NovelChapter {
            calls.add(url)
            receivedIndexes.add(savedEpisodeIds)
            failWith?.let { throw it }
            return NovelChapter(
                title = "가짜 1화",
                url = url,
                seriesTitle = "가짜 작품",
                paragraphs = listOf("가짜 본문입니다. ".repeat(10))
            )
        }
    }
}
