package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.error.ViewerError

/**
 * P1 3사 통합 파서 계약(`AI/specs/P1_IMAGE_DIGGING_PARSER.md` §1.1).
 *
 * 기존 `core/source/ComicSiteSource`(순수 HTML → 이미지, 네트워크 없음)는 정적 HTML 단계의 규칙으로 그대로
 * 두고, 그 위에 **네트워크를 타는 3함수**([listWorks] · [listEpisodes] · [extractImageUrls])를 둔다.
 *
 * 모든 구현은 사이트 도메인을 상수로 들고 있지 않는다. 호출할 때 넘어온 [ParserContext.origin]을 쓴다.
 * 그래야 설정(`ApiSettings`)에서 주소를 바꾸면 다음 요청부터 바로 새 도메인을 따라간다.
 *
 * 실패는 예외로 던지지 않고 [ParseOutcome.Failure]로 P0-2의 [ViewerError]를 돌려준다(조용한 실패 금지).
 */
interface SiteParser {

    /** 파서 식별자 — `"cookmana"` · `"kmana"` · `"marumaru"`. */
    val id: String

    /** 화면·로그용 이름 — `"쿡마나"` · `"kmana"` · `"마루마루"`. */
    val displayName: String

    /** 이 파서가 따라가는 `ApiSettings` 주소 키(`comic_cook_page_origin` 등). */
    val siteTargetKey: String

    /** 파서별 동적 origin이 필요한 경우 제공한다. null이면 기존 origin 설정 provider를 쓴다. */
    val preferredOrigin: String? get() = null

    /** [url]이 이 사이트의 주소인지(설정 주소와 기본 도메인 모두 인식). */
    fun canHandle(url: String): Boolean

    /** ① 작품 목록. 실측 확정 전이면 `Failure(UNSUPPORTED_SITE / WORKS_UNSUPPORTED)`를 돌려준다. */
    suspend fun listWorks(listUrl: String, ctx: ParserContext): ParseOutcome<WorkList>

    /** ② 회차 목록. 아직 실측되지 않은 사이트는 `Failure(UNSUPPORTED_SITE / EPISODES_UNSUPPORTED)`. */
    suspend fun listEpisodes(workUrl: String, ctx: ParserContext): ParseOutcome<EpisodeList>

    /** ③ 회차 페이지의 이미지 URL 목록. 0장이면 `Failure(PARSE_OR_EMPTY / NO_IMAGES)`. */
    suspend fun extractImageUrls(episodeUrl: String, ctx: ParserContext): ParseOutcome<ExtractedEpisode>
}

/**
 * 파서 한 번 호출의 문맥. 주소([origin])는 호출 시점의 `ApiSettings` 값으로 매번 새로 만든다(캐시 금지).
 */
data class ParserContext(
    /** HTTP 요청(OkHttp + CookieBridge + RetryPolicy.viewer() + ErrorClassifier). */
    val fetcher: PageFetcher,
    /** WebView 스크롤 DOM 수집기(ui가 넘긴다). null이면 동적 단계를 건너뛴다(테스트·헤드리스). */
    val dom: DynamicDomCollector? = null,
    /** 호출 시점의 `ApiSettings` 대상 origin(예: `https://cookmana.com`). 끝 슬래시 없음. */
    val origin: String,
    /** origin별 `config.js` 캐시(origin 변경 시 무효). */
    val configCache: SiteConfigCache = SiteConfigCache()
)

/** 3함수의 결과. 실패는 반드시 P0-2 [ViewerError]로 분류한다. */
sealed interface ParseOutcome<out T> {
    data class Success<T>(val value: T, val stage: ExtractionStage) : ParseOutcome<T>
    data class Failure(val error: ViewerError) : ParseOutcome<Nothing>
}

/** 이미지를 실제로 얻어 낸 단계. */
enum class ExtractionStage { STATIC_HTML, API_JSON, DYNAMIC_WEBVIEW }

/** 기대 장 수를 어디서 얻었는지. */
enum class CountSource { API_COUNT, PAGE_DISPLAYED, UNKNOWN }

/** 회차 이미지 한 장. [index]는 0부터이고 저장 파일 이름은 `001`부터다. */
data class DigImage(
    val index: Int,
    val url: String,
    val cdnHost: String? = null,
    val referer: String? = null,
    /** CDN 주사위 폴백 주소(kmana `dnsSrc2 → dnsSrc3`). 없으면 null. */
    val fallbackUrl: String? = null,
    /** 폴백 CDN 호스트(진단·meta 기록용). */
    val fallbackCdnHost: String? = null
)

/** [SiteParser.extractImageUrls]의 성공 값. */
data class ExtractedEpisode(
    /** 실제로 요청한 회차 페이지 주소(`ApiSettings` 치환 뒤). */
    val pageUrl: String,
    val title: String?,
    val workId: String?,
    val episodeId: String?,
    /** 화 순서 그대로, 중복 제거. */
    val images: List<DigImage>,
    /** API 목록 수 또는 페이지 표시 장 수. 모르면 null. */
    val expectedCount: Int?,
    val expectedCountSource: CountSource,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val cdnHosts: List<String> = emptyList(),
    /** 기존 저장 폴더 묶기(`ComicChapter.seriesTitle`)로 넘길 작품명. */
    val seriesTitle: String? = null,
    /** 기존 작품 구분 키(`ComicChapter.seriesKey`). */
    val seriesKey: String? = null,
    /** 상세 API 요청을 받은 실제 configured source origin. */
    val sourceUrl: String? = null,
    /** 이미지 목록을 성공적으로 수집한 시각(밀리초). */
    val collectedAtMillis: Long? = null
)

/** 작품 목록 한 항목. */
data class SiteWorkItem(
    val id: String,
    val title: String,
    val url: String,
    val thumbnailUrl: String? = null,
    val author: String? = null
)

/** ① 작품 목록 결과. */
data class WorkList(
    val siteId: String,
    val works: List<SiteWorkItem>
)

/** 회차 목록 한 항목. */
data class SiteEpisodeItem(
    val id: String,
    val title: String,
    val url: String,
    val number: Int? = null
)

/** ② 회차 목록 결과. */
data class EpisodeList(
    val siteId: String,
    val workId: String?,
    val title: String?,
    val episodes: List<SiteEpisodeItem>
)

/**
 * WebView 스크롤 DOM 수집기 계약(§2.2).
 *
 * 구현(ui의 `WebViewDomCollector` 또는 core의 참고 구현 [EphemeralWebViewDomCollector])은
 * 호출 안에서만 WebView를 만들고 `finally`에서 `stopLoading()` · 부모에서 제거 · `destroy()`를 한다.
 * 필드·정적 변수에 WebView/Activity를 붙잡지 않는다.
 */
interface DynamicDomCollector {
    suspend fun collect(request: DynamicCollectRequest): DynamicCollectResult
}

/** [DynamicDomCollector.collect] 요청. */
data class DynamicCollectRequest(
    /** `ApiSettings` 치환 뒤 절대 주소. */
    val pageUrl: String,
    /** 예: `/webtoon/{작품ID}/{회차ID}/` — 이 경로 아래만 수집. null이면 전체 이미지. */
    val imagePathPrefix: String? = null,
    /** 알면 이 수에 닿으면 조기 종료. */
    val expectedCount: Int? = null,
    val maxScrolls: Int = 40,
    val initialWaitMs: Long = 1_500,
    val scrollPauseMs: Long = 400,
    /** 이미지 수가 이만큼 연속 그대로면 종료. */
    val settleRounds: Int = 2
)

/** [DynamicDomCollector.collect] 결과. */
sealed interface DynamicCollectResult {
    data class Collected(
        val imageUrls: List<String>,
        val displayedCount: Int,
        val scrolls: Int,
        val title: String?
    ) : DynamicCollectResult

    data class Blocked(val challenge: BrowserChallenge, val error: ViewerError) : DynamicCollectResult

    data class Failed(val error: ViewerError) : DynamicCollectResult

    data object Cancelled : DynamicCollectResult
}
