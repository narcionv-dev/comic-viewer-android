package com.kkabi.comicviewer.core.translation

/**
 * 지울 글자 영역을 표시한 이진 마스크(1 = 지울 픽셀).
 * [rects]는 마스크를 만든 글자 영역 상자들(원본 좌표)이다.
 */
class TextMask(
    val width: Int,
    val height: Int,
    private val bits: ByteArray,
    val rects: List<IntBox>
) {
    init {
        require(bits.size == width * height) { "마스크 크기가 이미지와 맞지 않아요." }
    }

    fun isMasked(x: Int, y: Int): Boolean {
        if (x < 0 || y < 0 || x >= width || y >= height) return false
        return bits[y * width + x].toInt() != 0
    }

    fun maskedCount(): Int = bits.count { it.toInt() != 0 }

    companion object {
        fun empty(width: Int, height: Int): TextMask =
            TextMask(width, height, ByteArray(width * height), emptyList())
    }
}

/** 번역할 글자 영역에서 지울 마스크를 만든다(순수 Kotlin). */
object TextMaskGenerator {

    /** 마스크 배열 하나를 만들 수 있는 최대 픽셀 수(약 16MB). 넘으면 복원하지 않고 Overlay로 간다. */
    const val MAX_PIXELS: Long = 16_000_000L

    /**
     * [regions]의 상자를 [paddingPx]만큼 넓혀 지울 영역으로 표시한다.
     * 이미지 밖으로 나가는 부분은 잘라 낸다. 너무 큰 이미지면 [IllegalStateException].
     */
    fun generate(
        imageWidth: Int,
        imageHeight: Int,
        regions: List<OcrRegion>,
        paddingPx: Int = 4
    ): TextMask {
        require(imageWidth > 0 && imageHeight > 0) { "이미지 크기가 올바르지 않아요." }
        if (imageWidth.toLong() * imageHeight > MAX_PIXELS) {
            throw IllegalStateException("이미지가 너무 커서 배경을 복원하지 못해요.")
        }
        val bits = ByteArray(imageWidth * imageHeight)
        val rects = ArrayList<IntBox>(regions.size)
        for (region in regions) {
            if (!region.boundingBox.isValid) continue
            val rect = regionRect(region.boundingBox, paddingPx, imageWidth, imageHeight)
            if (!rect.isValid) continue
            rects.add(rect)
            for (y in rect.top until rect.bottom) {
                val row = y * imageWidth
                for (x in rect.left until rect.right) {
                    bits[row + x] = 1
                }
            }
        }
        return TextMask(imageWidth, imageHeight, bits, rects)
    }

    /** 글자 상자를 [paddingPx]만큼 넓히고 이미지 안으로 자른다. */
    fun regionRect(box: IntBox, paddingPx: Int, imageWidth: Int, imageHeight: Int): IntBox =
        box.expand(paddingPx.coerceAtLeast(0)).clampTo(imageWidth, imageHeight)
}

/** 배경 복원(인페인팅) 결과. */
sealed interface InpaintResult {
    /** 새 이미지로 복원됨(원본은 그대로). */
    data class Restored(val image: PageImage) : InpaintResult

    /** 단색·흰 말풍선처럼 단순 배경이 아니라 복원을 건너뛴다 → 호출부는 Overlay로 간다. */
    data class Unsupported(val reason: String) : InpaintResult

    data class Failed(val message: String) : InpaintResult
}

/**
 * 지울 영역의 글자를 지우고 배경을 되살리는 엔진.
 */
interface InpaintingEngine {
    val id: String
    suspend fun inpaint(image: PageImage, mask: TextMask, regions: List<OcrRegion>): InpaintResult
}

/**
 * 클라우드 인페인팅 **확장 자리(스텁)**. 기본 꺼짐이며 아무 이미지도 외부로 보내지 않는다.
 * 켜더라도 사용자가 외부 전송 고지에 동의하기 전에는 호출되지 않는다.
 */
class CloudInpaintingEngine(
    private val enabled: Boolean = false,
    private val consentAccepted: Boolean = false
) : InpaintingEngine {

    override val id: String = ID

    override suspend fun inpaint(image: PageImage, mask: TextMask, regions: List<OcrRegion>): InpaintResult =
        if (!enabled || !consentAccepted) {
            InpaintResult.Unsupported(TranslationSettings.EXTERNAL_TRANSFER_NOTICE)
        } else {
            // 확장 지점: 여기에 서버 인페인팅 호출을 구현한다. 지금은 아무것도 보내지 않는다.
            InpaintResult.Unsupported(UNAVAILABLE_MESSAGE)
        }

    companion object {
        const val ID = "cloud-inpaint-stub"
        const val UNAVAILABLE_MESSAGE = "클라우드 배경 복원은 아직 준비 중이에요."
    }
}
