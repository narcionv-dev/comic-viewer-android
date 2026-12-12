# 현재 작업 지시서 (CURRENT_TASK)

새 기능·수정은 **ChatGPT(기획/지시) → Muse(디자인) → 까비(`core/`)·까바(`ui/`) 구현 → QA → GitHub 저장 → 테스트 → 최종 검수** 순서로 이 문서를 기준으로 전달하고 결과를 기록합니다.

---

## Task (2026-12-13) — 코어 다운로드 엔진 · 사이트 소스 레지스트리 P0

- 기준: `main` `e54cf46` (versionName 1.0.59)
- 범위: **`core/` + `download/`**만. `ui/`는 건드리지 않고 기존 화면이 그대로 빌드·동작하도록 하위 호환을 유지한다.
- 근거: `work/hitomi_analysis/REPORT.md`(hitomi_downloader_GUI 정적 분석) + ChatGPT 아키텍처 검토 P0 5항목.

## Goal

- 회차 저장이 **이미지를 동시에** 받아 3~4배 빨라지고, 일시적 실패를 스스로 다시 시도하며, HTML 오류 페이지·깨진 응답을 저장하지 않는다.
- 차단(Cloudflare·캡차) 페이지를 만나면 자동 우회하지 않고 **「브라우저로 열기」로 안내**할 수 있는 상태를 코어가 제공한다.
- 사이트별 추출 규칙을 `ComicSiteSource` 레지스트리로 분리해, 새 사이트 규칙을 `ui/` 수정 없이 추가할 수 있게 한다.

## Requirements

- `DownloadResult` 상태 모델: `Success` · `RetryableError` · `PermanentError` · `NeedsBrowser(reason, host, originalUrl, retryToken)` · `Cancelled`
- `DownloadEngine`: 전역 동시성 8 / 호스트 4(설정 가능), **재시도도 같은 세마포어 통과**, Timeout·Reset·429(`Retry-After` 우선)·일부 5xx만 지수 백오프, 400·404·잘못된 URL은 즉시 영구 실패
- 계층형 검증: HTTP 상태 → Content-Type 힌트 → 매직바이트(JPEG/PNG/GIF/WEBP/BMP/AVIF/HEIC/TIFF/ICO) → 최소 128B → HTML 오류 페이지 차단
- `traceId` 추적 로그, 쿠키·토큰 값은 마스킹
- `ComicSiteSource`: `canHandle` · `resolve` · `extractPages` · `buildRequest` · `dedupeKey` · `browserRequirement` (+ `maxConcurrent`·`maxPerSecond`), 마지막 fallback `GenericComicSiteSource`(난독 `data-*` → `src`/`srcset` → lazy → 정규화·중복 제거), 전용 `ManatokiComicSiteSource`
- `CookieBridge`: 엔진은 WebView·Activity를 소유하지 않는다. 호스트별 쿠키·UA만 주입받는다.
- `ChapterDownloadStore` / `DownloadCenter`가 새 엔진·레지스트리를 타도록 연결, `ui/` 호환 유지
- **동시성·속도 설정 키를 코어에 둔다**(까바 설정 UI가 읽고 쓴다)

## Do Not

- 기존 읽기 모드·보관함·소설·브라우저 기능 삭제 및 동작 변경 금지
- `core/`와 `ui/`의 책임을 섞는 변경 금지
- 확인되지 않은 사이트 DOM 셀렉터·API 경로 하드코딩 금지
- 캡차 자동 풀이·로그인/유료 우회 금지 — 브라우저 흐름은 **사용자가 이미 통과한 세션 재사용**까지만
- APK·`local.properties`·keystore·시크릿(서명 번들·PAT) 커밋 금지
- 권한·개인정보 확대, 요청 범위 밖 대규모 리팩터링 금지

## Files to modify

- `core/download/DownloadResult.kt`(신규) · `DownloadEngine.kt`(신규) · `ImageValidation.kt`(신규) · `DownloadConfig.kt`(신규) · `CookieBridge.kt`(신규) · `DownloadLog.kt`(신규)
- `core/source/ComicSiteSource.kt` · `GenericComicSiteSource.kt` · `ManatokiComicSiteSource.kt` · `ComicSiteSourceRegistry.kt`(신규)
- `core/ComicExtractor.kt` — 레지스트리·쿠키 연결(기본값 유지)
- `core/ChapterDownloadStore.kt` — 엔진 기반 병렬 저장, `issues`(브라우저 필요 안내)
- `download/DownloadCenter.kt` — 엔진·설정·쿠키 브리지 공유
- 테스트: `DownloadEngineTest` · `ImageValidationTest` · `DownloadConfigTest` · `ComicSourceRegistryTest` · `ChapterDownloadEngineTest`(신규), `LocalHttpServer`(기능 확장), 기존 저장·묶음 테스트(병렬 저장에 맞게 기대값 조정)
- `AI/CURRENT_TASK.md` · `AI/CHANGELOG.md` · `AI/TECHNICAL.md`

## Acceptance Criteria

- [x] `gradle testDebugUnitTest` 통과 — **453건, 실패 0**(기존 380 + 신규 73)
- [x] `gradle assembleDebug` 성공(로컬, 12.3MB APK)
- [x] `core/` 동작이 ui 변경과 무관하게 유지됨(`ui/` 무수정, `DownloadState` 서브타입 추가 없음)
- [x] RAM 누수 점검 결과 기록(아래)
- [ ] 실기기 확인 — 까바 `ui/` 합류 뒤 최종 APK에서(이번 코어 단계에서는 미실시)

## Test Result

- 로컬: `gradle --offline testDebugUnitTest` → **453 tests, 0 failed**(45 → 50 테스트 파일)
- 로컬: `gradle --offline assembleDebug` → `app/build/outputs/apk/debug/app-debug.apk` 생성
- CI: `main` 푸시 뒤 `Build APK` 결과는 Final Result에 기록
- 새 테스트가 고정하는 것: HTML/작은 응답/매직바이트 거절, 503·429(`Retry-After`)·시간 초과·연결 끊김 재시도, 400·404 즉시 실패, 전역·호스트 동시성 상한, **재시도도 세마포어 통과**, 취소·세마포어 반납, NeedsBrowser 판정(자동 우회 없음), 쿠키·UA·Referer 주입, 로그 마스킹, 난독 `data-*`·자리표시자·숨김·srcset·중복 제거, 게시판 주소 정규화, 설정 키·범위, 병렬 저장 속도·설정 반영

## RAM 누수 점검 (필수 항목)

- **Activity/WebView 강한 참조 없음**: `DownloadEngine`·`CookieBridge`·`ImageValidation`·`ComicSiteSource` 계열은 순수 Kotlin(+OkHttp). `ChapterDownloadStore`는 `File`만 들고 있고 Context 필드가 없다. `DownloadSettingsStore.get`은 `applicationContext`만 쓴다. `DownloadCenter`는 기존대로 `applicationContext`만 보관한다.
- **스트림 해제**: 응답은 `call.execute().use { }`, 파일은 `FileOutputStream.use { }`, 본문 앞부분 확인은 `source.peek().use { }`. 실패한 파일은 엔진이 즉시 지운다.
- **코루틴 취소**: 이미지 한 장마다 취소 감시 코루틴을 두어 취소 시 OkHttp 호출을 끊는다(`awaitCancellation` + `call.cancel()`). 세마포어는 `finally`에서 반납하고, 재시도 대기는 세마포어 밖에서 한다(대기 중 슬롯 점유 없음). 저장 실패 시 `coroutineScope`가 나머지 이미지 작업을 취소한다.
- **상태 크기**: `issues`는 화 주소별 1건이며 새 저장을 시작할 때 그 화의 기록을 지운다(`clearIssue`). 동시성 세마포어 맵은 호스트·상한 조합 수만큼만 늘어난다(사이트 수준).
- **메모리**: 파일로 저장할 때는 본문을 메모리에 쌓지 않는다(`target` 스트리밍). 메모리 저장은 64MiB 상한(`ImageValidation.MAX_BYTES`).

## Final Result

- **커밋**: `ee9fbc8`(코어 P0 본체) → `75fa5c0`(이미지 Referer 확정·403 테스트 정리). 기준 `e54cf46`(v1.0.59) 위.
- **CI `Build APK`**: 두 커밋 모두 성공 — `ee9fbc8` run `49038178341`, `75fa5c0` run `49038484829`.
  단계별 `Unit test core`(453건) · `Build debug APK` · `Verify APK signing certificate`(고정 지문 `203f025e…02fc9` 일치) 모두 success.
- **APK 전달**: 까바 `ui/`(NeedsBrowser 카드·설정 UI·CookieBridge 연결) 합류 뒤 `main` 병합본 한 번 전달하는 기존 규칙(2번 방식) 유지.
- **까바에 전달할 것**: 이 문서의 「까바(ui) 연동 명세」 — 기준 커밋 `e54cf46` + 위 두 커밋, 메서드 시그니처·설정 키·범위 표.

---

# 까바(`ui/`) 연동 명세 — 코어 P0 (2026-12-13)

기준 커밋: **`main` `e54cf46` (v1.0.59)**. 이 문서의 API는 그 위에 추가된 `core/`이며, 기존 API는 그대로 동작한다.

## 1. 화면이 쓰는 진입점 (변경 없음 + 추가)

```kotlin
val center = DownloadCenter.get(context)          // 기존과 같음(프로세스 단일)
center.downloadChapter(chapter)                    // 기존과 같음
center.cancelChapterDownload(url)                  // 기존과 같음
center.startComicBatch(chapter, count)             // 기존과 같음
center.chapterStore                                // ChapterDownloadStore
```

### 브라우저 필요 안내 (신규)

```kotlin
// 코어: core/ChapterDownloadStore.kt
val issues: StateFlow<Map<String, DownloadIssue>>
fun clearIssue(url: String)

data class DownloadIssue(
    val url: String,                    // 화 주소
    val message: String,                // 그대로 보여 줄 한국어 문장
    val reason: DownloadFailureReason,  // HTML_PAGE · FORBIDDEN · NEEDS_BROWSER · TIMEOUT …
    val statusCode: Int? = null,
    val browser: BrowserChallenge? = null
) { val needsBrowser: Boolean get() = browser != null }

data class BrowserChallenge(            // core/download/DownloadEngine.kt
    val chapterUrl: String,
    val imageUrl: String,               // 브라우저로 열어 볼 이미지 주소
    val host: String,
    val reason: String,                 // "cloudflare" · "captcha" · "ddos_guard"
    val retryToken: String              // 통과 뒤 다시 요청할 때 상관용 토큰
)
```

- `DownloadState`는 **바꾸지 않았다**(`Idle`·`Downloading`·`Completed`·`Failed`). 기존 `when`이 그대로 컴파일된다.
- 차단 페이지를 만나면 상태는 `Failed(DownloadIssue.message)`가 되고, `issues[화 주소]?.browser`에 안내 정보가 남는다.
- 화면 흐름 예: `issues`에서 `needsBrowser`를 보면 「브라우저로 열기」 카드 → `browser.imageUrl`(또는 `chapterUrl`)을 `ui/browser`로 연다 → 사용자가 통과하면 `clearIssue(url)` 후 `center.downloadChapter(chapter)` 재시도.

### 브라우저 세션 연결 (신규)

```kotlin
// core/download/CookieBridge.kt
interface CookieBridge {
    fun cookieFor(host: String): String?      // "a=b; c=d"
    fun userAgentFor(host: String): String?
    object None : CookieBridge                // 익명(기본)
}
class MutableCookieBridge : CookieBridge { fun set(bridge: CookieBridge?) }

// DownloadCenter
val cookieBridge: MutableCookieBridge

// 연결 예(까바 쪽, 앱 시작 또는 브라우저 창을 닫을 때 한 번)
val app = context.applicationContext
val cookies = CookieManager.getInstance()
center.cookieBridge.set(object : CookieBridge {
    override fun cookieFor(host: String) = cookies.getCookie("https://$host")
    override fun userAgentFor(host: String) = WebSettings.getDefaultUserAgent(app)
})
```

- **Activity·WebView를 브리지에 담지 말 것**(applicationContext와 문자열만). 엔진은 세션을 저장하지 않고 요청마다 읽는다.
- 캡차 자동 풀이는 없다. 사용자가 브라우저에서 통과한 세션을 재사용하는 범위까지다.

## 2. 동시성·속도 설정 (신규, 까바 설정 UI용)

```kotlin
// core/download/DownloadConfig.kt
data class DownloadConfig(
    val globalConcurrency: Int = 8,          // 앱 전체 동시 이미지 수
    val hostConcurrency: Int = 4,            // 호스트 한 곳 동시 이미지 수
    val hostRequestsPerSecond: Double = 0.0  // 호스트 한 곳 초당 요청 수(0=사이트 기본값)
) {
    fun normalized(): DownloadConfig
    companion object {
        const val MIN_GLOBAL_CONCURRENCY = 1; const val MAX_GLOBAL_CONCURRENCY = 8
        const val MIN_HOST_CONCURRENCY = 1;   const val MAX_HOST_CONCURRENCY = 4
        const val MAX_HOST_REQUESTS_PER_SECOND = 20.0
        const val DEFAULT_GLOBAL_CONCURRENCY = 8
        const val DEFAULT_HOST_CONCURRENCY = 4
        const val DEFAULT_HOST_REQUESTS_PER_SECOND = 0.0
        val DEFAULT: DownloadConfig
    }
}

// DownloadCenter
val downloadConfig: MutableDownloadConfig                    // current(): DownloadConfig
fun updateDownloadSettings(config: DownloadConfig): DownloadConfig   // 저장까지 함께
```

설정 키(SharedPreferences **`kkabi_download`**, `DownloadSettingsStore`):

| 키 | 형식 | 범위 | 기본 | 뜻 |
| --- | --- | --- | --- | --- |
| `download_global_concurrency` | Int | **1~8** | **8** | 앱 전체 동시 이미지 요청 수 |
| `download_host_concurrency` | Int | **1~4** | **4** | 호스트 한 곳 동시 이미지 요청 수 |
| `download_host_per_second` | Float | **0~20** (0=제한 없음) | **0** | 호스트 한 곳 초당 요청 수(최소 간격 = 1000/값 ms) |

- 범위를 벗어난 값은 코어가 `normalized()`로 잘라 낸다.
- 설정은 **다음 요청부터** 적용된다(진행 중인 저장은 그대로 끝난다).
- 사이트 소스가 더 작은 동시성을 요구하면(예: `ManatokiComicSiteSource.maxConcurrent = 4`) 그 값이 우선이다.
- 화면 예: 슬라이더 2개(전역 1~8, 호스트 1~4) + 선택 항목(초당 제한 0/2/4/10회) → `center.updateDownloadSettings(config)`.

## 3. 저수준 API (필요할 때만)

```kotlin
// core/download/DownloadEngine.kt
class DownloadEngine(
    httpClient: OkHttpClient = defaultClient(),
    cookieBridge: CookieBridge = CookieBridge.None,
    configProvider: DownloadConfigProvider = DownloadConfigProvider.Default,
    retryPolicy: RetryPolicy = RetryPolicy(),       // 시도 6회, 300ms→800ms→2s→4s→8s(+지터)
    logger: DownloadLog = DownloadLog.None
) {
    val config: DownloadConfig
    suspend fun download(request: DownloadRequest): DownloadResult
}

data class DownloadRequest(
    val url: String,
    val referer: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val hostConcurrency: Int = 4,
    val minIntervalMillis: Long = 0,
    val challengeMarkers: List<String> = BrowserRequirement.DEFAULT_CHALLENGE_MARKERS,
    val target: java.io.File? = null,   // 파일로 스트리밍, null이면 메모리
    val label: String = ""
)

sealed interface DownloadResult {
    val traceId: String
    data class Success(val size: Long, val mime: ImageMime, val file: File?, val bytes: ByteArray?, val attempts: Int, val contentType: String?)
    data class RetryableError(val reason: DownloadFailureReason, val detail: String, val statusCode: Int?, val retryAfterMillis: Long?, val attempts: Int)
    data class PermanentError(val reason: DownloadFailureReason, val detail: String, val statusCode: Int?, val attempts: Int)
    data class NeedsBrowser(val reason: String, val host: String, val originalUrl: String, val retryToken: String, val statusCode: Int?)
    data class Cancelled(val traceId: String)
}

object DownloadMessages { fun of(result: DownloadResult): String?  // 사용자 문장, 성공·취소는 null
                           fun ofReason(reason: DownloadFailureReason): String }
```

```kotlin
// core/source/*
interface ComicSiteSource {
    val id: String
    fun canHandle(url: String): Boolean
    fun resolve(url: String): String
    fun extractPages(html: String, baseUrl: String): ComicPageExtraction
    fun buildRequest(pageUrl: String, imageUrl: String = pageUrl): SiteRequest
    fun dedupeKey(url: String): String
    fun browserRequirement(): BrowserRequirement
    val maxConcurrent: Int      // 기본 4
    val maxPerSecond: Double    // 기본 0(제한 없음)
}
object ComicSiteSourceRegistry { fun default(): ComicSiteSourceRegistry }
class ComicSiteSourceRegistry(sources: List<ComicSiteSource> = defaultSources()) {
    fun forUrl(url: String): ComicSiteSource
    fun candidatesFor(url: String): List<ComicSiteSource>
    fun resolve(url: String): String
    fun extractPages(html: String, pageUrl: String, source: ComicSiteSource? = null): ComicPageExtraction
    fun buildRequest(pageUrl: String, imageUrl: String): SiteRequest
    fun browserRequirement(url: String): BrowserRequirement
}
```

- `ComicExtractor(client, registry, cookieBridge)` — 두 인자는 기본값이 있어 기존 호출(`ComicExtractor()`, `ComicExtractor(client)`)이 그대로 동작한다.
- 기존 `ChapterDownloadStore(root, client, scope)` 생성자도 그대로다. 엔진을 직접 넘기려면 `ChapterDownloadStore(root, client, engine = engine)` 또는 `ChapterDownloadStore(context, engine)`.

## 4. 이번에 바뀐 동작(화면이 알아 둘 것)

1. 한 화의 이미지는 **동시에** 받는다(전역 8·호스트 4). 이미지 진행률이 `0 → 3`처럼 한 번에 뛸 수 있다(순차일 때보다 정확히 빠르다).
2. 이미지 한 장이 영구 실패하면 그 화 전체가 실패한다(기존과 같다). 이제 실패 이유가 `issues`에 남는다.
3. 403은 더 이상 3번 재시도하지 않는다(즉시 실패). 429·5xx·시간 초과는 자동 재시도한다.
4. 받은 내용이 HTML 오류 페이지·128B 미만·이미지 형식이 아니면 저장하지 않는다(예전에는 그대로 저장될 수 있었다).
