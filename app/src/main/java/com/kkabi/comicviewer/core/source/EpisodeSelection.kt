package com.kkabi.comicviewer.core.source

/**
 * 사용자가 고른 회차 범위.
 *
 * 고르지 않은 회차는 다운로드하지 않는다([resolve]가 고른 회차만 돌려준다).
 *
 * - [All] 전체 회차
 * - [Current] 지금 보고 있는 회차(주소가 같은 것)
 * - [Single] 회차 하나(주소·ID·제목 중 하나로 지정)
 * - [Multiple] 여러 회차(지정한 것만, 회차 목록 순서 유지)
 * - [Range] 시작~끝 범위(0부터 세는 회차 목록 인덱스, 양 끝 포함)
 */
sealed interface EpisodeSelection {

    data object All : EpisodeSelection

    data object Current : EpisodeSelection

    data class Single(val target: String) : EpisodeSelection

    data class Multiple(val targets: List<String>) : EpisodeSelection

    data class Range(val fromIndex: Int, val toIndex: Int) : EpisodeSelection

    /**
     * [episodes]에서 이 선택에 해당하는 회차만 고른다.
     *
     * @param currentUrl 지금 보고 있는 회차 주소([Current] 판정).
     * @param currentEpisode 목록에 현재 회차가 없을 때 [Current]가 쓸 회차(선택).
     */
    fun resolve(episodes: List<Episode>, currentUrl: String? = null, currentEpisode: Episode? = null): List<Episode> {
        if (episodes.isEmpty()) {
            return if (this is Current && currentEpisode != null) listOf(currentEpisode) else emptyList()
        }
        return when (this) {
            All -> episodes
            Current -> {
                val match = episodes.firstOrNull { episode ->
                    (currentUrl != null && matches(episode, currentUrl)) ||
                        (currentEpisode != null && (matches(episode, currentEpisode.url) || episode.id == currentEpisode.id))
                }
                when {
                    match != null -> listOf(match)
                    currentEpisode != null -> listOf(currentEpisode)
                    else -> emptyList()
                }
            }

            is Single -> episodes.filter { matches(it, target) }.take(1)
            is Multiple -> {
                val wanted = targets.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                episodes.filter { episode -> wanted.any { matches(episode, it) } }
            }

            is Range -> {
                val start = fromIndex.coerceAtLeast(0)
                val end = toIndex.coerceAtMost(episodes.size - 1)
                if (start > end || start >= episodes.size) emptyList() else episodes.subList(start, end + 1).toList()
            }
        }
    }

    private fun matches(episode: Episode, target: String): Boolean {
        val wanted = target.trim()
        if (wanted.isEmpty()) return false
        if (episode.id.equals(wanted, ignoreCase = true)) return true
        if (episode.title.trim().equals(wanted, ignoreCase = true)) return true
        if (episode.number != null && episode.number.toString() == wanted) return true
        return ComicUrls.sameResource(episode.url, wanted)
    }
}
