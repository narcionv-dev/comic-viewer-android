package com.kkabi.comicviewer.ui.i18n

import com.kkabi.comicviewer.core.error.ViewerErrorCategory

/** 원인 하나에 대한 화면 문구 세트(제목·원인 설명·추천 행동). */
data class ErrorCopy(
    val title: String,
    val description: String,
    val recommendation: String
)

/**
 * P0-2 오류 안내 UI 문구 — **한국어 기준**.
 *
 * [UiStrings]에 넣지 않은 이유: 그 데이터 클래스는 이미 JVM 메서드 인자 한도(255)에 닿아
 * 항목을 하나라도 더 넣으면 `ClassFormatError: Too many arguments in method signature`로
 * 문구를 쓰는 화면이 모두 멈춘다([ShareStrings]·[ApiSettingsStrings]·[BackupUiStrings]와 같은 이유).
 * 그래서 오류 안내 문구만 따로 둔다.
 *
 * 다른 언어(영어·중국어) 키트는 추가하지 않는다 — 2026-12-09 사용자 지시
 * ("외국어키트는 이제 추가하지마")를 따른다.
 */
object ErrorUiStrings {

    // ---- 버튼·공통 ----
    const val retry = "다시 시도"
    const val openBrowser = "브라우저로 열기"
    const val copyDiagnostics = "진단 요약 복사"
    const val copied = "진단 요약을 클립보드에 복사했어요"
    const val close = "닫기"

    // ---- 진단 범위 ----
    const val scopeSite = "사이트 접속"
    const val scopeImage = "회차 이미지"

    // ---- 권장 대기 시간 ----
    const val retryWaitSeconds = "약 %d초 후 재시도 권장"
    const val retryWaitMinutes = "약 %d분 후 재시도 권장"
    const val retryWaitMinutesSeconds = "약 %d분 %d초 후 재시도 권장"

    // ---- 진단 요약 복사 형식 ----
    const val diagHeader = "[클릭뷰어 오류 진단 요약]"
    const val diagCategory = "분류"
    const val diagScope = "범위"
    const val diagCause = "원인 코드"
    const val diagHttp = "HTTP 상태"
    const val diagHost = "호스트"
    const val diagSummary = "요약"

    // ---- 원인별 문구: 사이트 접속(페이지) ----
    val siteCopy: Map<ViewerErrorCategory, ErrorCopy> = mapOf(
        ViewerErrorCategory.CONNECTION_FAILED to ErrorCopy(
            title = "사이트에 연결하지 못했어요",
            description = "인터넷 연결이 끊겼거나 사이트가 접속을 받지 못하고 있어요.",
            recommendation = "Wi-Fi·모바일 데이터를 확인한 뒤 다시 시도해 주세요."
        ),
        ViewerErrorCategory.TIMEOUT to ErrorCopy(
            title = "사이트 응답이 너무 늦어요",
            description = "사이트가 제때 응답하지 않아 연결을 기다리다 멈췄어요.",
            recommendation = "네트워크 상태를 확인하고 잠시 뒤 다시 시도해 주세요."
        ),
        ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED to ErrorCopy(
            title = "요청이 제한됐거나 사이트가 막았어요",
            description = "짧은 시간에 요청이 너무 많았거나 사이트가 자동 접속을 차단했어요.",
            recommendation = "권장 시간만큼 기다린 뒤 다시 시도하고, 계속 막히면 브라우저로 열어 직접 확인해 주세요."
        ),
        ViewerErrorCategory.AUTH_OR_CAPTCHA to ErrorCopy(
            title = "로그인이나 사람 확인이 필요해요",
            description = "사이트가 로그인 또는 캡차(사람인지 확인)를 요구하고 있어요.",
            recommendation = "브라우저로 열어 로그인하거나 사람 확인을 통과한 뒤 다시 시도해 주세요."
        ),
        ViewerErrorCategory.UNSUPPORTED_SITE to ErrorCopy(
            title = "지원하지 않는 사이트예요",
            description = "이 앱이 글·이미지를 자동으로 읽을 수 없는 주소이거나 사이트 구조예요.",
            recommendation = "주소가 맞는지 확인하고, 자바스크립트로만 보이는 사이트라면 브라우저로 열어 보세요."
        ),
        ViewerErrorCategory.SERVER_ERROR to ErrorCopy(
            title = "사이트 서버에 문제가 생겼어요",
            description = "사이트 서버가 일시적인 오류를 내고 있어요.",
            recommendation = "잠시 기다렸다가 다시 시도해 주세요."
        ),
        ViewerErrorCategory.PARSE_OR_EMPTY to ErrorCopy(
            title = "페이지에서 내용을 찾지 못했어요",
            description = "페이지는 열렸지만 이 앱이 읽을 수 있는 이미지나 본문을 찾지 못했어요.",
            recommendation = "사이트 구조가 바뀌었을 수 있어요. 브라우저에서 페이지가 정상으로 보이는지 확인해 주세요."
        ),
        ViewerErrorCategory.NOT_FOUND to ErrorCopy(
            title = "페이지를 찾지 못했어요",
            description = "주소가 없어졌거나 삭제·이동된 페이지예요.",
            recommendation = "주소를 다시 확인하거나 목록에서 다른 화를 열어 주세요."
        ),
        ViewerErrorCategory.UNKNOWN to ErrorCopy(
            title = "알 수 없는 문제가 생겼어요",
            description = "원인을 자동으로 분류하지 못했어요.",
            recommendation = "다시 시도하고, 계속되면 진단 요약을 복사해 문의해 주세요."
        )
    )

    // ---- 원인별 문구: 회차 이미지 ----
    val imageCopy: Map<ViewerErrorCategory, ErrorCopy> = mapOf(
        ViewerErrorCategory.CONNECTION_FAILED to ErrorCopy(
            title = "회차 이미지에 연결하지 못했어요",
            description = "인터넷 연결이 끊겼거나 이미지 서버에 접속하지 못했어요.",
            recommendation = "네트워크를 확인한 뒤 저장을 다시 시도해 주세요."
        ),
        ViewerErrorCategory.TIMEOUT to ErrorCopy(
            title = "회차 이미지 응답이 너무 늦어요",
            description = "이미지 서버가 제때 응답하지 않아 받기를 멈췄어요.",
            recommendation = "잠시 뒤 저장을 다시 시도해 주세요."
        ),
        ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED to ErrorCopy(
            title = "회차 이미지 요청이 제한됐거나 막혔어요",
            description = "이미지 서버가 요청이 너무 많다고 보거나 자동 접속을 차단했어요.",
            recommendation = "권장 시간만큼 기다린 뒤 다시 저장하고, 계속 막히면 브라우저로 열어 직접 확인해 주세요."
        ),
        ViewerErrorCategory.AUTH_OR_CAPTCHA to ErrorCopy(
            title = "회차 이미지를 열려면 사람 확인이 필요해요",
            description = "이미지 서버가 로그인 또는 캡차를 요구하고 있어요.",
            recommendation = "브라우저로 열어 확인을 통과한 뒤 저장을 다시 시도해 주세요."
        ),
        ViewerErrorCategory.UNSUPPORTED_SITE to ErrorCopy(
            title = "이 이미지 주소는 받을 수 없어요",
            description = "이미지 주소가 잘못됐거나 허용되지 않는 형식이에요.",
            recommendation = "화를 새로고침하고, 계속되면 진단 요약을 복사해 문의해 주세요."
        ),
        ViewerErrorCategory.SERVER_ERROR to ErrorCopy(
            title = "이미지 서버에 문제가 생겼어요",
            description = "이미지 서버가 일시적인 오류를 내고 있어요.",
            recommendation = "잠시 기다렸다가 저장을 다시 시도해 주세요."
        ),
        ViewerErrorCategory.PARSE_OR_EMPTY to ErrorCopy(
            title = "회차 이미지를 읽지 못했어요",
            description = "받은 내용이 이미지가 아니거나 비어 있어요.",
            recommendation = "화를 새로고침하거나 저장을 다시 시도해 주세요."
        ),
        ViewerErrorCategory.NOT_FOUND to ErrorCopy(
            title = "회차 이미지를 찾지 못했어요",
            description = "이미지가 삭제됐거나 주소가 바뀌었어요.",
            recommendation = "화를 새로고침한 뒤 다시 확인해 주세요."
        ),
        ViewerErrorCategory.UNKNOWN to ErrorCopy(
            title = "회차 이미지를 받지 못했어요",
            description = "이미지 저장 중 원인을 분류하지 못한 문제가 생겼어요.",
            recommendation = "저장을 다시 시도하고, 계속되면 진단 요약을 복사해 문의해 주세요."
        )
    )
}
