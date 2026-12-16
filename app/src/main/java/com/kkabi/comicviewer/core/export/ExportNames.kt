package com.kkabi.comicviewer.core.export

import com.kkabi.comicviewer.core.TxtExporter

/**
 * 공유 파일(ZIP·TXT·EPUB)과 ZIP 안쪽 이름을 만드는 규칙.
 *
 * 안드로이드 API를 쓰지 않는 순수 계산이라 단위 테스트로 고정해 둔다([ExportNamesTest]).
 * 파일 이름 다듬기는 `.txt` 내보내기와 같은 규칙([TxtExporter.sanitizeFileName])을 그대로 써서,
 * 두 내보내기가 같은 작품에 같은 이름을 만든다(금지 문자 `\ / : * ? " < > |` → `_`).
 *
 * ZIP 안쪽 이름은 **번호를 앞에 붙여** 정렬이 글자 순서대로 맞게 한다.
 * 안드로이드 압축 해제 앱·알집·Quick Share로 보낸 상대 기기 모두 이름 순으로 보여 주기 때문이다.
 *
 * ```kotlin
 * ExportNames.fileName("원피스", 12, ".zip")           // "원피스 (12화).zip"
 * ExportNames.chapterFolderName(1, "원피스 12화", 3)     // "001_원피스 12화"
 * ExportNames.imageEntryName(1, 3, "jpg")              // "001.jpg"
 * ```
 */
object ExportNames {

    /** 파일 이름에서 작품명 부분의 최대 글자 수(확장자·꼬리표를 붙여도 이름 길이 제한 안쪽). */
    const val MAX_STEM_CHARS = 60

    /** ZIP 안쪽 회차 폴더 이름에서 회차 제목 부분의 최대 글자 수(경로 길이 제한 안쪽). */
    const val MAX_ENTRY_TITLE_CHARS = 50

    /** 작품명이 비었을 때 쓰는 기본 이름. */
    const val FALLBACK_STEM = "내보내기"

    /** 회차 제목이 비었을 때 폴더 이름에 쓰는 말. */
    const val FALLBACK_CHAPTER = "회차"

    /** 파일 이름에 쓸 수 없는 글자를 지우고 공백을 하나로 줄인다. 비면 빈 문자열. */
    fun sanitize(raw: String?): String = TxtExporter.sanitizeFileName(raw.orEmpty())

    /** `"작품명 (12화)"` 꼴의 이름 몸통. [chapterCount]가 0 이하면 괄호를 붙이지 않는다. */
    fun fileStem(title: String?, chapterCount: Int): String {
        val base = sanitize(title).ifBlank { FALLBACK_STEM }
        if (chapterCount <= 0) return base
        val suffix = " (${chapterCount}화)"
        val room = (MAX_STEM_CHARS - suffix.length).coerceAtLeast(1)
        return base.take(room).trim().trim('.', ' ').ifBlank { FALLBACK_STEM } + suffix
    }

    /**
     * 저장·공유 대화상자에 넣을 파일 이름(`"작품명 (12화).zip"`).
     * [extension]은 점으로 시작해도 되고 아니어도 된다.
     */
    fun fileName(title: String?, chapterCount: Int, extension: String): String {
        val ext = extension.trim().trimStart('.')
        val stem = fileStem(title, chapterCount)
        return if (ext.isEmpty()) stem else "$stem.$ext"
    }

    /** 1부터 세는 번호를 폭에 맞춰 채운다. `1, 3` → `"001"`. */
    fun padded(index: Int, width: Int = 3): String {
        val safeIndex = index.coerceAtLeast(0)
        val safeWidth = width.coerceIn(1, 9)
        return safeIndex.toString().padStart(safeWidth, '0')
    }

    /** 목록 전체를 세었을 때 필요한 번호 폭(최소 3자리). 1000화면 4자리가 된다. */
    fun widthFor(total: Int): Int = total.toString().length.coerceAtLeast(3)

    /** 작품 전체 ZIP 안의 회차 폴더 이름(`"001_원피스 12화"`). */
    fun chapterFolderName(index: Int, title: String?, width: Int = 3): String {
        val safeTitle = sanitize(title)
            .take(MAX_ENTRY_TITLE_CHARS)
            .trim()
            .trim('.', ' ')
            .ifBlank { FALLBACK_CHAPTER }
        return "${padded(index, width)}_$safeTitle"
    }

    /** 회차 ZIP 안의 이미지 이름(`"001.jpg"`). 확장자는 원본 파일에서 가져온다. */
    fun imageEntryName(index: Int, width: Int, extension: String): String {
        val ext = extension.trim().trimStart('.').lowercase().ifBlank { "jpg" }
        return "${padded(index, width)}.$ext"
    }
}
