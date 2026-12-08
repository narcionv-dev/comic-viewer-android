package com.kkabi.comicviewer.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * [NextChapterPreloader]의 캐시 비우기 검증.
 *
 * 앱의 Coil 이미지 로더 대신 [FakePreloadImageLoader]를 끼워, 안드로이드 기기 없이 JVM에서
 * "부른 스레드를 붙잡지 않는지", "진행 중인 프리로드가 멈춘 뒤에 지우는지",
 * "오프라인 저장본은 건드리지 않는지"를 본다.
 */
class NextChapterPreloaderTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: LocalHttpServer
    private lateinit var scope: CoroutineScope

    @Before
    fun setUp() {
        server = LocalHttpServer()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }

    @After
    fun tearDown() {
        scope.cancel()
        server.close()
    }

    private fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    private fun chapter(pageCount: Int = 2): ComicChapter = ComicChapter(
        title = "1화",
        url = "${server.baseUrl}/comic/1",
        prevUrl = null,
        nextUrl = "${server.baseUrl}/comic/2",
        images = (1..pageCount).map { index ->
            ComicImage("${server.baseUrl}/img/$index.jpg", "${server.baseUrl}/comic/1")
        }
    )

    private fun awaitDownloaded(store: ChapterDownloadStore, url: String, timeoutMs: Long = 15_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (store.isDownloaded(url)) return
            Thread.sleep(20)
        }
        throw AssertionError("시간 안에 저장되지 않았어요: ${store.states.value[url]}")
    }

    @Test
    fun `캐시 비우기는 바로 돌아오고 저장본은 건드리지 않는다`() {
        val root = temp.newFolder("store")
        val store = ChapterDownloadStore(root, client())
        val chapter = chapter(pageCount = 2)
        store.downloadChapter(chapter)
        awaitDownloaded(store, chapter.url)

        val loader = FakePreloadImageLoader()
        val preloader = NextChapterPreloader(
            ComicRepository(ComicExtractor(client()), store),
            loader,
            scope
        )

        val startedAt = System.nanoTime()
        preloader.clearTempCache()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000

        // 디스크 캐시 지우기는 블로킹이라, 부른 스레드에서 하면 여기서 멈춰 버린다.
        assertTrue("clearTempCache는 부른 스레드를 붙잡으면 안 돼요(${elapsedMs}ms)", elapsedMs < 500)
        assertTrue("IO 스레드에서 비우기가 시작돼야 해요", loader.clearStarted.await(5, TimeUnit.SECONDS))
        assertNotEquals(
            "부른 스레드가 아니라 다른(IO) 스레드에서 지워야 해요",
            Thread.currentThread().name,
            loader.clearThread
        )
        loader.releaseClear.countDown()
        assertTrue("비우기가 끝나야 해요", loader.clearFinished.await(5, TimeUnit.SECONDS))

        // 저장해 둔 오프라인 회차는 그대로다.
        assertTrue(store.isDownloaded(chapter.url))
        val loaded = store.loadDownloadedChapter(chapter.url)
        assertNotNull("저장본을 열 수 있어야 해요", loaded)
        assertEquals(2, loaded!!.pageCount)
        assertEquals(listOf(chapter.url), store.downloadedList.value.map { it.url })
        assertTrue("저장본 폴더가 남아 있어야 해요", root.listFiles().orEmpty().any { File(it, ChapterDownloadStore.META_NAME).isFile })
        assertTrue("미리 받은 화 기록은 비워야 해요", preloader.prefetchedChapters.isEmpty())
    }

    @Test
    fun `진행 중인 프리로드가 멈춘 뒤에 캐시를 비운다`() {
        val loader = FakePreloadImageLoader()
        loader.blockLoads = true
        val preloader = NextChapterPreloader(ComicRepository(ComicExtractor(client())), loader, scope)

        preloader.prefetch("${server.baseUrl}/comic/2")
        assertTrue("프리로드가 시작돼야 해요", loader.loadStarted.await(10, TimeUnit.SECONDS))

        preloader.clearTempCache()

        // 취소한 프리로드가 아직 이미지를 쓰고 있으므로 비우기가 먼저 시작되면 안 된다.
        assertFalse(
            "프리로드가 멈추기 전에 캐시를 지우면 안 돼요",
            loader.clearStarted.await(400, TimeUnit.MILLISECONDS)
        )
        loader.releaseLoad.countDown()
        assertTrue("프리로드가 멈춘 뒤에는 비워야 해요", loader.clearStarted.await(10, TimeUnit.SECONDS))
        assertEquals("비우기는 마지막에 한 번이어야 해요: ${loader.events}", "clear", loader.events.last())
        loader.releaseClear.countDown()
        assertTrue(loader.clearFinished.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun `기다리는 사이 새 프리로드가 시작되면 비우기를 건너뛴다`() {
        val loader = FakePreloadImageLoader()
        loader.blockLoads = true
        val preloader = NextChapterPreloader(ComicRepository(ComicExtractor(client())), loader, scope)

        preloader.prefetch("${server.baseUrl}/comic/2")
        assertTrue("프리로드가 시작돼야 해요", loader.loadStarted.await(10, TimeUnit.SECONDS))

        preloader.clearTempCache()
        // 비우기가 옛 작업을 기다리는 사이 새 프리로드가 시작되면, 그 작업이 방금 채운
        // 이미지를 지워 버리면 안 되므로 비우지 않는다.
        preloader.prefetch("${server.baseUrl}/comic/3")
        loader.releaseLoad.countDown()

        assertFalse(
            "새로 받은 이미지를 지우면 안 돼요",
            loader.clearStarted.await(700, TimeUnit.MILLISECONDS)
        )
        loader.releaseClear.countDown()
    }

    /** Coil 대신 쓰는 가짜 이미지 로더. 불러오기·비우기를 멈춰 두고 순서를 확인할 수 있다. */
    private class FakePreloadImageLoader : PreloadImageLoader {

        val events: MutableList<String> = Collections.synchronizedList(ArrayList())
        val loaded: MutableList<String> = Collections.synchronizedList(ArrayList())
        val loadStarted = CountDownLatch(1)
        val clearStarted = CountDownLatch(1)
        val clearFinished = CountDownLatch(1)
        val releaseLoad = CountDownLatch(1)
        val releaseClear = CountDownLatch(1)

        @Volatile
        var blockLoads = false

        @Volatile
        var clearThread: String? = null

        override suspend fun load(url: String, referer: String) {
            events.add("load")
            loaded.add(url)
            loadStarted.countDown()
            if (blockLoads) releaseLoad.await(10, TimeUnit.SECONDS)
        }

        override fun clearCaches() {
            events.add("clear")
            clearThread = Thread.currentThread().name
            clearStarted.countDown()
            releaseClear.await(10, TimeUnit.SECONDS)
            clearFinished.countDown()
        }
    }
}
