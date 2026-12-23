package com.kkabi.comicviewer.core.translation

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 기기 안 로컬 배경 복원(순수 Kotlin 픽셀 처리).
 *
 * 만화 말풍선처럼 **단색 배경(흰 말풍선 포함)** 인 영역만 지운다.
 * 각 글자 상자 바깥 테두리 픽셀을 샘플링해 한 색이 [uniformRatio] 이상이면
 * 그 색의 평균으로 상자를 채운다. 복잡한 그림·그라데이션 위 글자는 복원하지 않고
 * [InpaintResult.Unsupported]를 돌려줘 호출부가 Overlay로 가게 한다.
 *
 * 원본 픽셀 배열은 절대 고치지 않는다 — 복사본을 채워 새 [PageImage]로 돌려준다.
 */
class LocalInpaintingEngine(
    private val uniformRatio: Float = 0.85f,
    private val colorTolerance: Int = 28
) : InpaintingEngine {

    override val id: String = ID

    override suspend fun inpaint(image: PageImage, mask: TextMask, regions: List<OcrRegion>): InpaintResult =
        withContext(Dispatchers.Default) {
            if (mask.width != image.width || mask.height != image.height) {
                return@withContext InpaintResult.Failed("마스크와 이미지 크기가 맞지 않아요.")
            }
            val width = image.width
            val height = image.height
            val source = image.readPixels() ?: return@withContext InpaintResult.Failed("이미지 픽셀을 읽지 못했어요.")
            if (source.size != width * height) {
                return@withContext InpaintResult.Failed("이미지 픽셀 크기가 맞지 않아요.")
            }
            if (mask.rects.isEmpty()) return@withContext InpaintResult.Unsupported("지울 글자 영역이 없어요.")

            val output = source.copyOf()
            for (rect in mask.rects) {
                val ring = sampleRing(source, width, height, rect, mask)
                if (ring.size < MIN_RING_SAMPLES) {
                    return@withContext InpaintResult.Unsupported("배경색을 읽을 수 없어요.")
                }
                val dominant = dominantBucket(ring) ?: return@withContext InpaintResult.Unsupported("복잡한 배경이에요.")
                val ratio = dominant.count.toFloat() / ring.size
                if (ratio < uniformRatio) {
                    return@withContext InpaintResult.Unsupported("복잡한 배경이에요.")
                }
                val fill = averageColor(ring.filter { bucketKey(it) == dominant.bucket })
                fillRect(output, width, height, rect, fill)
            }
            val copied = image.copyWithPixels(output)
                ?: return@withContext InpaintResult.Failed("복원한 이미지를 만들지 못했어요.")
            InpaintResult.Restored(copied)
        }

    private data class Bucket(val bucket: Int, val count: Int)

    /** 상자 바깥 2픽셀 테두리의 픽셀을 모은다(마스크 안 픽셀·이미지 밖은 뺀다). */
    private fun sampleRing(
        pixels: IntArray,
        width: Int,
        height: Int,
        rect: IntBox,
        mask: TextMask
    ): List<Int> {
        val out = ArrayList<Int>()
        for (distance in intArrayOf(2, 1)) {
            out.clear()
            val topY = rect.top - distance
            val bottomY = rect.bottom - 1 + distance
            val leftX = rect.left - distance
            val rightX = rect.right - 1 + distance
            for (x in rect.left until rect.right) {
                addSample(out, pixels, width, height, mask, x, topY)
                addSample(out, pixels, width, height, mask, x, bottomY)
            }
            for (y in rect.top until rect.bottom) {
                addSample(out, pixels, width, height, mask, leftX, y)
                addSample(out, pixels, width, height, mask, rightX, y)
            }
            if (out.size >= MIN_RING_SAMPLES) return out.toList()
        }
        return out.toList()
    }

    private fun addSample(
        out: MutableList<Int>,
        pixels: IntArray,
        width: Int,
        height: Int,
        mask: TextMask,
        x: Int,
        y: Int
    ) {
        if (x < 0 || y < 0 || x >= width || y >= height) return
        if (mask.isMasked(x, y)) return
        out.add(pixels[y * width + x])
    }

    private fun bucketKey(color: Int): Int {
        val r = (color shr 16) and 0xFF
        val g = (color shr 8) and 0xFF
        val b = color and 0xFF
        return ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
    }

    private fun dominantBucket(ring: List<Int>): Bucket? {
        if (ring.isEmpty()) return null
        val counts = HashMap<Int, Int>()
        var bestBucket = -1
        var bestCount = 0
        for (color in ring) {
            val key = bucketKey(color)
            val next = (counts[key] ?: 0) + 1
            counts[key] = next
            if (next > bestCount) {
                bestCount = next
                bestBucket = key
            }
        }
        if (bestBucket < 0) return null
        return Bucket(bestBucket, bestCount)
    }

    /** 같은 색 묶음의 평균색(알파 포함). */
    private fun averageColor(colors: List<Int>): Int {
        if (colors.isEmpty()) return 0xFFFFFFFF.toInt()
        var a = 0L
        var r = 0L
        var g = 0L
        var b = 0L
        for (color in colors) {
            a += (color ushr 24) and 0xFF
            r += (color shr 16) and 0xFF
            g += (color shr 8) and 0xFF
            b += color and 0xFF
        }
        val n = colors.size.toLong()
        val av = (a / n).toInt().coerceIn(0, 255)
        val rv = (r / n).toInt().coerceIn(0, 255)
        val gv = (g / n).toInt().coerceIn(0, 255)
        val bv = (b / n).toInt().coerceIn(0, 255)
        return (av shl 24) or (rv shl 16) or (gv shl 8) or bv
    }

    private fun fillRect(pixels: IntArray, width: Int, height: Int, rect: IntBox, color: Int) {
        val left = rect.left.coerceIn(0, width)
        val right = rect.right.coerceIn(0, width)
        val top = rect.top.coerceIn(0, height)
        val bottom = rect.bottom.coerceIn(0, height)
        for (y in top until bottom) {
            val row = y * width
            for (x in left until right) {
                val original = pixels[row + x]
                // 원래 투명한 부분은 투명하게 남긴다.
                pixels[row + x] = if ((original ushr 24) == 0) original else color
            }
        }
    }

    companion object {
        const val ID = "local-solid-v1"
        private const val MIN_RING_SAMPLES = 8
    }
}
