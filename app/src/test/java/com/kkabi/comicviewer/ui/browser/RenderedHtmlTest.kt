package com.kkabi.comicviewer.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `WebView.evaluateJavascript`가 돌려준 JSON 문자열 리터럴 디코딩 검증.
 *
 * 안드로이드 밖(JVM)에서 돌아가므로, 실제 기기 없이도 이스케이프가 풀리는지 확인할 수 있다.
 */
class RenderedHtmlTest {

    @Test
    fun `따옴표로 감싼 HTML을 그대로 꺼낸다`() {
        val raw = "\"<div id=\\\"root\\\"><p>본문</p></div>\""
        assertEquals("<div id=\"root\"><p>본문</p></div>", RenderedHtml.decodeJsString(raw))
    }

    @Test
    fun `줄바꿈과 탭 이스케이프를 실제 글자로 되돌린다`() {
        val raw = "\"<p>첫 줄</p>\\n<p>둘째 줄</p>\\t끝\\r\\n\""
        assertEquals("<p>첫 줄</p>\n<p>둘째 줄</p>\t끝\r\n", RenderedHtml.decodeJsString(raw))
    }

    @Test
    fun `유니코드 이스케이프로 온 한글을 되돌린다`() {
        // evaluateJavascript 결과가 \uXXXX로 이스케이프되는 WebView도 있다.
        val raw = "\"\\ud55c\\uae00 \\ubcf8\\ubb38\""
        assertEquals("한글 본문", RenderedHtml.decodeJsString(raw))
    }

    @Test
    fun `서로게이트 쌍 이스케이프는 한 글자로 합쳐진다`() {
        val raw = "\"\\ud83d\\ude00 \\ud83d\\udcda\""
        assertEquals("\uD83D\uDE00 \uD83D\uDCDA", RenderedHtml.decodeJsString(raw))
    }

    @Test
    fun `백슬래시와 슬래시 이스케이프를 푼다`() {
        val raw = "\"C:\\\\novel\\\\a.html \\/ 본문\""
        assertEquals("C:\\novel\\a.html / 본문", RenderedHtml.decodeJsString(raw))
    }

    @Test
    fun `JSON null과 빈 값은 null이다`() {
        assertNull(RenderedHtml.decodeJsString(null))
        assertNull(RenderedHtml.decodeJsString("null"))
        assertNull(RenderedHtml.decodeJsString("   "))
        assertNull(RenderedHtml.decodeJsString("\"\""))
    }

    @Test
    fun `따옴표 없는 값은 앞뒤 공백만 지워 쓴다`() {
        assertEquals("<div>본문</div>", RenderedHtml.decodeJsString("  <div>본문</div>  "))
    }

    @Test
    fun `닫는 따옴표가 없으면 잘린 값으로 보고 null을 준다`() {
        assertNull(RenderedHtml.decodeJsString("\"<div>중간에 잘린"))
    }

    @Test
    fun `잘못된 유니코드 이스케이프는 null이다`() {
        assertNull(RenderedHtml.decodeJsString("\"\\u12\""))
    }

    @Test
    fun `캡처 스크립트는 렌더링된 문서 전체를 돌려준다`() {
        assertEquals(
            "(function(){return document.documentElement?document.documentElement.outerHTML:'';})();",
            RenderedHtml.CAPTURE_SCRIPT
        )
    }
}
