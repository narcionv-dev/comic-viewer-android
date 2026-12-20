package com.kkabi.comicviewer.ui.dig

import com.kkabi.comicviewer.core.dig.DigItemState
import com.kkabi.comicviewer.core.dig.DigQueueEvent
import com.kkabi.comicviewer.core.dig.DigQueueItem
import com.kkabi.comicviewer.core.dig.DigQueueSnapshot
import com.kkabi.comicviewer.core.dig.DomainChangeNotice
import com.kkabi.comicviewer.core.dig.MissingImagesReport
import com.kkabi.comicviewer.core.dig.StorageShortfall
import com.kkabi.comicviewer.ui.error.ErrorUi
import com.kkabi.comicviewer.ui.error.ErrorUiModel
import com.kkabi.comicviewer.ui.i18n.DigUiStrings
import java.net.URI

/** 도메인 변경 안내(스펙 §4.3-3). */
data class DomainChangeUi(
    val siteLabel: String,
    val siteTargetKey: String,
    val oldOrigin: String,
    val newOrigin: String,
    val affectedItems: Int,
    val message: String,
    val continueLabel: String = DigUiStrings.domainContinue,
    val laterLabel: String = DigUiStrings.domainLater
) {
    /** 같은 안내인지 비교하는 열쇠(사이트·옛 주소·새 주소). */
    val key: String get() = "$siteTargetKey|$oldOrigin|$newOrigin"
}

/** 저장 공간 부족 안내(스펙 §3.3). */
data class StorageShortfallUi(
    val requiredBytes: Long,
    val availableBytes: Long,
    val requiredMb: Long,
    val availableMb: Long,
    val message: String,
    val resumeLabel: String = DigUiStrings.storageResume
)

/** 누락 장 목록 안내(스펙 §3.6 · §4.3-2). [pageNumbers]는 1부터의 페이지 번호다. */
data class MissingListUi(
    val pageNumbers: List<Int>,
    val count: Int,
    val text: String,
    val pageMismatchText: String? = null
)

/**
 * 큐 항목 하나를 화면에 그릴 값.
 *
 * - [progressPercent]가 null이고 [progressIndefinite]가 true면 기대 장 수를 모르는 불확정 진행이다
 *   (막대는 불확정, 문구는 "N장 수집됨").
 * - `PARTIAL`은 절대 완료로 표시하지 않는다([isPartial], [isCompleted]는 서로 배타적이다).
 * - 오류 카드는 [error]를 [ErrorUi.model]로 만든 [ErrorUiModel]을 그대로 쓴다([showErrorCard]).
 */
data class DigItemUi(
    val id: String,
    val url: String,
    val parserId: String,
    val title: String,
    val seriesTitle: String?,
    val state: DigItemState,
    val stateLabel: String,
    val progressText: String,
    val progressPercent: Int?,
    val progressIndefinite: Boolean,
    val isPartial: Boolean,
    val isCompleted: Boolean,
    val isActive: Boolean,
    val canCancel: Boolean,
    val canRetry: Boolean,
    val canRetryMissing: Boolean,
    val canRemove: Boolean,
    val showBrowser: Boolean,
    val showErrorCard: Boolean,
    val browserUrl: String?,
    val error: ErrorUiModel?,
    val errorDetail: String?,
    val waitText: String?,
    val missingPageNumbers: List<Int>,
    val missingText: String?,
    val missingPageMismatchText: String?,
    val domainNotice: DomainChangeUi?,
    val storageShortfall: StorageShortfallUi?,
    val retryCount: Int
) {
    /** 상태 표시에 경고 색을 쓸지(부분 완료·실패·브라우저 필요). */
    val needsAttention: Boolean
        get() = state == DigItemState.PARTIAL || state == DigItemState.FAILED ||
            state == DigItemState.NEEDS_BROWSER
}

/** 큐 전체를 화면에 그릴 값. */
data class DigQueueUi(
    val items: List<DigItemUi>,
    val total: Int,
    val runningCount: Int,
    val queuedCount: Int,
    val completedCount: Int,
    val partialCount: Int,
    val failedCount: Int,
    val needsBrowserCount: Int,
    val attentionCount: Int,
    val running: Boolean,
    val paused: Boolean,
    val activeChapters: Int,
    val chapterConcurrency: Int,
    val selectedConcurrency: Int,
    val concurrencyChoices: List<Int>,
    val summaryText: String,
    val badgeText: String?,
    val shortBadgeText: String?,
    val storageWarning: StorageShortfallUi?,
    val restoreWarning: String?,
    val domainNotice: DomainChangeUi?,
    val isEmpty: Boolean
)

/** 큐 이벤트를 화면에 알릴 안내로 바꾼 값. */
sealed interface DigNotice {
    data class DomainChanged(val domain: DomainChangeUi) : DigNotice
    data class StorageBlocked(val shortfall: StorageShortfallUi) : DigNotice
    data class RestoreWarning(val message: String, val backupPath: String?) : DigNotice
    data class MissingReported(val url: String, val title: String, val missing: MissingListUi) : DigNotice
    data class BrowserRequired(
        val url: String,
        val title: String,
        val error: ErrorUiModel,
        val browserUrl: String?
    ) : DigNotice

    data class ItemFinished(
        val url: String,
        val title: String,
        val state: DigItemState,
        val text: String
    ) : DigNotice
}

/**
 * `core/dig`의 스냅샷·이벤트를 화면 표시용 순수 모델로 바꾼다.
 *
 * Android·Compose를 쓰지 않아 JVM 단위 테스트([DigUiModelTest])로 그대로 검증한다.
 * 문구는 [DigUiStrings]·[ErrorUiStrings]에서만 가져오고, 오류는 [ErrorUi]를 재사용한다.
 */
object DigUiModel {

    /** 화면에서 고를 수 있는 회차 동시성 선택지(스펙 §4.3: 2~3). */
    const val MIN_CHAPTER_CONCURRENCY = 2
    const val MAX_CHAPTER_CONCURRENCY = 3
    val CHAPTER_CONCURRENCY_CHOICES: List<Int> = listOf(MIN_CHAPTER_CONCURRENCY, MAX_CHAPTER_CONCURRENCY)

    private const val BYTES_PER_MB = 1024L * 1024L

    private val RUNNING_STATES = setOf(
        DigItemState.EXTRACTING,
        DigItemState.DOWNLOADING,
        DigItemState.WAITING_RETRY
    )
    private val CANCEL_STATES = setOf(
        DigItemState.QUEUED,
        DigItemState.EXTRACTING,
        DigItemState.DOWNLOADING,
        DigItemState.WAITING_RETRY,
        DigItemState.PAUSED
    )
    private val RETRY_STATES = setOf(
        DigItemState.PARTIAL,
        DigItemState.FAILED,
        DigItemState.NEEDS_BROWSER,
        DigItemState.CANCELLED
    )
    private val MISSING_VISIBLE_STATES = setOf(
        DigItemState.PARTIAL,
        DigItemState.FAILED,
        DigItemState.NEEDS_BROWSER,
        DigItemState.WAITING_RETRY
    )
    private val ERROR_CARD_STATES = setOf(DigItemState.FAILED, DigItemState.NEEDS_BROWSER)

    /** 1~3 범위의 저장값을 화면 선택지 2~3 중 하나로 맞춘다. */
    fun concurrencyChoice(current: Int): Int =
        current.coerceIn(MIN_CHAPTER_CONCURRENCY, MAX_CHAPTER_CONCURRENCY)

    /** 동시성 선택 칩의 이름("동시 2화"). */
    fun concurrencyLabel(value: Int): String = DigUiStrings.concurrencyOption.format(concurrencyChoice(value))

    /** 바이트를 MB로 올림해 바꾼다(0은 0 MB). */
    fun bytesToMb(bytes: Long): Long {
        val safe = bytes.coerceAtLeast(0L)
        if (safe == 0L) return 0L
        return (safe + BYTES_PER_MB - 1L) / BYTES_PER_MB
    }

    /** 사이트 표시 이름을 한국어로 맞춘다("kmana" → "K만화"). */
    fun siteDisplayName(raw: String): String {
        val value = raw.trim()
        return when (value.lowercase()) {
            "cookmana", DigUiStrings.siteCookmana -> DigUiStrings.siteCookmana
            "kmana", "k만화", "kmana10" -> DigUiStrings.siteKmana
            "marumaru", "marumaru118", DigUiStrings.siteMarumaru -> DigUiStrings.siteMarumaru
            else -> value
        }
    }

    /** 파서 id에 대응하는 `ApiSettings` 대상 키. */
    fun siteTargetKeyFor(parserId: String): String = when (parserId.trim().lowercase()) {
        "cookmana" -> "comic_cook_page_origin"
        "kmana" -> "comic_k_page_origin"
        "marumaru" -> "novel_site_origin"
        else -> ""
    }

    /** 두 origin이 같은 주소인지(끝 슬래시·대소문자 무시). */
    fun isSameOrigin(a: String?, b: String?): Boolean {
        val left = a?.trim()?.trimEnd('/')?.lowercase().orEmpty()
        val right = b?.trim()?.trimEnd('/')?.lowercase().orEmpty()
        return left.isNotEmpty() && left == right
    }

    fun stateLabel(state: DigItemState): String = when (state) {
        DigItemState.QUEUED -> DigUiStrings.stateQueued
        DigItemState.EXTRACTING -> DigUiStrings.stateExtracting
        DigItemState.DOWNLOADING -> DigUiStrings.stateDownloading
        DigItemState.WAITING_RETRY -> DigUiStrings.stateWaitingRetry
        DigItemState.PARTIAL -> DigUiStrings.statePartial
        DigItemState.COMPLETED -> DigUiStrings.stateCompleted
        DigItemState.FAILED -> DigUiStrings.stateFailed
        DigItemState.NEEDS_BROWSER -> DigUiStrings.stateNeedsBrowser
        DigItemState.PAUSED -> DigUiStrings.statePaused
        DigItemState.CANCELLED -> DigUiStrings.stateCancelled
    }

    fun domainChangeUi(notice: DomainChangeNotice): DomainChangeUi {
        val label = siteDisplayName(notice.siteLabel)
        return DomainChangeUi(
            siteLabel = label,
            siteTargetKey = notice.siteTargetKey,
            oldOrigin = notice.oldOrigin,
            newOrigin = notice.newOrigin,
            affectedItems = notice.affectedItems,
            message = DigUiStrings.domainChanged.format(
                label,
                notice.oldOrigin,
                notice.newOrigin,
                notice.affectedItems
            )
        )
    }

    fun storageShortfallUi(shortfall: StorageShortfall): StorageShortfallUi {
        val requiredMb = bytesToMb(shortfall.requiredBytes)
        val availableMb = bytesToMb(shortfall.availableBytes)
        return StorageShortfallUi(
            requiredBytes = shortfall.requiredBytes,
            availableBytes = shortfall.availableBytes,
            requiredMb = requiredMb,
            availableMb = availableMb,
            message = DigUiStrings.storageShortfall.format(requiredMb, availableMb)
        )
    }

    /** 장 수 대조 결과(0부터의 [MissingImagesReport.missingIndices])를 1부터의 페이지 번호 목록으로. */
    fun missingListUi(report: MissingImagesReport): MissingListUi = missingListUi(
        pageNumbers = report.missingIndices,
        pageDisplayed = report.pageDisplayed,
        collected = report.collected
    )

    private fun missingListUi(
        pageNumbers: List<Int>,
        pageDisplayed: Int?,
        collected: Int?
    ): MissingListUi {
        val pages = pageNumbers.distinct().sorted()
        val displayNumbers = pages.map { it + 1 }
        val text = DigUiStrings.missingList.format(displayNumbers.joinToString(", "), displayNumbers.size)
        val mismatch = if (pageDisplayed != null && collected != null && pageDisplayed > collected) {
            DigUiStrings.missingPageMismatch.format(pageDisplayed, collected)
        } else null
        return MissingListUi(
            pageNumbers = displayNumbers,
            count = displayNumbers.size,
            text = text,
            pageMismatchText = mismatch
        )
    }

    /** 항목 스냅샷 하나를 화면 모델로 바꾼다. [nowMillis]는 429 대기 남은 시간 계산에 쓴다. */
    fun toItemUi(item: DigQueueItem, nowMillis: Long = System.currentTimeMillis()): DigItemUi {
        val state = item.state
        val expected = item.expectedImages?.takeIf { it > 0 }
        val verified = item.verifiedImages.coerceAtLeast(0)
        val collected = item.collectedImages.coerceAtLeast(0)
        val percent = when {
            expected != null -> item.percent?.coerceIn(0, 100)
                ?: ((verified.toLong() * 100L) / expected.toLong()).toInt().coerceIn(0, 100)

            else -> null
        }

        val browserUrl = item.browser?.let { challenge ->
            challenge.imageUrl.ifBlank { challenge.chapterUrl }.ifBlank { item.url }
        } ?: item.url
        val errorModel = item.error?.let { error -> ErrorUi.model(error, browserUrl = browserUrl) }

        val missingVisible = item.missingIndices.isNotEmpty() && state in MISSING_VISIBLE_STATES
        val missingUi = if (missingVisible) {
            missingListUi(
                pageNumbers = item.missingIndices,
                pageDisplayed = item.missing?.pageDisplayed,
                collected = item.missing?.collected ?: collected
            )
        } else null

        val missingCount = missingUi?.count ?: 0

        val progressText: String
        val progressIndefinite: Boolean
        var progressPercent: Int? = null

        when (state) {
            DigItemState.EXTRACTING -> {
                progressText = DigUiStrings.progressExtracting
                progressIndefinite = true
            }

            DigItemState.DOWNLOADING, DigItemState.WAITING_RETRY -> {
                if (expected != null) {
                    progressText = DigUiStrings.progressDefinite.format(verified, expected)
                    progressIndefinite = false
                    progressPercent = percent
                } else {
                    progressText = DigUiStrings.progressIndefinite.format(collected)
                    progressIndefinite = true
                    progressPercent = null
                }
            }

            DigItemState.PARTIAL -> {
                progressText = if (expected != null) {
                    DigUiStrings.partialWithExpected.format(verified, expected, missingCount)
                } else {
                    DigUiStrings.partialNoExpected.format(verified, missingCount)
                }
                progressIndefinite = false
                progressPercent = percent
            }

            DigItemState.COMPLETED -> {
                progressText = DigUiStrings.completedProgress.format(verified)
                progressIndefinite = false
                progressPercent = 100
            }

            DigItemState.FAILED, DigItemState.NEEDS_BROWSER -> {
                if (expected != null) {
                    progressText = DigUiStrings.progressDefinite.format(verified, expected)
                    progressIndefinite = false
                    progressPercent = percent
                } else if (collected > 0) {
                    progressText = DigUiStrings.progressIndefinite.format(collected)
                    progressIndefinite = true
                    progressPercent = null
                } else {
                    progressText = DigUiStrings.progressFailed
                    progressIndefinite = false
                    progressPercent = null
                }
            }

            DigItemState.QUEUED -> {
                progressText = DigUiStrings.stateQueued
                progressIndefinite = false
            }

            DigItemState.PAUSED -> {
                progressText = if (item.storageShortfall != null) {
                    DigUiStrings.statePausedStorage
                } else {
                    DigUiStrings.statePaused
                }
                progressIndefinite = false
                progressPercent = percent
            }

            DigItemState.CANCELLED -> {
                progressText = DigUiStrings.stateCancelled
                progressIndefinite = false
            }
        }

        val waitText = if (state == DigItemState.WAITING_RETRY) {
            item.waitUntilMillis?.let { until ->
                val remaining = (until - nowMillis).coerceAtLeast(0L)
                if (remaining <= 0L) DigUiStrings.retrySoon else ErrorUi.retryWaitText(remaining)
            }
        } else null

        val showErrorCard = errorModel != null && state in ERROR_CARD_STATES

        return DigItemUi(
            id = item.id,
            url = item.url,
            parserId = item.parserId,
            title = item.title,
            seriesTitle = item.seriesTitle,
            state = state,
            stateLabel = stateLabel(state),
            progressText = progressText,
            progressPercent = progressPercent,
            progressIndefinite = progressIndefinite,
            isPartial = state == DigItemState.PARTIAL,
            isCompleted = state == DigItemState.COMPLETED,
            isActive = state in RUNNING_STATES,
            canCancel = state in CANCEL_STATES,
            canRetry = state in RETRY_STATES,
            canRetryMissing = missingUi != null && missingUi.pageNumbers.isNotEmpty() &&
                state != DigItemState.WAITING_RETRY,
            canRemove = state !in RUNNING_STATES && state != DigItemState.QUEUED,
            showBrowser = errorModel?.showBrowser == true && errorModel.browserUrl != null,
            showErrorCard = showErrorCard,
            browserUrl = if (errorModel?.showBrowser == true) errorModel.browserUrl else null,
            error = errorModel,
            errorDetail = item.error?.safeSummary,
            waitText = waitText,
            missingPageNumbers = missingUi?.pageNumbers.orEmpty(),
            missingText = missingUi?.text,
            missingPageMismatchText = missingUi?.pageMismatchText,
            domainNotice = item.domainNotice?.let(::domainChangeUi),
            storageShortfall = item.storageShortfall?.let(::storageShortfallUi),
            retryCount = item.retryCount
        )
    }

    /**
     * 큐 전체 스냅샷을 화면 모델로 바꾼다.
     *
     * [originFor]를 주면 아직 큐가 도메인 변경을 처리하기 전이라도 `originAtEnqueue`와 현재 origin을
     * 비교해 도메인 변경 안내를 만든다(설정에서 주소를 바꾼 직후 홈/설정 시트 안내용).
     */
    fun toUi(
        snapshot: DigQueueSnapshot,
        nowMillis: Long = System.currentTimeMillis(),
        originFor: ((parserId: String, siteTargetKey: String) -> String?)? = null
    ): DigQueueUi {
        val items = snapshot.items.map { toItemUi(it, nowMillis) }
        val runningCount = items.count { it.state in RUNNING_STATES }
        val queuedCount = items.count { it.state == DigItemState.QUEUED }
        val completedCount = items.count { it.isCompleted }
        val partialCount = items.count { it.state == DigItemState.PARTIAL }
        val failedCount = items.count { it.state == DigItemState.FAILED }
        val needsBrowserCount = items.count { it.state == DigItemState.NEEDS_BROWSER }
        val attentionCount = partialCount + failedCount + needsBrowserCount
        val total = items.size

        val notices = LinkedHashMap<String, DomainChangeUi>()
        for (item in snapshot.items) {
            item.domainNotice?.let { notice ->
                val ui = domainChangeUi(notice)
                notices.putIfAbsent(ui.key, ui)
            }
        }
        if (originFor != null) {
            for (pending in pendingDomainChanges(snapshot, originFor)) {
                notices.putIfAbsent(pending.key, pending)
            }
        }

        val storageWarning = snapshot.storageWarning?.let(::storageShortfallUi)
            ?: snapshot.items.firstNotNullOfOrNull { it.storageShortfall }?.let(::storageShortfallUi)

        val summaryText = when {
            total == 0 -> ""
            attentionCount > 0 -> DigUiStrings.summaryWithIssues.format(
                runningCount,
                queuedCount,
                completedCount,
                attentionCount
            )

            else -> DigUiStrings.summary.format(runningCount, queuedCount, completedCount)
        }

        return DigQueueUi(
            items = items,
            total = total,
            runningCount = runningCount,
            queuedCount = queuedCount,
            completedCount = completedCount,
            partialCount = partialCount,
            failedCount = failedCount,
            needsBrowserCount = needsBrowserCount,
            attentionCount = attentionCount,
            running = snapshot.running,
            paused = snapshot.paused,
            activeChapters = snapshot.activeChapters,
            chapterConcurrency = snapshot.chapterConcurrency,
            selectedConcurrency = concurrencyChoice(snapshot.chapterConcurrency),
            concurrencyChoices = CHAPTER_CONCURRENCY_CHOICES,
            summaryText = summaryText,
            badgeText = when {
                total == 0 -> null
                snapshot.running -> DigUiStrings.badgeRunning.format(total)
                else -> DigUiStrings.badge.format(total)
            },
            shortBadgeText = when {
                total == 0 -> null
                snapshot.running -> DigUiStrings.badgeShortRunning.format(total)
                else -> DigUiStrings.badgeShort.format(total)
            },
            storageWarning = storageWarning,
            restoreWarning = snapshot.restoreWarning,
            domainNotice = notices.values.firstOrNull(),
            isEmpty = total == 0
        )
    }

    /**
     * 설정에서 주소가 바뀐 뒤, 완료·취소를 뺀 대기 항목 중 `originAtEnqueue`와 현재 origin이 다른 것을
     * 모아 도메인 변경 안내를 만든다. [originFor]는 파서·대상 키로 지금 설정 origin을 돌려준다.
     */
    fun pendingDomainChanges(
        snapshot: DigQueueSnapshot,
        originFor: (parserId: String, siteTargetKey: String) -> String?
    ): List<DomainChangeUi> {
        val groups = LinkedHashMap<String, MutableList<DigQueueItem>>()
        for (item in snapshot.items) {
            if (item.state == DigItemState.COMPLETED || item.state == DigItemState.CANCELLED) continue
            val targetKey = siteTargetKeyFor(item.parserId)
            val current = originFor(item.parserId, targetKey)?.trim().orEmpty()
            if (current.isEmpty() || item.originAtEnqueue.isEmpty()) continue
            if (isSameOrigin(current, item.originAtEnqueue)) continue
            val key = "${item.parserId}|$targetKey|${item.originAtEnqueue}|$current"
            groups.getOrPut(key) { ArrayList() }.add(item)
        }
        return groups.values.map { list ->
            val first = list.first()
            val targetKey = siteTargetKeyFor(first.parserId)
            val current = originFor(first.parserId, targetKey).orEmpty()
            val label = siteDisplayName(first.parserId)
            DomainChangeUi(
                siteLabel = label,
                siteTargetKey = targetKey,
                oldOrigin = first.originAtEnqueue,
                newOrigin = current,
                affectedItems = list.size,
                message = DigUiStrings.domainChanged.format(
                    label,
                    first.originAtEnqueue,
                    current,
                    list.size
                )
            )
        }
    }

    /** 큐 이벤트 하나를 화면 안내로 바꾼다. */
    fun notice(
        event: DigQueueEvent,
        snapshot: DigQueueSnapshot? = null,
        nowMillis: Long = System.currentTimeMillis()
    ): DigNotice = when (event) {
        is DigQueueEvent.DomainChanged -> DigNotice.DomainChanged(domainChangeUi(event.notice))

        is DigQueueEvent.StorageBlocked -> DigNotice.StorageBlocked(storageShortfallUi(event.shortfall))

        is DigQueueEvent.RestoreWarning -> DigNotice.RestoreWarning(event.message, event.backupPath)

        is DigQueueEvent.MissingReported -> DigNotice.MissingReported(
            url = event.url,
            title = titleFor(snapshot, event.url),
            missing = missingListUi(event.report)
        )

        is DigQueueEvent.BrowserRequired -> {
            val browserUrl = event.challenge.imageUrl
                .ifBlank { event.challenge.chapterUrl }
                .ifBlank { event.url }
            DigNotice.BrowserRequired(
                url = event.url,
                title = titleFor(snapshot, event.url),
                error = ErrorUi.model(event.error, browserUrl = browserUrl),
                browserUrl = ErrorUi.safeBrowserUrl(browserUrl)
            )
        }

        is DigQueueEvent.ItemFinished -> {
            val title = titleFor(snapshot, event.url)
            val item = findItem(snapshot, event.url)
            val text = when (event.state) {
                DigItemState.COMPLETED -> DigUiStrings.finishedCompleted.format(title)
                DigItemState.PARTIAL -> DigUiStrings.finishedPartial.format(
                    title,
                    item?.missingIndices?.size ?: 0
                )

                DigItemState.FAILED -> DigUiStrings.finishedFailed.format(title)
                DigItemState.NEEDS_BROWSER -> DigUiStrings.finishedNeedsBrowser.format(title)
                DigItemState.CANCELLED -> DigUiStrings.finishedCancelled.format(title)
                else -> DigUiStrings.finishedState.format(title, stateLabel(event.state))
            }
            DigNotice.ItemFinished(event.url, title, event.state, text)
        }
    }

    private fun findItem(snapshot: DigQueueSnapshot?, urlOrId: String): DigQueueItem? {
        if (snapshot == null) return null
        val key = urlOrId.trim()
        if (key.isEmpty()) return null
        return snapshot.items.firstOrNull { it.url == key || it.id == key }
    }

    private fun titleFor(snapshot: DigQueueSnapshot?, urlOrId: String): String {
        val title = findItem(snapshot, urlOrId)?.title?.trim().orEmpty()
        if (title.isNotEmpty()) return title
        val host = runCatching { URI(urlOrId).host }.getOrNull()
        return host?.takeIf { it.isNotBlank() } ?: urlOrId
    }
}
