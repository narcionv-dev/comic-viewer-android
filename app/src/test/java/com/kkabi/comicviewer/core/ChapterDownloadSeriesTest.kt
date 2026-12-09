package com.kkabi.comicviewer.core

import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 저장본의 작품 정보(seriesTitle·seriesKey)와 예전 저장본(형식 1) 마이그레이션 검증.
 *
 * 실제 HTTP로 화를 저장한 뒤 meta.json을 예전 형식(작품 정보 없음)으로 바꿔 다시 읽어,
 * 필드가 없어도 작품별 폴더로 깔끔히 묶이는지 확인한다.
 */
class ChapterDownloadSeriesTest {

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

    private fun root(): File = temp.newFolder()

    private fun chapter(
        title: String = "원피스 12화",
        url: String = "${server.baseUrl}/comic/12",
        seriesTitle: String? = "원피스",
        seriesKey: String? = "site.com/comic"
    ) = ComicChapter(
        title = title,
        url = url,
        seriesTitle = seriesTitle,
        seriesKey = seriesKey,
        images = (1..2).map { ComicImage("${server.baseUrl}/img/$it.jpg", url) }
    )

    private fun store(root: File): ChapterDownloadStore = ChapterDownloadStore(root, client())

    @Test
    fun `저장한 화에 작품 정보가 함께 남는다`() {
        val dir = root()
        val store = store(dir)
        val comic = chapter()

        assertTrue(runBlocking { store.downloadChapterAndWait(comic) })

        val summary = store.downloadedList.value.single()
        assertEquals("원피스", summary.seriesTitle)
        assertEquals("site.com/comic", summary.seriesKey)
        assertEquals(SeriesRef("site.com/comic", "원피스"), summary.series())

        val loaded = store.loadDownloadedChapter(comic.url)
        assertNotNull(loaded)
        assertEquals("원피스", loaded!!.seriesTitle)
        assertEquals("site.com/comic", loaded.seriesKey)
    }

    @Test
    fun `작품 정보 없이 저장해도 제목과 주소로 채워 둔다`() {
        val dir = root()
        val store = store(dir)
        val comic = chapter(seriesTitle = null, seriesKey = null)

        assertTrue(runBlocking { store.downloadChapterAndWait(comic) })

        val summary = store.downloadedList.value.single()
        assertEquals("원피스", summary.seriesTitle)
        assertEquals("${java.net.URI(server.baseUrl).host}/comic", summary.seriesKey)
    }

    @Test
    fun `예전 저장본(형식 1)은 작품 정보가 없어도 안전하게 읽고 짐작한다`() {
        val dir = root()
        val comic = chapter()
        // 새 형식으로 저장한 뒤, 형식 1(작품 정보 없음)로 되돌린다.
        assertTrue(runBlocking { store(dir).downloadChapterAndWait(comic) })
        val meta = findMetaFile(dir)
        val legacy = meta.readText(Charsets.UTF_8)
            .lines()
            .filterNot { it.contains("\"seriesTitle\"") || it.contains("\"seriesKey\"") }
            .joinToString("\n")
            .replace("\"version\": 2", "\"version\": 1")
        meta.writeText(legacy, Charsets.UTF_8)

        // 앱을 다시 켠 것처럼 새 저장소로 읽는다.
        val reopened = store(dir)

        val summary = reopened.downloadedList.value.single()
        assertEquals("원피스 12화", summary.title)
        assertEquals("원피스", summary.seriesTitle)
        assertEquals("${java.net.URI(server.baseUrl).host}/comic", summary.seriesKey)

        val loaded = reopened.loadDownloadedChapter(comic.url)
        assertNotNull(loaded)
        assertEquals("원피스", loaded!!.seriesTitle)
    }

    @Test
    fun `형식이 깨진 meta 파일은 목록에서 조용히 빠진다`() {
        val dir = root()
        val comic = chapter()
        assertTrue(runBlocking { store(dir).downloadChapterAndWait(comic) })
        findMetaFile(dir).writeText("{ 이건 JSON이 아니에요", Charsets.UTF_8)

        val reopened = store(dir)

        assertTrue(reopened.downloadedList.value.isEmpty())
        // 파일이 깨져도 저장 여부 판단(meta.json 존재)은 그대로 동작한다.
        assertTrue(reopened.isDownloaded(comic.url))
    }

    @Test
    fun `작품 폴더 삭제는 여러 화를 한 번에 지운다`() {
        val dir = root()
        val store = store(dir)
        val first = chapter(title = "원피스 12화", url = "${server.baseUrl}/comic/12")
        val second = chapter(title = "원피스 13화", url = "${server.baseUrl}/comic/13")
        assertTrue(runBlocking { store.downloadChapterAndWait(first) })
        assertTrue(runBlocking { store.downloadChapterAndWait(second) })
        assertEquals(2, store.downloadedList.value.size)

        store.deleteChapters(listOf(first.url, second.url))

        assertTrue(store.downloadedList.value.isEmpty())
        assertTrue(!store.isDownloaded(first.url) && !store.isDownloaded(second.url))
    }

    private fun findMetaFile(root: File): File {
        val dir = root.listFiles().orEmpty().first { it.isDirectory }
        return File(dir, ChapterDownloadStore.META_NAME)
    }
}
