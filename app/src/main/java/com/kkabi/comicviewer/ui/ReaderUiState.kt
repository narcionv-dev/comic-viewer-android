package com.kkabi.comicviewer.ui

import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 만화 화면이 그리는 상태. ui 파트는 이 값만 보고 화면을 그리면 된다.
 *
 * [loading]이 true인 동안은 진행 표시를, [error]가 있으면 오류 문구를 보여 준다.
 * [chapter]가 null이고 loading도 아니면 아직 아무것도 열지 않은 상태다.
 * [errorInfo]는 P0-2 오류 분류(원인·재시도 가능 여부·권장 대기·가려진 요약)로,
 * 화면이 원인별 안내·행동 버튼을 고르는 데 쓴다(오류가 없으면 null).
 */
data class ReaderUiState(
    val urlInput: String = "",
    val loading: Boolean = false,
    val chapter: ComicChapter? = null,
    val error: ReaderError? = null,
    val errorInfo: ViewerError? = null
) {
    val hasChapter: Boolean get() = chapter != null
}

/**
 * 화를 열지 못한 이유.
 *
 * 원인 문구는 서버·파싱이 주는 값이라 그대로 보여 주고, 그런 문구가 없을 때만 화면이
 * 지금 언어에 맞는 기본 문구([UiStrings.openFailed])를 고른다([displayText] 참고).
 */
sealed interface ReaderError {

    /** 서버·파싱이 알려 준 원인 문구. */
    data class Detail(val message: String) : ReaderError

    /** 원인 문구가 없을 때. 화면이 "페이지를 열지 못했어요" 같은 기본 문구로 채운다. */
    data object ChapterOpenFailed : ReaderError
}

/** 화면에 보여 줄 문장으로 바꾼다. */
fun ReaderError.displayText(strings: UiStrings): String = when (this) {
    is ReaderError.Detail -> message
    ReaderError.ChapterOpenFailed -> strings.openFailed
}
