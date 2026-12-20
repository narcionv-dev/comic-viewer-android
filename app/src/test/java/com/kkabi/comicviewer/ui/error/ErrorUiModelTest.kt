package com.kkabi.comicviewer.ui.error

import com.kkabi.comicviewer.core.DownloadIssue
import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.download.DownloadFailureReason
import com.kkabi.comicviewer.core.download.DownloadResult
import com.kkabi.comicviewer.core.error.ClassifiedError
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import com.kkabi.comicviewer.core.error.toViewerError
import com.kkabi.comicviewer.ui.i18n.ErrorUiStrings
import com.kkabi.comicviewer.ui.viewer.needsBrowserHint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * P0-2 오류 안내 UI(`ErrorUi`·`ErrorUiStrings`·`ViewerErrorCard`)의 순수 로직과 Compose 연결 지점을
 * JVM에서 고정한다.
 *
 * Android 런타임(Clipboard·Compose 렌더링)이 필요한 실제 표시는 실행하지 않고, 컴파일된 클래스에서
 * 연결 계약(ViewerErrorCard·ErrorUi·LocalClipboardManager·ViewModel errorInfo)을 확인한다.
 */
class ErrorUiModelTest {

    private fun error(
        category: ViewerErrorCategory,
        retryable: Boolean = false,
        suggestedWaitMs: Long? = null,
        causeCode: String? = null,
        httpStatus: Int? = null,
        scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION,
        host: String? = null,
        safeSummary: String = "요약"
    ) = ViewerError(
        category = category,
        retryable = retryable,
        suggestedWaitMs = suggestedWaitMs,
        safeSummary = safeSummary,
        causeCode = causeCode,
        httpStatus = httpStatus,
        scope = scope,
        host = host
    )

    // ---------------------------------------------------------------- 9종 × 2종 문구

    @Test
    fun `9종 분류와 2종 범위 모두 제목 원인 설명 추천 행동이 빈틈없이 있다`() {
        for (category in ViewerErrorCategory.entries) {
            for (scope in ViewerErrorScope.entries) {
                val copy = ErrorUi.copyFor(category, scope)
                assertTrue("빈 제목: $scope/$category", copy.title.isNotBlank())
                assertTrue("빈 설명: $scope/$category", copy.description.isNotBlank())
                assertTrue("빈 추천 행동: $scope/$category", copy.recommendation.isNotBlank())
            }
        }
        assertEquals(ViewerErrorCategory.entries.toSet(), ErrorUiStrings.siteCopy.keys)
        assertEquals(ViewerErrorCategory.entries.toSet(), ErrorUiStrings.imageCopy.keys)
    }

    @Test
    fun `같은 분류라도 사이트 접속과 회차 이미지 문구가 달라 범위를 구분한다`() {
        val siteTitles = ViewerErrorCategory.entries.map { ErrorUi.copyFor(it, ViewerErrorScope.SITE_CONNECTION).title }
        val imageTitles = ViewerErrorCategory.entries.map { ErrorUi.copyFor(it, ViewerErrorScope.CHAPTER_IMAGE).title }
        assertEquals("사이트 접속 제목 9개는 서로 달라야 해요", 9, siteTitles.toSet().size)
        assertEquals("회차 이미지 제목 9개는 서로 달라야 해요", 9, imageTitles.toSet().size)
        for (category in ViewerErrorCategory.entries) {
            val site = ErrorUi.copyFor(category, ViewerErrorScope.SITE_CONNECTION)
            val image = ErrorUi.copyFor(category, ViewerErrorScope.CHAPTER_IMAGE)
            assertTrue("$category 두 범위 제목이 같으면 안 돼요", site.title != image.title)
            assertTrue("$category 두 범위 설명이 같으면 안 돼요", site.description != image.description)
        }
        assertEquals("사이트 접속", ErrorUi.scopeLabel(ViewerErrorScope.SITE_CONNECTION))
        assertEquals("회차 이미지", ErrorUi.scopeLabel(ViewerErrorScope.CHAPTER_IMAGE))
    }

    @Test
    fun `model은 분류와 범위에 맞는 문구와 범위 이름을 싣는다`() {
        val site = ErrorUi.model(error(ViewerErrorCategory.TIMEOUT, scope = ViewerErrorScope.SITE_CONNECTION))
        assertEquals(ErrorUiStrings.siteCopy[ViewerErrorCategory.TIMEOUT]?.title, site.title)
        assertEquals("사이트 접속", site.scopeLabel)
        assertEquals(ViewerErrorCategory.TIMEOUT, site.category)
        assertEquals(ViewerErrorScope.SITE_CONNECTION, site.scope)

        val image = ErrorUi.model(error(ViewerErrorCategory.NOT_FOUND, scope = ViewerErrorScope.CHAPTER_IMAGE))
        assertEquals(ErrorUiStrings.imageCopy[ViewerErrorCategory.NOT_FOUND]?.title, image.title)
        assertEquals("회차 이미지", image.scopeLabel)
    }

    // ---------------------------------------------------------------- 재시도 버튼

    @Test
    fun `retryable이 참일 때만 재시도 버튼을 보여 준다`() {
        val retryable = ErrorUi.model(
            error(ViewerErrorCategory.CONNECTION_FAILED, retryable = true, suggestedWaitMs = 300L)
        )
        assertTrue(retryable.showRetry)
        assertEquals(ErrorUiStrings.retry, retryable.retryLabel)

        for (category in ViewerErrorCategory.entries) {
            val fixed = ErrorUi.model(error(category, retryable = false))
            assertFalse("재시도 불가인데 버튼이 보임: $category", fixed.showRetry)
        }
    }

    @Test
    fun `진단 요약 복사 버튼은 모든 오류에 있다`() {
        for (category in ViewerErrorCategory.entries) {
            val model = ErrorUi.model(error(category))
            assertTrue(model.showCopy)
            assertEquals(ErrorUiStrings.copyDiagnostics, model.copyLabel)
            assertTrue(model.diagnostics.startsWith(ErrorUiStrings.diagHeader))
        }
    }

    // ---------------------------------------------------------------- 권장 대기 시간

    @Test
    fun `권장 대기 시간은 초와 분으로 자연스럽게 표시한다`() {
        assertNull(ErrorUi.retryWaitText(null))
        assertNull(ErrorUi.retryWaitText(0L))
        assertNull(ErrorUi.retryWaitText(-500L))
        assertEquals("약 1초 후 재시도 권장", ErrorUi.retryWaitText(1L))
        assertEquals("약 1초 후 재시도 권장", ErrorUi.retryWaitText(1000L))
        assertEquals("약 2초 후 재시도 권장", ErrorUi.retryWaitText(1001L))
        assertEquals("약 3초 후 재시도 권장", ErrorUi.retryWaitText(2500L))
        assertEquals("약 1분 후 재시도 권장", ErrorUi.retryWaitText(60_000L))
        assertEquals("약 1분 30초 후 재시도 권장", ErrorUi.retryWaitText(90_000L))
        assertEquals("약 5분 후 재시도 권장", ErrorUi.retryWaitText(300_000L))
    }

    @Test
    fun `suggestedWaitMs가 양수인 429 오류는 대기 안내를 함께 보여 준다`() {
        val error = ErrorClassifier.classifyHttp(
            statusCode = 429,
            url = "https://site.example.com/episode/1?token=secret",
            retryAfterMillis = 4_000L
        )
        val model = ErrorUi.model(error)
        assertTrue(model.category == ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED)
        assertTrue(model.showRetry)
        assertTrue(model.showBrowser)
        assertEquals("약 4초 후 재시도 권장", model.retryWaitText)
    }

    @Test
    fun `대기 시간이 없으면 대기 안내가 없다`() {
        val model = ErrorUi.model(
            error(ViewerErrorCategory.SERVER_ERROR, retryable = true, suggestedWaitMs = null)
        )
        assertNull(model.retryWaitText)
        assertTrue(model.showRetry)
    }

    // ---------------------------------------------------------------- 브라우저로 열기

    @Test
    fun `차단과 인증 캡차 오류는 브라우저로 열기 버튼을 보여 준다`() {
        val cloudflare = ErrorClassifier.classifyHttp(
            statusCode = 403,
            url = "https://site.example.com/episode/1",
            bodyHint = "<title>Just a moment...</title> checking your browser"
        )
        assertTrue(cloudflare.suggestsBrowser)
        val blocked = ErrorUi.model(cloudflare)
        assertTrue(blocked.showBrowser)
        assertFalse(blocked.showRetry)
        assertEquals(ErrorUiStrings.openBrowser, blocked.browserLabel)

        val captcha = ErrorClassifier.classifyHttp(statusCode = 403, bodyHint = "please solve captcha")
        assertTrue(captcha.category == ViewerErrorCategory.AUTH_OR_CAPTCHA)
        assertTrue(ErrorUi.model(captcha).showBrowser)

        val rate429 = ErrorUi.model(error(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, retryable = true, httpStatus = 429))
        assertTrue("429는 isBlocked라 브라우저로 열기 버튼이 보여야 해요", rate429.showBrowser)
    }

    @Test
    fun `일반 서버 오류와 없는 페이지에는 브라우저로 열기 버튼이 없다`() {
        for (category in listOf(
            ViewerErrorCategory.CONNECTION_FAILED,
            ViewerErrorCategory.TIMEOUT,
            ViewerErrorCategory.SERVER_ERROR,
            ViewerErrorCategory.PARSE_OR_EMPTY,
            ViewerErrorCategory.NOT_FOUND,
            ViewerErrorCategory.UNKNOWN
        )) {
            assertFalse("브라우저 버튼이 나오면 안 돼요: $category", ErrorUi.model(error(category)).showBrowser)
        }
    }

    @Test
    fun `미지원 사이트는 기본으로 브라우저 버튼이 없고 허용한 화면에서만 폴백을 연다`() {
        val unsupported = error(ViewerErrorCategory.UNSUPPORTED_SITE, causeCode = "SCRIPT_ONLY")
        assertFalse(ErrorUi.model(unsupported).showBrowser)
        assertTrue(ErrorUi.model(unsupported, allowBrowserFallback = true).showBrowser)
    }

    @Test
    fun `브라우저로 열 주소는 http와 https만 통과시킨다`() {
        assertEquals(
            "https://site.example.com/episode/1?x=1",
            ErrorUi.safeBrowserUrl("https://site.example.com/episode/1?x=1")
        )
        assertEquals("http://site.example.com/a", ErrorUi.safeBrowserUrl("  http://site.example.com/a  "))
        assertNull("스킴 없는 주소는 열지 않는다", ErrorUi.safeBrowserUrl("site.example.com/episode/1"))
        assertNull(ErrorUi.safeBrowserUrl("javascript:alert(1)"))
        assertNull(ErrorUi.safeBrowserUrl("file:///etc/passwd"))
        assertNull(ErrorUi.safeBrowserUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertNull(ErrorUi.safeBrowserUrl("data:text/html,<h1>hi</h1>"))
        assertNull(ErrorUi.safeBrowserUrl("https://"))
        assertNull(ErrorUi.safeBrowserUrl(""))
        assertNull(ErrorUi.safeBrowserUrl(null))
    }

    @Test
    fun `안전하지 않은 브라우저 주소는 model의 browserUrl에서 버려진다`() {
        val blocked = ErrorClassifier.classifyHttp(statusCode = 403, bodyHint = "captcha")
        val model = ErrorUi.model(blocked, browserUrl = "javascript:alert(1)")
        assertTrue(model.showBrowser)
        assertNull(model.browserUrl)
        val ok = ErrorUi.model(blocked, browserUrl = "https://site.example.com/ep/1")
        assertEquals("https://site.example.com/ep/1", ok.browserUrl)
    }

    // ---------------------------------------------------------------- 진단 요약 복사

    @Test
    fun `진단 요약은 분류 범위 원인 코드 HTTP 상태 호스트와 가려진 요약을 담는다`() {
        val e = error(
            category = ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED,
            retryable = true,
            suggestedWaitMs = 2_000L,
            causeCode = "HTTP_429",
            httpStatus = 429,
            scope = ViewerErrorScope.CHAPTER_IMAGE,
            host = "img.example.com",
            safeSummary = "요청이 제한됐거나 사이트가 차단했어요 (HTTP 429) · img.example.com"
        )
        val text = ErrorUi.diagnostics(e)
        assertTrue(text.contains(ErrorUiStrings.diagHeader))
        assertTrue(text.contains("분류: RATE_LIMITED_OR_BLOCKED"))
        assertTrue(text.contains("범위: 회차 이미지"))
        assertTrue(text.contains("원인 코드: HTTP_429"))
        assertTrue(text.contains("HTTP 상태: 429"))
        assertTrue(text.contains("호스트: img.example.com"))
        assertTrue(text.contains(e.safeSummary))
        assertFalse("진단 요약에 주소 경로가 들어가면 안 돼요", text.contains("http://") || text.contains("https://"))
    }

    @Test
    fun `진단 요약은 토큰처럼 보이는 값을 한 번 더 가린다`() {
        val e = error(
            category = ViewerErrorCategory.UNKNOWN,
            causeCode = "sk-secret1234567890abcdef",
            host = "example.com",
            safeSummary = "Bearer abcdefghijklmnop1234567890"
        )
        val text = ErrorUi.diagnostics(e)
        assertFalse(text.contains("sk-secret1234567890abcdef"))
        assertFalse(text.contains("abcdefghijklmnop1234567890"))
        assertTrue(text.contains("example.com"))
    }

    @Test
    fun `진단 요약은 선택 값이 없어도 깨지지 않는다`() {
        val text = ErrorUi.diagnostics(error(ViewerErrorCategory.UNKNOWN))
        assertTrue(text.contains("분류: UNKNOWN"))
        assertTrue(text.contains("범위: 사이트 접속"))
        assertFalse(text.contains("원인 코드:"))
        assertFalse(text.contains("HTTP 상태:"))
        assertFalse(text.contains("호스트:"))
        assertTrue(text.contains("요약: 요약"))
    }

    // ---------------------------------------------------------------- 예외·이미지 실패 연결

    private class ClassifiedFailure(override val viewerError: ViewerError) : Exception("원래 메시지"), ClassifiedError

    @Test
    fun `viewerErrorOf는 예외가 품은 분류를 그대로 꺼낸다`() {
        val embedded = error(ViewerErrorCategory.SERVER_ERROR, retryable = true, httpStatus = 503)
        val got = ErrorUi.viewerErrorOf(ClassifiedFailure(embedded), "https://site.example.com/a")
        assertEquals(embedded, got)
    }

    @Test
    fun `viewerErrorOf는 분류가 없는 예외도 종류와 메시지로 분류한다`() {
        val timeout = ErrorUi.viewerErrorOf(SocketTimeoutException("timeout"), "https://site.example.com/a")
        assertEquals(ViewerErrorCategory.TIMEOUT, timeout.category)
        assertTrue(timeout.retryable)
        assertEquals("site.example.com", timeout.host)

        val io = ErrorUi.viewerErrorOf(IOException("connection reset"), "https://site.example.com/a")
        assertEquals(ViewerErrorCategory.CONNECTION_FAILED, io.category)

        val plain = ErrorUi.viewerErrorOf(Exception("페이지를 열지 못했어요 (HTTP 503)"), "https://site.example.com/a")
        assertEquals(ViewerErrorCategory.SERVER_ERROR, plain.category)
        assertEquals(503, plain.httpStatus)

        val notFound = ErrorUi.viewerErrorOfMessage("페이지를 찾지 못했어요 (HTTP 404)", "https://site.example.com/a")
        assertEquals(ViewerErrorCategory.NOT_FOUND, notFound.category)
    }

    @Test
    fun `이미지 다운로드 결과의 분류가 회차 이미지 범위 모델로 이어진다`() {
        val result = DownloadResult.NeedsBrowser(
            traceId = "t1",
            reason = "cloudflare",
            host = "img.example.com",
            originalUrl = "https://img.example.com/001.jpg",
            retryToken = "token",
            statusCode = 403
        )
        val viewer = result.toViewerError("https://site.example.com/episode/1")
        assertNotNull(viewer)
        val model = ErrorUi.model(viewer!!, browserUrl = "https://img.example.com/001.jpg")
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, model.scope)
        assertEquals("회차 이미지", model.scopeLabel)
        assertEquals(ErrorUiStrings.imageCopy[ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED]?.title, model.title)
        assertTrue(model.showBrowser)
        assertEquals("https://img.example.com/001.jpg", model.browserUrl)
        assertFalse(model.showRetry)
    }

    @Test
    fun `DownloadIssue의 viewerError가 브라우저 안내에 그대로 실린다`() {
        val chapterA = "https://site.example.com/episode/1"
        val viewer = ErrorClassifier.classifyHttp(
            statusCode = 403,
            url = "https://img.example.com/001.jpg",
            bodyHint = "captcha",
            scope = ViewerErrorScope.CHAPTER_IMAGE
        )
        val issue = DownloadIssue(
            url = chapterA,
            message = "사이트가 브라우저 확인을 요구해요.",
            reason = DownloadFailureReason.NEEDS_BROWSER,
            statusCode = 403,
            browser = BrowserChallenge(
                chapterUrl = chapterA,
                imageUrl = "https://img.example.com/001.jpg",
                host = "img.example.com",
                reason = "captcha",
                retryToken = "t1"
            ),
            viewerError = viewer
        )
        val hint = needsBrowserHint(mapOf(chapterA to issue), chapterA)
        assertNotNull(hint)
        assertEquals(viewer, hint?.viewerError)
        assertTrue(ErrorUi.diagnostics(hint!!.viewerError!!).contains("CAPTCHA"))
    }

    @Test
    fun `저장 실패 문장에는 권장 대기 시간을 덧붙이고 없으면 원문을 유지한다`() {
        val viewer = error(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, retryable = true, suggestedWaitMs = 5_000L)
        val issue = DownloadIssue(
            url = "https://site.example.com/episode/1",
            message = "요청이 너무 많아요 (HTTP 429).",
            reason = DownloadFailureReason.RATE_LIMITED,
            statusCode = 429,
            viewerError = viewer
        )
        assertEquals(
            "요청이 너무 많아요 (HTTP 429). 약 5초 후 재시도 권장",
            ErrorUi.downloadFailureMessage(issue, "대체 문장")
        )
        assertEquals("대체 문장", ErrorUi.downloadFailureMessage(null, "대체 문장"))
        val noWait = issue.copy(viewerError = error(ViewerErrorCategory.CONNECTION_FAILED))
        assertEquals("요청이 너무 많아요 (HTTP 429).", ErrorUi.downloadFailureMessage(noWait, "대체 문장"))
    }

    // ---------------------------------------------------------------- 문구

    @Test
    fun `ErrorUiStrings는 빈 문구가 없고 버튼과 진단 구역 이름을 담는다`() {
        val values = ErrorUiStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(ErrorUiStrings) as String }
        assertTrue(values.isNotEmpty())
        assertTrue(values.none { it.isBlank() })
        assertEquals("다시 시도", ErrorUiStrings.retry)
        assertEquals("브라우저로 열기", ErrorUiStrings.openBrowser)
        assertEquals("진단 요약 복사", ErrorUiStrings.copyDiagnostics)
        assertTrue(ErrorUiStrings.copied.isNotBlank())
        assertTrue(ErrorUiStrings.retryWaitSeconds.contains("%d"))
    }

    // ---------------------------------------------------------------- 컴파일된 클래스 계약

    private fun compiledTexts(pkgPath: String, vararg prefixes: String): String {
        val loader = ErrorUiModelTest::class.java.classLoader!!
        val anchor = prefixes.firstOrNull()?.let { loader.getResource("$pkgPath/${it}.class") }
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.firstOrNull()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && prefixes.any { f.name.startsWith(it) }) {
                        sb.append(f.readBytes().toString(Charsets.UTF_8))
                    }
                }
            }

            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith(pkgPath) && name.endsWith(".class") && prefixes.any { name.startsWith(it) }) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(Charsets.UTF_8)) }
                    }
                }
            }

            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }

    @Test
    fun `ErrorUi 순수 모델은 core error API와 BrowserUrl 검증만 쓴다`() {
        val text = compiledTexts("com/kkabi/comicviewer/ui/error", "ErrorUi")
        for (needle in listOf(
            "ViewerErrorCategory",
            "ViewerErrorScope",
            "ErrorClassifier",
            "ErrorSanitizer",
            "BrowserUrl",
            "ErrorUiStrings",
            "safeBrowserUrl",
            "retryWaitText",
            "diagnostics",
            "downloadFailureMessage"
        )) {
            assertTrue("컴파일된 ErrorUi에 누락: $needle", text.contains(needle))
        }
        assertFalse("전역 스코프 없음", text.contains("GlobalScope"))
        assertFalse("Activity 참조 없음", text.contains("Landroid/app/Activity;"))
        assertFalse("WebView 없음", text.contains("WebView"))
    }

    @Test
    fun `ErrorUiStrings 클래스는 별도 파일로 컴파일되고 한국어 문구를 담는다`() {
        val text = compiledTexts("com/kkabi/comicviewer/ui/i18n", "ErrorUiStrings")
        for (needle in listOf(
            "진단 요약 복사",
            "브라우저로 열기",
            "다시 시도",
            "%d초",
            "회차 이미지",
            "사이트 접속",
            "siteCopy",
            "imageCopy"
        )) {
            assertTrue("컴파일된 ErrorUiStrings에 누락: $needle", text.contains(needle))
        }
    }

    @Test
    fun `ViewerErrorCard 컴포저블은 원인별 문구와 행동 버튼을 그린다`() {
        val methods = Class.forName("com.kkabi.comicviewer.ui.components.ViewerErrorCardKt")
            .declaredMethods.map { it.name }.toSet()
        assertTrue(methods.contains("ViewerErrorCard"))
        val text = compiledTexts("com/kkabi/comicviewer/ui/components", "ViewerErrorCardKt")
        for (needle in listOf(
            "ErrorUiModel",
            "getShowRetry",
            "getShowBrowser",
            "getShowCopy",
            "getRetryWaitText",
            "getBrowserUrl",
            "getDiagnostics",
            "ErrorActionButton",
            "getHudScrim"
        )) {
            assertTrue("컴파일된 ViewerErrorCard에 누락: $needle", text.contains(needle))
        }
        assertFalse(text.contains("GlobalScope"))
        assertFalse(text.contains("Landroid/app/Activity;"))
    }

    @Test
    fun `홈과 리더 화면은 ViewerErrorCard와 진단 복사와 브라우저 열기를 연결한다`() {
        val home = compiledTexts("com/kkabi/comicviewer/ui/home", "HomeScreenKt")
        for (needle in listOf(
            "ViewerErrorCard",
            "ErrorUi",
            "LocalClipboardManager",
            "AnnotatedString",
            "openBrowserWindow",
            "clearError",
            "viewerErrorOfMessage"
        )) {
            assertTrue("컴파일된 HomeScreen에 누락: $needle", home.contains(needle))
        }

        val novelHome = compiledTexts("com/kkabi/comicviewer/ui/novel", "NovelHomeKt")
        for (needle in listOf(
            "ViewerErrorCard",
            "ErrorUi",
            "LocalClipboardManager",
            "AnnotatedString",
            "onOpenBrowser",
            "clearError"
        )) {
            assertTrue("컴파일된 NovelHome에 누락: $needle", novelHome.contains(needle))
        }

        val reader = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ReaderScreenKt")
        for (needle in listOf(
            "ViewerErrorCard",
            "ErrorUi",
            "LocalClipboardManager",
            "AnnotatedString",
            "requestBrowserForDownload",
            "downloadFailureMessage",
            "diagnostics"
        )) {
            assertTrue("컴파일된 ReaderScreen에 누락: $needle", reader.contains(needle))
        }
        assertFalse(reader.contains("GlobalScope"))

        val novelReader = compiledTexts("com/kkabi/comicviewer/ui/novel", "NovelReaderScreenKt")
        for (needle in listOf(
            "ViewerErrorCard",
            "ErrorUi",
            "LocalClipboardManager",
            "AnnotatedString",
            "retryFailed",
            "safeBrowserUrl"
        )) {
            assertTrue("컴파일된 NovelReaderScreen에 누락: $needle", novelReader.contains(needle))
        }
    }

    @Test
    fun `ViewModel과 상태는 오류 분류 errorInfo를 들고 재시도를 제공한다`() {
        val readerState = Class.forName("com.kkabi.comicviewer.ui.ReaderUiState")
            .getDeclaredField("errorInfo")
        assertEquals(ViewerError::class.java, readerState.type)

        val novelState = Class.forName("com.kkabi.comicviewer.ui.novel.NovelUiState")
            .getDeclaredField("errorInfo")
        assertEquals(ViewerError::class.java, novelState.type)

        val readerVm = compiledTexts("com/kkabi/comicviewer/ui", "ReaderViewModel")
        assertTrue(readerVm.contains("viewerErrorOf"))
        assertTrue(readerVm.contains("ErrorUi"))
        assertFalse(readerVm.contains("GlobalScope"))

        val novelVm = compiledTexts("com/kkabi/comicviewer/ui/novel", "NovelViewModel")
        assertTrue(novelVm.contains("viewerErrorOf"))
        assertTrue(novelVm.contains("retryFailed"))
        assertFalse(novelVm.contains("GlobalScope"))
    }

    @Test
    fun `NeedsBrowserCard는 진단 요약 복사 버튼을 옵션으로 그린다`() {
        val text = compiledTexts("com/kkabi/comicviewer/ui/components", "NeedsBrowserCardKt")
        for (needle in listOf("진단 요약 복사", "diagnostics", "onCopyDiagnostics", "NeedsBrowserCard")) {
            assertTrue("컴파일된 NeedsBrowserCard에 누락: $needle", text.contains(needle))
        }
    }
}
