package com.kkabi.comicviewer.core.export

import com.kkabi.comicviewer.core.NovelChapter
import com.kkabi.comicviewer.core.NovelStore
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

/**
 * 저장된 소설을 TXT·EPUB으로 내보내는 길(저장소 → 파일) 검증.
 *
 * 회차 순서·본문이 그대로인지, 작품 전체와 회차 하나가 각각 알맞은 파일 이름을 갖는지 본다.
 */
class NovelShareExportsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun store(): NovelStore = NovelStore(temp.newFolder("novels"))

    private fun chapter(number: Int, title: String = "이야기 ${number}화"): NovelChapter = NovelChapter(
        title = title,
        url = "https://novelpia.com/novel/1234/$number",
        prevUrl = if (number > 1) "https://novelpia.com/novel/1234/${number - 1}" else null,
        nextUrl = "https://novelpia.com/novel/1234/${number + 1}",
        seriesTitle = "검은 바다",
        paragraphs = listOf("${number}화 첫 문단입니다.", "${number}화 둘째 문단입니다.")
    )

    private fun savedStore(vararg chapters: NovelChapter): NovelStore = store().also { store ->
        runBlocking { chapters.forEach { store.saveChapter(it) } }
    }

    private fun key(store: NovelStore): String = store.library.value.single().key

    private fun textOf(file: File): String = file.readText(Charsets.UTF_8)

    @Test
    fun `작품 전체를 TXT로 만들면 회차 순서대로 들어 있다`() = runBlocking {
        val store = savedStore(chapter(2), chapter(1))    // 저장 순서와 회차 순서를 섞어 둔다
        val exporter = NovelShareExports(temp.newFolder("cache"), store)

        val result = exporter.export(key(store), "검은 바다", null, NovelShareFormat.TXT)

        assertTrue("결과: $result", result is ShareExportResult.Ready)
        result as ShareExportResult.Ready
        assertEquals("text/plain", result.mimeType)
        assertEquals("검은 바다 (2화).txt", result.file.name)

        val text = textOf(result.file)
        assertTrue("줄바꿈은 CRLF: $text", text.contains("\r\n"))
        assertFalse("LF만 있는 줄이 있으면 안 돼요", Regex("(?<!\r)\n").containsMatchIn(text))
        val firstAt = text.indexOf("--- 이야기 1화 ---")
        val secondAt = text.indexOf("--- 이야기 2화 ---")
        assertTrue("1화가 먼저 와야 해요", firstAt >= 0 && secondAt > firstAt)
        assertTrue(text.startsWith("검은 바다"))
        assertTrue(text.contains("1화 첫 문단입니다.\r\n\r\n1화 둘째 문단입니다."))
    }

    @Test
    fun `회차 하나를 고르면 그 화만 파일 이름도 그 화 제목으로 만든다`() = runBlocking {
        val store = savedStore(chapter(1), chapter(2))
        val exporter = NovelShareExports(temp.newFolder("cache"), store)
        val only = chapter(2)

        val result = exporter.export(key(store), "검은 바다", setOf(only.url), NovelShareFormat.TXT)

        assertTrue("결과: $result", result is ShareExportResult.Ready)
        result as ShareExportResult.Ready
        assertEquals("이야기 2화.txt", result.file.name)
        val text = textOf(result.file)
        assertTrue(text.contains("--- 이야기 2화 ---"))
        assertFalse("고르지 않은 화가 들어가면 안 돼요", text.contains("--- 이야기 1화 ---"))
    }

    @Test
    fun `EPUB은 필수 항목과 회차를 갖춘다`() = runBlocking {
        val store = savedStore(chapter(1), chapter(2))
        val exporter = NovelShareExports(temp.newFolder("cache"), store)

        val result = exporter.export(key(store), "검은 바다", null, NovelShareFormat.EPUB)

        assertTrue("결과: $result", result is ShareExportResult.Ready)
        result as ShareExportResult.Ready
        assertEquals(EpubExporter.MIME_TYPE, result.mimeType)
        assertEquals("검은 바다 (2화).epub", result.file.name)

        val names = ZipFile(result.file).use { zip -> zip.entries().toList().map { it.name } }
        assertEquals("mimetype", names.first())
        assertTrue(names.contains("META-INF/container.xml"))
        assertTrue(names.contains("OEBPS/content.opf"))
        assertTrue(names.contains("OEBPS/toc.ncx"))
        assertTrue(names.contains("OEBPS/nav.xhtml"))
        assertTrue(names.contains("OEBPS/chapter_0001.xhtml"))
        assertTrue(names.contains("OEBPS/chapter_0002.xhtml"))

        val xhtml = ZipFile(result.file).use { zip ->
            zip.getInputStream(zip.getEntry("OEBPS/chapter_0001.xhtml")).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
        }
        assertTrue(xhtml.contains("이야기 1화"))
        assertTrue(xhtml.contains("1화 첫 문단입니다."))
    }

    @Test
    fun `저장된 화가 없으면 빈 결과를 알린다`() = runBlocking {
        val exporter = NovelShareExports(temp.newFolder("cache"), store())

        val result = exporter.export("novelpia.com_novel_9999", "없는 작품", null, NovelShareFormat.TXT)

        assertTrue("결과: $result", result is ShareExportResult.Empty)
        assertTrue((result as ShareExportResult.Empty).message.contains("저장된 본문"))
    }

    @Test
    fun `고른 회차가 저장본에 없으면 빈 결과다`() = runBlocking {
        val store = savedStore(chapter(1))
        val exporter = NovelShareExports(temp.newFolder("cache"), store)

        val result = exporter.export(key(store), "검은 바다", setOf("https://novelpia.com/novel/1234/99"), NovelShareFormat.EPUB)

        assertTrue("결과: $result", result is ShareExportResult.Empty)
    }

    @Test
    fun `내보낸 파일은 공유용 캐시 폴더에 만든다`() = runBlocking {
        val store = savedStore(chapter(1))
        val cache = temp.newFolder("cache")
        val exporter = NovelShareExports(cache, store)

        val result = exporter.export(key(store), "검은 바다", null, NovelShareFormat.TXT)

        result as ShareExportResult.Ready
        assertEquals(ShareExports.DIR_NAME, result.file.parentFile!!.name)
        assertEquals(cache.absolutePath, result.file.parentFile!!.parentFile!!.absolutePath)
    }
}
