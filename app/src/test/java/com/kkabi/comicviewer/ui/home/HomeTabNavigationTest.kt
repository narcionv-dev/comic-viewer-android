package com.kkabi.comicviewer.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 홈 알약 탭과 "브라우저 큰 창"의 규칙([HomeTabNavigation]) 검증.
 *
 * 브라우저는 탭 안의 목록이 아니라 화면을 덮는 창으로 열린다. 그래서
 * - 마지막 칸(브라우저)을 누르면 창이 열리고,
 * - 창을 닫으면 직전 목록 탭으로 돌아오며,
 * - 시스템 뒤로 가기는 웹 뒤로 갈 곳이 있을 때만 웹으로 가고, 없으면 창을 닫는다.
 *
 * 만화 홈(탭 5칸)과 소설 홈(탭 3칸)이 같은 함수를 쓰므로 두 경우를 함께 확인한다.
 */
class HomeTabNavigationTest {

    private val comicTabs = 5
    private val novelTabs = 3

    @Test
    fun `브라우저 칸은 언제나 마지막 칸이다`() {
        assertEquals(4, HomeTabNavigation.browserTabIndex(comicTabs))
        assertEquals(2, HomeTabNavigation.browserTabIndex(novelTabs))
    }

    @Test
    fun `마지막 칸을 누르면 큰 창이 열린다`() {
        assertTrue(HomeTabNavigation.opensBrowserWindow(4, comicTabs))
        assertTrue(HomeTabNavigation.opensBrowserWindow(2, novelTabs))

        // 나머지 칸은 목록 탭이다.
        assertFalse(HomeTabNavigation.opensBrowserWindow(0, comicTabs))
        assertFalse(HomeTabNavigation.opensBrowserWindow(3, comicTabs))
        assertFalse(HomeTabNavigation.opensBrowserWindow(1, novelTabs))
    }

    @Test
    fun `목록 탭과 브라우저 칸을 구분한다`() {
        assertTrue(HomeTabNavigation.isListTab(3, comicTabs))
        assertTrue(HomeTabNavigation.isListTab(1, novelTabs))
        assertFalse(HomeTabNavigation.isListTab(4, comicTabs))
        assertFalse(HomeTabNavigation.isListTab(2, novelTabs))
        // 범위 밖 값은 목록 탭이 아니다.
        assertFalse(HomeTabNavigation.isListTab(-1, comicTabs))
        assertFalse(HomeTabNavigation.isListTab(5, comicTabs))
    }

    @Test
    fun `창을 닫으면 직전 목록 탭으로 돌아간다`() {
        assertEquals(0, HomeTabNavigation.tabAfterClose(0, comicTabs))
        assertEquals(3, HomeTabNavigation.tabAfterClose(3, comicTabs))
        assertEquals(1, HomeTabNavigation.tabAfterClose(1, novelTabs))
    }

    @Test
    fun `직전 값이 브라우저 칸이거나 범위 밖이면 마지막 목록 탭으로 맞춘다`() {
        // 예전 저장 상태가 브라우저 칸(4)을 들고 있어도 빈 화면이 되지 않는다.
        assertEquals(3, HomeTabNavigation.tabAfterClose(4, comicTabs))
        assertEquals(1, HomeTabNavigation.tabAfterClose(2, novelTabs))
        assertEquals(3, HomeTabNavigation.tabAfterClose(99, comicTabs))
        assertEquals(0, HomeTabNavigation.tabAfterClose(-5, comicTabs))
    }

    @Test
    fun `목록 탭이 하나뿐인 탭 목록에도 안전하다`() {
        // 탭이 2칸(목록 1 + 브라우저 1)이면 목록 탭은 0 하나뿐이다.
        assertEquals(1, HomeTabNavigation.browserTabIndex(2))
        assertEquals(0, HomeTabNavigation.listTab(1, 2))
        assertEquals(0, HomeTabNavigation.tabAfterClose(1, 2))
    }

    @Test
    fun `웹 뒤로 갈 곳이 있으면 웹 뒤로 간다`() {
        assertEquals(BrowserBackAction.WEB_BACK, HomeTabNavigation.backAction(canGoBack = true))
    }

    @Test
    fun `더 갈 페이지가 없으면 창을 닫는다`() {
        assertEquals(BrowserBackAction.CLOSE_WINDOW, HomeTabNavigation.backAction(canGoBack = false))
    }
}
