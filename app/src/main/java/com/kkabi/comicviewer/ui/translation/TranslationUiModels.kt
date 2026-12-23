package com.kkabi.comicviewer.ui.translation

import com.kkabi.comicviewer.core.translation.PageTranslationOutcome
import com.kkabi.comicviewer.core.translation.PageTranslationStatus
import com.kkabi.comicviewer.core.translation.TranslationMode
import com.kkabi.comicviewer.core.translation.TranslationModelStatus
import com.kkabi.comicviewer.core.translation.TranslationRegion
import com.kkabi.comicviewer.core.translation.TranslationSettings
import kotlin.math.roundToInt

/** 번역 UI의 순수 계산(문구·모드 전환·표시용 영역 필터·배지). */
object TranslationUiModels {

    /** 설정(켜짐·모드·효과음 토글)에 맞춰 화면에 그릴 번역 영역만 고른다. */
    fun filterRegions(regions: List<TranslationRegion>, settings: TranslationSettings): List<TranslationRegion> {
        val normalized = settings.normalized()
        if (!normalized.enabled || normalized.mode == TranslationMode.ORIGINAL) return emptyList()
        return regions.filter { normalized.shouldTranslate(it.type) && it.translatedText.isNotBlank() }
    }

    /**
     * 실제 표시 모드.
     * 합성(번역 이미지)을 고른 상태에서 합성 이미지가 없으면(실패·복잡 배경·OOM) Overlay로 내려간다.
     */
    fun resolveDisplayMode(
        settings: TranslationSettings,
        renderedAvailable: Boolean,
        fallbackToOverlay: Boolean
    ): TranslationMode {
        val normalized = settings.normalized()
        if (!normalized.enabled || normalized.mode == TranslationMode.ORIGINAL) return TranslationMode.ORIGINAL
        if (normalized.mode == TranslationMode.RENDERED && renderedAvailable && !fallbackToOverlay) {
            return TranslationMode.RENDERED
        }
        return TranslationMode.OVERLAY
    }

    /** HUD 알약을 눌렀을 때 다음에 갈 모드. 꺼져 있었으면 번역 Overlay로 켠다. */
    fun nextMode(current: TranslationMode, enabled: Boolean): TranslationMode {
        if (!enabled) return TranslationMode.OVERLAY
        return when (current) {
            TranslationMode.ORIGINAL -> TranslationMode.OVERLAY
            TranslationMode.OVERLAY -> TranslationMode.RENDERED
            TranslationMode.RENDERED -> TranslationMode.ORIGINAL
        }
    }

    fun modeShortLabel(mode: TranslationMode): String = TranslationUiStrings.modePill(mode)

    fun weightLabel(weight: Int): String = when (TranslationSettings.normalizeFontWeight(weight)) {
        400 -> TranslationUiStrings.weightLight
        800 -> TranslationUiStrings.weightBold
        else -> TranslationUiStrings.weightRegular
    }

    fun opacityLabel(opacity: Float): String {
        val percent = (opacity.coerceIn(0f, 1f) * 100f).roundToInt()
        return "$percent%"
    }

    fun fontSizeLabel(sp: Float): String = "${sp.roundToInt()}sp"

    fun paddingLabel(dp: Float): String = "${dp.roundToInt()}dp"

    /** HUD 진행 배지 문구. 보여 줄 게 없으면 null. */
    fun badgeText(status: PageTranslationStatus?, downloadingModel: Boolean = false): String? {
        if (downloadingModel) return TranslationUiStrings.badgeModelDownloading
        return when (status) {
            null, PageTranslationStatus.Idle -> null
            PageTranslationStatus.OcrRunning -> TranslationUiStrings.badgeOcrRunning
            PageTranslationStatus.Translating -> TranslationUiStrings.badgeTranslating
            PageTranslationStatus.Rendering -> TranslationUiStrings.badgeRendering
            is PageTranslationStatus.Done -> TranslationUiStrings.badgeDone
            PageTranslationStatus.ModelMissing -> TranslationUiStrings.badgeModelMissing
            is PageTranslationStatus.Error -> TranslationUiStrings.badgeError
        }
    }

    /** 배지에 진행 표시(동그라미)를 돌릴지. */
    fun isBadgeRunning(status: PageTranslationStatus?, downloadingModel: Boolean = false): Boolean {
        if (downloadingModel) return true
        return status == PageTranslationStatus.OcrRunning ||
            status == PageTranslationStatus.Translating ||
            status == PageTranslationStatus.Rendering
    }

    /** 배지를 눌러 모델 내려받기를 시작할 수 있는지. */
    fun isBadgeActionable(status: PageTranslationStatus?): Boolean =
        status == PageTranslationStatus.ModelMissing

    /** 모델 설치 상태 요약(설정 시트용). */
    fun modelSummary(status: TranslationModelStatus?): String {
        if (status == null) return TranslationUiStrings.modelChecking
        return if (status.translationInstalled) TranslationUiStrings.modelInstalled else TranslationUiStrings.modelMissing
    }

    /** 합성 결과가 캐시에서 왔는지 등 결과 요약 테스트·로그용. */
    fun outcomeSummary(outcome: PageTranslationOutcome?): String {
        if (outcome == null) return TranslationUiStrings.badgeModelMissing
        return "${outcome.mode}:${outcome.regions.size}${if (outcome.fromCache) ":cache" else ""}${if (outcome.fallbackToOverlay) ":overlay" else ""}"
    }
}
