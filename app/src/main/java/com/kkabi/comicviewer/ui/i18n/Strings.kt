package com.kkabi.comicviewer.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf

/** 앱에서 고를 수 있는 표시 언어. 설정 시트에서 바로 바꾼다. */
enum class AppLanguage { KO, EN }

/**
 * 화면에 보이는 모든 문장을 한곳에 모아 둔다.
 *
 * 안드로이드 리소스 대신 코드에 둔 이유: 앱 안에서 언어를 즉시 바꾸는 기능(한국어/English)을
 * appcompat 없이 구현해야 하고, 4개 보기 모드·설정 시트처럼 같은 문장을 뷰어와 홈이 함께 쓰기 때문이다.
 * (앱 이름처럼 시스템이 읽는 값은 `res/values/strings.xml`에서 그대로 쓴다.)
 */
data class UiStrings(
    // 앱 · 홈
    val appName: String,
    val tagline: String,
    val urlLabel: String,
    val urlPlaceholder: String,
    val paste: String,
    val pasteDone: String,
    val pasteEmpty: String,
    val open: String,
    val opening: String,
    val openEmpty: String,
    val tabRecent: String,
    val tabFavorites: String,
    val tabLibrary: String,
    val emptyRecentTitle: String,
    val emptyRecentBody: String,
    val emptyFavoriteTitle: String,
    val emptyFavoriteBody: String,
    val emptyLibraryTitle: String,
    val emptyLibraryBody: String,
    val continueReading: String,
    val delete: String,
    val removed: String,
    val reading: String,
    val finished: String,
    val settings: String,
    val close: String,
    val justNow: String,
    val minutesAgo: String,
    val hoursAgo: String,
    val daysAgo: String,
    val libraryHint: String,

    // 뷰어
    val back: String,
    val readingMode: String,
    val viewSettings: String,
    val modeWebtoon: String,
    val modeSingle: String,
    val modeDouble: String,
    val modeSplit: String,
    val modeWebtoonHint: String,
    val modeSingleHint: String,
    val modeDoubleHint: String,
    val modeSplitHint: String,
    val modeShortWebtoon: String,
    val modeShortSingle: String,
    val modeShortDouble: String,
    val modeShortSplit: String,
    val splitDirection: String,
    val splitLtr: String,
    val splitRtl: String,
    val rotation: String,
    val rotated: String,
    val favorite: String,
    val favoriteAdded: String,
    val favoriteRemoved: String,
    val markFinished: String,
    val markedFinished: String,
    val unmarkedFinished: String,
    val prevChapter: String,
    val nextChapter: String,
    val retry: String,
    val loading: String,
    val closeBars: String,
    val showBars: String,
    val finishedBadge: String,
    val readerHint: String,

    // 설정
    val theme: String,
    val themeSystem: String,
    val themeLight: String,
    val themeDark: String,
    val defaultMode: String,
    val language: String,
    val languageKo: String,
    val languageEn: String,
    val settingsHint: String
)

val KoreanStrings = UiStrings(
    appName = "만화 뷰어",
    tagline = "주소만 넣으면 바로 읽는 만화 뷰어",
    urlLabel = "만화 주소",
    urlPlaceholder = "https://example.com/episode/12",
    paste = "붙여넣기",
    pasteDone = "링크를 붙여넣었어요",
    pasteEmpty = "클립보드에 주소가 없어요",
    open = "열기",
    opening = "여는 중",
    openEmpty = "주소를 먼저 넣어 주세요",
    tabRecent = "최근 기록",
    tabFavorites = "즐겨찾기",
    tabLibrary = "보관함",
    emptyRecentTitle = "아직 읽은 만화가 없어요",
    emptyRecentBody = "위에 주소를 붙여넣고 열기를 누르면\n여기에 읽던 자리와 함께 쌓입니다.",
    emptyFavoriteTitle = "즐겨찾기가 비어 있어요",
    emptyFavoriteBody = "읽는 화면 위쪽 하트를 누르면\n다시 보고 싶은 작품이 여기에 담깁니다.",
    emptyLibraryTitle = "보관함이 비어 있어요",
    emptyLibraryBody = "읽기 시작한 작품은 자동으로 담기고,\n끝까지 읽으면 완독으로 표시됩니다.",
    continueReading = "이어보기",
    delete = "삭제",
    removed = "목록에서 지웠어요",
    reading = "읽는 중",
    finished = "완독",
    settings = "설정",
    close = "닫기",
    justNow = "방금",
    minutesAgo = "%d분 전",
    hoursAgo = "%d시간 전",
    daysAgo = "%d일 전",
    libraryHint = "읽던 작품은 보관함에 자동으로 담겨요",

    back = "뒤로",
    readingMode = "읽기 모드",
    viewSettings = "보기 설정",
    modeWebtoon = "세로 웹툰",
    modeSingle = "가로 1장",
    modeDouble = "가로 2장",
    modeSplit = "반반 모드",
    modeWebtoonHint = "이미지를 끊김 없이 위에서 아래로",
    modeSingleHint = "한 장씩 좌우로 넘기기",
    modeDoubleHint = "두 장을 나란히 (태블릿·가로 화면)",
    modeSplitHint = "양면 스캔을 좌/우로 나눠 크게",
    modeShortWebtoon = "웹툰",
    modeShortSingle = "1장",
    modeShortDouble = "2장",
    modeShortSplit = "반반",
    splitDirection = "반반모드 방향",
    splitLtr = "좌 → 우 (한국 만화)",
    splitRtl = "우 → 좌 (일본 만화)",
    rotation = "화면 회전",
    rotated = "%d°로 돌렸어요",
    favorite = "즐겨찾기",
    favoriteAdded = "즐겨찾기에 담았어요",
    favoriteRemoved = "즐겨찾기에서 뺐어요",
    markFinished = "완독으로 표시",
    markedFinished = "완독으로 표시했어요",
    unmarkedFinished = "완독 표시를 풀었어요",
    prevChapter = "이전화",
    nextChapter = "다음화",
    retry = "다시 시도",
    loading = "불러오는 중",
    closeBars = "화면을 탭하면 위아래 바가 숨겨져요",
    showBars = "화면을 탭하면 위아래 바가 나타나요",
    finishedBadge = "완독",
    readerHint = "탭: 바 숨기기 · 더블탭: 확대 · 핀치: 줌",

    theme = "테마",
    themeSystem = "시스템",
    themeLight = "라이트",
    themeDark = "다크",
    defaultMode = "기본 읽기 모드",
    language = "언어",
    languageKo = "한국어",
    languageEn = "English",
    settingsHint = "설정은 이 기기에 저장돼요"
)

val EnglishStrings = UiStrings(
    appName = "Comic Viewer",
    tagline = "Paste a link and start reading",
    urlLabel = "Comic URL",
    urlPlaceholder = "https://example.com/episode/12",
    paste = "Paste",
    pasteDone = "Link pasted",
    pasteEmpty = "Nothing to paste from the clipboard",
    open = "Open",
    opening = "Opening",
    openEmpty = "Enter a URL first",
    tabRecent = "Recent",
    tabFavorites = "Favorites",
    tabLibrary = "Library",
    emptyRecentTitle = "Nothing read yet",
    emptyRecentBody = "Paste a link above and press Open.\nYour place will be kept here.",
    emptyFavoriteTitle = "No favorites yet",
    emptyFavoriteBody = "Tap the heart at the top of the reader\nto keep a comic here.",
    emptyLibraryTitle = "Your library is empty",
    emptyLibraryBody = "Comics you start reading are added here,\nand marked finished when you reach the end.",
    continueReading = "Continue",
    delete = "Delete",
    removed = "Removed from the list",
    reading = "Reading",
    finished = "Finished",
    settings = "Settings",
    close = "Close",
    justNow = "just now",
    minutesAgo = "%dm ago",
    hoursAgo = "%dh ago",
    daysAgo = "%dd ago",
    libraryHint = "Comics you read are added to the library",

    back = "Back",
    readingMode = "Reading mode",
    viewSettings = "View settings",
    modeWebtoon = "Webtoon",
    modeSingle = "Single page",
    modeDouble = "Two pages",
    modeSplit = "Split mode",
    modeWebtoonHint = "Seamless vertical scroll",
    modeSingleHint = "One page at a time",
    modeDoubleHint = "Two pages side by side",
    modeSplitHint = "Split wide spreads into halves",
    modeShortWebtoon = "Webtoon",
    modeShortSingle = "1 page",
    modeShortDouble = "2 pages",
    modeShortSplit = "Split",
    splitDirection = "Split direction",
    splitLtr = "Left → Right",
    splitRtl = "Right → Left",
    rotation = "Rotation",
    rotated = "Rotated to %d°",
    favorite = "Favorite",
    favoriteAdded = "Added to favorites",
    favoriteRemoved = "Removed from favorites",
    markFinished = "Mark as finished",
    markedFinished = "Marked as finished",
    unmarkedFinished = "Marked as reading",
    prevChapter = "Previous",
    nextChapter = "Next",
    retry = "Retry",
    loading = "Loading",
    closeBars = "Tap the page to hide the bars",
    showBars = "Tap the page to show the bars",
    finishedBadge = "Finished",
    readerHint = "Tap: bars · Double tap: zoom · Pinch: zoom",

    theme = "Theme",
    themeSystem = "System",
    themeLight = "Light",
    themeDark = "Dark",
    defaultMode = "Default mode",
    language = "Language",
    languageKo = "한국어",
    languageEn = "English",
    settingsHint = "Settings are saved on this device"
)

fun stringsFor(language: AppLanguage): UiStrings =
    if (language == AppLanguage.EN) EnglishStrings else KoreanStrings

val LocalStrings = staticCompositionLocalOf { KoreanStrings }

/** "12 / 40" 처럼 페이지 표시를 만든다. 언어와 무관하게 같은 모양을 쓴다. */
fun pageCounter(page: Int, total: Int): String =
    "${page.coerceAtLeast(0)} / ${total.coerceAtLeast(0)}"

/** [timestamp]를 "3시간 전"처럼 사람이 읽기 쉬운 문장으로 바꾼다. */
fun relativeTime(timestamp: Long, strings: UiStrings, now: Long = System.currentTimeMillis()): String {
    if (timestamp <= 0L) return strings.justNow
    val diff = (now - timestamp).coerceAtLeast(0L)
    val minutes = diff / 60_000L
    return when {
        minutes < 1L -> strings.justNow
        minutes < 60L -> strings.minutesAgo.format(minutes.toInt())
        minutes < 60L * 24L -> strings.hoursAgo.format((minutes / 60L).toInt())
        else -> strings.daysAgo.format((minutes / (60L * 24L)).toInt())
    }
}
