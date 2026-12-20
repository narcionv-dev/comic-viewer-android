package com.kkabi.comicviewer.ui.i18n

/**
 * P1 다운로드 큐 UI 문구 — 한국어 기준.
 *
 * [UiStrings]에 넣지 않은 이유: 그 데이터 클래스는 JVM 메서드 인자 한도(255)에 닿아 있어
 * 항목을 하나라도 더 넣으면 `ClassFormatError`가 난다([ShareStrings]·[ApiSettingsStrings]·
 * [BackupUiStrings]·[ErrorUiStrings]와 같은 이유). 그래서 큐 UI 문구만 따로 둔다.
 * 오류 안내 문구는 기존 [ErrorUiStrings]를 그대로 쓰고, 다른 언어 키트는 추가하지 않는다.
 */
object DigUiStrings {

    // ---- 큐 전체 ----
    const val queueTitle = "저장 큐"
    const val openQueue = "저장 큐 열기"
    const val empty = "저장 큐가 비어 있어요"
    const val emptyHint = "회차를 큐에 넣으면 진행률·부분 완료·누락 장을 여기에서 확인하고 제어할 수 있어요."
    const val pause = "일시정지"
    const val resume = "재개"
    const val pausedLabel = "일시정지됨"
    const val runningLabel = "받는 중"
    const val concurrencyTitle = "동시에 받을 회차"
    const val concurrencyHint = "회차 동시성은 2~3화 중에서 고릅니다. 이미지 요청은 기존 엔진 상한 안에서 처리해요."
    const val concurrencyOption = "동시 %d화"
    const val summary = "받는 중 %d화 · 대기 %d화 · 완료 %d화"
    const val summaryWithIssues = "받는 중 %d화 · 대기 %d화 · 완료 %d화 · 확인 필요 %d화"
    const val badge = "저장 큐 %d"
    const val badgeRunning = "저장 큐 %d·받는 중"
    const val badgeShort = "큐 %d"
    const val badgeShortRunning = "큐 %d·받는 중"

    // ---- 항목 상태 이름 ----
    const val stateQueued = "대기 중"
    const val stateExtracting = "이미지 목록 찾는 중"
    const val stateDownloading = "받는 중"
    const val stateWaitingRetry = "재시도 대기"
    const val statePartial = "일부 완료"
    const val stateCompleted = "저장됨"
    const val stateFailed = "실패"
    const val stateNeedsBrowser = "브라우저 확인 필요"
    const val statePaused = "일시정지됨"
    const val statePausedStorage = "저장 공간 부족으로 일시정지"
    const val stateCancelled = "취소됨"

    // ---- 진행률 ----
    const val progressExtracting = "이미지 목록을 찾는 중"
    const val progressDefinite = "%d/%d장"
    const val progressIndefinite = "%d장 수집됨"
    const val progressFailed = "저장하지 못했어요"
    const val completedProgress = "%d장 저장됨"
    const val retrySoon = "곧 다시 시도"

    // ---- 부분 완료 · 누락 장 ----
    const val partialWithExpected = "일부 완료 %d/%d장 · 누락 %d장"
    const val partialNoExpected = "일부 완료 %d장 저장 · 누락 %d장"
    const val missingList = "누락 장: %s (%d장)"
    const val missingPageMismatch = "페이지에는 %d장으로 보이는데 %d장만 찾음"
    const val retryMissing = "누락 장 다시 받기"
    const val retryMissingHint = "정상 저장된 장은 건너뛰고 빠진 장만 다시 받아요."

    // ---- 항목 버튼 ----
    const val cancel = "취소"
    const val retry = "다시 시도"
    const val remove = "큐에서 지우기"
    const val dismiss = "닫기"

    // ---- 도메인 변경 ----
    const val domainChanged = "%s 주소가 %s → %s로 바뀌었습니다. 대기 중인 %d화는 새 주소로 다시 확인합니다."
    const val domainContinue = "새 주소로 계속"
    const val domainLater = "나중에"

    // ---- 저장 공간 ----
    const val storageShortfall = "저장 공간이 부족합니다. 약 %d MB 필요 · 남은 공간 %d MB"
    const val storagePausedHint = "공간을 비운 뒤 다시 시작해 주세요. 받은 부분 파일은 그대로 남아 있어요."
    const val storageResume = "공간 확보 후 다시 시작"

    // ---- 이벤트 · 기타 안내 ----
    const val noticeTitle = "알림"
    const val restoreWarningTitle = "큐 복원 안내"
    const val missingReported = "%s: 누락 장 %d장 (%s)"
    const val browserRequired = "%s: 브라우저에서 확인을 통과한 뒤 다시 시도해 주세요."
    const val browserRetryStarted = "브라우저 확인 뒤 저장 큐 회차를 다시 시도합니다"
    const val finishedCompleted = "%s 저장 완료"
    const val finishedPartial = "%s 일부 완료 · 누락 %d장"
    const val finishedFailed = "%s 저장 실패"
    const val finishedNeedsBrowser = "%s 브라우저 확인 필요"
    const val finishedCancelled = "%s 저장 취소"
    const val finishedState = "%s: %s"

    // ---- 뷰어 · 설정 진입 ----
    const val addCurrentChapter = "이 화를 저장 큐에 넣기"
    const val addedToQueue = "저장 큐에 넣었어요"

    // ---- 사이트 이름 ----
    const val siteCookmana = "쿡마나"
    const val siteKmana = "K만화"
    const val siteMarumaru = "마루마루"
}
