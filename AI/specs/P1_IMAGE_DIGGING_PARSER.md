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
