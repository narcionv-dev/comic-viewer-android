package com.kkabi.comicviewer.ui.browser

/**
 * WebView 하나를 놓아줄 때 실제로 부르는 동작들.
 *
 * 테스트가 Android `WebView` 없이 파괴 순서를 확인할 수 있도록 얇은 인터페이스로 뺐다.
 * 실제 구현은 [BrowserState] 안의 비공개 어댑터(`WebViewTeardownHandle`)가 맡는다.
 */
interface BrowserWebViewHandle {
    fun stopLoading()

    /** 빈 문서로 바꿔 지금 페이지(미디어·자바스크립트 포함)를 내려놓는다. */
    fun loadBlank()

    fun clearHistory()

    /** WebView가 우리 쪽 객체(상태·람다)를 붙들지 않게 클라이언트와 리스너를 뗀다. */
    fun clearCallbacks()

    fun removeChildViews()

    /** 부모 `ViewGroup`에서 떼어 낸다(안 떼고 destroy 하면 일부 기기에서 누수가 남는다). */
    fun detachFromParent()

    fun destroy()
}

/**
 * WebView 파괴 절차의 한 단계. **선언 순서가 곧 실행 순서**다.
 *
 * 페이지를 먼저 내려놓고(로딩 중지 → about:blank), 남은 기록·콜백·자식 뷰를 떼어 낸 뒤,
 * 부모에서 분리하고 마지막에 `destroy()`한다. `destroy()`만 부르면 페이지 메모리와
 * 우리 상태를 가리키는 콜백이 그대로 남을 수 있다.
 */
internal enum class BrowserTeardownStep(val label: String) {
    STOP_LOADING("stopLoading"),
    LOAD_BLANK("loadUrl(about:blank)"),
    CLEAR_HISTORY("clearHistory"),
    CLEAR_CALLBACKS("clearCallbacks"),
    REMOVE_CHILD_VIEWS("removeAllViews"),
    DETACH_FROM_PARENT("removeView(parent)"),
    DESTROY("destroy");

    fun run(handle: BrowserWebViewHandle) {
        when (this) {
            STOP_LOADING -> handle.stopLoading()
            LOAD_BLANK -> handle.loadBlank()
            CLEAR_HISTORY -> handle.clearHistory()
            CLEAR_CALLBACKS -> handle.clearCallbacks()
            REMOVE_CHILD_VIEWS -> handle.removeChildViews()
            DETACH_FROM_PARENT -> handle.detachFromParent()
            DESTROY -> handle.destroy()
        }
    }
}

/**
 * WebView 하나를 정확히 한 번, 정해진 순서대로 정리한다.
 *
 * - 두 번 불러도 두 번째는 아무 것도 하지 않는다(이미 destroy 한 WebView에 다시 손대면 예외가 난다).
 * - 한 단계가 실패해도 나머지 단계는 계속한다. 파괴 도중의 예외 때문에 `destroy()`를 건너뛰면
 *   그게 바로 누수다.
 */
class BrowserTeardown(private val handle: BrowserWebViewHandle) {

    private var finished = false

    /** 이미 정리를 마쳤는지. */
    val isFinished: Boolean get() = finished

    fun destroy() {
        if (finished) return
        finished = true
        BrowserTeardownStep.entries.forEach { step -> runCatching { step.run(handle) } }
    }
}
