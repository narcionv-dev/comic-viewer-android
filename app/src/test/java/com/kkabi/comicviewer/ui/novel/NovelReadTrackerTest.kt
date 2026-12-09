package com.kkabi.comicviewer.ui.novel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 다 본 화 표시와 저장본 자동 삭제 판단([NovelReadTracker]) 검증.
 *
 * 페이지 모드에서 마지막 페이지까지 보고 화를 벗어나면, 저장해 둔 그 화만 지운다.
 * 끝까지 안 본 화·저장본이 아닌 화·자동 삭제를 꺼 둔 화는 지우지 않고 표시도 버린다.
 */
class NovelReadTrackerTest {

    private val url = "https://example.com/novel/3"

    @Test
    fun `끝까지 본 저장본은 화를 벗어날 때 지운다`() {
        val tracker = NovelReadTracker()
        tracker.noteViewed(url)
        assertTrue(tracker.isViewed(url))
        assertTrue(tracker.onLeave(url, saved = true, autoDelete = true))
        // 한 번 지운 뒤에는 다시 지우지 않는다.
        assertFalse(tracker.onLeave(url, saved = true, autoDelete = true))
        assertFalse(tracker.isViewed(url))
    }

    @Test
    fun `끝까지 보지 않은 화는 지우지 않는다`() {
        val tracker = NovelReadTracker()
        assertFalse(tracker.onLeave(url, saved = true, autoDelete = true))
    }

    @Test
    fun `저장본이 아닌 화는 지우지 않고 표시도 버린다`() {
        val tracker = NovelReadTracker()
        tracker.noteViewed(url)
        assertFalse(tracker.onLeave(url, saved = false, autoDelete = true))
        assertFalse(tracker.isViewed(url))
        // 나중에 저장이 끝나도 지난 화가 갑자기 지워지지 않는다.
        assertFalse(tracker.onLeave(url, saved = true, autoDelete = true))
    }

    @Test
    fun `자동 삭제를 꺼 두면 지우지 않고 표시도 버린다`() {
        val tracker = NovelReadTracker()
        tracker.noteViewed(url)
        assertFalse(tracker.onLeave(url, saved = true, autoDelete = false))
        assertFalse(tracker.isViewed(url))
    }

    @Test
    fun `같은 화를 다시 열어 보면 새 표시로 다시 지울 수 있다`() {
        val tracker = NovelReadTracker()
        tracker.noteViewed(url)
        assertFalse(tracker.onLeave(url, saved = false, autoDelete = true))
        tracker.noteViewed(url)
        assertTrue(tracker.onLeave(url, saved = true, autoDelete = true))
    }

    @Test
    fun `빈 주소는 아무 것도 하지 않는다`() {
        val tracker = NovelReadTracker()
        tracker.noteViewed("   ")
        assertFalse(tracker.isViewed(""))
        assertFalse(tracker.onLeave("", saved = true, autoDelete = true))
    }

    @Test
    fun `표시를 버리면 지우지 않는다`() {
        val tracker = NovelReadTracker()
        tracker.noteViewed(url)
        tracker.clear()
        assertFalse(tracker.onLeave(url, saved = true, autoDelete = true))
    }

    @Test
    fun `기억하는 화 수를 넘으면 오래된 표시부터 잊는다`() {
        val tracker = NovelReadTracker(maxTracked = 2)
        tracker.noteViewed("a")
        tracker.noteViewed("b")
        tracker.noteViewed("c")
        assertFalse(tracker.isViewed("a"))
        assertTrue(tracker.isViewed("b"))
        assertTrue(tracker.isViewed("c"))
    }
}
