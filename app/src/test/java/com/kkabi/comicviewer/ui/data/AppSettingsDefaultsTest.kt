package com.kkabi.comicviewer.ui.data

import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.ui.i18n.AppLanguage
import com.kkabi.comicviewer.ui.theme.ThemeMode
import com.kkabi.comicviewer.ui.viewer.ReaderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 앱 설정 기본값 검증.
 *
 * 탭 존 안내는 설정에서 직접 켜기 전에는 뷰어를 열 때 보이지 않아야 한다(기본 꺼짐).
 * 나머지 기본값은 화면 동작이 바뀌지 않도록 함께 고정한다.
 */
class AppSettingsDefaultsTest {

    @Test
    fun `탭 존 안내는 기본으로 꺼져 있다`() {
        assertFalse(AppSettings().tapZoneGuide)
    }

    @Test
    fun `탭 존 안내는 설정에서 켜고 끌 수 있다`() {
        val settings = AppSettings()
        assertTrue(settings.copy(tapZoneGuide = true).tapZoneGuide)
        // 켰다 꺼도 다른 설정은 그대로다.
        assertEquals(settings, settings.copy(tapZoneGuide = true).copy(tapZoneGuide = false))
    }

    @Test
    fun `다른 기본값은 그대로다`() {
        val settings = AppSettings()
        assertEquals(ThemeMode.SYSTEM, settings.themeMode)
        assertEquals(AppLanguage.KO, settings.language)
        assertEquals(ReaderMode.WEBTOON, settings.defaultMode)
        assertEquals(HalfOrder.LR, settings.splitOrder)
        assertEquals(0, settings.rotation)
        assertTrue(settings.hideSmallImages)
        assertFalse(settings.keepScreenOn)
    }
}
