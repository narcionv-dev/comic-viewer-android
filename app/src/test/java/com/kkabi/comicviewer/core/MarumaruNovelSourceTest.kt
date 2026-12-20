package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 마루마루 소스 검증. 네트워크를 타지 않도록 [SiteHttp]에 가짜 사이트를 넣는다.
 *
 * 사이트의 실제 응답 모양(2026-12 확인)을 그대로 흉내 낸다.
 * - 회차 목록: `size`를 크게 보내도 100건까지만 온다(`total` 200).
 * - 회차 정보: `item.title`·`item.embed_url`.
 * - 본문: UTF-8 평문, 줄바꿈이 문단.
 */
class MarumaruNovelSourceTest {

    private fun source(site: FakeSite): MarumaruNovelSource =
        MarumaruNovelSource(http = site, retryDelayMillis = 0L)

    private fun url(number: Int, host: String = "marumaru118.com"): String =
        "https://$host/novel/${FakeSite.WORK_ID}/${FakeSite.idOf(number)}"

    // ---------------------------------------------------------------- 회차 목록

    @Test
    fun `목록을 페이지로 나눠 모두 받아 합치고 번호순 이웃 화를 만든다`() {
        val site = FakeSite()

        val chapter = source(site).load(url(101))

        assertEquals("101 화 제목", chapter.title)
        assertEquals("시험작 소설", chapter.seriesTitle)
        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(101)}", chapter.url)
        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(100)}", chapter.prevUrl)
        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(102)}", chapter.nextUrl)
        // 100건씩 두 페이지(total 200)면 두 번만 받고 멈춘다.
        assertEquals(2, site.listRequests.size)
        assertTrue(site.listRequests[0].url.contains("page=0"))
        assertTrue(site.listRequests[1].url.contains("page=1"))
        // 목록·작품 정보 요청에는 사이트 표식 헤더가 붙는다.
        assertEquals("marumaru", site.listRequests[0].headers["X-Site"])
        assertEquals("application/json", site.listRequests[0].headers["Accept"])
        assertEquals("https://marumaru118.com/", site.listRequests[0].headers["Referer"])
        assertTrue(site.listRequests.all { it.url.startsWith("https://marumaru118.com/api/works/") })
        assertEquals(3, chapter.paragraphCount)
    }

    @Test
    fun `첫 화는 이전이 없고 마지막 화는 다음이 없다`() {
        val site = FakeSite()
        val source = source(site)

        val first = source.load(url(1))
        val last = source.load(url(200))

        assertNull(first.prevUrl)
        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(2)}", first.nextUrl)
        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(199)}", last.prevUrl)
        assertNull(last.nextUrl)
        // 같은 작품의 목록은 메모리에 남아 한 번만 받는다.
        assertEquals(2, site.listRequests.size)
    }

    @Test
    fun `저장해 둔 회차 목록이 있으면 목록 API를 부르지 않는다`() {
        val site = FakeSite()
        val saved = (1..200).associate { it to FakeSite.idOf(it) }

        val chapter = source(site).load(url(50), saved)

        assertTrue("목록을 받지 않아야 해요", site.listRequests.isEmpty())
        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(49)}", chapter.prevUrl)
        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(51)}", chapter.nextUrl)
    }

    @Test
    fun `목록에 없던 새 회차를 열면 목록을 다시 받아 이웃을 맞춘다`() {
        val site = FakeSite()
        val saved = (1..200).associate { it to FakeSite.idOf(it) }
        site.numbers[201] = FakeSite.idOf(201)

        val chapter = source(site).load(url(201), saved)

        // 저장해 둔 목록에 없던 번호라 목록을 처음부터 다시 받는다(201화 = 100건씩 3페이지).
        assertEquals(3, site.listRequests.size)
        assertTrue(site.listRequests.first().url.contains("page=0"))
        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(200)}", chapter.prevUrl)
        assertNull(chapter.nextUrl)
    }

    @Test
    fun `작품 주소만 넣으면 첫 화를 연다`() {
        val site = FakeSite()

        val chapter = source(site).load("https://marumaru118.com/novel/${FakeSite.WORK_ID}")

        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(1)}", chapter.url)
        assertEquals("1 화 제목", chapter.title)
        assertNull(chapter.prevUrl)
    }

    // ---------------------------------------------------------------- 호스트·주소

    @Test
    fun `114 주소도 인식하고 118 호스트로 요청하며 회차 주소도 118로 만든다`() {
        val site = FakeSite()

        val chapter = source(site).load(url(7, host = "marumaru114.com"))

        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(7)}", chapter.url)
        assertTrue(site.requests.isNotEmpty())
        assertTrue(
            "114로 요청하면 안 돼요: ${site.requests.map { it.url }}",
            site.requests.none { it.url.contains("marumaru114.com") }
        )
    }

    @Test
    fun `115 주소도 인식하고 118 호스트로 요청하며 회차 주소도 118로 만든다`() {
        val site = FakeSite()

        val chapter = source(site).load(url(8, host = "marumaru115.com"))

        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(8)}", chapter.url)
        assertTrue(
            "115로 요청하면 안 돼요: ${site.requests.map { it.url }}",
            site.requests.none { it.url.contains("marumaru115.com") }
        )
        assertTrue(site.listRequests.all { it.url.startsWith("https://marumaru118.com/api/works/") })
    }

    @Test
    fun `회차 주소 모양이 아니면 안내 문장으로 실패한다`() {
        val site = FakeSite()
        val source = source(site)

        val notChapter = assertThrows(NovelExtractException::class.java) {
            source.load("https://marumaru118.com/comic/48744/2383247")
        }
        assertTrue(notChapter.message.orEmpty().contains("novel/"))

        val notNumber = assertThrows(NovelExtractException::class.java) {
            source.load("https://marumaru118.com/novel/abc/def")
        }
        assertTrue(notNumber.message.orEmpty().contains("회차 주소"))

        val otherSite = assertThrows(NovelExtractException::class.java) {
            source.load("https://example.com/novel/48744/2383247")
        }
        assertTrue(otherSite.message.orEmpty().contains("마루마루"))
        assertTrue(site.requests.isEmpty())
    }

    @Test
    fun `주소에 스킴이 없어도 열고 조각은 무시한다`() {
        val site = FakeSite()

        val chapter = source(site).load("marumaru118.com/novel/48744/${FakeSite.idOf(3)}#comment")

        assertEquals("https://marumaru118.com/novel/48744/${FakeSite.idOf(3)}", chapter.url)
    }

    // ---------------------------------------------------------------- 실패·재시도

    @Test
    fun `401은 다시 시도하지 않고 안내 문장으로 실패한다`() {
        val site = FakeSite().apply { readerStatus = 401 }

        val error = assertThrows(NovelExtractException::class.java) {
            source(site).load(url(1))
        }

        assertTrue("401을 알려 줘야 해요: ${error.message}", error.message.orEmpty().contains("401"))
        assertEquals(1, site.readerRequests.size)
    }

    @Test
    fun `503은 두 번 더 시도한 뒤 성공한다`() {
        val site = FakeSite().apply { readerFailures = 2 }

        val chapter = source(site).load(url(1))

        assertEquals(3, site.readerRequests.size)
        assertEquals("1 화 제목", chapter.title)
    }

    @Test
    fun `503이 계속되면 세 번 시도하고 사용자 문장으로 실패한다`() {
        val site = FakeSite().apply { readerFailures = 10 }

        val error = assertThrows(NovelExtractException::class.java) {
            source(site).load(url(1))
        }

        assertTrue(error.message.orEmpty().contains("503"))
        assertEquals(3, site.readerRequests.size)
    }

    @Test
    fun `본문이 비었거나 60자 미만이면 사용자 문장으로 실패한다`() {
        val empty = FakeSite().apply { textBody = { "" } }
        val emptyError = assertThrows(NovelExtractException::class.java) {
            source(empty).load(url(1))
        }
        assertEquals(MarumaruNovelSource.EMPTY_BODY_MESSAGE, emptyError.message)

        val short = FakeSite().apply { textBody = { "짧은 본문" } }
        val shortError = assertThrows(NovelExtractException::class.java) {
            source(short).load(url(1))
        }
        assertEquals(MarumaruNovelSource.EMPTY_BODY_MESSAGE, shortError.message)
    }

    // ---------------------------------------------------------------- 본문 문단

    @Test
    fun `텍스트는 빈 줄을 버리고 줄 앞뒤 공백을 정리해 문단으로 만든다`() {
        val paragraphs = MarumaruText.paragraphs(
            "[프롤로그]\r\n\r\n  20년 전. 하늘이 붉게 물들었다.  \r\n\r\n\t\r\n마치 칼날로 그어버린 것처럼,\n"
        )

        assertEquals(listOf("[프롤로그]", "20년 전. 하늘이 붉게 물들었다.", "마치 칼날로 그어버린 것처럼,"), paragraphs)
    }

    @Test
    fun `2000자가 넘는 문단은 문장 끝에서 나눈다`() {
        val sentence = "그는 천천히 고개를 들었다."
        val long = sentence.repeat(200) // 3,200자 남짓

        val parts = MarumaruText.splitLong(long)

        assertTrue("둘 이상으로 나뉘어야 해요: ${parts.size}", parts.size >= 2)
        assertTrue(parts.all { it.length <= MarumaruText.MAX_PARAGRAPH_CHARS })
        assertTrue(parts.all { it.endsWith("다.") })
        assertEquals(long.trim(), parts.joinToString("").trim())
    }

    @Test
    fun `문장 끝이 없는 긴 줄은 글자 수 상한에서 자른다`() {
        val long = "가".repeat(MarumaruText.MAX_PARAGRAPH_CHARS * 2 + 10)

        val parts = MarumaruText.splitLong(long)

        assertEquals(3, parts.size)
        assertTrue(parts.all { it.length <= MarumaruText.MAX_PARAGRAPH_CHARS })
        assertEquals(long, parts.joinToString(""))
    }

    @Test
    fun `브라우저 DOM으로 열지 않고 전용 소스를 쓰게 한다`() {
        val html = """
            <html><head><title>1화</title></head><body><div id="root">
              <p>첫 문단입니다. 오래된 저택의 문이 천천히 열렸다.</p>
              <p>둘째 문단입니다. 복도 끝에서 촛불이 흔들렸다.</p>
              <p>셋째 문단입니다. 그는 숨을 죽이고 발소리를 감췄다.</p>
            </div></body></html>
        """.trimIndent()

        val error = assertThrows(NovelExtractException::class.java) {
            NovelExtractor().parseHtml(html, "https://marumaru118.com/novel/48744/2383247")
        }

        assertEquals(NovelExtractor.SITE_HAS_OWN_SOURCE_MESSAGE, error.message)
    }

    @Test
    fun `호스트 판별은 마루마루 계열만 받는다`() {
        val source = source(FakeSite())

        assertTrue(source.handles("marumaru118.com"))
        assertTrue(source.handles("marumaru115.com"))
        assertTrue(source.handles("marumaru114.com"))
        assertTrue(source.handles("www.marumaru118.com"))
        assertTrue(source.handles("m.marumaru118.com"))
        assertTrue(source.handles("www.marumaru115.com"))
        assertFalse(source.handles("marumaru118.com.evil.test"))
        assertFalse(source.handles("novelpia.com"))
        assertFalse(source.handles("example.com"))
    }

    // ---------------------------------------------------------------- 가짜 사이트

    /** 사이트 API와 본문 파일을 흉내 내는 [SiteHttp]. */
    private class FakeSite : SiteHttp {

        /** 회차 번호 → 회차 id. */
        val numbers = java.util.TreeMap<Int, String>((1..200).associate { it to idOf(it) })

        val requests = ArrayList<SiteHttpRequest>()

        val listRequests: List<SiteHttpRequest>
            get() = requests.filter { it.url.contains("/episodes?") }

        val readerRequests: List<SiteHttpRequest>
            get() = requests.filter { it.url.contains("/reader/A2/episodes/") }

        /** 회차 정보 API의 상태 코드(200이면 정상). */
        var readerStatus = 200

        /** 앞으로 올 회차 정보 요청 중 몇 번을 503으로 거절할지. */
        var readerFailures = 0

        /** 본문 파일의 상태 코드. */
        var textStatus = 200

        /** 회차 번호별 본문 텍스트. */
        var textBody: (Int) -> String = { number ->
            "$number 화 첫 문단입니다. 오래된 저택의 문이 천천히 열렸다.\n\n" +
                "$number 화 둘째 문단입니다. 복도 끝에서 촛불이 흔들렸다.\n   " +
                "$number 화 셋째 문단입니다. 그는 숨을 죽이고 발소리를 감췄다.   "
        }

        override fun get(request: SiteHttpRequest): SiteHttpResponse {
            requests.add(request)
            val url = request.url
            return when {
                url.contains("/api/works/") && url.contains("/episodes?") -> listPage(url)
                Regex("""/api/works/\d+$""").containsMatchIn(url) -> works()
                url.contains("/reader/A2/episodes/") -> reader(url)
                url.startsWith("https://peer.test/") -> text(url)
                else -> SiteHttpResponse(404, "")
            }
        }

        private fun listPage(url: String): SiteHttpResponse {
            val page = Regex("""[?&]page=(\d+)""").find(url)?.groupValues?.get(1)?.toInt() ?: 0
            val size = Regex("""[?&]size=(\d+)""").find(url)?.groupValues?.get(1)?.toInt() ?: 100
            val effective = minOf(size, 100) // 서버가 100건까지만 준다.
            val slice = numbers.entries.toList().drop(page * effective).take(effective)
            val items = slice.joinToString(",") { entry ->
                """{"id":${entry.value},"number":${entry.key},"title":"${entry.key} 화"}"""
            }
            return SiteHttpResponse(
                200,
                """{"items":[$items],"total":${numbers.size},"page":$page,"size":$effective}"""
            )
        }

        private fun works(): SiteHttpResponse =
            SiteHttpResponse(200, """{"work":{"id":$WORK_ID,"title":"시험작 소설","episodeCount":${numbers.size}}}""")

        private fun reader(url: String): SiteHttpResponse {
            if (readerFailures > 0) {
                readerFailures--
                return SiteHttpResponse(503, "busy")
            }
            if (readerStatus != 200) return SiteHttpResponse(readerStatus, "")
            val id = url.substringAfterLast('/')
            val number = numbers.entries.firstOrNull { it.value == id }?.key ?: 0
            return SiteHttpResponse(
                200,
                """{"ok":true,"item":{"id":$id,"work_id":$WORK_ID,"number":$number,""" +
                    """"title":"$number 화 제목","ready":true,"embed_url":"https://peer.test/novel/$WORK_ID/$id.dat"}}"""
            )
        }

        private fun text(url: String): SiteHttpResponse {
            if (textStatus != 200) return SiteHttpResponse(textStatus, "")
            val id = url.substringBefore(".dat").substringAfterLast('/')
            val number = numbers.entries.firstOrNull { it.value == id }?.key ?: 0
            return SiteHttpResponse(200, textBody(number))
        }

        companion object {
            const val WORK_ID = 48744

            fun idOf(number: Int): String = (1_000_000 + number).toString()
        }
    }
}
