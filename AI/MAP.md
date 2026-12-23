# comic-viewer-android MAP — 1장 구조 지도

안드로이드 만화·소설 뷰어(까비뷰어 · 클릭뷰어, `com.kkabi.comicviewer`) 단일 Gradle 모듈.
Kotlin 2.0.21 · Jetpack Compose(Material 3) · AGP 8.7.3 · Gradle 8.9 · JDK 17 · minSdk 26 / target 35.
이 파일은 **길찾기 색인만** 담는다(규칙은 `AI/MASTER.md`, 상세는 `AI/TECHNICAL.md`, 최신 지시·결과는 `AI/CURRENT_TASK.md`).

## AI 문서 역할
- `AI/MASTER.md` 목적·기능 기준·역할·보호 규칙 · `AI/CURRENT_TASK.md` 현재 지시/결과 · `AI/CHANGELOG.md` 변경 이력
- `AI/TECHNICAL.md` 기술 구조·저장소·API · `AI/DESIGN.md`·`AI/UX.md` 화면 기준
- `AI/specs/P1_IMAGE_DIGGING_PARSER.md` P1 SPA 이미지 디깅 파서·다운로드 큐 통합 상세 스펙(까바 PR #23에서 정리)

## 클릭뷰어 개선 로드맵 (P0~P2)
| 단계 | 내용 | 상태 |
| --- | --- | --- |
| P0-0 | 클릭뷰어 1.0.82 기준선 이식 — `localapi/*.java` 14개 + Kotlin 연결 5파일(`ApiSettings.init`·`ApiSettingsSection`·`CookTap.tryOpen`·`comicPageUrl`·`MarumaruNovelSource`) | ✅ PR #22 `0ec8a8b` (v1.0.74, 590/590). 실기기 덮어쓰기·보존 확인 남음 |
| P0-1 | 버전 관리형 전체 백업/복원 — `core/backup/` 엔진(PR #24 `a8e5dac`) + `ui/home/BackupSection`(SAF 저장/열기·미리보기·병합/덮어쓰기, 이 PR) | 🟡 core·ui 완료, 병합·실기기 확인 대기 |
| P0-2 | 오류 원인별 안내·재시도 — 도메인 오류 타입(네트워크/타임아웃/401·403/429/404/5xx/파싱/이미지), `Retry-After`, 사이트 접속·회차 이미지 분리 진단, 실패 요청만 재시도 | 🟡 core 완료(PR #27 `ad17eea` — `core/error/` `ViewerError`·`ErrorClassifier`·`RetryPolicy`, `DownloadIssue.viewerError`) + ui 완료(PR #28 `feat/p0-2-error-ui` — `ui/error/ErrorUiModel`·`ui/i18n/ErrorUiStrings`·`ui/components/ViewerErrorCard`, Home·Reader·Novel 연결, 테스트 28건), 검수·병합·실기기 대기 |
| P0-3 | Firecrawl 외부 전송 사전 고지 — 최초 동의 다이얼로그, 기본 꺼짐, 동의 전 요청 0건, 철회 가능 — `FirecrawlConsent`·`FirecrawlUi` 닫힘 가드·`ApiSettingsSection` 고지/검토 대화상자(PR #26) | 🟡 PR #26, 검수·병합·실기기 대기 |
| P1-1 | 다운로드 큐 — 대기열·일시정지/재개·앱 재시작 후 이어받기·중복 스킵·Wi-Fi 전용·100화 목록 수집 0% 고착 해소 | 🟡 core 완료(PR #30 `8271eee` — `core/dig/DigDownloadQueue`: `queue_v1.json` 영속·회차 동시성 2(1~3)·이미지 동시성 3(2~3)·`.partial/progress.json` 검증 지점·누락/손상 장만 재다운로드·429 `Retry-After` 대기·저장 공간 체크·형식 3 `meta.json`) + ui 완료(PR #31 `feat/p1-dig-ui` — `ui/dig/DigUiModel`·`DigQueueSheet`, `DownloadCenter.digQueue`·`DIG_QUEUE` 알림·홈/뷰어 배지·시트, 테스트 34건). Wi-Fi 전용·100화 목록 0% 고착은 후속 |
| P1-2 | 파서 분리 + 선언형 JSON 규칙 — `SiteParser`/`SourceParser`, 사이트별 구현 분리, 규칙 JSON(`ruleVersion`·해시/서명 검증·롤백), 샘플 HTML 픽스처 | 🟡 core 3사 파서 완료(PR `feat/p1-core-parsers` — `core/parser/` `SiteParser` 3함수·`CookManaSiteParser`·`KmanaSiteParser`·`MarumaruSpaParser`·`ConfigJsParser`/`SiteConfigCache`·`PageFetcher`·`ApiSettings.originRevision()`). 선언형 규칙 JSON 편집기·서명 검증은 후속 |
| P1-3 | 네트워크·이미지 안정화 — OkHttp 타임아웃·멱등 재시도·single-flight, WebView 쿠키 공유, Coil 캐시 상한·프리페치·OOM 복구 | ⬜ 예정 |
| P1 후속 | SPA 이미지 디깅 파서 & 다운로드 큐 통합 — 3사(쿡마나·kmana·마루마루) `SiteParser`·도메인/CDN 호출 시점 추적·3단 폴백(정적 HTML→API/JSON→WebView 스크롤 DOM)·영속 큐·장 수 대조·누락 보고·부분 실패 복구 → 상세: `AI/specs/P1_IMAGE_DIGGING_PARSER.md`(까바 PR #29) | 🟡 core 완료(PR #30 `8271eee`) + ui 완료(PR #31 `feat/p1-dig-ui` — `ui/dig/` 진행·부분 완료·누락 재시도·도메인 변경 안내·오류 카드 연동). `WebViewDomCollector` ui 교체·실기기 확인은 후속 |
| P2-1 | 리더 UX — 자동 스크롤(속도 3단계·탭 일시정지·회차 초기화), 터치 영역 프리셋(기본=기존 동작), 야간 색온도(0%=오버레이 없음·원본), 방향 고정 `DisposableEffect` 가드·원래 방향 복원, TalkBack·확대 가드 | ✅ PR #33 병합(`c9185f8`, PR CI #108 · main CI #109 고정 서명 일치) — `ui/viewer/ReaderUxModel`(순수 Kotlin)·`ReaderUxSettings`·`ReaderScreen`/`ViewSettingsSheet`/`PagedReader`/`WebtoonReader`/`ZoomBox`/`ScreenOrientationSetting` 연결, `ReaderUiStrings`, 테스트 32건(main 병합 트리 954건). 실기기 확인 대기 |
| P2-2 | 보관함 검색·필터 — 제목/작가 검색, 읽음/안 읽음/다운로드 완료/즐겨찾기 필터, 정렬, 1,000개 300ms, 필터 상태 유지 | ✅ PR #34 병합(`19545c7`, PR CI #113 · main CI #114 고정 서명 일치) — `core/library/`(PR #32 `LibraryItem`·`LibraryFilterState`·`LibraryQueryEngine`·`LibraryItemMapper`, 테스트 54건) + ui(PR #34 `ui/home/LibraryUiModel`·`LibraryFilterSettings`·`LibraryFilterBar`, `LibraryUiStrings`, `HomeScreen`·`ReaderViewModel` 연결, 테스트 29건, main 병합 트리 983건). 실기기 확인 대기 |
| P2-3 | 빌드·품질 — R8 축소·리소스 축소·keep 규칙, 16KB 페이지 정렬(`zipalign -c -P 16`, arm64-v8a `.so`), lint 0 error, Bitmap/WebView/CoroutineScope 누수 0건 | ✅ PR [#36](https://github.com/narcionv-dev/comic-viewer-android/pull/36) 병합(`63c8494`) + 워크플로 `0581528` · main CI run `50711824360`(#122) 성공·고정 서명 일치 · 최종 APK `까비뷰어_v1.0.122_final.apk`(2,280,729 bytes, versionCode 122)·`zipalign -c -P 16` 통과 · 테스트 1008건·lint 0 error. 실기기 확인 대기 |
| P2-4 | 리더 이미지 프리로드 — 우선순위 계획(첫 3장·앞 1·뒤 3 메모리+디스크, +4..+8 디스크 전용), Coil 2.7.0 `ImageLoader.enqueue`/`Disposable` 취소, 동시 2건 상한, 실패 가드, ON_STOP/dispose 정리 + P2-2 필터 초기화 경합 보완 | ✅ PR [#35](https://github.com/narcionv-dev/comic-viewer-android/pull/35) 병합(`530f514`, PR CI run `50706274821` · main CI run `50707559660` 고정 서명 일치) — `ui/viewer/ReaderPreloadPlan`(순수 Kotlin)·`ReaderImagePreloader`·`ComicImages.imageLoader`·`ChapterImage` 공유 캐시 키, `PagedReader`·`WebtoonReader`·`ReaderScreen` 연결, `HomeScreen`·`LibraryUiModel` 경합 보완, 테스트 25건(1008건 통과). 실기기 확인 대기 |
| P2-5 | 일본어 만화 자동 OCR → 한국어 온디바이스 번역 → 원본 위 Overlay / 배경 복원(Inpainting) 합성 — ML Kit `text-recognition-japanese 16.0.1`·`translate 17.0.3`, 번역 캐시(디스크 JSON+합성 PNG), 모델 관리, 클라우드 스텁(기본 OFF·외부 전송 고지), HUD 모드/상태 배지, 설정 시트 | 🟡 PR `feat/manga-ja-ko-translation` — `core/translation/` 17파일·`ui/translation/` 7파일, `ChapterImage`/`PagedReader`/`WebtoonReader`/`ReaderScreen`/`ViewSettingsSheet` 연결, `proguard-rules.pro` ML Kit keep, 테스트 90건(1108건 통과)·lint 0 error·debug APK 16KB 정렬(ML Kit `.so` 포함). release R8은 CI 확인 대기, 실기기 확인 대기 |

## 디렉토리 · 핵심 파일
| 경로 | 역할 |
| --- | --- |
| `app/src/main/java/com/kkabi/comicviewer/MainActivity.kt` | 진입점. `ApiSettings.init(this)`·`ComicViewerApp()` |
| `core/backup/` | **P0-1 백업 엔진(이 PR)** — `BackupModels`·`BackupJson`·`BackupCodec`·`BackupArchive`·`BackupEngine`·`AndroidBackupStores` |
| `core/error/` | **P0-2 오류 분류·재시도** — `ViewerError`(`ViewerErrorCategory`·`ViewerErrorScope`·`ErrorSanitizer`)·`ErrorClassifier`(HTTP/예외/HTML/다운로드 결과·`Retry-After`)·`RetryPolicy`(viewer 3회·download 6회, `core/download`에 `typealias`) |
| `core/parser/` | **P1 3사 통합 파서** — `SiteParser` 3함수(`listWorks`·`listEpisodes`·`extractImageUrls`)·`SiteParserRegistry`·`CookManaSiteParser`·`KmanaSiteParser`·`MarumaruSpaParser`·`MarumaruDomParser`·`KmanaUrlBuilder`/`CookManaUrlBuilder`·`ConfigJsParser`/`SiteConfigCache`·`PageFetcher`/`OkHttpPageFetcher`·`SiteOrigins`(`ApiSettingsOrigins`)·`EphemeralWebViewDomCollector`(`DynamicDomCollector` core 참고 구현) |
| `core/dig/` | **P1 공통 영속 다운로드 큐** — `DigDownloadQueue`(`snapshot`·`events`·`enqueue`·`pause`/`resume`·`cancel`/`retry`/`retryMissing`/`remove`·`reportImageDecodeFailure`·`setChapterConcurrency`)·`DigQueueModels`(`DigItemState`·`DigQueueItem`·`DigQueueSnapshot`·`DigQueueEvent`·`DigEnqueueRequest`·`MissingImagesReport`·`DomainChangeNotice`·`StorageShortfall`·`StorageSpaceChecker`)·`DigQueueJson`(`queue_v1.json`·`progress.json`·형식 3 `meta.json`) |
| `core/library/` | **P2-2 보관함 검색·필터·정렬 엔진(PR #32)** — `LibraryItem`(`isStarted`·`isRead`·`isFinished`·`isInProgress`·`progressPercent`)·`LibraryFilterState`/`LibraryReadFilter`/`LibrarySort`(+JSON `toJson`/`fromJson`)·`LibraryQueryEngine`(`apply`/`filter`/`sort`/`matches`)·`LibraryItemMapper`(`fromLibraryEntry`/`fromFavorite`/`fromRecent`/`fromDownloaded`·`merge`·`hostOf`) |
| `core/translation/` | **P2-5 일본어 OCR·번역 코어(신규)** — `TranslationModels`(`IntBox`·`OcrRegion`·`TranslationRegion`·`TranslationMode`·`TranslationCacheKey`)·`TranslationSettings`·`TranslationSettingsStore`(`kkabi_translation`/`translation_settings_v1`)·`TranslationCoordinateMapper`(순수 좌표: OCR↔원본↔뷰어↔화면, Fit/FillWidth, zoom/pan, 90° 회전, 반반 자르기)·`OcrEngine`·`MlKitJapaneseOcrEngine`·`MangaTextGrouper`(세로쓰기 순서·말풍선 묶기·대사/효과음/캡션 분류)·`TranslationEngine`·`OnDeviceTranslationEngine`(ML Kit ja→ko)·`CloudTranslationEngine`(스텁)·`TranslationCache`(디스크 JSON·버전 무효화·손상 복구)·`InpaintingEngine`·`TextMaskGenerator`·`LocalInpaintingEngine`(단색/흰 말풍선)·`CloudInpaintingEngine`(스텁)·`TranslationImageRenderer`·`TranslationTextLayout`·`AndroidTranslationImageRenderer`·`AndroidRenderedImageStore`(PNG)·`PageTranslationProcessor`(상태·현재 페이지 우선·취소·fallback)·`TranslationModelManager` |
| `ui/translation/` | **P2-5 번역 UI(신규)** — `TranslationRepository`(캐시+엔진+모델관리자+Coil 페이지 로더)·`TranslationSession`(`TranslationPageUi`·`TranslationRenderSpec`, Compose 상태·페이지 요청/취소·모델 다운로드)·`TranslationUiModels`(영역 필터·표시 모드 fallback·배지)·`TranslationUiStrings`(별도 문구)·`TranslationOverlay`(원본 위 번역 레이어)·`TranslationImage`(합성 이미지)·`TranslationBadge`(HUD 모드 알약·진행 배지)·`TranslationSettingsSection`(설정 시트 구역·클라우드 고지 대화상자·모델 관리) |
| `ui/error/` | **P0-2 오류 안내 UI 모델** — `ErrorUiModel`·`ErrorUi`(원인 9종×범위 2종 문구, `showRetry`/`showBrowser`/`showCopy`, `retryWaitText`, `safeBrowserUrl`, `diagnostics`, `viewerErrorOf`/`downloadFailureMessage`) |
| `ui/dig/` | **P1 다운로드 큐 UI(이 PR)** — `DigUiModel`(`DigQueueUi`·`DigItemUi`·`DigNotice`·`DomainChangeUi`·`StorageShortfallUi`·`MissingListUi`; 확정/불확정 진행·부분 완료·`missingPageNumbers`·동시성 2~3·도메인 변경·저장 공간·`ErrorUiModel` 연동)·`DigQueueSheet`(`DigQueueSheet`·`DigQueueSection`·`DigQueueItemCard`·`DigQueueBadge`·`DigQueueEntryRow`·`DigNoticeCard`·`DigQueueActions`·`rememberDigClock`) |
| `core/FavoritesStore.kt` | 즐겨찾기·보관함 DataStore(`comic_favorites`: `favorites_json`·`library_json`) |
| `core/ReaderPositionStore.kt` | 이어보기 위치·최근 기록 DataStore(`reader_positions`: `pos_<sha1>`·`recent_json`) |
| `core/ChapterDownloadStore.kt`·`ChapterBatchDownloader.kt` | 오프라인 저장(회차 폴더·파일), 묶음 저장(5~100화) |
| `core/export/` | Quick Share 내보내기 — `ComicZipExporter`·`EpubExporter`·`ShareExports`·`ComicShareExports`·`NovelShareExports`·`ExportNames` |
| `core/download/` | `DownloadEngine`·`DownloadConfig`(`kkabi_download`: 동시성·호스트 제한)·`CookieBridge`·`ImageValidation`·`DownloadLog` |
| `core/source/` | `ComicSiteSource`·`ComicSiteSourceRegistry`·`ComicUrls`·`GenericComicSiteSource`·`ManatokiComicSiteSource` |
| `core/` 소설 | `NovelModels`·`NovelExtractor`·`NovelRepository`·`NovelStore`·`MarumaruNovelSource`·`NovelJson`·`TxtExporter`·`NovelBatchDownloader` |
| `core/` 기타 | `ComicExtractor`·`ComicRepository`·`ComicModels`·`ReadPurgeController`·`HalfSplitHelper`·`ImageFilter`·`SeriesFolders`·`SeriesInfo`·`NextChapterPreloader` |
| `localapi/` (Java 14+1) | 1.0.82 기준선 — `ApiSettings`(주소 4개 `kkabi_api_settings_v1`·이전값·백업/복원·설정 행, P1에서 `cookOrigin`·`kmanaOrigin`·`marumaruOrigin`·`originRevision()` 공개 헬퍼 추가), `Origin`(HTTPS 정규화), `ComicRoute`(cookmana↔kmana10), `CookLink`/`CookTap`/`CookWeb`/`CookViewer`/`CookDiagnostic`/`SafeReport`, `NovelLink`/`NovelSite`/`NovelWeb`, `FirecrawlCore`/`FirecrawlUi`/`FirecrawlConsent` |
| `ui/home/` | `HomeScreen`(만화/소설 탭·목록·보관함 검색·필터·정렬 막대·저장 큐 배지·안내 배너)·`LibraryUiModel`(P2-2 순수 Kotlin 모델 — 칩·요약·빈 결과·디바운스·배지)·`LibraryFilterSettings`(`kkabi_reader`의 `library_filter_state` 저장)·`LibraryFilterBar`(검색창·필터/토글/정렬 칩·빈 결과·semantics)·`HomeSettingsSheet`(설정 시트·`DigQueueEntryRow`)·`ApiSettingsSection`(Material 3 Compose UI, PR #23 · `onOriginChanged`)·`BackupSection`(P0-1 전체 백업/복원 SAF·미리보기)·`BackupUiModel`·`HomeTabNavigation`·`FolderExpansion` |
| `ui/viewer/` | `ReaderScreen`·`PagedReader`·`WebtoonReader`·`ZoomBox`·`ReaderMode`·`ReaderModePreference`·`AutoNextChapter`·`ImageSharpening`·`SharpeningSettings`·`ScreenOrientationSetting`·`ViewSettingsSheet`·`ChapterImage`·`ComicImages`·`ReaderUxModel`·`ReaderUxSettings`·**`ReaderPreloadPlan`(P2-4 순수 Kotlin 계획)·`ReaderImagePreloader`(Coil 2.7.0 리더 프리로더)** |
| `ui/novel/` | `NovelHome`·`NovelReaderScreen`·`NovelViewModel`·`NovelService`·`NovelRecentStore`·`NovelSettingsStore`·`NovelExport`·`NovelPageReader`·`NovelPaginator` |
| `ui/browser/` | `BrowserState`·`BrowserWindow`·`BrowserUrl`·`BrowserTeardown`·`DownloadSession`·`SessionCookieBridge`·`RenderedHtml` |
| `ui/share/` | `QuickShare`(FileProvider `ACTION_SEND`)·`ShareDialogs` |
| `ui/data/SettingsStore.kt` | 테마·언어·읽기 기본값 DataStore(`ui_settings` 9키) |
| `ui/i18n/` | `Strings.kt`(`UiStrings` **245항목 — 새 문구 추가 금지**, JVM 인자 255 한도), `ShareStrings.kt`·`ApiSettingsStrings.kt`(PR #23, P0-3 Firecrawl 고지 문구 포함)·`BackupUiStrings.kt`(P0-1 백업/복원 문구)·`ErrorUiStrings.kt`(P0-2 오류 안내 문구)·`DigUiStrings.kt`(P1 다운로드 큐 문구)·`ReaderUiStrings.kt`(P2-1 리더 UX 문구)·`LibraryUiStrings.kt`(P2-2 보관함 검색·필터·정렬 문구) |
| `ui/theme/`·`ui/components/`·`ui/viewer/BatchSaveModel` 등 | Material 3 테마, 공용 UI 키트·카드·글리프 — `ViewerErrorCard`(P0-2 원인별 오류 카드·행동 버튼)·`NeedsBrowserCard` |
| `download/` | `DownloadCenter`(`digQueue: DigDownloadQueue`·`siteParsers`·큐 제어 래퍼)·`DownloadService`·`DownloadNotifications`·`DownloadSnapshot`(`Kind.DIG_QUEUE`) |
| `app/src/test/.../core/backup/` | P0-1 엔진 테스트 4파일 38건 — 왕복·보안·깨진 백업/롤백·스트림/주소 규칙 |
| `app/src/test/.../ui/home/BackupUiTest.kt` | P0-1 ui 테스트 18건 — 파일 이름·미리보기 모델·오류/결과 문장·문구·컴파일 클래스 SAF/IO/누수 계약 |
| `app/src/test/.../ui/error/ErrorUiModelTest.kt` | P0-2 ui 테스트 28건 — 9종×2종 문구·재시도/브라우저/대기 포맷·`safeSummary` 진단 복사·`http(s)` 검증·예외/다운로드 연결·컴파일 계약 |
| `app/src/test/.../ui/dig/DigUiModelTest.kt` | P1-dig-ui 테스트 34건 — 확정/불확정 진행·부분 완료·`missingPageNumbers`·페이지 표시 불일치·429 대기·동시성 2~3·도메인 변경·저장 공간·이벤트 안내·`ErrorUiModel` 연동·`DigUiStrings`/`UiStrings` 무수정·`DownloadCenter`/`DigDownloadQueue`/화면 연결·누수 계약 |
| `app/src/test/.../ui/viewer/ReaderPreloadTest.kt` | P2-4 리더 프리로드 테스트 22건 — 첫 3장 우선·앞 1/뒤 3 메모리 범위·원거리 +4..+8 디스크 전용·경계 클램프·중복/범위 불변식·stale 키·동시 상한 2/우선순위·메모리/디스크 정책·referer 폴백·범위 밖만 취소·중복 방지·실패/예외 가드·오프라인 건너뛰기·cancelAll/재시작/늦은 콜백·컴파일 계약(순수 Kotlin·Coil 2.7.0·DigDownloadQueue 무접촉·리더 연결) |
| `app/src/test/.../ui/home/LibraryUiModelTest.kt` | P2-2 ui 테스트 32건 — 검색어 디바운스 경합 보완(`shouldApplyDebouncedQuery`·`syncedQueryInput`) 3건 포함 — 읽음 필터/토글/정렬 칩·상태 변환·검색어 정리/200자·디바운스/즉시·`filterActive`·요약/빈 결과·`merge`→`query` 엔진 등가(읽음 5종·토글·검색·작가·AND·제목 정렬·0건·빈 목록)·카드 배지·`LibraryUiStrings`/`UiStrings` 무수정·`LibraryFilterSettings` 왕복/손상/키 충돌·컴파일 연결·누수 계약 |
| `app/src/test/.../localapi/FirecrawlConsentTest.kt` | P0-3 테스트 10건 — 고지 필수 문구·문구 일치·동의/거절 상태 전이·`FirecrawlUi` 닫힘 가드·`ApiSettingsSection`/`CookViewer` 연결 |
| `app/src/test/.../core/parser/` | P1 파서 테스트 58건 — `ConfigJsTest` 13(파싱·CDN 정규화·캐시 무효) · `CookKmanaParserTest` 21(API/HTML/folder3/folder2/dnsSrc2→3·도메인 변경·오류 분류·목록) · `MarumaruParserTest` 15(정적 HTML→API→DOM 폴백) · `ApiSettingsBindingTest` 5(리플렉션 도메인 추적) · `WebViewCollectorContractTest` 4(정리·누수 계약) |
| `app/src/test/.../core/dig/DigDownloadQueueTest.kt` | P1 큐 테스트 23건 — 완료·형식 3 meta·동시성 상한·장 수 대조/누락·빠진 장 재시도·RetryPolicy/429·CDN 폴백·NEEDS_BROWSER·중복 스킵·`.partial` 이어받기/손상 복구·재시작 복원·저장 공간·손상 장 재다운로드·도메인 변경·`ComicExtractor` 연동 |
| `app/src/test/.../core/library/` | P2-2 테스트 54건 — `LibraryQueryEngineTest` 41(검색 대소문자·한글/영문·공백·NFC·여러 단어, 읽음 필터 5종, 다운로드/즐겨찾기 조합, 정렬 가나다·영문·자연 숫자·동률, 항목 계산 값, JSON 왕복·안전 복원, 1,000개 300ms 성능) · `LibraryItemMapperTest` 13(저장소 모델 4종 매핑·`merge`·`hostOf`·엔진 연동) |

## 저장소 키 (P0-1 백업 허용 목록 — 이 밖은 백업하지 않음)
| 저장소 | 파일 | 백업 허용 키 |
| --- | --- | --- |
| `comic_favorites` DataStore | `comic_favorites.preferences_pb` | `favorites_json` · `library_json` |
| `reader_positions` DataStore | `reader_positions.preferences_pb` | `pos_<hex>` · `recent_json` |
| `ui_settings` DataStore | `ui_settings.preferences_pb` | `theme_mode`·`language`·`default_mode`·`last_reader_mode`·`split_order`·`rotation_degrees`·`hide_small_images`·`keep_screen_on`·`tap_zone_guide` |
| SharedPreferences | `kkabi_api_settings_v1` | `novel_site_origin`·`episode_api_origin`·`comic_cook_page_origin`·`comic_k_page_origin` (기본값: `https://marumaru118.com`·`https://api.storagewebtoon.store`·`https://cookmana.com`·`https://kmana10.net`) |
| **백업 제외(절대 열지 않음)** | `firecrawl_options`·`noBackupFilesDir/firecrawl.bin`·AndroidKeyStore `clickviewer_firecrawl_key_v1`, 쿠키·토큰, `kkabi_api_settings_v1`의 `previous_*` | — |
| 기타 기기 설정(백업 범위 밖) | `kkabi_reader`(`auto_delete_read_chapters`·`reader_screen_orientation`·`reader_sharpening_level`·`reader_auto_scroll_speed`·`reader_tap_zone_preset`·`reader_night_warmth`·`library_filter_state`), `novel_reader`(`recent_novels`·글자 크기 등), `kkabi_download`, `kkabi_translation`(`translation_settings_v1`), `cacheDir/translation_cache/`(번역 캐시 JSON·합성 PNG) | P0-1 후속 확장 후보 |

## P1 `core/parser/`·`core/dig/` 공개 API (까바 `ui/dig/` 연결용)
- `core/parser/` — `SiteParser` 3함수(`listWorks`·`listEpisodes`·`extractImageUrls`) · `ParserContext(fetcher, dom, origin, configCache)` · `ParseOutcome.Success(value, stage)`/`Failure(error: ViewerError)` · `ExtractionStage(STATIC_HTML·API_JSON·DYNAMIC_WEBVIEW)` · `CountSource(API_COUNT·PAGE_DISPLAYED·UNKNOWN)` · `DigImage(index 0부터, url, cdnHost, referer, fallbackUrl, fallbackCdnHost)` · `ExtractedEpisode(pageUrl, title, workId, episodeId, images, expectedCount, expectedCountSource, prevUrl, nextUrl, cdnHosts, seriesTitle, seriesKey)` · `DynamicDomCollector`/`DynamicCollectRequest`/`DynamicCollectResult(Collected·Blocked·Failed·Cancelled)` · `SiteParserRegistry.default()`/`create(...)` · `EphemeralWebViewDomCollector(context)`(core 참고 구현)
- `core/dig/` — `DigDownloadQueue(context | chaptersDir/stateDir, ...)`: `snapshot: StateFlow<DigQueueSnapshot>` · `events: SharedFlow<DigQueueEvent>` · `enqueue(List<DigEnqueueRequest>): EnqueueResult` · `pause()`/`resume()` · `cancel(url)` · `retry(url)` · `retryMissing(url)` · `remove(url)` · `reportImageDecodeFailure(url, index 0부터)` · `setChapterConcurrency(1~3)` · `item(urlOrId)` · `awaitIdle()` · `close()`
- 모델 — `DigItemState(QUEUED·EXTRACTING·DOWNLOADING·WAITING_RETRY·PARTIAL·COMPLETED·FAILED·NEEDS_BROWSER·PAUSED·CANCELLED)` · `DigQueueItem`(스펙 필드 + `missingPageNumbers` 1부터 · `expectedCountSource` · `originAtEnqueue` · `storageShortfall`) · `DigQueueSnapshot(items, running, paused, activeChapters, chapterConcurrency, storageWarning, restoreWarning)` · `DigQueueEvent(DomainChanged·StorageBlocked·MissingReported·BrowserRequired·ItemFinished·RestoreWarning)` · `DigEnqueueRequest(url, title, seriesTitle, parserId, images, expectedCount, expectedCountSource, prevUrl, nextUrl, workId, episodeId, chapter)` · `MissingImagesReport(expected, collected, missingIndices, pageDisplayed)` · `DomainChangeNotice(siteLabel, siteTargetKey, oldOrigin, newOrigin, affectedItems)` · `StorageShortfall(requiredBytes, availableBytes)`
- 저장: `filesDir/download_queue/queue_v1.json` · `filesDir/downloaded_chapters/{해시}.partial/{001.ext, progress.json}` → 완료 시 `{해시}/{001.ext…, meta.json(형식 3, 기존 v2 호환)}`. 회차 동시성 기본 2(1~3), 이미지 동시성 기본 3(2~3). `DigQueueItem.missingIndices`는 **0부터**, 화면 표시는 `missingPageNumbers`(1부터).
- `DataStore`·`SharedPreferences` 변경: `kkabi_api_settings_v1`의 `previous_*`·`firecrawl_*` 무변경. `ApiSettings.originRevision()`은 메모리 `AtomicLong`(읽기 전용 헬퍼).

## P2-2 `core/library/` 공개 API (까바 `ui/` 연결용)
- `LibraryItem(url, title, author="", isFavorite=false, isDownloaded=false, readCount=0, totalCount=0, lastReadAtMillis=0L, addedAtMillis=0L, tags=emptyList(), source="", finished=false)` · 계산 값 `id`(=url)·`isStarted`·`isRead`·`isFinished`·`isInProgress`·`progressPercent`
- `LibraryFilterState(query="", readFilter=ALL, downloadedOnly=false, favoritesOnly=false, sort=RECENT_READ)` · `LibraryFilterState.DEFAULT` · `isDefault` · `toJson()` / `LibraryFilterState.fromJson(raw: String?)`(순수 Kotlin JSON, 깨진 값·모르는 enum은 기본값)
- `LibraryReadFilter(ALL·UNREAD·READ·IN_PROGRESS·FINISHED)`(READ=읽은 적 있음/읽는 중 포함, UNREAD=시작 전, IN_PROGRESS=읽는 중 & 미완독, FINISHED=완독) · `LibrarySort(RECENT_READ·TITLE_ASC)`
- `LibraryQueryEngine.apply(items, state)` · `filter(items, state)` · `sort(items, sort)` · `matches(item, state)` — 제목·작가 대소문자 무시 검색(앞뒤·연속 공백 무시, NFC, 여러 단어 AND), RECENT_READ(내림차순→제목→주소)·TITLE_ASC(한국어 Collator+숫자 자연 순→주소)
- `LibraryItemMapper.fromLibraryEntry(...)`·`fromFavorite(...)`·`fromRecent(...)`·`fromDownloaded(...)`·`merge(library, favorites, downloads, recents)`·`hostOf(url)`
- 사용 흐름: `val items = LibraryItemMapper.merge(vm.library, vm.favorites, downloads, recents)` → `val shown = LibraryQueryEngine.apply(items, filterState)` → 저장 `filterState.toJson()` / 복원 `LibraryFilterState.fromJson(saved)`
- ui 연결(PR `feat/p2-2-library-ui`): `ui/home/LibraryUiModel`이 위 흐름을 `query(items, state)`로 감싸 요약("전체 N · 표시 M")·빈 결과·칩 목록·배지를 만든다. `LibraryFilterSettings`가 `kkabi_reader`의 `library_filter_state`에 JSON을 저장·복원하고, `ReaderViewModel.libraryFilter`·`LibraryFilterBar`가 `HomeScreen` 보관함 탭에 연결된다.

## P0-1 `core/backup/` 공개 API (까바 ui 연결용)
- `AndroidBackup.engine(context: Context): BackupEngine` (applicationContext만 사용)
- `BackupEngine`:
  - `suspend fun exportBytes(): BackupExportResult`
  - `suspend fun exportTo(output: OutputStream): BackupExportResult`
  - `suspend fun inspect(bytes: ByteArray): BackupInspection` / `inspect(input: InputStream)`
  - `suspend fun restore(document: BackupDocument, mode: RestoreMode): BackupRestoreResult`
  - `suspend fun restore(bytes: ByteArray, mode: RestoreMode)` / `restore(input: InputStream, mode: RestoreMode)`
- `BackupInspection.Valid(preview, document)` / `Invalid(error)` · `BackupPreview`(schemaVersion·createdAt·counts·currentCounts·warnings·favoriteCount·readingPositionCount·apiUrlCount·hasCurrentData)
- `RestoreMode.MERGE` / `OVERWRITE` · `BackupErrorCode`(EMPTY_ARCHIVE·INVALID_ZIP·LIMIT_EXCEEDED·MISSING_MANIFEST·INVALID_MANIFEST·UNSUPPORTED_SCHEMA_VERSION·INVALID_SCHEMA_VERSION·MISSING_FILE·UNEXPECTED_FILE·CHECKSUM_MISMATCH·INVALID_JSON·INVALID_CONTENT·INVALID_URL·LIVE_READ_FAILED·RESTORE_FAILED·IO_ERROR)
- ZIP 컨테이너: `manifest.json`(format=`kkabi-backup`·app=`com.kkabi.comicviewer`·schemaVersion=1·createdAt·files[{name,bytes,sha256}]) + `favorites.json`·`reader_positions.json`·`ui_settings.json`·`api_urls.json`. 상위 스키마 거부, SHA-256 검증, 경로/중복/크기 제한.

## P2-5 `core/translation/`·`ui/translation/` 공개 API 요약
- 모델: `OcrRegion(id, text, boundingBox: IntBox, confidence, orientation, blockId, lineId, type)` · `TranslationRegion(id, sourceText, translatedText, boundingBox, orientation, type)` · `TranslationMode(ORIGINAL·OVERLAY(기본)·RENDERED)` · `TranslationCacheKey(imageHash, sourceLanguage="ja", targetLanguage="ko", ocrVersion, translationVersion, processingVersion)` · `TranslationSettings`(`normalized()`, `shouldTranslate`, `effectiveMode()`, `cloudReady()`, `toJson()`/`fromJson`)
- 엔진: `OcrEngine`(`MlKitJapaneseOcrEngine`) · `TranslationEngine`(`OnDeviceTranslationEngine`, `CloudTranslationEngine` 스텁) · `InpaintingEngine`(`LocalInpaintingEngine`, `CloudInpaintingEngine` 스텁) · `TranslationImageRenderer`(`AndroidTranslationImageRenderer`) · `RenderedImageStore`(`AndroidRenderedImageStore`)
- 파이프라인: `PageTranslationProcessor.requestPage(scope, PageTranslationRequest(pageKey, imageHash, image, settings), onStatus, onOutcome)` · `process(...)` · `cancel()` · 상태 `PageTranslationStatus(Idle·OcrRunning·Translating·Rendering·Done(outcome)·ModelMissing·Error(message))` · `PageTranslationOutcome(regions, renderedImage, fallbackToOverlay, fromCache, mode)`
- 캐시: `TranslationCache(rootDir).read(key)`(버전 불일치·손상 자동 삭제) · `write(entry)` · `updateRenderedImage` · `trim` · 캐시 키 `TranslationCacheKey.of(imageHash)` · 이미지 해시 `TranslationCacheKey.imageHash(url, referer)`
- UI: `TranslationSession`(`settings`·`pageUi`·`modelStatus`·`modelBusy`·`modelNonce`, `updateSettings`·`cycleMode`·`requestPage`·`clear`·`onBackground`·`downloadModel`·`deleteModel`·`dispose`) · `TranslationRenderSpec.from(pageUi, settings)` · `TranslationOverlay`/`TranslationImage` · `TranslationModePill`/`TranslationStatusBadge` · `TranslationSettingsSection`
- 기본값·안전: 번역 기본 꺼짐, 모드 기본 `OVERLAY`, 엔진 기본 온디바이스. 클라우드는 `CloudTranslationEngine`/`CloudInpaintingEngine` 스텁(기본 OFF, 고지 `TranslationSettings.EXTERNAL_TRANSFER_NOTICE`, 실제 전송 코드·API 키 없음). 원본 이미지는 고치지 않으며 합성 실패·OOM·복잡 배경은 Overlay로 자동 fallback.

## 빌드 · 테스트 · CI (한 줄)
- P2-5 추가 의존성: `com.google.mlkit:text-recognition-japanese:16.0.1`, `com.google.mlkit:translate:17.0.3`, `org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1`, 테스트 `kotlinx-coroutines-test:1.8.1`. R8 keep은 `proguard-rules.pro`의 6) 절(ML Kit). `.so` 4종(arm64-v8a 포함, ML Kit `libmlkit_google_ocr_pipeline.so`·`libtranslate_jni.so`)이 STORED·16KB 정렬로 들어간다.
- 로컬: `GRADLE_USER_HOME=/workspace/tools/gradle-home ANDROID_USER_HOME=/workspace/.android ANDROID_HOME=/workspace/tools/android-sdk JAVA_HOME=/workspace/tools/jdk PATH=/workspace/tools/jdk/bin:$PATH /workspace/tools/gradle-8.9/bin/gradle --offline testDebugUnitTest assembleRelease --max-workers=1` (메모리 4GB 환경에서는 `-Dorg.gradle.jvmargs="-Xmx2300m -XX:MaxMetaspaceSize=512m -XX:+UseSerialGC"` 필요) · 릴리스 APK는 `app/build/outputs/apk/release/app-release(-unsigned).apk`, mapping은 `app/build/outputs/mapping/release/mapping.txt`
- CI: `.github/workflows/build-apk.yml` 하나(`Build APK`) — PR·`main` push마다 `Unit test core`(`testDebugUnitTest`) → `assembleRelease`(R8+shrinkResources) → 고정 서명 지문 `203f025e…02fc9` 확인(`EXPECTED_SIGNING_SHA256`) → `zipalign -c -P 16` + arm64-v8a `.so` 16KB 정렬 검증 → `comic-viewer-release-apk`·`comic-viewer-release-mapping` 아티팩트.
- 버전: `versionCode = GITHUB_RUN_NUMBER`, `versionName = 1.0.<run>` — 하드코딩 금지.
- 금지: `applicationId`·고정 서명·워크플로 수정, `UiStrings` 항목 추가, `AndroidManifest.xml` `usesCleartextTraffic="true"` 제거(감사 없이), 비밀값 커밋.
- PR 단계에서는 APK를 따로 만들지 않고 `main` 병합 뒤 최종 APK만 전달(2번 방식). `main` 병합은 merge commit.

## 자주 찾는 수정 지점
- 백업/복원 코어 → `core/backup/BackupEngine.kt`(흐름·롤백) · `BackupArchive.kt`(ZIP·manifest·제한) · `BackupCodec.kt`(허용 키·검증·병합) · `AndroidBackupStores.kt`(저장소 연결)
- 백업 미리보기·SAF 연결 → `ui/home/BackupSection.kt`(SAF `CreateDocument`/`OpenDocument`, `rememberCoroutineScope` + `Dispatchers.IO`) · `ui/home/BackupUiModel.kt`(순수 포맷터) · `ui/i18n/BackupUiStrings.kt` · `HomeSettingsSheet`의 `BackupSection(onRestored = …)`
- 주소 4개 기본값·검증 → `localapi/ApiSettings.java`·`Origin.java` (백업 쪽 동등 규칙은 `BackupCodec.kt`의 `ApiUrlSchema`)
- 즐겨찾기·이어보기 키 → `FavoritesStore.kt`·`ReaderPositionStore.kt` (DataStore 인스턴스 `internal` 접근자 포함)
- Firecrawl → `localapi/FirecrawlCore.java`·`FirecrawlUi.java`·`FirecrawlConsent.java` (P0-3 고지·동의 `consent_v1`, 닫힘 가드 적용) / `ui/home/ApiSettingsSection.kt`의 `FirecrawlNoticeDialog`·`FirecrawlNoticeReviewDialog`
- 오류 원인별 안내·재시도·브라우저 열기·진단 요약 → `ui/error/ErrorUiModel.kt` · `ui/i18n/ErrorUiStrings.kt` · `ui/components/ViewerErrorCard.kt` (화면은 `errorInfo`(=`ViewerError`)를 모델로 바꿔 카드에 넘긴다)
- P1 다운로드 큐 UI → `ui/dig/DigUiModel.kt`(상태·이벤트→화면 모델) · `ui/dig/DigQueueSheet.kt`(배지·시트·항목 카드·안내 카드) · `ui/i18n/DigUiStrings.kt` · `DownloadCenter.digQueue` · `ReaderViewModel`의 `digSnapshot`·`digNotice`·큐 제어 메서드 · `HomeScreen`/`ReaderScreen`/`SettingsSheet` 연결
- 오류 문구는 `UiStrings`가 아니라 별도 파일(예: `ShareStrings.kt`)에 — 255 인자 한도 주의
- 보관함 검색·필터·정렬 → `core/library/LibraryQueryEngine.kt`(검색·필터·정렬) · `LibraryFilterState.kt`(필터 상태·JSON 저장) · `LibraryItem.kt` · `LibraryItemMapper.kt`(저장소 모델 → `LibraryItem`) · `ui/home/LibraryUiModel.kt`(칩·요약·빈 결과·디바운스·배지) · `ui/home/LibraryFilterBar.kt`(검색창·칩·빈 결과 UI) · `ui/home/LibraryFilterSettings.kt`(`kkabi_reader`/`library_filter_state`) · `ui/i18n/LibraryUiStrings.kt` · `ReaderViewModel.libraryFilter`
- P2-4 리더 이미지 프리로드 → `ui/viewer/ReaderPreloadPlan.kt`(순수 계획: 첫 3장·앞 1/뒤 3·+4..+8 디스크 전용·stale 키) · `ui/viewer/ReaderImagePreloader.kt`(Coil 2.7.0 `enqueue`/`Disposable`, 동시 2건, 실패 가드, `cancelAll`/`dispose`) · `ui/viewer/ComicImages.kt`의 `imageLoader(context)` · `ui/viewer/ChapterImage.kt`의 `readerImageMemoryCacheKey` · `PagedReader`/`WebtoonReader`의 `LaunchedEffect`+`snapshotFlow` 연결 · `ReaderScreen`의 `ON_STOP`/`DisposableEffect` 정리. 다음 화 프리로드는 기존 `core/NextChapterPreloader` 그대로(역할 분리).

## 갱신 규칙
PR에서 디렉토리·화면·주요 심볼·저장소 키·로드맵 상태가 바뀌면 이 `AI/MAP.md`의 해당 1줄을 함께 갱신한다.
