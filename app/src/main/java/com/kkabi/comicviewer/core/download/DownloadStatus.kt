package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.dig.DigItemState

/**
 * 다운로드 작업·페이지의 표준 상태.
 *
 * 기존 상태들([DigItemState]·[DownloadState])은 그대로 두고, 화면·기록([DownloadRecord])이
 * 같은 여덟 가지 이름으로 다운로드를 바라보게 한다.
 */
enum class DownloadStatus {
    /** 차례를 기다리는 중. */
    QUEUED,

    /** 받는 중. */
    DOWNLOADING,

    /** 사용자가 잠시 멈췄다(받은 파일은 남는다). */
    PAUSED,

    /** 다 받아 검증까지 마쳤다. */
    COMPLETED,

    /** 받지 못했다(실패). */
    FAILED,

    /** 사용자가 취소했다(완료로 표시하지 않는다). */
    CANCELLED,

    /** 브라우저에서 한 번 통과해야 받을 수 있다. */
    NEEDS_BROWSER,

    /** 이미 저장된 정상 파일이 있어 건너뛰었다. */
    SKIPPED;

    /** 더 이상 진행하지 않는 상태인지. */
    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED || this == SKIPPED

    /** 지금 다시 받을 수 있는 상태인지. */
    val canRetry: Boolean
        get() = this == FAILED || this == NEEDS_BROWSER || this == CANCELLED

    companion object {
        /** P1 영속 큐의 항목 상태를 표준 상태로 옮긴다. */
        fun of(state: DigItemState): DownloadStatus = when (state) {
            DigItemState.QUEUED, DigItemState.EXTRACTING, DigItemState.WAITING_RETRY, DigItemState.PARTIAL ->
                if (state == DigItemState.PARTIAL) FAILED else QUEUED

            DigItemState.DOWNLOADING -> DOWNLOADING
            DigItemState.PAUSED -> PAUSED
            DigItemState.COMPLETED -> COMPLETED
            DigItemState.FAILED -> FAILED
            DigItemState.CANCELLED -> CANCELLED
            DigItemState.NEEDS_BROWSER -> NEEDS_BROWSER
        }

        /** 회차 저장소의 화 상태를 표준 상태로 옮긴다(받은 적 없는 화는 QUEUED). */
        fun of(state: DownloadState?): DownloadStatus = when (state) {
            null, DownloadState.Idle -> QUEUED
            is DownloadState.Downloading -> DOWNLOADING
            is DownloadState.Completed -> COMPLETED
            is DownloadState.Failed -> FAILED
        }
    }
}
