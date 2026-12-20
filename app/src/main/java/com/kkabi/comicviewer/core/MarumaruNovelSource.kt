package com.kkabi.comicviewer.core

import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.RetryPolicy
import com.kkabi.comicviewer.localapi.ApiSettings
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.NavigableMap
import java.util.TreeMap

/**
 * 사이트 API로 화를 여는 소스(서버 HTML에 본문이 없는 SPA 사이트용).
 *
 * [NovelRepository]는 화 주소의 호스트가 이 소스에 해당하면 [NovelExtractor]의 HTML 추출보다 먼저 이 소스를 쓴다.
 * 실패하면 기존 HTML 추출로 넘어가므로, 이 소스가 없어도 앱의 다른 동작은 그대로다.
 *
 * 구현체는 [MarumaruNovelSource] 하나다(마루마루).
 */
interface NovelSiteSource {

    /** [host](소문자)의 화를 이 소스로 열 수 있는지. */
    fun handles(host: String): Boolean

    /**
     * [url]의 화를 연다. 네트워크 작업이므로 IO 스레드에서 부른다.
     *
     * 실패는 [NovelExtractException]으로 알리고, 그 `message`는 사용자에게 그대로 보여 줄 수 있는 한국어 문장이다.
     *
     * @param savedEpisodeIds 저장해 둔 회차 목록(회차 번호 → 사이트 회차 id). 목록을 다시 받지 않는 데 쓴다.
     */
    fun load(url: String, savedEpisodeIds: Map<Int, String> = emptyMap()): NovelChapter
}

/**
 * 받아 둔 회차 목록(회차 번호 → 회차 id)을 돌려줄 수 있는 사이트 소스.
 *
 * [NovelRepository]는 이 소스로 화를 열거나 저장한 뒤 [episodeIndex]를 [NovelStore]에 남겨,
 * 다음 실행에서 회차 목록을 다시 받지 않게 한다(마루마루는 200화 목록이 100건씩 3번에 나뉘어 온다).
 */
interface NovelEpisodeIndexSource : NovelSiteSource {

    /** [url]이 속한 작품의 회차 목록. 아직 받아 둔 것이 없으면 빈 맵. */
    fun episodeIndex(url: String): Map<Int, String>
}

/** 사이트 API 요청 하나(주소 + 헤더). */
data class SiteHttpRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

/** 사이트 API 응답. [body]는 UTF-8로 읽은 본문, [headers]는 응답 헤더(이름 대소문자 보존, 없으면 빈 맵). */
data class SiteHttpResponse(
    val code: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap()
)

/**
 * 사이트 API 호출 통로. 단위 테스트는 이 자리에 가짜 구현을 넣어 네트워크를 타지 않는다.
 *
 * 연결·읽기 오류는 [IOException]으로 던지면 소스가 [MarumaruNovelSource]의 규칙대로 다시 시도한다.
 */
fun interface SiteHttp {
    fun get(request: SiteHttpRequest): SiteHttpResponse
}

/** [SiteHttp]를 OkHttp로 구현한 것. [NovelExtractor]와 같은 클라이언트(타임아웃·재연결)를 쓴다. */
class OkHttpSiteHttp(private val client: OkHttpClient) : SiteHttp {

    override fun get(request: SiteHttpRequest): SiteHttpResponse {
        val builder = Request.Builder().url(request.url)
        for ((name, value) in request.headers) builder.header(name, value)
        client.newCall(builder.build()).execute().use { response ->
            val bytes = response.body?.bytes() ?: ByteArray(0)
            val headers = LinkedHashMap<String, String>()
            for (name in response.headers.names()) headers[name] = response.header(name).orEmpty()
            return SiteHttpResponse(response.code, String(bytes, Charsets.UTF_8), headers)
        }
    }
}

/**
 * 마루마루(marumaru) 소설 전용 소스.
 *
 * 이 사이트는 화면이 자바스크립트로 그려지는 SPA라 서버 HTML에 본문이 없다([NovelExtractor]로는
 * "이 사이트는 자동 추출을 지원하지 않아요."로 끝난다). 대신 사이트가 쓰는 공개 JSON API와 본문 텍스트 파일이 있어
 * 그 경로로 열면 앱에서 바로 읽고 묶음 저장까지 된다.
 *
 * ```
 * 회차 목록  GET https://marumaru118.com/api/works/{workId}/episodes?page=0&size=300   (size 상한 100 → page 0,1,2…)
 * 작품 정보  GET https://marumaru118.com/api/works/{workId}                          (work.title)
 * 회차 정보  GET https://api.storagewebtoon.store/api/v1/reader/A2/episodes/{episodeId}  (item.title·item.embed_url)
 * 본문       GET {embed_url}                                                          (UTF-8 평문, 줄바꿈이 문단)
 * 회차 주소  https://marumaru118.com/novel/{workId}/{episodeId}
 * ```
 *
 * - **주소 적용**: 요청 주소·Referer·회차 주소는 `ApiSettings`(설정 시트에서 바꾸는 소설 사이트·회차 API 주소)를 따른다.
 *   기본 소설 사이트는 `https://marumaru118.com`이고, `marumaru114.com`·`marumaru115.com` 같은 다른 숫자 도메인 링크도 계속 인식한다.
 *   (저장 키·이어보기 주소가 실행마다 달라지지 않게).
 * - **이전/다음 화**: 사이트 응답에 링크가 없어 회차 **번호 순서의 이웃**으로 만든다. 그래야 기존 묶음 저장
 *   (5·10·20·50·100화)이 [NovelChapter.nextUrl]을 따라가며 동작한다.
 * - **회차 목록 캐시**: 목록은 100건씩 3번(200화)이라 매번 받으면 느리다. 작품별로 메모리에 캐시하고,
 *   [NovelRepository]가 저장해 둔 목록(작품 폴더의 `_series.json`)을 [load]에 넘겨 주면 그것부터 쓴다.
 * - **재시도**: [NovelExtractor]와 같은 규칙(연결·읽기 오류와 502/503/504는 최대 2번 더, 4xx는 곧바로 실패).
 * - **실패 문장**: 본문이 비었거나 60자 미만이면 기존 추출기와 같은 안내 문장으로 실패한다.
 *
 * 네트워크 작업이므로 IO 스레드에서 부른다(저장·읽기는 [NovelRepository]가 IO로 감싼다).
 *
 * ```kotlin
 * val source = MarumaruNovelSource()
 * val chapter = source.load("https://marumaru118.com/novel/48744/2383247")
 * chapter.title        // "1화 찢어진 하늘 그리고 버려진 반지"
 * chapter.seriesTitle  // "버그로 각성 첫날 세계 최강 헌터"
 * chapter.paragraphs   // 95개
 * chapter.nextUrl      // https://marumaru118.com/novel/48744/2383240
 * ```
 */
class MarumaruNovelSource(
    private val http: SiteHttp = OkHttpSiteHttp(NovelExtractor.defaultClient()),
    private val retryDelayMillis: Long = RETRY_DELAY_MS,
    private val cacheTtlMillis: Long = CACHE_TTL_MS,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    /** P0-2 재시도 정책(기본: 최대 3번 시도, 300ms→800ms). */
    private val retryPolicy: RetryPolicy = RetryPolicy.viewer()
) : NovelEpisodeIndexSource {

    private val lock = Any()

    /** 작품별 회차 목록 캐시(최근에 쓴 것부터, 최대 [MAX_CACHED_WORKS]개). */
    private val indexCache = LinkedHashMap<String, WorkIndex>()

    /** 작품별 작품명 캐시(작품 정보 API는 한 번만 부른다). */
    private val titleCache = HashMap<String, String>()

    override fun handles(host: String): Boolean = MarumaruUrls.isMarumaruHost(host)

    override fun episodeIndex(url: String): Map<Int, String> {
        val target = runCatching { MarumaruUrls.parse(url) }.getOrNull() ?: return emptyMap()
        val cached = synchronized(lock) { indexCache[target.workId] } ?: return emptyMap()
        return TreeMap(cached.byNumber)
    }

    override fun load(url: String, savedEpisodeIds: Map<Int, String>): NovelChapter {
        val target = MarumaruUrls.parse(url)
        var index = indexFor(target.workId, savedEpisodeIds)

        val requestedEpisode = target.episodeId
            ?: index.firstEpisodeId()
            ?: throw NovelExtractException(NO_EPISODE_MESSAGE)

        var episode = fetchEpisode(requestedEpisode)

        // 목록에 없는 회차(새로 올라온 화)를 열었다면 목록을 다시 받아 이웃 화를 맞춘다.
        val knownNumber = episode.number
        if (knownNumber == null || !index.byNumber.containsKey(knownNumber)) {
            index = remember(fetchIndex(target.workId))
        }

        val number = episode.number ?: index.numberOf(episode.id)
        val paragraphs = fetchParagraphs(episode.embedUrl)
        if (paragraphs.sumOf { it.length } < MIN_BODY_CHARS) {
            throw NovelExtractException(
                EMPTY_BODY_MESSAGE,
                ErrorClassifier.parseOrEmpty(
                    url = MarumaruUrls.chapterUrl(target.workId, episode.id),
                    causeCode = "EMPTY_BODY",
                    retryPolicy = retryPolicy
                )
            )
        }

        val neighbors = neighbors(target.workId, index, number)
        val title = episode.title.ifBlank {
            index.titleOf(number) ?: if (number != null) "${number}화" else target.workId
        }

        return NovelChapter(
            title = title,
            url = MarumaruUrls.chapterUrl(target.workId, episode.id),
            prevUrl = neighbors.first,
            nextUrl = neighbors.second,
            seriesTitle = workTitle(target.workId),
            paragraphs = paragraphs
        )
    }

    // ---------------------------------------------------------------- 회차 목록

    /**
     * 작품의 회차 목록을 고른다.
     *
     * 메모리 캐시 → 저장해 둔 목록([savedEpisodeIds]) → 사이트 API 순서다.
     * 저장해 둔 목록은 사이트에서 받은 전체 목록을 남긴 것이라, 그것이 있으면 3번의 페이지 요청을 건너뛴다.
     */
    private fun indexFor(workId: String, savedEpisodeIds: Map<Int, String>): WorkIndex {
        val now = nowMillis()
        synchronized(lock) {
            val cached = indexCache[workId]
            if (cached != null && now - cached.fetchedAtMillis <= cacheTtlMillis) return cached
        }
        if (savedEpisodeIds.isNotEmpty()) {
            val fromSaved = WorkIndex(
                workId = workId,
                byNumber = TreeMap(savedEpisodeIds.filterKeys { it > 0 }.filterValues { it.isNotBlank() }),
                titles = emptyMap(),
                fetchedAtMillis = now
            )
            if (fromSaved.byNumber.isNotEmpty()) return remember(fromSaved)
        }
        return remember(fetchIndex(workId))
    }

    private fun remember(index: WorkIndex): WorkIndex {
        synchronized(lock) {
            indexCache[index.workId] = index
            while (indexCache.size > MAX_CACHED_WORKS) {
                val oldest = indexCache.keys.firstOrNull() ?: break
                indexCache.remove(oldest)
            }
        }
        return index
    }

    /**
     * 회차 목록을 페이지로 나눠 모두 받는다.
     *
     * `size`를 크게 보내도 서버가 100건까지만 주므로 `total`을 채울 때까지 `page`를 올린다.
     * 빈 페이지를 받으면 거기서 끝낸다(사이트가 total보다 적게 줄 때도 멈춘다).
     */
    private fun fetchIndex(workId: String): WorkIndex {
        val byNumber = TreeMap<Int, String>()
        val titles = HashMap<Int, String>()
        var total = -1
        var page = 0
        while (page < MAX_PAGES) {
            val url = "${ApiSettings.novelWorkBase()}$workId/episodes?page=$page&size=$PAGE_SIZE"
            val response = call(SiteHttpRequest(url, apiHeaders()))
            if (response.code !in 200..299) {
                throw NovelExtractException(
                    "회차 목록을 열지 못했어요 (HTTP ${response.code})",
                    classifyResponse(response, url)
                )
            }
            val root = parseObject(response.body, "회차 목록")
            val items = root["items"] as? List<*> ?: emptyList<Any?>()
            (root["total"] as? Number)?.toInt()?.let { if (it >= 0) total = it }
            for (item in items) {
                val entry = item as? Map<*, *> ?: continue
                val number = (entry["number"] as? Number)?.toInt() ?: continue
                val id = (entry["id"] as? Number)?.toString()?.takeIf { it.isNotBlank() } ?: continue
                byNumber[number] = id
                (entry["title"] as? String)?.trim()?.takeIf { it.isNotEmpty() }?.let { titles[number] = it }
            }
            if (items.isEmpty()) break
            if (total >= 0 && byNumber.size >= total) break
            page++
        }
        if (byNumber.isEmpty()) {
            throw NovelExtractException(
                "회차 목록이 비어 있어요.",
                ErrorClassifier.parseOrEmpty(
                    url = ApiSettings.novelWorkBase(),
                    causeCode = "EMPTY_LIST",
                    retryPolicy = retryPolicy
                )
            )
        }

        // 제목이 필요할 때 바로 쓸 수 있게 작품 정보도 함께 받아 둔다(실패해도 본문은 연다).
        workTitle(workId)
        return WorkIndex(workId, byNumber, titles, nowMillis())
    }

    /** 작품명. 작품 정보 API의 `work.title`. 실패하면 null(그때는 화 제목에서 짐작한다). */
    private fun workTitle(workId: String): String? {
        synchronized(lock) { titleCache[workId] }?.let { return it }
        val response = runCatching {
            call(SiteHttpRequest("${ApiSettings.novelWorkBase()}$workId", apiHeaders()))
        }.getOrNull() ?: return null
        if (response.code !in 200..299) return null
        val work = (parseObjectOrNull(response.body)?.get("work") as? Map<*, *>) ?: return null
        val title = (work["title"] as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        synchronized(lock) { titleCache[workId] = title }
        return title
    }

    /** 회차 번호 기준 이웃 화 주소(이전, 다음). 목록에 없는 번호면 가장 가까운 번호를 쓴다. */
    private fun neighbors(workId: String, index: WorkIndex, number: Int?): Pair<String?, String?> {
        if (number == null || index.byNumber.isEmpty()) return null to null
        val before = index.byNumber.headMap(number)
        val after = index.byNumber.tailMap(number, false)
        val prev = if (before.isEmpty()) null else before[before.lastKey()]?.let { MarumaruUrls.chapterUrl(workId, it) }
        val next = if (after.isEmpty()) null else after[after.firstKey()]?.let { MarumaruUrls.chapterUrl(workId, it) }
        return prev to next
    }

    // ---------------------------------------------------------------- 회차 본문

    private fun fetchEpisode(episodeId: String): Episode {
        val url = "${ApiSettings.episodeBase()}$episodeId"
        val response = call(SiteHttpRequest(url, readerHeaders()))
        if (response.code == 401) {
            throw NovelExtractException(UNAUTHORIZED_MESSAGE, classifyResponse(response, url))
        }
        if (response.code !in 200..299) {
            throw NovelExtractException(
                "회차 정보를 열지 못했어요 (HTTP ${response.code})",
                classifyResponse(response, url)
            )
        }
        val root = parseObject(response.body, "회차 정보")
        if (root["ok"] == false) {
            throw NovelExtractException(
                EMPTY_BODY_MESSAGE,
                ErrorClassifier.parseOrEmpty(url = url, causeCode = "EMPTY_BODY", retryPolicy = retryPolicy)
            )
        }
        val item = root["item"] as? Map<*, *> ?: throw NovelExtractException(
            "회차 정보를 읽지 못했어요.",
            ErrorClassifier.parseOrEmpty(url = url, causeCode = "MISSING_ITEM", retryPolicy = retryPolicy)
        )
        val id = (item["id"] as? Number)?.toString()?.takeIf { it.isNotBlank() } ?: episodeId
        val embedUrl = (item["embed_url"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw NovelExtractException(
                "이 회차의 본문 주소가 없어요.",
                ErrorClassifier.parseOrEmpty(url = url, causeCode = "MISSING_EMBED_URL", retryPolicy = retryPolicy)
            )
        return Episode(
            id = id,
            number = (item["number"] as? Number)?.toInt(),
            title = (item["title"] as? String)?.trim().orEmpty(),
            embedUrl = embedUrl
        )
    }

    /** 본문 텍스트 파일(UTF-8 평문)을 받아 문단 목록으로 만든다. */
    private fun fetchParagraphs(embedUrl: String): List<String> {
        val response = call(SiteHttpRequest(embedUrl, textHeaders()))
        if (response.code !in 200..299) {
            throw NovelExtractException(
                "본문을 받지 못했어요 (HTTP ${response.code})",
                classifyResponse(response, embedUrl)
            )
        }
        return MarumaruText.paragraphs(response.body)
    }

    // ---------------------------------------------------------------- 네트워크

    /**
     * 한 번의 호출. 연결·읽기 오류와 분류상 재시도 가능한 응답(429·일부 5xx)은
     * [retryPolicy]에 따라 최대 [RetryPolicy.maxAttempts]번까지 다시 시도한다.
     * 429는 `Retry-After` 헤더가 있으면 그 시간을 먼저 쓴다.
     */
    private fun call(request: SiteHttpRequest): SiteHttpResponse {
        var retries = 0
        while (true) {
            val outcome = try {
                Result.success(http.get(request))
            } catch (error: IOException) {
                Result.failure<SiteHttpResponse>(error)
            }
            val response = outcome.getOrNull()
            if (response == null) {
                val cause = outcome.exceptionOrNull() ?: IOException("사이트에 연결하지 못했어요.")
                val viewerError = ErrorClassifier.classifyThrowable(cause, url = request.url, retryPolicy = retryPolicy)
                val attemptsDone = retries + 1
                if (retryPolicy.shouldRetry(viewerError, attemptsDone)) {
                    retries = attemptsDone
                    sleepBeforeRetry(retryPolicy.delayFor(viewerError, retries))
                    continue
                }
                val reason = cause.message
                throw NovelExtractException(
                    if (reason.isNullOrBlank()) "사이트에 연결하지 못했어요." else "사이트에 연결하지 못했어요: $reason",
                    viewerError
                )
            }
            val viewerError = classifyResponse(response, request.url)
            val attemptsDone = retries + 1
            if (retryPolicy.shouldRetry(viewerError, attemptsDone)) {
                retries = attemptsDone
                sleepBeforeRetry(retryPolicy.delayFor(viewerError, retries))
                continue
            }
            return response
        }
    }

    /** 응답 하나를 P0-2로 분류한다(본문 힌트·`Retry-After`·Cloudflare 헤더 포함). */
    private fun classifyResponse(response: SiteHttpResponse, url: String): com.kkabi.comicviewer.core.error.ViewerError {
        val retryAfter = response.headers.entries.firstOrNull { it.key.equals("Retry-After", true) }?.value
        val server = response.headers.entries.firstOrNull { it.key.equals("Server", true) }?.value
        return ErrorClassifier.classifyHttp(
            statusCode = response.code,
            url = url,
            retryAfterMillis = ErrorClassifier.parseRetryAfter(retryAfter, maxMillis = retryPolicy.maxSuggestedWaitMs),
            bodyHint = response.body.take(ERROR_BODY_HINT_CHARS),
            retryPolicy = retryPolicy,
            isCloudflare = server?.contains("cloudflare", ignoreCase = true) == true
        )
    }

    private fun sleepBeforeRetry(waitMillis: Long?) {
        if (retryDelayMillis <= 0L) return
        val wait = waitMillis ?: retryDelayMillis
        if (wait <= 0L) return
        try {
            Thread.sleep(wait)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw NovelExtractException(
                "잠시 뒤 다시 시도해 주세요.",
                ErrorClassifier.classifyThrowable(interrupted, retryPolicy = retryPolicy)
            )
        }
    }

    private fun apiHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "X-Site" to SITE_NAME,
        "User-Agent" to UA,
        "Referer" to ApiSettings.novelReferer()
    )

    private fun readerHeaders(): Map<String, String> = mapOf(
        "Accept" to "application/json",
        "User-Agent" to UA,
        "Referer" to ApiSettings.novelReferer()
    )

    private fun textHeaders(): Map<String, String> = mapOf(
        "User-Agent" to UA,
        "Referer" to ApiSettings.novelReferer()
    )

    private fun parseObject(body: String, what: String): Map<*, *> =
        parseObjectOrNull(body) ?: throw NovelExtractException(
            "$what 형식이 아니에요.",
            ErrorClassifier.parseOrEmpty(url = ApiSettings.novelWorkBase(), causeCode = "INVALID_JSON", retryPolicy = retryPolicy)
        )

    private fun parseObjectOrNull(body: String): Map<*, *>? =
        runCatching { NovelJson.parse(body) }.getOrNull() as? Map<*, *>

    /** 한 회차의 API 응답에서 필요한 값만. */
    private data class Episode(
        val id: String,
        val number: Int?,
        val title: String,
        val embedUrl: String
    )

    /** 작품 하나의 회차 목록. [byNumber]는 회차 번호 → 회차 id, [titles]는 회차 번호 → 제목(있을 때). */
    private data class WorkIndex(
        val workId: String,
        val byNumber: NavigableMap<Int, String>,
        val titles: Map<Int, String>,
        val fetchedAtMillis: Long
    ) {
        fun firstEpisodeId(): String? = if (byNumber.isEmpty()) null else byNumber[byNumber.firstKey()]
        fun numberOf(episodeId: String): Int? = byNumber.entries.firstOrNull { it.value == episodeId }?.key
        fun titleOf(number: Int?): String? = number?.let { titles[it] }
    }

    companion object {
        /** 사이트의 기본 호스트(1.0.82 기준선). 실제 요청 주소는 `ApiSettings` 설정값을 쓴다. */
        const val SITE_HOST = "marumaru115.com"

        /** 작품·회차 API의 뿌리(기본값 참고용. 실제 요청은 `ApiSettings.novelWorkBase()`). */
        const val API_BASE = "https://marumaru115.com/api"

        /** 회차 본문 API. 경로에 `/works/{workId}`를 넣으면 401이 나므로 정확히 이 모양을 쓴다. */
        const val READER_BASE = "https://api.storagewebtoon.store/api/v1/reader/A2"

        /** 작품 API가 요구하는 사이트 표식 헤더 값. */
        const val SITE_NAME = "marumaru"

        /** 사이트가 모바일 브라우저가 아니면 다른 응답을 주기도 해서 기존 추출기와 같은 UA를 쓴다. */
        const val UA = NovelExtractor.UA

        /** 본문으로 인정할 최소 글자 수(기존 [NovelExtractor]와 같은 값). */
        const val MIN_BODY_CHARS = 60

        /** 회차 정보를 열 수 없을 때(401)의 안내 문장. */
        const val UNAUTHORIZED_MESSAGE = "회차 정보를 열지 못했어요 (HTTP 401). 잠시 뒤 다시 열어 주세요."

        /** 본문이 비었거나 너무 짧을 때의 안내 문장(기존 추출기와 같은 문장). */
        const val EMPTY_BODY_MESSAGE = "본문을 읽지 못했어요. 잠시 뒤 다시 열어 주세요."

        /** 작품 주소만 넣었는데 그 작품에 열 수 있는 회차가 없을 때. */
        const val NO_EPISODE_MESSAGE = "이 작품에서 열 수 있는 회차를 찾지 못했어요."

        /** 일시적인 실패를 다시 시도하는 기본 최대 횟수(처음 시도 말고 추가로, [RetryPolicy.viewer]와 같은 값). */
        private const val MAX_RETRIES = 2

        /** 응답 본문에서 캡차·로그인·차단 힌트를 볼 최대 글자 수. */
        private const val ERROR_BODY_HINT_CHARS = 16 * 1024

        /** 다시 시도하기 전에 쉬는 시간(기본값. [RetryPolicy]의 백오프를 쓴다). */
        private const val RETRY_DELAY_MS = 300L

        /** 목록 요청의 `size`. 서버 상한이 100이라 100건씩 온다(값을 크게 보내도 잘린다). */
        private const val PAGE_SIZE = 300

        /** 목록 페이지 상한(5,000화). 사이트가 total을 잘못 줘도 여기서 멈춘다. */
        private const val MAX_PAGES = 50

        /** 받은 목록을 메모리에 들고 있는 시간. 지나면 다음에 한 번 더 받아 새 화를 반영한다. */
        internal const val CACHE_TTL_MS = 10 * 60 * 1000L

        /** 메모리에 들고 있는 작품 수 상한. */
        internal const val MAX_CACHED_WORKS = 4
    }
}

/** 마루마루 소설 주소를 뜯은 값. */
internal data class MarumaruTarget(
    /** 작품 번호(`/novel/{workId}/…`). */
    val workId: String,
    /** 회차 번호(`/novel/{workId}/{episodeId}`). 작품 주소만 넣었으면 null. */
    val episodeId: String?
)

/** 마루마루 소설 주소의 규칙. */
internal object MarumaruUrls {

    private val HOST = Regex("""^marumaru\d+\.com$""")
    private val NUMBERS = Regex("""^\d{1,12}$""")

    /** 마루마루 호스트인지(`marumaru114.com`, `www.marumaru118.com`, `m.marumaru118.com`). */
    fun isMarumaruHost(host: String): Boolean {
        val lower = host.trim().lowercase()
        if (lower.isEmpty()) return false
        // 앞에 붙은 하위 도메인은 떼고 본다(`m.marumaru118.com` → `marumaru118.com`).
        val bare = lower.split('.').takeLast(2).joinToString(".")
        // 기본 마루마루 숫자 도메인(114·115 등)은 계속 인식하고, 설정한 소설 사이트 호스트도 받는다.
        return HOST.matches(bare) || ApiSettings.isNovelSiteHost(host)
    }

    /**
     * 주소를 뜯는다. 다른 숫자 도메인(`marumaru114.com` 등)도 같은 경로로 본다.
     *
     * 받는 모양: `https://marumaru118.com/novel/{workId}/{episodeId}`,
     * `https://marumaru114.com/novel/{workId}`(작품 주소만: 첫 화를 연다). 쿼리·조각은 무시한다.
     */
    fun parse(raw: String): MarumaruTarget {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) {
            throw NovelExtractException(
                "인터넷 주소를 입력해 주세요.",
                ErrorClassifier.unsupportedSite(causeCode = "EMPTY_URL")
            )
        }
        val withScheme =
            if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) trimmed
            else "https://$trimmed"
        val parsed = withScheme.toHttpUrlOrNull()
            ?: throw NovelExtractException(
                "인터넷 주소를 확인해 주세요: $raw",
                ErrorClassifier.unsupportedSite(url = trimmed, causeCode = "INVALID_URL")
            )
        if (!isMarumaruHost(parsed.host)) {
            throw NovelExtractException(
                NOT_MARUMARU_MESSAGE,
                ErrorClassifier.unsupportedSite(url = parsed.toString(), causeCode = "UNSUPPORTED_HOST")
            )
        }
        val segments = parsed.pathSegments.filter { it.isNotEmpty() }
        if (segments.size < 2 || !segments[0].equals("novel", true) || !NUMBERS.matches(segments[1])) {
            throw NovelExtractException(
                ApiSettings.novelLinkHint(),
                ErrorClassifier.unsupportedSite(url = parsed.toString(), causeCode = "UNSUPPORTED_URL")
            )
        }
        return MarumaruTarget(
            workId = segments[1],
            episodeId = segments.getOrNull(2)?.takeIf { NUMBERS.matches(it) }
        )
    }

    /** 회차 주소. 호스트는 설정한 소설 사이트 주소(ApiSettings)로 쓴다. */
    fun chapterUrl(workId: String, episodeId: String): String =
        ApiSettings.novelChapterBase() + "$workId/$episodeId"

    /** 마루마루 주소가 아닐 때의 안내 문장. */
    const val NOT_MARUMARU_MESSAGE = "마루마루 소설 주소가 아니에요."

    /** 소설 회차 주소 모양이 아닐 때의 안내 문장(기본값 기준. 실제 안내는 `ApiSettings.novelLinkHint()`). */
    const val NOT_CHAPTER_MESSAGE =
        "마루마루 소설 회차 주소를 넣어 주세요. 예: https://marumaru118.com/novel/48744/2383247"
}

/**
 * 본문 텍스트 파일을 문단 목록으로 바꾼다.
 *
 * 사이트가 주는 파일은 UTF-8 평문이고 줄바꿈이 문단 구분이다. 빈 줄은 버리고, 줄 앞뒤 공백과 겹친 공백을
 * 정리한다(`NovelExtractor.normalizeLine`과 같은 규칙). 아주 긴 덩어리는 화면에서
 * 읽기 좋게 [MAX_PARAGRAPH_CHARS]자 근처의 문장 끝에서 나눈다.
 */
internal object MarumaruText {

    /** 문단 하나의 글자 수 상한. 넘으면 문장 끝에서 나눈다. */
    const val MAX_PARAGRAPH_CHARS = 2000

    /** 한 화의 문단 수 상한([NovelExtractor]와 같은 값). */
    const val MAX_PARAGRAPHS = 4000

    private const val MIN_SPLIT_CHARS = 200

    private const val SENTENCE_ENDS = ".!?。！？…"

    private const val CLOSING_MARKS = "\"'”’」』）)"

    fun paragraphs(text: String): List<String> {
        val out = ArrayList<String>()
        for (raw in text.lineSequence()) {
            val line = NovelExtractor.normalizeLine(raw)
            if (line.isEmpty()) continue
            for (part in splitLong(line)) {
                if (out.size >= MAX_PARAGRAPHS) return out
                out.add(part)
            }
        }
        return out
    }

    /** [limit]자를 넘는 문단을 문장 끝에서 나눈다. 나눌 곳이 없으면 [limit]자에서 자른다. */
    fun splitLong(paragraph: String, limit: Int = MAX_PARAGRAPH_CHARS): List<String> {
        if (limit < MIN_SPLIT_CHARS || paragraph.length <= limit) return listOf(paragraph)
        val parts = ArrayList<String>()
        var start = 0
        while (start < paragraph.length) {
            val hardEnd = minOf(start + limit, paragraph.length)
            if (hardEnd == paragraph.length) {
                parts.add(paragraph.substring(start))
                break
            }
            val cut = sentenceCut(paragraph, start, hardEnd).coerceIn(start + 1, hardEnd)
            parts.add(paragraph.substring(start, cut))
            start = cut
        }
        val trimmed = parts.map { it.trim() }.filter { it.isNotEmpty() }
        return trimmed.ifEmpty { listOf(paragraph) }
    }

    /** [start]~[hardEnd) 안에서 마지막 문장 끝 위치(그 글자 다음). 없으면 [hardEnd]. */
    private fun sentenceCut(text: String, start: Int, hardEnd: Int): Int {
        val min = start + (hardEnd - start) / 2
        var index = hardEnd - 1
        while (index >= min) {
            if (text[index] in SENTENCE_ENDS) {
                var end = index + 1
                while (end < text.length && text[end] in CLOSING_MARKS) end++
                return end
            }
            index--
        }
        return hardEnd
    }

}
