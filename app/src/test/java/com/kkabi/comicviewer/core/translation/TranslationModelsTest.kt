package com.kkabi.comicviewer.core.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 번역 모델·설정·캐시 키·글자 레이아웃 순수 계산 테스트.
 */
class TranslationModelsTest {

    // ---------------------------------------------------------------- 설정 기본값·정규화

    @Test
    fun `번역 설정 기본값은 꺼짐·Overlay·온디바이스·클라우드 미동의이다`() {
        val defaults = TranslationSettings()
        assertFalse(defaults.enabled)
        assertTrue(defaults.translateDialogue)
        assertFalse(defaults.translateSfx)
        assertEquals(TranslationMode.OVERLAY, defaults.mode)
        assertEquals(TranslationMode.OVERLAY, TranslationMode.DEFAULT)
        assertEquals(TranslationEngineType.ON_DEVICE, defaults.engine)
        assertFalse(defaults.cloudConsentAccepted)
        assertEquals(14f, defaults.fontSizeSp, 0.001f)
        assertEquals(600, defaults.fontWeight)
        assertTrue(defaults.backgroundEnabled)
        assertTrue(defaults.backgroundOpacity in 0f..1f)
        assertEquals("페이지 이미지가 외부 서버로 전송될 수 있습니다.", TranslationSettings.EXTERNAL_TRANSFER_NOTICE)
    }

    @Test
    fun `설정 정규화는 범위를 자르고 굵기를 세 단계로 맞춘다`() {
        val wild = TranslationSettings(
            fontSizeSp = 100f,
            fontWeight = 750,
            backgroundOpacity = 2f,
            paddingDp = 99f,
            engine = TranslationEngineType.CLOUD,
            cloudConsentAccepted = true
        ).normalized()
        assertEquals(TranslationSettings.MAX_FONT_SIZE_SP, wild.fontSizeSp, 0.001f)
        assertEquals(800, wild.fontWeight)
        assertEquals(1f, wild.backgroundOpacity, 0.001f)
        assertEquals(TranslationSettings.MAX_PADDING_DP, wild.paddingDp, 0.001f)
        assertTrue(wild.cloudConsentAccepted)

        val low = TranslationSettings(fontSizeSp = 1f, fontWeight = 100, backgroundOpacity = -1f, paddingDp = -5f, engine = TranslationEngineType.CLOUD, cloudConsentAccepted = true).normalized()
        assertEquals(TranslationSettings.MIN_FONT_SIZE_SP, low.fontSizeSp, 0.001f)
        assertEquals(400, low.fontWeight)
        assertEquals(0f, low.backgroundOpacity, 0.001f)
        assertEquals(0f, low.paddingDp, 0.001f)

        // 온디바이스로 돌아오면 클라우드 동의는 남기지 않는다.
        val onDevice = TranslationSettings(engine = TranslationEngineType.ON_DEVICE, cloudConsentAccepted = true).normalized()
        assertFalse(onDevice.cloudConsentAccepted)

        // NaN은 기본값으로
        val nan = TranslationSettings(fontSizeSp = Float.NaN, backgroundOpacity = Float.NaN, paddingDp = Float.NaN).normalized()
        assertEquals(TranslationSettings.DEFAULT_FONT_SIZE_SP, nan.fontSizeSp, 0.001f)
        assertTrue(nan.backgroundOpacity in 0f..1f)
        assertTrue(nan.paddingDp >= 0f)
    }

    @Test
    fun `종류별 번역 토글은 대사·캡션은 대사 스위치, 효과음은 효과음 스위치를 따른다`() {
        val defaults = TranslationSettings(enabled = true)
        assertTrue(defaults.shouldTranslate(OcrRegionType.DIALOGUE))
        assertTrue(defaults.shouldTranslate(OcrRegionType.CAPTION))
        assertTrue(defaults.shouldTranslate(OcrRegionType.UNKNOWN))
        assertFalse(defaults.shouldTranslate(OcrRegionType.SFX))

        val sfxOn = defaults.copy(translateSfx = true, translateDialogue = false)
        assertFalse(sfxOn.shouldTranslate(OcrRegionType.DIALOGUE))
        assertFalse(sfxOn.shouldTranslate(OcrRegionType.CAPTION))
        assertTrue(sfxOn.shouldTranslate(OcrRegionType.SFX))
    }

    @Test
    fun `유효 모드는 꺼져 있으면 항상 원문이고 클라우드 준비는 동의까지 있어야 한다`() {
        assertEquals(TranslationMode.ORIGINAL, TranslationSettings(enabled = false, mode = TranslationMode.RENDERED).effectiveMode())
        assertEquals(TranslationMode.RENDERED, TranslationSettings(enabled = true, mode = TranslationMode.RENDERED).effectiveMode())
        assertFalse(TranslationSettings(engine = TranslationEngineType.CLOUD, cloudConsentAccepted = false).cloudReady())
        assertTrue(TranslationSettings(engine = TranslationEngineType.CLOUD, cloudConsentAccepted = true).cloudReady())
        assertFalse(TranslationSettings(engine = TranslationEngineType.ON_DEVICE, cloudConsentAccepted = true).cloudReady())
    }

    @Test
    fun `설정은 JSON으로 저장하고 그대로 복원하며 깨진 값은 기본값으로 돌린다`() {
        val settings = TranslationSettings(
            enabled = true,
            translateDialogue = false,
            translateSfx = true,
            mode = TranslationMode.RENDERED,
            fontSizeSp = 18f,
            fontWeight = 800,
            backgroundEnabled = false,
            backgroundOpacity = 0.5f,
            paddingDp = 6f,
            engine = TranslationEngineType.CLOUD,
            cloudConsentAccepted = true
        )
        val restored = TranslationSettings.fromJson(settings.toJson())
        assertEquals(settings, restored)

        assertEquals(TranslationSettings(), TranslationSettings.fromJson(null))
        assertEquals(TranslationSettings(), TranslationSettings.fromJson(""))
        assertEquals(TranslationSettings(), TranslationSettings.fromJson("{broken"))
        assertEquals(TranslationSettings(), TranslationSettings.fromJson("[]"))

        // 모르는 enum 값과 범위 밖 숫자는 안전한 값으로
        val partial = TranslationSettings.fromJson("""{"enabled":true,"mode":"BOGUS","engine":"ALIEN","fontSizeSp":999,"fontWeight":1}""")
        assertTrue(partial.enabled)
        assertEquals(TranslationMode.OVERLAY, partial.mode)
        assertEquals(TranslationEngineType.ON_DEVICE, partial.engine)
        assertEquals(TranslationSettings.MAX_FONT_SIZE_SP, partial.fontSizeSp, 0.001f)
        assertEquals(400, partial.fontWeight)
    }

    // ---------------------------------------------------------------- 캐시 키

    @Test
    fun `캐시 키는 이미지 해시와 세 버전·언어 쌍을 모두 포함한다`() {
        val base = TranslationCacheKey(
            imageHash = "img",
            sourceLanguage = "ja",
            targetLanguage = "ko",
            ocrVersion = "o1",
            translationVersion = "t1",
            processingVersion = "p1"
        )
        assertEquals("img|ja|ko|o1|t1|p1", base.canonical())
        assertEquals(64, base.cacheId().length)
        assertTrue(base != base.copy(ocrVersion = "o2"))
        assertTrue(base != base.copy(translationVersion = "t2"))
        assertTrue(base != base.copy(processingVersion = "p2"))
        assertTrue(base != base.copy(sourceLanguage = "en"))
        assertTrue(base != base.copy(targetLanguage = "zh"))
        assertEquals(base, TranslationCacheKey.of("img", "o1", "t1", "p1", "ja", "ko"))
    }

    @Test
    fun `이미지 해시는 주소와 Referer로 안정적으로 만들어진다`() {
        val first = TranslationCacheKey.imageHash("https://img.test/1.jpg", "https://site.test")
        val same = TranslationCacheKey.imageHash("https://img.test/1.jpg", "https://site.test")
        val differentReferer = TranslationCacheKey.imageHash("https://img.test/1.jpg", "https://other.test")
        val differentUrl = TranslationCacheKey.imageHash("https://img.test/2.jpg", "https://site.test")
        assertEquals(first, same)
        assertEquals(64, first.length)
        assertTrue(first != differentReferer)
        assertTrue(first != differentUrl)
    }

    // ---------------------------------------------------------------- 글자 레이아웃

    @Test
    fun `한국어 글자는 상자 너비에 맞춰 글자 단위로 줄바꿈한다`() {
        val lines = TranslationTextLayout.wrap("안녕하세요 반갑습니다", maxWidthPx = 50f) { text -> text.length * 10f }
        assertEquals(listOf("안녕하세요", "반갑습니다"), lines)
    }

    @Test
    fun `명시적 줄바꿈은 유지하고 빈 줄은 빈 문자열로 남긴다`() {
        val lines = TranslationTextLayout.wrap("첫 줄\n\n셋째 줄", maxWidthPx = 500f) { text -> text.length * 10f }
        assertEquals(listOf("첫 줄", "", "셋째 줄"), lines)
        assertTrue(TranslationTextLayout.wrap("   ", 100f) { it.length.toFloat() }.isEmpty())
    }

    @Test
    fun `영어 단어는 띄어쓰기 자리에서 끊는다`() {
        val lines = TranslationTextLayout.wrap("hello world again", maxWidthPx = 60f) { text -> text.length * 10f }
        assertEquals(listOf("hello", "world", "again"), lines)
    }

    @Test
    fun `글자 크기 맞춤은 넘치면 줄이고 들어가면 그대로 둔다`() {
        val fits = TranslationTextLayout.fitFontSize("짧은 글", basePx = 20f, minPx = 8f, maxHeightPx = 100f) { _, fontPx -> fontPx * 2f }
        assertEquals(20f, fits, 0.01f)

        val shrunk = TranslationTextLayout.fitFontSize("긴 글 ".repeat(10), basePx = 20f, minPx = 8f, maxHeightPx = 40f) { text, fontPx ->
            text.length * fontPx * 0.2f
        }
        assertTrue(shrunk < 20f)
        assertTrue(shrunk >= 8f)

        val impossible = TranslationTextLayout.fitFontSize("아주 긴 글", basePx = 20f, minPx = 8f, maxHeightPx = 1f) { _, _ -> 999f }
        assertEquals(8f, impossible, 0.01f)

        assertEquals(8f, TranslationTextLayout.fitFontSize("x", basePx = 5f, minPx = 8f, maxHeightPx = 100f) { _, _ -> 0f }, 0.01f)
    }
}
