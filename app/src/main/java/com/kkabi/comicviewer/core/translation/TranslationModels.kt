package com.kkabi.comicviewer.core.translation

import java.security.MessageDigest

/**
 * 일본어 만화 OCR·번역 파이프라인이 함께 쓰는 순수 Kotlin 모델.
 *
 * Android·Compose·ML Kit 타입을 쓰지 않아 JVM 단위 테스트에서 그대로 돈다.
 * 좌표는 모두 **원본 이미지의 픽셀 좌표계**(좌상단 원점)를 쓴다.
 */

/** 글자줄의 읽는 방향. */
enum class TextOrientation {
    HORIZONTAL,
    VERTICAL;

    companion object {
        fun parse(raw: String?): TextOrientation =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: HORIZONTAL
    }
}

/** 말풍선 안 대사·효과음(의성어)·설명 상자(캡션)·분류 미정. */
enum class OcrRegionType {
    DIALOGUE,
    SFX,
    CAPTION,
    UNKNOWN;

    companion object {
        fun parse(raw: String?): OcrRegionType =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: UNKNOWN
    }
}

/** 정수 픽셀 상자. [right]·[bottom]은 포함하지 않는다(너비 = right - left). */
data class IntBox(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
) {
    val width: Int get() = (right - left).coerceAtLeast(0)
    val height: Int get() = (bottom - top).coerceAtLeast(0)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val area: Long get() = width.toLong() * height.toLong()
    val isValid: Boolean get() = right > left && bottom > top

    fun union(other: IntBox): IntBox = IntBox(
        left = minOf(left, other.left),
        top = minOf(top, other.top),
        right = maxOf(right, other.right),
        bottom = maxOf(bottom, other.bottom)
    )

    fun expand(dx: Int, dy: Int = dx): IntBox =
        IntBox(left - dx, top - dy, right + dx, bottom + dy)

    fun clampTo(width: Int, height: Int): IntBox = IntBox(
        left = left.coerceIn(0, width),
        top = top.coerceIn(0, height),
        right = right.coerceIn(0, width),
        bottom = bottom.coerceIn(0, height)
    )

    fun translate(dx: Int, dy: Int): IntBox = IntBox(left + dx, top + dy, right + dx, bottom + dy)

    fun intersects(other: IntBox): Boolean =
        left < other.right && other.left < right && top < other.bottom && other.top < bottom

    /** 두 상자가 겹치는 넓이(픽셀²). */
    fun overlapArea(other: IntBox): Long {
        val w = (minOf(right, other.right) - maxOf(left, other.left)).coerceAtLeast(0)
        val h = (minOf(bottom, other.bottom) - maxOf(top, other.top)).coerceAtLeast(0)
        return w.toLong() * h.toLong()
    }

    /** 세로 간격(양수 = 떨어짐, 0 이하 = 겹침). */
    fun verticalGap(other: IntBox): Int = maxOf(top, other.top) - minOf(bottom, other.bottom)

    /** 가로 간격(양수 = 떨어짐, 0 이하 = 겹침). */
    fun horizontalGap(other: IntBox): Int = maxOf(left, other.left) - minOf(right, other.right)

    companion object {
        val EMPTY = IntBox(0, 0, 0, 0)
    }
}

/**
 * OCR이 읽어 낸 글자줄 하나(그룹화 전).
 *
 * @param id 이 페이지 안에서의 0부터 번호
 * @param boundingBox 원본 이미지 픽셀 좌표
 * @param confidence 0~1 (낮을수록 확실하지 않음)
 * @param blockId ML Kit 블록 번호(그룹화 힌트)
 * @param lineId 블록 안 줄 번호
 */
data class OcrRegion(
    val id: Int,
    val text: String,
    val boundingBox: IntBox,
    val confidence: Float = 0f,
    val orientation: TextOrientation = TextOrientation.HORIZONTAL,
    val blockId: Int = 0,
    val lineId: Int = 0,
    val type: OcrRegionType = OcrRegionType.UNKNOWN
)

/** 번역이 끝난 말풍선/글자 묶음 하나. */
data class TranslationRegion(
    val id: Int,
    val sourceText: String,
    val translatedText: String,
    val boundingBox: IntBox,
    val orientation: TextOrientation = TextOrientation.HORIZONTAL,
    val type: OcrRegionType = OcrRegionType.UNKNOWN
)

/** 번역 표시 방식. 기본값은 원본 위에 겹쳐 그리는 [OVERLAY]다. */
enum class TranslationMode {
    /** 원문 그대로(번역 표시 없음) */
    ORIGINAL,
    /** 원본 위에 번역글만 겹쳐 그림 — 기본값 */
    OVERLAY,
    /** 말풍선을 지우고 번역글을 합성한 별도 이미지(beta) */

    RENDERED;

    companion object {
        val DEFAULT = OVERLAY
        fun parse(raw: String?): TranslationMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/** 번역을 어디서 하는지. 기본은 기기 안(온디바이스)이다. */
enum class TranslationEngineType {
    ON_DEVICE,
    CLOUD;

    companion object {
        fun parse(raw: String?): TranslationEngineType =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: ON_DEVICE
    }
}

/**
 * 번역 캐시 키.
 *
 * 이미지 주소 해시 + 언어 쌍 + OCR/번역/후처리 버전으로 이뤄진다.
 * 버전이 하나라도 바뀌면 다른 키가 되어 예전 캐시는 자동으로 무효화된다.
 */
data class TranslationCacheKey(
    val imageHash: String,
    val sourceLanguage: String = SOURCE_LANGUAGE,
    val targetLanguage: String = TARGET_LANGUAGE,
    val ocrVersion: String = OCR_VERSION,
    val translationVersion: String = TRANSLATION_VERSION,
    val processingVersion: String = PROCESSING_VERSION
) {
    /** 키 전체를 고정 순서 문자열로. */
    fun canonical(): String = listOf(
        imageHash, sourceLanguage, targetLanguage, ocrVersion, translationVersion, processingVersion
    ).joinToString("|")

    /** 파일 이름 등에 쓰는 16진 해시. */
    fun cacheId(): String = sha256Hex(canonical())

    companion object {
        const val SOURCE_LANGUAGE = "ja"
        const val TARGET_LANGUAGE = "ko"
        const val OCR_VERSION = "mlkit-ja-16.0.1"
        const val TRANSLATION_VERSION = "mlkit-translate-17.0.3-v1"
        const val PROCESSING_VERSION = "manga-translation-pipeline-v1"

        fun of(
            imageHash: String,
            ocrVersion: String = OCR_VERSION,
            translationVersion: String = TRANSLATION_VERSION,
            processingVersion: String = PROCESSING_VERSION,
            sourceLanguage: String = SOURCE_LANGUAGE,
            targetLanguage: String = TARGET_LANGUAGE
        ): TranslationCacheKey = TranslationCacheKey(
            imageHash = imageHash,
            sourceLanguage = sourceLanguage,
            targetLanguage = targetLanguage,
            ocrVersion = ocrVersion,
            translationVersion = translationVersion,
            processingVersion = processingVersion
        )

        /** 이미지 주소(+Referer)에서 안정적인 해시를 만든다. */
        fun imageHash(url: String, referer: String = ""): String = sha256Hex("$url|$referer")
    }
}

/** UTF-8 문자열의 SHA-256 16진수(소문자). */
fun sha256Hex(text: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
    val out = StringBuilder(digest.size * 2)
    for (b in digest) {
        out.append(HEX[(b.toInt() shr 4) and 0xF])
        out.append(HEX[b.toInt() and 0xF])
    }
    return out.toString()
}

private const val HEX = "0123456789abcdef"
