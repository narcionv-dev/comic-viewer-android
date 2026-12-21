package com.kkabi.comicviewer.ui.viewer

import android.content.pm.ActivityInfo
import com.kkabi.comicviewer.ui.i18n.ReaderUiStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2-1 리더 UX(`ReaderUxModel`·`ReaderUxSettings`·`ReaderUiStrings`)의 순수 로직과
 * 화면·저장소 컴파일 연결을 JVM에서 고정한다.
 *
 * Android 런타임(Compose 렌더링·SharedPreferences·Activity) 없이 계산 규칙을 확인하고,
 * 컴파일된 클래스에서 리더 화면·ViewModel·줌 가드·방향 복원·누수 계약을 검사한다.
 */
class ReaderUxModelTest {

    // ---------------------------------------------------------------- 자동 스크롤: 속도

    @Test
    fun `자동 스크롤 속도는 느리게·보통·빠르게 3단계이고 보통이 기본이다`() {
        assertEquals(3, AutoScrollSpeed.entries.size)
        assertEquals(AutoScrollSpeed.SLOW, AutoScrollSpeed.entries[0])
        assertEquals(AutoScrollSpeed.NORMAL, AutoScrollSpeed.entries[1])
        assertEquals(AutoScrollSpeed.FAST, AutoScrollSpeed.entries[2])
        assertEquals(AutoScrollSpeed.NORMAL, AutoScrollSpeed.DEFAULT)

        assertTrue(AutoScrollSpeed.SLOW.dpPerSecond > 0f)
        assertTrue(AutoScrollSpeed.SLOW.dpPerSecond < AutoScrollSpeed.NORMAL.dpPerSecond)
        assertTrue(AutoScrollSpeed.NORMAL.dpPerSecond < AutoScrollSpeed.FAST.dpPerSecond)

        assertEquals(AutoScrollSpeed.FAST, AutoScrollSpeed.NORMAL.next())
        assertEquals(AutoScrollSpeed.SLOW, AutoScrollSpeed.FAST.next())
        assertEquals(AutoScrollSpeed.NORMAL, AutoScrollSpeed.SLOW.next())
    }

    @Test
    fun `저장된 속도 문자열은 없거나 알 수 없으면 보통이고 이름은 대소문자·공백을 가리지 않는다`() {
        assertEquals(AutoScrollSpeed.NORMAL, AutoScrollSpeed.parse(null))
        assertEquals(AutoScrollSpeed.NORMAL, AutoScrollSpeed.parse(""))
        assertEquals(AutoScrollSpeed.NORMAL, AutoScrollSpeed.parse("   "))
        assertEquals(AutoScrollSpeed.NORMAL, AutoScrollSpeed.parse("TURBO"))

        AutoScrollSpeed.entries.forEach { speed ->
            assertEquals(speed, AutoScrollSpeed.parse(speed.name))
            assertEquals(speed, AutoScrollSpeed.parse(" ${speed.name.lowercase()} "))
        }
    }

    // ---------------------------------------------------------------- 자동 스크롤: 실행 조건

    private fun shouldAutoScroll(
        enabled: Boolean = true,
        webtoonMode: Boolean = true,
        restored: Boolean = true,
        zoomed: Boolean = false,
        foreground: Boolean = true,
        loading: Boolean = false,
        hudOpen: Boolean = false
    ): Boolean = ReaderUxModel.shouldAutoScroll(
        enabled = enabled,
        webtoonMode = webtoonMode,
        restored = restored,
        zoomed = zoomed,
        foreground = foreground,
        loading = loading,
        hudOpen = hudOpen
    )

    @Test
    fun `자동 스크롤은 켜져 있고 세로 웹툰이며 복원이 끝났을 때만 돈다`() {
        assertTrue(shouldAutoScroll())

        // 각각 하나라도 막히면 멈춘다.
        assertFalse("자동 스크롤 꺼짐", shouldAutoScroll(enabled = false))
        assertFalse("페이지 모드", shouldAutoScroll(webtoonMode = false))
        assertFalse("이어보기 복원 전", shouldAutoScroll(restored = false))
        assertFalse("확대(핀치 줌) 중", shouldAutoScroll(zoomed = true))
        assertFalse("백그라운드", shouldAutoScroll(foreground = false))
        assertFalse("다음 화 여는 중", shouldAutoScroll(loading = true))
        assertFalse("설정·큐 시트 열림", shouldAutoScroll(hudOpen = true))
    }

    @Test
    fun `회차 변경 시 자동 스크롤은 꺼진 상태로 시작하고 토글로 켜고 끈다`() {
        assertFalse(ReaderUxModel.autoScrollOnChapterChange())
        assertTrue(ReaderUxModel.toggleAutoScroll(false))
        assertFalse(ReaderUxModel.toggleAutoScroll(true))
    }

    @Test
    fun `프레임 이동량은 속도·밀도·경과 시간에 비례하고 끊긴 프레임은 상한으로 자른다`() {
        assertEquals(0f, ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.NORMAL, 2f, 0L), 0f)
        assertEquals(0f, ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.NORMAL, 2f, -16L), 0f)

        val normal16 = ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.NORMAL, 2f, 16L)
        assertEquals(AutoScrollSpeed.NORMAL.dpPerSecond * 2f * 0.016f, normal16, 0.0001f)
        assertTrue("양수 이동", normal16 > 0f)

        // 밀도 2배 = 거리 2배, 속도가 빠를수록 더 많이 내려간다.
        assertEquals(
            ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.NORMAL, 1f, 16L) * 2f,
            normal16,
            0.0001f
        )
        val slow16 = ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.SLOW, 2f, 16L)
        val fast16 = ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.FAST, 2f, 16L)
        assertTrue(slow16 < normal16 && normal16 < fast16)

        // 1초처럼 오래 끊긴 프레임은 최대 프레임 시간(64ms)으로 잘라 점프하지 않는다.
        val clamped = ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.FAST, 2f, 1_000L)
        val maxFrame = ReaderUxModel.autoScrollDeltaPx(
            AutoScrollSpeed.FAST,
            2f,
            ReaderUxModel.AUTO_SCROLL_MAX_FRAME_MS
        )
        assertEquals(maxFrame, clamped, 0f)
        assertTrue(clamped < AutoScrollSpeed.FAST.dpPerSecond * 2f)

        // 비정상 밀도는 1로 본다.
        assertEquals(
            ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.NORMAL, 1f, 16L),
            ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.NORMAL, 0f, 16L),
            0f
        )
        assertEquals(
            ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.NORMAL, 1f, 16L),
            ReaderUxModel.autoScrollDeltaPx(AutoScrollSpeed.NORMAL, Float.NaN, 16L),
            0f
        )
    }

    // ---------------------------------------------------------------- 터치 영역

    @Test
    fun `기본 프리셋은 기존 좌 1-3 가운데 1-3 우 1-3 탭 동작과 같다`() {
        val width = 300f
        val third = width / 3f
        val pageCount = 10
        val ys = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

        for (page in 0 until pageCount) {
            for (reversed in listOf(false, true)) {
                for (hasNext in listOf(false, true)) {
                    for (step in 0..100) {
                        val nx = step / 100f
                        // 경계(1/3, 2/3)를 피한 표본이라 기존 부등호와 정확히 같은 칸에 속한다.
                        val legacyTarget = AutoNextChapter.tapTarget(
                            x = nx * width,
                            page = page,
                            third = third,
                            reversed = reversed
                        )
                        val legacy = AutoNextChapter.tapAction(legacyTarget, pageCount, hasNext)
                        val expected = when (legacy) {
                            AutoNextChapter.TapAction.TOGGLE_BARS -> TapZoneAction.MENU
                            AutoNextChapter.TapAction.OPEN_NEXT,
                            AutoNextChapter.TapAction.ANNOUNCE_LAST -> TapZoneAction.NEXT
                            AutoNextChapter.TapAction.PAGE -> if (legacyTarget!! > page) {
                                TapZoneAction.NEXT
                            } else {
                                TapZoneAction.PREV
                            }
                            // 첫 페이지에서 이전 방향: 기존에는 아무 일도 없다(화면이 PREV를 무시한다).
                            AutoNextChapter.TapAction.NONE -> TapZoneAction.PREV
                        }
                        ys.forEach { y ->
                            assertEquals(
                                "page=$page reversed=$reversed hasNext=$hasNext x=$nx y=$y",
                                expected,
                                ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, nx, y, reversed)
                            )
                        }
                    }
                }
            }
        }
    }

    @Test
    fun `기본 프리셋은 좌우 반전과 경계값을 기존 규칙 그대로 따른다`() {
        // 왼쪽 1/3 미만은 이전, 오른쪽 2/3 초과는 다음, 가운데(경계 포함)는 메뉴.
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 0f, 0.5f))
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 0.33f, 0.5f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 1f / 3f, 0.5f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 0.5f, 0.1f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 2f / 3f, 0.9f))
        assertEquals(TapZoneAction.NEXT, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 0.67f, 0.5f))
        assertEquals(TapZoneAction.NEXT, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 1f, 0.5f))

        // 일본 만화(우→좌): 왼쪽이 다음, 오른쪽이 이전.
        assertEquals(TapZoneAction.NEXT, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 0.1f, 0.5f, reversed = true))
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 0.9f, 0.5f, reversed = true))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 0.5f, 0.5f, reversed = true))
    }

    @Test
    fun `좌우 넓게 프리셋은 좌우 45 퍼센트와 가운데 10 퍼센트 메뉴를 쓴다`() {
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0f, 0.5f))
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.44f, 0.5f))
        // 경계 0.45는 "< 0.45"가 아니라 메뉴다.
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.45f, 0.5f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.5f, 0.5f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.55f, 0.5f))
        assertEquals(TapZoneAction.NEXT, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.56f, 0.5f))
        assertEquals(TapZoneAction.NEXT, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 1f, 0.5f))

        // 좌우 반전.
        assertEquals(TapZoneAction.NEXT, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.2f, 0.5f, reversed = true))
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.8f, 0.5f, reversed = true))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.5f, 0.5f, reversed = true))

        // y는 무시한다.
        assertEquals(
            ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.2f, 0f),
            ReaderUxModel.tapZoneAction(TapZonePreset.SIDE_HALVES, 0.2f, 1f)
        )
    }

    @Test
    fun `상하 프리셋은 위 1-3 이전 가운데 1-3 메뉴 아래 1-3 다음이다`() {
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 0.5f, 0f))
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 0.1f, 0.33f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 0.9f, 1f / 3f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 0.5f, 0.5f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 0.5f, 2f / 3f))
        assertEquals(TapZoneAction.NEXT, ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 0.1f, 0.67f))
        assertEquals(TapZoneAction.NEXT, ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 0.5f, 1f))

        // x는 무시하고, 상하 넘김은 만화 방향(좌우 반전)과 무관하다.
        assertEquals(
            ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 0f, 0.9f),
            ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, 1f, 0.9f, reversed = true)
        )
    }

    @Test
    fun `한 손 프리셋은 하단 55 퍼센트가 다음이고 상단 왼쪽 이전 오른쪽 메뉴다`() {
        // 하단 55%는 x와 무관하게 다음.
        listOf(0f, 0.25f, 0.5f, 0.75f, 1f).forEach { x ->
            assertEquals(
                "x=$x",
                TapZoneAction.NEXT,
                ReaderUxModel.tapZoneAction(TapZonePreset.ONE_HAND, x, ReaderUxModel.ONE_HAND_NEXT_TOP)
            )
            assertEquals(
                TapZoneAction.NEXT,
                ReaderUxModel.tapZoneAction(TapZonePreset.ONE_HAND, x, 1f)
            )
        }
        // 상단 55% 미만: 왼쪽 절반 이전, 오른쪽 절반 메뉴.
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.ONE_HAND, 0.49f, 0.54f))
        assertEquals(TapZoneAction.PREV, ReaderUxModel.tapZoneAction(TapZonePreset.ONE_HAND, 0f, 0f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.ONE_HAND, 0.5f, 0.54f))
        assertEquals(TapZoneAction.MENU, ReaderUxModel.tapZoneAction(TapZonePreset.ONE_HAND, 1f, 0f))

        // 버튼 위치가 정하는 프리셋이라 좌우 반전과 무관하다.
        assertEquals(
            TapZoneAction.PREV,
            ReaderUxModel.tapZoneAction(TapZonePreset.ONE_HAND, 0.2f, 0.2f, reversed = true)
        )
        assertEquals(
            TapZoneAction.MENU,
            ReaderUxModel.tapZoneAction(TapZonePreset.ONE_HAND, 0.8f, 0.2f, reversed = true)
        )
    }

    @Test
    fun `터치 좌표는 0~1로 자르고 NaN·무한대도 안전하게 처리한다`() {
        assertEquals(0f, ReaderUxModel.normalizeTapCoord(-0.5f), 0f)
        assertEquals(1f, ReaderUxModel.normalizeTapCoord(1.5f), 0f)
        assertEquals(0f, ReaderUxModel.normalizeTapCoord(Float.NaN), 0f)
        assertEquals(1f, ReaderUxModel.normalizeTapCoord(Float.POSITIVE_INFINITY), 0f)
        assertEquals(0f, ReaderUxModel.normalizeTapCoord(Float.NEGATIVE_INFINITY), 0f)
        assertEquals(0.42f, ReaderUxModel.normalizeTapCoord(0.42f), 0f)

        // 범위 밖 좌표는 가장자리로 본다.
        assertEquals(
            TapZoneAction.PREV,
            ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, -3f, 0.5f)
        )
        assertEquals(
            TapZoneAction.NEXT,
            ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, 9f, 0.5f)
        )
        // NaN 좌표도 예외 없이 셋 중 하나를 돌려준다.
        assertNotNull(ReaderUxModel.tapZoneAction(TapZonePreset.DEFAULT, Float.NaN, Float.NaN))
        assertNotNull(ReaderUxModel.tapZoneAction(TapZonePreset.TOP_BOTTOM, Float.NaN, Float.NaN))
    }

    @Test
    fun `저장된 터치 프리셋 문자열은 없거나 알 수 없으면 기본이고 이름은 그대로 읽는다`() {
        assertEquals(TapZonePreset.DEFAULT, TapZonePreset.DEFAULT_PRESET)
        assertEquals(TapZonePreset.DEFAULT, TapZonePreset.parse(null))
        assertEquals(TapZonePreset.DEFAULT, TapZonePreset.parse(""))
        assertEquals(TapZonePreset.DEFAULT, TapZonePreset.parse("   "))
        assertEquals(TapZonePreset.DEFAULT, TapZonePreset.parse("UP_DOWN"))

        TapZonePreset.entries.forEach { preset ->
            assertEquals(preset, TapZonePreset.parse(preset.name))
            assertEquals(preset, TapZonePreset.parse(" ${preset.name.lowercase()} "))
        }
    }

    // ---------------------------------------------------------------- 야간 색온도

    @Test
    fun `야간 색온도 0 퍼센트는 오버레이가 없어 원본 그대로다`() {
        assertNull(ReaderUxModel.nightWarmthOverlay(0))
        assertNull("음수는 0으로 본다", ReaderUxModel.nightWarmthOverlay(-5))
        assertNull(ReaderUxModel.nightWarmthOverlay(Int.MIN_VALUE))
    }

    @Test
    fun `야간 색온도가 1 퍼센트 이상이면 따뜻한 오버레이가 점점 진해진다`() {
        val one = ReaderUxModel.nightWarmthOverlay(1)
        assertNotNull(one)
        assertTrue(one!!.isVisible)
        assertTrue(one.alpha > 0f)
        assertEquals(ReaderUxModel.NIGHT_WARMTH_RED, one.red)
        assertEquals(ReaderUxModel.NIGHT_WARMTH_GREEN, one.green)
        assertEquals(ReaderUxModel.NIGHT_WARMTH_BLUE, one.blue)
        // 따뜻한 색조: 빨강 > 초록 > 파랑.
        assertTrue(one.red > one.green && one.green > one.blue)

        var previousAlpha = 0f
        for (percent in 1..ReaderUxModel.NIGHT_WARMTH_MAX) {
            val overlay = ReaderUxModel.nightWarmthOverlay(percent)
            assertNotNull("percent=$percent", overlay)
            assertTrue("percent=$percent alpha=${overlay!!.alpha}", overlay.alpha > previousAlpha)
            assertTrue(overlay.alpha <= ReaderUxModel.NIGHT_WARMTH_MAX_ALPHA)
            previousAlpha = overlay.alpha
        }
        val full = ReaderUxModel.nightWarmthOverlay(ReaderUxModel.NIGHT_WARMTH_MAX)!!
        assertEquals(ReaderUxModel.NIGHT_WARMTH_MAX_ALPHA, full.alpha, 0.0001f)
        val half = ReaderUxModel.nightWarmthOverlay(50)!!
        assertEquals(ReaderUxModel.NIGHT_WARMTH_MAX_ALPHA / 2f, half.alpha, 0.0001f)
        // 100%를 넘으면 100%로 자른다.
        assertEquals(full, ReaderUxModel.nightWarmthOverlay(250))
    }

    @Test
    fun `야간 색온도 저장 값은 0~100으로 자르고 없으면 0이다`() {
        assertEquals(0, ReaderUxModel.parseNightWarmth(null))
        assertEquals(0, ReaderUxModel.parseNightWarmth(-10))
        assertEquals(37, ReaderUxModel.parseNightWarmth(37))
        assertEquals(100, ReaderUxModel.parseNightWarmth(100))
        assertEquals(100, ReaderUxModel.parseNightWarmth(999))

        assertEquals(0, ReaderUxModel.clampNightWarmth(-1))
        assertEquals(100, ReaderUxModel.clampNightWarmth(101))
        assertEquals(64, ReaderUxModel.clampNightWarmth(64))
    }

    // ---------------------------------------------------------------- 화면 방향 고정

    @Test
    fun `화면 방향 모델은 액티비티 값으로 그대로 옮기고 원래 방향을 그대로 되돌린다`() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            ReaderUxModel.orientationRequest(ScreenOrientation.AUTO)
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            ReaderUxModel.orientationRequest(ScreenOrientation.PORTRAIT)
        )
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ReaderUxModel.orientationRequest(ScreenOrientation.LANDSCAPE)
        )

        // 들어오기 전 값(보통 시스템 기본)을 그대로 되돌린다.
        listOf(
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
            ActivityInfo.SCREEN_ORIENTATION_SENSOR
        ).forEach { original ->
            assertEquals(original, ReaderUxModel.orientationRestore(original))
        }
    }

    @Test
    fun `방향 적용과 복원은 끝나는 중이거나 파괴된 액티비티를 건드리지 않는다`() {
        assertTrue(ReaderUxModel.canChangeOrientation(isFinishing = false, isDestroyed = false))
        assertFalse(ReaderUxModel.canChangeOrientation(isFinishing = true, isDestroyed = false))
        assertFalse(ReaderUxModel.canChangeOrientation(isFinishing = false, isDestroyed = true))
        assertFalse(ReaderUxModel.canChangeOrientation(isFinishing = true, isDestroyed = true))

        assertTrue(ReaderUxModel.canRestoreOrientation(isFinishing = false, isDestroyed = false))
        assertFalse(ReaderUxModel.canRestoreOrientation(isFinishing = true, isDestroyed = false))
        assertFalse(ReaderUxModel.canRestoreOrientation(isFinishing = false, isDestroyed = true))
        assertFalse(ReaderUxModel.canRestoreOrientation(isFinishing = true, isDestroyed = true))
    }

    // ---------------------------------------------------------------- 확대 가드

    @Test
    fun `확대 중에는 단일 탭 넘김과 자동 스크롤이 멈춘다`() {
        assertTrue(ReaderUxModel.tapAllowedWhenZoomed(zoomed = false))
        assertFalse(ReaderUxModel.tapAllowedWhenZoomed(zoomed = true))

        assertFalse(ReaderUxModel.isWebtoonZoomed(0.5f))
        assertFalse(ReaderUxModel.isWebtoonZoomed(1f))
        assertFalse("1.01배는 아직 1배로 본다", ReaderUxModel.isWebtoonZoomed(1.01f))
        assertTrue(ReaderUxModel.isWebtoonZoomed(1.02f))
        assertTrue(ReaderUxModel.isWebtoonZoomed(2f))
        assertTrue(ReaderUxModel.isWebtoonZoomed(3f))
    }

    // ---------------------------------------------------------------- 문구

    @Test
    fun `ReaderUiStrings는 빈 문구가 없고 P2-1 필수 문구를 담는다`() {
        val values = ReaderUiStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(ReaderUiStrings) as String }
        assertTrue(values.isNotEmpty())
        assertTrue("빈 문구가 있어요", values.none { it.isBlank() })

        assertEquals("자동 스크롤", ReaderUiStrings.autoScroll)
        assertEquals("터치 영역", ReaderUiStrings.tapZones)
        assertEquals("야간 색온도", ReaderUiStrings.nightWarmth)
        assertTrue(ReaderUiStrings.autoScrollSpeed.contains("속도"))
        assertTrue(ReaderUiStrings.autoScrollHint.contains("탭"))
        assertTrue(ReaderUiStrings.nightWarmthValueFormat.contains("%d"))
        assertTrue(ReaderUiStrings.nightWarmthStateFormat.contains("%d"))
        assertTrue(ReaderUiStrings.pageScrubberStateFormat.contains("%d"))
        assertTrue(ReaderUiStrings.tapZoneChangedFormat.contains("%s"))

        assertEquals("0% · 원본", ReaderUiStrings.nightWarmthValue(0))
        assertEquals("35%", ReaderUiStrings.nightWarmthValue(35))
        assertEquals("40퍼센트", ReaderUiStrings.nightWarmthState(40))
        assertEquals("2 / 10 페이지", ReaderUiStrings.pageScrubberState(2, 10))
        assertEquals("터치 영역: 기본", ReaderUiStrings.tapZoneDescription("기본"))
        assertNotEquals(
            ReaderUiStrings.autoScrollPillDescription(active = false),
            ReaderUiStrings.autoScrollPillDescription(active = true)
        )
    }

    @Test
    fun `속도와 터치 프리셋 이름은 서로 다르고 비어 있지 않다`() {
        val speedLabels = AutoScrollSpeed.entries.map { ReaderUiStrings.autoScrollSpeedLabel(it) }
        assertTrue(speedLabels.all { it.isNotBlank() })
        assertEquals("속도 이름이 겹쳐요: $speedLabels", 3, speedLabels.toSet().size)

        val zoneLabels = TapZonePreset.entries.map { ReaderUiStrings.tapZoneLabel(it) }
        assertTrue(zoneLabels.all { it.isNotBlank() })
        assertEquals("터치 프리셋 이름이 겹쳐요: $zoneLabels", 4, zoneLabels.toSet().size)

        TapZonePreset.entries.forEach { preset ->
            val hint = ReaderUiStrings.tapZoneHint(preset)
            assertTrue(hint.isNotBlank())
            assertTrue("힌트가 이름과 같으면 안 돼요", hint != ReaderUiStrings.tapZoneLabel(preset))
        }
    }

    @Test
    fun `UiStrings는 수정하지 않고 ReaderUiStrings만 별도 파일로 컴파일된다`() {
        val uiStrings = compiledTexts("com/kkabi/comicviewer/ui/i18n", "UiStrings")
        assertFalse(uiStrings.contains(ReaderUiStrings.autoScroll))
        assertFalse(uiStrings.contains(ReaderUiStrings.nightWarmth))
        assertFalse(uiStrings.contains(ReaderUiStrings.tapZones))

        val reader = compiledTexts("com/kkabi/comicviewer/ui/i18n", "ReaderUiStrings")
        assertTrue(reader.contains(ReaderUiStrings.autoScroll))
        assertTrue(reader.contains(ReaderUiStrings.nightWarmth))
        assertTrue(reader.contains(ReaderUiStrings.tapZones))
    }

    // ---------------------------------------------------------------- ReaderUxSettings 저장

    private val prefs = FakeSharedPreferences()

    private fun newSettings() = ReaderUxSettings(prefs)

    @Test
    fun `리더 UX 설정의 기본값은 보통 속도·기본 터치 영역·야간 색온도 0 퍼센트다`() {
        assertEquals(AutoScrollSpeed.NORMAL, newSettings().autoScrollSpeed())
        assertEquals(TapZonePreset.DEFAULT, newSettings().tapZonePreset())
        assertEquals(0, newSettings().nightWarmth())
    }

    @Test
    fun `고른 속도와 터치 프리셋과 야간 색온도가 저장되고 새 인스턴스에서도 읽힌다`() {
        AutoScrollSpeed.entries.forEach { speed ->
            newSettings().setAutoScrollSpeed(speed)
            assertEquals(speed, newSettings().autoScrollSpeed())
        }
        TapZonePreset.entries.forEach { preset ->
            newSettings().setTapZonePreset(preset)
            assertEquals(preset, newSettings().tapZonePreset())
        }
        listOf(0, 1, 37, 100).forEach { percent ->
            newSettings().setNightWarmth(percent)
            assertEquals(percent, newSettings().nightWarmth())
        }
    }

    @Test
    fun `저장 값이 없거나 망가졌으면 안전한 기본값으로 읽고 범위 밖 값은 자른다`() {
        prefs.edit().putString(ReaderUxSettings.KEY_AUTO_SCROLL_SPEED, "HYPER").apply()
        prefs.edit().putString(ReaderUxSettings.KEY_TAP_ZONE_PRESET, "SIDEWAYS").apply()
        prefs.edit().putInt(ReaderUxSettings.KEY_NIGHT_WARMTH, 250).apply()

        assertEquals(AutoScrollSpeed.NORMAL, newSettings().autoScrollSpeed())
        assertEquals(TapZonePreset.DEFAULT, newSettings().tapZonePreset())
        assertEquals(100, newSettings().nightWarmth())

        prefs.edit().putInt(ReaderUxSettings.KEY_NIGHT_WARMTH, -9).apply()
        assertEquals(0, newSettings().nightWarmth())

        newSettings().setNightWarmth(300)
        assertEquals(100, prefs.getInt(ReaderUxSettings.KEY_NIGHT_WARMTH, -1))
    }

    @Test
    fun `저장 파일은 선명화·방향 설정과 같고 키는 서로 겹치지 않는다`() {
        assertEquals("kkabi_reader", ReaderUxSettings.PREFERENCES_NAME)
        assertEquals(SharpeningSettings.PREFERENCES_NAME, ReaderUxSettings.PREFERENCES_NAME)
        assertEquals(ScreenOrientationSettings.PREFERENCES_NAME, ReaderUxSettings.PREFERENCES_NAME)

        val keys = listOf(
            ReaderUxSettings.KEY_AUTO_SCROLL_SPEED,
            ReaderUxSettings.KEY_TAP_ZONE_PRESET,
            ReaderUxSettings.KEY_NIGHT_WARMTH,
            SharpeningSettings.KEY,
            ScreenOrientationSettings.KEY
        )
        assertEquals("설정 키가 겹쳐요: $keys", keys.size, keys.toSet().size)
    }

    // ---------------------------------------------------------------- 컴파일 연결 · 누수 계약

    @Test
    fun `ReaderUxModel은 Android와 Compose 없이 컴파일되는 순수 모델이다`() {
        val model = compiledTexts(
            "com/kkabi/comicviewer/ui/viewer",
            "ReaderUxModel",
            "AutoScrollSpeed",
            "TapZoneAction",
            "TapZonePreset",
            "WarmOverlay"
        )
        for (needle in listOf(
            "shouldAutoScroll", "autoScrollDeltaPx", "autoScrollOnChapterChange",
            "tapZoneAction", "nightWarmthOverlay", "orientationRequest", "orientationRestore",
            "canChangeOrientation", "canRestoreOrientation", "tapAllowedWhenZoomed", "isWebtoonZoomed"
        )) {
            assertTrue("컴파일된 ReaderUxModel에 누락: $needle", model.contains(needle))
        }
        assertFalse("Android 참조 없음", model.contains("Landroid/"))
        assertFalse("Compose UI 참조 없음", model.contains("androidx/compose/ui/"))
        assertFalse("Composable 참조 없음", model.contains("Composable"))
        assertFalse("MutableState 참조 없음", model.contains("MutableState"))
        assertFalse("GlobalScope 없음", model.contains("GlobalScope"))
        assertFalse("WebView 없음", model.contains("WebView"))
    }

    @Test
    fun `ReaderViewModel은 P2-1 설정 3종을 저장소와 연결하고 Activity를 보관하지 않는다`() {
        val vm = compiledTexts("com/kkabi/comicviewer/ui", "ReaderViewModel")
        for (needle in listOf(
            "ReaderUxSettings", "ReaderUxModel",
            "getAutoScrollSpeed", "chooseAutoScrollSpeed",
            "getTapZonePreset", "chooseTapZonePreset",
            "getNightWarmth", "chooseNightWarmth"
        )) {
            assertTrue("컴파일된 ReaderViewModel에 누락: $needle", vm.contains(needle))
        }
        assertFalse("Activity 참조 없음", vm.contains("Landroid/app/Activity;"))
        assertFalse("GlobalScope 없음", vm.contains("GlobalScope"))
    }

    @Test
    fun `ReaderUxSettings는 applicationContext로만 만들고 Activity를 참조하지 않는다`() {
        val text = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ReaderUxSettings")
        for (needle in listOf(
            "getApplicationContext", "getSharedPreferences", "kkabi_reader",
            "reader_auto_scroll_speed", "reader_tap_zone_preset", "reader_night_warmth"
        )) {
            assertTrue("컴파일된 ReaderUxSettings에 누락: $needle", text.contains(needle))
        }
        assertFalse("Activity 참조 없음", text.contains("Landroid/app/Activity;"))
        assertFalse("GlobalScope 없음", text.contains("GlobalScope"))
    }

    @Test
    fun `리더 화면은 자동 스크롤 루프와 야간 오버레이와 터치 프리셋을 연결한다`() {
        val reader = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ReaderScreenKt")
        for (needle in listOf(
            "shouldAutoScroll", "autoScrollDeltaPx", "autoScrollOnChapterChange",
            "NightWarmOverlay", "nightWarmthOverlay", "AutoScrollPill", "onWebtoonTap",
            "changeTapZonePreset", "TapZoneGuide", "shouldAutoScroll",
            "withFrameNanos", "scrollBy", "ReaderUiStrings",
            "getNightWarmth", "chooseNightWarmth", "getTapZonePreset", "getAutoScrollSpeed"
        )) {
            assertTrue("컴파일된 ReaderScreen에 누락: $needle", reader.contains(needle))
        }
        assertFalse("GlobalScope 없음", reader.contains("GlobalScope"))
        // 화면이 사라질 때 자동 스크롤 루프를 취소하는 LaunchedEffect가 컴파일된다.
        assertTrue(reader.contains("LaunchedEffect"))
    }

    @Test
    fun `방향 고정은 컴포지션 안 DisposableEffect에서 가드로 적용하고 원래 값으로 복원한다`() {
        val text = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ScreenOrientationSettingKt")
        for (needle in listOf(
            "DisposableEffect", "ReaderUxModel", "canChangeOrientation", "canRestoreOrientation",
            "orientationRequest", "orientationRestore", "isFinishing", "isDestroyed",
            "setRequestedOrientation", "getRequestedOrientation", "findHostActivity"
        )) {
            assertTrue("컴파일된 ScreenOrientationSettingKt에 누락: $needle", text.contains(needle))
        }
        // 예전처럼 화면이 사라질 때 무조건 UNSPECIFIED를 쓰지 않고 원래 값을 되돌린다.
        assertFalse("LaunchedEffect로 따로 적용하지 않는다", text.contains("LaunchedEffect"))
        assertFalse("GlobalScope 없음", text.contains("GlobalScope"))
    }

    @Test
    fun `확대 중 단일 탭 넘김 가드가 ZoomBox와 웹툰 확대 알림에 연결된다`() {
        val zoom = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ZoomBoxKt")
        assertTrue(zoom.contains("tapAllowedWhenZoomed"))

        val webtoon = compiledTexts("com/kkabi/comicviewer/ui/viewer", "WebtoonReaderKt")
        assertTrue(webtoon.contains("isWebtoonZoomed"))
        assertTrue(webtoon.contains("onZoomChange"))

        val paged = compiledTexts("com/kkabi/comicviewer/ui/viewer", "PagedReaderKt")
        assertTrue(paged.contains("tapZoneAction"))
        assertTrue(paged.contains("TapZoneAction"))
        assertTrue(paged.contains("TapZonePreset"))
    }

    @Test
    fun `보기 설정 시트는 자동 스크롤·터치 영역·야간 색온도 슬라이더를 접근성 설명과 함께 그린다`() {
        val sheet = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ViewSettingsSheetKt")
        for (needle in listOf(
            "ReaderUiStrings", "AutoScrollSpeed", "TapZonePreset", "NightWarmth",
            "Slider", "StateDescription", "ContentDescription",
            ReaderUiStrings.autoScroll, ReaderUiStrings.tapZones, ReaderUiStrings.nightWarmth,
            ReaderUiStrings.nightWarmthSliderDescription
        )) {
            assertTrue("컴파일된 ViewSettingsSheet에 누락: $needle", sheet.contains(needle))
        }
        assertFalse("GlobalScope 없음", sheet.contains("GlobalScope"))
    }

    // ---------------------------------------------------------------- 컴파일된 클래스 읽기

    private fun compiledTexts(pkgPath: String, vararg prefixes: String): String {
        val loader = ReaderUxModelTest::class.java.classLoader!!
        val anchor = prefixes.firstOrNull()?.let { loader.getResource("$pkgPath/$it.class") }
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.firstOrNull()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && prefixes.any { f.name.startsWith(it) }) {
                        sb.append(f.readBytes().toString(Charsets.UTF_8))
                    }
                }
            }

            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith(pkgPath) && name.endsWith(".class") && prefixes.any { name.startsWith(it) }) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(Charsets.UTF_8)) }
                    }
                }
            }

            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }
}
