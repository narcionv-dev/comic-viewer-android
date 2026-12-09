package com.kkabi.comicviewer.ui.browser

/**
 * 브라우저(WebView)에서 **렌더링된 HTML**을 받아 오는 작은 도구.
 *
 * [BrowserState.captureRenderedHtml]가 WebView에 넣는 스크립트와, 안드로이드
 * `WebView.evaluateJavascript`가 돌려주는 **JSON 문자열 리터럴**의 디코딩을 맡는다.
 *
 * `evaluateJavascript`의 결과는 `"<div>…</div>"`처럼 따옴표로 감싸인 JSON 문자열이라
 * `\n`·`\"`·`\u003C` 같은 이스케이프가 남아 있다. 브라우저(WebView)가 준 값을 그대로
 * 파서에 넣으면 본문 글자가 이스케이프된 채로 남으므로, 여기서 원래 글자로 되돌린다.
 *
 * `org.json`을 쓰지 않고 순수 Kotlin으로 푸는 이유: 단위 테스트(JVM)에서도 같은 코드가
 * 그대로 돌고, 안드로이드 밖에서도 검증할 수 있기 때문이다.
 */
object RenderedHtml {

    /** 지금 화면의 DOM을 HTML 문자열로 돌려주는 스크립트(결과는 JSON 문자열). */
    const val CAPTURE_SCRIPT =
        "(function(){return document.documentElement?document.documentElement.outerHTML:'';})();"

    /** 이만큼 기다려도 결과가 없으면 캡처를 포기하고 null로 알린다(부르는 쪽이 core 추출로 넘어간다). */
    const val CAPTURE_TIMEOUT_MS = 4_000L

    /**
     * `evaluateJavascript`가 준 [raw]를 실제 문자열로 되돌린다.
     *
     * - `null`(자바 null)이나 `"null"`, 빈 문자열은 null.
     * - 따옴표로 감싸인 JSON 문자열은 이스케이프를 풀어 돌려준다.
     * - 따옴표가 없으면(구형 WebView·오류 문자열) 앞뒤 공백만 지워 그대로 쓴다.
     * - 닫는 따옴표가 없으면 중간에 잘린 값이므로 null(잘린 HTML로 본문을 짐작하지 않는다).
     */
    fun decodeJsString(raw: String?): String? {
        if (raw == null) return null
        val text = raw.trim()
        if (text.isEmpty() || text == "null") return null
        if (!text.startsWith("\"")) return text
        return decodeQuoted(text)?.takeIf { it.isNotBlank() }
    }

    private fun decodeQuoted(text: String): String? {
        val out = StringBuilder(text.length)
        var i = 1
        while (i < text.length) {
            when (val c = text[i]) {
                '"' -> return out.toString()
                '\\' -> {
                    i++
                    if (i >= text.length) return null
                    when (val escape = text[i]) {
                        '"' -> out.append('"')
                        '\\' -> out.append('\\')
                        '/' -> out.append('/')
                        'b' -> out.append('\b')
                        'f' -> out.append('\u000C')
                        'n' -> out.append('\n')
                        'r' -> out.append('\r')
                        't' -> out.append('\t')
                        'u' -> {
                            if (i + 4 >= text.length) return null
                            val code = text.substring(i + 1, i + 5).toIntOrNull(16) ?: return null
                            out.append(code.toChar())
                            i += 4
                        }
                        // 알 수 없는 이스케이프는 역슬래시만 지우고 글자를 살린다.
                        else -> out.append(escape)
                    }
                }

                else -> out.append(c)
            }
            i++
        }
        return null
    }
}
