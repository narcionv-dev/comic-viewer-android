package com.kkabi.comicviewer.ui.viewer

import com.kkabi.comicviewer.core.DownloadIssue
import com.kkabi.comicviewer.core.error.ViewerError

/**
 * 화면에 띄울 「브라우저로 열기」 안내 한 건.
 *
 * 코어의 [`DownloadIssue`][DownloadIssue]는 화 주소별로 남는다. 화면은 이 모델로 바꿔
 * 카드에 그대로 그린다([com.kkabi.comicviewer.ui.components.NeedsBrowserCard]).
 *
 * - [message]는 코어가 준 한국어 문장을 그대로 쓴다(이유별로 이미 다듬어져 있다).
 * - [openUrl]은 브라우저로 열 주소다. 차단당한 **이미지 주소**를 먼저 쓰고, 없으면 화 주소.
 *   이미지 주소를 열면 그 사이트의 차단 화면이 그대로 뜨고, 통과하면 쿠키가 브라우저에 남는다.
 * - [canRetryHere]는 지금 열어 둔 화를 바로 다시 저장할 수 있는지다(다른 화의 문제면 false).
 */
data class NeedsBrowserHint(
    /** 문제가 난 화 주소. */
    val chapterUrl: String,
    /** 사용자에게 그대로 보여 줄 문장(코어가 만든 것). */
    val message: String,
    /** 막은 사이트 호스트. */
    val host: String,
    /** `"cloudflare"` · `"captcha"` · `"ddos_guard"` 같은 짧은 이유. */
    val reason: String,
    /** 브라우저로 열 주소. */
    val openUrl: String,
    /** 지금 보고 있는 화를 바로 다시 저장할 수 있는지. */
    val canRetryHere: Boolean,
    /** 안내를 닫아도 다시 보여 줄지 판단하는 키(같은 문제면 같은 값). */
    val token: String,
    /** 코어가 분류한 P0-2 오류(진단 요약 복사·원인 안내용, 없으면 null). */
    val viewerError: ViewerError? = null
) {
    /** 이 안내가 지금 화의 것인지. */
    fun isFor(chapterUrl: String?): Boolean =
        chapterUrl != null && chapterUrl.trim() == this.chapterUrl.trim()
}

/**
 * 지금 보여 줄 브라우저 안내를 고른다.
 *
 * 1. **지금 열어 둔 화**의 안내가 있으면 그것을 쓴다(사용자가 방금 저장을 누른 화).
 * 2. 없으면 브라우저가 필요한 다른 화의 안내를 하나 고른다(주소 순 — 흐름의 순서와 무관하게 늘 같다).
 * 3. 브라우저가 필요 없는 실패뿐이면 null(그 실패는 저장 칩·묶음 카드가 이미 보여 준다).
 */
fun needsBrowserHint(
    issues: Map<String, DownloadIssue>,
    currentChapterUrl: String?
): NeedsBrowserHint? {
    val current = currentChapterUrl?.trim()?.takeIf { it.isNotEmpty() }
    val currentIssue = current?.let { url -> issues[url]?.takeIf { it.needsBrowser } }
    val picked = currentIssue
        ?: issues.values
            .filter { it.needsBrowser }
            .sortedBy { it.url }
            .firstOrNull()
        ?: return null

    val browser = picked.browser ?: return null
    val openUrl = sequenceOf(browser.imageUrl, browser.chapterUrl, picked.url)
        .map { it.trim() }
        .firstOrNull { it.isNotEmpty() }
        ?: return null
    val host = browser.host.trim().ifEmpty { hostOfUrl(picked.url) }

    return NeedsBrowserHint(
        chapterUrl = picked.url.trim().ifEmpty { browser.chapterUrl.trim() },
        message = picked.message,
        host = host,
        reason = browser.reason,
        openUrl = openUrl,
        canRetryHere = current != null && picked.url.trim() == current,
        token = listOf(picked.url, openUrl, browser.retryToken).joinToString("|"),
        viewerError = picked.viewerError
    )
}

/**
 * 주소에서 호스트만 꺼낸다. `android.net.Uri`를 쓰지 않아 단위 테스트에서도 그대로 돈다.
 *
 * `https://img.example.com/a/b.jpg?x=1` → `img.example.com`
 */
internal fun hostOfUrl(url: String): String {
    val withoutScheme = url.trim().substringAfter("://", url.trim())
    val authority = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    return authority.substringAfterLast('@').substringBefore(':').trim()
}
