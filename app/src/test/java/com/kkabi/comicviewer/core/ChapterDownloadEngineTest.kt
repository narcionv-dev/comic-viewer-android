package com.kkabi.comicviewer.core

import com.kkabi.comicviewer.core.download.CookieBridge
import com.kkabi.comicviewer.core.download.DownloadConfig
import com.kkabi.comicviewer.core.download.DownloadConfigProvider
import com.kkabi.comicviewer.core.download.DownloadEngine
import com.kkabi.comicviewer.core.download.DownloadFailureReason
import com.kkabi.comicviewer.core.download.MapCookieBridge
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

/**
 * 회차 저장이 새 다운로드 엔진과 어떻게 맞물리는지 검증한다.
 *
 * - 이미지를 동시에 받아 순차 저장보다 빠른지(동시성)
 * - HTML 오류 페이지·작은 응답·이미지 아님을 저장하지 않는지(검증)
 * - 차단 페이지에서 브라우저 필요를 [ChapterDownloadStore.issues]에 남기는지
 * - 설정(호스트 동시성)과 브라우저 세션(쿠키)이 저장 요청에 반영되는지
 */
class ChapterDownloadEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: LocalHttpServer

    @Before
    fun setUp() {
        server = LocalHttpServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun engine(
        config: DownloadConfig = DownloadConfig.DEFAULT,
        cookieBridge: CookieBridge = CookieBridge.None
    ): DownloadEngine = DownloadEngine(
        httpClient = client(),
        cookieBridge = cookieBridge,
        configProvider = DownloadConfigProvider { config }
    )

    private fun store(engine: DownloadEngine): ChapterDownloadStore =
        ChapterDownloadStore(temp.newFolder("store"), client(), engine = engine)

    private fun chapter(pageCount: Int = 3): ComicChapter = ComicChapter(
        title = "1화",
        url = "${server.baseUrl}/comic/1",
        images = (1..pageCount).map { index ->
            ComicImage("${server.baseUrl}/img/$index.jpg", "${server.baseUrl}/comic/1")
        }
    )

    private fun awaitFinished(store: ChapterDownloadStore, url: String, timeoutMs: Long = 20_000): DownloadState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = store.states.value[url]
            if (state is DownloadState.Completed || state is DownloadState.Failed) return state
            Thread.sleep(20)
        }
        throw AssertionError("시간 안에 끝나지 않았어요: ${store.states.value[url]}")
    }

    @Test
    fun `이미지를 동시에 받아 순차 저장보다 빠르다`() {
        server.imageDelayMs = 120L
        val store = store(engine())
        val chapter = chapter(pageCount = 6)

        val startedAt = System.currentTimeMillis()
        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)
        val elapsed = System.currentTimeMillis() - startedAt

        assertTrue("완료여야 해요: $state", state is DownloadState.Completed)
        // 순차라면 6장 × 120ms = 720ms 넘게 걸린다. 동시(호스트 4장)면 240ms 남짓.
        assertTrue("동시에 받아야 해요: ${elapsed}ms", elapsed < 650L)
        assertTrue("동시 요청이 있어야 해요: ${server.peakImages.get()}", server.peakImages.get() >= 2)
        assertEquals(6, store.loadDownloadedChapter(chapter.url)?.pageCount)
    }

    @Test
    fun `HTML 오류 페이지를 받으면 화 저장이 실패한다`() {
        server.imageHtml = "<html><body>이미지가 없습니다</body></html>"
        val store = store(engine())
        val chapter = chapter(pageCount = 2)

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("실패여야 해요: $state", state is DownloadState.Failed)
        assertFalse(store.isDownloaded(chapter.url))
        assertTrue(store.downloadedList.value.isEmpty())
        val issue = store.issues.value[chapter.url]
        assertNotNull("실패 이유가 남아야 해요", issue)
        assertEquals(DownloadFailureReason.HTML_PAGE, issue!!.reason)
        assertFalse(issue.needsBrowser)
    }

    @Test
    fun `차단 페이지를 만나면 브라우저 필요를 남긴다`() {
        server.imageHtmlStatus = 403
        server.imageHtml = """
            <html><head><title>Just a moment...</title></head>
            <body><div id="cf-challenge-running">Checking your browser before accessing</div></body></html>
        """.trimIndent()
        val store = store(engine())
        val chapter = chapter(pageCount = 2)

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("실패로 끝나야 해요: $state", state is DownloadState.Failed)
        val issue = store.issues.value[chapter.url]
        assertNotNull("브라우저 안내가 있어야 해요", issue)
        assertTrue("브라우저 필요 표시", issue!!.needsBrowser)
        val browser = issue.browser!!
        assertEquals("127.0.0.1", browser.host)
        assertEquals(chapter.url, browser.chapterUrl)
        assertTrue("이미지 주소가 있어야 해요: ${browser.imageUrl}", browser.imageUrl.startsWith(server.baseUrl))
        assertTrue(browser.retryToken.isNotBlank())

        // 다시 저장하면 안내가 지워진다.
        store.clearIssue(chapter.url)
        assertTrue(store.issues.value[chapter.url] == null)
    }

    @Test
    fun `이미지가 아닌 응답은 저장하지 않는다`() {
        server.imageBody = "not an image ".repeat(30).toByteArray()
        server.imageContentType = "application/octet-stream"
        val store = store(engine())
        val chapter = chapter(pageCount = 2)

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("실패여야 해요: $state", state is DownloadState.Failed)
        assertEquals(DownloadFailureReason.NOT_IMAGE, store.issues.value[chapter.url]?.reason)
        assertTrue(store.downloadedList.value.isEmpty())
    }

    @Test
    fun `128바이트 미만 응답은 화 저장 실패로 이어진다`() {
        server.imageBody = "tiny".toByteArray()
        val store = store(engine())
        val chapter = chapter(pageCount = 2)

        store.downloadChapter(chapter)
        awaitFinished(store, chapter.url)

        assertEquals(DownloadFailureReason.TOO_SMALL, store.issues.value[chapter.url]?.reason)
        assertFalse(store.isDownloaded(chapter.url))
    }

    @Test
    fun `설정한 호스트 동시성만큼만 받는다`() {
        server.imageDelayMs = 100L
        val store = store(engine(config = DownloadConfig(globalConcurrency = 8, hostConcurrency = 1)))
        val chapter = chapter(pageCount = 4)

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("완료여야 해요: $state", state is DownloadState.Completed)
        assertEquals("호스트 동시성이 1이면 한 장씩 받아야 해요", 1, server.peakImages.get())
    }

    @Test
    fun `브라우저 세션 쿠키가 이미지 요청에 실린다`() {
        val bridge = MapCookieBridge(cookies = mapOf("127.0.0.1" to "sid=abc; adult=1"))
        val store = store(engine(cookieBridge = bridge))
        val chapter = chapter(pageCount = 2)

        store.downloadChapter(chapter)
        awaitFinished(store, chapter.url)

        val recorded = server.requestsTo("/img/1.jpg").single()
        assertEquals("sid=abc; adult=1", recorded.headers["cookie"])
        assertEquals(ComicExtractor.UA, recorded.userAgent)
    }

    @Test
    fun `저장 폴더에는 임시 파일이 남지 않는다`() {
        server.imageHtml = "<html>error</html>"
        val root = temp.newFolder("store")
        val engine = engine()
        val store = ChapterDownloadStore(root, client(), engine = engine)
        val chapter = chapter(pageCount = 3)

        store.downloadChapter(chapter)
        awaitFinished(store, chapter.url)

        val leftovers = root.listFiles().orEmpty().map { it.name }
        assertTrue("빈 폴더여야 해요: $leftovers", leftovers.isEmpty())
    }

    @Test
    fun `엔진의 사이트 레지스트리로 Referer를 만든다`() = runBlocking {
        // 소스가 만든 헤더(Referer)가 이미지 요청에 그대로 실리는지 저장 경로에서 확인한다.
        val store = ChapterDownloadStore(
            temp.newFolder("store"),
            client(),
            registry = ComicSiteSourceRegistry.default(),
            engine = engine()
        )
        val chapter = chapter(pageCount = 1)

        store.downloadChapterAndWait(chapter)

        val recorded = server.requestsTo("/img/1.jpg").single()
        assertEquals(chapter.url, recorded.referer)
    }
}
