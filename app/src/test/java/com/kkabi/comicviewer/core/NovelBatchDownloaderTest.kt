package com.kkabi.comicviewer.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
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
import java.util.Collections
import java.util.concurrent.TimeUnit

/**
 * 소설 여러 화 묶음 저장 검증.
 *
 * 가짜 소설 사이트([LocalHttpServer])에 화마다 다른 페이지를 두고 실제 HTTP로 다음 화를 읽는다.
 * 저장 폴더는 [TemporaryFolder]를 쓰므로 안드로이드 기기 없이 JVM에서 그대로 돈다.
 */
class NovelBatchDownloaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: LocalHttpServer
    private lateinit var store: NovelStore
    private lateinit var repository: NovelRepository
    private lateinit var batch: NovelBatchDownloader

    @Before
    fun setUp() {
        server = LocalHttpServer()
        store = NovelStore(temp.newFolder("novels"))
        repository = NovelRepository(NovelExtractor(client()), store)
        batch = NovelBatchDownloader(repository, store)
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

    /** [count]화짜리 소설을 서버에 만든다. 1화→2화→…로 이어지고 마지막 화에는 다음 화가 없다. */
    private fun publishChapters(count: Int, seriesTitle: String? = "검은 바다"): List<NovelChapter> {
        val chapters = (1..count).map { number ->
            NovelChapter(
                title = "이야기 ${number}화",
                url = "${server.baseUrl}/novel/1234/$number",
                prevUrl = if (number > 1) "${server.baseUrl}/novel/1234/${number - 1}" else null,
                nextUrl = if (number < count) "${server.baseUrl}/novel/1234/${number + 1}" else null,
                seriesTitle = seriesTitle,
                paragraphs = listOf(
                    "${number}화 첫 문단입니다. 바람이 거세게 불었고 그는 코트 깃을 세웠다.",
                    "${number}화 둘째 문단입니다. 그는 조용히 문을 열고 복도 끝을 바라보았다.",
                    "${number}화 셋째 문단입니다. 창밖에서는 빗소리가 끊임없이 이어지고 있었다."
                )
            )
        }
        for ((index, chapter) in chapters.withIndex()) {
            server.pageHtmlByPath["/novel/1234/${index + 1}"] = html(chapter)
        }
        return chapters
    }

    /** [chapter]를 그대로 흉내 내는 페이지 HTML. */
    private fun html(chapter: NovelChapter): String = buildString {
        append("<html><head><title>").append(chapter.title).append("</title>")
        chapter.seriesTitle?.let {
            append("<meta property=\"og:novel:book_name\" content=\"").append(it).append("\">")
        }
        append("</head><body><div id=\"novel_text\">")
        for (paragraph in chapter.paragraphs) append("<p>").append(paragraph).append("</p>")
        append("</div>")
        chapter.prevUrl?.let { append("<a rel=\"prev\" href=\"").append(it).append("\">이전화</a>") }
        chapter.nextUrl?.let { append("<a rel=\"next\" href=\"").append(it).append("\">다음화</a>") }
        append("</body></html>")
    }

    /** 묶음 진행 상황이 [check]를 만족할 때까지 기다린다. */
    private fun awaitBatch(
        timeoutMs: Long = 20_000,
        check: (NovelBatchDownloader.BatchProgress) -> Boolean
    ): NovelBatchDownloader.BatchProgress {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val progress = batch.progress.value
            if (progress != null && check(progress)) return progress
            Thread.sleep(20)
        }
        throw AssertionError("묶음이 기다리던 상태가 되지 않았어요: ${batch.progress.value}")
    }

    private fun awaitBatchFinished(timeoutMs: Long = 20_000): NovelBatchDownloader.BatchProgress =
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
        assertEquals(NovelBatchDownloader.Phase.Finished, progress.phase)
        assertEquals(100, progress.percent)
        assertNull(progress.stoppedReason)

        for (chapter in chapters) {
            assertTrue("저장돼 있어야 해요: ${chapter.title}", runBlocking { store.isSaved(chapter.url) })
            assertNotNull(runBlocking { store.loadChapter(chapter.url) })
        }
        val series = store.library.value.single()
        assertEquals("검은 바다", series.title)
        assertEquals(5, series.chapterCount)
        assertEquals(chapters.map { it.title }, series.chapters.map { it.title })
    }

    @Test
    fun `이미 저장된 화는 다시 받지 않고 완료로 센다`() {
        val chapters = publishChapters(4)
        assertTrue(runBlocking { store.saveChapter(chapters[1]) })

        batch.start(chapters[0], 4)
        val progress = awaitBatchFinished()

        assertEquals(4, progress.total)
        assertEquals(4, progress.done)
        assertEquals(0, progress.failedCount)
        // 저장본의 다음 화 정보로 목록을 이어 가므로 2화 페이지는 다시 열지 않는다.
        assertTrue(server.requestsTo("/novel/1234/2").isEmpty())
        for (chapter in chapters) assertTrue(runBlocking { store.isSaved(chapter.url) })
    }

    @Test
    fun `마지막 화가 가까우면 실제 화 수로 마감한다`() {
        val chapters = publishChapters(3)

        batch.start(chapters[1], 5)
        val progress = awaitBatchFinished()

        assertEquals(2, progress.total)
        assertEquals(2, progress.done)
        assertEquals(0, progress.failedCount)
        assertNull(progress.stoppedReason)
        assertTrue(runBlocking { store.isSaved(chapters[1].url) })
        assertTrue(runBlocking { store.isSaved(chapters[2].url) })
    }

    @Test
    fun `다음 화를 열지 못하면 그때까지 저장하고 이유를 남긴다`() {
        val chapters = publishChapters(4)
        // 3화 주소를 404로 바꾼다(2화까지 저장하고 3화를 열지 못한다).
        server.pageHtmlByPath.remove("/novel/1234/3")
        val broken = chapters[1].copy(nextUrl = "${server.baseUrl}/missing")
        server.pageHtmlByPath["/novel/1234/2"] = html(broken)

        batch.start(chapters[0], 4)
        val progress = awaitBatchFinished()

        assertEquals(2, progress.total)
        assertEquals(2, progress.done)
        assertEquals(0, progress.failedCount)
        assertNotNull(progress.stoppedReason)
        assertTrue(
            "이유가 사용자에게 보이는 문장이어야 해요: ${progress.stoppedReason}",
            progress.stoppedReason.orEmpty().contains("다음 화")
        )
        assertTrue(runBlocking { store.isSaved(chapters[0].url) })
        assertTrue(runBlocking { store.isSaved(chapters[1].url) })
        assertFalse(runBlocking { store.isSaved(chapters[2].url) })
    }

    @Test
    fun `저장에 실패한 화는 실패로 세고 나머지 화는 계속 처리한다`() {
        val chapters = publishChapters(3)
        // 저장 폴더 자리에 파일을 두어 폴더를 만들지 못하게 한다(모든 저장이 실패).
        val blocker = temp.newFile("blocked")
        val brokenStore = NovelStore(blocker)
        val brokenBatch = NovelBatchDownloader(NovelRepository(NovelExtractor(client()), brokenStore), brokenStore)
        try {
            brokenBatch.start(chapters[0], 3)
            val deadline = System.currentTimeMillis() + 20_000
            while (System.currentTimeMillis() < deadline) {
                val progress = brokenBatch.progress.value
                if (progress != null && !progress.running) break
                Thread.sleep(20)
            }
            val progress = brokenBatch.progress.value!!
            assertEquals(3, progress.total)
            assertEquals(0, progress.done)
            assertEquals(3, progress.failedCount)
            assertEquals(chapters.map { it.title }, progress.failedTitles)
            // 실패해도 끝까지 시도한다(세 화 모두 열어 봤다).
            assertEquals(1, server.requestsTo("/novel/1234/2").size)
            assertEquals(1, server.requestsTo("/novel/1234/3").size)
        } finally {
            brokenBatch.cancel()
        }
    }

    @Test
    fun `요청 화 수는 최대 100화로 막는다`() {
        assertEquals(100, NovelBatchDownloader.MAX_COUNT)
        // 화면에서 고를 수 있는 가장 큰 화 수(100화)는 그대로 받고, 그보다 큰 수는 100화로 줄인다.
        server.pageDelayMs = 200L
        val chapters = publishChapters(2)

        batch.start(
            NovelChapter(title = "이야기 1화", url = "${server.baseUrl}/novel/1234/1"),
            count = 100
        )
        assertEquals(100, batch.progress.value?.total)
        batch.cancel()

        batch.start(
            NovelChapter(title = "이야기 1화", url = "${server.baseUrl}/novel/1234/1"),
            count = 150
        )

        assertEquals(NovelBatchDownloader.MAX_COUNT, batch.progress.value?.total)
        batch.cancel()
        assertTrue(chapters.isNotEmpty())
    }

    // ---------------------------------------------------------------- 취소

    @Test
    fun `취소하면 진행을 멈추고 아무 화도 저장하지 않는다`() {
        server.pageDelayMs = 150L
        val chapters = publishChapters(6)

        batch.start(chapters[0], 6)
        // 1화 페이지를 여는 데 걸리는 시간 동안 취소한다(목록을 만드는 중).
        Thread.sleep(200)
        batch.cancel()

        val right = batch.progress.value!!
        assertFalse("취소하면 곧바로 running이 false여야 해요", right.running)
        assertEquals(NovelBatchDownloader.Phase.Finished, right.phase)

        // 진행 중이던 페이지 요청이 끝날 시간을 준다.
        Thread.sleep(700)
        val settled = batch.progress.value!!
        assertFalse("취소한 뒤에도 계속 돌면 안 돼요", settled.running)
        assertFalse(batch.isRunning)
        assertEquals(0, settled.done)
        assertTrue("취소는 실패가 아니에요: ${settled.failedTitles}", settled.failedTitles.isEmpty())
        assertTrue(store.library.value.isEmpty())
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
        assertFalse(runBlocking { store.isSaved(chapters[0].url) })
    }

    @Test
    fun `같은 화 같은 화 수로 다시 시작해도 한 번만 처리한다`() {
        server.pageDelayMs = 80L
        val chapters = publishChapters(3)

        batch.start(chapters[0], 3)
        batch.start(chapters[0], 3)

        val progress = awaitBatchFinished()
        assertEquals(3, progress.done)
        assertEquals(1, server.requestsTo("/novel/1234/2").size)
    }

    @Test
    fun `남은 화 수는 받는 동안 줄고 끝나면 0이 된다`() {
        // 진행 상황을 한 번도 놓치지 않도록 흘러가는 값을 모은다(저장이 워낙 빨라서 폴링은 놓친다).
        // 페이지 지연을 넉넉히 두어 StateFlow가 중간 값을 합치지(conflate) 않고 차례로 흘러오게 한다.
        server.pageDelayMs = 260L
        val chapters = publishChapters(3)
        // 진행 상황을 한 번도 놓치지 않도록 흘러가는 값을 모은다(저장이 워낙 빨라서 폴링은 놓친다).
        val seen = Collections.synchronizedList(ArrayList<NovelBatchDownloader.BatchProgress>())
        val collector = CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            batch.progress.collect { progress -> if (progress != null) seen.add(progress) }
        }

        try {
            batch.start(chapters[0], 3)
            awaitBatchFinished()
        } finally {
            collector.cancel()
        }

        val all = synchronized(seen) { seen.toList() }
        assertTrue("진행 상황이 하나도 없어요", all.isNotEmpty())
        assertTrue(
            "남은 수는 언제나 전체 - 끝난 화여야 해요: $all",
            all.all { it.remaining == (it.total - it.done).coerceAtLeast(0) }
        )
        assertTrue("받는 중에 남은 화 수가 보여야 해요: $all", all.any { it.running && it.remaining in 1..2 })
        assertEquals(0, all.last().remaining)
    }
}
