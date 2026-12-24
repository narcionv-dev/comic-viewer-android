package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.LocalHttpServer
import com.kkabi.comicviewer.core.error.RetryPolicy
import com.kkabi.comicviewer.core.source.BrowserRequirement
import com.kkabi.comicviewer.core.source.ComicPageExtraction
import com.kkabi.comicviewer.core.source.ComicPageImage
import com.kkabi.comicviewer.core.source.ComicSiteSource
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import com.kkabi.comicviewer.core.source.ComicUrls
import com.kkabi.comicviewer.core.source.Episode
import com.kkabi.comicviewer.core.source.EpisodeSelection
import com.kkabi.comicviewer.core.source.GenericComicSiteSource
import com.kkabi.comicviewer.core.source.SiteRequest
import com.kkabi.comicviewer.core.source.SourceRegistry
import com.kkabi.comicviewer.core.source.SourceResult
import com.kkabi.comicviewer.core.source.SourceSession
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
 * 다운로드 스케줄러 끝단 검증 — 실제 HTTP(로컬 가짜 서버)로 받는다.
 *
 * 3. 회차 선택 · 16. 다운로드 취소 · 17. 임시 파일 복구 · 18. 저장 공간 부족 ·
 * 19. NeedsBrowser · 20. 기존 다운로드 파일 skip · 33. 실패 항목만 재시도 ·
 * 쿠키 허용 도메인 · 진행률 · {title}/{episode}/{page} 저장 순서.
 */
class DownloadSchedulerTest {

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

    private fun engine(cookieBridge: CookieBridge = CookieBridge.None): DownloadEngine = DownloadEngine(
        httpClient = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(15, TimeUnit.SECONDS)
            .build(),
        cookieBridge = cookieBridge,
        configProvider = DownloadConfigProvider { DownloadConfig(globalConcurrency = 4, hostConcurrency = 4) },
        retryPolicy = RetryPolicy(maxAttempts = 2, stepsMillis = listOf(1L), jitterRatio = 0.0),
        sleeper = { }
    )

    private fun scheduler(
        repoDir: File,
        outputRoot: File,
        sourceRegistry: SourceRegistry = SourceRegistry(ComicSiteSourceRegistry.default(), siteParsers = null),
        probe: StorageSpaceProbe = StorageSpaceProbe.AlwaysAvailable,
        engine: DownloadEngine = engine()
    ): DownloadScheduler = DownloadScheduler(
        engine = engine,
        sources = sourceRegistry,
        repository = DownloadRepository(repoDir),
        storageProbe = probe,
        clock = System::currentTimeMillis
    )

    private fun awaitTerminal(subject: DownloadScheduler, jobId: String, timeoutMs: Long = 12_000L): DownloadProgress {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val current = subject.progress(jobId)
            if (current != null && !current.running && current.phase != DownloadJobPhase.IDLE) return current
            Thread.sleep(20)
        }
        throw AssertionError("시간 초과: ${subject.progress(jobId)}")
    }

    private fun threePageHtml(): String = """
        <html><body>
          <img src="/img/1.jpg">
          <img src="/img/2.jpg">
          <img src="/img/3.jpg">
        </body></html>
    """.trimIndent()

    private fun filesUnder(root: File): List<File> =
        root.walkTopDown().filter { it.isFile }.toList()

    // ---------------------------------------------------------------- 기본 저장

    @Test
    fun `회차 하나를 받으면 title episode page 순서로 저장하고 진행률을 알린다`() {
        server.pageHtmlByPath["/comic/1"] = threePageHtml()
        val repoDir = temp.newFolder("repo-1")
        val outputRoot = temp.newFolder("out-1")
        val subject = scheduler(repoDir, outputRoot)

        val jobId = subject.start(
            DownloadJobSpec(
                pageUrl = "${server.baseUrl}/comic/1",
                title = "내 작품",
                selection = EpisodeSelection.Current,
                outputRoot = outputRoot
            )
        )
        assertEquals(jobId, subject.latestProgress.value?.jobId)

        val progress = awaitTerminal(subject, jobId)

        assertEquals(DownloadJobPhase.COMPLETED, progress.phase)
        assertEquals(1, progress.totalEpisodes)
        assertEquals(3, progress.totalPages)
        assertEquals(3, progress.completedPages)
        assertEquals(3, progress.successCount)
        assertEquals(0, progress.failedCount)
        assertEquals(0, progress.skippedCount)
        assertEquals(100, progress.percent)
        assertEquals(768L, progress.bytesDownloaded)
        assertEquals(0L, progress.etaSeconds)
        assertTrue(progress.pages.all { it.status == DownloadStatus.COMPLETED })
        assertTrue(progress.errors.isEmpty())

        val dir = File(outputRoot, "내 작품/001화")
        assertEquals(listOf("001.jpg", "002.jpg", "003.jpg"), dir.listFiles()!!.map { it.name }.sorted())
        for (name in listOf("001.jpg", "002.jpg", "003.jpg")) {
            val file = File(dir, name)
            assertEquals(256L, file.length())
            assertEquals(0xFF.toByte(), file.readBytes()[0])
        }
        assertTrue("임시 파일이 남지 않아야 해요", filesUnder(outputRoot).none { it.name.endsWith(".download") })

        val records = DownloadRepository(repoDir).all()
        assertEquals(3, records.size)
        assertTrue(records.all { it.status == DownloadStatus.COMPLETED })
        assertTrue(records.all { it.identity.sourceId == "generic" })
        assertTrue(records.all { it.identity.workId.isNotBlank() })
        assertTrue(records.all { it.identity.episodeId == "1" })
        assertEquals(listOf(0, 1, 2), records.map { it.identity.pageIndex }.sorted())
        assertTrue(records.all { it.identity.urlHash.length == 16 })
        assertTrue(records.all { File(it.filePath).isFile })
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `이미 받은 정상 파일은 다시 요청하지 않고 건너뛴다`() {
        server.pageHtmlByPath["/comic/1"] = threePageHtml()
        val repoDir = temp.newFolder("repo-skip")
        val outputRoot = temp.newFolder("out-skip")
        val subject = scheduler(repoDir, outputRoot)
        val spec = DownloadJobSpec(
            pageUrl = "${server.baseUrl}/comic/1",
            title = "작품",
            outputRoot = outputRoot
        )
        awaitTerminal(subject, subject.start(spec))
        assertEquals(1, server.requestsTo("/img/1.jpg").size)

        // 같은 작업을 다시 — 기록·파일이 정상이므로 HTTP 이미지 요청이 늘지 않는다.
        val second = awaitTerminal(subject, subject.start(spec))

        assertEquals(DownloadJobPhase.COMPLETED, second.phase)
        assertEquals(0, second.successCount)
        assertEquals(3, second.skippedCount)
        assertEquals(3, second.completedPages)
        assertEquals(100, second.percent)
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
        assertEquals(1, server.requestsTo("/img/2.jpg").size)
        assertEquals(1, server.requestsTo("/img/3.jpg").size)
    }

    @Test
    fun `손상된 파일은 중복으로 보지 않고 다시 받는다`() {
        server.pageHtmlByPath["/comic/1"] = threePageHtml()
        val repoDir = temp.newFolder("repo-corrupt-file")
        val outputRoot = temp.newFolder("out-corrupt-file")
        val subject = scheduler(repoDir, outputRoot)
        val spec = DownloadJobSpec(pageUrl = "${server.baseUrl}/comic/1", title = "작품", outputRoot = outputRoot)
        awaitTerminal(subject, subject.start(spec))

        val broken = File(outputRoot, "작품/001화/001.jpg")
        broken.writeBytes(ByteArray(10))

        val second = awaitTerminal(subject, subject.start(spec))

        assertEquals(DownloadJobPhase.COMPLETED, second.phase)
        assertEquals(1, second.successCount)
        assertEquals(2, second.skippedCount)
        assertEquals(256L, broken.length())
        assertEquals(2, server.requestsTo("/img/1.jpg").size)
        assertEquals(1, server.requestsTo("/img/2.jpg").size)
    }

    // ---------------------------------------------------------------- 33. 실패 항목만 재시도

    @Test
    fun `실패한 장만 다시 받는다`() {
        server.pageHtmlByPath["/comic/1"] = threePageHtml()
        server.imageStatusByPath["/img/2.jpg"] = 404
        val repoDir = temp.newFolder("repo-retry")
        val outputRoot = temp.newFolder("out-retry")
        val subject = scheduler(repoDir, outputRoot)

        val jobId = subject.start(
            DownloadJobSpec(pageUrl = "${server.baseUrl}/comic/1", title = "작품", outputRoot = outputRoot)
        )
        val failed = awaitTerminal(subject, jobId)

        assertEquals(DownloadJobPhase.FAILED, failed.phase)
        assertEquals(2, failed.successCount)
        assertEquals(1, failed.failedCount)
        assertEquals(listOf(2), failed.failedPageNumbers)
        assertEquals(DownloadStatus.FAILED, failed.pages[1].status)
        assertEquals(DownloadErrorType.HTTP_404, failed.pages[1].error?.type)
        assertTrue(failed.canRetryFailed)
        assertEquals(1, server.requestsTo("/img/2.jpg").size)

        // 실패 원인을 없애고 실패 항목만 다시 받는다.
        server.imageStatusByPath.remove("/img/2.jpg")
        assertTrue(subject.retryFailed(jobId))
        val retried = awaitTerminal(subject, jobId)

        assertEquals(DownloadJobPhase.COMPLETED, retried.phase)
        assertEquals(3, retried.successCount)
        assertEquals(0, retried.failedCount)
        assertEquals(3, retried.completedPages)
        assertEquals("성공한 장은 다시 받지 않아요", 1, server.requestsTo("/img/1.jpg").size)
        assertEquals("성공한 장은 다시 받지 않아요", 1, server.requestsTo("/img/3.jpg").size)
        assertEquals("실패한 장만 다시 받아요", 2, server.requestsTo("/img/2.jpg").size)
        assertTrue(File(outputRoot, "작품/001화/002.jpg").isFile)
        assertFalse("다시 받을 실패가 없어요", subject.retryFailed(jobId))
    }

    @Test
    fun `차단 이미지로 끝난 작업은 다시 받지 않고 NeedsBrowser 상태가 된다`() {
        server.pageHtmlByPath["/comic/captcha"] = """<html><body><img src="/img/c1.jpg"></body></html>"""
        server.imageHtml = """<html><body><form id="fcaptcha">captcha</form></body></html>"""
        server.imageHtmlStatus = 200
        try {
            val outputRoot = temp.newFolder("out-captcha")
            val subject = scheduler(temp.newFolder("repo-captcha"), outputRoot)

            val jobId = subject.start(
                DownloadJobSpec(pageUrl = "${server.baseUrl}/comic/captcha", title = "작품", outputRoot = outputRoot)
            )
            val progress = awaitTerminal(subject, jobId)

            assertEquals(DownloadJobPhase.NEEDS_BROWSER, progress.phase)
            assertEquals(1, progress.failedCount)
            assertEquals(DownloadStatus.NEEDS_BROWSER, progress.pages.single().status)
            assertEquals(DownloadErrorType.NEEDS_BROWSER, progress.pages.single().error?.type)
            assertTrue(progress.errors.any { it.type == DownloadErrorType.NEEDS_BROWSER })
            // 자동으로 캡차를 풀거나 무한 재시도하지 않는다.
            assertEquals(1, server.requestsTo("/img/c1.jpg").size)
        } finally {
            server.imageHtml = null
        }
    }

    @Test
    fun `차단된 회차 페이지는 NeedsBrowser로 끝나고 다시 요청하지 않는다`() {
        server.pageHtmlByPath["/comic/blocked"] =
            """<html><head><title>Just a moment...</title></head><body>cf-challenge checking your browser</body></html>"""
        val outputRoot = temp.newFolder("out-blocked")
        val subject = scheduler(temp.newFolder("repo-blocked"), outputRoot)

        val jobId = subject.start(
            DownloadJobSpec(pageUrl = "${server.baseUrl}/comic/blocked", title = "작품", outputRoot = outputRoot)
        )
        val progress = awaitTerminal(subject, jobId)

        assertEquals(DownloadJobPhase.NEEDS_BROWSER, progress.phase)
        assertTrue(progress.errors.any { it.type == DownloadErrorType.NEEDS_BROWSER })
        assertEquals(1, server.requestsTo("/comic/blocked").size)
        assertTrue(filesUnder(outputRoot).isEmpty())
    }

    // ---------------------------------------------------------------- 16. 취소

    @Test
    fun `취소하면 진행 중인 요청을 끊고 임시 파일 정리와 CANCELLED 기록을 남긴다`() {
        server.pageHtmlByPath["/comic/slow"] =
            """<html><body><img src="/img/s1.jpg"><img src="/img/s2.jpg"><img src="/img/s3.jpg"></body></html>"""
        server.imageDelayByPath["/img/s1.jpg"] = 5_000
        server.imageDelayByPath["/img/s2.jpg"] = 5_000
        server.imageDelayByPath["/img/s3.jpg"] = 5_000
        val repoDir = temp.newFolder("repo-cancel")
        val outputRoot = temp.newFolder("out-cancel")
        val subject = scheduler(repoDir, outputRoot)

        val jobId = subject.start(
            DownloadJobSpec(pageUrl = "${server.baseUrl}/comic/slow", title = "작품", outputRoot = outputRoot)
        )
        // 요청이 실제로 시작돼 DOWNLOADING 상태가 될 때까지 기다린다.
        val startDeadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < startDeadline) {
            val p = subject.progress(jobId)
            if (p != null && p.pages.any { it.status == DownloadStatus.DOWNLOADING }) break
            Thread.sleep(10)
        }
        assertTrue(subject.progress(jobId)!!.pages.any { it.status == DownloadStatus.DOWNLOADING })

        val cancelledAt = System.currentTimeMillis()
        assertTrue(subject.cancel(jobId))
        val progress = awaitTerminal(subject, jobId)
        val elapsed = System.currentTimeMillis() - cancelledAt

        assertEquals(DownloadJobPhase.CANCELLED, progress.phase)
        assertFalse(progress.running)
        assertTrue("요청을 바로 끊어야 해요: ${elapsed}ms", elapsed < 3_000)
        assertTrue("취소된 장은 완료가 아니에요", progress.pages.none { it.status == DownloadStatus.COMPLETED })
        assertTrue("취소된 장은 CANCELLED예요", progress.pages.any { it.status == DownloadStatus.CANCELLED })
        assertTrue("임시 파일이 남지 않아야 해요", filesUnder(outputRoot).none { it.name.endsWith(".download") })
        assertTrue("최종 이미지가 남지 않아야 해요", filesUnder(outputRoot).none { it.name.endsWith(".jpg") })
        val records = DownloadRepository(repoDir).all()
        assertTrue("완료로 기록된 취소 항목이 없어야 해요", records.none { it.status == DownloadStatus.COMPLETED })
        assertTrue(records.all { it.status == DownloadStatus.CANCELLED })
    }

    // ---------------------------------------------------------------- 18. 저장 공간 부족

    @Test
    fun `저장 공간이 부족하면 한 장도 요청하지 않고 STORAGE_ERROR로 끝낸다`() {
        server.pageHtmlByPath["/comic/space"] = threePageHtml()
        val outputRoot = temp.newFolder("out-space")
        val subject = scheduler(
            repoDir = temp.newFolder("repo-space"),
            outputRoot = outputRoot,
            probe = StorageSpaceProbe { 100L }
        )

        val jobId = subject.start(
            DownloadJobSpec(
                pageUrl = "${server.baseUrl}/comic/space",
                title = "작품",
                outputRoot = outputRoot,
                bytesPerPageEstimate = 1_000L
            )
        )
        val progress = awaitTerminal(subject, jobId)

        assertEquals(DownloadJobPhase.FAILED, progress.phase)
        assertNotNull(progress.storageShortfall)
        assertEquals(3_000L, progress.storageShortfall!!.requiredBytes)
        assertEquals(100L, progress.storageShortfall!!.availableBytes)
        assertTrue(progress.errors.any { it.type == DownloadErrorType.STORAGE_ERROR })
        assertTrue(
            "이미지 요청을 보내면 안 돼요",
            server.requests.none { it.path.startsWith("/img/") }
        )
        assertTrue(filesUnder(outputRoot).isEmpty())
    }

    // ---------------------------------------------------------------- 17. 임시 파일 복구

    @Test
    fun `앱이 죽어 남은 임시 파일은 정리하고 새로 받은 파일은 그대로 둔다`() {
        server.pageHtmlByPath["/comic/1"] = threePageHtml()
        val outputRoot = temp.newFolder("out-orphan")
        val dir = File(outputRoot, "작품/001화").apply { mkdirs() }
        val orphan = File(dir, "001.jpg.download").apply {
            writeBytes(ByteArray(50))
            setLastModified(System.currentTimeMillis() - 60 * 60 * 1000L)
        }
        val subject = scheduler(temp.newFolder("repo-orphan"), outputRoot)

        val progress = awaitTerminal(
            subject,
            subject.start(DownloadJobSpec(pageUrl = "${server.baseUrl}/comic/1", title = "작품", outputRoot = outputRoot))
        )

        assertEquals(DownloadJobPhase.COMPLETED, progress.phase)
        assertFalse("오래된 임시 파일은 정리돼야 해요", orphan.exists())
        assertEquals(256L, File(dir, "001.jpg").length())
        assertTrue(filesUnder(outputRoot).none { it.name.endsWith(".download") })
    }

    // ---------------------------------------------------------------- 3. 회차 선택

    private class MultiEpisodeSource(
        private val server: LocalHttpServer,
        private val allowedCookieDomains: Set<String>? = null
    ) : ComicSiteSource {

        override val id: String = "multi"

        override fun canHandle(url: String): Boolean = url.contains("multi.test")

        override fun resolve(url: String): String = url.trim()

        override fun extractPages(html: String, baseUrl: String): ComicPageExtraction =
            ComicPageExtraction(id, null, emptyList())

        override suspend fun getEpisodes(url: String, session: SourceSession): List<Episode> =
            (1..4).map { number ->
                Episode(
                    id = number.toString(),
                    title = "${number}화",
                    url = "https://multi.test/work/1/ep/$number",
                    number = number
                )
            }

        override suspend fun getPages(episode: Episode, session: SourceSession): SourceResult {
            val number = episode.number ?: return SourceResult.Failure(DownloadErrors.parse("번호 없음"))
            return SourceResult.Success(
                episode = episode,
                pages = listOf(
                    ComicPageImage("${server.baseUrl}/img/ep$number-1.jpg", id, episode.url),
                    ComicPageImage("${server.baseUrl}/img/ep$number-2.jpg", id, episode.url)
                ),
                title = null
            )
        }

        override fun buildRequest(pageUrl: String, imageUrl: String): SiteRequest =
            SiteRequest(imageUrl, mapOf("Referer" to pageUrl))

        override fun dedupeKey(url: String): String = ComicUrls.dedupeKey(url)

        override fun browserRequirement(): BrowserRequirement = BrowserRequirement.NONE

        override fun allowedCookieDomains(url: String): Set<String> =
            allowedCookieDomains ?: setOfNotNull(ComicUrls.host(url))
    }

    private fun multiRegistry(source: MultiEpisodeSource): SourceRegistry = SourceRegistry(
        comicSources = ComicSiteSourceRegistry(listOf(source, GenericComicSiteSource())),
        siteParsers = null
    )

    @Test
    fun `회차 범위를 고르면 고른 회차만 받는다`() {
        val source = MultiEpisodeSource(server)
        val outputRoot = temp.newFolder("out-range")
        val subject = scheduler(
            temp.newFolder("repo-range"),
            outputRoot,
            sourceRegistry = multiRegistry(source)
        )

        val jobId = subject.start(
            DownloadJobSpec(
                pageUrl = "https://multi.test/work/1",
                title = "작품",
                selection = EpisodeSelection.Range(1, 2),
                outputRoot = outputRoot
            )
        )
        val progress = awaitTerminal(subject, jobId)

        assertEquals(DownloadJobPhase.COMPLETED, progress.phase)
        assertEquals(2, progress.totalEpisodes)
        assertEquals(4, progress.totalPages)
        assertEquals(4, progress.successCount)
        assertTrue(File(outputRoot, "작품/2화/001.jpg").isFile)
        assertTrue(File(outputRoot, "작품/2화/002.jpg").isFile)
        assertTrue(File(outputRoot, "작품/3화/001.jpg").isFile)
        assertFalse(File(outputRoot, "작품/1화/001.jpg").exists())
        assertFalse(File(outputRoot, "작품/4화/001.jpg").exists())
        assertTrue(server.requestsTo("/img/ep1-1.jpg").isEmpty())
        assertTrue(server.requestsTo("/img/ep4-1.jpg").isEmpty())
        assertEquals(1, server.requestsTo("/img/ep2-1.jpg").size)
        assertEquals(1, server.requestsTo("/img/ep3-2.jpg").size)
    }

    @Test
    fun `여러 회차를 지정하면 지정한 회차만 받는다`() {
        val source = MultiEpisodeSource(server)
        val outputRoot = temp.newFolder("out-multiple")
        val subject = scheduler(temp.newFolder("repo-multiple"), outputRoot, sourceRegistry = multiRegistry(source))

        val jobId = subject.start(
            DownloadJobSpec(
                pageUrl = "https://multi.test/work/1",
                title = "작품",
                selection = EpisodeSelection.Multiple(listOf("4화", "1화")),
                outputRoot = outputRoot
            )
        )
        val progress = awaitTerminal(subject, jobId)

        assertEquals(DownloadJobPhase.COMPLETED, progress.phase)
        assertEquals(2, progress.totalEpisodes)
        assertEquals(4, progress.totalPages)
        assertTrue(File(outputRoot, "작품/1화/001.jpg").isFile)
        assertTrue(File(outputRoot, "작품/4화/002.jpg").isFile)
        assertFalse(File(outputRoot, "작품/2화/001.jpg").exists())
        assertFalse(File(outputRoot, "작품/3화/001.jpg").exists())
        assertTrue(server.requestsTo("/img/ep2-1.jpg").isEmpty())
        assertTrue(server.requestsTo("/img/ep3-1.jpg").isEmpty())
    }

    // ---------------------------------------------------------------- 쿠키 허용 도메인

    @Test
    fun `쿠키는 소스가 허용한 도메인에만 보낸다`() {
        val bridge = MapCookieBridge(cookies = mapOf("127.0.0.1" to "sid=supersecret"))
        val denied = MultiEpisodeSource(server, allowedCookieDomains = setOf("other.example"))
        val deniedOutput = temp.newFolder("out-cookie-denied")
        val deniedScheduler = scheduler(
            temp.newFolder("repo-cookie-denied"),
            deniedOutput,
            sourceRegistry = multiRegistry(denied),
            engine = engine(cookieBridge = bridge)
        )
        val progress = awaitTerminal(
            deniedScheduler,
            deniedScheduler.start(
                DownloadJobSpec(
                    pageUrl = "https://multi.test/work/1",
                    title = "작품",
                    selection = EpisodeSelection.Single("1화"),
                    outputRoot = deniedOutput
                )
            )
        )
        assertEquals(DownloadJobPhase.COMPLETED, progress.phase)
        val deniedRequest = server.requestsTo("/img/ep1-1.jpg").single()
        assertNull("허용하지 않은 도메인에 쿠키를 보내면 안 돼요", deniedRequest.headers["cookie"])

        val allowed = MultiEpisodeSource(server, allowedCookieDomains = setOf("127.0.0.1"))
        val allowedOutput = temp.newFolder("out-cookie-allowed")
        val allowedScheduler = scheduler(
            temp.newFolder("repo-cookie-allowed"),
            allowedOutput,
            sourceRegistry = multiRegistry(allowed),
            engine = engine(cookieBridge = bridge)
        )
        val allowedProgress = awaitTerminal(
            allowedScheduler,
            allowedScheduler.start(
                DownloadJobSpec(
                    pageUrl = "https://multi.test/work/1",
                    title = "작품",
                    selection = EpisodeSelection.Single("1화"),
                    outputRoot = allowedOutput
                )
            )
        )
        assertEquals(DownloadJobPhase.COMPLETED, allowedProgress.phase)
        val allowedRequest = server.requestsTo("/img/ep1-1.jpg").last()
        assertEquals("sid=supersecret", allowedRequest.headers["cookie"])
    }

    // ---------------------------------------------------------------- 일시정지·이어받기

    @Test
    fun `일시정지 뒤 이어받으면 이미 받은 장은 건너뛰고 남은 장만 받는다`() {
        server.pageHtmlByPath["/comic/pause"] =
            """<html><body><img src="/img/p1.jpg"><img src="/img/p2.jpg"><img src="/img/p3.jpg"></body></html>"""
        server.imageDelayByPath["/img/p1.jpg"] = 100
        server.imageDelayByPath["/img/p2.jpg"] = 5_000
        server.imageDelayByPath["/img/p3.jpg"] = 5_000
        val outputRoot = temp.newFolder("out-pause")
        val subject = scheduler(temp.newFolder("repo-pause"), outputRoot)
        val jobId = subject.start(
            DownloadJobSpec(pageUrl = "${server.baseUrl}/comic/pause", title = "작품", outputRoot = outputRoot)
        )

        // 첫 장이 끝날 때까지 기다린다.
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            if (subject.progress(jobId)?.pages?.firstOrNull()?.status == DownloadStatus.COMPLETED) break
            Thread.sleep(20)
        }
        assertEquals(DownloadStatus.COMPLETED, subject.progress(jobId)!!.pages[0].status)

        assertTrue(subject.pause(jobId))
        val paused = awaitTerminal(subject, jobId)
        assertEquals(DownloadJobPhase.PAUSED, paused.phase)
        assertTrue(filesUnder(outputRoot).none { it.name.endsWith(".download") })

        server.imageDelayByPath.clear()
        assertTrue(subject.resume(jobId))
        val resumed = awaitTerminal(subject, jobId)

        assertEquals(DownloadJobPhase.COMPLETED, resumed.phase)
        assertEquals(3, resumed.completedPages)
        assertEquals(2, resumed.successCount)
        assertEquals(1, resumed.skippedCount)
        assertTrue(File(outputRoot, "작품/001화/001.jpg").isFile)
        assertTrue(File(outputRoot, "작품/001화/002.jpg").isFile)
        assertTrue(File(outputRoot, "작품/001화/003.jpg").isFile)
        assertEquals(1, server.requestsTo("/img/p1.jpg").size)
    }
}
