package com.kkabi.comicviewer.core.translation

import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

/**
 * Google ML Kit 온디바이스 번역(일본어 → 한국어).
 *
 * 기본 번역 엔진이다. 페이지 이미지는 기기 밖으로 나가지 않는다.
 * - 모델 상태 확인: [RemoteModelManager.isModelDownloaded] (`ja`·`ko` 모델 둘 다 있어야 함)
 * - 내려받기: `Translator.downloadModelIfNeeded()` (필요한 모델만 Wi-Fi 조건 없이)
 * - 번역: `Translator.translate(text)`를 문장마다 순서대로 기다린다
 * - 모델이 없으면 [TranslationBatchResult.ModelMissing], 실패는 [TranslationBatchResult.Failed]
 */
class OnDeviceTranslationEngine : TranslationEngine {

    override val id: String = ID
    override val version: String = TranslationCacheKey.TRANSLATION_VERSION

    private val mutex = Mutex()
    private val translatorDelegate = lazy {
        Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.JAPANESE)
                .setTargetLanguage(TranslateLanguage.KOREAN)
                .build()
        )
    }
    private val translator: Translator by translatorDelegate

    private fun jaModel(): TranslateRemoteModel = TranslateRemoteModel.Builder(TranslateLanguage.JAPANESE).build()
    private fun koModel(): TranslateRemoteModel = TranslateRemoteModel.Builder(TranslateLanguage.KOREAN).build()

    override suspend fun checkAvailability(): TranslationAvailability = try {
        val manager = RemoteModelManager.getInstance()
        val jaReady = manager.isModelDownloaded(jaModel()).await() == true
        val koReady = manager.isModelDownloaded(koModel()).await() == true
        if (jaReady && koReady) TranslationAvailability.Ready else TranslationAvailability.Missing
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        TranslationAvailability.Unavailable(e.message?.takeIf { it.isNotBlank() } ?: AVAILABILITY_ERROR)
    }

    override suspend fun downloadModel(): ModelDownloadResult = try {
        mutex.withLock {
            translator.downloadModelIfNeeded().await()
        }
        ModelDownloadResult.Done
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        ModelDownloadResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: DOWNLOAD_ERROR)
    }

    override suspend fun deleteModel(): Boolean = try {
        mutex.withLock {
            if (translatorDelegate.isInitialized()) runCatching { translator.close() }
            val manager = RemoteModelManager.getInstance()
            runCatching { manager.deleteDownloadedModel(jaModel()).await() }
            runCatching { manager.deleteDownloadedModel(koModel()).await() }
        }
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    override suspend fun translate(texts: List<String>): TranslationBatchResult = mutex.withLock {
        if (texts.isEmpty()) return TranslationBatchResult.Success(emptyList())
        try {
            val out = ArrayList<String>(texts.size)
            for (text in texts) {
                out.add(if (text.isBlank()) text else translator.translate(text).await())
            }
            TranslationBatchResult.Success(out)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // 모델이 없어서 실패한 건지 먼저 확인한다(다운로드 안내 화면으로 보내기 위해).
            val availability = checkAvailability()
            if (availability == TranslationAvailability.Missing) {
                TranslationBatchResult.ModelMissing
            } else {
                TranslationBatchResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: TRANSLATE_ERROR)
            }
        }
    }

    override fun close() {
        if (translatorDelegate.isInitialized()) {
            runCatching { translator.close() }
        }
    }

    companion object {
        const val ID = "on-device-mlkit"
        private const val AVAILABILITY_ERROR = "번역 모델 상태를 확인하지 못했어요."
        private const val DOWNLOAD_ERROR = "번역 모델을 내려받지 못했어요."
        private const val TRANSLATE_ERROR = "번역하지 못했어요."
    }
}
