package com.kkabi.comicviewer.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.coroutines.coroutineContext

/**
 * 여러 화(5·10·20·50·100화)를 한 번에 추출·저장한다.
 *
 * 만화 쪽 [ChapterBatchDownloader]와 같은 구조·진행률 모델을 쓴다.
 *
 * 1. **목록 만들기**: [start]에 넘긴 화부터 [NovelChapter.nextUrl]을 따라가며 [NovelRepository.loadChapter]로
 *    다음 화를 읽어 최대 `count`화까지 목록을 만든다. 이미 저장해 둔 화는 페이지를 다시 받지 않고
 *    저장 당시의 정보(제목·다음 화)를 쓴다.
 * 2. **차례로 저장**: 목록을 앞에서부터 하나씩 [NovelStore.saveChapter]로 저장한다.
 *    한 번에 한 화만 처리하므로 동시 요청은 1개다(요청한 상한 2개 이내).
 *    이미 저장된 화는 다시 받지 않고 완료로 센다.
 *
 * 한 화를 저장하지 못해도 나머지는 계속 진행하고, 실패한 화 제목은 [BatchProgress.failedTitles]에 남는다.
 *
 * ```kotlin
 * val batches = NovelBatchDownloader(NovelRepository(extractor, store), store)
 * batches.start(currentChapter, 5)      // 지금 화부터 5화
 * batches.progress.collectAsState()      // 진행률·취소 버튼에 쓴다
 * batches.cancel()                       // 진행 중인 화를 멈춘다(저장한 화는 남는다)
 * ```
 *
 * **한계**: 스코프와 진행 상태는 앱 프로세스 범위다. 앱이 죽으면 묶음은 그 자리에서 멈추고,
 * 이미 저장한 화는 디스크에 남는다. 다시 켰을 때 남은 화를 이어받지는 않는다.
 */
class NovelBatchDownloader(
    private val repository: NovelRepository,
    private val store: NovelStore,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
) {

    /** 묶음이 지금 어느 단계인지. */
    enum class Phase {
        /** 다음 화 목록을 만드는 중(페이지를 읽어 오는 단계). */
        Preparing,

        /** 화를 하나씩 저장하는 중. */
        Downloading,

        /** 끝났다(완료·실패·취소 모두). */
        Finished
    }

    /**
     * 묶음 하나의 진행 상황.
     *
     * @param total 묶음에 든 화 수. 목록을 만드는 동안에는 요청한 화 수이고,
     *   목록이 완성되면 실제 화 수로 바뀐다(마지막 화가 가까우면 줄어든다).
     * @param done 다 저장한 화 수(이미 저장돼 있어 건너뛴 화도 포함).
     * @param currentTitle 지금 저장하는 화 제목. 저장 중이 아니면 null.
     * @param failedCount 저장하지 못한 화 수. 묶음이 끝난 뒤에도 남는다.
     * @param running 묶음이 아직 돌고 있는지. 취소하면 곧바로 false가 된다.
     * @param failedTitles 저장하지 못한 화 제목(실패한 순서대로). 실패가 없으면 빈 목록.
     * @param phase 진행 단계.
     * @param stoppedReason 다음 화를 열지 못해 요청한 화 수보다 일찍 멈췄을 때의 안내 문장. 아니면 null.
     */
    data class BatchProgress(
        val total: Int,
        val done: Int,
        val currentTitle: String?,
        val failedCount: Int,
        val running: Boolean,
        val failedTitles: List<String> = emptyList(),
        val phase: Phase = if (running) Phase.Downloading else Phase.Finished,
        val stoppedReason: String? = null
    ) {
        /** 묶음이 끝났는지(완료·실패·취소 모두). */
        val isFinished: Boolean get() = !running

        /**
         * 아직 저장하지 않은 화 수(처리 중인 화 포함). 끝난 뒤 실패가 있으면 실패한 화 수와 같다.
         * 화면의 "2화 남음" 표기에 이 값을 쓴다.
         */
        val remaining: Int get() = (total - done).coerceAtLeast(0)

        /** 진행률 0~100. [total]이 0이면 0. */
        val percent: Int get() = if (total <= 0) 0 else (done * 100 / total).coerceIn(0, 100)
    }

    private val lock = Any()

    private val _progress = MutableStateFlow<BatchProgress?>(null)

    /** 지금 묶음(또는 마지막으로 끝난 묶음)의 진행 상황. 아직 한 번도 시작하지 않았으면 null. */
    val progress: StateFlow<BatchProgress?> = _progress.asStateFlow()

    private var job: Job? = null

    /** 지금 진행 중인 묶음을 구분하는 표식. 늦게 끝난 옛 묶음이 진행 상황을 덮어쓰지 않게 한다. */
    private var token: Any? = null

    private var startedFromUrl: String? = null
    private var requestedCount: Int = 0
    private var cancelRequested = false

    /** 지금 묶음을 처리하는 중인지. */
    val isRunning: Boolean get() = synchronized(lock) { job?.isActive == true }

    /**
     * [from] 화부터 [count]화를 한 번에 저장한다(현재 화 포함).
     *
     * 저장은 [Dispatchers.IO]에서 돌고 이 함수는 바로 돌아온다. 진행 상황은 [progress]로 본다.
     * [count]가 1보다 작으면 아무 것도 하지 않고, [MAX_COUNT]보다 크면 [MAX_COUNT]로 줄인다.
     * 같은 화·같은 화 수로 이미 돌고 있으면 아무 것도 하지 않는다.
     * 다른 화나 다른 화 수로 부르면 앞 묶음을 멈추고 새 묶음을 시작한다(저장한 화는 그대로 남는다).
     */
    fun start(from: NovelChapter, count: Int) {
        if (count <= 0) return
        val startUrl = from.url.trim()
        if (startUrl.isEmpty()) return
        val want = if (count > MAX_COUNT) MAX_COUNT else count
        val self = Any()

        synchronized(lock) {
            val previous = job
            if (previous != null && previous.isActive) {
                if (startedFromUrl == startUrl && requestedCount == want) return
                previous.cancel()
            }
            token = self
            startedFromUrl = startUrl
            requestedCount = want
            cancelRequested = false
            _progress.value = BatchProgress(
                total = want,
                done = 0,
                currentTitle = null,
                failedCount = 0,
                running = true,
                phase = Phase.Preparing
            )
            job = scope.launch {
                previous?.join()
                runBatch(from, want, self)
            }
        }
    }

    /**
     * 진행 중인 묶음을 멈춘다.
     *
     * [progress]의 `running`은 곧바로 false가 되고, 지금 처리하던 화는 저장하지 않는다.
     * 이미 저장한 화는 그대로 남는다. 진행 중인 묶음이 없으면 아무 것도 하지 않는다.
     */
    fun cancel() {
        synchronized(lock) {
            if (job?.isActive != true) return
            cancelRequested = true
            val now = _progress.value
            if (now != null && now.running) {
                _progress.value = now.copy(running = false, currentTitle = null, phase = Phase.Finished)
            }
            job?.cancel()
        }
    }

    // ---------------------------------------------------------------- 내부

    /** 목록을 만들고 하나씩 저장한다. 끝나면(취소·실패 포함) 마지막 진행 상황을 남긴다. */
    private suspend fun runBatch(from: NovelChapter, count: Int, self: Any) {
        var total = count
        var done = 0
        val failed = ArrayList<String>()
        var stoppedReason: String? = null
        try {
            val collected = collectChapters(from, count)
            stoppedReason = collected.stoppedReason
            total = collected.chapters.size
            publish(self, total, done, null, failed, stoppedReason, Phase.Downloading)

            for (chapter in collected.chapters) {
                coroutineContext.ensureActive()
                val title = chapter.title.trim().ifEmpty { chapter.url }

                if (store.isSaved(chapter.url)) {
                    done++
                    publish(self, total, done, title, failed, stoppedReason, Phase.Downloading)
                    continue
                }

                publish(self, total, done, title, failed, stoppedReason, Phase.Downloading)
                val saved = runCatching { store.saveChapter(chapter) }.getOrDefault(false)
                if (saved) {
                    done++
                } else {
                    val stopped = synchronized(lock) { cancelRequested || token !== self }
                    if (!stopped) failed.add(title)
                }
                if (synchronized(lock) { cancelRequested || token !== self }) break
                publish(self, total, done, null, failed, stoppedReason, Phase.Downloading)
            }
        } finally {
            publishFinal(self, total, done, failed, stoppedReason)
        }
    }

    /**
     * [from]부터 [nextUrl]을 따라가며 최대 [count]화를 모은다.
     *
     * 마지막 화([NovelChapter.nextUrl]이 없음)나 같은 화가 반복되면 거기서 끝낸다.
     * 다음 화를 열지 못하면 그때까지 모은 목록으로 끝내고 이유를 [Collected.stoppedReason]에 남긴다.
     */
    private suspend fun collectChapters(from: NovelChapter, count: Int): Collected {
        val chapters = ArrayList<NovelChapter>(count)
        chapters.add(from)
        var cursor = from
        var stoppedReason: String? = null

        while (chapters.size < count) {
            coroutineContext.ensureActive()
            val nextUrl = cursor.nextUrl?.trim()?.takeIf { it.isNotEmpty() } ?: break
            if (chapters.any { it.url.trim() == nextUrl }) break

            val opened = openChapter(nextUrl)
            val next = opened.chapter
            if (next == null) {
                stoppedReason = opened.message
                break
            }
            if (chapters.any { it.url.trim() == next.url.trim() }) break

            chapters.add(next)
            cursor = next
        }
        return Collected(chapters, stoppedReason)
    }

    /**
     * 목록을 잇는 데 필요한 다음 화 하나를 얻는다.
     *
     * 이미 저장해 둔 화는 페이지를 다시 받지 않고 저장 정보를 쓴다(다음 화까지 알고 있을 때).
     * 저장 정보에 다음 화가 없으면 새로 읽어 보고, 그것도 실패하면 저장본으로 잇는다.
     */
    private suspend fun openChapter(url: String): Opened {
        val stored = runCatching { store.loadChapter(url) }.getOrNull()
        if (stored != null && !stored.nextUrl.isNullOrBlank()) return Opened(stored, null)

        val result = repository.loadChapter(url, forceNetwork = true)
        val fresh = result.getOrNull()
        if (fresh != null) return Opened(fresh, null)
        if (stored != null) return Opened(stored, null)

        val reason = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
        val message = if (reason != null) "다음 화를 열지 못했어요: $reason" else "다음 화를 열지 못했어요."
        return Opened(null, message)
    }

    private fun publish(
        self: Any,
        total: Int,
        done: Int,
        currentTitle: String?,
        failed: List<String>,
        stoppedReason: String?,
        phase: Phase
    ) {
        synchronized(lock) {
            if (token !== self) return
            _progress.value = BatchProgress(
                total = total,
                done = done,
                currentTitle = currentTitle,
                failedCount = failed.size,
                running = true,
                failedTitles = failed.toList(),
                phase = phase,
                stoppedReason = stoppedReason
            )
        }
    }

    /** 묶음을 마감한다. 이미 다른 묶음이 시작됐으면(표식이 바뀌었으면) 아무 것도 하지 않는다. */
    private fun publishFinal(
        self: Any,
        total: Int,
        done: Int,
        failed: List<String>,
        stoppedReason: String?
    ) {
        synchronized(lock) {
            if (token !== self) return
            job = null
            token = null
            startedFromUrl = null
            requestedCount = 0
            cancelRequested = false
            _progress.value = BatchProgress(
                total = total,
                done = done,
                currentTitle = null,
                failedCount = failed.size,
                running = false,
                failedTitles = failed.toList(),
                phase = Phase.Finished,
                stoppedReason = stoppedReason
            )
        }
    }

    private data class Collected(val chapters: List<NovelChapter>, val stoppedReason: String?)

    private data class Opened(val chapter: NovelChapter?, val message: String?)

    companion object {
        /**
         * 한 번에 저장할 수 있는 최대 화 수. 화면에서는 5·10·20·50·100화를 고를 수 있고,
         * 실수로 더 큰 수가 와도 여기서 막는다(ui의 `NovelService.MAX_BATCH`와 같은 상한).
         */
        const val MAX_COUNT = 100
    }
}
