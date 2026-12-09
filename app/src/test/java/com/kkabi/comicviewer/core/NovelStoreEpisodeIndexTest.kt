package com.kkabi.comicviewer.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * [NovelStore]의 회차 목록 캐시(`_series.json`의 `episodes`) 검증.
 *
 * 마루마루처럼 회차 목록을 따로 받는 사이트에서, 화를 저장한 뒤 목록을 남겨 두고 다음 실행에서 다시 받지 않게 한다.
 */
class NovelStoreEpisodeIndexTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val url = "https://marumaru115.com/novel/48744/2383247"
    private val key = NovelStore.seriesKeyOf("https://marumaru115.com/novel/48744/2383247")

    private fun chapter(): NovelChapter = NovelChapter(
        title = "1화 찢어진 하늘 그리고 버려진 반지",
        url = url,
        seriesTitle = "버그로 각성 첫날 세계 최강 헌터",
        paragraphs = listOf("첫 문단입니다. 하늘이 붉게 물들었다.", "둘째 문단입니다. 허공이 갈라졌다.")
    )

    @Test
    fun `회차 목록을 남기고 그대로 다시 읽는다`() = runBlocking {
        val store = NovelStore(temp.newFolder("novels"))
        val episodes = (1..3).associate { it to (2383248 - it).toString() }

        assertTrue(store.saveEpisodeIndex(key, episodes))
        assertEquals(episodes, store.episodeIndex(key))
        // 저장한 화가 없으면 보관함 목록에는 나오지 않는다.
        assertTrue(store.library.value.isEmpty())
    }

    @Test
    fun `같은 목록은 다시 쓰지 않고 새 회차만 더한다`() = runBlocking {
        val store = NovelStore(temp.newFolder("novels"))
        val first = mapOf(1 to "101", 2 to "102")
        assertTrue(store.saveEpisodeIndex(key, first))
        assertFalse(store.saveEpisodeIndex(key, first))

        assertTrue(store.saveEpisodeIndex(key, mapOf(3 to "103")))

        assertEquals(mapOf(1 to "101", 2 to "102", 3 to "103"), store.episodeIndex(key))
    }

    @Test
    fun `앱을 다시 켠 것처럼 새로 만들어도 목록과 작품명이 남아 있다`() = runBlocking {
        val root = temp.newFolder("novels")
        val first = NovelStore(root)
        first.saveEpisodeIndex(key, (1..5).associate { it to (1000 + it).toString() })
        first.saveChapter(chapter())

        val second = NovelStore(root)

        assertEquals((1..5).associate { it to (1000 + it).toString() }, second.episodeIndex(key))
        val series = second.library.value.single()
        assertEquals("버그로 각성 첫날 세계 최강 헌터", series.title)
        assertEquals(1, series.chapterCount)
        // 화를 저장한 뒤에도 목록이 지워지지 않는다.
        assertEquals((1..5).associate { it to (1000 + it).toString() }, second.episodeIndex(key))
    }

    @Test
    fun `화를 먼저 저장한 뒤 목록을 남겨도 작품명이 유지된다`() = runBlocking {
        val store = NovelStore(temp.newFolder("novels"))
        store.saveChapter(chapter())

        store.saveEpisodeIndex(key, mapOf(1 to "2383247", 2 to "2383240"))

        assertEquals(mapOf(1 to "2383247", 2 to "2383240"), store.episodeIndex(key))
        assertEquals("버그로 각성 첫날 세계 최강 헌터", store.library.value.single().title)
    }

    @Test
    fun `작품 폴더를 지우면 목록도 함께 사라진다`() = runBlocking {
        val root = temp.newFolder("novels")
        val store = NovelStore(root)
        store.saveChapter(chapter())
        store.saveEpisodeIndex(key, mapOf(1 to "2383247"))

        store.deleteSeries(key)

        assertEquals(emptyMap<Int, String>(), store.episodeIndex(key))
        assertTrue(store.library.value.isEmpty())
        assertTrue(File(root, key).let { !it.exists() })
    }

    @Test
    fun `깨진 작품 정보 파일은 빈 목록으로 본다`() = runBlocking {
        val root = temp.newFolder("novels")
        val store = NovelStore(root)
        store.saveChapter(chapter())
        File(File(root, key), NovelStore.SERIES_META_NAME).writeText("{ 깨진 json", Charsets.UTF_8)

        assertEquals(emptyMap<Int, String>(), store.episodeIndex(key))
        // 작품명은 화에 적힌 값으로 대신한다.
        assertEquals(1, store.library.value.size)
    }
}
