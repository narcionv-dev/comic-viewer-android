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
| 프로젝트 초기 세팅, `core/`, `.github/workflows/build-apk.yml` | 까비 | 앱 골격, 이미지 추출기, Referer 이미지 로더, 다음 화 프리로드, 이어보기 위치 저장, APK 자동 빌드 |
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
│   ├── NextChapterPreloader.kt  다음 화 이미지를 Coil 캐시에 미리 받아 둠
│   └── ReaderPositionStore.kt   화별 이어보기 위치 + 최근 기록 (DataStore)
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
```

`ReaderViewModel`이 위 코어를 이미 연결해 두었으므로, ui는 뷰모델만 쓰면 됩니다.

## 이미지 추출이 처리하는 것

- 일반 `<img>` 태그 — `data-original` > `data-lazy-src` > `data-src` > `data-url` > `src` 순으로 선택
- 지연 로딩·상대 주소·프로토콜 상대(`//cdn…`) 주소 해석, 중복 제거
- 로고·아이콘·광고·1x1 픽셀 등(`SKIP_PATTERNS`) 제외
- 스크립트에 이미지 목록을 심는 뷰어(`const urls`, `folder`, `folder2`, `parentId`, `id`, `toonTitle`)와 `/js/config.js`의 이미지 서버 주소
- 이전화/다음화: `mDetailRouteSwitch` 링크, 또는 `rel="prev|next"`·"이전화/다음화" 문구의 링크
- 페이지 자체가 이미지 주소인 경우, `og:image`만 있는 경우
- EUC-KR 등 charset이 다른 페이지도 헤더/meta 태그를 보고 디코딩

## 로컬 빌드

Android Studio(최신)에서 이 폴더를 열고 Run. 또는 JDK 17 + Android SDK 35가 있는 환경에서:

```
gradle testDebugUnitTest   # 코어 추출 로직 테스트
gradle assembleDebug       # app/build/outputs/apk/debug/app-debug.apk
```

이 저장소에는 `gradle-wrapper.jar`를 넣지 않았습니다. 로컬에 Gradle 8.9를 설치해 쓰거나,
Android Studio의 Gradle을 쓰면 됩니다. CI도 `gradle/actions/setup-gradle`로 8.9를 받아 빌드합니다.

## 협업 규칙

- `core/`(추출·프리로드·이어보기)는 까비, `ui/`는 까바가 맡습니다. 서로의 폴더는 필요한 부분만 건드립니다.
- ui 작업은 `ui-<작업명>` 브랜치에 올리고 Pull Request로 합칩니다. `main`은 항상 빌드가 초록인 상태로 둡니다.
- 모델(`ComicChapter`, `ComicImage`)이나 뷰모델 API를 바꿔야 하면 PR 설명에 적어 주세요. 양쪽 화면이 같이 깨질 수 있습니다.
