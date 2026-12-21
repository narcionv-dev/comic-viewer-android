package com.kkabi.comicviewer.ui.viewer

/**
 * P2-1 리더 UX의 순수 Kotlin 모델.
 *
 * 안드로이드·Compose 없이 JVM 유닛 테스트로 그대로 확인할 수 있도록 계산만 모아 둔다.
 * 타이머(프레임 루프)·제스처·오버레이·화면 방향 적용은 [ReaderScreen]·[WebtoonReader]·
 * [PagedReader]·[ZoomBox]·[ScreenOrientationEffect]가 맡고, "언제·얼마나·어디를"의 규칙은 여기에 둔다.
 *
 * - 자동 스크롤: 속도 3단계([AutoScrollSpeed]), 실행 조건([shouldAutoScroll]), 프레임당 이동량([autoScrollDeltaPx]),
 *   회차 변경 초기화
 * - 터치 영역: 정규화 좌표 `(x, y) ∈ [0f, 1f]` → [TapZoneAction] 매핑([tapZoneAction])과 프리셋([TapZonePreset]).
 *   [TapZonePreset.DEFAULT]는 기존 좌 1/3·가운데 1/3·우 1/3 동작 그대로다.
 * - 야간 색온도: 0%=원본(오버레이 없음, null), 1~100%는 가벼운 따뜻한 색조 오버레이([WarmOverlay])
 * - 화면 방향 고정: 액티비티에 적용할 값·되돌릴 값과 `isFinishing`/`isDestroyed` 가드
 * - 확대 가드: 확대 중에는 단일 탭 페이지 넘김·자동 스크롤이 움직이지 않는다
 */
object ReaderUxModel {

    // ------------------------------------------------------------ 자동 스크롤

    /** 화면 갱신이 오래 끊겼을 때 한 프레임에 내려가는 최대 시간(밀리초). 탭·복귀 순간의 점프를 막는다. */
    const val AUTO_SCROLL_MAX_FRAME_MS = 64L

    /**
     * 지금 자동 스크롤 루프가 돌아도 되는지.
     *
     * - [enabled]: 사용자가 자동 스크롤을 켠 상태(회차가 바뀌면 꺼진다)
     * - [webtoonMode]: 세로 웹툰 모드에서만 동작한다
     * - [restored]: 이어보기 위치 복원이 끝나기 전에는 움직이지 않는다
     * - [zoomed]: 확대(핀치 줌) 중에는 멈춘다(손가락 이동과 충돌하지 않게)
     * - [foreground]: 앱이 앞에 있을 때만 돈다(백그라운드 루프 금지)
     * - [loading]: 다음 화를 여는 중에는 멈춘다
     * - [hudOpen]: 설정 시트·저장 큐 시트 같은 대화상자가 열려 있으면 멈춘다
     */
    fun shouldAutoScroll(
        enabled: Boolean,
        webtoonMode: Boolean,
        restored: Boolean,
        zoomed: Boolean,
        foreground: Boolean,
        loading: Boolean,
        hudOpen: Boolean
    ): Boolean = enabled && webtoonMode && restored && !zoomed && foreground && !loading && !hudOpen

    /**
     * 한 프레임 동안 내려갈 거리(px).
     *
     * [AutoScrollSpeed.dpPerSecond]를 화면 밀도([density])로 px로 바꾸고 경과 시간만큼 비례해 진행한다.
     * 경과 시간이 0 이하거나 밀도가 비정상이어도 안전한 값을 돌려주고, 끊긴 프레임은
     * [AUTO_SCROLL_MAX_FRAME_MS]로 잘라 갑작스러운 점프를 막는다.
     */
    fun autoScrollDeltaPx(speed: AutoScrollSpeed, density: Float, elapsedMillis: Long): Float {
        if (elapsedMillis <= 0L) return 0f
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val clampedMs = elapsedMillis.coerceAtMost(AUTO_SCROLL_MAX_FRAME_MS)
        return speed.dpPerSecond * safeDensity * (clampedMs / 1000f)
    }

    /** 회차가 바뀌면 자동 스크롤은 항상 꺼진 상태로 시작한다(다음 화에서 저절로 내려가지 않게). */
    fun autoScrollOnChapterChange(): Boolean = false

    /** HUD 알약의 자동 스크롤 토글. */
    fun toggleAutoScroll(running: Boolean): Boolean = !running

    // ------------------------------------------------------------ 터치 영역

    /** 기본 프리셋의 왼쪽 경계(1/3). 이 값보다 작으면 왼쪽 칸이다. */
    const val DEFAULT_EDGE = 1f / 3f

    /** 기본 프리셋의 오른쪽 경계(2/3). 이 값보다 크면 오른쪽 칸이다(경계 포함은 가운데 메뉴). */
    const val DEFAULT_RIGHT_EDGE = 2f / 3f

    /** 좌우 넓게 프리셋의 좌우 경계(45%, 가운데 메뉴 10%). */
    const val SIDE_HALF_EDGE = 0.45f

    /** 좌우 넓게 프리셋의 오른쪽 경계(55%). 이 값보다 크면 오른쪽 칸이다. */
    const val SIDE_HALF_RIGHT_EDGE = 0.55f

    /** 한 손 프리셋에서 "하단 다음" 영역이 시작되는 높이(55%). */
    const val ONE_HAND_NEXT_TOP = 0.55f

    /** 정규화 좌표를 [0f, 1f]로 자른다. NaN은 0으로 본다. */
    fun normalizeTapCoord(value: Float): Float = when {
        value.isNaN() -> 0f
        value < 0f -> 0f
        value > 1f -> 1f
        else -> value
    }

    /**
     * 정규화 좌표 `(x, y) ∈ [0f, 1f]`에서 이 탭이 무엇을 할지 고른다.
     *
     * - [TapZonePreset.DEFAULT]: 좌 1/3 이전 · 가운데 1/3 메뉴 · 우 1/3 다음.
     *   [reversed](일본 만화 우→좌)면 좌우를 바꾼다 — 기존 [AutoNextChapter.tapTarget]과 같은 동작이다.
     * - [TapZonePreset.SIDE_HALVES]: 왼쪽 45% 이전 · 가운데 10% 메뉴 · 오른쪽 45% 다음(좌우 반전).
     * - [TapZonePreset.TOP_BOTTOM]: 위 1/3 이전 · 가운데 1/3 메뉴 · 아래 1/3 다음(상하라 좌우 반전 없음).
     * - [TapZonePreset.ONE_HAND]: 하단 55% 다음 · 상단 왼쪽 이전 · 상단 오른쪽 메뉴.
     */
    fun tapZoneAction(
        preset: TapZonePreset,
        x: Float,
        y: Float,
        reversed: Boolean = false
    ): TapZoneAction {
        val nx = normalizeTapCoord(x)
        val ny = normalizeTapCoord(y)
        return when (preset) {
            TapZonePreset.DEFAULT -> {
                val left = if (reversed) TapZoneAction.NEXT else TapZoneAction.PREV
                val right = if (reversed) TapZoneAction.PREV else TapZoneAction.NEXT
                when {
                    nx < DEFAULT_EDGE -> left
                    nx > DEFAULT_RIGHT_EDGE -> right
                    else -> TapZoneAction.MENU
                }
            }

            TapZonePreset.SIDE_HALVES -> {
                val left = if (reversed) TapZoneAction.NEXT else TapZoneAction.PREV
                val right = if (reversed) TapZoneAction.PREV else TapZoneAction.NEXT
                when {
                    nx < SIDE_HALF_EDGE -> left
                    nx > SIDE_HALF_RIGHT_EDGE -> right
                    else -> TapZoneAction.MENU
                }
            }

            TapZonePreset.TOP_BOTTOM -> when {
                ny < DEFAULT_EDGE -> TapZoneAction.PREV
                ny > DEFAULT_RIGHT_EDGE -> TapZoneAction.NEXT
                else -> TapZoneAction.MENU
            }

            TapZonePreset.ONE_HAND -> when {
                ny >= ONE_HAND_NEXT_TOP -> TapZoneAction.NEXT
                nx < 0.5f -> TapZoneAction.PREV
                else -> TapZoneAction.MENU
            }
        }
    }

    // ------------------------------------------------------------ 야간 색온도

    /** 야간 색온도 상한(%). */
    const val NIGHT_WARMTH_MAX = 100

    /** 100%일 때 오버레이 알파. 화면이 읽히도록 옅게 둔다. */
    const val NIGHT_WARMTH_MAX_ALPHA = 0.32f

    /** 따뜻한 색조(호박색). */
    const val NIGHT_WARMTH_RED = 255
    const val NIGHT_WARMTH_GREEN = 147
    const val NIGHT_WARMTH_BLUE = 41

    fun clampNightWarmth(percent: Int): Int = percent.coerceIn(0, NIGHT_WARMTH_MAX)

    /** 저장된 정수 값을 읽는다. 없거나 범위를 벗어나면 안전하게 0~100으로 맞춘다. */
    fun parseNightWarmth(raw: Int?): Int = clampNightWarmth(raw ?: 0)

    /**
     * 야간 색온도 오버레이. **0%면 null** — 오버레이를 아예 그리지 않아 원본과 픽셀이 같다.
     * 1%부터는 [NIGHT_WARMTH_MAX_ALPHA] 비율로 알파가 커지며, 색은 늘 같은 따뜻한 색조다.
     */
    fun nightWarmthOverlay(percent: Int): WarmOverlay? {
        val clamped = clampNightWarmth(percent)
        if (clamped <= 0) return null
        val alpha = NIGHT_WARMTH_MAX_ALPHA * (clamped / NIGHT_WARMTH_MAX.toFloat())
        return WarmOverlay(
            red = NIGHT_WARMTH_RED,
            green = NIGHT_WARMTH_GREEN,
            blue = NIGHT_WARMTH_BLUE,
            alpha = alpha
        )
    }

    // ------------------------------------------------------------ 화면 방향 고정

    /**
     * 액티비티 방향을 바꿔도 되는지. 이미 끝나는 중([isFinishing])이거나 파괴된([isDestroyed])
     * 액티비티는 건드리지 않는다.
     */
    fun canChangeOrientation(isFinishing: Boolean, isDestroyed: Boolean): Boolean =
        !isFinishing && !isDestroyed

    /** 화면을 나갈 때 원래 방향으로 되돌려도 되는지(같은 가드). */
    fun canRestoreOrientation(isFinishing: Boolean, isDestroyed: Boolean): Boolean =
        !isFinishing && !isDestroyed

    /** 고른 화면 방향을 액티비티 `requestedOrientation` 값으로 옮긴다. */
    fun orientationRequest(orientation: ScreenOrientation): Int = orientation.activityOrientation

    /**
     * 리더를 나갈 때 되돌릴 방향. 리더에 들어오기 전 액티비티가 갖고 있던 값(보통 시스템 기본
     * `SCREEN_ORIENTATION_UNSPECIFIED`)을 그대로 쓴다.
     */
    fun orientationRestore(original: Int): Int = original

    // ------------------------------------------------------------ 확대 가드

    /** 확대(핀치 줌) 중에는 단일 탭 페이지 넘김을 받지 않는다. */
    fun tapAllowedWhenZoomed(zoomed: Boolean): Boolean = !zoomed

    /** 세로 웹툰의 확대 배율이 1배를 넘었는지(부동소수 오차 허용). */
    fun isWebtoonZoomed(scale: Float): Boolean = scale > 1.01f
}

/**
 * 자동 스크롤 속도 3단계. 값은 초당 화면 dp이며, 화면 밀도로 px를 계산한다.
 */
enum class AutoScrollSpeed(val dpPerSecond: Float) {

    SLOW(50f),
    NORMAL(95f),
    FAST(160f);

    /** 다음 단계(느리게 → 보통 → 빠르게 → 느리게). */
    fun next(): AutoScrollSpeed = entries[(ordinal + 1) % entries.size]

    companion object {

        val DEFAULT = NORMAL

        /** 저장된 문자열을 속도로 바꾼다. 모르는 값·빈 값·null은 기본(보통)이다. */
        fun parse(raw: String?): AutoScrollSpeed {
            val name = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.name == name } ?: DEFAULT
        }
    }
}

/** 탭 한 번이 할 일. */
enum class TapZoneAction {
    /** 이전 페이지. */
    PREV,

    /** 상·하단 HUD(메뉴) 토글. */
    MENU,

    /** 다음 페이지(마지막 페이지면 다음 화). */
    NEXT
}

/**
 * 터치 영역 프리셋. [DEFAULT]는 기존 동작(좌 1/3 이전 · 가운데 1/3 메뉴 · 우 1/3 다음) 그대로다.
 */
enum class TapZonePreset {

    /** 기본 — 좌 1/3 이전 · 가운데 1/3 메뉴 · 우 1/3 다음(기존 동작). */
    DEFAULT,

    /** 좌우 넓게 — 왼쪽 45% 이전 · 가운데 10% 메뉴 · 오른쪽 45% 다음. */
    SIDE_HALVES,

    /** 상하 — 위 1/3 이전 · 가운데 1/3 메뉴 · 아래 1/3 다음. */
    TOP_BOTTOM,

    /** 한 손 — 하단 55% 다음 · 상단 왼쪽 이전 · 상단 오른쪽 메뉴. */
    ONE_HAND;

    companion object {

        val DEFAULT_PRESET = DEFAULT

        /** 저장된 문자열을 프리셋으로 바꾼다. 모르는 값·빈 값·null은 기본이다. */
        fun parse(raw: String?): TapZonePreset {
            val name = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.name == name } ?: DEFAULT
        }
    }
}

/**
 * 야간 색온도 오버레이 한 겹. 0%일 때는 이 값 자체가 null이라 그리지 않는다.
 * Compose 색으로 바꾸는 일은 화면([ReaderScreen])이 한다.
 */
data class WarmOverlay(
    val red: Int,
    val green: Int,
    val blue: Int,
    val alpha: Float
) {
    /** 실제로 그려야 하는 오버레이인지(0% = false). */
    val isVisible: Boolean get() = alpha > 0f
}
