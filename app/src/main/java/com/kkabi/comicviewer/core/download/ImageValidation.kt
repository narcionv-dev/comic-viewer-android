package com.kkabi.comicviewer.core.download

/**
 * 응답이 진짜 이미지인지 확인한다.
 *
 * 만화 사이트는 실패해도 HTTP 200으로 답하는 경우가 많다. 차단·로그인·404 안내를
 * 이미지라고 보내면 그 HTML이 그대로 저장돼 뷰어에서 빈 칸이 된다. 그래서 세 겹으로 본다.
 *
 * 1. **최소 크기**: 128바이트 미만이면 오류 페이지로 본다.
 * 2. **HTML 흔적**: BOM·공백을 건너뛴 본문이 `<!doctype`, `<html`, `<head`, `<?xml` 등으로 시작하면 거절한다.
 * 3. **매직바이트**: JPEG(`FFD8FF`)·PNG(`89504E47`)·GIF(`GIF8`)·WEBP(`RIFF..WEBP`)·BMP·AVIF/HEIC(`ftyp`)·
 *    TIFF·ICO 중 하나여야 한다. 서버가 `image/…`라고 했는데 모르는 형식이면 받아 주되 형식은 [ImageMime.UNKNOWN]이다.
 *
 * 순수 함수라 네트워크·안드로이드 없이 단위 테스트한다.
 */
object ImageValidation {

    /** 이보다 작으면 이미지가 아니라 오류 페이지로 본다. */
    const val MIN_BYTES: Long = 128L

    /** 이미지 한 장의 상한(넘으면 받지 않는다 — 메모리·디스크 보호). */
    const val MAX_BYTES: Long = 64L * 1024 * 1024

    /** 본문 앞부분에서 HTML 흔적을 찾을 때 보는 바이트 수. */
    const val SNIFF_BYTES: Int = 512

    /** 검증 결과. */
    sealed interface Verdict {
        data class Accepted(val mime: ImageMime) : Verdict
        data class Rejected(val reason: DownloadFailureReason, val detail: String) : Verdict
    }

    /**
     * @param head 본문 앞부분([SNIFF_BYTES]까지)
     * @param totalSize 받은 전체 바이트 수(아직 다 읽기 전이면 지금까지의 크기)
     * @param contentType 서버가 알려 준 Content-Type
     * @param finished 본문을 끝까지 읽었는지(아니면 크기 판정은 미룬다)
     */
    fun inspect(
        head: ByteArray,
        totalSize: Long,
        contentType: String?,
        finished: Boolean = true,
        minBytes: Long = MIN_BYTES
    ): Verdict {
        if (finished && totalSize <= 0L) {
            return Verdict.Rejected(DownloadFailureReason.EMPTY_BODY, "응답 본문이 비어 있어요.")
        }
        if (finished && totalSize > MAX_BYTES) {
            return Verdict.Rejected(DownloadFailureReason.TOO_LARGE, "이미지가 너무 커요(${totalSize}B).")
        }
        val declared = contentType?.substringBefore(';')?.trim()?.lowercase()
        if (declared == "text/html" || declared == "application/xhtml+xml") {
            return Verdict.Rejected(DownloadFailureReason.HTML_PAGE, "서버가 HTML($declared)을 보냈어요.")
        }
        if (looksLikeHtml(head)) {
            return Verdict.Rejected(DownloadFailureReason.HTML_PAGE, "본문이 HTML로 시작해요.")
        }
        if (looksLikeSvg(head)) {
            return Verdict.Rejected(DownloadFailureReason.NOT_IMAGE, "SVG는 만화 이미지로 쓰지 않아요.")
        }
        if (finished && totalSize < minBytes.coerceAtLeast(0L)) {
            return Verdict.Rejected(
                DownloadFailureReason.TOO_SMALL,
                "이미지가 ${minBytes}B보다 작아요(${totalSize}B)."
            )
        }

        val magic = sniff(head)
        if (magic != ImageMime.UNKNOWN) return Verdict.Accepted(magic)

        val declaredMime = ImageMime.fromContentType(contentType)
        if (declaredMime != null) return Verdict.Accepted(declaredMime)
        // 서버가 image/…라고 했으면 새 형식(jxl 등)일 수 있으니 받아 두고 확장자는 서버 값에 맡긴다.
        if (declared != null && declared.startsWith("image/")) return Verdict.Accepted(ImageMime.UNKNOWN)

        return Verdict.Rejected(
            DownloadFailureReason.NOT_IMAGE,
            "이미지 형식을 알 수 없어요(앞 바이트 ${head.take(4).joinToString(" ") { "%02x".format(it) }})."
        )
    }

    /** 본문 앞부분의 매직바이트로 형식을 알아낸다. 모르면 [ImageMime.UNKNOWN]. */
    fun sniff(head: ByteArray): ImageMime {
        if (head.size >= 3 && u(head[0]) == 0xFF && u(head[1]) == 0xD8 && u(head[2]) == 0xFF) {
            return ImageMime.JPEG
        }
        if (head.size >= 8 &&
            u(head[0]) == 0x89 && u(head[1]) == 0x50 && u(head[2]) == 0x4E && u(head[3]) == 0x47 &&
            u(head[4]) == 0x0D && u(head[5]) == 0x0A && u(head[6]) == 0x1A && u(head[7]) == 0x0A
        ) {
            return ImageMime.PNG
        }
        if (head.size >= 6 && ascii(head, 0, 4) == "GIF8") return ImageMime.GIF
        if (head.size >= 12 && ascii(head, 0, 4) == "RIFF" && ascii(head, 8, 4) == "WEBP") return ImageMime.WEBP
        if (head.size >= 2 && u(head[0]) == 0x42 && u(head[1]) == 0x4D) return ImageMime.BMP
        if (head.size >= 12 && ascii(head, 4, 4) == "ftyp") {
            val brand = ascii(head, 8, 4).lowercase()
            return when (brand) {
                "avif", "avis" -> ImageMime.AVIF
                "heic", "heix", "hevc", "mif1", "msf1" -> ImageMime.HEIC
                else -> ImageMime.UNKNOWN
            }
        }
        if (head.size >= 4) {
            val two = ascii(head, 0, 2)
            if (two == "II" && u(head[2]) == 0x2A && u(head[3]) == 0x00) return ImageMime.TIFF
            if (two == "MM" && u(head[2]) == 0x00 && u(head[3]) == 0x2A) return ImageMime.TIFF
        }
        if (head.size >= 4 && u(head[0]) == 0x00 && u(head[1]) == 0x00 && u(head[2]) == 0x01 && u(head[3]) == 0x00) {
            return ImageMime.ICO
        }
        return ImageMime.UNKNOWN
    }

    /** 앞부분이 HTML 문서처럼 시작하는지(BOM·공백·XML 선언 허용). */
    fun looksLikeHtml(head: ByteArray): Boolean {
        val text = asciiTrimmed(head, 64)
        if (text.isEmpty()) return false
        return text.startsWith("<!doctype") ||
            text.startsWith("<html") ||
            text.startsWith("<head") ||
            text.startsWith("<body") ||
            text.startsWith("<meta") ||
            text.startsWith("<?xml") ||
            text.startsWith("<title")
    }

    /** 앞부분이 SVG(XML)인지. 만화 이미지로는 받지 않는다. */
    fun looksLikeSvg(head: ByteArray): Boolean {
        val text = asciiTrimmed(head, 200)
        return text.startsWith("<svg") || (text.startsWith("<?xml") && text.contains("<svg"))
    }

    /** 본문(앞부분)에 차단 표식이 있는지. 있으면 브라우저 흐름이 필요하다. */
    fun findChallengeMarker(head: ByteArray, markers: List<String>): String? {
        if (markers.isEmpty()) return null
        val text = ascii(head, 0, minOf(head.size, SNIFF_BYTES)).lowercase()
        return markers.firstOrNull { marker -> marker.isNotBlank() && text.contains(marker.lowercase()) }
    }

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String {
        if (offset >= bytes.size) return ""
        val end = minOf(bytes.size, offset + length)
        return String(bytes, offset, end - offset, Charsets.ISO_8859_1)
    }

    /** BOM과 앞쪽 공백을 건너뛴 소문자 앞부분. */
    private fun asciiTrimmed(bytes: ByteArray, length: Int): String {
        var start = 0
        if (bytes.size >= 3 && u(bytes[0]) == 0xEF && u(bytes[1]) == 0xBB && u(bytes[2]) == 0xBF) start = 3
        while (start < bytes.size && bytes[start].toInt().toChar().isWhitespace()) start++
        if (start >= bytes.size) return ""
        val end = minOf(bytes.size, start + length)
        return String(bytes, start, end - start, Charsets.ISO_8859_1)
            .lowercase()
            .trimStart('\uFEFF')
    }

    private fun u(byte: Byte): Int = byte.toInt() and 0xFF
}
