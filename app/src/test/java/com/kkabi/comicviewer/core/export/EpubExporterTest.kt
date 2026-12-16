package com.kkabi.comicviewer.core.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.w3c.dom.Document
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * EPUB 내보내기 검증 — 규격에서 어긋나면 리더(리디·교보·애플 책·칼리버)가 파일을 열지 않는다.
 *
 * 고정하는 것:
 * 1. `mimetype`이 **첫 번째** 항목이고 무압축(`STORED`), 본문이 정확히 `application/epub+zip`, 크기·CRC 일치
 * 2. `META-INF/container.xml`·`OEBPS/content.opf`·`OEBPS/toc.ncx`·`OEBPS/nav.xhtml`·회차별 xhtml 구조
 * 3. 모든 XML이 **문법적으로 유효**하고, 제목·본문의 `& < > " '`가 이스케이프되어 그대로 살아 있다
 */
class EpubExporterTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun book(
        title: String = "검은 바다",
        chapters: List<EpubChapter> = listOf(
            EpubChapter("1화 폭풍", listOf("바람이 거세게 불었다.", "그는 웃었다.")),
            EpubChapter("2화 항구", listOf("배가 떠났다."))
        )
    ) = EpubBook(title = title, chapters = chapters)

    private fun export(book: EpubBook = book(), name: String = "book.epub"): File {
        val target = File(temp.newFolder(), name)
        EpubExporter.write(book, target)
        return target
    }

    private fun textOf(file: File, entryName: String): String =
        ZipFile(file).use { zip ->
            val entry = zip.getEntry(entryName) ?: error("EPUB에 $entryName 이 없어요")
            zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
        }

    private fun entries(file: File): List<String> =
        ZipFile(file).use { zip -> zip.entries().toList().map { it.name } }

    private fun parse(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // DOCTYPE만 있고 DTD 주소가 없는 파일이라 밖으로 나가지 않지만, 환경에 따라 막히지 않게 꺼 둔다.
        runCatching {
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        }
        return factory.newDocumentBuilder().parse(xml.byteInputStream(Charsets.UTF_8))
    }

    // ---------------------------------------------------------------- 구조

    @Test
    fun `필수 항목이 모두 들어 있다`() {
        val file = export()

        val names = entries(file)
        assertEquals("mimetype", names.first())
        assertEquals(
            listOf(
                "mimetype",
                "META-INF/container.xml",
                "OEBPS/content.opf",
                "OEBPS/toc.ncx",
                "OEBPS/nav.xhtml",
                "OEBPS/chapter_0001.xhtml",
                "OEBPS/chapter_0002.xhtml"
            ),
            names
        )
    }

    @Test
    fun `mimetype은 첫 항목이고 무압축이며 CRC와 크기가 맞는다`() {
        val file = export()

        // 1) central directory 기준으로도 첫 항목 + STORED + 추가 필드 없음.
        ZipFile(file).use { zip ->
            val first = zip.entries().nextElement()
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
            assertEquals(EpubExporter.MIMETYPE_CONTENT.length.toLong(), first.size)
            assertEquals(first.size, first.compressedSize)
            assertTrue("추가 필드가 있으면 일부 리더가 거부해요", first.extra == null)
            val crc = CRC32().apply { update(EpubExporter.MIMETYPE_CONTENT.toByteArray(Charsets.US_ASCII)) }
            assertEquals(crc.value, first.crc)
        }

        // 2) 파일 맨 앞의 local file header도 mimetype이어야 한다(규격이 "첫 항목"을 요구한다).
        val head = file.readBytes()
        assertEquals(0x50, head[0].toInt())  // P
        assertEquals(0x4B, head[1].toInt())  // K
        assertEquals(0x03, head[2].toInt())
        assertEquals(0x04, head[3].toInt())
        val method = (head[8].toInt() and 0xFF) or ((head[9].toInt() and 0xFF) shl 8)
        assertEquals("mimetype은 무압축(STORED=0)이어야 해요", 0, method)
        val nameLength = (head[26].toInt() and 0xFF) or ((head[27].toInt() and 0xFF) shl 8)
        val name = String(head, 30, nameLength, Charsets.US_ASCII)
        assertEquals("mimetype", name)

        assertEquals("application/epub+zip", textOf(file, "mimetype"))
    }

    @Test
    fun `container는 content opf를 가리킨다`() {
        val file = export()
        val root = parse(textOf(file, "META-INF/container.xml")).documentElement
        val rootfile = root.getElementsByTagName("rootfile").item(0)
        assertNotNull("rootfile이 없어요", rootfile)
        assertEquals("OEBPS/content.opf", rootfile.attributes.getNamedItem("full-path").nodeValue)
        assertEquals(
            "application/oebps-package+xml",
            rootfile.attributes.getNamedItem("media-type").nodeValue
        )
    }

    @Test
    fun `content opf는 메타데이터와 manifest와 spine을 갖춘다`() {
        val file = export()
        val opf = parse(textOf(file, "OEBPS/content.opf"))
        val pkg = opf.documentElement
        assertEquals("package", pkg.tagName)
        assertEquals("3.0", pkg.attributes.getNamedItem("version").nodeValue)

        val titles = opf.getElementsByTagName("dc:title")
        assertEquals(1, titles.length)
        assertEquals("검은 바다", titles.item(0).textContent)

        val languages = opf.getElementsByTagName("dc:language")
        assertEquals("ko", languages.item(0).textContent)

        val identifiers = opf.getElementsByTagName("dc:identifier")
        assertEquals(1, identifiers.length)
        assertTrue(identifiers.item(0).textContent.startsWith("urn:uuid:"))

        // EPUB 3 필수: dcterms:modified
        assertEquals(1, opf.getElementsByTagName("meta").length)
        assertEquals(
            "dcterms:modified",
            opf.getElementsByTagName("meta").item(0).attributes.getNamedItem("property").nodeValue
        )

        val items = opf.getElementsByTagName("item")
        assertEquals("nav + ncx + 2화", 4, items.length)
        val nav = items.item(0).attributes
        assertEquals("nav.xhtml", nav.getNamedItem("href").nodeValue)
        assertEquals("nav", nav.getNamedItem("properties").nodeValue)
        // manifest의 링크는 content.opf와 같은 폴더(OEBPS) 기준 상대 주소다.
        assertEquals("chapter_0001.xhtml", items.item(2).attributes.getNamedItem("href").nodeValue)

        val itemrefs = opf.getElementsByTagName("itemref")
        assertEquals(2, itemrefs.length)
        assertEquals("chapter_1", itemrefs.item(0).attributes.getNamedItem("idref").nodeValue)
        assertEquals("chapter_2", itemrefs.item(1).attributes.getNamedItem("idref").nodeValue)
    }

    @Test
    fun `toc ncx와 nav xhtml에 회차가 모두 들어 있다`() {
        val file = export()

        val ncx = parse(textOf(file, "OEBPS/toc.ncx"))
        val navPoints = ncx.getElementsByTagName("navPoint")
        assertEquals(2, navPoints.length)
        assertEquals("1화 폭풍", ncx.getElementsByTagName("navLabel").item(0).textContent)
        assertEquals(
            "chapter_0001.xhtml",
            ncx.getElementsByTagName("content").item(0).attributes.getNamedItem("src").nodeValue
        )

        val nav = textOf(file, "OEBPS/nav.xhtml")
        val navDoc = parse(nav)
        val navElement = navDoc.documentElement.getElementsByTagName("nav").item(0)
        assertEquals("toc", navElement.attributes.getNamedItem("id").nodeValue)
        assertEquals("toc", navElement.attributes.getNamedItem("epub:type").nodeValue)
        assertTrue(nav.contains("href=\"chapter_0001.xhtml\""))
        assertTrue(nav.contains("2화 항구"))
    }

    @Test
    fun `회차 파일은 제목과 문단을 XHTML로 담는다`() {
        val file = export()
        val xhtml = textOf(file, "OEBPS/chapter_0001.xhtml")
        val doc = parse(xhtml)
        assertEquals("html", doc.documentElement.tagName)
        assertEquals("1화 폭풍", doc.getElementsByTagName("h2").item(0).textContent)
        val paragraphs = doc.getElementsByTagName("p")
        assertEquals(2, paragraphs.length)
        assertEquals("바람이 거세게 불었다.", paragraphs.item(0).textContent)
        assertEquals("그는 웃었다.", paragraphs.item(1).textContent)
    }

    @Test
    fun `회차 제목이 비면 기본 제목을 쓴다`() {
        val file = export(book(chapters = listOf(EpubChapter("   ", listOf("본문")))))
        val doc = parse(textOf(file, "OEBPS/chapter_0001.xhtml"))
        assertEquals("제목 없음", doc.getElementsByTagName("h2").item(0).textContent)
    }

    @Test
    fun `문단이 없는 회차도 열리게 안내 문단을 넣는다`() {
        val file = export(book(chapters = listOf(EpubChapter("1화", emptyList()))))
        val doc = parse(textOf(file, "OEBPS/chapter_0001.xhtml"))
        assertEquals("본문이 없어요", doc.getElementsByTagName("p").item(0).textContent)
    }

    // ---------------------------------------------------------------- 이스케이프

    @Test
    fun `제목과 본문의 XML 특수문자를 이스케이프한다`() {
        val title = "& <검은> \"바다\" '1'"
        val paragraph = "a < b && c > d \"인용\" '따옴표'"
        val file = export(book(title = title, chapters = listOf(EpubChapter(title, listOf(paragraph)))))

        val opf = textOf(file, "OEBPS/content.opf")
        val xhtml = textOf(file, "OEBPS/chapter_0001.xhtml")
        assertTrue("&는 &amp;로: $opf", opf.contains("&amp; &lt;검은&gt; \"바다\" '1'"))
        assertTrue("본문의 <는 &lt;로: $xhtml", xhtml.contains("a &lt; b &amp;&amp; c &gt; d \"인용\" '따옴표'"))
        assertFalse("이스케이프 안 된 태그가 남으면 안 돼요", xhtml.contains("<검은>"))

        // 문법 검사를 통과해야 리더가 연다.
        val doc = parse(xhtml)
        assertEquals(paragraph, doc.getElementsByTagName("p").item(0).textContent)
        assertEquals(title, parse(opf).getElementsByTagName("dc:title").item(0).textContent)
        // 목차에도 같은 제목이 그대로 살아 있다.
        assertEquals(title, parse(textOf(file, "OEBPS/toc.ncx")).getElementsByTagName("navLabel").item(0).textContent)
    }

    @Test
    fun `XML에서 쓸 수 없는 제어문자는 지운다`() {
        val file = export(book(chapters = listOf(EpubChapter("1\u0001화", listOf("가\u0000나\u0008다")))))
        val xhtml = textOf(file, "OEBPS/chapter_0001.xhtml")
        assertFalse("제어문자가 남으면 리더가 파일을 거부해요", xhtml.contains('\u0000'))
        assertFalse(xhtml.contains('\u0001'))
        assertFalse(xhtml.contains('\u0008'))
        val doc = parse(xhtml)
        assertEquals("1화", doc.getElementsByTagName("h2").item(0).textContent)
        assertEquals("가나다", doc.getElementsByTagName("p").item(0).textContent)
    }

    @Test
    fun `모든 XML 항목이 문법적으로 유효하다`() {
        val file = export()
        val xmlEntries = entries(file).filter { it != "mimetype" }
        assertTrue(xmlEntries.size >= 5)
        for (name in xmlEntries) {
            parse(textOf(file, name))   // 예외가 나면 실패
        }
    }

    @Test
    fun `EPUB 안의 모든 링크가 실제 항목을 가리킨다`() {
        val file = export()
        val names = entries(file).toSet()

        // 1) content.opf의 manifest href는 OEBPS 기준 상대 주소다.
        val opf = parse(textOf(file, "OEBPS/content.opf"))
        val items = opf.getElementsByTagName("item")
        for (index in 0 until items.length) {
            val href = items.item(index).attributes.getNamedItem("href").nodeValue
            assertTrue("manifest 링크가 없어요: $href", names.contains("OEBPS/$href"))
        }

        // 2) 목차(ncx·nav)의 링크도 같다. 폴더 이름을 한 번 더 적으면 리더가 회차를 열지 못한다.
        val ncx = parse(textOf(file, "OEBPS/toc.ncx"))
        val contents = ncx.getElementsByTagName("content")
        for (index in 0 until contents.length) {
            val src = contents.item(index).attributes.getNamedItem("src").nodeValue
            assertTrue("ncx 링크가 없어요: $src", names.contains("OEBPS/$src"))
        }
        val nav = textOf(file, "OEBPS/nav.xhtml")
        Regex("href=\"([^\"]+)\"").findAll(nav).forEach { match ->
            val href = match.groupValues[1]
            assertTrue("nav 링크가 없어요: $href", names.contains("OEBPS/$href"))
        }

        // 3) container.xml은 content.opf를 가리킨다.
        val container = textOf(file, "META-INF/container.xml")
        assertTrue(container.contains("full-path=\"OEBPS/content.opf\""))
    }

    // ---------------------------------------------------------------- 방어

    @Test
    fun `회차가 없으면 빈 책을 만들지 않고 예외를 던진다`() {
        val target = File(temp.newFolder(), "empty.epub")
        try {
            EpubExporter.write(EpubBook(title = "빈 책", chapters = emptyList()), target)
            fail("예외가 나야 해요")
        } catch (expected: EpubExportException) {
            assertEquals("내보낼 회차가 없어요.", expected.message)
        }
        assertFalse(target.exists())
    }

    @Test
    fun `작품명이 비면 첫 회차 제목을 책 제목으로 쓴다`() {
        val file = export(book(title = "  ", chapters = listOf(EpubChapter("1화 시작", listOf("본문")))))
        val doc = parse(textOf(file, "OEBPS/content.opf"))
        assertEquals("1화 시작", doc.getElementsByTagName("dc:title").item(0).textContent)
    }

    @Test
    fun `작가와 언어를 넣을 수 있다`() {
        val target = File(temp.newFolder(), "author.epub")
        EpubExporter.write(
            EpubBook(
                title = "검은 바다",
                chapters = listOf(EpubChapter("1화", listOf("본문"))),
                author = "까바",
                language = "en"
            ),
            target
        )
        val doc = parse(textOf(target, "OEBPS/content.opf"))
        assertEquals("까바", doc.getElementsByTagName("dc:creator").item(0).textContent)
        assertEquals("en", doc.getElementsByTagName("dc:language").item(0).textContent)
    }

    @Test
    fun `수정 시각은 ISO 8601 UTC 형식이다`() {
        val stamp = EpubExporter.modifiedNow()
        assertTrue("형식이 달라요: $stamp", Regex("""\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z""").matches(stamp))
    }
}
