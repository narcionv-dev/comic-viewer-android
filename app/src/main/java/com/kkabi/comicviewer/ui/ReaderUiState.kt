package com.kkabi.comicviewer.ui

import com.kkabi.comicviewer.core.ComicChapter

/**
 * 만화 화면이 그리는 상태. ui 파트는 이 값만 보고 화면을 그리면 된다.
 *
 * [loading]이 true인 동안은 진행 표시를, [error]가 있으면 오류 문구를 보여 준다.
 * [chapter]가 null이고 loading도 아니면 아직 아무것도 열지 않은 상태다.
 */
data class ReaderUiState(
    val urlInput: String = "",
    val loading: Boolean = false,
    val chapter: ComicChapter? = null,
    val error: String? = null
) {
    val hasChapter: Boolean get() = chapter != null
}
