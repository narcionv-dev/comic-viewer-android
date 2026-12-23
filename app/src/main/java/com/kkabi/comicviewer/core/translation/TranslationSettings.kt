package com.kkabi.comicviewer.core.translation

import com.kkabi.comicviewer.core.NovelJson

/**
 * 일본어 만화 번역 설정.
 *
 * 모든 값은 [normalized]로 범위를 맞춘 뒤 저장·사용한다.
 * 클라우드 번역은 기본 꺼짐이고, 켜려면 사용자가 외부 전송 고지에 동의해야 한다.
 */
data class TranslationSettings(
    /** 대사 번역 마스터 스위치. 기본 꺼짐. */
    val enabled: Boolean = false,
    /** 말풍선 대사·캡션 번역 */
    val translateDialogue: Boolean = true,
    /** 의성어·효과음 번역 */
    val translateSfx: Boolean = false,
    /** 표시 방식. 기본은 원본 위 Overlay. */
    val mode: TranslationMode = TranslationMode.DEFAULT,
    /** 번역 글자 크기(sp). 화면 기준이며 9~28 범위. */
    val fontSizeSp: Float = 14f,
    /** 번역 글자 굵기(400 얇게 · 600 보통 · 800 굵게). */
    val fontWeight: Int = 600,
    /** 번역 글자 뒤 배경 상자 표시 */
    val backgroundEnabled: Boolean = true,
    /** 배경 상자 불투명도(0~1). */
    val backgroundOpacity: Float = 0.88f,
    /** 번역 글자 상자 안 여백(dp). */
    val paddingDp: Float = 4f,
    /** 번역 엔진. 기본은 기기 안(ML Kit). */
    val engine: TranslationEngineType = TranslationEngineType.ON_DEVICE,
    /** 클라우드 외부 전송 고지에 사용자가 동의했는지. 기본 false. */
    val cloudConsentAccepted: Boolean = false
) {

    /** 범위를 맞춘 복사본. 잘못된 값이 들어와도 앱은 이 값만 쓴다. */
    fun normalized(): TranslationSettings = copy(
        fontSizeSp = if (fontSizeSp.isFinite()) fontSizeSp.coerceIn(MIN_FONT_SIZE_SP, MAX_FONT_SIZE_SP) else DEFAULT_FONT_SIZE_SP,
        fontWeight = normalizeFontWeight(fontWeight),
        backgroundOpacity = if (backgroundOpacity.isFinite()) backgroundOpacity.coerceIn(0f, 1f) else 0.88f,
        paddingDp = if (paddingDp.isFinite()) paddingDp.coerceIn(0f, MAX_PADDING_DP) else 4f,
        mode = mode,
        engine = engine,
        // 클라우드를 고른 적이 없으면 동의도 남기지 않는다.
        cloudConsentAccepted = engine == TranslationEngineType.CLOUD && cloudConsentAccepted
    )

    /** 이 종류의 글자를 번역해 보여 줄지. 캡션은 대사 스위치를 따른다. */
    fun shouldTranslate(type: OcrRegionType): Boolean = when (type) {
        OcrRegionType.SFX -> translateSfx
        OcrRegionType.DIALOGUE, OcrRegionType.CAPTION, OcrRegionType.UNKNOWN -> translateDialogue
    }

    /** 실제로 화면에 그릴 모드. 꺼져 있으면 항상 원문이다. */
    fun effectiveMode(): TranslationMode = if (!enabled) TranslationMode.ORIGINAL else mode

    /** 클라우드 번역을 실제로 부를 수 있는 상태인지(고지 동의까지). */
    fun cloudReady(): Boolean = engine == TranslationEngineType.CLOUD && cloudConsentAccepted

    fun toJson(): String = buildString {
        append('{')
        append("\"enabled\":").append(enabled).append(',')
        append("\"translateDialogue\":").append(translateDialogue).append(',')
        append("\"translateSfx\":").append(translateSfx).append(',')
        append("\"mode\":").append(NovelJson.quote(mode.name)).append(',')
        append("\"fontSizeSp\":").append(fontSizeSp).append(',')
        append("\"fontWeight\":").append(fontWeight).append(',')
        append("\"backgroundEnabled\":").append(backgroundEnabled).append(',')
        append("\"backgroundOpacity\":").append(backgroundOpacity).append(',')
        append("\"paddingDp\":").append(paddingDp).append(',')
        append("\"engine\":").append(NovelJson.quote(engine.name)).append(',')
        append("\"cloudConsentAccepted\":").append(cloudConsentAccepted)
        append('}')
    }

    companion object {
        const val MIN_FONT_SIZE_SP = 9f
        const val MAX_FONT_SIZE_SP = 28f
        const val DEFAULT_FONT_SIZE_SP = 14f
        const val MAX_PADDING_DP = 16f
        val FONT_WEIGHTS = listOf(400, 600, 800)

        /** 외부 서버로 페이지 이미지가 갈 수 있다는 고지 문구(그대로 보여 준다). */
        const val EXTERNAL_TRANSFER_NOTICE = "페이지 이미지가 외부 서버로 전송될 수 있습니다."

        fun normalizeFontWeight(value: Int): Int = FONT_WEIGHTS.minByOrNull { kotlin.math.abs(it - value) } ?: 600

        /** 저장된 JSON을 안전하게 복원한다. 깨졌거나 모르는 값은 기본값으로 돌린다. */
        fun fromJson(raw: String?): TranslationSettings {
            if (raw.isNullOrBlank()) return TranslationSettings()
            return try {
                val parsed = NovelJson.parse(raw) as? Map<*, *> ?: return TranslationSettings()
                TranslationSettings(
                    enabled = parsed.bool("enabled") ?: false,
                    translateDialogue = parsed.bool("translateDialogue") ?: true,
                    translateSfx = parsed.bool("translateSfx") ?: false,
                    mode = TranslationMode.parse(parsed.string("mode")),
                    fontSizeSp = parsed.float("fontSizeSp") ?: DEFAULT_FONT_SIZE_SP,
                    fontWeight = parsed.float("fontWeight")?.toInt() ?: 600,
                    backgroundEnabled = parsed.bool("backgroundEnabled") ?: true,
                    backgroundOpacity = parsed.float("backgroundOpacity") ?: 0.88f,
                    paddingDp = parsed.float("paddingDp") ?: 4f,
                    engine = TranslationEngineType.parse(parsed.string("engine")),
                    cloudConsentAccepted = parsed.bool("cloudConsentAccepted") ?: false
                ).normalized()
            } catch (_: Exception) {
                TranslationSettings()
            }
        }

        private fun Map<*, *>.bool(key: String): Boolean? = this[key] as? Boolean
        private fun Map<*, *>.string(key: String): String? = this[key] as? String
        private fun Map<*, *>.float(key: String): Float? = (this[key] as? Number)?.toFloat()
    }
}
