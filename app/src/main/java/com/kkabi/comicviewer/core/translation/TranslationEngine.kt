package com.kkabi.comicviewer.core.translation

/** 번역 모델이 지금 쓸 수 있는지. */
sealed interface TranslationAvailability {
    data object Ready : TranslationAvailability
    data object Missing : TranslationAvailability
    data class Unavailable(val reason: String) : TranslationAvailability
}

/** 모델 내려받기 결과. */
sealed interface ModelDownloadResult {
    data object Done : ModelDownloadResult
    data class Failed(val message: String) : ModelDownloadResult
}

/** 번역 요청 결과. 실패·모델 없음·클라우드 차단을 예외 대신 값으로 돌려줘 호출부가 격리하기 쉽다. */
sealed interface TranslationBatchResult {
    data class Success(val translations: List<String>) : TranslationBatchResult
    data object ModelMissing : TranslationBatchResult
    data class CloudBlocked(val notice: String) : TranslationBatchResult
    data class Failed(val message: String) : TranslationBatchResult
}

/**
 * 번역 엔진. 기본 구현은 기기 안에서 돌아가는 [OnDeviceTranslationEngine]이고,
 * 외부 서버로 보낼 수 있는 [CloudTranslationEngine]은 확장용 자리(스텁)만 둔다.
 */
interface TranslationEngine {
    /** 엔진 식별자(캐시·로그용) */
    val id: String

    /** 캐시 키에 들어가는 엔진/모델 버전 */
    val version: String

    /** 번역 모델이 설치돼 있는지 */
    suspend fun checkAvailability(): TranslationAvailability

    /** 번역 모델 내려받기 */
    suspend fun downloadModel(): ModelDownloadResult

    /** 내려받은 번역 모델 삭제 */
    suspend fun deleteModel(): Boolean

    /** 여러 문장을 한 번에 번역한다(입력과 같은 순서·개수). */
    suspend fun translate(texts: List<String>): TranslationBatchResult

    fun close() {}
}
