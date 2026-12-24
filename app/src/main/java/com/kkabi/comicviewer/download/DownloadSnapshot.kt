package com.kkabi.comicviewer.download

import com.kkabi.comicviewer.core.ChapterBatchDownloader
import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.NovelBatchDownloader
import com.kkabi.comicviewer.core.dig.DigItemState
import com.kkabi.comicviewer.core.dig.DigQueueSnapshot
import com.kkabi.comicviewer.core.download.DownloadProgress

/**
 * 지금 도는 저장 작업을 **알림 하나로** 요약한 값.
 *
 * 회차 하나 저장·만화 묶음 저장·소설 묶음 저장이 동시에 겹칠 수 있어서, 서비스는 이 하나만 보고
 * 알림 제목·본문·진행률을 그린다. 화면(ui)은 각자의 진행 상황을 그대로 구독하므로 이 값은 알림용이다.
 *
 * 안드로이드 API를 타지 않는 순수 값·계산이라 JVM 단위 테스트로 고정한다([DownloadSnapshotsTest]).
 */
data class DownloadSnapshot(
    /** 지금 알림이 말하는 작업 종류. [Kind.NONE]이면 도는 작업이 없다. */
    val kind: Kind = Kind.NONE,
    /** 알림 제목. 작업이 없으면 빈 문자열. */
    val title: String = "",
    /** 알림 본문(화 수·지금 화·이미지 장수). */
    val detail: String = "",
    /** 전체 진행률 0~100. */
    val percent: Int = 0
) {

    enum class Kind {
        /** 도는 작업 없음 — 서비스는 알림을 지우고 스스로 끝낸다. */
        NONE,

        /** 만화 묶음 저장(5·10·20·50·100화). */
        COMIC_BATCH,

        /** 소설 묶음 저장. */
        NOVEL_BATCH,

        /** 화 하나(또는 몇 개)를 따로 저장. */
        CHAPTER,

        /** P1 영속 다운로드 큐(회차 여러 개를 동시 2~3으로 받는다). */
        DIG_QUEUE,

        /** 다운로드 엔진 스케줄러(회차 선택·중복 건너뜀·재시도). */
        DOWNLOAD_ENGINE
    }

    /** 알림을 띄워야 하는지(도는 작업이 있는지). */
    val active: Boolean get() = kind != Kind.NONE

    /** 알림에 취소 버튼을 달지. 도는 작업이 있을 때만 의미가 있다. */
    val canCancel: Boolean get() = active
}

/**
 * 여러 저장 작업의 진행 상황을 [DownloadSnapshot] 하나로 합친다.
 *
 * 우선순위는 만화 묶음 → 소설 묶음 → 화 하나 순이다. 묶음 저장은 화를 하나씩 순서대로 받으므로
 * 동시에 여러 작업이 돌아도 알림은 가장 큰 단위 하나를 보여 주면 충분하다.
 */
object DownloadSnapshots {

    /**
     * @param comicProgress 만화 묶음 저장 진행(없으면 null)
     * @param novelProgress 소설 묶음 저장 진행(없으면 null)
     * @param chapterStates 화 주소별 저장 상태([com.kkabi.comicviewer.core.ChapterDownloadStore.states])
     * @param digSnapshot P1 영속 다운로드 큐 스냅샷(없으면 무시)
     */
    fun of(
        comicProgress: ChapterBatchDownloader.BatchProgress?,
        novelProgress: NovelBatchDownloader.BatchProgress?,
        chapterStates: Map<String, DownloadState>,
        digSnapshot: DigQueueSnapshot? = null,
        schedulerProgress: DownloadProgress? = null
    ): DownloadSnapshot = when {
        comicProgress?.running == true -> comicBatch(comicProgress)
        novelProgress?.running == true -> novelBatch(novelProgress)
        digSnapshot != null && digActive(digSnapshot) -> digQueue(digSnapshot)
        schedulerProgress != null && schedulerProgress.running -> downloadEngine(schedulerProgress)
        else -> chapters(chapterStates)
    }

    /** 다운로드 엔진 스케줄러의 진행을 알림 값으로. */
    fun downloadEngine(progress: DownloadProgress): DownloadSnapshot {
        val parts = ArrayList<String>(3)
        parts.add("${progress.completedPages}/${progress.totalPages}장")
        if (progress.failedCount > 0) parts.add("${progress.failedCount} 실패")
        if (progress.skippedCount > 0) parts.add("${progress.skippedCount} 건너뜀")
        val speed = progress.bytesPerSecond
        if (speed > 0L) parts.add("%.1f MB/s".format(speed / 1_048_576.0))
        return DownloadSnapshot(
            kind = DownloadSnapshot.Kind.DOWNLOAD_ENGINE,
            title = "다운로드 중",
            detail = parts.joinToString(" · "),
            percent = progress.percent.coerceIn(0, 100)
        )
    }

    /** P1 큐에 지금 돌거나 대기 중인 항목이 있는지(일시정지 상태의 대기 항목만 있으면 false). */
    fun digActive(snapshot: DigQueueSnapshot): Boolean =
        snapshot.running || snapshot.items.any { it.state in DIG_ACTIVE_STATES }

    private val DIG_ACTIVE_STATES = setOf(
        DigItemState.EXTRACTING,
        DigItemState.DOWNLOADING,
        DigItemState.WAITING_RETRY
    )

    /** P1 영속 다운로드 큐를 알림 값으로 요약한다. */
    fun digQueue(snapshot: DigQueueSnapshot): DownloadSnapshot {
        val countable = snapshot.items.filter { it.state != DigItemState.CANCELLED }
        val total = countable.size
        val done = countable.count { it.state == DigItemState.COMPLETED }
        val current = countable.firstOrNull { it.state in DIG_ACTIVE_STATES || it.state == DigItemState.QUEUED }
        val parts = ArrayList<String>(4)
        parts.add("$done/${total}화")
        val currentTitle = current?.title?.trim().orEmpty()
        if (currentTitle.isNotEmpty()) parts.add("지금 '$currentTitle'")
        if (current != null) {
            val expected = current.expectedImages?.takeIf { it > 0 }
            parts.add(
                if (expected != null) {
                    "${current.verifiedImages.coerceAtLeast(0)}/${expected}장"
                } else {
                    "${current.collectedImages.coerceAtLeast(0)}장 수집됨"
                }
            )
        }
        val currentFraction = current?.let { item ->
            if (item.expectedImages != null && item.expectedImages > 0) {
                (item.percent ?: 0).coerceIn(0, 100)
            } else 0
        } ?: 0
        val percent = if (total > 0) {
            ((done.toLong() * 100L + currentFraction.toLong()) / total.toLong()).toInt().percentInRange()
        } else 0
        return DownloadSnapshot(
            kind = DownloadSnapshot.Kind.DIG_QUEUE,
            title = "저장 큐",
            detail = parts.joinToString(" · "),
            percent = percent
        )
    }

    /** 만화 묶음 저장을 알림 값으로. */
    fun comicBatch(progress: ChapterBatchDownloader.BatchProgress): DownloadSnapshot {
        val title = "만화 저장 중"
        val parts = ArrayList<String>(3)
        parts.add("${progress.done.coerceAtMost(progress.total)}/${progress.total}화")
        val current = progress.currentTitle?.trim()?.takeIf { it.isNotEmpty() }
        when (progress.phase) {
            ChapterBatchDownloader.Phase.Preparing -> parts.add("다음 화 목록을 만드는 중")
            ChapterBatchDownloader.Phase.Downloading,
            ChapterBatchDownloader.Phase.Finished -> if (current != null) parts.add("지금 '$current'")
        }
        if (progress.hasCurrentImages) {
            parts.add("${progress.currentImagesDone}/${progress.currentImagesTotal}장")
        }
        return DownloadSnapshot(
            kind = DownloadSnapshot.Kind.COMIC_BATCH,
            title = title,
            detail = parts.joinToString(" · "),
            percent = progress.percent.percentInRange()
        )
    }

    /** 소설 묶음 저장을 알림 값으로. */
    fun novelBatch(progress: NovelBatchDownloader.BatchProgress): DownloadSnapshot {
        val parts = ArrayList<String>(2)
        parts.add("${progress.done.coerceAtMost(progress.total)}/${progress.total}화")
        val current = progress.currentTitle?.trim()?.takeIf { it.isNotEmpty() }
        when (progress.phase) {
            NovelBatchDownloader.Phase.Preparing -> parts.add("다음 화 목록을 만드는 중")
            NovelBatchDownloader.Phase.Downloading,
            NovelBatchDownloader.Phase.Finished -> if (current != null) parts.add("지금 '$current'")
        }
        return DownloadSnapshot(
            kind = DownloadSnapshot.Kind.NOVEL_BATCH,
            title = "소설 저장 중",
            detail = parts.joinToString(" · "),
            percent = progress.percent.percentInRange()
        )
    }

    /**
     * 화 하나(또는 여러 화)를 따로 저장하는 중이면 그 진행을 알림 값으로.
     * 받는 중인 화가 없으면 [DownloadSnapshot.Kind.NONE]을 돌려준다.
     */
    fun chapters(states: Map<String, DownloadState>): DownloadSnapshot {
        var count = 0
        var done = 0
        var total = 0
        for (state in states.values) {
            if (state !is DownloadState.Downloading) continue
            count++
            done += state.completed.coerceIn(0, state.total)
            total += state.total.coerceAtLeast(0)
        }
        if (count == 0) return DownloadSnapshot()
        val percent = if (total > 0) (done * 100 / total).percentInRange() else 0
        val parts = ArrayList<String>(2)
        if (count > 1) parts.add("$count 화")
        if (total > 0) parts.add("$done/${total}장")
        return DownloadSnapshot(
            kind = DownloadSnapshot.Kind.CHAPTER,
            title = "회차 저장 중",
            detail = parts.joinToString(" · "),
            percent = percent
        )
    }

    /** 0~100 밖의 값을 잘라 낸다(진행 값이 순간적으로 어긋나도 알림이 깨지지 않게). */
    private fun Int.percentInRange(): Int = coerceIn(0, 100)
}
