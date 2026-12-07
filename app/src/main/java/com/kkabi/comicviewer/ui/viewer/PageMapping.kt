package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.HalfPage
import com.kkabi.comicviewer.core.HalfSplitHelper

/**
 * 보기 모드마다 다른 "페이지 번호"와 원본 "이미지 번호"를 서로 바꾸는 순수 계산.
 *
 * 뷰어는 모드를 바꿔도 읽던 자리를 유지해야 하고, 이어보기 위치는 모드와 상관없이
 * **원본 이미지 번호**로 저장한다. 그래서 그 변환만 따로 떼어 두고 단위 테스트로 고정한다.
 *
 * 반반 모드의 좌/우 분할 자체는 코어의 [HalfSplitHelper]가 계산하므로 여기서 다시 만들지 않는다.
 */
object PageMapping {

    /** 가로 2장 모드에서 이미지 [imageCount]장이 만드는 묶음(스프레드) 수. */
    fun spreadCount(imageCount: Int): Int = if (imageCount <= 0) 0 else (imageCount + 1) / 2

    /** 이미지 [imageIndex]가 들어 있는 스프레드 번호. */
    fun spreadIndexOf(imageIndex: Int): Int = if (imageIndex <= 0) 0 else imageIndex / 2

    /** 스프레드 [spreadIndex]의 첫 이미지 번호. */
    fun firstImageOf(spreadIndex: Int): Int = if (spreadIndex <= 0) 0 else spreadIndex * 2

    /** 모드별 페이지(화면 단위) 수. */
    fun pageCount(mode: ReaderMode, imageCount: Int, halfPages: List<HalfPage>): Int = when (mode) {
        ReaderMode.WEBTOON, ReaderMode.SINGLE -> imageCount.coerceAtLeast(0)
        ReaderMode.DOUBLE -> spreadCount(imageCount)
        ReaderMode.SPLIT -> halfPages.size
    }

    /**
     * 이미지 [imageIndex]를 보여 주는 페이지 번호.
     *
     * 반반 모드에서 [preferLastHalf]가 true면 그 이미지의 마지막 반쪽(읽던 쪽)으로 맞춘다.
     * 찾지 못하면 [clamp]로 0 이상으로 맞춘다.
     */
    fun pageOf(
        mode: ReaderMode,
        imageIndex: Int,
        halfPages: List<HalfPage> = emptyList(),
        preferLastHalf: Boolean = false
    ): Int {
        val safeIndex = imageIndex.coerceAtLeast(0)
        val page = when (mode) {
            ReaderMode.WEBTOON, ReaderMode.SINGLE -> safeIndex
            ReaderMode.DOUBLE -> spreadIndexOf(safeIndex)
            ReaderMode.SPLIT -> HalfSplitHelper.pageForImage(halfPages, safeIndex, preferLastHalf)
        }
        return page.coerceAtLeast(0)
    }

    /** 페이지 [page]가 보여 주는 첫 이미지 번호(이어보기 저장용). */
    fun imageOf(mode: ReaderMode, page: Int, halfPages: List<HalfPage> = emptyList()): Int {
        val safePage = page.coerceAtLeast(0)
        return when (mode) {
            ReaderMode.WEBTOON, ReaderMode.SINGLE -> safePage
            ReaderMode.DOUBLE -> firstImageOf(safePage)
            ReaderMode.SPLIT -> HalfSplitHelper.imageIndexOf(halfPages, safePage).coerceAtLeast(0)
        }
    }

    /** 페이지 번호를 [count]개 범위 안으로 당긴다. */
    fun clamp(page: Int, count: Int): Int =
        if (count <= 0) 0 else page.coerceIn(0, count - 1)
}
