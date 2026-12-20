package com.kkabi.comicviewer.localapi

import com.kkabi.comicviewer.ui.i18n.ApiSettingsStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `HomeSettingsSheet`의 「API·링크 수정」을 Material 3 Compose UI(`ApiSettingsSection`)로 옮긴 뒤
 * Compose 화면이 기대는 public 헬퍼·문자열·백업 형식·정적 연결을 고정한다.
 *
 * Android 런타임(Context·SharedPreferences·KeyStore)이 필요한 저장/키 경로는 여기서 실행하지 않고,
 * 기존 `ApiSettings`·`FirecrawlUi`의 시그니처와 규칙이 그대로 남아 있는지 확인한다.
 */
class ApiSettingsComposeTest {

    private val site = 0
    private val novel = 1
    private val cook = 2
    private val k = 3

    // ---------------------------------------------------------------- 대상 4개 메타데이터

    @Test
    fun `주소 대상 4개는 기존 순서와 키·라벨·기본 주소를 그대로 노출한다`() {
        assertEquals(4, ApiSettings.targetCount())
        assertEquals(
            listOf("novel_site_origin", "episode_api_origin", "comic_cook_page_origin", "comic_k_page_origin"),
            (0 until ApiSettings.targetCount()).map { ApiSettings.targetKey(it) }
        )
        assertEquals(
            listOf("소설 사이트 주소", "소설 회차 API 주소", "만화 · 쿡마나 주소", "만화 · K만화 주소"),
            (0 until ApiSettings.targetCount()).map { ApiSettings.targetLabel(it) }
        )
        assertEquals(NovelSite.DEFAULT, ApiSettings.targetBase(site))
        assertEquals(Origin.DEFAULT, ApiSettings.targetBase(novel))
        assertEquals(ComicRoute.COOK, ApiSettings.targetBase(cook))
        assertEquals(ComicRoute.K, ApiSettings.targetBase(k))
        assertEquals(
            (0 until ApiSettings.targetCount()).map { ApiSettings.targetBase(it) },
            ApiSettings.targetOrigins().toList()
        )
        assertEquals(ApiSettings.targetBase(site), ApiSettings.targetOrigin(site))
        assertFalse(ApiSettings.isComicTarget(site))
        assertFalse(ApiSettings.isComicTarget(novel))
        assertTrue(ApiSettings.isComicTarget(cook))
        assertTrue(ApiSettings.isComicTarget(k))
    }

    @Test
    fun `대상별 안내 문구는 기존 edit 대화상자의 문구와 같다`() {
        assertEquals(
            "작품 정보·회차 목록과 링크에 적용됩니다. 본문을 받는 회차 API는 별도입니다. 같은 API 구조를 쓰는 신뢰할 수 있는 주소만 입력하세요.",
            ApiSettings.targetGuide(site)
        )
        assertEquals(
            "회차 본문을 가져오는 서버 주소입니다. 소설 사이트 주소와 다릅니다. 새 서버에 회차 ID가 전달되므로 신뢰하는 주소만 입력하세요.",
            ApiSettings.targetGuide(novel)
        )
        for (index in listOf(cook, k)) {
            assertEquals(
                "이 만화 사이트의 회차·작품 링크에만 적용됩니다. 같은 링크 구조를 쓰는 신뢰할 수 있는 주소만 입력하세요.",
                ApiSettings.targetGuide(index)
            )
        }
    }

    // ---------------------------------------------------------------- 주소 검증·충돌 규칙

    @Test
    fun `normalizeTargetOrigin은 정규화하고 잘못된 값이면 예외를 던진다`() {
        assertEquals("https://cook2.example.com", ApiSettings.normalizeTargetOrigin(cook, "  COOK2.Example.COM/  "))
        assertEquals("https://k2.example.com", ApiSettings.normalizeTargetOrigin(k, "k2.example.com"))
        assertThrows(IllegalArgumentException::class.java) {
            ApiSettings.normalizeTargetOrigin(site, "http://example.com")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiSettings.normalizeTargetOrigin(novel, "https://api.example.com:8443")
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiSettings.normalizeTargetOrigin(cook, "https://cookmana.com/detail/1")
        }
    }

    @Test
    fun `isComicConflict는 쿡마나와 K만화 주소가 서로 겹칠 때만 참이다`() {
        assertTrue(ApiSettings.isComicConflict(cook, ComicRoute.K))
        assertTrue(ApiSettings.isComicConflict(k, ComicRoute.COOK))
        assertFalse(ApiSettings.isComicConflict(cook, ComicRoute.COOK))
        assertFalse(ApiSettings.isComicConflict(k, ComicRoute.K))
        assertFalse(ApiSettings.isComicConflict(cook, "https://cook2.example.com"))
        assertFalse(ApiSettings.isComicConflict(k, "https://k2.example.com"))
        // 소설 항목은 만화 주소 충돌 규칙 대상이 아니다.
        assertFalse(ApiSettings.isComicConflict(site, ComicRoute.K))
        assertFalse(ApiSettings.isComicConflict(novel, ComicRoute.COOK))
    }

    // ---------------------------------------------------------------- 웹 열기 입력 검증

    @Test
    fun `novelEntry와 cookEntry는 기존 링크 검증을 그대로 쓴다`() {
        assertEquals(
            "https://marumaru118.com/novel/48744/2383168",
            ApiSettings.novelEntry("https://marumaru118.com/novel/48744/2383168")
        )
        assertNull(ApiSettings.novelEntry("http://marumaru118.com/novel/48744/2383168"))
        assertEquals(
            "https://cookmana.com/episode/123",
            ApiSettings.cookEntry("https://cookmana.com/episode/123")
        )
        assertNull(ApiSettings.cookEntry("https://example.com/episode/123"))
        assertEquals(ApiSettings.comicPageUrl("https://cookmana.com/detail/1"), ApiSettings.comicPageUrl("https://cookmana.com/detail/1"))
        assertTrue(ApiSettings.cookEntryHint().endsWith("/detail/회차번호"))
        assertTrue(ApiSettings.cookEntryHint().startsWith("https://cookmana.com/"))
    }

    // ---------------------------------------------------------------- 백업 형식

    @Test
    fun `backupText는 기존 exportAddresses와 같은 백업 문자열이다`() {
        assertEquals(ApiSettings.exportAddresses(), ApiSettings.backupText())
        val lines = ApiSettings.backupText().split("\n")
        assertEquals("클릭뷰어 주소 설정 v1", lines.first())
        assertEquals(5, lines.size)
        for (index in 0 until ApiSettings.targetCount()) {
            assertEquals(
                "${ApiSettings.targetKey(index)}=${ApiSettings.targetBase(index)}",
                lines[index + 1]
            )
        }
    }

    // ---------------------------------------------------------------- Firecrawl 키 검증

    @Test
    fun `validFirecrawlKey는 FirecrawlCore의 키 형식 규칙과 같다`() {
        assertTrue(ApiSettings.validFirecrawlKey("fc_test_key_12345678"))
        assertFalse(ApiSettings.validFirecrawlKey("bad key!"))
        assertFalse(ApiSettings.validFirecrawlKey(""))
        assertFalse(ApiSettings.validFirecrawlKey(null))
    }

    // ---------------------------------------------------------------- 문구(ApiSettingsStrings)

    @Test
    fun `ApiSettingsStrings는 기존 native 화면의 문구를 빠짐없이 한국어로 담는다`() {
        val expected = listOf(
            "API·링크 수정",
            "변경",
            "취소", "저장", "열기", "닫기",
            "이전 주소 불러오기", "기본값 복원",
            "이전 주소 불러오기 후 저장하면 적용됩니다. 즐겨찾기나 다운로드 백업 기능은 아닙니다.",
            "경로나 포트 없이 HTTPS 도메인을 입력하세요.",
            "두 사이트는 회차 링크 형식이 다릅니다. 각각의 항목에서 설정하세요.",
            "저장하지 못했습니다. 다시 시도하세요.",
            "다음 요청부터 적용됩니다.",
            "소설 회차 웹으로 열기",
            "회차 링크 전체를 붙여넣으세요. 기존 회차 API 주소는 바뀌지 않습니다.",
            "HTTPS 소설 회차 링크를 입력하세요.",
            "이 기기에서 웹 화면을 열지 못했습니다.",
            "쿡마나 회차 웹으로 열기",
            "회차 링크 전체를 붙여넣으세요. 주소를 변경했다면 저장한 쿡마나 주소로 열립니다.",
            "쿡마나 또는 설정한 쿡마나 도메인의 HTTPS 회차 링크를 입력하세요.",
            "주소 설정 백업 보기",
            "아래 주소 설정을 길게 눌러 복사해 안전한 곳에 보관하세요. 즐겨찾기·기록·다운로드는 포함되지 않습니다.",
            "주소 설정 백업에서 복원",
            "주소 4개만 바뀝니다. 즐겨찾기·기록·다운로드는 복원되지 않습니다. 신뢰하는 백업만 붙여 넣으세요.",
            "클릭뷰어 주소 설정 v1부터 전체 붙여넣기",
            "주소 백업 형식과 HTTPS 주소를 확인하세요. 기존 설정은 유지됩니다.",
            "주소 설정을 복원했습니다. 다음 요청부터 적용됩니다.",
            "복원",
            "Firecrawl로 열기 사용",
            "Firecrawl API 키 설정",
            "키는 기기에 암호화해 보관합니다. 기존 키는 표시하지 않습니다. 쿡마나 회차 주소가 Firecrawl에 전달되며 이용량이 발생할 수 있습니다.",
            "새 API 키 입력",
            "키 형식을 확인하세요.",
            "키를 저장하지 못했습니다.",
            "키를 저장했습니다.",
            "키 삭제",
            "키 삭제에 실패했습니다."
        )
        val actual = ApiSettingsStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(ApiSettingsStrings) as String }
            .toSet()
        for (text in expected) {
            assertTrue("누락된 문구: $text", actual.contains(text))
        }
        assertTrue(actual.none { it.isBlank() })
    }

    // ---------------------------------------------------------------- 시그니처·정적 연결

    private fun classText(path: String): String {
        val raw = ApiSettingsComposeTest::class.java.getResourceAsStream(path)?.use { it.readBytes() }
            ?: throw AssertionError("클래스를 찾지 못했어요: $path")
        return raw.toString(Charsets.UTF_8)
    }

    /** 같은 파일에서 Compose 컴파일러가 만든 본문·람다 클래스까지 모두 합쳐 읽는다. */
    private fun compiledTexts(pkgPath: String, vararg prefixes: String): String {
        val loader = ApiSettingsComposeTest::class.java.classLoader!!
        // 이 패키지에 확실히 있는 클래스 하나를 기준으로 그 위치(디렉터리 또는 jar)를 찾아 같은 파일의 클래스를 모은다.
        val anchor = prefixes.firstOrNull()?.let { loader.getResource("$pkgPath/${it}.class") }
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.firstOrNull()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && prefixes.any { f.name.startsWith(it) }) {
                        sb.append(f.readBytes().toString(Charsets.ISO_8859_1))
                    }
                }
            }
            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith(pkgPath) && name.endsWith(".class") && prefixes.any { name.startsWith(it) }) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(Charsets.ISO_8859_1)) }
                    }
                }
            }
            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }

    @Test
    fun `localapi 기존 시그니처는 그대로 남아 있다`() {
        val ctx = android.content.Context::class.java
        val api = ApiSettings::class.java
        // localapi 테스트·기존 흐름이 의존하는 시그니처.
        assertNotNull(api.getMethod("init", ctx))
        assertEquals(Void.TYPE, api.getMethod("init", ctx).returnType)
        assertEquals(android.widget.LinearLayout::class.java, api.getMethod("createView", ctx).returnType)
        assertEquals(Void.TYPE, api.getMethod("row", androidx.compose.runtime.Composer::class.java).returnType)
        assertEquals(String::class.java, api.getMethod("comicPageUrl", String::class.java).returnType)
        assertEquals(String::class.java, api.getMethod("novelReferer").returnType)
        assertEquals(String::class.java, api.getMethod("novelWorkBase").returnType)
        assertEquals(String::class.java, api.getMethod("novelChapterBase").returnType)
        assertEquals(String::class.java, api.getMethod("novelLinkHint").returnType)
        assertEquals(String::class.java, api.getMethod("episodeBase").returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("isNovelSiteHost", String::class.java).returnType)

        // Compose 화면이 새로 쓰는 공개 헬퍼.
        assertEquals(String::class.java, api.getMethod("targetOrigin", Int::class.javaPrimitiveType).returnType)
        assertEquals(Array<String>::class.java, api.getMethod("targetOrigins").returnType)
        assertEquals(String::class.java, api.getMethod("previousOrigin", ctx, Int::class.javaPrimitiveType).returnType)
        assertEquals(String::class.java, api.getMethod("normalizeTargetOrigin", Int::class.javaPrimitiveType, String::class.java).returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("isComicConflict", Int::class.javaPrimitiveType, String::class.java).returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("saveTargetOrigin", ctx, Int::class.javaPrimitiveType, String::class.java).returnType)
        assertEquals(String::class.java, api.getMethod("backupText").returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("restoreBackup", ctx, String::class.java).returnType)
        assertEquals(String::class.java, api.getMethod("novelEntry", String::class.java).returnType)
        assertEquals(String::class.java, api.getMethod("cookEntry", String::class.java).returnType)
        assertEquals(Void.TYPE, api.getMethod("openNovelEntry", ctx, String::class.java).returnType)
        assertEquals(Void.TYPE, api.getMethod("openCookEntry", ctx, String::class.java).returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("firecrawlEnabled", ctx).returnType)
        assertEquals(Void.TYPE, api.getMethod("setFirecrawlEnabled", ctx, Boolean::class.javaPrimitiveType).returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("firecrawlHasKey", ctx).returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("validFirecrawlKey", String::class.java).returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("saveFirecrawlKey", ctx, String::class.java).returnType)
        assertEquals(Boolean::class.javaPrimitiveType, api.getMethod("deleteFirecrawlKey", ctx).returnType)

        // 원본 native 행과 Firecrawl 설정 흐름도 그대로 컴파일돼 있다.
        val firecrawl = Class.forName("com.kkabi.comicviewer.localapi.FirecrawlUi")
        assertNotNull(firecrawl.getDeclaredMethod("addSettings", ctx, android.widget.LinearLayout::class.java))
        assertNotNull(firecrawl.getDeclaredMethod("enabled", ctx))
        assertNotNull(firecrawl.getDeclaredMethod("setEnabled", ctx, Boolean::class.javaPrimitiveType))
        assertNotNull(firecrawl.getDeclaredMethod("hasKey", ctx))
        assertNotNull(firecrawl.getDeclaredMethod("deleteKey", ctx))
        assertNotNull(firecrawl.getDeclaredMethod("saveKey", ctx, String::class.java))
        assertNotNull(firecrawl.getDeclaredMethod("readKey", ctx))
    }

    @Test
    fun `ApiSettingsSection은 Compose 로 모든 기존 동작을 연결하고 AndroidView를 쓰지 않는다`() {
        val section = compiledTexts(
            "com/kkabi/comicviewer/ui/home",
            "ApiSettingsSectionKt",
            "ComposableSingletons\$ApiSettingsSectionKt"
        )
        for (call in listOf(
            "targetOrigins", "targetLabel", "targetBase", "targetGuide", "previousOrigin",
            "normalizeTargetOrigin", "isComicConflict", "saveTargetOrigin",
            "novelEntry", "openNovelEntry", "cookEntry", "cookEntryHint", "openCookEntry",
            "backupText", "restoreBackup",
            "firecrawlEnabled", "setFirecrawlEnabled", "firecrawlHasKey",
            "validFirecrawlKey", "saveFirecrawlKey", "deleteFirecrawlKey"
        )) {
            assertTrue("연결 누락: $call", section.contains(call))
        }
        assertTrue(section.contains("androidx/compose/material3/"))
        assertTrue(section.contains("AlertDialog"))
        assertTrue(section.contains("OutlinedTextField"))
        assertTrue(section.contains("Surface"))
        assertTrue(section.contains("ToggleRow"))
        assertTrue(section.contains("SelectionContainer"))
        assertTrue(section.contains("PasswordVisualTransformation"))
        assertFalse(section.contains("androidx/compose/ui/viewinterop/AndroidView"))
        assertFalse(section.contains("createView"))
        // 대화상자 컴포저블이 파일 안에 모두 있다.
        val methods = Class.forName("com.kkabi.comicviewer.ui.home.ApiSettingsSectionKt").declaredMethods.map { it.name }.toSet()
        for (dialog in listOf(
            "ApiSettingsSection", "AddressRow", "ApiActionRow", "AddressEditDialog",
            "NovelWebDialog", "CookWebDialog", "BackupViewDialog", "RestoreDialog", "FirecrawlKeyDialog"
        )) {
            assertTrue("누락된 컴포저블: $dialog", methods.contains(dialog))
        }
        // 다이얼로그 상태·웹 열기는 기존 약참조 흐름(NovelWeb/CookWeb)을 ApiSettings를 통해 탄다.
        val apiJava = classText("/com/kkabi/comicviewer/localapi/ApiSettings.class")
        assertTrue(apiJava.contains("NovelWeb"))
        assertTrue(apiJava.contains("CookWeb"))
        assertTrue(apiJava.contains("FirecrawlUi"))

        // 홈 설정 시트는 Compose 구역을 부르기만 하고 AndroidView 래퍼가 사라졌다.
        val sheet = compiledTexts("com/kkabi/comicviewer/ui/home", "HomeSettingsSheetKt")
        assertTrue(sheet.contains("ApiSettingsSection"))
        assertFalse(sheet.contains("androidx/compose/ui/viewinterop/AndroidView"))
        assertFalse(sheet.contains("createView"))
    }
}
