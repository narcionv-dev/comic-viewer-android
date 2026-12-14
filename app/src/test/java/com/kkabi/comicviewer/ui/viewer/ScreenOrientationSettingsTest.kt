package com.kkabi.comicviewer.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 화면 방향 고정의 **영속 저장** 검증.
 *
 * 설정 시트에서 고른 방향은 기기에 저장돼, 다음 화를 열거나 앱을 다시 켜도 그대로여야 한다.
 * 안드로이드 `Context` 대신 [FakeSharedPreferences]를 넣어 실제로 무엇이 남는지까지 확인한다.
 */
class ScreenOrientationSettingsTest {

    private val prefs = FakeSharedPreferences()

    /** 앱을 새로 켤 때처럼 같은 저장소로 새 인스턴스를 만든다. */
    private fun newSettings() = ScreenOrientationSettings(prefs)

    @Test
    fun `저장된 값이 없으면 자동으로 읽는다`() {
        assertEquals(ScreenOrientation.AUTO, newSettings().current())
    }

    @Test
    fun `고른 방향이 저장되고 새 인스턴스에서도 같은 값이 읽힌다`() {
        ScreenOrientation.entries.forEach { orientation ->
            newSettings().set(orientation)

            // 앱을 다시 켠 것처럼 새 인스턴스로 읽어도 같은 값이어야 한다.
            assertEquals(orientation, newSettings().current())
        }
    }

    @Test
    fun `자동도 그대로 저장된다`() {
        newSettings().set(ScreenOrientation.PORTRAIT)
        newSettings().set(ScreenOrientation.AUTO)

        assertEquals(ScreenOrientation.AUTO, newSettings().current())
        assertEquals("AUTO", prefs.getString(ScreenOrientationSettings.KEY, null))
    }

    @Test
    fun `알 수 없는 값이 저장돼 있으면 자동으로 읽는다`() {
        prefs.edit().putString(ScreenOrientationSettings.KEY, "UPSIDE_DOWN").apply()

        assertEquals(ScreenOrientation.AUTO, newSettings().current())
    }

    @Test
    fun `저장 파일과 키는 자동 삭제·선명화 설정과 같은 곳을 쓴다`() {
        assertEquals("kkabi_reader", ScreenOrientationSettings.PREFERENCES_NAME)
        assertEquals("reader_screen_orientation", ScreenOrientationSettings.KEY)
        // 같은 파일을 쓰면서 키는 겹치지 않는다(선명화 설정을 덮어쓰지 않는다).
        assertEquals(SharpeningSettings.PREFERENCES_NAME, ScreenOrientationSettings.PREFERENCES_NAME)
        assertEquals(false, SharpeningSettings.KEY == ScreenOrientationSettings.KEY)
    }

    @Test
    fun `방향 이름을 문자열로 저장한다`() {
        newSettings().set(ScreenOrientation.LANDSCAPE)

        assertEquals("LANDSCAPE", prefs.getString(ScreenOrientationSettings.KEY, null))
    }
}
