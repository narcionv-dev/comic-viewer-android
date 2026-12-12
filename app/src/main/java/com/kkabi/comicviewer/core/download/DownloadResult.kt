package com.kkabi.comicviewer.core.download

import java.io.File

/**
 * 이미지 한 장을 받은 결과.
 *
 * 실패를 하나의 예외로 뭉개지 않고 **다시 해 볼 수 있는 실패**([RetryableError])와
 * **다시 해도 안 되는 실패**([PermanentError]), **사람이 브라우저를 열어야 하는 상태**([NeedsBrowser]),
 * **취소**([Cancelled])로 나눈다. 부르는 쪽은 이 구분만 보고 재시도·안내·중단을 정한다.
 *
 * 캡차·Cloudflare 차단을 자동으로 풀지 않는다. 그런 상태는 [NeedsBrowser]로 돌려주고,
 * 화면(까바)이 「브라우저로 열기」를 띄워 사람이 통과하게 한다.
 */
sealed interface DownloadResult {

    /** 이 요청의 추적 번호. 로그에서 같은 요청을 찾는 데 쓴다. */
    val traceId: String

    /** 다 받았다. */
    data class Success(
        override val traceId: String,
        /** 저장한 바이트 수. */
        val size: Long,
        /** 매직바이트로 확인한 형식. */
        val mime: ImageMime,
        /** 파일로 저장했으면 그 파일, 메모리로 받았으면 null. */
        val file: File?,
        /** 메모리로 받았으면 바이트 배열, 파일로 저장했으면 null. */
        val bytes: ByteArray?,
        /** 몇 번째 시도에서 성공했는지(1부터). */
        val attempts: Int,
        /** 서버가 알려 준 Content-Type(없으면 null). */
        val contentType: String?
    ) : DownloadResult {
        /** 받은 바이트. 파일로 저장했으면 파일을 읽어 돌려준다. */
        fun readBytes(): ByteArray? = bytes ?: runCatching { file?.readBytes() }.getOrNull()
    }

    /** 지금은 실패했지만 잠시 뒤 다시 하면 될 수 있다(시간 초과·연결 끊김·429·일부 5xx). */
    data class RetryableError(
        override val traceId: String,
        val reason: DownloadFailureReason,
        /** 로그·디버깅용 설명. 사용자에게는 [DownloadMessages]의 문장을 보여 준다. */
        val detail: String,
        val statusCode: Int? = null,
        /** 429의 `Retry-After`에서 읽은 대기 시간(밀리초). 없으면 null(지수 백오프를 쓴다). */
        val retryAfterMillis: Long? = null,
        val attempts: Int = 1
    ) : DownloadResult

    /** 다시 해도 결과가 같다(400·404·잘못된 주소·HTML 오류 페이지·이미지 아님·너무 작음). */
    data class PermanentError(
        override val traceId: String,
        val reason: DownloadFailureReason,
        val detail: String,
        val statusCode: Int? = null,
        val attempts: Int = 1
    ) : DownloadResult

    /**
     * 사람이 브라우저에서 한 번 통과해야 받을 수 있다(Cloudflare·성인 확인·캡차).
     *
     * @param reason 짧은 이유(`"cloudflare"`, `"captcha"` 등). 로그·안내에 쓴다.
     * @param host 막은 호스트.
     * @param originalUrl 요청했던 이미지 주소(브라우저로 열어 볼 주소).
     * @param retryToken 브라우저 통과 뒤 다시 요청할 때 넘겨 줄 불투명 토큰(로그 상관용).
     */
    data class NeedsBrowser(
        override val traceId: String,
        val reason: String,
        val host: String,
        val originalUrl: String,
        val retryToken: String,
        val statusCode: Int? = null
    ) : DownloadResult

    /** 부른 쪽이 취소했다. */
    data class Cancelled(override val traceId: String) : DownloadResult
}

/** 실패 이유. 사용자 문장은 [DownloadMessages]가 만든다. */
enum class DownloadFailureReason {
    /** 주소가 비었거나 해석할 수 없다. */
    INVALID_URL,

    /** 400·기타 4xx. */
    BAD_REQUEST,

    /** 401·403 — 사이트가 요청을 막았다. */
    FORBIDDEN,

    /** 404·410 — 이미지가 없다. */
    NOT_FOUND,

    /** 429 — 너무 자주 요청했다. */
    RATE_LIMITED,

    /** 5xx — 서버 쪽 일시 오류. */
    SERVER_ERROR,

    /** 연결·읽기 시간 초과. */
    TIMEOUT,

    /** 연결이 끊겼다(리셋·DNS·TLS). */
    CONNECTION,

    /** 그 밖의 입출력 오류. */
    IO,

    /** 본문이 비었다. */
    EMPTY_BODY,

    /** HTML 오류·차단 페이지를 이미지로 보냈다. */
    HTML_PAGE,

    /** 이미지 형식이 아니다(매직바이트 불일치). */
    NOT_IMAGE,

    /** 128바이트 미만이라 오류 페이지로 본다. */
    TOO_SMALL,

    /** 이미지 한 장 상한(64MiB)을 넘었다. */
    TOO_LARGE,

    /** 브라우저 흐름이 필요하다. */
    NEEDS_BROWSER,

    /** 분류하지 못한 오류. */
    UNKNOWN
}

/** 받은 파일의 이미지 형식(매직바이트로 확인). */
enum class ImageMime(
    /** 저장할 때 쓸 확장자. */
    val extension: String,
    /** 표준 Content-Type. */
    val contentType: String
) {
    JPEG("jpg", "image/jpeg"),
    PNG("png", "image/png"),
    GIF("gif", "image/gif"),
    WEBP("webp", "image/webp"),
    BMP("bmp", "image/bmp"),
    AVIF("avif", "image/avif"),
    HEIC("heic", "image/heic"),
    TIFF("tiff", "image/tiff"),
    ICO("ico", "image/x-icon"),

    /** 매직바이트로 알 수 없지만 서버가 이미지라고 한 경우(새 형식 대비). */
    UNKNOWN("jpg", "application/octet-stream");

    companion object {
        /** 확장자로 형식을 고른다. 모르면 null. */
        fun fromExtension(extension: String): ImageMime? = when (extension.lowercase()) {
            "jpg", "jpeg", "jpe", "jfif" -> JPEG
            "png" -> PNG
            "gif" -> GIF
            "webp" -> WEBP
            "bmp" -> BMP
            "avif" -> AVIF
            "heic", "heif" -> HEIC
            "tif", "tiff" -> TIFF
            "ico" -> ICO
            else -> null
        }

        /** Content-Type에서 형식을 고른다. 모르면 null. */
        fun fromContentType(contentType: String?): ImageMime? {
            val value = contentType?.substringBefore(';')?.trim()?.lowercase() ?: return null
            return values().firstOrNull { it.contentType == value && it != UNKNOWN }
        }
    }
}
