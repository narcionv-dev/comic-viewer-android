package com.kkabi.comicviewer.core.download

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 다운로드 추적 로그.
 *
 * 요청 하나마다 [traceId]를 붙여 시작·시도·재시도·성공·오류·브라우저 필요를 남긴다.
 * **쿠키·토큰 값 자체는 남기지 않는다** — [DownloadSecrets]가 가린 값만 넘어온다.
 *
 * 기본값은 아무것도 남기지 않는 [None]이다. 앱에서는 Logcat 한 줄로 보고 싶을 때
 * [AndroidDownloadLog]를, 테스트에서는 기록용 구현을 끼운다.
 */
fun interface DownloadLog {

    fun event(event: Event, traceId: String, message: String, fields: Map<String, String>)

    /** 남길 사건 종류. */
    enum class Event {
        /** 요청 시작. */
        START,

        /** 한 번의 시도 시작(HTTP 요청 직전). */
        ATTEMPT,

        /** 다시 시도하기 전 대기. */
        RETRY,

        /** 받았다. */
        SUCCESS,

        /** 받지 못했다(영구 오류). */
        ERROR,

        /** 브라우저 흐름이 필요하다. */
        NEEDS_BROWSER,

        /** 취소됐다. */
        CANCELLED
    }

    companion object {
        /** 아무것도 남기지 않는 로그. */
        val None: DownloadLog = DownloadLog { _, _, _, _ -> }
    }
}

/** 민감한 값을 로그에 남기지 않게 가리는 도구. */
object DownloadSecrets {

    /** 쿠키·인증 헤더로 취급할 이름. */
    private val SECRET_HEADERS = setOf(
        "cookie", "set-cookie", "authorization", "proxy-authorization", "x-api-key", "x-auth-token"
    )

    /** 주소 쿼리에서 가릴 이름(값이 세션·서명인 것들). */
    private val SECRET_QUERY_NAMES = setOf(
        "token", "access_token", "refresh_token", "auth", "authorization", "key", "apikey", "api_key",
        "sig", "signature", "password", "pw", "passwd", "ticket", "session", "sessionid", "code", "hash"
    )

    /** 값을 가린다. 길이만 남겨 디버깅에 쓸 수 있게 한다. */
    fun mask(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        return "***(len=${value.length})"
    }

    /** 쿠키 문자열을 가린다(이름만 남긴다). */
    fun maskCookie(value: String?): String {
        if (value.isNullOrEmpty()) return ""
        val names = value.split(';')
            .mapNotNull { part -> part.substringBefore('=').trim().takeIf { it.isNotEmpty() } }
        return if (names.isEmpty()) "***" else "***(${names.joinToString(",")})"
    }

    /** 주소에서 민감한 쿼리 값만 가린다. 나머지 경로·쿼리는 그대로 둔다. */
    fun maskUrl(url: String): String {
        val parsed = url.trim().toHttpUrlOrNull() ?: return url
        if (parsed.querySize == 0) return parsed.toString()
        val builder = parsed.newBuilder()
        for (name in parsed.queryParameterNames) {
            if (name.lowercase() in SECRET_QUERY_NAMES) {
                val count = parsed.queryParameterValues(name).size
                builder.removeAllQueryParameters(name)
                repeat(count) { builder.addQueryParameter(name, "***") }
            }
        }
        return builder.build().toString()
    }

    /** 헤더 묶음에서 민감한 값을 가린 사본을 만든다. */
    fun maskHeaders(headers: Map<String, String>): Map<String, String> = buildMap {
        for ((name, value) in headers) {
            val key = name.lowercase()
            put(name, if (key in SECRET_HEADERS) maskCookie(value) else maskUrl(value))
        }
    }
}
