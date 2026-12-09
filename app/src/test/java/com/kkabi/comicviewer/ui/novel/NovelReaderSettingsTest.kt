package com.kkabi.comicviewer.ui.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 소설 리더 표시 설정의 범위·저장값 해석 검증.
 *
 * 슬라이더로만 바꾸는 값이라, 저장값이 깨져 있거나(0·음수·NaN) 범위를 벗어나도 화면이 늘
 * 읽을 수 있는 값으로 시작해야 한다.
 */
class NovelReaderSettingsTest {

    @Test
    fun `기본값은 범위 안에 있다`() {
        val settings = NovelReaderSettings()
        assertEquals(18f, settings.fontSizeSp)
        assertEquals(1.7f, settings.lineHeight)
        assertEquals(20, settings.marginDp)
        assertEquals(NovelTheme.LIGHT, settings.theme)
        assertEquals(NovelReadMode.SCROLL, settings.readMode)
        assertEquals(settings, settings.clamped())
    }

    @Test
    fun `읽기 방식은 바꾸고 저장할 수 있고 기본은 스크롤이다`() {
        val settings = NovelReaderSettings()
        assertEquals(NovelReadMode.PAGE, settings.withReadMode(NovelReadMode.PAGE).readMode)
        // 읽기 방식을 바꿔도 글자 설정은 그대로다.
        assertEquals(settings.fontSizeSp, settings.withReadMode(NovelReadMode.PAGE).fontSizeSp)
        assertEquals(settings, settings.withReadMode(NovelReadMode.SCROLL))
    }

    @Test
    fun `저장된 읽기 방식을 그대로 읽고, 모르는 값이면 스크롤로 시작한다`() {
        val page = NovelReaderSettings.fromStorage(
            fontSizeSp = 18f,
            lineHeight = 1.7f,
            marginDp = 20,
            themeName = NovelTheme.LIGHT.name,
            readModeName = NovelReadMode.PAGE.name
        )
        assertEquals(NovelReadMode.PAGE, page.readMode)

        val unknown = NovelReaderSettings.fromStorage(
            fontSizeSp = null,
            lineHeight = null,
            marginDp = null,
            themeName = null,
            readModeName = "UNKNOWN"
        )
        assertEquals(NovelReadMode.SCROLL, unknown.readMode)
    }

    @Test
    fun `읽기 방식이 없던 저장값도 스크롤로 연다`() {
        val loaded = NovelReaderSettings.fromStorage(
            fontSizeSp = 20f,
            lineHeight = 1.6f,
            marginDp = 24,
            themeName = NovelTheme.SEPIA.name
        )
        assertEquals(NovelReadMode.SCROLL, loaded.readMode)
        assertEquals(NovelTheme.SEPIA, loaded.theme)
    }

    @Test
    fun `페이지 모드는 위아래 메뉴를 닫고 시작한다`() {
        // 페이지 모드는 본문이 화면 맨 위에서 시작해 위 HUD가 첫 줄을 가린다 — 메뉴는 닫고 연다.
        assertEquals(false, NovelReadMode.PAGE.barsVisibleOnEnter)
        // 스크롤 모드는 지금까지처럼 메뉴를 보여 주고 시작한다.
        assertEquals(true, NovelReadMode.SCROLL.barsVisibleOnEnter)
    }

    @Test
    fun `글자 크기는 14sp에서 26sp 사이로 자른다`() {
        assertEquals(14f, NovelReaderSettings(fontSizeSp = 8f).clamped().fontSizeSp)
        assertEquals(26f, NovelReaderSettings(fontSizeSp = 40f).clamped().fontSizeSp)
        assertEquals(22f, NovelReaderSettings(fontSizeSp = 22f).clamped().fontSizeSp)
    }

    @Test
    fun `줄 간격은 1_4배에서 2_2배 사이로 자른다`() {
        assertEquals(1.4f, NovelReaderSettings(lineHeight = 1.0f).clamped().lineHeight)
        assertEquals(2.2f, NovelReaderSettings(lineHeight = 4f).clamped().lineHeight)
        assertEquals(1.9f, NovelReaderSettings(lineHeight = 1.9f).clamped().lineHeight)
    }

    @Test
    fun `여백은 12dp에서 40dp 사이로 자른다`() {
        assertEquals(12, NovelReaderSettings(marginDp = 0).clamped().marginDp)
        assertEquals(40, NovelReaderSettings(marginDp = 100).clamped().marginDp)
        assertEquals(24, NovelReaderSettings(marginDp = 24).clamped().marginDp)
    }

    @Test
    fun `깨진 값은 기본값으로 되돌린다`() {
        val broken = NovelReaderSettings(
            fontSizeSp = Float.NaN,
            lineHeight = 0f,
            marginDp = Int.MIN_VALUE
        ).clamped()
        assertEquals(NovelReaderSettings.DEFAULT_FONT_SIZE, broken.fontSizeSp)
        assertEquals(NovelReaderSettings.DEFAULT_LINE_HEIGHT, broken.lineHeight)
        assertEquals(NovelReaderSettings.DEFAULT_MARGIN, broken.marginDp)
    }

    @Test
    fun `저장값이 없으면 기본값으로 시작한다`() {
        val loaded = NovelReaderSettings.fromStorage(
            fontSizeSp = null,
            lineHeight = null,
            marginDp = null,
            themeName = null
        )
        assertEquals(NovelReaderSettings(), loaded)
    }

    @Test
    fun `저장값이 있으면 그 값을 쓰고 범위를 넘으면 자른다`() {
        val loaded = NovelReaderSettings.fromStorage(
            fontSizeSp = 30f,
            lineHeight = 1.5f,
            marginDp = 32,
            themeName = NovelTheme.DARK.name
        )
        assertEquals(NovelReaderSettings.MAX_FONT_SIZE, loaded.fontSizeSp)
        assertEquals(1.5f, loaded.lineHeight)
        assertEquals(32, loaded.marginDp)
        assertEquals(NovelTheme.DARK, loaded.theme)
    }

    @Test
    fun `알아볼 수 없는 배경 이름은 밝게로 되돌린다`() {
        val loaded = NovelReaderSettings.fromStorage(
            fontSizeSp = 18f,
            lineHeight = 1.7f,
            marginDp = 20,
            themeName = "UNKNOWN"
        )
        assertEquals(NovelTheme.LIGHT, loaded.theme)
    }

    @Test
    fun `바꾸기 함수도 범위를 지킨다`() {
        val settings = NovelReaderSettings()
        assertEquals(26f, settings.withFontSize(99f).fontSizeSp)
        assertEquals(1.4f, settings.withLineHeight(0.5f).lineHeight)
        assertEquals(40, settings.withMargin(400).marginDp)
        assertEquals(NovelTheme.SEPIA, settings.withTheme(NovelTheme.SEPIA).theme)
        // 다른 값은 건드리지 않는다.
        assertEquals(settings.lineHeight, settings.withFontSize(20f).lineHeight)
        assertTrue(settings.caption().isNotBlank())
    }
}
