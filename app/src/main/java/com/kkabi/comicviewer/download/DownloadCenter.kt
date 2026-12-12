package com.kkabi.comicviewer.download

import android.content.Context
import com.kkabi.comicviewer.core.ChapterBatchDownloader
import com.kkabi.comicviewer.core.ChapterDownloadStore
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ComicRepository
import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.NovelBatchDownloader
import com.kkabi.comicviewer.core.NovelChapter
import com.kkabi.comicviewer.core.NovelExtractor
import com.kkabi.comicviewer.core.NovelRepository
import com.kkabi.comicviewer.core.NovelStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * 앱 전체가 함께 쓰는 저장(다운로드) 창구.
 *
 * 화면(ViewModel)이 들고 있던 저장소·묶음 저장기를 **프로세스 하나에 하나씩**으로 옮긴 곳이다.
 * 그래서 화면이 사라져도(홈으로 가거나 액티비티가 정리돼도) 받던 화가 이어지고,
 * 앱이 포그라운드로 돌아오면 화면은 같은 [status]·저장소 흐름을 그대로 다시 구독해 진행률이 맞는다.
 *
 * - 저장은 [DownloadService](포그라운드 서비스)가 살아 있는 동안 계속된다. 작업을 시작하는 모든 함수가
 *   서비스를 함께 깨운다.
 * - 참조는 **applicationContext**만 들고 있어 Activity·View를 붙잡지 않는다(누수 없음).
 * - 저장소·묶음 저장기는 옥Http 클라이언트와 코루틴 스코프를 하나씩만 쓰므로, 화면이 여러 번 만들어져도
 *   중복 클라이언트·중복 다운로드가 생기지 않는다.
 */
class DownloadCenter private constructor(context: Context) {

    /** 앱 컨텍스트(Activity 아님). */
    private val appContext: Context = context.applicationContext

    /** 묶음 저장용 프로세스 스코프. 앱이 끝날 때까지 살아 있다. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** 오프라인 회차 저장소(만화). */
    val chapterStore = ChapterDownloadStore(appContext)

    /** 저장본을 먼저 보는 만화 통로. */
    val comicRepository = ComicRepository(downloadStore = chapterStore)

    /** 만화 묶음 저장(5·10·20·50·100화). */
    val comicBatch = ChapterBatchDownloader(comicRepository, chapterStore, scope)

    /** 오프라인 작품 저장소(소설). */
    val novelStore = NovelStore(appContext)

    /** 저장본을 먼저 보는 소설 통로. */
    val novelRepository = NovelRepository(extractor = NovelExtractor(), store = novelStore)

    /** 소설 묶음 저장. */
    val novelBatch = NovelBatchDownloader(novelRepository, novelStore, scope)

    /**
     * 지금 도는 저장 작업을 알림 하나로 요약한 값.
     * [DownloadService]가 이것을 구독해 진행률 알림을 그리고, 작업이 없어지면 스스로 끝난다.
     */
    val status: StateFlow<DownloadSnapshot> = combine(
        comicBatch.progress,
        novelBatch.progress,
        chapterStore.states
    ) { comic, novel, chapters ->
        DownloadSnapshots.of(comic, novel, chapters)
    }.stateIn(
        scope = scope,
        started = SharingStarted.Eagerly,
        initialValue = DownloadSnapshots.of(
            comicBatch.progress.value,
            novelBatch.progress.value,
            chapterStore.states.value
        )
    )

    /**
     * 지금 저장 작업이 하나라도 도는지. 흐름([status])이 아직 따라오지 않은 순간에도
     * 서비스가 성급히 끝나지 않도록 값을 직접 보고 확인한다.
     */
    fun isBusy(): Boolean =
        comicBatch.progress.value?.running == true ||
            novelBatch.progress.value?.running == true ||
            chapterStore.states.value.values.any { it is DownloadState.Downloading }

    // ---------------------------------------------------------------- 만화

    /** 화 하나를 저장한다(백그라운드에서도 이어지도록 서비스를 함께 깨운다). */
    fun downloadChapter(chapter: ComicChapter) {
        chapterStore.downloadChapter(chapter)
        DownloadService.ensureRunning(appContext)
    }

    /** 받는 중인 화 하나를 멈춘다. */
    fun cancelChapterDownload(url: String) {
        chapterStore.cancelDownload(url)
    }

    /** 지금 화부터 [count]화를 묶음 저장한다. */
    fun startComicBatch(from: ComicChapter, count: Int) {
        comicBatch.start(from, count)
        DownloadService.ensureRunning(appContext)
    }

    /** 만화 묶음 저장을 멈춘다(이미 받은 화는 남는다). */
    fun cancelComicBatch() {
        comicBatch.cancel()
    }

    // ---------------------------------------------------------------- 소설

    /** 소설 [count]화를 묶음 저장한다. */
    fun startNovelBatch(from: NovelChapter, count: Int) {
        novelBatch.start(from, count)
        DownloadService.ensureRunning(appContext)
    }

    /** 소설 묶음 저장을 멈춘다(이미 저장한 화는 남는다). */
    fun cancelNovelBatch() {
        novelBatch.cancel()
    }

    // ---------------------------------------------------------------- 알림의 취소 버튼

    /**
     * 도는 저장을 모두 멈춘다(알림의 「취소」 버튼).
     * 만화·소설 묶음과 따로 받던 화를 함께 멈추고, 받다 만 임시 파일은 각 저장소가 지운다.
     */
    fun cancelEverything() {
        comicBatch.cancel()
        novelBatch.cancel()
        val downloading = chapterStore.states.value
            .filterValues { it is DownloadState.Downloading }
            .keys
        for (url in downloading) chapterStore.cancelDownload(url)
    }

    companion object {

        @Volatile
        private var instance: DownloadCenter? = null

        /** 앱 하나에 하나. 처음 부를 때 만들어 앱이 끝날 때까지 둔다. */
        fun get(context: Context): DownloadCenter {
            instance?.let { return it }
            return synchronized(this) {
                instance ?: DownloadCenter(context.applicationContext).also { instance = it }
            }
        }
    }
}
