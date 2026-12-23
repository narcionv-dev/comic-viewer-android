package com.kkabi.comicviewer.core.translation

import android.graphics.Bitmap
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Android `Bitmap`을 들고 있는 [PageImage].
 *
 * 비트맵을 자동으로 recycle하지 않는다 — 화면(Coil)이 같은 비트맵을 그릴 수 있어서다.
 * 중간에 만든 축소본은 엔진이 `finally`에서 직접 recycle한다.
 */
class BitmapPageImage(val bitmap: Bitmap) : PageImage {

    override val width: Int get() = bitmap.width
    override val height: Int get() = bitmap.height

    override fun readPixels(): IntArray? {
        if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) return null
        // 하드웨어 비트맵은 getPixels를 지원하지 않는다(IllegalStateException) → null로 알린다.
        return try {
            val w = bitmap.width
            val h = bitmap.height
            val buffer = IntArray(w * h)
            bitmap.getPixels(buffer, 0, w, 0, 0, w, h)
            buffer
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    override fun copyWithPixels(pixels: IntArray): PageImage? {
        if (pixels.size != width * height) return null
        return try {
            val copy = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            copy.setPixels(pixels, 0, width, 0, 0, width, height)
            BitmapPageImage(copy)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        /** 디코딩한 Coil 결과(Drawable)를 [BitmapPageImage]로 바꾼다. */
        fun fromDrawable(drawable: android.graphics.drawable.Drawable?): BitmapPageImage? {
            val bitmap = (drawable as? android.graphics.drawable.BitmapDrawable)?.bitmap ?: return null
            if (bitmap.isRecycled) return null
            return BitmapPageImage(bitmap)
        }
    }
}

/**
 * ML Kit 일본어 문자 인식(기기 내 번들 모델).
 *
 * - 긴 변이 [maxSidePx]보다 큰 이미지는 비율을 유지해 줄여서 읽는다(메모리·속도).
 * - 결과 상자는 **원본 이미지 좌표**로 되돌려 돌려준다([OcrResult.scaleBackX]·[scaleBackY]).
 * - 가로/세로쓰기 판단은 상자 모양으로 먼저 하고, 최종 분류는 [MangaTextGrouper]가 맡는다.
 */
class MlKitJapaneseOcrEngine : OcrEngine {

    override val version: String = TranslationCacheKey.OCR_VERSION

    private val recognizerDelegate = lazy {
        TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
    }
    private val recognizer: TextRecognizer by recognizerDelegate

    override suspend fun recognize(image: PageImage, maxSidePx: Int): OcrResult = withContext(Dispatchers.Default) {
        val page = image as? BitmapPageImage
            ?: return@withContext OcrResult(emptyList(), version, image.width, image.height, 1f, 1f)
        val source = page.bitmap
        if (source.isRecycled || source.width <= 0 || source.height <= 0) {
            throw IllegalStateException("이미지를 읽을 수 없어요.")
        }
        val limit = maxSidePx.coerceAtLeast(320)
        val longest = max(source.width, source.height)
        val scale = if (longest > limit) limit.toFloat() / longest else 1f
        val scaled: Bitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                source,
                (source.width * scale).roundToInt().coerceAtLeast(1),
                (source.height * scale).roundToInt().coerceAtLeast(1),
                true
            )
        } else {
            source
        }
        try {
            val text: Text = recognizer.process(InputImage.fromBitmap(scaled, 0)).await()
            val inverse = if (scale < 1f) 1f / scale else 1f
            val regions = ArrayList<OcrRegion>()
            var id = 0
            text.textBlocks.forEachIndexed { blockIndex, block ->
                block.lines.forEachIndexed { lineIndex, line ->
                    val box = line.boundingBox ?: return@forEachIndexed
                    val mapped = IntBox(
                        left = (box.left * inverse).roundToInt().coerceIn(0, image.width),
                        top = (box.top * inverse).roundToInt().coerceIn(0, image.height),
                        right = (box.right * inverse).roundToInt().coerceIn(0, image.width),
                        bottom = (box.bottom * inverse).roundToInt().coerceIn(0, image.height)
                    )
                    val raw = line.text.trim()
                    if (raw.isNotEmpty() && mapped.isValid) {
                        regions.add(
                            OcrRegion(
                                id = id++,
                                text = raw,
                                boundingBox = mapped,
                                confidence = line.confidence.coerceIn(0f, 1f),
                                orientation = MangaTextGrouper.detectOrientation(mapped, raw),
                                blockId = blockIndex,
                                lineId = lineIndex,
                                type = OcrRegionType.UNKNOWN
                            )
                        )
                    }
                }
            }
            OcrResult(
                regions = regions,
                ocrVersion = version,
                scaledWidth = scaled.width,
                scaledHeight = scaled.height,
                scaleBackX = inverse,
                scaleBackY = inverse
            )
        } finally {
            if (scaled !== source) {
                runCatching { scaled.recycle() }
            }
        }
    }

    override fun close() {
        if (recognizerDelegate.isInitialized()) {
            runCatching { recognizer.close() }
        }
    }
}

/** [Task]를 그대로 기다리는 작은 도우미(테스트 가독성용). */
internal suspend fun <T> Task<T>.awaitResult(): T = await()
