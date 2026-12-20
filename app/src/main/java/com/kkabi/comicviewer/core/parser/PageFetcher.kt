package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.download.CookieBridge
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.RetryPolicy
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/** 페이지·API·`config.js` 한 번의 응답(텍스트). */
data class FetchResult(
    val url: String,
    val status: Int,
    val body: String,
    val contentType: String?,
    val headers: Map<String, String> = emptyMap()
)

/** HTTP 가져오기 결과. 실패는 P0-2 [ViewerError]로 분류한다. */
sealed interface FetchOutcome {
    data class Success(val result: FetchResult) : FetchOutcome
    data class Failure(val error: ViewerError) : FetchOutcome
}

/**
 * 파서가 쓰는 HTTP 가져오기 계약(커스텀/테스트 구현 가능).
 *
 * 기본 구현 [OkHttpPageFetcher]는 OkHttp · [CookieBridge] · [RetryPolicy.viewer] · [ErrorClassifier]를 탄다.
 */
interface PageFetcher {
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        accept: String? = null
    ): FetchOutcome
}

/**
 * [PageFetcher] 기본 구현.
 *
 * - 응답 본문은 최대 [MAX_BODY_BYTES](2MiB)까지만 읽는다. 넘으면 `TOO_LARGE`(PARSE_OR_EMPTY)로 실패.
 * - HTTP 오류는 `Retry-After` · Cloudflare 헤더 · 본문 힌트를 붙여 [ErrorClassifier.classifyHttp]로 분류한다.
 * - 401/403/캡차/Cloudflare·404는 재시도하지 않고, 429·5xx·연결/시간 초과만 [RetryPolicy]대로 다시 시도한다.
 * - 429 재시도 전에는 `Retry-After`를 우선한 [RetryPolicy.delayFor]만큼 쉰다(최대 5분).
 * - 쿠키는 요청 호스트에 대해 [cookieBridge]가 준 값만 싣는다(CDN 호스트로는 보내지 않는다).
 */
class OkHttpPageFetcher(
    private val client: OkHttpClient = defaultClient(),
    private val cookieBridge: CookieBridge = CookieBridge.None,
    private val retryPolicy: RetryPolicy = RetryPolicy.viewer(),
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    private val scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION
) : PageFetcher {

    override suspend fun get(url: String, headers: Map<String, String>, accept: String?): FetchOutcome {
        var attempt = 0
        while (true) {
            attempt++
            val outcome = getOnce(url, headers, accept)
            if (outcome !is FetchOutcome.Failure) return outcome
            val error = outcome.error
            if (!retryPolicy.shouldRetry(error, attempt)) return outcome
            val wait = retryPolicy.delayFor(error, attempt) ?: 0L
            if (wait > 0L) sleeper(wait)
        }
    }

    private suspend fun getOnce(url: String, headers: Map<String, String>, accept: String?): FetchOutcome {
        val httpUrl = url.toHttpUrlOrNull()
            ?: return FetchOutcome.Failure(ErrorClassifier.unsupportedSite(url = url, causeCode = "INVALID_URL"))
        val builder = Request.Builder().url(httpUrl)
        for ((name, value) in headers) {
            if (value.isNotBlank()) builder.header(name, value)
        }
        fun has(name: String) = headers.keys.any { it.equals(name, true) }
        if (!has("User-Agent")) builder.header("User-Agent", SiteHttp.DEFAULT_UA)
        if (!has("Accept-Language")) builder.header("Accept-Language", SiteHttp.DEFAULT_LANGUAGE)
        if (!has("Accept")) builder.header("Accept", accept ?: SiteHttp.ACCEPT_HTML)
        if (!has("Cookie")) {
            cookieBridge.cookieFor(httpUrl.host)?.takeIf { it.isNotBlank() }?.let { builder.header("Cookie", it) }
        }

        val response = try {
            client.newCall(builder.build()).execute()
        } catch (e: IOException) {
            return FetchOutcome.Failure(ErrorClassifier.classifyThrowable(e, url = url, scope = scope, retryPolicy = retryPolicy))
        }

        response.use { resp ->
            val finalUrl = resp.request.url.toString()
            if (!resp.isSuccessful) {
                val hint = runCatching { resp.peekBody(ERROR_HINT_BYTES).string() }.getOrDefault("")
                val error = ErrorClassifier.classifyHttp(
                    statusCode = resp.code,
                    url = finalUrl,
                    retryAfterMillis = ErrorClassifier.parseRetryAfter(
                        resp.header("Retry-After"),
                        maxMillis = retryPolicy.maxSuggestedWaitMs
                    ),
                    bodyHint = hint,
                    scope = scope,
                    retryPolicy = retryPolicy,
                    isCloudflare = resp.header("Server")?.contains("cloudflare", ignoreCase = true) == true
                )
                return FetchOutcome.Failure(error)
            }
            val body = resp.body ?: return FetchOutcome.Failure(
                ErrorClassifier.parseOrEmpty(finalUrl, causeCode = "EMPTY_BODY", scope = scope, retryPolicy = retryPolicy)
            )
            val bytes = try {
                val source = body.source()
                if (source.request(MAX_BODY_BYTES + 1) && source.buffer.size > MAX_BODY_BYTES) {
                    return FetchOutcome.Failure(
                        ErrorClassifier.parseOrEmpty(finalUrl, causeCode = "TOO_LARGE", scope = scope, retryPolicy = retryPolicy)
                    )
                }
                source.buffer.readByteArray()
            } catch (e: IOException) {
                return FetchOutcome.Failure(ErrorClassifier.classifyThrowable(e, url = finalUrl, scope = scope, retryPolicy = retryPolicy))
            }
            val contentType = resp.header("Content-Type")
            val charset = body.contentType()?.charset() ?: Charset.forName("UTF-8")
            val text = String(bytes, charset)
            val responseHeaders = HashMap<String, String>()
            for (name in resp.headers.names()) {
                resp.header(name)?.let { responseHeaders[name.lowercase()] = it }
            }
            return FetchOutcome.Success(FetchResult(finalUrl, resp.code, text, contentType, responseHeaders))
        }
    }

    companion object {
        const val MAX_BODY_BYTES = 2L * 1024 * 1024
        private const val ERROR_HINT_BYTES = 16L * 1024

        /** 파서 기본 클라이언트. 한 호출이 영영 끝나지 않게 `callTimeout` 상한을 둔다. */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

/** 파서 공용 HTTP 상수·도우미. */
object SiteHttp {
    const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Mobile Safari/537.36"

    const val DEFAULT_LANGUAGE = "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7"
    const val ACCEPT_HTML = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
    const val ACCEPT_JSON = "application/json, text/plain, */*"

    /** `scheme://host[:port]` 부분(끝 슬래시 없음). 해석할 수 없으면 null. */
    fun originOf(url: String?): String? {
        val parsed = url?.trim()?.toHttpUrlOrNull() ?: return null
        val defaultPort = (parsed.scheme == "http" && parsed.port == 80) || (parsed.scheme == "https" && parsed.port == 443)
        return if (defaultPort) "${parsed.scheme}://${parsed.host}" else "${parsed.scheme}://${parsed.host}:${parsed.port}"
    }

    /** 주소의 호스트(포트 제외, 소문자). */
    fun hostOf(url: String?): String? = url?.trim()?.toHttpUrlOrNull()?.host

    /** 두 주소가 같은 사이트(호스트+포트)인지. */
    fun sameOrigin(a: String?, b: String?): Boolean {
        val left = originOf(a?.takeIf { it.startsWith("http", true) } ?: "https://${a?.trim()}")
        val right = originOf(b?.takeIf { it.startsWith("http", true) } ?: "https://${b?.trim()}")
        return left != null && right != null && left.equals(right, ignoreCase = true)
    }

    /**
     * [url]의 호스트를 [origin]으로 바꾸고 경로·쿼리·조각은 그대로 둔다(설정 도메인 추적).
     * [url]이 이미 [origin]이면 그대로 돌려준다. 해석할 수 없으면 원본을 돌려준다.
     */
    fun rewriteOrigin(url: String, origin: String): String {
        val base = origin.trim().trimEnd('/')
        if (base.isEmpty()) return url.trim()
        val parsed = url.trim().toHttpUrlOrNull() ?: return url.trim()
        val baseUrl = base.toHttpUrlOrNull() ?: return url.trim()
        if (parsed.scheme == baseUrl.scheme && parsed.host == baseUrl.host && parsed.port == baseUrl.port) {
            return url.trim()
        }
        val path = parsed.encodedPath.ifEmpty { "/" }
        val query = parsed.encodedQuery?.let { "?$it" }.orEmpty()
        val fragment = parsed.encodedFragment?.let { "#$it" }.orEmpty()
        return base + path + query + fragment
    }

    /** 상대 주소를 [base] 기준 절대 주소로. http(s)가 아니면 null. */
    fun absolute(base: String, ref: String): String? {
        val trimmed = ref.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith("javascript:", true)) return null
        val baseUrl = base.trim().toHttpUrlOrNull() ?: return null
        val resolved = baseUrl.resolve(trimmed) ?: return null
        return if (resolved.scheme == "http" || resolved.scheme == "https") resolved.toString() else null
    }
}
