package com.kkabi.comicviewer.ui.novel

import android.net.Uri
import com.kkabi.comicviewer.core.export.NovelShareFormat
import com.kkabi.comicviewer.core.export.ShareExportResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 소설 서비스(프로세스 범위 코루틴)를 언제 닫는지 검증.
 *
 * 서비스는 화면(ViewModel)보다 오래 살아야 하지만, 화면이 완전히 사라졌을 때 닫을 수 있어야 한다.
 * 단 **묶음 저장이 도는 중이면 닫지 않는다** — 홈으로 나갔다고 받던 화가 끊기면 안 되기 때문이다.
 */
class NovelServiceLifetimeTest {

    /** 파일·네트워크 없이 진행 상태만 흉내 내는 서비스. [close]가 불렸는지 기록한다. */
    private class FakeNovelService(
        override var batchRunning: Boolean = false,
        override var startPreparing: Boolean = false
    ) : NovelService {

        var closed = false

        override val library: StateFlow<List<NovelSeriesView>> =
            MutableStateFlow(emptyList<NovelSeriesView>())

        override val progress: StateFlow<NovelBatchProgress?> =
            MutableStateFlow<NovelBatchProgress?>(null)

        override suspend fun extract(url: String): NovelChapterView = unused()

        override suspend fun openFromRenderedHtml(url: String, renderedHtml: String?): NovelChapterView =
            unused()

        override suspend fun loadSaved(url: String): NovelChapterView? = null

        override suspend fun save(chapter: NovelChapterView) = unused()

        override suspend fun deleteChapter(seriesKey: String, url: String) = unused()

        override suspend fun deleteSeries(seriesKey: String) = unused()

        override suspend fun seriesText(seriesKey: String): String = ""

        override fun suggestFileName(seriesTitle: String?, chapterCount: Int): String = ""

        override suspend fun writeText(uri: Uri, text: String) = unused()

        override suspend fun exportForShare(
            seriesKey: String,
            title: String,
            chapterUrls: Set<String>?,
            format: NovelShareFormat
        ): ShareExportResult = unused()

        override fun startBatch(from: NovelChapterView, count: Int) = unused()

        override fun cancelBatch() = Unit

        override fun close() {
            closed = true
        }

        private fun unused(): Nothing = error("테스트에서 부르지 않는다")
    }

    @After
    fun tearDown() {
        NovelServices.swap(null)
    }

    @Test
    fun `도는 작업이 없으면 닫아도 된다`() {
        assertTrue(NovelServiceLifetime.canShutdown(batchRunning = false, startPreparing = false))
    }

    @Test
    fun `묶음 저장이 돌고 있으면 닫지 않는다`() {
        assertFalse(NovelServiceLifetime.canShutdown(batchRunning = true, startPreparing = false))
        assertTrue(NovelServiceLifetime.keepsServiceAlive(batchRunning = true, startPreparing = false))
    }

    @Test
    fun `시작점을 준비하는 중에도 닫지 않는다`() {
        assertFalse(NovelServiceLifetime.canShutdown(batchRunning = false, startPreparing = true))
    }

    @Test
    fun `쉬는 서비스는 화면이 사라질 때 닫는다`() {
        val service = FakeNovelService()
        NovelServices.swap(service)

        assertTrue(NovelServices.shutdown())
        assertTrue(service.closed)
        assertNull(NovelServices.swap(null))
    }

    @Test
    fun `묶음 저장이 도는 서비스는 화면이 사라져도 남긴다`() {
        val service = FakeNovelService(batchRunning = true)
        NovelServices.swap(service)

        // 화면이 사라져도 받던 화는 이어져야 한다.
        assertFalse(NovelServices.shutdown())
        assertFalse(service.closed)
        assertSame(service, NovelServices.swap(service))

        // 저장이 끝난 뒤에는 닫을 수 있다.
        service.batchRunning = false
        assertTrue(NovelServices.shutdown())
        assertTrue(service.closed)
    }

    @Test
    fun `시작점을 준비하는 동안에는 남긴다`() {
        val service = FakeNovelService(startPreparing = true)
        NovelServices.swap(service)

        assertFalse(NovelServices.shutdown())
        assertFalse(service.closed)
    }

    @Test
    fun `들고 있는 서비스가 없으면 닫을 것이 없다`() {
        NovelServices.swap(null)

        assertFalse(NovelServices.shutdown())
    }

    @Test
    fun `한 번 닫은 뒤에는 다시 닫지 않는다`() {
        val service = FakeNovelService()
        NovelServices.swap(service)

        assertTrue(NovelServices.shutdown())
        assertFalse(NovelServices.shutdown())
        assertEquals(true, service.closed)
    }
}
