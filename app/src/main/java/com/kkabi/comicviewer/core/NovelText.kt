package com.kkabi.comicviewer.core

/**
 * 저장된 소설 화들을 `.txt` 본문 하나로 이어 붙이는 규칙(순수 계산).
 *
 * [NovelStore.seriesText]와 공유 내보내기([com.kkabi.comicviewer.core.export.NovelShareExports])가
 * 같은 형식을 쓰도록 한곳에 모았다. 줄바꿈은 모두 `\r\n`이고 형식은 이렇다.
 *
 * ```text
 * 작품명
 *
 * --- 1화 제목 ---
 *
 * 첫 문단
 *
 * 둘째 문단
 *
 * --- 2화 제목 ---
 * ```
 *
 * [includeTitle]이 false면 맨 위의 작품명 줄을 뺀다(작품명을 파일 이름에 쓰는 경우).
 * 화가 없으면 빈 문자열이다.
 */
object NovelText {

    /** txt 줄바꿈. */
    const val CRLF = "\r\n"

    /** 제목이 비어 있는 화에 넣는 말. */
    const val UNTITLED_CHAPTER = "제목 없음"

    /** [chapters]를 회차 순서 그대로 이어 붙인 본문. */
    fun build(title: String, chapters: List<NovelChapter>, includeTitle: Boolean = true): String {
        if (chapters.isEmpty()) return ""
        val blocks = ArrayList<String>(chapters.size + 1)
        if (includeTitle) blocks.add(title)
        for (chapter in chapters) {
            val chapterTitle = chapter.title.trim().ifEmpty { UNTITLED_CHAPTER }
            val body = chapter.paragraphs.joinToString(CRLF + CRLF)
            blocks.add("--- $chapterTitle ---$CRLF$CRLF$body")
        }
        return blocks.joinToString(CRLF + CRLF) + CRLF
    }
}
