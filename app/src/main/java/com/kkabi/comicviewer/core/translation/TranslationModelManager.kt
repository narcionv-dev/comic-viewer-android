package com.kkabi.comicviewer.core.translation

import kotlinx.coroutines.CancellationException

/** 화면에 보여 주는 번역 모델 상태(설치 여부·버전·엔진 이름). */
data class TranslationModelStatus(
    val ocrBundled: Boolean,
    val ocrVersion: String,
    val ocrEngineName: String,
    val translationInstalled: Boolean,
    val translationVersion: String,
    val translationEngineName: String,
    /** 확인에 실패한 이유(있을 때만) */
    val availabilityReason: String? = null
)

/**
 * 일본어 OCR 모델과 ja→ko 번역 모델을 관리한다: 설치 여부 확인·다운로드·삭제·버전 표시.
 *
 * - OCR(ML Kit Text Recognition Japanese 번들)은 앱에 들어 있어 따로 받지 않는다.
 * - 번역 모델(ML Kit On-device Translation)은 필요할 때 내려받고 지울 수 있다.
 * - 클라우드 확장 스텁은 아무것도 내려받지 않으며, 상태만 물어볼 수 있다.
 */
class TranslationModelManager(
    private val ocrEngine: OcrEngine,
    private val onDeviceEngine: TranslationEngine,
    private val cloudEngine: TranslationEngine? = null,
    private val ocrBundled: Boolean = true
) {

    suspend fun status(): TranslationModelStatus {
        val availability = try {
            onDeviceEngine.checkAvailability()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            TranslationAvailability.Unavailable(e.message?.takeIf { it.isNotBlank() } ?: CHECK_FAILED)
        }
        return TranslationModelStatus(
            ocrBundled = ocrBundled,
            ocrVersion = ocrEngine.version,
            ocrEngineName = OCR_ENGINE_NAME,
            translationInstalled = availability == TranslationAvailability.Ready,
            translationVersion = onDeviceEngine.version,
            translationEngineName = TRANSLATION_ENGINE_NAME,
            availabilityReason = (availability as? TranslationAvailability.Unavailable)?.reason
        )
    }

    /** ja→ko 번역 모델을 내려받는다. */
    suspend fun downloadTranslationModel(): ModelDownloadResult = try {
        onDeviceEngine.downloadModel()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ModelDownloadResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: DOWNLOAD_FAILED)
    }

    /** 내려받은 번역 모델을 지운다. */
    suspend fun deleteTranslationModel(): Boolean = try {
        onDeviceEngine.deleteModel()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** 클라우드 확장 스텁의 상태(기본 꺼짐 — 고지 문구를 돌려준다). */
    suspend fun cloudAvailability(): TranslationAvailability =
        cloudEngine?.checkAvailability() ?: TranslationAvailability.Unavailable(TranslationSettings.EXTERNAL_TRANSFER_NOTICE)

    companion object {
        const val OCR_ENGINE_NAME = "ML Kit Text Recognition Japanese (번들)"
        const val TRANSLATION_ENGINE_NAME = "ML Kit On-device Translation"
        private const val CHECK_FAILED = "번역 모델 상태를 확인하지 못했어요."
        private const val DOWNLOAD_FAILED = "번역 모델을 내려받지 못했어요."
    }
}
