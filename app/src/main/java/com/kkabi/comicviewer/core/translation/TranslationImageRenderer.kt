package com.kkabi.comicviewer.core.translation

/** 합성 렌더링 요청. [baseImage]는 원본 또는 배경을 복원한 새 이미지다(원본은 건드리지 않는다). */
data class RenderRequest(
    val baseImage: PageImage,
    val regions: List<TranslationRegion>,
    val settings: TranslationSettings
)

sealed interface RenderResult {
    data class Rendered(val image: PageImage) : RenderResult
    data class Failed(val message: String) : RenderResult
}

/** 번역 글자를 그린 새 이미지를 만드는 렌더러. 실패·OOM이면 호출부가 Overlay로 간다. */
interface TranslationImageRenderer {
    suspend fun render(request: RenderRequest): RenderResult
}

/** 합성한 번역 이미지를 디스크에 저장·복원하는 곳(캐시). */
interface RenderedImageStore {
    suspend fun save(key: TranslationCacheKey, image: PageImage): String?
    suspend fun load(id: String): PageImage?
    fun delete(id: String?)
}

/**
 * 번역 글자 줄바꿈·글자 크기 맞춤 순수 계산.
 * Android 렌더러는 `Paint.measureText`를, Compose Overlay는 `TextMeasurer`를 재는 함수로 넘긴다.
 */
object TranslationTextLayout {

    fun normalize(text: String): String =
        text.replace("\r\n", "\n").replace('\r', '\n').trim()

    /**
     * [maxWidthPx] 안에 들어오도록 [measureWidth]를 재 가며 줄을 나눈다.
     * - 명시적 줄바꿈은 그대로 두고,
     * - 띄어쓰기는 그 자리에서 끊을 수 있으며,
     * - 한글·일본어·한자처럼 띄어쓰기가 없는 글은 글자 단위로 끊는다.
     */
    fun wrap(text: String, maxWidthPx: Float, measureWidth: (String) -> Float): List<String> {
        val normalized = normalize(text)
        if (normalized.isEmpty()) return emptyList()
        if (maxWidthPx <= 0f) return normalized.split('\n')
        val out = ArrayList<String>()
        for (paragraph in normalized.split('\n')) {
            if (paragraph.isEmpty()) {
                out.add("")
                continue
            }
            wrapParagraph(paragraph, maxWidthPx, measureWidth, out)
        }
        return out
    }

    private fun wrapParagraph(
        paragraph: String,
        maxWidthPx: Float,
        measureWidth: (String) -> Float,
        out: MutableList<String>
    ) {
        var start = 0
        var lastSpace = -1
        var i = 0
        while (i < paragraph.length) {
            if (paragraph[i] == ' ') lastSpace = i
            val candidate = paragraph.substring(start, i + 1)
            if (measureWidth(candidate) <= maxWidthPx) {
                i++
                continue
            }
            // 넘쳤다: 띄어쓰기 위치가 있으면 거기서, 아니면 방금 글자 앞에서 끊는다.
            val breakAt = if (lastSpace >= start) lastSpace else (i).coerceAtLeast(start + 1)
            val line = paragraph.substring(start, breakAt).trimEnd()
            if (line.isNotEmpty()) out.add(line)
            start = if (lastSpace >= start) breakAt + 1 else breakAt
            lastSpace = -1
            i = start
        }
        if (start < paragraph.length) {
            val tail = paragraph.substring(start).trim()
            if (tail.isNotEmpty()) out.add(tail)
        }
    }

    /**
     * [measureHeight](text, fontPx)가 [maxHeightPx] 안에 들어오는 가장 큰 글자 크기를
     * [basePx]에서 [minPx]까지 줄여 찾는다. [minPx]에서도 넘치면 [minPx].
     */
    fun fitFontSize(
        text: String,
        basePx: Float,
        minPx: Float,
        maxHeightPx: Float,
        measureHeight: (String, Float) -> Float
    ): Float {
        if (basePx <= minPx) return minPx
        if (maxHeightPx <= 0f) return minPx
        var candidate = basePx
        val step = maxOf(0.5f, basePx * 0.06f)
        while (candidate > minPx) {
            if (measureHeight(text, candidate) <= maxHeightPx) return candidate
            candidate -= step
        }
        return minPx
    }
}
