package com.kkabi.comicviewer.ui

import com.kkabi.comicviewer.ui.i18n.EnglishStrings
import com.kkabi.comicviewer.ui.i18n.KoreanStrings
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 화를 열지 못한 이유를 화면 문장으로 바꾸는 규칙.
 * 기본 문구는 코드에 박아 두지 않고 [com.kkabi.comicviewer.ui.i18n.UiStrings]에서 가져온다.
 */
class ReaderErrorTextTest {

    @Test
    fun `원인 문구가 있으면 그대로 보여 준다`() {
        val error = ReaderError.Detail("HTTP 503")
        assertEquals("HTTP 503", error.displayText(KoreanStrings))
    }

    @Test
    fun `원인 문구가 없으면 기본 문구를 쓴다`() {
        assertEquals(KoreanStrings.openFailed, ReaderError.ChapterOpenFailed.displayText(KoreanStrings))
        assertEquals(EnglishStrings.openFailed, ReaderError.ChapterOpenFailed.displayText(EnglishStrings))
    }

    @Test
    fun `기본 문구는 비어 있지 않다`() {
        assertEquals(true, KoreanStrings.openFailed.isNotBlank())
        assertEquals(true, KoreanStrings.imageRetry.isNotBlank())
    }
}
