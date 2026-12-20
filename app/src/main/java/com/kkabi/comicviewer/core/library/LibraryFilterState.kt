package com.kkabi.comicviewer.core.library

import com.kkabi.comicviewer.core.NovelJson

/**
 * 읽음 상태 필터.
 *
 * - [ALL] 전체
 * - [UNREAD] 안 읽음 — 아직 시작하지 않은 작품([LibraryItem.isStarted]가 false)
 * - [READ] 읽음 — 한 번이라도 읽은 작품(읽는 중 포함, [LibraryItem.isStarted]가 true)
 * - [IN_PROGRESS] 읽는 중 — 시작했지만 완독하지 않음([LibraryItem.isInProgress])
 * - [FINISHED] 완독 — 완독 표시가 있거나 전체를 다 읽음([LibraryItem.isFinished])
 *
 * [READ]와 [UNREAD]는 서로 겹치지 않고 모든 항목을 나눈다. [IN_PROGRESS]·[FINISHED]는 그 안을 더 좁혀 본다.
 */
enum class LibraryReadFilter {
    ALL,
    UNREAD,
    READ,
    IN_PROGRESS,
    FINISHED;

    /** 이 필터가 [item]을 보여 줄 항목으로 고르는지. */
    fun matches(item: LibraryItem): Boolean = when (this) {
        ALL -> true
        UNREAD -> !item.isStarted
        READ -> item.isStarted
        IN_PROGRESS -> item.isInProgress
        FINISHED -> item.isFinished
    }
}

/** 보관함 정렬 방식. */
enum class LibrarySort {
    /** 최근 읽은 순 — [LibraryItem.lastReadAtMillis] 내림차순, 같으면 제목 순. */
    RECENT_READ,

    /** 제목 순 — 한글 가나다·영문 알파벳·숫자 자연 순(2 < 10). */
    TITLE_ASC
}

/**
 * 보관함 검색·필터·정렬 상태. 화면(까바 `ui/`)이 하나만 들고 [LibraryQueryEngine.apply]에 그대로 넘긴다.
 *
 * - [query]: 제목·작가에서 찾을 말. 앞뒤 공백은 무시하고 대소문자 구분 없이 부분 일치한다.
 *   여러 단어면 모든 단어가 제목이나 작가에 있어야 한다(AND).
 * - [readFilter]: 읽음 상태 필터
 * - [downloadedOnly]: 오프라인 저장본이 있는 항목만
 * - [favoritesOnly]: 즐겨찾기 항목만
 * - [sort]: 정렬 방식
 *
 * [toJson]·[fromJson]으로 `SharedPreferences`·DataStore 문자열에 그대로 저장·복원할 수 있다(순수 Kotlin, `org.json` 미사용).
 */
data class LibraryFilterState(
    val query: String = "",
    val readFilter: LibraryReadFilter = LibraryReadFilter.ALL,
    val downloadedOnly: Boolean = false,
    val favoritesOnly: Boolean = false,
    val sort: LibrarySort = LibrarySort.RECENT_READ
) {
    /** 검색어까지 기본값인지(필터·정렬 모두 기본값). */
    val isDefault: Boolean
        get() = query.isBlank() &&
            readFilter == LibraryReadFilter.ALL &&
            !downloadedOnly &&
            !favoritesOnly &&
            sort == LibrarySort.RECENT_READ

    /** 저장용 JSON 문자열 하나로 만든다. 형식이 단순해 앱 버전이 달라도 안전하게 읽는다. */
    fun toJson(): String = buildString {
        append('{')
        append("\"v\":").append(SCHEMA_VERSION).append(',')
        append("\"query\":").append(NovelJson.quote(query)).append(',')
        append("\"readFilter\":").append(NovelJson.quote(readFilter.name)).append(',')
        append("\"downloadedOnly\":").append(downloadedOnly).append(',')
        append("\"favoritesOnly\":").append(favoritesOnly).append(',')
        append("\"sort\":").append(NovelJson.quote(sort.name))
        append('}')
    }

    companion object {
        /** 기본 상태 — 검색어 없음, 전체, 다운로드·즐겨찾기 필터 꺼짐, 최근 읽은 순. */
        val DEFAULT = LibraryFilterState()

        internal const val SCHEMA_VERSION = 1
        internal const val MAX_QUERY_LENGTH = 200

        /**
         * [toJson]으로 저장한 문자열을 되돌린다.
         *
         * 비었거나 깨진 문자열, 모르는 값은 안전한 기본값으로 떨어진다(예외를 던지지 않는다).
         * 예를 들어 모르는 [LibraryReadFilter] 이름은 [LibraryReadFilter.ALL]로, 모르는 정렬은 [LibrarySort.RECENT_READ]로 복원한다.
         */
        fun fromJson(raw: String?): LibraryFilterState {
            if (raw.isNullOrBlank()) return DEFAULT
            val map = runCatching { NovelJson.parse(raw) as? Map<*, *> }.getOrNull() ?: return DEFAULT
            val query = (map["query"] as? String).orEmpty().take(MAX_QUERY_LENGTH)
            val readFilter = enumOrNull<LibraryReadFilter>(map["readFilter"] as? String) ?: LibraryReadFilter.ALL
            val sort = enumOrNull<LibrarySort>(map["sort"] as? String) ?: LibrarySort.RECENT_READ
            return LibraryFilterState(
                query = query,
                readFilter = readFilter,
                downloadedOnly = map["downloadedOnly"] as? Boolean ?: false,
                favoritesOnly = map["favoritesOnly"] as? Boolean ?: false,
                sort = sort
            )
        }

        private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? {
            if (name.isNullOrBlank()) return null
            return enumValues<T>().firstOrNull { it.name == name }
        }
    }
}
