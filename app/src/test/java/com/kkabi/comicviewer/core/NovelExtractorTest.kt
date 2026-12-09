package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 소설 본문 추출 검증. 네트워크 없이 HTML 문자열만으로 돌아간다.
 * `gradle testDebugUnitTest`로 실행된다.
 */
class NovelExtractorTest {

    // ---------------------------------------------------------------- 사이트별 규칙

    @Test
    fun `문피아 규칙으로 본문 제목 작품명 이전 다음 화를 읽는다`() {
        val html = """
            <html><head>
              <title>검은 바다 3화 - 문피아</title>
              <meta property="og:novel:chapter_name" content="3화 어둠의 끝">
              <meta property="og:novel:book_name" content="검은 바다">
            </head><body>
              <div id="novel_content">
                <p>바람이 거세게 불었다. 그는 코트 깃을 세우고 골목을 걸었다.</p>
                <p>“여기서 멈출 수는 없어.” 그는 이를 악물었다. 발밑의 물웅덩이가 흔들렸다.</p>
                <p>눈앞이 하얗게 변했다. 정신을 차렸을 때 그는 낯선 바닷가에 서 있었다.</p>
              </div>
              <div class="comment_list">
                <p>구독</p><p>댓글</p><p>재밌어요 잘 보고 갑니다 다음 화도 기대할게요</p>
              </div>
              <a class="prev" href="/novel/1234/2">이전화</a>
              <a class="next" href="/novel/1234/4">다음화</a>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor.parsePage(html, "https://www.munpia.com/novel/1234/3")

        assertEquals("3화 어둠의 끝", chapter.title)
        assertEquals("검은 바다", chapter.seriesTitle)
        assertEquals(
            listOf(
                "바람이 거세게 불었다. 그는 코트 깃을 세우고 골목을 걸었다.",
                "“여기서 멈출 수는 없어.” 그는 이를 악물었다. 발밑의 물웅덩이가 흔들렸다.",
                "눈앞이 하얗게 변했다. 정신을 차렸을 때 그는 낯선 바닷가에 서 있었다."
            ),
            chapter.paragraphs
        )
        // 댓글 영역은 본문이 아니다.
        assertTrue("댓글이 섞이면 안 돼요: ${chapter.paragraphs}", chapter.paragraphs.none { it.contains("재밌어요") })
        assertEquals("https://www.munpia.com/novel/1234/2", chapter.prevUrl)
        assertEquals("https://www.munpia.com/novel/1234/4", chapter.nextUrl)
        assertEquals(3, chapter.paragraphCount)
    }

    @Test
    fun `노벨피아 규칙으로 br로 나뉜 본문을 문단으로 읽는다`() {
        val html = """
            <html><head>
              <title>달빛 아래 12화</title>
              <meta property="og:novel:book_name" content="달빛 아래">
            </head><body>
              <div id="novel_text">
                첫 번째 문단입니다. 오래된 저택의 문이 천천히 열렸다.<br>
                두 번째 문단입니다. 복도 끝에서 촛불이 흔들렸다.<br><br>
                세 번째 문단입니다. 그는 숨을 죽이고 발소리를 감췄다.<br>
              </div>
              <div class="reply_area"><p>댓글 3</p><p>잘 봤습니다</p></div>
              <a href="/novel/777/11" rel="prev">이전</a>
              <a href="/novel/777/13" rel="next">다음</a>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor.parsePage(html, "https://novelpia.com/viewer/777/12")

        assertEquals("달빛 아래", chapter.seriesTitle)
        assertEquals(
            listOf(
                "첫 번째 문단입니다. 오래된 저택의 문이 천천히 열렸다.",
                "두 번째 문단입니다. 복도 끝에서 촛불이 흔들렸다.",
                "세 번째 문단입니다. 그는 숨을 죽이고 발소리를 감췄다."
            ),
            chapter.paragraphs
        )
        assertEquals("https://novelpia.com/novel/777/11", chapter.prevUrl)
        assertEquals("https://novelpia.com/novel/777/13", chapter.nextUrl)
    }

    @Test
    fun `카카오페이지 규칙으로 감싼 구조에서도 본문을 읽는다`() {
        val html = """
            <html><head>
              <title>12화 - 카카오페이지</title>
              <meta property="og:novel:chapter_name" content="12화 밤의 끝">
            </head><body>
              <div id="reader-area">
                <div class="reading_view">
                  <p>도시의 불빛이 하나둘 꺼져 갔다. 그는 창가에 서서 밤을 바라보았다.</p>
                  <p>전화가 울렸다. 수화기 너머에서 낯익은 목소리가 들려왔다.</p>
                  <p>“아직 거기 있어?” 그는 대답 대신 창문을 열었다. 바람이 방 안으로 밀려왔다.</p>
                </div>
              </div>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor.parsePage(html, "https://page.kakao.com/content/555/viewer/12")

        assertEquals("12화 밤의 끝", chapter.title)
        assertEquals(3, chapter.paragraphs.size)
        assertTrue(chapter.paragraphs.first().startsWith("도시의 불빛"))
        assertTrue(chapter.paragraphs.last().contains("바람이 방 안으로"))
    }

    @Test
    fun `규칙이 맞지 않으면 휴리스틱으로 넘어간다`() {
        // 노벨피아 주소지만 이번 페이지는 규칙의 선택자가 하나도 없다 → 휴리스틱.
        val html = """
            <html><head><title>9화 - 노벨피아</title></head>
            <body>
              <div class="body-text">
                <p>빗소리가 지붕을 두드렸다. 그는 커피잔을 내려놓고 창밖을 보았다.</p>
                <p>“오늘은 여기까지야.” 동료가 어깨를 두드렸다. 사무실 불이 하나씩 꺼졌다.</p>
                <p>집으로 가는 길, 그는 낯선 간판을 발견했다. 간판에는 오래된 이름이 적혀 있었다.</p>
              </div>
              <div class="comment"><p>구독</p><p>댓글</p></div>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor.parsePage(html, "https://novelpia.com/unknown/9")

        assertEquals(3, chapter.paragraphs.size)
        assertTrue(chapter.paragraphs.first().startsWith("빗소리가"))
        assertNull(chapter.seriesTitle)
        assertNull(chapter.prevUrl)
        assertNull(chapter.nextUrl)
    }

    // ---------------------------------------------------------------- 일반 휴리스틱

    @Test
    fun `휴리스틱이 메뉴와 댓글을 빼고 본문 문단만 고른다`() {
        val html = """
            <html><head><title>어둠의 끝 3화 - 예시문학</title></head>
            <body>
              <header><nav><a href="/">홈</a><a href="/list">목록</a><a href="/event">이벤트</a></nav></header>
              <div class="post-content">
                <p>바람이 거세게 불었다. 그는 코트 깃을 세우고 골목을 걸었다.</p>
                <p>“여기서 멈출 수는 없어.” 그는 이를 악물었다. 발밑의 물웅덩이가 흔들렸다.</p>
                <p>눈앞이 하얗게 변했다. 정신을 차렸을 때 그는 낯선 바닷가에 서 있었다.</p>
              </div>
              <div class="comment-area">
                <p>구독</p><p>댓글 12</p><p>좋아요</p><p>다음 화도 빨리 올려 주세요 기다리고 있습니다</p>
              </div>
              <footer>광고 · 무단전재 및 재배포 금지</footer>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor.parsePage(html, "https://example.com/novel/3")

        assertEquals(
            listOf(
                "바람이 거세게 불었다. 그는 코트 깃을 세우고 골목을 걸었다.",
                "“여기서 멈출 수는 없어.” 그는 이를 악물었다. 발밑의 물웅덩이가 흔들렸다.",
                "눈앞이 하얗게 변했다. 정신을 차렸을 때 그는 낯선 바닷가에 서 있었다."
            ),
            chapter.paragraphs
        )
        assertTrue("메뉴 글자가 섞이면 안 돼요: ${chapter.paragraphs}", chapter.paragraphs.none { it == "홈" })
        assertEquals("어둠의 끝 3화", chapter.title)
    }

    @Test
    fun `본문 위에 제목을 한 번 더 넣은 페이지는 그 줄을 뺀다`() {
        val html = """
            <html><head><title>3화 어둠의 끝</title></head>
            <body>
              <div class="chapter">
                <h1>3화 어둠의 끝</h1>
                <p>바람이 거세게 불었다. 그는 코트 깃을 세우고 골목을 걸었다.</p>
                <p>“여기서 멈출 수는 없어.” 그는 이를 악물었다. 발밑의 물웅덩이가 흔들렸다.</p>
                <p>눈앞이 하얗게 변했다. 정신을 차렸을 때 그는 낯선 바닷가에 서 있었다.</p>
              </div>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor.parsePage(html, "https://example.com/novel/3")

        assertEquals("3화 어둠의 끝", chapter.title)
        assertEquals(3, chapter.paragraphs.size)
        assertTrue(chapter.paragraphs.none { it == "3화 어둠의 끝" })
    }

    @Test
    fun `공백을 정리하고 빈 줄을 접는다`() {
        assertEquals("첫 문장 입니다.", NovelExtractor.normalizeLine("\u00A0 첫\t\t문장   입니다.  "))
        assertEquals("가나다", NovelExtractor.normalizeLine("가\u200B나\u200D다"))
        assertEquals("", NovelExtractor.normalizeLine("   \t  "))
    }

    @Test
    fun `광고와 화면 글자 줄은 본문에서 뺀다`() {
        assertTrue(NovelExtractor.isNoiseLine("구독"))
        assertTrue(NovelExtractor.isNoiseLine("댓글 12"))
        assertTrue(NovelExtractor.isNoiseLine("무단전재 및 재배포 금지"))
        assertTrue(NovelExtractor.isNoiseLine("12"))
        assertTrue(NovelExtractor.isNoiseLine("[광고]"))
        assertTrue(!NovelExtractor.isNoiseLine("그는 조용히 문을 닫았다."))
        assertTrue(!NovelExtractor.isNoiseLine("\"괜찮아?\""))
    }

    @Test
    fun `이전 다음 화가 없으면 null이다`() {
        val html = """
            <html><head><title>1화 시작</title></head>
            <body>
              <article>
                <p>첫 문단입니다. 모든 이야기는 이 작은 마을에서 시작되었다.</p>
                <p>둘째 문단입니다. 마을에는 오래된 우물 하나와 작은 교회가 있었다.</p>
                <p>셋째 문단입니다. 그는 그날 처음으로 우물가에 서 보았다.</p>
              </article>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor.parsePage(html, "https://example.com/novel/1")

        assertNull(chapter.prevUrl)
        assertNull(chapter.nextUrl)
        assertNull(chapter.seriesTitle)
    }

    // ---------------------------------------------------------------- 실패 안내

    @Test
    fun `자바스크립트로만 그리는 페이지는 지원하지 않는다고 알린다`() {
        val html = """
            <html><head>
              <title>로딩 중</title>
              <script src="/app.js"></script>
            </head><body>
              <div id="root"></div>
              <script>window.__NEXT_DATA__ = {"props":{}};</script>
            </body></html>
        """.trimIndent()

        val error = assertThrows(NovelExtractException::class.java) {
            NovelExtractor.parsePage(html, "https://novel.example.com/view/1")
        }
        assertEquals(NovelExtractor.SCRIPT_ONLY_MESSAGE, error.message)
    }

    @Test
    fun `본문이 없는 페이지는 본문을 찾지 못했다고 알린다`() {
        val html = """
            <html><head><title>회차 목록</title></head>
            <body>
              <div class="list"><a href="/novel/1">1화</a><a href="/novel/2">2화</a></div>
              <p>로그인이 필요합니다.</p>
            </body></html>
        """.trimIndent()

        val error = assertThrows(NovelExtractException::class.java) {
            NovelExtractor.parsePage(html, "https://example.com/novel")
        }
        assertTrue("사용자에게 보여 줄 문장이어야 해요: ${error.message}", error.message.orEmpty().contains("본문"))
    }

    @Test
    fun `주소에 스킴이 없으면 https를 붙이고 잘못된 주소는 거절한다`() {
        assertEquals("https://example.com/a", NovelExtractor.normalizeUrl("example.com/a"))
        assertEquals("http://example.com/a", NovelExtractor.normalizeUrl("http://example.com/a"))
        assertTrue(
            runCatching { NovelExtractor.normalizeUrl("   ") }
                .exceptionOrNull() is NovelExtractException
        )
    }

    // ---------------------------------------------------------------- 문단 순서·형식

    @Test
    fun `본문 문단은 화면에 보여 줄 순서 그대로다`() {
        val html = """
            <html><head><title>2화</title></head>
            <body>
              <div class="content">
                <p>첫 줄입니다. 그는 천천히 문을 열었다.</p>
                <p>둘째 줄입니다. 방 안에는 아무도 없었다.</p>
                <p>셋째 줄입니다. 창문이 바람에 흔들렸다.</p>
                <p>넷째 줄입니다. 그는 깊게 숨을 들이마셨다.</p>
              </div>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor.parsePage(html, "https://example.com/novel/2")

        assertEquals(
            listOf(
                "첫 줄입니다. 그는 천천히 문을 열었다.",
                "둘째 줄입니다. 방 안에는 아무도 없었다.",
                "셋째 줄입니다. 창문이 바람에 흔들렸다.",
                "넷째 줄입니다. 그는 깊게 숨을 들이마셨다."
            ),
            chapter.paragraphs
        )
        assertEquals(
            "첫 줄입니다. 그는 천천히 문을 열었다.\r\n\r\n둘째 줄입니다. 방 안에는 아무도 없었다." +
                "\r\n\r\n셋째 줄입니다. 창문이 바람에 흔들렸다.\r\n\r\n넷째 줄입니다. 그는 깊게 숨을 들이마셨다.",
            chapter.bodyText()
        )
    }

    // ---------------------------------------------------------------- 브라우저 렌더링 DOM (parseHtml)

    @Test
    fun `브라우저가 그린 SPA DOM에서도 본문과 이전 다음 화를 읽는다`() {
        // 서버 원본에는 <div id="root">만 있지만, 브라우저가 그린 뒤에는 아래처럼 DOM이 채워져 있다.
        val html = """
            <html><head>
              <title>검은 바다 12화 - 어떤 사이트</title>
              <meta property="og:novel:chapter_name" content="12화 귀환">
              <meta property="og:novel:book_name" content="검은 바다">
              <style>.viewer { color: #111 }</style>
              <script>window.__DATA__ = { body: "스크립트 안의 글자는 본문이 아니에요" };</script>
            </head><body>
              <div id="root">
                <header class="site-header"><nav>
                  <a href="/">홈</a><a href="/novel">소설 목록</a>
                </nav></header>
                <main>
                  <div class="viewer">
                    <h1>12화 귀환</h1>
                    <div class="chapter-body">
                      <p>바람이 거세게 불었다. 그는 코트 깃을 세우고 골목을 걸었다.</p>
                      <p>“여기서 멈출 수는 없어.” 그는 이를 악물고 다시 발을 내디뎠다.</p>
                      <p>눈앞이 하얗게 변했다. 정신을 차렸을 때 낯선 바닷가에 서 있었다.</p>
                    </div>
                    <div class="comments">
                      <p>구독</p><p>댓글 3</p><p>재밌어요 다음 화도 기대할게요</p>
                    </div>
                  </div>
                  <div class="nav-links">
                    <a href="/novel/48744/2381802" rel="prev">◀ 이전화</a>
                    <a href="/novel/48744" class="series-link">검은 바다</a>
                    <a href="/novel/48744/2381804" rel="next">다음화 ▶</a>
                  </div>
                </main>
                <footer class="site-footer">© 어떤 사이트</footer>
              </div>
            </body></html>
        """.trimIndent()

        val chapter = NovelExtractor().parseHtml(html, "https://marumaru114.com/novel/48744/2381803")

        assertEquals("12화 귀환", chapter.title)
        assertEquals("검은 바다", chapter.seriesTitle)
        assertEquals("https://marumaru114.com/novel/48744/2381803", chapter.url)
        assertEquals(
            listOf(
                "바람이 거세게 불었다. 그는 코트 깃을 세우고 골목을 걸었다.",
                "“여기서 멈출 수는 없어.” 그는 이를 악물고 다시 발을 내디뎠다.",
                "눈앞이 하얗게 변했다. 정신을 차렸을 때 낯선 바닷가에 서 있었다."
            ),
            chapter.paragraphs
        )
        // 스크립트·스타일·댓글·머리말·꼬리말은 본문이 아니다.
        assertTrue(
            "스크립트·댓글이 섞이면 안 돼요: ${chapter.paragraphs}",
            chapter.paragraphs.none { it.contains("스크립트 안의 글자") || it.contains("재밌어요") }
        )
        assertEquals("https://marumaru114.com/novel/48744/2381802", chapter.prevUrl)
        assertEquals("https://marumaru114.com/novel/48744/2381804", chapter.nextUrl)
    }

    @Test
    fun `parseHtml은 스킴 없는 주소를 정리해 상대 링크를 절대 주소로 푼다`() {
        val html = """
            <html><head><meta property="og:title" content="3화 어둠"></head>
            <body><div id="root"><main><div class="viewer">
              <div class="chapter-body">
                <p>첫 문단입니다. 그는 천천히 문을 열고 방 안을 살폈다.</p>
                <p>둘째 문단입니다. 창문이 바람에 흔들리고 커튼이 날렸다.</p>
                <p>셋째 문단입니다. 그는 깊게 숨을 들이마시고 밖으로 나갔다.</p>
              </div>
              <a href="2" rel="prev">이전화</a>
              <a href="4" rel="next">다음화</a>
            </div></main></div></body></html>
        """.trimIndent()

        val chapter = NovelExtractor().parseHtml(html, "example.com/novel/1234/3")

        assertEquals("https://example.com/novel/1234/3", chapter.url)
        assertEquals("https://example.com/novel/1234/2", chapter.prevUrl)
        assertEquals("https://example.com/novel/1234/4", chapter.nextUrl)
        assertEquals("3화 어둠", chapter.title)
    }

    @Test
    fun `parseHtml은 본문이 너무 짧으면 렌더링 부족 문구로 실패한다`() {
        // 사이트 규칙(munpia)은 40자만 넘으면 본문으로 보므로, 40~59자짜리 화면이 이 경로로 온다.
        val html = """
            <html><head><title>1화</title></head><body>
              <div id="novel_content">
                <p>바람이 몹시 불었다. 그는 길을 걸었다.</p>
                <p>골목 끝에는 아무도 없었다. 쓸쓸했다.</p>
              </div>
            </body></html>
        """.trimIndent()

        val error = assertThrows(NovelExtractException::class.java) {
            NovelExtractor().parseHtml(html, "https://www.munpia.com/novel/1234/1")
        }
        assertEquals(NovelExtractor.RENDERED_TOO_SHORT_MESSAGE, error.message)
    }

    @Test
    fun `parseHtml은 빈 HTML을 거부한다`() {
        val error = assertThrows(NovelExtractException::class.java) {
            NovelExtractor().parseHtml("   \n  ", "https://example.com/novel/1/2")
        }
        assertTrue("빈 화면 안내가 있어야 해요: ${error.message}", error.message!!.isNotBlank())
    }

    @Test
    fun `parseHtml은 아직 그려지지 않은 빈 root를 자동 추출 불가로 알린다`() {
        // 브라우저가 그리기 전(원본) HTML — ui는 이 실패를 받고 core 네트워크 추출로 넘어간다.
        val html = """
            <html><head><title>로딩 중</title></head>
            <body><div id="root"></div>
              <script src="/assets/index-8f2a.js"></script>
            </body></html>
        """.trimIndent()

        val error = assertThrows(NovelExtractException::class.java) {
            NovelExtractor().parseHtml(html, "https://marumaru114.com/novel/48744/2381803")
        }
        assertEquals(NovelExtractor.SCRIPT_ONLY_MESSAGE, error.message)
    }

    @Test
    fun `parseHtml은 같은 주소를 가리키는 이전 다음 링크를 쓰지 않는다`() {
        val html = """
            <html><head><meta property="og:novel:chapter_name" content="1화 시작"></head>
            <body><div id="root"><main><div class="viewer">
              <div class="chapter-body">
                <p>첫 문단입니다. 그는 눈을 떠 천장을 바라보았다.</p>
                <p>둘째 문단입니다. 낯선 방이었고 기억은 흐릿했다.</p>
                <p>셋째 문단입니다. 문 밖에서 누군가 그의 이름을 불렀다.</p>
              </div>
              <a href="/novel/9/1" rel="prev">이전화</a>
              <a href="/novel/9/1" rel="next">다음화</a>
            </div></main></div></body></html>
        """.trimIndent()

        val chapter = NovelExtractor().parseHtml(html, "https://example.com/novel/9/1")

        assertNull(chapter.prevUrl)
        assertNull(chapter.nextUrl)
    }
}
