package com.kkabi.comicviewer.ui.novel

import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 소설 화면이 쓰는 값들.
 *
 * core/의 소설 API(`NovelChapter`·`NovelSeries`·`NovelBatchDownloader.BatchProgress`)가 아직 `main`에
 * 반영되기 전이라, ui는 같은 모양의 값만 알고 [NovelService] 너머로 이야기한다. core가 들어오면
 * [NovelService] 구현 한 곳에서 이 값들로 옮겨 주기만 하면 된다(1:1 대응).
 */

/** 소설 한 화. [paragraphs]는 문단 목록이다. */
data class NovelChapterView(
    val title: String,
    val url: String,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val seriesTitle: String? = null,
    val seriesKey: String? = null,
    val paragraphs: List<String> = emptyList()
) {
    val hasPrev: Boolean get() = !prevUrl.isNullOrBlank()
    val hasNext: Boolean get() = !nextUrl.isNullOrBlank()

    /** 화면 제목. 제목이 비면 작품명, 그것도 없으면 주소. */
    val displayTitle: String get() = title.trim().ifBlank { seriesTitle?.trim().orEmpty().ifBlank { url } }

    /** 문단 글자 수 합(공백 포함). 목록의 "1,200자"·내보내기 요약에 쓴다. */
    val charCount: Int get() = paragraphs.sumOf { it.length }

    /** 저장·삭제에 쓰는 작품 키. core가 주지 않으면 작품명·제목으로 대신한다. */
    val resolvedSeriesKey: String
        get() = seriesKey?.trim().orEmpty().ifBlank {
            seriesTitle?.trim().orEmpty().ifBlank { title.trim() }
        }
}

/** 저장된 한 화(작품 폴더 안의 줄). 본문은 저장소에서 따로 읽는다. */
data class NovelChapterSummary(
    val title: String,
    val url: String,
    val charCount: Int = 0,
    val savedAt: Long = 0L
)

/**
 * 작품별 폴더(core의 `NovelSeries`에 대응).
 *
 * [chapters]는 회차 순서(앞 화부터)이고, [lastSavedAt]은 폴더에서 가장 최근에 저장한 시각이다(모르면 0).
 */
data class NovelSeriesView(
    val key: String,
    val title: String,
    val chapters: List<NovelChapterSummary> = emptyList(),
    val lastSavedAt: Long = 0L
) {
    val chapterCount: Int get() = chapters.size
    val charCount: Int get() = chapters.sumOf { it.charCount }
}

/** 최근에 연 소설 회차(이어 읽기 목록). */
data class NovelRecent(
    val title: String,
    val url: String,
    val seriesTitle: String? = null,
    val updatedAt: Long = 0L
) {
    val displayTitle: String get() = title.trim().ifBlank { url }
}

/**
 * 소설 묶음 저장(5·10·20·50·100화) 진행 상황(core의 `NovelBatchDownloader.BatchProgress`에 대응).
 *
 * [preparing]은 다음 화 목록을 만드는 단계다(진행률을 확정하지 않는다). 묶음이 끝난 뒤에도
 * 마지막 결과가 남아 "5화 중 3화 저장"을 그대로 보여 줄 수 있다.
 */
data class NovelBatchProgress(
    val total: Int,
    val done: Int,
    val currentTitle: String? = null,
    val failedCount: Int = 0,
    val failedTitles: List<String> = emptyList(),
    val running: Boolean = false,
    val preparing: Boolean = false,
    val stoppedReason: String? = null,
    /**
     * 아직 저장하지 않은 화 수(처리 중인 화 포함). 화면의 "2화 남음" 표기에 쓴다.
     * core `NovelBatchDownloader.BatchProgress.remaining`을 그대로 옮겨 온다.
     */
    val remaining: Int = (total - done).coerceAtLeast(0)
)

/** 소설 회차를 열지 못한 이유. */
sealed interface NovelError {

    /** 서버·파싱이 알려 준 원인 문구. */
    data class Detail(val message: String) : NovelError

    /** 원인 문구 없이 실패. 화면이 기본 문구로 채운다. */
    data object OpenFailed : NovelError

    /** core의 소설 API가 아직 연결되지 않았다. */
    data object NotReady : NovelError

    /** 주소가 비었다. */
    data object EmptyInput : NovelError
}

/** 화면에 보여 줄 문장으로 바꾼다. */
fun NovelError.displayText(strings: UiStrings): String = when (this) {
    is NovelError.Detail -> message
    NovelError.OpenFailed -> strings.openFailed
    NovelError.NotReady -> strings.novelNeedCore
    NovelError.EmptyInput -> strings.openEmpty
}
