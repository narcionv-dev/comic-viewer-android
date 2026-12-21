package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.dig.DigQueueJson
import com.kkabi.comicviewer.core.error.ErrorClassifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GenericConfiguredSiteParserTest {

    private val sourceA = ConfiguredSiteSource("A", "https://alpha.example.test", true, 1)
    private val sourceB = ConfiguredSiteSource("B", "https://beta.example.test", true, 2)

    @Test
    fun `canHandle only accepts episode URLs on configured source origins`() {
        val parser = GenericConfiguredSiteParser(
            sourceProvider = MutableConfiguredSiteSources(listOf(sourceA)),
            sourcePacingMillis = 0
        )

        assertTrue(parser.canHandle("https://alpha.example.test/episode/42.html"))
        assertFalse(parser.canHandle("https://unmapped.example.test/episode/42.html"))
        assertFalse(parser.canHandle("https://alpha.example.test/episode/not-an-id!"))
    }

    @Test
    fun `source priority is sorted and request failure falls through to next configured origin`() = runBlocking {
        val fetcher = FixtureFetcher(failAlpha = true)
        val parser = GenericConfiguredSiteParser(
            sourceProvider = MutableConfiguredSiteSources(listOf(sourceB, sourceA)),
            sourcePacingMillis = 0
        )
        val result = parser.extractImageUrls(
            "https://alpha.example.test/episode/42.html",
            ParserContext(fetcher = fetcher, origin = "")
        ) as ParseOutcome.Success

        assertEquals("https://beta.example.test", result.value.sourceUrl)
        assertEquals("https://alpha.example.test/api/detail/42", fetcher.calls[0].url)
        assertEquals("https://beta.example.test/api/detail/42", fetcher.calls[1].url)
        assertEquals(2, fetcher.calls.count { it.url.endsWith("/api/detail/42") })
        assertEquals(1, result.value.expectedCount)
        assertEquals("7", result.value.workId)
        assertEquals("42", result.value.episodeId)
        assertEquals("Fixture Work", result.value.seriesTitle)
        assertEquals(
            "https://cdn.example.test/root/kr/03/7/p01.jpg",
            result.value.images.single().url
        )
        assertTrue(fetcher.calls.all { it.headers["Cookie"] == "" })
    }

    @Test
    fun `first successful configured source is selected by priority`() = runBlocking {
        val fetcher = FixtureFetcher(failAlpha = false)
        val parser = GenericConfiguredSiteParser(
            sourceProvider = MutableConfiguredSiteSources(listOf(sourceB, sourceA)),
            sourcePacingMillis = 0
        )
        val result = parser.extractImageUrls(
            "https://alpha.example.test/episode/42",
            ParserContext(fetcher = fetcher, origin = "")
        ) as ParseOutcome.Success

        assertEquals("https://alpha.example.test", result.value.sourceUrl)
        assertFalse(fetcher.calls.any { it.url.startsWith("https://beta.example.test") })
    }

    @Test
    fun `empty image list is a classified failure`() = runBlocking {
        val fetcher = FixtureFetcher(failAlpha = false, urlsValue = " , ")
        val parser = GenericConfiguredSiteParser(
            sourceProvider = MutableConfiguredSiteSources(listOf(sourceA)),
            sourcePacingMillis = 0
        )
        val result = parser.extractImageUrls(
            "https://alpha.example.test/episode/42",
            ParserContext(fetcher = fetcher, origin = "")
        )

        assertTrue(result is ParseOutcome.Failure)
    }

    @Test
    fun `queue metadata records source work episode image count and collection time`() {
        val json = DigQueueJson.buildMetaJson(
            url = "https://alpha.example.test/episode/42",
            title = "Episode",
            prevUrl = null,
            nextUrl = null,
            seriesTitle = "Fixture Work",
            seriesKey = "7",
            savedAtMillis = 1_700_000_001_000,
            collectedAtMillis = 1_700_000_000_500,
            totalBytes = 0,
            verified = emptyList(),
            originalUrls = emptyList(),
            cdnHosts = emptyList(),
            expectedCount = 1,
            expectedCountSource = CountSource.API_COUNT,
            parserId = GenericConfiguredSiteParser.ID,
            sourceUrl = "https://alpha.example.test",
            workTitle = "Fixture Work",
            workId = "7",
            episodeId = "42",
            sourceCollectedAtMillis = 1_700_000_000_000
        )

        assertTrue(json.contains("\"sourceUrl\": \"https://alpha.example.test\""))
        assertTrue(json.contains("\"workTitle\": \"Fixture Work\""))
        assertTrue(json.contains("\"workId\": \"7\""))
        assertTrue(json.contains("\"episodeId\": \"42\""))
        assertTrue(json.contains("\"imageCount\": 1"))
        assertTrue(json.contains("\"collectedAt\": \"2023-11-14T22:13:20Z\""))
    }

    private class FixtureFetcher(
        private val failAlpha: Boolean,
        private val urlsValue: String = "p01.jpg"
    ) : PageFetcher {
        data class Call(val url: String, val headers: Map<String, String>)
        val calls = mutableListOf<Call>()

        override suspend fun get(url: String, headers: Map<String, String>, accept: String?): FetchOutcome {
            calls += Call(url, headers.toMap())
            if (url.startsWith("https://alpha.example.test/api/") && failAlpha) {
                return FetchOutcome.Failure(ErrorClassifier.classifyHttp(503, url))
            }
            if (url.endsWith("/api/detail/42")) {
                return FetchOutcome.Success(
                    FetchResult(
                        url,
                        200,
                        """{"data":{"urls":"$urlsValue","folder3":"03/7","id":"42","workId":"7","workTitle":"Fixture Work"}}""",
                        "application/json"
                    )
                )
            }
            if (url.endsWith("/js/config.js")) {
                return FetchOutcome.Success(
                    FetchResult(url, 200, "export const dnsSrc2 = \"https://cdn.example.test/root/\";", "text/javascript")
                )
            }
            return FetchOutcome.Failure(ErrorClassifier.classifyHttp(404, url))
        }
    }
}
