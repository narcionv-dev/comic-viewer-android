package com.kkabi.comicviewer.core

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 회차 묶음 저장(현재 화부터 5·10·20·50·100화) 검증.
 *
 * 가짜 만화 사이트([LocalHttpServer])에 화마다 다른 페이지를 두고, 실제 HTTP로 다음 화를 읽고
 * 이미지를 받는다. 저장 폴더는 [TemporaryFolder]를 쓰므로 안드로이드 기기 없이 JVM에서 그대로 돈다.
 */
class ChapterBatchDownloaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: LocalHttpServer
    private lateinit var store: ChapterDownloadStore
    private lateinit var repository: ComicRepository
    private lateinit var batch: ChapterBatchDownloader

    @Before
    fun setUp() {
        server = LocalHttpServer()
        val root: File = temp.newFolder("store")
        store = ChapterDownloadStore(root, client())
        repository = ComicRepository(extractor = ComicExtractor(client()), downloadStore = store)
        batch = ChapterBatchDownloader(repository, store)
    }

    @After
    fun tearDown() {
        batch.cancel()
        server.close()
    }

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    // ---------------------------------------------------------------- 도우미

    /**
     * [count]화짜리 만화를 서버에 만든다. 1화→2화→…로 이어지고 마지막 화에는 다음 화가 없다.
     * 화마다 이미지는 [pages]장.
     */
    private fun publishChapters(count: Int, pages: Int = 2): List<ComicChapter> {
        val chapters = (1..count).map { number ->
            ComicChapter(
                title = "${number}화",
                url = "${server.baseUrl}/comic/$number",
                prevUrl = if (number > 1) "${server.baseUrl}/comic/${number - 1}" else null,
                nextUrl = if (number < count) "${server.baseUrl}/comic/${number + 1}" else null,
                images = (1..pages).map { page ->
                    ComicImage("${server.baseUrl}/img/$number-$page.jpg", "${server.baseUrl}/comic/$number")
                }
            )
        }
        for ((index, chapter) in chapters.withIndex()) {
            server.pageHtmlByPath["/comic/${index + 1}"] = html(chapter)
        }
        return chapters
    }

    /** [chapter]를 그대로 흉내 내는 페이지 HTML. */
    private fun html(chapter: ComicChapter): String = buildString {
        append("<html><head><title>").append(chapter.title).append("</title></head><body>")
        for (image in chapter.images) append("<img src=\"").append(image.url).append("\">")
        chapter.prevUrl?.let { append("<a rel=\"prev\" href=\"").append(it).append("\">이전화</a>") }
        chapter.nextUrl?.let { append("<a rel=\"next\" href=\"").append(it).append("\">다음화</a>") }
        append("</body></html>")
    }

    /** 묶음 진행 상황이 [check]를 만족할 때까지 기다린다. */
    private fun awaitBatch(
        timeoutMs: Long = 20_000,
        check: (ChapterBatchDownloader.BatchProgress) -> Boolean
    ): ChapterBatchDownloader.BatchProgress {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val progress = batch.progress.value
            if (progress != null && check(progress)) return progress
            Thread.sleep(20)
        }
        throw AssertionError("묶음이 기다리던 상태가 되지 않았어요: ${batch.progress.value}")
    }

    /** 묶음이 끝날 때까지 기다린다. */
    private fun awaitBatchFinished(timeoutMs: Long = 20_000): ChapterBatchDownloader.BatchProgress =
        awaitBatch(timeoutMs) { !it.running }

    // ---------------------------------------------------------------- 기본 동작

    @Test
    fun `5화를 요청하면 현재 화부터 5화가 모두 저장된다`() {
        val chapters = publishChapters(5)

        batch.start(chapters[0], 5)
        val progress = awaitBatchFinished()

        assertEquals(5, progress.total)
        assertEquals(5, progress.done)
        assertEquals(0, progress.failedCount)
        assertTrue(progress.failedTitles.isEmpty())
        assertFalse(progress.running)
        assertEquals(ChapterBatchDownloader.Phase.Finished, progress.phase)
        assertEquals(100, progress.percent)
        assertNull(progress.stoppedReason)

        for (chapter in chapters) {
            assertTrue("저장돼 있어야 해요: ${chapter.title}", store.isDownloaded(chapter.url))
            assertNotNull(store.loadDownloadedChapter(chapter.url))
        }
        assertEquals(5, store.downloadedList.value.size)
        // 화마다 이미지는 정확히 한 번만 받는다.
        assertEquals(1, server.requestsTo("/img/3-2.jpg").size)
    }

    @Test
    fun `요청 화 수는 최대 100화로 막는다`() {
        assertEquals(100, ChapterBatchDownloader.MAX_COUNT)
        // 화면에서 고를 수 있는 가장 큰 화 수(100화)는 그대로 두고, 그보다 큰 수는 100화로 줄인다.
        server.pageDelayMs = 200L
        val chapters = publishChapters(2)

        batch.start(chapters[0], 100)
        assertEquals(100, batch.progress.value?.total)
        batch.cancel()

        batch.start(chapters[0], 150)
        assertEquals(ChapterBatchDownloader.MAX_COUNT, batch.progress.value?.total)
        batch.cancel()
    }

    @Test
    fun `10화를 요청하면 10화까지 저장한다`() {
        val chapters = publishChapters(12, pages = 1)

        batch.start(chapters[0], 10)
        val progress = awaitBatchFinished()

        assertEquals(10, progress.total)
        assertEquals(10, progress.done)
        assertEquals(0, progress.failedCount)
        for (chapter in chapters.take(10)) assertTrue(store.isDownloaded(chapter.url))
        // 요청한 10화 다음(11화)은 손대지 않는다.
        assertFalse(store.isDownloaded(chapters[10].url))
        assertTrue(server.requestsTo("/comic/11").isEmpty())
    }

    @Test
    fun `중간 한 화가 실패해도 나머지는 저장하고 실패로 센다`() {
        val chapters = publishChapters(5)
        // 3화의 이미지를 404가 나는 주소로 바꾼다(그 화만 저장 실패).
        val broken = chapters[2].copy(
            images = listOf(ComicImage("${server.baseUrl}/missing", chapters[2].url))
        )
        server.pageHtmlByPath["/comic/3"] = html(broken)

        batch.start(chapters[0], 5)
        val progress = awaitBatchFinished()

        assertEquals(5, progress.total)
        assertEquals(4, progress.done)
        assertEquals(1, progress.failedCount)
        assertEquals(listOf("3화"), progress.failedTitles)
        assertFalse(store.isDownloaded(chapters[2].url))
        // 실패한 화 뒤의 화도 계속 받는다.
        assertTrue(store.isDownloaded(chapters[3].url))
        assertTrue(store.isDownloaded(chapters[4].url))
    }

    @Test
    fun `이미 받은 화는 다시 받지 않고 완료로 센다`() {
        val chapters = publishChapters(4)
        // 2화는 미리 저장해 둔다.
        assertTrue(runBlocking { store.downloadChapterAndWait(chapters[1]) })
        val pageRequests = server.requestsTo("/comic/2").size
        val imageRequests = server.requestsTo("/img/2-1.jpg").size
        assertEquals(1, imageRequests)

        batch.start(chapters[0], 4)
        val progress = awaitBatchFinished()

        assertEquals(4, progress.total)
        assertEquals(4, progress.done)
        assertEquals(0, progress.failedCount)
        // 저장본의 다음 화 정보로 목록을 이어 가므로 페이지도 다시 받지 않는다.
        assertEquals(pageRequests, server.requestsTo("/comic/2").size)
        assertEquals(imageRequests, server.requestsTo("/img/2-1.jpg").size)
        for (chapter in chapters) assertTrue(store.isDownloaded(chapter.url))
    }

    @Test
    fun `마지막 화가 가까우면 실제 화 수로 마감한다`() {
        val chapters = publishChapters(3)

        // 2화부터 5화를 요청해도 실제로는 2화·3화뿐이다.
        batch.start(chapters[1], 5)
        val progress = awaitBatchFinished()

        assertEquals(2, progress.total)
        assertEquals(2, progress.done)
        assertEquals(0, progress.failedCount)
        assertFalse(progress.running)
        assertNull(progress.stoppedReason)
        assertTrue(store.isDownloaded(chapters[1].url))
        assertTrue(store.isDownloaded(chapters[2].url))
    }

    @Test
    fun `마지막 화 하나만 요청하면 그 화만 저장한다`() {
        val chapters = publishChapters(2)

        batch.start(chapters[1], 5)
        val progress = awaitBatchFinished()

        assertEquals(1, progress.total)
        assertEquals(1, progress.done)
        assertTrue(store.isDownloaded(chapters[1].url))
    }

    // ---------------------------------------------------------------- 취소

    @Test
    fun `취소하면 진행 중 화를 멈추고 받은 화는 남긴다`() {
        server.imageDelayMs = 250L
        val chapters = publishChapters(5, pages = 3)

        batch.start(chapters[0], 5)
        // 1화를 다 받을 때까지 기다린다(이때 2화를 받기 시작한다).
        val running = awaitBatch { it.done >= 1 && it.running }
        assertEquals(5, running.total)

        batch.cancel()

        val right = batch.progress.value!!
        assertFalse("취소하면 곧바로 running이 false여야 해요", right.running)
        assertEquals(ChapterBatchDownloader.Phase.Finished, right.phase)

        // 진행 중이던 이미지 요청이 끝날 시간을 준다.
        Thread.sleep(700)
        val settled = batch.progress.value!!
        assertFalse("취소한 뒤에도 계속 돌면 안 돼요", settled.running)
        assertFalse(batch.isRunning)
        assertTrue("이미 받은 1화는 남아야 해요", store.isDownloaded(chapters[0].url))
        assertFalse("받다 만 화는 저장되지 않아야 해요", store.isDownloaded(chapters[4].url))
        assertTrue("끝난 화 수는 5화를 넘지 않아야 해요", settled.done <= 5)
        // 취소로 멈춘 화는 실패로 세지 않는다.
        assertTrue("취소는 실패가 아니에요: ${settled.failedTitles}", settled.failedTitles.isEmpty())
        assertEquals(1, store.downloadedList.value.size)
    }

    // ---------------------------------------------------------------- 중복 시작

    @Test
    fun `같은 화·같은 화 수로 다시 시작해도 한 번만 받는다`() {
        server.imageDelayMs = 80L
        val chapters = publishChapters(4)

        batch.start(chapters[0], 4)
        batch.start(chapters[0], 4)

        val progress = awaitBatchFinished()
        assertEquals(4, progress.total)
        assertEquals(4, progress.done)
        assertEquals(1, server.requestsTo("/comic/2").size)
        assertEquals(1, server.requestsTo("/img/1-1.jpg").size)
    }

    @Test
    fun `다른 화 수로 다시 시작하면 앞 묶음을 멈추고 새로 받는다`() {
        server.imageDelayMs = 100L
        val chapters = publishChapters(5)

        batch.start(chapters[0], 3)
        awaitBatch { it.done >= 1 && it.running }

        batch.start(chapters[0], 5)
        val progress = awaitBatch(30_000) { it.total == 5 && !it.running }

        assertEquals(5, progress.total)
        assertEquals(5, progress.done)
        assertEquals(0, progress.failedCount)
        for (chapter in chapters) assertTrue(store.isDownloaded(chapter.url))
    }

    // ---------------------------------------------------------------- 진행 상황

    @Test
    fun `시작 전에는 진행 상황이 없고 화 수가 0이면 시작하지 않는다`() {
        val chapters = publishChapters(2)
        assertNull(batch.progress.value)
        assertFalse(batch.isRunning)

        batch.start(chapters[0], 0)
        Thread.sleep(150)
        assertNull(batch.progress.value)
        assertFalse(store.isDownloaded(chapters[0].url))
    }

    // ---------------------------------------------------------------- 남은 화·이미지 진행

    @Test
    fun `남은 화 수와 퍼센트는 지금 화의 이미지 진행을 반영한다`() {
        val progress = ChapterBatchDownloader.BatchProgress(
            total = 5,
            done = 2,
            currentTitle = "3화",
            failedCount = 0,
            running = true,
            currentImagesDone = 1,
            currentImagesTotal = 4
        )

        assertEquals(3, progress.remaining)
        assertEquals(25, progress.currentImagePercent)
        assertTrue("2화 + 1-4장 = (2.25/5) = 45%", progress.percent in 44..45)
        assertTrue(progress.hasCurrentImages)

        // 이미지 장수를 모르면 화 단위 진행만 센다(예전 값과 같다).
        val unknown = progress.copy(currentImagesDone = 0, currentImagesTotal = 0)
        assertEquals(0, unknown.currentImagePercent)
        assertEquals(40, unknown.percent)
        assertFalse(unknown.hasCurrentImages)

        // 다 받은 화보다 많이 셈돼도 남은 수는 음수가 되지 않는다.
        val over = progress.copy(done = 9)
        assertEquals(0, over.remaining)
        assertEquals(100, over.percent)

        val empty = progress.copy(total = 0, done = 0)
        assertEquals(0, empty.remaining)
        assertEquals(0, empty.percent)
    }

    @Test
    fun `받는 동안 남은 화 수와 지금 화의 이미지 장수를 알려 준다`() {
        // 이미지는 동시에 받으므로, 2화의 장마다 끝나는 시각을 다르게 해 이미지 진행을 관찰할 수 있게 한다.
        server.imageDelayByPath["/img/2-1.jpg"] = 150L
        server.imageDelayByPath["/img/2-2.jpg"] = 500L
        server.imageDelayByPath["/img/2-3.jpg"] = 900L
        val chapters = publishChapters(3, pages = 3)

        batch.start(chapters[0], 3)

        // 1화를 마치고 2화를 받는 중: 지금 2/3화, 남은 화 2, 이 화 이미지 1-3장.
        val mid = awaitBatch {
            it.running && it.done == 1 && it.currentTitle == "2화" && it.currentImagesDone >= 1
        }
        assertEquals(3, mid.total)
        assertEquals(2, mid.remaining)
        assertEquals(3, mid.currentImagesTotal)
        assertTrue("받은 장수는 1~3장이어야 해요: ${mid.currentImagesDone}", mid.currentImagesDone in 1..3)
        assertEquals(mid.currentImagesDone * 100 / 3, mid.currentImagePercent)
        assertTrue("이미지 진행이 막대에 반영돼야 해요: ${mid.percent}", mid.percent >= 44)

        val finished = awaitBatchFinished()
        assertEquals(3, finished.done)
        assertEquals(0, finished.remaining)
        assertEquals(0, finished.currentImagesTotal)
        assertEquals(0, finished.currentImagesDone)
        assertEquals(100, finished.percent)
    }

    @Test
    fun `화 하나가 실패해도 남은 수는 다음 화부터 다시 맞는다`() {
        val chapters = publishChapters(3, pages = 1)
        val broken = chapters[1].copy(
            images = listOf(ComicImage("${server.baseUrl}/missing", chapters[1].url))
        )
        server.pageHtmlByPath["/comic/2"] = html(broken)

        batch.start(chapters[0], 3)
        val finished = awaitBatchFinished()

        assertEquals(2, finished.done)
        assertEquals(1, finished.failedCount)
        // 끝난 뒤 남은 수는 "받지 못한 화 수"(실패한 화)와 같다.
        assertEquals(1, finished.remaining)
    }
}
