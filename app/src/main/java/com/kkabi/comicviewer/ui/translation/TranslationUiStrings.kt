package com.kkabi.comicviewer.ui.translation

import com.kkabi.comicviewer.core.translation.OcrRegionType
import com.kkabi.comicviewer.core.translation.TranslationEngineType
import com.kkabi.comicviewer.core.translation.TranslationMode

/**
 * 일본어 만화 번역 UI 문구 — 한국어 기준.
 *
 * [com.kkabi.comicviewer.ui.i18n.UiStrings]는 JVM 인자 한도(255)에 닿아 있어 새 항목을 넣지 않는다.
 * 다른 기능별 문구 파일([ReaderUiStrings]·[DigUiStrings] 등)처럼 따로 둔다.
 */
object TranslationUiStrings {

    // ---- 설정 시트 ----
    const val sectionTitle = "일본어 번역"
    const val masterToggle = "대사 번역"
    const val masterHint = "일본어 만화 글자를 읽어 한국어로 보여 줘요 · 기기 안에서 처리"
    const val dialogueToggle = "말풍선 대사"
    const val dialogueHint = "말풍선·캡션 안의 일본어를 번역해요"
    const val sfxToggle = "효과음"
    const val sfxHint = "의성어·효과음(ドン, ゴゴゴ 같은)도 번역해요"

    const val modeTitle = "번역 표시 방식"
    const val modeOriginal = "원문"
    const val modeOverlay = "번역 Overlay"
    const val modeRendered = "번역 이미지"
    const val modeOverlayHint = "원본 위에 번역글만 겹쳐 그려요 (기본)"
    const val modeRenderedHint = "말풍선을 지우고 번역글을 합성한 이미지(beta) · 복잡한 배경은 Overlay로 자동 전환"

    const val fontTitle = "번역 글자 모양"
    const val fontSize = "글자 크기"
    const val fontSlidersFontSizeFormat = "%d"
    const val fontWeight = "글자 굵기"
    const val weightLight = "얇게"
    const val weightRegular = "보통"
    const val weightBold = "굵게"
    const val backgroundToggle = "번역 배경"
    const val backgroundHint = "번역글 뒤에 상자를 깔아 원문 글자를 가려 줘요"
    const val backgroundOpacity = "배경 투명도"
    const val paddingLabel = "여백"

    const val engineTitle = "번역 엔진"
    const val engineOnDevice = "온디바이스 (기본)"
    const val engineCloud = "클라우드 (확장 자리)"
    const val engineOnDeviceHint = "기기 안에서 번역해요 · 페이지 이미지가 밖으로 나가지 않아요"
    const val engineCloudHint = "외부 서버로 페이지가 전송될 수 있어요 · 지금은 준비 중인 자리만 있어요"
    const val cloudDialogTitle = "클라우드 번역을 켤까요?"
    const val cloudDialogConfirm = "고지 확인하고 켜기"
    const val cloudDialogCancel = "온디바이스 유지"

    const val modelTitle = "번역 모델"
    const val modelOcrLabel = "일본어 OCR"
    const val modelOcrBundled = "앱에 내장"
    const val modelTranslationLabel = "일본어 → 한국어 번역"
    const val modelInstalled = "설치됨"
    const val modelMissing = "미설치"
    const val modelChecking = "확인 중"
    const val modelDownload = "번역 모델 내려받기"
    const val modelDownloading = "번역 모델 받는 중..."
    const val modelDelete = "번역 모델 삭제"
    const val modelVersionFormat = "버전 %s"
    const val modelDownloaded = "일본어→한국어 번역 모델을 내려받았어요"
    const val modelDeleted = "번역 모델을 삭제했어요"
    const val modelDeleteFailed = "번역 모델을 삭제하지 못했어요"
    const val modelDeleteConfirmTitle = "번역 모델을 지울까요?"
    const val modelDeleteConfirmBody = "다시 번역하려면 모델을 새로 내려받아야 해요."
    const val modelDeleteConfirm = "삭제"

    fun modelDownloadFailed(reason: String): String = "번역 모델을 내려받지 못했어요: $reason"

    // ---- HUD 배지 ----
    const val badgeOcrRunning = "OCR 분석 중..."
    const val badgeTranslating = "번역 중..."
    const val badgeRendering = "이미지 복원 중..."
    const val badgeDone = "완료"
    const val badgeModelMissing = "모델 미설치 · 눌러서 받기"
    const val badgeModelDownloading = "번역 모델 받는 중..."
    const val badgeError = "번역 실패 · 원문 표시"

    // ---- HUD 알약 ----
    const val pillOriginal = "원문"
    const val pillOverlay = "번역"
    const val pillRendered = "이미지"

    fun modeLabel(mode: TranslationMode): String = when (mode) {
        TranslationMode.ORIGINAL -> modeOriginal
        TranslationMode.OVERLAY -> modeOverlay
        TranslationMode.RENDERED -> modeRendered
    }

    fun modeHint(mode: TranslationMode): String = when (mode) {
        TranslationMode.ORIGINAL -> "번역 표시 없이 원문 그대로"
        TranslationMode.OVERLAY -> modeOverlayHint
        TranslationMode.RENDERED -> modeRenderedHint
    }

    fun modePill(mode: TranslationMode): String = when (mode) {
        TranslationMode.ORIGINAL -> pillOriginal
        TranslationMode.OVERLAY -> pillOverlay
        TranslationMode.RENDERED -> pillRendered
    }

    fun modePillDescription(mode: TranslationMode): String = "번역 표시: ${modeLabel(mode)}"

    fun engineLabel(engine: TranslationEngineType): String = when (engine) {
        TranslationEngineType.ON_DEVICE -> engineOnDevice
        TranslationEngineType.CLOUD -> engineCloud
    }

    fun regionTypeLabel(type: OcrRegionType): String = when (type) {
        OcrRegionType.DIALOGUE -> dialogueToggle
        OcrRegionType.SFX -> sfxToggle
        OcrRegionType.CAPTION -> "캡션"
        OcrRegionType.UNKNOWN -> "기타"
    }

    fun badgeErrorDetail(message: String): String = "번역 실패 · 원문 표시 ($message)"
}
