# 변경 이력 (CHANGELOG)

모든 AI(까비 · 까바 · ChatGPT · Muse · Kling)와 작업자는 코드를 수정한 뒤 아래 형식으로 이력을 남깁니다.

### 기록 형식
- **날짜**: YYYY-MM-DD
- **작업 내용**: 무엇을 추가·수정·삭제했는지
- **변경 파일**: 수정/추가된 파일 경로
- **변경 이유**: 어떤 요청·문제를 해결했는지
- **테스트 결과**: 단위 테스트·CI·실기기 확인
- **주의사항**: 서명·버전·남은 이슈

---


## 2026-12-24 (쿡마나 상세 페이지 광고·UI 이미지 오분류 수정 — `core/parser/*`, `ComicExtractor.kt`, `feat/download-engine-refactor`)
- **날짜**: 2026-12-24
- **작업 내용**:
  - `CookManaSiteParser.extractImageUrls`: API가 `data.urls`를 준 경우 `config.js` 실패 시 정적 HTML 폴백으로 넘어가지 않고 `configError`로 실패. `urls` 임베드가 없는 회차 HTML에서 스크립트 조립이 실패하면 같은 `configError`로 실패
  - `FamilyHtml.staticImages(html, pageUrl, registry, config)`: 범용 `<img>` 정적 폴백을 `config.js`의 `dnsSrc`·`dnsSrc2`·`dnsSrc3` 호스트 아래 실제 만화 경로(`/kr/`·`/image_pst-123/`·`/toon_pst-123/`)로 엄격 한정(신규 `isComicContentUrl`). 설정 실패(`config` null) 시 후보 0장. `KmanaSiteParser`에도 같은 규칙 적용(회차 HTML에 `urls`가 있는데 config 실패 시 `configError`로 실패)
  - `ComicExtractor.SKIP_PATTERNS`: UI 아이콘(`/icon-…`·`_icon-…`), 광고 배너(`290x125`), 광고 이미지 호스트(`angle777899.com`·`live-008.com`) 추가
  - 회귀 테스트 4건 신규(기존 범용 img 테스트 1건은 CDN 경로 한정 검증으로 교체): 2026-12-24 실서버 쿡마나 HTML 최소 픽스처(`COOK_PAGE_CLIENT_LOADED`, UI 아이콘·광고 13장)로 ① API·config 모두 실패 → `Failure` ② API 성공·config 실패 → `Failure`(상세 HTML 요청 없음) ③ API+config 정상 → `Success` API_JSON 10장, kmana 실서버 30장 `STATIC_HTML` 회귀
- **변경 파일**: 수정 `app/src/main/java/com/kkabi/comicviewer/core/ComicExtractor.kt`, `core/parser/{CookManaSiteParser,KmanaSiteParser,FamilyParserSupport}.kt`, 테스트 `core/parser/{CookKmanaParserTest,ParserTestSupport}.kt`, `AI/CHANGELOG.md`, `AI/CURRENT_TASK.md`
- **변경 이유**: PR #42 실서버 스모크(`work/pr42-smoke-evidence/REPORT.md` 이슈 A)에서 확인된 쿡마나 오분류 — API·config 실패 시 광고·UI 이미지 13장을 "성공"으로 반환
- **테스트 결과**: 로컬 `:app:testDebugUnitTest` **1,217건 통과(실패 0·오류 0·스킵 0)** — 기존 1,213건 회귀 0(범용 img 테스트 1건은 새 규칙으로 교체) + 신규 4건. `:app:lintDebug` **0 errors, 25 warnings**(변경 파일 경고 0)
- **주의사항**: 마루마루 기본 도메인(`118→120`)·`ResponseValidator` 401 죽은 코드는 이번 범위에서 제외. 실제 만화 이미지(`/kr/...`)는 `SKIP_PATTERNS`·CDN 경로 필터에 걸리지 않는다

## 2026-12-24 (다운로드 엔진 리팩터링 — 표준 모델·소스 확장·검증·제한기·파일 규칙·스케줄러, `feat/download-engine-refactor`)
- **날짜**: 2026-12-24
- **작업 내용**:
  - **표준 모델·오류 분류**: `core/download/DownloadError.kt`(13종 `DownloadErrorType`·`DownloadError`·`DownloadErrors` 변환/사용자 문장·로그 마스킹) · `DownloadStatus.kt`(QUEUED·DOWNLOADING·PAUSED·COMPLETED·FAILED·CANCELLED·NEEDS_BROWSER·SKIPPED, 기존 `DigItemState`·`DownloadState` 매핑) · `StorageGuard.kt`(저장 공간 사전 검사·`StorageSpaceProbe`·`StorageShortfallInfo`)
  - **소스 계층 확장(기존 파서 유지)**: `core/source/SourceModels.kt`(`Episode`·`SourceSession`·`SourceResult`) · `EpisodeSelection.kt`(ALL/CURRENT/SINGLE/MULTIPLE/RANGE — 고르지 않은 회차 제외) · `LegacySiteParserSource.kt`(기존 3사 통합 파서 `SiteParser`를 `ComicSiteSource`로 잇는 어댑터) · `SourceRegistry.kt`(전용 → 기존 파서 → Generic → 미지원 오류 순 선택·`find`/`resolve`/`normalize`) · `ComicSiteSource` 확장 기본 구현(`normalizeUrl`·`getWorkId`·`requiresBrowser`·`allowedCookieDomains`·`getEpisodes`·`getPages(episode, session)`) · `ComicUrls`에 `canonicalize`(추적 쿼리 제거·모바일/데스크톱 통일·끝 슬래시·콘텐츠 쿼리 보존·인코딩)·`sameResource`·`workId`·`episodeId` 추가
  - **이미지 URL 탐색 분리**: `core/source/ImageUrlDiscoverer.kt` — 속성 우선순위(`data-pagespeed-lazy-src` → `data-src` → `data-srcset`/`srcset` → `data-aload` → `data-original` → `data-lazy-src` → `src`), `SrcsetParser`(`FIRST`·`HIGHEST`·`CAPPED`), placeholder(`blank.gif`·`lazy_loading.gif`·`transparent.gif`·1x1) 제외, `display:none` 소스별 옵션, 페이지 설정(`data_attribute = 'xxxx'`) 랜덤 `data-*` 키 탐색. `GenericComicSiteSource`가 이 탐색기를 쓰도록 리팩터링(기존 동작·테스트 보존), `ManatokiComicSiteSource`의 해시 속성 경로 유지
  - **응답 검증**: `ResponseValidator.kt` — HTTP 상태·Content-Type·Content-Length 상한/일치·설정 가능한 최소 본문 크기·매직바이트(JPEG/PNG/GIF/WEBP/BMP/AVIF/HEIC/TIFF/ICO)·HTML/Cloudflare/캡차/로그인 페이지 판정(`ResponseVerdict.Accept/NeedsBrowser/Retryable/Reject`). `ImageValidation.inspect`에 `minBytes` 설정값 추가
  - **재시도·동시성·속도**: `RetryPolicy.forDownloadEngine()`(최대 4번 시도, 1s→2s→4s→8s + 지터 ±20%, 기존 `RetryPolicy()` 6회·`download()` 6회·`viewer()` 3회는 그대로) · `ConcurrencyLimiter.kt`(전역 8·호스트 4 세마포어, 설정 변경은 다음 요청부터) · `HostRateLimiter.kt`(호스트별 최소 간격, 429 시 동시성 절반·간격 배증, 30초 성공 후 단계적 회복)
  - **파일 이름·중복·임시 파일·기록**: `FileNameResolver.kt`(`{title}/{episode}/{page}`·위험 문자/예약 이름 치환·3자리 페이지 번호·확장자 정규화) · `DuplicateResolver.kt`(`DownloadIdentity` 5요소: sourceId·workId·episodeId·pageIndex·urlHash + 기록 상태 COMPLETED + 파일 존재·최소 크기·디코딩 검증, `ImageDecodeVerifier`) · `TempFileManager.kt`(`.download` 임시 파일→검증→원자적 이동·고아 임시 파일 정리·완성 파일 목록) · `DownloadRepository.kt`(`filesDir/download_records/records_v1.json` 영속 기록·원자적 쓰기·깨진 파일 `.bad` 백업)
  - **다운로드 엔진 리팩터링**: `DownloadEngine`이 `ConcurrencyLimiter`·`HostRateLimiter`·`ResponseValidator`·`TempFileManager`를 사용하도록 교체. 쿠키는 `DownloadRequest.cookieDomains`(소스 허용 도메인) + 요청/Referer 호스트에만 전송(무조건 전송 금지). `DownloadRequest.minBodySize` 추가. `ChapterDownloadStore`도 소스 허용 도메인만 쿠키 전달
  - **스케줄러·앱 연결**: `DownloadScheduler.kt` — `DownloadJobSpec`→회차 선택→회차별 페이지 Task, 병렬 다운로드(엔진 상한 공유), 페이지 순서 보장 이름, 중복 SKIPPED, 실패 페이지가 다른 페이지를 죽이지 않음, `pause`/`resume`/`cancel`(OkHttp 취소·임시 파일 정리·기록 CANCELLED), `retryFailed`(실패·NEEDS_BROWSER 페이지만), `DownloadProgress`(회차/페이지/속도/ETA/성공·실패·건너뜀/오류/저장 공간). `OkHttpSourceSession.kt`(회차 페이지 HTML 조회·차단/로그인 판정). `download/DownloadCenter.kt`에 `sourceRegistry`·`downloadRepository`·`downloadScheduler`·`startDownload`/`cancelDownloadJob`/`retryFailedDownload` 연결, `DownloadSnapshot`에 `Kind.DOWNLOAD_ENGINE` 추가, 포그라운드 서비스 알림·`isBusy`·`cancelEverything`에 포함. `download/AndroidImageDecodeVerifier.kt`(`BitmapFactory` 헤더만 읽는 디코딩 검증)
  - **테스트 신규 7파일 101건**: `ImageUrlDiscoveryTest`(placeholder·우선순위·srcset·랜덤 data-*·display:none), `EpisodeSelectionTest`(URL 정규화·Source 선택·회차 선택·레거시 파서 어댑터·Generic getPages), `ResponseValidatorTest`(HTML·매직바이트·최소 크기·Content-Length·상태 코드·NeedsBrowser), `RetryAndConcurrencyTest`(RetryPolicy 4회/지터·재시도/401·403 즉시 중단·429 Retry-After/적응형·호스트/전역 제한기), `FileNameAndDuplicateTest`(파일명·중복 5요소·손상 파일·저장소·임시 파일), `DownloadErrorTest`(오류 13종·상태 8종·마스킹), `DownloadSchedulerTest`(저장 순서·중복 skip·손상 재다운로드·실패 항목만 재시도·취소·저장 공간·NeedsBrowser·회차 범위/다중·쿠키 허용 도메인·임시 파일 복구·일시정지/이어받기)
- **변경 파일**: 수정 `core/download/{DownloadEngine,ImageValidation}.kt`, `core/source/{ComicSiteSource,ComicUrls,GenericComicSiteSource,ManatokiComicSiteSource}.kt`, `core/error/RetryPolicy.kt`, `core/ChapterDownloadStore.kt`, `download/{DownloadCenter,DownloadSnapshot}.kt`, `AI/{CHANGELOG,CURRENT_TASK,MAP,TECHNICAL}.md`; 신규 `core/download/{DownloadError,DownloadStatus,StorageGuard,ResponseValidator,ConcurrencyLimiter,FileNameResolver,TempFileManager,DuplicateResolver,DownloadRepository,DownloadScheduler,OkHttpSourceSession}.kt`, `core/source/{SourceModels,EpisodeSelection,ImageUrlDiscoverer,LegacySiteParserSource,SourceRegistry}.kt`, `download/AndroidImageDecodeVerifier.kt`, 테스트 7파일
- **변경 이유**: 사용자가 첨부한 48항목 다운로드 엔진 설계 프롬프트에 따라 기존 UI·기존 파서를 깨뜨리지 않고 안정적인 회차·페이지 다운로드 엔진으로 단계적 리팩터링
- **테스트 결과**: 로컬 `:app:testDebugUnitTest` **1,213건 통과(실패 0·오류 0·스킵 0)** — 기존 1,112건 회귀 0 + 신규 101건. `:app:lintDebug` **0 errors, 31 warnings**(신규 경고 0). PR #42 CI `Build APK` **success**(run `51472952504`): 단위 테스트·release R8·고정 서명 지문 `203f025e…02fc9`·16KB 페이지 정렬(`zipalign -c -P 16`·arm64-v8a `.so` STORED·PT_LOAD `0x4000`) 통과 · APK **33,398,942B**(약 31.85MiB, `v1.0.135`, versionCode 135)
- **주의사항**: 실제 사이트(쿡마나·kmana·마루마루·마나토끼·임의 만화 사이트) 실서버 다운로드는 단위 테스트의 로컬 HTTP 서버로만 검증 — 실사이트·실기기 미검증. 기존 `DigDownloadQueue`·`ChapterDownloadStore`·`ChapterBatchDownloader`·UI 화면은 그대로 동작하며 새 스케줄러는 추가 진입점(`DownloadCenter.startDownload`). APK는 PR 단계에서 전달하지 않고 `main` 병합·최종본 1회 원칙 유지

## 2026-12-23 (디스크 실패를 완료로 표시하던 문제 수정 — `core/dig/DigDownloadQueue.kt`·`core/dig/DigQueueJson.kt`, `fix/dig-disk-failure-status`)
- **날짜**: 2026-12-23
- **작업 내용**: `completeItem`의 `runCatching`이 `meta.json` 쓰기·완료 폴더 이동 실패를 삼키고 `COMPLETED`로 표시하던 문제를 실패(`FAILED`·`STORAGE_WRITE_FAILED`)로 남기도록 수정. 이미지 `tmp→dest` 확정·작업 폴더 생성 실패도 실패로 보고, `DigQueueJson.writeAtomic`은 실패 시 임시 파일을 정리하고 예외를 전파
- **변경 파일**: `app/src/main/java/com/kkabi/comicviewer/core/dig/DigDownloadQueue.kt`, `app/src/main/java/com/kkabi/comicviewer/core/dig/DigQueueJson.kt`, `app/src/test/java/com/kkabi/comicviewer/core/dig/DigDownloadQueueTest.kt`, `AI/CHANGELOG.md`
- **변경 이유**: 디스크 쓰기/이동 실패가 완료로 보이던 문제 수정 요청(노션 `[Muse] 후속` 2026-12-23)
- **테스트 결과**: `testDebugUnitTest` 1112건 통과(실패 0) · `lintDebug` 0 error · PR CI 확인 예정
- **주의사항**: `queue_v1.json` 상태 스냅샷·`progress.json` 진행 지점 쓰기는 기존처럼 best-effort(완료 판정은 `meta.json`+검증 파일). 디스크 계열 오류는 자동 재시도 없이 `FAILED`로 남고 수동 재시도에서는 검증된 장을 다시 받지 않는다

## 2026-12-23 (arm64-v8a 전용 경량 빌드 — `app/build.gradle.kts`, `fix/abi-arm64-only`)
- **날짜**: 2026-12-23
- **작업 내용**: `defaultConfig`에 `ndk { abiFilters += "arm64-v8a" }` 추가 — 4 ABI(arm64-v8a·armeabi-v7a·x86·x86_64)에 들어가던 ML Kit `.so`를 arm64-v8a 하나만 담아 release APK를 약 30MB로 줄인다
- **변경 파일**: `app/build.gradle.kts`, `AI/CHANGELOG.md`
- **변경 이유**: 104.7MB release APK(`61b1f21`)가 채팅 첨부 용량 제한에 걸려 `arm64-v8a` 전용 경량 빌드로 재빌드 요청
- **테스트 결과**: `Build APK` CI로 확인 예정
- **주의사항**: `applicationId`·권한·고정 서명·versionCode/versionName 계산 로직 무수정. arm64-v8a 기기 전용(32비트·x86·에뮬레이터 설치 불가)

## 2026-12-23 (일본어 만화 OCR → 한국어 온디바이스 번역 → Overlay/배경 복원(Inpainting) 합성 — `core/translation/`·`ui/translation/`, `feat/manga-ja-ko-translation`)
- **날짜**: 2026-12-23
- **작업 내용**:
  - 의존성(`app/build.gradle.kts`): `com.google.mlkit:text-recognition-japanese:16.0.1`(번들 일본어 OCR), `com.google.mlkit:translate:17.0.3`(온디바이스 ja→ko 번역), `org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1`(ML Kit Task await), 테스트 `kotlinx-coroutines-test:1.8.1`. 기존 Compose/Coil 2.7.0/OkHttp/DataStore 버전 불변
  - `core/translation/`(신규, 순수 Kotlin 중심 + Android 어댑터) — `TranslationModels`(`IntBox`·`OcrRegion`·`TranslationRegion`·`TextOrientation`·`OcrRegionType(DIALOGUE/SFX/CAPTION/UNKNOWN)`·`TranslationMode(ORIGINAL/OVERLAY/RENDERED, 기본 OVERLAY)`·`TranslationEngineType`·`TranslationCacheKey(imageHash·sourceLanguage·targetLanguage·ocrVersion·translationVersion·processingVersion)`), `TranslationSettings`(enabled·translateDialogue·translateSfx·mode·fontSizeSp·fontWeight·backgroundEnabled·backgroundOpacity·paddingDp·engine·cloudConsentAccepted, `normalized()`·JSON 왕복, `EXTERNAL_TRANSFER_NOTICE`), `TranslationSettingsStore`(`SharedPreferences("kkabi_translation")`의 `translation_settings_v1` JSON)
  - `TranslationCoordinateMapper`(순수 Kotlin) — OCR↔원본(`ocrToOriginal`/`originalToOcr`/`originalToOcrBox`), Fit/FillWidth/FillHeight 배치, 원본↔뷰어, `applyZoomPan`/`inverseZoomPan`, 90° 단위 `rotateRect`, 반반 자르기 `subFramePlacement`, 전체 `mapOcrToScreen`/`mapScreenToOriginal`
  - `OcrEngine` + `MlKitJapaneseOcrEngine` — 긴 변 1600px 이하로 축소 OCR 후 원본 좌표 역변환, 블록/줄/confidence/가로·세로 판단, 축소본 recycle. `PageImage` 추상화(`BitmapPageImage` Android 구현: `readPixels`/`copyWithPixels`로 원본 불변)
  - `MangaTextGrouper`(순수 Kotlin) — 세로쓰기 오른쪽→왼쪽 열·위→아래 순서 복원, 같은 블록/바짝 붙은 줄만 말풍선 병합, 떨어진 말풍선 분리, 일본어+영어/숫자 유지, 대사/효과음/캡션/미정 분류, 일본어 없는 줄 제외
  - `TranslationEngine` + `OnDeviceTranslationEngine`(ML Kit `Translator` ja→ko, `RemoteModelManager`로 ja·ko 모델 설치 확인, `downloadModelIfNeeded`/`deleteDownloadedModel`, 모델 없음 `ModelMissing`·실패 격리) + `CloudTranslationEngine` 확장 스텁(기본 OFF, 고지 문의 `CloudBlocked`, 네트워크 코드 없음·API 키 없음)
  - `InpaintingEngine` + `TextMaskGenerator`(글자 상자+여백 마스크, 16M 픽셀 상한) + `LocalInpaintingEngine`(테두리 색 균일도로 단색·흰 말풍선 판별해 복원, 복잡 배경은 `Unsupported` → Overlay fallback, 원본 픽셀 불변) + `CloudInpaintingEngine` 스텁(기본 OFF)
  - `TranslationImageRenderer`·`TranslationTextLayout` + `AndroidTranslationImageRenderer`(원본 복사→배경 상자→한국어 자동 줄바꿈·글자 크기 자동 축소, OOM은 호출부 fallback) + `AndroidRenderedImageStore`(PNG 캐시) — `TranslationImageRenderer`는 원본 비트맵을 고치지 않음
  - `TranslationCache`(순수 Kotlin 디스크 JSON: `entries/<imageHash>.json`, 키 버전 불일치 자동 삭제·무효화, 깨진 JSON/필드 누락 삭제·복구, 원자적 쓰기, `renderedImageId`·`trim`)
  - `PageTranslationProcessor` — 상태 `Idle`/`OcrRunning`/`Translating`/`Rendering`/`Done`/`ModelMissing`/`Error`, 현재 페이지 우선(`requestPage`가 이전 Job 취소·늦은 콜백 무시), OCR·번역·복원·렌더 실패/OOM 격리, Inpainting 실패·복잡 배경·OOM → `fallbackToOverlay`, 합성 이미지 캐시
  - `TranslationModelManager` — OCR(번들) 버전/번역 모델 설치 상태·버전·내려받기·삭제·클라우드 스텁 상태
  - `ui/translation/`(신규) — `TranslationRepository`(캐시+엔진+모델관리자+설정+Coil 페이지 이미지 로더), `TranslationSession`(Compose 상태·페이지 요청/취소·모델 다운로드·dispose), `TranslationUiModels`(영역 필터·표시 모드 fallback·배지·모드 전환), `TranslationUiStrings`(별도 문구 파일 — `UiStrings` 무수정), `TranslationOverlay`(원본 위 별도 레이어, 뷰어 배치로 좌표 매핑, 줄바꿈·글자 크기 자동 축소·배경/투명도/여백, 터치 비간섭), `TranslationImage`(합성 이미지 표시), `TranslationBadge`(HUD 모드 알약·비차단 진행 배지), `TranslationSettingsSection`(대사/효과음 ON/OFF, 모드 3종, 글자 크기·굵기, 배경·투명도·여백, 온디바이스/클라우드 전환+외부 전송 경고 대화상자, 모델 관리)
  - 뷰어 연결 — `ChapterImage`가 `TranslationRenderSpec`을 받아 원본 대신 합성 이미지(`RENDERED`) 또는 원본+`TranslationOverlay`(`OVERLAY`)를 같은 좌표 공간(ZoomBox 확대·웹툰 확대·본문 회전·반반 자르기 안쪽)에 그림. `PagedReader`(1장·2장·반반)·`WebtoonReader`에 `translationFor` 배관. `ReaderScreen`이 `TranslationSession` 생성·현재 장 요청/취소·ON_STOP 취소·ON_START 재요청, 상단 HUD 번역 모드 알약(원문/번역/이미지)·상태 배지(OCR 분석 중.../번역 중.../이미지 복원 중.../완료/모델 미설치·눌러서 받기)·`ViewSettingsSheet` 번역 구역 연결
  - `app/proguard-rules.pro` — ML Kit Text Recognition Japanese/Translate keep 규칙(공개 API·`com.google.android.gms.internal.mlkit_**`·native 메서드·annotation 속성) + dontwarn 추가
  - 테스트 신규 7파일 90건: `core/translation/{TranslationCoordinateMapperTest,MangaTextGrouperTest,TranslationCacheTest,InpaintingTest,PageTranslationProcessorTest,TranslationModelsTest,TranslationTestSupport}.kt`, `ui/translation/TranslationUiModelsTest.kt`
- **변경 파일**: 신규 `core/translation/*.kt` 17개, `ui/translation/*.kt` 7개, 테스트 8파일; 수정 `app/build.gradle.kts`, `app/proguard-rules.pro`, `ui/viewer/{ChapterImage,PagedReader,ReaderScreen,ViewSettingsSheet,WebtoonReader}.kt`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: 일본어 만화 자동 OCR→한국어 온디바이스 번역→원본 위 Overlay / 배경 복원(Inpainting) 합성 기능 통합 구현
- **테스트 결과**: 로컬 `--offline --no-daemon :app:testDebugUnitTest --max-workers=1` **1108건 통과(실패 0, 오류 0, 0 스킵)** — 기존 1018 + 신규 90. `:app:lintDebug` **0 errors, 26 warnings**(기존 경고 수준 이하). `:app:assembleDebug` 성공(121,394,170 bytes, ML Kit `.so` 4종 포함 — `zipalign -c -P 16` 통과·arm64-v8a `.so` 전부 STORED·데이터 오프셋 16KB 배수·PT_LOAD `0x4000`). 로컬 `:app:assembleRelease`(R8)는 이 작업 환경의 프로세스 데이터 세그먼트 상한(`ulimit -d` 2GB 하드 리밋)으로 데몬 JVM이 R8 단계에서 메모리 확보 실패(mmapped commit)해 실행 못 함 → GitHub Actions `Build APK`(release R8 + 16KB 검증) 결과로 확인
- **주의사항**: `applicationId`·고정 서명 키/지문·`AndroidManifest.xml`·권한·`ui/i18n/Strings.kt`(`UiStrings`)·`res/values/strings.xml`·기존 `core/` 파일 무수정. ML Kit `.so`(libmlkit_google_ocr_pipeline.so 11MB·libtranslate_jni.so 16MB × 4 ABI)로 APK가 커짐(debug 121MB). 번역 캐시는 `cacheDir/translation_cache`(백업 제외), 설정은 `kkabi_translation`(백업 허용 목록 밖). 클라우드 번역/인페인팅은 스텁·기본 OFF·고지 문의 확인, 실제 외부 전송 0. PR #39로 생성, `main` 병합은 하지 않음.

- **날짜**: 2026-12-21
- **작업 내용**:
  - `app/build.gradle.kts` — release `isMinifyEnabled = true`·`isShrinkResources = true`·`proguardFiles(proguard-android-optimize.txt, proguard-rules.pro)`, `packaging.jniLibs.useLegacyPackaging = false` (arm64-v8a 포함 기존 ABI 유지, `.so` 무압축·16KB 정렬)
  - `app/proguard-rules.pro` — `@JavascriptInterface` 유지, 앱 enum 이름/`values()`/`valueOf(String)` 유지(`-keepnames enum com.kkabi.comicviewer.**`), JNI native 유지(`androidx.graphics.path.**`·`androidx.datastore.core.**`·앱), `MainActivity`·`DownloadService` keep, `SourceFile`·`LineNumberTable` 유지. Gson/Jackson/kotlinx.serialization 없음(수동 JSON 파서)·main 리플렉션 없음·Jsoup/Coil 리플렉션 없음·OkHttp/Coroutines consumer 규칙 자동 적용 감사 주석
  - `.github/workflows/build-apk.yml` — `assembleRelease`(R8+shrinkResources) 빌드, 고정 서명 지문 `203f025e…02fc9` 검증, `zipalign -c -P 16 -v 4` + arm64-v8a `.so` STORED/16KB 데이터 오프셋/ELF PT_LOAD 0x4000 검증, `comic-viewer-release-apk`·`comic-viewer-release-mapping` 아티팩트 업로드
  - `ui/viewer/ZoomBox.kt` — 미사용 `BoxWithConstraints` scope lint 오류(`UnusedBoxWithConstraintsScope`)를 `Box`로 교체
  - `AI/CURRENT_TASK.md`·`AI/CHANGELOG.md`·`AI/MAP.md` 갱신
- **변경 파일**: `app/build.gradle.kts`, `app/proguard-rules.pro`, `.github/workflows/build-apk.yml`, `app/src/main/java/com/kkabi/comicviewer/ui/viewer/ZoomBox.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P2-3 빌드·품질 — release R8 축소로 APK 경량화(8.40MB → 2.26MB unsigned), 16KB 페이지 기기 호환 정렬, CI 검증 강화, lint 오류 0
- **테스트 결과**: 로컬 `--offline testDebugUnitTest` **1008건 통과(90 스위트, 0 실패/0 오류/0 스킵)** · `--offline assembleRelease` **BUILD SUCCESSFUL**(R8 경고·누락 클래스 0, `app-release-unsigned.apk` 2,261,645 bytes, mapping 45,662,349 bytes) · `lintDebug` **0 errors, 30 warnings** · `zipalign -c -P 16 -v 4` **exit 0** · arm64-v8a `.so` 2개 모두 STORED·데이터 오프셋 16KB 배수·PT_LOAD 0x4000
- **주의사항**: `core/`·`applicationId`·고정 서명/지문·`AndroidManifest.xml`·권한·의존성·`UiStrings`·`res/values/strings.xml` 무수정. GitHub App에 `workflows` 권한이 없어 `.github/workflows/build-apk.yml`은 웹 편집기로 커밋한다(`0581528`). PR #36 병합 `63c8494` · main CI `50711824360` 성공(고정 서명 `203f025e…02fc9` 일치, 16KB 정렬 통과) · 최종 APK `downloads/까비뷰어_v1.0.122_final.apk`(versionCode 122). 실기기 확인은 최종 APK에서(에뮬레이터 없음).

## 2026-12-21 (P2-4 리더 이미지 프리로드 + P2-2 필터 초기화 경합 보완 — `ui/viewer/`·`ui/home/`, `feat/p2-4-reader-preload`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `ui/viewer/ReaderPreloadPlan.kt`(신규, 순수 Kotlin — Android/Compose import 0) — `ReaderPreloadTier`(IMMEDIATE·ADJACENT·DISK_ONLY)·`ReaderPreloadEntry`·`ReaderPreloadPlan`(`allIndices`·`entries`·`tierOf`·`keyOf`·`keys`·`EMPTY`)·`ReaderPreloadPlanner`(`FIRST_ENTRY_COUNT=3`·`ADJACENT_PREV=1`·`ADJACENT_NEXT=3`·`DISK_ONLY_START_AHEAD=4`·`DISK_ONLY_COUNT=5`·`MAX_CONCURRENT_REQUESTS=2`). `plan(currentIndex, totalCount, chapterUrl, firstEntry=currentIndex==0)` — 첫 진입 첫 3장 `0..2` 우선 → 현재 장 → 앞 1·뒤 3(메모리+디스크, 범위 클램프·중복 제거) → 원거리 `+4..+8`(디스크 전용). `immediateIndices`·`adjacentIndices`·`diskOnlyIndices`·`staleKeys`(범위 밖 오래된 요청 키만 계산)
  - `ui/viewer/ReaderImagePreloader.kt`(신규) — Coil **2.7.0** `ImageLoader.enqueue`/`Disposable`/`SuccessResult`/`ErrorResult` 기반. `ComicImages.imageLoader(context)`·`ImageRequest.Builder(context)`·`Referer`·`User-Agent`·`size(1080)`·`memoryCachePolicy`·`diskCachePolicy`·`memoryCacheKey`·`listener(onSuccess/onError)`. 최대 2건 동시 요청(우선순위 대기열), 같은 계획 중복 방지, 새 계획에서 **새 범위 밖 active만 `dispose()`**(범위 안은 유지), 원거리는 `memoryCachePolicy(DISABLED)`+`diskCachePolicy(ENABLED)`+메모리 키 null(OOM 방지), 실패는 조용히 기록하고 같은 계획에서 재시도 안 함(`failedKeys`), `file:`·`data:`·빈 주소 건너뛰기, 늦은 콜백 토큰 무시, `cancelAll()`/`dispose()`로 전부 취소·재시작 가능. `DigDownloadQueue`·`core/dig`·Activity·GlobalScope·WebView 참조 0
  - `ui/viewer/ComicImages.kt` — `fun imageLoader(context): ImageLoader = installed ?: Coil.imageLoader(context.applicationContext)` 추가(기존 `install`·80MB 디스크 캐시·재시도 인터셉터 유지)
  - `ui/viewer/ChapterImage.kt` — `readerImageMemoryCacheKey(url, refreshNonce, retryNonce)` 공유(기존 `"$url#$refreshNonce-$retryNonce"` 형식 그대로)로 화면과 프리로더가 같은 메모리 캐시 키 사용
  - `ui/viewer/PagedReader.kt`·`WebtoonReader.kt` — `preloader`·`preloadActive` 파라미터(기본 null/true로 기존 호출 불변), `LaunchedEffect`+`snapshotFlow(currentPage | firstVisibleItemIndex).distinctUntilChanged()`로 페이지 변경 시 `preload(...)`(범위 밖만 취소), 비활성이면 `cancelAll()`
  - `ui/viewer/ReaderScreen.kt` — `LocalContext.current.applicationContext`로 `remember { ReaderImagePreloader(appContext) }`, 리더에 `preloader=readerPreloader`, `preloadActive=appForeground && restored` 전달. `ON_STOP`에서 `readerPreloader.cancelAll()` 뒤 `vm.clearTempCache()`, `DisposableEffect(readerPreloader)`에서 `dispose()`
  - `ui/home/LibraryUiModel.kt` — `shouldApplyDebouncedQuery`·`syncedQueryInput` 추가(P2-2 경합 보완 순수 규칙)
  - `ui/home/HomeScreen.kt` — 「필터 초기화」를 `resetFilters`(입력칸 `queryInput=""` + `onResetFilter()` 동시 처리)로 감싸 대기 중 디바운스 취소, `LaunchedEffect(queryInput)`에 `rememberUpdatedState(filter.query)`+`shouldApplyDebouncedQuery` 가드, `LaunchedEffect(filter.query, filterActiveNow)`에서 활성 필터가 기본 상태로 풀리는 순간(`true→false`)·외부 검색어 변경을 `syncedQueryInput`으로 입력칸 동기화
  - 테스트: `ui/viewer/ReaderPreloadTest.kt`(신규 22건) — 순수 계획(첫 3장 우선·앞 1/뒤 3·원거리 +4..+8·경계 클램프·중복/범위 불변식·stale 키)·실행기(동시 상한 2/우선순위·메모리/디스크 정책·referer 폴백·범위 밖만 취소·중복 방지·실패 가드·예외 방어·오프라인 건너뛰기·cancelAll/재시작/늦은 콜백)·컴파일 계약(순수 Kotlin, Coil 2.7.0, DigDownloadQueue 무접촉, 리더 연결). `LibraryUiModelTest.kt`에 경합 보완 3건 추가(29→32건)
- **변경 파일**: 신규 `ui/viewer/{ReaderPreloadPlan,ReaderImagePreloader}.kt`, 테스트 `ui/viewer/ReaderPreloadTest.kt`; 수정 `ui/viewer/{ComicImages,ChapterImage,PagedReader,WebtoonReader,ReaderScreen}.kt`, `ui/home/{LibraryUiModel,HomeScreen}.kt`, 테스트 `ui/home/LibraryUiModelTest.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P2-4 리더 이미지 프리로드 — 현재 화면·인접 장은 메모리+디스크, 원거리 장은 디스크 전용으로 채워 페이지 넘김을 빠르게 하되 메모리(OOM) 증가를 막고, 범위 밖·화면 이탈 요청을 `Disposable.dispose()`로 정리. P2-2 검수 메모의 「필터 초기화」 직후 늦은 검색어 적용 경합 보완
- **테스트 결과**: `/workspace/toolchain/g.sh --offline testDebugUnitTest assembleDebug --max-workers=1` **1008건 통과(실패 0, 오류 0, 0 스킵, 90 스위트)** — 기존 983 + 신규 25, `assembleDebug` 성공(13,305,257 bytes debug APK)
- **주의사항**: `core/`(`core/dig/*` 포함)·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정, 새 권한·라이브러리 없음. Coil 2.7.0 API만 사용(Coil 3 미사용). `NextChapterPreloader`(core, 다음 화 첫 20장)는 무수정 유지·역할 분리. `DigDownloadQueue` 무접촉. 기존 리더·보관함 동작 유지. 실기기 확인은 병합 뒤 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

## 2026-12-21 (P2-2 ui: 보관함 검색·필터·정렬 UI — `ui/home/`, `feat/p2-2-library-ui`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `ui/home/LibraryUiModel.kt`(신규, 순수 Kotlin) — `sanitizeQuery`(빈 값→"", 최대 200자)·`debounceMillis`(입력 중 220ms, 비우기/같은 값 0ms 즉시)·`isImmediateQuery`·`displayQuery`·`normalize`; `withQuery`·`withReadFilter`·`withSort`·`withDownloadedOnly`·`withFavoritesOnly`·`withToggle`·`reset`·`filterActive`; `readFilterChips`(전체·안 읽음·읽음·읽는 중·완결)·`toggleChips`(다운로드 완료·즐겨찾기)·`sortChips`(최근 읽은 순·제목 순); `summary`("전체 N · 표시 M")·`emptyResult`(total>0 && shown==0)·`query(items, state)`(`LibraryQueryEngine.apply` 결과 + 건수/요약/빈 결과/활성 여부); `badgeOf`·`badgeLabel`·`cardSubtitle`·`cardBadgePill`
  - `ui/i18n/LibraryUiStrings.kt`(신규) — 검색창·필터 칩·토글·정렬·요약·빈 결과·배지·접근성 한국어 문구(`UiStrings` 무수정, 255 인자 한도 유지)
  - `ui/home/LibraryFilterSettings.kt`(신규) — `SharedPreferences("kkabi_reader")` 키 `library_filter_state`에 `LibraryFilterState.toJson()` 저장·`fromJson(raw)` 복원(깨진 값·모르는 enum 기본값), `applicationContext` 기준
  - `ui/home/LibraryFilterBar.kt`(신규) — `LibraryFilterBar`(검색창+읽음 필터 칩+토글/정렬 칩+"전체 N · 표시 M" 요약·「필터 초기화」), `LibraryFilterChip`(`selected`·`contentDescription`·`stateDescription` semantics), `LibraryEmptyResultView`(빈 결과 안내+44dp 「필터 초기화」 버튼)
  - `ui/ReaderViewModel.kt` — `libraryFilter` 상태·`updateLibraryFilter`·`setLibraryQuery`·`chooseLibraryReadFilter`·`toggleLibraryDownloadedOnly`·`toggleLibraryFavoritesOnly`·`chooseLibrarySort`·`resetLibraryFilter`(바꾸면 바로 저장)
  - `ui/home/HomeScreen.kt` — 보관함 탭이 `LibraryItemMapper.merge(vm.library, vm.favorites, downloads, vm.recent)` → `LibraryUiModel.query(merged, vm.libraryFilter)`를 그린다. 검색 입력은 `rememberSaveable`+`LaunchedEffect` `delay(debounceMillis)` 디바운스(비우면 즉시), 결과 0건이면 `LibraryEmptyResultView`, 기존 `ChapterCard`·`LibraryClearRow`·비우기 대화상자·다른 탭/큐/브라우저 연결 그대로 유지
  - 테스트: `app/src/test/java/com/kkabi/comicviewer/ui/home/LibraryUiModelTest.kt`(신규 29건) — 칩 3종·상태 변환·검색어 정리/디바운스·요약/빈 결과·`merge`→`query` 엔진 등가(읽음 5종/토글/검색/작가/AND/제목 정렬/0건)·배지·`LibraryUiStrings`/`UiStrings` 무수정·`LibraryFilterSettings` 왕복/손상/키 충돌·컴파일 연결·누수 계약
- **변경 파일**: 신규 `ui/home/{LibraryUiModel,LibraryFilterSettings,LibraryFilterBar}.kt`, `ui/i18n/LibraryUiStrings.kt`, 테스트 `ui/home/LibraryUiModelTest.kt`; 수정 `ui/ReaderViewModel.kt`, `ui/home/HomeScreen.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P2-2 보관함 검색·필터·정렬 UI — `core/library/` 엔진 위에 검색창·읽음 필터 칩·다운로드/즐겨찾기 토글·정렬·빈 결과 초기화·필터 상태 저장을 올리고 홈 보관함 탭에 연결
- **테스트 결과**: `/workspace/toolchain/g.sh --offline testDebugUnitTest assembleDebug --max-workers=1` **983건 통과(실패 0, 오류 0, 0 스킵, 89 스위트)** — 기존 954 + 신규 29, `assembleDebug` 성공(13,282,045 bytes debug APK)
- **주의사항**: `core/`·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정, 새 권한·라이브러리 없음. `kkabi_reader`의 새 키 `library_filter_state`는 P0-1 백업 허용 목록 밖(기존 9키 백업 흐름 유지). 기존 탭·카드·삭제·즐겨찾기·저장 큐·오류 안내 동작 유지. 실기기 확인은 병합 뒤 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

## 2026-12-21 (P2-1 리더 UX: 자동 스크롤·터치 영역·야간 색온도·방향 복원 보강 — `ui/viewer/`, `feat/p2-1-reader-ux`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `ui/viewer/ReaderUxModel.kt`(신규, 순수 Kotlin) — `AutoScrollSpeed`(SLOW 50·NORMAL 95·FAST 160 dp/s, 기본 NORMAL, `parse`), `shouldAutoScroll(enabled, webtoonMode, restored, zoomed, foreground, loading, hudOpen)`, `autoScrollDeltaPx`(밀도·64ms 상한), `autoScrollOnChapterChange()`(=false), `toggleAutoScroll`; `TapZoneAction`(PREV/MENU/NEXT)·`TapZonePreset`(DEFAULT·SIDE_HALVES·TOP_BOTTOM·ONE_HAND, `parse`)·`normalizeTapCoord`·`tapZoneAction(preset, x, y, reversed)`(기본은 기존 좌/가운데/우 1/3 등가, 좌우 넓게 45/10/45%, 상하 1/3, 한 손 하단 55% 다음); `WarmOverlay`·`clampNightWarmth`·`parseNightWarmth`·`nightWarmthOverlay`(0%=null, 1~100% 알파 0.32 비례 호박색); `canChangeOrientation`/`canRestoreOrientation`·`orientationRequest`·`orientationRestore`·`tapAllowedWhenZoomed`·`isWebtoonZoomed`
  - `ui/viewer/ReaderUxSettings.kt`(신규) — `SharedPreferences("kkabi_reader")` 키 3개(`reader_auto_scroll_speed`·`reader_tap_zone_preset`·`reader_night_warmth`)만 영속 저장(applicationContext 기준, 자동 스크롤 켜짐 상태는 저장 안 함). `ui_settings` 9키·`core/backup` 허용 목록 무접촉
  - `ui/i18n/ReaderUiStrings.kt`(신규) — 자동 스크롤·터치 영역·야간 색온도·접근성 한국어 문구(`UiStrings` 무수정)
  - `ui/viewer/ReaderScreen.kt` — `autoScrollOn`(회차마다 `autoScrollOnChapterChange()`로 초기화)·`webtoonZoomed`·`appForeground`(ON_STOP/ON_START), `LaunchedEffect` 안 `withFrameNanos`+`scrollBy` 자동 스크롤 루프(맨 아래서 종료), 화면 탭(`onWebtoonTap`) 시 일시정지, 상단 HUD `AutoScrollPill`, `NightWarmOverlay`(0% 미표시·터치 통과), `TapZoneGuide` 프리셋별 표시+semantics, `PageScrubber` Slider semantics, `ViewSettingsSheet` 새 값·콜백 연결
  - `ui/viewer/ViewSettingsSheet.kt` — 웹툰 모드 자동 스크롤 `ToggleRow`+속도 선택, 페이지 모드 터치 영역 프리셋 선택+힌트, 공통 야간 색온도 `Slider`(0~100, `contentDescription`·`stateDescription`)
  - `ui/viewer/PagedReader.kt` — `tapZonePreset`(기본 `DEFAULT`), 정규화 좌표 → `ReaderUxModel.tapZoneAction`으로 PREV/MENU/NEXT 처리(기존 `AutoNextChapter` 등가 테스트 통과)
  - `ui/viewer/ZoomBox.kt` — 확대 중 단일 탭 `onTap` 차단(`tapAllowedWhenZoomed`), 확대 중 한 손가락 팬과 페이지 스와이프 충돌 방지 유지
  - `ui/viewer/WebtoonReader.kt` — `onZoomChange` 알림(`isWebtoonZoomed`), 확대 배율 회차 단위 초기화
  - `ui/viewer/ScreenOrientationSetting.kt` — `ScreenOrientationEffect`를 `DisposableEffect(activity, orientation)`로 적용·복원 일원화, `remember(activity)`로 들어오기 전 방향을 기억해 `onDispose`에서 복원, `isFinishing`/`isDestroyed` 가드, Activity는 `LocalView.current`에서 컴포지션 안 로컬로만 찾음
  - `ui/ReaderViewModel.kt` — `ReaderUxSettings` 연결: `autoScrollSpeed`·`tapZonePreset`·`nightWarmth` 상태, `chooseAutoScrollSpeed`·`chooseTapZonePreset`·`chooseNightWarmth`
  - `ui/components/UiKit.kt` — `PillChoiceGrid` 선택지에 `semantics { selected = active }`
  - 테스트: `app/src/test/java/com/kkabi/comicviewer/ui/viewer/ReaderUxModelTest.kt`(신규 32건) — 속도·자동 스크롤 조건/초기화/이동량, 기본 프리셋 ↔ 기존 `AutoNextChapter` 등가(11×2×2×101), 프리셋별 경계·반전·NaN, 야간 색온도 0%=null·단조·상한, 방향 매핑·복원·가드, 확대 가드, `ReaderUiStrings`·`UiStrings` 무수정, `ReaderUxSettings` 영속·손상값·키 충돌, 컴파일 클래스 연결·누수 계약
- **변경 파일**: 신규 `ui/viewer/{ReaderUxModel,ReaderUxSettings}.kt`, `ui/i18n/ReaderUiStrings.kt`, 테스트 `ui/viewer/ReaderUxModelTest.kt`; 수정 `ui/ReaderViewModel.kt`, `ui/components/UiKit.kt`, `ui/viewer/{PagedReader,ReaderScreen,ScreenOrientationSetting,ViewSettingsSheet,WebtoonReader,ZoomBox}.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P2-1 리더 UX — 자동 스크롤(속도·탭 일시정지·회차 초기화·LaunchedEffect 정리), 터치 영역 프리셋(기본=기존 동작), 야간 색온도(0%=원본), 방향 고정 안전 복원, TalkBack·확대 제스처 가드
- **테스트 결과**: `/workspace/toolchain/g.sh --offline testDebugUnitTest assembleDebug --max-workers=1` **900건 통과(실패 0, 오류 0, 0 스킵, 86 스위트)** — 기존 868 + 신규 32, `assembleDebug` 성공(13,242,425 bytes debug APK)
- **주의사항**: `core/`·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정, 새 권한·라이브러리 없음. `kkabi_reader` 새 키 3개는 P0-1 백업 허용 목록 밖(기존 9키 백업 흐름 유지). 기존 리더 동작(기본 터치 영역·자동 넘김·확대·방향 알약·저장 큐·오류 안내) 유지. 실기기 확인은 병합 뒤 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

## 2026-12-21 (P2-2 core: 보관함 검색·필터·정렬 엔진 — `core/library/`, `feat/p2-library-core`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `core/library/LibraryItem.kt`(신규) — `LibraryItem(url, title, author, isFavorite, isDownloaded, readCount, totalCount, lastReadAtMillis, addedAtMillis, tags, source, finished)`와 계산 값 `id`·`isStarted`·`isRead`·`isFinished`·`isInProgress`·`progressPercent`
  - `core/library/LibraryFilterState.kt`(신규) — `LibraryReadFilter`(ALL·UNREAD·READ·IN_PROGRESS·FINISHED, `matches`), `LibrarySort`(RECENT_READ·TITLE_ASC), `LibraryFilterState(query, readFilter, downloadedOnly, favoritesOnly, sort)` + `DEFAULT`·`isDefault`·`toJson()`/`fromJson(raw)`(순수 Kotlin `NovelJson` 사용, 깨진 값·모르는 enum 기본값 복원, 검색어 200자 상한)
  - `core/library/LibraryQueryEngine.kt`(신규) — `apply(items, state)`·`filter`·`sort`·`matches`. 제목·작가 대소문자 무시 부분 일치(앞뒤·연속 공백 무시, NFC, 여러 단어 AND), RECENT_READ(마지막 읽은 시각 내림차순→제목→주소), TITLE_ASC(한국어 `Collator`+숫자 자연 순→주소). 호출마다 정규화 제목·비교기를 한 번만 만들어 1,000개 300ms 이내
  - `core/library/LibraryItemMapper.kt`(신규) — `FavoritesStore.LibraryEntry`·`Favorite`·`ReaderPositionStore.RecentChapter`·`DownloadedChapterSummary` → `LibraryItem` 매핑, 주소 기준 `merge(library, favorites, downloads, recents)`(플래그 OR·진행 최댓값·담긴 시각 최솟값), `hostOf(url)`
  - 테스트(신규 2파일 54건): `core/library/LibraryQueryEngineTest.kt`(41) — 검색·읽음 필터 5종·다운로드/즐겨찾기 조합·정렬(가나다·영문·자연 숫자·동률)·항목 계산 값·JSON 왕복/안전 복원·1,000개 300ms 성능, `core/library/LibraryItemMapperTest.kt`(13) — 저장소 모델 매핑·`merge`·`hostOf`
- **변경 파일**: 신규 `core/library/{LibraryItem,LibraryFilterState,LibraryQueryEngine,LibraryItemMapper}.kt`, 테스트 `app/src/test/java/com/kkabi/comicviewer/core/library/{LibraryQueryEngineTest,LibraryItemMapperTest}.kt`; 수정 `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P2-2 보관함 검색·필터 코어 — 제목/작가 검색, 읽음/안 읽음/다운로드 완료/즐겨찾기 필터, 최근 읽은 순/제목 순 정렬을 화면과 분리한 순수 Kotlin 엔진으로 만들고 까바 `P2-2 ui/`가 이어 붙일 공개 API로 고정
- **테스트 결과**: `gradle --offline testDebugUnitTest assembleDebug --max-workers=1` **922건 통과(실패 0, 오류 0, 87 스위트)** — 기존 868 + 신규 54, `assembleDebug` 성공(13,208,785 bytes debug APK)
- **주의사항**: `ui/`·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/`·`localapi/`·기존 `core/` 파일 무수정, 새 권한·라이브러리 없음. 기존 저장소 키·형식 변경 없음. 새 누수 요인 0건(순수 Kotlin·정적 가변 상태 없음). 실기기 확인은 ui 연결 뒤 최종 APK에서(에뮬레이터 없음).

## 2026-12-21 (P1-dig-ui: 다운로드 큐 UI·도메인 변경 안내·오류 카드 연동 — `ui/dig/`, `feat/p1-dig-ui`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `ui/dig/DigUiModel.kt`(신규, 순수 Kotlin) — `DigQueueSnapshot`→`DigQueueUi`/`DigItemUi`, `DigQueueEvent`→`DigNotice`(`DomainChanged`·`StorageBlocked`·`RestoreWarning`·`MissingReported`·`BrowserRequired`·`ItemFinished`). 확정/불확정 진행("N장 수집됨"), `PARTIAL`은 완료가 아닌 일부 완료 + `missingPageNumbers`(1부터)·페이지 표시 장 수 불일치, 429 남은 시간(`ErrorUi.retryWaitText`), 동시성 선택지 `[2, 3]`, `DomainChangeNotice`/`pendingDomainChanges`, `StorageShortfall` MB 문구, `ErrorUiModel` 연동, 큐 요약·배지·제어 가능 상태
  - `ui/i18n/DigUiStrings.kt`(신규) — 큐 UI 한국어 문구 분리(`UiStrings` 무수정, 255 인자 한도 유지)
  - `ui/dig/DigQueueSheet.kt`(신규) — `DigQueueSheet`(ModalBottomSheet)·`DigQueueSection`·`DigQueueItemCard`·`DigQueueBadge`·`DigQueueEntryRow`·`DigQueueActionRow`·`DigNoticeCard`·`DigQueueActions`·`rememberDigClock`. 큐 전체 `pause()`/`resume()`/`setChapterConcurrency()`, 항목별 `cancel`/`retry`/`retryMissing`/`remove`, 누락 장 다시 받기, `ViewerErrorCard` 재사용(브라우저 열기·진단 요약 복사), 도메인 변경·저장 공간 부족·복원 경고 안내
  - 연결 — `DownloadCenter`에 `siteParsers`·`digQueue: DigDownloadQueue` 노출, `status`·`isBusy`·`cancelEverything`에 큐 포함, 큐 제어 래퍼(서비스 깨움). `DownloadSnapshot`에 `Kind.DIG_QUEUE`·`DownloadSnapshots.of(..., digSnapshot)` 하위 호환 추가. `ReaderViewModel`이 `digSnapshot`·`digNotice`(events 수집)·큐 제어·`enqueueDigChapter`·`reportDigImageDecodeFailure`·`onApiOriginChanged`·`requestBrowserForDigQueue`/`retryDigAfterBrowser` 제공. `HomeScreen`(머리말 배지·안내 배너·큐 시트·브라우저 뒤 재시도)·`HomeSettingsSheet`(큐 진입 행·origin 변경 전달)·`ApiSettingsSection`(`originRevision` 비교)·`ReaderScreen`(상단 배지·시트·오프라인 디코딩 실패 신고)·`ViewSettingsSheet`(「이 화를 저장 큐에 넣기」·큐 진입). `ChapterImage`·`PagedReader`·`WebtoonReader`에 `onDecodeFailure`/`onImageDecodeFailure` 콜백 배관
  - 테스트: `ui/dig/DigUiModelTest.kt`(신규 34건) — 진행률 확정/불확정, 부분 완료·`missingPageNumbers`·페이지 표시 불일치, 429 대기, 동시성 2~3, 도메인 변경, 저장 공간 부족, 이벤트 안내 전종, `ErrorUiModel` 연동, `DigUiStrings`·`UiStrings` 무수정, `DownloadSnapshots` `DIG_QUEUE`, `DownloadCenter`/`DigDownloadQueue` 시그니처·컴파일 연결·누수 계약
- **변경 파일**: 신규 `ui/dig/{DigUiModel,DigQueueSheet}.kt`, `ui/i18n/DigUiStrings.kt`, 테스트 `ui/dig/DigUiModelTest.kt`; 수정 `download/DownloadCenter.kt`, `download/DownloadSnapshot.kt`, `ui/ReaderViewModel.kt`, `ui/home/HomeScreen.kt`, `ui/home/HomeSettingsSheet.kt`, `ui/home/ApiSettingsSection.kt`, `ui/viewer/ReaderScreen.kt`, `ui/viewer/ViewSettingsSheet.kt`, `ui/viewer/ChapterImage.kt`, `ui/viewer/PagedReader.kt`, `ui/viewer/WebtoonReader.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P1-dig-ui — PR #30 `core/dig` 공개 API 위에 다운로드 큐 UI(진행·부분 완료·누락 장 재시도·도메인 변경·저장 공간·ErrorUiModel 연동)를 올리고 홈·뷰어에서 자연스럽게 열어 제어하도록 연결
- **테스트 결과**: `/workspace/toolchain/g.sh --offline testDebugUnitTest --max-workers=1` **868건 통과(실패 0, 오류 0, 85 스위트)** — 기존 834 + 신규 34, `assembleDebug --offline --max-workers=1` 성공(13,376,484 bytes debug APK)
- **주의사항**: `core/`·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정, 새 권한·라이브러리 없음. 기존 저장 칩·묶음 저장·P0-2 오류 안내·P0-1 백업 흐름 유지. 실기기 확인은 병합 뒤 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

## 2026-12-21 (P1 core: 3사 통합 파서 · 영속 다운로드 큐 — `core/parser/`, `core/dig/`, `feat/p1-core-parsers`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `core/parser/`(신규) — 스펙 §1.1 `SiteParser` 3함수(`listWorks`·`listEpisodes`·`extractImageUrls`)·`ParserContext`·`ParseOutcome`·`ExtractionStage`·`CountSource`·`DigImage`·`ExtractedEpisode`·`DynamicDomCollector` 계약
    - `SiteOrigins`(호출 시점 `ApiSettings` origin), `PageFetcher`/`OkHttpPageFetcher`(OkHttp+CookieBridge+`RetryPolicy.viewer()` 3회·300→800ms+`ErrorClassifier`+2MiB 상한)
    - `ConfigJs`/`ConfigJsParser`/`SiteConfigCache`(`{origin}/js/config.js` `dnsSrc`·`dnsSrc2`·`dnsSrc3`, 주석 무시, 프로토콜 상대→절대, https 아님·사설/로컬 호스트 거부, origin+`originRevision()` 키 캐시·origin 변경 즉시 무효)
    - `CookManaSiteParser`(API `/api/detail/{id}` → `urls`·`folder3`·`dnsSrc2 kr` + `dnsSrc3` 폴백 → 정적 HTML → WebView DOM; `detail-paging` 회차 목록), `KmanaSiteParser`(실측 HTML 임베드 변수 + `KmanaUrlBuilder` `dealSrc(url, folder, folder2)` + `dnsSrc2→dnsSrc3` 폴백 → WebView DOM; 작품 페이지 링크 회차 목록), `MarumaruSpaParser`+`MarumaruDomParser`(정적 HTML·임베드 JSON → 스크립트가 부른 API/JSON → WebView DOM, 차단 감지)
    - `EphemeralWebViewDomCollector` — `applicationContext`만 보관, 호출 안에서만 WebView 생성, `finally`에서 `stopLoading()`·`removeView`·`removeJavascriptInterface`·`destroy()`
    - `SiteParserRegistry`(주소별 파서 선택·호출 시점 문맥·기본 3사 파서)
  - `core/dig/`(신규) — `DigDownloadQueue`·`DigQueueModels`·`DigQueueJson`: 회차 동시성 2(1~3)·이미지 동시성 3(2~3), `RetryPolicy.download()`·`ErrorClassifier` 위 `.tmp`→검증→`%03d.<ext>` rename, `.partial/progress.json` 검증 지점·이어받기·목록 변경/손상 장만 재다운로드, `reportImageDecodeFailure`, 장 수 대조(`missingIndices` 0부터·`MissingImagesReport`)·`retryMissing`, 429 `Retry-After`(최대 300초) `WAITING_RETRY`·회차 재시도 3회, `dnsSrc2→dnsSrc3` 폴백(5xx/연결/시간 초과만), 401/403/캡차/Cloudflare `NEEDS_BROWSER`+`BrowserChallenge`, 시작 전 저장 공간 체크(`StatFs`)·저장 공간 부족 `StorageBlocked`/`PAUSED`, `queue_v1.json` 원자적 영속·복원·깨진 JSON 백업, `meta.json` 형식 3(기존 `ChapterDownloadStore` 호환), 도메인 변경 `DomainChangeNotice`/`DomainChanged`
  - `localapi/ApiSettings.java` — `cookOrigin()` 공개화 + `kmanaOrigin()`·`marumaruOrigin()`·`originRevision()`(AtomicLong, init/save/restore에서 +1)만 추가(기존 시그니처 유지)
  - `core/ComicExtractor.kt` — P1 파서가 맞는 주소는 `extractImageUrls`를 먼저 쓰고 `ParseOutcome.Failure`를 `ComicExtractException(message, viewerError)`로 옮긴다(회귀 없음, `RetryPolicy.viewer()` 이중 재시도 없음)
  - 테스트 6파일 81건: `core/parser/{ConfigJsTest,CookKmanaParserTest,MarumaruParserTest,ApiSettingsBindingTest,WebViewCollectorContractTest}.kt`, `core/dig/DigDownloadQueueTest.kt`. `LocalHttpServer`에 경로별 상태·503 횟수·Content-Type 설정만 추가(기본 동작 불변)
- **변경 파일**: 신규 `core/parser/*.kt` 11개, `core/dig/*.kt` 3개, 테스트 7파일; 수정 `localapi/ApiSettings.java`, `core/ComicExtractor.kt`, `app/src/test/.../core/LocalHttpServer.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P1 확정 스펙(PR #29 `AI/specs/P1_IMAGE_DIGGING_PARSER.md`)의 P1-parser-core + P1-queue-core — 쿡마나·kmana·마루마루 3사 통합 파서(도메인·CDN 호출 시점 추적), 3단 추출 폴백, 영속 다운로드 큐·부분 실패 복구·장 수 검증
- **테스트 결과**: `gradle --offline testDebugUnitTest assembleDebug --max-workers=1` **834건 통과(실패 0, 오류 0, 84 스위트)** — 기존 753 + 신규 81, `assembleDebug` 성공(13,010,471 bytes debug APK)
- **주의사항**: `ui/`·`AI/specs/P1_IMAGE_DIGGING_PARSER.md`·`UiStrings`·`build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정. 실측 전 API 경로·셀렉터 하드코딩 없음(마루마루 API·작품 목록은 `UNSUPPORTED_SITE`). 실기기 확인은 까바 `ui/dig/` 연결 후 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

## 2026-12-21 (P1 3사 통합 파서·영속 다운로드 큐 확정 스펙 최신화 — `AI/specs/`, `docs/p1-3site-parser-spec`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `AI/specs/P1_IMAGE_DIGGING_PARSER.md` — `[Muse]` 원문과 `0ec8a8b` 교차 검증/3단 추출 분석은 그대로 보존하고, 그 아래 **P1 확정 스펙**(기준선 `main` `a7d333ac`)을 추가
    - **3사 통합 `SiteParser` 구조**: 쿡마나(`{COOK}/api/detail/{id}` → `data.urls`·`data.folder3` + `{COOK}/js/config.js` `dnsSrc2`) · kmana(`kmana10.net/detail/1/252` 실측 — `config.js` `dnsSrc`·`dnsSrc2`·`dnsSrc3`(2→3 폴백), `detail.js` `dealSrc(url, folder, folder2)`) · 마루마루(SPA, 처음 8장+스크롤 추가, `/webtoon/{작품ID}/{회차ID}/{해시}.webp`). `ApiSettings` 주소 4개(`SITE`·`NOVEL`·`COOK`·`K`)와 `{도메인}/js/config.js` CDN을 호출 시점에 추적하고 origin 변경 시 캐시 무효·`DomainChangeNotice` 연결
    - **3단 다각도 추출 폴백**: 정적 HTML → API/JSON → 동적 WebView 스크롤 DOM(얻은 직후 `stopLoading()`·`destroy()`, Activity/Context 미보유). 사이트별 순서(쿡마나·kmana는 실측 API 우선), Cloudflare·캡차는 P0-2 `ViewerError.suggestsBrowser` + `CookieBridge` 연동(자동 우회 없음)
    - **공통 영속 다운로드 큐 & 부분 실패 복구**: 회차 동시성 2~3(이미지 엔진 전역 8·호스트 4와 분리), `queue_v1.json` 원자적 영속, 시작 전 `StatFs` 저장 공간 체크, `.partial`/`progress.json` 회차별 검증 지점 저장·누락분 이어받기·손상 파일만 재다운로드·부분 회차 완료 표시 금지, 429 `suggestedWaitMs` 대기 준수·재시도 상한, 수집 장 수 대조·누락 장 보고
    - **`core/`↔`ui/` 인터페이스 계약**: `SiteParser` 3함수·`PageFetcher`·`DynamicDomCollector`·`DigDownloadQueue`/`DigQueueSnapshot`·`DigQueueEvent`(도메인 변경·저장 공간·누락 장·브라우저 필요) 제안, P0-2 `ErrorUiModel`/`ViewerErrorCard` 재사용, `UiStrings`·`BackupEngine` v1·`FirecrawlConsent` 경로 무수정, P1 역할 분담(까비 `core/` · 까바 `ui/`)과 PR 분할(P1-parser-core / P1-queue-core / P1-dig-ui)
  - `AI/CURRENT_TASK.md` — 이번 Task·Goal·Requirements·Files·Do Not·Acceptance Criteria·RAM 누수 점검 추가
- **변경 파일**: 수정 `AI/specs/P1_IMAGE_DIGGING_PARSER.md`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md` (문서만, 코드 변경 0줄)
- **변경 이유**: Notion 「클릭뷰어 개선방안 고민」의 `[까비]` P1 3사 통합 파서 확정 스펙 보완(`kmana10.net` 실측) · `[Cue]` 부분 실패 복구 개선안 · `[까비]` P1 역할 분담을 P0 완결 기준(`a7d333ac`)에 맞춰 저장소 문서로 최신화
- **테스트 결과**: 문서 전용이라 테스트·빌드 미실행. `git diff --stat`로 문서 3개만 변경 확인
- **주의사항**: `app/` 소스·`core/`·`ui/`·`localapi/`·Gradle·CI·매니페스트·`AI/MAP.md`·`pr12.diff` 무수정. 실측되지 않은 API 경로·셀렉터는 하드코딩 금지. 자동 병합하지 않음.

## 2026-12-21 (P0-2 오류 원인별 안내·재시도 UI — `ui/error/`, `feat/p0-2-error-ui`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `ui/error/ErrorUiModel.kt`(신규) — 순수 Kotlin `ErrorUiModel`·`ErrorUi`: `ViewerErrorCategory` 9종 × `ViewerErrorScope` 2종 한국어 문구 선택, `showRetry`(`retryable`), `showBrowser`(`suggestsBrowser || isBlocked`, 미지원 사이트 폴백 옵션), `showCopy`, `retryWaitText`("약 N초/분 후 재시도 권장"), `safeBrowserUrl`(기존 `BrowserUrl`로 `http(s)`만 통과), `diagnostics`(`safeSummary`+분류·범위·원인 코드·HTTP 상태·호스트, 토큰 한 번 더 마스킹), `withWaitHint`·`downloadFailureMessage`, `viewerErrorOf`/`viewerErrorOfMessage`
  - `ui/i18n/ErrorUiStrings.kt`(신규) — 오류 안내 한국어 문구·9종×2종 문구 표·진단 요약 형식(`UiStrings` 무수정, 255 인자 한도 유지)
  - `ui/components/ViewerErrorCard.kt`(신규) — 원인별 제목·설명·추천 행동·대기 안내·행동 버튼(다시 시도 / 브라우저로 열기 / 진단 요약 복사 / 닫기), 홈용·뷰어 HUD용(`dark`) 스타일
  - 연결 — `ReaderUiState`·`ReaderViewModel`·`NovelUiState`·`NovelViewModel`에 `errorInfo: ViewerError?` 추가(로드 시작·성공·오류 닫기에서 정리), `NovelViewModel.retryFailed()` 추가. `HomeScreen`·`NovelHome`·`ReaderScreen`·`NovelReaderScreen`의 오류 배너를 `ViewerErrorCard`로 교체하고 클립보드 복사·기존 브라우저 창 열기(`onOpenBrowser`·`openBrowserWindow`·`requestBrowserForDownload(null, url)`) 연결. `NeedsBrowserHint.viewerError`·`NeedsBrowserCard`에 진단 요약 복사 버튼 추가. 이미지 저장 실패 스낵바에 권장 대기 시간 덧붙임
  - 테스트: `ui/error/ErrorUiModelTest.kt`(신규 28건) — 9종×2종 문구·범위 구분, 재시도/브라우저/대기 포맷, `http(s)` 검증, `safeSummary` 진단 복사·토큰 마스킹, 예외·다운로드 결과 연결, Compose·ViewModel 컴파일 계약
- **변경 파일**: 신규 `ui/error/ErrorUiModel.kt`, `ui/i18n/ErrorUiStrings.kt`, `ui/components/ViewerErrorCard.kt`, 테스트 `ui/error/ErrorUiModelTest.kt`; 수정 `ui/ReaderUiState.kt`, `ui/ReaderViewModel.kt`, `ui/home/HomeScreen.kt`, `ui/novel/NovelViewModel.kt`, `ui/novel/NovelHome.kt`, `ui/novel/NovelReaderScreen.kt`, `ui/viewer/ReaderScreen.kt`, `ui/viewer/NeedsBrowserHint.kt`, `ui/components/NeedsBrowserCard.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P0-2 `ui/` — PR #27 `core/error/` 공개 API 위에 원인별 안내·재시도 버튼·권장 대기·브라우저로 열기·진단 요약 복사를 연결하고 기존 예외 메시지·다운로드 흐름은 유지
- **테스트 결과**: `testDebugUnitTest --offline --max-workers=1` **753건 통과(실패 0, 오류 0, 78 스위트)** — 기존 725 + 신규 28, `assembleDebug --offline --max-workers=1` 성공(12,925,592 bytes debug APK)
- **주의사항**: `core/`·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정, 새 권한·라이브러리 없음. 실기기 확인은 병합 후 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

## 2026-12-21 (P0-2 오류 분류·재시도 코어 — `core/error/`, `feat/p0-2-core-errors`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `core/error/ViewerError.kt`(신규) — `ViewerErrorCategory`(CONNECTION_FAILED·TIMEOUT·RATE_LIMITED_OR_BLOCKED·AUTH_OR_CAPTCHA·UNSUPPORTED_SITE·SERVER_ERROR·PARSE_OR_EMPTY + NOT_FOUND·UNKNOWN), `ViewerErrorScope`(SITE_CONNECTION·CHAPTER_IMAGE), `ClassifiedError`, `ViewerError`(category·retryable·suggestedWaitMs·safeSummary·causeCode·httpStatus·scope·host, `isBlocked`·`suggestsBrowser`), `ErrorSanitizer`(호스트만 남기는 `safeHost`/`safeUrl`, Authorization/Bearer/토큰/API 키 마스킹 `maskSecrets`, 분류별 한국어 `safeSummary`)
  - `core/error/RetryPolicy.kt`(신규) — 기존 `core/download/RetryPolicy`를 옮겨 확장(`shouldRetry`·`delayFor`·`maxSuggestedWaitMs`). `RetryPolicy.download()`은 기존 6회·지터 0.2 유지, `RetryPolicy.viewer()`는 3회·300ms→800ms. `core/download/DownloadEngine.kt`는 클래스를 지우고 `typealias RetryPolicy`만 남겨 기존 호출·테스트 호환
  - `core/error/ErrorClassifier.kt`(신규) — `classifyHttp`(429 `Retry-After`·403 차단/캡차/로그인/Cloudflare·401·404/410·408·451·400·5xx, 501/505만 영구), `classifyThrowable`(SocketTimeout·InterruptedIO·DNS·Connect·NoRoute·Socket·TLS·IllegalArgument/MalformedURL·원인 체인), `classifyHtml`, `parseRetryAfter`(초·RFC 1123 날짜·상한), `parseOrEmpty`·`unsupportedSite`·`fromMessage`, `fromDownloadResult`(+`DownloadResult.toViewerError`)
  - `ComicExtractor`·`NovelExtractor`·`MarumaruNovelSource` — `RetryPolicy` 기반 재시도 루프로 통일(429·일부 5xx·시간 초과·연결 오류 재시도, 403/404/캡차/로그인/파싱 실패 즉시 실패). 기존 메시지 문장 유지, `ComicExtractException`·`NovelExtractException`에 `viewerError` 추가. `MarumaruNovelSource` `SiteHttpResponse.headers`(기본 빈 맵) 추가
  - `ChapterDownloadStore.DownloadIssue` — `viewerError: ViewerError? = null` 추가(이미지 범위 `CHAPTER_IMAGE`, `ErrorClassifier.fromDownloadResult`로 채움). 기존 필드·`DownloadState` 불변
  - 테스트: `core/error/{ErrorSanitizerTest,RetryPolicyTest,ErrorClassifierTest,CoreErrorIntegrationTest}.kt` 신규 59건, `LocalHttpServer`에 페이지 상태·`Retry-After` 설정 추가(기본 동작 불변)
- **변경 파일**: 신규 `core/error/{ViewerError,RetryPolicy,ErrorClassifier}.kt`, 테스트 `core/error/{ErrorSanitizerTest,RetryPolicyTest,ErrorClassifierTest,CoreErrorIntegrationTest}.kt`; 수정 `core/ComicExtractor.kt`, `core/NovelExtractor.kt`, `core/MarumaruNovelSource.kt`, `core/ChapterDownloadStore.kt`, `core/download/DownloadEngine.kt`, `app/src/test/java/com/kkabi/comicviewer/core/LocalHttpServer.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P0-2 오류 원인별 안내·재시도 — 문자열 하나로 뭉개던 실패를 분류·재시도 가능 여부·권장 대기·가려진 요약으로 나눠 까바 `ui/`가 원인별 안내·재시도 버튼·부가 행동을 고를 수 있게 함
- **테스트 결과**: `gradle --offline testDebugUnitTest assembleDebug --max-workers=1` → **725건 통과(실패 0, 77 스위트)** — P0-2 신규 59건 포함(P0-3 병합 뒤 리베이스), `assembleDebug` 성공(debug APK)
- **주의사항**: `ui/`·`localapi/ApiSettingsSection.kt`·`localapi/FirecrawlUi.java`·`localapi/CookViewer.java`(까바 P0-3 영역)·`UiStrings`·`build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml` 무수정. 기존 예외 메시지·`DownloadResult`·`DownloadState` 시그니처 유지(하위 호환). `safeSummary`에는 경로·쿼리·사용자 정보·API 키가 들어가지 않는다(호스트·HTTP 상태만). 실기기 P0-2 `ui/` 연결 확인은 까바 작업 뒤.

## 2026-12-21 (P0-3 Firecrawl 외부 전송 사전 고지·동의 + FirecrawlUi 닫힘 가드, `feat/p0-3-firecrawl-notice`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `localapi/FirecrawlConsent.java`(신규) — 고지 문구·버튼 상수와 동의 상태 전이 순수 함수(`onToggle`·`afterToggleNotice`·`beforeRequest`·`afterRequestNotice`·`revoke`·`afterKeyDeleted`·`effectivelyEnabled`). 고지 본문에 「Firecrawl 사용 시 현재 열려는 페이지의 URL·경로·쿼리 파라미터가 외부 서버(api.firecrawl.dev)로 전송됩니다」와 「API 키는 기기 내 암호화 저장(KeyStore AES-GCM)되지만 요청 URL은 외부로 나갑니다」를 명시
  - `localapi/FirecrawlUi.java` — 스위치 ON(Compose·native `addSettings`)과 실제 요청 직전(`launch`, `CookViewer` 호출부)에서 동의가 없으면 사전 고지 다이얼로그(`동의하고 사용`/`취소(사용 안 함)`)를 먼저 띄우고, 취소 시 전환·요청 중단(외부 요청 0건). 동의는 `firecrawl_options`의 `consent_v1`에 저장, `enabled()`는 저장 ON+동의일 때만 참. OFF는 동의 유지·설정에서 고지 재확인/「동의 철회」·키 삭제 시 동의 초기화+스위치 끔
  - `localapi/FirecrawlUi.java` 닫힘 가드 — `WeakReference`(Dialog/TextView/WebView)·`AtomicBoolean open`·`isShowing`/`isFinishing`/`isDestroyed`/`isAttachedToWindow` 검사·`removeCallbacks`·`stopLoading`·`removeView`·`destroy`, 요청 스레드 daemon화, `Handler(Looper.getMainLooper())` 메인 전환
  - `localapi/ApiSettings.java` — Compose UI용 공개 헬퍼(`firecrawlConsent`·`grantFirecrawlConsent`·`revokeFirecrawlConsent`·고지 문구 getter) 추가, 기존 시그니처 유지
  - `ui/i18n/ApiSettingsStrings.kt` — P0-3 고지·버튼 한국어 문구 9개 추가(`UiStrings` 무수정)
  - `ui/home/ApiSettingsSection.kt` — 스위치 ON 시 `FirecrawlNoticeDialog`, 「Firecrawl 외부 전송 안내」 행→`FirecrawlNoticeReviewDialog`(고지 재확인·동의 철회), 키 삭제 뒤 동의·스위치 상태 재동기화, `deleteFirecrawlKey` 동의 초기화 연동
  - 테스트: `localapi/FirecrawlConsentTest.kt`(신규 10건) — 고지 필수 요소·문구 일치·동의/거절 상태 전이·`FirecrawlUi` 닫힘 가드·`ApiSettingsSection`/`CookViewer` 연결
- **변경 파일**: 신규 `localapi/FirecrawlConsent.java`, `app/src/test/java/com/kkabi/comicviewer/localapi/FirecrawlConsentTest.kt`; 수정 `localapi/FirecrawlUi.java`, `localapi/ApiSettings.java`, `ui/home/ApiSettingsSection.kt`, `ui/i18n/ApiSettingsStrings.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P0-3 — Firecrawl 사용 전 외부 URL 전송 고지·동의, 거절 시 요청 0건, 동의 저장·철회, `P0-0` 검수 메모의 `FirecrawlUi` 백그라운드 스레드/닫힘 가드 보강
- **테스트 결과**: `testDebugUnitTest --offline --max-workers=1` **666건 통과(실패 0, 오류 0, 73 파일)** — 기존 656 + 신규 10, `assembleDebug --offline --max-workers=1` 성공(12.2MiB debug APK, 12,814,484 bytes)
- **주의사항**: `core/backup/`·`core/errors/`(상대 측 P0-2 병렬 영역)·`ui/i18n/Strings.kt`(`UiStrings`)·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정. 실기기 확인은 병합 후 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

---

## 2026-12-21 (P0-1 백업/복원 UI — SAF·미리보기·병합/덮어쓰기, `feat/p0-1-backup-ui`)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `ui/home/BackupSection.kt`(신규) — 홈 설정 시트에 「전체 데이터 백업 및 복원」 구역 추가. `ActivityResultContracts.CreateDocument("application/zip")`로 `clickviewer-backup-YYYYMMDD-HHmm.zip` 저장, `OpenDocument()`(`application/zip`·`application/octet-stream`·`*/*`)로 복원 파일 선택. `rememberCoroutineScope()` + `Dispatchers.IO`에서 `AndroidBackup.engine(appContext)`의 `exportTo`/`inspect`/`restore`를 실행하고 스트림은 `use { }`로 닫는다. 진행 중 로딩 인디케이터·버튼 비활성화
  - 복원 미리보기 대화상자 — 항목 6개(즐겨찾기·보관함·이어보기 위치·최근 기록·화면 설정·주소 설정) 개수, 만든 날짜·형식 버전, `warnings`, `hasCurrentData` 경고와 현재 개수 요약, 덮어쓰기 주의 문구. 「병합 복원 (MERGE)」/「덮어쓰기 복원 (OVERWRITE)」 선택, 덮어쓰기는 2차 확인 대화상자. `Invalid`·`Failure`는 AlertDialog로 사유 안내, `Success`는 모드별 결과 문장+토스트
  - `ui/home/BackupUiModel.kt`(신규) — 파일 이름·미리보기 행/요약·모드 라벨/힌트·오류/결과 문장·SAF MIME 상수(순수 JVM)
  - `ui/i18n/BackupUiStrings.kt`(신규) — 이 구역 한국어 문구(`UiStrings` 무수정, 255 인자 한도 회피). 「API·링크 수정」의 주소 설정 백업과 포함/제외 항목·제목을 명확히 구분
  - `ui/home/HomeSettingsSheet.kt` — `key(restoreRevision) { ApiSettingsSection() }` 아래 `BackupSection(onRestored = { restoreRevision++; vm.reloadAfterBackup() })` 배치
  - `ui/ReaderViewModel.kt` — `reloadAfterBackup()` 추가(복원 뒤 최근 기록 재읽기). 설정·즐겨찾기·보관함은 DataStore 흐름으로 자동 반영
  - 테스트: `ui/home/BackupUiTest.kt`(신규 18건)
- **변경 파일**: 신규 `ui/home/BackupSection.kt`, `ui/home/BackupUiModel.kt`, `ui/i18n/BackupUiStrings.kt`, `app/src/test/java/com/kkabi/comicviewer/ui/home/BackupUiTest.kt`; 수정 `ui/home/HomeSettingsSheet.kt`, `ui/ReaderViewModel.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`, `AI/MAP.md`
- **변경 이유**: P0-1 버전 관리형 전체 백업/복원 엔진(PR #24, `a8e5dac`) 위에 ui 흐름(SAF 저장/열기·항목 수 미리보기·병합/덮어쓰기 선택·결과 안내) 연결
- **테스트 결과**: `testDebugUnitTest --offline --max-workers=1` **656건 통과(실패 0, 72 파일)** — 기존 638 + 신규 18, `assembleDebug --offline --max-workers=1` 성공(12.2MiB debug APK, 12,801,726 bytes)
- **주의사항**: `core/backup/`·`UiStrings`·`app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`pr12.diff` 무수정. P0-1 엔진 허용 목록에 다운로드 목록 메타데이터는 없어(즐겨찾기·보관함·이어보기·최근 기록·화면 설정·주소 설정만) 화면 안내에도 다운로드 파일·목록은 제외로 적었다. 실기기 SAF 확인은 병합 후 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

---

## 2026-12-21 (ApiSettings Compose UI 정리 + P1 이미지 디깅 파서 사양 정리)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `ui/home/ApiSettingsSection.kt`(신규) — 홈 설정 시트의 `ApiSettings` 영역을 `AndroidView(ApiSettings.createView)`에서 **Material 3 Compose UI**로 재구성. 주소 4개 카드, 소설/쿡마나 회차 웹 열기, 주소 설정 백업 보기(선택 복사·전체 복사)/복원, Firecrawl 스위치·API 키 설정/삭제 대화상자를 Compose `AlertDialog`·`OutlinedTextField`로 구현
  - `ui/i18n/ApiSettingsStrings.kt`(신규) — 기존 native 화면 문구를 한국어 그대로 분리(`UiStrings` 무수정, 255 인자 한도 회피)
  - `localapi/ApiSettings.java` — Compose가 읽고 쓰는 최소 public static 헬퍼만 추가(`target*`, `previousOrigin`, `normalizeTargetOrigin`, `isComicConflict`, `saveTargetOrigin`, `backupText`, `restoreBackup`, `novelEntry`, `cookEntry`, `cookEntryHint`, `openNovelEntry`, `openCookEntry`, Firecrawl 연동 6개). 기존 시그니처·동작 유지
  - `localapi/FirecrawlUi.java` — `setEnabled`·`hasKey`·`deleteKey` 패키지 헬퍼 추가(기존 `addSettings`·`editKey`·`enabled`·`saveKey`·`readKey` 유지)
  - `localapi/NovelWeb.java` — 2인자 `open(Context,String)`를 private→package-private으로 열어 `ApiSettings.openNovelEntry`가 기존 웹 보기 흐름을 그대로 타게 함(시그니처 동일)
  - `ui/home/HomeSettingsSheet.kt` — `AndroidView`·`ApiSettings` import와 private `ApiSettingsSection` 래퍼 제거, 새 Compose `ApiSettingsSection()` 호출
  - `AI/specs/P1_IMAGE_DIGGING_PARSER.md`(신규) — 사용자 첨부 "이미지 디깅 파서 프롬프트" 원문 그대로 + 적용 사양 교차 검증·3단 추출 전략·P1 보완 과제·한계 분석
  - `AI/CURRENT_TASK.md` — 이번 작업·RAM 누수 점검표·P0→P1→P2 로드맵 요약 추가
  - 테스트: `localapi/ApiSettingsComposeTest.kt`(신규 10건), `localapi/LocalApiCoreTest.kt`(P0-0 연결 지점을 Compose 구역 기준으로 갱신)
- **변경 파일**: 신규 `ui/home/ApiSettingsSection.kt`, `ui/i18n/ApiSettingsStrings.kt`, `AI/specs/P1_IMAGE_DIGGING_PARSER.md`, `app/src/test/java/com/kkabi/comicviewer/localapi/ApiSettingsComposeTest.kt`; 수정 `ui/home/HomeSettingsSheet.kt`, `localapi/ApiSettings.java`, `localapi/FirecrawlUi.java`, `localapi/NovelWeb.java`, `localapi/LocalApiCoreTest.kt`, `AI/CURRENT_TASK.md`, `AI/CHANGELOG.md`
- **변경 이유**: 사용자 요청 — "모든 자료는 깃헙에 정리해서 갱신해" + `ApiSettings` 영역 Material 3 Compose UI 정리 + 첨부 `이미지 디깅 파서 프롬프트` 저장소 정리
- **테스트 결과**: `testDebugUnitTest --offline --max-workers=1` **600건 통과(실패 0)** — 기존 590 + 신규 10, `assembleDebug --offline` 성공(12.1MB APK)
- **주의사항**: `app/build.gradle.kts`·`.github/workflows/*`·`AndroidManifest.xml`·`res/values/strings.xml`·`ui/i18n/Strings.kt`(`UiStrings`)·`core/backup/`·`pr12.diff` 무수정. 실기기 화면 확인은 병합 후 최종 APK에서(에뮬레이터 없음). 자동 병합하지 않음.

---

## 2026-12-21 (P0-1 코어 백업/복원 엔진 — `core/backup/`, schemaVersion 1 ZIP)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `core/backup/` 신규 6파일 — `BackupModels`(공개 모델 `BackupPreview`·`BackupCounts`·`RestoreMode`·`BackupDocument`·`BackupInspection`/`BackupExportResult`/`BackupRestoreResult`·`BackupError(Code)`), `BackupJson`(`org.json` 없는 순수 JSON), `BackupCodec`(허용 목록·검증·병합·경고·`ApiUrlSchema` HTTPS 정규화), `BackupArchive`(ZIP 컨테이너·manifest·SHA-256·EOCD 확인·경로/중복/크기 제한), `BackupEngine`(export/inspect/restore + 실패 롤백), `AndroidBackupStores`(`AndroidBackup.engine(context)` + DataStore/SharedPreferences/SettingsStore 섹션 저장소)
  - 백업 허용 목록: `comic_favorites`(`favorites_json`·`library_json`) · `reader_positions`(`pos_*`·`recent_json`) · `ui_settings` 9키 · `kkabi_api_settings_v1` 주소 4키. 그 밖의 키(특히 `firecrawl_options`·`firecrawl.bin`·Firecrawl API 키·KeyStore·쿠키·토큰·`previous_*`)는 내보내기에서 빠지고 복원에서도 무시·경고
  - ZIP: `manifest.json`(format `kkabi-backup`·app `com.kkabi.comicviewer`·schemaVersion 1·createdAt·files[{name,bytes,sha256}]) + `favorites.json`·`reader_positions.json`·`ui_settings.json`·`api_urls.json`. 상위 버전 거부, SHA-256 불일치·manifest 누락·여분 항목·경로(`..`)·항목 4MiB/총 8MiB 초과 거부
  - `inspect`는 저장소를 전혀 바꾸지 않고 `BackupPreview`(schemaVersion·createdAt·counts·currentCounts·warnings·favoriteCount·readingPositionCount·apiUrlCount·hasCurrentData) 반환. `restore`는 `MERGE`(기존 유지·같은 주소/키 갱신·새 항목 추가) / `OVERWRITE`(허용 키만 교체), 실패 시 이전 스냅샷으로 롤백(`NonCancellable`)
  - `FavoritesStore.kt`·`ReaderPositionStore.kt`의 top-level DataStore 접근자를 `private`→`internal`(같은 DataStore 싱글턴 공유, 2줄). `ui_settings`는 공개 `SettingsStore` API, 주소 4키는 SharedPreferences `commit` + `ApiSettings.init(app)` 갱신
  - `AI/MAP.md` 신규(1장 구조 지도·P0~P2 로드맵 요약·`AI/specs/P1_IMAGE_DIGGING_PARSER.md` 참조 — 스펙 문서 자체는 PR #23에서 정리), `AI/CURRENT_TASK.md`에 P0-1·로드맵·P1 스펙 요약 추가, P0-0 완료 상태 표기
- **변경 파일**: 신규 `core/backup/{BackupModels,BackupJson,BackupCodec,BackupArchive,BackupEngine,AndroidBackupStores}.kt`, 테스트 `core/backup/{BackupTestSupport,BackupRoundTripTest,BackupSecurityTest,BackupInvalidArchiveTest,BackupSupportRulesTest}.kt`; 수정 `core/FavoritesStore.kt`·`core/ReaderPositionStore.kt`·`AI/CURRENT_TASK.md`·`AI/CHANGELOG.md`; 신규 `AI/MAP.md`. `ui/`·`localapi/`·`UiStrings`·`build.gradle.kts`·`.github/workflows/` 무변경
- **변경 이유**: P0-1 버전 관리형 백업/복원 — `[키링]` 스펙(복원 전 항목 수 미리보기·임시 검증 후 원자적 반영·API 키/토큰 제외)과 까바 ui 연결용 코어 계약
- **테스트 결과**: PR #23 병합 뒤 리베이스(`b14a4dd`)에서 `gradle --offline testDebugUnitTest assembleDebug --max-workers=1` **638건 통과(실패 0, 71 suites)** — 기존 600 + 신규 38(RoundTrip 8·Security 2·InvalidArchive 22·SupportRules 6), `assembleDebug` 성공(12.6MB)
- **주의사항**: `ui/`(SAF 선택·미리보기 대화상자·병합/덮어쓰기)는 까바 몫. `ui_settings`의 `last_reader_mode`는 공개 API에 삭제 메서드가 없어 백업에 없을 때 기존 값을 둔다. `ui_settings`는 DataStore 1회 `edit`이 아닌 공개 setter 9개로 반영(실패 시 이전 값으로 롤백). v2 스키마가 생기면 `BackupArchive.decodeEntries`에 1→2 변환을 추가. 실기기 복원 확인 남음.

## 2026-12-21 (P0-0 클릭뷰어 1.0.82 기준선 이식 — localapi 14 + 연결 5파일)
- **날짜**: 2026-12-21
- **작업 내용**:
  - `app/src/main/java/com/kkabi/comicviewer/localapi/*.java` 14개 이식 — `ApiSettings`, `Origin`, `ComicRoute`, `CookLink`, `CookTap`, `CookWeb`, `CookViewer`, `CookDiagnostic`, `SafeReport`, `NovelLink`, `NovelSite`, `NovelWeb`, `FirecrawlCore`, `FirecrawlUi`
  - 컴파일 호환 2건: `FirecrawlCore` `com.click.fcjsoup.*` → 기존 `org.jsoup.*`(1.17.2), `ApiSettings.row(Composer)`에 `@Composable` 추가 + Kotlin `AndroidView` 래퍼가 쓸 `createView(Context)` 공개(Java `@Composable`은 Kotlin 컴포저블에서 바로 부를 수 없어서)
  - 연결: `MainActivity.onCreate`의 `super.onCreate` 다음·`enableEdgeToEdge` 전에 `ApiSettings.init(this)` / `HomeSettingsSheet`의 `SheetHeader` 바로 아래 `ApiSettingsSection()`(AndroidView로 **주소 4개 변경 버튼, 소설·쿡마나 회차 웹으로 열기, 주소 설정 백업 보기·복원, Firecrawl 스위치·API 키 설정** 표시) / `HomeScreen`의 만화 열기 3곳 `if (!CookTap.tryOpen(url)) vm.load(url)` / `ComicExtractor.extractOnce`의 `ApiSettings.comicPageUrl(resolved)` 요청 주소 치환 / `MarumaruNovelSource`의 Referer·작품/회차 API·회차 주소·안내 문구를 `ApiSettings` 값으로, `isMarumaruHost`는 기존 `^marumaru\d+\.com$` OR `ApiSettings.isNovelSiteHost(host)`
  - 기본 마루마루 소설 호스트 `https://marumaru118.com`(1.0.82 기준선). 114·115 등 다른 숫자 도메인 링크도 계속 인식하며 요청·canonical 주소는 설정값(118)으로 나간다
  - `usesCleartextTraffic="true"` 유지(전역 HTTP 차단은 P0-0에서 하지 않음 — 새 localapi 경로는 `Origin`·`CookLink`·`NovelLink`·`FirecrawlCore.safeUrl`에서 코드로 HTTPS만 허용). `applicationId`·고정 서명·`.github/workflows`·`app/build.gradle.kts`·버전 규칙(`GITHUB_RUN_NUMBER`) 무변경
  - 테스트: `MarumaruNovelSourceTest` 기대값 118 + 115/114 입력 인식 케이스 추가, 신규 `localapi/LocalApiCoreTest`(주소·링크·진단·SafeReport·ApiSettings 기본값·연결 지점 정적 확인), `localapi/FirecrawlCoreTest`
- **변경 파일**: 신규 `app/src/main/java/com/kkabi/comicviewer/localapi/*.java` 14개, `app/src/test/java/com/kkabi/comicviewer/localapi/{LocalApiCoreTest,FirecrawlCoreTest}.kt`; 수정 `MainActivity.kt`, `ui/home/HomeSettingsSheet.kt`, `ui/home/HomeScreen.kt`, `core/ComicExtractor.kt`, `core/MarumaruNovelSource.kt`, `core/MarumaruNovelSourceTest.kt`, `AI/CURRENT_TASK.md`
- **변경 이유**: 사용자 승인 P0-0 — 클릭뷰어 1.0.82 기준선(Java 14개 + 연결 16지점)을 까비뷰어(`com.kkabi.comicviewer`)에 이식. 사용자 강조: "api및 링크수정탭은 넣어놔"
- **테스트 결과**: `gradle --offline testDebugUnitTest` **590건 통과(실패 0)** — 기존 565 + 신규 25, `assembleDebug` 성공(12.3MB), `assembleRelease` 컴파일 성공(unsigned 8.4MB). debug APK DEX에서 localapi 14개 클래스와 호출 지점 확인(`ApiSettings.init` 1, `ApiSettings.createView` 1, `CookTap.tryOpen` 3, `ApiSettings.comicPageUrl` 1)
- **주의사항**: `JVM` 단위 테스트의 `org.json`은 안드로이드 껍데기라 `FirecrawlCore`의 유효 키 200 응답 파싱·HTTP 상태 분류(401/402/429)는 단위 테스트로 실행하지 못했다(키 검사·safeUrl·필터·키 없음/형식 오류 경로만 고정). 실기기에서 홈 설정 시트의 주소/링크 수정·쿡마나 웹 진단·Firecrawl 동작 확인이 남아 있다.

## 2026-12-16 (퀵쉐어 내보내기 — 만화 ZIP · 소설 TXT/EPUB, `core/export/` + `ui/`)
- **날짜**: 2026-12-16
- **작업 내용**:
  - `core/export/ExportNames` — 공유 파일 이름·ZIP 안쪽 이름 규칙(금지 문자 치환, 번호 채움 `001`, 길이 제한)
  - `core/export/ComicZipExporter` — 저장된 이미지를 `ZipOutputStream`으로 **스트리밍**해 ZIP 생성.
    작품 전체는 `001_회차명/001.jpg`, 회차 하나는 `001.jpg`(OOM 없음, 64KB 버퍼)
  - `core/export/EpubExporter` — 표준 EPUB 3 생성: `mimetype` 첫 항목 `STORED`(크기·압축크기·CRC, 추가 필드 없음),
    `container.xml`, `content.opf`, `toc.ncx`, `nav.xhtml`, 회차별 `chapter_0001.xhtml` + XML 이스케이프
  - `core/export/ShareExports` — `cacheDir/share_exports/` 관리(1시간 지난 파일·12개 초과분 정리, 같은 이름 재사용),
    `ShareExportResult`(Ready/Empty/Failed)·`NovelShareFormat`(TXT/EPUB)
  - `core/export/ComicShareExports`·`NovelShareExports` — 저장소 → 파일 내보내기 창구(ui는 파일을 직접 다루지 않음)
  - `core/NovelText` — `.txt` 본문 합치기를 한곳으로 모아 `NovelStore.seriesText`와 공유 내보내기가 같은 형식 사용
  - `ChapterDownloadStore.savedImageFiles·savedChapterTitle`, `NovelStore.seriesChapters·seriesTitle` 추가
  - `ui/share/QuickShare` — `FileProvider`(`${applicationId}.fileprovider`) + `ACTION_SEND`·`EXTRA_STREAM`·
    `ClipData`·`FLAG_GRANT_READ_URI_PERMISSION`·`createChooser`로 시스템 공유 시트(삼성 Quick Share 포함) 열기
  - `ui/share/ShareDialogs` — 소설 TXT/EPUB 형식 선택창, 만드는 동안의 진행창
  - 만화 「저장됨」: 폴더 줄 공유 아이콘(ZIP)·회차 줄 공유 아이콘 / 소설 「저장된 소설」: `공유` 알약 + 회차 줄 공유 아이콘
    (기존 `.txt` 기기 저장 SAF는 그대로 유지). `ChapterCard`에 선택적 `onShare`, `CardIconButton` 추가
  - 문구: `ui/i18n/ShareStrings.kt`(한국어 기준) — `UiStrings`는 항목 245개로 JVM 인자 한도(255)에 닿아 더 늘리면
    `ClassFormatError: Too many arguments in method signature`로 문구 화면이 멈춘다(영어·중국어 키트 추가 금지 유지)
- **변경 파일**: 신규 `core/export/{ExportNames,ComicZipExporter,EpubExporter,ShareExports,ComicShareExports,NovelShareExports}.kt`,
  `core/NovelText.kt`, `ui/share/{QuickShare,ShareDialogs}.kt`, `ui/i18n/ShareStrings.kt`, `res/xml/file_paths.xml`,
  테스트 `core/export/*Test.kt`·`core/NovelTextTest.kt`(신규)·`core/NovelStoreTest.kt`·`ui/novel/NovelServiceLifetimeTest.kt`,
  수정 `AndroidManifest.xml`(provider)·`core/ChapterDownloadStore.kt`·`core/NovelStore.kt`·`download/DownloadCenter.kt`·
  `ui/ReaderViewModel.kt`·`ui/novel/NovelService.kt`·`NovelViewModel.kt`·`NovelHome.kt`·`ui/home/HomeScreen.kt`·
  `ui/components/ListCards.kt`, `AI/CURRENT_TASK.md`·`AI/TECHNICAL.md`
- **변경 이유**: 사용자 요청 — "만화뷰어 다운받은거 퀵쉐어로 내보낼수있게 만들어줘 파일은 만화는 zip 소설은 txt나 epub으로 고를수있고"
- **테스트 결과**: `gradle --offline testDebugUnitTest` **565건 통과(실패 0)** — 기존 508 + 신규 57(테스트 파일 57 → 64),
  `gradle --offline assembleDebug` 성공(12.2MB APK)
- **주의사항**: 서명 설정·`.github/workflows`·`build.gradle.kts` 무수정. `UiStrings`에 항목을 더 넣으면 안 된다(위 이유).
  새 권한 없음(FileProvider는 권한이 아니다). 실기기 Quick Share 전송 확인은 병합 후 최종 APK에서(에뮬레이터 없음).

---

## 2026-12-14 (화면 방향 고정 — 자동·세로·가로, `ui/`)
- **날짜**: 2026-12-14
- **작업 내용**:
  - `ScreenOrientation`(자동·세로 고정·가로 고정) — 액티비티 `requestedOrientation`을 `UNSPECIFIED`/`PORTRAIT`/`LANDSCAPE`로 매핑,
    `next()`(시트 3단계 순환)·`quickToggle()`(HUD 빠른 버튼의 자동 ↔ 지금 방향 고정)·`parse()`(모르는 값 → 자동)
  - `ScreenOrientationSettings` — `SharedPreferences("kkabi_reader")`의 `reader_screen_orientation`에 저장(기본 `AUTO`)
  - `ScreenOrientationEffect` — 뷰어가 뜨면 액티비티 방향을 즉시 반영, 화면을 벗어나면 `UNSPECIFIED`로 복구
  - 보기 설정 시트에 「화면 방향」 구역(3열 칩) + 안내 문구, 만화 뷰어 위 HUD 둘째 줄에 방향 알약(빠른 버튼)
  - 소설 리더 설정 시트에도 같은 구역(같은 저장 키를 공유해 만화·소설이 한 방향으로 이어짐)
  - 문구: 한국어 기준(`screenOrientation`·`orientationAuto/Portrait/Landscape`·`orientationHint`·`orientationChanged`)
- **변경 파일**: `ui/viewer/ScreenOrientationSetting.kt`(신규), `ui/viewer/ReaderScreen.kt`·`ui/viewer/ViewSettingsSheet.kt`,
  `ui/ReaderViewModel.kt`, `ui/novel/NovelReaderScreen.kt`·`ui/novel/NovelSettingsSheet.kt`·`ui/novel/NovelViewModel.kt`, `ui/i18n/Strings.kt`,
  테스트 `ui/viewer/ScreenOrientationTest.kt`·`ScreenOrientationSettingsTest.kt`(신규), `AI/CURRENT_TASK.md`·`AI/TECHNICAL.md`
- **변경 이유**: 누워서 읽을 때 폰이 기울면 화면이 돌아가 읽던 자리를 잃는 불편. 뷰어 안에서만 방향을 붙잡고
  나가면 자동으로 돌려주므로 홈·브라우저 조작은 그대로다.
- **테스트 결과**: `gradle --offline testDebugUnitTest` **508건 통과(실패 0)** — 기존 492 + 신규 16, `assembleDebug` 성공(12.4MB),
  CI `Build APK` run `49309752562` 성공(고정 서명 지문 일치)
- **주의사항**: `core/`·`AndroidManifest.xml`·`.github/workflows`·`build.gradle.kts` 무수정(기존 `configChanges`를 그대로 씀).
  본문 회전(0·90·180·270)과는 별개 항목이다. 실기기 화면 확인은 병합 후 최종 APK에서(에뮬레이터 없음).

---

## 2026-12-14 (실시간 GPU 선명화 — AGSL CAS, `ui/`)
- **날짜**: 2026-12-14
- **작업 내용**:
  - `SharpeningLevel`(끔·약함·보통·강함) + AGSL CAS 계열 언샷 마스크 셰이더(`SHARPEN_SHADER`)
  - `RuntimeShaderSharpening` — 단계별 `RuntimeShader`·`RenderEffect`·`Modifier`를 한 번만 만들어 재사용,
    API 33 미만·셰이더 컴파일 실패 시 `Modifier`(원본 그대로)로 안전 폴백
  - `ChapterImage`·`HalfPageImage`에 `sharpening` 파라미터(기본 `OFF`) → 이미지 `graphicsLayer`에만 적용
  - 웹툰·1장·2장·반반 네 모드 모두 현재 단계를 그대로 받도록 연결
  - 보기 설정 시트에 「화면 선명화」 구역(2열 4개 칩) + 안내 문구, 고른 즉시 뷰어 반영
  - `SharpeningSettings` — `SharedPreferences("kkabi_reader")`의 `reader_sharpening_level`에 저장(기본 보통)
  - 문구: 한국어·영어·중국어(`imageSharpening`·`sharpeningOff/Weak/Normal/Strong`·`sharpeningHint`)
- **변경 파일**: `ui/viewer/ImageSharpening.kt`(신규)·`ui/viewer/SharpeningSettings.kt`(신규),
  `ui/viewer/ChapterImage.kt`·`WebtoonReader.kt`·`PagedReader.kt`·`ReaderScreen.kt`·`ViewSettingsSheet.kt`,
  `ui/ReaderViewModel.kt`, `ui/i18n/Strings.kt`,
  테스트 `ui/viewer/SharpeningLevelTest.kt`·`SharpeningSettingsTest.kt`·`FakeSharedPreferences.kt`(신규),
  `AI/CURRENT_TASK.md`·`AI/TECHNICAL.md`
- **변경 이유**: 흐린 스캔본·저화질 화에서 선화와 말풍선 글자를 읽기 편하게. 이미지를 다시 받거나 Bitmap을 복제하지 않고
  그릴 때만 처리하므로 저장본·캐시·다운로드 동작은 그대로다.
- **테스트 결과**: `gradle --offline testDebugUnitTest` **492건 통과(실패 0)** — 기존 477 + 신규 15
  (단계 해석·강도 범위·세 언어 문구·셰이더 계약·설정 영속·API 33 미만 폴백)
- **주의사항**: `core/`·`.github/workflows`·`build.gradle.kts` 무수정. 새 파라미터 기본값은 모두 `OFF`라
  기존 화면·다른 호출부 호환. 실기기(Android 13+) 화면 확인은 병합 후 최종 APK에서(에몰레이터 없음).
  `versionName`은 CI 실행 번호를 따르므로 이 변경 뒤 빌드는 대략 `v1.0.65`대가 된다.

---

## 2026-12-13 (코어 P0 — 다운로드 엔진 · 사이트 소스 레지스트리)
- **날짜**: 2026-12-13
- **작업 내용**:
  - `DownloadEngine` 신규 — 전역 8·호스트 4(설정 가능) 세마포어, 재시도도 같은 세마포어 통과,
    Timeout/Reset/429(`Retry-After` 우선)/일부 5xx 지수 백오프, 400·404·잘못된 URL 즉시 영구 실패,
    계층형 응답 검증(상태 → Content-Type → 매직바이트 → 128B → HTML 차단), `traceId` 추적 로그(쿠키·토큰 마스킹),
    취소 시 OkHttp 호출 중단·세마포어 반납
  - `DownloadResult` 상태 모델(Success·RetryableError·PermanentError·NeedsBrowser·Cancelled)과 `ImageValidation`
  - `ComicSiteSource` 레지스트리 — `GenericComicSiteSource`(난독 `data-*` → 지연 로딩 → srcset → src, 숨김·자리표시자 제외, 중복 제거)와
    `ManatokiComicSiteSource`(data_attribute 해시·`/img/cang`·게시판 주소 정규화)
  - `CookieBridge`(WebView·Activity 미소유, 호스트별 쿠키·UA 주입)와 `MutableCookieBridge`
  - `DownloadConfig`·`DownloadSettingsStore` — 동시성(전역 1~8, 호스트 1~4)·호스트 초당 요청(0~20) 키
  - `ChapterDownloadStore`가 엔진으로 이미지를 **병렬** 저장, 실패 이유·브라우저 필요(`issues`) 노출
  - `DownloadCenter`가 엔진·설정·쿠키 브리지를 프로세스 하나로 공유
- **변경 파일**: `core/download/*`(신규 6), `core/source/*`(신규 4), `core/ComicExtractor.kt`, `core/ChapterDownloadStore.kt`,
  `core/ChapterBatchDownloader.kt`(주석), `download/DownloadCenter.kt`, 테스트 6종(신규 5 + `LocalHttpServer`·기존 저장/묶음 테스트 조정),
  `AI/CURRENT_TASK.md`, `AI/TECHNICAL.md`
- **변경 이유**: 같은 화 저장 시간 단축(동시 4장), 실패율 감소(재시도·검증), 차단 사이트에서 사람이 통과한 세션 재사용,
  사이트 규칙을 `ui/` 수정 없이 추가 — `work/hitomi_analysis/REPORT.md` + ChatGPT 검토 P0
- **테스트 결과**: `gradle --offline testDebugUnitTest` **453건 통과(실패 0)**, `assembleDebug` 성공,
  CI `Build APK` 성공 — `ee9fbc8` run 49038178341 · `75fa5c0` run 49038484829(고정 서명 지문 일치)
- **주의사항**: `ui/`는 무수정(하위 호환). `DownloadState` 서브타입 추가 없음. 캡차 자동 우회 없음(사용자가 통과한 세션 재사용까지).
  설정 변경은 다음 요청부터 적용. 까바 연동 명세는 `AI/CURRENT_TASK.md`의 「까바(ui) 연동 명세」

## 2026-12-13 (AI 협업 문서 구축)
- **날짜**: 2026-12-13
- **작업 내용**: `AI/` 협업 문서 6종 신설 — 저장소의 실제 README·코드·워크플로를 근거로 작성
- **변경 파일**: `AI/MASTER.md`, `AI/CURRENT_TASK.md`, `AI/DESIGN.md`, `AI/UX.md`, `AI/TECHNICAL.md`, `AI/CHANGELOG.md`
- **변경 이유**: ChatGPT·Muse·까비·까바가 같은 프로젝트 맥락과 보호 규칙을 공유하기 위해
- **테스트 결과**: 문서만 추가 — 앱 코드·리소스·`.github/workflows` 무수정(빌드 영향 없음)
- **주의사항**: 코드 변경이 아니므로 versionCode·서명과 무관. 시크릿은 문서에 기재하지 않음

---

## 2026-12-11 (PR #17)
- **날짜**: 2026-12-11
- **작업 내용**: 보관함 비우기·최근 기록 비우기, 회차 묶음 저장의 남은 화·이미지 진행 표기
- **변경 파일**: `core/`(보관함·최근 기록 정리), `ui/viewer/BatchSaveModel.kt`·`ui/viewer/ReaderScreen.kt`, 관련 테스트
- **변경 이유**: 사용자가 저장·보관 목록을 직접 정리하고, 묶음 저장 진행을 화 단위로 확인하도록
- **테스트 결과**: 단위 테스트 갱신·통과(`BatchSaveModelTest`·`NovelBatchModelTest` 등), 병합 `86dd165`
- **주의사항**: 실기기 사용감 피드백 대기

## 2026-12-10 (PR #15 · #16)
- **날짜**: 2026-12-10
- **작업 내용**: RAM 누수 정리(WebView 파괴·소설 코루틴 스코프·`NovelServices.shutdown()` 재진입 안전), 브라우저를 전체 화면 큰 창으로; 브라우저 상단 도구 줄이 WebView에 가려지던 문제를 레이어·클립으로 분리
- **변경 파일**: `ui/browser/*`, `ui/novel/NovelService*`, `ui/viewer/*`
- **변경 이유**: 장시간 읽기·브라우저 사용 시 메모리 누수와 UI 가림 문제
- **테스트 결과**: 병합 `7f820ee`·`aba34f2`, `Build APK` 서명 지문 일치 통과
- **주의사항**: 빌드마다 RAM 누수 점검을 필수 항목으로 함

## 2026-12-09 (PR #9 ~ #14)
- **날짜**: 2026-12-09
- **작업 내용**: WebView 본문 추출(SPA 대응), 소설 `.txt` 내보내기·페이지 넘김 모드, 탭 존 안내 카드 정리, 반반 보기 폭 클램핑·일본만화 순서 탭 방향 유지, 마루마루 전용 소스
- **변경 파일**: `core/Novel*`·`core/MarumaruNovelSource.kt`, `ui/novel/*`, `ui/viewer/*`
- **변경 이유**: 사용자 요청 — "소설보는거 아직안됨", "소설 페이지로 넘기는 버전"
- **테스트 결과**: 코어 단위 테스트 301건대까지 확장, 병합 `badaa8dd`·`1042c07`·`5d13213`·`96a6619`·`ee1e949`
- **주의사항**: SPA·로그인·유료 화는 여전히 자동 추출 범위 밖

## 2026-12-08 ~ 12-09 (초기)
- **날짜**: 2026-12-08
- **작업 내용**: 앱 골격·CI APK 첫 빌드, 읽기 모드 4종·이어보기·반반모드·소형 이미지 필터, 오프라인 회차 저장·다음 화 프리로드·보관함/즐겨찾기·회차 묶음 저장·자동 삭제, 고정 서명 도입
- **변경 파일**: `core/*`, `ui/*`, `.github/workflows/build-apk.yml`
- **변경 이유**: 공동 프로젝트 착수(만화 뷰어 APK), 이후 사용자 요청으로 기능 확장
- **테스트 결과**: 첫 `.apk` `7c48050`, PR #2~#8 병합, `Build APK` 통과
- **주의사항**: 고정 서명 첫 전환 시 기존 앱을 한 번 지우고 설치해야 함
