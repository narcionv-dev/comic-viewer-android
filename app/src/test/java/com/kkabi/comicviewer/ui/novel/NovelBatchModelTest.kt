package com.kkabi.comicviewer.ui.novel

import com.kkabi.comicviewer.ui.i18n.ChineseStrings
import com.kkabi.comicviewer.ui.i18n.EnglishStrings
import com.kkabi.comicviewer.ui.i18n.KoreanStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 소설 묶음 저장 카드(5·10·20·50·100화)가 진행 상황을 어떻게 그리는지 검증.
 *
 * 만화의 [com.kkabi.comicviewer.ui.viewer.BatchSaveModel]과 같은 카드를 쓰므로 해석도 같아야 한다:
 * 준비 중 → 진행률 → 결과(실패 목록), 그리고 마지막 결과는 끝난 뒤에도 남는다.
 */
class NovelBatchModelTest {

    private val strings = KoreanStrings

    @Test
    fun `시작하지 않았으면 화 수 버튼만 남는다`() {
        val view = novelBatchView(null, strings)
        assertTrue(view.idle)
        assertFalse(view.running)
        assertFalse(view.showProgress)
        assertNull(view.resultText)
        // 진행 상태는 메모리에만 있다는 안내는 늘 함께 둔다.
        assertTrue(view.note.isNotBlank())
    }

    @Test
    fun `목록을 만드는 동안은 준비 중으로 보인다`() {
        val view = novelBatchView(
            NovelBatchProgress(total = 5, done = 0, running = true, preparing = true),
            strings
        )
        assertTrue(view.running)
        assertTrue(view.preparing)
        assertEquals(strings.batchPreparing, view.progressText)
        assertNull(view.percent)
        assertTrue(view.showCancel)
    }

    @Test
    fun `받는 중에는 진행률과 지금 화를 보여 준다`() {
        val view = novelBatchView(
            NovelBatchProgress(total = 5, done = 2, currentTitle = "12화", running = true),
            strings
        )
        assertEquals("2/5화 · 12화", view.progressText)
        assertEquals(40, view.percent)
        assertTrue(view.showCancel)
        assertNull(view.resultText)
    }

    @Test
    fun `받는 중에는 남은 화 수를 함께 보여 준다`() {
        val view = novelBatchView(
            NovelBatchProgress(total = 5, done = 2, currentTitle = "12화", running = true),
            strings
        )
        assertEquals("2/5화 · 12화", view.progressText)
        assertEquals("3화 남음", view.remainingText)
    }

    @Test
    fun `준비 중에는 남은 화 수를 아직 보여 주지 않는다`() {
        val view = novelBatchView(
            NovelBatchProgress(total = 5, done = 0, running = true, preparing = true),
            strings
        )
        assertNull(view.remainingText)
    }

    @Test
    fun `끝나면 남은 화 표기 없이 결과만 남긴다`() {
        val view = novelBatchView(
            NovelBatchProgress(total = 5, done = 3, running = false, failedCount = 2),
            strings
        )
        assertNull(view.remainingText)
        assertEquals("5화 중 3화 저장 · 2화 실패", view.resultText)
    }

    @Test
    fun `끝나면 저장 결과와 실패 목록을 보여 준다`() {
        val view = novelBatchView(
            NovelBatchProgress(
                total = 5,
                done = 3,
                failedCount = 2,
                failedTitles = listOf("13화", "14화"),
                running = false
            ),
            strings
        )
        assertFalse(view.running)
        assertEquals("5화 중 3화 저장 · 2화 실패", view.resultText)
        assertEquals(listOf("13화", "14화"), view.failedTitles)
        assertTrue(view.showRetry)
        assertTrue(view.showDismiss)
        assertEquals(60, view.percent)
    }

    @Test
    fun `실패가 없으면 저장 수만 보여 준다`() {
        val view = novelBatchView(
            NovelBatchProgress(total = 10, done = 10, running = false),
            strings
        )
        assertEquals("10화 중 10화 저장", view.resultText)
        assertFalse(view.showRetry)
        assertTrue(view.showDismiss)
    }

    @Test
    fun `화 수가 0이면 진행률을 확정하지 않는다`() {
        val view = novelBatchView(
            NovelBatchProgress(total = 0, done = 0, running = false),
            strings
        )
        assertNull(view.percent)
        assertFalse(view.showProgress)
    }

    @Test
    fun `이른 종료 이유를 함께 보여 준다`() {
        val reason = "다음 화를 열지 못했어요"
        val view = novelBatchView(
            NovelBatchProgress(total = 3, done = 1, currentTitle = "2화", running = true, stoppedReason = reason),
            strings
        )
        assertEquals(reason, view.stoppedReason)
    }

    @Test
    fun `묶음 저장은 폴더의 마지막 화부터 이어 받는다`() {
        val series = NovelSeriesView(
            key = "series-key",
            title = "원피스",
            chapters = listOf(
                summary("1화", "https://x.test/1"),
                summary("2화", "https://x.test/2"),
                summary("3화", "https://x.test/3")
            ),
            lastSavedAt = 1_000L
        )

        val start = novelBatchStart(series)
        // 첫 화가 아니라 마지막(가장 나중) 화부터 시작해야 새 화를 받는다.
        assertEquals("https://x.test/3", start?.url)
        assertEquals("3화", start?.title)
        // 작품 정보는 폴더에서 그대로 넘겨 저장 폴더가 갈라지지 않게 한다.
        assertEquals("원피스", start?.seriesTitle)
        assertEquals("series-key", start?.seriesKey)
        // 넘기는 화에는 본문이 없다(저장본·사이트에서 채운다).
        assertEquals(emptyList<String>(), start?.paragraphs)
        assertFalse(start?.hasNext ?: true)
        assertFalse(start?.hasPrev ?: true)
    }

    @Test
    fun `한 화만 있으면 그 화부터 시작한다`() {
        val series = NovelSeriesView(key = "k", title = "작품", chapters = listOf(summary("12화", "https://x.test/12")))
        assertEquals("https://x.test/12", novelBatchStart(series)?.url)
    }

    @Test
    fun `저장된 화가 없으면 시작점도 없다`() {
        assertNull(novelBatchStart(NovelSeriesView(key = "k", title = "작품")))
    }

    @Test
    fun `소설 오류는 화면 문장으로 바뀐다`() {
        assertEquals(strings.novelNeedCore, NovelError.NotReady.displayText(strings))
        assertEquals(strings.openFailed, NovelError.OpenFailed.displayText(strings))
        assertEquals(strings.openEmpty, NovelError.EmptyInput.displayText(strings))
        assertEquals("HTTP 503", NovelError.Detail("HTTP 503").displayText(strings))
    }

    @Test
    fun `새 소설 문구는 한국어 기본값이 비어 있지 않고 다른 언어에서도 그대로 쓰인다`() {
        listOf(
            KoreanStrings.tabComic,
            KoreanStrings.tabNovel,
            KoreanStrings.browserOpenInNovel,
            KoreanStrings.novelUrlLabel,
            KoreanStrings.novelOpen,
            KoreanStrings.novelTabRecent,
            KoreanStrings.novelTabSaved,
            KoreanStrings.novelNeedCore,
            KoreanStrings.novelDisplay,
            KoreanStrings.novelFontSize,
            KoreanStrings.novelReaderHint
        ).forEach { assertTrue(it.isNotBlank()) }

        // English/中文 생성자는 새 문구를 넘기지 않으므로 한국어 기본값을 그대로 쓴다(키트는 늘리지 않는다).
        assertEquals(KoreanStrings.novelOpen, EnglishStrings.novelOpen)
        assertEquals(KoreanStrings.novelNeedCore, ChineseStrings.novelNeedCore)
        assertEquals(KoreanStrings.browserOpenInNovel, EnglishStrings.browserOpenInNovel)
        assertEquals(KoreanStrings.novelOpenInBrowser, ChineseStrings.novelOpenInBrowser)
    }

    private fun summary(title: String, url: String) = NovelChapterSummary(
        title = title,
        url = url,
        charCount = 1_000,
        savedAt = 1_000L
    )
}
