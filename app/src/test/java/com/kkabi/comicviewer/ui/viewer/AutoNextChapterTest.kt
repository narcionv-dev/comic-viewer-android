package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.ui.i18n.ChineseStrings
import com.kkabi.comicviewer.ui.i18n.EnglishStrings
import com.kkabi.comicviewer.ui.i18n.KoreanStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 다음 화 자동 넘김의 조건 테스트.
 *
 * 맨 아래/마지막 페이지에서 언제 다음 화를 열고, 언제 열지 않는지(가드·범위·마지막 화)를
 * 안드로이드 없이 JVM에서 그대로 확인한다.
 */
class AutoNextChapterTest {

    // ---------------------------------------------------------- 세로 웹툰

    @Test
    fun `웹툰은 복원이 끝나고 맨 아래에 있을 때만 다음 화를 연다`() {
        // 이어보기 복원 전에는 판단하지 않는다.
        assertFalse(AutoNextChapter.isHoldingAtEnd(restored = false, canScrollForward = false, lastItemVisible = true))
        // 아직 내려갈 곳이 남아 있으면 맨 아래가 아니다.
        assertFalse(AutoNextChapter.isHoldingAtEnd(restored = true, canScrollForward = true, lastItemVisible = true))
        // 마지막 항목까지 보이지 않으면 맨 아래가 아니다.
        assertFalse(AutoNextChapter.isHoldingAtEnd(restored = true, canScrollForward = false, lastItemVisible = false))
        assertTrue(AutoNextChapter.isHoldingAtEnd(restored = true, canScrollForward = false, lastItemVisible = true))
    }

    @Test
    fun `다음 화가 없거나 이미 열었거나 여는 중이면 다시 부르지 않는다`() {
        assertTrue(AutoNextChapter.canOpenNext(hasNext = true, alreadyOpened = false, loading = false))
        assertFalse(AutoNextChapter.canOpenNext(hasNext = false, alreadyOpened = false, loading = false))
        // 화당 1회: 맨 아래에 계속 머물러도 두 번 열지 않는다.
        assertFalse(AutoNextChapter.canOpenNext(hasNext = true, alreadyOpened = true, loading = false))
        // 여는 중에는 겹쳐 부르지 않는다.
        assertFalse(AutoNextChapter.canOpenNext(hasNext = true, alreadyOpened = false, loading = true))
    }

    @Test
    fun `웹툰 푸터는 다음 화가 있을 때만 붙는다`() {
        assertTrue(AutoNextChapter.footerVisible(hasNext = true))
        assertFalse(AutoNextChapter.footerVisible(hasNext = false))
    }

    @Test
    fun `복원 직후에는 사용자가 손을 대기 전까지 자동 넘김이 발동하지 않는다`() {
        // 짧은 화(한 화면에 다 들어오는 화)나 이미 본 화를 다시 열면 처음부터 맨 아래다.
        // 그때도 아직 손대지 않았으면 900ms 자동 넘김을 발동하지 않는다.
        assertFalse(
            AutoNextChapter.isHoldingAtEnd(
                restored = true,
                canScrollForward = false,
                lastItemVisible = true,
                userInteracted = false
            )
        )
        // 사용자가 스크롤·탭·드래그를 하면 그때부터 맨 아래인지 판단한다.
        assertTrue(
            AutoNextChapter.isHoldingAtEnd(
                restored = true,
                canScrollForward = false,
                lastItemVisible = true,
                userInteracted = true
            )
        )
        // 복원이 끝나지 않았으면 손을 대도 넘기지 않는다.
        assertFalse(
            AutoNextChapter.isHoldingAtEnd(
                restored = false,
                canScrollForward = false,
                lastItemVisible = true,
                userInteracted = true
            )
        )
    }

    @Test
    fun `마지막 화에서는 넘길 곳이 없으니 가만히 머물러도 안내하지 않는다`() {
        // 자동 넘김은 다음 화가 있을 때만 발동한다(마지막 화 안내는 직접 탭·당김에서만).
        assertFalse(AutoNextChapter.canOpenNext(hasNext = false, alreadyOpened = false, loading = false))
        assertEquals(
            AutoNextChapter.TapAction.ANNOUNCE_LAST,
            AutoNextChapter.tapAction(target = 5, pageCount = 5, hasNext = false)
        )
    }

    @Test
    fun `맨 아래에 머무는 시간은 900ms다`() {
        assertEquals(900L, AutoNextChapter.DWELL_MILLIS)
    }

    // ---------------------------------------------------------- 페이지 모드

    @Test
    fun `페이지 탭은 좌우 가장자리와 가운데를 구분한다`() {
        // 폭 300 → 세 구역 0~100 / 100~200 / 200~300
        assertEquals(2, AutoNextChapter.tapTarget(x = 250f, page = 1, third = 100f, reversed = false))
        assertEquals(0, AutoNextChapter.tapTarget(x = 50f, page = 1, third = 100f, reversed = false))
        assertEquals(null, AutoNextChapter.tapTarget(x = 150f, page = 1, third = 100f, reversed = false))
    }

    @Test
    fun `일본 만화 방향에서는 왼쪽이 다음 페이지다`() {
        assertEquals(2, AutoNextChapter.tapTarget(x = 50f, page = 1, third = 100f, reversed = true))
        assertEquals(0, AutoNextChapter.tapTarget(x = 250f, page = 1, third = 100f, reversed = true))
        assertEquals(null, AutoNextChapter.tapTarget(x = 150f, page = 1, third = 100f, reversed = true))
    }

    @Test
    fun `반반 보기는 일본 만화 순서로 넘겨도 좌우 탭 방향을 뒤집지 않는다`() {
        // 반반 보기(SPLIT)는 반쪽 페이지가 이미 읽는 순서대로 늘어서 있다(RIGHT → LEFT).
        // 좌우 탭까지 뒤집으면 넘김이 거꾸로 느껴지므로 한국 만화와 같이 둔다.
        assertFalse(AutoNextChapter.tapReversed(ReaderMode.SPLIT, reversed = true))
        assertFalse(AutoNextChapter.tapReversed(ReaderMode.SPLIT, reversed = false))
        // 2장 보기·1장 보기는 일본 만화 방향을 그대로 따른다.
        assertTrue(AutoNextChapter.tapReversed(ReaderMode.DOUBLE, reversed = true))
        assertTrue(AutoNextChapter.tapReversed(ReaderMode.SINGLE, reversed = true))
        assertFalse(AutoNextChapter.tapReversed(ReaderMode.DOUBLE, reversed = false))
        assertFalse(AutoNextChapter.tapReversed(ReaderMode.SINGLE, reversed = false))
    }

    @Test
    fun `반반 보기 일본 만화 순서에서도 오른쪽 탭이 다음 페이지다`() {
        val reversed = AutoNextChapter.tapReversed(ReaderMode.SPLIT, reversed = true)
        // 폭 300 → 세 구역 0~100 / 100~200 / 200~300, 오른쪽=다음 · 왼쪽=이전 · 가운데=바 토글
        assertEquals(2, AutoNextChapter.tapTarget(x = 250f, page = 1, third = 100f, reversed = reversed))
        assertEquals(0, AutoNextChapter.tapTarget(x = 50f, page = 1, third = 100f, reversed = reversed))
        assertEquals(null, AutoNextChapter.tapTarget(x = 150f, page = 1, third = 100f, reversed = reversed))
        // 마지막 페이지에서 오른쪽을 계속 탭하면 다음 화로 넘어간다(넘기는 방식도 그대로).
        assertEquals(
            AutoNextChapter.TapAction.OPEN_NEXT,
            AutoNextChapter.tapAction(
                AutoNextChapter.tapTarget(x = 250f, page = 4, third = 100f, reversed = reversed),
                pageCount = 5,
                hasNext = true
            )
        )
        // 첫 페이지에서 왼쪽 탭은 아무 일도 하지 않는다.
        assertEquals(
            AutoNextChapter.TapAction.NONE,
            AutoNextChapter.tapAction(
                AutoNextChapter.tapTarget(x = 50f, page = 0, third = 100f, reversed = reversed),
                pageCount = 5,
                hasNext = true
            )
        )
    }

    @Test
    fun `마지막 페이지를 넘어서면 다음 화로 가고 없으면 마지막 화를 알린다`() {
        val pageCount = 5
        val last = pageCount - 1

        // 가운데 탭은 바 토글(다음 화와 무관).
        assertEquals(
            AutoNextChapter.TapAction.TOGGLE_BARS,
            AutoNextChapter.tapAction(null, pageCount, hasNext = true)
        )
        // 마지막 페이지 앞에서는 그냥 페이지 이동.
        assertEquals(
            AutoNextChapter.TapAction.PAGE,
            AutoNextChapter.tapAction(last - 1 + 1, pageCount, hasNext = true)
        )
        // 마지막 페이지에서 다음 방향(target = pageCount)
        assertEquals(
            AutoNextChapter.TapAction.OPEN_NEXT,
            AutoNextChapter.tapAction(pageCount, pageCount, hasNext = true)
        )
        // 다음 화가 없으면 안내만 한다.
        assertEquals(
            AutoNextChapter.TapAction.ANNOUNCE_LAST,
            AutoNextChapter.tapAction(pageCount, pageCount, hasNext = false)
        )
        // 첫 페이지에서 이전 방향은 아무 일도 하지 않는다.
        assertEquals(
            AutoNextChapter.TapAction.NONE,
            AutoNextChapter.tapAction(-1, pageCount, hasNext = true)
        )
        // 우→좌(일본 만화)에서도 마지막 페이지의 다음 방향은 왼쪽 탭 → target = pageCount
        val targetReversed = AutoNextChapter.tapTarget(x = 20f, page = last, third = 100f, reversed = true)
        assertEquals(pageCount, targetReversed)
        assertEquals(
            AutoNextChapter.TapAction.OPEN_NEXT,
            AutoNextChapter.tapAction(targetReversed, pageCount, hasNext = true)
        )
    }

    @Test
    fun `마지막 페이지에서 더 밀면 다음 화로 넘긴다`() {
        assertTrue(AutoNextChapter.isForwardPull(canScrollForward = false, pullPx = 48f, thresholdPx = 48f))
        assertTrue(AutoNextChapter.isForwardPull(canScrollForward = false, pullPx = 90f, thresholdPx = 48f))
        // 아직 넘길 페이지가 남아 있으면 페이지 넘김이 먼저다.
        assertFalse(AutoNextChapter.isForwardPull(canScrollForward = true, pullPx = 200f, thresholdPx = 48f))
        // 기준에 못 미치는 짧은 끌기는 무시한다.
        assertFalse(AutoNextChapter.isForwardPull(canScrollForward = false, pullPx = 12f, thresholdPx = 48f))
        // 기준이 0이면 아무 끌기에도 반응하므로 막는다.
        assertFalse(AutoNextChapter.isForwardPull(canScrollForward = false, pullPx = 100f, thresholdPx = 0f))
    }

    // ---------------------------------------------------------- 문구

    @Test
    fun `새 문구는 한국어 기본값이 비어 있지 않고 다른 언어에서도 그대로 쓰인다`() {
        assertEquals("다음 화로 넘어갑니다…", KoreanStrings.autoNextHint)
        assertEquals("탭하면 바로 넘어가요", KoreanStrings.autoNextTap)
        assertTrue(KoreanStrings.autoNextLoading.isNotBlank())
        assertTrue(KoreanStrings.lastChapter.isNotBlank())

        // English/中文 생성자는 새 문구를 넘기지 않으므로 한국어 기본값을 그대로 쓴다.
        assertEquals(KoreanStrings.autoNextHint, EnglishStrings.autoNextHint)
        assertEquals(KoreanStrings.autoNextHint, ChineseStrings.autoNextHint)
        assertEquals(KoreanStrings.lastChapter, EnglishStrings.lastChapter)
    }
}
