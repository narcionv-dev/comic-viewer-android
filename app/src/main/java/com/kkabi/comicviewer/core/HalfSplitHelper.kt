package com.kkabi.comicviewer.core

/**
 * 이미지 한 장의 픽셀 크기.
 *
 * 화면(ui)은 Coil로 이미지를 받은 뒤 `drawable.intrinsicWidth/Height`를 [ImageSize]로 바꿔
 * [HalfSplitHelper.pages]에 넘기면 된다. 아직 크기를 모르면 null로 둔다.
 */
data class ImageSize(val width: Int, val height: Int) {
    val isValid: Boolean get() = width > 0 && height > 0
    val ratio: Float get() = if (height > 0) width.toFloat() / height else 0f
}

/** 반반 모드에서 한 장이 차지하는 가상 페이지의 한쪽. [FULL]은 나누지 않고 한 장으로 보는 경우. */
enum class HalfSide { LEFT, RIGHT, FULL }

/**
 * 반반 모드의 가상 페이지 하나. [imgIdx]는 원본 이미지 번호(0부터)다.
 *
 * 같은 이미지가 두 페이지로 나뉘면 `imgIdx`가 같고 [side]만 LEFT/RIGHT로 다르다.
 */
data class HalfPage(val imgIdx: Int, val side: HalfSide) {
    val isFull: Boolean get() = side == HalfSide.FULL
}

/**
 * 반쪽을 보는 순서. 한국 만화는 왼쪽부터([LR]), 일본 만화는 오른쪽부터([RL]) 읽는다.
 * [sides]는 한 장을 나눌 때 페이지를 놓는 순서다.
 */
enum class HalfOrder(val sides: List<HalfSide>) {
    LR(listOf(HalfSide.LEFT, HalfSide.RIGHT)),
    RL(listOf(HalfSide.RIGHT, HalfSide.LEFT));

    /** 반대 순서. 버튼 한 번으로 뒤집을 때 쓴다. */
    fun flipped(): HalfOrder = if (this == LR) RL else LR
}

/**
 * 반반 모드의 분할 계산만 담당하는 순수 코어 유틸리티. 안드로이드 API를 쓰지 않아 JVM 단위 테스트로 검증한다.
 *
 * 규칙(웹 미니앱 `web-comic-viewer`의 반반 모드와 같다):
 * - 가로가 세로보다 [SPLIT_RATIO](1.15)배 넘게 넓은 이미지만 "양면 스캔"으로 보고 좌/우 두 페이지로 나눈다.
 * - 세로로 긴 일반 웹툰 이미지는 나누지 않고 [HalfSide.FULL] 한 페이지로 둔다.
 * - 크기를 아직 모르는 이미지(null)는 나눌 수 없으므로 [HalfSide.FULL]로 둔다.
 *
 * 크기를 나중에 알게 되면 같은 입력으로 [pages]를 다시 만들어 목록을 갈아 끼우면 된다.
 */
object HalfSplitHelper {

    /** 가로가 세로의 이 배를 넘으면 양면 스캔 이미지로 본다. */
    const val SPLIT_RATIO = 1.15f

    /** [width]x[height]가 양면 스캔 이미지인지. 크기를 모르거나 0이면 false. */
    fun isWide(width: Int, height: Int): Boolean =
        width > 0 && height > 0 && width > height * SPLIT_RATIO

    /** [size]가 양면 스캔 이미지인지. null이면 false. */
    fun isWide(size: ImageSize?): Boolean = size != null && isWide(size.width, size.height)

    /**
     * 이미지 [count]장을 반반 모드의 가상 페이지 목록으로 바꾼다.
     *
     * [sizes]는 이미지 번호 순서대로의 크기이고, 모자라거나 null인 자리는 "아직 모름"으로 본다.
     * [order]는 나눈 이미지의 페이지 순서다(기본 [HalfOrder.LR] = 좌→우).
     */
    fun pages(
        count: Int,
        sizes: List<ImageSize?> = emptyList(),
        order: HalfOrder = HalfOrder.LR
    ): List<HalfPage> {
        if (count <= 0) return emptyList()
        val pages = ArrayList<HalfPage>(count * 2)
        for (imgIdx in 0 until count) {
            if (isWide(sizes.getOrNull(imgIdx))) {
                for (side in order.sides) pages.add(HalfPage(imgIdx, side))
            } else {
                pages.add(HalfPage(imgIdx, HalfSide.FULL))
            }
        }
        return pages
    }

    /** [pages]를 만들었을 때의 가상 페이지 수. 순서와 무관하다. */
    fun pageCount(count: Int, sizes: List<ImageSize?> = emptyList()): Int {
        if (count <= 0) return 0
        var total = 0
        for (imgIdx in 0 until count) total += if (isWide(sizes.getOrNull(imgIdx))) 2 else 1
        return total
    }

    /** 이미지 [imgIdx]가 처음 나오는 가상 페이지 번호. 없으면 -1. */
    fun firstPageOf(pages: List<HalfPage>, imgIdx: Int): Int =
        pages.indexOfFirst { it.imgIdx == imgIdx }

    /** 이미지 [imgIdx]가 마지막으로 나오는 가상 페이지 번호. 없으면 -1. */
    fun lastPageOf(pages: List<HalfPage>, imgIdx: Int): Int =
        pages.indexOfLast { it.imgIdx == imgIdx }

    /** 가상 페이지 [pageIdx]가 몇 번째 이미지인지. 범위 밖이면 -1. */
    fun imageIndexOf(pages: List<HalfPage>, pageIdx: Int): Int =
        pages.getOrNull(pageIdx)?.imgIdx ?: -1

    /**
     * 다른 보기(세로 보기·1장 보기)에서 보던 이미지 [imgIdx]로 이어 볼 때 맞출 가상 페이지 번호.
     * [preferLast]가 true면 그 이미지의 마지막 페이지(읽던 곳이 오른쪽 반쪽이었을 때), 아니면 첫 페이지.
     * 그 이미지가 없으면 -1.
     */
    fun pageForImage(pages: List<HalfPage>, imgIdx: Int, preferLast: Boolean = false): Int =
        if (preferLast) lastPageOf(pages, imgIdx) else firstPageOf(pages, imgIdx)

    /** 가상 페이지 [pageIdx]가 같은 이미지의 몇 번째 반쪽인지(0부터). 나누지 않은 페이지는 0. */
    fun sideIndexOf(pages: List<HalfPage>, pageIdx: Int): Int {
        val page = pages.getOrNull(pageIdx) ?: return 0
        if (page.isFull) return 0
        return pages.subList(0, pageIdx).count { it.imgIdx == page.imgIdx }
    }
}
