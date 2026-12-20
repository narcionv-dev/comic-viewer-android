package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.localapi.ApiSettings

/** P1 파서 식별자 상수. */
object SiteIds {
    const val COOKMANA = "cookmana"
    const val KMANA = "kmana"
    const val MARUMARU = "marumaru"

    const val TARGET_COOK = "comic_cook_page_origin"
    const val TARGET_K = "comic_k_page_origin"
    const val TARGET_SITE = "novel_site_origin"
}

/**
 * 파서가 쓸 사이트 origin을 호출 시점에 읽는 통로.
 *
 * 기본 구현 [ApiSettingsOrigins]은 `ApiSettings`의 정적 origin(`Target.origin`, `volatile`)을 그대로 읽는다.
 * 그래서 설정에서 주소를 바꾸면 다음 호출부터 바로 새 도메인을 쓴다. 단위 테스트는 [MutableSiteOrigins]로
 * `LocalHttpServer` 주소를 넣는다.
 */
fun interface SiteOriginSource {
    /** [parserId]의 지금 설정 origin(끝 슬래시 없음). 모르면 빈 문자열. */
    fun originFor(parserId: String): String
}

/** `ApiSettings`의 주소 4개(중 3개)를 읽는 기본 구현. */
object ApiSettingsOrigins : SiteOriginSource {
    override fun originFor(parserId: String): String = when (parserId) {
        SiteIds.COOKMANA -> ApiSettings.cookOrigin()
        SiteIds.KMANA -> ApiSettings.kmanaOrigin()
        SiteIds.MARUMARU -> ApiSettings.marumaruOrigin()
        else -> ""
    }.trimEnd('/')
}

/** 테스트·진단용으로 origin을 바꿔 끼우는 구현. */
class MutableSiteOrigins(initial: Map<String, String> = emptyMap()) : SiteOriginSource {
    private val lock = Any()
    private val values = LinkedHashMap<String, String>().apply {
        for ((key, value) in initial) put(key, value.trimEnd('/'))
    }

    override fun originFor(parserId: String): String = synchronized(lock) { values[parserId].orEmpty() }

    fun set(parserId: String, origin: String) {
        synchronized(lock) { values[parserId] = origin.trimEnd('/') }
    }
}
