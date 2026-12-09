package com.kkabi.comicviewer.ui.viewer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * "다 봤다" 표시(저장본 자동 삭제의 [ChapterViewGuard.shouldNoteViewed]) 가드 검증.
 *
 * 저장본을 다시 열면 복원 위치가 이미 마지막 페이지인 경우가 많은데, 그때 손대지도 않았는데
 * 표시되면 화를 벗어나는 순간 저장본이 지워진다. 그래서 세 조건이 모두 맞을 때만 표시한다.
 */
class ChapterViewGuardTest {

    @Test
    fun `복원 직후 마지막 페이지여도 손대기 전에는 표시하지 않는다`() {
        assertFalse(
            ChapterViewGuard.shouldNoteViewed(
                restored = true,
                atEnd = true,
                userInteracted = false
            )
        )
        // 복원이 끝나기 전에도 판단하지 않는다.
        assertFalse(
            ChapterViewGuard.shouldNoteViewed(
                restored = false,
                atEnd = true,
                userInteracted = true
            )
        )
    }

    @Test
    fun `마지막 페이지에서 사용자가 스크롤하거나 탭하면 표시한다`() {
        assertTrue(
            ChapterViewGuard.shouldNoteViewed(
                restored = true,
                atEnd = true,
                userInteracted = true
            )
        )
    }

    @Test
    fun `손을 대도 마지막 페이지가 아니면 표시하지 않는다`() {
        assertFalse(
            ChapterViewGuard.shouldNoteViewed(
                restored = true,
                atEnd = false,
                userInteracted = true
            )
        )
    }

    @Test
    fun `완독 표시는 다음 화가 없을 때만 한다`() {
        assertTrue(
            ChapterViewGuard.shouldMarkFinished(
                restored = true,
                atEnd = true,
                userInteracted = true,
                hasNext = false
            )
        )
        assertFalse(
            ChapterViewGuard.shouldMarkFinished(
                restored = true,
                atEnd = true,
                userInteracted = true,
                hasNext = true
            )
        )
        // 손대기 전(복원 직후)에는 완독으로도 남기지 않는다.
        assertFalse(
            ChapterViewGuard.shouldMarkFinished(
                restored = true,
                atEnd = true,
                userInteracted = false,
                hasNext = false
            )
        )
    }
}
