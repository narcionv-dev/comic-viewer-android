package com.kkabi.comicviewer.core.download

import java.io.File

/**
 * 저장 파일 이름 규칙.
 *
 * 기본 구조는 `{title}/{episode}/{page}` 이다.
 *
 * ```
 * 작품명/
 *   001화/
 *     001.jpg
 *     002.jpg
 * ```
 *
 * - 파일 시스템에서 문제가 되는 문자(`\ / : * ? " < > |` · 제어 문자)를 `_`로 바꾼다.
 * - 앞뒤 공백·점을 지우고, Windows 예약 이름(CON·NUL 등)에는 `_`를 붙인다.
 * - 페이지 이름은 0부터 센 [pageIndex]를 1부터 세는 `001` 꼴로 만든다(다운로드 완료 순서와
 *   관계없이 저장 결과 순서를 보장한다).
 * - 확장자는 주소에서 뽑되 이미지 확장자가 아니면 [fallbackExtension]을 쓴다.
 *
 * 순수 함수라 네트워크·안드로이드 없이 단위 테스트한다.
 */
class FileNameResolver(
    /** 한 칸(제목·회차)의 최대 글자 수. */
    private val maxSegmentLength: Int = 80,
    /** 페이지 번호 자리 수(`001`). */
    private val pageDigits: Int = 3,
    private val fallbackExtension: String = "jpg"
) {

    /** 문자열 하나를 안전한 폴더·파일 이름 한 칸으로 바꾼다. 비면 [fallback]을 쓴다. */
    fun sanitizeSegment(raw: String, fallback: String = "untitled"): String {
        val cleaned = buildString(raw.length) {
            for (ch in raw) {
                when {
                    ch.isWhitespace() -> append(' ')
                    ch.isISOControl() -> append(' ')
                    ch in FORBIDDEN_CHARS -> append('_')
                    else -> append(ch)
                }
            }
        }
        var value = cleaned.replace(SQUEEZE_SPACES, " ").trim(' ', '.')
        if (value.length > maxSegmentLength) value = value.substring(0, maxSegmentLength).trim(' ', '.')
        if (value.isEmpty()) value = fallback
        if (value.substringBefore('.').uppercase() in RESERVED_NAMES) value = "_$value"
        return value
    }

    /** 회차 폴더 이름. 제목이 있으면 제목을, 없으면 `001화`처럼 번호를 쓴다. */
    fun episodeSegment(indexZeroBased: Int, title: String? = null): String {
        val trimmed = title?.trim().orEmpty()
        if (trimmed.isNotEmpty()) return sanitizeSegment(trimmed, episodeNumberName(indexZeroBased))
        return episodeNumberName(indexZeroBased)
    }

    /** `001화` 꼴의 회차 이름(0부터 센 인덱스). */
    fun episodeNumberName(indexZeroBased: Int): String =
        "%0${pageDigits.coerceAtLeast(1)}d화".format(indexZeroBased.coerceAtLeast(0) + 1)

    /** 페이지 파일 이름(`001.jpg`). [pageIndex]는 0부터다. */
    fun pageFileName(pageIndex: Int, extension: String = fallbackExtension): String {
        val ext = normalizeExtension(extension)
        val number = "%0${pageDigits.coerceAtLeast(1)}d".format(pageIndex.coerceAtLeast(0) + 1)
        return "$number.$ext"
    }

    /** `{title}/{episode}/{page}` 상대 경로(`/` 구분). */
    fun resolveRelative(
        title: String,
        episode: String,
        pageIndex: Int,
        extension: String = fallbackExtension
    ): String {
        val safeTitle = sanitizeSegment(title, "untitled")
        val safeEpisode = sanitizeSegment(episode, episodeNumberName(0))
        return "$safeTitle/$safeEpisode/${pageFileName(pageIndex, extension)}"
    }

    /** [root] 아래 최종 저장 파일. */
    fun resolve(
        root: File,
        title: String,
        episode: String,
        pageIndex: Int,
        extension: String = fallbackExtension
    ): File = File(root, resolveRelative(title, episode, pageIndex, extension))

    /** 주소에서 이미지 확장자를 뽑는다. 모르면 [fallbackExtension]. */
    fun extensionFor(url: String, fallback: String = fallbackExtension): String {
        val path = url.substringBefore('?').substringBefore('#')
        val raw = path.substringAfterLast('/', "").substringAfterLast('.', "").lowercase()
        return normalizeExtension(if (raw.isEmpty()) fallback else raw)
    }

    /** 확장자만 남기고 정리한다(jpeg→jpg, 허용 목록 밖이면 fallback). */
    fun normalizeExtension(raw: String): String {
        val ext = raw.trim().trimStart('.').lowercase()
        val mapped = if (ext == "jpeg" || ext == "jpe") "jpg" else ext
        return if (mapped in IMAGE_EXTENSIONS) mapped else fallbackExtension
    }

    /** [dir] 아래 최종 이미지 파일(임시 `.download` 제외)을 이름 순서로 돌려준다. */
    fun finalImageFiles(dir: File): List<File> = dir.listFiles().orEmpty()
        .filter { it.isFile && !TempFileManager.isTempFile(it) && normalizeExtension(it.extension) == it.extension.lowercase() }
        .sortedBy { it.name }

    companion object {
        private val FORBIDDEN_CHARS = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')
        private val SQUEEZE_SPACES = Regex(" +")
        private val IMAGE_EXTENSIONS = setOf(
            "jpg", "png", "webp", "gif", "bmp", "avif", "heic", "heif", "tiff", "tif", "ico"
        )
        private val RESERVED_NAMES = setOf(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
        )
    }
}
