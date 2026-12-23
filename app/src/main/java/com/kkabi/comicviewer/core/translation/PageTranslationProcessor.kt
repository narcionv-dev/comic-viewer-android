package com.kkabi.comicviewer.core.translation

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** 페이지 번역 진행 상태(화면 배지·오류 격리에 쓴다). */
sealed interface PageTranslationStatus {
    data object Idle : PageTranslationStatus
    data object OcrRunning : PageTranslationStatus
    data object Translating : PageTranslationStatus
    data object Rendering : PageTranslationStatus
    data class Done(val outcome: PageTranslationOutcome) : PageTranslationStatus
    data object ModelMissing : PageTranslationStatus
    data class Error(val message: String) : PageTranslationStatus
}

/** 페이지 하나의 번역 결과. */
data class PageTranslationOutcome(
    val regions: List<TranslationRegion>,
    /** 합성(번역 이미지) 모드 결과. 실패·OOM·복잡 배경이면 null이고 [fallbackToOverlay]가 true다. */
    val renderedImage: PageImage?,
    val fallbackToOverlay: Boolean,
    val fromCache: Boolean,
    val mode: TranslationMode
)

data class PageTranslationRequest(
    /** 화면이 "지금 보고 있는 페이지"를 구분하는 키(회차 주소 + 장 번호 등) */
    val pageKey: String,
    /** 이미지 해시([TranslationCacheKey.imageHash]) */
    val imageHash: String,
    val image: PageImage,
    val settings: TranslationSettings
)

/**
 * 한 페이지 번역 파이프라인.
 *
 * `OCR → 글자 묶기 → (캐시) → 번역 → (캐시 저장) → [합성 모드면] 마스크 → 배경 복원 → 글자 렌더링`
 *
 * - [requestPage]는 지금 돌고 있는 작업을 **취소하고** 새 페이지를 시작한다(빠른 페이지 전환 시 이전 작업 취소).
 * - OCR 실패·빈 결과·일본어 없음·모델 미설치·번역 실패·복원 실패·OOM은 모두 값/상태로 격리해
 *   원본 페이지 표시를 막지 않는다. 합성 단계에서 실패/OOM이 나면 [PageTranslationOutcome.fallbackToOverlay]로
 *   Overlay에 자동으로 넘어간다.
 * - 무거운 작업은 모두 [workDispatcher]에서 돌고, 상태 콜백은 호출한 코루틴 컨텍스트(화면이면 메인)에서 불린다.
 */
class PageTranslationProcessor(
    private val ocrEngine: OcrEngine,
    private val translationEngineProvider: (TranslationSettings) -> TranslationEngine,
    private val cache: TranslationCache,
    private val inpaintingEngine: InpaintingEngine,
    private val renderer: TranslationImageRenderer,
    private val renderedStore: RenderedImageStore? = null,
    private val grouper: MangaTextGrouper = MangaTextGrouper(),
    private val workDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {

    constructor(
        ocrEngine: OcrEngine,
        translationEngine: TranslationEngine,
        cache: TranslationCache,
        inpaintingEngine: InpaintingEngine,
        renderer: TranslationImageRenderer,
        renderedStore: RenderedImageStore? = null,
        grouper: MangaTextGrouper = MangaTextGrouper(),
        workDispatcher: CoroutineDispatcher = Dispatchers.Default,
        clock: () -> Long = { System.currentTimeMillis() }
    ) : this(
        ocrEngine = ocrEngine,
        translationEngineProvider = { translationEngine },
        cache = cache,
        inpaintingEngine = inpaintingEngine,
        renderer = renderer,
        renderedStore = renderedStore,
        grouper = grouper,
        workDispatcher = workDispatcher,
        clock = clock
    )

    private val jobLock = Any()
    private var currentJob: Job? = null
    private var currentToken: Long = 0L

    /**
     * 새 페이지를 요청한다. 이전 요청이 있으면 취소한다.
     * 콜백은 이 요청이 아직 최신일 때만 불린다(취소된 이전 페이지 상태가 화면을 덮지 않게).
     */
    fun requestPage(
        scope: CoroutineScope,
        request: PageTranslationRequest,
        onStatus: (PageTranslationStatus) -> Unit,
        onOutcome: (PageTranslationOutcome?) -> Unit = {}
    ): Job {
        val token: Long
        synchronized(jobLock) {
            currentJob?.cancel()
            currentToken += 1
            token = currentToken
        }
        val job = scope.launch {
            val isCurrent: () -> Boolean = {
                isActive && synchronized(jobLock) { currentToken == token }
            }
            val guardedStatus: (PageTranslationStatus) -> Unit = { status ->
                if (isCurrent()) onStatus(status)
            }
            val outcome = try {
                process(request, guardedStatus)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                guardedStatus(PageTranslationStatus.Error(t.message?.takeIf { it.isNotBlank() } ?: DEFAULT_ERROR))
                null
            }
            if (isCurrent()) onOutcome(outcome)
        }
        synchronized(jobLock) {
            if (currentToken == token) currentJob = job else job.cancel()
        }
        return job
    }

    /** 지금 돌고 있는 작업을 취소한다. */
    fun cancel() {
        synchronized(jobLock) {
            currentToken += 1
            currentJob?.cancel()
            currentJob = null
        }
    }

    /** 페이지 하나를 처리한다. 원본을 표시하는 데 실패하지 않도록 예외 대신 null/Error 상태로 끝낸다. */
    suspend fun process(
        request: PageTranslationRequest,
        onStatus: (PageTranslationStatus) -> Unit = {}
    ): PageTranslationOutcome? {
        val settings = request.settings.normalized()
        val requestMode = settings.effectiveMode()
        if (requestMode == TranslationMode.ORIGINAL) {
            val outcome = PageTranslationOutcome(
                regions = emptyList(),
                renderedImage = null,
                fallbackToOverlay = false,
                fromCache = false,
                mode = TranslationMode.ORIGINAL
            )
            onStatus(PageTranslationStatus.Done(outcome))
            return outcome
        }

        val engine = translationEngineProvider(settings)
        val key = TranslationCacheKey.of(
            imageHash = request.imageHash,
            ocrVersion = ocrEngine.version,
            translationVersion = engine.version
        )
        val cached = withContext(workDispatcher) { cache.read(key) }
        var regions: List<TranslationRegion>
        var fromCache = false

        if (cached != null) {
            regions = cached.regions
            fromCache = true
        } else {
            onStatus(PageTranslationStatus.OcrRunning)
            val ocrResult = try {
                withContext(workDispatcher) { ocrEngine.recognize(request.image) }
            } catch (oom: OutOfMemoryError) {
                onStatus(PageTranslationStatus.Error(OCR_OOM_ERROR))
                return null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onStatus(PageTranslationStatus.Error(e.message?.takeIf { it.isNotBlank() } ?: OCR_FAILED_ERROR))
                return null
            }

            val grouped = try {
                grouper.group(ocrResult.regions, request.image.width, request.image.height)
                    .filter { MangaTextGrouper.containsJapanese(it.text) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onStatus(PageTranslationStatus.Error(GROUP_FAILED_ERROR))
                return null
            }

            if (grouped.isEmpty()) {
                regions = emptyList()
                withContext(workDispatcher) {
                    cache.write(TranslationCacheEntry(key, regions, null, clock()))
                }
            } else {
                onStatus(PageTranslationStatus.Translating)
                val batch = try {
                    withContext(workDispatcher) { engine.translate(grouped.map { it.text }) }
                } catch (oom: OutOfMemoryError) {
                    onStatus(PageTranslationStatus.Error(TRANSLATE_OOM_ERROR))
                    return null
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onStatus(PageTranslationStatus.Error(e.message?.takeIf { it.isNotBlank() } ?: TRANSLATE_FAILED_ERROR))
                    return null
                }

                regions = when (batch) {
                    TranslationBatchResult.ModelMissing -> {
                        onStatus(PageTranslationStatus.ModelMissing)
                        return null
                    }

                    is TranslationBatchResult.CloudBlocked -> {
                        onStatus(PageTranslationStatus.Error(batch.notice))
                        return null
                    }

                    is TranslationBatchResult.Failed -> {
                        onStatus(PageTranslationStatus.Error(batch.message))
                        return null
                    }

                    is TranslationBatchResult.Success -> {
                        if (batch.translations.size != grouped.size) {
                            onStatus(PageTranslationStatus.Error(TRANSLATE_COUNT_ERROR))
                            return null
                        }
                        grouped.mapIndexed { index, region ->
                            TranslationRegion(
                                id = region.id,
                                sourceText = region.text,
                                translatedText = batch.translations[index].trim().ifEmpty { region.text },
                                boundingBox = region.boundingBox,
                                orientation = region.orientation,
                                type = region.type
                            )
                        }
                    }
                }
                withContext(workDispatcher) {
                    cache.write(TranslationCacheEntry(key, regions, null, clock()))
                }
            }
        }

        if (requestMode == TranslationMode.RENDERED) {
            // 캐시된 합성 이미지가 있으면 그대로 쓴다.
            val savedRenderedId = cached?.renderedImageId
            if (fromCache && savedRenderedId != null && renderedStore != null) {
                val saved = withContext(workDispatcher) { renderedStore.load(savedRenderedId) }
                if (saved != null) {
                    val outcome = PageTranslationOutcome(
                        regions = regions,
                        renderedImage = saved,
                        fallbackToOverlay = false,
                        fromCache = true,
                        mode = TranslationMode.RENDERED
                    )
                    onStatus(PageTranslationStatus.Done(outcome))
                    return outcome
                }
            }
            onStatus(PageTranslationStatus.Rendering)
            val rendered = renderSafely(request, regions, settings, key, cached)
            val outcome = if (rendered != null) {
                PageTranslationOutcome(
                    regions = regions,
                    renderedImage = rendered,
                    fallbackToOverlay = false,
                    fromCache = fromCache,
                    mode = TranslationMode.RENDERED
                )
            } else {
                // 복원 실패·복잡 배경·OOM → Overlay로 자동 fallback.
                PageTranslationOutcome(
                    regions = regions,
                    renderedImage = null,
                    fallbackToOverlay = true,
                    fromCache = fromCache,
                    mode = TranslationMode.RENDERED
                )
            }
            onStatus(PageTranslationStatus.Done(outcome))
            return outcome
        }

        val outcome = PageTranslationOutcome(
            regions = regions,
            renderedImage = null,
            fallbackToOverlay = false,
            fromCache = fromCache,
            mode = requestMode
        )
        onStatus(PageTranslationStatus.Done(outcome))
        return outcome
    }

    /** 합성 경로. 실패·복잡 배경·OOM이면 null(Overlay fallback). CancellationException만 다시 던진다. */
    private suspend fun renderSafely(
        request: PageTranslationRequest,
        regions: List<TranslationRegion>,
        settings: TranslationSettings,
        key: TranslationCacheKey,
        cached: TranslationCacheEntry?
    ): PageImage? {
        if (regions.isEmpty()) return null
        return try {
            val maskRegions = regions.map { region ->
                OcrRegion(
                    id = region.id,
                    text = region.sourceText,
                    boundingBox = region.boundingBox,
                    confidence = 1f,
                    orientation = region.orientation,
                    blockId = 0,
                    lineId = 0,
                    type = region.type
                )
            }
            val paddingPx = (settings.paddingDp * 1.5f).roundToInt().coerceAtLeast(2)
            val mask = withContext(workDispatcher) {
                TextMaskGenerator.generate(request.image.width, request.image.height, maskRegions, paddingPx)
            }
            val inpaintResult = withContext(workDispatcher) {
                inpaintingEngine.inpaint(request.image, mask, maskRegions)
            }
            val base = when (inpaintResult) {
                is InpaintResult.Restored -> inpaintResult.image
                is InpaintResult.Unsupported, is InpaintResult.Failed -> return null
            }
            val renderResult = withContext(workDispatcher) {
                renderer.render(RenderRequest(base, regions, settings))
            }
            val rendered = (renderResult as? RenderResult.Rendered)?.image ?: return null
            val savedId = renderedStore?.let { store ->
                withContext(workDispatcher) { store.save(key, rendered) }
            }
            if (savedId != null) {
                val entry = TranslationCacheEntry(
                    key = key,
                    regions = regions,
                    renderedImageId = savedId,
                    createdAtMillis = cached?.createdAtMillis ?: clock()
                )
                withContext(workDispatcher) { cache.write(entry) }
            }
            rendered
        } catch (oom: OutOfMemoryError) {
            null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val DEFAULT_ERROR = "번역하지 못했어요."
        private const val OCR_OOM_ERROR = "메모리가 부족해 OCR을 건너뛰었어요."
        private const val OCR_FAILED_ERROR = "글자를 읽지 못했어요."
        private const val GROUP_FAILED_ERROR = "글자를 묶지 못했어요."
        private const val TRANSLATE_OOM_ERROR = "메모리가 부족해 번역을 건너뛰었어요."
        private const val TRANSLATE_FAILED_ERROR = "번역하지 못했어요."
        private const val TRANSLATE_COUNT_ERROR = "번역 결과 개수가 올바르지 않아요."
    }
}
