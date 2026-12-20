package com.kkabi.comicviewer.ui.dig

import com.kkabi.comicviewer.core.dig.DigDownloadQueue
import com.kkabi.comicviewer.core.dig.DigItemState
import com.kkabi.comicviewer.core.dig.DigQueueEvent
import com.kkabi.comicviewer.core.dig.DigQueueItem
import com.kkabi.comicviewer.core.dig.DigQueueSnapshot
import com.kkabi.comicviewer.core.dig.DomainChangeNotice
import com.kkabi.comicviewer.core.dig.MissingImagesReport
import com.kkabi.comicviewer.core.dig.StorageShortfall
import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import com.kkabi.comicviewer.core.parser.CountSource
import com.kkabi.comicviewer.core.parser.SiteParserRegistry
import com.kkabi.comicviewer.download.DownloadCenter
import com.kkabi.comicviewer.download.DownloadSnapshot
import com.kkabi.comicviewer.download.DownloadSnapshots
import com.kkabi.comicviewer.ui.error.ErrorUi
import com.kkabi.comicviewer.ui.i18n.DigUiStrings
import com.kkabi.comicviewer.ui.i18n.ErrorUiStrings
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P1 다운로드 큐 UI(`DigUiModel`·`DigUiStrings`·`DigQueueSheet`)의 순수 로직과 컴파일 연결 계약을
 * JVM에서 고정한다.
 *
 * Android 런타임(Compose 렌더링·WebView·Context)이 필요한 실제 표시는 실행하지 않고,
 * 컴파일된 클래스에서 `DownloadCenter.digQueue`·`ReaderViewModel`·홈/뷰어 연결·누수 계약을 확인한다.
 */
class DigUiModelTest {

    // ---------------------------------------------------------------- 도우미

    private fun item(
        id: String = "cookmana:detail/1",
        url: String = "https://cookmana.com/detail/1",
        parserId: String = "cookmana",
        title: String = "1화",
        state: DigItemState = DigItemState.QUEUED,
        expected: Int? = null,
        collected: Int = 0,
        verified: Int = 0,
        missing: List<Int> = emptyList(),
        percent: Int? = null,
        waitUntil: Long? = null,
        retryCount: Int = 0,
        error: ViewerError? = null,
        browser: BrowserChallenge? = null,
        missingReport: MissingImagesReport? = null,
        domainNotice: DomainChangeNotice? = null,
        originAtEnqueue: String = "https://cookmana.com",
        storageShortfall: StorageShortfall? = null
    ) = DigQueueItem(
        id = id,
        url = url,
        parserId = parserId,
        title = title,
        seriesTitle = null,
        state = state,
        expectedImages = expected,
        collectedImages = collected,
        verifiedImages = verified,
        missingIndices = missing,
        percent = percent,
        waitUntilMillis = waitUntil,
        retryCount = retryCount,
        error = error,
        browser = browser,
        missing = missingReport,
        domainNotice = domainNotice,
        expectedCountSource = if (expected != null) CountSource.API_COUNT else CountSource.UNKNOWN,
        originAtEnqueue = originAtEnqueue,
        storageShortfall = storageShortfall
    )

    private fun snapshot(
        items: List<DigQueueItem>,
        running: Boolean = items.any {
            it.state == DigItemState.EXTRACTING || it.state == DigItemState.DOWNLOADING ||
                it.state == DigItemState.WAITING_RETRY || it.state == DigItemState.QUEUED
        },
        paused: Boolean = false,
        activeChapters: Int = 0,
        chapterConcurrency: Int = 2,
        storageWarning: StorageShortfall? = null,
        restoreWarning: String? = null
    ) = DigQueueSnapshot(
        items = items,
        running = running,
        paused = paused,
        activeChapters = activeChapters,
        chapterConcurrency = chapterConcurrency,
        storageWarning = storageWarning,
        restoreWarning = restoreWarning
    )

    private fun viewerError(
        category: ViewerErrorCategory = ViewerErrorCategory.AUTH_OR_CAPTCHA,
        retryable: Boolean = false,
        suggestedWaitMs: Long? = null,
        causeCode: String? = null,
        httpStatus: Int? = null,
        scope: ViewerErrorScope = ViewerErrorScope.CHAPTER_IMAGE,
        host: String? = "img.example.com"
    ) = ViewerError(
        category = category,
        retryable = retryable,
        suggestedWaitMs = suggestedWaitMs,
        safeSummary = "요약",
        causeCode = causeCode,
        httpStatus = httpStatus,
        scope = scope,
        host = host
    )

    // ---------------------------------------------------------------- 진행률: 확정 / 불확정

    @Test
    fun `기대 장 수를 알면 확정 진행률과 장 수를 보여 준다`() {
        val ui = DigUiModel.toItemUi(
            item(state = DigItemState.DOWNLOADING, expected = 48, collected = 48, verified = 12, percent = 25)
        )
        assertEquals("12/48장", ui.progressText)
        assertEquals(25, ui.progressPercent)
        assertFalse(ui.progressIndefinite)
        assertFalse(ui.isCompleted)
        assertTrue(ui.isActive)
    }

    @Test
    fun `percent가 비어 있어도 기대 장 수가 있으면 verified로 확정 진행률을 계산한다`() {
        val ui = DigUiModel.toItemUi(
            item(state = DigItemState.DOWNLOADING, expected = 48, collected = 48, verified = 12, percent = null)
        )
        assertEquals(25, ui.progressPercent)
        assertEquals("12/48장", ui.progressText)
    }

    @Test
    fun `기대 장 수를 모르면 불확정 진행과 N장 수집됨을 보여 준다`() {
        val ui = DigUiModel.toItemUi(
            item(state = DigItemState.DOWNLOADING, expected = null, collected = 12, verified = 10, percent = null)
        )
        assertEquals("12장 수집됨", ui.progressText)
        assertNull(ui.progressPercent)
        assertTrue(ui.progressIndefinite)
    }

    @Test
    fun `이미지 목록을 찾는 중에는 불확정 안내를 보여 준다`() {
        val ui = DigUiModel.toItemUi(item(state = DigItemState.EXTRACTING))
        assertEquals(DigUiStrings.progressExtracting, ui.progressText)
        assertTrue(ui.progressIndefinite)
        assertNull(ui.progressPercent)
        assertEquals(DigUiStrings.stateExtracting, ui.stateLabel)
    }

    // ---------------------------------------------------------------- 부분 완료 · 누락 장

    @Test
    fun `부분 완료는 완료가 아니라 일부 완료로 표시하고 누락 장을 1부터 센다`() {
        val missing = listOf(2, 16, 32, 33, 34, 39, 45)
        val ui = DigUiModel.toItemUi(
            item(
                state = DigItemState.PARTIAL,
                expected = 48,
                collected = 48,
                verified = 41,
                missing = missing,
                missingReport = MissingImagesReport(expected = 48, collected = 48, missingIndices = missing, pageDisplayed = 48)
            )
        )
        assertTrue(ui.isPartial)
        assertFalse("부분 완료를 완료로 표시하면 안 돼요", ui.isCompleted)
        assertEquals("일부 완료 41/48장 · 누락 7장", ui.progressText)
        assertEquals(listOf(3, 17, 33, 34, 35, 40, 46), ui.missingPageNumbers)
        assertEquals("누락 장: 3, 17, 33, 34, 35, 40, 46 (7장)", ui.missingText)
        assertTrue(ui.canRetryMissing)
        assertTrue(ui.canRetry)
        assertEquals(DigUiStrings.statePartial, ui.stateLabel)
    }

    @Test
    fun `기대 장 수가 없는 부분 완료도 누락 장 수를 보여 준다`() {
        val ui = DigUiModel.toItemUi(
            item(state = DigItemState.PARTIAL, expected = null, collected = 7, verified = 5, missing = listOf(2, 6))
        )
        assertEquals("일부 완료 5장 저장 · 누락 2장", ui.progressText)
        assertEquals(listOf(3, 7), ui.missingPageNumbers)
        assertTrue(ui.isPartial)
        assertFalse(ui.isCompleted)
    }

    @Test
    fun `페이지 표시 장 수가 더 크면 누락 보고를 함께 남긴다`() {
        val ui = DigUiModel.toItemUi(
            item(
                state = DigItemState.PARTIAL,
                expected = 48,
                collected = 48,
                verified = 41,
                missing = listOf(0),
                missingReport = MissingImagesReport(
                    expected = 48,
                    collected = 48,
                    missingIndices = listOf(0),
                    pageDisplayed = 50
                )
            )
        )
        assertEquals("페이지에는 50장으로 보이는데 48장만 찾음", ui.missingPageMismatchText)
    }

    @Test
    fun `받는 도중의 missingIndices는 누락 장 목록으로 보여 주지 않는다`() {
        // core는 DOWNLOADING 중에도 아직 받지 않은 인덱스를 missingIndices에 넣는다.
        val ui = DigUiModel.toItemUi(
            item(state = DigItemState.DOWNLOADING, expected = 48, collected = 48, verified = 10, missing = (10 until 48).toList())
        )
        assertNull(ui.missingText)
        assertTrue(ui.missingPageNumbers.isEmpty())
        assertFalse(ui.canRetryMissing)
        assertEquals("10/48장", ui.progressText)
    }

    @Test
    fun `완료 항목은 저장됨으로 표시하고 누락 재시도를 제공하지 않는다`() {
        val ui = DigUiModel.toItemUi(item(state = DigItemState.COMPLETED, expected = 48, collected = 48, verified = 48, percent = 100))
        assertTrue(ui.isCompleted)
        assertFalse(ui.isPartial)
        assertEquals("48장 저장됨", ui.progressText)
        assertEquals(100, ui.progressPercent)
        assertTrue(ui.canRemove)
        assertFalse(ui.canRetry)
        assertFalse(ui.canRetryMissing)
        assertFalse(ui.canCancel)
    }

    // ---------------------------------------------------------------- 429 대기 · 오류 모델

    @Test
    fun `재시도 대기 항목은 남은 시간을 초로 표시한다`() {
        val now = 1_000_000L
        val ui = DigUiModel.toItemUi(
            item(state = DigItemState.WAITING_RETRY, expected = 48, verified = 12, collected = 48, waitUntil = now + 4_000L),
            nowMillis = now
        )
        assertEquals("약 4초 후 재시도 권장", ui.waitText)
        assertEquals("12/48장", ui.progressText)
        assertEquals(DigUiStrings.stateWaitingRetry, ui.stateLabel)

        val passed = DigUiModel.toItemUi(
            item(state = DigItemState.WAITING_RETRY, expected = 48, verified = 12, waitUntil = now - 1L),
            nowMillis = now
        )
        assertEquals(DigUiStrings.retrySoon, passed.waitText)
    }

    @Test
    fun `차단 오류는 ErrorUiModel과 브라우저 주소로 연결된다`() {
        val error = ErrorClassifier.classifyHttp(
            statusCode = 403,
            url = "https://img.example.com/001.jpg",
            bodyHint = "please solve captcha",
            scope = ViewerErrorScope.CHAPTER_IMAGE
        )
        val challenge = BrowserChallenge(
            chapterUrl = "https://cookmana.com/detail/1",
            imageUrl = "https://img.example.com/001.jpg",
            host = "img.example.com",
            reason = "captcha",
            retryToken = "t1"
        )
        val ui = DigUiModel.toItemUi(
            item(
                state = DigItemState.NEEDS_BROWSER,
                expected = 48,
                collected = 48,
                verified = 0,
                error = error,
                browser = challenge
            )
        )
        assertNotNull(ui.error)
        assertEquals(error.category, ui.error?.category)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, ui.error?.scope)
        assertTrue(ui.showErrorCard)
        assertTrue(ui.showBrowser)
        assertEquals("https://img.example.com/001.jpg", ui.browserUrl)
        assertEquals("https://img.example.com/001.jpg", ui.error?.browserUrl)
        assertTrue(ui.error?.diagnostics?.startsWith(ErrorUiStrings.diagHeader) == true)
        assertTrue(ui.canRetry)
        assertEquals(DigUiStrings.stateNeedsBrowser, ui.stateLabel)
    }

    @Test
    fun `실패 오류는 ErrorUiModel의 재시도 가능 여부를 그대로 담는다`() {
        val retryable = DigUiModel.toItemUi(
            item(
                state = DigItemState.FAILED,
                expected = 48,
                collected = 48,
                verified = 0,
                error = viewerError(category = ViewerErrorCategory.CONNECTION_FAILED, retryable = true)
            )
        )
        assertTrue(retryable.showErrorCard)
        assertEquals(true, retryable.error?.showRetry)
        assertEquals(ErrorUiStrings.imageCopy[ViewerErrorCategory.CONNECTION_FAILED]?.title, retryable.error?.title)
        assertFalse(retryable.showBrowser)

        val permanent = DigUiModel.toItemUi(
            item(
                state = DigItemState.FAILED,
                error = viewerError(category = ViewerErrorCategory.NOT_FOUND, retryable = false)
            )
        )
        assertTrue(permanent.showErrorCard)
        assertEquals(false, permanent.error?.showRetry)
        // 큐 항목은 언제든 수동 재시도(queue.retry)할 수 있다.
        assertTrue(permanent.canRetry)
    }

    @Test
    fun `오류가 없으면 오류 카드와 브라우저 버튼이 없다`() {
        val ui = DigUiModel.toItemUi(item(state = DigItemState.QUEUED))
        assertNull(ui.error)
        assertFalse(ui.showErrorCard)
        assertFalse(ui.showBrowser)
        assertNull(ui.browserUrl)
        assertNull(ui.errorDetail)
    }

    @Test
    fun `부분 완료에서는 오류 카드를 띄우지 않고 누락 장 버튼으로 이어 준다`() {
        val ui = DigUiModel.toItemUi(
            item(
                state = DigItemState.PARTIAL,
                expected = 10,
                collected = 10,
                verified = 8,
                missing = listOf(1, 4),
                error = viewerError(category = ViewerErrorCategory.SERVER_ERROR, retryable = true)
            )
        )
        assertFalse(ui.showErrorCard)
        assertNotNull(ui.error)
        assertTrue(ui.canRetryMissing)
        assertEquals(listOf(2, 5), ui.missingPageNumbers)
    }

    // ---------------------------------------------------------------- 동시성 2~3

    @Test
    fun `회차 동시성 선택지는 2와 3이고 범위를 잘라 맞춘다`() {
        assertEquals(listOf(2, 3), DigUiModel.CHAPTER_CONCURRENCY_CHOICES)
        assertEquals(2, DigUiModel.concurrencyChoice(1))
        assertEquals(2, DigUiModel.concurrencyChoice(2))
        assertEquals(3, DigUiModel.concurrencyChoice(3))
        assertEquals(3, DigUiModel.concurrencyChoice(9))
        assertEquals("동시 2화", DigUiModel.concurrencyLabel(2))
        assertEquals("동시 3화", DigUiModel.concurrencyLabel(3))

        val ui = DigUiModel.toUi(snapshot(emptyList(), running = false, chapterConcurrency = 3))
        assertEquals(3, ui.selectedConcurrency)
        assertEquals(listOf(2, 3), ui.concurrencyChoices)
        assertEquals(3, ui.chapterConcurrency)
    }

    // ---------------------------------------------------------------- 도메인 변경 안내

    @Test
    fun `도메인 변경 안내는 사이트 이름과 옛 주소와 새 주소와 영향 회차 수를 보여 준다`() {
        val notice = DomainChangeNotice(
            siteLabel = "cookmana",
            siteTargetKey = "comic_cook_page_origin",
            oldOrigin = "https://cookmana.com",
            newOrigin = "https://cook-new.example.com",
            affectedItems = 2
        )
        val ui = DigUiModel.domainChangeUi(notice)
        assertEquals("쿡마나", ui.siteLabel)
        assertEquals("https://cookmana.com", ui.oldOrigin)
        assertEquals("https://cook-new.example.com", ui.newOrigin)
        assertEquals(2, ui.affectedItems)
        assertEquals(
            "쿡마나 주소가 https://cookmana.com → https://cook-new.example.com로 바뀌었습니다. 대기 중인 2화는 새 주소로 다시 확인합니다.",
            ui.message
        )
        assertEquals(DigUiStrings.domainContinue, ui.continueLabel)
        assertEquals(DigUiStrings.domainLater, ui.laterLabel)

        val kmana = DigUiModel.domainChangeUi(notice.copy(siteLabel = "kmana", siteTargetKey = "comic_k_page_origin"))
        assertEquals("K만화", kmana.siteLabel)
        assertTrue(kmana.message.startsWith("K만화 주소가"))
    }

    @Test
    fun `도메인 변경 이벤트는 화면 안내로 바뀌고 항목에도 실린다`() {
        val notice = DomainChangeNotice(
            siteLabel = "marumaru",
            siteTargetKey = "novel_site_origin",
            oldOrigin = "https://marumaru118.com",
            newOrigin = "https://maru-new.example.com",
            affectedItems = 1
        )
        val digItem = item(
            id = "marumaru:webtoon/1/2",
            url = "https://marumaru118.com/webtoon/1/2",
            parserId = "marumaru",
            title = "2화",
            state = DigItemState.PARTIAL,
            domainNotice = notice,
            originAtEnqueue = "https://marumaru118.com"
        )
        val ui = DigUiModel.toUi(snapshot(listOf(digItem)))
        assertNotNull(ui.domainNotice)
        assertEquals("마루마루", ui.domainNotice?.siteLabel)
        assertEquals("마루마루 주소가 https://marumaru118.com → https://maru-new.example.com로 바뀌었습니다. 대기 중인 1화는 새 주소로 다시 확인합니다.", ui.domainNotice?.message)
        assertEquals("마루마루", ui.items.first().domainNotice?.siteLabel)

        val event = DigUiModel.notice(DigQueueEvent.DomainChanged(notice), snapshot(listOf(digItem)))
        assertTrue(event is DigNotice.DomainChanged)
        assertEquals("마루마루", (event as DigNotice.DomainChanged).domain.siteLabel)
    }

    @Test
    fun `설정 origin이 바뀌면 대기 항목만 모아 도메인 변경 안내를 만든다`() {
        val pending = item(
            id = "cookmana:detail/1",
            state = DigItemState.PARTIAL,
            originAtEnqueue = "https://cookmana.com"
        )
        val completed = item(
            id = "cookmana:detail/2",
            url = "https://cookmana.com/detail/2",
            state = DigItemState.COMPLETED,
            originAtEnqueue = "https://cookmana.com"
        )
        val alreadyNew = item(
            id = "cookmana:detail/3",
            url = "https://cook-new.example.com/detail/3",
            state = DigItemState.QUEUED,
            originAtEnqueue = "https://cook-new.example.com"
        )
        val snap = snapshot(listOf(pending, completed, alreadyNew))
        val notices = DigUiModel.pendingDomainChanges(snap) { parserId, _ ->
            if (parserId == "cookmana") "https://cook-new.example.com" else null
        }
        assertEquals(1, notices.size)
        assertEquals(1, notices.first().affectedItems)
        assertEquals("https://cookmana.com", notices.first().oldOrigin)
        assertEquals("https://cook-new.example.com", notices.first().newOrigin)
        assertEquals("comic_cook_page_origin", notices.first().siteTargetKey)

        val ui = DigUiModel.toUi(snap) { parserId, _ ->
            if (parserId == "cookmana") "https://cook-new.example.com" else null
        }
        assertNotNull(ui.domainNotice)
        assertEquals("쿡마나", ui.domainNotice?.siteLabel)
    }

    // ---------------------------------------------------------------- 저장 공간 부족 안내

    @Test
    fun `저장 공간 부족은 필요한 MB와 남은 MB를 보여 준다`() {
        val mb = 1024L * 1024L
        assertEquals(0L, DigUiModel.bytesToMb(0L))
        assertEquals(1L, DigUiModel.bytesToMb(1L))
        assertEquals(1L, DigUiModel.bytesToMb(mb))
        assertEquals(2L, DigUiModel.bytesToMb(mb + 1L))

        val shortfall = StorageShortfall(requiredBytes = 30L * mb, availableBytes = 12L * mb)
        val ui = DigUiModel.storageShortfallUi(shortfall)
        assertEquals(30L, ui.requiredMb)
        assertEquals(12L, ui.availableMb)
        assertEquals("저장 공간이 부족합니다. 약 30 MB 필요 · 남은 공간 12 MB", ui.message)
        assertEquals(DigUiStrings.storageResume, ui.resumeLabel)

        val blocked = DigUiModel.notice(DigQueueEvent.StorageBlocked(shortfall))
        assertTrue(blocked is DigNotice.StorageBlocked)
        assertEquals(ui.message, (blocked as DigNotice.StorageBlocked).shortfall.message)
    }

    @Test
    fun `스냅샷의 저장 공간 경고와 항목의 부족 정보가 화면 모델에 실린다`() {
        val shortfall = StorageShortfall(requiredBytes = 20L * 1024L * 1024L, availableBytes = 3L * 1024L * 1024L)
        val itemWithShortfall = item(state = DigItemState.PAUSED, expected = 10, verified = 2, storageShortfall = shortfall)
        val ui = DigUiModel.toUi(snapshot(listOf(itemWithShortfall), storageWarning = shortfall, paused = true))
        assertEquals("저장 공간이 부족합니다. 약 20 MB 필요 · 남은 공간 3 MB", ui.storageWarning?.message)
        assertEquals("저장 공간이 부족합니다. 약 20 MB 필요 · 남은 공간 3 MB", ui.items.first().storageShortfall?.message)
        assertEquals(DigUiStrings.statePausedStorage, ui.items.first().progressText)
        assertTrue(ui.paused)
    }

    // ---------------------------------------------------------------- 나머지 이벤트 안내

    @Test
    fun `복원 경고와 누락 보고와 브라우저 필요와 종료 이벤트가 화면 안내로 바뀐다`() {
        val snapItem = item(
            id = "cookmana:detail/1",
            title = "12화",
            state = DigItemState.PARTIAL,
            expected = 10,
            collected = 8,
            verified = 6,
            missing = listOf(1, 4)
        )
        val snap = snapshot(listOf(snapItem))

        val restore = DigUiModel.notice(DigQueueEvent.RestoreWarning("큐 상태 파일이 손상됐어요.", "queue_v1.json.broken-1"), snap)
        assertTrue(restore is DigNotice.RestoreWarning)
        assertEquals("queue_v1.json.broken-1", (restore as DigNotice.RestoreWarning).backupPath)

        val report = MissingImagesReport(expected = 10, collected = 8, missingIndices = listOf(1, 4), pageDisplayed = 12)
        val missing = DigUiModel.notice(DigQueueEvent.MissingReported("https://cookmana.com/detail/1", report), snap)
        assertTrue(missing is DigNotice.MissingReported)
        val missingNotice = missing as DigNotice.MissingReported
        assertEquals("12화", missingNotice.title)
        assertEquals(listOf(2, 5), missingNotice.missing.pageNumbers)
        assertEquals("누락 장: 2, 5 (2장)", missingNotice.missing.text)
        assertEquals("페이지에는 12장으로 보이는데 8장만 찾음", missingNotice.missing.pageMismatchText)

        val error = viewerError(category = ViewerErrorCategory.AUTH_OR_CAPTCHA, causeCode = "CAPTCHA")
        val challenge = BrowserChallenge(
            chapterUrl = "https://cookmana.com/detail/1",
            imageUrl = "https://img.example.com/003.jpg",
            host = "img.example.com",
            reason = "captcha",
            retryToken = "t1"
        )
        val browser = DigUiModel.notice(
            DigQueueEvent.BrowserRequired("https://cookmana.com/detail/1", challenge, error),
            snap
        )
        assertTrue(browser is DigNotice.BrowserRequired)
        val browserNotice = browser as DigNotice.BrowserRequired
        assertEquals("12화", browserNotice.title)
        assertTrue(browserNotice.error.showBrowser)
        assertEquals("https://img.example.com/003.jpg", browserNotice.browserUrl)

        val finished = DigUiModel.notice(DigQueueEvent.ItemFinished("https://cookmana.com/detail/1", DigItemState.PARTIAL), snap)
        assertTrue(finished is DigNotice.ItemFinished)
        assertEquals("12화 일부 완료 · 누락 2장", (finished as DigNotice.ItemFinished).text)

        val completed = DigUiModel.notice(DigQueueEvent.ItemFinished("https://cookmana.com/detail/1", DigItemState.COMPLETED), snap)
        assertEquals("12화 저장 완료", (completed as DigNotice.ItemFinished).text)

        val failed = DigUiModel.notice(DigQueueEvent.ItemFinished("https://cookmana.com/detail/1", DigItemState.FAILED), snap)
        assertEquals("12화 저장 실패", (failed as DigNotice.ItemFinished).text)
    }

    // ---------------------------------------------------------------- 큐 요약 · 제어 가능 상태

    @Test
    fun `큐 요약과 배지는 진행 중과 확인 필요 항목을 구분한다`() {
        val snap = snapshot(
            listOf(
                item(id = "a", title = "1화", state = DigItemState.DOWNLOADING, expected = 48, verified = 12, percent = 25),
                item(id = "b", title = "2화", state = DigItemState.PARTIAL, expected = 48, verified = 41, missing = listOf(0)),
                item(id = "c", title = "3화", state = DigItemState.QUEUED)
            ),
            running = true,
            chapterConcurrency = 2
        )
        val ui = DigUiModel.toUi(snap)
        assertEquals(3, ui.total)
        assertEquals(1, ui.runningCount)
        assertEquals(1, ui.queuedCount)
        assertEquals(0, ui.completedCount)
        assertEquals(1, ui.partialCount)
        assertEquals(1, ui.attentionCount)
        assertFalse(ui.isEmpty)
        assertEquals("저장 큐 3·받는 중", ui.badgeText)
        assertEquals("큐 3·받는 중", ui.shortBadgeText)
        assertEquals("받는 중 1화 · 대기 1화 · 완료 0화 · 확인 필요 1화", ui.summaryText)
        assertTrue(ui.running)

        val empty = DigUiModel.toUi(snapshot(emptyList(), running = false))
        assertTrue(empty.isEmpty)
        assertNull(empty.badgeText)
        assertNull(empty.shortBadgeText)
        assertEquals("", empty.summaryText)
    }

    @Test
    fun `항목 상태별로 가능한 제어 버튼을 정한다`() {
        val queued = DigUiModel.toItemUi(item(state = DigItemState.QUEUED))
        assertTrue(queued.canCancel)
        assertFalse(queued.canRemove)
        assertFalse(queued.canRetry)

        val downloading = DigUiModel.toItemUi(item(state = DigItemState.DOWNLOADING, expected = 10, verified = 3))
        assertTrue(downloading.canCancel)
        assertFalse(downloading.canRemove)

        val paused = DigUiModel.toItemUi(item(state = DigItemState.PAUSED, expected = 10, verified = 3))
        assertTrue(paused.canCancel)
        assertTrue(paused.canRemove)

        val failed = DigUiModel.toItemUi(item(state = DigItemState.FAILED, error = viewerError(category = ViewerErrorCategory.SERVER_ERROR)))
        assertTrue(failed.canRetry)
        assertTrue(failed.canRemove)
        assertFalse(failed.canCancel)

        val needsBrowser = DigUiModel.toItemUi(item(state = DigItemState.NEEDS_BROWSER, error = viewerError()))
        assertTrue(needsBrowser.canRetry)
        assertTrue(needsBrowser.showBrowser)

        val cancelled = DigUiModel.toItemUi(item(state = DigItemState.CANCELLED))
        assertTrue(cancelled.canRetry)
        assertTrue(cancelled.canRemove)

        val partial = DigUiModel.toItemUi(
            item(state = DigItemState.PARTIAL, expected = 10, verified = 8, missing = listOf(1, 4))
        )
        assertTrue(partial.canRetryMissing)
        assertTrue(partial.canRetry)
        assertTrue(partial.canRemove)
        assertFalse(partial.canCancel)
    }

    @Test
    fun `복원 경고 문구는 스냅샷에서 그대로 화면 모델에 실린다`() {
        val ui = DigUiModel.toUi(snapshot(emptyList(), running = false, restoreWarning = "큐 상태 파일이 손상돼 백업하고 빈 큐로 시작했어요."))
        assertEquals("큐 상태 파일이 손상돼 백업하고 빈 큐로 시작했어요.", ui.restoreWarning)
    }

    // ---------------------------------------------------------------- 문자열

    @Test
    fun `DigUiStrings는 빈 문구가 없고 큐 UI 필수 문구를 담는다`() {
        val values = DigUiStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(DigUiStrings) as String }
        assertTrue(values.isNotEmpty())
        assertTrue("빈 문구가 있어요", values.none { it.isBlank() })
        assertEquals("저장 큐", DigUiStrings.queueTitle)
        assertEquals("누락 장 다시 받기", DigUiStrings.retryMissing)
        assertEquals("새 주소로 계속", DigUiStrings.domainContinue)
        assertEquals("나중에", DigUiStrings.domainLater)
        assertEquals("공간 확보 후 다시 시작", DigUiStrings.storageResume)
        assertTrue(DigUiStrings.progressIndefinite.contains("%d"))
        assertTrue(DigUiStrings.partialWithExpected.contains("누락"))
        assertTrue(DigUiStrings.domainChanged.contains("→"))
        assertTrue(DigUiStrings.storageShortfall.contains("MB"))
    }

    @Test
    fun `UiStrings는 수정하지 않고 DigUiStrings만 별도 파일로 컴파일된다`() {
        val uiStrings = compiledTexts("com/kkabi/comicviewer/ui/i18n", "UiStrings")
        assertFalse("UiStrings에 새 큐 문구가 들어가면 안 돼요", uiStrings.contains(DigUiStrings.queueTitle))
        assertFalse("UiStrings에 새 큐 문구가 들어가면 안 돼요", uiStrings.contains(DigUiStrings.retryMissing))
        val dig = compiledTexts("com/kkabi/comicviewer/ui/i18n", "DigUiStrings")
        assertTrue(dig.contains(DigUiStrings.queueTitle))
        assertTrue(dig.contains(DigUiStrings.retryMissing))
    }

    // ---------------------------------------------------------------- DownloadCenter · 스냅샷 연결

    @Test
    fun `DownloadSnapshots는 P1 저장 큐를 DIG_QUEUE 알림으로 요약한다`() {
        val snap = snapshot(
            listOf(
                item(id = "a", title = "12화", state = DigItemState.DOWNLOADING, expected = 48, collected = 48, verified = 12, percent = 25)
            ),
            running = true,
            chapterConcurrency = 2
        )
        val summary = DownloadSnapshots.of(null, null, emptyMap(), snap)
        assertEquals(DownloadSnapshot.Kind.DIG_QUEUE, summary.kind)
        assertEquals("저장 큐", summary.title)
        assertTrue(summary.active)
        assertTrue(summary.detail.contains("0/1화"))
        assertTrue(summary.detail.contains("지금 '12화'"))
        assertTrue(summary.detail.contains("12/48장"))
        assertEquals(25, summary.percent)

        val idle = DownloadSnapshots.of(null, null, emptyMap(), snapshot(emptyList(), running = false))
        assertEquals(DownloadSnapshot.Kind.NONE, idle.kind)
        assertFalse(idle.active)
    }

    @Test
    fun `DownloadCenter는 digQueue와 siteParsers를 노출하고 큐 제어 메서드를 갖는다`() {
        assertEquals(DigDownloadQueue::class.java, DownloadCenter::class.java.getMethod("getDigQueue").returnType)
        assertEquals(SiteParserRegistry::class.java, DownloadCenter::class.java.getMethod("getSiteParsers").returnType)
        for (name in listOf(
            "enqueueDig", "pauseDigQueue", "resumeDigQueue", "setDigChapterConcurrency",
            "cancelDigItem", "retryDigItem", "retryMissingDigItem", "removeDigItem",
            "reportDigImageDecodeFailure"
        )) {
            assertTrue("DownloadCenter에 누락: $name", DownloadCenter::class.java.methods.any { it.name == name })
        }
        val text = compiledTexts("com/kkabi/comicviewer/download", "DownloadCenter")
        for (needle in listOf(
            "DigDownloadQueue", "DigQueueSnapshot", "DigEnqueueRequest", "SiteParserRegistry",
            "getDigQueue", "pauseDigQueue", "resumeDigQueue", "retryDigItem", "retryMissingDigItem",
            "removeDigItem", "reportDigImageDecodeFailure", "setDigChapterConcurrency"
        )) {
            assertTrue("컴파일된 DownloadCenter에 누락: $needle", text.contains(needle))
        }
        assertFalse("Activity 참조 없음", text.contains("Landroid/app/Activity;"))
        assertFalse("GlobalScope 없음", text.contains("GlobalScope"))
    }

    @Test
    fun `DigDownloadQueue는 상태 흐름과 제어 API를 그대로 공개한다`() {
        val cls = DigDownloadQueue::class.java
        assertEquals(StateFlow::class.java, cls.getMethod("getSnapshot").returnType)
        assertEquals(SharedFlow::class.java, cls.getMethod("getEvents").returnType)
        val methods = cls.methods.map { it.name }.toSet()
        for (name in listOf(
            "enqueue", "pause", "resume", "cancel", "retry", "retryMissing", "remove",
            "reportImageDecodeFailure", "setChapterConcurrency", "item", "awaitIdle", "close"
        )) {
            assertTrue("DigDownloadQueue에 누락: $name", methods.contains(name))
        }
    }

    // ---------------------------------------------------------------- 화면 연결 · 누수 계약

    @Test
    fun `ReaderViewModel과 홈과 뷰어가 저장 큐를 구독하고 제어한다`() {
        val vm = compiledTexts("com/kkabi/comicviewer/ui", "ReaderViewModel")
        for (needle in listOf(
            "getDigSnapshot", "getDigQueue", "pauseDigQueue", "resumeDigQueue", "setDigChapterConcurrency",
            "cancelDigItem", "retryDigItem", "retryMissingDigItem", "removeDigItem", "enqueueDigChapter",
            "reportDigImageDecodeFailure", "requestBrowserForDigQueue", "retryDigAfterBrowser",
            "onApiOriginChanged", "DigUiModel", "digNotice"
        )) {
            assertTrue("컴파일된 ReaderViewModel에 누락: $needle", vm.contains(needle))
        }
        assertFalse(vm.contains("GlobalScope"))

        val home = compiledTexts("com/kkabi/comicviewer/ui/home", "HomeScreenKt")
        for (needle in listOf(
            "DigQueueSheet", "DigQueueBadge", "DigNoticeCard", "DigQueueActions",
            "getDigSnapshot", "retryDigAfterBrowser", "브라우저 확인 뒤 저장 큐 회차를 다시 시도합니다"
        )) {
            assertTrue("컴파일된 HomeScreen에 누락: $needle", home.contains(needle))
        }

        val reader = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ReaderScreenKt")
        for (needle in listOf(
            "DigQueueSheet", "DigQueueBadge", "DigQueueActions", "getDigSnapshot",
            "enqueueDigChapter", "reportDigImageDecodeFailure", "requestBrowserForDigQueue"
        )) {
            assertTrue("컴파일된 ReaderScreen에 누락: $needle", reader.contains(needle))
        }
        assertFalse(reader.contains("GlobalScope"))
    }

    @Test
    fun `설정 화면은 저장 큐 시트와 도메인 변경 안내를 연결한다`() {
        val settings = compiledTexts("com/kkabi/comicviewer/ui/home", "HomeSettingsSheetKt")
        for (needle in listOf("DigQueueEntryRow", "onApiOriginChanged", "ApiSettingsSection")) {
            assertTrue("컴파일된 HomeSettingsSheet에 누락: $needle", settings.contains(needle))
        }
        assertFalse(settings.contains("AndroidView"))
        assertFalse(settings.contains("createView"))

        val api = compiledTexts(
            "com/kkabi/comicviewer/ui/home",
            "ApiSettingsSectionKt",
            "ComposableSingletons\$ApiSettingsSectionKt"
        )
        for (needle in listOf("originRevision", "onOriginChanged", "saveTargetOrigin", "restoreBackup", "targetOrigins")) {
            assertTrue("컴파일된 ApiSettingsSection에 누락: $needle", api.contains(needle))
        }

        val viewSheet = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ViewSettingsSheetKt")
        for (needle in listOf("DigQueueActionRow", "DigQueueEntryRow", "이 화를 저장 큐에 넣기")) {
            assertTrue("컴파일된 ViewSettingsSheet에 누락: $needle", viewSheet.contains(needle))
        }
    }

    @Test
    fun `DigQueueSheet는 큐 제어와 오류 카드와 안내를 컴파일된 클래스에 담는다`() {
        val text = compiledTexts("com/kkabi/comicviewer/ui/dig", "DigQueueSheetKt")
        for (needle in listOf(
            "DigQueueSheet", "DigQueueSection", "DigQueueBadge", "DigQueueEntryRow", "DigQueueActionRow",
            "DigNoticeCard", "ViewerErrorCard", "DigUiModel", "rememberDigClock",
            "getOnPause", "getOnResume", "getOnSetConcurrency", "getOnCancel", "getOnRetry",
            "getOnRetryMissing", "getOnRemove", "getOnOpenBrowser", "getOnCopyDiagnostics",
            "LinearProgressIndicator", "ModalBottomSheet"
        )) {
            assertTrue("컴파일된 DigQueueSheetKt에 누락: $needle", text.contains(needle))
        }
        assertFalse(text.contains("GlobalScope"))
        assertFalse("Activity 참조 없음", text.contains("Landroid/app/Activity;"))
        assertFalse("WebView 없음", text.contains("WebView"))
    }

    @Test
    fun `DigUiModel과 DigQueueSheet는 순수 모델이고 이미지 디코딩 실패 지점이 연결된다`() {
        val model = compiledTexts("com/kkabi/comicviewer/ui/dig", "DigUiModel")
        for (needle in listOf(
            "ErrorUi", "ErrorUiModel", "DigQueueSnapshot", "DigQueueEvent",
            "DomainChangeNotice", "StorageShortfall", "MissingImagesReport", "getMissingIndices",
            "누락 장:"
        )) {
            assertTrue("컴파일된 DigUiModel에 누락: $needle", model.contains(needle))
        }
        assertFalse(model.contains("GlobalScope"))
        assertFalse("Activity 참조 없음", model.contains("Landroid/app/Activity;"))
        assertFalse("WebView 없음", model.contains("WebView"))
        assertFalse("Compose UI 참조 없음", model.contains("androidx/compose/ui/"))
        assertFalse("Composable 참조 없음", model.contains("Composable"))
        assertFalse("MutableState 참조 없음", model.contains("MutableState"))

        // 이미지 디코딩 실패 신고 지점: ChapterImage·WebtoonReader·PagedReader가 콜백 파라미터를 받는다.
        val chapterImageMethods = Class.forName("com.kkabi.comicviewer.ui.viewer.ChapterImageKt")
            .declaredMethods.filter { it.name == "ChapterImage" }
        assertTrue(chapterImageMethods.isNotEmpty())
        assertTrue(
            "ChapterImage에 디코딩 실패 콜백이 있어야 해요",
            chapterImageMethods.any { method ->
                method.parameterTypes.any { kotlin.jvm.functions.Function1::class.java.isAssignableFrom(it) } &&
                    method.parameterTypes.any { kotlin.jvm.functions.Function0::class.java.isAssignableFrom(it) }
            }
        )
        val webtoonMethods = Class.forName("com.kkabi.comicviewer.ui.viewer.WebtoonReaderKt")
            .declaredMethods.filter { it.name == "WebtoonReader" }
        assertTrue(
            "WebtoonReader에 이미지 디코딩 실패 콜백이 있어야 해요",
            webtoonMethods.any { method ->
                method.parameterTypes.any { kotlin.jvm.functions.Function1::class.java.isAssignableFrom(it) } &&
                    method.parameterTypes.any { kotlin.jvm.functions.Function2::class.java.isAssignableFrom(it) }
            }
        )
        val pagedMethods = Class.forName("com.kkabi.comicviewer.ui.viewer.PagedReaderKt")
            .declaredMethods.filter { it.name == "PagedReader" }
        assertTrue(
            "PagedReader에 이미지 디코딩 실패 콜백이 있어야 해요",
            pagedMethods.any { method ->
                method.parameterTypes.any { kotlin.jvm.functions.Function1::class.java.isAssignableFrom(it) } &&
                    method.parameterTypes.any { kotlin.jvm.functions.Function2::class.java.isAssignableFrom(it) }
            }
        )
    }

    @Test
    fun `ErrorUiModel 연동은 ErrorUi를 그대로쓴다`() {
        val error = viewerError(category = ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, retryable = true, suggestedWaitMs = 5_000L, httpStatus = 429)
        val ui = DigUiModel.toItemUi(item(state = DigItemState.FAILED, expected = 10, verified = 2, error = error, browser = null))
        val expected = ErrorUi.model(error, browserUrl = "https://cookmana.com/detail/1")
        assertEquals(expected, ui.error)
        assertEquals("약 5초 후 재시도 권장", ui.error?.retryWaitText)
        assertTrue(ui.error?.showBrowser == true)
    }

    // ---------------------------------------------------------------- 컴파일된 클래스 읽기

    private fun compiledTexts(pkgPath: String, vararg prefixes: String): String {
        val loader = DigUiModelTest::class.java.classLoader!!
        val anchor = prefixes.firstOrNull()?.let { loader.getResource("$pkgPath/${it}.class") }
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.firstOrNull()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && prefixes.any { f.name.startsWith(it) }) {
                        sb.append(f.readBytes().toString(Charsets.UTF_8))
                    }
                }
            }

            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith(pkgPath) && name.endsWith(".class") && prefixes.any { name.startsWith(it) }) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(Charsets.UTF_8)) }
                    }
                }
            }

            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }
}
