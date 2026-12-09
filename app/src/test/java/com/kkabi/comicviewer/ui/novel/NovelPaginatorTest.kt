package com.kkabi.comicviewer.ui.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 소설 페이지 나누기([NovelPaginator]) 검증.
 *
 * Compose 없이 글자를 줄로 나누는 가짜 측정기([fakeMetrics])를 넣어, 페이지 채우기·읽던 자리·스크롤 목록과의
 * 변환을 그대로 확인한다. 실제 화면은 `TextMeasurer`로 같은 계산을 한다([NovelPageReader]).
 */
class NovelPaginatorTest {

    /** 폭은 무시하고 글자 수로 줄을 나누는 측정기. 한 줄 높이는 [lineHeightPx]. */
    private fun fakeMetrics(charsPerLine: Int = 10, lineHeightPx: Float = 20f) =
        NovelTextMetrics { text, _, _ ->
            val lines = ArrayList<NovelLine>()
            var start = 0
            while (start < text.length) {
                val end = minOf(start + charsPerLine, text.length)
                lines.add(NovelLine(text.substring(start, end), lineHeightPx, start))
                start = end
            }
            lines
        }

    private fun paragraph(text: String, spacing: Float = 0f, index: Int = 0) = NovelBlock(
        kind = NovelBlockKind.PARAGRAPH,
        text = text,
        paragraphIndex = index,
        spacingBeforePx = spacing
    )

    @Test
    fun `페이지 높이만큼만 담고 나머지는 다음 페이지로 넘긴다`() {
        val blocks = listOf(
            paragraph("0123456789"),
            paragraph("abcdefghij"),
            paragraph("ABCDEFGHIJ"),
            paragraph("가나다라마바사아자차")
        )
        val pages = NovelPaginator.paginate(blocks, widthPx = 300f, heightPx = 60f, metrics = fakeMetrics())

        assertEquals(2, pages.count)
        assertEquals(3, pages.pages[0].blocks.size)
        assertEquals(1, pages.pages[1].blocks.size)
        assertEquals("가나다라마바사아자차", pages.pages[1].blocks[0].text)
    }

    @Test
    fun `페이지에 꼭 맞는 줄까지 담는다`() {
        val blocks = listOf(
            paragraph("0123456789"),
            paragraph("abcdefghij"),
            paragraph("ABCDEFGHIJ")
        )
        // 20px 줄 3개 = 60px — 세 줄 모두 첫 페이지에 들어간다.
        val pages = NovelPaginator.paginate(blocks, widthPx = 300f, heightPx = 60f, metrics = fakeMetrics())
        assertEquals(1, pages.count)
        assertEquals(3, pages.pages[0].blocks.size)
    }

    @Test
    fun `긴 문단은 줄 단위로 나뉘고 조각이 줄바꿈으로 이어진다`() {
        val text = "0123456789abcdefghijKLMNOPQRST" // 30자 = 3줄(10자씩)
        val pages = NovelPaginator.paginate(
            blocks = listOf(paragraph(text)),
            widthPx = 300f,
            heightPx = 40f,
            metrics = fakeMetrics()
        )

        assertEquals(2, pages.count)
        val first = pages.pages[0].blocks.single()
        assertEquals("0123456789\nabcdefghij", first.text)
        assertEquals(0, first.startOffset)
        assertEquals(20, first.endOffset)
        assertTrue(first.firstInBlock)
        assertTrue(!first.lastInBlock)

        val second = pages.pages[1].blocks.single()
        assertEquals("KLMNOPQRST", second.text)
        assertEquals(20, second.startOffset)
        assertEquals(30, second.endOffset)
        assertTrue(!second.firstInBlock)
        assertTrue(second.lastInBlock)
    }

    @Test
    fun `문단 사이 빈칸도 페이지 높이에 들어간다`() {
        val blocks = listOf(
            paragraph("0123456789", spacing = 0f),
            paragraph("abcdefghij", spacing = 20f),
            paragraph("ABCDEFGHIJ", spacing = 20f)
        )
        // 20 + (20 + 20) = 60 — 두 번째까지 한 페이지, 세 번째는 다음 페이지.
        val pages = NovelPaginator.paginate(blocks, widthPx = 300f, heightPx = 60f, metrics = fakeMetrics())
        assertEquals(2, pages.count)
        assertEquals(20f, pages.pages[0].blocks[1].spacingBeforePx)
        // 페이지의 첫 블록에는 앞 빈칸을 두지 않는다.
        assertEquals(0f, pages.pages[1].blocks[0].spacingBeforePx)
    }

    @Test
    fun `작품명·제목·구분선은 첫 페이지 앞에만 온다`() {
        val content = NovelContent(
            series = "어떤 작품",
            title = "3화",
            paragraphs = List(4) { "문단$it" + "0".repeat(6) }
        )
        val spacing = NovelBlockSpacing(
            seriesToTitlePx = 4f,
            titleToRulePx = 6f,
            ruleToBodyPx = 8f,
            paragraphPx = 2f,
            ruleHeightPx = 1f
        )
        val pages = NovelPaginator.paginate(
            blocks = content.blocks(spacing),
            widthPx = 300f,
            heightPx = 100f,
            metrics = fakeMetrics()
        )

        val firstPage = pages.pages[0].blocks
        assertEquals(NovelBlockKind.SERIES, firstPage[0].kind)
        assertEquals(NovelBlockKind.TITLE, firstPage[1].kind)
        assertEquals(NovelBlockKind.RULE, firstPage[2].kind)
        assertEquals(1f, firstPage[2].heightPx)
        assertEquals(4f, firstPage[1].spacingBeforePx)
        assertEquals(6f, firstPage[2].spacingBeforePx)

        val following = pages.pages.drop(1).flatMap { it.blocks }
        assertTrue(following.none { it.kind == NovelBlockKind.SERIES || it.kind == NovelBlockKind.TITLE || it.kind == NovelBlockKind.RULE })
    }

    @Test
    fun `페이지마다 첫 글자 자리로 그 페이지를 다시 찾을 수 있다`() {
        val content = NovelContent(
            series = null,
            title = "제목",
            paragraphs = listOf("a".repeat(25), "b".repeat(25), "c".repeat(15), "d".repeat(40))
        )
        val pages = NovelPaginator.paginate(
            blocks = content.blocks(NovelBlockSpacing(ruleHeightPx = 1f)),
            widthPx = 300f,
            heightPx = 70f,
            metrics = fakeMetrics()
        )

        assertEquals(true, pages.count > 2)
        for (index in 0 until pages.count) {
            assertEquals(index, pages.pageOf(pages.anchorOf(index)))
        }
    }

    @Test
    fun `문단 가운데 자리는 그 글자가 들어 있는 페이지를 가리킨다`() {
        val pages = NovelPaginator.paginate(
            blocks = listOf(paragraph("0123456789abcdefghijKLMNOPQRST")),
            widthPx = 300f,
            heightPx = 40f,
            metrics = fakeMetrics()
        )
        assertEquals(0, pages.pageOf(NovelAnchor(0, 0)))
        assertEquals(0, pages.pageOf(NovelAnchor(0, 19)))
        assertEquals(1, pages.pageOf(NovelAnchor(0, 20)))
        assertEquals(1, pages.pageOf(NovelAnchor(0, 29)))
    }

    @Test
    fun `글자 크기가 바뀌어 줄이 늘어도 읽던 자리를 찾는다`() {
        val text = "가나다라마바사아자차카타파하".repeat(4) // 56자
        val anchorInOld = NovelAnchor(0, 30)

        val wide = NovelPaginator.paginate(
            blocks = listOf(paragraph(text)),
            widthPx = 400f,
            heightPx = 100f,
            metrics = fakeMetrics(charsPerLine = 20, lineHeightPx = 20f)
        )
        val narrow = NovelPaginator.paginate(
            blocks = listOf(paragraph(text)),
            widthPx = 200f,
            heightPx = 100f,
            metrics = fakeMetrics(charsPerLine = 10, lineHeightPx = 24f)
        )

        assertEquals(0, wide.pageOf(anchorInOld))
        val page = narrow.pageOf(NovelAnchor(0, 45))
        assertEquals(1, page)
        assertTrue(narrow.pages[page].contains(NovelAnchor(0, 45)))
    }

    @Test
    fun `스크롤 목록 항목과 블록 번호를 서로 바꾼다`() {
        val withSeries = NovelContent("작품", "1화", listOf("가", "나", "다"))
        assertEquals(3, withSeries.headerBlockCount)
        assertEquals(NovelAnchor(0, 0), withSeries.anchorOfScrollItem(0))
        assertEquals(NovelAnchor(3, 0), withSeries.anchorOfScrollItem(1))
        assertEquals(NovelAnchor(5, 0), withSeries.anchorOfScrollItem(3))
        assertEquals(0, withSeries.scrollItemOf(NovelAnchor(0, 0)))
        assertEquals(1, withSeries.scrollItemOf(NovelAnchor(3, 0)))
        assertEquals(3, withSeries.scrollItemOf(NovelAnchor(5, 0)))
        // 제목·구분선 블록은 목록의 첫 항목(제목 묶음)으로 간다.
        assertEquals(0, withSeries.scrollItemOf(NovelAnchor(2, 0)))

        val noSeries = NovelContent(null, "1화", listOf("가", "나"))
        assertEquals(2, noSeries.headerBlockCount)
        assertEquals(NovelAnchor(2, 0), noSeries.anchorOfScrollItem(1))
        assertEquals(1, noSeries.scrollItemOf(NovelAnchor(2, 0)))
    }

    @Test
    fun `본문이 비어 있어도 빈 페이지 한 장을 돌려준다`() {
        val pages = NovelPaginator.paginate(
            blocks = NovelContent(null, "", emptyList()).blocks(NovelBlockSpacing()),
            widthPx = 300f,
            heightPx = 100f,
            metrics = fakeMetrics()
        )
        assertEquals(1, pages.count)
        assertEquals(0, pages.pageOf(NovelAnchor(0, 0)))
        assertEquals(NovelAnchor(0, 0), pages.anchorOf(0))
    }

    @Test
    fun `본문 문단이 없는 화는 마지막 페이지에 안내를 그린다`() {
        val content = NovelContent(series = "어떤 작품", title = "3화", paragraphs = emptyList())
        val pages = NovelPaginator.paginate(
            blocks = content.blocks(NovelBlockSpacing(ruleHeightPx = 1f)),
            widthPx = 300f,
            heightPx = 200f,
            metrics = fakeMetrics()
        )
        assertEquals(1, pages.count)
        // 제목·구분선 블록은 올라가므로 블록이 비어 있지는 않다 — 그래도 본문은 없는 화다.
        assertTrue(pages.pages[0].blocks.isNotEmpty())
        assertFalse(pages.hasParagraphs)
        assertTrue(pages.showsEmptyBodyNotice(0))
    }

    @Test
    fun `문단이 있는 화에는 본문 없음 안내를 그리지 않는다`() {
        val content = NovelContent(series = null, title = "3화", paragraphs = listOf("본문입니다"))
        // 제목이 첫 페이지를 다 채우고 구분선이 다음 페이지에 홀로 올라가도, 문단이 있는 화다.
        val pages = NovelPaginator.paginate(
            blocks = content.blocks(NovelBlockSpacing(ruleHeightPx = 1f)),
            widthPx = 300f,
            heightPx = 20f,
            metrics = fakeMetrics()
        )
        assertTrue(pages.count >= 2)
        assertTrue(pages.pages[0].blocks.none { it.kind == NovelBlockKind.PARAGRAPH })
        assertTrue(pages.hasParagraphs)
        for (index in 0 until pages.count) {
            assertFalse(pages.showsEmptyBodyNotice(index))
        }
    }

    @Test
    fun `본문 머리가 여러 페이지에 걸쳐도 안내는 마지막 페이지에만 그린다`() {
        // 제목이 길어 두 페이지에 나뉘는 빈 화.
        val content = NovelContent(series = "어떤 작품", title = "가".repeat(30), paragraphs = emptyList())
        val pages = NovelPaginator.paginate(
            blocks = content.blocks(NovelBlockSpacing(ruleHeightPx = 1f)),
            widthPx = 300f,
            heightPx = 40f,
            metrics = fakeMetrics()
        )
        assertTrue(pages.count >= 2)
        assertFalse(pages.hasParagraphs)
        assertFalse(pages.showsEmptyBodyNotice(0))
        assertTrue(pages.showsEmptyBodyNotice(pages.count - 1))
    }

    @Test
    fun `구분선만 올라간 페이지도 그 자리로 다시 찾을 수 있다`() {
        val blocks = listOf(
            NovelBlock(kind = NovelBlockKind.TITLE, text = "제목"),
            NovelBlock(kind = NovelBlockKind.RULE, heightPx = 1f),
            NovelBlock(kind = NovelBlockKind.PARAGRAPH, text = "가".repeat(10), paragraphIndex = 0)
        )
        // 높이 20px: 제목만 첫 페이지, 구분선은 다음 페이지에 홀로, 문단은 그다음 페이지.
        val pages = NovelPaginator.paginate(blocks, widthPx = 300f, heightPx = 20f, metrics = fakeMetrics())
        assertEquals(3, pages.count)
        assertEquals(NovelBlockKind.RULE, pages.pages[1].blocks.single().kind)
        // 글자 없는 블록만 있는 페이지도 자기 자리(다음 페이지가 아닌)를 돌려줘야 한다.
        assertEquals(1, pages.pageOf(NovelAnchor(1, 0)))
        assertEquals(2, pages.pageOf(NovelAnchor(2, 0)))
    }

    @Test
    fun `한 줄이 페이지보다 커도 그 줄을 잃지 않는다`() {
        val pages = NovelPaginator.paginate(
            blocks = listOf(paragraph("0123456789abcdefghij")), // 2줄
            widthPx = 300f,
            heightPx = 10f,
            metrics = fakeMetrics(lineHeightPx = 20f)
        )
        assertEquals(2, pages.count)
        assertEquals("0123456789", pages.pages[0].blocks.single().text)
        assertEquals("abcdefghij", pages.pages[1].blocks.single().text)
    }
}
