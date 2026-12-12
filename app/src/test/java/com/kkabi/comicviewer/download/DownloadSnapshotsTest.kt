package com.kkabi.comicviewer.download

import com.kkabi.comicviewer.core.ChapterBatchDownloader
import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.NovelBatchDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 백그라운드 저장 알림이 보여 줄 요약([DownloadSnapshot]) 검증.
 *
 * 서비스는 이 값 하나로 알림 제목·본문·진행률을 그리고, 도는 작업이 없으면 스스로 끝난다.
 * 안드로이드 API 없이 계산되므로 JVM에서 그대로 돈다.
 */
class DownloadSnapshotsTest {

    private fun comicProgress(
        total: Int = 10,
        done: Int = 3,
        currentTitle: String? = "12화",
        running: Boolean = true,
        phase: ChapterBatchDownloader.Phase = ChapterBatchDownloader.Phase.Downloading,
        imagesDone: Int = 24,
        imagesTotal: Int = 98
    ) = ChapterBatchDownloader.BatchProgress(
        total = total,
        done = done,
        currentTitle = currentTitle,
        failedCount = 0,
        running = running,
        failedTitles = emptyList(),
        phase = phase,
        stoppedReason = null,
        currentImagesDone = imagesDone,
        currentImagesTotal = imagesTotal
    )

    private fun novelProgress(
        total: Int = 5,
        done: Int = 2,
        currentTitle: String? = "3화",
        running: Boolean = true,
        phase: NovelBatchDownloader.Phase = NovelBatchDownloader.Phase.Downloading
    ) = NovelBatchDownloader.BatchProgress(
        total = total,
        done = done,
        currentTitle = currentTitle,
        failedCount = 0,
        running = running,
        failedTitles = emptyList(),
        phase = phase,
        stoppedReason = null
    )

    @Test
    fun `도는 작업이 없으면 알림도 없다`() {
        val snapshot = DownloadSnapshots.of(null, null, emptyMap())

        assertEquals(DownloadSnapshot.Kind.NONE, snapshot.kind)
        assertFalse("작업이 없으면 서비스가 스스로 끝나야 해요", snapshot.active)
        assertFalse(snapshot.canCancel)
        assertEquals(0, snapshot.percent)
    }

    @Test
    fun `만화 묶음 저장은 화 수와 지금 화와 이미지 장수를 보여 준다`() {
        val snapshot = DownloadSnapshots.of(comicProgress(), null, emptyMap())

        assertEquals(DownloadSnapshot.Kind.COMIC_BATCH, snapshot.kind)
        assertTrue(snapshot.active)
        assertTrue(snapshot.canCancel)
        assertEquals("만화 저장 중", snapshot.title)
        assertTrue("화 수가 보여야 해요: ${snapshot.detail}", snapshot.detail.contains("3/10화"))
        assertTrue("지금 화 제목이 보여야 해요: ${snapshot.detail}", snapshot.detail.contains("지금 '12화'"))
        assertTrue("이미지 진행이 보여야 해요: ${snapshot.detail}", snapshot.detail.contains("24/98장"))
        // (3 + 24/98) / 10 = 32.4% → 32
        assertEquals(32, snapshot.percent)
    }

    @Test
    fun `만화 묶음이 목록을 만드는 중이면 그 단계를 알린다`() {
        val snapshot = DownloadSnapshots.of(
            comicProgress(done = 0, currentTitle = null, phase = ChapterBatchDownloader.Phase.Preparing),
            null,
            emptyMap()
        )

        assertEquals(DownloadSnapshot.Kind.COMIC_BATCH, snapshot.kind)
        assertTrue(snapshot.detail.contains("다음 화 목록을 만드는 중"))
        assertTrue("화 수는 요청한 값으로 보여 줘요: ${snapshot.detail}", snapshot.detail.contains("0/10화"))
    }

    @Test
    fun `소설 묶음 저장도 같은 방식으로 요약한다`() {
        val snapshot = DownloadSnapshots.of(null, novelProgress(), emptyMap())

        assertEquals(DownloadSnapshot.Kind.NOVEL_BATCH, snapshot.kind)
        assertEquals("소설 저장 중", snapshot.title)
        assertEquals(40, snapshot.percent)
        assertTrue(snapshot.detail.contains("2/5화"))
        assertTrue(snapshot.detail.contains("지금 '3화'"))
    }

    @Test
    fun `화 하나 저장은 장수와 진행률로 보여 준다`() {
        val states = mapOf(
            "https://comic.test/1" to DownloadState.Downloading(completed = 24, total = 98)
        )

        val snapshot = DownloadSnapshots.of(null, null, states)

        assertEquals(DownloadSnapshot.Kind.CHAPTER, snapshot.kind)
        assertEquals("회차 저장 중", snapshot.title)
        assertEquals(24, snapshot.percent)
        assertTrue(snapshot.detail.contains("24/98장"))
        assertFalse("한 화면 화 수를 굳이 붙이지 않아요: ${snapshot.detail}", snapshot.detail.contains("1 화"))
    }

    @Test
    fun `여러 화를 동시에 받으면 화 수와 합산 진행률을 쓴다`() {
        val states = mapOf(
            "https://comic.test/1" to DownloadState.Downloading(completed = 10, total = 10),
            "https://comic.test/2" to DownloadState.Downloading(completed = 0, total = 10)
        )

        val snapshot = DownloadSnapshots.of(null, null, states)

        assertEquals(DownloadSnapshot.Kind.CHAPTER, snapshot.kind)
        assertEquals(50, snapshot.percent)
        assertTrue(snapshot.detail.contains("2 화"))
    }

    @Test
    fun `다 받았거나 실패한 화는 알림에 세지 않는다`() {
        val states = mapOf(
            "https://comic.test/1" to DownloadState.Completed(totalBytes = 1024),
            "https://comic.test/2" to DownloadState.Failed("실패"),
            "https://comic.test/3" to DownloadState.Idle
        )

        val snapshot = DownloadSnapshots.of(null, null, states)

        assertEquals(DownloadSnapshot.Kind.NONE, snapshot.kind)
        assertFalse(snapshot.active)
    }

    @Test
    fun `묶음 저장이 돌면 화 하나 저장보다 먼저 알린다`() {
        val states = mapOf(
            "https://comic.test/other" to DownloadState.Downloading(completed = 3, total = 10)
        )

        val snapshot = DownloadSnapshots.of(comicProgress(), null, states)

        assertEquals(DownloadSnapshot.Kind.COMIC_BATCH, snapshot.kind)
    }

    @Test
    fun `만화 묶음이 끝나면 소설 묶음으로 넘어간다`() {
        val snapshot = DownloadSnapshots.of(
            comicProgress(running = false, phase = ChapterBatchDownloader.Phase.Finished),
            novelProgress(),
            emptyMap()
        )

        assertEquals(DownloadSnapshot.Kind.NOVEL_BATCH, snapshot.kind)
    }

    @Test
    fun `진행률은 0에서 100 사이로 잘린다`() {
        val over = DownloadSnapshots.of(comicProgress(total = 5, done = 5, imagesDone = 3, imagesTotal = 2), null, emptyMap())
        assertEquals(100, over.percent)

        val under = DownloadSnapshots.of(comicProgress(total = 0, done = 0), null, emptyMap())
        assertEquals(0, under.percent)
    }

    @Test
    fun `알림 준비 값은 작업이 아니어서 서비스가 끝날 수 있다`() {
        val preparing = DownloadSnapshot(title = "회차 저장", detail = "저장을 준비하는 중")

        assertFalse(preparing.active)
        assertFalse(preparing.canCancel)
    }
}
