package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.ChapterBatchDownloader
import com.kkabi.comicviewer.ui.i18n.ChineseStrings
import com.kkabi.comicviewer.ui.i18n.EnglishStrings
import com.kkabi.comicviewer.ui.i18n.KoreanStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 회차 묶음 저장 바가 코어 진행 상황을 어떻게 그리는지 검증.
 *
 * - 목록을 만드는 동안(준비 중)에는 진행률 대신 "준비 중"
 * - 끝난 뒤에도 결과(저장·실패 수)와 실패 목록, 다시 받기·닫기를 보여 준다
 * - 조기 종료 이유가 있으면 함께 보여 준다
 * - 진행 상태는 메모리에만 있다는 안내를 늘 함께 둔다
 */
class BatchSaveModelTest {

    private val strings = KoreanStrings

    private fun progress(
        total: Int = 5,
        done: Int = 0,
        currentTitle: String? = null,
        failedCount: Int = 0,
        failedTitles: List<String> = emptyList(),
        running: Boolean = true,
        phase: ChapterBatchDownloader.Phase = ChapterBatchDownloader.Phase.Downloading,
        stoppedReason: String? = null,
        currentImagesDone: Int = 0,
        currentImagesTotal: Int = 0
    ) = ChapterBatchDownloader.BatchProgress(
        total = total,
        done = done,
        currentTitle = currentTitle,
        failedCount = failedCount,
        running = running,
        failedTitles = failedTitles,
        phase = phase,
        stoppedReason = stoppedReason,
        currentImagesDone = currentImagesDone,
        currentImagesTotal = currentImagesTotal
    )

    @Test
    fun `시작하지 않았거나 결과를 닫으면 화 수 버튼만 남는다`() {
        val idle = batchSaveView(null, strings)
        assertTrue(idle.idle)
        assertFalse(idle.running)
        assertFalse(idle.showProgress)
        assertFalse(idle.showCancel)
        assertFalse(idle.showRetry)
        assertFalse(idle.showDismiss)
        assertNull(idle.resultText)
        // 진행 상태는 메모리에만 있다는 안내는 늘 함께 둔다.
        assertTrue(idle.note.isNotBlank())
    }

    @Test
    fun `목록을 만드는 동안은 준비 중으로 보인다`() {
        val view = batchSaveView(
            progress(total = 5, done = 0, currentTitle = null, phase = ChapterBatchDownloader.Phase.Preparing),
            strings
        )
        assertTrue(view.running)
        assertTrue(view.preparing)
        assertEquals(strings.batchPreparing, view.progressText)
        // 준비 중에는 얼마나 남았는지 알 수 없으므로 진행률을 확정하지 않는다.
        assertNull(view.percent)
        assertTrue(view.showProgress)
        assertTrue(view.showCancel)
        assertFalse(view.showDismiss)
    }

    @Test
    fun `받는 중에는 진행률과 지금 화를 보여 준다`() {
        val view = batchSaveView(
            progress(total = 5, done = 2, currentTitle = "원피스 12화"),
            strings
        )
        assertTrue(view.running)
        assertFalse(view.preparing)
        assertEquals("2/5화 · 원피스 12화", view.progressText)
        assertEquals(40, view.percent)
        assertTrue(view.showCancel)
        assertNull(view.resultText)
    }

    @Test
    fun `끝나면 저장 결과와 실패 목록을 그대로 보여 준다`() {
        val view = batchSaveView(
            progress(
                total = 5,
                done = 3,
                failedCount = 2,
                failedTitles = listOf("원피스 13화", "원피스 14화"),
                running = false,
                phase = ChapterBatchDownloader.Phase.Finished
            ),
            strings
        )
        assertFalse(view.running)
        assertEquals("5화 중 3화 저장 · 2화 실패", view.resultText)
        assertEquals(listOf("원피스 13화", "원피스 14화"), view.failedTitles)
        assertTrue(view.showRetry)
        assertTrue(view.showDismiss)
        assertFalse(view.showCancel)
        assertEquals(60, view.percent)
    }

    @Test
    fun `실패가 없으면 실패 문구 없이 저장 수만 보여 준다`() {
        val view = batchSaveView(
            progress(total = 10, done = 10, running = false, phase = ChapterBatchDownloader.Phase.Finished),
            strings
        )
        assertEquals("10화 중 10화 저장", view.resultText)
        assertFalse(view.showRetry)
        assertTrue(view.showDismiss)
        assertEquals(100, view.percent)
    }

    @Test
    fun `다음 화를 열지 못해 일찍 멈췄으면 이유를 함께 보여 준다`() {
        val reason = "다음 화를 열지 못했어요: HTTP 503"
        val view = batchSaveView(
            progress(
                total = 3,
                done = 3,
                running = false,
                phase = ChapterBatchDownloader.Phase.Finished,
                stoppedReason = reason
            ),
            strings
        )
        assertEquals(reason, view.stoppedReason)
        // 결과 카드는 그대로 보여 준다(닫을 수 있다).
        assertTrue(view.showDismiss)
    }

    @Test
    fun `받는 중에 일찍 멈춘 이유가 생기면 진행 줄에서도 알린다`() {
        val view = batchSaveView(
            progress(total = 3, done = 1, currentTitle = "원피스 12화", stoppedReason = "다음 화를 열지 못했어요."),
            strings
        )
        assertTrue(view.running)
        assertEquals("다음 화를 열지 못했어요.", view.stoppedReason)
    }

    @Test
    fun `받는 중에는 지금 화의 이미지 진행과 남은 화를 함께 보여 준다`() {
        val view = batchSaveView(
            progress(
                total = 5,
                done = 2,
                currentTitle = "원피스 12화",
                currentImagesDone = 41,
                currentImagesTotal = 98
            ),
            strings
        )
        assertTrue(view.running)
        assertEquals("2/5화 · 원피스 12화", view.progressText)
        // 지금 화 안에서 98장 중 41장 — 수와 작은 막대를 함께 그린다.
        assertEquals("41/98장", view.imagesText)
        assertEquals(41, view.imagePercent)
        assertEquals("3화 남음", view.remainingText)
        // 100장짜리 화를 받는 중에도 막대가 0%에 멈추지 않는다: (2 + 0.41) / 5 = 48%.
        assertEquals(48, view.percent)
    }

    @Test
    fun `이미지 장 수를 모르면 장 표기를 숨기고 남은 화만 보여 준다`() {
        val view = batchSaveView(
            progress(total = 5, done = 2, currentTitle = "원피스 12화", currentImagesTotal = 0),
            strings
        )
        assertNull(view.imagesText)
        assertNull(view.imagePercent)
        assertEquals("3화 남음", view.remainingText)
        // 장 수를 몰라도 화 단위 진행률은 그대로 나온다.
        assertEquals(40, view.percent)
    }

    @Test
    fun `준비 중에는 아직 모르는 장·남은 화 표기를 하지 않는다`() {
        val view = batchSaveView(
            progress(
                total = 5,
                done = 0,
                phase = ChapterBatchDownloader.Phase.Preparing,
                currentImagesDone = 0,
                currentImagesTotal = 0
            ),
            strings
        )
        assertTrue(view.preparing)
        assertNull(view.imagesText)
        assertNull(view.remainingText)
    }

    @Test
    fun `끝난 뒤에는 남은 화 표기 없이 결과 문장만 남긴다`() {
        val view = batchSaveView(
            progress(total = 5, done = 3, failedCount = 2, running = false, phase = ChapterBatchDownloader.Phase.Finished),
            strings
        )
        assertNull(view.remainingText)
        assertNull(view.imagesText)
        assertNull(view.imagePercent)
        assertEquals("5화 중 3화 저장 · 2화 실패", view.resultText)
    }

    @Test
    fun `화 수 버튼은 5·10·20·50·100화 다섯 개다`() {
        val counts = batchSaveCounts(strings)
        assertEquals(listOf(5, 10, 20, 50, 100), counts.options.map { it.count })
        assertEquals(
            listOf("5화", "10화", "20화", "50화", "100화"),
            counts.options.map { it.label }
        )
        // 코어 상한(MAX_COUNT)보다 큰 버튼은 두지 않는다.
        assertTrue(counts.options.all { it.count <= ChapterBatchDownloader.MAX_COUNT })
    }

    @Test
    fun `화 수 버튼은 좁은 화면에서 세 개씩 두 줄로 나뉜다`() {
        val counts = batchSaveCounts(strings)
        assertEquals(listOf(3, 2), counts.rows.map { it.size })
        // 줄을 이어 붙이면 원래 순서 그대로다.
        assertEquals(counts.options, counts.rows.flatten())
    }

    @Test
    fun `새 문구는 한국어 기본값이 비어 있지 않고 다른 언어에서도 그대로 쓰인다`() {
        assertTrue(KoreanStrings.batchNote.isNotBlank())
        assertTrue(KoreanStrings.tabBrowser.isNotBlank())
        assertTrue(KoreanStrings.browserOpenInReader.isNotBlank())
        assertEquals("이 페이지는 열 수 없어요", KoreanStrings.browserCannotOpen)

        // English/中文 생성자는 새 문구를 넘기지 않으므로 한국어 기본값을 그대로 쓴다(키트는 늘리지 않는다).
        assertEquals(KoreanStrings.batchNote, EnglishStrings.batchNote)
        assertEquals(KoreanStrings.batchNote, ChineseStrings.batchNote)
        assertEquals(KoreanStrings.browserCannotOpen, EnglishStrings.browserCannotOpen)
        assertEquals(KoreanStrings.autoDeleteHint, ChineseStrings.autoDeleteHint)

        // 보관함 비우기·진행량 문구도 한국어 기본값만 넣고 다른 언어는 그대로 쓴다(외국어 키트는 늘리지 않는다).
        assertEquals("보관함 비우기", KoreanStrings.libraryClear)
        assertEquals("작품 12개", KoreanStrings.libraryItems.format(12))
        assertEquals("2화 남음", KoreanStrings.batchRemaining.format(2))
        assertEquals("41/98장", KoreanStrings.batchImages.format(41, 98))
        assertEquals(KoreanStrings.libraryClear, EnglishStrings.libraryClear)
        assertEquals(KoreanStrings.batchRemaining, ChineseStrings.batchRemaining)
        assertTrue(KoreanStrings.libraryClearBody.format(3).contains("3개"))
    }
}
