package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.ChapterBatchDownloader
import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 회차 묶음 저장(5·10·20·50·100화) 바에 보여 줄 내용.
 *
 * 뷰어 하단 저장 줄이 이 값만 보고 그린다. 상태 해석을 안드로이드 없이 여기 모아 두어
 * "준비 중 → 진행률 → 결과(실패 목록)"가 단위 테스트로 고정된다([BatchSaveModelTest]).
 *
 * @param idle 아직 아무 묶음도 시작하지 않았거나 결과를 닫은 상태 — 화 수 버튼만 보여 준다
 * @param preparing 다음 화 목록을 만드는 중 — 진행률 대신 "준비 중"
 * @param progressText 진행 중일 때의 한 줄("3/5화 · 원피스 12화")
 * @param resultText 끝난 뒤의 결과("5화 중 3화 저장 · 2화 실패")
 * @param stoppedReason 다음 화를 열지 못해 일찍 멈춘 이유(있으면 결과 위에 보여 준다)
 * @param failedTitles 저장하지 못한 화 제목들
 * @param showProgress 진행률 막대를 그릴지
 * @param percent 진행률(0~100). 알 수 없으면 null(불확정 막대)
 * @param imagesText 지금 받는 화의 이미지 진행("41/98장"). 모르면 null
 * @param imagePercent 지금 화 안에서의 이미지 진행(0~100). 모르면 null(작은 막대를 그리지 않는다)
 * @param remainingText 아직 받지 않은 화 수("2화 남음"). 결과 카드에서는 null
 */
data class BatchSaveView(
    val idle: Boolean,
    val preparing: Boolean,
    val running: Boolean,
    val progressText: String,
    val resultText: String?,
    val stoppedReason: String?,
    val failedTitles: List<String>,
    val showProgress: Boolean,
    val percent: Int?,
    val showCancel: Boolean,
    val showRetry: Boolean,
    val showDismiss: Boolean,
    val note: String,
    val imagesText: String? = null,
    val imagePercent: Int? = null,
    val remainingText: String? = null
)

/** 묶음 저장 화 수 버튼 하나 — 누르면 [count]화를 한 번에 저장한다. */
data class BatchSaveCount(val count: Int, val label: String)

/**
 * 화 수 버튼(5·10·20·50·100화)의 목록. 코어 상한(`ChapterBatchDownloader.MAX_COUNT` = 100)과 맞춘다.
 *
 * 좁은 화면(320dp)에서도 다섯 버튼이 넘치지 않도록 [rows]처럼 세 개씩 끊어 두 줄로 그린다.
 */
data class BatchSaveCounts(val options: List<BatchSaveCount>) {
    /** 버튼을 세 개씩 끊은 줄 목록(5·10·20화 / 50·100화). */
    val rows: List<List<BatchSaveCount>> get() = options.chunked(3)
}

fun batchSaveCounts(strings: UiStrings): BatchSaveCounts = BatchSaveCounts(
    options = listOf(
        BatchSaveCount(count = 5, label = strings.batchSave5),
        BatchSaveCount(count = 10, label = strings.batchSave10),
        BatchSaveCount(count = 20, label = strings.batchSave20),
        BatchSaveCount(count = 50, label = strings.batchSave50),
        BatchSaveCount(count = 100, label = strings.batchSave100)
    )
)

/**
 * 코어의 [ChapterBatchDownloader.BatchProgress]를 화면 내용으로 바꾼다.
 *
 * - 진행 중이고 `done == 0`·`currentTitle == null`(목록을 만드는 단계)이면 "준비 중"이다.
 * - 끝난 뒤에도 코어가 마지막 결과를 들고 있으므로, 결과 문장과 실패 목록을 그대로 보여 주고
 *   다시 받기·닫기를 제공한다.
 * - 진행 상태는 메모리에만 있다는 짧은 안내를 늘 함께 둔다.
 */
fun batchSaveView(
    progress: ChapterBatchDownloader.BatchProgress?,
    strings: UiStrings
): BatchSaveView {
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

    val preparing = progress.running &&
        progress.phase == ChapterBatchDownloader.Phase.Preparing &&
        progress.done == 0 &&
        progress.currentTitle == null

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
        // 지금 화의 이미지 진행("41/98장")은 코어가 장 수를 알려 줬을 때만 쓴다.
        val imagesText = if (!preparing && progress.hasCurrentImages) {
            strings.batchImages.format(
                progress.currentImagesDone.coerceIn(0, progress.currentImagesTotal),
                progress.currentImagesTotal
            )
        } else {
            null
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
            percent = if (preparing) null else progress.percent,
            showCancel = true,
            showRetry = false,
            showDismiss = false,
            note = note,
            imagesText = imagesText,
            imagePercent = if (imagesText != null) progress.currentImagePercent else null,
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
        percent = progress.percent,
        showCancel = false,
        showRetry = failed > 0,
        showDismiss = true,
        note = note
    )
}

/**
 * 아직 받지 않은 화 수 표기("2화 남음"). 받는 중이고 남은 화가 있을 때만 보여 준다.
 * 끝난 뒤에는 결과 문장([BatchSaveView.resultText])이 저장·실패 수를 이미 알려 준다.
 */
private fun remainingText(
    progress: ChapterBatchDownloader.BatchProgress,
    strings: UiStrings
): String? {
    if (!progress.running) return null
    val remaining = progress.remaining
    return if (remaining > 0) strings.batchRemaining.format(remaining) else null
}
