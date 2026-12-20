# 이미지 디깅 파서 프롬프트 (개인 소장용)

아래 프롬프트를 클릭뷰어(까비뷰어) 개발 AI에게 붙여넣어 사용하세요.

---

클릭뷰어에 개인 소장용 이미지 수집 파서를 추가해줘. 아래 구조와 규칙을 지켜줘.

## 대상 사이트 구조 (분석 완료)
- 클라이언트 스크립트가 데이터를 받아 화면을 구성하는 SPA 방식
- 본문 이미지는 img 태그, 처음 8장만 DOM에 있고 스크롤할수록 추가됨
- 이미지 도메인은 페이지와 별도, URL 패턴: https://{이미지서버}/webtoon/{작품ID}/{회차ID}/{해시}.webp
- 파일명이 해시라 URL 추측 불가, 페이지가 받는 목록을 읽어야 함
- 로그인 없이 열리고 Referer 요구 없음 (쿠키 없는 환경은 미확인)

## 파서 구조
- SiteParser 인터페이스: 작품 목록, 회차 목록, 이미지 URL 목록 3개 함수
- 사이트별 구현 분리, 도메인이 바뀌면 설정에서 주소만 교체 가능하게
- 이미지 목록 추출 순서:
  1. 페이지 스크립트가 호출하는 API/JSON 응답에서 URL 배열 추출
  2. 없으면 WebView로 열어 스크롤하며 DOM img 수집
- 추출 실패 시 오류 안내 표시, 조용히 실패하지 않기

## 다운로드 큐
- 회차 단위로 큐 등록, 동시 다운로드 2~3개 제한
- 실패 시 재시도 3회, 진행률 표시, 중단 후 재개 가능
- 파일명은 순번 저장(001.webp), 메타데이터 JSON에 원본 URL·작품·회차·수집일 기록
- 중복 회차 건너뛰기, 저장 공간 부족 시 시작 전 안내

## 요청 규칙
- 요청 간 간격 두기 (과도한 요청은 차단 원인)
- Referer·쿠키가 필요해지면 WebView 세션 공유로 해결
- User-Agent는 일반 브라우저 값 사용

## 검증
- 한 회차 수집 후 장 수와 페이지 표시 장 수 일치 확인
- 누락 장이 있으면 목록으로 보고
- 기존 백업/복원, 오류 안내 P0 작업과 충돌 없게 작은 PR로 나눠서 진행

---

## 적용 사양 교차 검증 및 3단 추출 전략 분석 (2026-12-21)

> 위 원문은 사용자 첨부 원문을 그대로 보존한 것이다. 아래는 현재 저장소 기준선(`main` `0ec8a8b`, localapi 1.0.82)과 대조한 적용 분석이다.

### 1. 기존 재사용 모듈

| 모듈 | 위치 | 재사용할 부분 |
| --- | --- | --- |
| `ComicSiteSource` / `ComicSiteSourceRegistry` | `app/src/main/java/com/kkabi/comicviewer/core/source/` | 사이트별 `canHandle`·`resolve`·`extractPages`·`buildRequest`·`dedupeKey`·`browserRequirement`, `maxConcurrent`(기본 4)·`maxPerSecond`(기본 0). 새 이미지 디깅 사이트 파서를 이 인터페이스에 붙인다 |
| `DownloadEngine` | `core/download/` | 전역·호스트 동시성, 재시도(지수 백오프·`Retry-After`), `minIntervalMillis`/`maxPerSecond` 요청 간격, 매직바이트·HTML 오류 페이지 검증, `Success`/`RetryableError`/`PermanentError`/`NeedsBrowser`/`Cancelled` 결과 |
| `CookieBridge` / `MutableCookieBridge` | `core/download/` | WebView 세션의 쿠키·User-Agent를 호스트별로 주입. 엔진은 WebView·Activity를 소유하지 않는다 |
| `ChapterDownloadStore` (+ `ChapterBatchDownloader`) | `core/` | 회차 폴더에 `%03d.<ext>`(001부터) 순번 저장, `meta.json`에 제목·주소·이전/다음 화·이미지 목록·저장 시각 기록, 임시 폴더→완료 폴더 교체. 완료 회차 중복 건너뛰기는 `ChapterBatchDownloader`가 이미 저장된 화를 완료로 세고 다시 받지 않는 방식 |
| `ApiSettings` | `localapi/` | 주소 4개(소설 사이트·회차 API·쿡마나·K만화)를 SharedPreferences에 저장·정규화(HTTPS 루트 도메인만)·백업/복원. 도메인 교체 UI는 이번 PR에서 Material 3 Compose(`ui/home/ApiSettingsSection.kt`)로 정리됨 |

### 2. 3단 다각도 이미지 추출 전략

1. **API/JSON 응답 추출** — 페이지 스크립트가 호출하는 목록 API/JSON에서 이미지 URL 배열을 먼저 읽는다(파일명이 해시라 URL 추측 불가).
2. **정적 HTML/지연속성 추출** — 응답 HTML 또는 정적 HTML에서 `GenericComicSiteSource` 계열 규칙(`data-*` 난독 → `src`/`srcset` → lazy 속성, 중복 제거)으로 수집한다. HTTP 요청은 `DownloadEngine`·`CookieBridge`를 탄다.
3. **동적 SPA WebView 스크롤 DOM 수집** — 위 두 단계로 얻지 못하면 WebView로 열어 스크롤하며 `img`를 모은다(처음 8장만 DOM에 있고 스크롤할수록 추가되는 구조). **URL 목록을 추출한 직후 `stopLoading()`·`destroy()`로 WebView를 정리하고 Activity/Context 참조를 남기지 않는다(RAM 누수 차단).** 세션 쿠키·UA는 `CookieBridge`로 이어받아 다음 요청에 쓴다.

추출에 실패하면 조용히 넘기지 않고 오류 안내를 표시한다.

### 3. `P1` 신규 보완 과제

- **영속 다운로드 큐** — 회차 단위 큐 등록, 중단 후 재개. 회차 동시성 2~3 제한과 이미지 단위 동시성(`DownloadEngine` 전역 8·호스트 4) 기준을 정리한다(두 축을 섞지 않는다).
- **시작 전 저장 공간 체크** — `StatFs`로 남은 공간을 확인해 부족하면 시작 전에 안내한다.
- **장 수 대조·누락 보고** — 수집한 이미지 장 수와 페이지 표시 장 수를 대조하고, 누락 장이 있으면 목록으로 보고한다.
- **`SiteParser` 확장** — 작품 목록·회차 목록·이미지 URL 목록 3개 함수를 가진 인터페이스. 사이트별 구현을 분리하고 도메인은 `ApiSettings`로 교체 가능하게 한다.

### 4. 한계 명시

- 캡차/Cloudflare는 자동 우회하지 않는다 — 사용자가 브라우저에서 세션을 통과한 뒤 `CookieBridge`로 이어받는 범위까지만.
- Canvas 스크램블/DRM 보호 유료 플랫폼은 제외한다.
- 기존 백업/복원·오류 안내 등 P0 작업과 충돌 없게 작은 PR로 나눠 진행한다.

---

## P1 확정 스펙 — 3사 통합 파서 · 영속 다운로드 큐 · 부분 실패 복구 (2026-12-21 최신화)

> **기준선**: `main` `a7d333ac` (PR #28 `P0-2 ui` 병합 = P0-0 `0ec8a8b` · P0-1 `a8e5dac` · P0-2 core `d57a693` · P0-3 `d0f5250` · P0-2 ui `a7d333ac` 완결본)
> **근거 자료**: `민균의 Notion` → 「클릭뷰어 개선방안 고민」(`43c000b8-83c8-80c5-b754-ee15bf93e627`)의 `[까비]` **P1 3사 통합 파서 확정 스펙 보완 — kmana10.net 실측 포함**(2026-12-21), `[Cue]` **추가 개선안 — 부분 실패 복구와 오프라인 무결성**(2026-12-20 댓글), `[까비]` **P1 역할 분담**(`core/` = 까비, `ui/` = 까바).
> **문서 위치**: 위 `[Muse]` 원문과 `0ec8a8b` 교차 검증/3단 추출 분석은 그대로 보존한다. 앞 분석과 내용이 갈리면 **이 절이 우선**한다(3사 이름과 실측 구조, `SiteParser` 3함수, 회차 단위 영속 큐·부분 실패 복구, `core/`↔`ui/` 계약을 확정).
> **이번 PR 범위**: 문서만 수정한다(`AI/specs/P1_IMAGE_DIGGING_PARSER.md`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`). `app/` 소스·`core/`·`ui/`·`localapi/`·Gradle·CI·매니페스트는 건드리지 않는다. 구현은 이 스펙을 기준으로 P1 첫 PR부터 별도 브랜치로 진행한다.

### 0. 한눈에 보기 — 3사 통합 요약

| 사이트 | `SiteParser.id` | 설정 대상 (`ApiSettings`) | 회차 페이지 주소 | 이미지 URL 규칙 (실측) | 1순위 추출 | 폴백 |
| --- | --- | --- | --- | --- | --- | --- |
| **쿡마나** | `cookmana` | `COOK` · `comic_cook_page_origin` · 기본 `https://cookmana.com` | `{COOK}/detail/{회차ID}` · `/episode/{회차ID}` | `GET {COOK}/api/detail/{회차ID}`의 `data.urls`(쉼표 구분) + `data.folder3` + `{COOK}/js/config.js`의 `dnsSrc2` 조합 `{dnsSrc2}kr{folder3}/{파일명}` · Referer·쿠키 불필요 | API/JSON | 정적 HTML(임베드 스크립트) → WebView 스크롤 DOM |
| **kmana** | `kmana` | `K` · `comic_k_page_origin` · 기본 `https://kmana10.net` | `{K}/detail/{작품ID}/{회차ID}` · `/episode/{작품ID}/{회차ID}/{id}` | `{K}/js/config.js`의 `dnsSrc`·`dnsSrc2`·`dnsSrc3`(오류 시 `dnsSrc2 → dnsSrc3` 폴백) + `{K}/webtoon/myJs/detail.js`의 `dealSrc(url, folder, folder2)` 구조 | API/JSON | 정적 HTML → WebView 스크롤 DOM |
| **마루마루** | `marumaru` | `SITE` · `novel_site_origin` · 기본 `https://marumaru118.com` | `{SITE}/webtoon/{작품ID}/{회차ID}` (SPA) | `https://{이미지서버}/webtoon/{작품ID}/{회차ID}/{해시}.webp` — 파일명 해시라 URL 추측 불가, 페이지가 받는 목록을 읽어야 함 | 정적 HTML → API/JSON | WebView 스크롤 DOM(처음 8장 + 스크롤 추가, 추출 직후 `destroy()`) |

- 쿡마나와 kmana는 **같은 계열**(`/js/config.js`의 `dnsSrc*` + JS `dealSrc`/폴더 조합)이지만 경로·인자·CDN 폴백 규칙이 달라 **파서는 사이트별로 분리**하고 공통 URL 조립 규칙만 공유한다.
- 마루마루는 클라이언트 스크립트가 화면을 구성하는 **SPA**이며 이미지 도메인이 페이지와 별도다.
- 세 사이트 모두 **도메인·CDN을 하드코딩하지 않고** 호출 시점의 `ApiSettings` 값과 `{도메인}/js/config.js`에서 동적으로 읽는다(§1.2).
- 실측되지 않은 API 경로·DOM 셀렉터·필드 이름은 **확인 전까지 하드코딩하지 않는다**. “실측 필요”로 표시한 항목은 구현 PR에서 실제 응답/페이지 픽스처로 확인한 뒤 테스트로 고정한다.

---

### 1. 3사 통합 `SiteParser` 구조

#### 1.1 `SiteParser` 3함수 계약 (신규 `core/parser/` 제안)

기존 `core/source/ComicSiteSource`(순수 HTML → 이미지, 네트워크 없음)는 **정적 HTML 단계의 규칙**으로 그대로 유지하고, 그 위에 네트워크를 다루는 3함수 `SiteParser`를 둔다. 기존 `ManatokiComicSiteSource`·`GenericComicSiteSource`·`ComicSiteSourceRegistry`는 깨지지 않게 남긴다.

```kotlin
// core/parser/SiteParser.kt (P1 구현 제안)
interface SiteParser {
    val id: String                 // "cookmana" | "kmana" | "marumaru"
    val displayName: String        // 화면·로그용 이름 ("쿡마나" · "kmana" · "마루마루")
    val siteTargetKey: String      // "comic_cook_page_origin" | "comic_k_page_origin" | "novel_site_origin"
    fun canHandle(url: String): Boolean

    // ① 작품 목록  ② 회차 목록  ③ 이미지 URL 목록 — 3함수
    suspend fun listWorks(listUrl: String, ctx: ParserContext): ParseOutcome<WorkList>
    suspend fun listEpisodes(workUrl: String, ctx: ParserContext): ParseOutcome<EpisodeList>
    suspend fun extractImageUrls(episodeUrl: String, ctx: ParserContext): ParseOutcome<ExtractedEpisode>
}

data class ParserContext(
    val fetcher: PageFetcher,            // OkHttp + CookieBridge + RetryPolicy.viewer + ErrorClassifier (core)
    val dom: DynamicDomCollector?,       // WebView DOM 수집기 (ui가 넘긴다). null이면 WebView 단계를 건너뛴다(테스트·헤드리스)
    val origin: String,                  // 호출 시점의 ApiSettings 대상 origin (캐시 금지)
    val configCache: SiteConfigCache      // origin별 config.js 캐시(origin 변경 시 무효)
)

sealed interface ParseOutcome<out T> {
    data class Success<T>(val value: T, val stage: ExtractionStage) : ParseOutcome<T>
    data class Failure(val error: ViewerError) : ParseOutcome<Nothing>   // scope = SITE_CONNECTION
}

enum class ExtractionStage { STATIC_HTML, API_JSON, DYNAMIC_WEBVIEW }

enum class CountSource { API_COUNT, PAGE_DISPLAYED, UNKNOWN }

data class DigImage(
    val index: Int,              // 0부터. 저장 파일 이름은 001부터
    val url: String,             // 절대 https 주소
    val cdnHost: String?,        // config.js에서 고른 CDN 호스트(진단·폴백용)
    val referer: String?         // 사이트가 요구할 때만. 쿡마나/kmana는 실측상 불필요
)

data class ExtractedEpisode(
    val pageUrl: String,         // 실제로 요청한 회차 페이지 주소(ApiSettings 치환 뒤)
    val title: String?,
    val workId: String?,
    val episodeId: String?,
    val images: List<DigImage>,  // 화 순서 그대로, 중복 제거
    val expectedCount: Int?,     // API 목록 수 또는 페이지 표시 장 수. 모르면 null
    val expectedCountSource: CountSource,
    val prevUrl: String?,
    val nextUrl: String?,
    val cdnHosts: List<String> = emptyList()
)
```

- **작품 목록·회차 목록**은 3사 모두 아직 셀렉터/경로가 실측 확정되지 않았다. 구현 PR에서 확인된 사이트만 채우고, 확인 전에는 `ParseOutcome.Failure(ErrorClassifier.unsupportedSite(...))` 또는 “목록 미지원”으로 돌려 **화면이 실행 가능한 것처럼 보이지 않게** 한다(`[Cue]`: 연결 전 기능은 비활성·상태 표시).
- `extractImageUrls` 결과의 `images`는 화 순서(만화는 순서가 곧 내용)이며 중복은 `dedupeKey` 기준으로 제거한다. 0장이면 조용히 성공하지 않고 `ParseOutcome.Failure(ViewerError(PARSE_OR_EMPTY, causeCode = "NO_IMAGES"))`로 돌려준다.
- `PageFetcher`(core 제안): `suspend fun get(url, headers, accept): FetchOutcome` — `OkHttpClient`·`CookieBridge`·`RetryPolicy.viewer()`(최대 3회, 300→800ms, 429 `Retry-After` 우선, 최대 5분)를 탄다. 응답 크기 상한(HTML 2MiB, JSON 2MiB), 상태·본문 힌트를 `ErrorClassifier.classifyHttp`·`classifyHtml`로 분류해 `ViewerError`를 만든다. 401/403/캡차/Cloudflare는 즉시 실패(`suggestsBrowser = true`), 429·5xx·연결/시간 초과만 정책대로 재시도.
- `ComicExtractor`(기존 단일 회차 열기)는 `SiteParserRegistry`에 맞는 P1 파서가 있으면 `extractImageUrls`를 쓰고, 없으면 지금의 `ComicSiteSourceRegistry`·`parsePage` 경로를 그대로 탄다(회귀 없음).
- 기존 `ComicSiteSource.extractPages(html, baseUrl)`는 `STATIC_HTML` 단계 규칙으로 재사용한다(`GenericComicSiteSource`의 난독 `data-*` → 지연 속성 → `srcset` → `src`, 숨김·자리표시자·광고 제외).

#### 1.2 `ApiSettings` 도메인 추적 — 파서·CDN 동시 추적

`localapi/ApiSettings.java`의 기존 대상 4개를 P1에서 그대로 쓴다. 새 도메인 저장 키를 만들지 않는다.

| 대상 | 키 (`kkabi_api_settings_v1`) | 기본값 | P1에서 쓰는 곳 |
| --- | --- | --- | --- |
| `SITE` | `novel_site_origin` | `https://marumaru118.com` | 마루마루 SPA 회차 페이지·목록(`{SITE}/webtoon/...`), 기존 소설 사이트 |
| `NOVEL` | `episode_api_origin` | `https://api.storagewebtoon.store` | 기존 소설 회차 API(회귀 없음, P1 파서 대상 아님) |
| `COOK` | `comic_cook_page_origin` | `https://cookmana.com` | 쿡마나 회차 페이지·`{COOK}/api/detail/{id}`·`{COOK}/js/config.js` |
| `K` | `comic_k_page_origin` | `https://kmana10.net` | kmana 회차 페이지·`{K}/webtoon/myJs/detail.js`·`{K}/js/config.js` |

**도메인 추적 규칙**

1. **호출 시점 해석** — 파서·큐·다운로더는 사이트 호스트를 상수로 들고 있지 않는다. 요청을 만들 때마다 `ApiSettings.comicPageUrl(...)`(기존 `ComicRoute.pageUrl` — 쿡마나·kmana 링크의 호스트만 설정값으로 치환하고 경로·쿼리·조각은 유지)과 `ApiSettings` 대상 origin을 읽는다. `ApiSettings.Target.origin`은 `volatile`이라 저장 즉시 다음 요청부터 반영된다.
2. **CDN도 따라간다** — CDN 호스트는 `{설정된 도메인}/js/config.js`를 그 origin에서 받아 읽는다(`dnsSrc`·`dnsSrc2`·`dnsSrc3`). 기본 CDN 주소를 3사용으로 하드코딩하지 않는다. 기존 `ComicExtractor.resolveViewerDns`의 `DEFAULT_DNS1/DEFAULT_DNS2`는 예전 스크립트형 뷰어 호환용으로만 남기고, P1 3사 파서는 `config.js` 실패를 오류로 알린다(`CONFIG_MISSING`/`PARSE_OR_EMPTY`).
3. **config.js 캐시** — `SiteConfigCache`는 origin별로 `dnsSrc*`를 캐시하되 **origin이 바뀌면 즉시 무효화**한다(키에 origin 포함 + `originRevision` 비교). 앱 프로세스 정적 상수로 영구 보관하지 않는다.
4. **origin 변경 감지** — `ApiSettings`에 `originRevision(): Long`(메모리 `AtomicLong`)을 추가하는 것을 P1 core 선행 변경으로 둔다. `init()`·`saveTargetOrigin()`·`restoreBackup()`으로 origin이 바뀔 때 +1 된다. 큐는 항목을 넣을 때 `originAtEnqueue`와 함께 저장해 두고 실행 전에 현재 revision/origin과 비교해 §4의 `DomainChangeNotice`를 낸다.
5. **보안 경계** — 설정 origin은 기존 `Origin.normalize`(HTTPS 루트 도메인만, 사용자 정보·경로·포트 금지)를 이미 통과한 값이다. `config.js`에서 나온 CDN 주소도 `https://` 절대 주소만 채택하고, 사설·로컬·비정상 호스트는 버린다. **이미지 CDN 호스트로 쿠키를 보내지 않는다**(`CookieBridge`는 사이트 origin 호스트에만 적용, 이미지 요청에는 쿡마나·kmana 실측상 Referer·쿠키 모두 불필요).
6. **설정 화면** — `ApiSettingsSection`의 「API·링크 수정」 주소 4개 저장·백업 복원·이전 주소 불러오기 흐름은 이미 있다. 저장 뒤 “다음 요청부터 적용됩니다” 토스트 위에 도메인 변경이 큐에 미치는 안내를 추가하는 것은 ui 몫(§4).

#### 1.3 사이트별 실측 규격

##### A. 쿡마나 — `CookManaSiteParser` (`id = "cookmana"`, 대상 `COOK`)

- **회차 주소**: `{COOK}/detail/{회차ID}` 또는 `{COOK}/episode/{회차ID}` (기존 `ComicRoute`·`CookLink` 패턴 `/(detail|episode)/[0-9]{1,20}/?`). 설정 도메인으로 들어온 링크도 같은 규칙으로 회차 ID를 뽑는다.
- **1단계 API/JSON(확정)**: `GET {COOK}/api/detail/{회차ID}`
  - 응답 JSON에서 `data.urls`(쉼표 구분 문자열), `data.folder3`를 읽는다.
  - `{COOK}/js/config.js`에서 `dnsSrc2`를 읽는다(기존 정규식은 `export const dnsSrc2 = "..."` 형태 — `export`가 없는 `const dnsSrc2 = "..."`도 받도록 픽스처로 고정).
  - 이미지 URL = `{dnsSrc2}kr{folder3}/{파일명}` — **[까비] 실측 표기 그대로**이며, `dnsSrc2` 끝 슬래시와 `folder3` 시작 슬래시 처리(중복 `//` 금지)는 실제 응답 픽스처 테스트로 고정한다. 파일 이름은 `data.urls` 항목에서 경로가 붙어 있으면 마지막 조각을 쓴다.
  - Referer·쿠키 불필요(실측) — 요청에는 일반 브라우저 UA만 싣고 쿠키는 붙이지 않는다.
  - `expectedCount = data.urls`의 비어 있지 않은 항목 수(중복 제거 후), `expectedCountSource = API_COUNT`.
- **2단계 정적 HTML**: API가 실패(비 2xx·JSON 아님·`data.urls` 비어 있음·`folder3` 없음)하면 회차 페이지 HTML에서 기존 `ComicExtractor` 스크립트형 규칙(`const urls = "..."`, `folder`/`folder2`/`parentId`/`id` + `config.js` `dnsSrc`/`dnsSrc2`)과 `ComicSiteSourceRegistry.extractPages`를 차례로 본다. `folder3`가 있는 페이지도 있으면 그 규칙을 먼저 본다.
- **3단계 WebView 스크롤 DOM**: 위 두 단계로도 0장이면 §2의 동적 수집으로 내려간다.
- 페이지 표시 장 수 대조가 필요하면 회차 페이지의 본문 이미지 개수(기존 `CookDiagnostic`이 보는 `.lazy-img-wrap img` 개수 계열)를 `PAGE_DISPLAYED`로 참고한다. **셀렉터가 페이지 개편으로 바뀔 수 있으므로 대조는 참고값**이며, 대조 불일치는 누락 보고로만 쓰고 성공을 막지 않는다(§3.5).
- Firecrawl 경로는 P1 파서가 부르지 않는다. 기존 `CookViewer`의 Firecrawl 버튼은 P0-3 동의(`FirecrawlConsent`)를 그대로 따른다.

##### B. kmana — `KmanaSiteParser` (`id = "kmana"`, 대상 `K`)

- **회차 주소**: `{K}/detail/{작품ID}/{회차ID}`(`https://kmana10.net/detail/1/252` 실측 정상 응답) 또는 `{K}/episode/{작품ID}/{회차ID}/{id}`(기존 `ComicRoute` 패턴).
- **실측 확인된 구성 요소** (2026-12-21, `kmana10.net/detail/1/252`):
  - 페이지가 `/webtoon/myJs/detail.js`와 `/js/config.js`를 불러온다.
  - `config.js`: `dnsSrc`·`dnsSrc2`·`dnsSrc3` — 이미지 요청 오류 시 **`dnsSrc2 → dnsSrc3` 순서로 폴백**한다.
  - `detail.js`: **`dealSrc(url, folder, folder2)`** 구조로 이미지 주소를 조립한다.
- **URL 조립**: `KmanaUrlBuilder`가 `dealSrc(url, folder, folder2)`의 인자 대응을 그대로 Kotlin으로 옮긴다. 각 인자(목록 문자열·`folder`·`folder2`)가 페이지의 어느 변수/응답에서 오는지는 **실측 `detail/1/252` 응답 HTML·`detail.js`·`config.js` 픽스처**로 고정한다(확인 전 하드코딩 금지).
- **추출 순서**: API/JSON(페이지 스크립트가 호출하는 목록 응답 또는 임베드 데이터) → 정적 HTML(임베드 스크립트 + Jsoup) → WebView 스크롤 DOM(§2). API 경로·필드 이름은 실측 픽스처로 확인된 것만 1단계로 올리고, 확인 전에는 정적 HTML부터 시도한다.
- **CDN 폴백 규칙**: 한 장이 `dnsSrc2` 호스트에서 연결 실패·시간 초과·5xx로 실패하면 같은 파일 이름을 `dnsSrc3` 호스트로 **장당 최대 1회** 다시 요청한다. 429는 폴백하지 않고 `suggestedWaitMs`만큼 기다린 뒤 같은 호스트로 재시도한다. 403·캡차·Cloudflare는 폴백·재시도 없이 `NEEDS_BROWSER`/차단 오류로 끝낸다. 최종적으로 받은 CDN 호스트를 `meta.json`에 남긴다.
- **참고(같은 계열)**: 쿡마나의 `{dnsSrc2}kr{folder3}/{파일명}`과 `dealSrc`의 인자 규칙은 비슷하지만 경로·필드가 다르다. 공통 유틸(`ConfigJsParser`, `CdnHostResolver`, 슬래시 정규화)만 공유하고 파서 클래스·픽스처는 따로 둔다.

##### C. 마루마루 — `MarumaruSpaParser` (`id = "marumaru"`, 대상 `SITE`)

- **구조**: 클라이언트 스크립트가 데이터를 받아 그리는 SPA. 본문 이미지는 `<img>`이고 **처음 8장만 DOM에 있고 스크롤할수록 추가**된다. 이미지 도메인은 페이지와 별도이며 `https://{이미지서버}/webtoon/{작품ID}/{회차ID}/{해시}.webp` 패턴이다. 파일명이 해시라 URL 추측이 불가능하므로 페이지가 받는 목록을 읽어야 한다.
- **회차 주소**: `{SITE}/webtoon/{작품ID}/{회차ID}`(설정 마루마루 도메인 기준). 로그인 없이 열리고 Referer 요구 없음(실측, 쿠키 없는 환경은 미확인).
- **1·2단계**: 정적 HTML에서 임베드 데이터/지연 속성(`GenericComicSiteSource` 규칙)을 먼저 보고, 페이지 스크립트가 호출하는 API/JSON 경로가 실측으로 확인되면 그 응답의 URL 배열을 1순위로 올린다. **현재 기록에는 그 API 경로가 확정돼 있지 않으므로 구현 PR에서 WebView 리소스 목록/페이지 원문으로 확인하기 전까지 API 경로를 하드코딩하지 않는다.**
- **3단계 WebView 스크롤 DOM(주 경로)**: §2의 `DynamicDomCollector`로 페이지를 열어 초기 8장을 기다린 뒤, 이미지 수가 더 늘지 않을 때까지(연속 2회 동일) 또는 예상 장 수에 닿을 때까지 스크롤하며 `img.currentSrc || img.src`를 모은다. 수집 조건: `https://` 절대 주소이고 경로가 `/webtoon/{작품ID}/{회차ID}/` 아래 `.webp`(또는 실측 이미지 확장자) — 광고·아이콘 제외. 중복은 해시/경로로 제거하고 순서는 문서 순서. 스크롤 상한(예: 40회)·전체 대기 상한(예: 60초)을 두고, 상한에 닿으면 지금까지 모은 목록으로 결과를 내고 `displayedCount`와 함께 누락 가능성을 보고한다. **URL 목록을 얻은 직후 `stopLoading()`·부모에서 제거·`destroy()`로 WebView를 정리하고 Activity/Context 참조를 남기지 않는다.**
- **차단 감지**: 페이지 제목/본문에서 Cloudflare·캡차·DDoS-Guard 표식(`BrowserRequirement.DEFAULT_CHALLENGE_MARKERS`)이 보이거나 WebView가 `onReceivedSslError`·차단 페이지로 끝나면 자동 우회하지 않고 `DynamicCollectResult.Blocked(challenge, viewerError)`로 돌려준다(§2.3).

---

### 2. 3단 다각도 추출 폴백

#### 2.1 단계 정의와 사이트별 순서

| 단계 | `ExtractionStage` | 하는 일 | 네트워크 |
| --- | --- | --- | --- |
| **A. 정적 HTML** | `STATIC_HTML` | 회차 페이지 HTML(서버 응답)에서 임베드 스크립트·지연 속성·`data-*`·`srcset`·`src`를 뽑는다(`ComicExtractor.parsePage` + `ComicSiteSourceRegistry`, `GenericComicSiteSource` 규칙) | `PageFetcher` (OkHttp + CookieBridge) |
| **B. API/JSON** | `API_JSON` | 페이지 스크립트가 호출하는 목록 API/JSON 응답에서 이미지 URL 배열·폴더 값을 읽는다(쿡마나 `data.urls`/`data.folder3` 등) | `PageFetcher` |
| **C. 동적 WebView** | `DYNAMIC_WEBVIEW` | WebView로 회차 페이지를 열어 스크롤하며 DOM `img`를 모은다. 끝나면 바로 `destroy()` | ui의 `DynamicDomCollector` |

- **사이트별 시도 순서**
  - 쿡마나·kmana: **B(API/JSON, 실측 확정 경로가 있을 때만) → A(정적 HTML) → C(WebView)**. 이유: 페이지 API가 가장 정확·저렴하고 실측돼 있다.
  - 마루마루·범용: **A(정적 HTML) → B(API/JSON, 경로가 실측 확인된 뒤) → C(WebView 스크롤 DOM)**. 이유: SPA라도 정적 응답에 목록이 심겨 있을 수 있고, API 경로는 아직 미확정이다.
- 어느 순서든 **이미지를 하나라도 얻은 첫 단계에서 멈춘다**. 단계 실패는 조용히 삼키지 않고 다음 단계로 내려가되, 마지막까지 0장이면 마지막 단계의 `ViewerError`(대개 `PARSE_OR_EMPTY`/`NO_IMAGES`, 차단이면 `RATE_LIMITED_OR_BLOCKED`/`AUTH_OR_CAPTCHA`)를 결과로 돌려준다. 실패를 “빈 성공”으로 바꾸지 않는다.
- 단계가 내려간 사실(`stage`)은 진단용으로만 남기고, 화면 문구는 기존 P0-2 `ErrorUiModel`을 그대로 쓴다.

#### 2.2 `DynamicDomCollector` 계약 (ui 구현, core가 호출)

```kotlin
// core/parser/DynamicDomCollector.kt (제안 — 구현은 ui)
interface DynamicDomCollector {
    suspend fun collect(request: DynamicCollectRequest): DynamicCollectResult
}

data class DynamicCollectRequest(
    val pageUrl: String,             // ApiSettings 치환 뒤 절대 https
    val imagePathPrefix: String?,    // 예: "/webtoon/{작품ID}/{회차ID}/" — 이 경로 아래만 수집
    val expectedCount: Int?,         // 알면 이 수에 닿으면 조기 종료
    val maxScrolls: Int = 40,
    val initialWaitMs: Long = 1_500,
    val scrollPauseMs: Long = 400,
    val settleRounds: Int = 2        // 이미지 수가 이만큼 연속 그대로면 종료
)

sealed interface DynamicCollectResult {
    data class Collected(val imageUrls: List<String>, val displayedCount: Int, val scrolls: Int, val title: String?) : DynamicCollectResult
    data class Blocked(val challenge: BrowserChallenge, val error: ViewerError) : DynamicCollectResult
    data class Failed(val error: ViewerError) : DynamicCollectResult
    data object Cancelled : DynamicCollectResult
}
```

- 구현(`ui/dig/WebViewDomCollector.kt` 제안)은 호출 안에서만 WebView를 만들고 `finally`에서 `stopLoading()`·부모 제거·`destroy()`·리스너 해제를 한다. 필드·정적 변수에 WebView/Activity를 붙잡지 않는다. 코루틴 취소 시 즉시 정리한다.
- 쿠키·UA는 앱이 이미 가진 `CookieManager`/`SessionCookieBridge` 흐름을 그대로 쓰고, 통과 뒤 세션은 `CookieBridge`로 `PageFetcher`·`DownloadEngine`에 전달된다(기존 `DownloadSession.install` 흐름 재사용, 새 권한 없음).
- WebView는 사용자가 통과한 세션을 재사용하는 범위까지만 쓴다. 캡차 자동 풀이·Cloudflare 우회는 하지 않는다.

#### 2.3 Cloudflare·캡차 → P0-2 연결

- 페이지·API·이미지 어느 단계에서든 차단을 만나면 `ErrorClassifier`로 분류해 `ViewerError`를 만들고(범위 `SITE_CONNECTION` 또는 이미지면 `CHAPTER_IMAGE`), `suggestsBrowser = true`·`retryable`·`suggestedWaitMs`를 그대로 싣는다.
- `DownloadResult.NeedsBrowser`는 기존처럼 `DownloadIssue.browser: BrowserChallenge`와 `viewerError`로도 남는다. ui는 `ErrorUiModel.model(viewerError, browserUrl = challenge.imageUrl ?: chapterUrl)` → `ViewerErrorCard`의 「브라우저로 열기」(`showBrowser`)를 띄우고, 기존 `BrowserWindow`로 연다. 사용자가 통과하면 `CookieBridge`가 쿠키를 넘겨 같은 회차를 다시 시도한다.
- 401/403/캡차/Cloudflare는 **자동 재시도·자동 우회 없음**. 429는 `suggestedWaitMs`(=`Retry-After`, 최대 5분)만큼 기다린 뒤 정책 횟수 안에서만 다시 시도한다.
- 차단·인증 오류의 진단 요약은 `ViewerError.safeSummary`(호스트·HTTP 상태만)와 `ErrorUi.diagnostics`(토큰 마스킹)를 쓰고, URL 경로·쿼리·쿠키는 남기지 않는다.

---

### 3. 공통 영속 다운로드 큐 & 부분 실패 복구

`[Muse]` 원문의 다운로드 큐 규칙(회차 단위 등록, 동시 2~3 제한, 재시도 3회, 진행률, 중단 후 재개, 순번 저장+메타 JSON, 중복 스킵, 저장 공간 사전 안내)과 `[Cue]`의 부분 실패 복구안(회차별 검증된 이미지 지점 저장·누락분 이어받기·부분 완료 표시·429 대기 준수·손상 파일만 재다운로드)을 하나의 코어 큐로 합친다. 기존 `ChapterBatchDownloader`(회차를 하나씩 순서대로)는 P1 큐로 대체하되, 전환 전까지 기존 동작을 깨지 않는다.

#### 3.1 두 축의 동시성 — 섞지 않는다

| 축 | 값 | 소유 |
| --- | --- | --- |
| **회차 동시성** (큐) | 기본 **2**, 범위 **1~3** | P1 새 큐(`DigDownloadQueue`) |
| **이미지 동시성** (엔진) | 전역 8 · 호스트 4 (기존 `DownloadConfig`/`DownloadEngine` 설정 그대로) | `DownloadEngine` |

- 회차 2~3개를 동시에 받아도 이미지 요청은 전역 8·호스트 4 세마포어를 함께 통과한다(엔진 기존 동작). 재시도 대기 중인 회차는 회차 슬롯을 놓아 다른 회차가 진행하게 한다.
- 사이트 소스/파서가 `maxConcurrent`·`maxPerSecond`를 주면 그 값이 우선이고, `DownloadRequest.minIntervalMillis`로 요청 간격을 둔다(과도한 요청은 차단 원인).

#### 3.2 영속 큐 모델

- 저장 위치: `filesDir/download_queue/queue_v1.json` (앱 내부, 새 권한 없음). 임시 파일에 쓰고 `fsync` 뒤 rename하는 원자적 쓰기, 상태 전이·완료/실패·주기적 체크포인트에서 저장.
- 복원: 앱 시작 시 `queue_v1.json`을 읽어 `RUNNING`/`EXTRACTING`/`DOWNLOADING`이던 항목은 `QUEUED`(부분 파일이 있으면 `PARTIAL`로 계산)로 되돌려 이어받는다. 깨진 JSON은 백업해 두고 빈 큐로 시작하며 오류를 조용히 숨기지 않는다.
- 민감 정보 없음: 쿠키·토큰·API 키는 저장하지 않는다. 회차/이미지 URL은 로컬 파일에만 두고 로그·백업·진단 복사로 내보내지 않는다.
- **P0-1 백업(v1)과의 관계**: `BackupEngine`의 허용 목록(즐겨찾기·보관함·이어보기·최근 기록·화면 설정·주소 4개)에 큐 상태·부분 다운로드는 **넣지 않는다**(v1 불변). 필요하면 후속 `schemaVersion 2` 후보로만 다룬다.

```json
// queue_v1.json 항목 예 (제안)
{
  "queueVersion": 1,
  "items": [{
    "id": "cookmana:detail/12345",
    "parserId": "cookmana",
    "siteTargetKey": "comic_cook_page_origin",
    "originAtEnqueue": "https://cookmana.com",
    "url": "https://cookmana.com/detail/12345",
    "seriesTitle": "…", "title": "…",
    "state": "PARTIAL",
    "expectedImages": 48, "expectedCountSource": "API_COUNT",
    "verifiedImages": 41, "missingIndices": [2, 17, 33, 34, 35, 40, 46],
    "retryCount": 1, "waitUntilMillis": null,
    "lastErrorSummary": "요청이 제한됐거나 사이트가 차단했어요 (HTTP 429) · cookmana.com",
    "createdAt": 0, "updatedAt": 0
  }]
}
```

#### 3.3 시작 전 저장 공간 체크

- 회차/큐 시작 전 `StatFs(rootDir.path).availableBytes`로 남은 공간을 확인한다.
- 필요 공간 추정 = `expectedImages × 장당 추정 바이트` + 안전 여유(최소 20MB 또는 추정의 10% 중 큰 값). 장당 추정은 같은 작품의 직전 회차 평균(있으면) 또는 보수적 기본값(예: 1.5MB/장, 상수로 분리)을 쓴다. `expectedImages`를 모르면 최소한 기본값으로라도 계산한다.
- 부족하면 시작하지 않고 `StorageShortfall(requiredBytes, availableBytes)` 이벤트로 알린다. 화면은 “저장 공간이 부족합니다. 약 N MB 필요 · 남은 공간 M MB”를 보여 주고, 공간이 생긴 뒤 큐를 다시 시작할 수 있게 한다. 받는 도중 부족해지면 큐를 일시정지하고 해당 회차를 `PARTIAL`로 남긴다(받은 파일은 버리지 않는다).

#### 3.4 회차별 검증 지점 저장·부분 실패 복구 (`[Cue]`)

**작업 폴더와 검증 규칙**

```
downloaded_chapters/
  3f2a91c0d47b8e15.partial/          ← 받는 중/부분 완료(영속)
    001.webp, 002.webp, …           ← 검증을 통과해 원자적으로 확정된 이미지만
    progress.json                   ← 회차 정보 + 검증 지점
  3f2a91c0d47b8e15/                  ← 완료된 회차(기존 최종 폴더, meta.json 존재)
    001.webp, …, meta.json
```

- 이미지 한 장은 `{이름}.tmp`에 받아 `ImageValidation`(HTTP 상태·Content-Type·매직바이트·최소 128B·HTML 오류 페이지 차단)을 통과한 뒤에만 `%03d.<ext>`로 rename한다. rename 전 파일은 검증된 것으로 치지 않는다.
- `progress.json`에는 회차 주소·제목·작품·회차·`expectedCount`(+출처)·`verified` 목록(`index`, `file`, `sourceUrl`, `bytes`, `cdnHost`, `sha256` 선택)·`lastVerifiedIndex`·`updatedAt`을 기록한다. 한 장이 확정될 때마다 갱신한다.
- **이어받기**: 재시작·재개 시 `.partial` 폴더를 훑어 각 `verified` 파일이 존재·크기 일치·매직바이트 일치인지 확인한다. 정상 파일은 건너뛰고 **누락되거나 읽을 수 없는(0바이트·깨진) 파일만** 다시 받는다. `progress.json`이 없거나 깨졌으면 폴더의 파일 이름·매직바이트로 검증 지점을 재구성하되, 목록(`sourceUrl`)을 다시 뽑아 대조한다.
- **목록이 바뀐 경우**: 재추출한 이미지 목록과 `verified[i].sourceUrl`이 다르면 그 인덱스는 검증을 취소하고 새 URL로 다시 받는다. 새 목록에 없는 기존 파일은 최종 회차에 넣지 않는다.
- **중복 회차 건너뛰기**: 완료 폴더에 `meta.json`이 있고 기대 장 수·모든 파일 검증이 맞으면 다시 받지 않는다. 예전처럼 `meta.json` 존재만으로 완료라고 보지 않고 검증 장 수를 확인한다.
- **부분 완료 표시**: 기대 장 수보다 검증 장 수가 적거나 `missingIndices`가 비어 있지 않으면 상태는 `PARTIAL`이다. **절대 `COMPLETED`·“다운로드 완료”로 표시하지 않는다.** `downloadStates`의 `Completed`·`downloadedList`(보관함)에도 올리지 않고, 큐 스냅샷의 `PARTIAL`로 보여 준다.
- **완료 처리**: 모든 인덱스가 검증되면 `meta.json`(형식 3 제안 — 기존 `version:2` 필드 + `sourceUrls`/`originalUrl`·작품·회차·수집일(`collectedAtMillis`)·`cdnHosts`)을 쓴 뒤 `.partial` 폴더를 최종 `{해시}` 폴더로 원자적으로 교체한다. 기존 형식 1·2 `meta.json`은 그대로 읽힌다.
- **손상 파일만 재다운로드**: 보기/검증 중 이미지 디코딩 실패가 확인되면 ui가 `queue.reportImageDecodeFailure(url, index)`를 부르고, 큐는 그 인덱스만 검증 취소해 다시 받는다(회차 전체를 다시 받지 않는다).

#### 3.5 재시도·429·차단 규칙

| 상황 | 동작 |
| --- | --- |
| 연결 실패·시간 초과·5xx | 엔진/`RetryPolicy` 정책대로 재시도(이미지 6회, 페이지 3회). 큐 회차 재시도는 **최대 3회**(처음 실패 포함, 사용자 수동 재시도는 별도) |
| **429** | `ViewerError.suggestedWaitMs`(=`Retry-After`, 없으면 백오프, 최대 5분)를 **반드시 준다**. 대기 중에는 회차 슬롯을 놓고 `WAITING_RETRY`로 표시(`waitUntilMillis`). 429 직후 즉시 재시도·CDN 호스트 갈아타기 금지, 반복 상한 초과 시 `FAILED`(retryable=true, 대기 안내 유지) |
| 401·403·캡차·Cloudflare | 재시도하지 않음. `NEEDS_BROWSER`(또는 차단 오류) + `BrowserChallenge` → P0-2 `ViewerErrorCard` 「브라우저로 열기」 → 사용자가 통과하면 `CookieBridge`로 쿠키 전달 후 재시도 |
| 404·410 | 즉시 영구 실패(`NOT_FOUND`). 재시도 없음 |
| 저장 공간 부족 | 큐 일시정지 + `StorageShortfall`, 부분 파일 보존 |
| 이미지 손상(매직바이트 불일치·디코딩 실패) | 그 장만 재다운로드(최대 횟수 안) |

#### 3.6 수집 장 수 대조·누락 장 보고

- 기대 장 수 우선순위: ① API/JSON 목록 수(`API_COUNT`, 쿡마나 `data.urls` 등) → ② 페이지 표시 장 수(`PAGE_DISPLAYED`: 페이지 표시 개수/WebView `displayedCount`) → ③ 모름(`UNKNOWN`).
- 진행률: 기대 장 수를 알면 확정 진행률(`verified/expected`), 모르면 **불확정 진행 표시 + “N장 수집됨”**(`[키링]` P1-1의 0% 고착 해소 규칙과 동일). 알게 되는 순간 확정으로 전환한다.
- 대조: 추출 목록 수·기대 장 수·실제 검증 장 수를 비교해 부족한 인덱스 목록 `missingIndices`를 만든다. 페이지 표시 장 수가 더 크면 “페이지에는 M장으로 보이는데 N장만 찾음” 누락 보고를 함께 남긴다(조용히 넘기지 않는다).
- 누락 보고: `DigQueueItem.missingIndices`·`MissingImages(expected, collected, missingIndices)` 이벤트로 ui에 전달. 화면은 “누락 장: 3, 7, 12 (3장)”과 「빠진 장만 다시 받기」(`retryMissing`)를 제공한다.
- 대조 결과가 불일치여도 이미 받은 정상 파일은 버리지 않는다(누락만 재시도).

#### 3.7 알림·포그라운드 서비스

- 기존 `DownloadService`/`DownloadSnapshot` 흐름을 재사용한다. 큐가 돌면 `DownloadCenter`가 서비스를 깨우고, 스냅샷에 큐 진행(회차 `done/total`, 현재 회차·장 수, `PARTIAL`이면 “일부 완료” 표시)을 싣는다. 작업이 없어지면 서비스는 지금처럼 스스로 끝난다.
- Android 13+ 알림 권한은 기존 다운로드 알림 흐름을 그대로 따른다(새 권한 없음).

---

### 4. `core/` ↔ `ui/` 인터페이스 계약

#### 4.1 역할 분담 (Notion `[까비]` P1 역할 분담)

| 영역 | 담당 | 내용 |
| --- | --- | --- |
| `core/parser/`·`core/dig/` | **까비** | `SiteParser` 3함수·3사 파서·`SiteConfigCache`/`ConfigJsParser`·`PageFetcher`·`DigDownloadQueue`·영속 저장·부분 실패 복구·저장 공간 체크·장 수 대조·`ViewerError` 분류·단위 테스트/픽스처 |
| `ui/dig/`·`ui/i18n/DigUiStrings.kt`·연결 | **까바** | `DynamicDomCollector`(WebView 스크롤·즉시 `destroy()`)·큐 진행/부분 완료/누락 장 재시도 UI·도메인 변경 안내·`ErrorUiModel`/`ViewerErrorCard` 연동·`ApiSettingsSection` 저장/복원 뒤 알림 연결·컴파일 계약/누수 테스트 |
| `localapi/ApiSettings.java` | **까비**(최소 변경) | 기존 시그니처 유지. P1 선행으로 `originRevision(): Long` 같은 읽기 전용 헬퍼만 추가 가능(도메인 저장 규칙 변경 없음) |
| 검수·병합 | **까비** | RAM 누수 점검, 단위 테스트, 고정 서명 CI 확인, `main` 병합 |

- **충돌 방지**: 까비는 `core/`·`localapi/`만, 까바는 `ui/`만 수정한다. `UiStrings`(255 인자 한도)는 어느 쪽도 건드리지 않는다. 공유 파일(`DownloadCenter` 등)을 건드려야 하면 먼저 인터페이스 계약(이 절)을 기준으로 나눈다.

#### 4.2 코어 공개 API (까바 ui 연결용 제안)

```kotlin
// core/dig/DigQueueModels.kt (제안)
enum class DigItemState {
    QUEUED, EXTRACTING, DOWNLOADING, WAITING_RETRY,
    PARTIAL, COMPLETED, FAILED, NEEDS_BROWSER, PAUSED, CANCELLED
}

data class DomainChangeNotice(
    val siteLabel: String,          // "쿡마나" · "K만화" · "마루마루"
    val siteTargetKey: String,
    val oldOrigin: String,
    val newOrigin: String,
    val affectedItems: Int
)

data class StorageShortfall(val requiredBytes: Long, val availableBytes: Long)

data class MissingImagesReport(
    val expected: Int?, val collected: Int,
    val missingIndices: List<Int>,
    val pageDisplayed: Int? = null
)

/** 큐 항목의 화면용 스냅샷 — 불변 값. 빠르게 변하면 통째로 새 리스트를 발행한다. */
data class DigQueueItem(
    val id: String,
    val url: String,                 // ApiSettings 치환 뒤 요청 주소
    val parserId: String,
    val title: String,
    val seriesTitle: String?,
    val state: DigItemState,
    val expectedImages: Int?,        // null이면 불확정
    val collectedImages: Int,        // 지금까지 찾은 이미지 수(불확정 표시용)
    val verifiedImages: Int,
    val missingIndices: List<Int>,
    val percent: Int?,               // expected 알 때만 0~100, 아니면 null
    val waitUntilMillis: Long?,      // 429 등 대기 중이면 그 시각
    val retryCount: Int,
    val error: ViewerError?,         // P0-2 분류 그대로. 화면은 ErrorUiModel.model()에 넘긴다
    val browser: BrowserChallenge?,  // 있으면 「브라우저로 열기」
    val missing: MissingImagesReport?,
    val domainNotice: DomainChangeNotice?
)

data class DigQueueSnapshot(
    val items: List<DigQueueItem>,
    val running: Boolean,
    val paused: Boolean,
    val activeChapters: Int,
    val chapterConcurrency: Int,     // 기본 2, 1~3
    val storageWarning: StorageShortfall? = null
)

sealed interface DigQueueEvent {
    data class DomainChanged(val notice: DomainChangeNotice) : DigQueueEvent
    data class StorageBlocked(val shortfall: StorageShortfall) : DigQueueEvent
    data class MissingReported(val url: String, val report: MissingImagesReport) : DigQueueEvent
    data class BrowserRequired(val url: String, val challenge: BrowserChallenge, val error: ViewerError) : DigQueueEvent
    data class ItemFinished(val url: String, val state: DigItemState) : DigQueueEvent
}

// core/dig/DigDownloadQueue.kt (제안)
class DigDownloadQueue {
    val snapshot: StateFlow<DigQueueSnapshot>
    val events: SharedFlow<DigQueueEvent>

    fun enqueue(requests: List<DigEnqueueRequest>): EnqueueResult   // 중복 회차는 건너뛰고 알려 준다
    fun pause()
    fun resume()
    fun cancel(url: String)
    fun retry(url: String)              // 실패·차단 회차 다시 시도
    fun retryMissing(url: String)       // 누락/손상 장만 다시 받기
    fun remove(url: String)
    fun reportImageDecodeFailure(url: String, index: Int)
    fun setChapterConcurrency(value: Int)   // 1~3으로 잘라 적용
}
```

- `DigEnqueueRequest`는 회차 페이지 주소(설정 도메인으로 치환 가능한 원본)·제목·작품 정보·(선택)`ComicChapter` 이미지 목록을 받는다. 목록이 없으면 큐가 파서로 뽑는다.
- `DigQueueItem.error`는 항상 P0-2 `ViewerError`다(파서·페이지 범위 `SITE_CONNECTION`, 이미지 범위 `CHAPTER_IMAGE`). 새 오류 문자열 체계를 만들지 않는다.

#### 4.3 UI 연결 계약

1. **진행률·큐 상태** — ui는 `queue.snapshot`을 구독해 항목마다:
   - `DOWNLOADING`/`EXTRACTING`: 확정이면 `percent` 막대 + “`verified/expected`장”, 불확정이면 불확정 막대 + “`collectedImages`장 수집됨”. 현재 회차·남은 회차 수·취소 버튼(기존 `BatchSaveCard` 스타일 재사용).
   - `PARTIAL`: “일부 완료 `verified`/`expected`장 · 누락 N장” + 「빠진 장만 다시 받기」(`retryMissing`) + 「다시 시도」(`retry`). **완료로 표시하지 않는다.**
   - `WAITING_RETRY`: `waitUntilMillis`로 남은 시간을 계산해 “약 N초 후 재시도” 표시. 문구 포맷은 `ErrorUi.retryWaitText`/`ErrorUi.withWaitHint`를 재사용.
   - `NEEDS_BROWSER`/`FAILED`: `error`를 `ErrorUiModel.model(error, browserUrl = browserOrUrl)`에 넘겨 `ViewerErrorCard`(제목·설명·추천 행동·「브라우저로 열기」/「다시 시도」/「진단 요약 복사」)를 그대로 띄운다.
   - `COMPLETED`: “저장됨” 표시. 보관함(`downloadedList`)은 완료 폴더만 포함한다.
2. **누락 장 재시도** — `DigQueueItem.missingIndices`/`missing`을 보고 “누락 장: 3, 7, 12 (3장)” 목록과 버튼을 띄운다. 버튼은 `queue.retryMissing(url)`만 호출한다(정상 파일은 건너뛰고 누락·손상만 다시 받는다).
3. **도메인 변경 안내** — `ApiSettingsSection`에서 주소 저장/복원/이전 주소 불러오기로 origin이 바뀌면(기존 “다음 요청부터 적용됩니다” 토스트 시점, 또는 `ApiSettings.init` 뒤) 큐가 `DomainChangeNotice`를 발행한다. ui는 “`{siteLabel}` 주소가 `{oldOrigin}` → `{newOrigin}`로 바뀌었습니다. 대기 중인 N화는 새 주소로 다시 확인합니다.”를 보여 주고 「새 주소로 계속」/「나중에」를 고르게 한다. `DomainChangeNotice.affectedItems > 0`이면 설정 시트를 닫은 뒤에도 보이도록 홈/큐 화면에 안내한다.
   - 계속하면 큐가 항목 주소를 새 origin으로 다시 해석(`ApiSettings.comicPageUrl`)해 추출부터 새로 한다. 옛 origin의 부분 파일은 사용자 확인 없이 지우지 않고 남겨 둔다.
   - 이미 `COMPLETED`인 회차는 옛 URL·오프라인 파일 그대로 열린다(영향 없음).
4. **문구** — 큐·부분 완료·도메인 안내 문구는 새 한국어 파일 `ui/i18n/DigUiStrings.kt`에 둔다. **`UiStrings`에 항목을 추가하지 않는다**(JVM 255 인자 한도). 다른 언어 키트도 추가하지 않는다(2026-12-09 지시). 오류 문구는 기존 `ErrorUiStrings`를 그대로 쓴다.
5. **누수 금지** — ui의 `DynamicDomCollector`는 호출 안에서만 WebView를 만들고 `destroy()`까지 끝낸다. ViewModel·싱글턴·정적 필드에 Activity/WebView/Context를 저장하지 않는다. WebView 스레드(메인)와 IO 코루틴 전환은 `withContext(Dispatchers.Main)` + `suspendCancellableCoroutine` 안에서 짧게 한다.
6. **연결 지점(제안)** — `DownloadCenter`에 `val digQueue: DigDownloadQueue`·`val siteParsers: SiteParserRegistry`를 노출하고, `ReaderViewModel`·`HomeScreen`(보관함/저장 영역)이 구독한다. `DownloadService` 알림 스냅샷에도 큐 항목 요약을 추가한다(기존 `DownloadSnapshot` 하위 호환 유지).

---

### 5. P0 완결 기준(`a7d333ac`)과의 접점

| P0 자산 | 위치 | P1에서 쓰는 방식 |
| --- | --- | --- |
| `ViewerError`·`ViewerErrorCategory`·`ViewerErrorScope`·`ErrorSanitizer` | `core/error/ViewerError.kt` | 파서·큐 실패의 단일 오류 타입. `suggestsBrowser`·`isBlocked`·`retryable`·`suggestedWaitMs`·`safeSummary`를 그대로 사용 |
| `ErrorClassifier`·`RetryPolicy` | `core/error/ErrorClassifier.kt`·`RetryPolicy.kt` | `PageFetcher`·파서·큐의 HTTP/예외/HTML 분류와 재시도(페이지 3회, 이미지 6회, 429 `Retry-After`). `ErrorClassifier.fromDownloadResult`로 `DownloadIssue.viewerError` 채움 |
| `ErrorUiModel`·`ErrorUi`·`ViewerErrorCard`·`ErrorUiStrings` | `ui/error/ErrorUiModel.kt`·`ui/components/ViewerErrorCard.kt`·`ui/i18n/ErrorUiStrings.kt` | 큐·파서 오류 표시를 새로 만들지 않고 `ErrorUiModel.model(error, browserUrl)`·`retryWaitText`·`withWaitHint`·`diagnostics`를 재사용 |
| `FirecrawlConsent`·`FirecrawlUi` | `localapi/FirecrawlConsent.java`·`FirecrawlUi.java` | 손대지 않는다. P1 파서는 Firecrawl을 호출하지 않으며, Firecrawl은 기존 동의(`consent_v1`)를 통과한 경로에서만 쓴다 |
| `BackupEngine`·`AndroidBackup` | `core/backup/` | v1 허용 목록·스키마 변경 없음(큐·부분 다운로드 제외). 복원으로 `api_urls`가 바뀌면 `ApiSettings.init(app)` 뒤 `originRevision`이 올라가 §4.3의 도메인 변경 안내가 자연히 발동한다 |
| `CookieBridge`·`MutableCookieBridge`·`SessionCookieBridge`·`DownloadSession` | `core/download/`·`ui/browser/` | WebView가 통과한 세션을 `PageFetcher`·`DownloadEngine`에 전달. 이미지 CDN 호스트에는 쿠키를 보내지 않는다 |
| `DownloadEngine`·`DownloadConfig`·`DownloadResult`·`DownloadIssue` | `core/download/`·`core/ChapterDownloadStore.kt` | 이미지 한 장 다운로드·검증·재시도·동시성(전역 8/호스트 4)·`NeedsBrowser`를 그대로 탄다. 큐는 회차 동시성(2~3)만 추가로 관리 |
| `ChapterDownloadStore` | `core/ChapterDownloadStore.kt` | 최종 형식(`%03d.<ext>` + `meta.json`) 유지, 부분 작업 폴더(`.partial` + `progress.json`)와 검증 지점·형식 3 메타를 추가. 기존 형식 1·2 읽기 호환 |
| `ChapterBatchDownloader` | `core/ChapterBatchDownloader.kt` | 기존 순차 묶음 저장은 유지(하위 호환). P1 큐가 준비되면 묶음 저장 버튼이 큐를 쓰도록 전환 |
| `ComicSiteSource`·`ComicSiteSourceRegistry`·`GenericComicSiteSource` | `core/source/` | 정적 HTML 단계 규칙으로 재사용. P1 파서는 그 위의 네트워크 단계를 맡는다 |
| `ApiSettings`·`ComicRoute`·`Origin` | `localapi/` | 주소 4개·`comicPageUrl` 치환·HTTPS 정규화를 그대로 사용. `originRevision`만 추가 제안 |

---

### 6. 구현 PR 분할과 완료 기준

작은 PR로 나눈다(자동 병합 금지, PR 단계 APK 없음).

| PR | 담당 | 범위 | 핵심 테스트 |
| --- | --- | --- | --- |
| **P1-spec**(이 PR) | 까바 | 이 문서 최신화 + `CURRENT_TASK`·`CHANGELOG` (문서만) | 없음(코드 무변경) |
| **P1-parser-core** | 까비 | `SiteParser` 3함수·`SiteParserRegistry`·`CookManaSiteParser`·`KmanaSiteParser`·`MarumaruSpaParser`·`ConfigJsParser`/`SiteConfigCache`/`KmanaUrlBuilder`·`PageFetcher`·`ApiSettings.originRevision` | 사이트별 샘플 HTML/JSON/`config.js`/`detail.js` 픽스처: `data.urls` 분해·`folder3`·`dnsSrc*`(2→3 폴백)·`dealSrc` 인자 대응·마루마루 8장+스크롤 DOM 픽스처. `ApiSettings` 도메인 변경 시 요청·CDN이 새 origin을 따르는지, 하드코딩 호스트 0건. 차단/캡차 → `ViewerError.suggestsBrowser`, 429 `suggestedWaitMs`, 403 즉시 실패 |
| **P1-queue-core** | 까비 | `DigDownloadQueue`·`queue_v1.json` 영속·회차 동시성 2~3·저장 공간 체크·`.partial`/`progress.json` 검증 지점·누락분 이어받기·손상 파일만 재다운로드·429 대기/재시도 상한·장 수 대조·누락 보고 | `LocalHttpServer`로: 회차 도중 앱 종료 시뮬레이션 → 재시작 후 검증 파일 재다운로드 0·누락만 받음, 깨진 파일 1장 → 그 장만 재다운로드, 부분 회차 `COMPLETED`/보관함 미포함, 429 `Retry-After` 대기시간 준수·상한, 저장 공간 부족 시작 차단, 장 수 불일치 누락 목록 |
| **P1-dig-ui** | 까바 | `ui/dig/WebViewDomCollector`·큐 진행/부분 완료/누락 재시도 UI·도메인 변경 안내·`DigUiStrings`·`ErrorUiModel`/`ViewerErrorCard` 연동·`DownloadCenter`/`DownloadService` 스냅샷 연결 | 컴파일 계약(WebView `destroy()`·`stopLoading()`·Activity 참조 없음), 큐 상태→화면 모델 단위 테스트, `UiStrings` 무수정 |

**P1 완료 기준(전체)**

- [ ] 쿡마나·kmana·마루마루 세 파서가 `SiteParser` 3함수 구조로 분리되고, 설정 `ApiSettings`의 4개 도메인·`config.js` CDN을 호출 시점에 추적한다(하드코딩 0건, 도메인 변경 테스트 통과).
- [ ] 3단 폴백(정적 HTML → API/JSON → WebView 스크롤 DOM; 쿡마나·kmana는 실측 API 우선)이 순서대로 동작하고 첫 성공에서 멈춘다. 실패는 `ViewerError`로 표시되고 조용히 넘어가지 않는다.
- [ ] WebView DOM 수집은 URL 목록을 얻은 직후 `destroy()`로 정리되고 Activity/Context를 남기지 않는다.
- [ ] Cloudflare·캡차·403은 자동 우회 없이 `suggestsBrowser`로 「브라우저로 열기」를 띄우고, 통과 후 `CookieBridge` 세션으로 재시도한다.
- [ ] 큐: 회차 단위 영속·중단 후 재개·동시 2~3 제한(이미지 동시성과 분리)·중복 회차 건너뛰기·시작 전 저장 공간 체크.
- [ ] 부분 실패 복구: 회차별 검증 지점 저장, 재시작 시 정상 파일 건너뛰고 누락·손상 분만 이어받기, 부분 회차는 완료로 표시하지 않음, 손상 파일 1장만 재다운로드.
- [ ] 429는 `suggestedWaitMs`를 지키고 재시도 횟수를 제한한다. 401/403은 무한 재시도 없이 브라우저 안내.
- [ ] 수집 장 수와 기대·표시 장 수를 대조해 누락 장 목록을 보고하고 「빠진 장만 다시 받기」를 제공한다.
- [ ] `core/`↔`ui/` 계약(§4) 그대로: `ViewerError`→`ErrorUiModel`/`ViewerErrorCard`, 도메인 변경 안내, `UiStrings`·`BackupEngine` v1 무수정, `FirecrawlConsent` 경로 무변경.
- [ ] 단위 테스트 통과·`assembleDebug` 성공·RAM 누수 점검 기록·PR CI 통과 뒤 까비가 `main` 병합.

**하지 않는 것(한계)**

- 캡차·Cloudflare 자동 풀이/우회, Canvas 스크램블·DRM·유료 우회, 로그인 자동화는 하지 않는다.
- 실측되지 않은 API 경로·DOM 셀렉터·필드 이름을 추측해 넣지 않는다(픽스처로 확인한 뒤에만).
- Firecrawl을 P1 파서에 끌어들이지 않는다(P0-3 동의 경로만 유지).
- `UiStrings` 항목 추가, 새 권한·새 라이브러리 도입, `applicationId`·고정 서명·`build.gradle.kts`·워크플로·매니페스트 수정, `BackupEngine` v1 스키마 변경은 금지한다.
- 로그·진단·백업에 쿠키·토큰·API 키·전체 URL 경로를 남기지 않는다. 외부 공유는 사용자가 `ErrorUi.diagnostics`(가려진 요약)를 명시적으로 복사할 때만이다.
