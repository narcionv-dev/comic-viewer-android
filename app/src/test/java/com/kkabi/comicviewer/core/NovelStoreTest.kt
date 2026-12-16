package com.kkabi.comicviewer.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 소설 저장소(작품별 폴더) 검증. 안드로이드 기기 없이 JVM에서 [TemporaryFolder]로 돈다.
 */
class NovelStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun store(): NovelStore = NovelStore(temp.newFolder("novels"))

    private fun chapter(
        number: Int,
        seriesTitle: String? = "검은 바다",
        next: Boolean = true
    ): NovelChapter = NovelChapter(
        title = "이야기 ${number}화",
        url = "https://novelpia.com/novel/1234/$number",
        prevUrl = if (number > 1) "https://novelpia.com/novel/1234/${number - 1}" else null,
        nextUrl = if (next) "https://novelpia.com/novel/1234/${number + 1}" else null,
        seriesTitle = seriesTitle,
        paragraphs = listOf(
            "${number}화 첫 문단입니다. 바람이 거세게 불었다.",
            "${number}화 둘째 문단입니다. \"여기서 멈출 수는 없어.\""
        )
    )

    // ---------------------------------------------------------------- 저장·불러오기

    @Test
    fun `저장한 화는 제목 이전다음 화 작품명 본문까지 그대로 돌아온다`() = runBlocking {
        val store = store()
        val saved = chapter(3)

        assertTrue(store.saveChapter(saved))

        val loaded = store.loadChapter(saved.url)
        assertNotNull("저장본을 열 수 있어야 해요", loaded)
        loaded!!
        assertEquals(saved.title, loaded.title)
        assertEquals(saved.url, loaded.url)
        assertEquals(saved.prevUrl, loaded.prevUrl)
        assertEquals(saved.nextUrl, loaded.nextUrl)
        assertEquals("검은 바다", loaded.seriesTitle)
        assertEquals(saved.paragraphs, loaded.paragraphs)
        assertTrue(store.isSaved(saved.url))
        assertNull(store.loadChapter("https://novelpia.com/novel/1234/99"))
    }

    @Test
    fun `앱을 다시 켠 것처럼 새로 만들어도 저장본과 목록이 남아 있다`() = runBlocking {
        val root = temp.newFolder("novels")
        val first = NovelStore(root)
        first.saveChapter(chapter(1))
        first.saveChapter(chapter(2))

        val second = NovelStore(root)

        assertEquals(1, second.library.value.size)
        val series = second.library.value.single()
        assertEquals("검은 바다", series.title)
        assertEquals(2, series.chapterCount)
        assertEquals(listOf("이야기 1화", "이야기 2화"), series.chapters.map { it.title })
        assertTrue(series.lastSavedAtMillis > 0L)
        assertNotNull(second.loadChapter("https://novelpia.com/novel/1234/2"))
    }

    @Test
    fun `같은 작품의 화는 주소가 달라도 한 폴더에 모이고 다른 작품은 나뉜다`() = runBlocking {
        val root = temp.newFolder("novels")
        val store = NovelStore(root)
        store.saveChapter(chapter(1))
        store.saveChapter(
            NovelChapter(
                title = "1화 다른 작품",
                url = "https://novelpia.com/novel/9999/1",
                seriesTitle = "달빛 아래",
                paragraphs = listOf("다른 작품의 첫 문단입니다. 조용한 방에 촛불이 흔들렸다.")
            )
        )

        val library = store.library.value
        assertEquals(2, library.size)
        assertEquals(
            setOf("novelpia.com_novel_1234", "novelpia.com_novel_9999"),
            library.map { it.key }.toSet()
        )
        assertEquals(listOf("검은 바다", "달빛 아래"), library.map { it.title }.sorted())
    }

    @Test
    fun `화를 지우면 마지막 화일 때 빈 작품 폴더도 지운다`() = runBlocking {
        val root = temp.newFolder("novels")
        val store = NovelStore(root)
        store.saveChapter(chapter(1))
        store.saveChapter(chapter(2))
        val key = store.library.value.single().key

        store.deleteChapter(key, chapter(2).url)

        assertEquals(1, store.library.value.single().chapterCount)
        assertFalse(store.isSaved(chapter(2).url))
        assertTrue(store.isSaved(chapter(1).url))

        store.deleteChapter(key, chapter(1).url)

        assertTrue("빈 폴더는 남기지 않아요: ${store.library.value}", store.library.value.isEmpty())
        assertTrue(File(root, key).listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `작품 폴더를 통째로 지운다`() = runBlocking {
        val root = temp.newFolder("novels")
        val store = NovelStore(root)
        store.saveChapter(chapter(1))
        store.saveChapter(chapter(2))
        val key = store.library.value.single().key

        store.deleteSeries(key)

        assertTrue(store.library.value.isEmpty())
        assertFalse(File(root, key).exists())
        assertNull(store.loadChapter(chapter(1).url))
    }

    @Test
    fun `깨진 JSON과 임시 파일은 건너뛴다`() = runBlocking {
        val root = temp.newFolder("novels")
        val store = NovelStore(root)
        store.saveChapter(chapter(1))
        val dir = File(root, store.library.value.single().key)

        File(dir, "broken.json").writeText("{ 이건 JSON이 아니에요")
        File(dir, "half.json.part-1a2b3c4d").writeText("{ \"url\": \"https://novelpia.com/novel/1234/9\" }")

        val reopened = NovelStore(root)

        assertEquals(1, reopened.library.value.single().chapterCount)
        assertNull(reopened.loadChapter("https://novelpia.com/novel/1234/9"))
    }

    @Test
    fun `같은 화를 다시 저장하면 덮어쓴다`() = runBlocking {
        val root = temp.newFolder("novels")
        val store = NovelStore(root)
        store.saveChapter(chapter(1))
        val updated = chapter(1).copy(paragraphs = listOf("고친 문단입니다. 다시 저장했습니다."))

        assertTrue(store.saveChapter(updated))

        assertEquals(1, store.library.value.single().chapterCount)
        assertEquals(listOf("고친 문단입니다. 다시 저장했습니다."), store.loadChapter(updated.url)?.paragraphs)
        // 임시 파일이 남지 않는다.
        val dir = File(root, store.library.value.single().key)
        assertTrue(
            "임시 파일이 남으면 안 돼요: ${dir.list().orEmpty().toList()}",
            dir.listFiles().orEmpty().none { it.name.contains(".part-") }
        )
    }

    // ---------------------------------------------------------------- seriesKey

    @Test
    fun `작품 키는 호스트와 작품 번호까지 쓴다`() {
        assertEquals(
            "novelpia.com_novel_1234",
            NovelStore.seriesKeyOf("https://novelpia.com/novel/1234/5678")
        )
        assertEquals(
            "munpia.com_novel_1234",
            NovelStore.seriesKeyOf("https://www.munpia.com/novel/1234/3")
        )
        assertEquals(
            "site.com_novel_my-story",
            NovelStore.seriesKeyOf("https://site.com/novel/my-story/ep1")
        )
        assertEquals("example.com_a", NovelStore.seriesKeyOf("https://example.com/a"))
        assertEquals("example.com", NovelStore.seriesKeyOf("https://example.com/"))
        // 작품 번호를 알 수 없는 뷰어 주소는 주소 그대로 둔다(화마다 나뉜다).
        assertEquals("site.com_viewer_5678", NovelStore.seriesKeyOf("https://site.com/viewer/5678"))
        // 한글 제목 주소도 서로 다른 작품이 한 폴더에 섮이지 않는다.
        assertTrue(
            NovelStore.seriesKeyOf("https://site.com/novel/검은바다/1") !=
                NovelStore.seriesKeyOf("https://site.com/novel/달빛아래/1")
        )
        // 작품 번호가 쿼리로 오는 사이트도 작품별로 나뉜다.
        assertEquals(
            "series.naver.com_novel_detail.series_productno-1234567",
            NovelStore.seriesKeyOf("https://series.naver.com/novel/detail.series?productNo=1234567")
        )
    }

    @Test
    fun `폴더 이름에 쓸 수 없는 글자는 바꾼다`() {
        assertEquals("a_b", NovelStore.safeFolder("a/b"))
        assertEquals("a_b", NovelStore.safeFolder("../a//b"))
        assertEquals("", NovelStore.safeFolder("   "))
        assertTrue(NovelStore.safeFolder("가".repeat(200)).length <= 80)
    }

    // ---------------------------------------------------------------- .txt 병합

    @Test
    fun `저장한 화를 순서대로 이어 붙여 txt 본문을 만든다`() = runBlocking {
        val store = store()
        // 거꾸로 저장해도 회차 번호 순서로 나온다.
        store.saveChapter(chapter(2))
        store.saveChapter(chapter(1))

        val key = store.library.value.single().key
        val text = store.seriesText(key)

        val expected = buildString {
            append("검은 바다").append("\r\n\r\n")
            append("--- 이야기 1화 ---").append("\r\n\r\n")
            append("1화 첫 문단입니다. 바람이 거세게 불었다.").append("\r\n\r\n")
            append("1화 둘째 문단입니다. \"여기서 멈출 수는 없어.\"").append("\r\n\r\n")
            append("--- 이야기 2화 ---").append("\r\n\r\n")
            append("2화 첫 문단입니다. 바람이 거세게 불었다.").append("\r\n\r\n")
            append("2화 둘째 문단입니다. \"여기서 멈출 수는 없어.\"").append("\r\n")
        }
        assertEquals(expected, text)
        assertFalse("BOM이 없어야 해요", text.startsWith("\uFEFF"))
    }

    @Test
    fun `작품명 줄을 빼고 본문만 만들 수 있다`() = runBlocking {
        val store = store()
        store.saveChapter(chapter(1))

        val text = store.seriesText(store.library.value.single().key, includeTitle = false)

        assertTrue(text.startsWith("--- 이야기 1화 ---\r\n\r\n"))
        assertFalse(text.contains("검은 바다"))
    }

    @Test
    fun `회차 번호가 없으면 다음 화 링크를 따라 순서를 정한다`() = runBlocking {
        val store = store()
        val prologue = NovelChapter(
            title = "프롤로그",
            url = "https://novelpia.com/novel/1234/intro",
            nextUrl = "https://novelpia.com/novel/1234/body",
            paragraphs = listOf("프롤로그 문단입니다. 모든 이야기의 시작.")
        )
        val body = NovelChapter(
            title = "본편",
            url = "https://novelpia.com/novel/1234/body",
            prevUrl = prologue.url,
            nextUrl = "https://novelpia.com/novel/1234/after",
            paragraphs = listOf("본편 문단입니다. 이야기가 이어졌다.")
        )
        val after = NovelChapter(
            title = "에필로그",
            url = "https://novelpia.com/novel/1234/after",
            prevUrl = body.url,
            paragraphs = listOf("에필로그 문단입니다. 그리고 끝났다.")
        )
        // 뒤에서부터 저장해도 링크 순서를 따른다.
        store.saveChapter(after)
        store.saveChapter(body)
        store.saveChapter(prologue)

        val key = store.library.value.single().key
        val text = store.seriesText(key, includeTitle = false)

        val prologueIndex = text.indexOf("프롤로그")
        val bodyIndex = text.indexOf("본편")
        val afterIndex = text.indexOf("에필로그")
        assertTrue("프롤로그가 먼저여야 해요", prologueIndex in 0 until bodyIndex)
        assertTrue("본편이 에필로그보다 먼저여야 해요", bodyIndex in 0 until afterIndex)
        assertEquals(
            listOf("프롤로그", "본편", "에필로그"),
            store.chapters(key).map { it.title }
        )
    }

    @Test
    fun `저장한 화가 없으면 빈 문자열이다`() {
        val store = store()
        assertEquals("", store.seriesText("novelpia.com_novel_404"))
        assertTrue(store.chapters("novelpia.com_novel_404").isEmpty())
    }

    @Test
    fun `화의 작품 정보는 저장 폴더 키와 같다`() {
        val chapter = chapter(3)
        val series = chapter.series()

        assertEquals(NovelStore.seriesKeyOf(chapter.url), series.key)
        assertEquals("검은 바다", series.title)
    }

    @Test
    fun `작품명을 모르면 주소 조각이 아니라 호스트를 쓴다`() = runBlocking {
        val store = store()
        store.saveChapter(
            NovelChapter(
                title = "12화",
                url = "https://novelpia.com/novel/1234/12",
                seriesTitle = null,
                paragraphs = listOf("작품명을 알 수 없는 화의 문단입니다. 그래도 저장은 됩니다.")
            )
        )

        assertEquals("novelpia.com", store.library.value.single().title)
        assertEquals("novelpia.com_novel_1234", store.library.value.single().key)
    }

    @Test
    fun `화 요약은 글자 수와 문단 수를 담는다`() = runBlocking {
        val store = store()
        store.saveChapter(chapter(1))

        val summary = store.library.value.single().chapters.single()
        assertEquals("이야기 1화", summary.title)
        assertEquals(2, summary.paragraphCount)
        assertEquals(
            chapter(1).paragraphs.sumOf { it.length },
            summary.charCount
        )
        assertEquals(1, summary.number)
        assertTrue(summary.savedAtMillis > 0L)
    }

    // ---------------------------------------------------------------- 공유 내보내기용 값

    @Test
    fun `회차 본문 목록은 회차 순서대로 돌려준다`() = runBlocking {
        val store = store()
        store.saveChapter(chapter(2))
        store.saveChapter(chapter(1))
        val key = store.library.value.single().key

        val chapters = store.seriesChapters(key)

        assertEquals(listOf("이야기 1화", "이야기 2화"), chapters.map { it.title })
        assertEquals(chapter(1).paragraphs, chapters.first().paragraphs)
        assertTrue(store.seriesChapters("novelpia.com_novel_404").isEmpty())
    }

    @Test
    fun `작품명을 저장본에서 바로 읽는다`() = runBlocking {
        val store = store()
        store.saveChapter(chapter(1))

        assertEquals("검은 바다", store.seriesTitle(store.library.value.single().key))
    }
}
