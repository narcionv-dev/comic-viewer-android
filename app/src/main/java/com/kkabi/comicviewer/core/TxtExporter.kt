package com.kkabi.comicviewer.core

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

/** `.txt` 파일을 쓰지 못했을 때 던진다. message는 사용자에게 그대로 보여 줄 수 있는 문장이다. */
class TxtExportException(message: String) : Exception(message)

/**
 * 소설 본문을 `.txt` 파일로 내보낸다.
 *
 * 저장 위치는 ui가 SAF(`ActivityResultContracts.CreateDocument`)로 고르고, 그 결과로 받은
 * [Uri]를 [write]에 넘긴다(이 클래스는 위치를 고르지 않는다).
 *
 * 파일 형식은 UTF-8(BOM 없음), 줄바꿈은 `\r\n`으로 통일한다(윈도우 메모장에서도 줄이 맞게).
 * 본문은 [NovelStore.seriesText]가 만든 문자열을 그대로 넣으면 된다.
 *
 * ```kotlin
 * val name = TxtExporter.suggestFileName(series.title, series.chapterCount)  // "원피스 (12화).txt"
 * // CreateDocument(MIME_TYPE) 결과 uri를 받은 뒤
 * TxtExporter.write(context, uri, text)
 * ```
 */
object TxtExporter {

    /** `CreateDocument`에 넘길 MIME 형식. */
    const val MIME_TYPE = "text/plain"

    /** 파일 이름에 쓸 수 없는 글자(윈도우·안드로이드 공통). */
    private val FORBIDDEN = Regex("""[\\/:*?"<>|\u0000-\u001F\u007F]""")

    /** 파일 이름에서 작품명 부분의 최대 글자 수(한글 3바이트 기준으로도 이름 길이 제한 안쪽). */
    private const val MAX_TITLE_CHARS = 60

    /** 작품명을 찾지 못했을 때의 기본 이름. */
    private const val FALLBACK_NAME = "웹소설"

    /**
     * 저장 대화상자에 미리 넣을 파일 이름을 만든다: `"작품명 (N화).txt"`.
     *
     * 파일 이름에 쓸 수 없는 글자(`\ / : * ? " < > |`)는 `_`로 바꾸고, 작품명이 비었으면 "웹소설"을 쓴다.
     * [chapterCount]가 1보다 작으면 괄호 없이 `"작품명.txt"`가 된다.
     */
    fun suggestFileName(seriesTitle: String?, chapterCount: Int): String {
        val title = sanitizeFileName(seriesTitle.orEmpty()).ifBlank { FALLBACK_NAME }
        return if (chapterCount > 0) "$title (${chapterCount}화).txt" else "$title.txt"
    }

    /**
     * [text]를 [uri]에 UTF-8(BOM 없음)·`\r\n`으로 쓴다.
     *
     * 디스크 작업이므로 IO에서 돌고, 실패하면 [TxtExportException]을 던진다.
     */
    suspend fun write(context: Context, uri: Uri, text: String) = withContext(Dispatchers.IO) {
        val bytes = prepareBytes(text)
        try {
            val stream = context.contentResolver.openOutputStream(uri)
                ?: throw TxtExportException("저장할 파일을 열지 못했어요. 저장 위치를 다시 골라 주세요.")
            stream.use { output ->
                output.write(bytes)
                output.flush()
            }
        } catch (error: TxtExportException) {
            throw error
        } catch (error: IOException) {
            throw TxtExportException("파일을 저장하지 못했어요: ${error.message ?: "알 수 없는 오류"}")
        } catch (error: SecurityException) {
            throw TxtExportException("저장 위치에 쓸 권한이 없어요. 다른 위치를 골라 주세요.")
        }
    }

    /** 파일에 쓸 바이트. 줄바꿈을 `\r\n`으로 맞추고 BOM은 넣지 않는다. */
    internal fun prepareBytes(text: String): ByteArray =
        normalizeNewlines(text).toByteArray(Charsets.UTF_8)

    /** `\n`·`\r` 섞인 줄바꿈을 모두 `\r\n`으로 맞춘다. */
    internal fun normalizeNewlines(text: String): String {
        val builder = StringBuilder(text.length + 16)
        var index = 0
        while (index < text.length) {
            when (val c = text[index]) {
                '\r' -> {
                    builder.append("\r\n")
                    index += if (index + 1 < text.length && text[index + 1] == '\n') 2 else 1
                }
                '\n' -> {
                    builder.append("\r\n")
                    index++
                }
                else -> {
                    builder.append(c)
                    index++
                }
            }
        }
        return builder.toString()
    }

    /** 파일 이름 한 조각으로 쓸 수 있게 바꾼다(금지 문자 치환, 앞뒤 점·공백 제거, 길이 제한). */
    internal fun sanitizeFileName(raw: String): String {
        val replaced = FORBIDDEN.replace(raw.replace(Regex("""\s+"""), " "), "_")
        val trimmed = replaced.trim().trim('.', ' ')
        return trimmed.take(MAX_TITLE_CHARS).trim().trim('.', ' ')
    }
}
