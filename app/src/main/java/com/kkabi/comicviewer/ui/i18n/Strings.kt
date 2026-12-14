package com.kkabi.comicviewer.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf

/** 앱에서 고를 수 있는 표시 언어. 설정 시트에서 바로 바꾼다. */
enum class AppLanguage { KO, EN, ZH }

/**
 * 화면에 보이는 모든 문장을 한곳에 모아 둔다.
 *
 * 안드로이드 리소스 대신 코드에 둔 이유: 앱 안에서 언어를 즉시 바꾸는 기능(한국어/English/中文)을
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
    val openHint: String,
    val recentLinks: String,
    val clearInput: String,
    val fillInput: String,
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
    val prevPage: String,
    val nextPage: String,
    val prefetchReady: String,
    val tapZonePrev: String,
    val tapZoneCenter: String,
    val tapZoneNext: String,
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
    val languageZh: String,
    val appearance: String,
    val keepScreenOn: String,
    val keepScreenOnHint: String,
    val tapZoneGuide: String,
    val tapZoneGuideHint: String,
    val hideSmallImages: String,
    val hideSmallImagesHint: String,
    val settingsHint: String,

    // 이미지·새로고침 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val imageLoadFailed: String = "이미지를 불러오지 못했어요",
    val imageRetry: String = "다시 불러오기",
    val openFailed: String = "페이지를 열지 못했어요.",
    val refresh: String = "새로고침",
    val refreshed: String = "이미지를 다시 불러오는 중이에요",
    val modeStaysForSession: String = "고른 모드는 다음 화에도 이어져요",

    // 화 저장(오프라인)·보관함 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val download: String = "저장",
    val downloaded: String = "저장됨",
    val downloadRetry: String = "다시 시도",
    val downloadCancel: String = "저장 취소",
    val downloadStarted: String = "이 화를 저장하기 시작했어요",
    val downloadCancelled: String = "저장을 취소했어요",
    val downloadDone: String = "저장을 마쳤어요",
    val downloadRemoved: String = "저장된 화를 지웠어요",
    val downloadDeleteTitle: String = "저장된 화를 지울까요?",
    val downloadDeleteBody: String = "인터넷 없이 보려고 받아 둔 이미지를 지워요.\n나중에 사이트에서 다시 받을 수 있어요.",
    val downloadDeleteConfirm: String = "지우기",
    val tabOffline: String = "저장됨",
    val emptyOfflineTitle: String = "저장된 화가 없어요",
    val emptyOfflineBody: String = "뷰어 위쪽 저장 버튼을 누르면\n이 화를 인터넷 없이 볼 수 있게 받아 둡니다.",
    val offlineBadge: String = "오프라인",
    val chapterPages: String = "%d장",

    // 다음 화 자동 넘김 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val autoNextHint: String = "다음 화로 넘어갑니다…",
    val autoNextTap: String = "탭하면 바로 넘어가요",
    val autoNextLoading: String = "다음 화를 여는 중…",
    val lastChapter: String = "마지막 화예요",

    // 회차 묶음 저장 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    /** 묶음 저장 화 수 버튼 줄의 제목. */
    val batchSaveTitle: String = "묶음 저장",
    /** 화 수 버튼의 라벨. 좁은 화면에서 두 줄로 나눠도 넘치지 않도록 "N화"로 짧게 쓴다. */
    val batchSave5: String = "5화",
    val batchSave10: String = "10화",
    val batchSave20: String = "20화",
    val batchSave50: String = "50화",
    val batchSave100: String = "100화",
    val batchPreparing: String = "준비 중",
    /** "3/5화 · 원피스 12화" 처럼 진행률과 지금 받는 화를 함께 쓴다. */
    val batchProgress: String = "%1\$d/%2\$d화 · %3\$s",
    val batchProgressNoTitle: String = "%1\$d/%2\$d화",
    val batchResult: String = "%1\$d화 중 %2\$d화 저장",
    val batchResultFailed: String = "%1\$d화 중 %2\$d화 저장 · %3\$d화 실패",
    val batchStopped: String = "일찍 멈췄어요: %s",
    val batchFailedTitle: String = "저장하지 못한 화",
    val batchRetryFailed: String = "실패한 화 다시 받기",
    val batchNote: String = "앱을 다시 켜면 이어받지 않아요. 받은 화는 그대로 남아요.",
    val batchDismiss: String = "닫기",

    // 묶음 저장 진행량 (2026-12-11 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    /** 지금 받는 화의 이미지 진행("41/98장"). 받는 중이 아니거나 장 수를 모르면 보이지 않는다. */
    val batchImages: String = "%1\$d/%2\$d장",
    /** 아직 받지 않은 화 수("2화 남음"). */
    val batchRemaining: String = "%d화 남음",

    // 보관함 비우기 (2026-12-11 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val libraryClear: String = "보관함 비우기",
    /** 보관함 탭 맨 위에 담긴 작품 수("작품 12개"). */
    val libraryItems: String = "작품 %d개",
    val libraryClearTitle: String = "보관함을 비울까요?",
    val libraryClearBody: String = "보관함에 담긴 %d개 작품과 최근 기록을 비워요.\n즐겨찾기·저장된 화·보던 자리는 그대로 남아요.",
    val libraryClearConfirm: String = "비우기",
    val libraryCleared: String = "보관함을 비웠어요",

    // 작품별 폴더 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val folderChapterCount: String = "%d화 저장",
    val folderTotalSize: String = "총 %s",
    val folderExpand: String = "펼치기",
    val folderCollapse: String = "접기",
    val folderDelete: String = "폴더 삭제",
    val folderDeleteTitle: String = "이 작품의 저장본을 지울까요?",
    val folderDeleteBody: String = "폴더 안의 저장된 화를 모두 지워요.\n나중에 사이트에서 다시 받을 수 있어요.",
    val folderDeleted: String = "%d개 화 저장본을 지웠어요",

    // 작은 브라우저 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val tabBrowser: String = "브라우저",
    val browserUrlPlaceholder: String = "주소 입력 (예: example.com/episode/12)",
    val browserOpenInReader: String = "뷰어로 열기",
    val browserCannotOpen: String = "이 페이지는 열 수 없어요",
    val browserBadScheme: String = "http·https 주소만 열 수 있어요",
    val browserInvalidUrl: String = "주소를 확인해 주세요",
    val browserBack: String = "뒤로",
    val browserForward: String = "앞으로",
    val browserReload: String = "새로고침",
    val browserEmptyTitle: String = "여기서 만화를 찾아보세요",
    val browserEmptyBody: String = "주소를 넣고 열기를 누르면 앱 안에서 열립니다.\n보던 페이지에서 \"뷰어로 열기\"를 누르면 바로 읽어요.",

    // 다 본 저장 회차 자동 삭제 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val autoDelete: String = "자동 삭제",
    val autoDeleteHint: String = "저장한 화를 끝까지 보면 기기에서 지워 공간을 비웁니다. 오프라인으로 다시 볼 화는 즐겨찾기에 넣어 두세요.",
    val purgedOne: String = "저장본을 지웠어요",
    val purgedMany: String = "%d개 화 저장본을 지웠어요",

    // 만화 / 소설 탭 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val tabComic: String = "만화",
    val tabNovel: String = "소설",
    val browserOpenInNovel: String = "소설로 열기",

    // 소설 탭 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val novelUrlLabel: String = "소설 주소",
    val novelUrlPlaceholder: String = "https://example.com/novel/12",
    val novelOpen: String = "소설로 열기",
    val novelOpening: String = "여는 중",
    val novelOpenHint: String = "회차 주소를 넣으면 본문만 뽑아 이어 읽어요",
    val novelLimitNotice: String = "동적 뷰어·로그인 화면은 브라우저 탭에서 연 뒤 「소설로 열기」를 누르면 본문을 가져와요.",
    val novelOpenInBrowser: String = "브라우저로 열기",
    val novelRecentLinks: String = "최근에 연 소설",
    val novelTabRecent: String = "최근 소설",
    val novelTabSaved: String = "저장된 소설",
    val novelHomeHint: String = "저장한 소설은 작품별 폴더에 쌓여요",
    val novelNeedCore: String = "소설 본문 추출은 아직 연결 전이에요. 화면·설정·저장 폴더는 먼저 준비해 뒀어요.",
    val emptyNovelRecentTitle: String = "아직 연 소설이 없어요",
    val emptyNovelRecentBody: String = "위에 회차 주소를 넣고 소설로 열기를 누르면\n읽던 자리와 함께 여기에 쌓입니다.",
    val emptyNovelSavedTitle: String = "저장된 소설이 없어요",
    val emptyNovelSavedBody: String = "리더 아래 5화~100화 저장을 누르면\n작품별 폴더에 본문이 쌓입니다.",
    val novelSeriesChapters: String = "%d화 저장",
    val novelChapterChars: String = "%s자",
    val novelSavedBadge: String = "저장됨",
    val novelSaveDone: String = "이 화를 저장했어요",
    val novelSaveFailed: String = "저장하지 못했어요",
    val novelExport: String = ".txt로 내보내기",
    val novelExportEmpty: String = "저장된 본문이 없어 내보낼 수 없어요",
    val novelExportDone: String = "\"%s\" 파일로 저장했어요",
    val novelExportFailed: String = "파일을 저장하지 못했어요",

    // 소설 리더 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val novelDisplay: String = "읽기 설정",
    val novelFontSize: String = "글자 크기",
    val novelLineHeight: String = "줄 간격",
    val novelMargin: String = "여백",
    val novelBackground: String = "배경",
    val novelThemeLight: String = "밝게",
    val novelThemeSepia: String = "세피아",
    val novelThemeDark: String = "어둡게",
    val novelSampleText: String = "이렇게 보여요. 글자 크기와 줄 간격을 맞춰 보세요.",
    val novelFontSizeValue: String = "%dsp",
    val novelLineHeightValue: String = "%.1f",
    val novelMarginValue: String = "%ddp",
    val novelReaderHint: String = "탭: 메뉴 · 맨 아래: 다음 화",
    val novelEmptyBody: String = "이 화에는 본문이 없어요",

    // 소설 페이지 넘김 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val novelReadMode: String = "읽기 방식",
    val novelReadModeScroll: String = "스크롤",
    val novelReadModePage: String = "페이지",
    val novelPageHint: String = "탭: 메뉴 · 좌우: 페이지",
    val novelPageIndicator: String = "%1\$d / %2\$d쪽",

    // 브라우저 렌더링 본문 (2026-12-09 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val browserCaptureBody: String = "본문 가져오는 중",
    val novelBrowserNeeded: String = "이 사이트는 브라우저에서 그린 화면만 읽을 수 있어요.",
    val novelBrowserNeededHint: String = "브라우저로 열어 「소설로 열기」를 누르면 이어서 읽을 수 있어요.",

    // 저장 속도 설정 (2026-12-13 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    /** 설정 시트의 구역 제목. */
    val downloadSpeed: String = "저장 속도",
    /** 전역 동시성 슬라이더의 제목. */
    val globalConcurrency: String = "한 번에 받을 이미지",
    val globalConcurrencyHint: String = "여러 장을 동시에 받아 저장이 빨라져요. 너무 높으면 사이트가 막을 수 있어요.",
    /** 호스트 동시성 슬라이더의 제목. */
    val hostConcurrency: String = "사이트 하나에서 한 번에",
    val hostConcurrencyHint: String = "같은 사이트에 동시에 보내는 요청 수예요.",
    /** 초당 요청 제한 칩 줄의 제목. */
    val hostRequestRate: String = "사이트별 초당 요청",
    val hostRequestRateHint: String = "제한 없음이면 사이트가 정한 만큼 보내요",
    val rateNone: String = "제한 없음",
    val ratePerSecond: String = "초당 %d회",
    val concurrencyValue: String = "%d장",
    /** 설정 시트 위쪽 요약("동시 8장 · 사이트 4장 · 제한 없음"). */
    val downloadSummary: String = "동시 %1\$d장 · 사이트 %2\$d장 · %3\$s",
    val downloadSpeedNote: String = "바꾼 값은 다음 저장부터 적용돼요",

    // 브라우저 확인(차단) 안내 (2026-12-13 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    val needsBrowserTitle: String = "브라우저로 한 번 열어 주세요",
    /** 사이트 이름을 넣어 보여 준다. */
    val needsBrowserBody: String = "%s 사이트가 자동 저장을 막았어요. 브라우저로 열어 확인을 통과한 뒤 다시 저장하면 이어서 받아요.",
    val needsBrowserOpen: String = "브라우저로 열기",
    val needsBrowserRetry: String = "다시 저장",
    val needsBrowserOpened: String = "브라우저로 열었어요. 확인을 통과한 뒤 닫으면 이어서 저장할게요",
    val needsBrowserReturned: String = "브라우저 세션으로 다시 저장을 시작했어요",

    // 화면 선명화 (2026-12-14 추가 — 한국어·영어·중국어 모두 넣는다)
    /** 뷰어 설정 시트의 구역 제목. */
    val imageSharpening: String = "화면 선명화",
    val sharpeningOff: String = "끔",
    val sharpeningWeak: String = "약함",
    val sharpeningNormal: String = "보통",
    val sharpeningStrong: String = "강함",
    val sharpeningHint: String = "선화와 대사 글자가 또렷해져요 · Android 13 이상",

    // 화면 방향 고정 (2026-12-14 추가 — 한국어 기준. 다른 언어는 한국어 기본값을 그대로 쓴다)
    /** 설정 시트의 구역 제목(기기 화면 방향). 본문을 돌리는 「화면 회전」과 다른 항목이다. */
    val screenOrientation: String = "화면 방향",
    val orientationAuto: String = "자동",
    val orientationPortrait: String = "세로 고정",
    val orientationLandscape: String = "가로 고정",
    val orientationHint: String = "폰을 기울여도 화면이 돌아가지 않아요 · 뷰어를 닫으면 자동으로 돌아가요",
    /** 빠른 버튼·시트에서 방향을 바꿨을 때의 알림. %s에 방향 이름이 들어간다. */
    val orientationChanged: String = "화면 방향: %s"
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
    openHint = "주소를 넣고 열기를 누르면 바로 읽어요",
    recentLinks = "최근에 연 주소",
    clearInput = "지우기",
    fillInput = "주소를 채웠어요",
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
    prevPage = "이전 페이지",
    nextPage = "다음 페이지",
    prefetchReady = "다음 화를 미리 받아 뒀어요",
    tapZonePrev = "이전 화면",
    tapZoneCenter = "메뉴",
    tapZoneNext = "다음 화면",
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
    languageZh = "中文",
    appearance = "화면",
    keepScreenOn = "화면 꺼짐 방지",
    keepScreenOnHint = "읽는 동안 화면이 꺼지지 않아요",
    tapZoneGuide = "탭 존 안내",
    tapZoneGuideHint = "뷰어를 열 때 좌·중앙·우 터치 안내를 잠깐 보여 줘요",
    hideSmallImages = "작은 아이콘·배너 숨기기",
    hideSmallImagesHint = "110px 미만 이미지는 빼고 그려요",
    settingsHint = "설정은 이 기기에 저장돼요",

    imageLoadFailed = "이미지를 불러오지 못했어요",
    imageRetry = "다시 불러오기",
    openFailed = "페이지를 열지 못했어요.",
    refresh = "새로고침",
    refreshed = "이미지를 다시 불러오는 중이에요",
    modeStaysForSession = "고른 모드는 다음 화에도 이어져요",

    imageSharpening = "화면 선명화",
    sharpeningOff = "끔",
    sharpeningWeak = "약함",
    sharpeningNormal = "보통",
    sharpeningStrong = "강함",
    sharpeningHint = "선화와 대사 글자가 또렷해져요 · Android 13 이상",

    screenOrientation = "화면 방향",
    orientationAuto = "자동",
    orientationPortrait = "세로 고정",
    orientationLandscape = "가로 고정",
    orientationHint = "폰을 기울여도 화면이 돌아가지 않아요 · 뷰어를 닫으면 자동으로 돌아가요",
    orientationChanged = "화면 방향: %s"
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
    openHint = "Paste a link and press Open to start reading",
    recentLinks = "Recently opened",
    clearInput = "Clear",
    fillInput = "URL filled in",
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
    prevPage = "Previous page",
    nextPage = "Next page",
    prefetchReady = "Next chapter is preloaded",
    tapZonePrev = "Previous",
    tapZoneCenter = "Menu",
    tapZoneNext = "Next",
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
    languageZh = "中文",
    appearance = "Display",
    keepScreenOn = "Keep screen on",
    keepScreenOnHint = "The screen stays awake while you read",
    tapZoneGuide = "Tap zone guide",
    tapZoneGuideHint = "Briefly shows the left · center · right tap areas when you open the reader",
    hideSmallImages = "Hide tiny images",
    hideSmallImagesHint = "Skips images narrower than 110px",
    settingsHint = "Settings are saved on this device",

    imageSharpening = "Image sharpening",
    sharpeningOff = "Off",
    sharpeningWeak = "Light",
    sharpeningNormal = "Normal",
    sharpeningStrong = "Strong",
    sharpeningHint = "Makes lines and lettering crisper · Android 13 and up"
)

val ChineseStrings = UiStrings(
    appName = "漫画阅读器",
    tagline = "粘贴链接即可开始阅读",
    urlLabel = "漫画地址",
    urlPlaceholder = "https://example.com/episode/12",
    paste = "粘贴",
    pasteDone = "已粘贴链接",
    pasteEmpty = "剪贴板里没有地址",
    open = "打开",
    opening = "打开中",
    openEmpty = "请先输入地址",
    openHint = "粘贴地址后点打开即可阅读",
    recentLinks = "最近打开",
    clearInput = "清空",
    fillInput = "已填入地址",
    tabRecent = "最近",
    tabFavorites = "收藏",
    tabLibrary = "书架",
    emptyRecentTitle = "还没有读过漫画",
    emptyRecentBody = "在上方粘贴链接并点打开，\n阅读进度会保存在这里。",
    emptyFavoriteTitle = "还没有收藏",
    emptyFavoriteBody = "在阅读页顶部点爱心，\n想再看一遍的作品会放在这里。",
    emptyLibraryTitle = "书架是空的",
    emptyLibraryBody = "开始阅读的作品会自动加入书架，\n读到结尾会标记为已读完。",
    continueReading = "继续阅读",
    delete = "删除",
    removed = "已从列表中移除",
    reading = "阅读中",
    finished = "已读完",
    settings = "设置",
    close = "关闭",
    justNow = "刚刚",
    minutesAgo = "%d分钟前",
    hoursAgo = "%d小时前",
    daysAgo = "%d天前",
    libraryHint = "读过的作品会自动加入书架",

    back = "返回",
    readingMode = "阅读模式",
    viewSettings = "显示设置",
    modeWebtoon = "竖排条漫",
    modeSingle = "单页",
    modeDouble = "双页",
    modeSplit = "对半模式",
    modeWebtoonHint = "图片上下无缝滚动",
    modeSingleHint = "一次一页，左右翻页",
    modeDoubleHint = "两页并排（平板·横屏）",
    modeSplitHint = "把跨页扫描图左右拆开放大",
    modeShortWebtoon = "条漫",
    modeShortSingle = "单页",
    modeShortDouble = "双页",
    modeShortSplit = "对半",
    splitDirection = "对半模式方向",
    splitLtr = "左 → 右（韩国漫画）",
    splitRtl = "右 → 左（日本漫画）",
    rotation = "画面旋转",
    rotated = "已旋转 %d°",
    favorite = "收藏",
    favoriteAdded = "已加入收藏",
    favoriteRemoved = "已取消收藏",
    markFinished = "标记为已读完",
    markedFinished = "已标记为读完",
    unmarkedFinished = "已取消读完标记",
    prevChapter = "上一话",
    nextChapter = "下一话",
    prevPage = "上一页",
    nextPage = "下一页",
    prefetchReady = "下一话已预载",
    tapZonePrev = "上一页",
    tapZoneCenter = "菜单",
    tapZoneNext = "下一页",
    retry = "重试",
    loading = "加载中",
    closeBars = "点一下画面可隐藏上下栏",
    showBars = "点一下画面可显示上下栏",
    finishedBadge = "已读完",
    readerHint = "单击：隐藏栏 · 双击：放大 · 双指：缩放",

    theme = "主题",
    themeSystem = "跟随系统",
    themeLight = "浅色",
    themeDark = "深色",
    defaultMode = "默认阅读模式",
    language = "语言",
    languageKo = "한국어",
    languageEn = "English",
    languageZh = "中文",
    appearance = "画面",
    keepScreenOn = "防止息屏",
    keepScreenOnHint = "阅读时屏幕不会熄灭",
    tapZoneGuide = "点击区域提示",
    tapZoneGuideHint = "打开阅读器时短暂显示左·中·右点击提示",
    hideSmallImages = "隐藏小图标·横幅",
    hideSmallImagesHint = "不显示小于 110px 的图片",
    settingsHint = "设置会保存在本机",

    imageSharpening = "画面锐化",
    sharpeningOff = "关闭",
    sharpeningWeak = "弱",
    sharpeningNormal = "标准",
    sharpeningStrong = "强",
    sharpeningHint = "让线条和台词更清晰 · Android 13 及以上"
)

fun stringsFor(language: AppLanguage): UiStrings = when (language) {
    AppLanguage.KO -> KoreanStrings
    AppLanguage.EN -> EnglishStrings
    AppLanguage.ZH -> ChineseStrings
}

val LocalStrings = staticCompositionLocalOf { KoreanStrings }

/** "12 / 40" 처럼 페이지 표시를 만든다. 언어와 무관하게 같은 모양을 쓴다. */
fun pageCounter(page: Int, total: Int): String =
    "${page.coerceAtLeast(0)} / ${total.coerceAtLeast(0)}"

/**
 * 저장한 화의 크기를 "820KB" · "1.2MB"처럼 짧게 쓴다.
 * 보관함 목록과 저장 완료 안내에서 쓴다(숫자 단위는 언어와 상관없이 KB·MB로 통일).
 */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0KB"
    val unit = 1024.0
    return when {
        bytes < 1024L -> "${bytes}B"
        bytes < 1024L * 1024L -> "${oneDecimal(bytes / unit)}KB"
        else -> "${oneDecimal(bytes / (unit * unit))}MB"
    }
}

/** 소수 첫째 자리까지 쓰되 .0은 떼어 낸다(1.2, 12). */
private fun oneDecimal(value: Double): String {
    val tenths = kotlin.math.round(value * 10.0).toLong()
    return if (tenths % 10L == 0L) {
        (tenths / 10L).toString()
    } else {
        String.format(java.util.Locale.US, "%.1f", tenths / 10.0)
    }
}

/** [timestamp]를 "3시간 전"처럼 사람이 읽기 쉽게(그 언어로) 바꾼다. */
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
