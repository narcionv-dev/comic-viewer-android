package com.kkabi.comicviewer.core.dig

import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.parser.CountSource
import com.kkabi.comicviewer.core.parser.DigImage
import java.io.File

/** 큐 항목의 상태(`AI/specs/P1_IMAGE_DIGGING_PARSER.md` §4.2). */
enum class DigItemState {
    QUEUED,
    EXTRACTING,
    DOWNLOADING,
    WAITING_RETRY,
    PARTIAL,
    COMPLETED,
    FAILED,
    NEEDS_BROWSER,
    PAUSED,
    CANCELLED
}

/** 설정에서 사이트 주소가 바뀌어 대기 중인 항목이 새 주소로 다시 확인된다는 안내. */
data class DomainChangeNotice(
    /** `"쿡마나"` · `"kmana"` · `"마루마루"`. */
    val siteLabel: String,
    /** `comic_cook_page_origin` 등. */
    val siteTargetKey: String,
    val oldOrigin: String,
    val newOrigin: String,
    val affectedItems: Int
)

/** 저장 공간 부족. 화면은 “약 N MB 필요 · 남은 공간 M MB”를 보여 준다. */
data class StorageShortfall(
    val requiredBytes: Long,
    val availableBytes: Long
)

/** 장 수 대조 결과. [missingIndices]는 0부터([DigImage.index]와 같은 셈), 화면 표시는 +1. */
data class MissingImagesReport(
    val expected: Int?,
    val collected: Int,
    val missingIndices: List<Int>,
    val pageDisplayed: Int? = null
)

/**
 * 큐 항목의 화면용 스냅샷 — 불변 값. 빠르게 변하면 통째로 새 리스트를 발행한다.
 *
 * [percent]는 `expectedImages`를 알 때만 0~100이고 모르면 null(화면은 불확정 진행 + “N장 수집됨”).
 */
data class DigQueueItem(
    val id: String,
    /** `ApiSettings` 치환 뒤 요청 주소. */
    val url: String,
    val parserId: String,
    val title: String,
    val seriesTitle: String?,
    val state: DigItemState,
    val expectedImages: Int?,
    /** 지금까지 찾은 이미지 수(불확정 표시용). */
    val collectedImages: Int,
    val verifiedImages: Int,
    val missingIndices: List<Int>,
    val percent: Int?,
    /** 429 등 대기 중이면 그 시각(밀리초). */
    val waitUntilMillis: Long?,
    val retryCount: Int,
    /** P0-2 분류 그대로. 화면은 `ErrorUiModel.model()`에 넘긴다. */
    val error: ViewerError?,
    /** 있으면 「브라우저로 열기」. */
    val browser: BrowserChallenge?,
    val missing: MissingImagesReport?,
    val domainNotice: DomainChangeNotice?,
    /** 기대 장 수 출처(`API_COUNT`·`PAGE_DISPLAYED`·`UNKNOWN`). */
    val expectedCountSource: CountSource = CountSource.UNKNOWN,
    /** 큐에 넣을 때의 사이트 origin(도메인 변경 감지용). */
    val originAtEnqueue: String = "",
    /** 시작 전 저장 공간이 부족해 멈춘 경우 그 값. */
    val storageShortfall: StorageShortfall? = null
) {
    /** 1부터 세는 페이지 번호 목록(화면 표시용). `missingIndices`는 0부터다. */
    val missingPageNumbers: List<Int> get() = missingIndices.map { it + 1 }
}

/** 큐 전체 스냅샷. */
data class DigQueueSnapshot(
    val items: List<DigQueueItem>,
    val running: Boolean,
    val paused: Boolean,
    val activeChapters: Int,
    /** 기본 2, 1~3. */
    val chapterConcurrency: Int,
    val storageWarning: StorageShortfall? = null,
    /** 복원 중 깨진 `queue_v1.json`을 백업하고 빈 큐로 시작했을 때의 안내. */
    val restoreWarning: String? = null
)

/** 큐가 화면(ui)에 알리는 사건. */
sealed interface DigQueueEvent {
    data class DomainChanged(val notice: DomainChangeNotice) : DigQueueEvent
    data class StorageBlocked(val shortfall: StorageShortfall) : DigQueueEvent
    data class MissingReported(val url: String, val report: MissingImagesReport) : DigQueueEvent
    data class BrowserRequired(val url: String, val challenge: BrowserChallenge, val error: ViewerError) : DigQueueEvent
    data class ItemFinished(val url: String, val state: DigItemState) : DigQueueEvent
    data class RestoreWarning(val message: String, val backupPath: String?) : DigQueueEvent
}

/**
 * 회차 단위 큐 등록 요청.
 *
 * [images]가 없으면 큐가 [com.kkabi.comicviewer.core.parser.SiteParserRegistry]의 파서로 추출한다.
 * 기존 [ComicChapter]가 있으면 [chapter]로 넘겨도 된다(이미지·제목·이전/다음 화를 그대로 쓴다).
 */
data class DigEnqueueRequest(
    /** 회차 페이지 주소(설정 도메인으로 치환 가능한 원본). */
    val url: String,
    val title: String? = null,
    val seriesTitle: String? = null,
    /** 지정하지 않으면 주소로 파서를 고른다. */
    val parserId: String? = null,
    /** 이미 뽑아 둔 이미지 목록(없으면 큐가 파서로 추출). */
    val images: List<DigImage>? = null,
    val expectedCount: Int? = null,
    val expectedCountSource: CountSource = CountSource.UNKNOWN,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val workId: String? = null,
    val episodeId: String? = null,
    /** 기존 [ComicChapter]를 그대로 넘기는 경우(images·title 대체). */
    val chapter: ComicChapter? = null
)

/** 중복 회차를 건너뛴 이유. */
enum class SkippedReason { DUPLICATE_IN_QUEUE, ALREADY_COMPLETED }

data class EnqueueSkipped(val url: String, val reason: SkippedReason)

data class EnqueueResult(
    val enqueued: List<DigQueueItem>,
    val skipped: List<EnqueueSkipped>
)

/** 시작 전 저장 공간 확인(§3.3). 테스트는 가짜 구현을 끼운다. */
fun interface StorageSpaceChecker {
    fun availableBytes(dir: File): Long

    companion object {
        val AlwaysAvailable: StorageSpaceChecker = StorageSpaceChecker { Long.MAX_VALUE }

        /** 기기의 `StatFs(rootDir.path).availableBytes`. 실패하면 모른다고 보고 통과시킨다. */
        fun android(): StorageSpaceChecker = StorageSpaceChecker { dir ->
            runCatching { android.os.StatFs(dir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        }
    }
}
