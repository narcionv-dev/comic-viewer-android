package com.kkabi.comicviewer.ui.i18n

/**
 * P0-1 「전체 데이터 백업 및 복원」 구역 문구 — **한국어 기준**.
 *
 * [UiStrings]에 넣지 않은 이유: 그 데이터 클래스는 이미 JVM 메서드 인자 한도(255)에 닿아
 * 항목을 하나라도 더 넣으면 `ClassFormatError: Too many arguments in method signature`로
 * 문구를 쓰는 화면이 모두 멈춘다([ShareStrings]·[ApiSettingsStrings]와 같은 이유).
 * 그래서 이 구역의 문구만 따로 둔다.
 *
 * 다른 언어(영어·중국어) 키트는 추가하지 않는다 — 2026-12-09 사용자 지시
 * ("외국어키트는 이제 추가하지마")를 따른다.
 */
object BackupUiStrings {

    /** 구역 제목. 「API·링크 수정」의 '주소 설정 백업'과 구분되는 이름이다. */
    const val sectionTitle = "전체 데이터 백업 및 복원"

    /** 구역 한 줄 설명. */
    const val sectionHint = "즐겨찾기·읽던 위치·화면 설정·주소 설정을 ZIP 파일 하나에 담아 보관하고 되살려요."

    /** 포함 항목 안내. */
    const val includedLabel = "포함"
    const val includedItems = "즐겨찾기·보관함 · 읽던 위치·최근 기록 · 화면 설정(테마·언어·읽기 모드 등) · 사이트 주소 설정 4개"

    /** 제외 항목 안내. */
    const val excludedLabel = "제외"
    const val excludedItems = "Firecrawl API 키·옵션, 로그인 토큰·쿠키, 다운로드한 만화·소설 파일"

    /** 같은 시트의 「주소 설정 백업」(텍스트)과의 차이 안내. */
    const val addressBackupNote = "「API·링크 수정」의 주소 설정 백업과 달리, 이 백업은 전체 데이터를 ZIP 파일로 다뤄요."

    // ---- 버튼·진행 상태 ----
    const val exportButton = "전체 데이터 백업 (ZIP 저장)"
    const val restoreButton = "백업 파일에서 복원"
    const val exporting = "백업 파일을 저장하는 중…"
    const val inspecting = "백업 파일을 확인하는 중…"
    const val restoring = "복원하는 중…"

    const val cancel = "취소"
    const val close = "닫기"
    const val confirm = "확인"
    const val back = "뒤로"

    // ---- 결과·오류 ----
    const val noticeTitle = "백업·복원 안내"
    const val exportDoneTitle = "백업 완료"
    const val exportDone = "백업 파일을 저장했어요. %d개 항목을 담았어요."
    const val exportFailed = "백업하지 못했어요."
    const val restoreDoneMerge = "병합 복원을 마쳤어요. 기기에 남은 항목은 %d개예요."
    const val restoreDoneOverwrite = "덮어쓰기 복원을 마쳤어요. 기기에 남은 항목은 %d개예요."
    const val restoreFailed = "복원하지 못했어요."
    const val exportOpenFailed = "저장할 파일을 열지 못했어요."
    const val exportWriteFailed = "백업 파일을 저장하지 못했어요."
    const val restoreOpenFailed = "백업 파일을 열지 못했어요."
    const val restoreReadFailed = "백업 파일을 읽지 못했어요."

    // ---- 미리보기 대화상자 ----
    const val previewTitle = "백업 미리보기"
    const val previewSubtitle = "아직 아무 데이터도 바뀌지 않았어요. 복원 방식을 골라 주세요."
    const val previewCreatedAt = "만든 날짜"
    const val previewSchema = "백업 형식 v%d"
    const val previewUnknownDate = "알 수 없음"
    const val rowFavorites = "즐겨찾기"
    const val rowLibrary = "보관함"
    const val rowReadingPositions = "이어보기 위치"
    const val rowRecentChapters = "최근 기록"
    const val rowUiSettings = "화면 설정"
    const val rowApiUrls = "주소 설정"
    const val countUnit = "%d개"

    const val hasCurrentDataTitle = "지금 기기에도 저장된 데이터가 있어요"
    const val hasCurrentDataBody = "덮어쓰기 복원을 고르면 지금 기기의 즐겨찾기·보관함·읽던 위치·화면 설정·주소가 백업 내용으로 바뀝니다."
    const val currentSummaryPrefix = "지금 기기: "
    const val warningsTitle = "백업에 들어 있던 주의 사항"
    const val overwriteCaution = "덮어쓰기는 되돌릴 수 없어요. 필요하면 먼저 지금 상태를 백업해 두세요."

    // ---- 복원 방식 ----
    const val mergeTitle = "병합 복원 (MERGE)"
    const val mergeHint = "기존 데이터는 두고, 백업에 있는 항목을 더하거나 같은 항목만 백업 값으로 갱신해요."
    const val overwriteTitle = "덮어쓰기 복원 (OVERWRITE)"
    const val overwriteHint = "기기의 즐겨찾기·보관함·읽던 위치·화면 설정·주소를 백업 내용으로 통째로 바꿔요."
    const val overwriteConfirmTitle = "덮어쓰기 복원 확인"
    const val overwriteConfirmBody = "기기의 즐겨찾기·보관함·읽던 위치·최근 기록·화면 설정·주소가 백업 내용으로 바뀝니다. 되돌릴 수 없어요."
    const val overwriteConfirmAction = "덮어쓰기 복원 실행"

    // ---- 오류 코드별 기본 문구(엔진 메시지가 비었을 때만 씀) ----
    const val errorEmptyArchive = "백업 파일이 비어 있어요."
    const val errorInvalidZip = "ZIP 백업 파일이 아니거나 손상됐어요."
    const val errorLimitExceeded = "백업 파일이 너무 커요."
    const val errorMissingManifest = "백업 파일에 필수 정보가 없어요."
    const val errorInvalidManifest = "백업 파일 정보가 올바르지 않아요."
    const val errorUnsupportedSchema = "이 앱보다 새로운 형식의 백업 파일이에요. 앱을 업데이트해 주세요."
    const val errorInvalidSchema = "지원하지 않는 백업 형식이에요."
    const val errorMissingFile = "백업 파일 안에 필요한 항목이 빠져 있어요."
    const val errorUnexpectedFile = "백업 파일 안에 예상하지 못한 항목이 있어요."
    const val errorChecksumMismatch = "백업 파일이 손상돼 내용이 맞지 않아요."
    const val errorInvalidJson = "백업 내용을 읽을 수 없어요."
    const val errorInvalidContent = "백업 내용 형식이 올바르지 않아요."
    const val errorInvalidUrl = "백업에 들어 있는 주소 설정이 올바르지 않아요."
    const val errorLiveReadFailed = "기기 데이터를 읽지 못했어요."
    const val errorRestoreFailed = "복원하지 못했어요. 기존 데이터를 확인해 주세요."
    const val errorIo = "파일을 읽거나 쓰지 못했어요."
}
