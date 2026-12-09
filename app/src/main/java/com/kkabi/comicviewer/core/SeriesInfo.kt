package com.kkabi.comicviewer.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 한 화가 속한 작품(시리즈). [key]로 같은 작품을 묶고, [title]은 화면에 보여 줄 이름이다.
 */
data class SeriesRef(val key: String, val title: String)

/**
 * 화 제목과 주소로 작품(시리즈)을 짐작한다.
 *
 * 만화 사이트는 화 제목을 "원피스 12화", "원피스 - 12화", "[독점] 원피스 12화"처럼 주거나
 * 그냥 "12화"만 주기도 한다. 작품명을 페이지에서 직접 찾지 못했을 때(또는 예전 저장본처럼
 * 작품 정보가 없는 파일을 읽을 때) 이 규칙으로 묶으면 "저장됨" 탭이 작품별 폴더로 깔끔하게 나뉜다.
 *
 * 만화 사이트마다 주소 모양이 달라서 [keyFromUrl]은 "끝에 붙은 회차 번호만 떼어 낸 주소"를 쓴다.
 * - `https://site.com/comic/12`      → `site.com/comic`
 * - `https://site.com/detail/1234/567` → `site.com/detail/1234` (작품 번호까지 남긴다)
 * - `https://site.com/series-a/1`    → `site.com/series-a`
 *
 * 안드로이드 API를 쓰지 않는 순수 계산이라 단위 테스트로 규칙을 고정해 두었다([SeriesInfoTest]).
 */
object SeriesInfo {

    /**
     * 화 제목에서 작품명을 뽑는다. 끝에 붙은 회차 표시("12화", "- 3회", "Ep.4", "#5")를 떼어 내고,
     * 남는 것이 없으면 null(작품명을 알 수 없음)이다.
     */
    fun titleFromChapterTitle(title: String): String? {
        var text = title.trim()
        if (text.isEmpty()) return null
        // "원피스 12화 완결"처럼 끝에 상태 말이 붙는 경우를 먼저 뗀다.
        repeat(2) {
            val state = TRAILING_STATE.find(text) ?: return@repeat
            if (state.range.first == 0) {
                text = ""
                return@repeat
            }
            text = text.substring(0, state.range.first).trim()
        }
        // 회차 표시가 두 번 붙는 사이트도 있어 두 번까지 떼어 본다("원피스 12화 - 13화" 같은 변형).
        repeat(2) {
            val match = markerMatch(text) ?: return@repeat
            if (match.range.first == 0 && match.range.last == text.lastIndex) {
                // 제목 전체가 회차 표시("12화")뿐이면 작품명이 없다.
                text = ""
                return@repeat
            }
            text = text.substring(0, match.range.first)
            text = text.trim().trimEnd('-', '–', '—', '_', '|', ':', '·', ',', '/').trim()
        }
        text = stripLeadingTags(text).trim()
        return text.ifBlank { null }?.take(80)
    }

    /**
     * 제목 앞의 짧은 괄호 태그("[독점]", "[성인]", "[무료]")를 뗀다.
     * 작품명 자체가 대괄호로 시작하는 경우도 있어 두 글자 이상이고 여섯 자 이하인 것만 뗀다.
     */
    private fun stripLeadingTags(text: String): String {
        var out = text
        repeat(2) {
            val match = LEADING_TAG.find(out) ?: return@repeat
            val rest = out.substring(match.range.last + 1)
            if (rest.isBlank()) return@repeat
            out = rest.trim()
        }
        return out
    }

    /** 화 제목에 붙은 회차 번호. 없으면 null. 폴더 안에서 회차를 순서대로 늘어놓는 데 쓴다. */
    fun chapterNumber(title: String): Int? {
        val match = markerMatch(title.trim()) ?: return null
        return match.groupValues.getOrNull(1)?.toIntOrNull()
    }

    /** 회차 표시를 찾는다. 구분자가 있는 쪽을 먼저 보고, 없으면 "원피스12화"처럼 붙은 경우를 본다. */
    private fun markerMatch(text: String): MatchResult? {
        if (text.isEmpty()) return null
        return TRAILING_MARKER.find(text) ?: TRAILING_UNIT_ONLY.find(text)
    }

    /** 주소에서 작품을 구분하는 키를 만든다. 끝에 붙은 회차 번호 조각만 떼어 낸다. */
    fun keyFromUrl(url: String): String {
        val raw = url.trim()
        if (raw.isEmpty()) return ""
        val parsed = raw.toHttpUrlOrNull() ?: return raw.substringBefore('?').substringBefore('#').lowercase()
        val host = parsed.host.lowercase().removePrefix("www.")
        val segments = parsed.pathSegments.filter { it.isNotEmpty() }.map { it.lowercase() }
        val kept = segments.toMutableList()
        // 끝에서부터 회차 번호 같은 조각을 지운다. 작품 번호는 남기고, 전부 지워지지도 않게 한다.
        while (kept.size > 1 && isEpisodeSegment(kept.last())) {
            // /detail/1234, /list/77 처럼 작품 주소 자체인 경우는 그 번호가 작품 번호다.
            if (kept.size == 2 && kept.first().substringBefore('.').lowercase() in SERIES_HEADS) break
            kept.removeAt(kept.size - 1)
        }
        return buildString {
            append(host)
            for (segment in kept) {
                append('/')
                append(segment)
            }
        }
    }

    /** 주소에서 보여 줄 이름을 짐작한다(제목에도 작품명이 없을 때의 마지막 수단). */
    fun titleFromUrl(url: String): String? {
        val key = keyFromUrl(url)
        if (key.isEmpty()) return null
        val slug = key.substringAfterLast('/')
        if (slug.isNotEmpty() && slug != key) {
            val human = slug.replace('-', ' ').replace('_', ' ').trim()
            if (human.isNotEmpty() && human.any { it.isLetter() }) return human.take(80)
        }
        val host = key.substringBefore('/')
        return host.ifBlank { null }
    }

    /**
     * 화 하나의 작품 정보를 정한다.
     *
     * 페이지에서 찾은 값([seriesTitle], [seriesKey])이 있으면 그대로 쓰고,
     * 없으면 제목 → 주소 순서로 짐작한다. 둘 다 비어도 [key]는 빈 문자열이 되지 않게 주소에서 채운다.
     */
    fun resolve(
        title: String,
        url: String,
        seriesTitle: String? = null,
        seriesKey: String? = null
    ): SeriesRef {
        val key = seriesKey?.trim()?.takeIf { it.isNotEmpty() } ?: keyFromUrl(url)
        val name = seriesTitle?.trim()?.takeIf { it.isNotEmpty() }
            ?: titleFromChapterTitle(title)
            ?: titleFromUrl(url)
            ?: key
        val finalKey = key.ifEmpty { UNKNOWN_SERIES }
        return SeriesRef(key = finalKey, title = name.ifBlank { finalKey }.take(80))
    }

    /** 끝에 붙은 회차 번호 조각인지(`12`, `ep12`, `chapter-3`, `12화`). */
    private fun isEpisodeSegment(segment: String): Boolean = EPISODE_SEGMENT.matches(segment)

    /** 주소도 제목도 비었을 때 묶을 이름(그런 화는 거의 없다). */
    const val UNKNOWN_SERIES = "기타"

    private val EPISODE_SEGMENT = Regex(
        """(?i)(?:(?:ep|episode|chapter|ch|no|vol)\.?\s*[-_]?\s*)?\d{1,6}\s*(?:화|회|편|장|話|话)?"""
    )

    /**
     * 제목 끝의 회차 표시. 앞에 구분자(공백·붙임표·괄호)가 있어야 한다.
     * 그냥 `1984` 같은 숫자 제목이 통째로 사라지지 않게 하기 위해서다(붙어 있는 "원피스12화"는 [TRAILING_UNIT_ONLY]가 본다).
     *
     * 1번 그룹이 회차 번호다.
     */
    private val TRAILING_MARKER = Regex(
        """(?i)[\s\-–—_|:·/\[\]]+(?:제\s*)?(?:(?:episode|chapter|ep|ch|vol|no)\.?[\s\-]*)?#?\s*(\d{1,4})\s*(?:화|회|편|장|話|话|episode|chapter|ep\.?|#)?\s*[\]\)]?\s*$"""
    )

    /** 구분자 없이 회차 표시가 제목에 붙은 경우("원피스12화"). 회차 단위가 있을 때만 본다. */
    private val TRAILING_UNIT_ONLY = Regex(
        """(?i)(?:제\s*)?#?\s*(\d{1,4})\s*(?:화|회|편|장|話|话|episode|chapter|ep\.?)\s*$"""
    )

    /** 제목 앞의 짧은 괄호 태그(`[독점]`, `[성인]`). */
    private val LEADING_TAG = Regex("""^\s*[\[\(【]([^\]\)】]{1,6})[\]\)】]\s*""")

    /** 제목 끝에 붙는 상태 말("완결", "최신화"). */
    private val TRAILING_STATE = Regex("""(?i)\s*(?:완결|최신화|최신|예고|미리보기)\s*$""")

    /** 작품 주소의 첫 조각(`/detail/1234`, `/list/77`). 이 경우 끝의 번호는 회차가 아니라 작품 번호다. */
    private val SERIES_HEADS = setOf("detail", "list", "series", "book", "books", "title", "toon", "webtoon", "category")
}
