package com.kkabi.comicviewer.core.translation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 번역 이미지(합성) 렌더러.
 *
 * 1. 원본(또는 배경을 복원한 이미지)을 **복사**해 새 비트맵을 만든다(원본 비트맵은 절대 고치지 않는다).
 * 2. 번역 글자 상자마다 배경 상자(설정) → 한국어 자동 줄바꿈·글자 크기 자동 축소 → 글자 그리기.
 * 3. 임시 비트맵은 `finally`에서 정리하고, 결과 비트맵만 돌려준다.
 *
 * OOM은 [OutOfMemoryError]를 그대로 던지고 파이프라인이 Overlay로 갈아탄다.
 */
class AndroidTranslationImageRenderer : TranslationImageRenderer {

    override suspend fun render(request: RenderRequest): RenderResult = withContext(Dispatchers.Default) {
        val source = (request.baseImage as? BitmapPageImage)?.bitmap
            ?: return@withContext RenderResult.Failed("합성할 이미지가 없어요.")
        if (source.isRecycled || source.width <= 0 || source.height <= 0) {
            return@withContext RenderResult.Failed("합성할 이미지가 없어요.")
        }
        val base = try {
            source.copy(Bitmap.Config.ARGB_8888, true)
        } catch (oom: OutOfMemoryError) {
            throw oom
        } catch (_: Exception) {
            return@withContext RenderResult.Failed("이미지를 복사하지 못했어요.")
        }
        if (base == null) return@withContext RenderResult.Failed("이미지를 복사하지 못했어요.")
        try {
            val canvas = Canvas(base)
            val settings = request.settings
            val width = base.width.toFloat()
            // 화면 기준 글자 크기(sp)를 이미지 너비 기준으로 환산한다(좁은 이미지에서 글자가 너무 크지 않게).
            val scale = (width / REFERENCE_WIDTH).coerceIn(0.6f, 3.0f)
            val baseTextPx = settings.fontSizeSp * scale * 1.25f
            val minTextPx = maxOf(8f, baseTextPx * MIN_FONT_RATIO)
            val paddingPx = settings.paddingDp * scale

            val backgroundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                alpha = (settings.backgroundOpacity.coerceIn(0f, 1f) * 255f).toInt()
                style = Paint.Style.FILL
            }
            val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (settings.backgroundEnabled) Color.rgb(17, 17, 17) else Color.WHITE
                textAlign = Paint.Align.LEFT
                typeface = Typeface.create(Typeface.DEFAULT, weightToStyle(settings.fontWeight))
                if (!settings.backgroundEnabled) {
                    setShadowLayer(4f * scale, 0f, 0f, Color.BLACK)
                }
            }

            for (region in request.regions) {
                val text = TranslationTextLayout.normalize(region.translatedText)
                if (text.isEmpty()) continue
                val box = TranslationCoordinateMapper.originalToViewer(
                    region.boundingBox.toFloatRect(),
                    ImagePlacement(0f, 0f, width, base.height.toFloat()),
                    base.width,
                    base.height
                )
                if (!box.isValid) continue
                val display = box.expand(box.width * 0.12f, box.height * 0.10f)
                    .clampTo(FloatRect(0f, 0f, width, base.height.toFloat()))
                if (display.width < 4f || display.height < 4f) continue
                val innerWidth = (display.width - paddingPx * 2f).coerceAtLeast(4f)
                val innerHeight = (display.height - paddingPx * 2f).coerceAtLeast(4f)

                if (settings.backgroundEnabled) {
                    canvas.drawRoundRect(
                        RectF(display.left, display.top, display.right, display.bottom),
                        paddingPx,
                        paddingPx,
                        backgroundPaint
                    )
                }

                val fittedPx = TranslationTextLayout.fitFontSize(
                    text = text,
                    basePx = baseTextPx,
                    minPx = minTextPx,
                    maxHeightPx = innerHeight
                ) { candidate, fontPx ->
                    textPaint.textSize = fontPx
                    val lines = TranslationTextLayout.wrap(text, innerWidth) { s -> textPaint.measureText(s) }
                    val metrics = textPaint.fontMetrics
                    lines.size * (metrics.descent - metrics.ascent + metrics.leading)
                }
                textPaint.textSize = fittedPx
                val lines = TranslationTextLayout.wrap(text, innerWidth) { s -> textPaint.measureText(s) }
                val metrics = textPaint.fontMetrics
                val lineHeight = metrics.descent - metrics.ascent + metrics.leading
                val totalHeight = lineHeight * lines.size
                var y = display.top + paddingPx + (innerHeight - totalHeight) / 2f - metrics.ascent
                for (line in lines) {
                    val lineWidth = textPaint.measureText(line)
                    val x = display.left + paddingPx + (innerWidth - lineWidth) / 2f
                    canvas.drawText(line, x, y, textPaint)
                    y += lineHeight
                }
            }
            RenderResult.Rendered(BitmapPageImage(base))
        } catch (oom: OutOfMemoryError) {
            runCatching { base.recycle() }
            throw oom
        } catch (e: Exception) {
            runCatching { base.recycle() }
            RenderResult.Failed(e.message?.takeIf { it.isNotBlank() } ?: "번역 이미지를 그리지 못했어요.")
        }
    }

    private fun weightToStyle(weight: Int): Int = when {
        weight >= 700 -> Typeface.BOLD
        weight >= 500 -> Typeface.NORMAL
        else -> Typeface.NORMAL
    }

    companion object {
        private const val REFERENCE_WIDTH = 400f
        private const val MIN_FONT_RATIO = 0.55f
    }
}

/** 합성한 번역 이미지를 PNG 파일로 저장·복원한다(캐시 폴더). */
class AndroidRenderedImageStore(private val dir: File) : RenderedImageStore {

    override suspend fun save(key: TranslationCacheKey, image: PageImage): String? = withContext(Dispatchers.IO) {
        val bitmap = (image as? BitmapPageImage)?.bitmap ?: return@withContext null
        if (bitmap.isRecycled) return@withContext null
        try {
            if (!dir.exists() && !dir.mkdirs()) return@withContext null
            val id = key.cacheId() + ".png"
            val target = File(dir, id)
            val temp = File(dir, id + ".tmp")
            temp.outputStream().use { stream ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)) return@withContext null
            }
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
            id
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun load(id: String): PageImage? = withContext(Dispatchers.IO) {
        if (id.isBlank()) return@withContext null
        try {
            val file = File(dir, id)
            if (!file.isFile) return@withContext null
            val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext null
            BitmapPageImage(bitmap)
        } catch (_: OutOfMemoryError) {
            null
        } catch (_: Exception) {
            null
        }
    }

    override fun delete(id: String?) {
        if (id.isNullOrBlank()) return
        runCatching { File(dir, id).delete() }
    }
}
