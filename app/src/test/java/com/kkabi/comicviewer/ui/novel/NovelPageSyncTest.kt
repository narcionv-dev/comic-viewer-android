package com.kkabi.comicviewer.ui.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 스크롤 → 페이지 전환에서 읽던 자리를 지키는 규칙([NovelPageSync]) 검증.
 *
 * 재현하던 문제: 스크롤로 3번째 문단을 보다가 페이지 모드로 바꾸면, 페이지 리더가 읽던 자리로
 * 옮겨가기도 전에 pager가 내놓은 첫 값(0페이지)을 그대로 받아 자리가 1페이지로 덮였다.
 * [NovelPageSync.adopts]가 그 첫 값을 버리는지, [NovelPageSync.target]이 스크롤 항목의 자리를
 * 제 페이지로 옮기는지 확인한다.
 */
class NovelPageSyncTest {

    /** 폭은 무시하고 글자 수로 줄을 나누는 측정기([NovelPaginatorTest]와 같은 방식). */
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

    /** 작품명·제목·구분선 뒤에 한 줄짜리 문단이 이어지는 화. */
    private fun content(paragraphs: Int) = NovelContent(
        series = "어떤 작품",
        title = "3화",
        paragraphs = List(paragraphs) { "문단$it" + "0".repeat(5) }
    )

    private fun pages(content: NovelContent, heightPx: Float = 100f) = NovelPaginator.paginate(
        blocks = content.blocks(NovelBlockSpacing(ruleHeightPx = 1f)),
        widthPx = 300f,
        heightPx = heightPx,
        metrics = fakeMetrics()
    )

    @Test
    fun `스크롤에서 넘어온 자리는 그 문단이 있는 페이지를 가리킨다`() {
        val content = content(paragraphs = 6)
        val pages = pages(content)

        // 목록의 네 번째 항목(3) = 문단 인덱스 2 = 본문 블록 5.
        val anchor = content.anchorOfScrollItem(3)
        assertEquals(NovelAnchor(5, 0), anchor)
        val target = NovelPageSync.target(pages, anchor)
        assertTrue(target > 0)
        assertEquals(pages.pageOf(anchor), target)
        assertTrue(pages.pages[target].contains(anchor))
    }

    @Test
    fun `pager의 첫 값이 읽던 자리가 아니면 받지 않는다`() {
        // 리더가 만들어질 때 pager는 0페이지에서 시작하고, 읽던 자리는 3페이지다.
        assertFalse(NovelPageSync.adopts(first = true, page = 0, target = 3))
        // 이미 읽던 자리에서 시작했다면 받아들여도 자리가 바뀌지 않는다.
        assertTrue(NovelPageSync.adopts(first = true, page = 3, target = 3))
        // 두 번째부터는 사용자가 넘긴 페이지이므로 그대로 받는다.
        assertTrue(NovelPageSync.adopts(first = false, page = 0, target = 3))
        assertTrue(NovelPageSync.adopts(first = false, page = 4, target = 3))
    }

    @Test
    fun `페이지 수를 벗어난 자리는 마지막 페이지로 당긴다`() {
        val pages = pages(content(paragraphs = 6))
        assertTrue(pages.count > 1)
        assertEquals(pages.count - 1, NovelPageSync.target(pages, NovelAnchor(999, 0)))
    }

    @Test
    fun `페이지가 하나도 없어도 첫 페이지를 가리킨다`() {
        assertEquals(0, NovelPageSync.target(NovelPages(emptyList()), NovelAnchor.START))
    }
}
