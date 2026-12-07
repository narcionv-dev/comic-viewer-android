package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 반반 모드 분할 계산 검증. 안드로이드 API를 쓰지 않아 `testDebugUnitTest`에서 그대로 돈다.
 */
class HalfSplitHelperTest {

    @Test
    fun `가로가 세로의 115배를 넘는 이미지만 양면 스캔으로 본다`() {
        assertTrue(HalfSplitHelper.isWide(ImageSize(2000, 1000)))
        assertTrue(HalfSplitHelper.isWide(ImageSize(1600, 1200)))
        assertFalse(HalfSplitHelper.isWide(ImageSize(1000, 1500)))
        // 딱 1.15배(1150x1000)는 나누지 않는다. 넘어야 나눈다.
        assertFalse(HalfSplitHelper.isWide(ImageSize(1150, 1000)))
        assertTrue(HalfSplitHelper.isWide(ImageSize(1151, 1000)))
        assertFalse(HalfSplitHelper.isWide(ImageSize(0, 0)))
        assertFalse(HalfSplitHelper.isWide(null as ImageSize?))
    }

    @Test
    fun `양면 이미지는 좌우 두 페이지, 세로 이미지와 크기를 모르는 이미지는 한 페이지`() {
        val sizes = listOf(
            ImageSize(2000, 1000),  // 양면 스캔 → 두 페이지
            ImageSize(800, 1400),   // 세로 웹툰 → 한 페이지
            null                    // 아직 크기를 모름 → 한 페이지
        )

        val pages = HalfSplitHelper.pages(count = 3, sizes = sizes)

        assertEquals(
            listOf(
                HalfPage(0, HalfSide.LEFT),
                HalfPage(0, HalfSide.RIGHT),
                HalfPage(1, HalfSide.FULL),
                HalfPage(2, HalfSide.FULL)
            ),
            pages
        )
        assertEquals(4, HalfSplitHelper.pageCount(3, sizes))
    }

    @Test
    fun `우에서 좌로 읽는 만화는 오른쪽 반쪽이 먼저 온다`() {
        val pages = HalfSplitHelper.pages(
            count = 2,
            sizes = listOf(ImageSize(1800, 1000), ImageSize(900, 900)),
            order = HalfOrder.RL
        )

        assertEquals(
            listOf(
                HalfPage(0, HalfSide.RIGHT),
                HalfPage(0, HalfSide.LEFT),
                HalfPage(1, HalfSide.FULL)
            ),
            pages
        )
        assertEquals(HalfOrder.RL, HalfOrder.LR.flipped())
        assertEquals(HalfOrder.LR, HalfOrder.RL.flipped())
    }

    @Test
    fun `페이지와 원본 이미지 번호를 서로 찾을 수 있다`() {
        val pages = HalfSplitHelper.pages(
            count = 3,
            sizes = listOf(ImageSize(2000, 1000), null, ImageSize(1600, 1000))
        )

        assertEquals(0, HalfSplitHelper.firstPageOf(pages, 0))
        assertEquals(1, HalfSplitHelper.lastPageOf(pages, 0))
        assertEquals(2, HalfSplitHelper.firstPageOf(pages, 1))
        assertEquals(2, HalfSplitHelper.lastPageOf(pages, 1))
        assertEquals(3, HalfSplitHelper.firstPageOf(pages, 2))
        assertEquals(4, HalfSplitHelper.lastPageOf(pages, 2))

        assertEquals(0, HalfSplitHelper.imageIndexOf(pages, 0))
        assertEquals(0, HalfSplitHelper.imageIndexOf(pages, 1))
        assertEquals(1, HalfSplitHelper.imageIndexOf(pages, 2))
        assertEquals(2, HalfSplitHelper.imageIndexOf(pages, 3))

        // 범위를 벗어나면 -1
        assertEquals(-1, HalfSplitHelper.firstPageOf(pages, 9))
        assertEquals(-1, HalfSplitHelper.lastPageOf(pages, 9))
        assertEquals(-1, HalfSplitHelper.imageIndexOf(pages, 99))

        // 1장 보기에서 보던 이미지로 이어 볼 때 맞출 페이지
        assertEquals(3, HalfSplitHelper.pageForImage(pages, 2))
        assertEquals(4, HalfSplitHelper.pageForImage(pages, 2, preferLast = true))
        assertEquals(-1, HalfSplitHelper.pageForImage(pages, 7))
    }

    @Test
    fun `같은 이미지의 몇 번째 반쪽인지 알 수 있다`() {
        val pages = HalfSplitHelper.pages(
            count = 2,
            sizes = listOf(ImageSize(2000, 1000), ImageSize(1000, 2000))
        )

        assertEquals(0, HalfSplitHelper.sideIndexOf(pages, 0))
        assertEquals(1, HalfSplitHelper.sideIndexOf(pages, 1))
        assertEquals(0, HalfSplitHelper.sideIndexOf(pages, 2))
        assertEquals(0, HalfSplitHelper.sideIndexOf(pages, 99))
    }

    @Test
    fun `장수가 0이거나 크기 목록이 짧아도 안전하다`() {
        assertTrue(HalfSplitHelper.pages(count = 0).isEmpty())
        assertTrue(HalfSplitHelper.pages(count = -3).isEmpty())
        assertEquals(0, HalfSplitHelper.pageCount(0))

        // 크기 목록이 모자라면 모르는 이미지로 보고 한 페이지씩 둔다.
        val pages = HalfSplitHelper.pages(count = 3, sizes = listOf(ImageSize(2000, 1000)))
        assertEquals(4, pages.size)
        assertEquals(HalfSide.FULL, pages[2].side)
        assertEquals(HalfSide.FULL, pages[3].side)
    }
}
