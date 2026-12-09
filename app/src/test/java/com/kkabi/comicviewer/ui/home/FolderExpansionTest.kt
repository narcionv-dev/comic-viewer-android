package com.kkabi.comicviewer.ui.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 홈 "저장됨" 탭의 폴더 펼침 상태 검증.
 *
 * 예전에는 `folders.size`를 키로 써서 화를 하나 더 저장하는 순간 펼쳐 둔 폴더가 전부 접혔다.
 * 지금은 작품 키만 들고 다니므로 목록이 바뀌어도 펼침이 유지된다.
 */
class FolderExpansionTest {

    private val a = "series:a"
    private val b = "series:b"

    @Test
    fun `펼친 폴더는 목록이 바뀌어도 그대로 펼쳐 있다`() {
        var open = FolderExpansion.open(emptySet(), a)
        assertTrue(FolderExpansion.isOpen(open, a))

        // 폴더가 하나 늘어도(화를 하나 더 저장해도) 펼침은 유지된다.
        val folders = listOf(a, b)
        open = FolderExpansion.seed(open, folders, seeded = true)
        assertTrue(FolderExpansion.isOpen(open, a))
        assertFalse(FolderExpansion.isOpen(open, b))
    }

    @Test
    fun `토글은 그 폴더만 바꾼다`() {
        val both = FolderExpansion.open(FolderExpansion.open(emptySet(), a), b)
        val onlyB = FolderExpansion.toggle(both, a)
        assertFalse(FolderExpansion.isOpen(onlyB, a))
        assertTrue(FolderExpansion.isOpen(onlyB, b))
        // 접힌 것을 다시 펼친다.
        assertTrue(FolderExpansion.isOpen(FolderExpansion.toggle(onlyB, a), a))
    }

    @Test
    fun `처음 목록이 왔을 때 폴더가 하나뿐이면 그 폴더를 펼친다`() {
        val seeded = FolderExpansion.seed(emptySet(), listOf(a), seeded = false)
        assertEquals(setOf(a), seeded)
    }

    @Test
    fun `이미 정했거나 사용자가 접었으면 다시 펼치지 않는다`() {
        // 한 번 정한 뒤에는 폴더가 하나가 되어도 저절로 펼치지 않는다.
        assertEquals(emptySet<String>(), FolderExpansion.seed(emptySet(), listOf(a), seeded = true))
        // 폴더가 둘 이상이면 접어 둔 채로 시작한다.
        assertEquals(emptySet<String>(), FolderExpansion.seed(emptySet(), listOf(a, b), seeded = false))
    }

    @Test
    fun `저장했다가 다시 읽어도 같은 키가 남는다`() {
        val open = setOf(b, a)
        val saved = FolderExpansion.toList(open)
        assertEquals(listOf(a, b), saved)
        assertEquals(open, FolderExpansion.fromList(saved))
    }

    @Test
    fun `사라진 폴더의 키는 정리한다`() {
        val open = setOf(a, b)
        assertEquals(setOf(b), FolderExpansion.prune(open, listOf(b)))
    }
}
