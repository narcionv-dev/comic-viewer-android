package com.kkabi.comicviewer.core.dig

import com.kkabi.comicviewer.core.ChapterDownloadStore
import com.kkabi.comicviewer.core.LocalHttpServer
import com.kkabi.comicviewer.core.download.DownloadConfig
import com.kkabi.comicviewer.core.download.DownloadConfigProvider
import com.kkabi.comicviewer.core.download.DownloadEngine
import com.kkabi.comicviewer.core.error.RetryPolicy
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import com.kkabi.comicviewer.core.parser.ConfiguredSiteSource
import com.kkabi.comicviewer.core.parser.CountSource
import com.kkabi.comicviewer.core.parser.DigImage
import com.kkabi.comicviewer.core.parser.MutableConfiguredSiteSources
import com.kkabi.comicviewer.core.parser.MutableSiteOrigins
import com.kkabi.comicviewer.core.parser.ParserTestSupport
import com.kkabi.comicviewer.core.parser.SiteIds
import com.kkabi.comicviewer.core.parser.SiteParserRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** P1 공통 영속 다운로드 큐·부분 실패 복구·장 수 대조 검증. */
class DigDownloadQueueTest {

    private lateinit var server: LocalHttpServer
    private lateinit var tempDir: File
    private lateinit var chaptersDir: File
    private lateinit var stateDir: File
    private val scopes = ArrayList<CoroutineScope>()

    @Before
    fun setUp() {
        server = LocalHttpServer()
        tempDir = Files.createTempDirectory("dig-queue-test").toFile()
        chaptersDir = File(tempDir, "downloaded_chapters")
        stateDir = File(tempDir, "download_queue")
    }

    @After
    fun tearDown() {
        scopes.forEach { it.cancel() }
        server.close()
        tempDir.deleteRecursively()
    }

    // ---------------------------------------------------------------- 도우미

    private fun engine(
        policy: RetryPolicy = RetryPolicy(maxAttempts = 1, stepsMillis = listOf(1L), jitterRatio = 0.0),
        waits: MutableList<Long>? = null,
        config: DownloadConfig = DownloadConfig(globalConcurrency = 8, hostConcurrency = 4),
        clock: () -> Long = System::currentTimeMillis
    ): DownloadEngine = DownloadEngine(
        httpClient = ParserTestSupport.client(),
        configProvider = DownloadConfigProvider { config },
        retryPolicy = policy,
        sleeper = { millis -> waits?.add(millis) },
        clock = clock
    )

    private fun newQueue(
        engine: DownloadEngine = engine(),
        parsers: SiteParserRegistry = SiteParserRegistry.default(),
        chapterConcurrency: Int = 2,
        imageConcurrency: Int = 3,
        spaceChecker: StorageSpaceChecker = StorageSpaceChecker.AlwaysAvailable,
        maxItemRetries: Int = 3,
        sleeps: MutableList<Long>? = null
    ): DigDownloadQueue {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scopes.add(scope)
        return DigDownloadQueue(
            chaptersDir = chaptersDir,
            stateDir = stateDir,
            parsers = parsers,
            engine = engine,
            scope = scope,
            chapterConcurrency = chapterConcurrency,
            imageConcurrency = imageConcurrency,
            spaceChecker = spaceChecker,
            sleeper = { millis -> sleeps?.add(millis) },
            maxItemRetries = maxItemRetries
        )
    }

    private fun request(
        url: String,
        imagePaths: List<String>,
        expected: Int? = imagePaths.size,
        title: String = "1화",
        seriesTitle: String? = "테스트 작품",
        fallbacks: Map<Int, String> = emptyMap()
    ): DigEnqueueRequest = DigEnqueueRequest(
        url = url,
        title = title,
        seriesTitle = seriesTitle,
        images = imagePaths.mapIndexed { index, path ->
            val fallback = fallbacks[index]?.let { server.baseUrl + it }
            DigImage(
                index = index,
                url = server.baseUrl + path,
                cdnHost = "127.0.0.1",
                fallbackUrl = fallback,
                fallbackCdnHost = fallback?.let { "127.0.0.1" }
            )
        },
        expectedCount = expected,
        expectedCountSource = CountSource.PAGE_DISPLAYED
    )

    private fun hashPrefix(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.trim().toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }.substring(0, 16)
    }

    private fun finalDir(url: String): File = File(chaptersDir, hashPrefix(url))
    private fun partialDir(url: String): File = File(chaptersDir, hashPrefix(url) + ".partial")

    private fun parseJson(text: String): Map<*, *> =
        com.kkabi.comicviewer.core.NovelJson.parse(text) as Map<*, *>

    private fun collectEvents(queue: DigDownloadQueue, scope: CoroutineScope): MutableList<DigQueueEvent> {
        val events = CopyOnWriteArrayList<DigQueueEvent>()
        scope.launch(Dispatchers.Unconfined) { queue.events.collect { events.add(it) } }
        return events
    }

    private class FakeSpace(var available: Long) : StorageSpaceChecker {
        override fun availableBytes(dir: File): Long = available
    }

    // ---------------------------------------------------------------- 기본 완료·메타

    @Test
    fun `한 회차를 받아 001부터 저장하고 형식 3 meta json을 쓴다`() = runBlocking {
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/1001"
        val request = request(url, listOf("/img/1.jpg", "/img/2.jpg", "/img/3.jpg", "/img/4.jpg", "/img/5.jpg"))

        val result = queue.enqueue(listOf(request))
        assertEquals(1, result.enqueued.size)
        assertTrue(result.skipped.isEmpty())
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item(url)!!
        assertEquals(DigItemState.COMPLETED, item.state)
        assertEquals(5, item.verifiedImages)
        assertEquals(5, item.collectedImages)
        assertEquals(5, item.expectedImages)
        assertTrue(item.missingIndices.isEmpty())
        assertNull(item.missing)
        assertEquals(100, item.percent)
        assertEquals("generic:detail/1001", item.id)
        assertEquals(url, item.url)
        assertEquals(100, item.percent)

        val dir = finalDir(url)
        assertTrue(dir.isDirectory)
        assertFalse(partialDir(url).exists())
        for (i in 1..5) {
            val file = File(dir, "%03d.jpg".format(i))
            assertTrue("파일 누락: ${file.name}", file.isFile)
            assertTrue(file.length() > 0)
        }
        val meta = parseJson(File(dir, "meta.json").readText())
        assertEquals(3L, (meta["version"] as Number).toLong())
        assertEquals(url, meta["url"])
        assertEquals("1화", meta["title"])
        assertEquals("테스트 작품", meta["seriesTitle"])
        assertTrue((meta["collectedAtMillis"] as Number).toLong() > 0L)
        assertEquals(5, (meta["expectedCount"] as Number).toInt())
        assertEquals("PAGE_DISPLAYED", meta["expectedCountSource"])
        val sourceUrls = (meta["sourceUrls"] as List<*>).map { it.toString() }
        assertEquals(5, sourceUrls.size)
        assertTrue(sourceUrls.first().endsWith("/img/1.jpg"))
        val images = meta["images"] as List<*>
        assertEquals(5, images.size)
        val firstImage = images.first() as Map<*, *>
        assertEquals("001.jpg", firstImage["file"])
        assertEquals(url, firstImage["referer"])
        assertTrue((firstImage["sourceUrl"] as String).endsWith("/img/1.jpg"))
        // 기존 보관함(ChapterDownloadStore)이 같은 폴더·meta를 그대로 읽는다.
        val store = ChapterDownloadStore(chaptersDir)
        assertTrue(store.isDownloaded(url))
        val chapter = store.loadDownloadedChapter(url)!!
        assertEquals(5, chapter.images.size)
        assertEquals("1화", chapter.title)
        assertTrue(chapter.images.first().url.startsWith("file:"))
    }

    @Test
    fun `큐 상태 파일 queue_v1 json에 항목과 메타 정보를 저장한다`() = runBlocking {
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/1002"
        queue.enqueue(listOf(request(url, listOf("/img/1.jpg"))))
        assertTrue(queue.awaitIdle(15_000))

        val stateFile = File(stateDir, "queue_v1.json")
        assertTrue(stateFile.isFile)
        val root = parseJson(stateFile.readText())
        assertEquals(1L, (root["queueVersion"] as Number).toLong())
        val items = root["items"] as List<*>
        assertEquals(1, items.size)
        val stored = items.first() as Map<*, *>
        assertEquals("generic:detail/1002", stored["id"])
        assertEquals("generic", stored["parserId"])
        assertEquals(url, stored["url"])
        assertEquals("COMPLETED", stored["state"])
        assertEquals(1, (stored["expectedImages"] as Number).toInt())
        assertEquals(1, (stored["verifiedImages"] as Number).toInt())
        assertTrue((stored["missingIndices"] as List<*>).isEmpty())
        assertEquals(url, (stored["request"] as Map<*, *>)["url"])
        assertNotNull(stored["createdAt"])
        assertNotNull(stored["updatedAt"])
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    fun `이미지 동시성은 2~3 상한 안에서만 병렬로 받는다`() = runBlocking {
        server.imageDelayMs = 60L
        val queue3 = newQueue(imageConcurrency = 3)
        val url3 = "${server.baseUrl}/detail/2001"
        val paths8 = (1..8).map { "/img/$it.jpg" }
        queue3.enqueue(listOf(request(url3, paths8)))
        assertTrue(queue3.awaitIdle(15_000))
        val peak3 = server.peakImages.get()
        assertTrue("peak=$peak3", peak3 in 2..3)
        assertTrue(peak3 <= 3)

        server.peakImages.set(0)
        val queue2 = newQueue(imageConcurrency = 2)
        server.imageDelayMs = 60L
        queue2.enqueue(listOf(request("${server.baseUrl}/detail/2002", (11..16).map { "/img/$it.jpg" })))
        assertTrue(queue2.awaitIdle(15_000))
        val peak2 = server.peakImages.get()
        assertTrue("peak=$peak2", peak2 in 1..2)
        // 2 미만·3 초과 값은 2~3으로 잘린다.
        assertEquals(2, newQueue(imageConcurrency = 1).imageConcurrency)
        assertEquals(3, newQueue(imageConcurrency = 9).imageConcurrency)
    }

    @Test
    fun `회차 동시성은 기본 2이고 1~3으로 잘려 적용된다`() = runBlocking {
        assertEquals(2, newQueue().snapshot.value.chapterConcurrency)
        assertEquals(1, newQueue(chapterConcurrency = 0).snapshot.value.chapterConcurrency)
        assertEquals(3, newQueue(chapterConcurrency = 9).snapshot.value.chapterConcurrency)

        server.imageDelayMs = 60L
        val queue = newQueue(chapterConcurrency = 2, imageConcurrency = 3)
        val snaps = CopyOnWriteArrayList<DigQueueSnapshot>()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        scopes.add(scope)
        scope.launch(Dispatchers.Unconfined) { queue.snapshot.collect { snaps.add(it) } }

        val requests = (1..4).map { chapter ->
            request(
                "${server.baseUrl}/detail/210$chapter",
                listOf("/img/21$chapter-1.jpg", "/img/21$chapter-2.jpg", "/img/21$chapter-3.jpg")
            )
        }
        queue.enqueue(requests)
        assertTrue(queue.awaitIdle(20_000))

        val maxActive = snaps.maxOf { it.activeChapters }
        assertEquals(2, maxActive)
        assertTrue(snaps.any { it.activeChapters == 2 })
        assertTrue(snaps.last().items.all { it.state == DigItemState.COMPLETED })
        assertEquals(4, snaps.last().items.size)

        queue.setChapterConcurrency(9)
        assertEquals(3, queue.snapshot.value.chapterConcurrency)
        queue.setChapterConcurrency(0)
        assertEquals(1, queue.snapshot.value.chapterConcurrency)
    }

    // ---------------------------------------------------------------- 장 수 대조·누락

    @Test
    fun `기대 장 수보다 이미지가 적으면 누락 인덱스를 보고하고 부분 완료로 남긴다`() = runBlocking {
        val queue = newQueue()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        scopes.add(scope)
        val events = collectEvents(queue, scope)
        val url = "${server.baseUrl}/detail/3001"
        val request = request(url, listOf("/img/1.jpg", "/img/2.jpg", "/img/3.jpg"), expected = 5)

        queue.enqueue(listOf(request))
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item(url)!!
        assertEquals(DigItemState.PARTIAL, item.state)
        assertEquals(3, item.verifiedImages)
        assertEquals(3, item.collectedImages)
        assertEquals(5, item.expectedImages)
        assertEquals(listOf(3, 4), item.missingIndices)
        assertEquals(listOf(4, 5), item.missingPageNumbers)
        assertEquals(60, item.percent)
        val report = item.missing!!
        assertEquals(5, report.expected)
        assertEquals(3, report.collected)
        assertEquals(listOf(3, 4), report.missingIndices)

        // 부분 회차는 완료 폴더·보관함에 넣지 않는다.
        assertFalse(finalDir(url).exists())
        assertTrue(partialDir(url).isDirectory)
        assertTrue(File(partialDir(url), "progress.json").isFile)
        val store = ChapterDownloadStore(chaptersDir)
        assertFalse(store.isDownloaded(url))
        assertTrue(store.downloadedList.value.isEmpty())

        val reported = events.filterIsInstance<DigQueueEvent.MissingReported>()
        assertEquals(listOf(3, 4), reported.last().report.missingIndices)
        assertTrue(events.any { it is DigQueueEvent.ItemFinished && it.state == DigItemState.PARTIAL })
        // 재시도할 실패가 없으니(URL 자체가 없음) 헛되이 다시 받지 않는다.
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `한 장이 404면 그 인덱스만 누락으로 남기고 빠진 장만 다시 받는다`() = runBlocking {
        server.imageStatusByPath["/img/2.jpg"] = 404
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/3002"
        val request = request(url, listOf("/img/1.jpg", "/img/2.jpg", "/img/3.jpg", "/img/4.jpg"))

        queue.enqueue(listOf(request))
        assertTrue(queue.awaitIdle(15_000))
        val partial = queue.item(url)!!
        assertEquals(DigItemState.PARTIAL, partial.state)
        assertEquals(3, partial.verifiedImages)
        assertEquals(listOf(1), partial.missingIndices)
        assertEquals(listOf(2), partial.missingPageNumbers)
        val error = partial.error!!
        assertEquals(ViewerErrorCategory.NOT_FOUND, error.category)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, error.scope)
        assertEquals(404, error.httpStatus)
        assertFalse(error.retryable)
        assertFalse(File(partialDir(url), "002.jpg").exists())
        assertEquals(1, server.requestsTo("/img/2.jpg").size)

        // 이제 2번 장이 정상 응답하도록 바꾸고 빠진 장만 다시 받는다.
        server.imageStatusByPath.remove("/img/2.jpg")
        assertTrue(queue.retryMissing(url))
        assertTrue(queue.awaitIdle(15_000))

        val done = queue.item(url)!!
        assertEquals(DigItemState.COMPLETED, done.state)
        assertEquals(4, done.verifiedImages)
        assertTrue(done.missingIndices.isEmpty())
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
        assertEquals(2, server.requestsTo("/img/2.jpg").size)
        assertEquals(1, server.requestsTo("/img/3.jpg").size)
        assertEquals(1, server.requestsTo("/img/4.jpg").size)
        assertTrue(finalDir(url).isDirectory)
        assertTrue(File(finalDir(url), "meta.json").isFile)
        assertFalse(partialDir(url).exists())
    }

    @Test
    fun `빠진 장이 없으면 retryMissing은 false를 돌려준다`() = runBlocking {
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/3003"
        queue.enqueue(listOf(request(url, listOf("/img/1.jpg"))))
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertFalse(queue.retryMissing(url))
    }

    // ---------------------------------------------------------------- 재시도·429·CDN 폴백

    @Test
    fun `설정형 이미지 다운로드는 총 세 번 시도하고 backoff와 pacing을 유지한다`() = runBlocking {
        server.imageFailuresByPath["/img/configured-retry.jpg"] = AtomicInteger(2)
        val engineWaits = CopyOnWriteArrayList<Long>()
        val policy = RetryPolicy(maxAttempts = 6, stepsMillis = listOf(10L, 20L, 30L, 40L, 50L), jitterRatio = 0.0)
        val clock = AtomicLong(0L)
        val parsers = SiteParserRegistry.create(
            fetcher = ParserTestSupport.fetcher(),
            configuredSources = MutableConfiguredSiteSources(
                listOf(ConfiguredSiteSource("fixture", server.baseUrl))
            )
        )
        val queue = newQueue(
            engine = engine(policy, engineWaits, clock = { clock.getAndAdd(100L) }),
            parsers = parsers
        )
        val url = "${server.baseUrl}/detail/4006"

        queue.enqueue(listOf(request(url, listOf("/img/configured-retry.jpg"))))
        assertTrue(queue.awaitIdle(15_000))

        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertEquals(3, server.requestsTo("/img/configured-retry.jpg").size)
        assertEquals(listOf(10L, 150L, 20L, 300L), engineWaits.toList())
    }

    @Test
    fun `RetryPolicy에 따라 503을 다시 시도하고 성공한다`() = runBlocking {
        server.imageFailuresByPath["/img/1.jpg"] = AtomicInteger(2)
        val engineWaits = CopyOnWriteArrayList<Long>()
        val policy = RetryPolicy(maxAttempts = 4, stepsMillis = listOf(10L, 20L, 30L), jitterRatio = 0.0)
        val queue = newQueue(engine = engine(policy, engineWaits))
        val url = "${server.baseUrl}/detail/4001"

        queue.enqueue(listOf(request(url, listOf("/img/1.jpg", "/img/2.jpg"))))
        assertTrue(queue.awaitIdle(15_000))

        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertEquals(3, server.requestsTo("/img/1.jpg").size)
        assertEquals(1, server.requestsTo("/img/2.jpg").size)
        assertEquals(listOf(10L, 20L), engineWaits.toList())
    }

    @Test
    fun `429는 Retry-After만큼 기다리고 재시도 상한 뒤 FAILED로 남는다`() = runBlocking {
        server.retryAfterSeconds = 2
        server.imageStatusByPath["/img/1.jpg"] = 429
        val engineWaits = CopyOnWriteArrayList<Long>()
        val queueWaits = CopyOnWriteArrayList<Long>()
        val policy = RetryPolicy(maxAttempts = 2, stepsMillis = listOf(5L), jitterRatio = 0.0)
        val queue = newQueue(
            engine = engine(policy, engineWaits),
            maxItemRetries = 2,
            sleeps = queueWaits
        )
        val url = "${server.baseUrl}/detail/4002"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        scopes.add(scope)
        val events = collectEvents(queue, scope)
        val snaps = CopyOnWriteArrayList<DigQueueSnapshot>()
        scope.launch(Dispatchers.Unconfined) { queue.snapshot.collect { snaps.add(it) } }

        queue.enqueue(listOf(request(url, listOf("/img/1.jpg"))))
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item(url)!!
        assertEquals(DigItemState.FAILED, item.state)
        assertEquals(2, item.retryCount)
        val error = item.error!!
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, error.category)
        assertEquals(429, error.httpStatus)
        assertTrue(error.retryable)
        assertEquals(2_000L, error.suggestedWaitMs)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, error.scope)
        // 엔진도 큐도 429의 Retry-After(2000ms)를 지켰다.
        assertTrue(engineWaits.isNotEmpty() && engineWaits.all { it == 2_000L })
        assertEquals(listOf(2_000L, 2_000L), queueWaits.toList())
        assertTrue(snaps.any { snap -> snap.items.any { it.state == DigItemState.WAITING_RETRY && it.waitUntilMillis != null } })
        // CDN 폴백은 429에 쓰지 않는다(폴백 주소가 없어 요청도 없다).
        assertEquals(0, server.requestsTo("/img/fallback.jpg").size)
        assertTrue(events.any { it is DigQueueEvent.ItemFinished && it.state == DigItemState.FAILED })
    }

    @Test
    fun `Retry-After가 너무 크면 최대 5분으로 자른다`() = runBlocking {
        server.retryAfterSeconds = 999_999
        server.imageStatusByPath["/img/1.jpg"] = 429
        val engineWaits = CopyOnWriteArrayList<Long>()
        val queueWaits = CopyOnWriteArrayList<Long>()
        val policy = RetryPolicy(maxAttempts = 2, stepsMillis = listOf(5L), jitterRatio = 0.0)
        val queue = newQueue(
            engine = engine(policy, engineWaits),
            maxItemRetries = 1,
            sleeps = queueWaits
        )
        val url = "${server.baseUrl}/detail/4003"
        queue.enqueue(listOf(request(url, listOf("/img/1.jpg"))))
        assertTrue(queue.awaitIdle(15_000))

        assertEquals(300_000L, engineWaits.first())
        assertEquals(listOf(300_000L), queueWaits.toList())
        assertEquals(300_000L, queue.item(url)!!.error!!.suggestedWaitMs)
    }

    @Test
    fun `dnsSrc2 장이 실패하면 dnsSrc3 폴백 주소로 장당 한 번 다시 받는다`() = runBlocking {
        server.imageStatusByPath["/img/primary1.jpg"] = 503
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/4004"
        val request = request(
            url,
            listOf("/img/primary1.jpg"),
            fallbacks = mapOf(0 to "/img/fallback1.jpg")
        )

        queue.enqueue(listOf(request))
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item(url)!!
        assertEquals(DigItemState.COMPLETED, item.state)
        assertEquals(1, server.requestsTo("/img/primary1.jpg").size)
        assertEquals(1, server.requestsTo("/img/fallback1.jpg").size)
        val meta = parseJson(File(finalDir(url), "meta.json").readText())
        val image = (meta["images"] as List<*>).first() as Map<*, *>
        assertTrue((image["sourceUrl"] as String).endsWith("/img/fallback1.jpg"))
        assertTrue((image["originalUrl"] as String).endsWith("/img/primary1.jpg"))
    }

    @Test
    fun `403 차단은 폴백도 재시도도 없이 NEEDS_BROWSER로 알린다`() = runBlocking {
        server.imageHtml = "<html><title>Just a moment...</title>challenge-platform captcha</html>"
        server.imageHtmlStatus = 403
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/4005"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        scopes.add(scope)
        val events = collectEvents(queue, scope)
        val request = request(url, listOf("/img/blocked.jpg"), fallbacks = mapOf(0 to "/img/fallback.jpg"))

        queue.enqueue(listOf(request))
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item(url)!!
        assertEquals(DigItemState.NEEDS_BROWSER, item.state)
        val challenge = item.browser!!
        assertEquals(url, challenge.chapterUrl)
        assertTrue(challenge.imageUrl.endsWith("/img/blocked.jpg"))
        assertEquals("127.0.0.1", challenge.host)
        assertTrue(challenge.reason == "captcha" || challenge.reason == "cloudflare")
        val error = item.error!!
        assertTrue(error.suggestsBrowser)
        assertFalse(error.retryable)
        assertEquals(1, server.requestsTo("/img/blocked.jpg").size)
        assertEquals(0, server.requestsTo("/img/fallback.jpg").size)
        val required = events.filterIsInstance<DigQueueEvent.BrowserRequired>()
        assertEquals(1, required.size)
        assertEquals(challenge, required.first().challenge)
    }

    // ---------------------------------------------------------------- 중복·부분 복구·손상

    @Test
    fun `이미 완료됐거나 큐에 있는 회차는 건너뛴다`() = runBlocking {
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/5001"
        val request = request(url, listOf("/img/1.jpg", "/img/2.jpg"))

        val first = queue.enqueue(listOf(request, request))
        assertEquals(1, first.enqueued.size)
        assertEquals(1, first.skipped.size)
        assertEquals(SkippedReason.DUPLICATE_IN_QUEUE, first.skipped.first().reason)
        assertTrue(queue.awaitIdle(15_000))

        val second = queue.enqueue(listOf(request))
        assertTrue(second.enqueued.isEmpty())
        assertEquals(SkippedReason.ALREADY_COMPLETED, second.skipped.first().reason)
        assertEquals(1, server.requestsTo("/img/1.jpg").size)

        // 앱을 다시 켜도(새 큐 인스턴스) 완료 폴더가 검증되면 다시 받지 않는다.
        val queue2 = newQueue()
        val third = queue2.enqueue(listOf(request(url, listOf("/img/1.jpg", "/img/2.jpg"))))
        assertEquals(1, third.skipped.size)
        assertEquals(SkippedReason.ALREADY_COMPLETED, third.skipped.first().reason)
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `완료 identity 인덱스는 새 완료와 재시작에서 재사용하고 삭제된 저장본은 무효화한다`() = runBlocking {
        val workId = "work-cache-test"
        val episodeId = "episode-cache-test"
        val queue = newQueue()
        val firstUrl = "${server.baseUrl}/detail/cache-1"
        queue.enqueue(listOf(request(firstUrl, listOf("/img/1.jpg")).copy(workId = workId, episodeId = episodeId)))
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(firstUrl)!!.state)
        assertTrue(queue.remove(firstUrl)) // 완료 폴더는 남기고 큐 레코드만 없앤다.

        val sameQueueDuplicate = queue.enqueue(
            listOf(request("${server.baseUrl}/detail/cache-2", listOf("/img/2.jpg")).copy(workId = workId, episodeId = episodeId))
        )
        assertTrue(sameQueueDuplicate.enqueued.isEmpty())
        assertEquals(SkippedReason.ALREADY_COMPLETED, sameQueueDuplicate.skipped.single().reason)
        queue.close()

        // 새 인스턴스는 기존 meta.json을 한 번 인덱싱해 다른 URL의 같은 회차를 식별한다.
        val restarted = newQueue()
        restarted.pause()
        val afterRestart = restarted.enqueue(
            listOf(request("${server.baseUrl}/detail/cache-3", listOf("/img/3.jpg")).copy(workId = workId, episodeId = episodeId))
        )
        assertTrue(afterRestart.enqueued.isEmpty())
        assertEquals(SkippedReason.ALREADY_COMPLETED, afterRestart.skipped.single().reason)

        // 다른 화면/보관함 경로에서 완료 폴더가 지워져도 캐시가 stale hit를 만들지 않는다.
        assertTrue(finalDir(firstUrl).deleteRecursively())
        val afterExternalDelete = restarted.enqueue(
            listOf(request("${server.baseUrl}/detail/cache-4", listOf("/img/4.jpg")).copy(workId = workId, episodeId = episodeId))
        )
        assertEquals(1, afterExternalDelete.enqueued.size)
        assertTrue(afterExternalDelete.skipped.isEmpty())
        restarted.close()
    }

    @Test
    fun `손상된 완료와 같은 폴더 재저장 시 identity 인덱스를 갱신한다`() = runBlocking {
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/cache-replace"
        val oldIdentity = request(url, listOf("/img/1.jpg")).copy(workId = "old-work", episodeId = "old-episode")
        queue.enqueue(listOf(oldIdentity))
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)

        // 디코딩 실패는 완료 디렉터리를 partial로 옮기고 기존 identity 인덱스를 무효화한다.
        assertTrue(queue.reportImageDecodeFailure(url, 0))
        assertTrue(queue.remove(url))

        queue.pause()
        val replacement = oldIdentity.copy(workId = "new-work", episodeId = "new-episode")
        assertEquals(1, queue.enqueue(listOf(replacement)).enqueued.size)
        queue.resume()
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertTrue(queue.remove(url))

        queue.pause()
        val newIdentityDuplicate = queue.enqueue(
            listOf(request("${server.baseUrl}/detail/cache-new-id", listOf("/img/2.jpg")).copy(workId = "new-work", episodeId = "new-episode"))
        )
        assertTrue(newIdentityDuplicate.enqueued.isEmpty())
        assertEquals(SkippedReason.ALREADY_COMPLETED, newIdentityDuplicate.skipped.single().reason)

        val oldIdentityAgain = queue.enqueue(
            listOf(request("${server.baseUrl}/detail/cache-old-id", listOf("/img/3.jpg")).copy(workId = "old-work", episodeId = "old-episode"))
        )
        assertEquals(1, oldIdentityAgain.enqueued.size)
        queue.close()
    }

    @Test
    fun `완료 meta json이 외부에서 교체되면 identity 인덱스를 새 값으로 다시 읽는다`() = runBlocking {
        val queue = newQueue()
        val originalUrl = "${server.baseUrl}/detail/cache-metadata-update"
        val oldWorkId = "work-cache-test"
        val oldEpisodeId = "episode-cache-test"
        queue.enqueue(
            listOf(request(originalUrl, listOf("/img/1.jpg")).copy(workId = oldWorkId, episodeId = oldEpisodeId))
        )
        assertTrue(queue.awaitIdle(15_000))
        assertTrue(queue.remove(originalUrl))

        val metadataFile = File(finalDir(originalUrl), "meta.json")
        val previousTimestamp = metadataFile.lastModified()
        val updatedMetadata = metadataFile.readText()
            .replace("\"workId\": \"work-cache-test\"", "\"workId\": \"work-other-test\"")
            .replace("\"episodeId\": \"episode-cache-test\"", "\"episodeId\": \"episode-other-test\"")
        assertTrue(updatedMetadata != metadataFile.readText())
        metadataFile.writeText(updatedMetadata)
        assertTrue(metadataFile.setLastModified(previousTimestamp + 5_000L))

        queue.pause()
        // 이전 identity를 조회하지 않아도 변경된 새 identity가 먼저 발견되어야 한다.
        val updatedIdentityRequest = request("${server.baseUrl}/detail/cache-new-after-update", listOf("/img/3.jpg"))
            .copy(workId = "work-other-test", episodeId = "episode-other-test")
        val updatedIdentityResult = queue.enqueue(listOf(updatedIdentityRequest))
        assertTrue(updatedIdentityResult.enqueued.isEmpty())
        assertEquals(SkippedReason.ALREADY_COMPLETED, updatedIdentityResult.skipped.single().reason)

        val oldIdentityRequest = request("${server.baseUrl}/detail/cache-old-after-update", listOf("/img/2.jpg"))
            .copy(workId = oldWorkId, episodeId = oldEpisodeId)
        val oldIdentityResult = queue.enqueue(listOf(oldIdentityRequest))
        assertEquals(1, oldIdentityResult.enqueued.size)
        queue.close()
    }

    @Test
    fun `초기 인덱스 이후 외부 완료 항목 추가와 이미지 복구를 감지한다`() = runBlocking {
        val queue = newQueue()
        queue.pause()
        val seed = request("${server.baseUrl}/detail/cache-seed", listOf("/img/1.jpg"))
            .copy(workId = "seed", episodeId = "seed")
        assertEquals(1, queue.enqueue(listOf(seed)).enqueued.size)
        assertTrue(queue.remove(seed.url))

        val external = File(chaptersDir, "external-completed")
        assertTrue(external.mkdirs())
        File(external, "meta.json").writeText(
            """{"workId":"external-work","episodeId":"external-episode","imageCount":1,"images":[{"file":"001.jpg"}]}"""
        )
        val image = File(external, "001.jpg")
        image.writeBytes(LocalHttpServer.fakeJpeg("/img/1.jpg"))
        val candidate = request("${server.baseUrl}/detail/external-check", listOf("/img/2.jpg"))
            .copy(workId = "external-work", episodeId = "external-episode")
        assertEquals(SkippedReason.ALREADY_COMPLETED, queue.enqueue(listOf(candidate)).skipped.single().reason)

        assertTrue(image.delete())
        assertEquals(1, queue.enqueue(listOf(candidate)).enqueued.size)
        assertTrue(queue.remove(candidate.url))
        image.writeBytes(LocalHttpServer.fakeJpeg("/img/1.jpg"))
        assertEquals(SkippedReason.ALREADY_COMPLETED, queue.enqueue(listOf(candidate)).skipped.single().reason)
        queue.close()
    }

    // ---------------------------------------------------------------- 디스크 실패

    @Test
    fun `meta json 저장이 실패하면 완료로 표시하지 않고 실패 사유를 남기며 완료 캐시에도 오르지 않는다`() = runBlocking {
        val url = "${server.baseUrl}/detail/7001"
        val workId = "disk-meta-work"
        val episodeId = "disk-meta-episode"
        val partial = partialDir(url)
        partial.mkdirs()
        // meta.json.tmp 자리를 비어 있지 않은 폴더로 막아 writeAtomic(meta.json)을 실패시킨다.
        val blocker = File(partial, "meta.json.tmp")
        assertTrue(blocker.mkdirs())
        File(blocker, "keep").writeText("block")

        val queue = newQueue()
        queue.enqueue(
            listOf(request(url, listOf("/img/1.jpg", "/img/2.jpg")).copy(workId = workId, episodeId = episodeId))
        )
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item(url)!!
        assertEquals(DigItemState.FAILED, item.state)
        val error = item.error!!
        assertEquals(DigDownloadQueue.CAUSE_STORAGE_WRITE_FAILED, error.causeCode)
        assertEquals(ViewerErrorCategory.UNKNOWN, error.category)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, error.scope)
        assertFalse(error.retryable)
        assertTrue(error.safeSummary.contains("저장하지 못했어요"))
        // 완료 폴더·보관함에는 올라가지 않고, 검증된 장은 .partial에 재시도용으로 남는다.
        assertFalse(finalDir(url).exists())
        assertFalse(ChapterDownloadStore(chaptersDir).isDownloaded(url))
        assertTrue(File(partial, "001.jpg").isFile)
        assertTrue(File(partial, "002.jpg").isFile)
        assertFalse(File(partial, "meta.json").isFile)

        // 완료 identity 캐시에도 오르지 않아, 같은 회차를 새 주소로 다시 넣을 수 있다(중복 스킵 아님).
        assertTrue(queue.remove(url))
        queue.pause()
        val candidate = request("${server.baseUrl}/detail/7001-other", listOf("/img/3.jpg"))
            .copy(workId = workId, episodeId = episodeId)
        val result = queue.enqueue(listOf(candidate))
        assertEquals(1, result.enqueued.size)
        assertTrue(result.skipped.isEmpty())
        queue.close()
    }

    @Test
    fun `완료 폴더로 이동이 실패하면 완료로 표시하지 않고 실패로 남기며 권한이 돌아오면 재시도로 완료한다`() = runBlocking {
        val url = "${server.baseUrl}/detail/7002"
        val workId = "disk-move-work"
        val episodeId = "disk-move-episode"
        val partial = partialDir(url)
        assertTrue(partial.mkdirs())
        File(partial, "001.jpg").writeBytes(LocalHttpServer.fakeJpeg("/img/1.jpg"))

        val queue = newQueue()
        assertTrue(chaptersDir.setWritable(false))
        try {
            assumeFalse("쓰기 권한을 막을 수 없는 환경에서는 건너뛴다", chaptersDir.canWrite())
            queue.enqueue(listOf(request(url, listOf("/img/1.jpg")).copy(workId = workId, episodeId = episodeId)))
            assertTrue(queue.awaitIdle(15_000))

            val item = queue.item(url)!!
            assertEquals(DigItemState.FAILED, item.state)
            assertEquals(DigDownloadQueue.CAUSE_STORAGE_WRITE_FAILED, item.error!!.causeCode)
            assertFalse(finalDir(url).exists())
            assertFalse(ChapterDownloadStore(chaptersDir).isDownloaded(url))
            assertTrue(server.requests.isEmpty())
        } finally {
            chaptersDir.setWritable(true)
        }

        // 권한이 돌아온 뒤 재시도하면 이미 받은 장은 다시 받지 않고 완료한다.
        assertTrue(queue.retry(url))
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertTrue(File(finalDir(url), "meta.json").isFile)
        assertTrue(File(finalDir(url), "001.jpg").isFile)
        assertFalse(partial.exists())
        assertTrue(server.requests.isEmpty())

        // 이제야 완료 identity 캐시에 등록되어 같은 회차의 다른 주소는 건너뛴다.
        queue.pause()
        val duplicate = queue.enqueue(
            listOf(
                request("${server.baseUrl}/detail/7002-other", listOf("/img/2.jpg"))
                    .copy(workId = workId, episodeId = episodeId)
            )
        )
        assertTrue(duplicate.enqueued.isEmpty())
        assertEquals(SkippedReason.ALREADY_COMPLETED, duplicate.skipped.single().reason)
        queue.close()
    }

    @Test
    fun `이미지 임시 파일을 확정하지 못하면 그 장을 저장 실패로 남기고 완료하지 않는다`() = runBlocking {
        val url = "${server.baseUrl}/detail/7003"
        val partial = partialDir(url)
        assertTrue(partial.mkdirs())
        // 001.jpg 자리를 비어 있지 않은 폴더로 막아 tmp→dest 이동을 실패시킨다.
        val blocker = File(partial, "001.jpg")
        assertTrue(blocker.mkdirs())
        File(blocker, "keep").writeText("block")

        val queue = newQueue()
        queue.enqueue(
            listOf(
                request(url, listOf("/img/1.jpg"))
                    .copy(workId = "disk-image-work", episodeId = "disk-image-episode")
            )
        )
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item(url)!!
        assertEquals(DigItemState.FAILED, item.state)
        assertEquals(DigDownloadQueue.CAUSE_STORAGE_WRITE_FAILED, item.error!!.causeCode)
        assertFalse(finalDir(url).exists())
        assertFalse(File(partial, "001.jpg.tmp").exists())
        assertTrue(File(partial, "001.jpg").isDirectory)
        assertEquals(1, server.requestsTo("/img/1.jpg").size)

        // 막힌 자리를 치우고 재시도하면 그 장만 다시 받아 완료한다.
        assertTrue(blocker.deleteRecursively())
        assertTrue(queue.retry(url))
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertEquals(2, server.requestsTo("/img/1.jpg").size)
        assertTrue(File(finalDir(url), "001.jpg").isFile)
        queue.close()
    }

    @Test
    fun `원자적 쓰기는 실패를 삼키지 않고 임시 파일을 남기지 않는다`() {
        val dir = File(tempDir, "atomic-test").apply { mkdirs() }
        val target = File(dir, "data.json")
        val tmpBlock = File(dir, "data.json.tmp")
        assertTrue(tmpBlock.mkdirs())
        File(tmpBlock, "keep").writeText("block")

        assertThrows(IOException::class.java) { DigQueueJson.writeAtomic(target, "{\"ok\":true}") }
        assertFalse(target.exists())

        // 막힌 자리를 치우면 다시 정상적으로 쓴다.
        assertTrue(tmpBlock.deleteRecursively())
        DigQueueJson.writeAtomic(target, "{\"ok\":true}")
        assertEquals("{\"ok\":true}", target.readText())
        assertFalse(File(dir, "data.json.tmp").exists())
    }

    @Test
    fun `partial의 검증 파일은 건너뛰고 목록과 크기가 다른 파일만 다시 받는다`() = runBlocking {
        val url = "${server.baseUrl}/detail/5002"
        val images = (1..4).map { it to "${server.baseUrl}/img/$it.jpg" }
        val request = request(url, images.map { "/img/${it.first}.jpg" })
        val partial = partialDir(url)
        partial.mkdirs()
        // 001.jpg: progress와 실제 파일이 모두 유효 → 재다운로드 0
        File(partial, "001.jpg").writeBytes(LocalHttpServer.fakeJpeg("/img/1.jpg"))
        // 002.jpg: progress가 적은 크기(999)와 실제 크기(256)가 달라 검증 취소 → 다시 받음
        File(partial, "002.jpg").writeBytes(LocalHttpServer.fakeJpeg("/img/2.jpg"))
        // 003.jpg: progress에 없고 내용도 손상 → 지우고 다시 받음
        File(partial, "003.jpg").writeText("not an image")
        // 004.jpg.tmp: 임시 파일 → 지우고 4번 받음
        File(partial, "004.jpg.tmp").writeText("partial")
        val progress = """
            {
              "version": 1,
              "chapterUrl": "$url",
              "resolvedUrl": "$url",
              "parserId": "generic",
              "title": "1화",
              "seriesTitle": "테스트 작품",
              "expectedCount": 4,
              "expectedCountSource": "PAGE_DISPLAYED",
              "lastVerifiedIndex": 1,
              "updatedAt": 1,
              "verified": [
                {"index":0,"file":"001.jpg","sourceUrl":"${images[0].second}","originalUrl":"${images[0].second}","cdnHost":"127.0.0.1","bytes":256,"referer":"$url"},
                {"index":1,"file":"002.jpg","sourceUrl":"${images[1].second}","originalUrl":"${images[1].second}","cdnHost":"127.0.0.1","bytes":999,"referer":"$url"}
              ]
            }
        """.trimIndent()
        File(partial, "progress.json").writeText(progress)

        val queue = newQueue()
        queue.enqueue(listOf(request))
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item(url)!!
        assertEquals(DigItemState.COMPLETED, item.state)
        assertEquals(4, item.verifiedImages)
        assertTrue(server.requestsTo("/img/1.jpg").isEmpty())
        assertEquals(1, server.requestsTo("/img/2.jpg").size)
        assertEquals(1, server.requestsTo("/img/3.jpg").size)
        assertEquals(1, server.requestsTo("/img/4.jpg").size)
        val dir = finalDir(url)
        assertTrue(dir.isDirectory)
        for (i in 1..4) assertTrue(File(dir, "%03d.jpg".format(i)).isFile)
        assertFalse(File(dir, "004.jpg.tmp").exists())
    }

    @Test
    fun `progress json이 없으면 파일 이름과 매직바이트로 검증 지점을 재구성한다`() = runBlocking {
        val url = "${server.baseUrl}/detail/5003"
        val request = request(url, listOf("/img/1.jpg", "/img/2.jpg"))
        val partial = partialDir(url)
        partial.mkdirs()
        File(partial, "001.jpg").writeBytes(LocalHttpServer.fakeJpeg("/img/1.jpg"))

        val queue = newQueue()
        queue.enqueue(listOf(request))
        assertTrue(queue.awaitIdle(15_000))

        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertTrue(server.requestsTo("/img/1.jpg").isEmpty())
        assertEquals(1, server.requestsTo("/img/2.jpg").size)
    }

    @Test
    fun `이미지 목록이 바뀌면 검증을 취소하고 새 URL로 다시 받는다`() = runBlocking {
        val url = "${server.baseUrl}/detail/5004"
        val partial = partialDir(url)
        partial.mkdirs()
        File(partial, "001.jpg").writeBytes(LocalHttpServer.fakeJpeg("/img/old.jpg"))
        val oldUrl = "${server.baseUrl}/img/old.jpg"
        File(partial, "progress.json").writeText(
            """{"version":1,"chapterUrl":"$url","resolvedUrl":"$url","parserId":"generic","title":"1화","seriesTitle":null,
               "expectedCount":1,"expectedCountSource":"PAGE_DISPLAYED","lastVerifiedIndex":0,"updatedAt":1,
               "verified":[{"index":0,"file":"001.jpg","sourceUrl":"$oldUrl","originalUrl":"$oldUrl","cdnHost":"127.0.0.1","bytes":256,"referer":"$url"}]}"""
        )

        val queue = newQueue()
        queue.enqueue(listOf(request(url, listOf("/img/new.jpg"))))
        assertTrue(queue.awaitIdle(15_000))

        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertEquals(1, server.requestsTo("/img/new.jpg").size)
        val meta = parseJson(File(finalDir(url), "meta.json").readText())
        val image = (meta["images"] as List<*>).first() as Map<*, *>
        assertTrue((image["sourceUrl"] as String).endsWith("/img/new.jpg"))
    }

    @Test
    fun `앱 종료 뒤 queue_v1 json으로 대기 항목을 되살리고 재개한다`() = runBlocking {
        server.imageDelayMs = 30L
        val queue1 = newQueue()
        queue1.pause()
        val url = "${server.baseUrl}/detail/5005"
        queue1.enqueue(listOf(request(url, listOf("/img/1.jpg", "/img/2.jpg"))))
        assertTrue(server.requests.isEmpty())
        queue1.close()

        val stateFile = File(stateDir, "queue_v1.json")
        assertTrue(stateFile.isFile)
        assertTrue(stateFile.readText().contains("\"paused\": true"))

        // 재시작: 일시정지 상태를 그대로 되살리고, resume하면 받는다.
        server.imageDelayMs = 0L
        val queue2 = newQueue()
        assertTrue(queue2.snapshot.value.paused)
        assertEquals(1, queue2.snapshot.value.items.size)
        assertEquals(DigItemState.QUEUED, queue2.snapshot.value.items.first().state)
        queue2.resume()
        assertTrue(queue2.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue2.item(url)!!.state)
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
        assertEquals(1, server.requestsTo("/img/2.jpg").size)
    }

    @Test
    fun `받는 도중 앱을 끊으면 다음 시작에서 검증된 장은 건너뛰고 마저 받는다`() = runBlocking {
        server.imageDelayByPath["/img/2.jpg"] = 250L
        val queue1 = newQueue(imageConcurrency = 2)
        val url = "${server.baseUrl}/detail/5006"
        queue1.enqueue(listOf(request(url, listOf("/img/1.jpg", "/img/2.jpg", "/img/3.jpg"))))

        val partial = partialDir(url)
        val deadline = System.currentTimeMillis() + 8_000
        while (System.currentTimeMillis() < deadline && !File(partial, "001.jpg").isFile) {
            Thread.sleep(10)
        }
        // 1번 장은 검증돼 저장됐고 2번 장은 아직 받는 중인 시점에 앱을 끊는다.
        queue1.close()
        val verifiedBefore = partial.listFiles().orEmpty().filter { it.name.matches(Regex("""\d{3}\.jpg""")) }.map { it.name }

        server.imageDelayByPath.clear()
        val queue2 = newQueue()
        assertTrue(queue2.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue2.item(url)!!.state)
        assertEquals(3, queue2.item(url)!!.verifiedImages)
        assertTrue(queue2.item(url)!!.missingIndices.isEmpty())
        for (name in verifiedBefore) {
            val index = name.substringBefore('.').toInt()
            assertEquals("검증된 $name 은 다시 받지 않아야 해요", 1, server.requestsTo("/img/$index.jpg").size)
        }
        assertTrue(File(finalDir(url), "meta.json").isFile)
    }

    @Test
    fun `깨진 queue_v1 json은 백업하고 빈 큐로 시작하며 안내를 남긴다`() = runBlocking {
        stateDir.mkdirs()
        File(stateDir, "queue_v1.json").writeText("{broken json")

        val queue = newQueue()
        assertTrue(queue.snapshot.value.items.isEmpty())
        assertNotNull(queue.snapshot.value.restoreWarning)
        val backups = stateDir.listFiles().orEmpty().filter { it.name.startsWith("queue_v1.json.broken-") }
        assertEquals(1, backups.size)
        assertFalse(File(stateDir, "queue_v1.json").exists())
    }

    // ---------------------------------------------------------------- 저장 공간·손상 복구

    @Test
    fun `저장 공간이 부족하면 시작 전에 멈추고 공간이 생긴 뒤 재개한다`() = runBlocking {
        val space = FakeSpace(available = 10L * 1024 * 1024)
        val queue = newQueue(spaceChecker = space)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        scopes.add(scope)
        val events = collectEvents(queue, scope)
        val url = "${server.baseUrl}/detail/6001"
        // 4장 × 1.5MB = 6MB + 안전 여유 20MB = 26MB 필요 > 남은 10MB
        queue.enqueue(listOf(request(url, listOf("/img/1.jpg", "/img/2.jpg", "/img/3.jpg", "/img/4.jpg"))))
        assertTrue(queue.awaitIdle(5_000))

        val snap = queue.snapshot.value
        assertTrue(snap.paused)
        val warning = snap.storageWarning!!
        assertEquals(4L * 1_500_000L + 20L * 1024 * 1024, warning.requiredBytes)
        assertEquals(10L * 1024 * 1024, warning.availableBytes)
        val item = queue.item(url)!!
        assertEquals(DigItemState.PAUSED, item.state)
        assertEquals(warning, item.storageShortfall)
        assertTrue(server.requests.isEmpty())
        assertTrue(events.any { it is DigQueueEvent.StorageBlocked })

        space.available = 100L * 1024 * 1024
        queue.resume()
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertNull(queue.snapshot.value.storageWarning)
        assertFalse(queue.snapshot.value.paused)
    }

    @Test
    fun `이미지 디코딩 실패를 알리면 그 장만 다시 받는다`() = runBlocking {
        val queue = newQueue()
        val url = "${server.baseUrl}/detail/6002"
        queue.enqueue(listOf(request(url, listOf("/img/1.jpg", "/img/2.jpg", "/img/3.jpg"))))
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)

        assertTrue(queue.reportImageDecodeFailure(url, 1))
        assertTrue(queue.awaitIdle(15_000))

        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
        assertEquals(2, server.requestsTo("/img/2.jpg").size)
        assertEquals(1, server.requestsTo("/img/3.jpg").size)
    }

    @Test
    fun `pause 중에는 다음 회차를 시작하지 않고 resume하면 이어서 받는다`() = runBlocking {
        server.imageDelayMs = 40L
        val queue = newQueue(chapterConcurrency = 1)
        val url1 = "${server.baseUrl}/detail/6003"
        val url2 = "${server.baseUrl}/detail/6004"
        queue.enqueue(listOf(request(url1, listOf("/img/1.jpg", "/img/2.jpg"))))
        // 첫 회차가 시작된 뒤 pause
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline && server.requestsTo("/img/1.jpg").isEmpty()) Thread.sleep(5)
        queue.pause()
        queue.enqueue(listOf(request(url2, listOf("/img/3.jpg", "/img/4.jpg"))))
        assertTrue(queue.awaitIdle(15_000))
        // url1의 진행 중 패스는 끝나지만 url2는 시작하지 않는다.
        assertEquals(DigItemState.QUEUED, queue.item(url2)!!.state)
        assertTrue(server.requestsTo("/img/3.jpg").isEmpty())
        assertTrue(queue.snapshot.value.paused)

        queue.resume()
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url2)!!.state)
        assertEquals(1, server.requestsTo("/img/3.jpg").size)
    }

    @Test
    fun `cancel과 retry와 remove가 상태를 정리한다`() = runBlocking {
        server.imageDelayByPath["/img/1.jpg"] = 200L
        val queue = newQueue(chapterConcurrency = 1)
        val url = "${server.baseUrl}/detail/6005"
        queue.enqueue(listOf(request(url, listOf("/img/1.jpg", "/img/2.jpg"))))
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline && server.requestsTo("/img/1.jpg").isEmpty()) Thread.sleep(5)
        queue.cancel(url)
        assertTrue(queue.awaitIdle(10_000))
        assertEquals(DigItemState.CANCELLED, queue.item(url)!!.state)

        server.imageDelayByPath.clear()
        assertTrue(queue.retry(url))
        assertTrue(queue.awaitIdle(15_000))
        assertEquals(DigItemState.COMPLETED, queue.item(url)!!.state)

        assertTrue(queue.remove(url))
        assertNull(queue.item(url))
        assertTrue(queue.snapshot.value.items.isEmpty())
    }

    // ---------------------------------------------------------------- 파서 연동·도메인 변경

    @Test
    fun `파서로 추출한 회차를 큐에 넣어 받고 완료한다`() = runBlocking {
        val config = """
            export const dnsSrc = "https://www.11angle.net/";
            export const dnsSrc2 = "${server.baseUrl}/img/";
            export const dnsSrc3 = "${server.baseUrl}/img2/";
        """.trimIndent()
        server.pageHtmlByPath["/js/config.js"] = config
        server.pageHtmlByPath["/api/detail/1836471"] =
            """{"code":200,"msg":"success","data":{"id":"1836471","folder3":"/07/37925/1836471","parentId":"37925","parentTitle":"오크의 술잔에 축복을","prev":null,"next":null,"title":"오크의 술잔에 축복을 13화","urls":"a.jpg,b.jpg,"}}"""
        val origins = MutableSiteOrigins(mapOf(SiteIds.COOKMANA to server.baseUrl))
        val parsers = SiteParserRegistry.create(origins = origins, fetcher = ParserTestSupport.fetcher())
        val queue = newQueue(parsers = parsers)

        queue.enqueue(listOf(DigEnqueueRequest(url = "https://cookmana.com/detail/1836471")))
        assertTrue(queue.awaitIdle(15_000))

        val item = queue.item("cookmana:detail/1836471")!!
        assertEquals(DigItemState.COMPLETED, item.state)
        assertEquals("cookmana:detail/1836471", item.id)
        assertEquals("오크의 술잔에 축복을 13화", item.title)
        assertEquals("오크의 술잔에 축복을", item.seriesTitle)
        assertEquals("API_COUNT", item.expectedCountSource.name)
        assertEquals(2, item.verifiedImages)
        assertEquals("${server.baseUrl}/detail/1836471", item.url)
        assertEquals(1, server.requestsTo("/api/detail/1836471").size)
        assertEquals(1, server.requestsTo("/js/config.js").size)
        assertTrue(server.requestsTo("/img/kr/07/37925/1836471/a.jpg").size == 1)
        assertTrue(server.requestsTo("/img/kr/07/37925/1836471/b.jpg").size == 1)
    }

    @Test
    fun `대기 중 설정 도메인이 바뀌면 DomainChangeNotice를 내고 새 도메인에서 다시 확인한다`() = runBlocking {
        val serverA = LocalHttpServer()
        val serverB = LocalHttpServer()
        try {
            serverA.pageHtmlByPath["/js/config.js"] =
                """export const dnsSrc2 = "${serverA.baseUrl}/img/";"""
            serverA.pageHtmlByPath["/api/detail/7"] =
                """{"code":200,"data":{"id":"7","folder3":"/01/2/7","parentId":"2","parentTitle":"A작품","title":"A 1화","urls":"a.jpg,"}}"""
            serverB.pageHtmlByPath["/js/config.js"] =
                """export const dnsSrc2 = "${serverB.baseUrl}/img/";"""
            serverB.pageHtmlByPath["/api/detail/7"] =
                """{"code":200,"data":{"id":"7","folder3":"/01/2/7","parentId":"2","parentTitle":"B작품","title":"B 1화","urls":"b.jpg,"}}"""

            val origins = MutableSiteOrigins(mapOf(SiteIds.COOKMANA to serverA.baseUrl))
            val parsers = SiteParserRegistry.create(origins = origins, fetcher = ParserTestSupport.fetcher())
            val queue = newQueue(parsers = parsers)
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            scopes.add(scope)
            val events = collectEvents(queue, scope)

            queue.pause()
            queue.enqueue(listOf(DigEnqueueRequest(url = "https://cookmana.com/detail/7")))
            origins.set(SiteIds.COOKMANA, serverB.baseUrl)
            queue.resume()
            assertTrue(queue.awaitIdle(15_000))

            val item = queue.snapshot.value.items.first()
            assertEquals(DigItemState.COMPLETED, item.state)
            val notice = item.domainNotice!!
            assertEquals("쿡마나", notice.siteLabel)
            assertEquals("comic_cook_page_origin", notice.siteTargetKey)
            assertEquals(serverA.baseUrl, notice.oldOrigin)
            assertEquals(serverB.baseUrl, notice.newOrigin)
            assertEquals(1, notice.affectedItems)
            val changed = events.filterIsInstance<DigQueueEvent.DomainChanged>()
            assertEquals(1, changed.size)
            assertEquals(notice, changed.first().notice)
            assertTrue(serverA.requests.isEmpty())
            assertEquals(1, serverB.requestsTo("/api/detail/7").size)
            assertEquals(1, serverB.requestsTo("/js/config.js").size)
            assertEquals("B 1화", item.title)
            assertEquals("${serverB.baseUrl}/detail/7", item.url)
        } finally {
            serverA.close()
            serverB.close()
        }
    }

    @Test
    fun `ComicExtractor는 P1 파서가 맡는 주소를 파서로 먼저 연다`() {
        val config = """export const dnsSrc2 = "https://www.pl3040.com/"; export const dnsSrc3 = "https://www.pl4050.com/";"""
        server.pageHtmlByPath["/js/config.js"] = config
        server.pageHtmlByPath["/api/detail/1836471"] =
            """{"code":200,"data":{"id":"1836471","folder3":"/07/37925/1836471","parentId":"37925","parentTitle":"오크의 술잔에 축복을","prev":"1836424","next":null,"title":"오크의 술잔에 축복을 13화","urls":"153044_a.jpg,"}}"""
        val origins = MutableSiteOrigins(mapOf(SiteIds.COOKMANA to server.baseUrl))
        val parsers = SiteParserRegistry.create(origins = origins, fetcher = ParserTestSupport.fetcher())
        val extractor = com.kkabi.comicviewer.core.ComicExtractor(
            client = ParserTestSupport.client(),
            siteParsers = parsers
        )

        val chapter = extractor.extract("${server.baseUrl}/detail/1836471")

        assertEquals("오크의 술잔에 축복을 13화", chapter.title)
        assertEquals(1, chapter.pageCount)
        assertEquals("https://www.pl3040.com/kr/07/37925/1836471/153044_a.jpg", chapter.images.first().url)
        assertEquals("오크의 술잔에 축복을", chapter.seriesTitle)
        assertEquals("${server.baseUrl}/episode/37925", chapter.seriesKey)
        assertEquals("${server.baseUrl}/detail/1836424", chapter.prevUrl)

        // 503은 파서의 PageFetcher가 3번만 시도한다(ComicExtractor 바깥 루프가 중복 재시도하지 않는다).
        server.pageStatusByPath["/api/detail/503"] = 503
        server.pageHtmlByPath["/detail/503"] = "<html><body></body></html>"
        val error = runCatching { extractor.extract("${server.baseUrl}/detail/503") }.exceptionOrNull()
        assertTrue(error is com.kkabi.comicviewer.core.ComicExtractException)
        val viewerError = (error as com.kkabi.comicviewer.core.ComicExtractException).viewerError
        assertEquals(ViewerErrorCategory.SERVER_ERROR, viewerError.category)
        assertTrue(viewerError.retryable)
        assertEquals(3, server.requestsTo("/api/detail/503").size)
    }
}
