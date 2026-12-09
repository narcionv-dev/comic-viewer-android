package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.HalfSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 반반 보기 한 쪽의 측정·배치 계산 테스트.
 *
 * `HalfPageImage`는 이 값 그대로 자식을 `Constraints.fixed`로 재고 `placeRelative`로 놓는다.
 * 예전에는 `Modifier.width(두 배)`를 썼는데, 부모의 최대 너비가 한 쪽 너비라 그 값으로 잘려서
 * 왼쪽은 한 장이 쪼개지지 않고 오른쪽은 빈 화면이 됐다. 그래서 여기서 "자식 너비는 정확히
 * 두 배", "배치는 0 / -한 쪽 너비"를 고정한다.
 */
class HalfPageGeometryTest {

    private val width = 1080
    private val height = 1920

    @Test
    fun `나누는 반쪽의 자식 너비는 컨테이너의 정확히 두 배다`() {
        assertEquals(2160, HalfPageGeometry.childWidthPx(HalfSide.LEFT, width))
        assertEquals(2160, HalfPageGeometry.childWidthPx(HalfSide.RIGHT, width))
        // 나누지 않는 페이지는 한 장 그대로다.
        assertEquals(1080, HalfPageGeometry.childWidthPx(HalfSide.FULL, width))

        // 화면 크기가 달라도 언제나 두 배.
        for (w in listOf(1, 320, 720, 1080, 1440, 2160)) {
            assertEquals(w * 2, HalfPageGeometry.childWidthPx(HalfSide.LEFT, w))
            assertEquals(w * 2, HalfPageGeometry.childWidthPx(HalfSide.RIGHT, w))
        }
    }

    @Test
    fun `자식 높이는 컨테이너 높이와 같다`() {
        assertEquals(1920, HalfPageGeometry.childHeightPx(height))
        assertEquals(0, HalfPageGeometry.childHeightPx(0))
    }

    @Test
    fun `왼쪽 반쪽은 밀지 않고 오른쪽 반쪽은 컨테이너 너비만큼 왼쪽으로 민다`() {
        assertEquals(0, HalfPageGeometry.childOffsetXPx(HalfSide.LEFT, width))
        assertEquals(-1080, HalfPageGeometry.childOffsetXPx(HalfSide.RIGHT, width))
        assertEquals(0, HalfPageGeometry.childOffsetXPx(HalfSide.FULL, width))
    }

    @Test
    fun `프레임 - 왼쪽 반쪽은 두 배 너비를 왼쪽 끝에서부터 그린다`() {
        val frame = HalfPageGeometry.frame(HalfSide.LEFT, width, height)
        assertEquals(HalfPageFrame(childWidthPx = 2160, childHeightPx = 1920, childOffsetXPx = 0), frame)
    }

    @Test
    fun `프레임 - 오른쪽 반쪽은 두 배 너비를 컨테이너 너비만큼 밀어 뒤 절반을 보여 준다`() {
        val frame = HalfPageGeometry.frame(HalfSide.RIGHT, width, height)
        assertEquals(HalfPageFrame(childWidthPx = 2160, childHeightPx = 1920, childOffsetXPx = -1080), frame)
        // 자식이 부모보다 넓어야만 뒤 절반이 화면 폭만큼 남는다(예전 버그: 폭이 잘려 빈 화면).
        assertTrue(frame.childWidthPx - width == width)
    }

    @Test
    fun `자식에서 보이는 구간은 왼쪽이 앞 절반 오른쪽이 뒤 절반이다`() {
        assertEquals(0 until 1080, HalfPageGeometry.visibleChildRangePx(HalfSide.LEFT, width))
        assertEquals(1080 until 2160, HalfPageGeometry.visibleChildRangePx(HalfSide.RIGHT, width))
        assertEquals(0 until width, HalfPageGeometry.visibleChildRangePx(HalfSide.FULL, width))
        assertEquals(IntRange.EMPTY, HalfPageGeometry.visibleChildRangePx(HalfSide.LEFT, 0))
    }

    @Test
    fun `좌우 반쪽은 겹치지 않고 둘을 합치면 두 배 너비 전체다`() {
        for (w in listOf(1, 540, 1080, 2560)) {
            val left = HalfPageGeometry.visibleChildRangePx(HalfSide.LEFT, w)
            val right = HalfPageGeometry.visibleChildRangePx(HalfSide.RIGHT, w)
            assertEquals(w, left.last - left.first + 1)
            assertEquals(w, right.last - right.first + 1)
            assertEquals(left.last + 1, right.first)
            assertEquals(0, left.first)
            assertEquals(w * 2 - 1, right.last)
        }
    }

    @Test
    fun `음수나 0 크기에서도 값을 망가뜨리지 않는다`() {
        assertEquals(0, HalfPageGeometry.childWidthPx(HalfSide.LEFT, -10))
        assertEquals(0, HalfPageGeometry.childOffsetXPx(HalfSide.RIGHT, -10))
        assertEquals(HalfPageFrame(0, 0, 0), HalfPageGeometry.frame(HalfSide.RIGHT, -10, -10))
    }
}
