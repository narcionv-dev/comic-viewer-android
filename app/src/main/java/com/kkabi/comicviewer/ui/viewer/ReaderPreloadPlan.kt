package com.kkabi.comicviewer.ui.viewer

/**
 * 리더 이미지 프리로드의 우선순위 단계.
 *
 * - [IMMEDIATE]: 지금 화면에 바로 보이는 장(첫 진입이면 첫 3장). 메모리+디스크에 채운다.
 * - [ADJACENT]: 현재 장 기준 앞 1장·뒤 3장. 메모리+디스크에 채운다.
 * - [DISK_ONLY]: 그 너머 뒤쪽 장. **메모리 캐시에는 남기지 않고 디스크 캐시만** 채워
 *   메모리 사용량(비트맵)이 페이지를 넘길수록 무한정 늘지 않게 한다.
 */
enum class ReaderPreloadTier {
    IMMEDIATE,
    ADJACENT,
    DISK_ONLY
}

/** 프리로드할 장 하나(장 번호 0부터 + 우선순위 단계). */
data class ReaderPreloadEntry(
    val index: Int,
    val tier: ReaderPreloadTier
)

/**
 * 현재 장 위치와 전체 장 수로 계산한 리더 프리로드 계획(순수 Kotlin 불변 값).
 *
 * 세 목록([immediate]·[adjacent]·[diskOnly])은 서로 겹치지 않으며, 모두
 * `0 until totalCount` 범위 안이다. 같은 장 번호가 두 번 들어가지 않는다.
 */
data class ReaderPreloadPlan(
    val currentIndex: Int,
    val totalCount: Int,
    val immediate: List<Int>,
    val adjacent: List<Int>,
    val diskOnly: List<Int>
) {
    /** 계획에 포함된 모든 장 번호(우선순위 순). */
    val allIndices: List<Int>
        get() = immediate + adjacent + diskOnly

    val isEmpty: Boolean
        get() = immediate.isEmpty() && adjacent.isEmpty() && diskOnly.isEmpty()

    /** 우선순위 순서(즉시 → 인접 → 원거리 디스크 전용)의 항목 목록. */
    fun entries(): List<ReaderPreloadEntry> =
        immediate.map { ReaderPreloadEntry(it, ReaderPreloadTier.IMMEDIATE) } +
            adjacent.map { ReaderPreloadEntry(it, ReaderPreloadTier.ADJACENT) } +
            diskOnly.map { ReaderPreloadEntry(it, ReaderPreloadTier.DISK_ONLY) }

    /** [index]가 어느 단계에 속하는지. 계획 밖이면 null. */
    fun tierOf(index: Int): ReaderPreloadTier? = when (index) {
        in immediate -> ReaderPreloadTier.IMMEDIATE
        in adjacent -> ReaderPreloadTier.ADJACENT
        in diskOnly -> ReaderPreloadTier.DISK_ONLY
        else -> null
    }

    /** 장 하나의 프리로드 요청 키. 화 주소와 장 번호로 만든다. */
    fun keyOf(chapterUrl: String, index: Int): String = "$chapterUrl#$index"

    /** 이 계획의 모든 요청 키(화가 바뀌면 주소가 달라져 이전 화 키와 겹치지 않는다). */
    fun keys(chapterUrl: String): Set<String> =
        allIndices.mapTo(LinkedHashSet()) { keyOf(chapterUrl, it) }

    companion object {
        /** 계산할 수 없는 경우(장 0개 등)의 빈 계획. */
        val EMPTY = ReaderPreloadPlan(
            currentIndex = 0,
            totalCount = 0,
            immediate = emptyList(),
            adjacent = emptyList(),
            diskOnly = emptyList()
        )
    }
}

/**
 * P2-4 리더 이미지 프리로드 계획을 계산하는 순수 함수 모음.
 *
 * Android·Compose를 참조하지 않는다. 화면([PagedReader]·[WebtoonReader])과
 * 실행기([ReaderImagePreloader])가 같은 계획을 써서, 화면 밖 요청만 골라 취소할 수 있게 한다.
 *
 * 규칙:
 * - 현재 화면 최우선: 첫 진입(첫 장)이면 첫 [FIRST_ENTRY_COUNT]장(`0..2`)을, 아니면 현재 장만.
 * - 인접(메모리+디스크): 현재 장 기준 앞 [ADJACENT_PREV]장(`current - 1`)·뒤 [ADJACENT_NEXT]장
 *   (`current + 1 .. current + 3`). 범위를 벗어나면 잘라내고, 현재 장·이미 포함된 장은 뺀다.
 * - 원거리(디스크 전용): 그 너머 뒤쪽 `current + 4 .. current + 8`([DISK_ONLY_COUNT]장).
 *   메모리 캐시에는 올리지 않아 OOM을 막는다.
 */
object ReaderPreloadPlanner {

    /** 첫 진입 때 즉시 채우는 앞쪽 장 수(`0..2`). */
    const val FIRST_ENTRY_COUNT = 3

    /** 현재 장 기준 앞쪽 인접 프리로드 장 수. */
    const val ADJACENT_PREV = 1

    /** 현재 장 기준 뒤쪽 인접 프리로드 장 수. */
    const val ADJACENT_NEXT = 3

    /** 원거리 디스크 전용 프리로드가 시작되는 앞쪽 거리(현재 + 4부터). */
    const val DISK_ONLY_START_AHEAD = 4

    /** 원거리 디스크 전용 프리로드 장 수(+4 .. +8). */
    const val DISK_ONLY_COUNT = 5

    /** 동시에 진행하는 리더 프리로드 요청 상한(2~3개). */
    const val MAX_CONCURRENT_REQUESTS = 2

    /**
     * [currentIndex]와 [totalCount]로 프리로드 계획을 만든다.
     *
     * - [totalCount]가 0 이하이면 [ReaderPreloadPlan.EMPTY].
     * - [currentIndex]는 `0 until totalCount`로 잘라 낸다.
     * - [firstEntry]가 true면 현재 화면 최우선 목록에 첫 [FIRST_ENTRY_COUNT]장을 함께 넣는다.
     *   기본값은 첫 장(`currentIndex == 0`)일 때 true다.
     */
    fun plan(
        currentIndex: Int,
        totalCount: Int,
        chapterUrl: String = "",
        firstEntry: Boolean = currentIndex == 0
    ): ReaderPreloadPlan {
        if (totalCount <= 0) return ReaderPreloadPlan.EMPTY
        val current = currentIndex.coerceIn(0, totalCount - 1)

        val immediate = immediateIndices(current, totalCount, firstEntry)
        val taken = HashSet<Int>(immediate.size + 8)
        taken.addAll(immediate)

        // 인접(앞 1·뒤 3) — 이미 최우선 목록에 든 장(첫 진입의 0..2 등)은 뺀다.
        val adjacent = adjacentIndices(current, totalCount)
            .filter { it != current && taken.add(it) }

        // 원거리(디스크 전용) — 최우선·인접에 든 장은 뺀다.
        val diskOnly = diskOnlyIndices(current, totalCount)
            .filter { taken.add(it) }

        return ReaderPreloadPlan(
            currentIndex = current,
            totalCount = totalCount,
            immediate = immediate,
            adjacent = adjacent,
            diskOnly = diskOnly
        )
    }

    /** 현재 화면 최우선 장 번호 목록(첫 진입이면 첫 3장 + 현재 장). */
    fun immediateIndices(currentIndex: Int, totalCount: Int, firstEntry: Boolean): List<Int> {
        if (totalCount <= 0) return emptyList()
        val current = currentIndex.coerceIn(0, totalCount - 1)
        if (!firstEntry) return listOf(current)
        val last = minOf(FIRST_ENTRY_COUNT - 1, totalCount - 1)
        val result = (0..last).toMutableList()
        if (current !in result) {
            result.add(current)
            result.sort()
        }
        return result
    }

    /** 현재 장 기준 인접(앞 1·뒤 3) 장 번호 목록. 범위 밖·현재 장은 뺀다. */
    fun adjacentIndices(currentIndex: Int, totalCount: Int): List<Int> {
        if (totalCount <= 0) return emptyList()
        val current = currentIndex.coerceIn(0, totalCount - 1)
        val result = ArrayList<Int>(ADJACENT_PREV + ADJACENT_NEXT)
        for (offset in -ADJACENT_PREV..ADJACENT_NEXT) {
            if (offset == 0) continue
            val index = current + offset
            if (index in 0 until totalCount) result.add(index)
        }
        return result.distinct()
    }

    /** 현재 장 기준 원거리(디스크 전용) 장 번호 목록(`current + 4 .. current + 8`). */
    fun diskOnlyIndices(currentIndex: Int, totalCount: Int): List<Int> {
        if (totalCount <= 0) return emptyList()
        val current = currentIndex.coerceIn(0, totalCount - 1)
        val result = ArrayList<Int>(DISK_ONLY_COUNT)
        val first = current + DISK_ONLY_START_AHEAD
        val last = first + DISK_ONLY_COUNT - 1
        for (index in first..last) {
            if (index >= totalCount) break
            if (index != current) result.add(index)
        }
        return result.distinct()
    }

    /**
     * 이전에 요청하던 키 중 새 계획에 없는 것(범위 밖으로 밀려난 오래된 요청)만 골라 돌려준다.
     * 이 목록의 요청만 취소하고, 새 계획에도 남아 있는 요청은 그대로 둔다.
     */
    fun staleKeys(previousKeys: Collection<String>, keepKeys: Set<String>): List<String> {
        if (previousKeys.isEmpty()) return emptyList()
        return previousKeys.filter { it !in keepKeys }
    }

    /** [nextPlan]·[chapterUrl] 기준으로 범위를 벗어난 이전 요청 키 목록. */
    fun staleKeys(previousKeys: Collection<String>, nextPlan: ReaderPreloadPlan, chapterUrl: String): List<String> =
        staleKeys(previousKeys, nextPlan.keys(chapterUrl))
}
