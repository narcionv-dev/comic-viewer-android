package com.kkabi.comicviewer.core.translation

/**
 * 페이지 이미지를 다루는 최소 추상화.
 *
 * Android 구현([com.kkabi.comicviewer.core.translation.BitmapPageImage])은 `Bitmap`을 들고,
 * JVM 단위 테스트는 픽셀 배열만 든 가짜 구현을 쓴다. 원본 이미지는 절대 제자리에서 고치지 않고
 * [copyWithPixels]로 **새 이미지**를 만든다.
 */
interface PageImage {
    val width: Int
    val height: Int

    /** ARGB 픽셀 배열(길이 = width × height). 읽을 수 없으면 null. */
    fun readPixels(): IntArray?

    /** 새 픽셀로 새 이미지를 만든다. 원본은 그대로 둔다. 실패(OOM 포함)하면 null. */
    fun copyWithPixels(pixels: IntArray): PageImage?
}

/** OCR 결과. [scaleBackX]·[scaleBackY]는 OCR용으로 줄인 좌표 → 원본 좌표 배율이다. */
data class OcrResult(
    val regions: List<OcrRegion>,
    val ocrVersion: String,
    val scaledWidth: Int,
    val scaledHeight: Int,
    val scaleBackX: Float,
    val scaleBackY: Float
)

/**
 * 일본어 OCR 엔진. 구현이 실패하면 예외를 던지고, 파이프라인이 이를 격리한다.
 */
interface OcrEngine {
    /** 캐시 키에 들어가는 엔진 버전 */
    val version: String

    /**
     * [image]에서 일본어 글자를 읽는다.
     * 큰 이미지는 [maxSidePx] 이하로 줄여서 읽고, 결과 좌표는 원본 좌표로 되돌려 돌려준다.
     */
    suspend fun recognize(image: PageImage, maxSidePx: Int = DEFAULT_MAX_SIDE_PX): OcrResult

    fun close() {}

    companion object {
        /** OCR 전에 줄일 긴 변 최대 픽셀. 너무 작으면 작은 글자를 놓치고 크면 메모리를 많이 쓴다. */
        const val DEFAULT_MAX_SIDE_PX = 1600
    }
}
