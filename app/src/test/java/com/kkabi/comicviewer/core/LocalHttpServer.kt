package com.kkabi.comicviewer.core

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.Collections
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 단위 테스트용 아주 작은 HTTP 서버.
 *
 * 만화 사이트를 흉내 내어 페이지 HTML과 이미지 바이트를 돌려주고, 실패(503/403)와 지연도 만들 수 있다.
 * 받은 요청의 경로·Referer·User-Agent를 [requests]에 기록하므로 헤더가 실제로 나갔는지 확인할 수 있다.
 *
 * `com.sun.net.httpserver`는 안드로이드 쪽 컴파일 경로에 없어서, `java.net.ServerSocket`으로
 * 요청 한 줄과 헤더만 읽고 응답을 쓰는 최소한의 HTTP/1.1을 직접 구현했다(연결은 매번 닫는다).
 *
 * - `/img/...` : 이미지. 기본 본문은 JPEG 매직바이트 + `image:/img/1.jpg` 표식 + 0으로 채운 256바이트라
 *   매직바이트·최소 크기 검증을 통과하면서도 경로를 그대로 대조할 수 있다.
 * - 그 밖의 경로: 페이지. [pageFailures]가 남아 있으면 503, `/missing`이면 404, 아니면 [pageHtml].
 */
internal class LocalHttpServer {

    data class Recorded(
        val path: String,
        val referer: String?,
        val userAgent: String?,
        val headers: Map<String, String> = emptyMap()
    )

    private val serverSocket = ServerSocket()
    /** 동시 연결을 충분히 받도록 넉넉히 둔다(동시성 테스트가 직렬화되지 않게). */
    private val pool = Executors.newFixedThreadPool(32)

    val requests: MutableList<Recorded> = Collections.synchronizedList(ArrayList())

    /** 앞으로 올 이미지 요청 중 몇 개를 503으로 거절할지. */
    val imageFailures = AtomicInteger(0)

    /** 앞으로 올 페이지 요청 중 몇 개를 503으로 거절할지. */
    val pageFailures = AtomicInteger(0)

    /** 모든 이미지 요청을 403으로 거절한다. */
    @Volatile
    var denyImages = false

    /** 이미지 응답을 이만큼 늦춘다(취소 테스트용). */
    @Volatile
    var imageDelayMs = 0L

    /** 경로별 이미지 지연(밀리초). 있으면 [imageDelayMs]보다 우선한다(장마다 다른 속도 흉내). */
    val imageDelayByPath: MutableMap<String, Long> = Collections.synchronizedMap(HashMap())

    /** 경로별 이미지 강제 상태 코드(P1 큐 테스트: 특정 장만 503·404). */
    val imageStatusByPath: MutableMap<String, Int> = Collections.synchronizedMap(HashMap())

    /** 경로별 이미지 503 실패 횟수(소진되면 정상 응답). */
    val imageFailuresByPath: MutableMap<String, AtomicInteger> = Collections.synchronizedMap(HashMap())

    /** 경로별 페이지 강제 상태 코드(JSON API 404 흉내 등). */
    val pageStatusByPath: MutableMap<String, Int> = Collections.synchronizedMap(HashMap())

    /** 경로별 페이지 Content-Type(기본 `text/html; charset=utf-8`). */
    val pageContentTypeByPath: MutableMap<String, String> = Collections.synchronizedMap(HashMap())

    /** 페이지 응답을 이만큼 늦춘다(소설 묶음 취소 테스트용). */
    @Volatile
    var pageDelayMs = 0L

    /** 이미지 대신 돌려줄 HTML. 값이 있으면 이미지 경로가 이 HTML을 돌려준다(HTML 오류 페이지 흉내). */
    @Volatile
    var imageHtml: String? = null

    /** [imageHtml]을 돌려줄 때의 상태 코드(기본 200). 차단 페이지(403)를 흉내 낼 때 바꾼다. */
    @Volatile
    var imageHtmlStatus: Int = 200

    /** 이미지 응답 본문을 직접 지정한다(형식 검증 테스트용). */
    @Volatile
    var imageBody: ByteArray? = null

    /** 이미지 응답의 Content-Type(기본 image/jpeg). */
    @Volatile
    var imageContentType: String = "image/jpeg"

    /** 이미지 경로를 무조건 이 상태 코드로 응답한다(429·500 등). */
    @Volatile
    var imageStatus: Int? = null

    /** `Retry-After` 헤더 값(초). [imageStatus]·[rateLimitFailures] 응답에 붙는다. */
    @Volatile
    var retryAfterSeconds: Int? = null

    /** 앞으로 올 이미지 요청 중 몇 개를 429로 거절할지. */
    val rateLimitFailures = AtomicInteger(0)

    /** 이미지 요청을 응답 없이 끊는다(연결 리셋 흉내). */
    @Volatile
    var dropImages = false

    /** 지금 처리 중인 이미지 요청 수. */
    val activeImages = AtomicInteger(0)

    /** 동시에 처리한 이미지 요청 수의 최대값(동시성 상한 검증용). */
    val peakImages = AtomicInteger(0)

    /** 페이지 요청에 돌려줄 HTML. */
    @Volatile
    var pageHtml: String = DEFAULT_PAGE

    /** 페이지 경로를 무조건 이 상태 코드로 응답한다(429·403 등). null이면 평소대로 응답한다. */
    @Volatile
    var pageStatus: Int? = null

    /** [pageStatus] 응답에 붙는 `Retry-After` 헤더 값(초). */
    @Volatile
    var pageRetryAfterSeconds: Int? = null

    /** 경로별 HTML. 여기에 있는 경로는 [pageHtml] 대신 이 값을 돌려준다(화마다 다른 페이지를 만들 때). */
    val pageHtmlByPath: MutableMap<String, String> = Collections.synchronizedMap(HashMap())

    init {
        serverSocket.reuseAddress = true
        serverSocket.bind(InetSocketAddress("127.0.0.1", 0))
        Thread({ acceptLoop() }, "local-http-accept").apply { isDaemon = true }.start()
    }

    val baseUrl: String get() = "http://127.0.0.1:${serverSocket.localPort}"

    fun requestsTo(path: String): List<Recorded> = synchronized(requests) {
        requests.filter { it.path == path }
    }

    fun close() {
        runCatching { serverSocket.close() }
        pool.shutdownNow()
    }

    private fun acceptLoop() {
        while (!serverSocket.isClosed) {
            val socket = try {
                serverSocket.accept()
            } catch (closed: IOException) {
                break
            }
            pool.execute { serve(socket) }
        }
    }

    private fun serve(socket: java.net.Socket) {
        socket.use {
            try {
                val input = BufferedInputStream(socket.getInputStream())
                val output = BufferedOutputStream(socket.getOutputStream())

                val requestLine = readLine(input) ?: return
                val path = requestLine.split(" ").getOrNull(1)?.substringBefore('?') ?: "/"
                val headers = HashMap<String, String>()
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val colon = line.indexOf(':')
                    if (colon > 0) {
                        headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
                    }
                }
                requests.add(Recorded(path, headers["referer"], headers["user-agent"], headers))

                when {
                    path.startsWith("/img/") -> {
                        val now = activeImages.incrementAndGet()
                        peakImages.updateAndGet { previous -> maxOf(previous, now) }
                        try {
                            val delayMs = imageDelayByPath[path] ?: imageDelayMs
                            if (delayMs > 0L) Thread.sleep(delayMs)
                            val forcedPerPath = imageStatusByPath[path]
                            val pathFailures = imageFailuresByPath[path]
                            when {
                                dropImages -> return
                                forcedPerPath != null -> respond(
                                    output,
                                    forcedPerPath,
                                    "forced:$forcedPerPath".toByteArray(),
                                    "text/plain",
                                    retryAfterHeader()
                                )
                                pathFailures != null && consume(pathFailures) -> respond(
                                    output,
                                    503,
                                    "busy".toByteArray(),
                                    "text/plain"
                                )
                                imageHtml != null -> respond(
                                    output,
                                    imageHtmlStatus,
                                    imageHtml!!.toByteArray(),
                                    "text/html; charset=utf-8"
                                )
                                imageStatus != null -> respond(
                                    output,
                                    imageStatus!!,
                                    "forced:${imageStatus!!}".toByteArray(),
                                    "text/plain",
                                    retryAfterHeader()
                                )
                                denyImages -> respond(output, 403, "denied".toByteArray(), "text/plain")
                                consume(rateLimitFailures) -> respond(
                                    output,
                                    429,
                                    "too many requests".toByteArray(),
                                    "text/plain",
                                    retryAfterHeader()
                                )
                                consume(imageFailures) -> respond(output, 503, "busy".toByteArray(), "text/plain")
                                else -> respond(
                                    output,
                                    200,
                                    imageBody ?: fakeJpeg(path),
                                    imageContentType
                                )
                            }
                        } finally {
                            activeImages.decrementAndGet()
                        }
                    }
                    path == "/missing" -> respond(output, 404, "not found".toByteArray(), "text/plain")
                    pageStatusByPath[path] != null -> respond(
                        output,
                        pageStatusByPath[path]!!,
                        pageHtml.toByteArray(),
                        pageContentTypeByPath[path] ?: "text/html; charset=utf-8"
                    )
                    pageStatus != null -> respond(
                        output,
                        pageStatus!!,
                        pageHtml.toByteArray(),
                        "text/html; charset=utf-8",
                        retryAfterHeader(pageRetryAfterSeconds)
                    )
                    consume(pageFailures) -> respond(output, 503, "busy".toByteArray(), "text/plain")
                    else -> {
                        if (pageDelayMs > 0L) Thread.sleep(pageDelayMs)
                        respond(
                            output,
                            200,
                            (pageHtmlByPath[path] ?: pageHtml).toByteArray(),
                            pageContentTypeByPath[path] ?: "text/html; charset=utf-8"
                        )
                    }
                }
            } catch (ignored: IOException) {
                // 클라이언트가 먼저 끊은 경우(취소 테스트)는 그냥 둔다.
            } catch (ignored: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun retryAfterHeader(): Map<String, String> = retryAfterHeader(retryAfterSeconds)

    private fun retryAfterHeader(seconds: Int?): Map<String, String> =
        seconds?.let { mapOf("Retry-After" to it.toString()) } ?: emptyMap()

    private fun respond(
        output: OutputStream,
        code: Int,
        bytes: ByteArray,
        contentType: String,
        extraHeaders: Map<String, String> = emptyMap()
    ) {
        val head = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason(code)).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            for ((name, value) in extraHeaders) append(name).append(": ").append(value).append("\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray())
        output.write(bytes)
        output.flush()
    }

    private fun reason(code: Int): String = when (code) {
        200 -> "OK"
        400 -> "Bad Request"
        403 -> "Forbidden"
        404 -> "Not Found"
        429 -> "Too Many Requests"
        500 -> "Internal Server Error"
        503 -> "Service Unavailable"
        else -> "Unknown"
    }

    private fun readLine(input: InputStream): String? {
        val buffer = StringBuilder()
        while (true) {
            val byte = input.read()
            if (byte == -1) return if (buffer.isEmpty()) null else buffer.toString()
            if (byte == '\n'.code) return buffer.toString().trimEnd('\r')
            buffer.append(byte.toChar())
        }
    }

    private fun consume(counter: AtomicInteger): Boolean {
        while (true) {
            val current = counter.get()
            if (current <= 0) return false
            if (counter.compareAndSet(current, current - 1)) return true
        }
    }

    companion object {
        /** 이미지 파일처럼 보이는 256바이트(JPEG 매직바이트 + 경로 표식). */
        fun fakeJpeg(path: String): ByteArray {
            val magic = byteArrayOf(
                0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10,
                'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
                0x00, 0x01, 0x01, 0x00, 0x00, 0x01
            )
            val marker = "image:$path".toByteArray()
            val bytes = ByteArray(256)
            magic.copyInto(bytes)
            marker.copyInto(bytes, magic.size)
            return bytes
        }

        /** 이미지 두 장이 들어 있는 기본 페이지. */
        const val DEFAULT_PAGE =
            """<html><head><title>1화 원본</title></head>""" +
                """<body><img src="/img/1.jpg"><img src="/img/2.jpg"></body></html>"""
    }
}
