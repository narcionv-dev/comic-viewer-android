package com.kkabi.comicviewer.core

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
 * 저장 회차 열람 후 자동 정리([ReadPurgeController]) 검증.
 *
 * 가짜 만화 사이트([LocalHttpServer])로 실제 저장본을 만들고, 저장 폴더는 [TemporaryFolder]를 쓴다.
 * 스위치 저장은 [MemoryBooleanPrefs]로 대신해 안드로이드 SharedPreferences 없이 JVM에서 돈다.
 */
class ReadPurgeControllerTest {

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

    private fun chapter(url: String, title: String, pageCount: Int = 2): ComicChapter = ComicChapter(
        title = title,
        url = "${server.baseUrl}$url",
        prevUrl = null,
        nextUrl = null,
        images = (1..pageCount).map { index ->
            ComicImage("${server.baseUrl}/img/$index.jpg", "${server.baseUrl}$url")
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

    /** 받아 둔 화 하나를 만들어 둔다. */
    private fun save(store: ChapterDownloadStore, chapter: ComicChapter) {
        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)
        assertTrue("저장에 성공해야 해요: $state", state is DownloadState.Completed)
        assertTrue(store.isDownloaded(chapter.url))
    }

    // ---------------------------------------------------------------- 기본값·저장

    @Test
    fun `자동 삭제는 기본으로 켜져 있고 끈 값은 저장돼 다시 만들어도 유지된다`() {
        val prefs = MemoryBooleanPrefs()
        val root = temp.newFolder("store")
        val first = ReadPurgeController(store(root), prefs)
        assertTrue("기본값은 켜짐이어야 해요", first.autoDeleteEnabled)

        first.autoDeleteEnabled = false
        assertEquals(false, prefs.autoDelete)

        // 앱을 다시 켠 것처럼 새 컨트롤러를 만들어도 꺼진 값이 남아 있어야 한다.
        val second = ReadPurgeController(store(root), prefs)
        assertFalse(second.autoDeleteEnabled)

        // 저장 값을 지우면 다시 기본값(켜짐)으로 돌아간다.
        prefs.autoDelete = null
        assertTrue(ReadPurgeController(store(root), prefs).autoDeleteEnabled)
    }

    // ---------------------------------------------------------------- 지우는 경우

    @Test
    fun `끝까지 본 저장본은 벗어날 때 지워지고 제목을 돌려준다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter("/comic/1", "1화 끝까지 봄")
        save(store, chapter)

        val purge = ReadPurgeController(store, MemoryBooleanPrefs())
        purge.noteViewed(chapter.url)

        val purgedTitle = purge.onLeaveChapter(chapter.url)

        assertEquals("1화 끝까지 봄", purgedTitle)
        assertFalse("저장본이 지워져야 해요", store.isDownloaded(chapter.url))
        assertTrue("보관함 목록에서도 사라져야 해요", store.downloadedList.value.isEmpty())
        assertTrue("저장 폴더가 비어야 해요: ${root.list().orEmpty().toList()}", root.listFiles().orEmpty().isEmpty())
        assertFalse("읽음 표시도 정리돼야 해요", purge.isViewed(chapter.url))
        // 같은 화를 다시 벗어나도 지울 것이 없다.
        assertNull(purge.onLeaveChapter(chapter.url))
    }

    // ---------------------------------------------------------------- 지우지 않는 경우

    @Test
    fun `자동 삭제를 끄면 아무 것도 지우지 않는다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter("/comic/1", "1화")
        save(store, chapter)

        val purge = ReadPurgeController(store, MemoryBooleanPrefs(initial = false))
        purge.noteViewed(chapter.url)

        assertNull(purge.onLeaveChapter(chapter.url))
        assertTrue("저장본이 남아야 해요", store.isDownloaded(chapter.url))
        assertEquals(listOf(chapter.url), store.downloadedList.value.map { it.url })
        assertTrue(purge.purgePending().isEmpty())
        assertNotNull(store.loadDownloadedChapter(chapter.url))

        // 끄는 순간 모아 둔 읽음 표시도 버린다(나중에 다시 켜도 지난 화가 사라지지 않게).
        val again = ReadPurgeController(store, MemoryBooleanPrefs())
        again.noteViewed(chapter.url)
        again.autoDeleteEnabled = false
        assertTrue(again.viewedChapters.isEmpty())
        assertNull(again.onLeaveChapter(chapter.url))
        assertTrue(store.isDownloaded(chapter.url))
    }

    @Test
    fun `끝까지 보지 않은 화는 벗어나도 남는다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter("/comic/1", "1화")
        save(store, chapter)

        val purge = ReadPurgeController(store, MemoryBooleanPrefs())

        // noteViewed 없이(중간에 닫거나 넘긴 화) 벗어난다.
        assertNull(purge.onLeaveChapter(chapter.url))
        assertTrue("끝까지 안 본 화는 보존해야 해요", store.isDownloaded(chapter.url))
        assertEquals(listOf(chapter.url), store.downloadedList.value.map { it.url })
    }

    @Test
    fun `보호 대상으로 지정된 화는 지우지 않는다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter("/comic/1", "즐겨찾기한 화")
        save(store, chapter)

        val purge = ReadPurgeController(store, MemoryBooleanPrefs(), isProtected = { url -> url == chapter.url })
        purge.noteViewed(chapter.url)

        assertNull(purge.onLeaveChapter(chapter.url))
        assertTrue("보호한 화는 남아야 해요", store.isDownloaded(chapter.url))
        assertTrue(purge.purgePending().isEmpty())
        assertNotNull(store.loadDownloadedChapter(chapter.url))
    }

    @Test
    fun `저장본이 아닌 화는 아무 것도 하지 않는다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val purge = ReadPurgeController(store, MemoryBooleanPrefs())
        val url = "${server.baseUrl}/comic/7"

        purge.noteViewed(url)

        assertNull(purge.onLeaveChapter(url))
        assertFalse(store.isDownloaded(url))
        assertTrue(store.downloadedList.value.isEmpty())
        assertTrue("저장 폴더를 만들지 않아야 해요: ${root.list().orEmpty().toList()}", root.listFiles().orEmpty().isEmpty())
        assertTrue(purge.purgePending().isEmpty())
        assertFalse("지울 것이 없으면 표시도 남기지 않아요", purge.isViewed(url))
    }

    @Test
    fun `받는 중인 화는 지우지 않고 미뤘다가 저장이 끝난 뒤 정리한다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter("/comic/1", "다시 받는 중인 화", pageCount = 3)
        save(store, chapter)

        // 같은 화를 다시 받기 시작한다(받는 동안에도 옛 저장본은 그대로 있다).
        server.imageDelayMs = 250L
        store.downloadChapter(chapter)
        assertTrue(
            "받는 중이어야 해요: ${store.states.value[chapter.url]}",
            store.states.value[chapter.url] is DownloadState.Downloading
        )
        assertTrue("받는 동안에도 옛 저장본은 남아 있어요", store.isDownloaded(chapter.url))

        val purge = ReadPurgeController(store, MemoryBooleanPrefs())
        purge.noteViewed(chapter.url)

        assertNull("받는 중에는 지우지 않아요", purge.onLeaveChapter(chapter.url))
        assertTrue(store.isDownloaded(chapter.url))
        assertTrue("지금은 지울 수 없어 표시를 남겨 둬요", purge.isViewed(chapter.url))

        // 저장이 끝난 뒤 다음 기회에 정리한다.
        val state = awaitFinished(store, chapter.url)
        assertTrue("완료 상태여야 해요: $state", state is DownloadState.Completed)
        assertEquals(listOf("다시 받는 중인 화"), purge.purgePending())
        assertFalse(store.isDownloaded(chapter.url))
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    // ---------------------------------------------------------------- 여러 화

    @Test
    fun `벗어난 화만 지우고 아직 보고 있는 화는 홈 정리에서도 건드리지 않는다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val first = chapter("/comic/1", "1화")
        val second = chapter("/comic/2", "2화")
        save(store, first)
        save(store, second)

        val purge = ReadPurgeController(store, MemoryBooleanPrefs())
        purge.noteViewed(first.url)
        purge.noteViewed(second.url)

        // 1화에서 2화로 넘어간다. 1화만 지워지고 2화는 아직 보고 있는 중이라 남는다.
        assertEquals("1화", purge.onLeaveChapter(first.url))
        assertFalse(store.isDownloaded(first.url))
        assertTrue("보고 있는 2화는 남아야 해요", store.isDownloaded(second.url))

        // 끝까지 본 2화라도 아직 화면에 떠 있으면 홈 정리가 지우지 않는다.
        assertTrue(purge.purgePending().isEmpty())
        assertTrue(store.isDownloaded(second.url))

        // 2화를 벗어날 때 지운다.
        assertEquals("2화", purge.onLeaveChapter(second.url))
        assertTrue(store.downloadedList.value.isEmpty())
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `읽음 표시를 비우면 그 뒤로는 지우지 않는다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val chapter = chapter("/comic/1", "1화")
        save(store, chapter)

        val purge = ReadPurgeController(store, MemoryBooleanPrefs())
        purge.noteViewed(chapter.url)
        purge.clearViewed()

        assertTrue(purge.viewedChapters.isEmpty())
        assertNull(purge.onLeaveChapter(chapter.url))
        assertTrue(store.isDownloaded(chapter.url))
    }

    @Test
    fun `읽음 표시는 저장본이 아니어도 기록되고 정리 대상에서 빠지면 버려진다`() {
        val root = temp.newFolder("store")
        val store = store(root)
        val purge = ReadPurgeController(store, MemoryBooleanPrefs())
        val saved = chapter("/comic/1", "1화")
        save(store, saved)

        purge.noteViewed(saved.url)
        assertTrue(purge.isViewed(saved.url))
        assertEquals(setOf(saved.url), purge.viewedChapters)

        assertEquals("1화", purge.onLeaveChapter(saved.url))
        assertTrue(purge.viewedChapters.isEmpty())
    }
}
