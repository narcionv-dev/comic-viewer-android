# 만화 뷰어 기술 구조 (TECHNICAL)

저장소의 실제 코드·워크플로에서 확인된 사양만 기록합니다.

---

## 1. 언어 · 프레임워크

- **Kotlin 2.0.21**, Jetpack Compose(Material 3, Compose BOM 2024.10.01), AGP 8.7.3, Gradle 8.9, JDK 17
- 패키지 `com.kkabi.comicviewer` · `minSdk 26` · `targetSdk 35` · `compileSdk 35`
- 주요 라이브러리: `androidx.activity:activity-compose:1.9.3`, `lifecycle-viewmodel-compose:2.8.7`, `io.coil-kt:coil-compose:2.7.0`, `androidx.datastore:datastore-preferences:1.1.1`
- 서버·DB 없음. 추출은 앱이 직접 HTTP로 페이지를 읽어 파싱한다(`android:usesCleartextTraffic="true"`로 http 사이트도 연다).

---

## 2. 구조

```text
app/src/main/java/com/kkabi/comicviewer/
├── MainActivity.kt                 앱 진입점
├── core/                           화면과 무관한 엔진 (22개 파일)
│   ├── ComicModels.kt              ComicImage, ComicChapter
│   ├── ComicExtractor.kt           HTML → 제목·이미지·이전/다음 화 (소스 레지스트리 + 휴리스틱)
│   ├── download/                   DownloadEngine·DownloadResult·ImageValidation·DownloadConfig·CookieBridge·DownloadLog
│   ├── source/                     ComicSiteSource·Generic/Manatoki 소스·ComicSiteSourceRegistry·ComicUrls
│   ├── ComicRepository.kt          ui가 코어를 부르는 통로 (suspend, Result)
│   ├── ChapterDownloadStore.kt     회차 하나 오프라인 저장
│   ├── ChapterBatchDownloader.kt   묶음 저장(5·10·20·50·100화, 최대 100)
│   ├── NextChapterPreloader.kt     다음 화 이미지 Coil 캐시 프리로드
│   ├── ReaderPositionStore.kt      이어보기 + 최근 기록 (DataStore)
│   ├── FavoritesStore.kt           즐겨찾기 + 보관함/완독 (DataStore)
│   ├── ReadPurgeController.kt      열람 후 자동 삭제
│   ├── HalfSplitHelper.kt          반반모드 좌/우 분할 (순수 함수)
│   ├── ImageFilter.kt              아이콘·배너·110px 미만 필터
│   ├── SeriesFolders.kt / SeriesInfo.kt  작품별 폴더·작품 정보
│   └── 소설: NovelModels·NovelExtractor·NovelRepository·NovelStore·
│            NovelBatchDownloader·NovelJson·TxtExporter·MarumaruNovelSource
└── ui/                             화면 (까바 담당)
    ├── App.kt                      홈 ↔ 뷰어 ↔ 소설 리더 전환, 스낵바
    ├── ReaderUiState.kt / ReaderViewModel.kt
    ├── home/                       HomeScreen(만화/소설·5개 목록 탭)·설정 시트·탭 이동 규칙
    ├── viewer/                     ReaderScreen·PagedReader·WebtoonReader·ZoomBox·반반 기하·
    │                               모드(ReaderMode)·자동 넘김·묶음 저장 모델·HUD·화면 선명화(ImageSharpening)·화면 방향(ScreenOrientationSetting)
    ├── novel/                      소설 홈·리더(스크롤/페이지)·페이지네이터·내보내기·설정
    ├── browser/                    WebView 브라우저(주소·뒤로·정리)
    ├── components/                 목록 카드·묶음 저장 카드·URL 카드·UI 키트·글리프
    ├── data/SettingsStore.kt       테마·읽기 기본값 (DataStore "ui_settings")
    ├── i18n/Strings.kt             한국어 기본 + EN/中文 리소스
    └── theme/                      Color.kt·Theme.kt (Material 3, ThemeMode)
```

---

## 3. 저장소와 상태

| 저장소 | 파일 | 내용 |
| --- | --- | --- |
| DataStore `reader_positions` | `reader_positions.preferences_pb` | 화별 이어보기 위치(인덱스·총량·시각), 최근 기록 |
| DataStore `comic_favorites` | `comic_favorites.preferences_pb` | 즐겨찾기·보관함(마지막 읽은 시각·완독 여부) JSON, 각 200개 상한 |
| DataStore `ui_settings` | `ui_settings.preferences_pb` | 테마·읽기 기본값 |
| SharedPreferences `kkabi_reader` | — | 열람 후 자동 삭제 스위치(`auto_delete_after_read`)·화면 선명화(`reader_sharpening_level`)·화면 방향(`reader_screen_orientation`) |
| 앱 내부 저장 | `filesDir/...` | 오프라인 회차·회차 묶음, 소설 작품별 폴더 `filesDir/novels/{seriesKey}/{화 주소 해시}.json` |

- 화의 키는 **리다이렉트가 끝난 실제 주소**다. 그래서 같은 작품을 다른 주소로 열어도 이어보기가 이어진다.
- 소설 `seriesKey`는 `NovelStore.seriesKeyOf(url)`가 만든 폴더 이름(예: `novelpia.com_novel_1234`).

---

## 4. 추출 정책

- **만화**: `ComicSiteSourceRegistry`가 주소에 맞는 전용 소스(현재 `ManatokiComicSiteSource`)를 먼저 쓰고, 없거나 못 찾으면 `GenericComicSiteSource`가 맡는다. 범용 파이프라인은 **난독 `data-*`(값이 이미지 주소처럼 생기면 채택) → `data-original`/`data-lazy-src`/`data-lazy`/`data-echo`/`data-src`/`data-url`/`data-original-src` → `data-srcset`/`srcset` 첫 후보 → `src`** 순이고, `display:none`/`hidden`/1~2px·자리표시자(`blank.gif`·`/img/cang`)·아이콘·로고·광고를 제외한 뒤 상대 주소를 절대화하고 캐시 쿼리를 뺀 키로 중복을 제거한다. 스크립트에 심는 이미지 목록과 `/js/config.js` 서버 주소, `og:image`, EUC-KR 등 charset 디코딩은 그대로다.
- **소설**: `NovelExtractor.SITE_RULES`(문피아·네이버 시리즈·카카오페이지·노벨피아·조아라·카카오웹툰·리디·네이버 블로그/카페) 우선, 실패 시 휴리스틱(`<p>`/`<br>` 비율·링크 글자 비율). 문단 정규화로 광고·구독·댓글 문구 제거.
- **재시도( 페이지 HTML )**: 연결 오류·502/503/504는 2번 재시도, 4xx는 즉시 실패(소설 같은 정책).
- **재시도( 이미지 )**: `DownloadEngine`이 시간 초과·연결 끊김·429(`Retry-After` 우선)·일부 5xx를 300ms→800ms→2s→4s→8s(+지터, 최대 6회)로 다시 시도하고, 400·401·403·404·410·잘못된 주소는 즉시 영구 실패한다. 차단 페이지(Cloudflare·캡차)는 자동으로 풀지 않고 `DownloadResult.NeedsBrowser`로 알린다.
- **한계**: 자바스크립트 SPA(문피아·조아라)·API로 본문을 그리는 뷰어(노벨피아)는 실패 안내. 로그인·쿠키·유료 화는 범위 밖이다. 사이트 개편으로 선택자가 깨질 수 있어 규칙 실패 시 휴리스틱으로 폴백한다.

---

## 4-1. 다운로드 정책 (2026-12-13 코어 P0)

| 항목 | 값·동작 |
| --- | --- |
| 동시성 | 전역 8 · 호스트 4(설정 가능). 재시도도 같은 세마포어를 통과한다. 소스가 더 작은 값을 요구하면 그 값(`Manatoki` 4) |
| 속도 제한 | 호스트별 최소 간격(설정값, 기본 0=사이트 소스 값) |
| 검증 | HTTP 상태 → `Content-Type` 힌트 → 매직바이트(JPEG/PNG/GIF/WEBP/BMP/AVIF/HEIC/TIFF/ICO) → 최소 128B → HTML 오류 페이지 차단 |
| 저장 | 파일이면 `target`으로 스트리밍(메모리 적재 없음), 메모리면 64MiB 상한. 실패하면 부분 파일 삭제 |
| 추적 | 요청마다 `dl-…` traceId, 쿠키·토큰 값은 `***`로 마스킹 |
| 브라우저 세션 | `CookieBridge`(호스트별 쿠키·UA). 엔진은 WebView·Activity를 소유하지 않는다 |
| 설정 키 | `SharedPreferences("kkabi_download")`: `download_global_concurrency`(1~8, 기본 8) · `download_host_concurrency`(1~4, 기본 4) · `download_host_per_second`(0~20, 기본 0) |
| 화면 노출 | `ChapterDownloadStore.issues`(실패 이유·`BrowserChallenge`), `DownloadCenter.cookieBridge`·`downloadConfig`·`updateDownloadSettings` |

## 4-2. 화면 선명화 (2026-12-14, `ui/`)

만화는 선화와 대사 글자가 읽기의 전부라, 흐린 스캔본에서도 선이 서면 훨씬 편하다. 그래서 이미지를 다시 받거나 Bitmap을 복제하지 않고
**그릴 때 GPU 셰이더**로 윤곽을 세운다.

| 항목 | 내용 |
| --- | --- |
| 기술 | `android.graphics.RuntimeShader`(AGSL) + `RenderEffect.createRuntimeShaderEffect(shader, "content")` → Compose `Modifier.graphicsLayer { renderEffect = … }` |
| 지원 | **Android 13(API 33) 이상**. 그 미만은 `Modifier`(원본 그대로) 반환 — 예외 없음 |
| 알고리즘 | AMD FidelityFX **CAS 계열** 적응형 언샷 마스크. 중심 + 상하좌우 4이웃만 샘플링(다중 패스 없음) |
| 출력 | 4이웃 평균과의 차이(고주파)를 되돌려 더하고(언샷), 국소 휘도 범위로 보정량을 조절(평평한 면은 거의 안 건드림), 결과를 이웃 최소·최대 ±8%로 제한해 링잉 억제 |
| 경계 처리 | 그림 밖(투명)을 샘플한 이웃은 중심색으로 대신해 이미지 가로지에 테두리가 생기지 않게 함 |
| 단계 | `OFF`(효과 없음) · `WEAK` 0.25 · `NORMAL`(기본) 0.5 · `STRONG` 0.85 — 강도는 셰이더 유니폼 `uSharpness` |
| 재사용 | `RuntimeShaderSharpening`이 **단계별로 `RuntimeShader`·`RenderEffect`·`Modifier`를 1개씩** 만들어 보관(리컴포지션·화 넘김마다 생성 금지). 컴파일 실패 기기는 `Modifier`를 캐시해 재시도하지 않음 |
| 페이지 | `ChapterImage`·`HalfPageImage`의 이미지 `graphicsLayer`에만 적용 → 웹툰·1장·2장·반반 모두 같은 단계 |
| 설정 키 | `SharedPreferences("kkabi_reader")`의 `reader_sharpening_level`(단계 이름 문자열, 기본 `NORMAL`). 없거나 모르는 값이면 보통 |
| 화면 | 뷰어 → 보기 설정 → 「화면 선명화」 4개 칩(2열). 고른 즉시 뒤 뷰어 그림에 반영 |
| RAM | Bitmap 복제 0건, Activity Context 미보유(`applicationContext`), `OFF`면 모디파이어 추가 없음, 목록은 화면에 보이는 장만 처리 |

- 셰이더 본문은 `ui/viewer/ImageSharpening.kt`의 `SHARPEN_SHADER` 하나다. 단계가 늘거나 세기를 바꾸려면 `SharpeningLevel`의 `sharpness`만 바꾸면 된다.
- Android 13 미만 기기·셰이더 컴파일 실패는 **안전한 폴백**이라 화면에 아무 표시도 남기지 않는다(설정 시트 문구의 "Android 13 이상"만 안내).

## 4-3. 화면 방향 고정 (2026-12-14, `ui/`)

누워서 읽을 때 폰이 조금만 기울어도 화면이 돌아가 읽던 자리를 잃는다. 그래서 **뷰어 안에서만** 화면 방향을 붙잡아 둔다.

| 항목 | 내용 |
| --- | --- |
| 단계 | `AUTO`(자동, 기본) `SCREEN_ORIENTATION_UNSPECIFIED` · `PORTRAIT`(세로) `SCREEN_ORIENTATION_PORTRAIT` · `LANDSCAPE`(가로) `SCREEN_ORIENTATION_LANDSCAPE` |
| 왜 강제 값인가 | `USER_PORTRAIT`/`USER_LANDSCAPE`는 센서·시스템 회전 설정을 따르므로 "기울여도 돌아가지 않음"을 보장하지 못한다 |
| 적용 | `ScreenOrientationEffect(orientation)` → 액티비티 `requestedOrientation`에 `LaunchedEffect`로 즉시 반영, 뷰어를 벗어날 때(`DisposableEffect.onDispose`) `UNSPECIFIED`로 복구 |
| 회전 시 상태 | `MainActivity`의 `configChanges="orientation|screenSize|screenLayout|keyboardHidden"`(기존) 으로 액티비티를 다시 만들지 않아 Compose 상태·이미지·Coil 캐시가 유지된다(manifest 무수정) |
| 설정 키 | `SharedPreferences("kkabi_reader")`의 `reader_screen_orientation`(방향 이름, 기본 `AUTO`). 자동 삭제·선명화와 같은 파일, 키는 다름 |
| 화면 | 만화: 보기 설정 시트 「화면 방향」 3열 칩 + 안내 문구 · 위 HUD 둘째 줄 방향 알약(누를 때마다 자동 ↔ 지금 화면 방향 고정) / 소설: 설정 시트 「화면 방향」 (HUD 자리 없음) |
| 범위 | 만화 뷰어·소설 리더 안에서만. 홈·브라우저로 나가면 자동으로 돌아간다 |
| 본문 회전과 구분 | 기존 「화면 회전」(0·90·180·270, `Rotation`)은 본문만 돌리는 별개 기능이다. 새 구역 이름은 「화면 방향」 |

- 값은 만화·소설 뷰모델이 같은 저장소에서 읽는다(`ReaderViewModel.screenOrientation` · `NovelViewModel.screenOrientation`), 그래서 한쪽에서 고른 방향이 다른 쪽에도 이어진다.

## 5. 빌드 · CI · 서명

- `.github/workflows/build-apk.yml`(`Build APK`): `main` 푸시·PR·수동 실행(`workflow_dispatch`)에서
  ① JDK 17·Android SDK 35 준비 → ② Gradle 8.9 → ③ 서명 번들 복원 → ④ `gradle testDebugUnitTest` → ⑤ `gradle assembleDebug` → ⑥ APK 존재 확인 → ⑦ `apksigner`로 서명 지문 확인 → ⑧ 아티팩트 `comic-viewer-debug-apk` 업로드(30일 보관).
- 서명: 저장소 시크릿 `ANDROID_SIGNING_BUNDLE_BASE64`(keystore + `signing.properties`를 tar.gz → base64)로 고정 키 서명. 시크릿이 없으면 러너 임시 debug 키로 서명하며 **업데이트 설치가 되지 않는다**(경고만).
- 워크플로 env `EXPECTED_SIGNING_SHA256`과 실제 인증서 SHA-256이 다르면 빌드 실패. 키를 바꾸면 이 값도 함께 바꾼다.
- `versionCode = GITHUB_RUN_NUMBER`, `versionName = 1.0.<run>[.<attempt>]`. 로컬 빌드는 1.
- `gradle-wrapper.jar`는 저장소에 없다. 로컬은 Gradle 8.9 또는 Android Studio의 Gradle을 쓰고, CI는 `gradle/actions/setup-gradle`로 8.9를 받는다.
- 단위 테스트: `app/src/test` 아래 57개 테스트 파일 · **508건**(코어 추출·저장·다운로드 엔진·사이트 소스·반반모드·필터·소설·보관함, ui 모델·페이지네이터·내보내기·화면 선명화·화면 방향 등).
- APK 산출물·`local.properties`·keystore는 커밋하지 않는다(`.gitignore`).

---

## 6. 협업·권한 제약

- Pickle의 GitHub 연결에는 `workflows` 권한이 없어 `.github/workflows/*.yml`은 이 경로로 푸시되지 않는다 — 워크플로 수정은 GitHub 웹 편집기로 하고, 절차는 `ci` 스크립트·문서로 정리한다.
- `core/`와 `ui/` 담당을 섞지 않는다. 모델·뷰모델 API 변경은 PR 설명에 적고, 병합 전 CI `Build APK`가 초록인지 확인한다.
- 빌드 후 RAM 누수 점검(WebView 파괴, `NovelServices.shutdown()`, 코루틴 스코프, 리스너)을 결과에 남긴다.
