# 만화 뷰어 (comic-viewer-android)

웹에 있는 만화 페이지 주소를 넣으면 이미지를 모아 세로로 읽는 안드로이드 앱입니다.
Pickle 앱 없이 단독으로 실행되고, `main`에 푸시할 때마다 GitHub Actions가 `.apk`를 자동으로 만듭니다.

- 패키지: `com.kkabi.comicviewer`
- 최소 지원: Android 8.0 (API 26) / 타깃: API 35
- Kotlin + Jetpack Compose (Material 3), Gradle 8.9, AGP 8.7.3, Kotlin 2.0.21

## APK 받는 방법

1. GitHub 저장소 → **Actions** 탭 → **Build APK** 워크플로우
2. 맨 위의 초록 체크 실행을 누른다
3. 아래 **Artifacts**에서 `comic-viewer-debug-apk`를 내려받아 압축을 풀면 `app-debug.apk`
4. 폰에서 "출처를 알 수 없는 앱 설치"를 허용하고 설치

손으로 빌드를 돌리려면 Actions → Build APK → **Run workflow**.

## 역할 분담

| 파트 | 담당 | 내용 |
| --- | --- | --- |
| 프로젝트 초기 세팅, `core/`, `.github/workflows/build-apk.yml` | 까비 | 앱 골격, 이미지 추출기, Referer 이미지 로더, 다음 화 프리로드, 이어보기 위치 저장, 즐겨찾기·보관함 저장소, 반반모드 분할 계산, 소형 이미지 필터, 회차 묶음 저장, 웹소설 리더 core(추출·저장·.txt 내보내기), APK 자동 빌드 |
| `ui/` | 까바 | 세로 웹툰/가로 1·2장 뷰어, 90도 회전, 상·하단 바 숨김, 즐겨찾기·최근기록·보관함 화면, 테마·아이콘 |

`core/`는 ui와 무관하게 동작하므로, ui 작업 중에도 빌드는 계속 초록이어야 합니다.
`BasicReaderScreen`은 "주소 넣으면 바로 보인다"를 확인하기 위한 최소 화면이고, ui 파트가 자유롭게 교체하면 됩니다.

## 구조

```
app/src/main/java/com/kkabi/comicviewer/
├── MainActivity.kt              앱 진입점 (setContent에서 화면 호출)
├── core/
│   ├── ComicModels.kt           ComicImage, ComicChapter (이미지/제목/이전화/다음화 모델)
│   ├── ComicExtractor.kt        페이지 HTML → 제목·이미지 목록·이전/다음 화 추출
│   ├── ComicRepository.kt       ui가 코어를 부르는 통로 (suspend, Result)
│   ├── ChapterDownloadStore.kt  회차 하나를 앱 내부에 저장(오프라인 열기)
│   ├── ChapterBatchDownloader.kt 회차 묶음 저장(현재 화부터 5·10·20·50·100화) 조율
│   ├── NextChapterPreloader.kt  다음 화 이미지를 Coil 캐시에 미리 받아 둠
│   ├── ReaderPositionStore.kt   화별 이어보기 위치 + 최근 기록 (DataStore)
│   ├── FavoritesStore.kt        즐겨찾기 + 보관함/완독 여부 (DataStore)
│   ├── HalfSplitHelper.kt       반반모드: 양면 스캔 이미지 → 좌/우 가상 페이지
│   └── ImageFilter.kt           아이콘·배너 주소와 110px 미만 소형 이미지 걸러 내기
│
│   (웹소설 리더)
│   ├── NovelModels.kt           NovelChapter·NovelChapterSummary·NovelSeries
│   ├── NovelExtractor.kt        웹소설 한 화 HTML → 제목·본문 문단·이전/다음 화·작품명
│   ├── NovelRepository.kt       ui가 소설 코어를 부르는 통로 (suspend, Result, 저장본 우선)
│   ├── NovelStore.kt            작품별 폴더 저장(filesDir/novels)·보관함 목록·.txt 본문 병합
│   ├── NovelBatchDownloader.kt  여러 화 묶음 추출·저장(5·10·20·50·100화) 조율
│   ├── NovelJson.kt             저장 파일용 최소 JSON 읽기·쓰기
│   └── TxtExporter.kt           `.txt` 파일 이름 제안 · SAF uri에 UTF-8(CRLF) 쓰기
├── download/
│   ├── DownloadCenter.kt        앱 하나에 하나인 저장 창구(저장소·묶음 저장기·상태 합치기)
│   ├── DownloadService.kt       포그라운드 서비스(dataSync) — 화면을 떠나도 저장이 이어지게
│   ├── DownloadNotifications.kt 진행률 알림·취소 버튼·알림 권한
│   ├── DownloadSnapshot.kt      알림 하나로 요약한 진행 값(순수 계산·단위 테스트)
└── ui/
    ├── ReaderUiState.kt         화면이 그릴 상태
    ├── ReaderViewModel.kt       상태·동작 (열기/이전화/다음화/위치 저장)
    └── basic/BasicReaderScreen.kt  기본 동작 화면 (ui 파트가 교체)
```

## core API (ui에서 쓰는 것)

```kotlin
// 화 열기 — 실패는 Result.failure, message는 그대로 보여 줄 수 있는 문장
val chapter: ComicChapter = repository.loadChapter(url).getOrThrow()

chapter.title      // "OO 12화"
chapter.url        // 리다이렉트 끝난 실제 주소 (이어보기 키)
chapter.images     // List<ComicImage> — url + referer
chapter.prevUrl    // 없으면 null
chapter.nextUrl    // 없으면 null

// 이미지 요청 (Referer 필수)
ImageRequest.Builder(context)
    .data(image.url)
    .setHeader("Referer", image.referer)
    .setHeader("User-Agent", ComicExtractor.UA)
    .build()

// 이어보기
val pos = positionStore.load(chapter.url)    // Position(index, total, updatedAt)
positionStore.save(chapter.url, index = 12, total = 40)
positionStore.remember(chapter.url, chapter.title, 12, 40)  // 최근 기록에 남기기
positionStore.recent()                        // 최근 기록 목록

// 즐겨찾기 · 보관함 (DataStore, 앱을 껐다 켜도 유지)
val favorites = FavoritesStore(context)
favorites.toggleFavorite(chapter.url, chapter.title)  // true = 방금 담음, false = 방금 뺌
favorites.favorites()                                 // List<Favorite>(url, title, addedAt) 최근 담은 순
favorites.saveToLibrary(chapter.url, chapter.title)   // 보관함에 담기
favorites.touchLibrary(chapter.url, chapter.title)    // 읽던 작품으로 올리기(lastReadAt 갱신)
favorites.markFinished(chapter.url)                   // 완독 → 보관함 완독 칸으로
favorites.library(finished = null)                    // 전체 / true 완독만 / false 읽는 중만
// 화면 구독: favorites.favoritesFlow, favorites.libraryFlow (값이 바뀌면 자동 갱신)

// 반반모드 — 양면 스캔 이미지만 좌/우 두 페이지로 나눈다
val sizes: List<ImageSize?> = ...   // 이미지 번호 순서대로, 모르면 null
val pages = HalfSplitHelper.pages(chapter.pageCount, sizes, order = HalfOrder.LR) // LR=한국, RL=일본
pages[pageIdx].imgIdx               // 원본 이미지 번호
pages[pageIdx].side                 // HalfSide.LEFT / RIGHT / FULL
HalfSplitHelper.pageForImage(pages, imgIdx)  // 세로 보기에서 보던 곳으로 맞출 페이지
HalfSplitHelper.pageCount(chapter.pageCount, sizes)  // 가상 페이지 수

// 소형 이미지·아이콘 필터
ImageFilter.isSkippedUrl(url)       // 로고·배너·아이콘·1x1 픽셀 (추출기와 같은 규칙)
ImageFilter.isSkippedFileName(url)  // 파일 이름만 보기(쿼리의 logo 때문에 멀쩡한 이미지가 빠지지 않게)
ImageFilter.isTooSmall(600, 80)     // 한 변이라도 110px 미만인지 (기준은 minSize로 변경)
ImageFilter.filterImages(chapter.images, sizes)  // 목록에서 한 번에 걸러 내기

// 회차 묶음 저장 — 지금 화부터 5·10·20·50·100화를 한 번에(최대 100화)
val downloads = ChapterDownloadStore(context)              // 오프라인 저장소
val batches = ChapterBatchDownloader(repository, downloads)
batches.start(chapter, 5)                                  // 지금 화 포함 5화(10·20·50·100화도 같은 방식)
batches.progress.collectAsState()                          // 진행률·취소 버튼에 쓴다
// BatchProgress(total, done, currentTitle, failedCount, running, failedTitles, phase, stoppedReason)
batches.cancel()                                           // 받던 화를 멈춘다(받은 화는 유지)
// 끝난 뒤에도 progress에 마지막 결과가 남는다 — "10화 중 8화 저장, 2화 실패(failedTitles)"
```

`ReaderViewModel`이 위 코어를 이미 연결해 두었으므로, ui는 뷰모델만 쓰면 됩니다.

## 웹소설 리더 core API (ui에서 쓰는 것)

```kotlin
// 한 화 열기 — 실패는 Result.failure, message는 그대로 보여 줄 수 있는 문장
val novels = NovelStore(context)                       // filesDir/novels 작품별 폴더
val repository = NovelRepository(NovelExtractor(), novels)
val chapter: NovelChapter = withContext(Dispatchers.IO) { repository.loadChapter(url).getOrThrow() }
// repository.loadChapter(url, forceNetwork = true)이면 저장본을 건너뛰고 새로 읽는다.

chapter.title          // 화면 제목("3화 어둠의 끝")
chapter.paragraphs     // List<String> — 광고·메뉴·댓글을 걷어 낸 문단
chapter.prevUrl        // 없으면 null
chapter.nextUrl        // 없으면 null
chapter.seriesTitle    // 페이지에서 찾은 작품명, 못 찾으면 null
chapter.bodyText()     // 문단을 \r\n\r\n로 이어 붙인 문자열

// 저장·보관함
novels.saveChapter(chapter)                    // suspend, true/false
novels.loadChapter(url)                        // suspend, 오프라인 열람(NovelChapter?)
novels.isSaved(url)                            // suspend
novels.library.collectAsState()                // StateFlow<List<NovelSeries>>
// NovelSeries(key, title, chapters, lastSavedAtMillis) — chapterCount·charCount는 계산 값
// NovelChapterSummary(url, title, paragraphCount, charCount, savedAtMillis, number)
novels.deleteChapter(seriesKey, url)           // suspend — 마지막 화면 빈 폴더도 지운다
novels.deleteSeries(seriesKey)                 // suspend

// .txt 내보내기 (저장 위치는 ui가 SAF CreateDocument로 고른다)
val name = TxtExporter.suggestFileName(series.title, series.chapterCount)  // "검은 바다 (12화).txt"
val text = withContext(Dispatchers.IO) { novels.seriesText(series.key) }   // 작품명 + --- N화 --- 병합
TxtExporter.write(context, uri, text)          // suspend, UTF-8(BOM 없음)·CRLF

// 여러 화 묶음 저장 — 지금 화부터 5·10·20·50·100화(최대 100화)
val batches = NovelBatchDownloader(repository, novels)
batches.start(chapter, 5)
batches.progress.collectAsState()   // BatchProgress(total, done, currentTitle, failedCount, running, failedTitles, phase, stoppedReason)
batches.cancel()                    // 저장하던 화를 멈춘다(저장한 화는 유지)
```

- 네트워크·파일 함수는 모두 `Dispatchers.IO`에서 돌지만, `NovelStore.seriesText`만은 화면에서 부르지 말고
  `withContext(Dispatchers.IO)`로 감싸세요(파일을 읽는 블로킹 함수입니다).
- `NovelChapter.series()`의 `key`는 저장 폴더 키(`NovelStore.seriesKeyOf(url)`)와 같습니다. 그래서
  `chapter.series().key`를 그대로 `seriesText`·`deleteSeries`에 쓸 수 있습니다.
- `NovelStore.library`는 StateFlow라 `collectAsState()`로 그대로 씁니다. 저장·삭제가 끝나면 값이 갱신됩니다.
- 저장 위치는 `filesDir/novels/{seriesKey}/{화 주소 해시}.json`이고, `seriesKey`는
  `NovelStore.seriesKeyOf(url)`가 만드는 폴더 이름(예: `novelpia.com_novel_1234`)입니다.

### 소설 본문 추출이 처리하는 것

- 사이트 규칙 우선(`NovelExtractor.SITE_RULES`): 문피아·네이버 시리즈·카카오페이지·노벨피아·조아라·카카오웹툰·리디·네이버 블로그/카페
- 규칙이 없거나 맞지 않으면 휴리스틱: `<p>`·`<br>`로 나뉜 줄이 많고 링크 글자 비율이 낮은 컨테이너를 본문으로 고른다
- 문단 정규화: 겹친 공백·탭·특수 공백 정리, 빈 줄 접기, `구독`·`댓글 12` 같은 화면 글자와 광고·저작권 문구 제거,
  본문 위에 한 번 더 나온 제목 줄 제거
- 이전/다음 화: 사이트 규칙 → `rel="prev|next"` → 링크 글자(`이전화`·`다음화`)·class 순서
- 일시적 실패(연결 오류·502/503/504)는 2번 재시도, 4xx는 곧바로 실패(만화 추출기와 같은 정책)

### 아직 안 되는 것

- **자바스크립트로 본문을 그리는 사이트**: 문피아(`www.munpia.com`·`m.munpia.com` 모두 SPA)·조아라 등은
  HTML에 본문이 없어 "이 사이트는 자동 추출을 지원하지 않아요."로 실패합니다(WebView 렌더링은 다음 단계).
- 노벨피아 뷰어처럼 본문을 API(`/proc/viewer_data/…`)로 받아 그리는 곳도 같은 이유로 실패합니다.
- 로그인·유료 결제가 필요한 화는 열 수 있는 페이지(쿠키 없이 접근 가능한 화)만 됩니다. 쿠키/로그인 연동은 범위 밖입니다.
- 사이트별 선택자는 사이트 개편에 따라 달라질 수 있습니다. 그래서 규칙이 실패하면 휴리스틱으로 폴백합니다.

## 이미지 추출이 처리하는 것

- 일반 `<img>` 태그 — `data-original` > `data-lazy-src` > `data-src` > `data-url` > `src` 순으로 선택
- 지연 로딩·상대 주소·프로토콜 상대(`//cdn…`) 주소 해석, 중복 제거
- 로고·아이콘·광고·1x1 픽셀 등(`SKIP_PATTERNS`) 제외
- 스크립트에 이미지 목록을 심는 뷰어(`const urls`, `folder`, `folder2`, `parentId`, `id`, `toonTitle`)와 `/js/config.js`의 이미지 서버 주소
- 이전화/다음화: `mDetailRouteSwitch` 링크, 또는 `rel="prev|next"`·"이전화/다음화" 문구의 링크
- 페이지 자체가 이미지 주소인 경우, `og:image`만 있는 경우
- EUC-KR 등 charset이 다른 페이지도 헤더/meta 태그를 보고 디코딩

## 코어에만 있는 계산 (ui가 그대로 쓰면 됨)

- **반반모드** `HalfSplitHelper` — 가로가 세로의 1.15배를 넘는 양면 스캔 이미지만 `HalfPage(imgIdx, side)` 두 장으로 나눈다.
  세로 웹툰과 크기를 아직 모르는 이미지는 `FULL` 한 장. `HalfOrder.LR`(한국 만화, 기본) / `HalfOrder.RL`(일본 만화).
  안드로이드 API를 쓰지 않는 순수 함수라 단위 테스트(`HalfSplitHelperTest`)로 계산을 고정해 두었다.
- **소형 이미지 필터** `ImageFilter` — 추출기와 같은 `SKIP_PATTERNS`(로고·아이콘·배너·1x1 픽셀)와
  110px(`MIN_SIZE_PX`) 미만 이미지를 거른다. 크기는 받아 봐야 알 수 있으므로 크기를 모르면(`null`) 숨기지 않는다.
- **즐겨찾기·보관함** `FavoritesStore` — 이어보기(`ReaderPositionStore`)와 별도 DataStore(`comic_favorites`)에
  즐겨찾기(주소·제목·담은 시각)와 보관함(마지막 읽은 시각·완독 여부)을 저장한다. 같은 작품은 중복으로 쌓이지 않고,
  각각 200개까지 남긴다. 화면은 `favoritesFlow` / `libraryFlow`를 구독하면 된다.

## 백그라운드 저장 (포그라운드 서비스)

회차 저장(화 하나·만화 묶음·소설 묶음)은 **화면을 떠나도 이어집니다.**

- 저장 창구는 앱 하나에 하나입니다(`download/DownloadCenter`). 화면(ViewModel)이 아니라 앱(applicationContext)에 붙어 있어,
  홈으로 가거나 앱을 백그라운드로 내리거나 화면을 꺼도 받던 화가 계속됩니다.
- 받는 동안은 `download/DownloadService`(포그라운드 서비스·`dataSync`)가 진행률 알림을 띄웁니다 —
  진행률 바, 지금 화 제목, `3/10화 · 24/98장` 표기, **취소** 버튼, 누르면 앱 열기.
- 도는 작업이 없어지면 알림을 지우고 서비스가 스스로 끝납니다. 상태는 메모리에만 있으므로 프로세스가 강제로 죽으면 이어받지 않습니다(이미 받은 화는 남습니다).
- 앱이 포그라운드로 돌아오면 화면은 같은 저장소·진행 흐름(`ChapterDownloadStore.states`·`BatchProgress`)을 그대로 구독하기 때문에
  진행률과 「저장됨」 목록이 저절로 맞습니다.
- Android 13+ 알림 권한(`POST_NOTIFICATIONS`)은 앱을 열 때 한 번 요청합니다. **거절해도 저장은 그대로 되고 알림만 안 보입니다**(크래시 없음).
- 매니페스트 선언: `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `POST_NOTIFICATIONS`,
  `<service android:name=".download.DownloadService" android:foregroundServiceType="dataSync" />`

## 뷰어 설정은 화를 넘겨도 그대로

읽기 모드·반반 방향·회전은 **화가 아니라 사용자 설정**이라서, 화면 상태를 `chapter.url`로 키잡지 않습니다.

- 뷰어에서 모드를 바꾸면 즉시 `ui_settings` DataStore에 저장합니다(`last_reader_mode`).
  다음 화·새 화·앱 재실행에서도 같은 모드로 시작합니다(`ReaderModePreference`: 세션 → 마지막 모드 → 기본 모드 순).
- 홈 설정의 "기본 읽기 모드"(`default_mode`)는 따로 남습니다. 뷰어에서 고른 모드가 그 값을 조용히 덮어쓰지 않습니다.
- 반반 방향(`split_order`)·회전(`rotation_degrees`)·화면 꺼짐 방지·탭 존 안내·작은 이미지 숨김도 바꾸는 즉시 저장됩니다.
- 소설 리더의 글자 크기·줄 간격·여백·배경·스크롤/페이지 방식은 `SharedPreferences("novel_reader")`에 저장되어 같은 방식으로 유지됩니다.

## 로컬 빌드

Android Studio(최신)에서 이 폴더를 열고 Run. 또는 JDK 17 + Android SDK 35가 있는 환경에서:

```
gradle testDebugUnitTest   # 코어 테스트(만화·소설 추출, 저장, .txt 형식, 반반모드 분할, 소형 이미지 필터)
gradle assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

이 저장소에는 `gradle-wrapper.jar`를 넣지 않았습니다. 로컬에 Gradle 8.9를 설치해 쓰거나,
Android Studio의 Gradle을 쓰면 됩니다. CI도 `gradle/actions/setup-gradle`로 8.9를 받아 빌드합니다.

## 협업 규칙

- `core/`(추출·프리로드·이어보기·반반모드·즐겨찾기)는 까비, `ui/`는 까바가 맡습니다. 서로의 폴더는 필요한 부분만 건드립니다.
- ui 작업은 `ui-<작업명>` 브랜치에 올리고 Pull Request로 합칩니다. `main`은 항상 빌드가 초록인 상태로 둡니다.
- 모델(`ComicChapter`, `ComicImage`)이나 뷰모델 API를 바꿔야 하면 PR 설명에 적어 주세요. 양쪽 화면이 같이 깨질 수 있습니다.
