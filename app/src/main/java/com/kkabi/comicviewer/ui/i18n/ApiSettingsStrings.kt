package com.kkabi.comicviewer.ui.i18n

/**
 * 홈 설정 시트의 「API·링크 수정」(localapi ApiSettings) 구역 문구 — **한국어 기준**.
 *
 * [UiStrings]에 넣지 않은 이유: 그 데이터 클래스는 이미 JVM 메서드 인자 한도(255)에 닿아
 * 항목을 하나라도 더 넣으면 `ClassFormatError: Too many arguments in method signature`로
 * 문구를 쓰는 화면이 모두 멈춘다([ShareStrings]와 같은 이유). 그래서 이 구역의 문구만 따로 둔다.
 *
 * 다른 언어(영어·중국어) 키트는 추가하지 않는다 — 2026-12-09 사용자 지시
 * ("외국어키트는 이제 추가하지마")를 따른다.
 */
object ApiSettingsStrings {

    /** 구역 제목. */
    const val sectionTitle = "API·링크 수정"

    /** 주소 항목 오른쪽의 변경 배지. */
    const val change = "변경"

    /** 공통 버튼. */
    const val cancel = "취소"
    const val save = "저장"
    const val open = "열기"
    const val close = "닫기"

    // ---- 주소 4개 변경 대화상자 ----
    /** 이전 주소를 불러오는 버튼. */
    const val loadPrevious = "이전 주소 불러오기"

    /** 항목을 기본 주소로 되돌리는 버튼. */
    const val resetDefault = "기본값 복원"

    /** 대화상자 아래 안전 안내. */
    const val editSafety = "이전 주소 불러오기 후 저장하면 적용됩니다. 즐겨찾기나 다운로드 백업 기능은 아닙니다."

    /** HTTPS 도메인 형식 오류. */
    const val invalidOrigin = "경로나 포트 없이 HTTPS 도메인을 입력하세요."

    /** 쿡마나·K만화 주소가 서로 겹칠 때의 오류. */
    const val comicConflict = "두 사이트는 회차 링크 형식이 다릅니다. 각각의 항목에서 설정하세요."

    /** 저장 실패 오류. */
    const val saveFailed = "저장하지 못했습니다. 다시 시도하세요."

    /** 주소 저장 뒤 토스트. */
    const val appliedToast = "다음 요청부터 적용됩니다."

    // ---- 소설 회차 웹으로 열기 ----
    const val novelWebButton = "소설 회차 웹으로 열기"
    const val novelWebTitle = "소설 회차 웹으로 열기"
    const val novelWebMessage = "회차 링크 전체를 붙여넣으세요. 기존 회차 API 주소는 바뀌지 않습니다."
    const val novelWebHint = "https://…/novel/작품번호/회차번호"
    const val novelWebError = "HTTPS 소설 회차 링크를 입력하세요."
    const val novelWebFailedToast = "이 기기에서 웹 화면을 열지 못했습니다."

    // ---- 쿡마나 회차 웹으로 열기 ----
    const val cookWebButton = "쿡마나 회차 웹으로 열기"
    const val cookWebTitle = "쿡마나 회차 웹으로 열기"
    const val cookWebMessage = "회차 링크 전체를 붙여넣으세요. 주소를 변경했다면 저장한 쿡마나 주소로 열립니다."
    const val cookWebError = "쿡마나 또는 설정한 쿡마나 도메인의 HTTPS 회차 링크를 입력하세요."

    // ---- 주소 설정 백업 보기/복원 ----
    const val backupViewButton = "주소 설정 백업 보기"
    const val backupDialogTitle = "주소 설정 백업"
    const val backupDialogBody = "아래 주소 설정을 길게 눌러 복사해 안전한 곳에 보관하세요. 즐겨찾기·기록·다운로드는 포함되지 않습니다."
    const val backupCopy = "전체 복사"
    const val backupCopied = "백업 내용을 복사했습니다."

    const val restoreButton = "주소 설정 백업에서 복원"
    const val restoreConfirm = "복원"
    const val restoreTitle = "주소 설정 복원"
    const val restoreNote = "주소 4개만 바뀝니다. 즐겨찾기·기록·다운로드는 복원되지 않습니다. 신뢰하는 백업만 붙여 넣으세요."
    const val restoreHint = "클릭뷰어 주소 설정 v1부터 전체 붙여넣기"
    const val restoreError = "주소 백업 형식과 HTTPS 주소를 확인하세요. 기존 설정은 유지됩니다."
    const val restoreDone = "주소 설정을 복원했습니다. 다음 요청부터 적용됩니다."

    // ---- Firecrawl ----
    const val firecrawlTitle = "Firecrawl로 열기 사용"
    const val firecrawlHint = "켜면 쿡마나 회차를 Firecrawl 서비스로 불러옵니다. 이용량이 발생할 수 있습니다."
    const val firecrawlKeyButton = "Firecrawl API 키 설정"
    const val firecrawlKeyTitle = "Firecrawl API 키"
    const val firecrawlKeyMessage = "키는 기기에 암호화해 보관합니다. 기존 키는 표시하지 않습니다. 쿡마나 회차 주소가 Firecrawl에 전달되며 이용량이 발생할 수 있습니다."
    const val firecrawlKeyHint = "새 API 키 입력"
    const val firecrawlKeyHas = "키가 저장되어 있습니다."
    const val firecrawlKeyNone = "저장된 키가 없습니다."
    const val firecrawlKeyInvalid = "키 형식을 확인하세요."
    const val firecrawlKeySaveFailed = "키를 저장하지 못했습니다."
    const val firecrawlKeySaved = "키를 저장했습니다."
    const val firecrawlKeyDelete = "키 삭제"
    const val firecrawlKeyDeleteFailed = "키 삭제에 실패했습니다."

    // ---- P0-3 Firecrawl 외부 전송 사전 고지·동의 ----
    /** 설정에서 고지 문구를 다시 여는 행/버튼. */
    const val firecrawlNoticeButton = "Firecrawl 외부 전송 안내"
    const val firecrawlNoticeTitle = "Firecrawl 외부 전송 안내"
    /** 필수 고지: 외부 서버·URL·경로·쿼리 파라미터 전송과 KeyStore AES-GCM 키 암호화 저장. */
    const val firecrawlNoticeMessage = "Firecrawl 사용 시 현재 열려는 페이지의 URL·경로·쿼리 파라미터가 외부 서버(api.firecrawl.dev)로 전송됩니다.\n\nAPI 키는 기기 내 암호화 저장(KeyStore AES-GCM)되지만 요청 URL은 외부로 나갑니다. Firecrawl 이용량이 발생할 수 있습니다."
    const val firecrawlNoticeConfirm = "동의하고 사용"
    const val firecrawlNoticeCancel = "취소(사용 안 함)"
    const val firecrawlNoticeRevoke = "동의 철회"
    const val firecrawlConsentOn = "동의함"
    const val firecrawlConsentOff = "동의 안 함"
    const val firecrawlConsentStatusPrefix = "동의 상태: "
}
