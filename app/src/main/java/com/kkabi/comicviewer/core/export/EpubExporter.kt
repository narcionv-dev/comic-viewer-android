package com.kkabi.comicviewer.core.export

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** EPUB을 만들지 못했을 때 던진다. [message]는 사용자에게 그대로 보여 줄 수 있는 한국어 문장이다. */
class EpubExportException(message: String) : Exception(message)

/** EPUB에 넣을 회차 하나. [paragraphs]는 문단 목록(빈 줄은 넣지 않는다). */
data class EpubChapter(val title: String, val paragraphs: List<String>)

/**
 * EPUB 한 권. [author]를 모르면 생략하고, [language]는 기본 한국어(`ko`)다.
 * [modifiedIso]는 `dcterms:modified`에 쓰는 시각(EPUB 3 필수 항목)이고, 비면 지금 시각을 쓴다.
 */
data class EpubBook(
    val title: String,
    val chapters: List<EpubChapter>,
    val author: String? = null,
    val language: String = "ko",
    val modifiedIso: String? = null,
    val identifier: String? = null
)

/**
 * 소설 본문을 **표준 EPUB 3** 파일로 만든다(Quick Share 공유용).
 *
 * 규격에서 어긋나면 리디·교보·애플 책·칼리버 같은 리더가 파일을 아예 열지 않으므로, 아래를 지킨다.
 *
 * | 항목 | 지키는 것 |
 * | --- | --- |
 * | `mimetype` | **첫 번째** 항목, `ZipEntry.STORED`(무압축), 본문은 `application/epub+zip` 정확히 20바이트, 크기·CRC를 미리 계산해 넣는다 |
 * | `META-INF/container.xml` | `OEBPS/content.opf`를 가리킨다 |
 * | `OEBPS/content.opf` | EPUB 3 메타데이터(`dc:identifier`·`dc:title`·`dc:language`·`dcterms:modified`)와 manifest·spine |
 * | `OEBPS/toc.ncx` | EPUB 2 리더를 위한 목차(spine의 `toc`가 가리킨다) |
 * | `OEBPS/nav.xhtml` | EPUB 3 목차(`properties="nav"`) |
 * | `OEBPS/chapter_0001.xhtml` | 회차마다 XHTML 하나. 제목·문단을 XML 이스케이프해 넣는다 |
 *
 * 본문의 `&`, `<`, `>`, 따옴표와 XML에서 쓸 수 없는 제어문자는 [xmlEscape]가 정리한다.
 * 이미지·스타일시트는 넣지 않는다(텍스트만 있는 소설이라 파일이 작고 리더 호환성이 좋다).
 *
 * ```kotlin
 * EpubExporter.write(
 *     EpubBook(title = "검은 바다", chapters = listOf(EpubChapter("1화", listOf("바람이 거세게 불었다.")))),
 *     File(cacheDir, "share_exports/검은 바다.epub")
 * )
 * ```
 *
 * 안드로이드 API를 쓰지 않으므로 JVM 단위 테스트에서 그대로 돈다([EpubExporterTest]).
 */
object EpubExporter {

    /** 공유 인텐트에 넘길 MIME 형식. */
    const val MIME_TYPE = "application/epub+zip"

    /** EPUB 확장자. */
    const val EXTENSION = ".epub"

    /** `mimetype` 항목의 본문(규격 고정값, 20바이트). */
    const val MIMETYPE_CONTENT = "application/epub+zip"

    private const val BUFFER_SIZE = 64 * 1024
    private const val OPF_PATH = "OEBPS/content.opf"
    private const val NCX_PATH = "OEBPS/toc.ncx"
    private const val NAV_PATH = "OEBPS/nav.xhtml"
    private const val MAX_TITLE_CHARS = 120

    /**
     * [book]을 [target]에 쓴다.
     *
     * 회차가 하나도 없으면 [EpubExportException]을 던진다(목차 없는 빈 책은 리더가 열지 않는다).
     * 쓰다가 실패하면 반쯤 만든 파일을 지운다.
     */
    fun write(book: EpubBook, target: File) {
        val chapters = book.chapters
            .map { chapter -> chapter.copy(title = chapter.title.trim().ifBlank { "제목 없음" }) }
        if (chapters.isEmpty()) throw EpubExportException("내보낼 회차가 없어요.")

        val title = book.title.trim().ifBlank { chapters.first().title }.take(MAX_TITLE_CHARS)
        val language = book.language.trim().ifBlank { "ko" }
        val identifier = book.identifier?.trim()?.takeIf { it.isNotEmpty() } ?: "urn:uuid:${UUID.randomUUID()}"
        val modified = book.modifiedIso?.trim()?.takeIf { it.isNotEmpty() } ?: modifiedNow()
        val author = book.author?.trim()?.takeIf { it.isNotEmpty() }

        val parent = target.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
            throw EpubExportException("공유 파일을 둘 폴더를 만들지 못했어요.")
        }

        var succeeded = false
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(target), BUFFER_SIZE)).use { zip ->
                writeMimetype(zip)
                writeText(zip, "META-INF/container.xml", containerXml())
                writeText(zip, OPF_PATH, contentOpf(title, language, identifier, modified, author, chapters))
                writeText(zip, NCX_PATH, tocNcx(title, identifier, chapters))
                writeText(zip, NAV_PATH, navXhtml(title, language, chapters))
                chapters.forEachIndexed { index, chapter ->
                    writeText(zip, chapterPath(index), chapterXhtml(language, index, chapter))
                }
                zip.finish()
            }
            succeeded = true
        } catch (error: EpubExportException) {
            throw error
        } catch (error: IOException) {
            throw EpubExportException("EPUB 파일을 만들지 못했어요: ${error.message ?: "알 수 없는 오류"}")
        } finally {
            if (!succeeded) runCatching { target.delete() }
        }
    }

    // ---------------------------------------------------------------- 규격 항목

    /**
     * `mimetype`을 **첫 항목**으로, 무압축(`STORED`)으로 쓴다.
     * 크기·압축 크기·CRC를 미리 넣어야 `ZipOutputStream`이 데이터 기술자 없이 헤더에 값을 쓴다.
     */
    private fun writeMimetype(zip: ZipOutputStream) {
        val bytes = MIMETYPE_CONTENT.toByteArray(Charsets.US_ASCII)
        val crc = CRC32().apply { update(bytes) }
        val entry = ZipEntry("mimetype").apply {
            method = ZipEntry.STORED
            size = bytes.size.toLong()
            compressedSize = bytes.size.toLong()
            this.crc = crc.value
            // 시각은 넣지 않는다 — 1980년 이전/범위 밖 시각을 넣으면 JDK가 확장 시각 추가 필드를
            // 붙이는데, EPUB 규격은 mimetype 항목에 추가 필드가 없기를 요구한다.
        }
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    /** UTF-8 텍스트 항목 하나(압축). */
    private fun writeText(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    /** 회차 파일의 ZIP 안쪽 경로(`OEBPS/chapter_0001.xhtml`). */
    fun chapterPath(indexZeroBased: Int): String = "OEBPS/" + chapterHref(indexZeroBased)

    /**
     * `content.opf`·`toc.ncx`·`nav.xhtml`이 쓰는 **상대** 회차 주소(`chapter_0001.xhtml`).
     * 세 파일 모두 `OEBPS/` 안에 있으므로 폴더를 다시 적으면 리더가 링크를 찾지 못한다.
     */
    fun chapterHref(indexZeroBased: Int): String =
        "chapter_" + ExportNames.padded(indexZeroBased + 1, 4) + ".xhtml"

    private fun containerXml(): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<container version=\"1.0\" xmlns=\"urn:oasis:names:tc:opendocument:xmlns:container\">\n")
        append("  <rootfiles>\n")
        append("    <rootfile full-path=\"").append(OPF_PATH)
        append("\" media-type=\"application/oebps-package+xml\"/>\n")
        append("  </rootfiles>\n")
        append("</container>\n")
    }

    private fun contentOpf(
        title: String,
        language: String,
        identifier: String,
        modified: String,
        author: String?,
        chapters: List<EpubChapter>
    ): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<package xmlns=\"http://www.idpf.org/2007/opf\" version=\"3.0\" unique-identifier=\"bookid\" xml:lang=\"")
        append(xmlEscape(language, attribute = true)).append("\">\n")
        append("  <metadata xmlns:dc=\"http://purl.org/dc/elements/1.1/\">\n")
        append("    <dc:identifier id=\"bookid\">").append(xmlEscape(identifier)).append("</dc:identifier>\n")
        append("    <dc:title>").append(xmlEscape(title)).append("</dc:title>\n")
        append("    <dc:language>").append(xmlEscape(language)).append("</dc:language>\n")
        if (author != null) {
            append("    <dc:creator>").append(xmlEscape(author)).append("</dc:creator>\n")
        }
        append("    <meta property=\"dcterms:modified\">").append(xmlEscape(modified)).append("</meta>\n")
        append("  </metadata>\n")
        append("  <manifest>\n")
        append("    <item id=\"nav\" href=\"nav.xhtml\" media-type=\"application/xhtml+xml\" properties=\"nav\"/>\n")
        append("    <item id=\"ncx\" href=\"toc.ncx\" media-type=\"application/x-dtbncx+xml\"/>\n")
        chapters.forEachIndexed { index, _ ->
            append("    <item id=\"chapter_").append(index + 1)
            append("\" href=\"").append(chapterHref(index))
            append("\" media-type=\"application/xhtml+xml\"/>\n")
        }
        append("  </manifest>\n")
        append("  <spine toc=\"ncx\">\n")
        chapters.indices.forEach { index ->
            append("    <itemref idref=\"chapter_").append(index + 1).append("\"/>\n")
        }
        append("  </spine>\n")
        append("</package>\n")
    }

    private fun tocNcx(title: String, identifier: String, chapters: List<EpubChapter>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<ncx xmlns=\"http://www.daisy.org/z3986/2005/ncx/\" version=\"2005-1\">\n")
        append("  <head>\n")
        append("    <meta name=\"dtb:uid\" content=\"").append(xmlEscape(identifier, attribute = true)).append("\"/>\n")
        append("    <meta name=\"dtb:depth\" content=\"1\"/>\n")
        append("    <meta name=\"dtb:totalPageCount\" content=\"0\"/>\n")
        append("    <meta name=\"dtb:maxPageNumber\" content=\"0\"/>\n")
        append("  </head>\n")
        append("  <docTitle><text>").append(xmlEscape(title)).append("</text></docTitle>\n")
        append("  <navMap>\n")
        chapters.forEachIndexed { index, chapter ->
            append("    <navPoint id=\"navpoint-").append(index + 1).append("\" playOrder=\"").append(index + 1).append("\">\n")
            append("      <navLabel><text>").append(xmlEscape(chapter.title)).append("</text></navLabel>\n")
            append("      <content src=\"").append(chapterHref(index)).append("\"/>\n")
            append("    </navPoint>\n")
        }
        append("  </navMap>\n")
        append("</ncx>\n")
    }

    private fun navXhtml(title: String, language: String, chapters: List<EpubChapter>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<!DOCTYPE html>\n")
        append("<html xmlns=\"http://www.w3.org/1999/xhtml\" xmlns:epub=\"http://www.idpf.org/2007/ops\"")
        append(" xml:lang=\"").append(xmlEscape(language, attribute = true))
        append("\" lang=\"").append(xmlEscape(language, attribute = true)).append("\">\n")
        append("<head>\n  <meta charset=\"UTF-8\"/>\n")
        append("  <title>목차</title>\n</head>\n")
        append("<body>\n")
        append("  <nav epub:type=\"toc\" id=\"toc\">\n")
        append("    <h1>").append(xmlEscape(title)).append("</h1>\n")
        append("    <ol>\n")
        chapters.forEachIndexed { index, chapter ->
            append("      <li><a href=\"").append(chapterHref(index)).append("\">")
            append(xmlEscape(chapter.title)).append("</a></li>\n")
        }
        append("    </ol>\n")
        append("  </nav>\n")
        append("</body>\n")
        append("</html>\n")
    }

    private fun chapterXhtml(
        language: String,
        index: Int,
        chapter: EpubChapter
    ): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<!DOCTYPE html>\n")
        append("<html xmlns=\"http://www.w3.org/1999/xhtml\"")
        append(" xml:lang=\"").append(xmlEscape(language, attribute = true))
        append("\" lang=\"").append(xmlEscape(language, attribute = true)).append("\">\n")
        append("<head>\n  <meta charset=\"UTF-8\"/>\n")
        append("  <title>").append(xmlEscape(chapter.title)).append("</title>\n</head>\n")
        append("<body>\n  <section id=\"chapter_").append(index + 1).append("\">\n")
        append("    <h2>").append(xmlEscape(chapter.title)).append("</h2>\n")
        val paragraphs = chapter.paragraphs
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (paragraphs.isEmpty()) {
            append("    <p>본문이 없어요</p>\n")
        } else {
            paragraphs.forEach { paragraph ->
                append("    <p>").append(xmlEscape(paragraph)).append("</p>\n")
            }
        }
        append("  </section>\n")
        append("</body>\n")
        append("</html>\n")
    }

    // ---------------------------------------------------------------- 도우미

    /** EPUB 3가 요구하는 `dcterms:modified` 값(`YYYY-MM-DDTHH:MM:SSZ`, UTC). */
    internal fun modifiedNow(): String {
        val format = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
        format.timeZone = java.util.TimeZone.getTimeZone("UTC")
        return format.format(java.util.Date())
    }

    /**
     * XML 텍스트(또는 속성값)로 쓸 수 있게 바꾼다.
     *
     * `&`를 가장 먼저 바꿔야 `&lt;`가 `&amp;lt;`로 두 번 바뀌지 않는다.
     * XML 1.0에서 쓸 수 없는 제어문자(0x00~0x08, 0x0B, 0x0C, 0x0E~0x1F)는 지운다 — 남기면 리더가 파일을 거부한다.
     */
    fun xmlEscape(raw: String, attribute: Boolean = false): String {
        val builder = StringBuilder(raw.length + 16)
        for (c in raw) {
            when (c) {
                '&' -> builder.append("&amp;")
                '<' -> builder.append("&lt;")
                '>' -> builder.append("&gt;")
                '"' -> if (attribute) builder.append("&quot;") else builder.append(c)
                '\'' -> if (attribute) builder.append("&apos;") else builder.append(c)
                '\n', '\t' -> builder.append(c)
                '\r' -> builder.append("&#13;")
                else -> {
                    val code = c.code
                    if (code < 0x20 || code == 0x7F) continue
                    builder.append(c)
                }
            }
        }
        return builder.toString()
    }
}
