package com.kkabi.comicviewer.ui.viewer

import android.content.pm.ActivityInfo
import com.kkabi.comicviewer.ui.i18n.ChineseStrings
import com.kkabi.comicviewer.ui.i18n.EnglishStrings
import com.kkabi.comicviewer.ui.i18n.KoreanStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 화면 방향 고정(자동·세로 고정·가로 고정)의 계약을 고정한다.
 *
 * - 액티비티에 넘기는 값: 자동은 `UNSPECIFIED`, 세로·가로는 강제 방향(센서·시스템 설정과 무관)
 * - 고정 판정([ScreenOrientation.isLocked])과 두 가지 이동 규칙
 *   ([next] 설정 시트 3단계 순환 · [quickToggle] HUD 빠른 버튼의 자동 ↔ 고정)
 * - 저장된 문자열 해석(모르는 값·빈 값 → 자동)
 * - 설정 문구가 비어 있지 않고 세 방향이 서로 다르게 보이는지
 */
class ScreenOrientationTest {

    @Test
    fun `자동은 시스템 기본이고 세로·가로는 강제 방향이다`() {
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, ScreenOrientation.AUTO.activityOrientation)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, ScreenOrientation.PORTRAIT.activityOrientation)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, ScreenOrientation.LANDSCAPE.activityOrientation)
    }

    @Test
    fun `세 방향의 액티비티 값은 서로 다르다`() {
        val values = ScreenOrientation.entries.map { it.activityOrientation }
        assertEquals("방향마다 액티비티 값이 달라야 해요: $values", 3, values.toSet().size)
    }

    @Test
    fun `자동만 고정이 아니고 나머지는 고정이다`() {
        assertFalse(ScreenOrientation.AUTO.isLocked)
        assertTrue(ScreenOrientation.PORTRAIT.isLocked)
        assertTrue(ScreenOrientation.LANDSCAPE.isLocked)
    }

    @Test
    fun `설정 시트는 자동에서 세로, 세로에서 가로, 가로에서 자동으로 돈다`() {
        assertEquals(ScreenOrientation.PORTRAIT, ScreenOrientation.AUTO.next())
        assertEquals(ScreenOrientation.LANDSCAPE, ScreenOrientation.PORTRAIT.next())
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.LANDSCAPE.next())

        // 세 바퀴 돌면 제자리로 돌아온다(빠져나가는 상태가 없다).
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.AUTO.next().next().next())
    }

    @Test
    fun `빠른 버튼은 자동에서 지금 화면 방향으로 잠그고 다시 누르면 푼다`() {
        // 세로로 보고 있을 때: 자동 → 세로 고정 → 자동
        assertEquals(ScreenOrientation.PORTRAIT, ScreenOrientation.AUTO.quickToggle(landscape = false))
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.PORTRAIT.quickToggle(landscape = false))

        // 가로로 보고 있을 때: 자동 → 가로 고정 → 자동
        assertEquals(ScreenOrientation.LANDSCAPE, ScreenOrientation.AUTO.quickToggle(landscape = true))
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.LANDSCAPE.quickToggle(landscape = true))
    }

    @Test
    fun `빠른 버튼은 고정 중이면 화면 모양과 상관없이 자동으로 푼다`() {
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.PORTRAIT.quickToggle(landscape = true))
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.LANDSCAPE.quickToggle(landscape = false))
    }

    @Test
    fun `고정할 방향은 지금 화면 모양을 따른다`() {
        assertEquals(ScreenOrientation.PORTRAIT, ScreenOrientation.lockedTo(landscape = false))
        assertEquals(ScreenOrientation.LANDSCAPE, ScreenOrientation.lockedTo(landscape = true))
    }

    @Test
    fun `저장된 문자열이 없거나 모르는 값이면 자동으로 읽는다`() {
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.parse(null))
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.parse(""))
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.parse("   "))
        assertEquals(ScreenOrientation.AUTO, ScreenOrientation.parse("SIDEWAYS"))
        assertEquals(ScreenOrientation.DEFAULT, ScreenOrientation.AUTO)
    }

    @Test
    fun `저장된 이름은 대소문자와 공백을 가려내지 않고 읽는다`() {
        ScreenOrientation.entries.forEach { orientation ->
            assertEquals(orientation, ScreenOrientation.parse(orientation.name))
            assertEquals(orientation, ScreenOrientation.parse(" ${orientation.name.lowercase()} "))
        }
    }

    @Test
    fun `설정 문구가 비어 있지 않고 세 방향이 서로 다르게 보인다`() {
        listOf(KoreanStrings, EnglishStrings, ChineseStrings).forEach { strings ->
            assertTrue(strings.screenOrientation.isNotBlank())
            assertTrue(strings.orientationHint.isNotBlank())
            assertTrue(strings.orientationChanged.contains("%s"))

            val labels = ScreenOrientation.entries.map { orientationLabel(it, strings) }
            assertTrue(labels.all { it.isNotBlank() })
            assertEquals("방향마다 다른 이름이어야 해요: $labels", 3, labels.toSet().size)
            // 본문을 돌리는 「화면 회전」과 다른 항목이라 제목도 달라야 한다.
            assertNotEquals(strings.rotation, strings.screenOrientation)
        }
    }
}
