package com.kkabi.comicviewer.core.translation

/**
 * 클라우드 번역 **확장 자리(스텁)**.
 *
 * - 기본은 꺼짐([enabled] = false).
 * - 실제 네트워크 요청을 보내는 코드는 없다 — 이 앱이 지금 페이지 이미지나 글자를 외부 서버로 보내는 일은 없다.
 * - 나중에 서버 번역을 붙이더라도, 사용자가 외부 전송 고지
 *   ([TranslationSettings.EXTERNAL_TRANSFER_NOTICE])에 동의하지 않으면 절대 호출되지 않도록
 *   [TranslationBatchResult.CloudBlocked]로 막는다.
 * - API 키는 코드·APK에 넣지 않는다(서버 경유 또는 사용자가 직접 넣는 방식이어야 함).
 */
class CloudTranslationEngine(
    private val enabled: Boolean = false,
    private val consentAccepted: Boolean = false
) : TranslationEngine {

    override val id: String = ID
    override val version: String = VERSION

    override suspend fun checkAvailability(): TranslationAvailability =
        if (!enabled || !consentAccepted) {
            TranslationAvailability.Unavailable(TranslationSettings.EXTERNAL_TRANSFER_NOTICE)
        } else {
            TranslationAvailability.Unavailable(UNAVAILABLE_MESSAGE)
        }

    override suspend fun downloadModel(): ModelDownloadResult =
        ModelDownloadResult.Failed(UNAVAILABLE_MESSAGE)

    override suspend fun deleteModel(): Boolean = true

    override suspend fun translate(texts: List<String>): TranslationBatchResult =
        if (!enabled || !consentAccepted) {
            TranslationBatchResult.CloudBlocked(TranslationSettings.EXTERNAL_TRANSFER_NOTICE)
        } else {
            // 확장 지점: 여기에 서버 호출을 구현한다. 지금은 아무것도 보내지 않는다.
            TranslationBatchResult.Failed(UNAVAILABLE_MESSAGE)
        }

    companion object {
        const val ID = "cloud-stub"
        const val VERSION = "cloud-stub-v1"
        const val UNAVAILABLE_MESSAGE = "클라우드 번역은 아직 준비 중이에요. 온디바이스 번역을 써 주세요."
    }
}
