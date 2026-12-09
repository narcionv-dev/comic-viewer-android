package com.kkabi.comicviewer.ui.novel

/**
 * 소설 리더의 표시 설정.
 *
 * 글자 크기·줄 간격·여백은 슬라이더로만 바꾸므로, 저장값이 범위를 벗어나거나 깨져 있어도
 * [clamped]가 늘 쓸 수 있는 값으로 돌려놓는다. 이 계산은 안드로이드 없이 유닛 테스트로 고정한다
 * ([NovelReaderSettingsTest]).
 *
 * @param fontSizeSp 글자 크기(sp). [MIN_FONT_SIZE]~[MAX_FONT_SIZE]
 * @param lineHeight 줄 간격(글자 크기 배수). [MIN_LINE_HEIGHT]~[MAX_LINE_HEIGHT]
 * @param marginDp 본문 좌우 여백(dp). [MIN_MARGIN]~[MAX_MARGIN]
 * @param theme 배경 테마(밝게·세피아·어둡게)
 * @param readMode 읽기 방식(스크롤·페이지). 기본값은 지금까지처럼 스크롤이다.
 */
data class NovelReaderSettings(
    val fontSizeSp: Float = DEFAULT_FONT_SIZE,
    val lineHeight: Float = DEFAULT_LINE_HEIGHT,
    val marginDp: Int = DEFAULT_MARGIN,
    val theme: NovelTheme = NovelTheme.LIGHT,
    val readMode: NovelReadMode = DEFAULT_READ_MODE
) {

    /** 범위를 벗어난 값(저장값 손상·NaN 포함)을 쓸 수 있는 값으로 되돌린다. */
    fun clamped(): NovelReaderSettings = NovelReaderSettings(
        fontSizeSp = clamp(fontSizeSp, MIN_FONT_SIZE, MAX_FONT_SIZE, DEFAULT_FONT_SIZE),
        lineHeight = clamp(lineHeight, MIN_LINE_HEIGHT, MAX_LINE_HEIGHT, DEFAULT_LINE_HEIGHT),
        marginDp = if (marginDp == Int.MIN_VALUE) DEFAULT_MARGIN else marginDp.coerceIn(MIN_MARGIN, MAX_MARGIN),
        theme = theme,
        readMode = readMode
    )

    fun withFontSize(value: Float): NovelReaderSettings = copy(fontSizeSp = value).clamped()

    fun withLineHeight(value: Float): NovelReaderSettings = copy(lineHeight = value).clamped()

    fun withMargin(value: Int): NovelReaderSettings = copy(marginDp = value).clamped()

    fun withTheme(value: NovelTheme): NovelReaderSettings = copy(theme = value)

    fun withReadMode(value: NovelReadMode): NovelReaderSettings = copy(readMode = value)

    /** 제목 아래에 얹는 한 줄 요약(설정 시트의 미리보기 캡션). */
    fun caption(): String = "${fontSizeSp.toInt()}sp · ${lineHeight}배 · ${marginDp}dp"

    companion object {
        const val MIN_FONT_SIZE = 14f
        const val MAX_FONT_SIZE = 26f
        const val DEFAULT_FONT_SIZE = 18f

        const val MIN_LINE_HEIGHT = 1.4f
        const val MAX_LINE_HEIGHT = 2.2f
        const val DEFAULT_LINE_HEIGHT = 1.7f

        const val MIN_MARGIN = 12
        const val MAX_MARGIN = 40
        const val DEFAULT_MARGIN = 20

        /** 처음 열 때의 읽기 방식. 지금까지처럼 이어서 스크롤한다. */
        val DEFAULT_READ_MODE = NovelReadMode.SCROLL

        /** 슬라이더 단계(1sp·0.1배·4dp 간격). Slider의 steps 값으로 쓴다. */
        const val FONT_STEPS = 11
        const val LINE_STEPS = 7
        const val MARGIN_STEPS = 6

        /**
         * SharedPreferences에서 읽은 값으로 설정을 만든다.
         * 값이 없거나(null) 알아볼 수 없으면 기본값을 쓰고, 범위를 벗어나면 잘라 낸다.
         */
        fun fromStorage(
            fontSizeSp: Float?,
            lineHeight: Float?,
            marginDp: Int?,
            themeName: String?,
            readModeName: String? = null
        ): NovelReaderSettings = NovelReaderSettings(
            fontSizeSp = fontSizeSp ?: DEFAULT_FONT_SIZE,
            lineHeight = lineHeight ?: DEFAULT_LINE_HEIGHT,
            marginDp = marginDp ?: DEFAULT_MARGIN,
            theme = NovelTheme.entries.firstOrNull { it.name == themeName } ?: NovelTheme.LIGHT,
            readMode = NovelReadMode.entries.firstOrNull { it.name == readModeName } ?: DEFAULT_READ_MODE
        ).clamped()

        internal fun clamp(value: Float, min: Float, max: Float, fallback: Float): Float {
            if (!value.isFinite() || value <= 0f) return fallback
            return value.coerceIn(min, max)
        }
    }
}

/** 소설 읽기 배경 테마. */
enum class NovelTheme { LIGHT, SEPIA, DARK }

/**
 * 소설을 읽는 방식.
 *
 * - [SCROLL] 지금까지의 세로 스크롤(기본값).
 * - [PAGE] 본문을 화면에 맞춰 페이지로 나눠 한 장씩 넘긴다.
 */
enum class NovelReadMode { SCROLL, PAGE }

/**
 * 리더를 열 때 위아래 HUD를 보여 줄지.
 *
 * 페이지 모드는 본문이 화면 맨 위(상태 바 바로 아래)에서 시작해 위 HUD에 첫 줄이 가린다.
 * 그래서 페이지 모드에서는 메뉴를 닫고 시작하고, 가운데 탭으로 연다. 스크롤 모드는 지금까지처럼 연다.
 */
val NovelReadMode.barsVisibleOnEnter: Boolean
    get() = this != NovelReadMode.PAGE
