package com.kkabi.comicviewer.ui.error

import com.kkabi.comicviewer.core.DownloadIssue
import com.kkabi.comicviewer.core.error.ClassifiedError
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ErrorSanitizer
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import com.kkabi.comicviewer.ui.browser.BrowserUrl
import com.kkabi.comicviewer.ui.browser.BrowserUrlResult
import com.kkabi.comicviewer.ui.i18n.ErrorCopy
import com.kkabi.comicviewer.ui.i18n.ErrorUiStrings
import java.io.IOException

/**
 * P0-2 오류 안내 UI의 순수 모델.
 *
 * [ViewerError] 하나만 보고 화면이 그릴 제목·원인 설명·추천 행동·버튼 노출·권장 대기 안내·
 * 진단 요약을 정한다. Android·Compose를 쓰지 않아 JVM 단위 테스트로 그대로 검증한다
 * (`ErrorUiModelTest`).
 *
 * @property category 원인 분류.
 * @property scope 진단 범위(사이트 접속 / 회차 이미지).
 * @property scopeLabel 화면에 보여 줄 범위 이름("사이트 접속"·"회차 이미지").
 * @property title 원인별 한국어 제목.
 * @property description 원인 설명.
 * @property recommendation 추천 행동.
 * @property showRetry 재시도 버튼을 보여 줄지(`retryable == true`).
 * @property showBrowser 「브라우저로 열기」 버튼을 보여 줄지(`suggestsBrowser || isBlocked`,
 *   또는 UI가 허용한 미지원 사이트 폴백).
 * @property showCopy 「진단 요약 복사」 버튼을 보여 줄지(항상 true).
 * @property retryWaitText 권장 대기 안내("약 N초 후 재시도 권장"). 대기 시간이 없거나 0 이하면 null.
 * @property browserUrl http(s) 검증을 통과한 열 주소. 없거나 안전하지 않으면 null.
 * @property diagnostics 클립보드에 복사할 가려진 진단 요약.
 */
data class ErrorUiModel(
    val category: ViewerErrorCategory,
    val scope: ViewerErrorScope,
    val scopeLabel: String,
    val title: String,
    val description: String,
    val recommendation: String,
    val showRetry: Boolean,
    val showBrowser: Boolean,
    val showCopy: Boolean = true,
    val retryWaitText: String? = null,
    val browserUrl: String? = null,
    val diagnostics: String = "",
    val retryLabel: String = ErrorUiStrings.retry,
    val browserLabel: String = ErrorUiStrings.openBrowser,
    val copyLabel: String = ErrorUiStrings.copyDiagnostics,
    val closeLabel: String = ErrorUiStrings.close
)

/**
 * [ViewerError]를 화면 모델로 바꾸는 순수 계산 모음.
 */
object ErrorUi {

    /** 화면에 보여 줄 원인별 문구. 9종 분류 × 2종 범위 모두 채워져 있다. */
    fun copyFor(category: ViewerErrorCategory, scope: ViewerErrorScope): ErrorCopy {
        val table = when (scope) {
            ViewerErrorScope.SITE_CONNECTION -> ErrorUiStrings.siteCopy
            ViewerErrorScope.CHAPTER_IMAGE -> ErrorUiStrings.imageCopy
        }
        return table[category] ?: error("문구가 없는 오류 분류: $scope/$category")
    }

    /** 범위 이름. */
    fun scopeLabel(scope: ViewerErrorScope): String = when (scope) {
        ViewerErrorScope.SITE_CONNECTION -> ErrorUiStrings.scopeSite
        ViewerErrorScope.CHAPTER_IMAGE -> ErrorUiStrings.scopeImage
    }

    /**
     * 오류 하나를 화면 모델로 바꾼다.
     *
     * @param error 분류된 오류.
     * @param browserUrl 「브라우저로 열기」로 열 주소(없으면 null). http(s)가 아니면 버리며 버튼은
     *   [ErrorUiModel.showBrowser]로 따로 판단한다.
     * @param allowBrowserFallback `UNSUPPORTED_SITE`(SPA 원본 HTML 등)에서도 브라우저 열기를 허용할지.
     *   기본은 false라 요구 규칙(`suggestsBrowser || isBlocked`)만 반영한다.
     */
    fun model(
        error: ViewerError,
        browserUrl: String? = null,
        allowBrowserFallback: Boolean = false
    ): ErrorUiModel {
        val copy = copyFor(error.category, error.scope)
        val wantsBrowser = error.suggestsBrowser || error.isBlocked ||
            (allowBrowserFallback && error.category == ViewerErrorCategory.UNSUPPORTED_SITE)
        return ErrorUiModel(
            category = error.category,
            scope = error.scope,
            scopeLabel = scopeLabel(error.scope),
            title = copy.title,
            description = copy.description,
            recommendation = copy.recommendation,
            showRetry = error.retryable,
            showBrowser = wantsBrowser,
            showCopy = true,
            retryWaitText = retryWaitText(error.suggestedWaitMs),
            browserUrl = safeBrowserUrl(browserUrl),
            diagnostics = diagnostics(error)
        )
    }

    /**
     * 권장 대기 시간을 사람이 읽는 문장으로 바꾼다.
     *
     * 1초 미만 양수는 "약 1초", 60초 이상은 분·초로 나눠 쓴다. 없거나 0 이하면 null.
     */
    fun retryWaitText(suggestedWaitMs: Long?): String? {
        val wait = suggestedWaitMs ?: return null
        if (wait <= 0L) return null
        val seconds = ((wait + 999L) / 1000L).coerceAtLeast(1L)
        if (seconds < 60L) return ErrorUiStrings.retryWaitSeconds.format(seconds)
        val minutes = seconds / 60L
        val rest = seconds % 60L
        return if (rest == 0L) {
            ErrorUiStrings.retryWaitMinutes.format(minutes)
        } else {
            ErrorUiStrings.retryWaitMinutesSeconds.format(minutes, rest)
        }
    }

    /**
     * 「브라우저로 열기」로 쓸 수 있는 주소인지 검증한다.
     *
     * `http://`·`https://` 절대 주소만 통과시키고 `javascript:`·`file:`·`intent:`·빈 값은 null이다.
     * 기존 [BrowserUrl] 규칙(허용 스킴·호스트 확인)을 그대로 재사용한다.
     */
    fun safeBrowserUrl(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        if (!BrowserUrl.isAllowed(text)) return null
        return when (val result = BrowserUrl.normalize(text)) {
            is BrowserUrlResult.Ok -> result.url
            else -> null
        }
    }

    /**
     * 클립보드에 복사할 진단 요약.
     *
     * [ViewerError.safeSummary]는 이미 경로·쿼리·키가 가려져 있고, 여기서 한 번 더
     * [ErrorSanitizer.maskSecrets]로 토큰·API 키를 걸러 낸다. 분류·범위·원인 코드·HTTP 상태·호스트를
     * 함께 담아 문의할 때 바로 쓸 수 있게 한다.
     */
    fun diagnostics(error: ViewerError): String {
        val lines = ArrayList<String>()
        lines += ErrorUiStrings.diagHeader
        lines += "${ErrorUiStrings.diagCategory}: ${error.category.name}"
        lines += "${ErrorUiStrings.diagScope}: ${scopeLabel(error.scope)}"
        val cause = error.causeCode?.trim().orEmpty()
        if (cause.isNotEmpty()) {
            lines += "${ErrorUiStrings.diagCause}: ${ErrorSanitizer.maskSecrets(cause)}"
        }
        error.httpStatus?.let { lines += "${ErrorUiStrings.diagHttp}: $it" }
        val host = error.host?.trim().orEmpty()
        if (host.isNotEmpty()) {
            lines += "${ErrorUiStrings.diagHost}: ${ErrorSanitizer.maskSecrets(host)}"
        }
        lines += "${ErrorUiStrings.diagSummary}: ${ErrorSanitizer.maskSecrets(error.safeSummary)}"
        return lines.joinToString("\n")
    }

    /** 실패 안내 한 문장에 권장 대기 시간을 자연스럽게 덧붙인다(없으면 원문 그대로). */
    fun withWaitHint(message: String, error: ViewerError?): String {
        val wait = retryWaitText(error?.suggestedWaitMs) ?: return message
        return if (message.isBlank()) wait else "$message $wait"
    }

    /**
     * 예외에서 [ViewerError]를 꺼낸다.
     *
     * [ClassifiedError]를 품은 예외(`ComicExtractException`·`NovelExtractException`)는 그 값을 그대로 쓰고,
     * 아니면 예외 종류(IO·시간 초과 등)로 분류한다. 그마저 UNKNOWN이고 메시지에 단서가 있으면
     * [ErrorClassifier.fromMessage]로 한 번 더 읽는다.
     */
    fun viewerErrorOf(throwable: Throwable, url: String? = null): ViewerError {
        (throwable as? ClassifiedError)?.let { return it.viewerError }
        val classified = ErrorClassifier.classifyThrowable(throwable, url = url)
        if (classified.category != ViewerErrorCategory.UNKNOWN || throwable is IOException) return classified
        return ErrorClassifier.fromMessage(throwable.message, url = url)
    }

    /** 원인 문구(문자열)만 남았을 때 분류한다(기존 상태와의 호환). */
    fun viewerErrorOfMessage(message: String?, url: String? = null): ViewerError =
        ErrorClassifier.fromMessage(message, url = url)

    /** 화 저장 실패([DownloadIssue])에서 화면에 알릴 한 문장을 만든다. */
    fun downloadFailureMessage(issue: DownloadIssue?, fallback: String): String =
        withWaitHint(issue?.message?.takeIf { it.isNotBlank() } ?: fallback, issue?.viewerError)
}
