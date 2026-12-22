package com.kkabi.comicviewer.core.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `EphemeralWebViewDomCollector`(core 참고 구현)와 `DynamicDomCollector` 계약을 컴파일 클래스로 고정한다.
 *
 * - 정리 순서에 필요한 `stopLoading()` · `removeView` · `removeJavascriptInterface` · `destroy` 호출이 있다.
 * - WebView·Activity를 필드/정적 변수에 붙잡지 않는다(`applicationContext`만 사용).
 */
class WebViewCollectorContractTest {

    private fun compiledTexts(prefix: String): String {
        val loader = WebViewCollectorContractTest::class.java.classLoader!!
        val anchor = loader.getResource("com/kkabi/comicviewer/core/parser/$prefix.class")
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $prefix")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && f.name.startsWith(prefix)) {
                        sb.append(f.readBytes().toString(Charsets.ISO_8859_1))
                    }
                }
            }
            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith("com/kkabi/comicviewer/core/parser/") &&
                        name.endsWith(".class") && name.startsWith(prefix)
                    ) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(Charsets.ISO_8859_1)) }
                    }
                }
            }
            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }

    @Test
    fun `EphemeralWebViewDomCollector는 finally 정리에 필요한 WebView 호출을 갖는다`() {
        val text = compiledTexts("EphemeralWebViewDomCollector")
        for (call in listOf(
            "stopLoading",
            "removeView",
            "removeJavascriptInterface",
            "destroy",
            "addJavascriptInterface",
            "loadUrl",
            "evaluateJavascript",
            "getApplicationContext"
        )) {
            assertTrue("누락: $call", text.contains(call))
        }
    }

    @Test
    fun `WebView나 Activity를 필드로 붙잡지 않는다`() {
        val cls = EphemeralWebViewDomCollector::class.java
        for (field in cls.declaredFields) {
            val type = field.type.name
            val isWebView = type == "android.webkit.WebView" || type.endsWith(".WebView")
            val isActivity = type == "android.app.Activity" || type.endsWith(".Activity")
            assertFalse("WebView 필드 금지: ${field.name}", isWebView)
            assertFalse("Activity 필드 금지: ${field.name}", isActivity)
        }
        val text = compiledTexts("EphemeralWebViewDomCollector")
        assertFalse("Activity 참조 금지", text.contains("Landroid/app/Activity;"))
    }

    @Test
    fun `기본 레지스트리는 기존 파서와 설정형 공통 파서를 순서대로 노출한다`() {
        val registry = SiteParserRegistry.default()
        assertEquals(
            listOf("cookmana", "kmana", "marumaru", GenericConfiguredSiteParser.ID),
            registry.parsers.map { it.id }
        )
        assertEquals(
            listOf("쿡마나", "kmana", "마루마루", GenericConfiguredSiteParser.DISPLAY_NAME),
            registry.parsers.map { it.displayName }
        )
        assertEquals(
            listOf("comic_cook_page_origin", "comic_k_page_origin", "novel_site_origin", GenericConfiguredSiteParser.TARGET_KEY),
            registry.parsers.map { it.siteTargetKey }
        )
        // 마루마루 소설 주소는 기존 소설 소스가 맡는다(파서가 가로채지 않는다).
        assertEquals(null, registry.parserFor("https://marumaru118.com/novel/48744/2383168"))
    }

    @Test
    fun `DynamicCollectRequest와 결과 모델의 기본값이 계약과 같다`() {
        val request = DynamicCollectRequest(pageUrl = "https://example.com/webtoon/1/2")
        assertEquals(null, request.imagePathPrefix)
        assertEquals(null, request.expectedCount)
        assertEquals(40, request.maxScrolls)
        assertEquals(1_500L, request.initialWaitMs)
        assertEquals(400L, request.scrollPauseMs)
        assertEquals(2, request.settleRounds)
        val collected = DynamicCollectResult.Collected(emptyList(), 0, 0, null)
        assertTrue(collected.imageUrls.isEmpty())
        assertEquals(ExtractionStage.entries.toSet(), setOf(ExtractionStage.STATIC_HTML, ExtractionStage.API_JSON, ExtractionStage.DYNAMIC_WEBVIEW))
        assertEquals(CountSource.entries.toSet(), setOf(CountSource.API_COUNT, CountSource.PAGE_DISPLAYED, CountSource.UNKNOWN))
    }
}
