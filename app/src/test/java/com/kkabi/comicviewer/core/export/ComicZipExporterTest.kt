package com.kkabi.comicviewer.core.export

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

/**
 * 만화 ZIP 내보내기 검증.
 *
 * ZIP 안쪽 이름(회차 폴더·이미지 번호)과 **정렬**을 고정한다. 받는 쪽(알집·갤러리·Quick Share)이
 * 이름을 글자 순으로 보여 주므로 `2.jpg`가 `10.jpg`보다 앞에 오지 않도록 번호를 채워 넣어야 한다.
 */
class ComicZipExporterTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun image(dir: File, name: String, marker: String): File =
        File(dir, name).apply { writeBytes(marker.toByteArray(Charsets.UTF_8)) }

    /** ZIP 항목 이름을 **저장된 순서대로** 읽는다(ZipFile은 central directory 순서를 지킨다). */
    private fun entries(file: File): List<String> =
        ZipFile(file).use { zip -> zip.entries().toList().map { it.name } }

    private fun bytesOf(file: File, entryName: String): ByteArray =
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(entryName) ?: error("ZIP에 $entryName 이 없어요")
            zip.getInputStream(entry).use { it.readBytes() }
        }

    @Test
    fun `회차 하나는 이미지를 번호 순서로 넣는다`() {
        val images = temp.newFolder("chapter")
        val first = image(images, "001.jpg", "첫 장")
        val second = image(images, "002.jpg", "둘째 장")
        val target = File(temp.root, "chapter.zip")

        ComicZipExporter.writeChapter(ComicZipExporter.Chapter("원피스 1화", listOf(first, second)), target)

        assertTrue(target.isFile)
        assertEquals(listOf("001.jpg", "002.jpg"), entries(target))
        assertArrayEquals("첫 장".toByteArray(Charsets.UTF_8), bytesOf(target, "001.jpg"))
        assertArrayEquals("둘째 장".toByteArray(Charsets.UTF_8), bytesOf(target, "002.jpg"))
    }

    @Test
    fun `작품 전체는 회차 폴더 안에 이미지를 넣는다`() {
        val root = temp.newFolder("images")
        val chapter1 = listOf(image(root, "1-1.jpg", "a"), image(root, "1-2.jpg", "b"))
        val chapter2 = listOf(image(root, "2-1.webp", "c"))
        val target = File(temp.root, "series.zip")

        ComicZipExporter.writeSeries(
            listOf(
                ComicZipExporter.Chapter("원피스 1화", chapter1),
                ComicZipExporter.Chapter("원피스 2화", chapter2)
            ),
            target
        )

        assertEquals(
            listOf(
                "001_원피스 1화/001.jpg",
                "001_원피스 1화/002.jpg",
                "002_원피스 2화/001.webp"
            ),
            entries(target)
        )
    }

    @Test
    fun `회차 수가 세 자리를 넘으면 번호 폭도 늘어난다`() {
        // 1000화를 다 쓰면 느리므로, 폭 계산과 이름만 직접 확인한다.
        assertEquals(4, ExportNames.widthFor(1000))
        assertEquals("1000_1000 화", ExportNames.chapterFolderName(1000, "1000 화", 4))
    }

    @Test
    fun `제목에 쓸 수 없는 글자가 있어도 ZIP 이름이 깨지지 않는다`() {
        val root = temp.newFolder("bad")
        val target = File(temp.root, "bad.zip")

        ComicZipExporter.writeSeries(
            listOf(ComicZipExporter.Chapter("1부: 시작/끝?", listOf(image(root, "1.jpg", "a")))),
            target
        )

        assertEquals(listOf("001_1부_ 시작_끝_/001.jpg"), entries(target))
    }

    @Test
    fun `없는 이미지 파일은 건너뛴다`() {
        val root = temp.newFolder("missing")
        val present = image(root, "001.jpg", "a")
        val missing = File(root, "002.jpg")
        val target = File(temp.root, "partial.zip")

        ComicZipExporter.writeChapter(ComicZipExporter.Chapter("1화", listOf(present, missing)), target)

        assertEquals(listOf("001.jpg"), entries(target))
    }

    @Test
    fun `이미지가 없으면 빈 ZIP을 만들지 않고 예외를 던진다`() {
        val target = File(temp.root, "empty.zip")
        try {
            ComicZipExporter.writeChapter(ComicZipExporter.Chapter("1화", emptyList()), target)
            fail("예외가 나야 해요")
        } catch (expected: ComicExportException) {
            assertNotNull(expected.message)
        }
        assertFalse("실패한 ZIP이 남으면 안 돼요", target.exists())
    }

    @Test
    fun `회차가 모두 비어 있으면 예외를 던진다`() {
        val root = temp.newFolder("blank")
        val target = File(temp.root, "blank.zip")
        try {
            ComicZipExporter.writeSeries(
                listOf(ComicZipExporter.Chapter("1화", emptyList()), ComicZipExporter.Chapter("2화", emptyList())),
                target
            )
            fail("예외가 나야 해요")
        } catch (expected: ComicExportException) {
            assertEquals("내보낼 회차가 없어요.", expected.message)
        }
        assertFalse(target.exists())
    }

    @Test
    fun `이미지가 전부 빈 파일이면 건너뛴다`() {
        val root = temp.newFolder("zero")
        val zero = image(root, "001.jpg", "")   // 0바이트
        val target = File(temp.root, "zero.zip")
        try {
            ComicZipExporter.writeChapter(ComicZipExporter.Chapter("1화", listOf(zero)), target)
            fail("예외가 나야 해요")
        } catch (expected: ComicExportException) {
            assertEquals("내보낼 이미지가 없어요.", expected.message)
        }
        assertFalse(target.exists())
    }

    @Test
    fun `공유용 폴더가 없으면 만들어 준다`() {
        val root = temp.newFolder("nested-src")
        val target = File(temp.root, "new/dir/chapter.zip")

        ComicZipExporter.writeChapter(
            ComicZipExporter.Chapter("1화", listOf(image(root, "001.jpg", "a"))),
            target
        )

        assertTrue(target.isFile)
        assertEquals(listOf("001.jpg"), entries(target))
    }
}
