package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.ui.i18n.EnglishStrings
import com.kkabi.comicviewer.ui.i18n.KoreanStrings
import com.kkabi.comicviewer.ui.i18n.formatBytes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 뷰어 상단 바 저장 칩의 상태 → 표시 규칙.
 *
 * 코어의 [DownloadState]만 보고 칩의 글자·동작이 정해지므로, 안드로이드 없이 JVM에서 그대로 확인한다.
 */
class DownloadStatusTest {

    @Test
    fun `받은 적이 없는 화는 저장을 시작한다`() {
        for (state in listOf(null, DownloadState.Idle)) {
            val model = downloadChipModel(state, KoreanStrings)
            assertEquals(KoreanStrings.download, model.label)
            assertEquals(DownloadChipAction.DOWNLOAD, model.action)
            assertEquals(false, model.active)
        }
    }

    @Test
    fun `받는 중에는 진행률을 보여 주고 탭하면 취소한다`() {
        val model = downloadChipModel(DownloadState.Downloading(completed = 3, total = 12), KoreanStrings)
        assertEquals("3/12", model.label)
        assertEquals(DownloadChipAction.CANCEL, model.action)
        assertEquals(KoreanStrings.downloadCancel, model.actionLabel)
        assertEquals(0.25f, model.progress ?: 0f, 0.001f)
    }

    @Test
    fun `받는 중 진행률은 전체가 0이어도 깨지지 않는다`() {
        val model = downloadChipModel(DownloadState.Downloading(completed = 0, total = 0), KoreanStrings)
        assertEquals("0/1", model.label)
        assertEquals(0f, model.progress ?: -1f, 0.001f)
    }

    @Test
    fun `저장이 끝난 화는 저장됨으로 보이고 탭하면 지우기를 묻는다`() {
        val model = downloadChipModel(DownloadState.Completed(totalBytes = 1024L), KoreanStrings)
        assertEquals(KoreanStrings.downloaded, model.label)
        assertEquals(DownloadChipAction.DELETE, model.action)
        assertTrue(model.active)
        assertNull(model.progress)
    }

    @Test
    fun `실패한 화는 다시 시도를 안내한다`() {
        val model = downloadChipModel(DownloadState.Failed("이미지를 받지 못했어요 (HTTP 403)."), KoreanStrings)
        assertEquals(KoreanStrings.downloadRetry, model.label)
        assertEquals(DownloadChipAction.RETRY, model.action)
        assertEquals(false, model.active)
    }

    @Test
    fun `새 문구는 한국어 기본값이 비어 있지 않고 다른 언어에서도 그대로 쓰인다`() {
        assertEquals("저장", KoreanStrings.download)
        // English/中文 생성자는 새 문구를 넘기지 않으므로 한국어 기본값을 그대로 쓴다.
        assertEquals(KoreanStrings.downloaded, EnglishStrings.downloaded)
        assertEquals(KoreanStrings.downloadDeleteTitle, EnglishStrings.downloadDeleteTitle)
        assertTrue(KoreanStrings.emptyOfflineBody.isNotBlank())
    }

    @Test
    fun `저장 용량은 KB·MB로 짧게 쓴다`() {
        assertEquals("512B", formatBytes(512L))
        assertEquals("1KB", formatBytes(1024L))
        assertEquals("820KB", formatBytes(820L * 1024L))
        assertEquals("1.5MB", formatBytes((1.5 * 1024 * 1024).toLong()))
        assertEquals("12MB", formatBytes(12L * 1024L * 1024L))
        assertEquals("0KB", formatBytes(0L))
    }

    @Test
    fun `보관함 부제는 장수 표기를 쓴다`() {
        assertEquals("3장", KoreanStrings.chapterPages.format(3))
    }
}
