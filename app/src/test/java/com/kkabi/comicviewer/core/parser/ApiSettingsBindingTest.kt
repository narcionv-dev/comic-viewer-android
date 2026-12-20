package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.localapi.ApiSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Field

/**
 * 파서가 사이트 도메인을 하드코딩하지 않고 `ApiSettings`의 정적 origin(`Target.origin`)을
 * 호출 시점에 따라가는지 검증한다. Android Context 없이 반영 확인을 하도록 `Target.origin`
 * 필드만 리플렉션으로 바꿔 끼우고 되돌린다.
 */
class ApiSettingsBindingTest {

    private fun targetEnums(): Array<Any> =
        Class.forName("com.kkabi.comicviewer.localapi.ApiSettings\$Target").enumConstants
            .orEmpty().map { it as Any }.toTypedArray()

    private fun targetOriginField(): Field =
        Class.forName("com.kkabi.comicviewer.localapi.ApiSettings\$Target").getDeclaredField("origin").apply {
            isAccessible = true
        }

    private fun withTargetOrigins(updates: Map<String, String>, block: () -> Unit) {
        val field = targetOriginField()
        val saved = HashMap<String, Any?>()
        val constants = targetEnums()
        for (constant in constants) {
            val name = constant.javaClass.getMethod("name").invoke(constant) as String
            saved[name] = field.get(constant)
        }
        try {
            for ((name, value) in updates) {
                val constant = constants.first { (it.javaClass.getMethod("name").invoke(it) as String) == name }
                field.set(constant, value)
            }
            block()
        } finally {
            for (constant in constants) {
                val name = constant.javaClass.getMethod("name").invoke(constant) as String
                field.set(constant, saved[name])
            }
        }
    }

    @Test
    fun `ApiSettingsOrigins는 ApiSettings 대상 origin을 그대로 읽는다`() {
        assertEquals(ApiSettings.targetOrigin(2), ApiSettingsOrigins.originFor(SiteIds.COOKMANA))
        assertEquals(ApiSettings.targetOrigin(3), ApiSettingsOrigins.originFor(SiteIds.KMANA))
        assertEquals(ApiSettings.targetOrigin(0), ApiSettingsOrigins.originFor(SiteIds.MARUMARU))
        assertEquals("", ApiSettingsOrigins.originFor("unknown"))
        assertEquals(ApiSettings.targetOrigin(2), ApiSettings.cookOrigin())
        assertEquals(ApiSettings.targetOrigin(3), ApiSettings.kmanaOrigin())
        assertEquals(ApiSettings.targetOrigin(0), ApiSettings.marumaruOrigin())
    }

    @Test
    fun `쿡마나 주소를 바꾸면 쿡마나 파서가 같은 요청 안에서 새 도메인을 쓴다`() {
        val changed = "https://cook-switch.example.com"
        withTargetOrigins(mapOf("COOK" to changed)) {
            val parser = CookManaSiteParser()
            assertEquals(changed, parser.currentOrigin())
            assertTrue(parser.canHandle("$changed/detail/123"))
            assertTrue(parser.canHandle("https://cookmana.com/detail/123"))
            assertFalse(parser.canHandle("$changed/not-a-detail"))

            val registry = SiteParserRegistry.default()
            assertEquals(SiteIds.COOKMANA, registry.parserFor("$changed/detail/123")?.id)
            assertEquals("$changed/detail/123", registry.resolvePageUrl("https://cookmana.com/detail/123"))
            assertEquals("$changed/detail/123", registry.originOf(parser) + "/detail/123")
        }
    }

    @Test
    fun `kmana 주소를 바꾸면 kmana 파서가 새 도메인을 쓴다`() {
        val changed = "https://k-switch.example.com"
        withTargetOrigins(mapOf("K" to changed)) {
            val parser = KmanaSiteParser()
            assertEquals(changed, parser.currentOrigin())
            assertTrue(parser.canHandle("$changed/detail/1/252"))
            assertTrue(parser.canHandle("https://kmana10.net/detail/1/252"))
            assertFalse(parser.canHandle("$changed/123"))
            val registry = SiteParserRegistry.default()
            assertEquals(SiteIds.KMANA, registry.parserFor("$changed/detail/1/252")?.id)
            assertEquals("$changed/detail/1/252", registry.resolvePageUrl("https://kmana10.net/detail/1/252"))
        }
    }

    @Test
    fun `마루마루 주소를 바꾸면 마루마루 파서가 새 도메인을 쓴다`() {
        val changed = "https://maru-switch.example.com"
        withTargetOrigins(mapOf("SITE" to changed)) {
            val parser = MarumaruSpaParser()
            assertEquals(changed, parser.currentOrigin())
            assertTrue(parser.canHandle("$changed/webtoon/10/20"))
            assertTrue(parser.canHandle("https://marumaru118.com/webtoon/10/20"))
            assertFalse(parser.canHandle("$changed/novel/1/2"))
            val registry = SiteParserRegistry.default()
            assertEquals(SiteIds.MARUMARU, registry.parserFor("$changed/webtoon/10/20")?.id)
            assertEquals("$changed/webtoon/10/20", registry.resolvePageUrl("https://marumaru118.com/webtoon/10/20"))
        }
    }

    @Test
    fun `originRevision은 읽기 전용 long 헬퍼로 존재한다`() {
        val method = ApiSettings::class.java.getMethod("originRevision")
        assertEquals(java.lang.Long.TYPE, method.returnType)
        assertTrue(method.invoke(null) as Long >= 0L)
        assertNotNull(ApiSettings::class.java.getMethod("cookOrigin"))
        assertNotNull(ApiSettings::class.java.getMethod("kmanaOrigin"))
        assertNotNull(ApiSettings::class.java.getMethod("marumaruOrigin"))
    }
}
