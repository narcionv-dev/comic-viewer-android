package com.kkabi.comicviewer.core.library

import java.text.Collator
import java.text.Normalizer
import java.util.Locale

/**
 * 보관함 검색·필터·정렬 엔진(P2-2). 순수 Kotlin이라 안드로이드 API를 타지 않고 단위 테스트에서 그대로 돈다.
 *
 * [apply] 하나로 검색어([LibraryFilterState.query]) → 읽음 필터([LibraryFilterState.readFilter]) →
 * 다운로드 완료([LibraryFilterState.downloadedOnly]) → 즐겨찾기([LibraryFilterState.favoritesOnly]) →
 * 정렬([LibraryFilterState.sort]) 순으로 거른 목록을 돌려준다. 원본 목록은 바꾸지 않는다.
 *
 * - **검색**: 제목·작가에서 대소문자 구분 없이 부분 일치. 앞뒤 공백·연속 공백은 무시하고(유니코드 NFC 정규화),
 *   여러 단어면 모든 단어가 제목이나 작가 중 어딘가에 있어야 한다(AND). 예: `"원피스 오다"` → 제목에 `원피스`,
 *   작가에 `오다`.
 * - **정렬 TITLE_ASC**: 한글 가나다·영문 알파벳(`Collator`, 한국어 로케일)에 숫자 자연 순(`제목 2` < `제목 10`)을
 *   섞은 비교. 같으면 주소 순.
 * - **정렬 RECENT_READ**: `lastReadAtMillis` 내림차순. 같으면 제목 순(TITLE_ASC와 같은 비교), 그 다음 주소 순.
 *
 * 1,000개 항목도 300ms 안에 처리하도록, 정렬에 쓰는 정규화 제목과 비교기는 호출마다 한 번만 만든다.
 */
object LibraryQueryEngine {

    /**
     * [items]에 [state]의 검색어·필터·정렬을 차례로 적용한 새 목록을 돌려준다.
     * 원본 [items]는 그대로 둔다.
     */
    fun apply(
        items: List<LibraryItem>,
        state: LibraryFilterState = LibraryFilterState.DEFAULT
    ): List<LibraryItem> {
        if (items.isEmpty()) return emptyList()
        val filtered = filterList(items, state)
        if (filtered.size <= 1) return filtered
        return sortList(filtered, state.sort)
    }

    /** 검색어·필터만 적용한 목록(정렬은 하지 않는다). 원본 [items]는 그대로 둔다. */
    fun filter(
        items: List<LibraryItem>,
        state: LibraryFilterState = LibraryFilterState.DEFAULT
    ): List<LibraryItem> {
        if (items.isEmpty()) return emptyList()
        return filterList(items, state)
    }

    /** [items]를 [sort] 방식으로 정렬한 새 목록. 원본 [items]는 그대로 둔다. */
    fun sort(
        items: List<LibraryItem>,
        sort: LibrarySort = LibrarySort.RECENT_READ
    ): List<LibraryItem> {
        if (items.size <= 1) return items.toList()
        return sortList(items, sort)
    }

    /** [item] 하나가 [state]의 검색어·필터를 통과하는지(정렬은 보지 않는다). */
    fun matches(
        item: LibraryItem,
        state: LibraryFilterState = LibraryFilterState.DEFAULT
    ): Boolean {
        if (!state.readFilter.matches(item)) return false
        if (state.downloadedOnly && !item.isDownloaded) return false
        if (state.favoritesOnly && !item.isFavorite) return false
        val tokens = tokenize(state.query)
        if (tokens.isNotEmpty() && !matchesTokens(item, tokens)) return false
        return true
    }

    /**
     * 검색 비교용으로 글자를 정리한다: 유니코드 NFC, 앞뒤 공백 제거, 연속 공백 하나로, 소문자.
     * 검색어와 제목·작가 모두 이 정리를 거친 뒤 비교한다.
     */
    internal fun normalizeText(text: String): String {
        if (text.isEmpty()) return ""
        val nfc = Normalizer.normalize(text, Normalizer.Form.NFC)
        val out = StringBuilder(nfc.length)
        var pendingSpace = false
        for (c in nfc) {
            if (c.isWhitespace()) {
                if (out.isNotEmpty()) pendingSpace = true
            } else {
                if (pendingSpace) {
                    out.append(' ')
                    pendingSpace = false
                }
                out.append(c.lowercaseChar())
            }
        }
        return out.toString()
    }

    private fun tokenize(query: String): List<String> {
        val normalized = normalizeText(query)
        if (normalized.isEmpty()) return emptyList()
        return normalized.split(' ')
    }

    private fun matchesTokens(item: LibraryItem, tokens: List<String>): Boolean {
        val title = normalizeText(item.title)
        val author = normalizeText(item.author)
        for (token in tokens) {
            if (!title.contains(token) && !author.contains(token)) return false
        }
        return true
    }

    private fun filterList(items: List<LibraryItem>, state: LibraryFilterState): List<LibraryItem> {
        val tokens = tokenize(state.query)
        val out = ArrayList<LibraryItem>(items.size)
        for (item in items) {
            if (!state.readFilter.matches(item)) continue
            if (state.downloadedOnly && !item.isDownloaded) continue
            if (state.favoritesOnly && !item.isFavorite) continue
            if (tokens.isNotEmpty() && !matchesTokens(item, tokens)) continue
            out.add(item)
        }
        return out
    }

    /** 정렬에 쓰는 미리 정리한 키. 비교할 때마다 문자열을 다시 정리하지 않도록 한 번만 만든다. */
    private class SortEntry(
        val item: LibraryItem,
        val title: String,
        val url: String,
        val lastReadAt: Long
    )

    private fun sortList(items: List<LibraryItem>, sort: LibrarySort): List<LibraryItem> {
        val collator = newKoreanCollator()
        val entries = ArrayList<SortEntry>(items.size)
        for (item in items) {
            entries.add(
                SortEntry(
                    item = item,
                    title = normalizeText(item.displayTitle),
                    url = item.url,
                    lastReadAt = item.lastReadAtMillis
                )
            )
        }
        val comparator = when (sort) {
            LibrarySort.RECENT_READ -> Comparator<SortEntry> { a, b ->
                val byRead = b.lastReadAt.compareTo(a.lastReadAt)
                if (byRead != 0) byRead else compareTitleThenUrl(a, b, collator)
            }
            LibrarySort.TITLE_ASC -> Comparator<SortEntry> { a, b -> compareTitleThenUrl(a, b, collator) }
        }
        entries.sortWith(comparator)
        return entries.map { it.item }
    }

    private fun compareTitleThenUrl(a: SortEntry, b: SortEntry, collator: Collator): Int {
        val byTitle = compareNatural(a.title, b.title, collator)
        if (byTitle != 0) return byTitle
        return a.url.compareTo(b.url)
    }

    /** 한국어 로케일 비교기. 숫자·문자의 차이는 [compareNatural]이 먼저 가른다. */
    private fun newKoreanCollator(): Collator = Collator.getInstance(Locale.KOREAN).apply {
        strength = Collator.SECONDARY
        decomposition = Collator.CANONICAL_DECOMPOSITION
    }

    /**
     * 이미 [normalizeText]로 정리된 두 제목을 자연 순으로 비교한다.
     * 숫자 덩어리는 값으로(`2` < `10`), 나머지 덩어리는 한국어 로케일 [collator]로 비교한다.
     */
    private fun compareNatural(a: String, b: String, collator: Collator): Int {
        var i = 0
        var j = 0
        val na = a.length
        val nb = b.length
        while (i < na && j < nb) {
            val digitA = a[i].isDigit()
            val digitB = b[j].isDigit()
            if (digitA && digitB) {
                var ie = i
                while (ie < na && a[ie].isDigit()) ie++
                var je = j
                while (je < nb && b[je].isDigit()) je++
                val cmp = compareDigits(a, i, ie, b, j, je)
                if (cmp != 0) return cmp
                i = ie
                j = je
            } else {
                var ie = i
                if (digitA) {
                    while (ie < na && a[ie].isDigit()) ie++
                } else {
                    while (ie < na && !a[ie].isDigit()) ie++
                }
                var je = j
                if (digitB) {
                    while (je < nb && b[je].isDigit()) je++
                } else {
                    while (je < nb && !b[je].isDigit()) je++
                }
                val cmp = collator.compare(a.substring(i, ie), b.substring(j, je))
                if (cmp != 0) return cmp
                i = ie
                j = je
            }
        }
        return when {
            i < na -> 1
            j < nb -> -1
            else -> 0
        }
    }

    /** 숫자 덩어리(앞의 0은 값에 영향 없음)를 값으로 비교한다. 값이 같으면 앞의 0이 적은 쪽이 앞. */
    private fun compareDigits(a: String, aStart: Int, aEnd: Int, b: String, bStart: Int, bEnd: Int): Int {
        var asStart = aStart
        while (asStart < aEnd - 1 && a[asStart] == '0') asStart++
        var bsStart = bStart
        while (bsStart < bEnd - 1 && b[bsStart] == '0') bsStart++
        val aLen = aEnd - asStart
        val bLen = bEnd - bsStart
        if (aLen != bLen) return if (aLen < bLen) -1 else 1
        for (k in 0 until aLen) {
            val diff = a[asStart + k].compareTo(b[bsStart + k])
            if (diff != 0) return if (diff < 0) -1 else 1
        }
        return (aEnd - aStart).compareTo(bEnd - bStart)
    }
}
