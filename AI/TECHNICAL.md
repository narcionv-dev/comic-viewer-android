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
│   ├── ComicExtractor.kt           HTML → 제목·이미지·이전/다음 화 (사이트 규칙 + 휴리스틱)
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
    │                               모드(ReaderMode)·자동 넘김·묶음 저장 모델·HUD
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
| SharedPreferences `kkabi_reader` | — | 열람 후 자동 삭제 스위치(`auto_delete_after_read`) 등 코어 스위치 |
| 앱 내부 저장 | `filesDir/...` | 오프라인 회차·회차 묶음, 소설 작품별 폴더 `filesDir/novels/{seriesKey}/{화 주소 해시}.json` |

- 화의 키는 **리다이렉트가 끝난 실제 주소**다. 그래서 같은 작품을 다른 주소로 열어도 이어보기가 이어진다.
- 소설 `seriesKey`는 `NovelStore.seriesKeyOf(url)`가 만든 폴더 이름(예: `novelpia.com_novel_1234`).

---

## 4. 추출 정책

- **만화**: `<img>`의 `data-original > data-lazy-src > data-src > data-url > src` 순, 상대/프로토콜 상대 주소 해석, 중복 제거, `SKIP_PATTERNS`(로고·아이콘·광고·1x1) 제외, 스크립트에 심는 이미지 목록과 `/js/config.js` 서버 주소, `og:image`, EUC-KR 등 charset 디코딩.
- **소설**: `NovelExtractor.SITE_RULES`(문피아·네이버 시리즈·카카오페이지·노벨피아·조아라·카카오웹툰·리디·네이버 블로그/카페) 우선, 실패 시 휴리스틱(`<p>`/`<br>` 비율·링크 글자 비율). 문단 정규화로 광고·구독·댓글 문구 제거.
- **재시도**: 연결 오류·502/503/504는 2번 재시도, 4xx는 즉시 실패(만화·소설 같은 정책).
- **한계**: 자바스크립트 SPA(문피아·조아라)·API로 본문을 그리는 뷰어(노벨피아)는 실패 안내. 로그인·쿠키·유료 화는 범위 밖이다. 사이트 개편으로 선택자가 깨질 수 있어 규칙 실패 시 휴리스틱으로 폴백한다.

---

## 5. 빌드 · CI · 서명

- `.github/workflows/build-apk.yml`(`Build APK`): `main` 푸시·PR·수동 실행(`workflow_dispatch`)에서
  ① JDK 17·Android SDK 35 준비 → ② Gradle 8.9 → ③ 서명 번들 복원 → ④ `gradle testDebugUnitTest` → ⑤ `gradle assembleDebug` → ⑥ APK 존재 확인 → ⑦ `apksigner`로 서명 지문 확인 → ⑧ 아티팩트 `comic-viewer-debug-apk` 업로드(30일 보관).
- 서명: 저장소 시크릿 `ANDROID_SIGNING_BUNDLE_BASE64`(keystore + `signing.properties`를 tar.gz → base64)로 고정 키 서명. 시크릿이 없으면 러너 임시 debug 키로 서명하며 **업데이트 설치가 되지 않는다**(경고만).
- 워크플로 env `EXPECTED_SIGNING_SHA256`과 실제 인증서 SHA-256이 다르면 빌드 실패. 키를 바꾸면 이 값도 함께 바꾼다.
- `versionCode = GITHUB_RUN_NUMBER`, `versionName = 1.0.<run>[.<attempt>]`. 로컬 빌드는 1.
- `gradle-wrapper.jar`는 저장소에 없다. 로컬은 Gradle 8.9 또는 Android Studio의 Gradle을 쓰고, CI는 `gradle/actions/setup-gradle`로 8.9를 받는다.
- 단위 테스트: `app/src/test` 아래 42개 테스트 파일(코어 추출·저장·반반모드·필터·소설·보관함, ui 모델·페이지네이터·내보내기 등).
- APK 산출물·`local.properties`·keystore는 커밋하지 않는다(`.gitignore`).

---

## 6. 협업·권한 제약

- Pickle의 GitHub 연결에는 `workflows` 권한이 없어 `.github/workflows/*.yml`은 이 경로로 푸시되지 않는다 — 워크플로 수정은 GitHub 웹 편집기로 하고, 절차는 `ci` 스크립트·문서로 정리한다.
- `core/`와 `ui/` 담당을 섞지 않는다. 모델·뷰모델 API 변경은 PR 설명에 적고, 병합 전 CI `Build APK`가 초록인지 확인한다.
- 빌드 후 RAM 누수 점검(WebView 파괴, `NovelServices.shutdown()`, 코루틴 스코프, 리스너)을 결과에 남긴다.
