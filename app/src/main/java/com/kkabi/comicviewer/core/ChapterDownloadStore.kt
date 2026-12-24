package com.kkabi.comicviewer.core

import android.content.Context
import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.download.DownloadEngine
import com.kkabi.comicviewer.core.download.DownloadFailureReason
import com.kkabi.comicviewer.core.download.DownloadMessages
import com.kkabi.comicviewer.core.download.DownloadRequest
import com.kkabi.comicviewer.core.download.DownloadResult
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import com.kkabi.comicviewer.core.source.ComicUrls
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.coroutines.coroutineContext

/** 저장해 둔 화 하나의 요약. 보관함 화면에서 목록으로 보여 준다. */
data class DownloadedChapterSummary(
    val url: String,
    val title: String,
    val pageCount: Int,
    val savedAtMillis: Long,
    val totalBytes: Long,
    /** 이 화가 속한 작품명. 페이지에서 찾지 못했거나 예전 저장본이면 null. */
    val seriesTitle: String? = null,
    /** 이 화가 속한 작품을 구분하는 키. 없으면 null(읽을 때 주소로 짐작한다). */
    val seriesKey: String? = null
) {
    /** 이 화가 속한 작품(저장된 값이 없으면 제목·주소로 짐작한다). */
    fun series(): SeriesRef = SeriesInfo.resolve(title, url, seriesTitle, seriesKey)
}

/**
 * 화 하나를 받는 동안 이미지 진행을 알리는 콜백. `(지금까지 받은 장수, 이 화의 전체 장수)`.
 *
 * [ChapterDownloadStore.downloadChapterAndWait]·[ChapterBatchDownloader]가 "이 화에서 몇 장 중 몇 장"을
 * 화면에 보여 주는 데 쓴다. 받기 시작할 때 0장부터 시작해 한 장을 저장할 때마다 1씩 늘어난다.
 */
typealias ImageProgressListener = (done: Int, total: Int) -> Unit

/**
 * 화 하나의 저장이 실패한 이유와, 브라우저가 필요하면 그 안내 정보.
 *
 * [browser]가 있으면 화면(까바)이 「브라우저로 열기」 버튼을 띄우고, 사용자가 브라우저에서 통과한 뒤
 * 같은 화를 다시 저장하면 된다(엔진이 [com.kkabi.comicviewer.core.download.CookieBridge]로 세션을 쓴다).
 */
data class DownloadIssue(
    /** 화 주소. */
    val url: String,
    /** 사용자에게 그대로 보여 줄 문장. */
    val message: String,
    /** 실패 분류. */
    val reason: DownloadFailureReason,
    /** HTTP 상태(없으면 null). */
    val statusCode: Int? = null,
    /** 브라우저 흐름이 필요할 때만 채워진다. */
    val browser: BrowserChallenge? = null,
    /** P0-2 분류(원인·재시도 가능 여부·권장 대기·가려진 요약). */
    val viewerError: ViewerError? = null
) {
    /** 브라우저로 열어야 받을 수 있는 상태인지. */
    val needsBrowser: Boolean get() = browser != null
}

/** 화 저장이 실패했을 때 던진다. [message]는 사용자에게 그대로 보여 줄 수 있는 문장이다. */
private class DownloadFailed(message: String) : Exception(message)

/** 화 하나의 다운로드 진행 상태. */
sealed interface DownloadState {
    /** 받는 중이 아니고 저장된 것도 없는 상태. */
    data object Idle : DownloadState

    /** 받는 중. [completed]장 / [total]장. */
    data class Downloading(val completed: Int, val total: Int) : DownloadState

    /** 다 받아서 저장을 마쳤다. [totalBytes]는 저장한 이미지의 합계 크기. */
    data class Completed(val totalBytes: Long) : DownloadState

    /** 실패했거나 취소됐다. [message]는 사용자에게 그대로 보여 줄 수 있는 문장이다. */
    data class Failed(val message: String) : DownloadState
}

/**
 * 만화 한 화의 이미지를 앱 내부 저장소에 내려받아 두고, 나중에 인터넷 없이 연다.
 *
 * 저장 위치는 `filesDir/downloaded_chapters/{주소 해시}/`라서 별도 저장소 권한이 필요 없고,
 * 앱을 지우면 같이 지워진다. 한 화는 이렇게 저장된다.
 *
 * ```
 * downloaded_chapters/3f2a91c0d47b8e15/
 *   001.jpg, 002.jpg, ...   ← 이미지 원본
 *   meta.json               ← 제목·주소·이전/다음 화·이미지 목록·저장 시각
 * ```
 *
 * 받는 중에는 `{해시}.part-{작업번호}` 임시 폴더에 쓰고, 전부 성공했을 때만 본 폴더로 옮긴다.
 * 그래서 중간에 실패하거나 취소해도 반쯤 받은 화가 "저장됨"으로 보이지 않는다.
 * 임시 폴더 이름이 작업마다 달라서, 어떤 화의 저장을 취소한 직후 같은 화를 다시 저장해도
 * 취소된 옛 작업의 정리가 새 작업의 파일을 지우지 않는다. 받기 시작할 때 같은 화에 남아 있던
 * 옛 임시 폴더는 먼저 치운다(고아 폴더가 쌓이지 않게).
 *
 * 이미지 요청에는 [ComicImage.referer]와 [ComicExtractor.UA]를 반드시 함께 보낸다.
 * 대부분의 만화 사이트가 Referer가 없으면 이미지를 403으로 막기 때문이다.
 *
 * 이미지 한 장은 [engine]([DownloadEngine])이 받는다. 그래서 한 화의 이미지를 **동시에**(전역 8장·호스트 4장)
 * 받고, 일시적 실패는 지수 백오프로 다시 시도하며, HTML 오류 페이지·128바이트 미만 응답은 저장하지 않는다.
 * 차단 페이지(Cloudflare·캡차)를 만나면 화면이 「브라우저로 열기」를 띄울 수 있게 [issues]에 남긴다.
 *
 * 진행 상태는 [states], 저장된 화 목록은 [downloadedList]로 구독한다.
 * 둘 다 StateFlow라 Compose에서는 `collectAsState()`로 그대로 쓸 수 있다.
 *
 * ui에서는 `val downloads = ChapterDownloadStore(context)`처럼 하나 만들어 쓰고,
 * [ComicRepository]에 넘기면 [ComicRepository.loadChapter]가 저장본을 먼저 본다.
 *
 * 테스트나 다른 저장 위치가 필요하면 [File]을 받는 생성자를 쓴다(안드로이드 API를 타지 않는다).
 */
class ChapterDownloadStore(
    private val rootDir: File,
    private val client: OkHttpClient = defaultClient(),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    /** 사이트별 추출 규칙(Referer·동시성·동시 요청 간격). */
    private val registry: ComicSiteSourceRegistry = ComicSiteSourceRegistry.default(),
    engine: DownloadEngine? = null
) {

    /** 이미지 한 장을 받는 엔진(전역·호스트 동시성, 재시도, 응답 검증, 취소). */
    val engine: DownloadEngine = engine ?: DownloadEngine(httpClient = client)

    /** 앱 내부 저장소(`filesDir/downloaded_chapters`)를 쓰는 기본 생성자. */
    constructor(context: Context) : this(File(context.filesDir, DIR_NAME))

    /** 미리 만든 엔진을 쓰는 생성자(앱 전체 세마포어·쿠키 브리지를 공유할 때). */
    constructor(context: Context, engine: DownloadEngine) :
        this(File(context.filesDir, DIR_NAME), engine = engine)

    private val lock = Any()
    private val jobs = HashMap<String, Job>()

    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())

    /** 화 주소별 진행 상태. 받는 중이 아닌 화는 항목이 없을 수 있다(없으면 [DownloadState.Idle]). */
    val states: StateFlow<Map<String, DownloadState>> = _states.asStateFlow()

    private val _downloadedList = MutableStateFlow<List<DownloadedChapterSummary>>(emptyList())

    /** 저장해 둔 화 목록(최근에 받은 것부터). 앱을 다시 켜도 디스크에서 다시 읽어 채운다. */
    val downloadedList: StateFlow<List<DownloadedChapterSummary>> = _downloadedList.asStateFlow()

    private val _issues = MutableStateFlow<Map<String, DownloadIssue>>(emptyMap())

    /**
     * 화 주소별로 마지막 저장이 왜 실패했는지. 성공하면 지워진다.
     *
     * 화면(까바)은 여기서 [DownloadIssue.browser]를 보고 「브라우저로 열기」를 띄운다.
     * ([DownloadState.Failed]의 문장만으로는 브라우저가 필요한지 알 수 없어 따로 둔다.)
     */
    val issues: StateFlow<Map<String, DownloadIssue>> = _issues.asStateFlow()

    /** [url]의 실패 기록을 지운다(다시 시도하기 전·사용자가 안내를 닫을 때). */
    fun clearIssue(url: String) {
        val key = url.trim()
        if (key.isEmpty()) return
        synchronized(lock) {
            if (_issues.value.containsKey(key)) _issues.value = _issues.value - key
        }
    }

    init {
        refreshDownloadedList()
    }

    // ---------------------------------------------------------------- 받기

    /**
     * [chapter]의 이미지를 모두 내려받아 저장한다.
     *
     * 이미 받는 중인 화면 아무 것도 하지 않는다(같은 화를 두 번 눌러도 한 번만 받는다).
     * 받기는 [Dispatchers.IO]에서 돌고, 이 함수는 바로 돌아온다. 진행 상황은 [states]로 본다.
     *
     * [onImageProgress]를 넘기면 이미지 한 장을 저장할 때마다 `(받은 장수, 전체 장수)`로 불린다.
     * 여러 화를 이어서 받을 때([ChapterBatchDownloader]) "이 화에서 몇 장 중 몇 장"을 보여 주는 데 쓴다.
     * 같은 화를 이미 받는 중이라 새 작업을 걸지 않았으면 이 콜백은 불리지 않는다(먼저 건 작업의 콜백만 산다).
     */
    fun downloadChapter(
        chapter: ComicChapter,
        onImageProgress: ImageProgressListener? = null
    ) {
        startDownload(chapter, onImageProgress)
    }

    /**
     * [chapter]를 저장하고, 그 저장이 끝날 때까지 기다린다.
     *
     * 화를 여러 개 이어서 받을 때([ChapterBatchDownloader]) 한 화가 끝난 뒤 다음 화를 시작하는 데 쓴다.
     * 이미 그 화를 받는 중이면 그 작업이 끝나기를 기다린다.
     * [downloadChapter]와 저장 방식은 같고(임시 폴더·meta.json·진행 상태 모두 동일),
     * 이 함수만 저장이 끝날 때까지 돌아오지 않는다. 부른 코루틴이 취소되면 기다리기를 멈추지만,
     * 저장 작업 자체는 [cancelDownload]로 멈춰야 한다.
     *
     * [onImageProgress]를 넘기면 이미지 한 장을 저장할 때마다 `(받은 장수, 전체 장수)`로 불린다.
     * 화 단위 진행만으로는 알 수 없는 "이 화에서 몇 장 남았는지"를 화면에 보여 주는 데 쓴다.
     *
     * @return 저장이 끝나 저장본이 있으면 true, 실패했거나 취소됐으면 false.
     */
    suspend fun downloadChapterAndWait(
        chapter: ComicChapter,
        onImageProgress: ImageProgressListener? = null
    ): Boolean {
        val key = chapter.url.trim()
        val job = startDownload(chapter, onImageProgress) ?: return isDownloaded(key)
        job.join()
        return isDownloaded(key)
    }

    /**
     * [chapter]의 저장 작업을 걸고 그 작업을 돌려준다(이미 받는 중이면 그 작업).
     * 걸 수 없으면(주소가 비었거나 이미지가 없으면) null.
     * [onImageProgress]는 새 작업을 걸었을 때만 그 작업에 붙는다(이미 받는 중이면 무시된다).
     */
    private fun startDownload(chapter: ComicChapter, onImageProgress: ImageProgressListener?): Job? {
        val url = chapter.url.trim()
        if (url.isEmpty()) return null
        if (chapter.images.isEmpty()) {
            synchronized(lock) { jobs.remove(url)?.cancel() }
            setState(url, DownloadState.Failed("저장할 이미지가 없어요."))
            return null
        }
        synchronized(lock) {
            val running = jobs[url]
            if (running != null && running.isActive) return running
            if (_issues.value.containsKey(url)) _issues.value = _issues.value - url
            setState(url, DownloadState.Downloading(0, chapter.images.size))
            val job = scope.launch { runDownload(chapter, url, onImageProgress) }
            jobs[url] = job
            return job
        }
    }

    /** 받기를 멈춘다. 반쯤 받은 임시 파일은 지운다. 받는 중이 아니면 아무 것도 하지 않는다. */
    fun cancelDownload(url: String) {
        val key = url.trim()
        if (key.isEmpty()) return
        val job = synchronized(lock) {
            val running = jobs.remove(key)
            if (running != null) setState(key, DownloadState.Idle)
            running
        }
        // 임시 폴더는 취소된 작업이 스스로 지운다(쓰는 도중에 지우면 다시 생긴다).
        job?.cancel()
    }

    // ---------------------------------------------------------------- 읽기

    /**
     * 저장해 둔 화를 [ComicChapter]로 돌려준다. 저장된 것이 없으면 null.
     *
     * 이미지는 `file:///...` 주소의 [ComicImage]로 담아 주므로, ui의 Coil이 네트워크 없이 그대로 읽는다.
     * [referer]는 저장할 때 쓰인 값을 그대로 보존한다.
     */
    fun loadDownloadedChapter(url: String): ComicChapter? {
        val key = url.trim()
        if (key.isEmpty()) return null
        return runCatching {
            val dir = chapterDir(key)
            val metaFile = File(dir, META_NAME)
            if (!metaFile.isFile) return@runCatching null
            val meta = ChapterMeta.fromJson(metaFile.readText(Charsets.UTF_8)) ?: return@runCatching null
            val series = meta.series()

            val images = meta.images.mapNotNull { item ->
                val file = File(dir, item.file)
                if (!file.isFile || file.length() <= 0L) return@mapNotNull null
                ComicImage(file.toURI().toString(), item.referer.ifBlank { meta.url })
            }
            if (images.isEmpty()) return@runCatching null

            ComicChapter(
                title = meta.title.ifBlank { key },
                url = meta.url.ifBlank { key },
                prevUrl = meta.prevUrl,
                nextUrl = meta.nextUrl,
                images = images,
                seriesTitle = series.title,
                seriesKey = series.key
            )
        }.getOrNull()
    }

    /** [url]의 화를 다 받아 두었는지. 받는 중이거나 실패한 것은 false. */
    fun isDownloaded(url: String): Boolean {
        val key = url.trim()
        if (key.isEmpty()) return false
        return runCatching { File(chapterDir(key), META_NAME).isFile }.getOrDefault(false)
    }

    /**
     * 저장된 화의 이미지 파일 목록(저장할 때 정한 `001.jpg` 순서 그대로).
     *
     * 공유 내보내기(ZIP)가 원본 파일을 그대로 흘려보내는 데 쓴다. 저장본이 없거나 이미지가 모두
     * 사라졌으면 빈 목록이고, 일부만 남았으면 남은 것만 순서대로 돌려준다(반쯤 지운 폴더 방어).
     */
    fun savedImageFiles(url: String): List<File> {
        val key = url.trim()
        if (key.isEmpty()) return emptyList()
        return runCatching {
            val dir = chapterDir(key)
            val metaFile = File(dir, META_NAME)
            if (!metaFile.isFile) return@runCatching emptyList()
            val meta = ChapterMeta.fromJson(metaFile.readText(Charsets.UTF_8)) ?: return@runCatching emptyList()
            meta.images.mapNotNull { item ->
                File(dir, item.file).takeIf { file -> file.isFile && file.length() > 0L }
            }
        }.getOrDefault(emptyList())
    }

    /** 저장된 화의 제목. 저장본이 없으면 주소를 그대로 돌려준다(공유 파일 이름에 쓴다). */
    fun savedChapterTitle(url: String): String {
        val key = url.trim()
        if (key.isEmpty()) return url
        return runCatching {
            val metaFile = File(chapterDir(key), META_NAME)
            if (!metaFile.isFile) return@runCatching null
            ChapterMeta.fromJson(metaFile.readText(Charsets.UTF_8))?.title?.takeIf { it.isNotBlank() }
        }.getOrNull() ?: key
    }

    /** 저장해 둔 화를 지운다. 받는 중이면 먼저 멈춘다. */
    fun deleteChapter(url: String) {
        val key = url.trim()
        if (key.isEmpty()) return
        val job = synchronized(lock) { jobs.remove(key) }
        job?.cancel()
        deleteRecursively(chapterDir(key))
        purgeTempDirs(key)
        synchronized(lock) { _states.value = _states.value - key }
        refreshDownloadedList()
    }

    /**
     * 저장해 둔 화 여러 개를 한 번에 지운다(작품 폴더 삭제). 받는 중이면 먼저 멈춘다.
     * 중간에 하나가 실패해도 나머지는 계속 지우고 마지막에 목록을 한 번만 새로 읽는다.
     */
    fun deleteChapters(urls: List<String>) {
        var changed = false
        for (url in urls.distinct()) {
            val key = url.trim()
            if (key.isEmpty()) continue
            val job = synchronized(lock) { jobs.remove(key) }
            job?.cancel()
            deleteRecursively(chapterDir(key))
            purgeTempDirs(key)
            synchronized(lock) { _states.value = _states.value - key }
            changed = true
        }
        if (changed) refreshDownloadedList()
    }

    // ---------------------------------------------------------------- 내부

    private suspend fun runDownload(
        chapter: ComicChapter,
        url: String,
        onImageProgress: ImageProgressListener? = null
    ) {
        // 이 작업이 어떤 코루틴인지 기억해 둔다. 취소된 옛 작업이 늦게 끝나면서
        // 같은 화의 새 작업 상태·등록을 건드리지 않게 하려면 필요하다.
        val self = coroutineContext[Job]
        val tempDir = newTempDirFor(url)
        try {
            // 취소된 옛 작업이 남긴 임시 폴더를 먼저 치운다(내 폴더는 건드리지 않는다).
            purgeTempDirs(url, keep = tempDir)
            if (!tempDir.mkdirs() && !tempDir.isDirectory) {
                throw IOException("저장 폴더를 만들지 못했어요.")
            }

            // 이미지는 엔진이 동시에(전역·호스트 상한 안에서) 받는다. 파일은 임시 폴더에 바로 쓰고,
            // 한 장이 실패하면 이 화 전체를 실패로 끝낸다(반쯤 받은 화를 저장본으로 남기지 않는다).
            val (metaImages, totalBytes) = downloadImages(chapter, tempDir, url, self, onImageProgress)

            coroutineContext.ensureActive()

            val series = chapter.series()
            val meta = ChapterMeta(
                url = chapter.url,
                title = chapter.title,
                prevUrl = chapter.prevUrl,
                nextUrl = chapter.nextUrl,
                savedAtMillis = System.currentTimeMillis(),
                totalBytes = totalBytes,
                images = metaImages,
                seriesTitle = series.title,
                seriesKey = series.key
            )
            File(tempDir, META_NAME).writeText(meta.toJson(), Charsets.UTF_8)

            // 다 받은 것만 본 폴더로 옮긴다. 같은 화를 다시 받았으면 옛 저장본을 대체한다.
            // 옮기기 전에 내가 아직 이 화의 현재 작업인지 다시 본다(취소 직후 다시 눌렀으면 내 결과는 버린다).
            val target = chapterDir(url)
            synchronized(lock) {
                throwIfSuperseded(url, self)
                deleteRecursively(target)
                if (!tempDir.renameTo(target)) {
                    tempDir.copyRecursively(target, overwrite = true)
                    deleteRecursively(tempDir)
                }
            }

            refreshDownloadedList()
            setStateFrom(url, self, DownloadState.Completed(totalBytes))
        } catch (cancelled: CancellationException) {
            deleteRecursively(tempDir)
            setStateFrom(url, self, DownloadState.Idle)
            throw cancelled
        } catch (error: Exception) {
            deleteRecursively(tempDir)
            val message = error.message?.takeIf { it.isNotBlank() } ?: "다운로드에 실패했어요."
            setStateFrom(url, self, DownloadState.Failed(message))
        } finally {
            synchronized(lock) {
                // 이미 같은 화의 새 작업이 등록돼 있으면 그 등록은 내 것이 아니다(내리지 않는다).
                if (self == null || jobs[url] === self) jobs.remove(url)
            }
        }
    }

    /**
     * 이 작업이 같은 화의 새 저장에게 자리를 내줬으면 취소로 끝낸다.
     * 파일을 더 쓰거나 저장본을 바꾸면 새 작업의 결과를 덮어쓸 수 있기 때문이다.
     */
    private fun throwIfSuperseded(url: String, self: Job?) {
        val superseded = synchronized(lock) {
            val current = jobs[url]
            self != null && current != null && current !== self
        }
        if (superseded) throw CancellationException("같은 화를 다시 저장해 이 작업은 버렸어요.")
    }

    /**
     * 이 화의 이미지를 [DownloadEngine]으로 내려받아 임시 폴더에 쓰고, meta.json에 적을 목록과 전체 바이트를 돌려준다.
     *
     * 엔진이 전역 8장·호스트 4장(설정값) 안에서 동시에 받으므로 순차 저장보다 3~4배 빠르다.
     * 사이트별 동시성·초당 요청 수는 [registry]가 고른 소스의 값을 쓴다.
     * 한 장이라도 영구 실패하면 [DownloadFailed]로 이 화 전체를 실패시킨다(다른 장은 취소된다).
     */
    private suspend fun downloadImages(
        chapter: ComicChapter,
        tempDir: File,
        url: String,
        self: Job?,
        onImageProgress: ImageProgressListener?
    ): Pair<List<MetaImage>, Long> = coroutineScope {
        val images = chapter.images
        if (images.isEmpty()) throw DownloadFailed("저장할 이미지가 없어요.")

        val source = registry.forUrl(chapter.url)
        val siteRequest = source.buildRequest(chapter.url)
        val requirement = source.browserRequirement()
        val hostConcurrency = source.maxConcurrent
        val sourceInterval = if (source.maxPerSecond > 0.0) {
            (1000.0 / source.maxPerSecond).toLong().coerceAtLeast(0L)
        } else {
            0L
        }

        val meta = AtomicReferenceArray<MetaImage?>(images.size)
        val sizes = AtomicLongArray(images.size)
        val progressLock = Any()
        var completed = 0

        val tasks = images.mapIndexed { index, image ->
            async {
                coroutineContext.ensureActive()
                throwIfSuperseded(url, self)
                val name = imageFileName(index, image.url)
                val target = File(tempDir, name)
                val result = engine.download(
                    DownloadRequest(
                        url = image.url,
                        referer = image.referer.ifBlank { chapter.url },
                        // 소스가 만든 헤더에 이 장의 Referer를 확정해 넣는다(추출 당시 페이지 주소).
                        headers = siteRequest.headers + ("Referer" to image.referer.ifBlank { chapter.url }),
                        hostConcurrency = hostConcurrency,
                        minIntervalMillis = sourceInterval,
                        challengeMarkers = requirement.challengeMarkers,
                        target = target,
                        label = chapter.title,
                        // 쿠키는 소스가 허용한 도메인에만 보낸다(모든 사이트에 무조건 보내지 않는다).
                        cookieDomains = source.allowedCookieDomains(chapter.url)
                    )
                )
                when (result) {
                    is DownloadResult.Success -> {
                        meta.set(index, MetaImage(name, image.referer))
                        sizes.set(index, result.size)
                        val done = synchronized(progressLock) {
                            completed += 1
                            completed
                        }
                        setStateFrom(url, self, DownloadState.Downloading(done, images.size))
                        notifyImages(url, self, onImageProgress, done, images.size)
                    }

                    is DownloadResult.Cancelled -> throw CancellationException("이미지 저장이 취소됐어요.")

                    is DownloadResult.NeedsBrowser -> {
                        recordIssue(url, self, result, chapter.url)
                        throw DownloadFailed(DownloadMessages.of(result) ?: "브라우저로 한 번 열어 주세요.")
                    }

                    else -> {
                        recordIssue(url, self, result, chapter.url)
                        throw DownloadFailed(DownloadMessages.of(result) ?: "이미지를 받지 못했어요.")
                    }
                }
            }
        }
        tasks.awaitAll()

        val ordered = ArrayList<MetaImage>(images.size)
        var totalBytes = 0L
        for (index in images.indices) {
            val item = meta.get(index) ?: throw DownloadFailed("이미지를 모두 받지 못했어요.")
            ordered.add(item)
            totalBytes += sizes.get(index)
        }
        ordered to totalBytes
    }

    /**
     * 실패 이유를 [issues]에 남긴다. 취소된 옛 작업이 늦게 끝나면서 새 작업의 기록을 덮어쓰지 않게
     * [self]가 아직 이 화의 현재 작업일 때만 쓴다.
     */
    private fun recordIssue(
        url: String,
        self: Job?,
        result: DownloadResult,
        chapterUrl: String
    ) {
        synchronized(lock) {
            val current = jobs[url]
            if (self != null && current != null && current !== self) return
            val browser = (result as? DownloadResult.NeedsBrowser)?.let { challenge ->
                BrowserChallenge(
                    chapterUrl = chapterUrl,
                    imageUrl = challenge.originalUrl,
                    host = challenge.host,
                    reason = challenge.reason,
                    retryToken = challenge.retryToken
                )
            }
            val issue = DownloadIssue(
                url = url,
                message = DownloadMessages.of(result) ?: "이미지를 받지 못했어요.",
                reason = when (result) {
                    is DownloadResult.NeedsBrowser -> DownloadFailureReason.NEEDS_BROWSER
                    is DownloadResult.PermanentError -> result.reason
                    is DownloadResult.RetryableError -> result.reason
                    else -> DownloadFailureReason.UNKNOWN
                },
                statusCode = when (result) {
                    is DownloadResult.NeedsBrowser -> result.statusCode
                    is DownloadResult.PermanentError -> result.statusCode
                    is DownloadResult.RetryableError -> result.statusCode
                    else -> null
                },
                browser = browser,
                viewerError = ErrorClassifier.fromDownloadResult(result, chapterUrl)
            )
            _issues.value = _issues.value + (url to issue)
        }
    }

    private fun setState(url: String, state: DownloadState) {
        synchronized(lock) { applyStateLocked(url, state) }
    }

    /**
     * 이미지 진행을 [listener]에게 알린다.
     *
     * 지금 이 화의 작업이 [self]일 때만 부르고, 취소된 옛 작업이 늦게 끝나면서 새 작업의 진행을
     * 엉뚱한 숫자로 덮어쓰지 않게 한다. 리스너에서 난 오류는 저장을 망치지 않도록 삼킨다.
     * 리스너는 저장 쪽 잠금을 잡지 않은 채로 부른다(리스너가 다른 잠금을 잡아도 막히지 않게).
     */
    private fun notifyImages(
        url: String,
        self: Job?,
        listener: ImageProgressListener?,
        done: Int,
        total: Int
    ) {
        if (listener == null || self == null) return
        val superseded = synchronized(lock) {
            val running = jobs[url]
            running != null && running !== self
        }
        if (superseded) return
        runCatching { listener(done, total) }
    }

    /**
     * [self]가 아직 이 화의 현재 작업일 때만 상태를 바꾼다.
     * 취소된 옛 작업이 늦게 끝나면서 같은 화의 새 작업 진행 상태를 덮어쓰지 않게 한다.
     */
    private fun setStateFrom(url: String, self: Job?, state: DownloadState) {
        synchronized(lock) {
            val current = jobs[url]
            if (self != null && current != null && current !== self) return
            applyStateLocked(url, state)
        }
    }

    /** [lock]을 잡은 채로 [states]를 바꾼다. */
    private fun applyStateLocked(url: String, state: DownloadState) {
        val next = HashMap(_states.value)
        if (state == DownloadState.Idle) next.remove(url) else next[url] = state
        _states.value = next
    }

    /** 디스크를 다시 훑어 [downloadedList]를 채운다. 저장본이 있으면 상태도 Completed로 맞춘다. */
    private fun refreshDownloadedList() {
        val summaries = runCatching {
            if (!rootDir.isDirectory) return@runCatching emptyList<DownloadedChapterSummary>()
            rootDir.listFiles().orEmpty()
                .filter { it.isDirectory && !isTempDirName(it.name) }
                .mapNotNull { dir ->
                    val metaFile = File(dir, META_NAME)
                    if (!metaFile.isFile) return@mapNotNull null
                    val meta = runCatching {
                        ChapterMeta.fromJson(metaFile.readText(Charsets.UTF_8))
                    }.getOrNull() ?: return@mapNotNull null
                    DownloadedChapterSummary(
                        url = meta.url,
                        title = meta.title,
                        pageCount = meta.images.size,
                        savedAtMillis = meta.savedAtMillis,
                        totalBytes = meta.totalBytes,
                        seriesTitle = meta.series().title,
                        seriesKey = meta.series().key
                    )
                }
                .sortedByDescending { it.savedAtMillis }
        }.getOrDefault(emptyList())

        synchronized(lock) {
            _downloadedList.value = summaries
            if (summaries.isNotEmpty()) {
                val next = HashMap(_states.value)
                for (summary in summaries) {
                    if (next[summary.url] == null) {
                        next[summary.url] = DownloadState.Completed(summary.totalBytes)
                    }
                }
                _states.value = next
            }
        }
    }

    private fun chapterDir(url: String): File = File(rootDir, hashPrefix(url))

    /**
     * 이번 작업만의 임시 폴더. 작업마다 이름이 달라서 옛 작업의 정리가 새 작업 파일을 지우지 않는다.
     */
    private fun newTempDirFor(url: String): File =
        File(rootDir, hashPrefix(url) + TEMP_SUFFIX + "-" + UUID.randomUUID().toString().replace("-", "").take(8))

    /** [url]의 화에 속한 임시 폴더들(받는 중이거나 받다 만 것). */
    private fun tempDirsFor(url: String): List<File> {
        val prefix = hashPrefix(url) + TEMP_SUFFIX
        return rootDir.listFiles().orEmpty().filter { it.isDirectory && it.name.startsWith(prefix) }
    }

    /** [url]의 임시 폴더 중 [keep]만 남기고 지운다. 저장을 시작할 때 옛 잔여 폴더를 치우는 데 쓴다. */
    private fun purgeTempDirs(url: String, keep: File? = null) {
        for (dir in tempDirsFor(url)) {
            if (keep != null && dir.absolutePath == keep.absolutePath) continue
            deleteRecursively(dir)
        }
    }

    private fun isTempDirName(name: String): Boolean = name.contains(TEMP_SUFFIX)

    private fun hashPrefix(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.trim().toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (byte in digest) hex.append("%02x".format(byte.toInt() and 0xFF))
        return hex.substring(0, HASH_CHARS)
    }

    private fun imageFileName(index: Int, imageUrl: String): String {
        val path = imageUrl.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('/', "").substringAfterLast('.', "").lowercase()
        val safeExt = if (ext in IMAGE_EXTENSIONS) ext else "jpg"
        return "%03d.%s".format(index + 1, safeExt)
    }

    private fun deleteRecursively(target: File) {
        runCatching {
            if (target.exists()) target.deleteRecursively()
        }
    }

    /** meta.json에 적는 이미지 한 장. [file]은 화 폴더 안의 파일 이름이다. */
    private data class MetaImage(val file: String, val referer: String)

    /** meta.json의 내용. */
    private data class ChapterMeta(
        val url: String,
        val title: String,
        val prevUrl: String?,
        val nextUrl: String?,
        val savedAtMillis: Long,
        val totalBytes: Long,
        val images: List<MetaImage>,
        /** 작품 정보(형식 2에서 추가). 예전 파일에는 없어서 null이고, 읽을 때 제목·주소로 짐작한다. */
        val seriesTitle: String? = null,
        val seriesKey: String? = null
    ) {
        /** 이 화의 작품 정보. 저장된 값이 없으면(형식 1 파일) 제목·주소로 짐작한다. */
        fun series(): SeriesRef = SeriesInfo.resolve(title, url, seriesTitle, seriesKey)

        fun toJson(): String = buildString {
            append("{\n")
            append("  \"version\": ").append(META_JSON_VERSION).append(",\n")
            append("  \"url\": ").append(jsonQuote(url)).append(",\n")
            append("  \"title\": ").append(jsonQuote(title)).append(",\n")
            append("  \"prevUrl\": ").append(jsonQuoteOrNull(prevUrl)).append(",\n")
            append("  \"nextUrl\": ").append(jsonQuoteOrNull(nextUrl)).append(",\n")
            append("  \"seriesTitle\": ").append(jsonQuoteOrNull(seriesTitle)).append(",\n")
            append("  \"seriesKey\": ").append(jsonQuoteOrNull(seriesKey)).append(",\n")
            append("  \"savedAtMillis\": ").append(savedAtMillis).append(",\n")
            append("  \"totalBytes\": ").append(totalBytes).append(",\n")
            append("  \"images\": [")
            append(
                images.joinToString(", ") { item ->
                    "{\"file\": ${jsonQuote(item.file)}, \"referer\": ${jsonQuote(item.referer)}}"
                }
            )
            append("]\n")
            append("}\n")
        }

        companion object {
            fun fromJson(text: String): ChapterMeta? {
                val root = runCatching { MiniJson.parse(text) }.getOrNull() as? Map<*, *> ?: return null
                val images = (root["images"] as? List<*>).orEmpty().mapNotNull { item ->
                    val map = item as? Map<*, *> ?: return@mapNotNull null
                    val file = map["file"] as? String ?: return@mapNotNull null
                    if (file.isBlank()) return@mapNotNull null
                    MetaImage(file = file, referer = map["referer"] as? String ?: "")
                }
                return ChapterMeta(
                    url = root["url"] as? String ?: "",
                    title = root["title"] as? String ?: "",
                    prevUrl = (root["prevUrl"] as? String)?.takeIf { it.isNotBlank() },
                    nextUrl = (root["nextUrl"] as? String)?.takeIf { it.isNotBlank() },
                    savedAtMillis = (root["savedAtMillis"] as? Number)?.toLong() ?: 0L,
                    totalBytes = (root["totalBytes"] as? Number)?.toLong() ?: 0L,
                    images = images,
                    // 형식 1 파일에는 이 두 값이 없다 — 없는 것이 정상이고, 읽을 때 짐작한다.
                    seriesTitle = (root["seriesTitle"] as? String)?.takeIf { it.isNotBlank() },
                    seriesKey = (root["seriesKey"] as? String)?.takeIf { it.isNotBlank() }
                )
            }
        }
    }

    companion object {
        /** 앱 내부 저장소에서 저장본을 두는 폴더 이름. */
        const val DIR_NAME = "downloaded_chapters"

        /** 화 폴더 안의 정보 파일 이름. */
        const val META_NAME = "meta.json"

        /** 받는 중인 임시 폴더에 붙는 꼬리표(`{해시}.part-{작업번호}`). */
        private const val TEMP_SUFFIX = ".part"

        /** 주소 해시에서 폴더 이름으로 쓰는 앞자리 수(64비트라 겹치지 않는다). */
        private const val HASH_CHARS = 16

        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")

        /** 이미지를 받는 클라이언트(엔진과 같은 기본값). */
        fun defaultClient(): OkHttpClient = DownloadEngine.defaultClient()

    }
}

/** meta.json 형식 번호. 2: 작품 정보(seriesTitle·seriesKey) 추가. 1은 그 값이 없고, 읽을 때 짐작한다. */
private const val META_JSON_VERSION = 2

/** JSON 문자열 하나를 따옴표로 감싼다. */
private fun jsonQuote(value: String): String {
    val out = StringBuilder(value.length + 2)
    out.append('"')
    for (c in value) {
        when (c) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            '\b' -> out.append("\\b")
            '\u000C' -> out.append("\\f")
            else -> if (c < ' ') out.append("\\u%04x".format(c.code)) else out.append(c)
        }
    }
    out.append('"')
    return out.toString()
}

/** 비어 있는 주소는 null로 쓴다(JSON null). */
private fun jsonQuoteOrNull(value: String?): String =
    if (value.isNullOrBlank()) "null" else jsonQuote(value)

/**
 * `org.json`을 쓰지 않는 아주 작은 JSON 읽기.
 *
 * 단위 테스트(`testDebugUnitTest`)에서는 안드로이드의 `org.json`이 껍데기라 호출하면 예외가 난다.
 * meta.json은 우리가 쓴 것만 다시 읽으면 되므로, 객체·배열·문자열·숫자·true/false/null만 다루는
 * 최소 파서를 두어 JVM 테스트에서도 그대로 돌게 한다.
 */
private object MiniJson {

    fun parse(text: String): Any? = Parser(text).value()

    private class Parser(private val text: String) {
        private var index = 0

        fun value(): Any? {
            skipWhitespace()
            if (index >= text.length) throw IllegalArgumentException("JSON이 비어 있어요.")
            return when (val c = text[index]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { expectWord("true"); true }
                'f' -> { expectWord("false"); false }
                'n' -> { expectWord("null"); null }
                else -> {
                    if (c == '-' || c.isDigit()) readNumber()
                    else throw IllegalArgumentException("JSON 형식이 아니에요: $c")
                }
            }
        }

        private fun readObject(): Map<String, Any?> {
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') { index++; return map }
            while (true) {
                skipWhitespace()
                val key = readString()
                skipWhitespace()
                expect(':')
                map[key] = value()
                skipWhitespace()
                when (val c = next()) {
                    ',' -> continue
                    '}' -> return map
                    else -> throw IllegalArgumentException("JSON 객체가 닫히지 않았어요: $c")
                }
            }
        }

        private fun readArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') { index++; return list }
            while (true) {
                list.add(value())
                skipWhitespace()
                when (val c = next()) {
                    ',' -> continue
                    ']' -> return list
                    else -> throw IllegalArgumentException("JSON 배열이 닫히지 않았어요: $c")
                }
            }
        }

        private fun readString(): String {
            expect('"')
            val out = StringBuilder()
            while (true) {
                if (index >= text.length) throw IllegalArgumentException("JSON 문자열이 닫히지 않았어요.")
                when (val c = text[index++]) {
                    '"' -> return out.toString()
                    '\\' -> {
                        if (index >= text.length) throw IllegalArgumentException("JSON 이스케이프가 잘렸어요.")
                        when (val escaped = text[index++]) {
                            '"' -> out.append('"')
                            '\\' -> out.append('\\')
                            '/' -> out.append('/')
                            'b' -> out.append('\b')
                            'f' -> out.append('\u000C')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (index + 4 > text.length) throw IllegalArgumentException("JSON 유니코드가 잘렸어요.")
                                val hex = text.substring(index, index + 4)
                                index += 4
                                out.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("모르는 JSON 이스케이프: $escaped")
                        }
                    }
                    else -> out.append(c)
                }
            }
        }

        private fun readNumber(): Number {
            val start = index
            if (peek() == '-') index++
            while (index < text.length && text[index].isDigit()) index++
            var isFloat = false
            if (index < text.length && text[index] == '.') {
                isFloat = true
                index++
                while (index < text.length && text[index].isDigit()) index++
            }
            if (index < text.length && (text[index] == 'e' || text[index] == 'E')) {
                isFloat = true
                index++
                if (index < text.length && (text[index] == '+' || text[index] == '-')) index++
                while (index < text.length && text[index].isDigit()) index++
            }
            val raw = text.substring(start, index)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }

        private fun expectWord(word: String) {
            if (!text.startsWith(word, index)) throw IllegalArgumentException("JSON 값이 아니에요: $word")
            index += word.length
        }

        private fun expect(c: Char) {
            skipWhitespace()
            if (index >= text.length || text[index] != c) {
                throw IllegalArgumentException("JSON에서 '$c'를 기대했어요.")
            }
            index++
        }

        private fun next(): Char {
            if (index >= text.length) throw IllegalArgumentException("JSON이 일찍 끝났어요.")
            return text[index++]
        }

        private fun peek(): Char? = if (index < text.length) text[index] else null

        private fun skipWhitespace() {
            while (index < text.length && text[index].isWhitespace()) index++
        }
    }
}
