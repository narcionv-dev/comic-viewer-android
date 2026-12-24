package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.LocalHttpServer
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** P1 파서 테스트 공용 도우미·실측 픽스처(2026-12-21 `kmana10.net/detail/1/252` · `cookmana.com/detail/1836471`). */
internal object ParserTestSupport {

    fun client(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    /** 재시도 대기를 기록하되 실제로는 쉬지 않는 [OkHttpPageFetcher]. */
    fun fetcher(
        client: OkHttpClient = client(),
        waits: MutableList<Long>? = null
    ): OkHttpPageFetcher = OkHttpPageFetcher(
        client = client,
        sleeper = { millis -> waits?.add(millis) }
    )

    fun origins(server: LocalHttpServer): MutableSiteOrigins = MutableSiteOrigins(
        mapOf(
            SiteIds.COOKMANA to server.baseUrl,
            SiteIds.KMANA to server.baseUrl,
            SiteIds.MARUMARU to server.baseUrl
        )
    )

    fun registry(
        server: LocalHttpServer,
        origins: MutableSiteOrigins = origins(server),
        fetcher: PageFetcher = fetcher(),
        dom: DynamicDomCollector? = null,
        configCache: SiteConfigCache = SiteConfigCache()
    ): SiteParserRegistry = SiteParserRegistry.create(
        origins = origins,
        fetcher = fetcher,
        dom = dom,
        configCache = configCache
    )

    /** kmana10.net `/js/config.js` 실측(2026-12-21). 주석 처리된 dnsSrc2 줄이 섞여 있다. */
    const val CONFIG_JS_KMANA = """// toon detail img
export const dnsSrc = "//www.11angle.net/"; //"http://variHk10.11toon.com";
export const dnsSrc2 = "//www.pl3040.com/";
export const dnsSrc3 = "//www.pl4050.com/";
// export const dnsSrc2 = "//www.pl4050.com/";
// toon detail img replace
// export const replaceSrc = ["http://11toon5.com"];
export const replaceSrc = ["//11toon5.com"];
// site_name
// export const siteName = "cookmana";
export const siteName = "kmana";
export const pageSize = 100;
export const uploadFolder = "kmana";"""

    /** cookmana.com `/js/config.js` 실측(2026-12-21) — dnsSrc만 http다. */
    const val CONFIG_JS_COOK = """// toon detail img
export const dnsSrc = "http://www.11angle.net/"; //"http://variHk10.11toon.com";

export const dnsSrc2 = "//www.pl3040.com/";
export const dnsSrc3 = "//www.pl4050.com/";
"""

    /** cookmana.com `GET /api/detail/1836471` 실측 응답(2026-12-21). urls 끝에 쉼표가 있다. */
    const val COOK_API_JSON = """{"code":200,"msg":"success","data":{"id":"1836471","commCount":"1","folder":"07","folder2":"07","folder3":"\/07\/37925\/1836471","likes":[],"next":null,"parentId":"37925","parentTitle":"\uc624\ud06c\uc758 \uc220\uc794\uc5d0 \ucd95\ubcf5\uc744","prev":"1836424","title":"\uc624\ud06c\uc758 \uc220\uc794\uc5d0 \ucd95\ubcf5\uc744 13\ud654","urls":"153044_e82f5b260feb.jpg,153045_7db5b940d389.jpg,153045_fa1bd087f5a9.jpg,"}}"""

    /** cookmana.com `GET /api/detail/1836471` 실측 응답(2026-12-24, 10장). */
    const val COOK_API_JSON_10 = """{"code":200,"msg":"success","data":{"id":"1836471","commCount":"1","folder":"07","folder2":"07","folder3":"\/07\/37925\/1836471","likes":[],"next":"1836567","parentId":"37925","parentTitle":"\uc624\ud06c\uc758 \uc220\uc794\uc5d0 \ucd95\ubcf5\uc744","prev":"1836424","title":"\uc624\ud06c\uc758 \uc220\uc794\uc5d0 \ucd95\ubcf5\uc744 13\ud654","urls":"153044_e82f5b260feb.jpg,153045_7db5b940d389.jpg,153045_fa1bd087f5a9.jpg,153045_d5f7f7dac005.jpg,153046_33acf9acd399.jpg,153046_bb70359a5301.jpg,153046_212f52130720.jpg,153046_1c4fd5608008.jpg,153047_493d877b2769.jpg,153047_d607c387bcc6.jpg"}}"""

    /**
     * cookmana.com `/detail/1836471` 실측 HTML(2026-12-24)의 최소 픽스처.
     *
     * `const urls` 임베드 없이 `/js/detail-images.js`로 클라이언트 로딩하는 상세 페이지이고,
     * 화면에는 UI 아이콘·광고 배너 13장만 있다(광고 문구·alt는 뺀 구조만 옮겼다).
     */
    const val COOK_PAGE_CLIENT_LOADED = """<!DOCTYPE html>
<html lang="ko"><head><title>오크의 술잔에 축복을 13화 - 쿡마나</title>
<script>
    import("/js/detail-images.js").catch(error => console.debug("Early chapter loading unavailable.", error.message));
</script></head>
<body>
<img src="/image/icon-full-screen.png" alt="" />
<img src="//wwwimageup.angle777899.com/other/atoona/Group%208774.jpg" alt="">
<img src="//wwwimageup.angle777899.com/other/atoona/290x125(GIF)EUROSTAR.gif" alt="">
<img src="//wwwimageup.angle777899.com/other/atoona/290x125-Bet38.gif" alt="">
<img src="//wwwimageup.angle777899.com/other/atoona/290x125(GIF).gif" alt="">
<img src="//wwwimageup.angle777899.com/other/atoona/%EB%9E%9C%EB%93%9C-290x125-7943.gif" alt="">
<img src="//wwwimageup.angle777899.com/other/atoona/%EB%A6%AC%EC%98%A4_290x125.gif" alt="">
<img src="//wwwimageup.angle777899.com/other/atoona/%EC%84%B8%EB%82%98_290x125.gif" alt="">
<img src="//wwwimageup.angle777899.com/other/atoona/%EC%95%84%EB%B2%A4_290x125.gif" alt="">
<img src="//wwwimageup.live-008.com/other/wx_app_admin/166866924443482.png" alt="">
<img src="//wwwimageup.live-008.com/other/wx_app_admin/166866934642961.png" alt="">
<img src="/image/icon-report-warn.png" alt="" />
<img src="/image/icon-cancel-gray.png" alt="" />
<script type="module" src="/js/detail.js?v=1796786168"></script>
</body></html>"""

    /** kmana10.net `/detail/1/252` 실측 HTML(2026-12-24)의 핵심 스크립트 부분 — urls 30장. */
    const val KMANA_PAGE_HTML_30 = """<!DOCTYPE html>
<html lang="ko"><head><title>열혈강호 488화 - K만화</title></head>
<body>
<script>
    const id = "252";
    const parentId = "1";
    const parentTitle = "열혈강호";
    const folder = "";
    const folder2 = "03";
    const urls = "gangho/1475296885164/1475296885164.jpg,gangho/1475296885164/1475296895514.jpg,gangho/1475296885164/1475296905837.jpg,gangho/1475296885164/1475296916211.jpg,gangho/1475296885164/1475296926539.jpg,gangho/1475296885164/1475296936851.jpg,gangho/1475296885164/1475296947286.jpg,gangho/1475296885164/1475296957584.jpg,gangho/1475296885164/1475296967919.jpg,gangho/1475296885164/1475296978309.jpg,gangho/1475296885164/1475296988677.jpg,gangho/1475296885164/1475296999099.jpg,gangho/1475296885164/1475297009538.jpg,gangho/1475296885164/1475297019849.jpg,gangho/1475296885164/1475297030256.jpg,gangho/1475296885164/1475297040675.jpg,gangho/1475296885164/1475297051067.jpg,gangho/1475296885164/1475297061458.jpg,gangho/1475296885164/1475297071973.jpg,gangho/1475296885164/1475297082316.jpg,gangho/1475296885164/1475297092629.jpg,gangho/1475296885164/1475297103081.jpg,gangho/1475296885164/1475297113513.jpg,gangho/1475296885164/1475297123934.jpg,gangho/1475296885164/1475297134408.jpg,gangho/1475296885164/1475297144798.jpg,gangho/1475296885164/1475297155190.jpg,gangho/1475296885164/1475297165517.jpg,gangho/1475296885164/1475297175939.jpg,gangho/1475296885164/1475297186353.jpg";
    const toonTitle = "열혈강호 488화";
</script>
</body></html>"""

    /** kmana10.net `/detail/1/252` 실측 HTML의 핵심 스크립트 부분(2026-12-21). */
    const val KMANA_PAGE_HTML = """<!DOCTYPE html>
<html lang="ko"><head><title>열혈강호 488화 - K만화</title></head>
<body>
<a class="mDetailRouteSwitch prev " href="javascript:;" data-id="251">
<a class="mDetailRouteSwitch next " href="javascript:;" data-id="253">
<script>
    const id = "252";
    const parentId = "1";
    const parentTitle = "열혈강호";
    const folder = "";
    const folder2 = "03";
    const urls = "gangho/1475296885164/1475296885164.jpg,gangho/1475296885164/1475296895514.jpg,gangho/1475296885164/1475296905837.jpg";
    const toonTitle = "열혈강호 488화";
</script>
<script src="/webtoon/myJs/detail.js?v=20261208-reading-history" type="module"></script>
</body></html>"""

    /** 쿡마나 구형/스크립트형 페이지 픽스처(folder2 경로). */
    const val COOK_PAGE_FOLDER2 = """<html><head><title>쿡마나</title></head><body>
<script>
const id = "555"; const parentId = "999"; const parentTitle = "테스트 작품";
const folder = ""; const folder2 = "03/extra";
const urls = "a/001.jpg,a/002.jpg";
const toonTitle = "테스트 5화";
</script></body></html>"""

    /** kmana 구형 folder 경로 페이지 픽스처. */
    const val KMANA_PAGE_FOLDER = """<html><head><title>kmana</title></head><body>
<script>
const id = "10"; const parentId = "7"; const parentTitle = "폴더 작품";
const folder = "f1"; const folder2 = "";
const urls = "001.jpg,002.jpg";
const toonTitle = "폴더 10화";
</script></body></html>"""
}
