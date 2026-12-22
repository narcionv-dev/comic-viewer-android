package com.kkabi.comicviewer.core.parser

/** 사용자 설정으로 등록한 서버 하나. 서비스 주소나 이름은 앱 코드에 두지 않는다. */
data class ConfiguredSiteSource(
    val name: String,
    val baseUrl: String,
    val enabled: Boolean = true,
    val priority: Int = 1
)

/** 파서가 실행 시점마다 현재 설정을 읽는 주입 경계. */
fun interface ConfiguredSiteSourceProvider {
    fun sources(): List<ConfiguredSiteSource>
}

/** 기본 레지스트리·헤드리스 환경용 빈 provider. 앱은 설정 저장소를 주입한다. */
object EmptyConfiguredSiteSources : ConfiguredSiteSourceProvider {
    override fun sources(): List<ConfiguredSiteSource> = emptyList()
}

/** 테스트용 동적 provider. */
class MutableConfiguredSiteSources(initial: List<ConfiguredSiteSource> = emptyList()) : ConfiguredSiteSourceProvider {
    private val lock = Any()
    private var current = initial.toList()

    override fun sources(): List<ConfiguredSiteSource> = synchronized(lock) { current.toList() }

    fun replace(sources: List<ConfiguredSiteSource>) {
        synchronized(lock) { current = sources.toList() }
    }
}
