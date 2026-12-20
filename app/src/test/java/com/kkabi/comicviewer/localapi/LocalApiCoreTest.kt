package com.kkabi.comicviewer.localapi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * localapi 1.0.82 기준선의 순수 JVM 규칙(Android 런타임 없이 도는 것)을 고정한다.
 * - 주소 정규화(Origin), 만화 주소 치환(ComicRoute), 쿡마나·소설 링크 검증(CookLink·NovelLink)
 * - 진단 문구·안전 보고서(CookDiagnostic·SafeReport) — 회차 경로·ID를 노출하지 않는다
 * - ApiSettings 기본값(마루마루 118)과 설정 화면 행(Compose 연결) 확인
 */
class LocalApiCoreTest {

    // ---------------------------------------------------------------- Origin

    @Test
    fun `Origin은 HTTPS 루트 도메인만 소문자로 정규화한다`() {
        assertEquals("https://api.storagewebtoon.store", Origin.normalize("https://api.storagewebtoon.store"))
        assertEquals("https://api.storagewebtoon.store", Origin.normalize("  api.StorageWebtoon.STORE  "))
        assertEquals("https://api.example.com", Origin.normalize("https://api.example.com/"))
        assertEquals("https://marumaru118.com", Origin.normalize("https://marumaru118.com"))
    }

    @Test
    fun `Origin은 HTTP 경로 포트 사용자정보 쿼리 조각 로컬 호스트를 거부한다`() {
        val bad = listOf(
            null,
            "",
            "   ",
            "http://api.example.com",
            "https://api.example.com/episodes",
            "https://api.example.com:8443",
            "https://api.example.com:443",
            "https://user@api.example.com",
            "https://api.example.com?x=1",
            "https://api.example.com#top",
            "https://localhost",
            "https://foo.local",
            "https://foo.localhost",
            "https://foo.internal",
            "https://foo.lan",
            "https://foo.home",
            "https://foo.onion",
            "https://127.0.0.1",
            "https://-bad.example.com",
            "https://" + "a".repeat(300) + ".com"
        )
        for (value in bad) {
            assertThrows("거부해야 해요: $value", IllegalArgumentException::class.java) {
                Origin.normalize(value)
            }
        }
    }

    // ---------------------------------------------------------------- ComicRoute

    @Test
    fun `ComicRoute는 두 주소가 기본값이면 원문을 그대로 둔다`() {
        val original = "https://cookmana.com/episode/123?page=2#top"
        assertEquals(original, ComicRoute.pageUrl(original, ComicRoute.COOK, ComicRoute.K))
        assertEquals("http://cookmana.com/episode/123", ComicRoute.pageUrl("http://cookmana.com/episode/123", ComicRoute.COOK, ComicRoute.K))
    }

    @Test
    fun `ComicRoute는 쿡마나 회차와 작품 링크만 바꾼 주소로 치환한다`() {
        val cook = "https://cook2.example.com"
        assertEquals(
            "https://cook2.example.com/episode/123?a=1#x",
            ComicRoute.pageUrl("https://cookmana.com/episode/123?a=1#x", cook, ComicRoute.K)
        )
        assertEquals(
            "https://cook2.example.com/detail/55",
            ComicRoute.pageUrl("https://www.cookmana.com/detail/55", cook, ComicRoute.K)
        )
        // 쿡마나 주소 규칙 밖(2단계 회차·다른 경로·http)은 그대로 둔다.
        assertEquals(
            "https://cookmana.com/detail/1/2",
            ComicRoute.pageUrl("https://cookmana.com/detail/1/2", cook, ComicRoute.K)
        )
        assertEquals(
            "https://cookmana.com/list",
            ComicRoute.pageUrl("https://cookmana.com/list", cook, ComicRoute.K)
        )
        assertEquals(
            "http://cookmana.com/episode/123",
            ComicRoute.pageUrl("http://cookmana.com/episode/123", cook, ComicRoute.K)
        )
    }

    @Test
    fun `ComicRoute는 K만화 작품과 회차 링크만 바꾼 주소로 치환한다`() {
        val k = "https://k2.example.com"
        assertEquals(
            "https://k2.example.com/detail/10/20?p=1",
            ComicRoute.pageUrl("https://kmana10.net/detail/10/20?p=1", ComicRoute.COOK, k)
        )
        assertEquals(
            "https://k2.example.com/episode/10/20/30",
            ComicRoute.pageUrl("https://www.kmana10.net/episode/10/20/30", ComicRoute.COOK, k)
        )
        assertEquals(
            "https://kmana10.net/detail/10",
            ComicRoute.pageUrl("https://kmana10.net/detail/10", ComicRoute.COOK, k)
        )
        assertNull(ComicRoute.pageUrl(null, ComicRoute.COOK, k))
    }

    // ---------------------------------------------------------------- CookLink

    @Test
    fun `CookLink은 같은 호스트의 HTTPS 회차 링크를 통과시키고 쿡마나는 저장 주소로 바꾼다`() {
        val saved = "https://cook2.example.com"
        assertEquals(
            "https://cookmana.com/episode/123?x=1#a",
            CookLink.episode("https://cookmana.com/episode/123?x=1#a", ComicRoute.COOK)
        )
        assertEquals(
            "https://cook2.example.com/episode/9",
            CookLink.episode("https://cookmana.com/episode/9", saved)
        )
        assertEquals(
            "https://cook2.example.com/detail/9?q=1",
            CookLink.episode("https://www.cookmana.com/detail/9?q=1", saved)
        )
        // 이미 저장한 호스트면 주소를 그대로 쓴다.
        assertEquals(
            "https://cook2.example.com/detail/9",
            CookLink.episode("https://cook2.example.com/detail/9", saved)
        )
        // 길이 상한(2048)과 규칙 밖 링크는 막는다.
        assertNull(CookLink.episode("https://cookmana.com/episode/9?" + "a".repeat(2050), saved))
        assertNull(CookLink.episode("http://cookmana.com/episode/9", saved))
        assertNull(CookLink.episode("https://other.example.com/episode/9", saved))
        assertNull(CookLink.episode("https://cookmana.com/episode/abc", saved))
        assertNull(CookLink.episode("https://cookmana.com/detail/1/2", saved))
        assertNull(CookLink.episode("https://user@cookmana.com/episode/9", saved))
        assertNull(CookLink.episode("https://cookmana.com:443/episode/9", saved))
        assertNull(CookLink.episode(null, saved))
    }

    @Test
    fun `CookLink sameSite는 호스트가 같을 때만 참이다`() {
        assertTrue(CookLink.sameSite("https://cookmana.com/episode/1", "https://cookmana.com/detail/2"))
        assertTrue(CookLink.sameSite("https://COOKMANA.com/episode/1", "https://cookmana.com/detail/2"))
        assertFalse(CookLink.sameSite("https://cookmana.com/episode/1", "https://www.cookmana.com/episode/1"))
        assertFalse(CookLink.sameSite("https://cookmana.com/episode/1", "http://cookmana.com/episode/1"))
        assertFalse(CookLink.sameSite(null, "https://cookmana.com/episode/1"))
    }

    // ---------------------------------------------------------------- NovelLink

    @Test
    fun `NovelLink은 마루마루 계열 HTTPS 회차 링크만 통과시킨다`() {
        assertEquals(
            "https://marumaru118.com/novel/48744/2383168",
            NovelLink.episode("https://marumaru118.com/novel/48744/2383168")
        )
        assertEquals(
            "https://marumaru118.com/novel/48744/2383168/",
            NovelLink.episode("https://marumaru118.com/novel/48744/2383168/")
        )
        // 기존 115·114·www 링크도 계속 인식한다.
        assertNotNull(NovelLink.episode("https://marumaru115.com/novel/48744/2383247"))
        assertNotNull(NovelLink.episode("https://marumaru114.com/novel/48744/2383247"))
        assertNotNull(NovelLink.episode("https://www.marumaru99.com/novel/1/2"))
        // 규칙 밖 링크는 막는다.
        assertNull(NovelLink.episode("http://marumaru118.com/novel/48744/2383168"))
        assertNull(NovelLink.episode("https://example.com/novel/48744/2383168"))
        assertNull(NovelLink.episode("https://marumaru118.com/novel/abc/2383168"))
        assertNull(NovelLink.episode("https://marumaru118.com/comic/48744/2383168"))
        assertNull(NovelLink.episode("https://marumaru118.com:443/novel/48744/2383168"))
        assertNull(NovelLink.episode("https://marumaru118.com/novel/48744/2383168?" + "a".repeat(2050)))
        assertNull(NovelLink.episode(null))
    }

    @Test
    fun `NovelLink sameSite는 같은 마루마루 호스트일 때만 참이다`() {
        assertTrue(NovelLink.sameSite("https://marumaru118.com/novel/1/2", "https://marumaru118.com/novel/1/3"))
        assertFalse(NovelLink.sameSite("https://marumaru118.com/novel/1/2", "https://www.marumaru118.com/novel/1/2"))
        assertFalse(NovelLink.sameSite("https://marumaru118.com/novel/1/2", "https://example.com/novel/1/2"))
    }

    // ---------------------------------------------------------------- CookDiagnostic

    @Test
    fun `CookDiagnostic은 조각만 다른 같은 문서와 회차 API 주소를 알아본다`() {
        assertTrue(CookDiagnostic.sameDocument("https://cookmana.com/episode/1", "https://cookmana.com/episode/1#top"))
        assertFalse(CookDiagnostic.sameDocument("https://cookmana.com/episode/1", "https://cookmana.com/episode/2"))
        assertFalse(CookDiagnostic.sameDocument(null, "https://cookmana.com/episode/1"))

        assertTrue(CookDiagnostic.episodeApi("https://cookmana.com/episode/123", "https://cookmana.com/api/detail/123"))
        assertTrue(CookDiagnostic.episodeApi("https://cookmana.com/detail/55", "https://cookmana.com/api/detail/55"))
        assertFalse(CookDiagnostic.episodeApi("https://cookmana.com/episode/123", "https://cookmana.com/api/detail/124"))
        assertFalse(CookDiagnostic.episodeApi("https://cookmana.com/episode/123", "https://other.com/api/detail/123"))
        assertFalse(CookDiagnostic.episodeApi("https://cookmana.com/list", "https://cookmana.com/api/detail/123"))
    }

    @Test
    fun `CookDiagnostic safeAddress는 회차 경로만 남기고 다른 경로와 쿼리를 숨긴다`() {
        assertEquals(
            "https://cookmana.com/episode/123",
            CookDiagnostic.safeAddress("https://cookmana.com/episode/123")
        )
        assertEquals(
            "https://cookmana.com/episode/123?order=asc",
            CookDiagnostic.safeAddress("https://cookmana.com/episode/123?order=asc")
        )
        assertEquals(
            "https://cookmana.com/episode/123?[기타 쿼리 숨김]",
            CookDiagnostic.safeAddress("https://cookmana.com/episode/123?token=secret&x=1")
        )
        assertEquals(
            "https://cookmana.com/[경로 숨김]?[기타 쿼리 숨김]",
            CookDiagnostic.safeAddress("https://cookmana.com/private/list?x=1")
        )
        assertEquals(
            "https://cookmana.com/[경로 숨김]",
            CookDiagnostic.safeAddress("https://cookmana.com/private/list")
        )
        assertEquals("표시하지 않음", CookDiagnostic.safeAddress("http://cookmana.com/episode/123"))
        assertEquals("표시하지 않음", CookDiagnostic.safeAddress("not a url"))
    }

    @Test
    fun `CookDiagnostic imageStatus는 표시와 실패 수를 문장으로 만든다`() {
        assertEquals("표시 확인 2장 · 스크롤하면 추가 로드", CookDiagnostic.imageStatus(3, 2, 0, false))
        assertEquals(
            "표시 확인 2장 · 로드 실패 감지 1장 · 스크롤하면 추가 로드",
            CookDiagnostic.imageStatus(3, 2, 1, false)
        )
        assertEquals("첫 이미지 미표시 · 로드 실패 감지 1장", CookDiagnostic.imageStatus(3, 0, 1, true))
        assertEquals("이미지 영역은 있으나 첫 장 미표시", CookDiagnostic.imageStatus(1, 0, 0, true))
        assertEquals("첫 이미지 로드 대기", CookDiagnostic.imageStatus(1, 0, 0, false))
        assertEquals("본문 이미지 영역 미감지", CookDiagnostic.imageStatus(0, 0, 0, true))
        assertEquals("본문 이미지 영역 확인 중", CookDiagnostic.imageStatus(0, 0, 0, false))
    }

    // ---------------------------------------------------------------- SafeReport

    @Test
    fun `SafeReport problem은 오류나 표시 실패가 있을 때만 복사 버튼을 연다`() {
        assertFalse(SafeReport.problem(SafeReport.NONE, 0, 0, false, false))
        assertTrue(SafeReport.problem(SafeReport.NONE, 0, 0, true, true))
        assertFalse(SafeReport.problem(SafeReport.NONE, 1, 0, true, true))
        assertFalse(SafeReport.problem(SafeReport.NONE, 1, 1, false, false))
        assertTrue(SafeReport.problem(SafeReport.NONE, 1, 1, true, true))
        assertTrue(SafeReport.problem(SafeReport.HTTP, 0, 0, false, false))
    }

    @Test
    fun `SafeReport는 도메인과 상태만 남기고 경로와 회차 ID를 노출하지 않는다`() {
        val report = SafeReport.report(
            "https://cookmana.com", 404, 200, 10, 8, 2, SafeReport.HTTP, true, false, true
        )
        assertTrue(report.contains("쿡마나 도메인: cookmana.com"))
        assertTrue(report.contains("회차 경로·ID: 비공개"))
        assertTrue(report.contains("웹 HTTP 오류 (404)"))
        assertTrue(report.contains("회차 조회: HTTP 200"))
        assertTrue(report.contains("8장 표시 / 10장 감지 / 2장 실패"))
        assertTrue(report.contains("JavaScript: 켜짐"))
        assertTrue(report.contains("DOM 저장소: 꺼짐"))
        assertTrue(report.contains("Firecrawl API 키: 설정됨"))
        // 경로·회차 번호·키는 들어가지 않는다.
        assertFalse(report.contains("episode"))
        assertFalse(report.contains("123"))

        val masked = SafeReport.report(
            "https://cookmana.com/secret/episode/999?token=abc", 0, -1, -1, -1, -1, SafeReport.NONE, false, true, false
        )
        assertTrue(masked.contains("쿡마나 도메인: 확인 불가"))
        assertFalse(masked.contains("secret"))
        assertFalse(masked.contains("999"))
        assertTrue(masked.contains("회차 경로·ID: 비공개"))
        assertTrue(masked.contains("상태/오류: 없음"))
    }

    @Test
    fun `SafeReportForAndroid는 Android API 숫자만 채우고 잘못된 값은 숨긴다`() {
        val sdk = SafeReport.reportForAndroid(
            "https://cookmana.com", 0, 0, 0, 0, 0, SafeReport.NONE, true, true, false, 34
        )
        assertTrue(sdk.contains("Android API: 34"))
        val unknown = SafeReport.reportForAndroid(
            "https://cookmana.com", -500, 800, 5, 5, 0, SafeReport.API_HTTP, true, true, false, 0
        )
        assertTrue(unknown.contains("Android API: 미확인"))
        assertTrue(unknown.contains("회차 조회 HTTP 오류 (-500)"))
        assertTrue(unknown.contains("회차 조회: 확인 불가"))
        val bad = SafeReport.reportForAndroid(
            "https://cookmana.com", 0, 1, 0, 0, 0, SafeReport.NONE, true, true, false, 5000
        )
        assertTrue(bad.contains("Android API: 미확인"))
        assertTrue(bad.contains("회차 조회: 조회 관측(코드 미확인)"))
    }

    // ---------------------------------------------------------------- ApiSettings 기본값·설정 행

    @Test
    fun `ApiSettings 기본 주소는 마루마루 118과 각 기본 API 주소다`() {
        assertEquals("https://marumaru118.com", NovelSite.DEFAULT)
        assertEquals("https://marumaru118.com/", ApiSettings.novelReferer())
        assertEquals("https://marumaru118.com/api/works/", ApiSettings.novelWorkBase())
        assertEquals("https://marumaru118.com/novel/", ApiSettings.novelChapterBase())
        assertEquals("https://api.storagewebtoon.store/api/v1/reader/A2/episodes/", ApiSettings.episodeBase())
        assertEquals("https://api.storagewebtoon.store", Origin.DEFAULT)
        assertEquals("https://cookmana.com", ComicRoute.COOK)
        assertEquals("https://kmana10.net", ComicRoute.K)
        assertTrue(ApiSettings.novelLinkHint().contains("https://marumaru118.com/novel/48744/2383168"))
        assertTrue(ApiSettings.isNovelSiteHost("marumaru118.com"))
        assertTrue(ApiSettings.isNovelSiteHost(" MARUMARU118.COM "))
        assertFalse(ApiSettings.isNovelSiteHost("marumaru115.com"))
        assertEquals(
            "https://cookmana.com/detail/123",
            ApiSettings.comicPageUrl("https://cookmana.com/detail/123")
        )
    }

    @Test
    fun `ApiSettings 주소 백업은 주소 4개만 순서대로 내보낸다`() {
        assertEquals(
            "클릭뷰어 주소 설정 v1\n" +
                "novel_site_origin=https://marumaru118.com\n" +
                "episode_api_origin=https://api.storagewebtoon.store\n" +
                "comic_cook_page_origin=https://cookmana.com\n" +
                "comic_k_page_origin=https://kmana10.net",
            ApiSettings.exportAddresses()
        )
    }

    private fun classText(path: String): String {
        val raw = LocalApiCoreTest::class.java.getResourceAsStream(path)?.use { it.readBytes() }
            ?: throw AssertionError("클래스를 찾지 못했어요: $path")
        return raw.toString(Charsets.UTF_8)
    }

    @Test
    fun `ApiSettings 설정 행은 Compose 래퍼가 쓸 뷰 생성기와 Composable 표시를 갖는다`() {
        // 홈 설정 시트의 AndroidView 래퍼가 ApiSettings.createView(Context)를 부른다.
        val createView = ApiSettings::class.java.getMethod("createView", android.content.Context::class.java)
        assertEquals(android.widget.LinearLayout::class.java, createView.returnType)
        // 1.0.82 원형인 row(Composer)도 남아 있고, 컴파일된 클래스에 @Composable 표시가 남는다.
        // (@Composable은 런타임 리플렉션이 아닌 CLASS 보존이라 클래스 바이트에서 확인한다.)
        val row = ApiSettings::class.java.getMethod("row", androidx.compose.runtime.Composer::class.java)
        assertEquals(Void.TYPE, row.returnType)
        val apiText = classText("/com/kkabi/comicviewer/localapi/ApiSettings.class")
        assertTrue(apiText.contains("Landroidx/compose/runtime/Composable;"))

        // 설정 행 구성: 주소 4개(변경 버튼 라벨) · 주소 백업 · 소설/쿡마나 웹 열기 · Firecrawl 스위치/키.
        val targetText = classText("/com/kkabi/comicviewer/localapi/ApiSettings\$Target.class")
        for (label in listOf("소설 사이트 주소", "소설 회차 API 주소", "만화 · 쿡마나 주소", "만화 · K만화 주소")) {
            assertTrue("주소 항목 누락: $label", targetText.contains(label))
        }
        assertTrue(apiText.contains("주소 설정 백업 보기"))
        assertTrue(apiText.contains("주소 설정 백업에서 복원"))
        assertTrue(classText("/com/kkabi/comicviewer/localapi/NovelWeb.class").contains("소설 회차 웹으로 열기"))
        assertTrue(classText("/com/kkabi/comicviewer/localapi/CookWeb.class").contains("쿡마나 회차 웹으로 열기"))
        val firecrawlText = classText("/com/kkabi/comicviewer/localapi/FirecrawlUi.class")
        assertTrue(firecrawlText.contains("Firecrawl로 열기 사용"))
        assertTrue(firecrawlText.contains("Firecrawl API 키 설정"))
    }

    private fun compiledTexts(pkgPath: String, vararg prefixes: String): String {
        val loader = LocalApiCoreTest::class.java.classLoader!!
        // 이 패키지에 확실히 있는 클래스 하나를 기준으로 그 위치(디렉터리 또는 jar)를 찾아 같은 파일의 클래스를 모은다.
        val anchor = prefixes.firstOrNull()?.let { loader.getResource("$pkgPath/${it}.class") }
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.firstOrNull()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir.listFiles()?.sortedBy { it.name }?.forEach { f ->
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
    fun `P0-0 연결 지점이 컴파일된 클래스에 들어 있다`() {
        // 홈 설정 시트: ApiSettingsSection(Material 3 Compose UI)을 부른다. AndroidView/createView 래퍼는 더 이상 쓰지 않는다.
        val sheet = compiledTexts("com/kkabi/comicviewer/ui/home", "HomeSettingsSheetKt")
        assertTrue(sheet.contains("ApiSettingsSection"))
        assertFalse(sheet.contains("createView"))
        assertFalse(sheet.contains("AndroidView"))
        val section = compiledTexts(
            "com/kkabi/comicviewer/ui/home",
            "ApiSettingsSectionKt",
            "ComposableSingletons\$ApiSettingsSectionKt"
        )
        assertTrue(section.contains("com/kkabi/comicviewer/localapi/ApiSettings"))
        assertTrue(section.contains("com/kkabi/comicviewer/ui/i18n/ApiSettingsStrings"))
        assertFalse(section.contains("androidx/compose/ui/viewinterop/AndroidView"))

        // 앱 시작: onCreate에서 ApiSettings.init(this).
        val main = classText("/com/kkabi/comicviewer/MainActivity.class")
        assertTrue(main.contains("com/kkabi/comicviewer/localapi/ApiSettings"))
        assertTrue(main.contains("init"))

        // 만화 열기 3곳 + 설정 시트 버튼: CookTap.tryOpen.
        val home = classText("/com/kkabi/comicviewer/ui/home/HomeScreenKt.class")
        assertTrue(home.contains("com/kkabi/comicviewer/localapi/CookTap"))
        assertTrue(home.contains("tryOpen"))

        // 만화 추출: 요청 주소를 ApiSettings.comicPageUrl로 치환.
        val extractor = classText("/com/kkabi/comicviewer/core/ComicExtractor.class")
        assertTrue(extractor.contains("com/kkabi/comicviewer/localapi/ApiSettings"))
        assertTrue(extractor.contains("comicPageUrl"))

        // 소설 소스·주소 규칙: Referer/API base/회차 주소/안내 문구가 ApiSettings를 따른다.
        val sourceText = classText("/com/kkabi/comicviewer/core/MarumaruNovelSource.class")
        for (method in listOf("novelReferer", "novelWorkBase", "episodeBase")) {
            assertTrue("MarumaruNovelSource 연결 누락: $method", sourceText.contains(method))
        }
        val urlsText = classText("/com/kkabi/comicviewer/core/MarumaruUrls.class")
        for (method in listOf("novelChapterBase", "isNovelSiteHost", "novelLinkHint")) {
            assertTrue("MarumaruUrls 연결 누락: $method", urlsText.contains(method))
        }
    }
}
