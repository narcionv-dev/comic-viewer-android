package com.kkabi.comicviewer.ui.novel

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 소설 기능이 ui에 필요로 하는 동작. **core 연동 지점은 이 파일 하나다.**
 *
 * core/에 `NovelExtractor`·`NovelStore`·`NovelBatchDownloader`·`TxtExporter`가 `main`에 들어오면
 * [NovelServices.current]가 돌려주는 구현만 `CoreNovelService`로 바꾸면 된다(각 메서드가 core API와 1:1).
 *
 * | 여기 | core |
 * | --- | --- |
 * | [extract] | `NovelExtractor().extract(url)` (blocking → 호출은 VM이 IO로 감싼다) |
 * | [library] | `NovelStore.library` |
 * | [loadSaved] | `NovelStore.loadChapter(url)` |
 * | [save] | `NovelStore.saveChapter(chapter)` |
 * | [deleteChapter] | `NovelStore.deleteChapter(seriesKey, url)` |
 * | [deleteSeries] | `NovelStore.deleteSeries(seriesKey)` |
 * | [seriesText] | `NovelStore.seriesText(seriesKey)` |
 * | [suggestFileName] | `TxtExporter.suggestFileName(seriesTitle, chapterCount)` |
 * | [writeText] | `TxtExporter.write(context, uri, text)` |
 * | [progress]·[startBatch]·[cancelBatch] | `NovelBatchDownloader` |
 *
 * 구현은 무거운 일(추출·파일 쓰기)을 직접 IO로 돌려도 되고, ui가 IO로 감싸 불러도 된다.
 * 지금 구현([PendingNovelService])은 core가 없으므로 추출·저장을 "아직 연결 전"으로 알린다.
 */
interface NovelService {

    /** 저장된 작품 폴더 목록(최근에 저장한 것부터). */
    val library: StateFlow<List<NovelSeriesView>>

    /** 묶음 저장(5·10화) 진행 상황. 아직 시작하지 않았으면 null. */
    val progress: StateFlow<NovelBatchProgress?>

    /** 회차 주소에서 본문을 뽑는다. core가 없으면 [NovelNotReadyException]. */
    suspend fun extract(url: String): NovelChapterView

    /** 저장해 둔 회차를 읽는다. 없으면 null(이때는 [extract]로 넘어간다). */
    suspend fun loadSaved(url: String): NovelChapterView?

    suspend fun save(chapter: NovelChapterView)

    suspend fun deleteChapter(seriesKey: String, url: String)

    suspend fun deleteSeries(seriesKey: String)

    /** 작품의 저장된 화들을 이어 붙인 텍스트(내보내기 본문). 저장된 화가 없으면 빈 문자열. */
    suspend fun seriesText(seriesKey: String): String

    /** 내보낼 파일 이름(`.txt` 포함). */
    fun suggestFileName(seriesTitle: String?, chapterCount: Int): String

    /** SAF로 고른 [uri]에 텍스트를 쓴다. */
    suspend fun writeText(uri: Uri, text: String)

    /** [from]부터 [count]화를 저장한다(최대 [MAX_BATCH]화). */
    fun startBatch(from: NovelChapterView, count: Int)

    fun cancelBatch()

    companion object {
        /** 한 번에 저장할 수 있는 최대 화 수(core의 `NovelBatchDownloader.MAX_COUNT`와 같다). */
        const val MAX_BATCH = 20
    }
}

/** core의 소설 API가 아직 연결되지 않았을 때 던진다. 화면은 "아직 연결 전" 안내로 바꾼다. */
class NovelNotReadyException : IllegalStateException("novel core not connected")

/** core 연동 전까지 쓰는 구현. 목록은 비어 있고, 추출·저장은 [NovelNotReadyException]. */
class PendingNovelService(context: Context) : NovelService {

    private val emptyLibrary = MutableStateFlow<List<NovelSeriesView>>(emptyList())
    private val noProgress = MutableStateFlow<NovelBatchProgress?>(null)

    override val library: StateFlow<List<NovelSeriesView>> = emptyLibrary.asStateFlow()
    override val progress: StateFlow<NovelBatchProgress?> = noProgress.asStateFlow()

    override suspend fun extract(url: String): NovelChapterView = throw NovelNotReadyException()

    override suspend fun loadSaved(url: String): NovelChapterView? = null

    override suspend fun save(chapter: NovelChapterView) = throw NovelNotReadyException()

    override suspend fun deleteChapter(seriesKey: String, url: String) = Unit

    override suspend fun deleteSeries(seriesKey: String) = Unit

    override suspend fun seriesText(seriesKey: String): String = ""

    override fun suggestFileName(seriesTitle: String?, chapterCount: Int): String =
        NovelExport.fileName(seriesTitle, chapterCount, fallback = "novel")

    override suspend fun writeText(uri: Uri, text: String) = throw NovelNotReadyException()

    override fun startBatch(from: NovelChapterView, count: Int) = Unit

    override fun cancelBatch() = Unit
}

/**
 * 지금 앱이 쓰는 소설 서비스.
 *
 * core가 `main`에 반영되면 여기 한 줄(`PendingNovelService(appContext)` → `CoreNovelService(appContext)`)만
 * 바꾸면 소설 탭·리더·내보내기가 그대로 동작한다. 화면 코드는 [NovelService]만 알고 있다.
 */
object NovelServices {

    @Volatile
    private var instance: NovelService? = null

    fun current(context: Context): NovelService {
        instance?.let { return it }
        return synchronized(this) {
            instance ?: PendingNovelService(context.applicationContext).also { instance = it }
        }
    }
}
