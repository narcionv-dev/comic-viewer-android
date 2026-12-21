package com.kkabi.comicviewer.ui.i18n

import com.kkabi.comicviewer.ui.viewer.AutoScrollSpeed
import com.kkabi.comicviewer.ui.viewer.TapZonePreset

/**
 * P2-1 리더 UX 문구 — 한국어 기준.
 *
 * [UiStrings]에 넣지 않은 이유: 그 데이터 클래스는 JVM 메서드 인자 한도(255)에 닿아 있어
 * 항목을 하나라도 더 넣으면 `ClassFormatError`가 난다([DigUiStrings]·[ShareStrings]·
 * [ApiSettingsStrings]·[BackupUiStrings]·[ErrorUiStrings]와 같은 이유). 그래서
 * 자동 스크롤·터치 영역·야간 색온도·접근성 문구만 따로 둔다.
 */
object ReaderUiStrings {

    // ---- 자동 스크롤 ----
    const val autoScroll = "자동 스크롤"
    const val autoScrollToggle = "자동 스크롤 켜기"
    const val autoScrollHint = "세로 웹툰에서 손대지 않아도 천천히 내려가요 · 화면을 탭하면 멈춥니다"
    const val autoScrollSpeed = "자동 스크롤 속도"
    const val autoScrollSpeedSlow = "느리게"
    const val autoScrollSpeedNormal = "보통"
    const val autoScrollSpeedFast = "빠르게"
    const val autoScrollPill = "자동스크롤"
    const val autoScrollStarted = "자동 스크롤을 켰어요"
    const val autoScrollPaused = "자동 스크롤을 멈췄어요"
    const val autoScrollAtEnd = "마지막 장에 닿아 자동 스크롤을 멈췄어요"
    const val autoScrollStateOn = "켜짐"
    const val autoScrollStateOff = "꺼짐"
    const val autoScrollActionStart = "자동 스크롤 시작"
    const val autoScrollActionPause = "자동 스크롤 일시정지"
    const val autoScrollWebtoonOnly = "세로 웹툰 모드에서만 자동 스크롤을 쓸 수 있어요"

    /** HUD 알약의 화면 읽기용 설명. */
    fun autoScrollPillDescription(active: Boolean): String =
        if (active) "자동 스크롤 켜짐" else "자동 스크롤 꺼짐"

    /** 속도 선택지 이름. */
    fun autoScrollSpeedLabel(speed: AutoScrollSpeed): String = when (speed) {
        AutoScrollSpeed.SLOW -> autoScrollSpeedSlow
        AutoScrollSpeed.NORMAL -> autoScrollSpeedNormal
        AutoScrollSpeed.FAST -> autoScrollSpeedFast
    }

    // ---- 터치 영역 ----
    const val tapZones = "터치 영역"
    const val tapZonesHint = "페이지 모드(가로 1장·2장·반반)에서만 적용 · 일본 만화(우→좌)는 좌우가 바뀌어요"
    const val tapZoneDefault = "기본"
    const val tapZoneSideHalves = "좌우 넓게"
    const val tapZoneTopBottom = "상하"
    const val tapZoneOneHand = "한 손"
    const val tapZoneDefaultHint = "좌 1/3 이전 · 가운데 1/3 메뉴 · 우 1/3 다음"
    const val tapZoneSideHalvesHint = "왼쪽 45% 이전 · 가운데 10% 메뉴 · 오른쪽 45% 다음"
    const val tapZoneTopBottomHint = "위 1/3 이전 · 가운데 1/3 메뉴 · 아래 1/3 다음"
    const val tapZoneOneHandHint = "하단 55% 다음 · 상단 왼쪽 이전 · 상단 오른쪽 메뉴"
    const val tapZoneChangedFormat = "터치 영역: %s"

    fun tapZoneLabel(preset: TapZonePreset): String = when (preset) {
        TapZonePreset.DEFAULT -> tapZoneDefault
        TapZonePreset.SIDE_HALVES -> tapZoneSideHalves
        TapZonePreset.TOP_BOTTOM -> tapZoneTopBottom
        TapZonePreset.ONE_HAND -> tapZoneOneHand
    }

    fun tapZoneHint(preset: TapZonePreset): String = when (preset) {
        TapZonePreset.DEFAULT -> tapZoneDefaultHint
        TapZonePreset.SIDE_HALVES -> tapZoneSideHalvesHint
        TapZonePreset.TOP_BOTTOM -> tapZoneTopBottomHint
        TapZonePreset.ONE_HAND -> tapZoneOneHandHint
    }

    // ---- 야간 색온도 ----
    const val nightWarmth = "야간 색온도"
    const val nightWarmthHint = "화면을 따뜻하게 물들여요 · 0%는 필터 없이 원본 그대로"
    const val nightWarmthZero = "0% · 원본"
    const val nightWarmthValueFormat = "%d%%"
    const val nightWarmthSliderDescription = "야간 색온도 조절"
    const val nightWarmthStateFormat = "%d퍼센트"

    /** 현재 값 표시. 0%는 "원본"이라고 알려 준다. */
    fun nightWarmthValue(percent: Int): String =
        if (percent <= 0) nightWarmthZero else nightWarmthValueFormat.format(percent)

    /** 슬라이더의 화면 읽기용 현재 값. */
    fun nightWarmthState(percent: Int): String = nightWarmthStateFormat.format(percent)

    // ---- 접근성(슬라이더·터치 안내) ----
    const val pageScrubberDescription = "페이지 이동"
    const val pageScrubberStateFormat = "%d / %d 페이지"

    fun pageScrubberState(page: Int, pageCount: Int): String =
        pageScrubberStateFormat.format(page, pageCount)

    const val autoScrollSpeedDescription = "자동 스크롤 속도 선택"

    fun tapZoneDescription(label: String): String = "터치 영역: $label"
}
