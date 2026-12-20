package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.localapi.ApiSettings
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * `{origin}/js/config.js`에서 읽은 CDN 주소(`dnsSrc` · `dnsSrc2` · `dnsSrc3`).
 *
 * 주소는 모두 절대 주소이고 끝 슬래시가 없다(`https://www.pl3040.com`).
 * `config.js`에서 나온 주소는 사설·로컬·비정상 호스트와 https가 아닌(운영 기준) 주소를 버린다.
 */
data class ConfigJs(
    val origin: String,
    val dnsSrc: String? = null,
    val dnsSrc2: String? = null,
    val dnsSrc3: String? = null,
    val siteName: String? = null
) {
    /**
     * 같은 파일 이름의 CDN 폴백 주소(kmana `dnsSrc2 → dnsSrc3`).
     * [url]이 `dnsSrc2` 아래가 아니면 null.
     */
    fun cdnFallbackFor(url: String): String? {
        val primary = dnsSrc2 ?: return null
        val fallback = dnsSrc3 ?: return null
        if (url == primary) return fallback
        if (url.startsWith("$primary/")) return fallback + url.removePrefix(primary)
        return null
    }

    fun cdnHostOf(url: String): String? = SiteHttp.hostOf(url)
}

/** 파서 내부에서 실패를 [ParseOutcome.Failure]까지 실어 나르는 예외(공개하지 않는다). */
internal class SiteParserFailure(val error: ViewerError) : Exception(error.safeSummary)

/**
 * `config.js` 텍스트를 읽는다.
 *
 * - `export const dnsSrc = "//www.11angle.net/"` · `const dnsSrc2 = "..."` 둘 다 받는다.
 * - `//`로 시작하는 주석 줄은 건너뛴다(`// export const dnsSrc2 = ...` 같은 주석 무시).
 * - `//host/` 프로토콜 상대 주소는 origin의 스킴으로 절대 주소를 만든다.
 */
object ConfigJsParser {

    private val DNS_LINE = Regex(
        """^\s*(?:export\s+)?(?:const|let|var)\s+(dnsSrc|dnsSrc2|dnsSrc3)\s*=\s*["']([^"']*)["']"""
    )
    private val SITE_NAME = Regex("""^\s*(?:export\s+)?(?:const|let|var)\s+siteName\s*=\s*["']([^"']*)["']""")

    /** [origin] 기준으로 `config.js`를 해석한다. `dnsSrc*`가 하나도 없으면 null. */
    fun parse(text: String, origin: String): ConfigJs? {
        var dnsSrc: String? = null
        var dnsSrc2: String? = null
        var dnsSrc3: String? = null
        var siteName: String? = null
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("//")) continue
            val match = DNS_LINE.find(line)
            if (match != null) {
                val name = match.groupValues[1]
                val normalized = normalizeCdnBase(match.groupValues[2], origin) ?: continue
                when (name) {
                    "dnsSrc" -> if (dnsSrc == null) dnsSrc = normalized
                    "dnsSrc2" -> if (dnsSrc2 == null) dnsSrc2 = normalized
                    "dnsSrc3" -> if (dnsSrc3 == null) dnsSrc3 = normalized
                }
                continue
            }
            if (siteName == null) {
                SITE_NAME.find(line)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { siteName = it }
            }
        }
        if (dnsSrc == null && dnsSrc2 == null && dnsSrc3 == null) return null
        return ConfigJs(origin.trimEnd('/'), dnsSrc, dnsSrc2, dnsSrc3, siteName)
    }

    /**
     * `config.js`의 CDN 기준 주소 하나를 정리한다.
     *
     * - `//host/path` → origin 스킴 + `://host/path`
     * - `https://...` → 그대로. 운영 origin이 https면 `http://`는 버린다.
     * - 사설·로컬·비정상 호스트(단, origin 자체가 그 호스트인 테스트 환경은 허용)는 버린다.
     * - 끝 슬래시를 떼고 쿼리·조각·사용자 정보는 버린다.
     */
    fun normalizeCdnBase(raw: String, origin: String): String? {
        val originUrl = origin.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        val value = raw.trim()
        if (value.isEmpty()) return null
        val absolute = when {
            value.startsWith("//") -> "${originUrl.scheme}:$value"
            value.startsWith("http://", true) || value.startsWith("https://", true) -> value
            else -> return null
        }
        val parsed = absolute.toHttpUrlOrNull() ?: return null
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return null
        if (parsed.fragment != null || parsed.query != null) return null
        // 운영(https origin)에서는 https CDN만 채택한다. 로컬 테스트(http origin)는 http도 허용.
        if (originUrl.scheme == "https" && parsed.scheme != "https") return null
        if (parsed.scheme != "http" && parsed.scheme != "https") return null
        if (!isAllowedCdnHost(parsed.host, originUrl.host)) return null
        val defaultPort = (parsed.scheme == "http" && parsed.port == 80) || (parsed.scheme == "https" && parsed.port == 443)
        val authority = if (defaultPort) "${parsed.scheme}://${parsed.host}" else "${parsed.scheme}://${parsed.host}:${parsed.port}"
        val path = parsed.encodedPath.trimEnd('/')
        return authority + path
    }

    private fun isAllowedCdnHost(host: String, originHost: String): Boolean {
        val value = host.trim().lowercase()
        if (value.isEmpty() || value.length > 253) return false
        if (value == originHost.lowercase()) return true
        if (value.endsWith(".local") || value.endsWith(".localhost") || value.endsWith(".internal") ||
            value.endsWith(".lan") || value.endsWith(".home") || value.endsWith(".onion")
        ) return false
        if (value == "localhost" || value == "::1") return false
        // IPv6 리터럴은 자기 origin 호스트일 때만(위에서 허용) 받는다.
        if (value.contains(':')) return false
        // IPv4 리터럴의 사설·루프백·링크로컬 대역은 버린다.
        val parts = value.split('.')
        if (parts.size == 4 && parts.all { it.isNotEmpty() && it.length <= 3 && it.all(Char::isDigit) }) {
            val octets = parts.mapNotNull { it.toIntOrNull() }
            if (octets.size == 4 && octets.all { it in 0..255 }) {
                val a = octets[0]
                val b = octets[1]
                if (a == 10 || a == 127 || a == 0 || (a == 169 && b == 254) || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 100 && b in 64..127)) {
                    return false
                }
            }
        }
        return value.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' } &&
            !value.startsWith('.') && !value.startsWith('-') && !value.contains("..")
    }
}

/** `config.js`를 불러와 [ConfigJs]로 돌려주거나 실패를 [SiteParserFailure]로 던진다. */
internal suspend fun SiteConfigCache.loadOrThrow(ctx: ParserContext): ConfigJs {
    val revision = ApiSettings.originRevision()
    get(ctx.origin, revision)?.let { return it }
    val origin = ctx.origin.trimEnd('/')
    val configUrl = "$origin/js/config.js"
    val outcome = ctx.fetcher.get(
        url = configUrl,
        headers = mapOf("Referer" to "$origin/"),
        accept = "*/*"
    )
    val body = when (outcome) {
        is FetchOutcome.Success -> outcome.result.body
        is FetchOutcome.Failure -> throw SiteParserFailure(outcome.error)
    }
    val parsed = ConfigJsParser.parse(body, origin)
        ?: throw SiteParserFailure(
            ErrorClassifier.parseOrEmpty(url = configUrl, causeCode = "CONFIG_MISSING")
        )
    put(ctx.origin, revision, parsed)
    return parsed
}

/**
 * origin별 `config.js` 캐시(§1.2 규칙 3).
 *
 * - 키에 origin을 포함하고 `ApiSettings.originRevision()`과 비교한다.
 * - **origin이 바뀌면 즉시 무효화**한다(다른 origin의 항목은 버린다).
 * - 프로세스 정적 상수로 영구 보관하지 않는다(객체가 사는 동안만 TTL까지).
 */
class SiteConfigCache(
    private val ttlMillis: Long = DEFAULT_TTL_MS,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private data class Entry(
        val origin: String,
        val revision: Long,
        val config: ConfigJs,
        val fetchedAtMillis: Long
    )

    private val lock = Any()
    private var entry: Entry? = null

    fun get(origin: String, revision: Long): ConfigJs? {
        val key = origin.trim().trimEnd('/')
        synchronized(lock) {
            val current = entry ?: return null
            if (!current.origin.equals(key, ignoreCase = true)) {
                // 도메인이 바뀌었다 — 옛 origin 캐시를 즉시 버린다.
                entry = null
                return null
            }
            if (current.revision != revision) {
                entry = null
                return null
            }
            if (now() - current.fetchedAtMillis > ttlMillis) {
                entry = null
                return null
            }
            return current.config
        }
    }

    fun put(origin: String, revision: Long, config: ConfigJs) {
        synchronized(lock) {
            entry = Entry(origin.trim().trimEnd('/'), revision, config, now())
        }
    }

    /** 캐시를 비운다(다음 호출에서 새로 받는다). */
    fun invalidate() {
        synchronized(lock) { entry = null }
    }

    companion object {
        const val DEFAULT_TTL_MS = 10L * 60_000L
    }
}
