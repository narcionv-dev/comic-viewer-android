package com.kkabi.comicviewer.core.translation

/** JVM 테스트용 픽셀 배열 이미지. 원본은 제자리에서 고치지 않고 복사본만 돌려준다. */
class FakePageImage(
    override val width: Int,
    override val height: Int,
    val pixels: IntArray,
    private val readable: Boolean = true
) : PageImage {
    var copiesMade: Int = 0
        private set

    override fun readPixels(): IntArray? = if (readable) pixels.copyOf() else null

    override fun copyWithPixels(pixels: IntArray): PageImage? {
        if (pixels.size != width * height) return null
        copiesMade++
        return FakePageImage(width, height, pixels.copyOf(), readable)
    }

    fun pixelAt(x: Int, y: Int): Int = pixels[y * width + x]
}

/** 픽셀 값으로 채운 가짜 이미지. */
fun solidPage(width: Int, height: Int, color: Int = 0xFFFFFFFF.toInt()): FakePageImage =
    FakePageImage(width, height, IntArray(width * height) { color })

/** 흰 말풍선 안에 검은 글자가 있는 그림. box 안 픽셀만 어둡게 칠한다. */
fun bubblePage(width: Int, height: Int, box: IntBox, background: Int = 0xFFFFFFFF.toInt(), ink: Int = 0xFF111111.toInt()): FakePageImage {
    val pixels = IntArray(width * height) { background }
    for (y in box.top until box.bottom) {
        val row = y * width
        for (x in box.left until box.right) {
            pixels[row + x] = ink
        }
    }
    return FakePageImage(width, height, pixels)
}

class FakeOcrEngine(
    override val version: String = "ocr-v1",
    var behavior: suspend (PageImage) -> OcrResult
) : OcrEngine {
    var calls: Int = 0
        private set

    override suspend fun recognize(image: PageImage, maxSidePx: Int): OcrResult {
        calls++
        return behavior(image)
    }
}

class FakeTranslationEngine(
    override val version: String = "trans-v1",
    override val id: String = "fake",
    var availability: TranslationAvailability = TranslationAvailability.Ready,
    var downloadResult: ModelDownloadResult = ModelDownloadResult.Done,
    var deleteResult: Boolean = true,
    var behavior: suspend (List<String>) -> TranslationBatchResult = { texts ->
        TranslationBatchResult.Success(texts.map { "번역:$it" })
    }
) : TranslationEngine {
    var calls: Int = 0
        private set
    var translateInputs: List<String> = emptyList()
        private set
    var downloadCalls: Int = 0
        private set
    var deleteCalls: Int = 0
        private set

    override suspend fun checkAvailability(): TranslationAvailability = availability

    override suspend fun downloadModel(): ModelDownloadResult {
        downloadCalls++
        return downloadResult
    }

    override suspend fun deleteModel(): Boolean {
        deleteCalls++
        return deleteResult
    }

    override suspend fun translate(texts: List<String>): TranslationBatchResult {
        calls++
        translateInputs = texts
        return behavior(texts)
    }
}

class FakeInpaintingEngine(
    override val id: String = "fake-inpaint",
    var behavior: suspend (PageImage, TextMask, List<OcrRegion>) -> InpaintResult = { image, _, _ ->
        InpaintResult.Restored(image.copyWithPixels(image.readPixels() ?: IntArray(image.width * image.height))!!)
    }
) : InpaintingEngine {
    var calls: Int = 0
        private set

    override suspend fun inpaint(image: PageImage, mask: TextMask, regions: List<OcrRegion>): InpaintResult {
        calls++
        return behavior(image, mask, regions)
    }
}

class FakeRenderer(
    var behavior: suspend (RenderRequest) -> RenderResult = { request ->
        RenderResult.Rendered(request.baseImage.copyWithPixels(IntArray(request.baseImage.width * request.baseImage.height))!!)
    }
) : TranslationImageRenderer {
    var calls: Int = 0
        private set

    override suspend fun render(request: RenderRequest): RenderResult {
        calls++
        return behavior(request)
    }
}

class InMemoryRenderedStore : RenderedImageStore {
    private val saved = LinkedHashMap<String, PageImage>()

    override suspend fun save(key: TranslationCacheKey, image: PageImage): String? {
        val id = "rendered-${key.imageHash}.png"
        saved[id] = image
        return id
    }

    override suspend fun load(id: String): PageImage? = saved[id]

    override fun delete(id: String?) {
        if (id != null) saved.remove(id)
    }

    fun contains(id: String): Boolean = saved.containsKey(id)
}
