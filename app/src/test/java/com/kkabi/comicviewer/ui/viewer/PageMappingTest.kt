package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.core.HalfSide
import com.kkabi.comicviewer.core.HalfSplitHelper
import com.kkabi.comicviewer.core.ImageSize
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 모드별 페이지 ↔ 이미지 번호 변환 테스트.
 *
 * 이어보기 위치는 모드와 상관없이 원본 이미지 번호로 저장되므로,
 * 모드를 바꿔도 읽던 자리가 어긋나지 않아야 한다.
 */
class PageMappingTest {

    private val portrait = ImageSize(800, 1200)
    private val wide = ImageSize(1600, 1100)

    // 0,1: 세로 이미지 / 2: 양면 스캔(가로가 넓음) / 3: 세로 이미지
    private val sizes = listOf<ImageSize?>(portrait, portrait, wide, portrait)
    private val halfPagesLr = HalfSplitHelper.pages(4, sizes, HalfOrder.LR)
    private val halfPagesRl = HalfSplitHelper.pages(4, sizes, HalfOrder.RL)

    @Test
    fun `가로 2장 모드는 두 장을 한 페이지로 묶는다`() {
        assertEquals(2, PageMapping.spreadCount(4))
        assertEquals(3, PageMapping.spreadCount(5))
        assertEquals(0, PageMapping.spreadCount(0))

        assertEquals(0, PageMapping.spreadIndexOf(0))
        assertEquals(0, PageMapping.spreadIndexOf(1))
        assertEquals(1, PageMapping.spreadIndexOf(2))
        assertEquals(2, PageMapping.spreadIndexOf(4))
        assertEquals(4, PageMapping.firstImageOf(2))
    }

    @Test
    fun `모드별 페이지 수`() {
        assertEquals(4, PageMapping.pageCount(ReaderMode.WEBTOON, 4, halfPagesLr))
        assertEquals(4, PageMapping.pageCount(ReaderMode.SINGLE, 4, halfPagesLr))
        assertEquals(2, PageMapping.pageCount(ReaderMode.DOUBLE, 4, halfPagesLr))
        // 반반: 세로 3장 + 양면 1장(좌/우) = 5
        assertEquals(5, PageMapping.pageCount(ReaderMode.SPLIT, 4, halfPagesLr))
    }

    @Test
    fun `가로 2장 모드에서 페이지와 이미지가 서로 맞는다`() {
        assertEquals(1, PageMapping.pageOf(ReaderMode.DOUBLE, 3))
        assertEquals(2, PageMapping.imageOf(ReaderMode.DOUBLE, 1))
        assertEquals(0, PageMapping.pageOf(ReaderMode.DOUBLE, 0))
        assertEquals(0, PageMapping.imageOf(ReaderMode.DOUBLE, 0))
    }

    @Test
    fun `가로 1장 모드는 페이지와 이미지가 같다`() {
        assertEquals(3, PageMapping.pageOf(ReaderMode.SINGLE, 3))
        assertEquals(3, PageMapping.imageOf(ReaderMode.SINGLE, 3))
    }

    @Test
    fun `반반 모드 좌우 분할과 좌에서 우 순서`() {
        assertEquals(5, halfPagesLr.size)
        assertEquals(HalfSide.FULL, halfPagesLr[0].side)
        assertEquals(HalfSide.FULL, halfPagesLr[1].side)
        assertEquals(2, halfPagesLr[2].imgIdx)
        assertEquals(HalfSide.LEFT, halfPagesLr[2].side)
        assertEquals(HalfSide.RIGHT, halfPagesLr[3].side)
        assertEquals(3, halfPagesLr[4].imgIdx)
        assertEquals(HalfSide.FULL, halfPagesLr[4].side)

        // 같은 이미지를 보던 자리로 돌아온다: 첫 반쪽 / 마지막 반쪽
        assertEquals(2, PageMapping.pageOf(ReaderMode.SPLIT, 2, halfPagesLr))
        assertEquals(3, PageMapping.pageOf(ReaderMode.SPLIT, 2, halfPagesLr, preferLastHalf = true))
        assertEquals(4, PageMapping.pageOf(ReaderMode.SPLIT, 3, halfPagesLr))

        // 페이지 → 이미지(저장용)
        assertEquals(0, PageMapping.imageOf(ReaderMode.SPLIT, 0, halfPagesLr))
        assertEquals(2, PageMapping.imageOf(ReaderMode.SPLIT, 2, halfPagesLr))
        assertEquals(2, PageMapping.imageOf(ReaderMode.SPLIT, 3, halfPagesLr))
        assertEquals(3, PageMapping.imageOf(ReaderMode.SPLIT, 4, halfPagesLr))
    }

    @Test
    fun `반반 모드 우에서 좌 순서는 같은 이미지의 반쪽 순서만 뒤집는다`() {
        assertEquals(5, halfPagesRl.size)
        assertEquals(HalfSide.RIGHT, halfPagesRl[2].side)
        assertEquals(HalfSide.LEFT, halfPagesRl[3].side)
        // 이미지 번호 자체는 그대로 유지된다(이어보기 키가 흔들리지 않게).
        assertEquals(2, halfPagesRl[2].imgIdx)
        assertEquals(2, halfPagesRl[3].imgIdx)
        assertEquals(2, PageMapping.pageOf(ReaderMode.SPLIT, 2, halfPagesRl))
        assertEquals(3, PageMapping.pageOf(ReaderMode.SPLIT, 2, halfPagesRl, preferLastHalf = true))
    }

    @Test
    fun `페이지 번호는 범위를 벗어나지 않는다`() {
        assertEquals(0, PageMapping.clamp(-3, 5))
        assertEquals(4, PageMapping.clamp(9, 5))
        assertEquals(2, PageMapping.clamp(2, 5))
        assertEquals(0, PageMapping.clamp(2, 0))
    }

    @Test
    fun `크기를 모르는 이미지는 나누지 않는다`() {
        val pages = HalfSplitHelper.pages(3, listOf(null, null, null), HalfOrder.LR)
        assertEquals(3, pages.size)
        assertEquals(3, PageMapping.pageCount(ReaderMode.SPLIT, 3, pages))
        assertEquals(2, PageMapping.pageOf(ReaderMode.SPLIT, 2, pages))
        assertEquals(2, PageMapping.imageOf(ReaderMode.SPLIT, 2, pages))
    }
}
