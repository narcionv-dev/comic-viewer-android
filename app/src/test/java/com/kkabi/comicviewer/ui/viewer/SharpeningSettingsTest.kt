package com.kkabi.comicviewer.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 화면 선명화 단계의 **영속 저장** 검증.
 *
 * 설정 시트에서 고른 단계는 기기에 저장돼, 뷰어를 나갔다 들어오거나 앱을 다시 켜도 그대로여야 한다.
 * 안드로이드 `Context` 대신 [FakeSharedPreferences]를 넣어 실제로 무엇이 남는지까지 확인한다.
 */
class SharpeningSettingsTest {

    private val prefs = FakeSharedPreferences()

    /** 앱을 새로 켤 때처럼 같은 저장소로 새 인스턴스를 만든다. */
    private fun newSettings() = SharpeningSettings(prefs)

    @Test
    fun `저장된 값이 없으면 보통으로 읽는다`() {
        assertEquals(SharpeningLevel.NORMAL, newSettings().currentLevel())
    }

    @Test
    fun `고른 단계가 저장되고 새 인스턴스에서도 같은 값이 읽힌다`() {
        SharpeningLevel.entries.forEach { level ->
            newSettings().setLevel(level)

            // 앱을 다시 켠 것처럼 새 인스턴스로 읽어도 같은 값이어야 한다.
            assertEquals(level, newSettings().currentLevel())
        }
    }

    @Test
    fun `끔도 그대로 저장된다`() {
        newSettings().setLevel(SharpeningLevel.OFF)

        assertEquals(SharpeningLevel.OFF, newSettings().currentLevel())
        assertEquals("OFF", prefs.getString(SharpeningSettings.KEY, null))
    }

    @Test
    fun `알 수 없는 값이 저장돼 있으면 보통으로 읽는다`() {
        prefs.edit().putString(SharpeningSettings.KEY, "ULTRA").apply()

        assertEquals(SharpeningLevel.NORMAL, newSettings().currentLevel())
    }

    @Test
    fun `저장 파일과 키는 코어 스위치와 같은 곳을 쓴다`() {
        assertEquals("kkabi_reader", SharpeningSettings.PREFERENCES_NAME)
        assertEquals("reader_sharpening_level", SharpeningSettings.KEY)
    }

    @Test
    fun `단계 이름을 문자열로 저장한다`() {
        newSettings().setLevel(SharpeningLevel.STRONG)

        assertEquals("STRONG", prefs.getString(SharpeningSettings.KEY, null))
        assertNull(prefs.getString("image_sharpening", null))
    }
}
