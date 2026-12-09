package com.kkabi.comicviewer.core

/**
 * 저장된 화를 작품 하나로 묶은 폴더. "저장됨" 탭이 이 단위로 접고 펼친다.
 *
 * @param key 작품을 구분하는 값([SeriesInfo.keyFromUrl] 또는 페이지에서 찾은 작품 주소)
 * @param title 화면에 보여 줄 작품명
 * @param chapters 폴더 안의 화(읽는 순서대로). 회차 번호가 다 있으면 번호 순, 아니면 저장한 순서.
 * @param latestSavedAtMillis 폴더에서 가장 최근에 저장한 시각(폴더 정렬에 쓴다)
 * @param totalBytes 폴더 안 화들의 용량 합계
 */
data class SeriesFolder(
    val key: String,
    val title: String,
    val chapters: List<DownloadedChapterSummary>,
    val latestSavedAtMillis: Long,
    val totalBytes: Long
) {
    /** 폴더에 든 화 수. */
    val chapterCount: Int get() = chapters.size
}

/**
 * 저장된 화 목록을 작품별 폴더로 묶는다(안드로이드 API를 쓰지 않는 순수 계산).
 *
 * 작품 정보가 있는 화는 그 값을 그대로 쓰고, 예전에 저장해 작품 정보가 없는 화는
 * [SeriesInfo]가 제목·주소로 짐작해 같은 작품끼리 묶는다(저장본을 다시 받지 않아도 된다).
 *
 * ```kotlin
 * val folders = SeriesFolders.group(store.downloadedList.value)
 * folders[0].title          // "원피스"
 * folders[0].chapterCount   // 5
 * folders[0].totalBytes     // 12MB
 * ```
 */
object SeriesFolders {

    /** [items]를 작품별로 묶어 최근에 저장한 폴더부터 돌려준다. */
    fun group(items: List<DownloadedChapterSummary>): List<SeriesFolder> {
        if (items.isEmpty()) return emptyList()

        val buckets = LinkedHashMap<String, MutableList<DownloadedChapterSummary>>()
        for (item in items) {
            val series = seriesOf(item)
            buckets.getOrPut(series.key) { ArrayList() }.add(item)
        }

        return buckets.map { (key, chapters) ->
            val sorted = sortChapters(chapters)
            val newestFirst = sorted.sortedByDescending { it.savedAtMillis }
            SeriesFolder(
                key = key,
                title = folderTitle(key, newestFirst),
                chapters = sorted,
                latestSavedAtMillis = chapters.maxOf { it.savedAtMillis },
                totalBytes = chapters.sumOf { it.totalBytes }
            )
        }.sortedWith(
            compareByDescending<SeriesFolder> { it.latestSavedAtMillis }.thenBy { it.title }
        )
    }

    /** 화 하나의 작품 정보. 저장된 값이 없으면(예전 저장본) 제목·주소로 짐작한다. */
    fun seriesOf(item: DownloadedChapterSummary): SeriesRef =
        SeriesInfo.resolve(item.title, item.url, item.seriesTitle, item.seriesKey)

    /**
     * 폴더 안 화의 순서. 회차 번호를 모두 알면 번호 순(1화 → 2화), 하나라도 모르면 저장한 순서다.
     * 같은 번호가 있으면 제목 → 주소 순으로 안정적으로 세운다.
     */
    private fun sortChapters(chapters: List<DownloadedChapterSummary>): List<DownloadedChapterSummary> {
        val numbers = chapters.map { SeriesInfo.chapterNumber(it.title) }
        return if (numbers.all { it != null }) {
            chapters.sortedWith(
                compareBy<DownloadedChapterSummary> { SeriesInfo.chapterNumber(it.title) ?: 0 }
                    .thenBy { it.title }
                    .thenBy { it.url }
            )
        } else {
            chapters.sortedWith(compareBy({ it.savedAtMillis }, { it.title }, { it.url }))
        }
    }

    /** 폴더 이름은 가장 최근에 저장한 화의 작품명을 쓴다(이름이 바뀌었으면 최신 이름을 따른다). */
    private fun folderTitle(key: String, newestFirst: List<DownloadedChapterSummary>): String {
        val name = newestFirst.asSequence()
            .map { seriesOf(it).title }
            .firstOrNull { it.isNotBlank() }
        return name?.take(80) ?: key
    }
}
