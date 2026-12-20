package com.kkabi.comicviewer.localapi

import com.kkabi.comicviewer.ui.i18n.ApiSettingsStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

/**
 * P0-3 Firecrawl 외부 URL 전송 사전 고지·동의 검증.
 *
 * - 고지 문구 필수 요소(외부 서버·URL·경로·쿼리 파라미터 전송, KeyStore AES-GCM 키 암호화 저장)
 * - 동의/거절 상태 전이(스위치 ON, 실제 요청 직전, 동의 철회, 키 삭제 재동의)
 * - `FirecrawlUi` 닫힘 가드(WeakReference·AtomicBoolean·생명주기 검사·콜백 제거)
 * - `ApiSettingsSection` Compose UI·`CookViewer` 호출부 연결
 *
 * Android 런타임(Context·SharedPreferences·Dialog·WebView)이 필요한 실제 다이얼로그 표시는
 * JVM에서 실행하지 않고, 컴파일된 클래스에서 계약을 확인한다.
 */
class FirecrawlConsentTest {

    // ---------------------------------------------------------------- 고지 문구 필수 요소

    @Test
    fun `사전 고지 문구는 외부 서버와 URL 경로 쿼리 파라미터 전송과 키 암호화 저장을 밝힌다`() {
        val message = FirecrawlConsent.NOTICE_MESSAGE
        assertTrue(message.contains("Firecrawl 사용 시 현재 열려는 페이지의 URL·경로·쿼리 파라미터가 외부 서버(api.firecrawl.dev)로 전송됩니다"))
        assertTrue(message.contains("api.firecrawl.dev"))
        assertTrue(message.contains("KeyStore AES-GCM"))
        assertTrue(message.contains("암호화"))
        assertTrue(message.contains("요청 URL은 외부로 나갑니다"))
        // 고지 속 외부 서버가 실제 요청 대상과 같은지 확인한다.
        assertEquals("api.firecrawl.dev", URI(FirecrawlCore.ENDPOINT).host)
        assertTrue(FirecrawlCore.ENDPOINT.startsWith("https://api.firecrawl.dev/"))
        assertTrue(message.contains(URI(FirecrawlCore.ENDPOINT).host))
    }

    @Test
    fun `Java 고지 문구와 ApiSettingsStrings 문구와 버튼이 서로 같다`() {
        assertEquals(FirecrawlConsent.NOTICE_TITLE, ApiSettingsStrings.firecrawlNoticeTitle)
        assertEquals(FirecrawlConsent.NOTICE_MESSAGE, ApiSettingsStrings.firecrawlNoticeMessage)
        assertEquals(FirecrawlConsent.CONFIRM, ApiSettingsStrings.firecrawlNoticeConfirm)
        assertEquals(FirecrawlConsent.CANCEL, ApiSettingsStrings.firecrawlNoticeCancel)
        assertEquals(FirecrawlConsent.REVIEW_BUTTON, ApiSettingsStrings.firecrawlNoticeButton)
        assertEquals(FirecrawlConsent.REVOKE, ApiSettingsStrings.firecrawlNoticeRevoke)
        assertEquals(FirecrawlConsent.CONSENT_ON, ApiSettingsStrings.firecrawlConsentOn)
        assertEquals(FirecrawlConsent.CONSENT_OFF, ApiSettingsStrings.firecrawlConsentOff)
        assertEquals(FirecrawlConsent.CONSENT_STATUS_PREFIX, ApiSettingsStrings.firecrawlConsentStatusPrefix)

        assertEquals("동의하고 사용", ApiSettingsStrings.firecrawlNoticeConfirm)
        assertEquals("취소(사용 안 함)", ApiSettingsStrings.firecrawlNoticeCancel)
        assertEquals("Firecrawl 외부 전송 안내", ApiSettingsStrings.firecrawlNoticeTitle)

        assertEquals(FirecrawlConsent.NOTICE_TITLE, ApiSettings.firecrawlNoticeTitle())
        assertEquals(FirecrawlConsent.NOTICE_MESSAGE, ApiSettings.firecrawlNoticeMessage())
        assertEquals(FirecrawlConsent.CONFIRM, ApiSettings.firecrawlNoticeConfirm())
        assertEquals(FirecrawlConsent.CANCEL, ApiSettings.firecrawlNoticeCancel())
        assertEquals(FirecrawlConsent.REVIEW_BUTTON, ApiSettings.firecrawlNoticeReviewButton())
        assertEquals(FirecrawlConsent.REVOKE, ApiSettings.firecrawlNoticeRevoke())
        assertEquals(FirecrawlConsent.CLOSE, ApiSettings.firecrawlNoticeClose())
        assertEquals(FirecrawlConsent.CONSENT_ON, ApiSettings.firecrawlConsentOnLabel())
        assertEquals(FirecrawlConsent.CONSENT_OFF, ApiSettings.firecrawlConsentOffLabel())
        assertEquals(FirecrawlConsent.CONSENT_STATUS_PREFIX, ApiSettings.firecrawlConsentStatusPrefix())
    }

    // ---------------------------------------------------------------- 동의/거절 상태 전이

    @Test
    fun `동의가 없으면 스위치 ON은 고지를 먼저 묻고 켜지지 않는다`() {
        val plan = FirecrawlConsent.onToggle(false, false, true)
        assertFalse(plan.enabled)
        assertFalse(plan.consent)
        assertTrue(plan.askNotice)
        // 예전 버전에서 저장된 ON이 남아 있어도 동의가 없으면 유효 상태는 OFF다(동의 전 요청 0건).
        assertFalse(FirecrawlConsent.effectivelyEnabled(true, false))
        assertFalse(FirecrawlConsent.beforeRequest(false).allowed)
    }

    @Test
    fun `스위치 고지에서 동의하면 ON과 동의가 기록되고 취소하면 OFF를 유지한다`() {
        val agree = FirecrawlConsent.afterToggleNotice(true, false)
        assertTrue(agree.enabled)
        assertTrue(agree.consent)
        assertFalse(agree.askNotice)
        assertTrue(FirecrawlConsent.effectivelyEnabled(true, agree.consent))

        val cancel = FirecrawlConsent.afterToggleNotice(false, false)
        assertFalse(cancel.enabled)
        assertFalse(cancel.consent)
        assertFalse(cancel.askNotice)
    }

    @Test
    fun `동의가 있으면 스위치 ON은 바로 켜지고 OFF는 동의를 유지해 다시 묻지 않는다`() {
        val on = FirecrawlConsent.onToggle(false, true, true)
        assertTrue(on.enabled)
        assertTrue(on.consent)
        assertFalse(on.askNotice)

        val off = FirecrawlConsent.onToggle(true, true, false)
        assertFalse(off.enabled)
        assertTrue(off.consent)
        assertFalse(off.askNotice)

        val onAgain = FirecrawlConsent.onToggle(false, off.consent, true)
        assertTrue("OFF 뒤 다시 ON은 동의를 유지하므로 고지를 반복하지 않는다", onAgain.enabled)
        assertFalse(onAgain.askNotice)
    }

    @Test
    fun `실제 요청은 동의 전에는 고지를 먼저 묻고 거절하면 요청이 허용되지 않는다`() {
        val before = FirecrawlConsent.beforeRequest(false)
        assertTrue(before.askNotice)
        assertFalse(before.allowed)

        val deny = FirecrawlConsent.afterRequestNotice(false)
        assertFalse("거절하면 Firecrawl 요청 0건", deny.allowed)
        assertFalse(deny.consent)
        assertFalse(deny.askNotice)

        val allow = FirecrawlConsent.afterRequestNotice(true)
        assertTrue(allow.allowed)
        assertTrue(allow.consent)

        val permitted = FirecrawlConsent.beforeRequest(true)
        assertTrue(permitted.allowed)
        assertFalse(permitted.askNotice)
    }

    @Test
    fun `동의 철회와 키 삭제는 동의를 초기화하고 스위치를 끄며 다시 묻게 한다`() {
        for (reset in listOf(FirecrawlConsent.revoke(), FirecrawlConsent.afterKeyDeleted())) {
            assertFalse(reset.enabled)
            assertFalse(reset.consent)
            assertFalse(reset.allowed)
            assertTrue(FirecrawlConsent.needsNotice(reset.consent))
            assertTrue("초기화 뒤 다시 ON하면 고지를 묻는다", FirecrawlConsent.onToggle(false, reset.consent, true).askNotice)
        }
    }

    // ---------------------------------------------------------------- 컴파일 클래스 계약

    private fun classText(path: String): String {
        val raw = FirecrawlConsentTest::class.java.getResourceAsStream(path)?.use { it.readBytes() }
            ?: throw AssertionError("클래스를 찾지 못했어요: $path")
        return raw.toString(Charsets.UTF_8)
    }

    private fun compiledTexts(pkgPath: String, vararg prefixes: String, charset: java.nio.charset.Charset = Charsets.ISO_8859_1): String {
        val loader = FirecrawlConsentTest::class.java.classLoader!!
        val anchor = loader.getResource("$pkgPath/${prefixes.first()}.class")
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.first()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && prefixes.any { f.name.startsWith(it) }) {
                        sb.append(f.readBytes().toString(charset))
                    }
                }
            }
            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith(pkgPath) && name.endsWith(".class") && prefixes.any { name.startsWith(it) }) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(charset)) }
                    }
                }
            }
            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }

    @Test
    fun `FirecrawlUi는 동의 검사와 닫힘 가드를 갖춘다`() {
        val ui = classText("/com/kkabi/comicviewer/localapi/FirecrawlUi.class")
        for (token in listOf(
            // 동의·고지 흐름
            "FirecrawlConsent", "consented", "grantConsent", "revokeConsent",
            "needsNotice", "beforeRequest", "afterRequestNotice", "afterToggleNotice", "afterKeyDeleted",
            "effectivelyEnabled", "showConsentDialog", "showNoticeReview",
            // 닫힘·생명주기 가드
            "WeakReference", "AtomicBoolean", "isFinishing", "isDestroyed", "isShowing",
            "isAttachedToWindow", "setOnDismissListener", "setOnCancelListener",
            "removeCallbacks", "stopLoading", "setDaemon"
        )) {
            assertTrue("FirecrawlUi 누락: $token", ui.contains(token))
        }
        // 닫힌 화면 정리: WebView를 부모에서 떼고 destroy()한다.
        assertTrue(ui.contains("removeView"))
        assertTrue(ui.contains("destroy"))
    }

    @Test
    fun `CookViewer 호출부와 ApiSettings 공개 헬퍼가 연결돼 있다`() {
        val cook = classText("/com/kkabi/comicviewer/localapi/CookViewer.class")
        assertTrue(cook.contains("FirecrawlUi"))
        assertTrue(cook.contains("enabled"))
        assertTrue(cook.contains("launch"))

        val api = ApiSettings::class.java
        val ctx = android.content.Context::class.java
        // 기존 시그니처 유지
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("firecrawlEnabled", ctx).returnType)
        assertEquals(Void.TYPE, api.getMethod("setFirecrawlEnabled", ctx, Boolean::class.javaPrimitiveType).returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("deleteFirecrawlKey", ctx).returnType)
        // P0-3 동의 헬퍼
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("firecrawlConsent", ctx).returnType)
        assertEquals(Void.TYPE, api.getMethod("grantFirecrawlConsent", ctx).returnType)
        assertEquals(Void.TYPE, api.getMethod("revokeFirecrawlConsent", ctx).returnType)
        assertEquals(String::class.java, api.getMethod("firecrawlNoticeMessage").returnType)
        assertNotNull(FirecrawlUi::class.java.getDeclaredMethod("consented", ctx))
        assertNotNull(FirecrawlUi::class.java.getDeclaredMethod("grantConsent", ctx))
        assertNotNull(FirecrawlUi::class.java.getDeclaredMethod("revokeConsent", ctx))
        assertNotNull(FirecrawlUi::class.java.getDeclaredMethod("showNoticeReview", ctx, Runnable::class.java))
    }

    @Test
    fun `ApiSettingsSection Compose UI가 고지 대화상자와 동의 헬퍼를 연결한다`() {
        val section = compiledTexts(
            "com/kkabi/comicviewer/ui/home",
            "ApiSettingsSectionKt",
            "ComposableSingletons\$ApiSettingsSectionKt"
        )
        for (call in listOf(
            "firecrawlConsent", "grantFirecrawlConsent", "revokeFirecrawlConsent",
            "FirecrawlNoticeDialog", "FirecrawlNoticeReviewDialog"
        )) {
            assertTrue("ApiSettingsSection 연결 누락: $call", section.contains(call))
        }
        assertTrue(section.contains("androidx/compose/material3/"))
        assertTrue(section.contains("AlertDialog"))
        assertFalse(section.contains("androidx/compose/ui/viewinterop/AndroidView"))
        // const val 문구는 컴파일 때 인라인되므로 실제 한국어 문구가 클래스에 박혀 있는지 UTF-8로 확인한다.
        val sectionText = compiledTexts(
            "com/kkabi/comicviewer/ui/home",
            "ApiSettingsSectionKt",
            "ComposableSingletons\$ApiSettingsSectionKt",
            charset = Charsets.UTF_8
        )
        for (text in listOf(
            ApiSettingsStrings.firecrawlNoticeTitle,
            ApiSettingsStrings.firecrawlNoticeMessage,
            ApiSettingsStrings.firecrawlNoticeConfirm,
            ApiSettingsStrings.firecrawlNoticeCancel,
            ApiSettingsStrings.firecrawlNoticeRevoke,
            ApiSettingsStrings.firecrawlConsentStatusPrefix,
            "api.firecrawl.dev"
        )) {
            assertTrue("고지 문구 누락: $text", sectionText.contains(text))
        }

        val methods = Class.forName("com.kkabi.comicviewer.ui.home.ApiSettingsSectionKt")
            .declaredMethods.map { it.name }.toSet()
        for (dialog in listOf("FirecrawlNoticeDialog", "FirecrawlNoticeReviewDialog", "FirecrawlKeyDialog")) {
            assertTrue("누락된 컴포저블: $dialog", methods.contains(dialog))
        }
    }
}
