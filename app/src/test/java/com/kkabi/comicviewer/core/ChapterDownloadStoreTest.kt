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
import java.net.URI
import java.util.concurrent.TimeUnit

/**
 * 오프라인 회차 저장·열기·삭제 검증.
 *
 * 가짜 만화 사이트([LocalHttpServer])를 띄워 실제 HTTP로 이미지를 받는다.
 * 저장 폴더는 [TemporaryFolder]를 쓰므로 앱도 안드로이드 기기 없이 JVM에서 그대로 돈다.
 */
class ChapterDownloadStoreTest {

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
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun store(root: File): ChapterDownloadStore = ChapterDownloadStore(root, client())

    private fun chapter(pageCount: Int = 3, title: String = "1화"): ComicChapter = ComicChapter(
        title = title,
        url = "${server.baseUrl}/comic/1",
        prevUrl = "${server.baseUrl}/comic/0",
        nextUrl = "${server.baseUrl}/comic/2",
        images = (1..pageCount).map { index ->
            ComicImage("${server.baseUrl}/img/$index.jpg", "${server.baseUrl}/comic/1")
        }
    )

    /** 다운로드가 끝날 때까지(성공이든 실패든) 기다린다. */
    private fun awaitFinished(
        store: ChapterDownloadStore,
        url: String,
        timeoutMs: Long = 15_000
    ): DownloadState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = store.states.value[url]
            if (state is DownloadState.Completed || state is DownloadState.Failed) return state
            Thread.sleep(20)
        }
        throw AssertionError("시간 안에 끝나지 않았어요: ${store.states.value[url]}")
    }

    private fun awaitState(store: ChapterDownloadStore, url: String, timeoutMs: Long = 10_000, check: (DownloadState?) -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (check(store.states.value[url])) return
            Thread.sleep(10)
        }
        throw AssertionError("기다리던 상태가 되지 않았어요: ${store.states.value[url]}")
    }

    @Test
    fun `저장본은 제목·이전다음 화·이미지를 그대로 돌려준다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val title = "1화 \"따옴표\" 와 줄바꿈\n둘째 줄"
        val chapter = chapter(title = title)

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)
        assertTrue("완료 상태여야 해요: $state", state is DownloadState.Completed)

        // 서버가 돌려주는 이미지 한 장은 256바이트(JPEG 매직바이트 + 경로 표식)다.
        val expectedBytes = 3L * 256L
        assertEquals(expectedBytes, (state as DownloadState.Completed).totalBytes)
        assertTrue(store.isDownloaded(chapter.url))

        val loaded = store.loadDownloadedChapter(chapter.url)
        assertNotNull("저장본을 열 수 있어야 해요", loaded)
        loaded!!
        assertEquals(title, loaded.title)
        assertEquals(chapter.url, loaded.url)
        assertEquals(chapter.prevUrl, loaded.prevUrl)
        assertEquals(chapter.nextUrl, loaded.nextUrl)
        assertEquals(3, loaded.pageCount)

        loaded.images.forEachIndexed { index, image ->
            assertTrue("file URI여야 해요: ${image.url}", image.url.startsWith("file:"))
            val file = File(URI(image.url))
            assertTrue("파일이 있어야 해요: ${image.url}", file.isFile)
            val saved = file.readBytes()
            assertTrue("JPEG로 저장돼야 해요", saved.size >= 3 && saved[0] == 0xFF.toByte() && saved[1] == 0xD8.toByte())
            assertTrue(
                "이미지 내용이 남아야 해요: ${String(saved)}",
                String(saved, Charsets.ISO_8859_1).contains("image:/img/${index + 1}.jpg")
            )
            assertEquals(chapter.url, image.referer)
        }

        // 요청마다 Referer와 UA가 실제로 나갔는지 확인한다.
        val imageRequests = synchronized(server.requests) { server.requests.filter { it.path.startsWith("/img/") } }
        assertEquals(3, imageRequests.size)
        for (request in imageRequests) {
            assertEquals(chapter.url, request.referer)
            assertEquals(ComicExtractor.UA, request.userAgent)
        }

        val summary = store.downloadedList.value.single()
        assertEquals(chapter.url, summary.url)
        assertEquals(title, summary.title)
        assertEquals(3, summary.pageCount)
        assertEquals(expectedBytes, summary.totalBytes)
        assertTrue(summary.savedAtMillis > 0L)
    }

    @Test
    fun `앱을 다시 켠 것처럼 새로 만들어도 저장본이 남아 있다`() {
        val root = temp.newFolder("store")
        val first = store(root)
        val chapter = chapter()
        first.downloadChapter(chapter)
        awaitFinished(first, chapter.url)

        val second = store(root)
        assertTrue(second.isDownloaded(chapter.url))
        assertEquals(listOf(chapter.url), second.downloadedList.value.map { it.url })
        assertTrue(second.states.value[chapter.url] is DownloadState.Completed)
        assertNotNull(second.loadDownloadedChapter(chapter.url))
    }

    @Test
    fun `이미지 요청이 두 번 실패해도 다시 시도해 끝까지 받는다`() {
        server.imageFailures.set(2)
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter(pageCount = 1)

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("완료 상태여야 해요: $state", state is DownloadState.Completed)
        // 처음 1번 + 재시도 2번 = 3번 요청
        assertEquals(3, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `이미지를 받지 못하면 실패로 끝나고 반쯤 받은 파일을 남기지 않는다`() {
        server.denyImages = true
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter()

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("실패 상태여야 해요: $state", state is DownloadState.Failed)
        assertTrue((state as DownloadState.Failed).message.isNotBlank())
        assertFalse(store.isDownloaded(chapter.url))
        assertTrue(store.downloadedList.value.isEmpty())
        assertTrue("저장 폴더가 비어 있어야 해요: ${root.list().orEmpty().toList()}", root.listFiles().orEmpty().isEmpty())
        // 403은 다시 시도해도 달라지지 않으므로 장마다 최대 한 번만 요청한다.
        // (이미지를 동시에 받으므로 첫 실패가 나면 다른 장은 요청 전에 취소될 수 있다.)
        val requested = listOf("/img/1.jpg", "/img/2.jpg", "/img/3.jpg").sumOf { server.requestsTo(it).size }
        assertTrue("적어도 한 장은 요청해야 해요", requested >= 1)
        for (path in listOf("/img/1.jpg", "/img/2.jpg", "/img/3.jpg")) {
            assertTrue("403을 재시도하면 안 돼요: $path=${server.requestsTo(path).size}", server.requestsTo(path).size <= 1)
        }
    }

    @Test
    fun `받는 중에 취소하면 저장되지 않는다`() {
        server.imageDelayMs = 150L
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter(pageCount = 8)

        store.downloadChapter(chapter)
        awaitState(store, chapter.url) { it is DownloadState.Downloading && it.completed >= 1 }

        store.cancelDownload(chapter.url)
        awaitState(store, chapter.url) { it == null || it is DownloadState.Idle }

        // 진행 중이던 요청이 끝난 뒤에도 저장본이 남지 않아야 한다.
        Thread.sleep(500)
        assertFalse(store.isDownloaded(chapter.url))
        assertTrue(store.downloadedList.value.isEmpty())
        assertTrue("저장 폴더가 비어 있어야 해요: ${root.list().orEmpty().toList()}", root.listFiles().orEmpty().isEmpty())
        assertTrue(store.states.value[chapter.url] == null || store.states.value[chapter.url] is DownloadState.Idle)
    }

    @Test
    fun `같은 화를 두 번 눌러도 한 번만 받는다`() {
        server.imageDelayMs = 100L
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter(pageCount = 2)

        store.downloadChapter(chapter)
        store.downloadChapter(chapter)
        awaitFinished(store, chapter.url)

        // 이미지 한 장당 요청은 정확히 1번이어야 한다.
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
        assertEquals(1, server.requestsTo("/img/2.jpg").size)
    }

    @Test
    fun `지우면 파일과 목록에서 같이 사라진다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter()
        store.downloadChapter(chapter)
        awaitFinished(store, chapter.url)
        assertTrue(store.isDownloaded(chapter.url))

        store.deleteChapter(chapter.url)

        assertFalse(store.isDownloaded(chapter.url))
        assertTrue(store.downloadedList.value.isEmpty())
        assertTrue(root.listFiles().orEmpty().isEmpty())
        assertNull(store.states.value[chapter.url])
    }

    // ---------------------------------------------------------------- 취소·재저장 경합

    /** 화 주소 해시(저장 폴더 이름)의 앞 16자. 코어와 같은 방식으로 계산한다. */
    private fun hashPrefix(url: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(url.trim().toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (byte in digest) hex.append("%02x".format(byte.toInt() and 0xFF))
        return hex.substring(0, 16)
    }

    @Test
    fun `저장을 취소한 직후 다시 저장해도 첫 재시도가 성공한다`() {
        server.imageDelayMs = 200L
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter(pageCount = 3)

        store.downloadChapter(chapter)
        awaitState(store, chapter.url) { it is DownloadState.Downloading }
        // 이미지는 동시에 받으므로 "1장 완료"를 기다리면 늦다. 요청이 진행 중일 때 취소한다.
        Thread.sleep(120)

        // 취소된 옛 작업은 아직 이미지를 받는 중이다(취소는 협조적이라 요청이 끝나야 멈춘다).
        store.cancelDownload(chapter.url)
        // 그 사이 같은 화를 다시 저장한다. 새 작업은 느리게(장당 700ms) 받아,
        // 옛 작업의 정리가 새 작업 도중에 일어나게 만든다.
        server.imageDelayMs = 700L
        store.downloadChapter(chapter)

        val state = awaitFinished(store, chapter.url, timeoutMs = 20_000)
        assertTrue("첫 재시도가 성공해야 해요: $state", state is DownloadState.Completed)
        assertTrue(store.isDownloaded(chapter.url))
        val loaded = store.loadDownloadedChapter(chapter.url)
        assertNotNull("저장본을 열 수 있어야 해요", loaded)
        assertEquals(3, loaded!!.pageCount)

        // 옛 작업의 정리가 끝날 시간을 준 뒤에도 저장본은 그대로여야 한다.
        Thread.sleep(900)
        assertTrue(store.isDownloaded(chapter.url))
        assertEquals(listOf(chapter.url), store.downloadedList.value.map { it.url })
        assertTrue(
            "임시 폴더가 남으면 안 돼요: ${root.list().orEmpty().toList()}",
            root.listFiles().orEmpty().none { it.name.contains(".part") }
        )
    }

    @Test
    fun `받다 만 임시 폴더가 남아 있으면 다음 저장 때 치운다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter(pageCount = 2)

        // 예전에 취소된 작업이 남긴 것처럼 `.part-...` 폴더를 만들어 둔다.
        val orphan = File(root, hashPrefix(chapter.url) + ".part-0000dead")
        assertTrue("임시 폴더를 만들어야 해요", orphan.mkdirs())
        File(orphan, "001.jpg").writeText("junk")
        assertTrue(store.downloadedList.value.isEmpty())

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("완료 상태여야 해요: $state", state is DownloadState.Completed)
        assertFalse("고아 임시 폴더가 남으면 안 돼요: ${orphan.absolutePath}", orphan.exists())
        val loaded = store.loadDownloadedChapter(chapter.url)
        assertNotNull(loaded)
        assertEquals(2, loaded!!.pageCount)
        assertEquals(2, store.downloadedList.value.single().pageCount)
        assertTrue(
            "정상 저장본만 남아야 해요: ${root.list().orEmpty().toList()}",
            root.listFiles().orEmpty().none { it.name.contains(".part") }
        )
    }

    // ---------------------------------------------------------------- 리포지토리

    @Test
    fun `저장본이 있으면 네트워크를 타지 않고 바로 연다`() = runBlocking {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter(pageCount = 2)
        store.downloadChapter(chapter)
        awaitFinished(store, chapter.url)

        val repository = ComicRepository(extractor = ComicExtractor(client()), downloadStore = store)
        val pageRequestsBefore = synchronized(server.requests) { server.requests.count { it.path == "/comic/1" } }

        val result = repository.loadChapter(chapter.url)

        assertTrue("성공해야 해요: ${result.exceptionOrNull()}", result.isSuccess)
        val loaded = result.getOrThrow()
        assertEquals(2, loaded.pageCount)
        assertTrue("저장본 이미지여야 해요", loaded.images.all { it.url.startsWith("file:") })
        assertEquals(pageRequestsBefore, synchronized(server.requests) { server.requests.count { it.path == "/comic/1" } })
    }

    @Test
    fun `forceNetwork면 저장본을 건너뛰고 네트워크에서 새로 읽는다`() = runBlocking {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter(pageCount = 2)
        store.downloadChapter(chapter)
        awaitFinished(store, chapter.url)

        val repository = ComicRepository(extractor = ComicExtractor(client()), downloadStore = store)
        val result = repository.loadChapter(chapter.url, forceNetwork = true)

        assertTrue("성공해야 해요: ${result.exceptionOrNull()}", result.isSuccess)
        val fresh = result.getOrThrow()
        assertEquals("1화 원본", fresh.title)
        assertEquals(2, fresh.pageCount)
        assertTrue("네트워크 이미지여야 해요", fresh.images.all { it.url.startsWith("http") })
        assertEquals(1, synchronized(server.requests) { server.requests.count { it.path == "/comic/1" } })
    }

    @Test
    fun `저장본이 없으면 예전처럼 네트워크에서 읽는다`() = runBlocking {
        val root = temp.newFolder("store")
        val store = store(root)
        val repository = ComicRepository(extractor = ComicExtractor(client()), downloadStore = store)

        val result = repository.loadChapter("${server.baseUrl}/comic/9")

        assertTrue("성공해야 해요: ${result.exceptionOrNull()}", result.isSuccess)
        assertTrue(result.getOrThrow().images.all { it.url.startsWith("http") })
    }

    // ---------------------------------------------------------------- 이미지 진행 알림

    @Test
    fun `이미지 진행 콜백은 한 장마다 받은 장수와 전체 장수를 알려 준다`() = runBlocking {
        val store = store(temp.newFolder("store"))
        val chapter = chapter(pageCount = 3)
        val seen = ArrayList<Pair<Int, Int>>()

        val saved = store.downloadChapterAndWait(chapter) { done, total ->
            synchronized(seen) { seen.add(done to total) }
        }

        assertTrue(saved)
        // 이미지는 동시에 받으므로 완료 알림의 순서는 정해져 있지 않다. 값은 1..3이 한 번씩.
        assertEquals(listOf(1 to 3, 2 to 3, 3 to 3), synchronized(seen) { seen.toList() }.sortedBy { it.first })
    }

    @Test
    fun `이미지 진행 콜백은 실패하는 화에서도 받은 만큼만 알리고 끝난다`() = runBlocking {
        val store = store(temp.newFolder("store"))
        // 두 번째 이미지가 404라서 1장 받고 실패한다.
        val broken = chapter(pageCount = 3).copy(
            images = listOf(
                ComicImage("${server.baseUrl}/img/1.jpg", "${server.baseUrl}/comic/1"),
                ComicImage("${server.baseUrl}/missing", "${server.baseUrl}/comic/1"),
                ComicImage("${server.baseUrl}/img/3.jpg", "${server.baseUrl}/comic/1")
            )
        )
        val seen = ArrayList<Int>()

        val saved = store.downloadChapterAndWait(broken) { done, _ ->
            synchronized(seen) { seen.add(done) }
        }

        assertFalse(saved)
        assertEquals("실패한 화는 저장되지 않아요", false, store.isDownloaded(broken.url))
        // 받은 장만큼만 알린다(실패한 2번째 장은 세지 않는다). 동시 저장이라 성공 장수는 1~2장이다.
        val reported = synchronized(seen) { seen.toList() }
        // 404가 먼저 나면 다른 장도 같이 취소되어 받은 장이 없을 수 있다. 중요한 것은
        // "실패한 장을 세지 않고, 받은 만큼만 1부터 차례로" 알린다는 점이다.
        assertEquals((1..reported.size).toList(), reported.sorted())
        assertTrue("받은 장수는 성공한 장수(2장)를 넘지 않아야 해요: $reported", reported.size <= 2)
    }
}
