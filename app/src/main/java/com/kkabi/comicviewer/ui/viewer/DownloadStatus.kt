package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 뷰어 상단 바의 저장 칩을 눌렀을 때 할 일.
 *
 * - [DOWNLOAD] 받기 시작
 * - [CANCEL] 받는 중지
 * - [DELETE] 저장된 화 지우기(확인 창을 먼저 띄운다)
 * - [RETRY] 실패한 저장 다시 시도
 */
enum class DownloadChipAction { DOWNLOAD, CANCEL, DELETE, RETRY }

/**
 * 상단 바 저장 칩에 보여 줄 내용.
 *
 * [label]은 칩에 그대로 그리는 짧은 글자, [actionLabel]은 화면 읽기용으로 "누르면 무엇을 하는지"를 알린다.
 * [active]는 저장된 상태(완료)인지 — 칩 색을 진하게 해서 한눈에 구분한다.
 */
data class DownloadChipModel(
    val label: String,
    val action: DownloadChipAction,
    val actionLabel: String,
    val active: Boolean,
    val progress: Float? = null
)

/**
 * 코어의 [DownloadState]를 칩 표시로 바꾼다. 상태가 없으면(아직 받은 적 없음) 처음 받기 상태다.
 *
 * 받는 중에는 진행률(장/전체)을 그대로 보여 주고, 저장이 끝난 화는 "저장됨", 실패한 화는 다시 시도를 안내한다.
 * 문구는 새로 추가한 한국어 기본값을 그대로 쓰므로 English/中文에서도 한국어로 보인다(다국어 키트는 더 늘리지 않는다).
 */
fun downloadChipModel(state: DownloadState?, strings: UiStrings): DownloadChipModel = when (state) {
    is DownloadState.Downloading -> {
        val total = state.total.coerceAtLeast(1)
        val completed = state.completed.coerceIn(0, total)
        DownloadChipModel(
            label = "$completed/$total",
            action = DownloadChipAction.CANCEL,
            actionLabel = strings.downloadCancel,
            active = false,
            progress = completed.toFloat() / total.toFloat()
        )
    }

    is DownloadState.Completed -> DownloadChipModel(
        label = strings.downloaded,
        action = DownloadChipAction.DELETE,
        actionLabel = strings.downloadDeleteConfirm,
        active = true
    )

    is DownloadState.Failed -> DownloadChipModel(
        label = strings.downloadRetry,
        action = DownloadChipAction.RETRY,
        actionLabel = strings.downloadRetry,
        active = false
    )

    DownloadState.Idle, null -> DownloadChipModel(
        label = strings.download,
        action = DownloadChipAction.DOWNLOAD,
        actionLabel = strings.download,
        active = false
    )
}
