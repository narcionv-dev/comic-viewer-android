package com.kkabi.comicviewer.core.export

import com.kkabi.comicviewer.core.ChapterDownloadStore
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.LocalHttpServer
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

/**
 * 저장된 만화를 ZIP으로 내보내는 길(저장소 → ZIP) 검증.
 *
 * 실제 HTTP로 회차를 저장한 뒤 내보내므로, 저장 폴더 구조(`downloaded_chapters/…/meta.json`)와
 * 내보내기가 어긋나지 않는지 함께 본다.
 */
class ComicShareExportsTest {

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

    private fun store(): ChapterDownloadStore = ChapterDownloadStore(
        temp.newFolder("downloaded_chapters"),
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    )

    private fun chapter(title: String, path: String): ComicChapter = ComicChapter(
        title = title,
        url = "${server.baseUrl}$path",
        seriesTitle = "원피스",
        seriesKey = "site.com/comic",
        images = (1..2).map { number -> ComicImage("${server.baseUrl}/img/$path-$number.jpg", "${server.baseUrl}$path") }
    )

    private fun entries(file: File): List<String> =
        ZipFile(file).use { zip -> zip.entries().toList().map { it.name } }

    @Test
    fun `저장한 회차 하나를 ZIP으로 내보낸다`() = runBlocking {
        val store = store()
        val comic = chapter("원피스 12화", "/comic/12")
        assertTrue(store.downloadChapterAndWait(comic))

        val exporter = ComicShareExports(temp.newFolder("cache"), store)
        val result = exporter.exportChapter(comic.url)

        assertTrue("결과: $result", result is ShareExportResult.Ready)
        result as ShareExportResult.Ready
        assertEquals(ComicZipExporter.MIME_TYPE, result.mimeType)
        assertEquals("원피스 12화.zip", result.file.name)
        assertEquals(listOf("001.jpg", "002.jpg"), entries(result.file))
        assertTrue(result.file.parentFile!!.absolutePath.contains(ShareExports.DIR_NAME))
    }

    @Test
    fun `저장한 작품 전체를 회차 폴더로 묶는다`() = runBlocking {
        val store = store()
        val first = chapter("원피스 1화", "/comic/1")
        val second = chapter("원피스 2화", "/comic/2")
        assertTrue(store.downloadChapterAndWait(first))
        assertTrue(store.downloadChapterAndWait(second))

        val exporter = ComicShareExports(temp.newFolder("cache"), store)
        val result = exporter.exportSeries("원피스", listOf(first.url, second.url))

        assertTrue("결과: $result", result is ShareExportResult.Ready)
        val ready = result as ShareExportResult.Ready
        assertEquals("원피스 (2화).zip", ready.file.name)
        assertEquals(
            listOf(
                "001_원피스 1화/001.jpg",
                "001_원피스 1화/002.jpg",
                "002_원피스 2화/001.jpg",
                "002_원피스 2화/002.jpg"
            ),
            entries(ready.file)
        )
    }

    @Test
    fun `저장되지 않은 회차는 빈 결과로 알린다`() = runBlocking {
        val store = store()
        val exporter = ComicShareExports(temp.newFolder("cache"), store)

        val result = exporter.exportChapter("${server.baseUrl}/comic/404")

        assertTrue("결과: $result", result is ShareExportResult.Empty)
        assertEquals("저장된 이미지가 없어 내보낼 수 없어요.", (result as ShareExportResult.Empty).message)
    }

    @Test
    fun `저장본이 하나도 없으면 작품 내보내기도 빈 결과다`() = runBlocking {
        val exporter = ComicShareExports(temp.newFolder("cache"), store())

        val result = exporter.exportSeries("원피스", listOf("${server.baseUrl}/comic/1"))

        assertTrue("결과: $result", result is ShareExportResult.Empty)
    }
}
