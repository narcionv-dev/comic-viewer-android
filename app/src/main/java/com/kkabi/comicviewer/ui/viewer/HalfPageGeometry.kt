package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.HalfSide

/**
 * 반반 보기 한 쪽을 그릴 때 "자식 그림을 얼마나 크게 재고, 어디에 놓을지"만 계산하는 순수 계산.
 *
 * 양면 스캔 이미지는 화면 두 배 너비로 그린 뒤 좌/우 반쪽만 잘라 보여 준다. 그래서 자식은
 * 컨테이너의 **정확히 두 배 너비**로 측정돼야 하고, 컨테이너 크기는 그 자식보다 작으므로
 * 일반 `Modifier.width()`로는 부모 제약에 눌려 잘린다(그래서 두 배 너비가 되지 않던 버그가 있었다).
 * 여기서 두 배 너비와 좌/우 위치를 값으로 먼저 정해 두고, 화면 쪽은 이 값을 그대로
 * 측정(`Constraints.fixed`)·배치(`placeRelative`)에 쓴다. 그래서 안드로이드 없이 단위 테스트로 고정한다.
 *
 * 좌표는 모두 픽셀이다.
 */
data class HalfPageFrame(
    /** 자식 그림의 측정 너비. 나누는 반쪽은 컨테이너 너비의 두 배, [HalfSide.FULL]은 컨테이너 너비. */
    val childWidthPx: Int,
    /** 자식 그림의 측정 높이. 컨테이너 높이와 같다. */
    val childHeightPx: Int,
    /** 자식 그림을 컨테이너 기준으로 밀 거리. LEFT는 0, RIGHT는 -컨테이너 너비. */
    val childOffsetXPx: Int
)

object HalfPageGeometry {

    /** 나누는 반쪽의 자식 너비 = 컨테이너 너비 × 2. [HalfSide.FULL]은 나누지 않으므로 컨테이너 너비. */
    fun childWidthPx(side: HalfSide, containerWidthPx: Int): Int {
        val width = containerWidthPx.coerceAtLeast(0)
        return if (side == HalfSide.FULL) width else width * 2
    }

    /** 자식 높이는 어느 쪽이든 컨테이너 높이와 같다. */
    fun childHeightPx(containerHeightPx: Int): Int = containerHeightPx.coerceAtLeast(0)

    /**
     * 자식을 컨테이너 왼쪽에서 얼마나 밀지.
     *
     * 왼쪽 반쪽은 그대로, 오른쪽 반쪽은 컨테이너 너비만큼 왼쪽으로 밀어 자식의 뒤 절반이 화면에 오게 한다.
     */
    fun childOffsetXPx(side: HalfSide, containerWidthPx: Int): Int =
        if (side == HalfSide.RIGHT) -containerWidthPx.coerceAtLeast(0) else 0

    /** [containerWidthPx]x[containerHeightPx] 자리에 [side]를 그릴 때의 측정·배치 값. */
    fun frame(side: HalfSide, containerWidthPx: Int, containerHeightPx: Int): HalfPageFrame =
        HalfPageFrame(
            childWidthPx = childWidthPx(side, containerWidthPx),
            childHeightPx = childHeightPx(containerHeightPx),
            childOffsetXPx = childOffsetXPx(side, containerWidthPx)
        )

    /**
     * 자식 그림 안에서 화면에 보이는 가로 구간(자식 좌표계).
     *
     * 왼쪽 반쪽은 앞 절반(`0..너비-1`), 오른쪽 반쪽은 뒤 절반(`너비..두 배 너비-1`)이 보인다.
     * 컨테이너가 비어 있으면 `IntRange.EMPTY`.
     */
    fun visibleChildRangePx(side: HalfSide, containerWidthPx: Int): IntRange {
        val width = containerWidthPx.coerceAtLeast(0)
        if (width <= 0) return IntRange.EMPTY
        val start = -childOffsetXPx(side, width)
        return start until (start + width)
    }
}
