package com.kkabi.comicviewer.ui.novel

/**
 * `.txt` 내보내기 한 번의 결과물(파일 이름 + 본문).
 *
 * SAF(`ActivityResultContracts.CreateDocument("text/plain")`)는 **먼저 파일 이름을 정해 런처를 띄우고**,
 * 사용자가 고른 `uri`가 돌아온 뒤에 써야 한다. 그래서 그 사이에 들고 있을 계획을 값으로 만든다.
 * 이름 다듬기·글자 수 세기는 안드로이드 없이 유닛 테스트로 고정한다([NovelExportTest]).
 *
 * core의 `TxtExporter`가 연결되면 파일 이름은 `suggestFileName`이 만들고, 이 값은 그 이름을 한 번 더
 * 다듬어(SAF가 싫어하는 문자 제거) 쓰는 자리에 남는다.
 */
data class NovelExportPlan(
    val fileName: String,
    val text: String,
    val chapterCount: Int
) {
    /** 본문이 비어 있으면 내보낼 것이 없다(빈 파일을 만들지 않는다). */
    val isEmpty: Boolean get() = text.isBlank()

    /** 글자 수(끝의 빈 줄은 세지 않는다). */
    val charCount: Int get() = text.trimEnd().length
}

/**
 * `.txt` 쓰기 한 번의 결과.
 *
 * 실패했을 때 core(`TxtExporter`)가 던진 `TxtExportException.message`는 사용자에게 그대로 보여 줄 수 있는
 * 문장이다. 그래서 `Boolean`으로 줄이지 않고 그 문장을 [Failed.message]에 담아 화면에 전달한다.
 */
sealed interface NovelExportResult {

    /** 파일에 다 썼다. */
    data object Done : NovelExportResult

    /** 쓰지 못했다. [message]가 비었으면 화면이 기본 문구를 쓴다. */
    data class Failed(val message: String?) : NovelExportResult
}

/**
 * 내보내기 실패를 화면에 보여 줄 문장으로 바꾼다.
 *
 * core가 준 문장을 다듬지 않고 그대로 쓰고, 비었을 때만 [fallback](기본 문구)을 쓴다.
 */
fun novelExportErrorText(message: String?, fallback: String): String =
    message?.trim()?.takeIf { it.isNotEmpty() } ?: fallback

object NovelExport {

    const val EXTENSION = ".txt"

    /** 파일 이름 최대 길이(확장자 포함). SAF·파일 시스템이 긴 이름을 싫어한다. */
    const val MAX_NAME_LENGTH = 80

    private val ILLEGAL = charArrayOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    /** 파일 이름에 쓸 수 없는 문자·제어문자를 지우고 공백을 하나로 줄인다. */
    fun sanitize(raw: String): String {
        val builder = StringBuilder(raw.length)
        for (ch in raw) {
            when {
                ch in ILLEGAL -> builder.append(' ')
                ch.code < 0x20 || ch.code == 0x7F -> builder.append(' ')
                else -> builder.append(ch)
            }
        }
        return builder.toString()
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .trim()
    }

    /**
     * 내보낼 기본 파일 이름. 작품명이 없으면 [fallback](주소·앱 이름 등)을 쓰고,
     * 저장한 화 수를 붙여 `작품명 12화.txt`로 만든다.
     */
    fun fileName(seriesTitle: String?, chapterCount: Int, fallback: String): String {
        val base = sanitize(seriesTitle.orEmpty()).ifBlank { sanitize(fallback).ifBlank { "novel" } }
        val suffix = if (chapterCount > 0) " ${chapterCount}화" else ""
        val room = (MAX_NAME_LENGTH - EXTENSION.length).coerceAtLeast(1)
        val stem = sanitize((base + suffix)).take(room).trim().ifBlank { "novel" }
        return stem + EXTENSION
    }

    /** 이름과 본문으로 계획을 만든다(이름은 한 번 더 다듬는다). */
    fun plan(fileName: String, text: String, chapterCount: Int): NovelExportPlan {
        val safe = sanitize(fileName.removeSuffix(EXTENSION)).take(MAX_NAME_LENGTH - EXTENSION.length)
        return NovelExportPlan(
            fileName = (safe.ifBlank { "novel" }) + EXTENSION,
            text = text,
            chapterCount = chapterCount.coerceAtLeast(0)
        )
    }

    /** "1,240"처럼 세 자리마다 쉼표를 넣는다(목록·스낵바의 글자 수). */
    fun charCountText(count: Int): String {
        val digits = count.coerceAtLeast(0).toString()
        val builder = StringBuilder()
        for ((index, ch) in digits.withIndex()) {
            if (index > 0 && (digits.length - index) % 3 == 0) builder.append(',')
            builder.append(ch)
        }
        return builder.toString()
    }
}
