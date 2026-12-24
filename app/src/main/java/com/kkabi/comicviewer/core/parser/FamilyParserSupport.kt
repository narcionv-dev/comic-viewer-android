package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.NovelJson
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

/** 파서 공용 JSON 읽기(JVM 단위 테스트에서도 도는 순수 Kotlin 구현 [NovelJson]을 그대로 쓴다). */
internal object SiteJson {
    fun parse(text: String): Any? = NovelJson.parse(text)
}

/** 파서가 페이지 스크립트에서 읽는 `const 이름 = "값";` 변수들. */
internal class ScriptVars(val values: Map<String, String>) {
    operator fun get(name: String): String = values[name].orEmpty()
    fun has(name: String): Boolean = values.containsKey(name)
}

/** 3사 파서 공용 HTML·스크립트 도우미. */
internal object FamilyHtml {

    private val CONST = Regex("""(?:^|[;\s])(?:const|let|var)\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*=\s*["']((?:[^"'\\]|\\.)*)["']""")
    private val WHITESPACE = Regex("""\s+""")
    private val IMAGE_EXT = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")

    /** 페이지 스크립트의 문자열 상수(`const urls = "..."` 등)를 모두 읽는다. */
    fun scriptVars(html: String): ScriptVars {
        val map = LinkedHashMap<String, String>()
        for (m in CONST.findAll(html)) {
            val name = m.groupValues[1]
            if (!map.containsKey(name)) map[name] = unescapeJs(m.groupValues[2]).trim()
        }
        return ScriptVars(map)
    }

    private fun unescapeJs(raw: String): String {
        if (!raw.contains('\\')) return raw
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c == '\\' && i + 1 < raw.length) {
                val next = raw[i + 1]
                when (next) {
                    '"', '\'', '\\', '/' -> out.append(next)
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    't' -> out.append('\t')
                    else -> out.append(next)
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    /** 쉼표 구분 목록을 비어 있지 않은 항목으로 나눈다(끝 쉼표·중복 제거, 순서 유지). */
    fun splitList(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        for (item in raw.split(",")) {
            val value = item.trim()
            if (value.isNotEmpty()) out.add(value)
        }
        return out.toList()
    }

    /** 파일 이름만 뽑는다(쿼리·조각 제거). */
    fun fileNameOf(entry: String): String =
        entry.substringBefore('?').substringBefore('#').substringAfterLast('/').trim()

    /** URL 경로의 마지막 조각(파일 이름). */
    fun fileNameFromUrl(url: String): String = fileNameOf(url)

    /** 이미지 확장자(알면). 없으면 null. */
    fun imageExtension(url: String): String? {
        val name = fileNameOf(url)
        val ext = name.substringAfterLast('.', "").lowercase()
        return ext.takeIf { it in IMAGE_EXT }
    }

    /** [html]에서 `<a href>` 링크를 (절대주소, 글자) 목록으로 읽는다. */
    fun links(html: String, pageUrl: String): List<Pair<String, String>> {
        val doc = Jsoup.parse(html, pageUrl)
        val out = ArrayList<Pair<String, String>>()
        for (a in doc.select("a[href]")) {
            val abs = SiteHttp.absolute(pageUrl, a.attr("href")) ?: continue
            val text = a.text().replace(WHITESPACE, " ").trim()
            out.add(abs to text)
        }
        return out
    }

    /** HTML `<title>` 또는 `og:title`. */
    fun pageTitle(html: String): String? {
        val doc = Jsoup.parse(html)
        val og = doc.select("meta").firstOrNull {
            it.attr("property").equals("og:title", true) || it.attr("name").equals("og:title", true)
        }?.attr("content")?.trim()
        if (!og.isNullOrBlank()) return og
        return doc.title().replace(WHITESPACE, " ").trim().ifBlank { null }
    }

    /** HTML 안 `og:novel:book_name` 같은 작품명 메타. */
    fun metaContent(html: String, vararg names: String): String? {
        val doc = Jsoup.parse(html)
        for (name in names) {
            val content = doc.select("meta").firstOrNull {
                it.attr("property").equals(name, true) || it.attr("name").equals(name, true)
            }?.attr("content")?.replace(WHITESPACE, " ")?.trim()
            if (!content.isNullOrBlank()) return content
        }
        return null
    }

    /** 이전화/다음화 링크(rel 또는 글자). */
    fun prevNext(html: String, pageUrl: String): Pair<String?, String?> {
        val prevLabels = setOf("이전화", "이전 화", "이전", "prev", "previous")
        val nextLabels = setOf("다음화", "다음 화", "다음", "next")
        val doc = Jsoup.parse(html, pageUrl)
        var prev: String? = null
        var next: String? = null
        for (a in doc.select("a[href]")) {
            val abs = SiteHttp.absolute(pageUrl, a.attr("href")) ?: continue
            val rels = a.attr("rel").lowercase().split(WHITESPACE).toSet()
            val label = a.text().trim().lowercase()
            if (prev == null && ("prev" in rels || label in prevLabels)) prev = abs
            else if (next == null && ("next" in rels || label in nextLabels)) next = abs
        }
        return prev to next
    }

    /**
     * 정적 HTML 단계 — 기존 `ComicSiteSourceRegistry`(범용 규칙)로 `<img>` 이미지 목록을 뽑는다.
     *
     * 범용 결과를 그대로 채택하지 않고 **실제 만화 CDN 경로**만 남긴다([isComicContentUrl]).
     * 상세 페이지 HTML에 섞인 UI 아이콘(`/image/icon-*.png`) · 광고 배너(`wwwimageup.*`, `290x125*.gif`)는
     * 호스트도 경로도 CDN·만화 경로에 맞지 않아 버려진다. [config]가 null(설정 실패)이면 아무것도 채택하지 않는다.
     */
    fun staticImages(
        html: String,
        pageUrl: String,
        registry: ComicSiteSourceRegistry,
        config: ConfigJs?
    ): List<String> {
        val extracted = runCatching { registry.extractPages(html, pageUrl) }.getOrNull() ?: return emptyList()
        return extracted.images.map { it.url }
            .filter { !ComicExtractor.SKIP_PATTERNS.containsMatchIn(it) }
            .filter { isComicContentUrl(it, config) }
            .distinct()
    }

    /**
     * [config]의 `dnsSrc`·`dnsSrc2`·`dnsSrc3` 호스트 아래 실제 만화 경로인지 확인한다.
     * 경로는 `/kr/` · `/image_pst-123/` · `/toon_pst-123/` 중 하나로 시작해야 한다.
     */
    fun isComicContentUrl(url: String, config: ConfigJs?): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "http" && parsed.scheme != "https") return false
        val hosts = listOfNotNull(config?.dnsSrc, config?.dnsSrc2, config?.dnsSrc3)
            .mapNotNull { SiteHttp.hostOf(it)?.lowercase() }
            .toSet()
        if (hosts.isEmpty() || parsed.host.lowercase() !in hosts) return false
        val path = parsed.encodedPath
        return path.startsWith("/kr/") || path.startsWith("/image_pst-123/") || path.startsWith("/toon_pst-123/")
    }

    /** 정적 HTML `<img>` 후보에서 절대 주소만 남기고 일반 이미지 확장자·건너뛸 표식을 거른다. */
    fun filterImageUrls(urls: List<String>, pageUrl: String): List<String> {
        val out = LinkedHashSet<String>()
        for (raw in urls) {
            val abs = SiteHttp.absolute(pageUrl, raw) ?: continue
            if (ComicExtractor.SKIP_PATTERNS.containsMatchIn(abs)) continue
            if (imageExtension(abs) == null) continue
            out.add(abs)
        }
        return out.toList()
    }
}

/**
 * 쿡마나 이미지 주소 조립(§1.3 A).
 *
 * `GET {COOK}/api/detail/{id}`의 `data.urls`(쉼표 구분) · `data.folder3` · `data.folder2` · `data.folder`를
 * `{COOK}/js/config.js`의 `dnsSrc2`(·`dnsSrc3`)와 조합한다.
 * - `folder3`가 있으면(현행 쿡마나): `{dnsSrc2}kr{folder3}/{파일명}` — 슬래시 중복은 하나로 정리한다.
 * - `folder2`가 있으면(구 쿡마나 계열): `{dnsSrc2}kr/{folder2첫조각}/{parentId}/{id}/{파일명}`
 * - `folder`가 있으면: `{dnsSrc}/image_pst-123/{folder}/{parentId}/{url}`
 * - 아니면: `{dnsSrc}/toon_pst-123/{url}`
 */
object CookManaUrlBuilder {

    fun build(
        urlsRaw: String,
        folder3: String,
        folder2: String,
        folder: String,
        parentId: String,
        episodeId: String,
        config: ConfigJs
    ): List<DigImage> {
        val entries = FamilyHtml.splitList(urlsRaw)
        if (entries.isEmpty()) return emptyList()
        val images = ArrayList<DigImage>(entries.size)
        val seen = LinkedHashSet<String>()
        for (entry in entries) {
            val fileName = FamilyHtml.fileNameOf(entry)
            if (fileName.isEmpty()) continue
            val primary: String
            var fallback: String? = null
            if (folder3.isNotBlank()) {
                val base = config.dnsSrc2 ?: throw SiteParserFailure(
                    ErrorClassifier.parseOrEmpty(url = config.origin, causeCode = "CONFIG_MISSING")
                )
                val cleaned = folder3.trim().split('/').filter { it.isNotEmpty() }.joinToString("/")
                primary = "$base/kr/$cleaned/$fileName"
                fallback = config.cdnFallbackFor(primary)
            } else if (folder2.isNotBlank()) {
                val base = config.dnsSrc2 ?: throw SiteParserFailure(
                    ErrorClassifier.parseOrEmpty(url = config.origin, causeCode = "CONFIG_MISSING")
                )
                val first = folder2.substringBefore('/')
                primary = "$base/kr/$first/$parentId/$episodeId/$fileName"
                fallback = config.cdnFallbackFor(primary)
            } else if (folder.isNotBlank()) {
                val base = config.dnsSrc ?: throw SiteParserFailure(
                    ErrorClassifier.parseOrEmpty(url = config.origin, causeCode = "CONFIG_MISSING")
                )
                primary = "$base/image_pst-123/$folder/$parentId/$entry"
            } else {
                val base = config.dnsSrc ?: throw SiteParserFailure(
                    ErrorClassifier.parseOrEmpty(url = config.origin, causeCode = "CONFIG_MISSING")
                )
                primary = "$base/toon_pst-123/$entry"
            }
            if (!seen.add(primary)) continue
            if (images.size >= MAX_IMAGES) break
            images.add(
                DigImage(
                    index = images.size,
                    url = primary,
                    cdnHost = SiteHttp.hostOf(primary),
                    referer = null,
                    fallbackUrl = fallback,
                    fallbackCdnHost = fallback?.let { SiteHttp.hostOf(it) }
                )
            )
        }
        return images
    }

    const val MAX_IMAGES = 500
}

/**
 * kmana 이미지 주소 조립 — `detail.js`의 `dealSrc(url, folder, folder2)`를 그대로 옮긴 것(§1.3 B).
 *
 * ```js
 * dealSrc: function (url, folder, folder2) {
 *   let ret = "";
 *   if (folder) ret = `${dnsSrc}/image_pst-123/${folder}/${parentId}/${url}`;
 *   else        ret = `${dnsSrc}/toon_pst-123/${url}`;
 *   if (folder2 != "") { ... ret = `${dnsSrc2}/kr/${folder2}/${parentId}/${id}/${url}`; }
 *   return ret;
 * }
 * ```
 * `folder2` 경로는 `dnsSrc2` CDN을 쓰고, 오류 시 `dnsSrc3`로 같은 파일 이름을 폴백한다(`fallbackUrl`).
 */
object KmanaUrlBuilder {

    fun build(
        urlsRaw: String,
        folder: String,
        folder2: String,
        parentId: String,
        id: String,
        config: ConfigJs
    ): List<DigImage> {
        val entries = FamilyHtml.splitList(urlsRaw)
        if (entries.isEmpty()) return emptyList()
        val images = ArrayList<DigImage>(entries.size)
        val seen = LinkedHashSet<String>()
        for (entry in entries) {
            val fileName = FamilyHtml.fileNameOf(entry)
            if (fileName.isEmpty()) continue
            val primary: String
            var fallback: String? = null
            if (folder2.isNotBlank()) {
                val base = config.dnsSrc2 ?: throw SiteParserFailure(
                    ErrorClassifier.parseOrEmpty(url = config.origin, causeCode = "CONFIG_MISSING")
                )
                val first = folder2.substringBefore('/')
                primary = "$base/kr/$first/$parentId/$id/$fileName"
                fallback = config.cdnFallbackFor(primary)
            } else if (folder.isNotBlank()) {
                val base = config.dnsSrc ?: throw SiteParserFailure(
                    ErrorClassifier.parseOrEmpty(url = config.origin, causeCode = "CONFIG_MISSING")
                )
                primary = "$base/image_pst-123/$folder/$parentId/$entry"
            } else {
                val base = config.dnsSrc ?: throw SiteParserFailure(
                    ErrorClassifier.parseOrEmpty(url = config.origin, causeCode = "CONFIG_MISSING")
                )
                primary = "$base/toon_pst-123/$entry"
            }
            if (!seen.add(primary)) continue
            if (images.size >= CookManaUrlBuilder.MAX_IMAGES) break
            images.add(
                DigImage(
                    index = images.size,
                    url = primary,
                    cdnHost = SiteHttp.hostOf(primary),
                    referer = null,
                    fallbackUrl = fallback,
                    fallbackCdnHost = fallback?.let { SiteHttp.hostOf(it) }
                )
            )
        }
        return images
    }
}
