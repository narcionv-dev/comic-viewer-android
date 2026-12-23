package com.kkabi.comicviewer.ui.translation

import com.kkabi.comicviewer.core.translation.IntBox
import com.kkabi.comicviewer.core.translation.OcrRegionType
import com.kkabi.comicviewer.core.translation.PageTranslationOutcome
import com.kkabi.comicviewer.core.translation.PageTranslationStatus
import com.kkabi.comicviewer.core.translation.TranslationMode
import com.kkabi.comicviewer.core.translation.TranslationModelStatus
import com.kkabi.comicviewer.core.translation.TranslationRegion
import com.kkabi.comicviewer.core.translation.TranslationSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 번역 UI 순수 모델 테스트 — 영역 필터, 표시 모드 결정(합성→Overlay fallback), 배지 문구,
 * 모드 전환, 모델 상태 요약, 렌더 스펙 생성.
 */
class TranslationUiModelsTest {

    private val dialogue = TranslationRegion(0, "おはよう", "안녕", IntBox(0, 0, 100, 40), type = OcrRegionType.DIALOGUE)
    private val sfx = TranslationRegion(1, "ドン", "쿵", IntBox(100, 100, 160, 140), type = OcrRegionType.SFX)
    private val caption = TranslationRegion(2, "三日前", "3일 전", IntBox(0, 0, 300, 30), type = OcrRegionType.CAPTION)
    private val blank = TranslationRegion(3, "あ", "   ", IntBox(0, 0, 10, 10), type = OcrRegionType.DIALOGUE)

    @Test
    fun `영역 필터는 꺼짐·원문이면 비고 설정 토글대로 고른다`() {
        val regions = listOf(dialogue, sfx, caption, blank)
        assertTrue(TranslationUiModels.filterRegions(regions, TranslationSettings(enabled = false, mode = TranslationMode.OVERLAY)).isEmpty())
        assertTrue(TranslationUiModels.filterRegions(regions, TranslationSettings(enabled = true, mode = TranslationMode.ORIGINAL)).isEmpty())

        val defaults = TranslationUiModels.filterRegions(regions, TranslationSettings(enabled = true, mode = TranslationMode.OVERLAY))
        assertEquals(listOf(dialogue, caption), defaults.sortedBy { it.id })

        val sfxOn = TranslationUiModels.filterRegions(regions, TranslationSettings(enabled = true, translateSfx = true, mode = TranslationMode.OVERLAY))
        assertEquals(listOf(dialogue, sfx, caption), sfxOn.sortedBy { it.id })

        val dialogueOff = TranslationUiModels.filterRegions(regions, TranslationSettings(enabled = true, translateDialogue = false, translateSfx = true, mode = TranslationMode.OVERLAY))
        assertEquals(listOf(sfx), dialogueOff)
    }

    @Test
    fun `표시 모드는 합성 이미지가 없거나 fallback이면 Overlay로 내려간다`() {
        val overlay = TranslationSettings(enabled = true, mode = TranslationMode.OVERLAY)
        assertEquals(TranslationMode.ORIGINAL, TranslationUiModels.resolveDisplayMode(TranslationSettings(enabled = false, mode = TranslationMode.RENDERED), true, false))
        assertEquals(TranslationMode.ORIGINAL, TranslationUiModels.resolveDisplayMode(TranslationSettings(enabled = true, mode = TranslationMode.ORIGINAL), true, false))
        assertEquals(TranslationMode.OVERLAY, TranslationUiModels.resolveDisplayMode(overlay, false, false))

        val rendered = TranslationSettings(enabled = true, mode = TranslationMode.RENDERED)
        assertEquals(TranslationMode.RENDERED, TranslationUiModels.resolveDisplayMode(rendered, true, false))
        assertEquals(TranslationMode.OVERLAY, TranslationUiModels.resolveDisplayMode(rendered, false, false))
        assertEquals(TranslationMode.OVERLAY, TranslationUiModels.resolveDisplayMode(rendered, true, true))
    }

    @Test
    fun `HUD 알약을 누르면 꺼짐은 Overlay로 켜고 켜짐은 원문-Overlay-이미지 순으로 돈다`() {
        assertEquals(TranslationMode.OVERLAY, TranslationUiModels.nextMode(TranslationMode.ORIGINAL, enabled = false))
        assertEquals(TranslationMode.OVERLAY, TranslationUiModels.nextMode(TranslationMode.RENDERED, enabled = false))
        assertEquals(TranslationMode.OVERLAY, TranslationUiModels.nextMode(TranslationMode.ORIGINAL, enabled = true))
        assertEquals(TranslationMode.RENDERED, TranslationUiModels.nextMode(TranslationMode.OVERLAY, enabled = true))
        assertEquals(TranslationMode.ORIGINAL, TranslationUiModels.nextMode(TranslationMode.RENDERED, enabled = true))
    }

    @Test
    fun `진행 배지 문구는 상태마다 다르고 모델 내려받기 중에는 다운로드 문구가 우선이다`() {
        assertNull(TranslationUiModels.badgeText(null))
        assertNull(TranslationUiModels.badgeText(PageTranslationStatus.Idle))
        assertEquals("OCR 분석 중...", TranslationUiModels.badgeText(PageTranslationStatus.OcrRunning))
        assertEquals("번역 중...", TranslationUiModels.badgeText(PageTranslationStatus.Translating))
        assertEquals("이미지 복원 중...", TranslationUiModels.badgeText(PageTranslationStatus.Rendering))
        assertEquals("완료", TranslationUiModels.badgeText(PageTranslationStatus.Done(outcome())))
        assertEquals("모델 미설치 · 눌러서 받기", TranslationUiModels.badgeText(PageTranslationStatus.ModelMissing))
        assertEquals("번역 실패 · 원문 표시", TranslationUiModels.badgeText(PageTranslationStatus.Error("x")))
        assertEquals(
            "번역 모델 받는 중...",
            TranslationUiModels.badgeText(PageTranslationStatus.ModelMissing, downloadingModel = true)
        )
    }

    @Test
    fun `배지는 진행 중일 때만 동그라미를 돌리고 모델 미설치일 때만 누를 수 있다`() {
        assertTrue(TranslationUiModels.isBadgeRunning(PageTranslationStatus.OcrRunning))
        assertTrue(TranslationUiModels.isBadgeRunning(PageTranslationStatus.Translating))
        assertTrue(TranslationUiModels.isBadgeRunning(PageTranslationStatus.Rendering))
        assertTrue(TranslationUiModels.isBadgeRunning(PageTranslationStatus.Done(outcome()), downloadingModel = true))
        assertFalse(TranslationUiModels.isBadgeRunning(PageTranslationStatus.Done(outcome())))
        assertFalse(TranslationUiModels.isBadgeRunning(PageTranslationStatus.ModelMissing))

        assertTrue(TranslationUiModels.isBadgeActionable(PageTranslationStatus.ModelMissing))
        assertFalse(TranslationUiModels.isBadgeActionable(PageTranslationStatus.Done(outcome())))
        assertFalse(TranslationUiModels.isBadgeActionable(PageTranslationStatus.Error("x")))
        assertFalse(TranslationUiModels.isBadgeActionable(null))
    }

    @Test
    fun `문구 도우미는 설정 값을 사람이 읽는 형식으로 바꾼다`() {
        assertEquals("원문", TranslationUiModels.modeShortLabel(TranslationMode.ORIGINAL))
        assertEquals("번역", TranslationUiModels.modeShortLabel(TranslationMode.OVERLAY))
        assertEquals("이미지", TranslationUiModels.modeShortLabel(TranslationMode.RENDERED))
        assertEquals("얇게", TranslationUiModels.weightLabel(400))
        assertEquals("보통", TranslationUiModels.weightLabel(600))
        assertEquals("굵게", TranslationUiModels.weightLabel(800))
        assertEquals("보통", TranslationUiModels.weightLabel(650))
        assertEquals("88%", TranslationUiModels.opacityLabel(0.88f))
        assertEquals("50%", TranslationUiModels.opacityLabel(0.5f))
        assertEquals("14sp", TranslationUiModels.fontSizeLabel(14f))
        assertEquals("4dp", TranslationUiModels.paddingLabel(4f))
    }

    @Test
    fun `모델 요약은 확인 중·설치됨·미설치를 구분한다`() {
        assertEquals(TranslationUiStrings.modelChecking, TranslationUiModels.modelSummary(null))
        val installed = TranslationModelStatus(true, "ocr-v1", "ocr", true, "trans-v1", "trans")
        val missing = installed.copy(translationInstalled = false, availabilityReason = "없음")
        assertEquals(TranslationUiStrings.modelInstalled, TranslationUiModels.modelSummary(installed))
        assertEquals(TranslationUiStrings.modelMissing, TranslationUiModels.modelSummary(missing))
    }

    @Test
    fun `렌더 스펙은 꺼짐·원문·빈 영역이면 null이고 Overlay 스펙에는 필터된 영역만 담는다`() {
        val page = TranslationPageUi(
            pageKey = "ch#0",
            status = PageTranslationStatus.Done(outcome()),
            regions = listOf(dialogue, sfx, blank),
            fallbackToOverlay = false,
            mode = TranslationMode.OVERLAY
        )
        assertNull(TranslationRenderSpec.from(page, TranslationSettings(enabled = false)))
        assertNull(TranslationRenderSpec.from(page, TranslationSettings(enabled = true, mode = TranslationMode.ORIGINAL)))

        val spec = TranslationRenderSpec.from(page, TranslationSettings(enabled = true, mode = TranslationMode.OVERLAY))
        assertNotNull(spec)
        assertEquals(TranslationMode.OVERLAY, spec!!.mode)
        assertEquals(listOf(dialogue), spec.regions)
        assertNull(spec.renderedBitmap)

        // 효과음을 켜면 효과음도 포함
        val withSfx = TranslationRenderSpec.from(page, TranslationSettings(enabled = true, mode = TranslationMode.OVERLAY, translateSfx = true))
        assertEquals(listOf(dialogue, sfx), withSfx!!.regions)

        // 합성 모드인데 합성 이미지가 없으면 Overlay 스펙으로 내려간다
        val fallback = TranslationRenderSpec.from(page, TranslationSettings(enabled = true, mode = TranslationMode.RENDERED))
        assertNotNull(fallback)
        assertEquals(TranslationMode.OVERLAY, fallback!!.mode)

        // 영역이 비면 그릴 게 없다
        val emptyPage = page.copy(regions = listOf(sfx))
        assertNull(TranslationRenderSpec.from(emptyPage, TranslationSettings(enabled = true, mode = TranslationMode.OVERLAY)))
    }

    @Test
    fun `결과 요약은 모드·개수·캐시·fallback을 드러낸다`() {
        val plain = PageTranslationOutcome(listOf(dialogue), null, false, false, TranslationMode.OVERLAY)
        assertEquals("OVERLAY:1", TranslationUiModels.outcomeSummary(plain))
        val cached = plain.copy(fromCache = true)
        assertEquals("OVERLAY:1:cache", TranslationUiModels.outcomeSummary(cached))
        val fallback = PageTranslationOutcome(listOf(dialogue), null, true, false, TranslationMode.RENDERED)
        assertEquals("RENDERED:1:overlay", TranslationUiModels.outcomeSummary(fallback))
        assertEquals(TranslationUiStrings.badgeModelMissing, TranslationUiModels.outcomeSummary(null))
    }

    private fun outcome() = PageTranslationOutcome(emptyList(), null, false, false, TranslationMode.OVERLAY)
}
