package com.kkabi.comicviewer.core.source

import com.kkabi.comicviewer.core.download.DownloadErrorType
import com.kkabi.comicviewer.core.parser.CountSource
import com.kkabi.comicviewer.core.parser.DigImage
import com.kkabi.comicviewer.core.parser.EpisodeList
import com.kkabi.comicviewer.core.parser.ExtractedEpisode
import com.kkabi.comicviewer.core.parser.ExtractionStage
import com.kkabi.comicviewer.core.parser.MutableSiteOrigins
import com.kkabi.comicviewer.core.parser.ParseOutcome
import com.kkabi.comicviewer.core.parser.ParserContext
import com.kkabi.comicviewer.core.parser.SiteEpisodeItem
import com.kkabi.comicviewer.core.parser.SiteParser
import com.kkabi.comicviewer.core.parser.SiteParserRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * URL 정규화(1) · Source 선택(2) · 회차 선택(3) 검증.
 */
class EpisodeSelectionTest {

    private fun episodes() = listOf(
        Episode("1", "1화", "https://comic.test/work/9/ep/1/", 1),
        Episode("2", "2화", "https://comic.test/work/9/ep/2/", 2),
        Episode("3", "3화", "https://comic.test/work/9/ep/3/", 3),
        Episode("4", "4화", "https://comic.test/work/9/ep/4/", 4),
        Episode("5", "5화", "https://comic.test/work/9/ep/5/", 5)
    )

    // ---------------------------------------------------------------- 3. 회차 선택

    @Test
    fun `ALL은 전체 회차를 고른다`() {
        val selected = EpisodeSelection.All.resolve(episodes())
        assertEquals(listOf("1", "2", "3", "4", "5"), selected.map { it.id })
    }

    @Test
    fun `CURRENT는 지금 회차 하나만 고른다`() {
        val selected = EpisodeSelection.Current.resolve(
            episodes(),
            currentUrl = "https://comic.test/work/9/ep/3/?utm_source=share"
        )
        assertEquals(listOf("3"), selected.map { it.id })
    }

    @Test
    fun `SINGLE은 지정한 회차 하나만 고른다`() {
        assertEquals(listOf("2"), EpisodeSelection.Single("2화").resolve(episodes()).map { it.id })
        assertEquals(
            listOf("4"),
            EpisodeSelection.Single("https://comic.test/work/9/ep/4/").resolve(episodes()).map { it.id }
        )
        assertEquals(listOf("5"), EpisodeSelection.Single("5").resolve(episodes()).map { it.id })
    }

    @Test
    fun `MULTIPLE은 지정한 회차만 회차 순서대로 고른다`() {
        val selected = EpisodeSelection.Multiple(listOf("4", "https://comic.test/work/9/ep/1/", "2화")).resolve(episodes())
        assertEquals(listOf("1", "2", "4"), selected.map { it.id })
    }

    @Test
    fun `RANGE는 시작부터 끝까지 포함하고 뒤집힌 범위는 비어 있다`() {
        assertEquals(
            listOf("2", "3", "4"),
            EpisodeSelection.Range(1, 3).resolve(episodes()).map { it.id }
        )
        assertTrue(EpisodeSelection.Range(3, 1).resolve(episodes()).isEmpty())
        assertTrue(EpisodeSelection.Range(10, 20).resolve(episodes()).isEmpty())
        assertEquals(
            listOf("5"),
            EpisodeSelection.Range(4, 99).resolve(episodes()).map { it.id }
        )
    }

    @Test
    fun `고르지 않은 회차는 결과에 없다`() {
        val selected = EpisodeSelection.Range(0, 0).resolve(episodes())
        assertEquals(listOf("1"), selected.map { it.id })
        assertTrue(selected.none { it.id == "2" || it.id == "3" })
    }

    // ---------------------------------------------------------------- 1. URL 정규화

    @Test
    fun `정규화는 추적 쿼리와 조각을 빼고 모바일 호스트와 끝 슬래시를 통일한다`() {
        val normalized = ComicUrls.canonicalize(
            "https://m.Example.com/comic/12/?utm_source=x&wr_id=9&id=7&fbclid=z#frag"
        )
        assertEquals("https://example.com/comic/12?id=7&wr_id=9", normalized)
    }

    @Test
    fun `콘텐츠 식별에 쓰는 쿼리는 지우지 않는다`() {
        val normalized = ComicUrls.canonicalize("https://example.com/board.php?bo_table=comic&wr_id=1234")
        assertEquals("https://example.com/board.php?bo_table=comic&wr_id=1234", normalized)
    }

    @Test
    fun `루트 주소의 슬래시는 유지한다`() {
        assertEquals("https://example.com/", ComicUrls.canonicalize("https://example.com"))
    }

    @Test
    fun `같은 리소스인지 정규화해서 비교한다`() {
        assertTrue(
            ComicUrls.sameResource(
                "https://m.example.com/comic/1/?utm_medium=share",
                "https://example.com/comic/1"
            )
        )
    }

    @Test
    fun `주소 정규화는 한글 경로를 인코딩한다`() {
        val normalized = ComicUrls.canonicalize("https://example.com/웹툰/1")
        assertTrue("인코딩돼야 해요: $normalized", normalized!!.contains("%"))
        assertEquals(normalized, ComicUrls.canonicalize("https://example.com/%EC%9B%B9%ED%88%B0/1"))
    }

    @Test
    fun `작품 ID와 회차 ID를 주소에서 뽑는다`() {
        assertEquals("123", ComicUrls.workId("https://example.com/work/123/episode/4"))
        assertNull(ComicUrls.workId("https://example.com/comic/1234"))
        assertEquals("55", ComicUrls.workId("https://example.com/view.php?work_id=55&ep=2"))

        assertEquals("1234", ComicUrls.episodeId("https://example.com/comic/1234"))
        assertEquals("77", ComicUrls.episodeId("https://example.com/board.php?bo_table=comic&wr_id=77"))
        assertEquals("99", ComicUrls.episodeId("https://example.com/view.php?no=99"))
    }

    @Test
    fun `마나토끼 게시판 주소는 회차 주소로 통일된다`() {
        val source = ManatokiComicSiteSource()
        assertEquals(
            "https://manatoki123.com/comic/1234",
            source.normalizeUrl("https://manatoki123.com/board.php?bo_table=comic&wr_id=1234")
        )
        assertEquals(
            "https://manatoki123.com/comic/9",
            source.normalizeUrl("https://manatoki123.com/comic/9")
        )
    }

    // ---------------------------------------------------------------- 2. Source 선택

    @Test
    fun `전용 소스가 있으면 범용보다 먼저 고른다`() {
        val registry = SourceRegistry(siteParsers = null)
        val resolution = registry.resolve("https://manatoki123.com/comic/1234")
        assertTrue(resolution is SourceRegistry.Resolution.Resolved)
        resolution as SourceRegistry.Resolution.Resolved
        assertEquals(SourceRegistry.Kind.DEDICATED, resolution.kind)
        assertEquals("manatoki", resolution.source.id)
    }

    @Test
    fun `전용 소스가 없으면 범용 소스로 간다`() {
        val registry = SourceRegistry(siteParsers = null)
        val resolution = registry.resolve("https://example.com/comic/1")
        resolution as SourceRegistry.Resolution.Resolved
        assertEquals(SourceRegistry.Kind.GENERIC, resolution.kind)
        assertEquals("generic", resolution.source.id)
    }

    @Test
    fun `해석할 수 없는 주소는 지원하지 않음으로 명확한 오류를 돌려준다`() {
        val registry = SourceRegistry(siteParsers = null)
        val resolution = registry.resolve("javascript:alert(1)")
        assertTrue(resolution is SourceRegistry.Resolution.Unsupported)
        assertEquals(DownloadErrorType.PARSE_ERROR, (resolution as SourceRegistry.Resolution.Unsupported).error.type)
    }

    @Test
    fun `allowGeneric이 꺼져 있으면 모르는 사이트를 지원하지 않음으로 돌려준다`() {
        val registry = SourceRegistry(
            comicSources = ComicSiteSourceRegistry(listOf(ManatokiComicSiteSource(), GenericComicSiteSource())),
            siteParsers = null,
            allowGeneric = false
        )
        val resolution = registry.resolve("https://unknown.example/comic/1")
        assertTrue(resolution is SourceRegistry.Resolution.Unsupported)
        assertEquals(DownloadErrorType.PARSE_ERROR, (resolution as SourceRegistry.Resolution.Unsupported).error.type)
    }

    @Test
    fun `기존 프로젝트 파서는 어댑터를 통해 소스로 선택되고 그대로 호출된다`() = runBlocking {
        val parser = FakeLegacyParser()
        val parsers = SiteParserRegistry(
            parsers = listOf(parser),
            origins = MutableSiteOrigins(mapOf(FakeLegacyParser.ID to "https://legacy.example"))
        )
        val registry = SourceRegistry(
            comicSources = ComicSiteSourceRegistry(listOf(ManatokiComicSiteSource(), GenericComicSiteSource())),
            siteParsers = parsers
        )

        val resolution = registry.resolve("https://legacy.example/work/1/ep/2")
        assertTrue(resolution is SourceRegistry.Resolution.Resolved)
        resolution as SourceRegistry.Resolution.Resolved
        assertEquals(SourceRegistry.Kind.LEGACY_PARSER, resolution.kind)
        assertEquals("parser:fake", resolution.source.id)

        val episodes = resolution.source.getEpisodes("https://legacy.example/work/1", NoopSession())
        assertEquals(listOf("10", "11"), episodes.map { it.id })

        val pages = resolution.source.getPages(episodes[0], NoopSession())
        assertTrue(pages is SourceResult.Success)
        pages as SourceResult.Success
        assertEquals(2, pages.pages.size)
        assertEquals("https://cdn.legacy.example/10-1.jpg", pages.pages[0].url)
        assertEquals("https://legacy.example/work/1/ep/10", pages.pages[0].referer)
    }

    @Test
    fun `레거시 파서가 브라우저 필요 오류를 내면 NeedsBrowser로 옮긴다`() = runBlocking {
        val parser = FakeLegacyParser(failure = true)
        val parsers = SiteParserRegistry(
            parsers = listOf(parser),
            origins = MutableSiteOrigins(mapOf(FakeLegacyParser.ID to "https://legacy.example"))
        )
        val registry = SourceRegistry(
            comicSources = ComicSiteSourceRegistry(listOf(GenericComicSiteSource())),
            siteParsers = parsers
        )
        val resolution = registry.resolve("https://legacy.example/work/1/ep/2") as SourceRegistry.Resolution.Resolved
        val result = resolution.source.getPages(Episode("2", "2화", "https://legacy.example/work/1/ep/2"), NoopSession())
        assertTrue("브라우저 필요여야 해요: $result", result is SourceResult.NeedsBrowser)
    }

    @Test
    fun `Generic 소스 getPages는 세션으로 페이지를 받아 이미지를 뽑는다`() = runBlocking {
        val html = """<html><body><img data-src="/comic/1/001.jpg" src="/img/blank.gif"></body></html>"""
        val session = object : SourceSession {
            override suspend fun getPage(url: String, headers: Map<String, String>): SourcePageResult =
                SourcePageResult.Ok(PageResponse(url, 200, "text/html", html))
        }
        val source = GenericComicSiteSource()
        val result = source.getPages(Episode("1", "", "https://example.com/comic/1"), session)
        assertTrue(result is SourceResult.Success)
        result as SourceResult.Success
        assertEquals(listOf("https://example.com/comic/1/001.jpg"), result.pages.map { it.url })
    }

    @Test
    fun `Generic 소스 getPages는 이미지가 없으면 조용히 성공하지 않는다`() = runBlocking {
        val session = object : SourceSession {
            override suspend fun getPage(url: String, headers: Map<String, String>): SourcePageResult =
                SourcePageResult.Ok(PageResponse(url, 200, "text/html", "<html><body></body></html>"))
        }
        val result = GenericComicSiteSource().getPages(Episode("1", "", "https://example.com/comic/1"), session)
        assertTrue(result is SourceResult.Failure)
        assertEquals(DownloadErrorType.PARSE_ERROR, (result as SourceResult.Failure).error.type)
    }

    private class NoopSession : SourceSession {
        override suspend fun getPage(url: String, headers: Map<String, String>): SourcePageResult =
            SourcePageResult.Failure(com.kkabi.comicviewer.core.download.DownloadErrors.parse("세션 없음"))
    }

    private class FakeLegacyParser(private val failure: Boolean = false) : SiteParser {
        override val id: String = ID
        override val displayName: String = "가짜 레거시"
        override val siteTargetKey: String = "fake_target"

        override fun canHandle(url: String): Boolean = url.contains("legacy.example")

        override suspend fun listWorks(listUrl: String, ctx: ParserContext): ParseOutcome<com.kkabi.comicviewer.core.parser.WorkList> =
            ParseOutcome.Failure(com.kkabi.comicviewer.core.error.ErrorClassifier.unsupportedSite(url = listUrl))

        override suspend fun listEpisodes(workUrl: String, ctx: ParserContext): ParseOutcome<EpisodeList> =
            ParseOutcome.Success(
                EpisodeList(
                    siteId = id,
                    workId = "1",
                    title = "작품",
                    episodes = listOf(
                        SiteEpisodeItem("10", "10화", "https://legacy.example/work/1/ep/10", 10),
                        SiteEpisodeItem("11", "11화", "https://legacy.example/work/1/ep/11", 11)
                    )
                ),
                ExtractionStage.API_JSON
            )

        override suspend fun extractImageUrls(episodeUrl: String, ctx: ParserContext): ParseOutcome<ExtractedEpisode> {
            if (failure) {
                return ParseOutcome.Failure(
                    com.kkabi.comicviewer.core.error.ErrorClassifier.classifyHttp(
                        statusCode = 503,
                        url = episodeUrl,
                        bodyHint = "<html>Just a moment... cf-challenge checking your browser</html>"
                    )
                )
            }
            return ParseOutcome.Success(
                ExtractedEpisode(
                    pageUrl = episodeUrl,
                    title = "10화",
                    workId = "1",
                    episodeId = "10",
                    images = listOf(
                        DigImage(0, "https://cdn.legacy.example/10-1.jpg", referer = episodeUrl),
                        DigImage(1, "https://cdn.legacy.example/10-2.jpg", referer = episodeUrl)
                    ),
                    expectedCount = 2,
                    expectedCountSource = CountSource.API_COUNT
                ),
                ExtractionStage.STATIC_HTML
            )
        }

        companion object {
            const val ID = "fake"
        }
    }
}
