package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.ComicImage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2-4 리더 이미지 프리로드(`ReaderPreloadPlan`·`ReaderPreloadPlanner`·`ReaderImagePreloader`) 검증.
 *
 * - 순수 Kotlin 계획: 첫 3장 우선, 앞 1·뒤 3 메모리 범위, 원거리(+4..+8) 디스크 전용,
 *   경계 클램프, 중복 제거, 범위 밖 취소 키 계산.
 * - 실행기: 가짜 실행기로 동시 요청 상한(2), 우선순위, 범위 밖 요청만 취소, 같은 계획 중복 방지,
 *   실패 가드(재시도 폭주 없음), 오프라인 건너뛰기, cancelAll·재시작, 늦은 콜백 무시.
 * - 컴파일 계약: 순수 Kotlin(Android/Compose 참조 0), Coil 2.7.0 API, DigDownloadQueue 무접촉,
 *   리더 화면 연결·누수 계약.
 */
class ReaderPreloadTest {

    private val chapter = "https://site.test/comic/1"

    private fun images(count: Int, url: (Int) -> String = { "https://img.test/$it.jpg" }): List<ComicImage> =
        (0 until count).map { index -> ComicImage(url(index), chapter) }

    private fun key(index: Int) = "$chapter#$index"

    // ---------------------------------------------------------------- 순수 계획

    @Test
    fun `첫 진입(첫 장)은 첫 3장을 최우선으로 하고 그 뒤를 인접·디스크 전용으로 나눈다`() {
        val plan = ReaderPreloadPlanner.plan(currentIndex = 0, totalCount = 10)

        assertEquals(0, plan.currentIndex)
        assertEquals(10, plan.totalCount)
        assertEquals(listOf(0, 1, 2), plan.immediate)
        // 첫 3장(0..2)은 이미 최우선 목록에 있으므로 인접에는 남는 뒤쪽 3장만 들어간다.
        assertEquals(listOf(3), plan.adjacent)
        assertEquals(listOf(4, 5, 6, 7, 8), plan.diskOnly)
        assertEquals((0..8).toList(), plan.allIndices)
        assertFalse(plan.isEmpty)

        assertEquals(
            listOf(
                ReaderPreloadEntry(0, ReaderPreloadTier.IMMEDIATE),
                ReaderPreloadEntry(1, ReaderPreloadTier.IMMEDIATE),
                ReaderPreloadEntry(2, ReaderPreloadTier.IMMEDIATE),
                ReaderPreloadEntry(3, ReaderPreloadTier.ADJACENT),
                ReaderPreloadEntry(4, ReaderPreloadTier.DISK_ONLY),
                ReaderPreloadEntry(5, ReaderPreloadTier.DISK_ONLY),
                ReaderPreloadEntry(6, ReaderPreloadTier.DISK_ONLY),
                ReaderPreloadEntry(7, ReaderPreloadTier.DISK_ONLY),
                ReaderPreloadEntry(8, ReaderPreloadTier.DISK_ONLY)
            ),
            plan.entries()
        )
    }

    @Test
    fun `현재 장 기준으로 앞 1장·뒤 3장을 메모리 범위로, 그 너머 뒤 5장을 디스크 전용으로 고른다`() {
        val plan = ReaderPreloadPlanner.plan(currentIndex = 5, totalCount = 20)

        assertEquals(5, plan.currentIndex)
        assertEquals(listOf(5), plan.immediate)
        assertEquals(listOf(4, 6, 7, 8), plan.adjacent)
        assertEquals(listOf(9, 10, 11, 12, 13), plan.diskOnly)
        assertEquals(listOf(5, 4, 6, 7, 8, 9, 10, 11, 12, 13), plan.allIndices)

        assertEquals(ReaderPreloadTier.IMMEDIATE, plan.tierOf(5))
        assertEquals(ReaderPreloadTier.ADJACENT, plan.tierOf(4))
        assertEquals(ReaderPreloadTier.ADJACENT, plan.tierOf(8))
        assertEquals(ReaderPreloadTier.DISK_ONLY, plan.tierOf(9))
        assertEquals(ReaderPreloadTier.DISK_ONLY, plan.tierOf(13))
        assertNull(plan.tierOf(3))
        assertNull(plan.tierOf(14))
        assertNull(plan.tierOf(-1))
    }

    @Test
    fun `원거리 디스크 전용 구간은 현재 장 더하기 4부터 8까지이고 total을 넘지 않는다`() {
        val full = ReaderPreloadPlanner.plan(currentIndex = 5, totalCount = 20, firstEntry = false)
        assertEquals(listOf(9, 10, 11, 12, 13), full.diskOnly)
        assertEquals(ReaderPreloadPlanner.DISK_ONLY_COUNT, full.diskOnly.size)

        // total이 작으면 범위 끝에서 자른다(index 12·13은 없는 장).
        val nearEnd = ReaderPreloadPlanner.plan(currentIndex = 5, totalCount = 12, firstEntry = false)
        assertEquals(listOf(9, 10, 11), nearEnd.diskOnly)
        assertTrue(nearEnd.allIndices.all { it in 0 until 12 })

        // 마지막 장에서는 원거리 구간이 아예 없다.
        val last = ReaderPreloadPlanner.plan(currentIndex = 11, totalCount = 12, firstEntry = false)
        assertEquals(listOf(11), last.immediate)
        assertEquals(listOf(10), last.adjacent)
        assertTrue(last.diskOnly.isEmpty())
    }

    @Test
    fun `경계에서 범위를 클램프한다(0장·1장·3장·마지막 장·음수와 초과 인덱스)`() {
        // 장이 없으면 빈 계획.
        assertTrue(ReaderPreloadPlanner.plan(currentIndex = 0, totalCount = 0).isEmpty)
        assertEquals(ReaderPreloadPlan.EMPTY, ReaderPreloadPlanner.plan(currentIndex = 3, totalCount = -2))
        assertTrue(ReaderPreloadPlanner.plan(currentIndex = 0, totalCount = 0).keys(chapter).isEmpty())

        // 1장뿐이면 그 한 장만 최우선으로.
        val single = ReaderPreloadPlanner.plan(currentIndex = 0, totalCount = 1)
        assertEquals(listOf(0), single.immediate)
        assertTrue(single.adjacent.isEmpty())
        assertTrue(single.diskOnly.isEmpty())

        // 3장: 첫 진입이면 0..2 모두 최우선.
        val three = ReaderPreloadPlanner.plan(currentIndex = 0, totalCount = 3)
        assertEquals(listOf(0, 1, 2), three.immediate)
        assertTrue(three.adjacent.isEmpty())
        assertTrue(three.diskOnly.isEmpty())

        // 마지막 장(2/3, 첫 진입 아님): 앞 1장만 인접, 뒤는 없다.
        val lastOfThree = ReaderPreloadPlanner.plan(currentIndex = 2, totalCount = 3, firstEntry = false)
        assertEquals(listOf(2), lastOfThree.immediate)
        assertEquals(listOf(1), lastOfThree.adjacent)
        assertTrue(lastOfThree.diskOnly.isEmpty())

        // 첫 장이라도 firstEntry=false면 현재 장만 최우선.
        val noFirstEntry = ReaderPreloadPlanner.plan(currentIndex = 0, totalCount = 10, firstEntry = false)
        assertEquals(listOf(0), noFirstEntry.immediate)
        assertEquals(listOf(1, 2, 3), noFirstEntry.adjacent)
        assertEquals(listOf(4, 5, 6, 7, 8), noFirstEntry.diskOnly)

        // 음수·초과 인덱스는 0..total-1로 잘라 낸다.
        val negative = ReaderPreloadPlanner.plan(currentIndex = -3, totalCount = 10, firstEntry = true)
        assertEquals(0, negative.currentIndex)
        assertEquals(listOf(0, 1, 2), negative.immediate)
        val tooLarge = ReaderPreloadPlanner.plan(currentIndex = 99, totalCount = 10, firstEntry = false)
        assertEquals(9, tooLarge.currentIndex)
        assertEquals(listOf(9), tooLarge.immediate)
        assertEquals(listOf(8), tooLarge.adjacent)
        assertTrue(tooLarge.diskOnly.isEmpty())
    }

    @Test
    fun `계획의 세 목록은 서로 겹치지 않고 현재 장은 인접 목록에 들어가지 않는다`() {
        for (total in 0..30) {
            for (index in listOf(-2, -1, 0, 1, total / 2, total - 1, total, total + 1, 50)) {
                for (firstEntry in listOf(false, true)) {
                    val plan = ReaderPreloadPlanner.plan(index, total, chapter, firstEntry)
                    val label = "index=$index total=$total first=$firstEntry plan=$plan"
                    if (total <= 0) {
                        assertTrue(label, plan.isEmpty)
                        continue
                    }
                    val current = index.coerceIn(0, total - 1)
                    val all = plan.allIndices
                    assertEquals("중복: $label", all.size, all.toSet().size)
                    assertTrue("범위 밖: $label", all.all { it in 0 until total })
                    assertTrue("현재 장은 항상 최우선: $label", current in plan.immediate)
                    assertFalse("현재 장은 인접에 없어야 함: $label", current in plan.adjacent)
                    assertEquals("장 번호는 그대로: $label", current, plan.currentIndex)
                    assertTrue(
                        "최우선은 최대 3장(첫 진입이면 첫 3장+현재): $label",
                        plan.immediate.size <= if (firstEntry) 4 else 1
                    )

                    val existing = plan.immediate.toSet() + plan.adjacent.toSet()
                    assertTrue("디스크 전용은 앞 단계와 겹치지 않아야 함: $label", plan.diskOnly.none { it in existing })
                    // 인접 범위는 현재 장 ±(앞 1·뒤 3) 안에서만 고른다.
                    assertTrue(
                        "인접 범위 밖: $label",
                        plan.adjacent.all { it >= current - 1 && it <= current + 3 }
                    )
                    // 디스크 전용은 현재 장 +4..+8 안에서만 고른다.
                    assertTrue(
                        "디스크 전용 범위 밖: $label",
                        plan.diskOnly.all { it >= current + 4 && it <= current + 8 }
                    )
                }
            }
        }
    }

    @Test
    fun `범위 밖으로 밀려난 오래된 요청 키만 취소 목록으로 고른다`() {
        val before = ReaderPreloadPlanner.plan(currentIndex = 0, totalCount = 10)
        val after = ReaderPreloadPlanner.plan(currentIndex = 5, totalCount = 10, firstEntry = false)

        val stale = ReaderPreloadPlanner.staleKeys(before.keys(chapter), after, chapter)
        // 0..8 중 새 계획(4,5,6,7,8,9)에 없는 0..3만 취소한다.
        assertEquals(listOf(key(0), key(1), key(2), key(3)), stale)
        assertEquals(setOf(key(4), key(5), key(6), key(7), key(8), key(9)), after.keys(chapter))

        // 화가 바뀌면 이전 화의 키는 전부 취소 대상이다.
        val otherChapter = "https://site.test/comic/2"
        assertEquals(
            before.keys(chapter).toList(),
            ReaderPreloadPlanner.staleKeys(before.keys(chapter), after, otherChapter)
        )
        // 이전 요청이 없으면 취소할 것도 없다.
        assertTrue(ReaderPreloadPlanner.staleKeys(emptyList(), after.keys(chapter)).isEmpty())
        // 같은 계획이면 취소할 것이 없다.
        assertTrue(ReaderPreloadPlanner.staleKeys(after.keys(chapter), after, chapter).isEmpty())
    }

    @Test
    fun `요청 키는 화 주소와 장 번호로 만들고 겹치지 않으며 동시 상한은 2~3개다`() {
        val plan = ReaderPreloadPlanner.plan(currentIndex = 5, totalCount = 20)
        val keys = plan.keys(chapter)
        assertEquals(plan.allIndices.size, keys.size)
        assertTrue(keys.all { it.startsWith("$chapter#") })
        assertEquals("$chapter#5", plan.keyOf(chapter, 5))
        assertNotEquals(chapter, "https://site.test/comic/2")
        assertTrue(ReaderPreloadPlanner.MAX_CONCURRENT_REQUESTS in 2..3)
        assertEquals(2, ReaderPreloadPlanner.MAX_CONCURRENT_REQUESTS)
    }

    @Test
    fun `뷰어 메모리 캐시 키는 화면과 프리로더가 같은 형식을 쓴다`() {
        assertEquals("https://img.test/1.jpg#0-0", readerImageMemoryCacheKey("https://img.test/1.jpg"))
        assertEquals("https://img.test/1.jpg#2-1", readerImageMemoryCacheKey("https://img.test/1.jpg", 2, 1))
        assertEquals("https://img.test/1.jpg#3-0", readerImageMemoryCacheKey("https://img.test/1.jpg", refreshNonce = 3))
    }

    // ---------------------------------------------------------------- 실행기 (가짜 Coil)

    private class FakeHandle(
        private val key: String,
        private val onDispose: () -> Unit
    ) : ReaderPreloadHandle {
        var disposed = false
        var completed = false
        override fun dispose() {
            if (!disposed) {
                disposed = true
                onDispose()
            }
        }
    }

    private class FakeDispatcher : ReaderPreloadDispatcher {
        val started = ArrayList<ReaderPreloadRequest>()
        val cancelled = ArrayList<String>()
        val active = LinkedHashSet<String>()
        var maxActive = 0
        private val callbacks = LinkedHashMap<String, (ReaderPreloadOutcome) -> Unit>()
        private val handles = LinkedHashMap<String, FakeHandle>()

        override fun enqueue(
            request: ReaderPreloadRequest,
            onFinished: (ReaderPreloadOutcome) -> Unit
        ): ReaderPreloadHandle {
            started.add(request)
            active.add(request.key)
            if (active.size > maxActive) maxActive = active.size
            callbacks[request.key] = onFinished
            val handle = FakeHandle(request.key) {
                if (active.remove(request.key)) cancelled.add(request.key)
            }
            handles[request.key] = handle
            return handle
        }

        fun complete(key: String, outcome: ReaderPreloadOutcome = ReaderPreloadOutcome.Success) {
            val callback = callbacks.remove(key)
                ?: throw AssertionError("콜백이 없어요: $key")
            assertTrue("${key}가 진행 중이어야 해요", active.remove(key))
            handles[key]?.completed = true
            callback(outcome)
        }

        fun completeAll(outcome: ReaderPreloadOutcome = ReaderPreloadOutcome.Success) {
            while (active.isNotEmpty()) complete(active.first(), outcome)
        }

        fun startedKeys(): List<String> = started.map { it.key }

        fun request(key: String): ReaderPreloadRequest = started.last { it.key == key }

        fun deliverLate(key: String, outcome: ReaderPreloadOutcome) {
            callbacks.remove(key)?.invoke(outcome)
        }
    }

    private fun newPreloader(fake: FakeDispatcher = FakeDispatcher()): Pair<ReaderImagePreloader, FakeDispatcher> =
        ReaderImagePreloader(fake) to fake

    @Test
    fun `동시 요청은 상한 2개를 넘지 않고 우선순위(즉시·인접·원거리) 순으로 시작한다`() {
        val (preloader, fake) = newPreloader()

        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)

        // 우선순위: 즉시(5) → 인접(4, 6, 7, 8) → 원거리(9..13). 처음 두 개만 진행한다.
        assertEquals(listOf(key(5), key(4)), fake.startedKeys())
        assertEquals(2, fake.maxActive)
        assertEquals(linkedSetOf(key(5), key(4)), preloader.activeKeys())
        assertTrue(preloader.pendingKeys().containsAll(listOf(key(6), key(7), key(8), key(10), key(13))))
        assertEquals(ReaderPreloadPlanner.MAX_CONCURRENT_REQUESTS, preloader.maxConcurrentRequests())

        // 하나 끝나면 바로 다음 우선순위가 시작된다.
        fake.complete(key(5))
        assertEquals(listOf(key(5), key(4), key(6)), fake.startedKeys())
        assertEquals(linkedSetOf(key(4), key(6)), preloader.activeKeys())

        // 모두 끝날 때까지 진행해도 동시 요청은 2개를 넘지 않는다.
        var guard = 0
        while (preloader.activeKeys().isNotEmpty() || preloader.pendingKeys().isNotEmpty()) {
            assertTrue("진행이 멈췄어요", guard++ < 200)
            fake.completeAll()
        }
        assertEquals(2, fake.maxActive)
        assertEquals(
            listOf(5, 4, 6, 7, 8, 9, 10, 11, 12, 13).map { key(it) },
            fake.startedKeys()
        )
        assertEquals(
            (listOf(5, 4, 6, 7, 8) + (9..13)).map { key(it) }.toSet(),
            preloader.completedKeys()
        )
        assertTrue(preloader.activeKeys().isEmpty())
        assertTrue(preloader.pendingKeys().isEmpty())
    }

    @Test
    fun `원거리 장은 메모리 캐시를 끄고 디스크 캐시만 켠다(즉시·인접은 둘 다 켠다)`() {
        val (preloader, fake) = newPreloader()
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)
        fake.completeAll()

        val immediate = fake.request(key(5))
        assertEquals(ReaderPreloadTier.IMMEDIATE, immediate.tier)
        assertTrue(immediate.memoryCache)
        assertTrue(immediate.diskCache)
        assertEquals(readerImageMemoryCacheKey("https://img.test/5.jpg", 0, 0), immediate.memoryCacheKey)
        assertEquals(ReaderPreloadRequest.DEFAULT_PRELOAD_SIZE_PX, immediate.sizePx)

        val adjacent = fake.request(key(4))
        assertEquals(ReaderPreloadTier.ADJACENT, adjacent.tier)
        assertTrue(adjacent.memoryCache)
        assertTrue(adjacent.diskCache)
        assertEquals(readerImageMemoryCacheKey("https://img.test/4.jpg", 0, 0), adjacent.memoryCacheKey)

        // 원거리 디스크 전용은 메모리 캐시 정책 DISABLED + 키 없음, 디스크는 ENABLED.
        listOf(9, 10, 11, 12, 13).forEach { index ->
            val diskOnly = fake.request(key(index))
            assertEquals(ReaderPreloadTier.DISK_ONLY, diskOnly.tier)
            assertFalse("메모리 캐시를 끄지 않았어요: $index", diskOnly.memoryCache)
            assertTrue(diskOnly.diskCache)
            assertNull("디스크 전용은 메모리 캐시 키를 쓰지 않는다", diskOnly.memoryCacheKey)
        }

        // 새로고침 값이 있으면 메모리 캐시 키에도 반영된다.
        val other = FakeDispatcher()
        val p2 = ReaderImagePreloader(other)
        p2.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false, refreshNonce = 2)
        assertEquals(readerImageMemoryCacheKey("https://img.test/5.jpg", 2, 0), other.request(key(5)).memoryCacheKey)
    }

    @Test
    fun `referer가 비어 있으면 화 주소를 Referer로 쓰고 비는 주소는 건너뛴다`() {
        val list = listOf(
            ComicImage("https://img.test/0.jpg", ""),
            ComicImage("https://img.test/1.jpg", "https://ref.test/page/1")
        )
        val (preloader, fake) = newPreloader()
        preloader.preload(chapterUrl = chapter, images = list, currentIndex = 0)

        assertEquals(chapter, fake.request(key(0)).referer)
        assertEquals("https://ref.test/page/1", fake.request(key(1)).referer)
        fake.completeAll()
        assertTrue(preloader.completedKeys().contains(key(1)))
        assertTrue(preloader.completedKeys().contains(key(0)))
    }

    @Test
    fun `페이지가 바뀌면 범위를 벗어난 진행 중 요청만 취소하고 범위 안 요청은 유지한다`() {
        val (preloader, fake) = newPreloader()
        // 첫 진입: 최우선 0,1,2 → 인접 3 → 원거리 4..8. 처음 두 개(0,1)가 진행한다.
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 0)
        assertEquals(listOf(key(0), key(1)), fake.startedKeys())

        fake.complete(key(0)) // → 2 시작 (active: 1, 2)
        fake.complete(key(1)) // → 3 시작 (active: 2, 3)
        assertEquals(linkedSetOf(key(2), key(3)), preloader.activeKeys())

        // 2장으로 이동: 새 계획(최우선 2, 인접 1·3·4·5, 원거리 6..10). 진행 중 2·3은 범위 안 → 유지.
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 2, firstEntry = false)
        assertTrue("범위 안 요청은 취소하면 안 돼요: ${fake.cancelled}", fake.cancelled.isEmpty())
        assertEquals(linkedSetOf(key(2), key(3)), preloader.activeKeys())
        // 이미 끝난 0은 새 범위 밖이라 완료 기록에서도 빠지고, 1은 범위 안이라 남는다.
        assertFalse(preloader.completedKeys().contains(key(0)))
        assertTrue(preloader.completedKeys().contains(key(1)))

        // 10장으로 이동: 진행 중 2·3은 새 계획(10 최우선, 9·11·12·13 인접, 14..18 원거리) 밖이다.
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 10, firstEntry = false)
        assertEquals(setOf(key(2), key(3)), fake.cancelled.toSet())
        assertEquals(linkedSetOf(key(10), key(9)), preloader.activeKeys())
        assertEquals(listOf(key(10), key(9)), fake.startedKeys().takeLast(2))
    }

    @Test
    fun `같은 계획을 다시 불러도 중복 요청하지 않는다`() {
        val (preloader, fake) = newPreloader()
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)
        val startedCount = fake.started.size
        val pendingBefore = preloader.pendingKeys()

        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)

        assertEquals(startedCount, fake.started.size)
        assertEquals(pendingBefore, preloader.pendingKeys())
        assertEquals(linkedSetOf(key(5), key(4)), preloader.activeKeys())
    }

    @Test
    fun `실패한 요청은 조용히 넘기고 같은 계획에서 다시 시도하지 않는다`() {
        val (preloader, fake) = newPreloader()
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)

        fake.complete(key(5), ReaderPreloadOutcome.Failure("timeout"))
        assertTrue(preloader.failedKeys().contains(key(5)))
        assertFalse(preloader.completedKeys().contains(key(5)))
        // 실패해도 다음 우선순위 요청이 이어진다.
        assertEquals(linkedSetOf(key(4), key(6)), preloader.activeKeys())

        // 같은 계획의 다른 새로고침 값으로 다시 불러도 실패한 키는 다시 넣지 않는다(재시도 폭주 방지).
        preloader.preload(
            chapterUrl = chapter,
            images = images(20),
            currentIndex = 5,
            firstEntry = false,
            refreshNonce = 1
        )
        assertEquals(1, fake.startedKeys().count { it == key(5) })
        assertTrue(preloader.failedKeys().contains(key(5)))
        assertFalse(preloader.pendingKeys().contains(key(5)))
        assertFalse(preloader.activeKeys().contains(key(5)))

        var guard = 0
        while (preloader.activeKeys().isNotEmpty() || preloader.pendingKeys().isNotEmpty()) {
            assertTrue(guard++ < 200)
            fake.completeAll()
        }
        // 나머지는 끝까지 받고, 실패한 5만 완료 목록에 없다.
        assertEquals(1, fake.startedKeys().count { it == key(5) })
        assertTrue(preloader.completedKeys().containsAll((listOf(4, 6, 7, 8) + (9..13)).map { key(it) }))
        assertFalse(preloader.completedKeys().contains(key(5)))
    }

    @Test
    fun `실행기가 던져도 앱이 죽지 않고 그 요청만 실패로 넘기고 다음을 계속한다`() {
        val calls = ArrayList<String>()
        val dispatcher = object : ReaderPreloadDispatcher {
            override fun enqueue(
                request: ReaderPreloadRequest,
                onFinished: (ReaderPreloadOutcome) -> Unit
            ): ReaderPreloadHandle {
                calls.add(request.key)
                if (request.key == key(5)) throw IllegalStateException("boom")
                return ReaderPreloadHandle { }
            }
        }
        val preloader = ReaderImagePreloader(dispatcher)
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)

        assertEquals(listOf(key(5), key(4), key(6)), calls)
        assertTrue(preloader.failedKeys().contains(key(5)))
        assertEquals(linkedSetOf(key(4), key(6)), preloader.activeKeys())
    }

    @Test
    fun `오프라인 file 이미지와 빈 주소·data 주소는 프리로드하지 않고 건너뛴다`() {
        val list = images(20) { index ->
            when (index) {
                0 -> "file:///data/user/0/com.kkabi.comicviewer/files/img0.jpg"
                2 -> ""
                3 -> "data:image/png;base64,AAAA"
                else -> "https://img.test/$index.jpg"
            }
        }
        val (preloader, fake) = newPreloader()
        preloader.preload(chapterUrl = chapter, images = list, currentIndex = 0)

        // 0·2·3은 건너뛰고(완료 처리) 실제 요청은 1·4부터 시작한다.
        assertTrue(fake.startedKeys().none { it in listOf(key(0), key(2), key(3)) })
        assertEquals(listOf(key(1), key(4)), fake.startedKeys())
        assertTrue(preloader.completedKeys().containsAll(listOf(key(0), key(2), key(3))))

        fake.completeAll()
        assertEquals(listOf(1, 4, 5, 6, 7, 8).map { key(it) }, fake.startedKeys())
    }

    @Test
    fun `cancelAll은 진행 중·대기 중 요청을 모두 취소하고 늦은 콜백을 무시하며 같은 자리에서 다시 시작할 수 있다`() {
        val (preloader, fake) = newPreloader()
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)
        assertEquals(linkedSetOf(key(5), key(4)), preloader.activeKeys())
        assertTrue(preloader.pendingKeys().isNotEmpty())

        preloader.cancelAll()

        assertEquals(setOf(key(5), key(4)), fake.cancelled.toSet())
        assertTrue(preloader.activeKeys().isEmpty())
        assertTrue(preloader.pendingKeys().isEmpty())
        assertTrue(preloader.completedKeys().isEmpty())
        assertTrue(preloader.failedKeys().isEmpty())

        // 취소된 뒤 도착한 늦은 콜백은 조용히 무시한다(다시 대기열을 채우지 않는다).
        fake.deliverLate(key(5), ReaderPreloadOutcome.Success)
        assertTrue(preloader.activeKeys().isEmpty())
        assertTrue(preloader.pendingKeys().isEmpty())
        assertTrue(preloader.completedKeys().isEmpty())

        // 같은 자리에서 다시 시작할 수 있다(시그니처가 초기화됐다).
        val startedBefore = fake.started.size
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)
        assertEquals(startedBefore + 2, fake.started.size)
        assertEquals(linkedSetOf(key(5), key(4)), preloader.activeKeys())
    }

    @Test
    fun `이미지가 없는 화면 프리로드를 모두 취소한다`() {
        val (preloader, fake) = newPreloader()
        preloader.preload(chapterUrl = chapter, images = images(20), currentIndex = 5, firstEntry = false)
        preloader.preload(chapterUrl = chapter, images = emptyList(), currentIndex = 0)

        assertEquals(setOf(key(5), key(4)), fake.cancelled.toSet())
        assertTrue(preloader.activeKeys().isEmpty())
        assertTrue(preloader.pendingKeys().isEmpty())
    }

    // ---------------------------------------------------------------- 컴파일 계약

    @Test
    fun `ReaderPreloadPlan은 Android와 Compose 없이 컴파일되는 순수 Kotlin 모델이다`() {
        val text = compiledTexts(
            "com/kkabi/comicviewer/ui/viewer",
            "ReaderPreloadPlan",
            "ReaderPreloadPlanKt",
            "ReaderPreloadEntry",
            "ReaderPreloadTier",
            "ReaderPreloadPlanner"
        )
        for (needle in listOf(
            "plan", "immediateIndices", "adjacentIndices", "diskOnlyIndices", "staleKeys",
            "keys", "keyOf", "entries", "tierOf", "FIRST_ENTRY_COUNT", "ADJACENT_PREV",
            "ADJACENT_NEXT", "DISK_ONLY_START_AHEAD", "DISK_ONLY_COUNT", "MAX_CONCURRENT_REQUESTS",
            "IMMEDIATE", "ADJACENT", "DISK_ONLY"
        )) {
            assertTrue("컴파일된 ReaderPreloadPlan에 누락: $needle", text.contains(needle))
        }
        assertFalse("Android 참조 없음", text.contains("Landroid/"))
        assertFalse("Context 참조 없음", text.contains("Landroid/content/Context;"))
        assertFalse("Compose UI 참조 없음", text.contains("androidx/compose/ui/"))
        assertFalse("Composable 참조 없음", text.contains("Composable"))
        assertFalse("MutableState 참조 없음", text.contains("MutableState"))
        assertFalse("GlobalScope 없음", text.contains("GlobalScope"))
        assertFalse("WebView 없음", text.contains("WebView"))
        assertFalse("코일 참조 없음", text.contains("coil/"))
    }

    @Test
    fun `ReaderImagePreloader는 Coil 2_7_0 ImageLoader와 Disposable·SuccessResult·ErrorResult를 쓰고 DigDownloadQueue를 건드리지 않는다`() {
        val text = compiledTexts(
            "com/kkabi/comicviewer/ui/viewer",
            "ReaderImagePreloader",
            "ReaderPreloadRequest",
            "ReaderPreloadHandle",
            "ReaderPreloadOutcome",
            "ReaderPreloadDispatcher",
            "CoilReaderPreloadDispatcher"
        )
        for (needle in listOf(
            "ComicImages", "imageLoader", "ImageLoader", "ImageRequest", "enqueue", "Disposable",
            "dispose", "CachePolicy", "memoryCachePolicy", "diskCachePolicy", "memoryCacheKey",
            "SuccessResult", "ErrorResult", "Success", "Failure",
            "setHeader", "Referer", "User-Agent", "size", "getApplicationContext"
        )) {
            assertTrue("컴파일된 ReaderImagePreloader에 누락: $needle", text.contains(needle))
        }
        assertFalse("Activity 참조 없음", text.contains("Landroid/app/Activity;"))
        assertFalse("GlobalScope 없음", text.contains("GlobalScope"))
        assertFalse("WebView 없음", text.contains("WebView"))
        // 영속 다운로드 큐(core/dig)에는 절대 영향을 주지 않는다.
        assertFalse("DigDownloadQueue 무접촉", text.contains("DigDownloadQueue"))
        assertFalse("core/dig 무접촉", text.contains("core/dig"))
    }

    @Test
    fun `ComicImages와 ChapterImage는 프리로더가 쓰는 로더와 메모리 캐시 키를 공유한다`() {
        val comicImages = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ComicImages")
        for (needle in listOf("imageLoader", "Coil", "setImageLoader", "getApplicationContext")) {
            assertTrue("컴파일된 ComicImages에 누락: $needle", comicImages.contains(needle))
        }
        assertFalse("Activity 참조 없음", comicImages.contains("Landroid/app/Activity;"))

        val chapterImage = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ChapterImageKt")
        assertTrue(chapterImage.contains("readerImageMemoryCacheKey"))
        assertTrue(chapterImage.contains("memoryCacheKey"))
    }

    @Test
    fun `ReaderScreen·PagedReader·WebtoonReader는 리더 프리로더를 연결하고 화면 이탈과 ON_STOP에서 취소한다`() {
        val screen = compiledTexts("com/kkabi/comicviewer/ui/viewer", "ReaderScreenKt")
        for (needle in listOf(
            "ReaderImagePreloader", "getApplicationContext", "cancelAll", "dispose",
            "ON_STOP", "ON_START", "PagedReader", "WebtoonReader",
            "clearTempCache", "DisposableEffect"
        )) {
            assertTrue("컴파일된 ReaderScreen에 누락: $needle", screen.contains(needle))
        }
        assertFalse("GlobalScope 없음", screen.contains("GlobalScope"))
        // ReaderScreen은 기존 방향 효과(ScreenOrientationEffect)에서 Activity를 컴포지션 안 로컬로만 쓰고,
        // 프리로더는 applicationContext로만 만든다.
        assertTrue("프리로더는 applicationContext로 만든다", screen.contains("getApplicationContext"))

        val paged = compiledTexts("com/kkabi/comicviewer/ui/viewer", "PagedReaderKt")
        for (needle in listOf("ReaderImagePreloader", "preloader", "preload", "cancelAll", "snapshotFlow")) {
            assertTrue("컴파일된 PagedReader에 누락: $needle", paged.contains(needle))
        }
        assertFalse("GlobalScope 없음", paged.contains("GlobalScope"))

        val webtoon = compiledTexts("com/kkabi/comicviewer/ui/viewer", "WebtoonReaderKt")
        for (needle in listOf("ReaderImagePreloader", "preloader", "preload", "cancelAll", "snapshotFlow")) {
            assertTrue("컴파일된 WebtoonReader에 누락: $needle", webtoon.contains(needle))
        }
        assertFalse("GlobalScope 없음", webtoon.contains("GlobalScope"))
    }

    // ---------------------------------------------------------------- 컴파일된 클래스 읽기

    private fun compiledTexts(pkgPath: String, vararg prefixes: String): String {
        val loader = ReaderPreloadTest::class.java.classLoader!!
        val anchor = prefixes.firstOrNull()?.let { loader.getResource("$pkgPath/$it.class") }
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.firstOrNull()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && prefixes.any { f.name.startsWith(it) }) {
                        sb.append(f.readBytes().toString(Charsets.UTF_8))
                    }
                }
            }

            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith(pkgPath) && name.endsWith(".class") && prefixes.any { name.startsWith(it) }) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(Charsets.UTF_8)) }
                    }
                }
            }

            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }
}
