package com.kkabi.comicviewer.ui.translation

import android.content.Context
import coil.request.ImageRequest
import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.translation.AndroidRenderedImageStore
import com.kkabi.comicviewer.core.translation.AndroidTranslationImageRenderer
import com.kkabi.comicviewer.core.translation.BitmapPageImage
import com.kkabi.comicviewer.core.translation.CloudInpaintingEngine
import com.kkabi.comicviewer.core.translation.CloudTranslationEngine
import com.kkabi.comicviewer.core.translation.LocalInpaintingEngine
import com.kkabi.comicviewer.core.translation.MlKitJapaneseOcrEngine
import com.kkabi.comicviewer.core.translation.OcrEngine
import com.kkabi.comicviewer.core.translation.OnDeviceTranslationEngine
import com.kkabi.comicviewer.core.translation.PageImage
import com.kkabi.comicviewer.core.translation.PageTranslationOutcome
import com.kkabi.comicviewer.core.translation.PageTranslationProcessor
import com.kkabi.comicviewer.core.translation.PageTranslationRequest
import com.kkabi.comicviewer.core.translation.PageTranslationStatus
import com.kkabi.comicviewer.core.translation.TextMask
import com.kkabi.comicviewer.core.translation.TranslationCache
import com.kkabi.comicviewer.core.translation.TranslationEngine
import com.kkabi.comicviewer.core.translation.TranslationModelManager
import com.kkabi.comicviewer.core.translation.TranslationSettings
import com.kkabi.comicviewer.core.translation.TranslationSettingsStore
import com.kkabi.comicviewer.core.translation.OcrRegion
import com.kkabi.comicviewer.core.translation.InpaintResult
import com.kkabi.comicviewer.core.translation.InpaintingEngine
import com.kkabi.comicviewer.ui.viewer.ComicImages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File

/**
 * 번역 기능의 창구 — 캐시 + OCR/번역 엔진 + 모델 관리자 + 설정 + 페이지 이미지 로더를 묶는다.
 *
 * - 기본 번역은 온디바이스(ML Kit)만 쓴다. 클라우드 스텁은 사용자가 고르고 고지에 동의했을 때만
 *   선택되지만, 스텁이라 실제 데이터 전송은 없다.
 * - 캐시는 `cacheDir/translation_cache/`(JSON + 합성 이미지 PNG)에 둔다(앱 내부 전용, 백업 대상 아님).
 * - [close]는 ViewModel·화면이 사라질 때 엔진을 닫고 진행 중인 작업을 취소한다.
 */
class TranslationRepository(
    context: Context,
    private val settingsStore: TranslationSettingsStore = TranslationSettingsStore.create(context)
) : Closeable {

    private val app: Context = context.applicationContext ?: context
    private val cacheDir: File = File(app.cacheDir, CACHE_DIR_NAME)
    val cache: TranslationCache = TranslationCache(cacheDir)
    private val renderedStore: AndroidRenderedImageStore = AndroidRenderedImageStore(File(cacheDir, "rendered"))
    val ocrEngine: OcrEngine = MlKitJapaneseOcrEngine()
    private val onDeviceEngine: OnDeviceTranslationEngine = OnDeviceTranslationEngine()
    private val cloudEngine: CloudTranslationEngine = CloudTranslationEngine(enabled = false, consentAccepted = false)
    private val cloudInpainting: CloudInpaintingEngine = CloudInpaintingEngine(enabled = false, consentAccepted = false)
    val modelManager: TranslationModelManager =
        TranslationModelManager(ocrEngine = ocrEngine, onDeviceEngine = onDeviceEngine, cloudEngine = cloudEngine)

    val processor: PageTranslationProcessor = PageTranslationProcessor(
        ocrEngine = ocrEngine,
        translationEngineProvider = { settings: TranslationSettings ->
            // 클라우드는 고지 동의까지 있고 확장 스텁이 준비된 경우에만 선택된다(지금은 스텁 = 전송 없음).
            if (settings.cloudReady()) cloudEngine else onDeviceEngine
        },
        cache = cache,
        inpaintingEngine = SelectiveInpaintingEngine(onDevice = LocalInpaintingEngine(), cloud = cloudInpainting),
        renderer = AndroidTranslationImageRenderer(),
        renderedStore = renderedStore
    )

    fun loadSettings(): TranslationSettings = settingsStore.load()

    /** 범위를 맞춰 저장하고 저장된 값을 돌려준다. */
    fun saveSettings(settings: TranslationSettings): TranslationSettings {
        val normalized = settings.normalized()
        settingsStore.save(normalized)
        return normalized
    }

    /**
     * 페이지 원본 이미지를 Coil로 읽어 [PageImage]로 만든다(software bitmap, 최대 긴 변 [maxSidePx]).
     * 실패·OOM이면 null — 호출부는 원본 페이지 표시를 막지 않는다.
     */
    suspend fun loadPageImage(image: ComicImage, maxSidePx: Int = PAGE_LOAD_MAX_SIDE): PageImage? =
        withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(app)
                    .data(image.url)
                    .setHeader("Referer", image.referer)
                    .setHeader("User-Agent", ComicExtractor.UA)
                    .size(maxSidePx)
                    .allowHardware(false)
                    .build()
                val result = ComicImages.imageLoader(app).execute(request)
                BitmapPageImage.fromDrawable(result.drawable)
            } catch (e: CancellationException) {
                throw e
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: Exception) {
                null
            }
        }

    fun requestPage(
        scope: CoroutineScope,
        request: PageTranslationRequest,
        onStatus: (PageTranslationStatus) -> Unit,
        onOutcome: (PageTranslationOutcome?) -> Unit = {}
    ): Job = processor.requestPage(scope, request, onStatus, onOutcome)

    fun cancel() = processor.cancel()

    override fun close() {
        processor.cancel()
        onDeviceEngine.close()
        ocrEngine.close()
        cloudEngine.close()
    }

    companion object {
        const val CACHE_DIR_NAME = "translation_cache"
        /** OCR용으로 읽는 페이지 이미지의 긴 변 상한(메모리 절약). */
        const val PAGE_LOAD_MAX_SIDE = 1600
    }
}

/**
 * 설정의 엔진 선택에 따라 온디바이스(로컬) 또는 클라우드 스텁 인페인팅을 고른다.
 * 클라우드가 고지 동의 전이면 로컬로 돌아간다 — 페이지 이미지가 밖으로 나가지 않게.
 */
private class SelectiveInpaintingEngine(
    private val onDevice: InpaintingEngine,
    private val cloud: InpaintingEngine
) : InpaintingEngine {

    @Volatile
    var preferCloud: Boolean = false

    override val id: String get() = if (preferCloud) cloud.id else onDevice.id

    override suspend fun inpaint(image: PageImage, mask: TextMask, regions: List<OcrRegion>): InpaintResult =
        if (preferCloud) cloud.inpaint(image, mask, regions) else onDevice.inpaint(image, mask, regions)
}
