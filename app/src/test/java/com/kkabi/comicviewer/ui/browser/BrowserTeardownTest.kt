package com.kkabi.comicviewer.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * WebView 파괴 절차([BrowserTeardown]) 검증.
 *
 * `WebView`는 유닛 테스트에서 만들 수 없으므로, 파괴 동작을 [BrowserWebViewHandle]로 추상화해
 * **순서·한 번만·실패해도 계속**이라는 세 가지 성질을 기록으로 확인한다.
 * 이 세 가지가 깨지면 destroy()만 부르는 예전 상태로 돌아가 페이지 메모리와 콜백이 남는다.
 */
class BrowserTeardownTest {

    /** 무엇을 어떤 순서로 불렀는지 기록하는 가짜 WebView. [failOn] 단계는 예외를 던진다. */
    private class RecordingHandle(private val failOn: String? = null) : BrowserWebViewHandle {
        val calls = mutableListOf<String>()

        private fun record(name: String) {
            calls += name
            if (name == failOn) throw IllegalStateException("$name 실패")
        }

        override fun stopLoading() = record(BrowserTeardownStep.STOP_LOADING.label)
        override fun loadBlank() = record(BrowserTeardownStep.LOAD_BLANK.label)
        override fun clearHistory() = record(BrowserTeardownStep.CLEAR_HISTORY.label)
        override fun clearCallbacks() = record(BrowserTeardownStep.CLEAR_CALLBACKS.label)
        override fun removeChildViews() = record(BrowserTeardownStep.REMOVE_CHILD_VIEWS.label)
        override fun detachFromParent() = record(BrowserTeardownStep.DETACH_FROM_PARENT.label)
        override fun destroy() = record(BrowserTeardownStep.DESTROY.label)
    }

    @Test
    fun `정해진 순서대로 모두 정리한다`() {
        val handle = RecordingHandle()

        BrowserTeardown(handle).destroy()

        assertEquals(
            listOf(
                "stopLoading",
                "loadUrl(about:blank)",
                "clearHistory",
                "clearCallbacks",
                "removeAllViews",
                "removeView(parent)",
                "destroy"
            ),
            handle.calls
        )
    }

    @Test
    fun `페이지를 내려놓고 기록을 지운 뒤에 destroy 한다`() {
        val handle = RecordingHandle()

        BrowserTeardown(handle).destroy()

        // about:blank → clearHistory → destroy 순서가 지켜져야 페이지 메모리가 먼저 놓인다.
        assertTrue(handle.calls.indexOf("loadUrl(about:blank)") < handle.calls.indexOf("clearHistory"))
        assertTrue(handle.calls.indexOf("clearHistory") < handle.calls.indexOf("destroy"))
        assertEquals("destroy", handle.calls.last())
    }

    @Test
    fun `부모에서 떼어 낸 뒤에 destroy 한다`() {
        val handle = RecordingHandle()

        BrowserTeardown(handle).destroy()

        assertTrue(
            handle.calls.indexOf("removeView(parent)") < handle.calls.indexOf("destroy")
        )
    }

    @Test
    fun `두 번 불러도 두 번째는 아무 것도 하지 않는다`() {
        val handle = RecordingHandle()
        val teardown = BrowserTeardown(handle)

        teardown.destroy()
        val afterFirst = handle.calls.toList()
        teardown.destroy()

        assertTrue(teardown.isFinished)
        assertEquals(afterFirst, handle.calls)
    }

    @Test
    fun `한 단계가 실패해도 나머지 단계와 destroy 는 계속한다`() {
        // clearHistory에서 예외가 나도 destroy까지 가야 누수가 남지 않는다.
        val handle = RecordingHandle(failOn = "clearHistory")

        BrowserTeardown(handle).destroy()

        assertTrue(handle.calls.contains("loadUrl(about:blank)"))
        assertTrue(handle.calls.contains("clearHistory"))
        assertTrue(handle.calls.contains("clearCallbacks"))
        assertTrue(handle.calls.contains("removeAllViews"))
        assertEquals("destroy", handle.calls.last())
    }

    @Test
    fun `실패 뒤에도 다시 부르면 두 번 정리하지 않는다`() {
        val handle = RecordingHandle(failOn = "clearCallbacks")
        val teardown = BrowserTeardown(handle)

        teardown.destroy()
        teardown.destroy()

        assertEquals(1, handle.calls.count { it == "destroy" })
        assertTrue(teardown.isFinished)
    }

    @Test
    fun `정리 전에는 끝난 상태가 아니다`() {
        val teardown = BrowserTeardown(RecordingHandle())

        assertFalse(teardown.isFinished)
    }
}
