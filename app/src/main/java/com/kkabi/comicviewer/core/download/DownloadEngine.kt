package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.source.BrowserRequirement
import com.kkabi.comicviewer.core.source.ComicUrls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * 이미지 한 장을 받는 요청.
 *
 * [headers]는 소스가 만든 헤더(Referer·UA 등)를 그대로 넣는다. [referer]는 [headers]에 Referer가 없을 때만 쓴다.
 * [hostConcurrency]·[minIntervalMillis]는 그 사이트가 감당할 수 있는 양(소스의 `maxConcurrent`·`maxPerSecond`)을 넘긴다.
 */
data class DownloadRequest(
    /** 받을 이미지 주소. */
    val url: String,
    /** Referer로 보낼 회차 페이지 주소. */
    val referer: String? = null,
    /** 추가 헤더(소스가 만든 값). */
    val headers: Map<String, String> = emptyMap(),
    /** 이 호스트에서 동시에 받을 장수(엔진이 1~[DownloadEngine.MAX_HOST_LIMIT]로 자른다). */
    val hostConcurrency: Int = DownloadEngine.DEFAULT_HOST_LIMIT,
    /** 같은 호스트의 요청 사이 최소 간격(밀리초). 0이면 간격을 두지 않는다. */
    val minIntervalMillis: Long = 0L,
    /** 응답 본문에서 보이면 브라우저가 필요하다고 판단할 문자열. */
    val challengeMarkers: List<String> = BrowserRequirement.DEFAULT_CHALLENGE_MARKERS,
    /** 파일로 저장할 곳. null이면 메모리로 받는다. */
    val target: File? = null,
    /** 로그에 남길 짧은 이름(화 제목 등). */
    val label: String = ""
)

/**
 * 이미지 한 장을 받는 엔진.
 *
 * 화면·WebView·Activity를 알지 못한다(순수 Kotlin + OkHttp). 브라우저 세션은 [CookieBridge]로만 받는다.
 * 그래서 같은 엔진을 앱(백그라운드 서비스)과 단위 테스트가 그대로 쓴다.
 *
 * 한 장을 받을 때 지키는 것:
 * 1. **동시성 상한** — 전역 [globalLimit](기본 8)장, 호스트별 [DownloadRequest.hostConcurrency](기본 4)장.
 *    재시도할 때도 같은 세마포어를 반드시 다시 통과한다(재시도가 상한을 우회하지 않는다).
 * 2. **오류별 재시도** — 시간 초과·연결 끊김·429·일부 5xx는 지수 백오프로 다시 시도하고,
 *    429는 `Retry-After` 헤더를 우선한다. 400/404·잘못된 주소·HTML 오류 페이지는 즉시 영구 실패다.
 * 3. **계층형 응답 검증** — HTTP 상태 → Content-Type 힌트 → 매직바이트 → 최소 128바이트 → HTML 오류 페이지 차단
 *    ([ImageValidation]).
 * 4. **브라우저 필요 판정** — 차단·캡차 페이지가 보이면 자동으로 풀지 않고 [DownloadResult.NeedsBrowser]를 돌려준다.
 * 5. **추적 로그** — 요청마다 `traceId`를 붙이고, 쿠키·토큰 값은 가려서 남긴다([DownloadLog]).
 * 6. **취소 안전** — 코루틴이 취소되면 진행 중인 OkHttp 호출을 끊고, 세마포어는 `finally`에서 반납한다.
 *
 * ```kotlin
 * val engine = DownloadEngine(cookieBridge = bridge)
 * when (val result = engine.download(DownloadRequest(url, referer = chapterUrl))) {
 *     is DownloadResult.Success -> ...
 *     is DownloadResult.NeedsBrowser -> ...   // 화면에서 「브라우저로 열기」
 *     else -> ...
 * }
 * ```
 */
class DownloadEngine(
    /** HTTP 클라이언트. 테스트는 짧은 타임아웃의 클라이언트를 넣는다. */
    val httpClient: OkHttpClient = defaultClient(),
    /** 브라우저 세션 공급자(없으면 익명 요청). */
    private val cookieBridge: CookieBridge = CookieBridge.None,
    /** 동시성·속도 설정 공급자. 요청마다 읽으므로 설정을 바꾸면 다음 요청부터 적용된다. */
    private val configProvider: DownloadConfigProvider = DownloadConfigProvider.Default,
    /** 재시도 횟수·백오프. */
    private val retryPolicy: RetryPolicy = RetryPolicy(),
    /** 추적 로그(기본은 남기지 않음). */
    private val logger: DownloadLog = DownloadLog.None,
    /** 대기 함수. 테스트는 즉시 돌려주는 값을 넣어 빠르게 검증한다. */
    private val sleeper: suspend (Long) -> Unit = { delay(it) },
    /** 현재 시각(밀리초). `Retry-After` 계산에 쓴다. */
    private val clock: () -> Long = System::currentTimeMillis,
    /** 네트워크 작업 디스패처. */
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    /** 지금 적용 중인 설정(읽기용). */
    val config: DownloadConfig get() = configProvider.current().normalized()

    /**
     * 전역 동시성 세마포어. 설정값(1~8)별로 하나씩 만들어 둔다.
     * 설정을 바꾸면 새 값의 세마포어를 쓰므로, 이미 받고 있는 요청은 그대로 끝난다.
     */
    private val globalSemaphores = ConcurrentHashMap<Int, Semaphore>()

    /** 호스트·상한별 세마포어(`"host#n"`). */
    private val hostSemaphores = ConcurrentHashMap<String, Semaphore>()

    /** 호스트별 최소 간격(초당 요청 수 제한) 계산용. */
    private val paceLocks = ConcurrentHashMap<String, Mutex>()
    private val nextAllowedAt = ConcurrentHashMap<String, AtomicLong>()

    private val traceCounter = AtomicLong(0L)

    /** 지금까지 만든 추적 번호 수(진단·테스트용). */
    val traceCount: Long get() = traceCounter.get()

    /**
     * 이미지 한 장을 받는다. 실패는 예외가 아니라 [DownloadResult]로 돌려준다.
     *
     * [DownloadRequest.target]을 주면 그 파일에 스트리밍으로 쓴다(메모리에 쌓지 않는다).
     * 주지 않으면 [DownloadResult.Success.bytes]로 돌려준다.
     *
     * 이 함수가 내는 [CancellationException]은 삼키고 [DownloadResult.Cancelled]로 바꾼다.
     * 부른 쪽은 결과를 받은 뒤 자기 코루틴이 아직 살아 있는지 한 번 더 확인해야 한다
     * (취소된 화의 결과로 저장 폴더를 건드리지 않게).
     */
    suspend fun download(request: DownloadRequest): DownloadResult {
        val traceId = newTraceId()
        val host = ComicUrls.host(request.url)
        if (host == null) {
            val detail = "주소를 해석할 수 없어요: ${DownloadSecrets.maskUrl(request.url)}"
            logger.event(DownloadLog.Event.ERROR, traceId, detail, mapOf("reason" to DownloadFailureReason.INVALID_URL.name))
            return DownloadResult.PermanentError(traceId, DownloadFailureReason.INVALID_URL, detail)
        }
        return try {
            runAttempts(traceId, request, host)
        } catch (cancelled: CancellationException) {
            logger.event(
                DownloadLog.Event.CANCELLED,
                traceId,
                "취소됐어요.",
                mapOf("host" to host, "url" to DownloadSecrets.maskUrl(request.url))
            )
            DownloadResult.Cancelled(traceId)
        }
    }

    // ---------------------------------------------------------------- 시도 루프

    private suspend fun runAttempts(
        traceId: String,
        request: DownloadRequest,
        host: String
    ): DownloadResult {
        logger.event(
            DownloadLog.Event.START,
            traceId,
            "이미지 요청 시작",
            mapOf(
                "host" to host,
                "url" to DownloadSecrets.maskUrl(request.url),
                "target" to (request.target?.name ?: "memory"),
                "hostLimit" to request.hostConcurrency.toString()
            )
        )

        var attempt = 0
        var lastRetryable: DownloadResult.RetryableError? = null
        while (attempt < retryPolicy.maxAttempts) {
            currentCoroutineContext().ensureActive()
            attempt++
            val config = configProvider.current().normalized()
            pace(host, maxOf(request.minIntervalMillis, config.hostIntervalMillis()))

            val result = withLimits(host, request.hostConcurrency) {
                attemptDownload(traceId, request, host, attempt)
            }

            when (result) {
                is DownloadResult.Success -> {
                    logger.event(
                        DownloadLog.Event.SUCCESS,
                        traceId,
                        "받았어요.",
                        mapOf(
                            "host" to host,
                            "size" to result.size.toString(),
                            "mime" to result.mime.name,
                            "attempts" to result.attempts.toString()
                        )
                    )
                    return result
                }

                is DownloadResult.PermanentError -> {
                    logger.event(
                        DownloadLog.Event.ERROR,
                        traceId,
                        result.detail,
                        mapOf(
                            "host" to host,
                            "reason" to result.reason.name,
                            "status" to (result.statusCode?.toString() ?: "-"),
                            "attempts" to result.attempts.toString()
                        )
                    )
                    return result
                }

                is DownloadResult.NeedsBrowser -> {
                    logger.event(
                        DownloadLog.Event.NEEDS_BROWSER,
                        traceId,
                        "브라우저 확인이 필요해요: ${result.reason}",
                        mapOf(
                            "host" to host,
                            "status" to (result.statusCode?.toString() ?: "-"),
                            "url" to DownloadSecrets.maskUrl(result.originalUrl),
                            "retryToken" to DownloadSecrets.mask(result.retryToken)
                        )
                    )
                    return result
                }

                is DownloadResult.Cancelled -> return result

                is DownloadResult.RetryableError -> {
                    lastRetryable = result
                    if (attempt >= retryPolicy.maxAttempts) break
                    val wait = (result.retryAfterMillis ?: retryPolicy.backoffMillis(attempt)).coerceAtLeast(0L)
                    logger.event(
                        DownloadLog.Event.RETRY,
                        traceId,
                        "다시 시도합니다(${attempt + 1}번째까지).",
                        mapOf(
                            "host" to host,
                            "reason" to result.reason.name,
                            "status" to (result.statusCode?.toString() ?: "-"),
                            "waitMillis" to wait.toString()
                        )
                    )
                    sleeper(wait)
                }
            }
        }

        val last = lastRetryable ?: DownloadResult.RetryableError(
            traceId,
            DownloadFailureReason.UNKNOWN,
            "재시도 한도를 넘었어요.",
            attempts = attempt
        )
        logger.event(
            DownloadLog.Event.ERROR,
            traceId,
            last.detail,
            mapOf("host" to host, "reason" to last.reason.name, "attempts" to attempt.toString())
        )
        return last.copy(attempts = attempt)
    }

    /**
     * 전역·호스트 세마포어를 함께 잡고 [block]을 돌린다. 재시도할 때도 이 함수를 다시 지난다.
     *
     * 전역 상한은 설정값([DownloadConfig.globalConcurrency]), 호스트 상한은 설정값과 소스가 요청한 값 중
     * 작은 쪽을 쓴다(사이트가 4장을 넘기지 말라고 하면 설정이 4여도 4로 자른다).
     */
    private suspend fun <T> withLimits(host: String, requestedHostLimit: Int, block: suspend () -> T): T {
        val config = configProvider.current().normalized()
        val globalLimit = config.globalConcurrency.coerceIn(1, MAX_HOST_LIMIT)
        val hostLimit = minOf(requestedHostLimit.coerceAtLeast(1), config.hostConcurrency)
            .coerceIn(1, MAX_HOST_LIMIT)
        val global = globalSemaphores.computeIfAbsent(globalLimit) { Semaphore(it) }
        global.acquire()
        try {
            val semaphore = hostSemaphores.computeIfAbsent("$host#$hostLimit") { Semaphore(hostLimit) }
            semaphore.acquire()
            try {
                return block()
            } finally {
                semaphore.release()
            }
        } finally {
            global.release()
        }
    }

    /** 호스트별 최소 간격을 지킨다([DownloadRequest.minIntervalMillis] > 0일 때). */
    private suspend fun pace(host: String, minIntervalMillis: Long) {
        if (minIntervalMillis <= 0L) return
        val lock = paceLocks.computeIfAbsent(host) { Mutex() }
        val waitMillis = lock.withLock {
            val now = clock()
            val slot = nextAllowedAt.computeIfAbsent(host) { AtomicLong(0L) }
            val allowed = slot.get()
            val wait = (allowed - now).coerceAtLeast(0L)
            slot.set(maxOf(allowed, now) + minIntervalMillis)
            wait
        }
        if (waitMillis > 0L) sleeper(waitMillis)
    }

    // ---------------------------------------------------------------- 한 번의 시도

    private suspend fun attemptDownload(
        traceId: String,
        request: DownloadRequest,
        host: String,
        attempt: Int
    ): DownloadResult {
        val httpRequest = buildHttpRequest(request, host)
        logger.event(
            DownloadLog.Event.ATTEMPT,
            traceId,
            "HTTP 요청",
            mapOf(
                "host" to host,
                "attempt" to attempt.toString(),
                "url" to DownloadSecrets.maskUrl(request.url),
                "headers" to DownloadSecrets.maskHeaders(httpRequest.headers.toMap()).toString()
            )
        )

        return withContext(ioDispatcher) {
            val call = runCatching { httpClient.newCall(httpRequest) }.getOrNull()
                ?: return@withContext DownloadResult.PermanentError(
                    traceId,
                    DownloadFailureReason.INVALID_URL,
                    "요청을 만들 수 없어요."
                )
            coroutineScope {
                // 취소 감시: 이 작업이 취소되면 진행 중인 OkHttp 호출을 끊는다(소켓·스레드가 붙잡히지 않게).
                val watchdog = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        runCatching { call.cancel() }
                    }
                }
                try {
                    call.execute().use { response ->
                        handleResponse(traceId, request, host, response, attempt)
                    }
                } catch (io: IOException) {
                    // 취소로 끊긴 것이면 CancellationException으로 넘긴다(재시도하지 않는다).
                    currentCoroutineContext().ensureActive()
                    val timeout = io is SocketTimeoutException || io is InterruptedIOException
                    DownloadResult.RetryableError(
                        traceId = traceId,
                        reason = if (timeout) DownloadFailureReason.TIMEOUT else DownloadFailureReason.CONNECTION,
                        detail = io.message ?: io.javaClass.simpleName,
                        attempts = attempt
                    )
                } catch (illegal: IllegalArgumentException) {
                    DownloadResult.PermanentError(
                        traceId,
                        DownloadFailureReason.INVALID_URL,
                        illegal.message ?: "잘못된 주소예요.",
                        attempts = attempt
                    )
                } finally {
                    watchdog.cancel()
                }
            }
        }
    }

    /** 응답 하나를 검사하고 본문을 저장한다. */
    private fun handleResponse(
        traceId: String,
        request: DownloadRequest,
        host: String,
        response: Response,
        attempt: Int
    ): DownloadResult {
        val code = response.code
        val contentType = response.header("Content-Type")
        val body = response.body
        if (body == null) {
            return DownloadResult.PermanentError(
                traceId,
                DownloadFailureReason.EMPTY_BODY,
                "응답 본문이 없어요.",
                code,
                attempt
            )
        }

        val head = peekHead(body)
        val looksHtml = contentType?.startsWith("text/html", true) == true || ImageValidation.looksLikeHtml(head)
        val marker = ImageValidation.findChallengeMarker(head, request.challengeMarkers)
        val cloudflare = response.header("Server")?.contains("cloudflare", true) == true

        // 1) 브라우저가 필요한 차단 페이지인가 — 자동으로 풀지 않고 그대로 알린다.
        if (looksHtml && marker != null) {
            return DownloadResult.NeedsBrowser(
                traceId = traceId,
                reason = reasonForMarker(marker),
                host = host,
                originalUrl = request.url,
                retryToken = "br-" + newTraceId().removePrefix("dl-"),
                statusCode = code
            )
        }
        if (looksHtml && cloudflare && (code == 403 || code == 503)) {
            return DownloadResult.NeedsBrowser(
                traceId = traceId,
                reason = "cloudflare",
                host = host,
                originalUrl = request.url,
                retryToken = "br-" + newTraceId().removePrefix("dl-"),
                statusCode = code
            )
        }

        // 2) 상태 코드 — 재시도할 것과 아닌 것을 나눈다.
        if (code == 429) {
            return DownloadResult.RetryableError(
                traceId,
                DownloadFailureReason.RATE_LIMITED,
                "요청이 너무 잦아요(429).",
                code,
                retryAfterMillis(response),
                attempt
            )
        }
        if (code in RETRYABLE_STATUS) {
            return DownloadResult.RetryableError(
                traceId,
                DownloadFailureReason.SERVER_ERROR,
                "서버가 잠시 응답하지 못해요($code).",
                code,
                null,
                attempt
            )
        }
        if (!response.isSuccessful) {
            return DownloadResult.PermanentError(
                traceId,
                reasonForStatus(code),
                "HTTP $code",
                code,
                attempt
            )
        }

        // 3) 200인데 HTML이면 오류 페이지다.
        if (looksHtml) {
            return DownloadResult.PermanentError(
                traceId,
                DownloadFailureReason.HTML_PAGE,
                "서버가 이미지 대신 HTML을 보냈어요(${contentType ?: "형식 없음"}).",
                code,
                attempt
            )
        }

        // 4) 형식 선확인(매직바이트·Content-Type) — 잘못된 본문을 디스크에 쓰지 않는다.
        when (val verdict = ImageValidation.inspect(head, 0L, contentType, finished = false)) {
            is ImageValidation.Verdict.Rejected -> return DownloadResult.PermanentError(
                traceId,
                verdict.reason,
                verdict.detail,
                code,
                attempt
            )

            is ImageValidation.Verdict.Accepted -> Unit
        }

        // 5) 본문 저장(파일이면 스트리밍).
        val stored = try {
            storeBody(body, request.target)
        } catch (io: IOException) {
            return DownloadResult.RetryableError(
                traceId,
                DownloadFailureReason.IO,
                io.message ?: "본문을 저장하지 못했어요.",
                code,
                null,
                attempt
            )
        } catch (tooLarge: BodyTooLarge) {
            return DownloadResult.PermanentError(
                traceId,
                DownloadFailureReason.TOO_LARGE,
                tooLarge.message ?: "이미지가 너무 커요.",
                code,
                attempt
            )
        }

        // 6) 다 받은 뒤 최종 검증(크기·최종 매직바이트).
        when (val verdict = ImageValidation.inspect(head, stored.size, contentType, finished = true)) {
            is ImageValidation.Verdict.Rejected -> {
                request.target?.let { runCatching { it.delete() } }
                return DownloadResult.PermanentError(
                    traceId,
                    verdict.reason,
                    verdict.detail,
                    code,
                    attempt
                )
            }

            is ImageValidation.Verdict.Accepted -> {
                return DownloadResult.Success(
                    traceId = traceId,
                    size = stored.size,
                    mime = verdict.mime,
                    file = request.target,
                    bytes = stored.bytes,
                    attempts = attempt,
                    contentType = contentType
                )
            }
        }
    }

    /** 본문을 파일 또는 메모리로 옮긴다. 상한을 넘으면 [BodyTooLarge]. */
    private fun storeBody(body: ResponseBody, target: File?): Stored {
        if (target == null) {
            val out = ByteArrayOutputStream(minOf(body.contentLength().coerceAtLeast(0L), 1L shl 20).toInt())
            writeBody(body, out)
            return Stored(out.size().toLong(), out.toByteArray())
        }

        target.parentFile?.mkdirs()
        try {
            FileOutputStream(target).use { out -> writeBody(body, out) }
        } catch (error: Throwable) {
            runCatching { target.delete() }
            throw error
        }
        // 검증에 쓸 앞부분은 이미 peek로 읽어 두었다(head). 파일은 다시 읽지 않는다.
        return Stored(target.length(), null)
    }

    private fun writeBody(body: ResponseBody, out: OutputStream) {
        val source = body.source()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = source.read(buffer)
            if (read == -1) break
            total += read
            if (total > ImageValidation.MAX_BYTES) {
                throw BodyTooLarge("이미지가 상한(${ImageValidation.MAX_BYTES}B)보다 커요.")
            }
            out.write(buffer, 0, read)
        }
        out.flush()
    }

    // ---------------------------------------------------------------- 요청·응답 도우미

    private fun buildHttpRequest(request: DownloadRequest, host: String): Request {
        val builder = Request.Builder().url(request.url)
        val explicit = request.headers
        for ((name, value) in explicit) {
            if (value.isNotBlank()) builder.header(name, value)
        }

        fun hasHeader(name: String): Boolean = explicit.keys.any { it.equals(name, true) }

        if (!hasHeader("Referer")) {
            val referer = request.referer?.takeIf { it.isNotBlank() }
            if (referer != null) builder.header("Referer", referer)
        }
        if (!hasHeader("Cookie")) {
            cookieBridge.cookieFor(host)?.takeIf { it.isNotBlank() }?.let { builder.header("Cookie", it) }
        }
        if (!hasHeader("User-Agent")) {
            cookieBridge.userAgentFor(host)?.takeIf { it.isNotBlank() }?.let { builder.header("User-Agent", it) }
        }
        if (!hasHeader("Accept")) {
            builder.header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        }
        if (!hasHeader("Accept-Language")) {
            builder.header("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7")
        }
        return builder.build()
    }

    /** 본문을 소비하지 않고 앞부분만 복사한다. */
    private fun peekHead(body: ResponseBody): ByteArray = runCatching {
        val peeked = body.source().peek()
        peeked.use { source ->
            source.request(ImageValidation.SNIFF_BYTES.toLong())
            val length = minOf(source.buffer.size, ImageValidation.SNIFF_BYTES.toLong()).toInt()
            if (length <= 0) ByteArray(0) else source.buffer.clone().readByteArray(length.toLong())
        }
    }.getOrDefault(ByteArray(0))

    private fun retryAfterMillis(response: Response): Long? {
        val raw = response.header("Retry-After")?.trim() ?: return null
        raw.toLongOrNull()?.let { seconds -> return (seconds.coerceIn(0L, MAX_RETRY_AFTER_SECONDS) * 1000L) }
        return runCatching {
            val instant = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.parse(raw, java.time.Instant::from)
            (instant.toEpochMilli() - clock()).coerceIn(0L, MAX_RETRY_AFTER_SECONDS * 1000L)
        }.getOrNull()
    }

    private fun reasonForStatus(code: Int): DownloadFailureReason = when (code) {
        404, 410 -> DownloadFailureReason.NOT_FOUND
        401, 403, 407 -> DownloadFailureReason.FORBIDDEN
        429 -> DownloadFailureReason.RATE_LIMITED
        in 500..599 -> DownloadFailureReason.SERVER_ERROR
        else -> DownloadFailureReason.BAD_REQUEST
    }

    private fun reasonForMarker(marker: String): String = when {
        marker.contains("captcha") -> "captcha"
        marker.contains("ddos") -> "ddos_guard"
        else -> "cloudflare"
    }

    private fun newTraceId(): String {
        val seq = traceCounter.incrementAndGet()
        val random = Random.nextInt(0, 0xFFFF)
        return "dl-" + seq.toString(16) + "-" + random.toString(16).padStart(4, '0')
    }

    // ---------------------------------------------------------------- 값

    /** 한 번의 시도 결과로 저장한 본문. [bytes]는 메모리로 받았을 때만 있다. */
    private data class Stored(val size: Long, val bytes: ByteArray?)

    /** 본문이 상한을 넘었다. */
    private class BodyTooLarge(message: String) : Exception(message)

    /** 호스트 하나의 동시 요청 상한이 넘지 않도록 자르는 절대 상한. */
    companion object {

        /** 앱 전체 동시 이미지 요청 상한의 기본값([DownloadConfig.DEFAULT_GLOBAL_CONCURRENCY]와 같다). */
        const val DEFAULT_GLOBAL_LIMIT = DownloadConfig.DEFAULT_GLOBAL_CONCURRENCY

        /** 호스트 하나의 동시 이미지 요청 상한의 기본값([DownloadConfig.DEFAULT_HOST_CONCURRENCY]와 같다). */
        const val DEFAULT_HOST_LIMIT = DownloadConfig.DEFAULT_HOST_CONCURRENCY

        /** 소스가 큰 값을 줘도 넘지 않는 호스트별 상한. */
        const val MAX_HOST_LIMIT = 8

        /** `Retry-After`는 최대 5분까지만 존중한다(그보다 길면 사용자에게 안내하는 편이 낫다). */
        private const val MAX_RETRY_AFTER_SECONDS = 300L

        /** 지수 백오프로 다시 시도할 가치가 있는 5xx. */
        private val RETRYABLE_STATUS = setOf(500, 502, 503, 504, 520, 521, 522, 523, 524, 525, 527, 529, 599)

        /**
         * 만화 사이트는 느릴 때가 있어 넉넉히 잡되, 한 번의 호출이 영영 끝나지 않게 `callTimeout`으로 상한을 둔다.
         */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

/**
 * 재시도 정책.
 *
 * 기본값은 최대 6번 시도(처음 1번 + 재시도 5번)이고, 다시 시도하기 전에
 * 300ms → 800ms → 2초 → 4초 → 8초(+지터)만큼 쉰다. 429의 `Retry-After`가 있으면 그 값을 먼저 쓴다.
 */
class RetryPolicy(
    /** 최대 시도 횟수(처음 시도 포함). */
    val maxAttempts: Int = 6,
    private val stepsMillis: List<Long> = listOf(300L, 800L, 2_000L, 4_000L, 8_000L),
    /** ±비율만큼 흔들어 같은 순간에 몰리지 않게 한다. 0이면 정확히 [stepsMillis]. */
    val jitterRatio: Double = 0.2,
    private val random: Random = Random.Default
) {

    init {
        require(maxAttempts >= 1) { "maxAttempts는 1 이상이어야 해요." }
    }

    /** [retryIndex]번째 재시도(1부터) 전에 쉴 시간. */
    fun backoffMillis(retryIndex: Int): Long {
        if (stepsMillis.isEmpty()) return 0L
        val base = stepsMillis[(retryIndex - 1).coerceIn(0, stepsMillis.size - 1)]
        if (jitterRatio <= 0.0) return base
        val low = (base * (1.0 - jitterRatio)).toLong().coerceAtLeast(0L)
        val high = (base * (1.0 + jitterRatio)).toLong()
        if (high <= low) return base
        return low + random.nextLong(high - low + 1)
    }
}

/** 실패 이유를 사용자에게 보여 줄 한국어 문장으로 바꾼다. */
object DownloadMessages {

    /** 결과에 보여 줄 문장. 성공·취소는 null. */
    fun of(result: DownloadResult): String? = when (result) {
        is DownloadResult.Success, is DownloadResult.Cancelled -> null
        is DownloadResult.NeedsBrowser -> "사이트가 브라우저 확인을 요구해요. 브라우저로 한 번 열어 주세요."
        is DownloadResult.RetryableError -> ofReason(result.reason)
        is DownloadResult.PermanentError -> ofReason(result.reason)
    }

    /** 이유 하나의 문장. */
    fun ofReason(reason: DownloadFailureReason): String = when (reason) {
        DownloadFailureReason.INVALID_URL -> "이미지 주소가 올바르지 않아요."
        DownloadFailureReason.BAD_REQUEST -> "사이트가 요청을 거절했어요."
        DownloadFailureReason.FORBIDDEN -> "사이트가 이미지 요청을 막았어요(403)."
        DownloadFailureReason.NOT_FOUND -> "이미지를 찾지 못했어요(404)."
        DownloadFailureReason.RATE_LIMITED -> "사이트가 요청을 제한했어요(429). 잠시 뒤 다시 해 주세요."
        DownloadFailureReason.SERVER_ERROR -> "사이트 서버가 잠시 응답하지 못해요."
        DownloadFailureReason.TIMEOUT -> "이미지 응답이 너무 늦어요(시간 초과)."
        DownloadFailureReason.CONNECTION -> "연결이 끊겼어요."
        DownloadFailureReason.IO -> "이미지를 저장하지 못했어요."
        DownloadFailureReason.EMPTY_BODY -> "이미지 내용이 비어 있어요."
        DownloadFailureReason.HTML_PAGE -> "사이트가 이미지 대신 오류 페이지를 보냈어요."
        DownloadFailureReason.NOT_IMAGE -> "받은 내용이 이미지가 아니에요."
        DownloadFailureReason.TOO_SMALL -> "이미지가 너무 작아 오류 페이지로 보여요."
        DownloadFailureReason.TOO_LARGE -> "이미지가 너무 커요."
        DownloadFailureReason.NEEDS_BROWSER -> "브라우저로 한 번 열어 주세요."
        DownloadFailureReason.UNKNOWN -> "이미지를 받지 못했어요."
    }
}

/** 브라우저 확인이 필요한 이미지 한 장(화면이 「브라우저로 열기」를 띄우는 데 쓴다). */
data class BrowserChallenge(
    /** 어느 화의 문제인지(화 주소). */
    val chapterUrl: String,
    /** 막은 이미지 주소(브라우저로 열어 볼 주소). */
    val imageUrl: String,
    val host: String,
    /** `"cloudflare"`, `"captcha"`, `"ddos_guard"` 같은 짧은 이유. */
    val reason: String,
    /** 브라우저 통과 뒤 다시 요청할 때 넘겨 줄 토큰. */
    val retryToken: String
)
