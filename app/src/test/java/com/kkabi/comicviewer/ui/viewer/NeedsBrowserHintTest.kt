package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.DownloadIssue
import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.download.DownloadFailureReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 저장이 차단(브라우저 확인) 페이지에 막혔을 때 띄울 안내를 고르는 규칙.
 *
 * 코어의 [`DownloadIssue`][DownloadIssue]·[BrowserChallenge]는 순수 Kotlin이라,
 * 어떤 안내를 고르고 어떤 주소를 브라우저로 열며 다시 저장할 수 있는지를 안드로이드 없이 확인한다.
 */
class NeedsBrowserHintTest {

    private val chapterA = "https://site.example.com/episode/1"
    private val chapterB = "https://site.example.com/episode/2"

    private fun browserIssue(
        chapterUrl: String,
        imageUrl: String = "https://img.example.com/1.jpg",
        host: String = "img.example.com",
        reason: String = "cloudflare",
        retryToken: String = "token-$chapterUrl"
    ) = DownloadIssue(
        url = chapterUrl,
        message = "사이트가 브라우저 확인을 요구해요. 브라우저로 한 번 열어 주세요.",
        reason = DownloadFailureReason.NEEDS_BROWSER,
        statusCode = 403,
        browser = BrowserChallenge(
            chapterUrl = chapterUrl,
            imageUrl = imageUrl,
            host = host,
            reason = reason,
            retryToken = retryToken
        )
    )

    @Test
    fun `지금 화의 안내를 먼저 고르고 그 화를 다시 저장할 수 있다`() {
        val issues = mapOf(chapterA to browserIssue(chapterA), chapterB to browserIssue(chapterB))

        val hint = needsBrowserHint(issues, chapterB)

        assertEquals(chapterB, hint?.chapterUrl)
        assertTrue(hint?.canRetryHere == true)
        assertEquals("https://img.example.com/1.jpg", hint?.openUrl)
        assertEquals("img.example.com", hint?.host)
        assertEquals("cloudflare", hint?.reason)
    }

    @Test
    fun `지금 화 문제가 없으면 다른 화의 안내를 주소 순으로 하나 보여 준다`() {
        val issues = mapOf(chapterB to browserIssue(chapterB), chapterA to browserIssue(chapterA))

        val hint = needsBrowserHint(issues, "https://site.example.com/episode/9")

        // 지도(map)의 순서와 상관없이 같은 안내가 나와야 한다.
        assertEquals(chapterA, hint?.chapterUrl)
        assertFalse(hint?.canRetryHere == true)
    }

    @Test
    fun `브라우저가 필요 없는 실패만 있으면 안내를 띄우지 않는다`() {
        val issues = mapOf(
            chapterA to DownloadIssue(
                url = chapterA,
                message = "사이트가 요청을 막았어요.",
                reason = DownloadFailureReason.FORBIDDEN,
                statusCode = 403,
                browser = null
            )
        )

        assertNull(needsBrowserHint(issues, chapterA))
        assertNull(needsBrowserHint(emptyMap(), chapterA))
    }

    @Test
    fun `이미지 주소가 비어 있으면 화 주소를 브라우저로 연다`() {
        val hint = needsBrowserHint(
            mapOf(chapterA to browserIssue(chapterA, imageUrl = "   ")),
            chapterA
        )

        assertEquals(chapterA, hint?.openUrl)
        assertTrue(hint?.canRetryHere == true)
    }

    @Test
    fun `호스트가 비어 있으면 주소에서 뽑아 보여 준다`() {
        val hint = needsBrowserHint(mapOf(chapterA to browserIssue(chapterA, host = "")), chapterA)

        assertEquals("site.example.com", hint?.host)
    }

    @Test
    fun `같은 문제면 같은 토큰이고 문제가 바뀌면 토큰도 바뀐다`() {
        val first = needsBrowserHint(mapOf(chapterA to browserIssue(chapterA)), chapterA)
        val same = needsBrowserHint(mapOf(chapterA to browserIssue(chapterA)), chapterA)
        val other = needsBrowserHint(
            mapOf(chapterA to browserIssue(chapterA, retryToken = "다른-토큰")),
            chapterA
        )

        assertEquals(first?.token, same?.token)
        assertFalse(first?.token == other?.token)
    }

    @Test
    fun `안내가 지금 화의 것인지 공백을 무시하고 비교한다`() {
        val hint = needsBrowserHint(mapOf(chapterA to browserIssue(chapterA)), chapterA)!!

        assertTrue(hint.isFor(" $chapterA "))
        assertFalse(hint.isFor(chapterB))
        assertFalse(hint.isFor(null))
    }

    @Test
    fun `주소에서 호스트만 꺼낸다`() {
        assertEquals("img.example.com", hostOfUrl("https://img.example.com/a/b.jpg?x=1#y"))
        assertEquals("example.com", hostOfUrl("example.com/path"))
        assertEquals("127.0.0.1", hostOfUrl("http://127.0.0.1:8080/a.jpg"))
        assertEquals("", hostOfUrl(""))
    }
}
