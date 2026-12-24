# 현재 작업 지시서 (CURRENT_TASK)

새 기능·수정은 **ChatGPT(기획/지시) → Muse(디자인) → 까비(`core/`)·까바(`ui/`) 구현 → QA → GitHub 저장 → 테스트 → 최종 검수** 순서로 이 문서를 기준으로 전달하고 결과를 기록합니다.

---

## 후속 수정 (2026-12-24) — 쿡마나 광고 오분류 수정 (PR #42 보강)

- 배경: PR #42 실서버 스모크에서 `cookmana.com/detail/1836471`이 `const urls` 임베드 없이 `/js/detail-images.js`로 클라이언트 로딩하고 UI 아이콘·광고 13장만 있는데, API·config 실패 시 이 13장을 `Success(STATIC_HTML)`로 반환하는 오분류 확인(`work/pr42-smoke-evidence/REPORT.md` 이슈 A).
- 수정:
  - `CookManaSiteParser`: API가 `data.urls`를 준 경우 `config.js` 실패 시 정적 HTML 폴백 금지(`configError` 반환). 임베드 스크립트 조립 실패도 `configError`로 실패.
  - `FamilyHtml.staticImages` + `isComicContentUrl`: 범용 `<img>` static 폴백은 `config.js` CDN 호스트의 `/kr/`·`/image_pst-123/`·`/toon_pst-123/` 실제 만화 경로만 채택(설정 실패 시 0장). `KmanaSiteParser`에도 같은 규칙 적용.
  - `ComicExtractor.SKIP_PATTERNS`: `icon-`(경로 조각 시작)·`290x125`·광고 호스트(`angle777899.com`·`live-008.com`) 추가.
- 회귀 테스트: 2026-12-24 실서버 HTML 최소 픽스처(`COOK_PAGE_CLIENT_LOADED`)로 ① API·config 모두 실패 → `Failure`(광고·UI 13장 미반환) ② API 성공·config 실패 → `Failure` ③ API+config 정상 → `Success` 10장, kmana 실서버 30장 `STATIC_HTML` 성공.
- 결과: `:app:testDebugUnitTest` **1,217건 통과(실패 0)**, `:app:lintDebug` **0 errors, 25 warnings**. `main` 병합·최종 APK는 이어서 진행.
- 범위 제외: 마루마루 기본 도메인(`118→120`), `ResponseValidator` 401 죽은 코드.

---

## Task (2026-12-24) — 다운로드 엔진 리팩터링 (`feat/download-engine-refactor`)

- 기준: `main` `2399c76`(PR #41 병합본, `v1.0.134`) → 브랜치 `feat/download-engine-refactor`
- 범위: **`core/download/` · `core/source/` · `core/error/RetryPolicy` · `core/ChapterDownloadStore` · `download/`(DownloadCenter·DownloadSnapshot·AndroidImageDecodeVerifier) · 단위 테스트 · AI 문서.**
  `applicationId`·고정 서명 지문·`AndroidManifest.xml`·권한·`arm64-v8a` 단독 빌드·기존 UI 화면·기존 파서(`core/parser/` 3사 파서·`GenericComicSiteSource`/`ManatokiComicSiteSource` 동작)·`UiStrings`·의존성 무수정.

## Goal

- 사용자가 첨부한 48항목 설계 프롬프트(다운로드 엔진 아키텍처·오류 분류·소스 계층·URL 탐색·응답 검증·재시도·동시성·파일 규칙·중복·임시 파일·기록·WebView 세션·백그라운드·진행률)에 맞춰 기존 다운로드 엔진을 **기존 UI·기존 파서를 깨뜨리지 않으면서** 확장·리팩터링한다.
- 기존 `DigDownloadQueue`·`ChapterDownloadStore`·`ChapterBatchDownloader`·`DownloadService`·1,112건 테스트가 그대로 통과해야 한다.
- 20가지 핵심 테스트 시나리오를 단위 테스트로 빠짐없이 작성하고 `lintDebug` 0 errors와 PR CI `Build APK`까지 확인한다.

## 구현 결과

- **표준 모델**: `DownloadErrorType` 13종(픽셋 prompt 표기:`NETWORK_ERROR`·`TIMEOUT`·`HTTP_403`·`HTTP_404`·`HTTP_429`·`HTTP_5XX`·`INVALID_IMAGE`·`HTML_RESPONSE`·`LOGIN_REQUIRED`·`NEEDS_BROWSER`·`PARSE_ERROR`·`STORAGE_ERROR`·`UNKNOWN`)· `DownloadError`(사용자 문장·탐지용 상세 마스킹)· `DownloadStatus` 8종(`QUEUED`·`DOWNLOADING`·`PAUSED`·`COMPLETED`·`FAILED`·`CANCELLED`·`NEEDS_BROWSER`·`SKIPPED`).
- **소스 계층**: `ComicSiteSource`에 `normalizeUrl`·`getWorkId`·`requiresBrowser`·`allowedCookieDomains`·`getEpisodes`·`getPages(episode, session)` 기본 구현 추가, `EpisodeSelection`(ALL/CURRENT/SINGLE/MULTIPLE/RANGE), `SourceRegistry`(전용 → 기존 파서 어댑터 → Generic → 미지원 오류), `LegacySiteParserSource`(기존 3사 파서 재사용), `ComicUrls` URL 정규화·workId/episodeId.
- **URL 탐색**: `ImageUrlDiscoverer`(지연 로딩 속성 우선순위·placeholder 제외·`display:none` 옵션·랜덤 `data-*` 키·`SrcsetParser` 3전략). `GenericComicSiteSource`가 위임하도록 리팩터링(기존 테스트 보존).
- **응답 검증**: `ResponseValidator`(상태·Content-Type·Content-Length·설정 가능한 최소 본문 크기·매직바이트·HTML/Cloudflare/캡차/로그인 판정).
- **재시도·제한**: `RetryPolicy.forDownloadEngine()`(4회·1/2/4/8초·지터, 기존 정책 불변) · `ConcurrencyLimiter`(전역 8·호스트 4) · `HostRateLimiter`(호스트 간격·429 적응형·회복).
- **파일·중복·기록**: `FileNameResolver`(`{title}/{episode}/{page}`), `DuplicateResolver`(source+workId+episodeId+pageIndex+urlHash+파일 존재/크기/디코딩), `TempFileManager`(`.download`→원자적 이동·고아 정리), `DownloadRepository`(`records_v1.json`).
- **엔진·스케줄러**: `DownloadEngine`이 새 제한기·검증기·임시 파일·쿠키 허용 도메인을 사용, `DownloadScheduler`(`DownloadJobSpec`→회차/페이지 Task·진행률·취소·일시정지/이어받기·실패 항목만 재시도·저장 공간 사전 검사), `OkHttpSourceSession`, `AndroidImageDecodeVerifier`. `DownloadCenter` 연결·`DownloadSnapshot.Kind.DOWNLOAD_ENGINE`·알림/취소에 포함.
- **테스트 101건 신규**: 20개 시나리오 전부(URL 정규화·Source 선택·회차 선택·중복·파일명·placeholder·srcset·지연 속성·랜덤 data-*·HTML 거부·매직바이트·RetryPolicy·429·HostLimiter·GlobalLimiter·취소·임시 파일 복구·저장 공간 부족·NeedsBrowser·기존 파일 skip).

## Acceptance Criteria

- [x] `:app:testDebugUnitTest` **1,213건 통과**(기존 1,112 + 신규 101, 실패 0)
- [x] `:app:lintDebug` **0 errors, 31 warnings**(신규 경고 0)
- [x] `arm64-v8a` 단독 빌드·권한·고정 서명·기존 UI/파서 무손상
- [x] PR #42 생성·CI `Build APK` **success**(run `51472952504`, 2026-12-24 00:31 UTC — 단위 테스트·release R8·고정 서명 지문 `203f025e…02fc9`·`zipalign -c -P 16`·arm64-v8a `.so` 16KB 정렬 검증 통과, APK 33,398,942B/`v1.0.135`)
- [ ] 실사이트·실기기 회귀는 미검증(실서버 접근 없이 로컬 HTTP 서버로만 검증)

---

## Task (2026-12-21) — P2-3 빌드·품질: R8·리소스 축소·16KB 페이지 정렬·최종 APK (`feat/p2-3-r8-16kb`)

- 기준: `main` `b15fc46`(PR #35 P2-4 병합본) → 브랜치 `feat/p2-3-r8-16kb`
- 범위: **release 빌드 품질 설정(`app/build.gradle.kts`) · `app/proguard-rules.pro` · `.github/workflows/build-apk.yml`(GitHub App에 `workflows` 권한이 없어 웹 편집기로 별도 커밋) · `ui/viewer/ZoomBox.kt` lint 수정 · 단위 테스트(기존 1008) · AI 문서.**
  `core/`·`applicationId`·고정 서명 지문(`EXPECTED_SIGNING_SHA256`)·`AndroidManifest.xml`·권한·의존성·`ui/i18n/Strings.kt`·`res/values/strings.xml`·`pr12.diff` 무수정.

## Goal

- release 빌드에 R8 난독화·축소(`isMinifyEnabled = true`)와 리소스 축소(`isShrinkResources = true`)를 켜고, 코드 감사에 맞는 `proguard-rules.pro` keep 규칙을 둔다.
- `arm64-v8a`를 포함한 기존 ABI를 유지하고 `.so`를 무압축(STORED)·16KB 페이지 정렬(`useLegacyPackaging = false` → `zipalign -c -P 16` 통과, ELF PT_LOAD 0x4000)로 패키징한다.
- `Build APK` CI가 release R8 APK를 빌드·고정 서명·지문 검증·16KB 정렬 검증까지 수행하고 APK와 R8 mapping을 아티팩트로 남기게 한다.
- P2 전체 완료 후 최종 고정 서명 APK를 1회 확보해 전달한다.

## Requirements (구현 결과)

- `app/build.gradle.kts`: release `isMinifyEnabled = true`·`isShrinkResources = true`·`proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")`, `packaging.jniLibs.useLegacyPackaging = false`. 기존 ABI(`arm64-v8a`·`armeabi-v7a`·`x86`·`x86_64`) 유지(`abiFilters` 변경 없음).
- `app/proguard-rules.pro`(감사 요약 포함):
  - `@JavascriptInterface` 메서드 유지(`-keepattributes JavascriptInterface` + `-keepclassmembers`). 현재 유일한 브리지는 `core/parser/EphemeralWebViewDomCollector.onResult`(main 미연결 참고 구현 — R8이 미사용으로 제거하지만 연결 시 규칙 적용).
  - 앱 enum 이름 유지: `-keepclassmembers enum com.kkabi.comicviewer.** { <fields>; values(); valueOf(String); }` + `-keepnames enum com.kkabi.comicviewer.**` — `ThemeMode`·`AppLanguage`·`ReaderMode`·`HalfOrder`·`ViewerErrorCategory`·`ViewerErrorScope`·`DigItemState`·`CountSource`·`LibraryReadFilter`·`LibrarySort`·`ScreenOrientationSetting` 등 저장 문자열에서 `valueOf(name)`·`name` 복원.
  - JNI native 유지: `androidx.graphics.path.**`, `androidx.datastore.core.**`, `com.kkabi.comicviewer.**`의 `native <methods>`.
  - 진입점 고정: `MainActivity`, `DownloadService`(매니페스트 컴포넌트). `-keepattributes SourceFile,LineNumberTable` + `-renamesourcefileattribute SourceFile`로 mapping 추적성 확보.
  - **직렬화 모델 keep 불필요 확인**: Gson·Jackson·kotlinx.serialization 없음 — `NovelJson`·`BackupJson`·`DigQueueJson`·`LibraryFilterState`·`org.json` 수동 파서뿐이라 필드 이름 리플렉션 모델 없음. `main`에 `Class.forName`·`getDeclared*`·`setAccessible` 없음(`ApiSettingsBindingTest`만 테스트). Jsoup 1.17.2·Coil 2.7.0은 리플렉션/ServiceLoader 없음, OkHttp 4.12.0·kotlinx-coroutines 1.8.1은 JAR `META-INF/proguard/*.pro` consumer 규칙 자동 적용.
- `ui/viewer/ZoomBox.kt`: 미사용 `BoxWithConstraints` scope lint 오류(`UnusedBoxWithConstraintsScope`)를 `Box`로 교체(동작 동일, 불필요한 subcomposition 제거).
- `.github/workflows/build-apk.yml`: `Unit test core`(`testDebugUnitTest`) → `Build release APK (R8 + shrinkResources)`(`assembleRelease`) → `Verify APK exists` → `Verify APK signing certificate`(고정 키 지문 `203f025e…02fc9`, 불일치 시 exit 1) → `Verify 16KB page alignment`(`zipalign -c -P 16 -v 4` + Python으로 arm64-v8a `.so` 무압축·데이터 오프셋 16KB 배수·ELF PT_LOAD ≥ `0x4000` 검증) → `Upload APK`(`comic-viewer-release-apk`) → `Upload R8 mapping`(`comic-viewer-release-mapping`: mapping/seeds/usage). 서명 시크릿이 없으면 unsigned release로 빌드하고 서명 검증을 경고로 건너뛴다.
- 문서: `AI/CURRENT_TASK.md`·`AI/CHANGELOG.md`·`AI/MAP.md`.

## Files

- 수정: `app/build.gradle.kts`, `app/proguard-rules.pro`, `.github/workflows/build-apk.yml`, `app/src/main/java/com/kkabi/comicviewer/ui/viewer/ZoomBox.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경: `core/`, `ui/i18n/Strings.kt`(`UiStrings`), `AndroidManifest.xml`, `res/values/strings.xml`, `applicationId`, 고정 서명/`EXPECTED_SIGNING_SHA256`, `build.gradle.kts` 의존성, `pr12.diff`

## Do Not

- `applicationId`·고정 서명 키·지문 변경 금지, 새 권한·새 라이브러리 금지
- enum 이름·JS 브리지·native 메서드 등 런타임 이름 의존 keep 제거 금지
- `UiStrings` 항목 추가 금지

## Acceptance Criteria

- [x] release `isMinifyEnabled = true`·`isShrinkResources = true`·`proguard-rules.pro` keep 규칙
- [x] `useLegacyPackaging = false`·arm64-v8a 포함 ABI 유지·APK 내 `.so` 무압축(STORED)·16KB 정렬
- [x] CI release R8 빌드·고정 서명 지문 검증·16KB 정렬 검증·APK/mapping 아티팩트
- [x] `testDebugUnitTest` **1008건 통과(0 실패/0 오류/0 스킵, 90 스위트)** · `assembleRelease` 성공(R8 경고·누락 클래스 0) · `lintDebug` **0 errors, 30 warnings**
- [x] PR CI 통과·`main` 병합·main CI(새 워크플로) 성공·최종 APK 다운로드 및 고정 서명 지문·`zipalign -c -P 16` 재확인

## Test Result

- 로컬 `--offline testDebugUnitTest`: **90 suites, 1008 tests, 0 failures, 0 errors, 0 skipped**
- 로컬 `--offline assembleRelease`: **BUILD SUCCESSFUL** — `app-release-unsigned.apk` **2,261,645 bytes**(R8 전 같은 빌드 8,396,153 bytes 대비 약 73% 감소), `mapping.txt` 45,662,349 bytes, R8 경고·missing class 0
- 로컬 `lintDebug`: **0 errors, 30 warnings**(기존 경고: GradleDependency 6·SetJavaScriptEnabled 4·SetTextI18n 등)
- `zipalign -c -P 16 -v 4 app-release-unsigned.apk`: **exit 0** (`Verification succesful`)
- APK 내 `.so` 8개 모두 `STORED`, 데이터 오프셋 16KB 배수. arm64-v8a: `libandroidx.graphics.path.so` 10,096B @0x1cc000, `libdatastore_shared_counter.so` 7,112B @0x1d0000 — 둘 다 ELF PT_LOAD `0x4000`(16KB). APK 구성: `classes.dex` 1개·`res/` 34개
- R8 mapping 확인: 앱 enum 클래스 이름 유지(예: `com.kkabi.comicviewer.core.library.LibrarySort` 그대로), `MainActivity`·`DownloadService` 유지, `EphemeralWebViewDomCollector`는 미사용 참고 구현이라 제거(브리지 keep 규칙은 유지). `proguard-rules.pro`가 `configuration.txt`에 적용된 것 확인.

## RAM 누수 점검 (P2-3)

| 점검 | 결과 |
| --- | --- |
| 코드 로직 변경 | R8/리소스 축소 설정과 keep 규칙만. Activity/WebView/Bitmap/CoroutineScope 보관 변경 0건. `core/`·`ui/` 기능 코드는 `ZoomBox`의 미사용 `BoxWithConstraints` → `Box` 교체 1건뿐(불필요한 subcomposition 제거, 상태·제스처 로직 동일). |
| APK 수준 | `classes.dex` 1개, 리소스 34개로 축소. native `.so` 8개(STORED, arm64 16KB 정렬). 새 권한·새 의존성 0. |
| 결론 | **새 누수 요인 0건** |

## Final Result

- **PR**: [#36](https://github.com/narcionv-dev/comic-viewer-android/pull/36) — `feat/p2-3-r8-16kb` → `main` · **병합 커밋** `63c849481e3268c51924e900b7312cd374d34f67`
- **브랜치**: `feat/p2-3-r8-16kb` (기준 `main` `b15fc46`) · **커밋**: 구현 `479e41f` + 문서 `437fcfb` + 워크플로 `0581528`(GitHub App `workflows` 권한 밖이라 웹 편집기로 `main`에 커밋)
- **변경 파일**: `app/build.gradle.kts`, `app/proguard-rules.pro`, `.github/workflows/build-apk.yml`, `app/src/main/java/com/kkabi/comicviewer/ui/viewer/ZoomBox.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **PR CI**: `Build APK` run `50711388049`(head `437fcfb`, 이전 debug 워크플로) 성공
- **main CI(워크플로 커밋 `0581528`)**: `Build APK` run `50711824360` (#122) **success**
  - `Unit test core`·`Build release APK (R8 + shrinkResources)`·`Verify APK exists`·`Verify APK signing certificate`·`Verify 16KB page alignment`·`Upload APK`·`Upload R8 mapping` 전 단계 성공
  - 서명: `서명자: CN=kkabi, O=kkabi, C=KR / SHA-256: 203f025e988d96701d379bafb4e70d65a903b6e12006d8ce5407fe4015c02fc9` · `✅ 고정 키 지문 일치`
  - 16KB: `zipalign -c -P 16 -v 4` 통과 · `OK lib/arm64-v8a/libandroidx.graphics.path.so: STORED, data offset 1884160 (mod 16KB = 0), PT_LOAD align ['0x4000', '0x4000', '0x4000']` · `OK lib/arm64-v8a/libdatastore_shared_counter.so: STORED, data offset 1900544 (mod 16KB = 0), PT_LOAD align ['0x4000', '0x4000', '0x4000']`
  - 아티팩트: `comic-viewer-release-apk`(id 17401046879, zip 2,017,553 bytes) · `comic-viewer-release-mapping`(id 17400817946, zip 3,697,902 bytes)
- **최종 APK**: `/workspace/downloads/까비뷰어_v1.0.122_final.apk` — `app-release.apk`(2,280,729 bytes, versionCode 122 / versionName 1.0.122, SHA-256 `3f42d84bb12b45e58781f6a137ea4c683c91e8cd64a3ba9f1ffb9ff0c6a4b7f2`)
  - `apksigner verify --print-certs --verbose`: Verifies(v2 true), DN `CN=kkabi, O=kkabi, C=KR`, SHA-256 `203f025e988d96701d379bafb4e70d65a903b6e12006d8ce5407fe4015c02fc9` 일치
  - `zipalign -c -P 16 -v 4`: exit 0(`Verification succesful`)
  - `aapt2 dump badging`: package `com.kkabi.comicviewer`, versionCode 122 / versionName 1.0.122, targetSdk 35, native-code `arm64-v8a`·`armeabi-v7a`·`x86`·`x86_64`
- **무수정 확인**: `core/`·`ui/i18n/Strings.kt`(`UiStrings`)·`AndroidManifest.xml`·`res/values/strings.xml`·의존성·`applicationId`·`EXPECTED_SIGNING_SHA256`·`pr12.diff`
- **남은 것**: 실기기에서 release R8 빌드의 핵심 흐름(목록→회차→뷰어→다운로드→오프라인→내보내기) 확인(에뮬레이터 없음). P2 전체 완료로 최종 APK 1회 전달.
- **참고**: 워크플로 커밋 `0581528`으로 main CI가 release R8 빌드·서명 지문·16KB 검증을 수행해 통과했고, 이 산출물을 최종 APK로 저장했다. 문서 Final Result 커밋은 이 기록을 남기는 마지막 커밋이다.

---

## Task (2026-12-21) — P2-4 리더 이미지 프리로드 + P2-2 필터 초기화 경합 보완 (`feat/p2-4-reader-preload`)

- 기준: `main` `84797f4`(PR #34 `P2-2 ui/` 병합본) → 브랜치 `feat/p2-4-reader-preload` (**자동 병합 금지**)
- 범위: **`ui/viewer/ReaderPreloadPlan.kt`·`ReaderImagePreloader.kt` 신규 + 기존 리더 연결(`PagedReader`·`WebtoonReader`·`ReaderScreen`·`ComicImages`·`ChapterImage`) + `HomeScreen` P2-2 경합 보완(`LibraryUiModel`) + 단위 테스트 + AI 문서.**
  `core/`(`core/dig/*` 포함)·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정. 새 권한·새 라이브러리 없음. **Coil 2.x(`io.coil-kt:coil-compose:2.7.0`) API만 사용**(Coil 3 미사용).

## Goal

- 리더에서 현재 화면·인접 장을 메모리+디스크에, 그 너머 뒤쪽 장은 **디스크 캐시에만** 미리 받아 페이지 넘김을 빠르게 하되 메모리(OOM)는 늘리지 않는다.
- 프리로드 계획을 순수 Kotlin 모델로 분리해 우선순위(첫 진입 첫 3장 → 현재 장 → 앞 1·뒤 3 → 원거리 +4..+8)·경계 클램프·범위 밖 취소 키 계산을 단위 테스트로 고정한다.
- 리더 전용 요청은 최대 2건 동시, 페이지가 바뀌면 **범위를 벗어난 오래된 요청만** `dispose()`하고 범위 안 요청은 유지하며, `ON_STOP`·화면 이탈 시 전부 취소한다.
- `NextChapterPreloader`(다음 화 첫 20장, core)와 역할을 분리한다(이번 것은 **현재 읽는 화** 전용). `DigDownloadQueue` 영속 다운로드 큐는 건드리지 않는다.
- P2-2 검수 메모의 좁은 경합(다른 필터가 켜진 상태에서 검색어 입력 직후 220ms 안에 「필터 초기화」를 누르면 `queryInput` 디바운스가 뒤늦게 `setLibraryQuery`를 부르는 문제)을 `HomeScreen`·`LibraryUiModel`에서 보완한다.

## Requirements (구현 결과)

- `ui/viewer/ReaderPreloadPlan.kt`(신규, 순수 Kotlin — Android/Compose import 0):
  - `ReaderPreloadTier`(IMMEDIATE·ADJACENT·DISK_ONLY) · `ReaderPreloadEntry(index, tier)` · `ReaderPreloadPlan(currentIndex, totalCount, immediate, adjacent, diskOnly)`(`allIndices`·`entries()`·`tierOf`·`keyOf`·`keys`·`EMPTY`)
  - `ReaderPreloadPlanner` — `FIRST_ENTRY_COUNT=3`·`ADJACENT_PREV=1`·`ADJACENT_NEXT=3`·`DISK_ONLY_START_AHEAD=4`·`DISK_ONLY_COUNT=5`·`MAX_CONCURRENT_REQUESTS=2`
  - `plan(currentIndex, totalCount, chapterUrl, firstEntry = currentIndex == 0)`: 현재 화면 최우선(첫 진입이면 첫 3장 `0..2` + 현재 장, 아니면 현재 장만) / 인접 메모리+디스크(`current-1`, `current+1..current+3`, 범위 클램프·현재 장 제외·최우선과 중복 제거) / 원거리 디스크 전용(`current+4..current+8`, 상한 5장, 앞 단계와 중복 제거)
  - `immediateIndices`·`adjacentIndices`·`diskOnlyIndices`·`staleKeys(previousKeys, keepKeys | nextPlan, chapterUrl)`(범위 밖 오래된 요청 키만 계산)
- `ui/viewer/ReaderImagePreloader.kt`(신규) — Coil **2.7.0** 기반:
  - `ComicImages.imageLoader(context)`(신규 공개 함수: 설치된 Coil 로더 또는 `Coil.imageLoader(applicationContext)`)로 화면(`ChapterImage`)과 같은 로더 사용. `ImageRequest.Builder(context)`에 `Referer`·`User-Agent(ComicExtractor.UA)`·`size(1080)`·`memoryCachePolicy`·`diskCachePolicy`·`memoryCacheKey`·`listener(onSuccess = SuccessResult, onError = ErrorResult)` 설정 후 `ImageLoader.enqueue(request): Disposable`을 `ReaderPreloadHandle`로 감쌈
  - `ReaderImagePreloader`: 우선순위 순 대기열·최대 `MAX_CONCURRENT_REQUESTS=2` 동시 요청. `preload(...)`는 같은 계획 시 무동작, 새 계획에서 **새 범위 밖 active만 `dispose()`**(범위 안 active·완료·실패 유지), 대기열 재구성, 즉시·인접은 `memoryCachePolicy(ENABLED)`+`memoryCacheKey=readerImageMemoryCacheKey(url, refreshNonce, 0)`, 원거리는 `memoryCachePolicy(DISABLED)`+`diskCachePolicy(ENABLED)`+메모리 키 null(OOM 방지)
  - 실패 가드: `ErrorResult`/예외는 조용히 `Failure`로 기록하고 같은 계획(`failedKeys`)에서 재시도하지 않음. `file:`·`data:`·빈 주소는 건너뜀. 늦은 콜백은 토큰으로 무시. `cancelAll()`/`dispose()`는 active `Disposable.dispose()` + 대기열·기록 초기화(다시 시작 가능)
  - `DigDownloadQueue`·`core/dig` 참조 0(컴파일 검사) · `GlobalScope`/WebView/Activity 참조 0 · `applicationContext`만 사용
- `ui/viewer/ComicImages.kt` — `fun imageLoader(context: Context): ImageLoader = installed ?: Coil.imageLoader(context.applicationContext)` 추가(기존 `install`·80MB 디스크 캐시·재시도 인터셉터 유지).
- `ui/viewer/ChapterImage.kt` — `readerImageMemoryCacheKey(url, refreshNonce, retryNonce)` 공유 함수(기존 `"$url#$refreshNonce-$retryNonce"` 문자열 그대로)로 화면과 프리로더가 같은 메모리 캐시 키 사용.
- `ui/viewer/PagedReader.kt`·`WebtoonReader.kt` — `preloader: ReaderImagePreloader? = null`·`preloadActive: Boolean = true` 파라미터(기본값으로 기존 호출 불변). `LaunchedEffect`+`snapshotFlow(pagerState.currentPage | listState.firstVisibleItemIndex).distinctUntilChanged()`로 현재 장이 바뀔 때마다 `preload(...)` 호출(범위 밖 요청만 취소). 비활성(ON_STOP·복원 전)이면 `cancelAll()`.
- `ui/viewer/ReaderScreen.kt` — `LocalContext.current.applicationContext`로 `remember { ReaderImagePreloader(appContext) }` 생성, 두 리더에 `preloader = readerPreloader`, `preloadActive = appForeground && restored` 전달. `ON_STOP`에서 `readerPreloader.cancelAll()` → `vm.clearTempCache()` 순서로 정리(진행 요청이 쓰는 중에 캐시를 지우지 않음), `ON_START`에서 `appForeground=true`로 재개, `DisposableEffect(readerPreloader)` `onDispose { dispose() }`.
- `ui/home/LibraryUiModel.kt` — `shouldApplyDebouncedQuery(input, appliedAtStart, appliedNow)`(디바운스 중 적용 검색어가 바뀌면 늦은 값 덮어쓰기 금지)·`syncedQueryInput(input, appliedQuery, appliedQueryChanged, resetToDefault)`(초기화·복원 때만 입력칸 동기화, 필터 칩 변경은 입력 유지)
- `ui/home/HomeScreen.kt` — 「필터 초기화」를 감싼 `resetFilters`가 `queryInput = ""`와 `onResetFilter()`를 같은 순간에 처리(대기 중 디바운스 즉시 취소). `LaunchedEffect(queryInput)`은 `rememberUpdatedState(filter.query)`와 `shouldApplyDebouncedQuery`로 늦은 `setLibraryQuery`를 막고, `LaunchedEffect(filter.query, filterActiveNow)`가 활성 필터가 기본 상태로 풀리는 순간(`true→false`)과 외부 검색어 변경을 `syncedQueryInput`으로 입력칸에 반영.
- 테스트: `app/src/test/java/com/kkabi/comicviewer/ui/viewer/ReaderPreloadTest.kt`(신규 22건) — 첫 3장 우선·앞 1/뒤 3 메모리 범위·원거리 +4..+8 디스크 전용·경계 클램프·전 조합 중복/범위 불변식·stale 키 계산·동시 상한 2/우선순위·메모리/디스크 정책·referer 폴백·페이지 이동 시 범위 밖만 취소·중복 요청 방지·실패 가드(재시도 없음)·실행기 예외 방어·오프라인 `file:`/`data:`/빈 주소 건너뛰기·`cancelAll`/재시작/늦은 콜백 무시·컴파일 계약(순수 Kotlin, Coil 2.7.0, `DigDownloadQueue` 무접촉, 리더 연결). `LibraryUiModelTest.kt`에 P2-2 경합 보완 3건 추가(총 32건).

## Files

- 신규: `ui/viewer/ReaderPreloadPlan.kt`, `ui/viewer/ReaderImagePreloader.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/ui/viewer/ReaderPreloadTest.kt`
- 수정: `ui/viewer/ComicImages.kt`, `ui/viewer/ChapterImage.kt`, `ui/viewer/PagedReader.kt`, `ui/viewer/WebtoonReader.kt`, `ui/viewer/ReaderScreen.kt`, `ui/home/LibraryUiModel.kt`, `ui/home/HomeScreen.kt`, 테스트 `ui/home/LibraryUiModelTest.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `core/`(`core/dig/*` 포함), `ui/i18n/Strings.kt`(`UiStrings`), `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `core/`(`core/dig/*` 포함)·`UiStrings`·`app/build.gradle.kts`·워크플로·매니페스트·`res/values/strings.xml`·`pr12.diff` 수정 금지
- 새 권한·새 라이브러리 도입 금지, Coil 3 API 사용 금지(2.7.0만)
- `DigDownloadQueue` 영속 다운로드 큐에 상태·요청 영향 금지
- Activity/Context를 ViewModel·정적 필드·프리로더에 보관 금지(applicationContext만), 전역 CoroutineScope·백그라운드 루프 금지
- 기존 리더 모드·이어보기·자동 넘김·자동 스크롤·터치 영역·야간 색온도·방향 고정·저장 큐·오류 안내·보관함 검색/필터 동작 변경 금지
- 자동 병합 금지(PR 단계 APK 없음)

## Acceptance Criteria

- [x] 순수 Kotlin `ReaderPreloadPlan`/`ReaderPreloadPlanner` — 첫 3장 우선, 앞 1·뒤 3 메모리 범위, 원거리 +4..+8 디스크 전용, 경계 클램프, 중복 제거, 범위 밖 취소 키 계산
- [x] Coil 2.7.0 `ReaderImagePreloader` — `ComicImages.imageLoader(context)`·`ImageRequest.Builder(context)`·`ImageLoader.enqueue`·`Disposable.dispose()`·`SuccessResult`/`ErrorResult` 검사, 동시 상한 2, 실패 재시도 폭주 가드, 오프라인 `file:` 건너뛰기
- [x] `PagedReader`·`WebtoonReader`에서 현재 장 변경 시 범위 밖 요청만 취소, `ReaderScreen`에서 `ON_STOP`·dispose 시 전부 취소
- [x] `NextChapterPreloader`와 역할 분리(다음 화 vs 현재 화), `DigDownloadQueue` 무접촉
- [x] P2-2 경합 보완 — 「필터 초기화」 시 `queryInput` 동기화 + 늦은 디바운스 `setLibraryQuery` 차단, 단위 테스트 3건
- [x] `testDebugUnitTest` **1008건 통과(실패 0, 오류 0, 0 스킵, 90 스위트)** — 기존 983 + 신규 25 · `assembleDebug` 성공
- [x] PR CI 통과·검수·`main` 병합(까비) — `Build APK` run `50706274821` 성공 · main CI run `50707559660` 고정 서명 일치 · 실기기 확인(에뮬레이터 없음)

## Test Result

- 로컬: `/workspace/toolchain/g.sh --offline testDebugUnitTest assembleDebug --max-workers=1` → **1008 tests, 0 failed, 0 errors, 0 skipped (90 suites)** — 기존 983 + 신규 `ReaderPreloadTest` 22 + `LibraryUiModelTest` 3
- `assembleDebug` 성공 — `app/build/outputs/apk/debug/app-debug.apk` 13,305,257 bytes
- PR CI: `Build APK` run `50706274821` (head `1d06e71`) **success** — `assembleDebug`·서명 확인 포함

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `ReaderImagePreloader`·`CoilReaderPreloadDispatcher`는 `context.applicationContext`만 보관한다(컴파일 검사: `Landroid/app/Activity;` 0건, `getApplicationContext` 확인). `ReaderScreen`은 `LocalContext.current.applicationContext`로 `remember`하고 컴포지션과 함께 버린다. `ComicImages.installed`는 기존 앱 전역 Coil 로더(applicationContext로 생성) 그대로이며 새 정적 필드 없음. `ReaderPreloadPlan`·`ReaderPreloadPlanner`는 Context 자체를 참조하지 않는다(컴파일 검사 Android/Compose 0건). |
| `Disposable`·코루틴 취소 | 새 전역 스코프·스레드 없음(`GlobalScope` 0건 — 컴파일 검사). `ImageLoader.enqueue`가 돌려주는 `Disposable`을 요청 키별로 보관해 새 계획에서 **범위 밖 키만 `dispose()`**, `cancelAll()`/`dispose()`에서 전부 `dispose()` 후 대기열·기록 초기화. 늦은 콜백은 토큰 검사로 무시. `PagedReader`·`WebtoonReader`는 `LaunchedEffect`+`snapshotFlow(distinctUntilChanged)` 안에서만 돌고 컴포지션 이탈 시 함께 취소된다. `ReaderScreen`은 `ON_STOP`에서 `cancelAll()` → `vm.clearTempCache()`, `DisposableEffect(readerPreloader)`에서 `dispose()`. |
| 메모리 상한(OOM 방지) | 동시 프리로드 요청 최대 2건(`MAX_CONCURRENT_REQUESTS=2`, 대기열 FIFO). 원거리(+4..+8) 장은 `memoryCachePolicy(CachePolicy.DISABLED)`·`diskCachePolicy(ENABLED)`·`memoryCacheKey=null`로 **메모리에 비트맵을 남기지 않음**. 메모리 캐시는 즉시(최대 3장)+인접(앞 1·뒤 3)만이며 Coil 메모리 캐시 LRU 한도(기존) 안에서 관리된다. 디스크 캐시는 기존 `ComicImages` 80MB 상한 그대로. |
| 실패·예외 가드 | `ErrorResult`/`enqueue` 예외는 `Failure`로 조용히 기록하고 같은 계획에서 재시도하지 않음(`failedKeys`, 최대 1회). `NextChapterPreloader`(core)와 별개 요청이라 서로 취소하지 않음. `file:`·`data:`·빈 주소는 건너뛰어 오프라인 저장본을 다시 받지 않음. 앱 크래시를 낼 수 있는 예외 경로는 try/catch로 막힘(테스트 고정). |
| WebView / Bitmap | 새 WebView 없음(`WebView` 0건 — 컴파일 검사). 직접 Bitmap을 만들지 않고 Coil에 위임(프리로드 크기 1080px, 기존 `NextChapterPreloader`와 동일). |
| 정적 상태 | `ReaderPreloadPlanner`는 상태 없는 object, `ReaderPreloadPlan`/`ReaderPreloadEntry`/`ReaderPreloadRequest`는 불변 data class, enum은 상수뿐이다. `ReaderImagePreloader`는 `ReaderScreen`마다 하나씩 만드는 인스턴스이며 정적 보관 없음. 가변 정적 상태·리스너 없음. |
| 영속 큐 무영향 | `ReaderImagePreloader` 계열 컴파일 클래스에 `DigDownloadQueue`·`core/dig` 참조 0건(컴파일 검사). `core/` 전체 무수정. |
| 결론 | **새 누수 요인 0건** |

## Final Result

- **PR**: [#35](https://github.com/narcionv-dev/comic-viewer-android/pull/35) — `feat/p2-4-reader-preload` → `main` · **병합 커밋** `530f51416b698539a33cd87e3ac5042f5fa9d8fe`
- **브랜치**: `feat/p2-4-reader-preload` (기준 `main` `84797f4`) · **커밋**: 구현 `9109c8e` + 문서 `44287b1`·`1d06e71` + 이 Final Result 문서 커밋
- **변경 파일**: 신규 `ui/viewer/{ReaderPreloadPlan,ReaderImagePreloader}.kt`, 테스트 `ui/viewer/ReaderPreloadTest.kt`; 수정 `ui/viewer/{ComicImages,ChapterImage,PagedReader,WebtoonReader,ReaderScreen}.kt`, `ui/home/{LibraryUiModel,HomeScreen}.kt`, 테스트 `ui/home/LibraryUiModelTest.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **PR CI**: `Build APK` run `50706274821`(head `1d06e71`) 성공(`assembleDebug`)
- **main CI**: `Build APK` run `50707559660` 성공 — `main` `530f514`, `✅ 고정 키 지문 일치: 203f025e988d96701d379bafb4e70d65a903b6e12006d8ce5407fe4015c02fc9`
- **로컬 검증(검수, PR head `1d06e71`)**: `testDebugUnitTest` **1008/1008 통과(실패 0, 오류 0, 0 스킵, 90 스위트, 신규 25건)** · `assembleDebug` 성공(12,800,383 bytes debug APK)
- **무수정 확인**: `core/`(`core/dig/*` 포함), `ui/i18n/Strings.kt`, `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff` 무변경 · 새 권한·라이브러리 없음 · Coil 2.7.0 API만 사용
- **RAM 누수 요인 0건** — applicationContext만 보관, 최대 2 동시 요청, 원거리 메모리 캐시 DISABLED, 범위 밖·ON_STOP·dispose에서 `Disposable.dispose()`/대기열 정리, 실패 가드(검수 확인: `active`·`pending`·`completedKeys`·`failedKeys` 모두 계획 크기 이내로 제한·`cancelAll` 시 초기화, `ActiveEntry`는 토큰으로 늦은 콜백 차단, Activity/View/WebView 참조 0)
- **남은 것**: 실기기에서 페이지 넘김 체감·메모리 사용량·백그라운드 복귀 확인(에뮬레이터 없음) · P2-3 예정(사용자 전달 APK는 P2-3 완료 후 1회)
- **참고**: `NextChapterPreloader`(core, 다음 화 첫 20장)는 무수정 유지하고 리더 프리로더(현재 화)와 역할을 분리했다. P2-2 경합 보완은 `HomeScreen`·`LibraryUiModel`만 수정했다. · 검수 메모(병합 비차단): 메모리 캐시 키는 `MemoryCacheService.newCacheKey`가 `memoryCacheKey`를 그대로 쓰므로 화면과 일치하나 프리로드 `size(1080)`(1080×1080 FIT)과 화면의 레이아웃 기반 요청 크기가 다르면 Coil `isSizeValid`가 재디코드(디스크 캐시 이점은 유지, 기존 `NextChapterPreloader`와 동일한 한계) · 디스크 전용으로 이미 받은 키가 새 계획에서 즉시·인접이 돼도 `completedKeys`/`active`에 남아 메모리 재요청은 하지 않고 화면이 디스크에서 그린다 · `failedKeys`는 같은 화의 `refreshNonce` 변경 후에도 유지된다(화면 자체 재시도는 별도)

---

## Task (2026-12-21) — P2-2 ui: 보관함 검색·필터·정렬 UI (`feat/p2-2-library-ui`)

- 기준: `main` `2c69cbd`(PR #33 `P2-1` + PR #32 `P2-2 core/` 병합본) → 브랜치 `feat/p2-2-library-ui` (**자동 병합 금지**)
- 범위: **`ui/home/LibraryUiModel.kt`·`LibraryFilterSettings.kt`·`LibraryFilterBar.kt`·`ui/i18n/LibraryUiStrings.kt` 신규 + 보관함 연결(`HomeScreen`·`ReaderViewModel`) + 단위 테스트 + AI 문서.**
  `core/`(`core/library/`·`core/parser/`·`core/dig/`·`core/error/`·`core/backup/`)·`ui/i18n/Strings.kt`(`UiStrings`, JVM 255 인자 한도)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정. 새 권한·새 라이브러리 없음.
- 협업: 까비의 `core/library/` 공개 API(`LibraryItem`·`LibraryReadFilter`·`LibrarySort`·`LibraryFilterState`·`LibraryQueryEngine`·`LibraryItemMapper`)를 그대로 위에 붙이고 `core/`는 건드리지 않는다. 필터 상태는 `SharedPreferences("kkabi_reader")`의 새 키 `library_filter_state` 하나에만 둔다(`ui_settings` 백업 허용 9키·`core/backup` 허용 목록 무접촉).

## Goal

- 보관함(서재) 탭에 **검색창(제목·작가)·읽음 상태 필터 칩·토글 칩·정렬 선택·결과 요약·빈 결과 안내(필터 초기화)**를 붙이고, `LibraryItemMapper.merge(library, favorites, downloads, recents)` + `LibraryQueryEngine.apply(items, state)` 흐름을 기존 홈 화면과 자연스럽게 연결한다.
- 순수 Kotlin UI 모델([LibraryUiModel])로 `LibraryFilterState` ↔ 화면 표시 상태(칩 목록·요약·빈 결과·카드 배지)·검색어 디바운스/즉시 반영 규칙을 분리해 단위 테스트로 고정한다.
- 필터·정렬·검색 상태를 `SharedPreferences("kkabi_reader")`의 `library_filter_state`(=`LibraryFilterState.toJson()`)로 저장·복원해 앱 재실행·화면 복귀에도 유지한다.
- 기존 기능(최근 기록·즐겨찾기·오프라인 저장됨 폴더·카드 열기/삭제·보관함 비우기·다운로드/즐겨찾기·저장 큐·오류 카드·브라우저 창)은 그대로 유지한다.

## Requirements (구현 결과)

- `ui/home/LibraryUiModel.kt`(신규, 순수 Kotlin — Android/Compose import 0):
  - `sanitizeQuery`(빈 값·공백 → "", 최대 200자), `debounceMillis(previous, new)`(입력 중 220ms, 비우기·같은 값 → 0ms 즉시), `isImmediateQuery`, `displayQuery`, `normalize`
  - 상태 변환: `withQuery`·`withReadFilter`·`withSort`·`withDownloadedOnly`·`withFavoritesOnly`·`withToggle`·`reset`·`filterActive`
  - 칩 목록: `readFilterChips`(전체·안 읽음·읽음·읽는 중·완결), `toggleChips`(다운로드 완료·즐겨찾기), `sortChips`(최근 읽은 순·제목 순) — `LibraryReadFilterChip`·`LibraryToggleChip`·`LibrarySortChip`
  - 결과: `summary(total, shown)` = "전체 N · 표시 M", `emptyResult(total, shown)`(total > 0 && shown == 0일 때만 visible, 「필터 초기화」 라벨), `query(items, state)`가 `LibraryQueryEngine.apply` 결과에 total/shown/summary/emptyResult/filterActive를 붙여 `LibraryQueryResult`로 돌려줌
  - 카드: `badgeOf`/`badgeLabel`(완독·읽는 중·안 읽음)·`cardSubtitle`·`cardBadgePill`(완독만 알약)
- `ui/i18n/LibraryUiStrings.kt`(신규): 검색창·필터 칩·토글·정렬·요약·빈 결과·배지·접근성 한국어 문구(`UiStrings` 무수정, 255 인자 한도 유지).
- `ui/home/LibraryFilterSettings.kt`(신규) — `SharedPreferences("kkabi_reader")` 키 `library_filter_state` 하나에 `LibraryFilterState.toJson()` 저장, `fromJson(raw)` 복원(깨진 값·모르는 enum은 기본값). `applicationContext` 기준, Activity 미보관, `ui_settings` 9키·백업 허용 목록 무접촉.
- `ui/home/LibraryFilterBar.kt`(신규) — `LibraryFilterBar`(검색창 + 읽음 필터 칩 줄 + 토글/정렬 칩 줄 + "전체 N · 표시 M" 요약·「필터 초기화」), `LibraryFilterChip`(`selected`·`contentDescription`·`stateDescription` semantics), `LibraryEmptyResultView`(빈 결과 안내 + 44dp 「필터 초기화」 버튼).
- `ui/ReaderViewModel.kt` — `libraryFilter` 상태(`libraryFilterStore.current()`로 init에서 복원), `updateLibraryFilter`·`setLibraryQuery`·`chooseLibraryReadFilter`·`toggleLibraryDownloadedOnly`·`toggleLibraryFavoritesOnly`·`chooseLibrarySort`·`resetLibraryFilter`(바꾸면 바로 저장).
- `ui/home/HomeScreen.kt` — 보관함 탭(`LibraryList`)이 `LibraryItemMapper.merge(vm.library, vm.favorites, downloads, vm.recent)` → `LibraryUiModel.query(merged, vm.libraryFilter)`를 그린다. 검색 입력은 `rememberSaveable` 입력값 + `LaunchedEffect` `delay(debounceMillis)`로 디바운스(비우면 즉시), 필터 초기화·복원 시 입력칸 동기화. 결과 0건이면 `LibraryEmptyResultView`, 목록 카드는 기존 `ChapterCard`·`LibraryClearRow`·비우기 확인 대화상자 그대로 사용. "필터 초기화" 시 `LibraryUiStrings.filtersReset` 스낵바.
- 테스트: `app/src/test/java/com/kkabi/comicviewer/ui/home/LibraryUiModelTest.kt`(신규 29건) — 칩 3종·상태 변환·검색어 정리/200자·디바운스/즉시·filterActive·요약·빈 결과·`merge`→`query` 엔진 등가(기본/읽음 5종/토글/검색/작가/AND/제목 정렬/0건/빈 목록)·배지·`LibraryUiStrings`·`UiStrings` 무수정·`LibraryFilterSettings` 왕복/손상/정리/키 충돌·컴파일 클래스 연결·누수 계약.

## Files

- 신규: `ui/home/LibraryUiModel.kt`, `ui/home/LibraryFilterSettings.kt`, `ui/home/LibraryFilterBar.kt`, `ui/i18n/LibraryUiStrings.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/ui/home/LibraryUiModelTest.kt`
- 수정: `ui/ReaderViewModel.kt`, `ui/home/HomeScreen.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `core/`(`core/library/`·`core/parser/`·`core/dig/`·`core/error/`·`core/backup/`), `ui/i18n/Strings.kt`, `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `core/`·`UiStrings`·`build.gradle.kts`·워크플로·매니페스트·`res/values/strings.xml`·`pr12.diff` 수정 금지
- 새 권한·새 라이브러리 도입 금지
- Activity/Context를 ViewModel·정적 필드에 보관 금지, 전역 CoroutineScope·백그라운드 루프 금지
- 기존 목록 탭(최근·즐겨찾기·저장됨)·카드 동작·보관함 비우기·오프라인 저장·즐겨찾기·저장 큐·오류 안내 흐름 변경 금지
- 자동 병합 금지(PR 단계 APK 없음)

## Acceptance Criteria

- [x] `ui/home/LibraryUiModel.kt`(순수 Kotlin, Android/Compose 참조 0) + `ui/i18n/LibraryUiStrings.kt`(`UiStrings` 무수정) 분리
- [x] 검색창(제목·작가 실시간 검색 + 지우기)·읽음 상태 필터 칩 5종·토글 칩 2종·정렬 2종·"전체 N · 표시 M" 요약
- [x] `LibraryItemMapper.merge` + `LibraryQueryEngine.apply` 연동, 결과 0건 시 빈 결과 안내 + 「필터 초기화」 버튼
- [x] `SharedPreferences("kkabi_reader")` `library_filter_state`에 `toJson()` 저장·`fromJson()` 복원(깨진 값 기본값)
- [x] TalkBack `contentDescription`/`selected`/`stateDescription` 접근성 라벨
- [x] `testDebugUnitTest` **983건 통과(실패 0, 오류 0, 0 스킵, 89 스위트)** — 기존 954 + 신규 29 · `assembleDebug` 성공
- [x] PR CI 통과·검수·`main` 병합(까비) · 실기기 확인(에뮬레이터 없음)

## Test Result

- 로컬: `/workspace/toolchain/g.sh --offline testDebugUnitTest assembleDebug --max-workers=1` → **983 tests, 0 failed, 0 errors, 0 skipped (89 suites)** — 기존 954 + 신규 `LibraryUiModelTest` 29(0.4s)
- `assembleDebug` 성공 — `app/build/outputs/apk/debug/app-debug.apk` 13,282,045 bytes

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `LibraryUiModel`·`LibraryUiStrings`·화면 모델(`LibraryQueryResult`·`LibraryEmptyResult`·칩 모델)은 순수 Kotlin 불변 값·문자열이라 Android·Context·View·Composable을 참조하지 않는다(컴파일 클래스 검사: `Landroid/`·Compose UI·`MutableState`·`FavoritesStore` 0건). `LibraryFilterSettings`는 `applicationContext`의 `SharedPreferences`만 보관하고 Context·Activity 필드를 남기지 않는다(컴파일 검사: `Landroid/app/Activity;` 0건). `ReaderViewModel`은 기존처럼 `applicationContext`/`Application`만 쓰며 `libraryFilterStore`(SharedPreferences)와 값 상태만 들고 있다(`Landroid/app/Activity;` 0건). |
| 코루틴·스코프 | 새 전역 스코프·스레드 없음(`GlobalScope` 0건 — 컴파일 검사). 검색어 디바운스는 `HomeScreen`의 `LaunchedEffect(queryInput)` 안 `delay` 하나뿐이라 입력이 바뀌거나 보관함 탭·화면이 사라지면 함께 취소된다. 별도 `DisposableEffect` 스코프·타이머·리스너 없음. |
| 상태 정리 | 검색 입력값 `queryInput`은 `rememberSaveable` Compose 상태 하나(화면 수명과 함께 사라짐). `merged`·`result`는 `remember(library, favorites, downloads, recents)`·`remember(merged, filter)`로 계산한 목록 참조만 들며, 회전·화면 이탈로 컴포지션이 풀리면 함께 버려진다(정적 필드·싱글턴 보관 없음). `libraryFilter`는 검색어·필터 5값뿐인 작은 불변 데이터 클래스 하나. |
| WebView / Bitmap | 새 WebView·Bitmap 없음(`LibraryUiModel`·`LibraryFilterBar`·`LibraryFilterSettings` 컴파일 검사 WebView 0건). 보관함 목록 카드는 기존 `ChapterCard`(표지 모노그램) 그대로다. |
| 정적 상태 | `LibraryUiStrings`는 `const val`·순수 함수만, `LibraryUiModel`은 상태 없는 `object`와 enum/불변 `data class`, `LibraryFilterSettings`는 `SharedPreferences` 참조 하나(기존 `ReaderUxSettings`와 같은 패턴). 가변 정적 상태·리스너 등록 없음. |
| 저장 쓰기 | `SharedPreferences.apply()` — 메모리 반영 후 디스크 쓰기는 백그라운드라 입력 중 화면을 막지 않는다. 한 줄 JSON(최대 검색어 200자)만 쓴다. |
| 결론 | **새 누수 요인 0건** |

## Final Result

- **PR**: [#34](https://github.com/narcionv-dev/comic-viewer-android/pull/34) — `feat/p2-2-library-ui` → `main` · **병합 커밋** `19545c72a7b0d730b485c9d345dab887ee7e469a`
- **브랜치**: `feat/p2-2-library-ui` (기준 `main` `2c69cbd`) · **커밋**: 구현 `efe406e` + 문서 `4eb341a`·`7ea2f35` + 이 Final Result 문서 커밋
- **변경 파일**: 신규 `ui/home/{LibraryUiModel,LibraryFilterSettings,LibraryFilterBar}.kt`, `ui/i18n/LibraryUiStrings.kt`, 테스트 `ui/home/LibraryUiModelTest.kt`; 수정 `ui/ReaderViewModel.kt`, `ui/home/HomeScreen.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **PR CI**: `Build APK` run `50702376703`(#113, head `7ea2f35`) 성공(`assembleDebug`)
- **main CI**: `Build APK` run `50703328517`(#114) 성공 — `main` `19545c7`, `✅ 고정 키 지문 일치: 203f025e988d96701d379bafb4e70d65a903b6e12006d8ce5407fe4015c02fc9`
- **로컬 검증(병합 트리 `19545c7`)**: `testDebugUnitTest` **983/983 통과(실패 0, 오류 0, 0 스킵, 89 스위트, 신규 29건)** · `assembleDebug` 성공(12,767,615 bytes debug APK)
- **무수정 확인**: `core/`(`core/library/`·`core/parser/`·`core/dig/`·`core/error/`·`core/backup/`), `ui/i18n/Strings.kt`, `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff` 무변경 · 새 권한·라이브러리 없음
- **RAM 누수 요인 0건** — 순수 Kotlin 모델(Activity/Compose 참조 0), `applicationContext` SharedPreferences, `LaunchedEffect` 디바운스만, 새 WebView·Bitmap·정적 가변 상태 없음
- **남은 것**: 실기기에서 검색·필터·정렬·빈 결과 초기화·앱 재실행 후 상태 복원 확인(에뮬레이터 없음) · P2 전체 완료 후 최종 APK 전달
- **참고**: `kkabi_reader`의 새 키 `library_filter_state`는 P0-1 백업 허용 목록 밖(기존 9키 백업 흐름 유지) · 기존 탭·카드·삭제·즐겨찾기·저장 큐·오류 안내 흐름 유지 · 검색어 타이핑 직후 220ms 안에 「필터 초기화」를 누르면 입력 중이던 검색어가 뒤늦게 적용될 수 있는 아주 좁은 경합(병합 비차단) · P2-3·P2-4 예정

---

## Task (2026-12-21) — P2-1 리더 UX: 자동 스크롤 · 터치 영역 · 야간 색온도 · 방향 복원 보강 (`feat/p2-1-reader-ux`)

- 기준: `main` `c05ecb4`(PR #31 `P1-dig-ui` 병합본, P0+P1 완결) → 브랜치 `feat/p2-1-reader-ux` (**자동 병합 금지**)
- 범위: **`ui/viewer/ReaderUxModel.kt`·`ReaderUxSettings.kt`·`ui/i18n/ReaderUiStrings.kt` 신규 + 리더 UX 연결(`ReaderScreen`·`ViewSettingsSheet`·`PagedReader`·`WebtoonReader`·`ZoomBox`·`ScreenOrientationSetting`·`ReaderViewModel`·`UiKit`) + 단위 테스트 + AI 문서.**
  `core/`(`core/library/`·`core/parser/`·`core/dig/`·`core/error/`·`core/backup/`)·`ui/i18n/Strings.kt`(`UiStrings`, JVM 255 인자 한도)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정. 새 권한·새 라이브러리 없음.
- 협업: 까비가 `feat/p2-library-core`에서 `core/library/`를 병렬 진행 중 → `core/` 미접촉. 기존 화면 설정 저장은 `ui_settings`(백업 허용 9키)와 `kkabi_reader` SharedPreferences를 그대로 쓰고 새 키 3개는 `kkabi_reader`에만 둔다(백업 허용 목록과 충돌 없음).

## Goal

- P2-1 리더 UX 4종(자동 스크롤·터치 영역 프리셋·야간 색온도·화면 방향 고정 보강)과 접근성(확대 가드 포함)을 순수 Kotlin 모델([ReaderUxModel])로 분리하고 단위 테스트로 고정한다.
- 자동 스크롤은 세로 웹툰에서만, ON/OFF+속도 3단계, 화면 탭 일시정지, 회차 변경 시 초기화, `LaunchedEffect` 안에서만 돌고 화면 이탈·비활성(ON_STOP)·확대·시트 열림 시 즉시 정리한다.
- 터치 영역 프리셋의 기본(`DEFAULT`)은 기존 좌 1/3·가운데 1/3·우 1/3 동작과 완전히 같고(기존 `AutoNextChapter`와 등가 테스트), 좌우 넓게·상하·한 손 프리셋을 더한다.
- 야간 색온도는 0%에서 오버레이를 아예 그리지 않아 원본과 픽셀이 같고, >0%에서만 터치를 통과하는 가벼운 따뜻한 오버레이를 그린다.
- 화면 방향 고정은 기존 `ScreenOrientation`(자동·세로 고정·가로 고정)을 유지하되 `ScreenOrientationEffect`를 컴포지션 안 `DisposableEffect` + `isFinishing`/`isDestroyed` 가드 + 원래 방향 복원으로 보강한다(Activity는 로컬로만 찾고 ViewModel·정적 필드에 보관하지 않음).
- TalkBack: 자동 스크롤 알약·페이지 스크러버 슬라이더·야간 색온도 슬라이더·탭 존 안내·설정 선택지에 `contentDescription`/`stateDescription`/`selected` 제공. 확대 중 단일 탭 페이지 넘김 차단(`ZoomBox`)·자동 스크롤 일시정지(`WebtoonReader.onZoomChange`).

## Requirements (구현 결과)

- `ui/viewer/ReaderUxModel.kt`(신규, 순수 Kotlin — Android/Compose import 0):
  - `AutoScrollSpeed`(SLOW 50·NORMAL 95·FAST 160 dp/s, 기본 NORMAL, `parse`), `shouldAutoScroll(enabled, webtoonMode, restored, zoomed, foreground, loading, hudOpen)`, `autoScrollDeltaPx(speed, density, elapsedMillis)`(64ms 상한·양수 이동), `autoScrollOnChapterChange()`(=false), `toggleAutoScroll`
  - `TapZoneAction`(PREV·MENU·NEXT), `TapZonePreset`(DEFAULT·SIDE_HALVES·TOP_BOTTOM·ONE_HAND, `parse`), `normalizeTapCoord`, `tapZoneAction(preset, x, y, reversed)`: 기본은 기존과 같은 좌 1/3·가운데 1/3·우 1/3(우→좌면 좌우 반전), 좌우 넓게는 좌우 45%·가운데 10%, 상하는 위/가운데/아래 1/3, 한 손은 하단 55% 다음·상단 왼쪽 이전·오른쪽 메뉴
  - `WarmOverlay(red, green, blue, alpha)`·`clampNightWarmth(0~100)`·`parseNightWarmth`·`nightWarmthOverlay(percent)`(**0 이하 → null**, 1~100% 알파 0.32 비례, 호박색 255/147/41)
  - `canChangeOrientation`/`canRestoreOrientation(isFinishing, isDestroyed)`·`orientationRequest`·`orientationRestore(original)`·`tapAllowedWhenZoomed`·`isWebtoonZoomed(scale > 1.01f)`
- `ui/viewer/ReaderUxSettings.kt`(신규) — `SharedPreferences("kkabi_reader")` 키 3개(`reader_auto_scroll_speed`·`reader_tap_zone_preset`·`reader_night_warmth`)만 저장. `applicationContext` 기준, Activity 미보관. 자동 스크롤 켜짐 상태는 저장하지 않는다(회차마다 초기화). `ui_settings` 9키·`BackupEngine` 허용 목록 무접촉.
- `ui/i18n/ReaderUiStrings.kt`(신규) — 자동 스크롤·터치 영역·야간 색온도·접근성 한국어 문구(`UiStrings` 무수정).
- `ui/viewer/ReaderScreen.kt` — `autoScrollOn`(`remember(chapter.url)` + `autoScrollOnChapterChange()`), `webtoonZoomed`, `appForeground`(ON_STOP/ON_START) 상태. `LaunchedEffect(chapter.url, autoScrollRunning, autoScrollSpeed, listState)` 안에서만 `withFrameNanos`+`scrollBy` 루프(맨 아래 도달 시 자동 종료), 화면 탭(`onWebtoonTap`) 시 자동 스크롤 일시정지+바 표시. 상단 HUD `AutoScrollPill`(웹툰 모드), `NightWarmOverlay`(0%는 미표시, `pointerInput` 없음), `TapZoneGuide`가 프리셋별 배치, `PageScrubber` Slider에 semantics, `ViewSettingsSheet`에 새 값·콜백 연결.
- `ui/viewer/ViewSettingsSheet.kt` — 웹툰 모드: 자동 스크롤 `ToggleRow`+속도 `PillChoiceGrid`, 페이지 모드: 터치 영역 프리셋 `PillChoiceGrid`+힌트, 공통: 야간 색온도 `Slider`(0~100, `contentDescription`·`stateDescription`).
- `ui/viewer/PagedReader.kt` — `tapZonePreset` 파라미터(기본 `DEFAULT`), 정규화 좌표 `(x/width, y/height)`로 `ReaderUxModel.tapZoneAction` 매핑 후 PREV/MENU/NEXT 처리.
- `ui/viewer/ZoomBox.kt` — 확대 중(`state.isZoomed`) 단일 탭 `onTap` 차단(`ReaderUxModel.tapAllowedWhenZoomed`). 확대 중 한 손가락 끌기 팬과 페이지 스와이프 충돌 방지 유지.
- `ui/viewer/WebtoonReader.kt` — `onZoomChange` 콜백(`isWebtoonZoomed`), 확대 배율을 회차 단위(`remember(chapter.url)`)로 1배 초기화.
- `ui/viewer/ScreenOrientationSetting.kt` — `ScreenOrientationEffect`를 `DisposableEffect(activity, orientation)`로 바꿔 적용·복원을 한 곳에서 수행. `remember(activity)`로 들어오기 전 방향을 기억하고 `onDispose`에서 그 값으로 복원, 적용/복원 전 `isFinishing`/`isDestroyed` 가드. Activity는 `LocalView.current` 컨텍스트에서 컴포지션 안 로컬로만 찾는다.
- `ui/ReaderViewModel.kt` — `ReaderUxSettings` 연결: `autoScrollSpeed`·`tapZonePreset`·`nightWarmth` 상태와 `chooseAutoScrollSpeed`·`chooseTapZonePreset`·`chooseNightWarmth`(범위 클램프·`apply()` 저장).
- `ui/components/UiKit.kt` — `PillChoiceGrid` 선택지에 `semantics { selected = active }` 추가(공용 접근성).
- 테스트: `app/src/test/java/com/kkabi/comicviewer/ui/viewer/ReaderUxModelTest.kt`(신규 32건) — 속도 3단계·파싱, 자동 스크롤 실행 조건 전종·회차 초기화·프레임 이동량(밀도·상한), 기본 프리셋 ↔ 기존 `AutoNextChapter` 등가(11×2×2×101 좌표), 프리셋별 경계·반전·NaN 처리, 야간 색온도 0%=null·단조 증가·상한, 방향 매핑·되돌리기·가드, 확대 가드, 문구·`UiStrings` 무수정, `ReaderUxSettings` 영속·기본값·손상값·키 충돌, 컴파일 클래스 연결·누수 계약.

## Files

- 신규: `ui/viewer/ReaderUxModel.kt`, `ui/viewer/ReaderUxSettings.kt`, `ui/i18n/ReaderUiStrings.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/ui/viewer/ReaderUxModelTest.kt`
- 수정: `ui/ReaderViewModel.kt`, `ui/components/UiKit.kt`, `ui/viewer/PagedReader.kt`, `ui/viewer/ReaderScreen.kt`, `ui/viewer/ScreenOrientationSetting.kt`, `ui/viewer/ViewSettingsSheet.kt`, `ui/viewer/WebtoonReader.kt`, `ui/viewer/ZoomBox.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `core/`(`core/library/`·`core/parser/`·`core/dig/`·`core/error/`·`core/backup/`), `ui/i18n/Strings.kt`, `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `core/`·`UiStrings`·`build.gradle.kts`·워크플로·매니페스트·`res/values/strings.xml`·`pr12.diff` 수정 금지
- 새 권한·새 라이브러리 도입 금지
- Activity/Context를 ViewModel·정적 필드에 보관 금지, 전역 CoroutineScope·백그라운드 루프 금지
- 야간 색온도 0%에서 오버레이·ColorFilter를 그리지 않는다 / 오버레이가 터치 입력을 받지 않는다
- 자동 병합 금지(PR 단계 APK 없음)

## Acceptance Criteria

- [x] `ui/viewer/ReaderUxModel.kt`(순수 Kotlin, Android/Compose 참조 0) + `ui/i18n/ReaderUiStrings.kt`(`UiStrings` 무수정) 분리
- [x] 자동 스크롤 ON/OFF·속도 3단계·화면 탭 일시정지·HUD 알약 토글·회차 변경 초기화·`LaunchedEffect` 정리(`ON_STOP` 포함)
- [x] 터치 영역 프리셋 4종(기본 = 기존 동작 등가) + 정규화 좌표 → `TapZoneAction` 순수 함수·단위 테스트
- [x] 야간 색온도 0~100% 슬라이더, 0%는 오버레이 없음(원본), >0%만 터치 통과 오버레이
- [x] 화면 방향 고정: `DisposableEffect` 로컬 Activity + `isFinishing`/`isDestroyed` 가드 + 원래 방향 복원, 순수 매핑 모델 분리
- [x] 접근성: 자동 스크롤 알약·페이지 스크러버·야간 색온도 슬라이더·탭 존 안내·설정 선택지 semantics, 확대 중 단일 탭 넘김 차단·자동 스크롤 정지
- [x] `testDebugUnitTest` **900건 통과(실패 0, 오류 0, 86 스위트)** — 기존 868 + 신규 32 · `assembleDebug` 성공 (main 병합 트리 954건)
- [x] PR CI 통과·검수·`main` 병합(까비) · 실기기 확인(에뮬레이터 없음)

## Test Result

- 로컬: `/workspace/toolchain/g.sh --offline testDebugUnitTest assembleDebug --max-workers=1` → **900 tests, 0 failed, 0 errors, 0 skipped (86 suites)** — 기존 868 + 신규 `ReaderUxModelTest` 32
- `assembleDebug` 성공 — `app/build/outputs/apk/debug/app-debug.apk` 13,242,425 bytes

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `ScreenOrientationEffect`는 `LocalView.current` 컨텍스트에서 호스트 Activity를 컴포지션 안에서만 로컬로 찾아 `DisposableEffect` 안에서 적용·복원한다(ViewModel·`remember`의 정적 필드·동반 객체에 저장 없음). `ReaderViewModel`은 기존처럼 `applicationContext`/`Application`만 사용하며 컴파일 클래스에 `Landroid/app/Activity;` 0건(테스트로 고정). `ReaderUxSettings`는 `applicationContext`의 `SharedPreferences`만 보관. |
| `DisposableEffect` 방향 복원 | `DisposableEffect(activity, orientation)`가 적용하고 `onDispose`에서 `remember(activity)`로 기억한 들어오기 전 `requestedOrientation`(보통 `SCREEN_ORIENTATION_UNSPECIFIED`)으로 복원한다. 적용·복원 모두 `ReaderUxModel.canChangeOrientation`/`canRestoreOrientation`으로 `isFinishing`/`isDestroyed`를 확인해 끝나는 Activity를 건드리지 않는다(컴파일 클래스 검사로 고정). |
| `LaunchedEffect` 자동 스크롤 정리 | 루프는 `ReaderScreen`의 `LaunchedEffect(chapter.url, autoScrollRunning, autoScrollSpeed, listState)` 안의 `withFrameNanos`+`scrollBy` 뿐이다. 화면 이탈(컴포지션 해제)·`ON_STOP`(`appForeground=false`)·확대(`webtoonZoomed`)·설정/큐 시트 열림·다음 화 로딩·화면 탭 일시정지·맨 아래 도달·회차 변경(`remember(chapter.url)`로 `autoScrollOn=false` 초기화) 시 즉시 취소된다. `DisposableEffect`로 남기는 스코프·타이머·전역 `GlobalScope` 0건. |
| WebView / Bitmap | 새 WebView·Bitmap 없음. 야간 색온도는 `Box` 배경 Color 한 겹(`NightWarmOverlay`)뿐이고 0%면 아무것도 그리지 않으며 `pointerInput`·`clickable`를 붙이지 않아 터치·스크롤·핀치가 그대로 통과한다. |
| 정적 상태 | `ReaderUxModel`은 상태 없는 `object`와 enum/불변 `data class`, `ReaderUiStrings`는 상수·순수 함수만이다. 가변 정적 상태·리스너 없음(컴파일 검사: `GlobalScope`·`MutableState` 0건). |
| 화면 상태 정리 | `autoScrollOn`·`webtoonZoomed`는 `remember(chapter.url)` Compose 상태라 회차·화면 수명과 함께 사라진다. `appForeground`는 `remember` Boolean 하나. ViewModel의 새 설정 3종은 `SharedPreferences.apply()`로 메모리 반영 후 비동기 저장한다. |
| 결론 | **새 누수 요인 0건** |

## Final Result

- **PR**: [#33](https://github.com/narcionv-dev/comic-viewer-android/pull/33) — `feat/p2-1-reader-ux` → `main` · **병합 커밋** `c9185f88a1e0ed6d2d373a684349db2f22e6fed7`
- **브랜치**: `feat/p2-1-reader-ux` (기준 `main` `c05ecb4`) · **커밋**: 구현 `b145185` + 문서 `593fff0` + AI 문서 충돌 해소 `6fd2063` + 이 Final Result 문서 커밋
- **충돌 해소**: `main`의 P2-2 core(PR #32, `e2f29e6`)와 `AI/CHANGELOG.md`·`AI/CURRENT_TASK.md`·`AI/MAP.md` 3파일에서 충돌 → 코드는 무충돌, AI 기록은 P2-1·P2-2가 함께 남도록 해소(`6fd2063`)해 PR 브랜치에 푸시
- **PR CI**: `Build APK` run `50699184182`(#108) 성공(`Unit test core`·`Build debug APK`·`Verify APK signing certificate`·`Upload APK`)
- **main CI**: `Build APK` run `50699481874`(#109) 성공 — `main` `c9185f8`, `✅ 고정 키 지문 일치: 203f025e988d96701d379bafb4e70d65a903b6e12006d8ce5407fe4015c02fc9`
- **로컬 검증(병합 트리)**: `testDebugUnitTest` **954/954 통과(실패 0, 오류 0, 88 스위트, 신규 32건)** · `assembleDebug` 성공(12,734,847 bytes debug APK)
- **검수**: 변경 파일은 `ui/`·테스트·AI 문서뿐(`core/`·`UiStrings`·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`EXPECTED_SIGNING_SHA256` 무변경). RAM 누수 요인 0건 — `ScreenOrientationEffect`는 컴포지션 안 로컬 Activity + `DisposableEffect` 가드, 자동 스크롤은 `LaunchedEffect` 안에서만, 야간 오버레이는 0%면 미표시·`pointerInput` 없음
- **남은 것**: 실기기에서 자동 스크롤·터치 영역·야간 색온도·방향 복원 확인(에뮬레이터 없음) · 까바 `P2-2 ui/` 연결
- **참고**: 화면 방향 고정(`ScreenOrientation`·`ScreenOrientationSettings`·HUD 알약·설정 선택지)은 기존 기능이 이미 있어 그대로 유지하고, 요구된 `DisposableEffect` 적용·`isFinishing`/`isDestroyed` 가드·원래 방향 복원·순수 매핑 모델을 보강했다. `kkabi_reader`의 새 키 3개는 P0-1 백업 허용 목록 밖이다(백업 범위 확장은 후속).

---

## Task (2026-12-21) — P2-2 core: 보관함 검색·필터·정렬 엔진 (`core/library/`, `feat/p2-library-core`)

- 기준: `main` `c05ecb4`(PR #31 병합본) → 브랜치 `feat/p2-library-core` (PR #32)
- 범위: **`core/library/` 신규(순수 Kotlin 4파일) + 단위 테스트 2파일 + AI 문서.** `ui/`(`HomeScreen`·`ReaderScreen`·`Strings.kt` 등)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`localapi/`·기존 `core/` 파일·`res/` 무수정.
- 협업: 까비가 코어 엔진을 만들고, 까바(`@kkaba1`)가 `P2-2 ui/` — 보관함 화면의 검색창·읽음 필터 칩·다운로드/즐겨찾기 필터·정렬 선택·필터 상태 저장을 이 공개 API 위에 붙인다.

## Goal

- 보관함(라이브러리) 검색·필터·정렬 로직을 화면과 분리한 순수 Kotlin 엔진으로 만든다 — 제목/작가 검색, 읽음/안 읽음/다운로드 완료/즐겨찾기 필터, 최근 읽은 순/제목 순 정렬.
- 1,000개 항목도 300ms 안에 처리한다.
- 앱이 실제로 저장하는 자료(`FavoritesStore.LibraryEntry`·`Favorite`, `ReaderPositionStore.RecentChapter`, `DownloadedChapterSummary`)와 1:1로 옮겨 오는 매퍼를 둔다.
- 필터 상태(검색어·필터·정렬)를 `SharedPreferences`/DataStore 문자열에 저장·복원하는 순수 JSON 헬퍼를 둔다.

## Requirements (구현 결과)

- `core/library/LibraryItem.kt` — `LibraryItem(url, title, author = "", isFavorite = false, isDownloaded = false, readCount = 0, totalCount = 0, lastReadAtMillis = 0L, addedAtMillis = 0L, tags = emptyList(), source = "", finished = false)`.
  - 계산 값: `id`(= `url`) · `isStarted`(= `readCount > 0 || lastReadAtMillis > 0 || finished`) · `isRead`(= `isStarted`) · `isFinished`(= `finished || (totalCount > 0 && readCount >= totalCount)`) · `isInProgress`(= `isStarted && !isFinished`) · `progressPercent`(0~100, 완독 100)
- `core/library/LibraryFilterState.kt` — `LibraryReadFilter`(ALL·UNREAD·READ·IN_PROGRESS·FINISHED, `matches(item)`) · `LibrarySort`(RECENT_READ·TITLE_ASC) · `LibraryFilterState(query = "", readFilter = ALL, downloadedOnly = false, favoritesOnly = false, sort = RECENT_READ)` · `DEFAULT` · `isDefault` · `toJson()` / `fromJson(raw: String?)`(순수 Kotlin `NovelJson` 사용, `org.json` 미사용). 깨진 문자열·모르는 enum은 기본값으로 안전 복원, 검색어는 200자 상한.
- `core/library/LibraryQueryEngine.kt` — `apply(items, state = DEFAULT)` · `filter(items, state)` · `sort(items, sort)` · `matches(item, state)`.
  - 검색: 제목·작가 대소문자 무시 부분 일치, 앞뒤·연속 공백 무시, 유니코드 NFC 정규화, 여러 단어는 모든 단어가 제목이나 작가에 있어야 함(AND).
  - 정렬 RECENT_READ: `lastReadAtMillis` 내림차순 → 제목 순 → 주소 순. TITLE_ASC: 한국어 `Collator`(가나다·영문 대소문자 무시) + 숫자 자연 순(`제목 2` < `제목 10`, 앞의 0은 값으로 보고 짧은 쪽 먼저) → 주소 순. 정규화 제목·`Collator`는 호출마다 한 번만 만들어 1,000개도 빠르게 처리.
- `core/library/LibraryItemMapper.kt` — `fromLibraryEntry(...)` · `fromFavorite(...)` · `fromRecent(...)` · `fromDownloaded(...)` · `merge(library, favorites, downloads, recents)` · `hostOf(url)`.
  - `merge`: 주소 기준 합치기, 즐겨찾기·저장본·완독 플래그 OR, `readCount`/`totalCount`/`lastReadAtMillis` 최댓값, `addedAtMillis` 0이 아닌 가장 이른 값, 빈 주소 제외.
- 테스트(신규 2파일 54건): `LibraryQueryEngineTest`(41) — 검색(대소문자·한글·영문·공백·NFC·여러 단어)·읽음 필터 5종·다운로드/즐겨찾기/조합·정렬(최근/제목 가나다·영문·자연 숫자·동률)·항목 계산 값·JSON 왕복/안전 복원·**1,000개 300ms 성능**. `LibraryItemMapperTest`(13) — 네 저장소 모델 매핑·`merge` 병합 규칙·`hostOf`·엔진 연동.

## Files

- 신규: `core/library/{LibraryItem,LibraryFilterState,LibraryQueryEngine,LibraryItemMapper}.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/core/library/{LibraryQueryEngineTest,LibraryItemMapperTest}.kt`
- 수정: `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `ui/`, `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/`, `localapi/`, 기존 `core/` 파일, `pr12.diff`

## Do Not

- `ui/`·`app/build.gradle.kts`·워크플로·`AndroidManifest.xml` 수정 금지
- 새 권한·새 라이브러리 도입 금지
- 기존 저장소(`FavoritesStore`·`ReaderPositionStore`·`ChapterDownloadStore`)의 키·형식 변경 금지

## Acceptance Criteria

- [x] `LibraryItem`·`LibraryReadFilter`·`LibrarySort`·`LibraryFilterState`·`LibraryQueryEngine.apply` 구현
- [x] 제목·작가 검색(대소문자 무시·한글/영문·앞뒤/연속 공백 무시·NFC·여러 단어 AND)
- [x] 읽음/안 읽음(+읽는 중·완독)·다운로드 완료·즐겨찾기 필터 단독·조합
- [x] `RECENT_READ`(최근 읽은 순, 동률 제목 순) · `TITLE_ASC`(가나다·영문·자연 숫자 순)
- [x] 필터 상태 JSON 직렬화(`toJson`/`fromJson`) 및 깨진 값 기본값 복원
- [x] 기존 저장소 모델 4종 → `LibraryItem` 매핑·`merge`
- [x] 1,000개 항목 검색·필터·정렬 300ms 이내(테스트에서 `elapsed < 300ms` 단언)
- [x] `testDebugUnitTest` **922건 통과(실패 0, 오류 0, 87 스위트)** — 기존 868 + 신규 54 · `assembleDebug` 성공
- [x] PR #32 CI 통과·`main` 병합·`main` `Build APK` 고정 서명 지문 일치

## Test Result

- 로컬: `GRADLE_USER_HOME=/workspace/tools/gradle-home ANDROID_USER_HOME=/workspace/.android JAVA_HOME=/workspace/tools/jdk PATH=/workspace/tools/jdk/bin:$PATH /workspace/tools/gradle-8.9/bin/gradle --offline testDebugUnitTest assembleDebug --max-workers=1` → **922 tests, 0 failed, 0 errors (87 suites)**
- 신규 `core/library/LibraryQueryEngineTest.kt` 41건 · `LibraryItemMapperTest.kt` 13건
- 1,000개 성능 테스트: `LibraryQueryEngineTest` 스위트 전체 0.029s(성능 테스트 포함)
- `assembleDebug` 성공 — `app/build/outputs/apk/debug/app-debug.apk` 13,208,785 bytes

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `core/library/` 4파일은 순수 Kotlin 불변 data class·enum·object이며 Activity·Context·View·Composable를 참조하지 않는다(컴파일 클래스 `javap` 검사: `android/` 참조 0건). |
| WebView | 새 WebView 없음(참조 0건). |
| 코루틴·스코프 | 새 스코프·스레드 없음(`GlobalScope` 0건). 동기 순수 함수만 있다. |
| 스트림·파일 | 파일·네트워크 스트림을 열지 않는다(`java/io/File`·`InputStream`·`OutputStream` 참조 0건). JSON은 `NovelJson` 문자열 처리만 한다. |
| Bitmap | 없음. |
| 정적 상태 | `LibraryQueryEngine`·`LibraryItemMapper`는 상태 없는 object, `LibraryFilterState.DEFAULT`는 불변 값. 가변 정적 상태·리스너 없음. `Collator`는 호출마다 지역 변수로 만들어 공유하지 않는다(스레드 안전). |
| 결론 | **새 누수 요인 0건** |

## Final Result

- **PR**: [#32](https://github.com/narcionv-dev/comic-viewer-android/pull/32) — `feat/p2-library-core` → `main` · **병합 커밋** `781e5cee4dc89e1b8851499654f0aceff3457ad0`
- **브랜치**: `feat/p2-library-core` (기준 `main` `c05ecb4`) · **커밋**: 구현 `809e00c` + 문서 `496fc22` + 이 Final Result 문서 커밋
- **PR CI**: `Build APK` run `50697206500` 성공(`Unit test core`·`Build debug APK`·`Verify APK signing certificate`·`Upload APK`)
- **main CI**: `Build APK` run `50697561186` 성공 — `main` `781e5ce`, `✅ 고정 키 지문 일치: 203f025e988d96701d379bafb4e70d65a903b6e12006d8ce5407fe4015c02fc9`
- **로컬 검증**: `testDebugUnitTest` **922/922 통과(실패 0, 오류 0, 87 스위트, 신규 54건)** · `assembleDebug` 성공(13,208,785 bytes debug APK)
- **남은 것**: 까바 `P2-2 ui/` 연결(공개 API는 `AI/MAP.md`의 「P2-2 `core/library/` 공개 API」) · 실기기 확인(에뮬레이터 없음)
---

## Task (2026-12-21) — P1-dig-ui: 다운로드 큐 UI · 도메인 변경 안내 · 오류 카드 연동 (`feat/p1-dig-ui`)

- 기준: `main` `8271eee`(PR #30 `P1 core/` 병합본) → 브랜치 `feat/p1-dig-ui` (**자동 병합 금지**)
- 범위: **`ui/dig/`·`ui/i18n/DigUiStrings.kt` 신규 + 기존 화면 연결(`HomeScreen`·`HomeSettingsSheet`·`ApiSettingsSection`·`ReaderScreen`·`ViewSettingsSheet`·`ChapterImage`·`PagedReader`·`WebtoonReader`·`ReaderViewModel`) + `download/DownloadCenter`·`DownloadSnapshot` digQueue 노출·알림 요약 + 단위 테스트 + AI 문서.**
  `core/`(`core/parser/`·`core/dig/`·`core/error/`·`core/backup/`)·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정. 새 권한·새 라이브러리 없음.
- 협업: 까비가 만든 P1 core 공개 API(`DigDownloadQueue`·`DigQueueSnapshot`·`DigQueueItem`·`DigQueueEvent`·`DomainChangeNotice`·`StorageShortfall`·`MissingImagesReport`·`ErrorUiModel`·`ViewerErrorCard`)를 그대로 위에 붙인다.

## Goal

- `core/dig` 스냅샷·이벤트를 순수 Kotlin UI 모델로 바꿔 확정/불확정 진행률("N장 수집됨"), 부분 완료(`PARTIAL`은 완료로 표시하지 않음), 누락 장 목록(1부터 `missingPageNumbers`), 회차 동시성 2~3 선택, 도메인 변경 안내, 저장 공간 부족 안내, `ErrorUiModel`/`ViewerErrorCard` 연동을 단위 테스트로 고정한다.
- 홈·뷰어에서 자연스럽게 저장 큐 배지·시트를 열어 일시정지/재개·동시성·항목별 취소/재시도/누락 장 다시 받기/삭제를 제어하고, 도메인 변경·저장 공간 부족·누락·브라우저 필요 안내를 보여 준다.
- 기존 저장 칩(`ChapterDownloadStore`)·묶음 저장(`ChapterBatchDownloader`)·오류 안내(P0-2)·백업(P0-1) 흐름은 그대로 유지한다.

## Requirements (구현 결과)

- `ui/dig/DigUiModel.kt`(신규, 순수 Kotlin) — `DigQueueSnapshot`→`DigQueueUi`/`DigItemUi`, `DigQueueEvent`→`DigNotice`(`DomainChanged`·`StorageBlocked`·`RestoreWarning`·`MissingReported`·`BrowserRequired`·`ItemFinished`), `DomainChangeUi`·`StorageShortfallUi`·`MissingListUi`:
  - 확정 진행(`verified/expected장`, `percent`) / 불확정(`N장 수집됨`·불확정 막대)
  - `PARTIAL` "일부 완료 verified/expected장 · 누락 N장" + `missingPageNumbers`(1부터) + "누락 장: 3, 17 … (N장)" + 페이지 표시 장 수 불일치 안내
  - `WAITING_RETRY` 남은 시간 `ErrorUi.retryWaitText`("약 N초 후 재시도 권장")·지난 경우 "곧 다시 시도"
  - `NEEDS_BROWSER`/`FAILED` `ErrorUiModel` 연동(브라우저 주소 = `challenge.imageUrl ?: chapterUrl ?: url`)
  - 동시성 선택지 `[2, 3]`·`concurrencyChoice`·`concurrencyLabel`·`selectedConcurrency`
  - `DomainChangeNotice` 문구("`{siteLabel}` 주소가 `{old} → {new}`로 바뀌었습니다. 대기 중인 N화는 새 주소로 다시 확인합니다.") · `pendingDomainChanges(snapshot, originFor)`(설정 origin 변경 직후 대기 항목 비교)
  - `StorageShortfall` MB 계산(올림)·문구("저장 공간이 부족합니다. 약 N MB 필요 · 남은 공간 M MB")
  - 큐 요약·배지(`저장 큐 N`, `큐 N·받는 중`)·상태별 제어 가능 여부(`canCancel`/`canRetry`/`canRetryMissing`/`canRemove`)
- `ui/i18n/DigUiStrings.kt`(신규) — 큐 UI 한국어 문구 분리(`UiStrings` 무수정, 255 인자 한도 유지). 오류 문구는 기존 `ErrorUiStrings` 재사용.
- `ui/dig/DigQueueSheet.kt`(신규) — `DigQueueActions`·`DigQueueSheet`(ModalBottomSheet)·`DigQueueSection`·`DigQueueItemCard`·`DigQueueBadge`·`DigQueueEntryRow`·`DigQueueActionRow`·`DigNoticeCard`·`rememberDigClock`(1초 갱신, 대기 없으면 정지):
  - 큐 전체: 일시정지 `pause()` / 재개 `resume()`, 동시성 2·3 `setChapterConcurrency()`
  - 항목별: 취소 `cancel(url)`·재시도 `retry(url)`·누락 장 다시 받기 `retryMissing(url)`·삭제 `remove(url)`
  - 누락 장/부분 실패 안내와 「누락 장 다시 받기」, `ErrorUiModel`/`ViewerErrorCard`(다시 시도·브라우저로 열기·진단 요약 복사)
  - 도메인 변경 안내(「새 주소로 계속」/「나중에」), 저장 공간 부족 경고(「공간 확보 후 다시 시작」), 복원 경고
- 연결:
  - `download/DownloadCenter.kt` — `siteParsers: SiteParserRegistry`·`digQueue: DigDownloadQueue` 노출, `ComicExtractor`와 파서 공유, `status`·`isBusy`·`cancelEverything`에 큐 포함, `enqueueDig`·`pauseDigQueue`/`resumeDigQueue`·`setDigChapterConcurrency`·`cancelDigItem`·`retryDigItem`·`retryMissingDigItem`·`removeDigItem`·`reportDigImageDecodeFailure` 래퍼(포그라운드 서비스 깨움).
  - `download/DownloadSnapshot.kt` — `Kind.DIG_QUEUE`·`DownloadSnapshots.of(..., digSnapshot)`(기본값 하위 호환)·`digQueue(snapshot)` 요약.
  - `ui/ReaderViewModel.kt` — `digQueue`·`digSnapshot` 노출, `events`를 `viewModelScope`에서 `DigNotice`로 변환(`digNotice`), 큐 제어 메서드, `enqueueDigChapter`, `reportDigImageDecodeFailure`, `onApiOriginChanged`(ApiSettings origin 변경 시 대기 항목 도메인 안내), `requestBrowserForDigQueue`/`retryDigAfterBrowser`.
  - `ui/home/HomeScreen.kt` — 머리말 큐 배지(`DigQueueBadge`), `DigNoticeCard` 배너, 설정 시트에서 큐 시트 열기, `DigQueueSheet` 연결, 브라우저 창을 닫으면 `retryDigAfterBrowser`.
  - `ui/home/HomeSettingsSheet.kt`·`ApiSettingsSection.kt` — 주소 저장/복원·전체 백업 복원 뒤 `originRevision` 변화를 `vm.onApiOriginChanged()`로 전달, 설정 시트에 `DigQueueEntryRow`.
  - `ui/viewer/ReaderScreen.kt`·`ViewSettingsSheet.kt` — 상단 바 `DigQueueBadge`→`DigQueueSheet`, 보기 설정에 「이 화를 저장 큐에 넣기」·큐 진입 행, 오프라인 저장본 이미지 디코딩 실패 시 `reportDigImageDecodeFailure(chapter.url, index)`(자동 재시도 1회 뒤·이미지당 1회·`file:` 이미지일 때만).
  - `ui/viewer/ChapterImage.kt`·`PagedReader.kt`·`WebtoonReader.kt` — `onDecodeFailure`/`onImageDecodeFailure` 콜백 배관(기본값 null, 기존 호출 불변).
- 테스트: `app/src/test/java/com/kkabi/comicviewer/ui/dig/DigUiModelTest.kt`(신규 34건) — 확정/불확정 진행, 부분 완료·`missingPageNumbers` 포맷, 페이지 표시 장 수 불일치, 429 대기, 동시성 2~3, 도메인 변경(직접/`pendingDomainChanges`), 저장 공간 부족, 이벤트 안내 전종, `ErrorUiModel` 연동, 큐 요약·제어 상태, `DigUiStrings` 문구·`UiStrings` 무수정, `DownloadSnapshots` `DIG_QUEUE`, `DownloadCenter`/`DigDownloadQueue` 시그니처·컴파일 계약, 홈/뷰어/설정 화면 연결·누수 계약.

## Files

- 신규: `ui/dig/DigUiModel.kt`, `ui/dig/DigQueueSheet.kt`, `ui/i18n/DigUiStrings.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/ui/dig/DigUiModelTest.kt`
- 수정: `download/DownloadCenter.kt`, `download/DownloadSnapshot.kt`, `ui/ReaderViewModel.kt`, `ui/home/HomeScreen.kt`, `ui/home/HomeSettingsSheet.kt`, `ui/home/ApiSettingsSection.kt`, `ui/viewer/ReaderScreen.kt`, `ui/viewer/ViewSettingsSheet.kt`, `ui/viewer/ChapterImage.kt`, `ui/viewer/PagedReader.kt`, `ui/viewer/WebtoonReader.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `core/`(`core/parser/`·`core/dig/`·`core/error/`·`core/backup/`), `ui/i18n/Strings.kt`, `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `core/`·`UiStrings`·`build.gradle.kts`·워크플로·매니페스트·`res/values/strings.xml`·`pr12.diff` 수정 금지
- 새 권한·새 라이브러리 도입 금지
- 기존 저장 칩·묶음 저장·P0-2 오류 안내·P0-1 백업 동작 변경 금지
- 자동 병합 금지(PR 단계 APK 없음)

## Acceptance Criteria

- [x] 순수 Kotlin `DigUiModel` + `DigUiStrings` 분리(`UiStrings` 무수정)
- [x] 확정/불확정 진행("N장 수집됨"), 부분 완료(`PARTIAL`은 완료 아님), `missingPageNumbers` 표시·「누락 장 다시 받기」
- [x] 동시성 2~3 선택, 일시정지/재개, 항목별 취소·재시도·누락 재시도·삭제 연결
- [x] `DomainChangeNotice`/`originRevision()` 도메인 변경 안내 + 「새 주소로 계속」/「나중에」, 저장 공간 부족 안내
- [x] `ErrorUiModel`/`ViewerErrorCard` 재사용(브라우저로 열기·진단 요약 복사)
- [x] 홈·뷰어에서 큐 배지·시트 열기/제어, 오프라인 이미지 디코딩 실패 → `reportImageDecodeFailure`
- [x] `DownloadCenter.digQueue`·`DownloadService` 스냅샷(`DIG_QUEUE`)·`isBusy`·알림 취소 연결
- [x] `testDebugUnitTest` **868건 통과(실패 0, 오류 0, 85 스위트)** — 기존 834 + 신규 34 · `assembleDebug` 성공
- [ ] PR CI 통과·검수·`main` 병합(까비) · 실기기 확인(에뮬레이터 없음)

## Test Result

- 로컬: `/workspace/toolchain/g.sh --offline testDebugUnitTest --max-workers=1` → **868 tests, 0 failed, 0 errors (85 suites)**
- 신규 `ui/dig/DigUiModelTest.kt` 34건
- `/workspace/toolchain/g.sh --offline assembleDebug --max-workers=1` 성공 — `app/build/outputs/apk/debug/app-debug.apk` 13,376,484 bytes

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `DigUiModel`·`DigUiStrings`·`DigNotice`·`DigQueueActions`는 순수 Kotlin 불변 값·문자열이며 Activity·View·Context·Composable 상태를 참조하지 않는다(컴파일 클래스 검사: `Landroid/app/Activity;` 0건, Compose UI/Composable/MutableState 0건). `DigQueueSheet`의 `LocalContext`·클립보드는 기존 패턴처럼 콜백에서만 쓰고 remember·정적 필드에 저장하지 않는다. `DownloadCenter`·`ReaderViewModel`은 기존처럼 `applicationContext`만 보관한다. |
| WebView | 새 WebView 없음. `DigQueueSheet`·`DigUiModel`·화면 연결에 WebView 참조 0건(컴파일 검사). `WebViewDomCollector`는 이번 PR 범위 밖(core 참고 구현 유지). |
| 코루틴·스코프 | 새 전역 스코프·스레드 없음(`GlobalScope` 0건 — 컴파일 검사). `ReaderViewModel`은 기존 `viewModelScope`에서 `digQueue.events`를 수집하고 `onCleared` 시 함께 취소된다. `rememberDigClock`은 `LaunchedEffect` 안에서만 1초 지연 루프를 돌며 화면이 사라지면 취소된다(대기 항목 없으면 즉시 종료). `DownloadCenter.digQueue`는 기존 `DownloadCenter.scope`(SupervisorJob+IO)를 공유한다. |
| 스트림·파일 | UI는 파일·네트워크 스트림을 열지 않는다. 큐 파일 I/O는 기존 `DigDownloadQueue` core가 소유·정리한다(무수정). `DigUiModel.notice`의 `URI(urlOrId).host`는 `runCatching`으로 감싸 예외를 누수하지 않는다. |
| Bitmap | 새 Bitmap 없음. `ChapterImage`의 디코딩 실패 콜백은 Boolean 상태 하나(`decodeFailureReported`)만 들고 이미지·페인터를 보관하지 않는다. |
| 정적 상태 | `DigUiStrings`는 `const val`/읽기 전용 문자열만, `DigUiModel`은 상태 없는 object. `DigQueueModel`에 가변 정적 상태·리스너 없음. `DownloadCenter.digQueue`/`siteParsers`는 기존 싱글턴의 `val`로만 추가. |
| 화면 상태 정리 | `ReaderViewModel.digNotice`는 `dismissDigNotice`/재개·재시도 성공 시 지워지고 ViewModel과 함께 사라진다. `digSheetOpen`·`hiddenDomainKey`·`restoreHidden`은 Compose `remember`/`rememberSaveable`로 화면 생명주기에 묶인다. `browserRetryDigChapter`는 브라우저 닫힘 시 `retryDigAfterBrowser`가 한 번 쓰고 지운다. |
| 결론 | **새 누수 요인 0건** |

## Final Result

- **PR**: [#31](https://github.com/narcionv-dev/comic-viewer-android/pull/31) — `feat/p1-dig-ui` → `main` (**자동 병합 금지**)
- **브랜치**: `feat/p1-dig-ui` (기준 `main` `8271eee`) · **커밋**: 구현 `a2106a0` + 이 Final Result 문서 커밋
- **로컬 검증**: `testDebugUnitTest` **868/868 통과(실패 0, 85 스위트, 신규 34건)** · `assembleDebug` 성공(13,376,484 bytes debug APK)
- **남은 것**: PR CI(`Unit test core` + `assembleDebug` + 고정 서명 지문) 통과·검수·`main` 병합(까비) · 실기기 확인(에뮬레이터 없음)

---

## Task (2026-12-21) — P1 core: 3사 통합 파서 · 영속 다운로드 큐 (`feat/p1-core-parsers`)

- 기준: `main` `ffd945d`(PR #29 스펙 PR 병합 = `AI/specs/P1_IMAGE_DIGGING_PARSER.md` P1 확정 스펙) → 브랜치 `feat/p1-core-parsers`
- 범위: **`core/parser/` · `core/dig/` 신규 + `localapi/ApiSettings.java` 최소 헬퍼 + `core/ComicExtractor.kt` P1 파서 연결 + 단위 테스트 + AI 문서.** `ui/` · `AI/specs/P1_IMAGE_DIGGING_PARSER.md` · `UiStrings` · `app/build.gradle.kts` · `.github/workflows/*` · `AndroidManifest.xml` · `res/values/strings.xml` · `pr12.diff` 무수정.
- 협업: 까바(`@kkaba1`)는 `ui/dig/`·`DigUiStrings`·`WebViewDomCollector`·`ApiSettingsSection` 안내를 맡는다. 이번 PR은 스펙 §1.1 `SiteParser` · §2.2 `DynamicDomCollector` · §3~§4.2 `DigDownloadQueue`/`DigQueueSnapshot`/`DigQueueModels`/`ApiSettings.originRevision()` 계약과 심볼명·패키지(`core/parser/`, `core/dig/`)를 그대로 구현한다.

## Goal

- **3사 통합 파서**: 쿡마나(`cookmana`) · kmana(`kmana`) · 마루마루(`marumaru`)를 `SiteParser` 3함수(`listWorks`·`listEpisodes`·`extractImageUrls`)로 분리하고, 도메인·CDN을 하드코딩하지 않고 호출 시점의 `ApiSettings` origin과 `{도메인}/js/config.js`에서 읽는다.
- **3단 폴백**: 쿡마나는 API/JSON(`/api/detail/{id}` → `data.urls`·`data.folder3` + `dnsSrc2`) → 정적 HTML(임베드 스크립트·범용 `<img>`) → 동적 WebView DOM. kmana는 실측 HTML 임베드 스크립트(`dealSrc(url, folder, folder2)`, `dnsSrc2 → dnsSrc3` 폴백) → 동적 WebView DOM(실측 없는 API 경로는 하드코딩하지 않음). 마루마루는 정적 HTML(임베드 JSON·`img`) → 페이지 스크립트가 부르는 API/JSON(경로가 보일 때) → 동적 WebView DOM.
- **공통 영속 다운로드 큐**: 회차 동시성 기본 2(1~3), 이미지 동시성 기본 3(2~3), `DownloadEngine`(RetryPolicy.download · ErrorClassifier) 위에서 `.tmp` → 검증 → `%03d.<ext>` rename, `queue_v1.json` 원자적 영속·복원, `.partial/progress.json` 검증 지점·누락/손상 장만 재다운로드, `meta.json` 형식 3(기존 `ChapterDownloadStore` 호환), 장 수 대조·누락 인덱스 보고·`retryMissing`, 429 `suggestedWaitMs` 대기·재시도 상한, 401/403/캡차/Cloudflare는 `NEEDS_BROWSER` + `BrowserChallenge`, 시작 전 저장 공간 체크.
- **실패는 전부 `ViewerError`로 분류**(조용한 실패 금지). 부분 완료는 `PARTIAL`이며 완료·보관함에 넣지 않는다.
- **기존 `ComicExtractor`**: `SiteParserRegistry`에 맞는 P1 파서가 있으면 `extractImageUrls`를 먼저 쓰고, 없으면 기존 `ComicSiteSourceRegistry`·`parsePage` 경로 그대로(회귀 없음).

## Requirements (구현 결과)

- `core/parser/SiteParser.kt` — `SiteParser`(`id`·`displayName`·`siteTargetKey`·`canHandle`·`listWorks`·`listEpisodes`·`extractImageUrls`), `ParserContext`, `ParseOutcome`(`Success(value, stage)` / `Failure(error: ViewerError)`), `ExtractionStage`(`STATIC_HTML`·`API_JSON`·`DYNAMIC_WEBVIEW`), `CountSource`(`API_COUNT`·`PAGE_DISPLAYED`·`UNKNOWN`), `DigImage`(`index` 0부터·`url`·`cdnHost`·`referer`·`fallbackUrl`·`fallbackCdnHost`), `ExtractedEpisode`, `SiteWorkItem`/`WorkList`, `SiteEpisodeItem`/`EpisodeList`, `DynamicDomCollector`·`DynamicCollectRequest`·`DynamicCollectResult`.
- `core/parser/SiteOrigins.kt` — `SiteIds`, `SiteOriginSource`, `ApiSettingsOrigins`(호출 시점 `ApiSettings.cookOrigin()`·`kmanaOrigin()`·`marumaruOrigin()`), 테스트용 `MutableSiteOrigins`.
- `core/parser/PageFetcher.kt` — `PageFetcher`·`FetchOutcome`·`OkHttpPageFetcher`(OkHttp + `CookieBridge` + `RetryPolicy.viewer()` 3회·300→800ms + `ErrorClassifier` + 2MiB 상한 + `Retry-After`), `SiteHttp`(origin 정규화·rewrite·absolute·UA 상수).
- `core/parser/ConfigJs.kt` — `ConfigJs`(`dnsSrc`·`dnsSrc2`·`dnsSrc3`·`cdnFallbackFor`), `ConfigJsParser`(export const/const, 주석 무시, 프로토콜 상대 → 절대, https 외·사설/로컬/비정상 호스트 거부), `SiteConfigCache`(origin+`ApiSettings.originRevision()` 키, origin 변경 시 즉시 무효, TTL 10분), `loadOrThrow`(`CONFIG_MISSING`/HTTP 오류 분류).
- `core/parser/FamilyParserSupport.kt` — `ScriptVars`·`FamilyHtml`(const 파싱·목록 분리·파일명/확장자·링크·제목·meta·prev/next·`ComicSiteSourceRegistry` 정적 이미지), `CookManaUrlBuilder`(`folder3` → `{dnsSrc2}/kr{folder3}/{파일명}` 슬래시 정리 · `folder2`/`folder`/기본 경로), `KmanaUrlBuilder`(`dealSrc` 그대로: `folder2` → `{dnsSrc2}/kr/{folder2첫조각}/{parentId}/{id}/{파일}` + `dnsSrc3` 폴백, `folder` → `image_pst-123`, 기본 `toon_pst-123`).
- `core/parser/CookManaSiteParser.kt` — API/JSON(`/api/detail/{id}` → `data.urls`·`folder3`·`folder2`·`folder`·`prev`·`next`·`title`·`parentTitle`, `API_COUNT`) → 정적 HTML(임베드 스크립트·범용 `<img>`) → WebView DOM. `listEpisodes`: 실측 `/api/detail-paging/{parentId}` → `{origin}/detail/{id}` 목록. `listWorks`: 실측 전까지 `UNSUPPORTED_SITE / WORKS_UNSUPPORTED`.
- `core/parser/KmanaSiteParser.kt` — 실측 HTML `const id/parentId/parentTitle/folder/folder2/urls/toonTitle` + `mDetailRouteSwitch` prev/next + `config.js` `dealSrc` 조립(`PAGE_DISPLAYED`) → WebView DOM. API 경로를 하드코딩하지 않는다. `listEpisodes`: 작품 페이지(`/episode/{parentId}/1/1`)의 `/detail/{parentId}/{id}` 링크 파싱.
- `core/parser/MarumaruSpaParser.kt`·`MarumaruDomParser.kt` — 정적 HTML(임베드 JSON·`\/` 이스케이프·`/webtoon/{작품ID}/{회차ID}/…webp`·`data-src`) → 페이지 스크립트의 `/api/...` 후보(같은 사이트·이미지/회차 키워드만, 실측 전 하드코딩 없음) → WebView DOM(경로 접두사 `/webtoon/{작품ID}/{회차ID}/` 전달). 차단 표식은 즉시 `suggestsBrowser` 실패. `listWorks`/`listEpisodes`는 `UNSUPPORTED_SITE`.
- `core/parser/EphemeralWebViewDomCollector.kt` — `DynamicDomCollector` core 참고 구현. `applicationContext`만 보관, 호출 안에서만 `WebView` 생성, `finally`에서 `stopLoading()` → 부모 `removeView` → `removeJavascriptInterface` → `destroy()`, 60초 상한, 차단 문구는 `Blocked`, 스크롤 40회·정착 2회.
- `core/parser/SiteParserRegistry.kt` — 주소별 파서 선택, 호출 시점 `ParserContext` 생성(origin 매번 읽기), `listWorks`/`listEpisodes`/`extractImageUrls`/`resolvePageUrl`, 기본 3사 파서, `extractImageUrlsBlocking`.
- `core/dig/DigQueueModels.kt` — `DigItemState`, `DomainChangeNotice`, `StorageShortfall`, `MissingImagesReport`, `DigQueueItem`(스펙 필드 + `missingPageNumbers` 편의), `DigQueueSnapshot`, `DigQueueEvent`(`DomainChanged`·`StorageBlocked`·`MissingReported`·`BrowserRequired`·`ItemFinished`·`RestoreWarning`), `DigEnqueueRequest`, `SkippedReason`/`EnqueueSkipped`/`EnqueueResult`, `StorageSpaceChecker`(Android `StatFs` 구현 포함).
- `core/dig/DigDownloadQueue.kt` — `snapshot: StateFlow<DigQueueSnapshot>`·`events: SharedFlow<DigQueueEvent>`, `enqueue(requests)`·`pause`·`resume`·`cancel`·`retry`·`retryMissing`·`remove`·`reportImageDecodeFailure`·`setChapterConcurrency`·`item`·`awaitIdle`·`close`.
  - 회차 동시성 기본 2(1~3), 이미지 동시성 기본 3(2~3) — `hostConcurrency`로도 전달. 이미지는 `DownloadEngine`(기본 `RetryPolicy.download()`) + `ErrorClassifier`가 받는다.
  - `filesDir/downloaded_chapters/{해시}.partial/{001.ext, progress.json}` → 완료 시 `meta.json`(형식 3: 기존 v2 필드 + `collectedAtMillis`·`sourceUrls`·`originalUrl`·`cdnHosts`·`expectedCount`·`expectedCountSource`·`parserId`)를 쓰고 `{해시}/`로 원자적 교체. 기존 `ChapterDownloadStore`가 그대로 읽는다.
  - 검증 지점: 매 장 검증 후 `progress.json` 원자적 갱신, 재시작 시 검증 파일(존재·크기·매직바이트·URL 일치) 건너뛰고 누락·손상·목록 변경분만 다운로드. `progress.json`이 없으면 파일 이름·매직바이트로 재구성.
  - 장 수 대조: `expected(API_COUNT/PAGE_DISPLAYED) × collected × verified` → `missingIndices`(0부터)·`MissingImagesReport`·`MissingReported` 이벤트. 부분은 `PARTIAL`, 미수집은 `FAILED`, 완료만 `COMPLETED`.
  - 429는 `suggestedWaitMs`(`Retry-After`, 최대 300초)만큼 `WAITING_RETRY`(슬롯 해제·`waitUntilMillis`) 뒤 회차 재시도 최대 3회. `dnsSrc2→dnsSrc3` 폴백은 연결/시간 초과/5xx만 장당 1회(429·403·캡차·Cloudflare는 폴백 않음). 401/403/캡차/Cloudflare는 `NEEDS_BROWSER` + `BrowserChallenge`.
  - 시작 전 저장 공간 체크(`expectedImages × 1.5MB + max(20MB, 10%)`), 부족 시 `PAUSED` + `StorageBlocked` + 큐 일시정지, `resume()`으로 재개.
  - `queue_v1.json` 원자적 영속(임시 파일 → rename), 깨진 JSON은 `queue_v1.json.broken-*`로 백업 후 빈 큐 + `restoreWarning`. 중단(`EXTRACTING`/`DOWNLOADING`/`WAITING_RETRY`)은 `QUEUED`로 되살려 이어받는다. 중복 회차는 `EnqueueSkipped`(`DUPLICATE_IN_QUEUE`/`ALREADY_COMPLETED`)로 건너뛴다.
  - 도메인 변경: 항목의 `originAtEnqueue`와 현재 파서 origin이 다르면 `DomainChanged`(`DomainChangeNotice`)를 내고 새 origin으로 주소를 다시 해석해 추출부터 한다(완료 폴더는 그대로).
- `localapi/ApiSettings.java` — 기존 시그니처 유지, `cookOrigin()` 공개 + `kmanaOrigin()`·`marumaruOrigin()`·`originRevision()`(AtomicLong, `init`·`saveTargetOrigin`·`importAddresses`에서 origin 변경 시 +1)만 추가.
- `core/ComicExtractor.kt` — `siteParsers: SiteParserRegistry = SiteParserRegistry.default()` 생성자 인자 추가. P1 파서가 맞으면 `extractImageUrls`를 부르고 `ParseOutcome.Failure`를 `ComicExtractException(message, viewerError)`로 옮긴다(PageFetcher가 이미 `RetryPolicy.viewer()`로 재시도하므로 바깥 루프의 이중 재시도 없음). 기존 경로·메시지·테스트 불변.
- 테스트(신규 6파일 81건): `ConfigJsTest`(13), `CookKmanaParserTest`(21), `MarumaruParserTest`(15), `ApiSettingsBindingTest`(5), `WebViewCollectorContractTest`(4), `DigDownloadQueueTest`(23). `core/LocalHttpServer.kt`에는 경로별 이미지/페이지 상태·503 횟수·Content-Type 설정만 추가(기본 동작 불변).

## Files

- 신규: `core/parser/{SiteParser,SiteOrigins,PageFetcher,ConfigJs,FamilyParserSupport,CookManaSiteParser,KmanaSiteParser,MarumaruDomParser,MarumaruSpaParser,EphemeralWebViewDomCollector,SiteParserRegistry}.kt`, `core/dig/{DigQueueModels,DigQueueJson,DigDownloadQueue}.kt`
- 신규 테스트: `app/src/test/.../core/parser/{ParserTestSupport,ConfigJsTest,CookKmanaParserTest,MarumaruParserTest,ApiSettingsBindingTest,WebViewCollectorContractTest}.kt`, `app/src/test/.../core/dig/DigDownloadQueueTest.kt`
- 수정: `localapi/ApiSettings.java`, `core/ComicExtractor.kt`, `app/src/test/.../core/LocalHttpServer.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `ui/`, `AI/specs/P1_IMAGE_DIGGING_PARSER.md`, `ui/i18n/Strings.kt`, `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `ui/`·`AI/specs/P1_IMAGE_DIGGING_PARSER.md` 수정 금지, `UiStrings` 항목 추가 금지
- `build.gradle.kts`·워크플로·매니페스트·서명·`applicationId` 수정 금지, 새 권한·라이브러리 없음
- 실측되지 않은 API 경로·DOM 셀렉터·필드 이름 하드코딩 금지 — kmana API 경로, 마루마루 API 경로, 작품 목록 셀렉터는 확인 전이라 쓰지 않는다(`UNSUPPORTED_SITE`)
- 캡차·Cloudflare 자동 우회 금지, Firecrawl 경로 변경 금지
- `BackupEngine` v1 허용 목록·스키마 변경 금지(큐·부분 다운로드는 백업하지 않는다)
- 자동 병합 금지(PR 단계 APK 없음 — `main` 병합 뒤 최종 APK 1회)

## Acceptance Criteria

- [x] `SiteParser` 3함수·3사 파서 분리, 호출 시점 `ApiSettings` origin·`config.js` CDN 추적(하드코딩 0건 — 도메인 변경 테스트 통과)
- [x] 쿡마나 `data.urls` 분해·`folder3` 슬래시 정리·`dnsSrc2`+`dnsSrc3` 폴백, `detail-paging` 회차 목록
- [x] kmana 실측 HTML `dealSrc(url, folder, folder2)` 인자 대응(`folder2`/`folder`/기본)·`dnsSrc2→dnsSrc3` 폴백·prev/next·작품 페이지 링크 회차 목록
- [x] 마루마루 정적 HTML → API/JSON(스크립트가 부른 경로가 보일 때) → WebView DOM 폴백, 경로 접두사 전달·차단 감지, 8장+스크롤 계약(수집기 인터페이스·core 참고 구현)
- [x] WebView 정리 계약(`stopLoading`·`removeView`·`removeJavascriptInterface`·`destroy`, Activity/WebView 필드 없음) 컴파일 클래스 테스트로 고정
- [x] 차단/캡차 → `ViewerError.suggestsBrowser`, 429 `suggestedWaitMs`·최대 5분, 403/404 즉시 실패(재시도 없음), `PageFetcher` 3회 재시도(300→800ms)
- [x] 큐: 회차 동시성 2(1~3)·이미지 동시성 3(2~3) 상한, 중복 스킵, `queue_v1.json` 영속·재시작 복원, `pause`/`resume`/`cancel`/`retry`/`remove`
- [x] 부분 실패 복구: `.partial/progress.json` 검증 지점, 재시작 시 정상 파일 재다운로드 0·누락/손상/목록 변경분만 재다운로드, `progress.json` 없으면 파일·매직바이트로 재구성, `reportImageDecodeFailure`로 손상 장 1장만 재다운로드
- [x] 부분 회차는 `PARTIAL`이고 최종 폴더·`ChapterDownloadStore.isDownloaded`·`downloadedList`에 넣지 않는다. 완료 시 형식 3 `meta.json`을 쓰고 기존 `ChapterDownloadStore.loadDownloadedChapter`가 그대로 읽는다
- [x] 장 수 대조: `expected×collected×verified` → `missingIndices`(0부터)·`missingPageNumbers`·`MissingImagesReport`·`MissingReported` 이벤트, `retryMissing`으로 빠진 장만 재시도
- [x] 429는 엔진·큐 모두 `Retry-After`(최대 300초)를 지키고 회차 재시도 최대 3회 후 `FAILED`/`PARTIAL` + `error.retryable=true`, 폴백 거부
- [x] `dnsSrc2→dnsSrc3` 폴백 장당 1회(5xx/연결/시간 초과만), 403 차단·429는 폴백 없음
- [x] 저장 공간 부족 시 시작 전 `PAUSED` + `StorageBlocked` + 큐 일시정지, 공간 확보 후 `resume()` 완료
- [x] 도메인 변경 시 `DomainChangeNotice`/`DomainChanged` 이벤트 발행 + 새 origin에서 추출·완료
- [x] `gradle --offline testDebugUnitTest assembleDebug --max-workers=1` **834건 통과(실패 0, 오류 0, 84 스위트)** · `assembleDebug` 성공(13,010,471 bytes debug APK)
- [x] PR CI(`Unit test core` + `assembleDebug` + 고정 서명 지문) 통과·검수·`main` 병합 — PR #30 CI `assembleDebug` success(2m42s) · `main` `a47e2ed` Build APK CI success(run `50692055519`) · 서명 SHA-256 `203f025e…02fc9` 일치
- [ ] 실기기: 쿡마나/kmana/마루마루 실제 회차 열기·WebView 폴백·큐 부분 완료 화면 확인(에뮬레이터 없음 — 까바 `ui/dig/` 연결 후)

## Test Result

- 로컬: `GRADLE_USER_HOME=/workspace/tools/gradle-home ANDROID_USER_HOME=/workspace/.android JAVA_HOME=/workspace/tools/jdk PATH=/workspace/tools/jdk/bin:$PATH /workspace/tools/gradle-8.9/bin/gradle --offline testDebugUnitTest assembleDebug --max-workers=1` → **834 tests, 0 failed, 0 errors (84 suites)** — 기존 753 + 신규 81
- 신규 테스트: `ConfigJsTest` 13 · `CookKmanaParserTest` 21 · `MarumaruParserTest` 15 · `ApiSettingsBindingTest` 5 · `WebViewCollectorContractTest` 4 · `DigDownloadQueueTest` 23
- `assembleDebug` 성공 — `app/build/outputs/apk/debug/app-debug.apk` 13,010,471 bytes
- 실측 픽스처: `kmana10.net/js/config.js`·`detail/1/252` HTML, `cookmana.com/api/detail/1836471` JSON·`config.js`(2026-12-21 확인). 마루마루는 실측 API 경로가 없어 픽스처 HTML/JSON으로 계약만 고정했다.

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** 파서·큐·모델은 순수 Kotlin(문자열·불변 데이터·OkHttp)이다. `EphemeralWebViewDomCollector`는 `applicationContext`만 필드에 둔다(Activity 참조 0건 — 컴파일 클래스 검사). |
| WebView 정리 | `EphemeralWebViewDomCollector`는 호출 안에서만 `WebView`를 만들고 `finally`에서 `stopLoading()` → 부모 `removeView` → `removeJavascriptInterface` → `destroy()`. WebView 필드·정적 보관 0건(컴파일 클래스 검사). 코루틴 취소 시 `Cancelled` 반환 후 `finally` 실행. |
| 코루틴·스코프 | 파서는 `suspend` 함수만 제공하고 상태 없는 `SiteConfigCache`·`SiteParserRegistry` 싱글턴만 공유한다. 큐는 생성자로 받은 `scope`(기본 `SupervisorJob()+Dispatchers.IO`)만 쓰며, `close()`가 작업·스코프를 정리한다. 전역 `GlobalScope`·새 스레드 없음. |
| 스트림·파일 | `PageFetcher`는 `response.use {}`로 닫고 2MiB 상한. 큐의 이미지는 `DownloadEngine`이 파일로 스트리밍하고 `.tmp` → rename, 실패·취소 시 `.tmp` 삭제. `progress.json`·`queue_v1.json`·`meta.json`은 임시 파일에 쓰고 rename한다. |
| Bitmap | 이미지 Bitmap을 직접 만들지 않는다(큐는 파일만, WebView 수집은 DOM 문자열만). |
| 정적 상태 | `SiteParserRegistry.DEFAULT`(lazy, Context·WebView 없음)와 파서 상수뿐. 가변 정적 상태·리스너 없음. `ApiSettings.ORIGIN_REVISION`은 `AtomicLong` 하나. |
| 상태 정리 | 큐 항목은 `remove`/`close`로 정리되고, `waitJobs`·`active`는 종료·취소 시 `remove`한다. 스냅샷은 불변 리스트를 새로 발행한다. |
| 결론 | **새 누수 요인 0건** |

## P1 core 공개 API (까바 `ui/dig/` 연결용 — 스펙 §4.2 계약)

```kotlin
// core/parser — 3사 통합 파서(스펙 §1.1)
interface SiteParser {
    val id: String; val displayName: String; val siteTargetKey: String
    fun canHandle(url: String): Boolean
    suspend fun listWorks(listUrl: String, ctx: ParserContext): ParseOutcome<WorkList>
    suspend fun listEpisodes(workUrl: String, ctx: ParserContext): ParseOutcome<EpisodeList>
    suspend fun extractImageUrls(episodeUrl: String, ctx: ParserContext): ParseOutcome<ExtractedEpisode>
}
data class ParserContext(val fetcher: PageFetcher, val dom: DynamicDomCollector? = null, val origin: String, val configCache: SiteConfigCache = SiteConfigCache())
sealed interface ParseOutcome<out T> { data class Success<T>(val value: T, val stage: ExtractionStage); data class Failure(val error: ViewerError) }
enum class ExtractionStage { STATIC_HTML, API_JSON, DYNAMIC_WEBVIEW }
enum class CountSource { API_COUNT, PAGE_DISPLAYED, UNKNOWN }
data class DigImage(val index: Int, val url: String, val cdnHost: String? = null, val referer: String? = null, val fallbackUrl: String? = null, val fallbackCdnHost: String? = null)
data class ExtractedEpisode(val pageUrl: String, val title: String?, val workId: String?, val episodeId: String?, val images: List<DigImage>, val expectedCount: Int?, val expectedCountSource: CountSource, val prevUrl: String? = null, val nextUrl: String? = null, val cdnHosts: List<String> = emptyList(), val seriesTitle: String? = null, val seriesKey: String? = null)
interface DynamicDomCollector { suspend fun collect(request: DynamicCollectRequest): DynamicCollectResult }
class SiteParserRegistry { val parsers: List<SiteParser>; fun parserFor(url: String): SiteParser?; fun parserById(id: String): SiteParser?; suspend fun extractImageUrls(url: String): ParseOutcome<ExtractedEpisode>; suspend fun listEpisodes(url: String): ParseOutcome<EpisodeList>; suspend fun listWorks(url: String): ParseOutcome<WorkList>; companion object { fun default(): SiteParserRegistry; fun defaultParsers(origins: SiteOriginSource = ApiSettingsOrigins): List<SiteParser>; fun create(origins: SiteOriginSource, fetcher: PageFetcher, dom: DynamicDomCollector? = null, configCache: SiteConfigCache = SiteConfigCache()): SiteParserRegistry } }
class EphemeralWebViewDomCollector(context: Context) : DynamicDomCollector   // core 참고 구현(그대로 쓰거나 ui/dig에서 교체)

// core/dig — 영속 다운로드 큐(스펙 §4.2)
class DigDownloadQueue(
    context: Context, parsers: SiteParserRegistry = SiteParserRegistry.default(),
    engine: DownloadEngine = DownloadEngine(retryPolicy = RetryPolicy.download()), scope: CoroutineScope = ...
)   // 또는 (chaptersDir, stateDir, parsers, engine, scope, chapterConcurrency=2, imageConcurrency=3, spaceChecker, ...)
{
    val snapshot: StateFlow<DigQueueSnapshot>; val events: SharedFlow<DigQueueEvent>
    fun enqueue(requests: List<DigEnqueueRequest>): EnqueueResult
    fun pause(); fun resume(); fun cancel(url: String); fun retry(url: String): Boolean
    fun retryMissing(url: String): Boolean; fun remove(url: String): Boolean
    fun reportImageDecodeFailure(url: String, index: Int): Boolean   // index 0부터
    fun setChapterConcurrency(value: Int); fun item(urlOrId: String): DigQueueItem?
    suspend fun awaitIdle(timeoutMillis: Long = 30_000L): Boolean; fun close()
}
data class DigEnqueueRequest(val url: String, val title: String? = null, val seriesTitle: String? = null, val parserId: String? = null, val images: List<DigImage>? = null, val expectedCount: Int? = null, val expectedCountSource: CountSource = CountSource.UNKNOWN, val prevUrl: String? = null, val nextUrl: String? = null, val workId: String? = null, val episodeId: String? = null, val chapter: ComicChapter? = null)
// DigItemState(QUEUED·EXTRACTING·DOWNLOADING·WAITING_RETRY·PARTIAL·COMPLETED·FAILED·NEEDS_BROWSER·PAUSED·CANCELLED)
// DigQueueItem(스펙 필드 + missingPageNumbers · expectedCountSource · originAtEnqueue · storageShortfall)
// DigQueueEvent: DomainChanged / StorageBlocked / MissingReported / BrowserRequired / ItemFinished / RestoreWarning
```

- `DigQueueItem.missingIndices`는 **0부터**(`DigImage.index`와 같은 셈)이고, 화면에 “누락 장: 3, 7, 12”로 보여 줄 **1부터의 페이지 번호**는 `missingPageNumbers`를 쓰면 된다.
- `DigDownloadQueue(context)` 기본 생성자는 `filesDir/downloaded_chapters`·`filesDir/download_queue`와 `StorageSpaceChecker.android()`(StatFs)를 쓴다. 완료 폴더는 기존 `ChapterDownloadStore` 해시 폴더와 같아 `loadDownloadedChapter(url)`·`isDownloaded(url)`이 그대로 동작한다.
- `ui/dig/`에서는 `DownloadCenter`에 `val digQueue: DigDownloadQueue`·`val siteParsers: SiteParserRegistry`를 노출하고, `queue.snapshot`/`queue.events`를 구독하면 된다. 도메인 변경은 `ApiSettings`(`originRevision()`·변경된 origin)를 큐가 `DomainChanged`로 발행한다.
- `ComicExtractor`는 P1 파서가 맞으면 `extractImageUrls`를 먼저 쓴다(기존 호출·화면 변화 없음). `ApiSettings.cookOrigin()`·`kmanaOrigin()`·`marumaruOrigin()`·`originRevision()`은 읽기 전용 공개 헬퍼로 추가됐다.

## Final Result

- **PR**: [#30](https://github.com/narcionv-dev/comic-viewer-android/pull/30) — `feat/p1-core-parsers` → `main` (PR CI `assembleDebug` success 2m42s)
- **커밋**: 브랜치 `6aa60f4161a2ba90d60b7de9f21f36916faab180` → `main` 병합 커밋 `a47e2ed078ba807a9ccbaa27d4a4be98a1923e9e` (2026-12-21, merge commit)
- **main CI**: `Build APK` run `50692055519` success — `Unit test core` 성공 · `Build debug APK` 성공 · `Verify APK signing certificate` ✅ 고정 키 지문 일치 `203f025e988d96701d379bafb4e70d65a903b6e12006d8ce5407fe4015c02fc9`(V2 서명 `CN=kkabi, O=kkabi, C=KR`)
- **로컬 검증**: `testDebugUnitTest` 834/834 통과(실패 0, 오류 0, 84 스위트, 신규 81건) · `assembleDebug` 성공(13,010,471 bytes debug APK)
- **남은 것**: 실기기 확인(까바 `ui/dig/` 연결 후 최종 APK) · 마루마루 실측 API 경로 확인 전까지 `UNSUPPORTED_SITE`·스크롤 DOM 폴백

---

## Task (2026-12-21) — P1 3사 통합 파서·영속 큐 확정 스펙 최신화 (`docs/p1-3site-parser-spec`)

- 기준: `main` `a7d333ac`(PR #28 병합 = P0-0~P0-3 완결본) → 브랜치 `docs/p1-3site-parser-spec` (**자동 병합 금지**)
- 범위: **문서만** — `AI/specs/P1_IMAGE_DIGGING_PARSER.md` 최신화, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md` 수정. `app/` 소스·`core/`·`ui/`·`localapi/`·Gradle·CI·매니페스트·`AI/MAP.md`·`pr12.diff` 무수정.
- 협업: 까비(상대 측)가 `feat/p1-core-parsers`에서 `core/`를 병렬 진행 중 → 충돌 방지를 위해 코드 파일은 하나도 건드리지 않는다.
- 자료: `민균의 Notion` → 「클릭뷰어 개선방안 고민」(`43c000b8-83c8-80c5-b754-ee15bf93e627`)의 `[까비]` P1 3사 통합 파서 확정 스펙 보완(`kmana10.net` 실측 포함), `[Cue]` 추가 개선안 — 부분 실패 복구와 오프라인 무결성, `[까비]` P1 역할 분담(`core/` = 까비, `ui/` = 까바).

## Goal

- 기존 `[Muse]` 원문과 `0ec8a8b` 교차 검증/3단 추출 분석은 보존하고, 그 아래에 P0 완결 기준(`a7d333ac` — `ViewerError`·`ErrorUiModel`·`FirecrawlConsent`·`BackupEngine` 반영)에 맞춘 **P1 확정 스펙**을 붙인다.
- 까비 `core/` 구현과 까바 `ui/` 연결이 같은 문서를 기준으로 병렬 진행되도록 `SiteParser` 3함수·3사 실측 구조·영속 다운로드 큐·부분 실패 복구·`core/`↔`ui/` 계약을 확정한다.

## Requirements

1. **3사 통합 `SiteParser` 구조** — `쿡마나` · `kmana` · `마루마루`. `kmana10.net/detail/1/252` 실측 `config.js`(`dnsSrc`·`dnsSrc2`·`dnsSrc3`, 오류 시 `dnsSrc2 → dnsSrc3` 폴백)과 `detail.js` `dealSrc(url, folder, folder2)` 구조 반영. `ApiSettings` 주소 4개(`SITE`·`NOVEL`·`COOK`·`K`)와 `{도메인}/js/config.js` CDN을 호출 시점에 추적(하드코딩 금지, 도메인 변경 시 파서·CDN 동시 추적).
2. **3단 다각도 추출 폴백** — 정적 HTML → API/JSON → 동적 WebView 스크롤 DOM(`destroy()` 즉시 정리). Cloudflare·캡차는 `P0-2` `suggestsBrowser`(`ViewerError`) + `CookieBridge` 세션 연동, 자동 우회 없음.
3. **공통 영속 다운로드 큐 & 부분 실패 복구** — 회차 동시성 2~3 제한(이미지 엔진 전역 8·호스트 4와 분리), 시작 전 저장 공간 체크(`StatFs`), 회차별 검증된 이미지 지점(`.partial`/`progress.json`) 저장·누락분 이어받기, 429 `suggestedWaitMs` 준수·재시도 상한, 수집 장 수 대조 및 누락 장 보고, 부분 회차는 완료로 표시하지 않음.
4. **`core/` ↔ `ui/` 인터페이스 계약** — 진행률·큐 상태(`DigQueueSnapshot`/`DigQueueItem`), 누락 장 재시도(`retryMissing`), 도메인 변경 안내(`DomainChangeNotice`), P0-2 `ErrorUiModel`/`ViewerErrorCard` 연동, `UiStrings`·`BackupEngine` v1 무수정.

## Files

- 수정: `AI/specs/P1_IMAGE_DIGGING_PARSER.md`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`
- 무변경 확인: `app/` 아래 모든 소스(`core/`·`ui/`·`localapi/`·`download/`), `AI/MAP.md`, `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- 코드 파일(`app/`, `localapi/`, `core/`, `ui/`)·Gradle/CI/매니페스트 수정 금지
- `UiStrings` 항목 추가 금지, `BackupEngine` v1 스키마 변경 금지
- 실측되지 않은 API 경로·DOM 셀렉터 하드코딩 금지
- 자동 병합 금지

## Acceptance Criteria

- [x] `AI/specs/P1_IMAGE_DIGGING_PARSER.md`에 `[Muse]` 원문 + `0ec8a8b` 분석 보존, 그 아래 P1 확정 스펙(3사 `SiteParser`·3단 폴백·영속 큐·부분 실패 복구·`core/`↔`ui/` 계약) 추가
- [x] `kmana10.net` 실측(`config.js` `dnsSrc`/`dnsSrc2`/`dnsSrc3` · `detail.js` `dealSrc`)과 `ApiSettings` 도메인 4개 추적 규칙 명시
- [x] `[Cue]` 부분 실패 복구(검증 지점 저장·누락분 이어받기·부분 완료 표시 금지·429 대기 준수·손상 파일만 재다운로드) 반영
- [x] P0 완결 기준(`a7d333ac`)의 `ViewerError`·`ErrorUiModel`·`FirecrawlConsent`·`BackupEngine` 연계 명시
- [x] 문서 3개 파일만 변경(코드 변경 0줄)
- [ ] PR CI 통과·검수·`main` 병합(까비)

## Test Result

- 문서 전용 변경이라 코드·테스트·APK에 영향 없음. Gradle 테스트/빌드는 실행하지 않았다.
- `git diff --stat`로 수정 파일이 `AI/specs/P1_IMAGE_DIGGING_PARSER.md`·`AI/CURRENT_TASK.md`·`AI/CHANGELOG.md` 3개뿐임을 확인.

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** 마크다운 문서 3개만 수정, 실행 코드 변경 0줄 |
| WebView/Bitmap·코루틴·스트림 | **변경 없음.** 스펙에 WebView 즉시 `destroy()`·호출 안에서만 생성 규칙을 명시 |
| 결론 | **새 누수 요인 0건** |

## Final Result

- **PR**: [#29](https://github.com/narcionv-dev/comic-viewer-android/pull/29) — `docs/p1-3site-parser-spec` → `main` (**자동 병합하지 않음**)
- **브랜치**: `docs/p1-3site-parser-spec` (기준 `main` `a7d333ac`) · **커밋**: `41afac7`(스펙·문서 최신화) + 이 Final Result 문서 커밋
- **로컬 검증**: 문서 전용(코드 변경 0줄) — `git diff --stat` 3 files, 535 insertions, 0 deletions
- **남은 것**: PR CI·검수·`main` 병합(까비, 자동 병합 금지) → 이후 P1-parser-core / P1-queue-core / P1-dig-ui 순 구현

---

## Task (2026-12-21) — P0-2 오류 안내·재시도 UI (`feat/p0-2-error-ui`)

- 기준: `main` `d57a693`(PR #27 `P0-2 core/` 병합본) → 브랜치 `feat/p0-2-error-ui` (**자동 병합 금지**)
- 범위: **`ui/` 오류 원인별 안내 · 재시도 · 브라우저로 열기 · 진단 요약 복사 + 단위 테스트 + AI 문서.**
  `core/`(`core/error/`·`core/backup/`)·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정.
- 협업: 까비가 만든 P0-2 `core/error/` 공개 API(`ViewerError`·`ViewerErrorCategory`·`ViewerErrorScope`·`ErrorClassifier`·`ErrorSanitizer`, `ComicExtractException.viewerError`·`NovelExtractException.viewerError`·`DownloadIssue.viewerError`)를 그대로 위에 붙인다.

## Goal

- 실패를 문자열 하나로 보여 주지 않고 **원인 분류(9종) × 진단 범위(2종)** 에 맞는 한국어 제목·원인 설명·추천 행동을 보여 준다.
- `retryable == true`일 때 「다시 시도」 버튼, `suggestedWaitMs > 0`일 때 "약 N초 후 재시도 권장" 안내를 함께 보여 준다.
- `suggestsBrowser == true || isBlocked == true`(Cloudflare·캡차·로그인·429 등)일 때 「브라우저로 열기」 버튼을 띄워 기존 브라우저 창 흐름으로 안전한 http(s) 주소만 연다.
- 「진단 요약 복사」로 `safeSummary` + `category`/`causeCode`/`httpStatus`/`host`/`scope`를 클립보드에 복사한다.

## Requirements

- `ui/error/ErrorUiModel.kt`(신규) — 순수 Kotlin `ErrorUiModel`·`ErrorUi`(문구 선택, `showRetry`/`showBrowser`/`showCopy`, `retryWaitText`, `safeBrowserUrl`(기존 `BrowserUrl` 검증 재사용), `diagnostics`, `withWaitHint`, `viewerErrorOf`/`viewerErrorOfMessage`, `downloadFailureMessage`).
- `ui/i18n/ErrorUiStrings.kt`(신규) — 한국어 오류 안내 문구·9종×2종 문구 표·진단 요약 형식. `UiStrings` 무수정(255 인자 한도 유지).
- `ui/components/ViewerErrorCard.kt`(신규) — 원인별 제목·설명·추천 행동·대기 안내·행동 버튼(재시도/브라우저로 열기/진단 요약 복사/닫기), 홈용·뷰어 HUD용(`dark`) 스타일.
- 연결: `ReaderUiState`·`ReaderViewModel`·`NovelUiState`·`NovelViewModel`(errorInfo, `retryFailed`), `HomeScreen`, `NovelHome`, `ReaderScreen`, `NovelReaderScreen`, `NeedsBrowserHint`·`NeedsBrowserCard`(진단 요약 복사), 이미지 저장 실패 알림의 권장 대기 안내.
- 테스트: `ui/error/ErrorUiModelTest.kt`(신규 28건) — 9종×2종 문구, 재시도·브라우저·대기 포맷, `safeSummary` 진단 복사·토큰 마스킹, `http(s)` 검증, 예외·다운로드 결과 연결, Compose/ViewModel 컴파일 계약.

## Files

- 신규: `ui/error/ErrorUiModel.kt`, `ui/i18n/ErrorUiStrings.kt`, `ui/components/ViewerErrorCard.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/ui/error/ErrorUiModelTest.kt`
- 수정: `ui/ReaderUiState.kt`, `ui/ReaderViewModel.kt`, `ui/home/HomeScreen.kt`, `ui/novel/NovelViewModel.kt`, `ui/novel/NovelHome.kt`, `ui/novel/NovelReaderScreen.kt`, `ui/viewer/ReaderScreen.kt`, `ui/viewer/NeedsBrowserHint.kt`, `ui/components/NeedsBrowserCard.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `core/`, `ui/i18n/Strings.kt`, `app/build.gradle.kts`, `.github/workflows/build-apk.yml`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `core/`(`core/error/`·`core/backup/`)·`UiStrings` 무수정, 새 권한·라이브러리 도입 금지
- 기존 예외 메시지 문장·`DownloadState`·`DownloadResult` 공개 시그니처 변경 금지
- 자동 병합 금지

## Acceptance Criteria

- [x] 원인 9종 × 범위 2종 한국어 제목·원인 설명·추천 행동 + 단위 테스트로 고정
- [x] `retryable == true` 재시도 버튼, `suggestedWaitMs > 0` 대기 안내("약 N초 후 재시도 권장")
- [x] `suggestsBrowser || isBlocked` 「브라우저로 열기」 버튼, `http(s)` 안전 검증(기존 `BrowserUrl` 재사용)
- [x] 「진단 요약 복사」 — `safeSummary`·`category`·`causeCode`·`httpStatus`·`host`·`scope`, 토큰 추가 마스킹
- [x] `UiStrings`·`core/`·빌드·워크플로·매니페스트·strings.xml·pr12.diff 무수정, 새 권한·라이브러리 없음
- [x] `testDebugUnitTest` **753건 통과(실패 0, 78 스위트)** — 기존 725 + 신규 28 · `assembleDebug` 성공
- [ ] PR CI 통과·검수·`main` 병합(까비) · 실기기 확인(에뮬레이터 없음)

## Test Result

- 로컬: `/workspace/toolchain/g.sh --offline testDebugUnitTest --max-workers=1` → **753 tests, 0 failed, 0 errors (78 suites)**
- 신규 `ui/error/ErrorUiModelTest.kt` 28건
- `/workspace/toolchain/g.sh --offline assembleDebug --max-workers=1` 성공 — `app/build/outputs/apk/debug/app-debug.apk` 12,925,592 bytes

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `ErrorUiModel`·`ErrorUi`·`ErrorUiStrings`는 순수 Kotlin(불변 데이터·문자열·enum)이며 Activity·View·Context를 참조하지 않는다(컴파일 계약 테스트로 `Landroid/app/Activity;` 0건 확인). 화면의 클립보드 접근은 `LocalClipboardManager`를 컴포지션에서 그때그때 읽고 필드에 저장하지 않는다 |
| 코루틴·스코프 | 새 `CoroutineScope`·스레드·타이머 없음. `GlobalScope` 0건(컴파일 계약 테스트). 재시도는 기존 버튼 콜백이 기존 ViewModel 동작을 부를 뿐 새 코루틴을 만들지 않는다 |
| 스트림·파일 | 오류 UI 경로에서 파일·네트워크 스트림을 열지 않는다. 클립보드에는 가려진 짧은 문자열만 쓴다 |
| WebView/Bitmap | 오류 카드에 WebView·Bitmap 없음. 「브라우저로 열기」는 앱이 이미 소유한 `BrowserState`·`BrowserWindow`를 재사용하고 새 WebView를 만들지 않는다 |
| 정적 상태 | `ErrorUi`는 상태 없는 객체, `ErrorUiStrings`는 `const`/읽기 전용 `mapOf`뿐. 가변 정적 상태·리스너·콜백 보관 없음 |
| 화면 상태 정리 | `ReaderScreen`의 `readerError`·`readerErrorDetail`은 새 화 로드·닫기·성공 시 지워지고, `ReaderViewModel`·`NovelViewModel`의 `errorInfo`는 로드 시작·성공·`clearError`·`dismissFailure`에서 지워진다. `NovelViewModel`은 기존 `viewModelScope`만 쓴다 |
| 결론 | **새 누수 요인 0건** |

## Final Result

- **PR**: [#28](https://github.com/narcionv-dev/comic-viewer-android/pull/28) — `feat/p0-2-error-ui` → `main` (**자동 병합 금지**)
- **브랜치**: `feat/p0-2-error-ui` (기준 `main` `d57a693`) · **커밋**: `1fee364`(구현·테스트·문서) + 이 Final Result 문서 커밋
- **로컬 검증**: `testDebugUnitTest` **753/753 통과(실패 0, 78 스위트, 신규 28건)** · `assembleDebug` 성공(12,925,592 bytes debug APK)
- **남은 것**: PR CI(`Unit test core` + `assembleDebug` + 고정 서명 지문) 통과·검수·`main` 병합(까비) · 실기기 확인(에뮬레이터 없음)

---

## Task (2026-12-21) — P0-2 오류 분류·재시도 코어 (`feat/p0-2-core-errors`)

- 기준: `main` `aec1742`(PR #25 병합 뒤) → 브랜치 `feat/p0-2-core-errors`
- 범위: **`core/` 오류 분류·재시도 정책 + 단위 테스트 + AI 문서.** `ui/`·`localapi/ApiSettingsSection.kt`·`localapi/FirecrawlUi.java`·`localapi/CookViewer.java`·`UiStrings`·`app/build.gradle.kts`·`.github/workflows/` 무수정.
- 협업: 까바가 P0-3(Firecrawl 외부 전송 사전 고지)를 같은 시기에 작업하므로 그 파일들은 건드리지 않는다. 까바가 이어서 P0-2 `ui/`(원인별 안내·재시도 버튼·부가 행동)를 이 공개 API 위에 붙인다.

## Goal

- 실패를 문자열 하나로 뭉개지 않고 **원인 분류**(`CONNECTION_FAILED`·`TIMEOUT`·`RATE_LIMITED_OR_BLOCKED`·`AUTH_OR_CAPTCHA`·`UNSUPPORTED_SITE`·`SERVER_ERROR`·`PARSE_OR_EMPTY` + `NOT_FOUND`·`UNKNOWN`)로 나눈다.
- 분류마다 **재시도 가능 여부 · 권장 대기(`Retry-After`/지수 백오프) · 가려진 요약 · HTTP 상태/원인 코드 · 사이트 접속/회차 이미지 범위**를 함께 들고 다닌다.
- 기존 예외 메시지(`ComicExtractException`·`NovelExtractException`)와 `ui/` 동작을 그대로 유지하면서, 분류를 예외·`DownloadIssue`에 함께 실어 준다.

## Requirements

- `core/error/ViewerError.kt` — `ViewerErrorCategory`·`ViewerErrorScope`·`ClassifiedError`·`ViewerError`(+`isBlocked`·`suggestsBrowser`)·`ErrorSanitizer`(호스트만 남기는 `safeHost`/`safeUrl`, `Authorization`·`Bearer`·토큰·API 키 마스킹 `maskSecrets`, 분류별 한국어 `safeSummary`).
- `core/error/RetryPolicy.kt` — 기존 `core/download/RetryPolicy`를 옮겨 확장(`maxAttempts`·`backoffMillis`·`shouldRetry`·`delayFor`·`maxSuggestedWaitMs`). `RetryPolicy.download()`은 기존 6회·지터 0.2, `RetryPolicy.viewer()`는 3회·300ms→800ms. `core/download`에는 `typealias RetryPolicy`로 기존 이름을 유지한다.
- `core/error/ErrorClassifier.kt` — `classifyHttp`(429/403/401/404/410/408/451/400/5xx, Cloudflare·캡차·로그인 본문 힌트, 429 `Retry-After`), `classifyThrowable`(SocketTimeout/InterruptedIO/DNS/Connect/Socket/TLS/InvalidURL/원인 체인), `classifyHtml`(캡차·로그인·Cloudflare·빈 결과), `parseRetryAfter`(초·RFC 1123 날짜·상한), `parseOrEmpty`·`unsupportedSite`·`fromMessage`, `fromDownloadResult`(+`DownloadResult.toViewerError`).
- `ComicExtractor`·`NovelExtractor`·`MarumaruNovelSource` — `RetryPolicy`로 재시도 루프를 통일(429 + 일부 5xx + 연결/시간 초과, 403/404/캡차/로그인/파싱 실패는 즉시 실패). 기존 사용자 메시지 문장은 그대로 두고 `ComicExtractException`·`NovelExtractException`에 `viewerError`를 붙인다. `MarumaruNovelSource`의 `SiteHttpResponse`에 `headers`(기본 빈 맵)를 추가해 `Retry-After`·Cloudflare 헤더를 읽는다.
- `ChapterDownloadStore.DownloadIssue` — `viewerError: ViewerError? = null` 추가(이미지 범위 `CHAPTER_IMAGE`, `ErrorClassifier.fromDownloadResult`로 채움). 기존 필드·동작은 그대로.
- `UiStrings` 무수정(새 문구는 화면 쪽 별도 파일에 두도록 `safeSummary`·분류만 제공).

## Files

- 신규: `app/src/main/java/com/kkabi/comicviewer/core/error/{ViewerError,RetryPolicy,ErrorClassifier}.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/core/error/{ErrorSanitizerTest,RetryPolicyTest,ErrorClassifierTest,CoreErrorIntegrationTest}.kt`
- 수정: `core/ComicExtractor.kt`, `core/NovelExtractor.kt`, `core/MarumaruNovelSource.kt`, `core/ChapterDownloadStore.kt`, `core/download/DownloadEngine.kt`(`RetryPolicy` 클래스를 `typealias`로), 테스트 헬퍼 `core/LocalHttpServer.kt`(페이지 상태·`Retry-After` 설정 추가, 기본 동작 불변), `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `ui/`, `localapi/ApiSettingsSection.kt`, `localapi/FirecrawlUi.java`, `localapi/CookViewer.java`, `ui/i18n/Strings.kt`, `app/build.gradle.kts`, `.github/workflows/build-apk.yml`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `ui/`·P0-3 파일(`ApiSettingsSection.kt`·`FirecrawlUi.java`·`CookViewer.java`) 수정 금지
- `UiStrings` 항목 추가 금지, 고정 서명·`applicationId`·워크플로·매니페스트 수정 금지
- 기존 예외 메시지 문장·`DownloadState` 서브타입·`DownloadResult` 공개 시그니처 변경 금지(하위 호환 유지)
- `pr12.diff` 건드리지 않는다

## Acceptance Criteria

- [x] `gradle --offline testDebugUnitTest assembleDebug --max-workers=1` **715건 통과(실패 0, 76 스위트)** — 기존 656 + 신규 `core.error.*` 59(ErrorSanitizer 10·RetryPolicy 6·ErrorClassifier 27·CoreErrorIntegration 16)
- [x] `assembleDebug` 성공(12,615,481 bytes debug APK)
- [x] 모든 분류(7종 + NOT_FOUND·UNKNOWN)·재시도 여부·HTTP 429/403/5xx·타임아웃/연결 예외·캡차/로그인 힌트·미지원 호스트·`safeSummary` 마스킹(토큰·키·경로·사용자 정보 0건)을 단위 테스트로 고정
- [x] `ComicExtractor`·`NovelExtractor`·`MarumaruNovelSource`·`ChapterDownloadStore`가 기존 메시지·시도 횟수(503 계열 3회, 404/403 1회)를 유지하며 `viewerError`를 채우는지 통합 테스트로 고정
- [ ] PR CI(`Unit test core` + `assembleDebug` + 고정 서명 지문) 통과·`main` 병합
- [ ] 실기기: P0-2 `ui/` 연결 뒤 원인별 안내·재시도 버튼 확인(에뮬레이터 없음)

## Test Result

- 로컬: `GRADLE_USER_HOME=/workspace/tools/gradle-home ANDROID_USER_HOME=/workspace/.android JAVA_HOME=/workspace/tools/jdk PATH=/workspace/tools/jdk/bin:$PATH /workspace/tools/gradle-8.9/bin/gradle --offline testDebugUnitTest assembleDebug --max-workers=1` → **715 tests, 0 failed (76 suites)**
- 신규 `core/error/`: `ErrorSanitizerTest` 10 · `RetryPolicyTest` 6 · `ErrorClassifierTest` 27 · `CoreErrorIntegrationTest` 16 = **59건**
- `assembleDebug` 성공 — `app/build/outputs/apk/debug/app-debug.apk` 12,615,481 bytes

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `core/error/`는 순수 Kotlin(문자열·enum·데이터 클래스)이며 Activity·View·Context를 참조하지 않는다 |
| WebView/Bitmap | 오류 분류 경로에 WebView·Bitmap 없음 |
| 코루틴·스레드 | 새 전역 CoroutineScope·새 스레드 없음. 기존 `ComicExtractor`·`NovelExtractor`·`MarumaruNovelSource`의 블로킹 호출 안에서 기존처럼 `Thread.sleep`으로 재시도 대기만 한다(호출자 IO 스레드 유지) |
| 스트림·응답 | `Response.peekBody(16KB)`로 오류 힌트만 읽고 응답은 기존 `use { }`로 닫는다. `RetryPolicy`·`ErrorClassifier`는 상태 없는 객체/불변 값만 둔다 |
| 정적 상태 | `ErrorSanitizer`의 정규식 상수뿐. 가변 정적 상태·리스너 없음 |

## P0-2 공개 API (까바 ui 연결용)

```kotlin
package com.kkabi.comicviewer.core.error

enum class ViewerErrorCategory {
    CONNECTION_FAILED, TIMEOUT, RATE_LIMITED_OR_BLOCKED, AUTH_OR_CAPTCHA,
    UNSUPPORTED_SITE, SERVER_ERROR, PARSE_OR_EMPTY, NOT_FOUND, UNKNOWN
}
enum class ViewerErrorScope { SITE_CONNECTION, CHAPTER_IMAGE }
interface ClassifiedError { val viewerError: ViewerError }

data class ViewerError(
    val category: ViewerErrorCategory,
    val retryable: Boolean,
    val suggestedWaitMs: Long?,      // 429 Retry-After 또는 백오프(재시도 불가면 null)
    val safeSummary: String,         // 민감 정보 가린 진단 요약(호스트·HTTP 상태)
    val causeCode: String? = null,   // HTTP_429 · DNS · CAPTCHA · NO_IMAGES …
    val httpStatus: Int? = null,
    val scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION,
    val host: String? = null
) { val isBlocked: Boolean; val suggestsBrowser: Boolean }

object ErrorSanitizer {
    fun safeHost(rawUrl: String?): String?
    fun safeUrl(rawUrl: String?): String?
    fun maskSecrets(text: String?): String
    fun safeSummary(category: ViewerErrorCategory, httpStatus: Int? = null, host: String? = null): String
}

class RetryPolicy(
    val maxAttempts: Int = 6,
    stepsMillis: List<Long> = DEFAULT_STEPS_MILLIS,
    val jitterRatio: Double = 0.2,
    random: Random = Random.Default,
    val maxSuggestedWaitMs: Long = DEFAULT_MAX_SUGGESTED_WAIT_MS
) {
    val maxRetries: Int
    fun backoffMillis(retryIndex: Int): Long
    fun shouldRetry(error: ViewerError, attemptsDone: Int): Boolean
    fun delayFor(error: ViewerError, retryIndex: Int): Long?
    companion object { fun download(): RetryPolicy; fun viewer(): RetryPolicy }
}

object ErrorClassifier {
    fun classifyHttp(statusCode: Int, url: String? = null, retryAfterMillis: Long? = null, bodyHint: String? = null,
        scope: ViewerErrorScope = SITE_CONNECTION, retryPolicy: RetryPolicy = RetryPolicy.viewer(), isCloudflare: Boolean = false): ViewerError
    fun classifyThrowable(throwable: Throwable, url: String? = null, scope: ViewerErrorScope = SITE_CONNECTION, retryPolicy: RetryPolicy = RetryPolicy.viewer()): ViewerError
    fun classifyHtml(html: String?, url: String? = null, scope: ViewerErrorScope = SITE_CONNECTION, retryPolicy: RetryPolicy = RetryPolicy.viewer(), fallbackCauseCode: String = "EMPTY_RESULT"): ViewerError
    fun parseRetryAfter(headerValue: String?, nowMillis: Long = System.currentTimeMillis(), maxMillis: Long = 300_000L): Long?
    fun parseOrEmpty(url: String? = null, causeCode: String = "EMPTY_RESULT", scope: ViewerErrorScope = SITE_CONNECTION, retryPolicy: RetryPolicy = RetryPolicy.viewer()): ViewerError
    fun unsupportedSite(url: String? = null, causeCode: String = "UNSUPPORTED_SITE", retryPolicy: RetryPolicy = RetryPolicy.viewer()): ViewerError
    fun fromMessage(message: String?, httpStatus: Int? = null, url: String? = null, scope: ViewerErrorScope = SITE_CONNECTION, retryPolicy: RetryPolicy = RetryPolicy.viewer()): ViewerError
    fun fromDownloadResult(result: DownloadResult, url: String? = null, retryPolicy: RetryPolicy = RetryPolicy.viewer()): ViewerError?
}
fun DownloadResult.toViewerError(url: String? = null, retryPolicy: RetryPolicy = RetryPolicy.viewer()): ViewerError?
```

- 예외 연결: `ComicExtractException(message, viewerError = …)` · `NovelExtractException(message, viewerError = …)` — 기존 `message` 문장 불변, `viewerError` 추가.
- 이미지 실패 연결: `DownloadIssue(..., viewerError: ViewerError? = null)` — `reason`·`message`·`statusCode`·`browser` 는 그대로 두고 `viewerError`(범위 `CHAPTER_IMAGE`)만 추가.
- 기존 `com.kkabi.comicviewer.core.download.RetryPolicy`는 `com.kkabi.comicviewer.core.error.RetryPolicy`의 `typealias`로 남아 있다(기존 import·호출 그대로 컴파일).
- 화면 예: `issue.viewerError` 또는 `ComicExtractException.viewerError`를 받아 `category`로 문장 선택, `retryable`로 재시도 버튼, `suggestedWaitMs`로 429 대기 안내, `suggestsBrowser`로 「브라우저로 열기」, `scope`로 사이트/이미지 문제 분리.

## Final Result

- **PR**: [#27](https://github.com/narcionv-dev/comic-viewer-android/pull/27) — `feat/p0-2-core-errors` → `main` (merge commit 규칙)
- **브랜치**: `feat/p0-2-core-errors` · **커밋**: `ad17eea`(기준 `main` `d0f5250` — P0-3 병합 뒤 리베이스) + 이 Final Result 문서 커밋
- **로컬 검증**: `gradle --offline testDebugUnitTest assembleDebug --max-workers=1` **725건 통과(실패 0, 77 스위트)** — P0-3 10건 + P0-2 신규 `core.error.*` 59건 포함 · `assembleDebug` 성공
- **CI `Build APK`**: 리베이스 뒤 PR CI(`Unit test core` + `assembleDebug` + 고정 서명 검증) 통과·`main` merge commit으로 병합
- **남은 것(상대 측)**: 까바가 이 공개 API 위에 P0-2 `ui/`(원인별 안내·재시도 버튼·부가 행동) 연결 → 실기기 확인

---

## Task (2026-12-21) — P0-3 Firecrawl 외부 전송 사전 고지·동의 (`feat/p0-3-firecrawl-notice`)

- 기준: `main` `aec1742`(PR #25 P0-1 ui 병합) → 브랜치 `feat/p0-3-firecrawl-notice` (**자동 병합 금지**)
- 범위: **`localapi/` Firecrawl 고지·동의와 `FirecrawlUi` 닫힘 가드 + `ui/home/ApiSettingsSection.kt`·`ui/i18n/ApiSettingsStrings.kt` 연결 + 테스트·AI 문서.**
  `core/backup/`·`core/errors/`(상대 측 P0-2 병렬 영역)·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정.
- 협업: 까비(상대 측)가 `feat/p0-2-core-errors`에서 `P0-2 core/`를 병렬 진행 중이므로 코어 오류·백업 모듈과 `UiStrings`는 건드리지 않는다.

## Goal

- 사용자가 Firecrawl을 **실제로 쓰기 전에** 현재 페이지의 URL·경로·쿼리 파라미터가 외부 서버(`api.firecrawl.dev`)로 나간다는 점과 API 키는 기기 내 암호화(KeyStore AES-GCM) 저장되지만 요청 URL은 외부로 나간다는 점을 분명히 알리고 동의를 받는다.
- 동의 전에는 스위치 ON·외부 요청이 모두 0건이며, 취소하면 전환이나 요청을 중단한다.
- 동의를 저장해 매번 막지 않되, 설정에서 언제든 고지 문구를 다시 보고 동의를 철회할 수 있게 한다.
- `P0-0` 검수 메모의 `FirecrawlUi` 백그라운드 스레드·닫힘 가드를 전수 보강한다.

## Requirements

- `localapi/FirecrawlConsent.java`(신규) — 순수 JVM 규칙·문구
  - 고지 본문: 「Firecrawl 사용 시 현재 열려는 페이지의 URL·경로·쿼리 파라미터가 외부 서버(api.firecrawl.dev)로 전송됩니다.」 + 「API 키는 기기 내 암호화 저장(KeyStore AES-GCM)되지만 요청 URL은 외부로 나갑니다.」
  - 버튼: 「동의하고 사용」/「취소(사용 안 함)」, 설정 검토「Firecrawl 외부 전송 안내」·「동의 철회」
  - 상태 전이 순수 함수(스위치 ON·요청 전·고지 선택·철회·키 삭제 재동의·`effectivelyEnabled`)
- `localapi/FirecrawlUi.java`
  - 스위치 ON 전환(Compose·native `addSettings` 모두)과 실제 요청 직전(`launch`)에서 동의가 없으면 사전 고지 다이얼로그를 띄우고, 취소 시 ON 전환·요청 중단(외부 요청 0건)
  - 동의 기록 `firecrawl_options`/`consent_v1`. `enabled()` = 저장 ON && 동의. OFF는 동의 유지, 키 삭제 시 동의 초기화+스위치 끔, 설정에서 고지 재확인·동의 철회
  - 닫힘 가드: `WeakReference`·`AtomicBoolean open`·`isShowing`/`isFinishing`/`isDestroyed`/`isAttachedToWindow`·`removeCallbacks`·`stopLoading`·`removeView`·`destroy`·daemon 스레드·메인 핸들러 전환
- `localapi/ApiSettings.java` — Compose UI용 공개 헬퍼(`firecrawlConsent`·`grantFirecrawlConsent`·`revokeFirecrawlConsent`·고지 문구 getter)만 추가, 기존 시그니처 유지
- `ui/i18n/ApiSettingsStrings.kt` — P0-3 한국어 문구 9개(`UiStrings` 무수정)
- `ui/home/ApiSettingsSection.kt` — `FirecrawlNoticeDialog`(스위치 ON 시)·「Firecrawl 외부 전송 안내」 행(동의함/동의 안 함)·`FirecrawlNoticeReviewDialog`(고지 재확인·동의 철회)·키 삭제 뒤 동의/스위치 상태 재동기화
- `CookViewer` — 기존 `FirecrawlUi.enabled(c)`(동의 포함)·`launch` 호출로 동의 전 요청 0건 보장(호출부 변경 불필요, 정적 테스트로 확인)

## Files

- 신규: `app/src/main/java/com/kkabi/comicviewer/localapi/FirecrawlConsent.java`, 테스트 `app/src/test/java/com/kkabi/comicviewer/localapi/FirecrawlConsentTest.kt`
- 수정: `localapi/FirecrawlUi.java`, `localapi/ApiSettings.java`, `ui/home/ApiSettingsSection.kt`, `ui/i18n/ApiSettingsStrings.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `CookViewer.java`, `core/backup/`, `core/errors/`, `ui/i18n/Strings.kt`(`UiStrings`), `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `core/backup/`·`core/errors/`(상대 측 병렬 작업 영역) 수정 금지, `UiStrings` 항목 추가 금지
- `app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 수정 금지
- 새 권한·새 라이브러리 추가 금지, 자동 병합 금지
- 동의 전 Firecrawl 외부 요청·동의 없는 ON 저장 금지

## Acceptance Criteria

- [x] `/workspace/toolchain/g.sh --offline testDebugUnitTest --max-workers=1` **666건 통과(실패 0, 오류 0, 건너뜀 0, 73 파일)** — 기존 656 + 신규 10
- [x] `/workspace/toolchain/g.sh --offline assembleDebug --max-workers=1` 성공(12.2MiB debug APK — `app/build/outputs/apk/debug/app-debug.apk`, 12,814,484 bytes)
- [x] 고지 문구 필수 요소(외부 서버 api.firecrawl.dev·URL·경로·쿼리 파라미터·KeyStore AES-GCM·암호화) 단위 테스트로 고정
- [x] 동의/거절 상태 전이(스위치 ON·요청 전·취소 시 중단·OFF 뒤 동의 유지·철회·키 삭제 재동의) 단위 테스트로 고정
- [x] `FirecrawlUi` 닫힘 가드(WeakReference·AtomicBoolean·isFinishing/isDestroyed/isShowing/isAttachedToWindow·removeCallbacks·stopLoading·destroy·setDaemon) 컴파일 클래스 검사로 고정
- [x] `ApiSettingsSection` Compose UI 연결(고지 다이얼로그·동의 헬퍼·문구 인라인) 컴파일 클래스 검사로 고정
- [ ] PR CI(`Unit test core` + `assembleDebug`) 통과·`main` 병합
- [ ] 실기기: 스위치 ON 고지·동의/취소, 요청 직전 고지, 설정 안내 보기·동의 철회, 키 삭제 후 재동의, Firecrawl 화면 닫는 중 응답 도착 안전 종료(에뮬레이터 없음)

## Test Result

- 로컬: `/workspace/toolchain/g.sh --offline testDebugUnitTest --max-workers=1` → **666 tests, 0 failed, 0 errors (73 files)**
- 신규 `localapi/FirecrawlConsentTest`(10건): 고지 필수 요소·`FirecrawlCore.ENDPOINT` 호스트 일치, Java↔`ApiSettingsStrings`↔`ApiSettings` 문구 일치, 상태 전이 5건, `FirecrawlUi` 닫힘 가드·`CookViewer`/`ApiSettingsSection` 정적 연결
- 로컬: `/workspace/toolchain/g.sh --offline assembleDebug --max-workers=1` 성공

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `FirecrawlConsent`는 상수·순수 값만. `FirecrawlUi` 요청 스레드·메인 콜백은 `Dialog`/`TextView`/`WebView`를 `WeakReference`로만 참조하고 `Context` 필드를 남기지 않음. Compose 상태는 Boolean·List·Int뿐 |
| 스레드 | 요청은 `daemon` 스레드 1개(최대 90초 타임아웃), 응답 후 종료. `open` 확인으로 닫힌 화면의 UI 작업을 메인 큐에 남기지 않음. 전역 스코프·새 코루틴 없음 |
| 닫힘 가드 | 표시 전 `isFinishing`/`isDestroyed`, 갱신 전 `isShowing`/`isAttachedToWindow`/`open` 확인. `OnDismissListener`에서 `open=false`·`removeCallbacks`·`stopLoading`·`removeView`·`destroy` |
| WebView/Bitmap | 다이얼로그 닫힘에서 WebView 부모 분리·`destroy()`. 앱이 Bitmap을 직접 만들지 않음(WebView 내부 이미지) |
| 스트림 | `saveKey`의 `FileOutputStream`·`readKey`의 `FileInputStream`/`ByteArrayOutputStream` 모두 try-with-resources. 실패한 임시 파일 삭제 |
| 정적 상태 | `FirecrawlConsent` 문구·키 이름 상수와 `PREF` 이름만. Context·View·Activity 저장 없음 |
| 대화상자 | Compose `AlertDialog`는 `ApiSettingsSection` 컴포지션 안에서만 존재, native `AlertDialog`는 로컬 변수·버튼 리스너로만 참조 |

## Final Result

- **PR**: [#26](https://github.com/narcionv-dev/comic-viewer-android/pull/26) — `feat/p0-3-firecrawl-notice` → `main` (**자동 병합하지 않음**)
- **브랜치**: `feat/p0-3-firecrawl-notice` · **커밋**: `f891ce9`(기준 `main` `aec1742`) + 문서 Final Result 갱신 커밋
- **로컬 검증**: `testDebugUnitTest --offline --max-workers=1` 666건 통과(실패 0, 73 파일) · `assembleDebug --offline --max-workers=1` 성공(12.2MiB debug APK)
- **남은 것(상대 측)**: 코드 검수 → RAM 점검 → CI(`Unit test core` + `assembleDebug`) 통과 → `main` 병합 → CI APK로 실기기 동의 흐름·닫힘 가드 확인

---

## Task (2026-12-21) — P0-1 백업/복원 UI (`feat/p0-1-backup-ui`)

- 기준: `main` `a8e5dac`(PR #24 `core/backup` 병합) → 브랜치 `feat/p0-1-backup-ui` (**자동 병합 금지**)
- 범위: **`ui/`만** — 홈 설정 시트에 「전체 데이터 백업 및 복원」 구역(SAF 저장/열기·미리보기·병합/덮어쓰기·결과 안내) 추가. `core/backup/`·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정.
- 협업: P0-1 `core/backup` 엔진(PR #24, `a8e5dac`) 위에 까바가 ui(SAF 선택·미리보기 대화상자·병합/덮어쓰기)를 붙인다.

## Goal

- 앱 삭제·기기 교체 전에 즐겨찾기·보관함·이어보기·최근 기록·화면 설정·주소 설정을 **ZIP 파일 하나로 백업**하고, 복원 전에 항목 수를 확인한 뒤 **병합(MERGE)·덮어쓰기(OVERWRITE)** 중 골라 되살린다.
- 같은 시트의 「API·링크 수정」에 있는 '주소 설정 백업'(텍스트 4줄)과 제목·포함/제외 안내로 명확히 구분한다.

## Requirements

- `ui/home/BackupSection.kt`(신규) — 홈 설정 시트 「전체 데이터 백업 및 복원」 구역.
  - 제목·포함/제외 안내: 포함 = 즐겨찾기·보관함 / 읽던 위치·최근 기록 / 화면 설정(테마·언어·읽기 모드 등) / 사이트 주소 설정 4개, 제외 = Firecrawl API 키·옵션, 로그인 토큰·쿠키, 다운로드한 만화·소설 파일. 「주소 설정 백업」과의 차이 안내 포함.
  - **SAF**: `ActivityResultContracts.CreateDocument("application/zip")`로 저장(`clickviewer-backup-YYYYMMDD-HHmm.zip`), `ActivityResultContracts.OpenDocument()`로 복원 파일 선택(`arrayOf("application/zip", "application/octet-stream", "*/*")`). 새 권한 없음.
  - **비동기**: `rememberCoroutineScope()` + `Dispatchers.IO`, `AndroidBackup.engine(appContext)`에 `applicationContext`만 전달. `contentResolver.openOutputStream`/`openInputStream`은 `use { }`로 닫고, 진행 중에는 로딩 인디케이터를 띄우고 두 버튼을 잠근다.
  - **미리보기**: `inspect` 결과 `Invalid`는 오류 사유를 AlertDialog로 안내. `Valid`면 `BackupPreview`의 6개 개수(즐겨찾기·보관함·이어보기 위치·최근 기록·화면 설정·주소 설정)·`warnings`(있을 때)·`hasCurrentData`(현재 데이터 경고 + 현재 개수 요약)·되돌릴 수 없음 주의를 보여 주고 「병합 복원 (MERGE)」·「덮어쓰기 복원 (OVERWRITE)」를 고르게 한다. 덮어쓰기는 2차 확인 대화상자를 거친다.
  - **결과**: `BackupRestoreResult.Success`는 결과 문장(모드별) 표시 + 토스트, `Failure`는 오류 대화상자+결과 문장. 내보내기 성공/실패도 같은 방식으로 안내.
  - **상태 갱신**: 복원 성공 뒤 `ReaderViewModel.reloadAfterBackup()`이 최근 기록을 다시 읽고, `HomeSettingsSheet`가 `key(restoreRevision)`로 `ApiSettingsSection`을 다시 만들어 복원된 주소를 반영한다(설정·즐겨찾기·보관함은 DataStore 흐름으로 자동 반영).
- `ui/home/BackupUiModel.kt`(신규) — Android 없는 순수 모델: 파일 이름·미리보기 행/요약·모드 라벨/설명·오류/결과 문장·SAF MIME 상수.
- `ui/i18n/BackupUiStrings.kt`(신규) — 한국어 문구(새 문자열은 `UiStrings`에 넣지 않는다).
- `ui/home/HomeSettingsSheet.kt` — `key(restoreRevision) { ApiSettingsSection() }` 바로 아래 `BackupSection(onRestored = { restoreRevision++; vm.reloadAfterBackup() })`.
- `ui/ReaderViewModel.kt` — `reloadAfterBackup()` 추가(최근 기록 재읽기).

## Files

- 신규: `app/src/main/java/com/kkabi/comicviewer/ui/home/BackupSection.kt`, `ui/home/BackupUiModel.kt`, `ui/i18n/BackupUiStrings.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/ui/home/BackupUiTest.kt`
- 수정: `ui/home/HomeSettingsSheet.kt`, `ui/ReaderViewModel.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- 무변경 확인: `core/backup/`, `ui/i18n/Strings.kt`(`UiStrings`), `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `pr12.diff`

## Do Not

- `core/backup/` 수정 금지, `UiStrings` 항목 추가 금지, `app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 수정 금지
- 새 권한 추가·새 라이브러리 도입 금지
- Activity/Context 강한 참조·전역 CoroutineScope·닫지 않은 스트림 금지
- 자동 병합 금지

## Acceptance Criteria

- [x] `/workspace/toolchain/g.sh --offline testDebugUnitTest --max-workers=1` **656건 통과(실패 0, 72 파일)** — 기존 638 + 신규 18
- [x] `/workspace/toolchain/g.sh --offline assembleDebug --max-workers=1` 성공(12.2MiB debug APK — `app/build/outputs/apk/debug/app-debug.apk`, 12,801,726 bytes)
- [x] 파일 이름 `clickviewer-backup-YYYYMMDD-HHmm.zip`(0 채움)·미리보기 6항목·현재 데이터 요약·경고·모든 오류 코드 기본 문구·모드/결과 문장을 단위 테스트로 고정
- [x] Compose 컴파일 클래스에서 SAF `CreateDocument("application/zip")`·`OpenDocument`·`OPEN_MIME_TYPES`·`applicationContext`·`Dispatchers.IO`·`openOutputStream/InputStream`·`use`·`rememberCoroutineScope`·대화상자 컴포저블 확인, `GlobalScope`·Activity 직접 참조 없음
- [x] 「전체 데이터 백업 및 복원」 제목이 「API·링크 수정」의 주소 설정 백업 문구와 겹치지 않음
- [ ] PR CI(`Unit test core` + `assembleDebug`) 통과·`main` 병합
- [ ] 실기기: SAF 저장/선택·미리보기·병합/덮어쓰기 복원·화면 반영 확인(에뮬레이터 없음)

## Test Result

- 로컬: `/workspace/toolchain/g.sh --offline testDebugUnitTest --max-workers=1` → **656 tests, 0 failed (72 files)**
- 신규 `ui/home/BackupUiTest`(18건): 파일 이름 형식·0 채움·시간대, SAF MIME 상수, 미리보기 행/합계/현재 요약/warnings/hasCurrentData, 만든 날짜 포맷·0 이하 처리, MERGE/OVERWRITE 라벨·설명, 오류 메시지 우선순위·16개 코드 기본 문구, 내보내기/복원 성공·실패 문장, `BackupUiStrings` 완전성, 제목 구분, 컴파일 클래스 SAF·API·IO·누수 계약, `HomeSettingsSheet`·`ReaderViewModel` 연결
- 로컬: `/workspace/toolchain/g.sh --offline assembleDebug --max-workers=1` 성공

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `LocalContext.current.applicationContext`만 읽어 콜백에 쓰고 `remember`·정적 필드에 Context를 저장하지 않는다. 엔진에는 `AndroidBackup.engine(appContext)`로 applicationContext만 전달. Activity 직접 참조 없음(컴파일 클래스 검사로 고정) |
| 스코프 | `rememberCoroutineScope()`만 사용. 전역 CoroutineScope·새 스레드 없음. 시트가 닫히면 진행 중 코루틴이 취소되고, 엔진 `restore`는 `NonCancellable` 롤백으로 기존 데이터를 지킨다 |
| 스트림 | `contentResolver.openOutputStream(uri).use { engine.exportTo(it) }`, `openInputStream(uri).use { engine.inspect(it) }` — 모두 `use`로 닫는다. null 스트림은 `IO_ERROR`로 안내만 하고 종료 |
| WebView/Bitmap | 백업 경로에 WebView·Bitmap 없음 |
| 정적 상태 | `BackupUi`는 상수(`MIME_ZIP`·`OPEN_MIME_TYPES`·접두어·포매터)뿐. Context·Activity·Composable 상태를 담지 않는다 |

## Final Result

- **PR**: [#25](https://github.com/narcionv-dev/comic-viewer-android/pull/25) — `feat/p0-1-backup-ui` → `main` (**자동 병합하지 않음**)
- **브랜치**: `feat/p0-1-backup-ui` · **커밋**: `30fd927`(기준 `main` `a8e5dac`) + 문서 Final Result 갱신 커밋
- **로컬 검증**: `testDebugUnitTest --offline --max-workers=1` **656건 통과(실패 0, 72 파일)** · `assembleDebug --offline --max-workers=1` 성공(12.2MiB debug APK)
- **남은 것(상대 측)**: 코드 검수 → RAM 점검 → CI(`Unit test core` + `assembleDebug`) 통과 → `main` 병합 → CI APK로 실기기 SAF 저장/선택·복원 확인
- **참고**: P0-1 엔진 허용 목록에 다운로드 목록 메타데이터는 없어(즐겨찾기·보관함·이어보기 위치·최근 기록·화면 설정·주소 설정만) 화면 안내에도 제외로 적었다. 다운로드 목록 메타데이터 포함은 후속 확장 후보다.

---

## Task (2026-12-21) — ApiSettings Compose UI 정리 + P1 이미지 디깅 파서 사양 정리 (`feat/api-settings-compose-ui`)

- 기준: `main` `0ec8a8b` → 브랜치 `feat/api-settings-compose-ui` (**자동 병합 금지**)
- 범위: **`HomeSettingsSheet`의 `ApiSettings` 영역을 Material 3 Compose UI로 재구성 + GitHub 문서 정리.** `app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`core/backup/`·`pr12.diff` 무수정.
- 요청 근거: 사용자 "모든 자료는 깃헙에 정리해서 갱신해" + 첨부 원문 `attachments/2026-12-21/이미지 디깅 파서 프롬프트-c09e0931d2f74f52a0ece92a8dfd6362.md`를 저장소에 정리.

## Goal

- 기존 `HomeSettingsSheet.kt`의 `ApiSettingsSection()`이 `AndroidView`로 띄우던 `ApiSettings.createView(Context)`를 **Material 3 Compose UI**(`ui/home/ApiSettingsSection.kt`)로 깔끔하게 재구성하고 기존 기능을 100% 유지한다.
- 첨부 문서를 `AI/specs/P1_IMAGE_DIGGING_PARSER.md`로 원문 그대로 보존하고, 현행 모듈과의 교차 검증·3단 추출 전략 분석을 덧붙인다.

## Requirements

- 기존 기능 100% 유지(4종):
  1) 주소 4개(소설 사이트·소설 회차 API·쿡마나·K만화) 변경·저장·기본값 복원·이전 주소 불러오기 + HTTPS 루트 도메인 정규화·만화 주소 충돌 차단
  2) 소설 회차 웹으로 열기 · 쿡마나 회차 웹으로 열기(기존 `NovelLink`/`CookLink` 검증과 `NovelWeb`/`CookWeb` 흐름 그대로)
  3) 주소 설정 백업 보기(선택 복사·전체 복사)·백업에서 복원(`importAddresses`의 `클릭뷰어 주소 설정 v1` 형식 그대로)
  4) Firecrawl로 열기 사용 스위치(ON/OFF) + API 키 설정·삭제(`FirecrawlUi`의 KeyStore AES-GCM 암호화 저장 그대로, 기존 키는 표시하지 않음)
- `localapi/` 자바 파일의 기존 시그니처(`ApiSettings.init`·`row`·`createView`·`comicPageUrl`·`novel*`·`isNovelSiteHost` 등) 유지. Compose UI가 쓰는 최소 public static 헬퍼만 `ApiSettings.java`에 추가.
- `UiStrings`에 새 항목 추가 금지(JVM 255 인자 한도) — 새 문구는 `ui/i18n/ApiSettingsStrings.kt`에 한국어로 분리.
- RAM 누수 방지: Activity/Context 강한 참조 금지. `LocalContext.current`는 버튼·대화상자 안에서 짧게만 쓰고 `remember`/정적 필드에 저장하지 않는다. 웹 열기는 기존 약참조 `CookTap`·`NovelWeb`·`CookWeb` 흐름 유지.

## 로드맵 (2026-12-21 기준)

- **P0 (완료·기준선)**: 클릭뷰어 1.0.82 `localapi` 기준선 이식(`feat/p0-0-clickviewer-baseline`, PR #22) + 이번 PR의 ApiSettings Compose UI 정리 — 주소 4개·백업/복원·오류 안내·Firecrawl 고지.
- **P1 (계획)**: 영속 다운로드 큐 + 이미지 디깅 파서 통합. 사양 원문·분석은 `AI/specs/P1_IMAGE_DIGGING_PARSER.md`. 기존 `ComicSiteSource`/`ComicSiteSourceRegistry`/`DownloadEngine`/`CookieBridge`/`ChapterDownloadStore`/`ApiSettings` 재사용, 3단 추출(API/JSON → 정적 HTML/지연속성 → WebView 스크롤 DOM, 추출 직후 `destroy()`), `StatFs` 저장 공간 확인, 장 수 대조·누락 장 보고, `SiteParser` 작품·회차 목록 확장.
- **P2 (계획)**: 리더/검색/빌드품질 정리.

## Files

- 신규: `app/src/main/java/com/kkabi/comicviewer/ui/home/ApiSettingsSection.kt`, `ui/i18n/ApiSettingsStrings.kt`, `AI/specs/P1_IMAGE_DIGGING_PARSER.md`, 테스트 `app/src/test/java/com/kkabi/comicviewer/localapi/ApiSettingsComposeTest.kt`
- 수정: `ui/home/HomeSettingsSheet.kt`(AndroidView 래퍼 제거), `localapi/ApiSettings.java`(Compose용 public static 헬퍼만 추가), `localapi/FirecrawlUi.java`(`setEnabled`·`hasKey`·`deleteKey` 패키지 헬퍼 추가), `localapi/NovelWeb.java`(2인자 `open` private→package-private, 시그니처 동일), 테스트 `localapi/LocalApiCoreTest.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`
- 무변경 확인: `app/build.gradle.kts`, `.github/workflows/*`, `AndroidManifest.xml`, `res/values/strings.xml`, `ui/i18n/Strings.kt`(`UiStrings`), `core/backup/`, `pr12.diff`

## Do Not

- `applicationId`·고정 서명 키·버전 규칙·`build.gradle.kts`·`.github/workflows/`·`AndroidManifest.xml`·`res/values/strings.xml` 수정 금지
- `UiStrings` 항목 추가 금지, `core/backup/`(상대 측 병렬 작업 영역)·`pr12.diff` 수정 금지
- 자동 병합 금지

## Acceptance Criteria

- [x] `gradle --offline testDebugUnitTest --max-workers=1` **600건 통과(실패 0)** — 기존 590 + 신규 10
- [x] `gradle --offline assembleDebug` 통과(12.1MB APK)
- [x] 기존 native 화면 문구 전부 `ApiSettingsStrings`에 존재·기존 시그니처 보존·`ApiSettingsSection` Compose 연결·`AndroidView`/`createView` 제거 정적 테스트로 고정
- [x] `AI/specs/P1_IMAGE_DIGGING_PARSER.md` 원문 보존 + 교차 검증/3단 추출 분석/P1 보완 과제/한계 기록
- [ ] 실기기: 홈 설정 시트의 API·링크 수정 구역 표시·주소 변경·백업/복원·소설/쿡마나 웹 열기·Firecrawl 키 저장 확인(에뮬레이터 없음)

## Test Result

- 로컬: `/workspace/toolchain/g.sh --offline testDebugUnitTest --max-workers=1` → **600 tests, 0 failed** (67 테스트 파일). 저장소에 `gradlew` 래퍼가 없어 로컬 툴체인(`gradle 8.9` + 오프라인 캐시)으로 실행했다.
- 로컬: `/workspace/toolchain/g.sh --offline assembleDebug --max-workers=1` → 성공, `app/build/outputs/apk/debug/app-debug.apk` 12,664,294 bytes
- 신규 `ApiSettingsComposeTest`(10건): 대상 4개 메타데이터·안내 문구, HTTPS 정규화·만화 주소 충돌 규칙, 소설/쿡마나 링크 검증, 백업 문자열 형식, Firecrawl 키 형식, `ApiSettingsStrings` 문구 완전성, 기존 시그니처 보존, Compose 연결·`AndroidView` 제거 정적 확인

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity/Context 보관 | **없음.** `ApiSettingsSection`은 `LocalContext.current`를 버튼 클릭·대화상자 안에서만 쓰고 `remember`·정적 필드에 저장하지 않는다. `remember` 상태는 `List<String>`·`Int?`·`Boolean`뿐이다 |
| WebView 정리 | 웹 보기는 기존 `NovelWeb.open`/`CookWeb.open`→`CookViewer` 흐름 그대로(약참조 `CookTap.owner`, 다이얼로그 dismiss에서 WebView 제거·`destroy()`). Compose는 열기만 요청하고 WebView를 소유하지 않는다 |
| 대화상자 수명 | 모든 Compose `AlertDialog`는 `ApiSettingsSection` 컴포지션 안에서만 존재하고 시트가 닫히면 상태와 함께 사라진다. 닫은 뒤 남는 참조 없음 |
| 스레드·폴링 | 새 스레드·코루틴·폴링 없음. Firecrawl 실행은 기존 `FirecrawlUi` 그대로(기존 스레드 정리 위험 기록 유지) |
| 정적 상태 | `ApiSettings.Target.origin` 문자열 4개만 유지. 새 헬퍼는 Context를 필드에 남기지 않는다 |

## Final Result

- **PR**: [#23](https://github.com/narcionv-dev/comic-viewer-android/pull/23) — `feat/api-settings-compose-ui` → `main` (**자동 병합하지 않음**)
- **브랜치**: `feat/api-settings-compose-ui` · **커밋**: `f8f03ca`(기준 `main` `0ec8a8b`) + 문서 Final Result 갱신 커밋
- **로컬 검증**: `testDebugUnitTest --offline --max-workers=1` 600건 통과(실패 0) · `assembleDebug --offline` 성공(12.1MB APK)
- **남은 것(상대 측)**: 코드 검수 → RAM 점검 → `main` 병합 → CI APK로 실기기 확인

---

## Task (2026-12-21) — P0-1 코어 백업/복원 엔진 (`feat/p0-1-core-backup`)

- 기준: `main` `0ec8a8b` (P0-0) → PR #23(`b14a4dd`) 병합 뒤 리베이스 → 브랜치 `feat/p0-1-core-backup`
- 범위: **`core/backup/` 신규 + 단위 테스트 + AI 문서(`CURRENT_TASK`·`CHANGELOG`·`MAP`).** `ui/`·`localapi/`·`UiStrings`·`build.gradle.kts`·`.github/workflows/` 무변경.
- 협업: 까바가 `ui/home/HomeSettingsSheet.kt`(`ApiSettings` Compose 정리) 작업 중이므로 `HomeSettingsSheet.kt`·`ui/` 파일은 건드리지 않는다. P0-1 `ui/`(SAF 선택·미리보기 대화상자·병합/덮어쓰기)는 까바가 이 엔진 API 위에 붙인다.

## Goal

- 앱 삭제·기기 교체·업데이트·저장소 손상에도 즐겨찾기·이어보기·설정·주소를 되살리는 **버전 관리형 ZIP 백업/복원 엔진**을 코어에 둔다.
- 복원 전에 **아무 저장소도 바꾸지 않고** ZIP·JSON·체크섬·`schemaVersion`을 임시 구조에서 검증해 항목 수 미리보기(`BackupPreview`)를 돌려준다.
- 병합(MERGE)·덮어쓰기(OVERWRITE)를 원자적으로 반영하고, 실패하면 이전 값으로 롤백한다.
- **민감 키(절대 제외)**: `firecrawl_options`·`firecrawl.bin`·Firecrawl API 키·AndroidKeyStore 키·쿠키·토큰·`previous_*`.

## Requirements

- ZIP 컨테이너: `manifest.json`(format=`kkabi-backup`, app=`com.kkabi.comicviewer`, schemaVersion=1, createdAt, files[{name,bytes,sha256}]) + `favorites.json`·`reader_positions.json`·`ui_settings.json`·`api_urls.json`.
- 포함(허용 목록만): `comic_favorites`(`favorites_json`·`library_json`), `reader_positions`(`pos_*`·`recent_json`), `ui_settings` 9키, `kkabi_api_settings_v1` 주소 4키.
- 상위 `schemaVersion`(>1) 거부, 1 미만/불일치 거부, SHA-256·크기 검증, 경로(`..`·`/`)·중복 항목·여분 파일·항목 크기(4MiB)·총 크기(8MiB) 제한.
- 검증 실패 코드: `EMPTY_ARCHIVE`·`INVALID_ZIP`·`LIMIT_EXCEEDED`·`MISSING_MANIFEST`·`INVALID_MANIFEST`·`UNSUPPORTED_SCHEMA_VERSION`·`INVALID_SCHEMA_VERSION`·`MISSING_FILE`·`UNEXPECTED_FILE`·`CHECKSUM_MISMATCH`·`INVALID_JSON`·`INVALID_CONTENT`·`INVALID_URL`·`LIVE_READ_FAILED`·`RESTORE_FAILED`·`IO_ERROR`.
- 병합: 기존 유지 + 같은 주소/키는 백업 값으로 갱신 + 새 항목 추가(즐겨찾기·보관함·최근은 url, 위치는 `pos_*` 키, 설정·주소는 키). 덮어쓰기: 허용 키만 백업 내용으로 교체(허용 밖 키는 그대로).
- 실패 롤백: 반영 도중 예외면 이미 쓴 저장소 + 부분 반영된 저장소를 이전 스냅샷으로 되돌린다(`NonCancellable`).
- Android 연결: `AndroidBackup.engine(context)` — `applicationContext`만 사용. DataStore 싱글턴 공유를 위해 `FavoritesStore.kt`·`ReaderPositionStore.kt`의 top-level DataStore 접근자를 `private`→`internal`(2줄). `ui_settings`는 공개 `SettingsStore` API, 주소 4키는 `kkabi_api_settings_v1` SharedPreferences + 반영 뒤 `ApiSettings.init(app)`.
- `UiStrings`·`localapi`·`ui/` 무변경. `AI/specs/P1_IMAGE_DIGGING_PARSER.md`는 이 PR에서 만들지 않는다(까바 PR #23에서 정리).

## Files

- 신규: `app/src/main/java/com/kkabi/comicviewer/core/backup/{BackupModels,BackupJson,BackupCodec,BackupArchive,BackupEngine,AndroidBackupStores}.kt`
- 신규 테스트: `app/src/test/java/com/kkabi/comicviewer/core/backup/{BackupTestSupport,BackupRoundTripTest,BackupSecurityTest,BackupInvalidArchiveTest,BackupSupportRulesTest}.kt` (38건)
- 수정: `core/FavoritesStore.kt`·`core/ReaderPositionStore.kt`(DataStore 접근자 `internal`만), `AI/CURRENT_TASK.md`·`AI/CHANGELOG.md`·`AI/MAP.md`(신규)
- 무변경 확인: `ui/`·`localapi/`·`ui/i18n/Strings.kt`·`app/build.gradle.kts`·`.github/workflows/build-apk.yml`·`AndroidManifest.xml`

## Do Not

- `HomeSettingsSheet.kt`·`ui/` 파일 수정 금지(까바와 충돌 방지), `UiStrings` 항목 추가 금지
- `firecrawl_options`·`firecrawl.bin`·Firecrawl 키·KeyStore·쿠키·토큰을 읽거나 저장 금지
- `applicationId`·고정 서명·워크플로 수정 금지, `AI/specs/P1_IMAGE_DIGGING_PARSER.md` 생성 금지
- 추적되지 않은 `pr12.diff`는 건드리지 않는다

## Acceptance Criteria

- [x] `gradle --offline testDebugUnitTest` **638건 통과(실패 0)** — 기존 600(PR #22·#23 반영) + 신규 38
- [x] `gradle --offline assembleDebug` 성공(12.6MB)
- [x] 왕복: export → inspect(무변경) → OVERWRITE 복원이 원본과 100% 일치, MERGE가 기존 유지·갱신·추가
- [x] 보안: 비밀값을 심은 살아 있는 저장소를 내보내도 ZIP에 0건(항목 이름·내용 모두), 복원 파일에 끼어든 비밀 키는 무시+경고, 허용 밖 키 보존
- [x] 깨진 ZIP·빈 파일·상위 schemaVersion·manifest 누락·체크섬 불일치·경로/크기 제한·잘못된 URL·JSON·타입 거부(쓰기 0회, 기존 데이터 불변)
- [x] 손으로 만든 v1 샘플 백업 호환, 설정 저장 실패 시 롤백
- [ ] PR CI(`Unit test core` + `assembleDebug`) 통과·`main` 병합·`Build APK` 통과
- [ ] 실기기: SAF로 내보낸 ZIP을 다른 기기/초기화 후 복원(에뮬레이터 없음)

## Test Result

- 로컬(PR #23 병합 뒤 `b14a4dd` 리베이스): `gradle --offline testDebugUnitTest assembleDebug --max-workers=1` → **638 tests, 0 failed (71 suites)** (기존 600 + 신규 `core.backup.*` 38건: RoundTrip 8·Security 2·InvalidArchive 22·SupportRules 6)
- `assembleDebug` 성공(12.6MB debug APK).
- `org.json`을 쓰지 않는 `BackupJson`으로 JVM 단위 테스트에서 JSON·ZIP을 그대로 검증.
- v1이 최초 스키마라 지금 옮길 하위 버전은 없다. `BackupArchive.decodeEntries`의 버전 검사 자리에 v2가 생기면 1→2 변환을 넣을 자리를 남겼고, 고정 v1 샘플로 호환성을 고정했다.

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity 보관 | `AndroidBackup.engine`은 `applicationContext`만 사용. 새 클래스는 Activity·View를 보관하지 않는다(DataStore/SettingsStore/SharedPreferences의 앱 수준 싱글턴만 참조) |
| WebView/Bitmap | 백업 경로에 WebView·Bitmap 없음 |
| 코루틴 | 전역 CoroutineScope·새 스레드 없음. 엔진은 `suspend` 함수만 제공하고 호출자 범위에서 돈다(롤백만 `NonCancellable`) |
| 콜백·리스너 | SharedPreferences/DataStore 리스너 등록 없음 |

## P0-1 공개 API (까바 ui 연결용)

```kotlin
object AndroidBackup { fun engine(context: Context): BackupEngine; fun engine(context: Context, clock: () -> Long): BackupEngine }
class BackupEngine {
    suspend fun exportBytes(): BackupExportResult
    suspend fun exportTo(output: OutputStream): BackupExportResult
    suspend fun inspect(bytes: ByteArray): BackupInspection
    suspend fun inspect(input: InputStream): BackupInspection
    suspend fun restore(document: BackupDocument, mode: RestoreMode): BackupRestoreResult
    suspend fun restore(bytes: ByteArray, mode: RestoreMode): BackupRestoreResult
    suspend fun restore(input: InputStream, mode: RestoreMode): BackupRestoreResult
}
sealed interface BackupInspection { data class Valid(val preview: BackupPreview, val document: BackupDocument); data class Invalid(val error: BackupError) }
data class BackupPreview(schemaVersion, createdAt, counts: BackupCounts, currentCounts: BackupCounts, warnings: List<String>)
      // + favoriteCount · libraryCount · readingPositionCount · recentChapterCount · uiSettingCount · apiUrlCount · hasCurrentData
enum class RestoreMode { MERGE, OVERWRITE }
```
- ui 흐름: `ContentResolver.openOutputStream(uri)`→`exportTo`, `ContentResolver.openInputStream(uri)`→`inspect`→`Valid.preview` 대화상자→`restore(document, MERGE|OVERWRITE)`.

## 클릭뷰어 개선 로드맵 요약 (P0~P2, GitHub 문서 기준)

- **P0-0 기준선(완료)**: 클릭뷰어 1.0.82 변경분(`localapi/*.java` 14 + 연결 5파일) 이식 — PR #22, `main` `0ec8a8b` (v1.0.74, 고정 서명 일치, 단위 테스트 590/590). 실기기 덮어쓰기·데이터 보존 확인만 남음.
- **P0-1 백업/복원**: `core/backup/` 엔진(이 PR) ↔ `ui/` SAF 선택·미리보기·병합/덮어쓰기(까바). 이번 core 범위는 보관함·이어보기·뷰어 설정·주소 4개. Notion 스펙의 다운로드 목록 메타데이터·화면 방향/선명화·소설 최근/설정 등은 후속 확장 후보(현재 엔진은 허용 목록 밖 키를 건드리지 않음).
- **P0-2 오류 원인별 안내·재시도**: 네트워크/타임아웃/401·403/429/404/5xx/파싱/이미지 실패 도메인 오류 타입, 유형별 메시지·재시도 버튼·부가 행동(403 로그인/WebView, 429 `Retry-After`·지수 백오프·횟수 제한), '사이트 접속'과 '회차 이미지 표시' 분리 진단, 실패 요청만 재시도, MockWebServer 테스트.
- **P0-3 Firecrawl 외부 전송 사전 고지**: 최초 사용 동의 다이얼로그(무엇·어디·왜), 거절 시 Firecrawl 호출 0건·기본 파서 동작, 기본 꺼짐, 동의 저장·철회, 키 암호화·로그 마스킹.
- **P1-1 다운로드 큐**: 대기열(순서)·일시정지/재개·앱 재시작 후 이어받기·중복 회차 스킵·동시 상한·Wi-Fi 전용, 100화 목록 수집 중 0% 고착 해소(미확정 진행 + "N개 수집됨"), 임시 이름→rename, 저장 공간 사전 확인, Android 13+ 알림 권한.
- **P1-2 파서 분리 + 선언형 JSON 규칙**: `SiteParser`/`SourceParser` 3함수(작품·회차·이미지 URL), 사이트별 구현 분리, 규칙 JSON(셀렉터·정규식·페이지네이션·`ruleVersion`), 서명/해시 검증·마지막 정상 롤백, 임의 코드 실행 금지, 샘플 HTML 픽스처.
- **P1-3 네트워크·이미지 안정화**: OkHttp 타임아웃 명시·멱등 재시도·429 `Retry-After`·동일 URL single-flight·요청 취소, WebView↔OkHttp 쿠키 공유, Coil 캐시 상한·프리페치·OOM 1회 복구.
- **P1 후속 — SPA 이미지 디깅 파서 & 다운로드 큐 통합**: 초기 8장 DOM·스크롤 추가 SPA, 별도 이미지 도메인 `/webtoon/{작품ID}/{회차ID}/{해시}.webp`, `SiteParser` 3함수, (1) 페이지 API/JSON 응답 URL 배열 → (2) 없으면 WebView 스크롤 DOM `img`(추출 직후 `destroy()`), 회차 큐 동시 2~3·재시도 3회·진행률·중단/재개·순번 저장(`001.webp`)+메타 JSON·중복 스킵·저장 공간 사전 안내·요청 간격/UA/세션 공유, 수집 장 수 vs 표시 장 수 일치 검증·누락 목록 보고. **상세 스펙: `AI/specs/P1_IMAGE_DIGGING_PARSER.md` (까바 PR #23에서 정리).**
- **P2-1 리더 UX**: 자동 스크롤(속도·탭 일시정지·회차 변경 초기화), 터치 영역 설정(기본값=현재 동작), 야간 색온도(0%=원본), 방향 고정과 충돌 없음, TalkBack·확대 제스처 충돌 방지.
- **P2-2 보관함 검색·필터**: 제목·작가 검색, 읽음/안 읽음/다운로드 완료/즐겨찾기 필터, 정렬(최근 읽은 순·제목 순), 1,000개 300ms 이내, 필터 상태 유지, 로직 분리 테스트.
- **P2-3 빌드·품질**: R8 축소·keep 규칙(Jsoup·Coil·직렬화 모델), 16KB 페이지 정렬(`zipalign -c -P 16`), Bitmap/WebView/CoroutineScope 누수 0건, 핵심 로직 단위 테스트·샘플 HTML 픽스처.

## Task (2026-12-21) — P0-0 클릭뷰어 1.0.82 기준선 이식 (`feat/p0-0-clickviewer-baseline`)

> ✅ **완료**: PR #22 병합 — `main` `0ec8a8b` (v1.0.74, 고정 서명 `203f025e…02fc9` 일치, 단위 테스트 590/590). 실기기 덮어쓰기·데이터 보존 확인은 남음.

- 기준: `main` `80d7da5` → 브랜치 `feat/p0-0-clickviewer-baseline`
- 범위: **localapi Java 14개 이식 + Kotlin 연결 5파일 + 테스트·AI 문서.** `applicationId`·고정 서명·`.github/workflows/build-apk.yml`·`app/build.gradle.kts`·`usesCleartextTraffic="true"`·버전 규칙 무수정.
- 요청 근거: 사용자 승인 옵션 — 마루마루 기본 호스트 `118`(기존 `marumaru\d+.com` 정규식 유지), 전역 HTTP 차단은 보류(코드 수준 HTTPS만). 사용자 강조: **"api및 링크수정탭은 넣어놔"**.

## Goal

- 클릭뷰어 1.0.82의 `localapi` 기준선(주소 4개 설정, 소설/쿡마나 회차 웹 보기·진단, Firecrawl 옵션)을 까비뷰어에 그대로 들인다.
- 홈 설정 시트에 **API·링크 수정 탭**(`ApiSettings` 행)이 실제로 보이고 동작한다.

## Requirements

- `app/src/main/java/com/kkabi/comicviewer/localapi/*.java` 14개: `ApiSettings`, `Origin`, `ComicRoute`, `CookLink`, `CookTap`, `CookWeb`, `CookViewer`, `CookDiagnostic`, `SafeReport`, `NovelLink`, `NovelSite`, `NovelWeb`, `FirecrawlCore`, `FirecrawlUi`.
- `FirecrawlCore`: `com.click.fcjsoup.*` → 기존 `org.jsoup.*`(1.17.2).
- `ApiSettings.row(Composer)`: `@Composable` 추가. Java `@Composable`은 Kotlin 컴포저블에서 직접 호출할 수 없어 `ApiSettings.createView(Context)`를 공개하고 `HomeSettingsSheet.kt`의 `ApiSettingsSection()`이 `AndroidView(factory = ...)`로 감싼다(주소 4개 변경, 소설/쿡마나 웹 열기, 주소 백업 보기/복원, Firecrawl 스위치·API 키 설정).
- `MainActivity.onCreate`: `super.onCreate(savedInstanceState)` 다음, `enableEdgeToEdge()` 전에 `ApiSettings.init(this)`.
- `HomeSettingsSheet`: `SheetHeader(...)` 바로 다음에 `ApiSettingsSection()`.
- `HomeScreen`: 만화 열기 3곳(`open`, `openFromBrowser`, 재시도 `onRetry`)에 `if (!CookTap.tryOpen(url)) vm.load(url)`.
- `ComicExtractor.extractOnce`: `val resolved = registry.resolve(rawUrl)` → `registry.forUrl(resolved)` → `val url = ApiSettings.comicPageUrl(resolved)` → `Request.Builder().url(url)`.
- `MarumaruNovelSource`: Referer `ApiSettings.novelReferer()`, 작품 API `ApiSettings.novelWorkBase()`, 회차 API `ApiSettings.episodeBase()`, 회차 주소 `ApiSettings.novelChapterBase() + "$workId/$episodeId"`, 안내 문구 `ApiSettings.novelLinkHint()`, `isMarumaruHost = HOST.matches(bare) || ApiSettings.isNovelSiteHost(host)`. 기존 상수(`SITE_HOST`·`API_BASE`·`READER_BASE`)는 남긴다.
- `NovelSite.DEFAULT = "https://marumaru118.com"`(1.0.82 기본값).

## Files

- 신규: `app/src/main/java/com/kkabi/comicviewer/localapi/*.java` 14개, `app/src/test/java/com/kkabi/comicviewer/localapi/LocalApiCoreTest.kt`, `FirecrawlCoreTest.kt`
- 수정: `MainActivity.kt`, `ui/home/HomeSettingsSheet.kt`, `ui/home/HomeScreen.kt`, `core/ComicExtractor.kt`, `core/MarumaruNovelSource.kt`, `core/MarumaruNovelSourceTest.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`
- 무변경 확인: `app/build.gradle.kts`, `.github/workflows/build-apk.yml`, `AndroidManifest.xml`(`usesCleartextTraffic="true"` 유지), `res/values/strings.xml`(`app_name`)

## Do Not

- `applicationId com.kkabi.comicviewer`·고정 서명 키·`EXPECTED_SIGNING_SHA256`·버전 규칙 변경 금지
- `AndroidManifest.xml`의 `usesCleartextTraffic="true"`를 false로 바꾸지 않는다(기존 HTTP 사이트·이미지·브라우저 호환)
- `app/build.gradle.kts` 의존성·`.github/workflows/` 수정 금지, `patch_manifest.py`·시험 APK·keystore·시크릿 커밋 금지
- `UiStrings`에 항목 추가 금지, `res/values/strings.xml` 앱 이름 변경 금지
- 추적되지 않은 `pr12.diff`는 건드리지 않는다

## Acceptance Criteria

- [x] `gradle --offline testDebugUnitTest` **590건 통과(실패 0)** — 기존 565 + 신규 25
- [x] `gradle --offline assembleDebug` 성공(12.3MB) · `assembleRelease` 컴파일 성공(8.4MB unsigned)
- [x] `MarumaruNovelSourceTest`: 기본 canonical `https://marumaru118.com/...`, 115/114 입력 인식 유지 케이스
- [x] 신규 테스트: `Origin`, `ComicRoute`, `CookLink`, `NovelLink`, `CookDiagnostic`, `SafeReport`, `ApiSettings`(기본값·백업·설정 행 문구·`@Composable`), `FirecrawlCore`(키 검사·safeUrl·필터·크기), 연결 지점 정적 확인
- [x] debug APK DEX에서 localapi 14개 클래스와 `ApiSettings.init`·`ApiSettings.createView`·`CookTap.tryOpen`(3곳)·`ApiSettings.comicPageUrl` 확인
- [ ] 실기기: v1.0.72 덮어쓰기 설치, 홈 설정 시트의 주소/링크 수정·백업·Firecrawl 행 표시, 쿡마나/소설 웹 보기, 기존 기능 회귀 확인(에뮬레이터 없음)

## Test Result

- 로컬: `gradle --offline testDebugUnitTest --max-workers=1` → **590 tests, 0 failed** (66 테스트 파일)
- 참고: 이 환경에서는 `GRADLE_USER_HOME=/workspace/tools/gradle-home`, `ANDROID_USER_HOME=/workspace/.android`를 지정해야 오프라인 캐시·debug keystore를 찾는다. `assembleRelease`는 `-Dorg.gradle.jvmargs="-Xmx2g ..." -Pkotlin.compiler.execution.strategy=in-process`로 실행했다(샌드박스 메모리).
- `FirecrawlCoreTest`는 JVM 테스트의 `org.json`이 껍데기라 유효 키의 200 응답 파싱·401/402/429 분류는 실행하지 못했다(키 없음/형식 오류·safeUrl·unwanted·dimension만 고정).

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity 보관 | `CookTap.owner`는 `WeakReference<Activity>`. `ApiSettings`는 `Target.origin` 문자열과 정적 `FACTORY`(Context 미보관)만 들고 있다. `ApiSettings.init(this)`도 Activity를 약참조로만 넘긴다 |
| WebView 정리 | `CookViewer`·`NovelWeb`·`FirecrawlUi` 모두 `Dialog.OnDismissListener`에서 부모에서 WebView를 떼고 `destroy()`(CookViewer는 `stopLoading` 없이 콜백 제거 후 destroy, NovelWeb은 removeView+destroy, FirecrawlUi는 `stopLoading()`+`destroy()`) |
| 콜백·폴링 | `CookViewer`는 `observer.closed`·`terminal`·`generation` 가드와 `removeCallbacks(poll)`. `FirecrawlUi` 표시 폴링은 `isAttachedToWindow()` 확인 + 최대 60초 제한. `NovelWeb`은 폴링 없음 |
| 스레드 | `FirecrawlUi.launch`의 `new Thread`는 응답(최대 90초)까지 남고 화면 dismiss로 끊기지 않는다. 핸들러에서 `dialog.isShowing()`을 확인해 화면 갱신은 막지만, P0-3에서 취소·타임아웃 정리 필요(위험 기록) |
| 생명주기 | `MainActivity`가 재생성돼도 `CookTap.bind(this)`가 새 Activity로 약참조를 교체한다 |

## Task (2026-12-16) — 퀵쉐어 내보내기 (만화 ZIP · 소설 TXT/EPUB)

- 기준: `main` `8e884aa` (versionName 1.0.6x대) → 브랜치 `feat/quick-share-export`
- 범위: **`core/`(내보내기 모듈) + `ui/`(버튼·형식창·공유) + `AndroidManifest.xml`의 FileProvider + `res/xml/file_paths.xml`**.
  `build.gradle.kts`·`.github/workflows/`·서명 설정은 무수정.
- 담당: 까바가 구현·검증·PR 생성, 상대 측이 검수·RAM 점검·`main` 병합·CI 최종 APK 전달(2안 합의).
- 요청 근거(사용자 원본): "만화뷰어 다운받은거 퀵쉐어로 내보낼수있게 만들어줘 파일은 만화는 zip 소설은 txt나 epub으로 고를수있고"

## Goal

- 다운받은(저장해 둔) 만화·소설을 **파일 하나로 묶어 삼성 Quick Share·시스템 공유 시트로 바로 전송**한다.
- 만화는 `ZIP`, 소설은 `TXT` 또는 `EPUB`을 고를 수 있다.
- 작품 폴더 전체와 개별 회차 **모두**에서 내보낼 수 있다.
- 기존 기능(기기 저장 SAF `.txt` 내보내기, 오프라인 읽기, 묶음 저장, 자동 삭제)을 그대로 둔다.

## Requirements

- 만화 ZIP(`core/export/ComicZipExporter`): 이미지를 `ZipOutputStream`으로 **스트리밍**(메모리 적재 없음).
  작품 전체는 `001_회차명/001.jpg`, 회차 하나는 `001.jpg` — 번호를 앞에 붙여 글자 순 정렬에서 `10.jpg`가 `2.jpg`보다
  앞서지 않게 한다.
- 소설(`core/export/NovelShareExports`):
  - `TXT` — UTF-8(BOM 없음)·CRLF, `NovelText.build` 형식(작품명 → `--- 화 제목 ---` → 문단).
  - `EPUB` — `EpubExporter`: `mimetype`이 **첫 항목**·`STORED`·크기/압축크기/CRC 정확, `META-INF/container.xml`,
    `OEBPS/content.opf`(EPUB 3 메타·manifest·spine), `OEBPS/toc.ncx`, `OEBPS/nav.xhtml`, 회차별 `chapter_XXXX.xhtml`.
    목차 링크는 `OEBPS` 기준 상대 주소. 제목·본문은 XML 이스케이프(`&` 먼저) + 금지 제어문자 제거.
- 공유 파일은 `cacheDir/share_exports/`(`ShareExports`)에 만들고, 새로 만들 때마다 1시간 지난 파일·12개 초과분을 정리한다.
- 공유: `FileProvider`(`${applicationId}.fileprovider`, `cache-path share_exports/`) + `ACTION_SEND` + `EXTRA_STREAM`
  + `ClipData.newRawUri` + `FLAG_GRANT_READ_URI_PERMISSION` + `Intent.createChooser`.
- 화면: 만화 「저장됨」 폴더 줄 공유 아이콘(ZIP)·회차 줄 공유 아이콘 / 소설 「저장된 소설」 `공유` 알약·회차 줄 공유 아이콘.
  소설은 `TXT`/`EPUB` **형식 선택창**을 먼저 띄운다. 만드는 동안 진행창, 빈 저장본·실패는 스낵바로 안내.
- 문구는 한국어만: 새 문구는 `ui/i18n/ShareStrings.kt`에 둔다. **`UiStrings`에 항목을 더 넣으면 안 된다** —
  그 데이터 클래스는 항목 245개로 JVM 메서드 인자 한도(255)에 닿아 `ClassFormatError: Too many arguments in method signature`로
  문구를 쓰는 화면이 모두 멈춘다.

## Files

- 신규: `core/export/{ExportNames,ComicZipExporter,EpubExporter,ShareExports,ComicShareExports,NovelShareExports}.kt`,
  `core/NovelText.kt`, `ui/share/{QuickShare,ShareDialogs}.kt`, `ui/i18n/ShareStrings.kt`, `app/src/main/res/xml/file_paths.xml`
- 수정: `AndroidManifest.xml`(provider), `core/ChapterDownloadStore.kt`(`savedImageFiles`·`savedChapterTitle`),
  `core/NovelStore.kt`(`seriesChapters`·`seriesTitle`·`seriesText` 위임), `download/DownloadCenter.kt`(`comicShare`),
  `ui/ReaderViewModel.kt`·`ui/novel/{NovelService,NovelViewModel,NovelHome}.kt`·`ui/home/HomeScreen.kt`·`ui/components/ListCards.kt`
- 테스트(신규): `core/export/{ExportNamesTest,ComicZipExporterTest,EpubExporterTest,ShareExportsTest,ComicShareExportsTest,NovelShareExportsTest}.kt`,
  `core/NovelTextTest.kt` / 갱신: `core/NovelStoreTest.kt`, `ui/novel/NovelServiceLifetimeTest.kt`
- 문서: `AI/CURRENT_TASK.md`, `AI/TECHNICAL.md`(4-4), `AI/CHANGELOG.md`

## Do Not

- 기존 `.txt` 기기 저장(SAF)·오프라인 읽기·묶음 저장·자동 삭제·보관함·브라우저 동작 변경 금지
- 새 권한 추가·새 라이브러리 도입·대규모 리팩터링 금지
- `build.gradle.kts`·`.github/workflows/`·서명 설정 수정 금지, APK·keystore·시크릿 커밋 금지
- `UiStrings`에 항목 추가 금지(위 이유)

## Acceptance Criteria

- [x] `gradle --offline testDebugUnitTest` **565건 전부 통과(실패 0)** — 기존 508 + 신규 57
- [x] `gradle --offline assembleDebug` 성공(12.2MB)
- [x] 만화 ZIP 항목 이름·정렬 단위 테스트로 고정(`001_회차명/001.jpg`, `001.jpg`)
- [x] EPUB `mimetype` 첫 항목·`STORED`·CRC/크기·추가 필드 없음, local header 직접 검사로 고정
- [x] `container.xml`·`content.opf`·`toc.ncx`·`nav.xhtml`·회차 xhtml **XML 문법 검사 + 링크가 실제 항목을 가리킴**
- [x] `& < > " '` 이스케이프·금지 제어문자 제거를 DOM 텍스트로 되돌려 확인
- [x] 파일 이름 정제(금지 문자·길이)·빈 데이터(회차 0·이미지 0) 방어
- [x] 캐시 정리(1시간·12개 상한·같은 이름 재사용) 단위 테스트
- [ ] 실기기 Quick Share 전송·공유 시트 노출 확인(에뮬레이터 없음) — 병합 후 최종 APK에서 필요

## Test Result

- 로컬: `gradle --offline testDebugUnitTest --max-workers=1` → **565 tests, 0 failed** (64 테스트 파일)
  (샌드박스 스레드/메모리 한도 때문에 `--max-workers=1`; 코드와 무관한 환경 제약)
- 신규 테스트가 고정하는 것: ZIP/EPUB 구조, 번호·이름 정제, XML 이스케이프·제어문자, 링크 일치,
  캐시 정리, 저장소→파일 전체 경로(실제 HTTP 저장 후 ZIP), TXT/EPUB 본문·회차 선택

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| 이미지 메모리 적재 | **없음.** ZIP은 파일→ZIP 64KB 버퍼 스트리밍, Bitmap을 만들지 않는다 |
| Context 보유 | `ComicShareExports`·`NovelShareExports`는 `cacheDir`(File)와 앱 전역 저장소만 들고 있다(Activity 없음) |
| 코루틴 | 내보내기는 `viewModelScope`(화면 종료 시 취소) + `Dispatchers.IO`. 앱 전역 스코프를 새로 만들지 않았다 |
| 파일 정리 | `cacheDir/share_exports/`는 새 내보내기마다 정리(1시간/12개), 실패 시 반쯤 만든 파일 삭제 |
| WebView·리스너 | 건드리지 않았다 |

---

## Task (2026-12-14) — 화면 방향 고정 (자동 · 세로 고정 · 가로 고정)

- 기준: `main` `15304fb` (versionName 1.0.64대)
- 범위: **`ui/`만.** `core/`·`AndroidManifest.xml`·`build.gradle.kts`·`.github/workflows` 무수정.
- 담당: 까바가 구현·검증·PR 생성, 상대 측이 검수·RAM 점검·`main` 병합·CI 최종 APK 전달.
- 요청 근거: 누워서 읽을 때 폰이 조금만 기울어도 화면이 돌아가 읽던 자리를 잃는 불편(사용자 요청).

## Goal

- 만화·소설 뷰어를 보는 동안 폰을 기울여도 화면이 돌아가지 않게 **화면 방향 고정**을 제공한다.
- 세 단계: **자동**(시스템·센서, 기본) · **세로 고정** · **가로 고정**. 고른 값은 기기에 남아 다음 화·앱 재실행에도 이어진다.
- 뷰어를 닫거나 값을 자동으로 돌리면 시스템 기본(자동)으로 **복구**된다.
- 화면이 다시 만들어지지 않는 기존 `configChanges`(`orientation|screenSize|screenLayout|keyboardHidden`)를 그대로 써서, 회전해도 읽던 자리·모드·설정이 유지된다.

## Requirements

- `ScreenOrientation`(`ui/viewer/ScreenOrientationSetting.kt`): `AUTO`=`SCREEN_ORIENTATION_UNSPECIFIED` · `PORTRAIT`=`SCREEN_ORIENTATION_PORTRAIT` · `LANDSCAPE`=`SCREEN_ORIENTATION_LANDSCAPE`
  - `USER_PORTRAIT`/`USER_LANDSCAPE` 대신 강제 값을 쓴다(센서·시스템 회전 설정과 무관하게 고른 방향에 머무는 것이 "고정"의 뜻).
- 저장: `SharedPreferences("kkabi_reader")` 키 `reader_screen_orientation`, 값은 방향 이름, 기본 `AUTO`(자동 삭제·선명화와 같은 파일, 키는 겹치지 않음).
- 적용: `ScreenOrientationEffect(orientation)`가 액티비티 `requestedOrientation`에 즉시 반영하고, 화면을 벗어날 때 `UNSPECIFIED`로 복구한다.
- 화면: 보기 설정 시트 「화면 방향」(3열 칩) + 안내 문구. 만화 뷰어 위 HUD 둘째 줄에 방향 알약(빠른 버튼) — 누를 때마다 **지금 화면 방향으로 고정 ↔ 자동**.
- 소설 리더도 같은 값을 쓴다(설정 시트 「화면 방향」). 소설 위 HUD는 자리가 없어 빠른 버튼 없이 시트에서만 고른다.
- 본문을 돌리는 기존 「화면 회전」(0·90·180·270)과 이름·동작을 섮지 않는다(제목은 「화면 방향」).
- 문구: 한국어 기준(다른 언어는 한국어 기본값을 쓴다 — 2026-12-09 "외국어키트는 이제 추가하지마" 유지).

## Files (변경)

- 신규: `ui/viewer/ScreenOrientationSetting.kt`(`ScreenOrientation`·`orientationLabel`·`ScreenOrientationSettings`·`ScreenOrientationEffect`)
- 수정: `ui/viewer/ReaderScreen.kt`(효과 적용·HUD 방향 알약·시트 연결), `ui/viewer/ViewSettingsSheet.kt`(「화면 방향」 구역),
  `ui/ReaderViewModel.kt`, `ui/novel/NovelReaderScreen.kt`, `ui/novel/NovelSettingsSheet.kt`, `ui/novel/NovelViewModel.kt`, `ui/i18n/Strings.kt`
- 테스트(신규): `ui/viewer/ScreenOrientationTest.kt`, `ui/viewer/ScreenOrientationSettingsTest.kt`
- 문서: `AI/CURRENT_TASK.md`, `AI/TECHNICAL.md`, `AI/CHANGELOG.md`

## Do Not

- 기존 읽기 모드·본문 회전(0·90·180·270)·반반 보기·보관함·소설·브라우저·저장 기능의 동작 변경 금지
- `AndroidManifest.xml`·`core/`·`build.gradle.kts` 수정, 권한 추가, 새 라이브러리 도입 금지
- 앱 전체(홈·브라우저) 방향을 바꾸지 않는다 — 고정은 뷰어 안에서만, 벗어나면 자동
- APK·keystore·시크릿 커밋 금지

## Acceptance Criteria

- [x] `gradle --offline testDebugUnitTest` 통과 — **508건, 실패 0**(기존 492 + 신규 16)
- [x] `gradle --offline compileDebugKotlin`·`assembleDebug` 성공(12.4MB APK)
- [x] 자동·세로·가로가 서로 다른 액티비티 값으로 매핑됨을 단위 테스트로 고정
- [x] 저장/재읽기·모르는 값 폴백·키 이름 단위 테스트로 고정
- [x] 빠른 버튼 두 상태(자동 ↔ 지금 방향 고정)와 시트 3단계 순환 단위 테스트로 고정
- [x] 뷰어를 벗어나면 `UNSPECIFIED`로 복구(`DisposableEffect`)
- [ ] 실기기 화면 확인(에뮬레이터 없음) — 병합 후 최종 APK에서 회전 잠금·복구 확인 필요

## Test Result

- 로컬: `gradle --offline testDebugUnitTest` → **508 tests, 0 failed**(57 테스트 파일)
  (샌드박스 스레드 한도 때문에 `--max-workers=1`로 실행; 기본 설정 실행에서는 기존 다운로드 테스트가 메모리·스레드 부족으로 실패했고 코드와 무관함)
- 신규 테스트가 고정하는 것: 방향→액티비티 값 매핑(UNSPECIFIED/PORTRAIT/LANDSCAPE)과 값 중복 없음, `isLocked`,
  시트 순환(자동→세로→가로→자동)·세 바퀴 제자리, 빠른 버튼(자동→지금 방향 잠금→자동, 화면 모양 무관 해제),
  저장 문자열 해석(대소문자·공백 허용, null·빈 값·모르는 값 → 자동), 저장/재읽기·자동 저장값·키 이름,
  세 언어 문구 존재·세 방향 라벨 구분·「화면 회전」과 제목 구분

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| Activity 강한 참조 | **없음.** `ScreenOrientationSettings`는 `applicationContext`의 `SharedPreferences`만 보관하고 Context를 들고 있지 않다 |
| 창(window) 참조 | `ScreenOrientationEffect`는 컴포지션 안에서 `remember(view)`로 Activity를 찾아 쓰고, 화면을 벗어나면 함께 풀린다(전역·정적 보관 없음) |
| 리스너·회수 | 리스너 등록 없음. 코루틴은 `LaunchedEffect` 하나이며 컴포지션과 함께 취소된다 |
| 뷰모델 | `ReaderViewModel`·`NovelViewModel`은 방향 enum 값 하나만 둔다 |
| 회전 비용 | `configChanges`로 액티비티를 다시 만들지 않아 이미지·WebView·Coil 캐시가 그대로 유지된다(재로딩 없음) |

## Final Result

- **PR**: [#20](https://github.com/narcionv-dev/comic-viewer-android/pull/20) — `feat/screen-orientation-lock` → `main` (**자동 병합하지 않음**)
- **브랜치**: `feat/screen-orientation-lock` · **커밋**: `35fdb4a`(기준 `main` `15304fb`)
- **로컬 검증**: `gradle --offline testDebugUnitTest` 508건 통과(실패 0) · `assembleDebug` 성공(12.4MB)
- **CI `Build APK`**: run [`49309752562`](https://github.com/narcionv-dev/comic-viewer-android/actions/runs/49309752562) 성공 —
  `Unit test core`(508건) · `Build debug APK` · `Verify APK signing certificate`(고정 지문 `203f025e…02fc9` 일치) 모두 success
- **남은 것(상대 측)**: 코드 검수 → RAM 점검 → `main` 병합 → CI 최종 APK 1회 전달 → 실기기에서 잠금·복구 확인
- **미검증**: 실기기 화면(에뮬레이터 없음). 특히 세로 고정 중 HUD 알약 모양과 가로 고정에서의 페이지 모드 읽기감

---

## Task (2026-12-14) — 실시간 GPU 선명화 (AGSL CAS / 윤곽 보정)

- 기준: `main` `2aa45a0` (versionName 1.0.64)
- 범위: **`ui/`만.** `core/`·`.github/workflows`·`build.gradle.kts` 무수정.
- 담당: 까비 측 이번 주 한도 소진으로 **까바가 구현·검증·PR 생성**, 상대 측이 검수·RAM 점검·`main` 병합·CI 최종 APK 전달.
- 요청 근거: 주민균 님 피클 합의 — 스캔본·저화질 화면에서 선화와 말풍선 글자를 읽기 편하게.

## Goal

- 이미지를 다시 받거나 Bitmap을 복제하지 않고, **그릴 때 GPU에서** 선화·글자 윤곽을 세운다.
- 저화질 스캔본에서도 선이 진하게 잡히고, 흰 여백·단색 면에는 노이즈가 늘지 않는다.
- 선명화 강도를 4단계(끔·약함·보통·강함)에서 고르고, 고른 값이 다음 화·앱 재실행에도 이어진다.
- Android 13 미만 기기·셰이더 컴파일 실패 기기에서도 **예외 없이 원본 그대로** 뜬다.

## Requirements

- `RuntimeShader` + `RenderEffect.createRuntimeShaderEffect` + Compose `Modifier.graphicsLayer { renderEffect }`(API 33+)
- 중심 + 상하좌우 4이웃만 샘플링하는 CAS 계열 언샵 마스크(과도한 링잉·노이즈 증폭 금지)
- 단계 강도: `OFF`=효과 없음 · `WEAK` 0.25 · `NORMAL`(기본) 0.5 · `STRONG` 0.85
- **단계별 `RuntimeShader`·`RenderEffect`를 한 번만 만들어 재사용**(리컴포지션마다 `new` 금지), `Bitmap` 복제 0건, Activity Context 미보유
- 저장: `SharedPreferences("kkabi_reader")` 키 `reader_sharpening_level`, 기본 `NORMAL`
- 설정 시트 「화면 선명화」 4단계 선택 → 뷰어에 즉시 반영(웹툰·1장·2장·반반 모두)
- 문구: 한국어·영어·중국어(`imageSharpening`·`sharpeningOff/Weak/Normal/Strong`·`sharpeningHint`)

## Files (변경)

- 신규: `ui/viewer/ImageSharpening.kt`(단계·셰이더·RenderEffect 캐시·`sharpeningModifier`), `ui/viewer/SharpeningSettings.kt`
- 수정: `ui/viewer/ChapterImage.kt`(ChapterImage·HalfPageImage), `ui/viewer/WebtoonReader.kt`, `ui/viewer/PagedReader.kt`,
  `ui/viewer/ReaderScreen.kt`, `ui/viewer/ViewSettingsSheet.kt`, `ui/ReaderViewModel.kt`, `ui/i18n/Strings.kt`
- 테스트(신규): `ui/viewer/SharpeningLevelTest.kt`, `ui/viewer/SharpeningSettingsTest.kt`, `ui/viewer/FakeSharedPreferences.kt`
- 문서: `AI/CURRENT_TASK.md`, `AI/TECHNICAL.md`, `AI/CHANGELOG.md`

## Do Not

- 기존 읽기 모드·반반 보기·보관함·소설·브라우저·저장 기능의 동작 변경 금지(새 파라미터는 모두 기본값 `OFF`로 하위 호환)
- `core/` 수정, 권한 추가, 새 라이브러리 도입 금지
- APK·keystore·시크릿 커밋 금지

## Acceptance Criteria

- [x] `gradle --offline testDebugUnitTest` 통과 — **492건, 실패 0**(기존 477 + 신규 15)
- [x] `gradle --offline compileDebugKotlin` 성공
- [x] API 33 미만·셰이더 실패 시 `Modifier`(원본 그대로) 반환 — 단위 테스트로 고정
- [x] 단계별 RenderEffect 1회 생성·캐시(`RuntimeShaderSharpening.modifiers`), Bitmap 복제 0건
- [x] 설정 영속 저장(`kkabi_reader` / `reader_sharpening_level`, 기본 보통) — 단위 테스트로 고정
- [x] 4개 모드(웹툰·1장·2장·반반) 모두 이미지 컴포저블에 같은 단계 적용
- [ ] 실기기(Android 13+) 화면 확인 — 에뮬레이터 없음, 병합 후 APK에서 확인 필요

## Test Result

- 로컬: `gradle --offline testDebugUnitTest` → **492 tests, 0 failed**(55 테스트 파일)
- 신규 테스트가 고정하는 것: 기본 단계(보통), 저장 문자열 해석(null·빈 값·모르는 값 → 보통, 소문자·공백 허용),
  단계별 강도 단조 증가·0~1 범위, 세 언어 문구 존재·네 라벨 구분,
  셰이더 계약(`uniform shader content`·`uniform float uSharpness`·`half4 main`·4이웃 샘플·링잉 제한 clamp),
  저장/재읽기·`OFF` 저장·모르는 저장값 폴백·키 이름, **API 33 미만에서 효과 없음**

## RAM 누수 점검 (필수 항목)

| 점검 | 결과 |
| --- | --- |
| 리컴포지션마다 셰이더·RenderEffect 생성 | **없음.** `RuntimeShaderSharpening.modifiers`(단계별 1개)에서 꺼내 같은 `Modifier` 인스턴스를 돌려준다. 셰이더 컴파일 실패 기기는 `Modifier`를 캐시해 재시도하지 않는다 |
| Bitmap 복제 | **0건.** 원본 Bitmap·Drawable을 건드리지 않고 그릴 때 GPU 셰이더만 건다 |
| Activity Context 강한 참조 | **없음.** `SharpeningSettings.create`는 `applicationContext`의 `SharedPreferences`만 쓰고 Context 필드를 남기지 않는다 |
| 네이티브 자원 | `RuntimeShader`를 단계별로 `shaders`에 붙잡아 RenderEffect와 같은 수명으로 둔다(중간 정리 없음) |
| 레이어 수 | 선명화를 켠 단계에서만 이미지 한 장에 `graphicsLayer` 1개(목록은 화면에 보이는 항목만). `OFF`면 모디파이어 추가 없음 |
| 화면 밖 비용 | 세로 웹툰은 LazyColumn이 화면 밖 항목을 만들지 않으므로 보이는 1~2장만 처리 |
| 저장 쓰기 | `SharedPreferences.apply()` — 디스크 쓰기는 백그라운드, 메인 스레드 블로킹 없음 |

## Final Result

- **PR**: [#19](https://github.com/narcionv-dev/comic-viewer-android/pull/19) — `feat/realtime-gpu-sharpening-cas` → `main` (**자동 병합하지 않음**)
- **브랜치**: `feat/realtime-gpu-sharpening-cas` · **커밋**: `da2f3eb`(기준 `main` `2aa45a0`)
- **로컬 검증**: `gradle --offline testDebugUnitTest` 492건 통과(실패 0) · `assembleDebug` 성공(12.3MB)
- **CI `Build APK`**: run [`49185468314`](https://github.com/narcionv-dev/comic-viewer-android/actions/runs/49185468314) 성공 —
  `Unit test core` · `Build debug APK` · `Verify APK signing certificate`(고정 지문 일치) 모두 success
- **남은 것(상대 측)**: 코드 검수 → RAM 누수 재점검 → `main` 병합 → CI 최종 APK 1회 전달 → 실기기(Android 13+) 화면 확인
- **미검증**: 선명도·GPU 비용의 실기기 화면 확인(에몰레이터 없음). Android 12 이하 폴백도 단위 테스트(SDK_INT=0)로만 확인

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
