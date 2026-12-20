package com.kkabi.comicviewer.core.library

import com.kkabi.comicviewer.core.DownloadedChapterSummary
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.ReaderPositionStore
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 앱이 실제로 저장하는 자료(보관함·즐겨찾기·오프라인 저장본·최근 기록)를
 * [LibraryItem] 하나의 모양으로 옮기고, 주소가 같은 항목을 합치는 도우미.
 *
 * 저장소(DataStore·파일)를 직접 읽지 않는 순수 함수라, 화면(`ui/`)이 이미 구독 중인
 * `vm.library`·`vm.favorites`·`downloads`·최근 기록을 그대로 넘겨 `LibraryQueryEngine.apply`로 이어 가면 된다.
 *
 * 합치기 규칙([merge]):
 * - 주소([LibraryItem.url])가 같으면 한 항목으로 합친다. 다른 주소는 그대로 둔다. 빈 주소는 빠진다.
 * - [LibraryItem.isFavorite]·[LibraryItem.isDownloaded]·[LibraryItem.finished]는 하나라도 true면 true.
 * - [LibraryItem.readCount]·[LibraryItem.totalCount]·[LibraryItem.lastReadAtMillis]는 더 큰 값(최근·많이 읽은 쪽).
 * - [LibraryItem.addedAtMillis]는 0이 아닌 값 중 가장 이른 시각(처음 담긴 시각).
 * - 제목·작가·태그·출처는 비어 있는 쪽을 다른 쪽으로 채운다.
 */
object LibraryItemMapper {

    /** 보관함 항목(`FavoritesStore.LibraryEntry`) 하나를 [LibraryItem]으로 옮긴다. */
    fun fromLibraryEntry(
        entry: FavoritesStore.LibraryEntry,
        isFavorite: Boolean = false,
        isDownloaded: Boolean = false,
        author: String = "",
        readCount: Int = 0,
        totalCount: Int = 0,
        tags: List<String> = emptyList(),
        source: String = hostOf(entry.url)
    ): LibraryItem = LibraryItem(
        url = entry.url,
        title = entry.title.trim().ifBlank { entry.url },
        author = author.trim(),
        isFavorite = isFavorite,
        isDownloaded = isDownloaded,
        readCount = readCount.coerceAtLeast(0),
        totalCount = totalCount.coerceAtLeast(0),
        lastReadAtMillis = entry.lastReadAt.coerceAtLeast(0L),
        addedAtMillis = entry.addedAt.coerceAtLeast(0L),
        tags = tags,
        source = source,
        finished = entry.finished
    )

    /** 즐겨찾기(`FavoritesStore.Favorite`) 하나를 [LibraryItem]으로 옮긴다([LibraryItem.isFavorite]는 true). */
    fun fromFavorite(
        favorite: FavoritesStore.Favorite,
        isDownloaded: Boolean = false,
        lastReadAtMillis: Long = 0L,
        author: String = "",
        readCount: Int = 0,
        totalCount: Int = 0,
        tags: List<String> = emptyList(),
        source: String = hostOf(favorite.url)
    ): LibraryItem = LibraryItem(
        url = favorite.url,
        title = favorite.title.trim().ifBlank { favorite.url },
        author = author.trim(),
        isFavorite = true,
        isDownloaded = isDownloaded,
        readCount = readCount.coerceAtLeast(0),
        totalCount = totalCount.coerceAtLeast(0),
        lastReadAtMillis = lastReadAtMillis.coerceAtLeast(0L),
        addedAtMillis = favorite.addedAt.coerceAtLeast(0L),
        tags = tags,
        source = source,
        finished = false
    )

    /**
     * 최근 기록(`ReaderPositionStore.RecentChapter`) 하나를 [LibraryItem]으로 옮긴다.
     * [LibraryItem.readCount]는 `index`(0부터 맨 위에 보이는 이미지 번호), [LibraryItem.totalCount]는 `total`,
     * [LibraryItem.lastReadAtMillis]는 `updatedAt`이다.
     */
    fun fromRecent(
        recent: ReaderPositionStore.RecentChapter,
        isFavorite: Boolean = false,
        isDownloaded: Boolean = false,
        author: String = "",
        tags: List<String> = emptyList(),
        source: String = hostOf(recent.url)
    ): LibraryItem = LibraryItem(
        url = recent.url,
        title = recent.title.trim().ifBlank { recent.url },
        author = author.trim(),
        isFavorite = isFavorite,
        isDownloaded = isDownloaded,
        readCount = recent.index.coerceAtLeast(0),
        totalCount = recent.total.coerceAtLeast(0),
        lastReadAtMillis = recent.updatedAt.coerceAtLeast(0L),
        addedAtMillis = recent.updatedAt.coerceAtLeast(0L),
        tags = tags,
        source = source,
        finished = false
    )

    /** 오프라인 저장본(`DownloadedChapterSummary`) 하나를 [LibraryItem]으로 옮긴다([LibraryItem.isDownloaded]는 true). */
    fun fromDownloaded(
        summary: DownloadedChapterSummary,
        isFavorite: Boolean = false,
        lastReadAtMillis: Long = 0L,
        author: String = "",
        readCount: Int = 0,
        totalCount: Int = 0,
        tags: List<String> = emptyList(),
        source: String = hostOf(summary.url)
    ): LibraryItem = LibraryItem(
        url = summary.url,
        title = summary.title.trim().ifBlank { summary.url },
        author = author.trim(),
        isFavorite = isFavorite,
        isDownloaded = true,
        readCount = readCount.coerceAtLeast(0),
        totalCount = totalCount.coerceAtLeast(0),
        lastReadAtMillis = lastReadAtMillis.coerceAtLeast(0L),
        addedAtMillis = summary.savedAtMillis.coerceAtLeast(0L),
        tags = tags,
        source = source,
        finished = false
    )

    /**
     * 저장소 네 곳(보관함·즐겨찾기·오프라인 저장본·최근 기록)을 주소 기준으로 합쳐 [LibraryItem] 목록을 만든다.
     *
     * 보관함에만 있는 항목도, 즐겨찾기에만 있는 항목도, 저장본에만 있는 항목도 모두 포함된다.
     * 정렬은 하지 않으므로 그대로 [LibraryQueryEngine.apply]에 넘기면 된다.
     */
    fun merge(
        library: List<FavoritesStore.LibraryEntry> = emptyList(),
        favorites: List<FavoritesStore.Favorite> = emptyList(),
        downloads: List<DownloadedChapterSummary> = emptyList(),
        recents: List<ReaderPositionStore.RecentChapter> = emptyList()
    ): List<LibraryItem> {
        val merged = LinkedHashMap<String, LibraryItem>()
        fun put(item: LibraryItem) {
            val key = item.url.trim()
            if (key.isEmpty()) return
            val existing = merged[key]
            merged[key] = if (existing == null) item else combine(existing, item)
        }
        for (entry in library) put(fromLibraryEntry(entry))
        for (favorite in favorites) put(fromFavorite(favorite))
        for (summary in downloads) put(fromDownloaded(summary))
        for (recent in recents) put(fromRecent(recent))
        return merged.values.toList()
    }

    /** 주소에서 사이트 호스트만 뽑는다(`https://www.Example.com/a` → `example.com`). 주소가 아니면 빈 문자열. */
    fun hostOf(url: String): String {
        val raw = url.trim()
        if (raw.isEmpty()) return ""
        val parsed = raw.toHttpUrlOrNull()
        val host = parsed?.host ?: raw.substringAfter("://", raw)
            .substringBefore('/')
            .substringBefore('?')
            .substringBefore('#')
            .substringBefore('@')
            .substringBefore(':')
        return host.trim().lowercase().removePrefix("www.")
    }

    private fun combine(a: LibraryItem, b: LibraryItem): LibraryItem = LibraryItem(
        url = a.url,
        title = a.title.ifBlank { b.title },
        author = a.author.ifBlank { b.author },
        isFavorite = a.isFavorite || b.isFavorite,
        isDownloaded = a.isDownloaded || b.isDownloaded,
        readCount = maxOf(a.readCount, b.readCount),
        totalCount = maxOf(a.totalCount, b.totalCount),
        lastReadAtMillis = maxOf(a.lastReadAtMillis, b.lastReadAtMillis),
        addedAtMillis = earliestNonZero(a.addedAtMillis, b.addedAtMillis),
        tags = (a.tags + b.tags).distinct(),
        source = a.source.ifBlank { b.source },
        finished = a.finished || b.finished
    )

    private fun earliestNonZero(a: Long, b: Long): Long = when {
        a <= 0L -> b
        b <= 0L -> a
        else -> minOf(a, b)
    }
}
