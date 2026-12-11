package com.kkabi.comicviewer.ui.novel

import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.viewer.BatchSaveView

/**
 * 작품 폴더에서 묶음 저장(5·10·20·50·100화)을 시작할 화.
 *
 * 폴더의 회차 목록([NovelSeriesView.chapters])은 회차 순서(앞 화부터)라서 **마지막 화**가 가장 나중에
 * 저장한 화다. 첫 화부터 시작하면 이미 저장된 화만 훑고 끝나므로, 마지막 화에서 이어받아 새 화를 받는다.
 * 넘기는 화에 본문은 없다(본문은 [NovelService] 구현이 저장본·사이트에서 채운다).
 * 화가 없으면 null(폴더는 화가 있어야 만들어지므로 실제로는 오지 않는다).
 */
fun novelBatchStart(series: NovelSeriesView): NovelChapterView? {
    val last = series.chapters.lastOrNull() ?: return null
    return NovelChapterView(
        title = last.title,
        url = last.url,
        seriesTitle = series.title,
        seriesKey = series.key
    )
}

/**
 * 소설 묶음 저장 진행 상황([NovelBatchProgress])을 하단 카드 내용([BatchSaveView])으로 바꾼다.
 *
 * 만화 뷰어와 같은 카드([com.kkabi.comicviewer.ui.components.BatchSaveCard])를 쓰므로,
 * "준비 중 → 진행률 → 결과(실패 목록)" 해석도 만화와 같게 맞춘다([BatchSaveModel] 참고).
 * 안드로이드 없이 유닛 테스트로 고정한다([NovelBatchModelTest]).
 */
fun novelBatchView(progress: NovelBatchProgress?, strings: UiStrings): BatchSaveView {
    val note = strings.batchNote
    if (progress == null) {
        return BatchSaveView(
            idle = true,
            preparing = false,
            running = false,
            progressText = "",
            resultText = null,
            stoppedReason = null,
            failedTitles = emptyList(),
            showProgress = false,
            percent = null,
            showCancel = false,
            showRetry = false,
            showDismiss = false,
            note = note
        )
    }

    val preparing = progress.running && progress.preparing

    if (progress.running) {
        val text = when {
            preparing -> strings.batchPreparing
            progress.currentTitle != null -> strings.batchProgress.format(
                progress.done,
                progress.total,
                progress.currentTitle
            )

            else -> strings.batchProgressNoTitle.format(progress.done, progress.total)
        }
        return BatchSaveView(
            idle = false,
            preparing = preparing,
            running = true,
            progressText = text,
            resultText = null,
            stoppedReason = progress.stoppedReason,
            failedTitles = progress.failedTitles,
            showProgress = true,
            percent = if (preparing) null else percentOf(progress),
            showCancel = true,
            showRetry = false,
            showDismiss = false,
            note = note,
            remainingText = if (preparing) null else remainingText(progress, strings)
        )
    }

    val saved = progress.done.coerceAtLeast(0)
    val total = progress.total.coerceAtLeast(0)
    val failed = progress.failedCount.coerceAtLeast(0)
    val result = if (failed > 0) {
        strings.batchResultFailed.format(total, saved, failed)
    } else {
        strings.batchResult.format(total, saved)
    }

    return BatchSaveView(
        idle = false,
        preparing = false,
        running = false,
        progressText = "",
        resultText = result,
        stoppedReason = progress.stoppedReason,
        failedTitles = progress.failedTitles,
        showProgress = total > 0,
        percent = percentOf(progress),
        showCancel = false,
        showRetry = failed > 0,
        showDismiss = true,
        note = note
    )
}

/** 0~100 진행률. 화 수가 0이면 알 수 없으므로 null. */
private fun percentOf(progress: NovelBatchProgress): Int? {
    val total = progress.total
    if (total <= 0) return null
    val done = progress.done.coerceIn(0, total)
    return (done * 100 / total)
}

/**
 * 아직 저장하지 않은 화 수 표기("2화 남음"). 받는 중이고 남은 화가 있을 때만 보여 준다.
 * 끝난 뒤에는 결과 문장([BatchSaveView.resultText])이 저장·실패 수를 이미 알려 준다.
 */
private fun remainingText(progress: NovelBatchProgress, strings: UiStrings): String? {
    if (!progress.running) return null
    val remaining = progress.remaining
    return if (remaining > 0) strings.batchRemaining.format(remaining) else null
}
