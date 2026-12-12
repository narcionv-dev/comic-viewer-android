package com.kkabi.comicviewer.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 다음 화·새 화·재진입에서 읽기 모드가 어떻게 정해지는지([ReaderModePreference]) 검증.
 *
 * - 이번 실행에서 고른 모드가 있으면 그것
 * - 없으면 저장된 마지막 모드
 * - 그것도 없으면 홈 설정의 기본 모드
 */
class ReaderModePreferenceTest {

    @Test
    fun `이번 실행에서 고른 모드가 가장 먼저다`() {
        assertEquals(
            ReaderMode.SPLIT,
            ReaderModePreference.resolve(
                sessionMode = ReaderMode.SPLIT,
                lastMode = ReaderMode.DOUBLE,
                defaultMode = ReaderMode.WEBTOON
            )
        )
    }

    @Test
    fun `앱을 다시 켜 세션이 없으면 저장된 마지막 모드를 쓴다`() {
        assertEquals(
            ReaderMode.DOUBLE,
            ReaderModePreference.resolve(
                sessionMode = null,
                lastMode = ReaderMode.DOUBLE,
                defaultMode = ReaderMode.WEBTOON
            )
        )
    }

    @Test
    fun `저장된 모드도 없으면 기본 모드로 시작한다`() {
        assertEquals(
            ReaderMode.SINGLE,
            ReaderModePreference.resolve(
                sessionMode = null,
                lastMode = null,
                defaultMode = ReaderMode.SINGLE
            )
        )
    }

    @Test
    fun `고른 모드는 다음 화에서도 그대로 이어진다`() {
        val chosen = ReaderModePreference.resolve(ReaderMode.SPLIT, ReaderMode.WEBTOON, ReaderMode.WEBTOON)
        val nextChapter = ReaderModePreference.resolve(chosen, ReaderMode.SPLIT, ReaderMode.WEBTOON)

        assertEquals(ReaderMode.SPLIT, nextChapter)
    }
}
