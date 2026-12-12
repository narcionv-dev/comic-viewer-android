package com.kkabi.comicviewer.ui.browser

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebSettings
import com.kkabi.comicviewer.download.DownloadCenter

/**
 * 앱의 다운로드 엔진에 **브라우저(WebView) 세션**을 연결한다.
 *
 * 차단(Cloudflare·캡차·DDoS Guard) 페이지를 만나면 코어는 자동으로 우회하지 않고
 * [`DownloadIssue`][com.kkabi.comicviewer.core.DownloadIssue]로 알린다. 화면은 그 안내에서
 * 브라우저를 열어 사용자가 **직접 통과**하게 하고, 통과한 세션(쿠키·User-Agent)을
 * 다운로드 요청에 그대로 실어 보내 다시 저장한다. 이 파일이 그 연결부다.
 *
 * - [install]은 앱을 켤 때 한 번만 부른다. 넣은 [SessionCookieBridge]는 **applicationContext와
 *   문자열**만 쓰므로 Activity·WebView를 붙잡지 않는다(누수 없음).
 * - [flush]는 브라우저가 페이지를 다 그렸을 때와 창을 닫을 때 부른다. WebView의 쿠키는 메모리에
 *   먼저 남으므로, 디스크로 확정해 두어야 다른 요청(엔진)도 같은 세션을 본다.
 * - 캡차를 자동으로 풀지는 않는다. 사람이 브라우저에서 통과한 세션을 재사용하는 범위까지다.
 */
object DownloadSession {

    /**
     * 다운로드 엔진에 브라우저 세션 공급자를 끼운다. 앱 시작 때 한 번.
     *
     * 같은 값을 여러 번 넣어도 안전하다(마지막 것이 쓰인다).
     */
    fun install(context: Context) {
        val app = context.applicationContext
        DownloadCenter.get(app).cookieBridge.set(
            SessionCookieBridge(
                cookieReader = { host -> CookieManager.getInstance().getCookie("https://$host") },
                userAgentProvider = { WebSettings.getDefaultUserAgent(app) }
            )
        )
    }

    /**
     * 지금까지 받은 쿠키를 디스크로 확정한다(페이지 로드 완료·브라우저 창을 닫을 때).
     *
     * WebView가 꺼져 있거나 플랫폼이 거부해도 앱이 멈추지 않도록 오류는 삼킨다.
     */
    fun flush() {
        runCatching { CookieManager.getInstance().flush() }
    }
}
