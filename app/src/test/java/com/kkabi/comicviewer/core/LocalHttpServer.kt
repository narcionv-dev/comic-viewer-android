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
 * - `/img/...` : 이미지. 본문은 `image:/img/1.jpg` 같은 문자열이라 그대로 대조할 수 있다.
 * - 그 밖의 경로: 페이지. [pageFailures]가 남아 있으면 503, `/missing`이면 404, 아니면 [pageHtml].
 */
internal class LocalHttpServer {

    data class Recorded(val path: String, val referer: String?, val userAgent: String?)

    private val serverSocket = ServerSocket()
    private val pool = Executors.newFixedThreadPool(4)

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

    /** 페이지 응답을 이만큼 늦춘다(소설 묶음 취소 테스트용). */
    @Volatile
    var pageDelayMs = 0L

    /** 페이지 요청에 돌려줄 HTML. */
    @Volatile
    var pageHtml: String = DEFAULT_PAGE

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
                requests.add(Recorded(path, headers["referer"], headers["user-agent"]))

                when {
                    path.startsWith("/img/") -> {
                        if (imageDelayMs > 0L) Thread.sleep(imageDelayMs)
                        when {
                            denyImages -> respond(output, 403, "denied", "text/plain")
                            consume(imageFailures) -> respond(output, 503, "busy", "text/plain")
                            else -> respond(output, 200, "image:$path", "image/jpeg")
                        }
                    }
                    path == "/missing" -> respond(output, 404, "not found", "text/plain")
                    consume(pageFailures) -> respond(output, 503, "busy", "text/plain")
                    else -> {
                        if (pageDelayMs > 0L) Thread.sleep(pageDelayMs)
                        respond(output, 200, pageHtmlByPath[path] ?: pageHtml, "text/html; charset=utf-8")
                    }
                }
            } catch (ignored: IOException) {
                // 클라이언트가 먼저 끊은 경우(취소 테스트)는 그냥 둔다.
            } catch (ignored: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    private fun respond(output: OutputStream, code: Int, body: String, contentType: String) {
        val bytes = body.toByteArray()
        val head = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason(code)).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bytes.size).append("\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(head.toByteArray())
        output.write(bytes)
        output.flush()
    }

    private fun reason(code: Int): String = when (code) {
        200 -> "OK"
        403 -> "Forbidden"
        404 -> "Not Found"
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
        /** 이미지 두 장이 들어 있는 기본 페이지. */
        const val DEFAULT_PAGE =
            """<html><head><title>1화 원본</title></head>""" +
                """<body><img src="/img/1.jpg"><img src="/img/2.jpg"></body></html>"""
    }
}
