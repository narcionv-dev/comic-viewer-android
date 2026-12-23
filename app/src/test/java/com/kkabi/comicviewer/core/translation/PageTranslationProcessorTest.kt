package com.kkabi.comicviewer.core.translation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 페이지 번역 파이프라인 테스트 — 실패 격리, 페이지 전환 취소, 모델 미설치, 캐시,
 * Inpainting/OOM → Overlay 자동 fallback, 클라우드 스텁 차단, 모델 관리자.
 */
class PageTranslationProcessorTest {

    private lateinit var dir: File
    private lateinit var cache: TranslationCache

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("translation-processor-test").toFile()
        cache = TranslationCache(dir) { 1000L }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private val dialogueLine = OcrRegion(
        id = 0,
        text = "おはよう",
        boundingBox = IntBox(10, 10, 110, 50),
        confidence = 0.9f,
        orientation = TextOrientation.HORIZONTAL,
        blockId = 1,
        lineId = 0,
        type = OcrRegionType.UNKNOWN
    )

    private fun ocr(vararg regions: OcrRegion, version: String = "ocr-v1") =
        OcrResult(regions.toList(), version, 100, 100, 1f, 1f)

    private fun request(
        settings: TranslationSettings = TranslationSettings(enabled = true, mode = TranslationMode.OVERLAY),
        image: PageImage = solidPage(100, 100),
        imageHash: String = "page-hash-1",
        pageKey: String = "chapter#0"
    ) = PageTranslationRequest(pageKey, imageHash, image, settings)

    private fun newProcessor(
        ocrEngine: OcrEngine,
        translationEngine: TranslationEngine,
        inpainting: InpaintingEngine = FakeInpaintingEngine(),
        renderer: TranslationImageRenderer = FakeRenderer(),
        store: RenderedImageStore? = null,
        provider: ((TranslationSettings) -> TranslationEngine)? = null
    ): PageTranslationProcessor =
        if (provider != null) {
            PageTranslationProcessor(
                ocrEngine = ocrEngine,
                translationEngineProvider = provider,
                cache = cache,
                inpaintingEngine = inpainting,
                renderer = renderer,
                renderedStore = store,
                workDispatcher = Dispatchers.Unconfined,
                clock = { 1000L }
            )
        } else {
            PageTranslationProcessor(
                ocrEngine = ocrEngine,
                translationEngine = translationEngine,
                cache = cache,
                inpaintingEngine = inpainting,
                renderer = renderer,
                renderedStore = store,
                workDispatcher = Dispatchers.Unconfined,
                clock = { 1000L }
            )
        }

    // ---------------------------------------------------------------- 기본 흐름·캐시

    @Test
    fun `OCR과 번역을 거쳐 Overlay 결과를 만들고 진행 상태를 순서대로 남긴다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("안녕")) })
        val processor = newProcessor(ocrEngine, translator)
        val statuses = mutableListOf<PageTranslationStatus>()

        val outcome = processor.process(request()) { statuses.add(it) }

        assertNotNull(outcome)
        assertEquals(1, outcome!!.regions.size)
        val region = outcome.regions.first()
        assertEquals("おはよう", region.sourceText)
        assertEquals("안녕", region.translatedText)
        assertEquals(OcrRegionType.DIALOGUE, region.type)
        assertEquals(IntBox(10, 10, 110, 50), region.boundingBox)
        assertNull(outcome.renderedImage)
        assertFalse(outcome.fallbackToOverlay)
        assertFalse(outcome.fromCache)
        assertEquals(TranslationMode.OVERLAY, outcome.mode)

        assertEquals(PageTranslationStatus.OcrRunning, statuses.first())
        assertTrue(PageTranslationStatus.Translating in statuses)
        assertTrue(statuses.last() is PageTranslationStatus.Done)
        assertEquals(1, ocrEngine.calls)
        assertEquals(1, translator.calls)
        assertEquals(listOf("おはよう"), translator.translateInputs)
    }

    @Test
    fun `같은 페이지를 다시 요청하면 캐시를 쓰고 OCR과 번역을 다시 부르지 않는다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("안녕")) })
        val processor = newProcessor(ocrEngine, translator)

        val first = processor.process(request())
        val second = processor.process(request())

        assertFalse(first!!.fromCache)
        assertTrue(second!!.fromCache)
        assertEquals("안녕", second.regions.first().translatedText)
        assertEquals(1, ocrEngine.calls)
        assertEquals(1, translator.calls)
    }

    @Test
    fun `번역이 꺼졌거나 원문 모드면 OCR 없이 원문 결과를 돌려준다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine()
        val processor = newProcessor(ocrEngine, translator)

        val disabled = processor.process(request(settings = TranslationSettings(enabled = false, mode = TranslationMode.OVERLAY)))
        assertEquals(TranslationMode.ORIGINAL, disabled!!.mode)
        assertTrue(disabled.regions.isEmpty())

        val original = processor.process(request(settings = TranslationSettings(enabled = true, mode = TranslationMode.ORIGINAL)))
        assertEquals(TranslationMode.ORIGINAL, original!!.mode)
        assertTrue(original.regions.isEmpty())

        assertEquals(0, ocrEngine.calls)
        assertEquals(0, translator.calls)
    }

    // ---------------------------------------------------------------- 실패 격리

    @Test
    fun `OCR이 실패해도 예외를 던지지 않고 Error 상태로 끝낸다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { throw IllegalStateException("인식 실패") }
        val translator = FakeTranslationEngine()
        val processor = newProcessor(ocrEngine, translator)
        val statuses = mutableListOf<PageTranslationStatus>()

        val outcome = processor.process(request()) { statuses.add(it) }

        assertNull(outcome)
        val last = statuses.last()
        assertTrue(last is PageTranslationStatus.Error)
        assertEquals("인식 실패", (last as PageTranslationStatus.Error).message)
        assertEquals(0, translator.calls)
        assertNull(cache.read(TranslationCacheKey.of("page-hash-1", ocrVersion = "ocr-v1", translationVersion = "trans-v1")))
    }

    @Test
    fun `OCR 결과가 비어 있거나 일본어가 없으면 빈 Done으로 끝나고 번역을 부르지 않는다`() = runBlocking {
        val emptyOcr = FakeOcrEngine { ocr() }
        val translator = FakeTranslationEngine()
        val emptyOutcome = newProcessor(emptyOcr, translator).process(request(imageHash = "empty"))
        assertNotNull(emptyOutcome)
        assertTrue(emptyOutcome!!.regions.isEmpty())

        val englishOnly = OcrRegion(0, "Hello 123", IntBox(10, 10, 110, 50), 0.9f)
        val englishOcr = FakeOcrEngine { ocr(englishOnly) }
        val englishOutcome = newProcessor(englishOcr, translator).process(request(imageHash = "english"))
        assertNotNull(englishOutcome)
        assertTrue(englishOutcome!!.regions.isEmpty())
        assertEquals(0, translator.calls)

        // 빈 결과도 캐시되어 다시 OCR하지 않는다.
        val again = newProcessor(emptyOcr, translator).process(request(imageHash = "empty"))
        assertTrue(again!!.fromCache)
        assertEquals(1, emptyOcr.calls)
    }

    @Test
    fun `번역 모델이 없으면 ModelMissing 상태로 끝나고 캐시하지 않는다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.ModelMissing })
        val processor = newProcessor(ocrEngine, translator)
        val statuses = mutableListOf<PageTranslationStatus>()

        val outcome = processor.process(request()) { statuses.add(it) }

        assertNull(outcome)
        assertEquals(PageTranslationStatus.ModelMissing, statuses.last())
        assertNull(cache.read(TranslationCacheKey.of("page-hash-1", ocrVersion = "ocr-v1", translationVersion = "trans-v1")))
    }

    @Test
    fun `번역 실패·개수 불일치·클라우드 차단·예외는 모두 Error로 격리한다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }

        val failed = newProcessor(
            ocrEngine,
            FakeTranslationEngine(behavior = { TranslationBatchResult.Failed("번역 서버 오류") })
        ).process(request(imageHash = "f1"))
        assertNull(failed)

        val mismatch = newProcessor(
            ocrEngine,
            FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("하나", "둘")) })
        ).process(request(imageHash = "f2"))
        assertNull(mismatch)

        val throwing = newProcessor(
            ocrEngine,
            FakeTranslationEngine(behavior = { throw RuntimeException("boom") })
        )
        val statuses = mutableListOf<PageTranslationStatus>()
        assertNull(throwing.process(request(imageHash = "f3")) { statuses.add(it) })
        val last = statuses.last() as PageTranslationStatus.Error
        assertEquals("boom", last.message)

        val cloudStatuses = mutableListOf<PageTranslationStatus>()
        val blocked = newProcessor(
            ocrEngine,
            FakeTranslationEngine(behavior = { TranslationBatchResult.CloudBlocked(TranslationSettings.EXTERNAL_TRANSFER_NOTICE) })
        ).process(request(imageHash = "f4")) { cloudStatuses.add(it) }
        assertNull(blocked)
        assertEquals(
            TranslationSettings.EXTERNAL_TRANSFER_NOTICE,
            (cloudStatuses.last() as PageTranslationStatus.Error).message
        )
    }

    @Test
    fun `OCR이 OOM이어도 예외를 밖으로 던지지 않고 Error로 끝낸다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { throw OutOfMemoryError("heap") }
        val processor = newProcessor(ocrEngine, FakeTranslationEngine())
        val statuses = mutableListOf<PageTranslationStatus>()

        val outcome = processor.process(request()) { statuses.add(it) }

        assertNull(outcome)
        assertTrue(statuses.last() is PageTranslationStatus.Error)
    }

    // ---------------------------------------------------------------- 합성 모드·fallback

    @Test
    fun `합성 모드에서 복원과 렌더링이 성공하면 합성 이미지를 만들고 캐시에 저장한다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("안녕")) })
        val inpaint = FakeInpaintingEngine()
        val renderer = FakeRenderer()
        val store = InMemoryRenderedStore()
        val processor = newProcessor(ocrEngine, translator, inpaint, renderer, store)
        val settings = TranslationSettings(enabled = true, mode = TranslationMode.RENDERED)

        val outcome = processor.process(request(settings = settings))

        assertNotNull(outcome)
        assertNotNull(outcome!!.renderedImage)
        assertFalse(outcome.fallbackToOverlay)
        assertEquals(TranslationMode.RENDERED, outcome.mode)
        assertEquals(1, inpaint.calls)
        assertEquals(1, renderer.calls)
        val key = TranslationCacheKey.of("page-hash-1", ocrVersion = "ocr-v1", translationVersion = "trans-v1")
        val savedId = cache.read(key)?.renderedImageId
        assertNotNull(savedId)
        assertTrue(store.contains(savedId!!))
    }

    @Test
    fun `캐시된 합성 이미지는 다시 렌더링하지 않고 그대로 쓴다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("안녕")) })
        val inpaint = FakeInpaintingEngine()
        val renderer = FakeRenderer()
        val store = InMemoryRenderedStore()
        val processor = newProcessor(ocrEngine, translator, inpaint, renderer, store)
        val settings = TranslationSettings(enabled = true, mode = TranslationMode.RENDERED)

        val first = processor.process(request(settings = settings))
        val second = processor.process(request(settings = settings))

        assertFalse(first!!.fromCache)
        assertTrue(second!!.fromCache)
        assertNotNull(second.renderedImage)
        assertFalse(second.fallbackToOverlay)
        assertEquals(1, ocrEngine.calls)
        assertEquals(1, translator.calls)
        assertEquals(1, inpaint.calls)
        assertEquals(1, renderer.calls)
    }

    @Test
    fun `캐시된 합성 이미지 파일이 사라졌으면 OCR 없이 다시 렌더링한다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("안녕")) })
        val inpaint = FakeInpaintingEngine()
        val renderer = FakeRenderer()
        val store = InMemoryRenderedStore()
        val processor = newProcessor(ocrEngine, translator, inpaint, renderer, store)
        val settings = TranslationSettings(enabled = true, mode = TranslationMode.RENDERED)
        val key = TranslationCacheKey.of("page-hash-1", ocrVersion = "ocr-v1", translationVersion = "trans-v1")

        processor.process(request(settings = settings))
        store.delete(cache.read(key)?.renderedImageId)

        val second = processor.process(request(settings = settings))
        assertNotNull(second!!.renderedImage)
        assertFalse(second.fallbackToOverlay)
        assertTrue(second.fromCache)
        assertEquals(1, ocrEngine.calls)
        assertEquals(1, translator.calls)
        assertEquals(2, renderer.calls)
    }

    @Test
    fun `복잡한 배경으로 복원을 건너뛰면 Overlay로 자동 fallback한다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("안녕")) })
        val inpaint = FakeInpaintingEngine { _, _, _ -> InpaintResult.Unsupported("복잡한 배경이에요.") }
        val renderer = FakeRenderer()
        val processor = newProcessor(ocrEngine, translator, inpaint, renderer)
        val settings = TranslationSettings(enabled = true, mode = TranslationMode.RENDERED)

        val outcome = processor.process(request(settings = settings))

        assertNotNull(outcome)
        assertNull(outcome!!.renderedImage)
        assertTrue(outcome.fallbackToOverlay)
        assertEquals(1, outcome.regions.size)
        assertEquals(0, renderer.calls)
    }

    @Test
    fun `배경 복원이 OOM이어도 Overlay로 fallback한다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("안녕")) })
        val inpaint = FakeInpaintingEngine { _, _, _ -> throw OutOfMemoryError("inpaint heap") }
        val renderer = FakeRenderer()
        val processor = newProcessor(ocrEngine, translator, inpaint, renderer)

        val outcome = processor.process(request(settings = TranslationSettings(enabled = true, mode = TranslationMode.RENDERED)))

        assertNotNull(outcome)
        assertNull(outcome!!.renderedImage)
        assertTrue(outcome.fallbackToOverlay)
        assertEquals(0, renderer.calls)
    }

    @Test
    fun `렌더러가 실패하거나 OOM이어도 Overlay로 fallback한다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val translator = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("안녕")) })
        val settings = TranslationSettings(enabled = true, mode = TranslationMode.RENDERED)

        val failedRenderer = FakeRenderer { RenderResult.Failed("그리지 못했어요") }
        val failedOutcome = newProcessor(ocrEngine, translator, FakeInpaintingEngine(), failedRenderer, InMemoryRenderedStore())
            .process(request(imageHash = "render-fail", settings = settings))
        assertNull(failedOutcome!!.renderedImage)
        assertTrue(failedOutcome.fallbackToOverlay)

        val oomRenderer = FakeRenderer { throw OutOfMemoryError("render heap") }
        val oomOutcome = newProcessor(ocrEngine, translator, FakeInpaintingEngine(), oomRenderer, InMemoryRenderedStore())
            .process(request(imageHash = "render-oom", settings = settings))
        assertNull(oomOutcome!!.renderedImage)
        assertTrue(oomOutcome.fallbackToOverlay)
        assertEquals(1, oomOutcome.regions.size)
    }

    // ---------------------------------------------------------------- 페이지 전환 취소

    @Test
    fun `페이지를 바꾸면 이전 페이지 작업을 취소하고 새 페이지만 반영한다`() = runBlocking {
        val ocrStarted = CompletableDeferred<Unit>()
        val ocrEngine = FakeOcrEngine { image ->
            if (image.width == 1) {
                ocrStarted.complete(Unit)
                delay(10_000)
                ocr(OcrRegion(0, "まって", IntBox(0, 0, 10, 10), 0.9f))
            } else {
                ocr(OcrRegion(0, "さようなら", IntBox(0, 0, 10, 10), 0.9f))
            }
        }
        val translator = FakeTranslationEngine(behavior = { texts ->
            TranslationBatchResult.Success(texts.map { if (it == "さようなら") "안녕히" else "잠깐" })
        })
        val processor = newProcessor(ocrEngine, translator)

        val statusesFirst = mutableListOf<PageTranslationStatus>()
        val outcomesFirst = mutableListOf<PageTranslationOutcome?>()
        val statusesSecond = mutableListOf<PageTranslationStatus>()
        val outcomesSecond = mutableListOf<PageTranslationOutcome?>()

        val firstJob = processor.requestPage(
            scope = this,
            request = request(image = solidPage(1, 1), imageHash = "p1", pageKey = "chapter#0"),
            onStatus = { statusesFirst.add(it) },
            onOutcome = { outcomesFirst.add(it) }
        )
        ocrStarted.await()

        val secondJob = processor.requestPage(
            scope = this,
            request = request(image = solidPage(2, 2), imageHash = "p2", pageKey = "chapter#1"),
            onStatus = { statusesSecond.add(it) },
            onOutcome = { outcomesSecond.add(it) }
        )
        secondJob.join()

        assertTrue("이전 페이지 작업은 취소돼야 한다", firstJob.isCancelled)
        assertTrue("취소된 페이지는 Done을 내지 않는다", statusesFirst.none { it is PageTranslationStatus.Done })
        assertTrue("취소된 페이지 결과는 전달되지 않는다", outcomesFirst.isEmpty())
        val secondDone = statusesSecond.last() as PageTranslationStatus.Done
        assertEquals("안녕히", secondDone.outcome.regions.first().translatedText)
        assertEquals(1, outcomesSecond.size)
        assertNotNull(outcomesSecond.first())
        assertEquals("안녕히", outcomesSecond.first()!!.regions.first().translatedText)
    }

    // ---------------------------------------------------------------- 클라우드 확장 스텁

    @Test
    fun `클라우드를 고르면 온디바이스 번역을 부르지 않고 외부 전송 고지로 막는다`() = runBlocking {
        val ocrEngine = FakeOcrEngine { ocr(dialogueLine) }
        val onDevice = FakeTranslationEngine(behavior = { TranslationBatchResult.Success(listOf("온디바이스")) })
        val cloud = CloudTranslationEngine()
        val processor = newProcessor(
            ocrEngine = ocrEngine,
            translationEngine = onDevice,
            provider = { settings -> if (settings.cloudReady()) cloud else onDevice }
        )
        val cloudSettings = TranslationSettings(
            enabled = true,
            mode = TranslationMode.OVERLAY,
            engine = TranslationEngineType.CLOUD,
            cloudConsentAccepted = true
        )
        val statuses = mutableListOf<PageTranslationStatus>()

        val outcome = processor.process(request(settings = cloudSettings)) { statuses.add(it) }

        assertNull(outcome)
        assertEquals(0, onDevice.calls)
        val error = statuses.last() as PageTranslationStatus.Error
        assertEquals(TranslationSettings.EXTERNAL_TRANSFER_NOTICE, error.message)

        // 동의하지 않은 클라우드 설정은 온디바이스로 돌아간다(외부 전송 없음).
        val noConsent = cloudSettings.copy(cloudConsentAccepted = false)
        val onDeviceOutcome = processor.process(request(imageHash = "page-hash-noconsent", settings = noConsent))
        assertNotNull(onDeviceOutcome)
        assertEquals("온디바이스", onDeviceOutcome!!.regions.first().translatedText)
        assertEquals(1, onDevice.calls)
    }

    // ---------------------------------------------------------------- 모델 관리자

    @Test
    fun `모델 관리자는 설치 상태와 버전을 알려주고 다운로드·삭제를 엔진에 넘긴다`() = runBlocking {
        val ocrEngine = FakeOcrEngine(version = "ocr-v1") { ocr() }
        val translator = FakeTranslationEngine(version = "trans-v1")
        val manager = TranslationModelManager(ocrEngine, translator)

        val ready = manager.status()
        assertTrue(ready.ocrBundled)
        assertEquals("ocr-v1", ready.ocrVersion)
        assertTrue(ready.translationInstalled)
        assertEquals("trans-v1", ready.translationVersion)
        assertTrue(ready.ocrEngineName.isNotBlank())
        assertTrue(ready.translationEngineName.isNotBlank())
        assertNull(ready.availabilityReason)

        translator.availability = TranslationAvailability.Missing
        val missing = manager.status()
        assertFalse(missing.translationInstalled)

        translator.availability = TranslationAvailability.Unavailable("확인 실패")
        val unavailable = manager.status()
        assertFalse(unavailable.translationInstalled)
        assertEquals("확인 실패", unavailable.availabilityReason)

        assertEquals(ModelDownloadResult.Done, manager.downloadTranslationModel())
        assertEquals(1, translator.downloadCalls)
        assertTrue(manager.deleteTranslationModel())
        assertEquals(1, translator.deleteCalls)

        translator.downloadResult = ModelDownloadResult.Failed("용량 부족")
        assertEquals(ModelDownloadResult.Failed("용량 부족"), manager.downloadTranslationModel())
        translator.deleteResult = false
        assertFalse(manager.deleteTranslationModel())
    }

    @Test
    fun `클라우드 확장 스텁은 기본 꺼짐이라 외부 전송 고지 상태만 돌려준다`() = runBlocking {
        val manager = TranslationModelManager(
            ocrEngine = FakeOcrEngine { ocr() },
            onDeviceEngine = FakeTranslationEngine(),
            cloudEngine = CloudTranslationEngine()
        )
        val availability = manager.cloudAvailability()
        assertTrue(availability is TranslationAvailability.Unavailable)
        assertEquals(TranslationSettings.EXTERNAL_TRANSFER_NOTICE, (availability as TranslationAvailability.Unavailable).reason)
    }
}
