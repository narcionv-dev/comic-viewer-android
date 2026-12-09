package com.kkabi.comicviewer.ui.home

/** 큰 브라우저 창에서 시스템 뒤로 가기를 눌렀을 때 할 일. */
enum class BrowserBackAction {
    /** 웹페이지 기록을 한 칸 뒤로. */
    WEB_BACK,

    /** 더 갈 페이지가 없다 — 창을 닫고 홈의 직전 탭으로 돌아간다. */
    CLOSE_WINDOW
}

/**
 * 홈 알약 탭과 "브라우저 큰 창"의 규칙.
 *
 * 브라우저는 이제 탭 안의 목록이 아니라 화면을 덮는 창으로 열린다. 그래서 알약 탭의 **마지막 칸**을
 * 누르면 창이 열리고, 창을 닫으면 마지막으로 보던 목록 탭으로 돌아간다(브라우저 칸은 목록 탭이 아니다).
 *
 * 화면(Compose)마다 같은 판단을 되풀이하지 않도록 규칙을 이 한 곳에 모은다 — 만화 홈(탭 5칸)과
 * 소설 홈(탭 3칸)이 같은 함수를 쓴다.
 */
object HomeTabNavigation {

    /** 알약 탭 목록에서 "브라우저" 칸의 위치. 늘 마지막 칸이다. */
    fun browserTabIndex(tabCount: Int): Int = (tabCount - 1).coerceAtLeast(0)

    /** 이 칸을 누르면 큰 브라우저 창이 열리는지(마지막 칸 = 브라우저). */
    fun opensBrowserWindow(index: Int, tabCount: Int): Boolean =
        index == browserTabIndex(tabCount)

    /** 이 칸이 목록 탭인지(브라우저 칸은 목록 탭이 아니다). */
    fun isListTab(index: Int, tabCount: Int): Boolean =
        index >= 0 && index < browserTabIndex(tabCount)

    /** 목록 탭으로 쓸 수 있는 칸으로 맞춘다(브라우저 칸·범위 밖 값은 마지막 목록 탭으로). */
    fun listTab(index: Int, tabCount: Int): Int =
        index.coerceIn(0, (browserTabIndex(tabCount) - 1).coerceAtLeast(0))

    /** 큰 창을 닫은 뒤 돌아갈 탭. 직전에 보던 목록 탭을 그대로 쓰되 범위를 지킨다. */
    fun tabAfterClose(previousTab: Int, tabCount: Int): Int = listTab(previousTab, tabCount)

    /** 시스템 뒤로 가기 한 번 — 웹 뒤로 갈 곳이 있으면 웹, 없으면 창 닫기. */
    fun backAction(canGoBack: Boolean): BrowserBackAction =
        if (canGoBack) BrowserBackAction.WEB_BACK else BrowserBackAction.CLOSE_WINDOW
}
