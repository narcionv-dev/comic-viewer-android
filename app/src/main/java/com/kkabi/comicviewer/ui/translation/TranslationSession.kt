package com.kkabi.comicviewer.ui.translation

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.translation.BitmapPageImage
import com.kkabi.comicviewer.core.translation.ModelDownloadResult
import com.kkabi.comicviewer.core.translation.PageTranslationOutcome
import com.kkabi.comicviewer.core.translation.PageTranslationRequest
import com.kkabi.comicviewer.core.translation.PageTranslationStatus
import com.kkabi.comicviewer.core.translation.TranslationCacheKey
import com.kkabi.comicviewer.core.translation.TranslationMode
import com.kkabi.comicviewer.core.translation.TranslationModelStatus
import com.kkabi.comicviewer.core.translation.TranslationRegion
import com.kkabi.comicviewer.core.translation.TranslationSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** 지금 페이지의 번역 화면 상태. */
data class TranslationPageUi(
    val pageKey: String? = null,
    val status: PageTranslationStatus = PageTranslationStatus.Idle,
    val regions: List<TranslationRegion> = emptyList(),
    val renderedBitmap: Bitmap? = null,
    val fallbackToOverlay: Boolean = false,
    val mode: TranslationMode = TranslationMode.OVERLAY,
    val fromCache: Boolean = false
) {
    companion object {
        val Idle = TranslationPageUi()
    }
}

/** ChapterImage·Overlay·TranslationImage가 그릴 번역 스펙. 그릴 게 없으면 null. */
data class TranslationRenderSpec(
    val mode: TranslationMode,
    val regions: List<TranslationRegion>,
    val settings: TranslationSettings,
    val renderedBitmap: Bitmap? = null
) {
    companion object {
        fun from(pageUi: TranslationPageUi, settings: TranslationSettings): TranslationRenderSpec? {
            val normalized = settings.normalized()
            val displayMode = TranslationUiModels.resolveDisplayMode(
                settings = normalized,
                renderedAvailable = pageUi.renderedBitmap != null,
                fallbackToOverlay = pageUi.fallbackToOverlay
            )
            if (displayMode == TranslationMode.ORIGINAL) return null
            val regions = TranslationUiModels.filterRegions(pageUi.regions, normalized.copy(mode = displayMode))
            if (regions.isEmpty()) {
                // 번역할 글자가 없으면 합성 이미지라도 원본과 같으므로 그리지 않는다.
                return null
            }
            return if (displayMode == TranslationMode.RENDERED && pageUi.renderedBitmap != null) {
                TranslationRenderSpec(TranslationMode.RENDERED, regions, normalized, pageUi.renderedBitmap)
            } else {
                TranslationRenderSpec(TranslationMode.OVERLAY, regions, normalized, null)
            }
        }
    }
}

/**
 * 뷰어 화면이 들고 있는 번역 세션(상태 + 작업 관리).
 *
 * - [settings]·[pageUi]·[modelStatus]는 Compose 상태라 바뀌면 화면이 저절로 다시 그려진다.
 * - [requestPage]는 지금 페이지를 번역한다. 같은 페이지·같은 설정이면 중복 요청하지 않고,
 *   페이지나 설정이 바뀌면 이전 작업을 취소한다(현재 페이지 우선).
 * - 모든 콜백은 메인에서 돈다(scope 기본 디스패처 Main.immediate).
 * - Activity가 아니라 applicationContext만 들고 있다([dispose]에서 코루틴·엔진 정리).
 */
class TranslationSession(context: Context) {

    private val repository = TranslationRepository(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var loadJob: Job? = null
    private var currentPageKey: String? = null
    private var lastSignature: String? = null

    var settings by mutableStateOf(repository.loadSettings())
        private set

    var pageUi by mutableStateOf(TranslationPageUi.Idle)
        private set

    var modelStatus by mutableStateOf<TranslationModelStatus?>(null)
        private set

    var modelBusy by mutableStateOf(false)
        private set

    /** 모델을 내려받거나 지운 뒤 페이지를 다시 처리하게 만드는 값. */
    var modelNonce by mutableIntStateOf(0)
        private set

    init {
        refreshModelStatus()
    }

    fun refreshModelStatus() {
        scope.launch {
            modelStatus = try {
                repository.modelManager.status()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    /** 설정을 바꿔 저장한다. 꺼지면 진행 중인 번역을 바로 멈춘다. */
    fun updateSettings(transform: (TranslationSettings) -> TranslationSettings) {
        val next = repository.saveSettings(transform(settings))
        if (next == settings) return
        settings = next
        if (!next.enabled) clear()
        refreshModelStatus()
    }

    /** HUD 알약: 꺼져 있으면 번역 Overlay로 켜고, 켜져 있으면 원문 → Overlay → 번역 이미지 순으로 돈다. */
    fun cycleMode() {
        if (!settings.enabled) {
            updateSettings { it.copy(enabled = true, mode = TranslationMode.OVERLAY) }
        } else {
            updateSettings { it.copy(mode = TranslationUiModels.nextMode(it.mode, true)) }
        }
    }

    /** 지금 보고 있는 페이지를 번역한다(현재 페이지 우선·이전 작업 취소). */
    fun requestPage(chapterUrl: String, index: Int, image: ComicImage, current: TranslationSettings = settings) {
        val effective = current.normalized()
        val mode = effective.effectiveMode()
        if (mode == TranslationMode.ORIGINAL) {
            clear()
            return
        }
        val pageKey = "$chapterUrl#$index"
        val imageHash = TranslationCacheKey.imageHash(image.url, image.referer)
        val signature = buildString {
            append(pageKey).append('|')
            append(imageHash).append('|')
            append(mode.name).append('|')
            append(effective.engine.name).append('|')
            append(effective.cloudConsentAccepted).append('|')
            append(effective.translateDialogue).append('|')
            append(effective.translateSfx).append('|')
            append(modelNonce)
        }
        if (signature == lastSignature && currentPageKey == pageKey) return
        lastSignature = signature
        currentPageKey = pageKey
        loadJob?.cancel()
        repository.cancel()
        pageUi = TranslationPageUi(pageKey = pageKey, status = PageTranslationStatus.OcrRunning, mode = mode)
        loadJob = scope.launch {
            val pageImage = repository.loadPageImage(image)
            if (currentPageKey != pageKey) return@launch
            if (pageImage == null) {
                pageUi = TranslationPageUi(
                    pageKey = pageKey,
                    status = PageTranslationStatus.Error(IMAGE_LOAD_ERROR),
                    mode = mode
                )
                return@launch
            }
            val request = PageTranslationRequest(
                pageKey = pageKey,
                imageHash = imageHash,
                image = pageImage,
                settings = effective
            )
            repository.requestPage(
                scope = scope,
                request = request,
                onStatus = { status ->
                    if (currentPageKey == pageKey) {
                        pageUi = pageUiFromStatus(pageKey, mode, pageUi, status)
                    }
                },
                onOutcome = { outcome ->
                    if (currentPageKey == pageKey && outcome != null && pageUi.status !is PageTranslationStatus.Done) {
                        pageUi = pageUiFromStatus(pageKey, mode, pageUi, PageTranslationStatus.Done(outcome))
                    }
                }
            )
        }
    }

    private fun pageUiFromStatus(
        pageKey: String,
        mode: TranslationMode,
        previous: TranslationPageUi,
        status: PageTranslationStatus
    ): TranslationPageUi = when (status) {
        is PageTranslationStatus.Done -> pageUiFromOutcome(pageKey, status.outcome)
        PageTranslationStatus.OcrRunning, PageTranslationStatus.Translating, PageTranslationStatus.Rendering ->
            previous.copy(pageKey = pageKey, status = status, mode = mode)
        // 모델 미설치·오류: 번역 결과를 비워 원본만 보이게 한다(원본 표시는 막지 않는다).
        PageTranslationStatus.ModelMissing, PageTranslationStatus.Idle ->
            TranslationPageUi(pageKey = pageKey, status = status, mode = mode)
        is PageTranslationStatus.Error ->
            TranslationPageUi(pageKey = pageKey, status = status, mode = mode)
    }

    private fun pageUiFromOutcome(pageKey: String, outcome: PageTranslationOutcome): TranslationPageUi =
        TranslationPageUi(
            pageKey = pageKey,
            status = PageTranslationStatus.Done(outcome),
            regions = outcome.regions,
            renderedBitmap = (outcome.renderedImage as? BitmapPageImage)?.bitmap,
            fallbackToOverlay = outcome.fallbackToOverlay,
            mode = outcome.mode,
            fromCache = outcome.fromCache
        )

    /** 번역 표시를 모두 지운다(원문 모드·대사 번역 끔). */
    fun clear() {
        loadJob?.cancel()
        loadJob = null
        repository.cancel()
        currentPageKey = null
        lastSignature = null
        pageUi = TranslationPageUi.Idle
    }

    /** 앱이 백그라운드로 갈 때: 진행 중 작업을 취소하고, 돌아오면 다시 요청하게 한다. */
    fun onBackground() {
        loadJob?.cancel()
        loadJob = null
        repository.cancel()
        lastSignature = null
        if (pageUi.status is PageTranslationStatus.Done) {
            pageUi = pageUi.copy(status = PageTranslationStatus.Idle)
        }
    }

    /** ja→ko 번역 모델 내려받기. 끝나면 결과를 [notify]로 알리고 페이지를 다시 처리한다. */
    fun downloadModel(notify: (String) -> Unit) {
        if (modelBusy) return
        modelBusy = true
        scope.launch {
            val result = try {
                repository.modelManager.downloadTranslationModel()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ModelDownloadResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: "다운로드 실패")
            }
            modelBusy = false
            when (result) {
                ModelDownloadResult.Done -> {
                    notify(TranslationUiStrings.modelDownloaded)
                    refreshModelStatus()
                    modelNonce += 1
                    lastSignature = null
                }

                is ModelDownloadResult.Failed -> notify(TranslationUiStrings.modelDownloadFailed(result.message))
            }
        }
    }

    fun deleteModel(notify: (String) -> Unit) {
        if (modelBusy) return
        modelBusy = true
        scope.launch {
            val ok = try {
                repository.modelManager.deleteTranslationModel()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                false
            }
            modelBusy = false
            notify(if (ok) TranslationUiStrings.modelDeleted else TranslationUiStrings.modelDeleteFailed)
            refreshModelStatus()
            lastSignature = null
        }
    }

    /** 화면을 떠날 때: 진행 중 작업 취소·엔진 닫기·코루틴 정리. */
    fun dispose() {
        clear()
        scope.cancel()
        repository.close()
    }

    private companion object {
        const val IMAGE_LOAD_ERROR = "페이지 이미지를 번역용으로 읽지 못했어요."
    }
}
