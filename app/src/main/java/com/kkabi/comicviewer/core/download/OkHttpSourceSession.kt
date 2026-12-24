package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import com.kkabi.comicviewer.core.source.BrowserRequirement
import com.kkabi.comicviewer.core.source.ComicUrls
import com.kkabi.comicviewer.core.source.PageResponse
import com.kkabi.comicviewer.core.source.SourcePageResult
import com.kkabi.comicviewer.core.source.SourceSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

/**
 * [SourceSession]의 OkHttp 구현 — 회차 페이지(HTML) 한 장을 가져온다.
 *
 * 이미지 다운로드([DownloadEngine])와 같은 OkHttp 클라이언트·[CookieBridge]를 쓴다.
 * 브라우저(WebView) User-Agent를 쓰고, 쿠키는 그 호스트에만 보낸다.
 * 차단(Cloudflare·캡차)이나 로그인 안내 페이지면 자동으로 풀지 않고 [SourcePageResult.NeedsBrowser]를
 * 돌려준다. 쿠키·토큰 값은 로그에 남기지 않는다.
 */
class OkHttpSourceSession(
    private val httpClient: OkHttpClient = DownloadEngine.defaultClient(),
    private val cookieBridge: CookieBridge = CookieBridge.None,
    /** 쿠키를 보내도 되는 도메인 목록. 비어 있으면 요청 호스트에만 보낸다. */
    private val cookieDomains: Set<String> = emptySet(),
    private val challengeMarkers: List<String> = BrowserRequirement.DEFAULT_CHALLENGE_MARKERS,
    private val maxPageBytes: Long = DEFAULT_MAX_PAGE_BYTES,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SourceSession {

    override suspend fun getPage(url: String, headers: Map<String, String>): SourcePageResult {
        val host = ComicUrls.host(url)
            ?: return SourcePageResult.Failure(
                DownloadErrors.fromReason(DownloadFailureReason.INVALID_URL, detail = "페이지 주소를 해석할 수 없어요")
            )
        val request = buildRequest(url, host, headers)
        val dispatch = withContext(ioDispatcher) {
            try {
                httpClient.newCall(request).execute().use { response ->
                    val code = response.code
                    val contentType = response.header("Content-Type")
                    val bytes = runCatching { response.peekBody(maxPageBytes).bytes() }.getOrDefault(ByteArray(0))
                    val body = String(bytes, Charsets.UTF_8)
                    val server = response.header("Server")

                    val firstLine = body.trimStart().take(64).lowercase()
                    val looksHtml = contentType?.contains("html", ignoreCase = true) == true ||
                        firstLine.startsWith("<!doctype") || firstLine.startsWith("<html")
                    val marker = ImageValidation.findChallengeMarker(bytes, challengeMarkers)
                    val cloudflare = server?.contains("cloudflare", ignoreCase = true) == true

                    when {
                        looksHtml && marker != null -> SourcePageResult.NeedsBrowser(
                            reason = markerReason(marker),
                            host = host,
                            url = url,
                            statusCode = code
                        )

                        looksHtml && cloudflare && (code == 403 || code == 503) -> SourcePageResult.NeedsBrowser(
                            reason = "cloudflare",
                            host = host,
                            url = url,
                            statusCode = code
                        )

                        looksHtml && (code == 401 || containsLogin(body)) -> SourcePageResult.NeedsBrowser(
                            reason = "login_required",
                            host = host,
                            url = url,
                            statusCode = code
                        )

                        code == 429 -> SourcePageResult.Failure(
                            errorOf(
                                ErrorClassifier.classifyHttp(
                                    statusCode = 429,
                                    url = url,
                                    retryAfterMillis = ErrorClassifier.parseRetryAfter(response.header("Retry-After")),
                                    scope = ViewerErrorScope.SITE_CONNECTION
                                )
                            )
                        )

                        code !in 200..299 -> SourcePageResult.Failure(
                            errorOf(
                                ErrorClassifier.classifyHttp(
                                    statusCode = code,
                                    url = url,
                                    bodyHint = body.take(4096),
                                    scope = ViewerErrorScope.SITE_CONNECTION,
                                    isCloudflare = cloudflare
                                )
                            )
                        )

                        else -> SourcePageResult.Ok(
                            PageResponse(
                                url = response.request.url.toString(),
                                statusCode = code,
                                contentType = contentType,
                                body = body,
                                headers = response.headers.toMultimap().mapValues { it.value.joinToString(",") }
                            )
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (io: IOException) {
                currentCoroutineContext().ensureActive()
                val timeout = io is SocketTimeoutException || io is InterruptedIOException
                val classified = if (timeout) {
                    DownloadErrors.fromReason(DownloadFailureReason.TIMEOUT, detail = io.message.orEmpty())
                } else {
                    DownloadErrors.fromThrowable(io)
                }
                SourcePageResult.Failure(classified.copy(retryable = true))
            }
        }
        return dispatch
    }

    private fun buildRequest(url: String, host: String, headers: Map<String, String>): Request {
        val builder = Request.Builder().url(url)
        var hasUserAgent = false
        var hasCookie = false
        for ((name, value) in headers) {
            if (value.isBlank()) continue
            if (name.equals("User-Agent", true)) hasUserAgent = true
            if (name.equals("Cookie", true)) hasCookie = true
            builder.header(name, value)
        }
        if (!hasUserAgent) {
            cookieBridge.userAgentFor(host)?.takeIf { it.isNotBlank() }?.let { builder.header("User-Agent", it) }
        }
        if (!hasCookie && isCookieHostAllowed(host)) {
            cookieBridge.cookieFor(host)?.takeIf { it.isNotBlank() }?.let { builder.header("Cookie", it) }
        }
        builder.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        return builder.build()
    }

    private fun isCookieHostAllowed(host: String): Boolean {
        val target = host.trim().lowercase()
        if (cookieDomains.isEmpty()) return target.isNotEmpty()
        return cookieDomains.any { domain ->
            val clean = domain.trim().lowercase().trimStart('.')
            clean.isNotEmpty() && (target == clean || target.endsWith(".$clean"))
        }
    }

    private fun errorOf(viewer: ViewerError): DownloadError = DownloadErrors.from(viewer)

    private fun containsLogin(body: String): Boolean {
        val lower = body.take(4096).lowercase()
        return LOGIN_MARKERS.any { lower.contains(it) }
    }

    private fun markerReason(marker: String): String = when {
        marker.contains("captcha") -> "captcha"
        marker.contains("ddos") -> "ddos_guard"
        else -> "cloudflare"
    }

    companion object {
        /** 페이지 HTML 상한(16MB). */
        const val DEFAULT_MAX_PAGE_BYTES = 16L * 1024 * 1024

        private val LOGIN_MARKERS = ResponseValidator.LOGIN_MARKERS
    }
}
