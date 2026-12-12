package com.kkabi.comicviewer.core.download

import android.content.Context
import android.content.SharedPreferences

/**
 * 다운로드 동시성·속도 설정.
 *
 * 값은 엔진이 요청을 시작할 때마다 읽는다. 그래서 설정을 바꾸면 **다음 요청부터** 적용되고,
 * 이미 받고 있는 화는 그대로 끝난다(중간에 세마포어를 바꿔 진행 중 저장을 깨지 않는다).
 *
 * 범위를 벗어난 값은 [normalized]가 잘라 낸다. 화면(까바)의 설정 UI는 아래 범위로 슬라이더를 만들면 된다.
 *
 * | 설정 | 키 | 범위 | 기본 | 뜻 |
 * | --- | --- | --- | --- | --- |
 * | 전역 동시성 | `download_global_concurrency` | 1~8 | 8 | 앱 전체에서 동시에 받는 이미지 장수 |
 * | 호스트 동시성 | `download_host_concurrency` | 1~4 | 4 | 같은 사이트에서 동시에 받는 장수(소스가 더 작은 값을 쓰면 그 값) |
 * | 호스트 초당 요청 | `download_host_per_second` | 0~20 (0=사이트 기본값) | 0 | 같은 사이트에 1초에 보내는 요청 수 상한 |
 */
data class DownloadConfig(
    /** 앱 전체 동시 이미지 요청 수(1~8). */
    val globalConcurrency: Int = DEFAULT_GLOBAL_CONCURRENCY,
    /** 호스트 하나의 동시 이미지 요청 수(1~4). */
    val hostConcurrency: Int = DEFAULT_HOST_CONCURRENCY,
    /** 호스트 하나의 초당 요청 수(0이면 사이트 소스가 정한 값만 쓴다, 최대 20). */
    val hostRequestsPerSecond: Double = DEFAULT_HOST_REQUESTS_PER_SECOND
) {

    /** 범위를 벗어난 값을 잘라 낸 사본. */
    fun normalized(): DownloadConfig = DownloadConfig(
        globalConcurrency = globalConcurrency.coerceIn(MIN_GLOBAL_CONCURRENCY, MAX_GLOBAL_CONCURRENCY),
        hostConcurrency = hostConcurrency.coerceIn(MIN_HOST_CONCURRENCY, MAX_HOST_CONCURRENCY),
        hostRequestsPerSecond = hostRequestsPerSecond.coerceIn(0.0, MAX_HOST_REQUESTS_PER_SECOND)
    )

    /** 호스트별 최소 요청 간격(밀리초). 초당 상한이 0이면 0(간격 없음). */
    fun hostIntervalMillis(): Long =
        if (hostRequestsPerSecond <= 0.0) 0L
        else (1000.0 / hostRequestsPerSecond).toLong().coerceAtLeast(0L)

    companion object {
        const val MIN_GLOBAL_CONCURRENCY = 1
        const val MAX_GLOBAL_CONCURRENCY = 8
        const val MIN_HOST_CONCURRENCY = 1
        const val MAX_HOST_CONCURRENCY = 4
        const val MAX_HOST_REQUESTS_PER_SECOND = 20.0

        const val DEFAULT_GLOBAL_CONCURRENCY = 8
        const val DEFAULT_HOST_CONCURRENCY = 4
        const val DEFAULT_HOST_REQUESTS_PER_SECOND = 0.0

        /** 기본 설정(전역 8 · 호스트 4 · 초당 제한 없음). */
        val DEFAULT: DownloadConfig = DownloadConfig()
    }
}

/** 지금 설정을 알려 주는 통로. 엔진은 요청마다 이 값을 읽는다. */
fun interface DownloadConfigProvider {

    fun current(): DownloadConfig

    companion object {
        /** 늘 기본 설정을 돌려주는 공급자(테스트·기본값). */
        val Default: DownloadConfigProvider = DownloadConfigProvider { DownloadConfig.DEFAULT }
    }
}

/**
 * 메모리에만 두는 설정 공급자. 앱([com.kkabi.comicviewer.download.DownloadCenter])과 테스트가 쓴다.
 *
 * [onChange]로 저장(SharedPreferences)을 함께 처리할 수 있다.
 */
class MutableDownloadConfig(
    initial: DownloadConfig = DownloadConfig.DEFAULT,
    private val onChange: ((DownloadConfig) -> Unit)? = null
) : DownloadConfigProvider {

    @Volatile
    private var value: DownloadConfig = initial.normalized()

    override fun current(): DownloadConfig = value

    /** 설정을 바꾼다(범위를 벗어난 값은 잘라 낸다). 바뀐 값을 돌려준다. */
    fun update(config: DownloadConfig): DownloadConfig {
        val next = config.normalized()
        value = next
        onChange?.invoke(next)
        return next
    }

    /** 일부 값만 바꾼다. null인 항목은 그대로 둔다. */
    fun update(
        globalConcurrency: Int? = null,
        hostConcurrency: Int? = null,
        hostRequestsPerSecond: Double? = null
    ): DownloadConfig = update(
        value.copy(
            globalConcurrency = globalConcurrency ?: value.globalConcurrency,
            hostConcurrency = hostConcurrency ?: value.hostConcurrency,
            hostRequestsPerSecond = hostRequestsPerSecond ?: value.hostRequestsPerSecond
        )
    )
}

/**
 * 설정을 SharedPreferences(`kkabi_download`)에 저장하고 읽는다.
 *
 * 키와 범위는 [DownloadConfig]의 표와 같다. 화면(까바)의 설정 시트는
 * [KEY_GLOBAL_CONCURRENCY]·[KEY_HOST_CONCURRENCY]·[KEY_HOST_PER_SECOND]를 직접 쓰거나,
 * [com.kkabi.comicviewer.download.DownloadCenter.updateDownloadSettings]를 부르면 된다.
 */
class DownloadSettingsStore private constructor(private val prefs: SharedPreferences) : DownloadConfigProvider {

    override fun current(): DownloadConfig = DownloadConfig(
        globalConcurrency = prefs.getInt(KEY_GLOBAL_CONCURRENCY, DownloadConfig.DEFAULT_GLOBAL_CONCURRENCY),
        hostConcurrency = prefs.getInt(KEY_HOST_CONCURRENCY, DownloadConfig.DEFAULT_HOST_CONCURRENCY),
        hostRequestsPerSecond = prefs.getFloat(
            KEY_HOST_PER_SECOND,
            DownloadConfig.DEFAULT_HOST_REQUESTS_PER_SECOND.toFloat()
        ).toDouble()
    ).normalized()

    /** 설정을 저장한다(범위를 벗어난 값은 잘라서 저장). */
    fun save(config: DownloadConfig): DownloadConfig {
        val next = config.normalized()
        prefs.edit()
            .putInt(KEY_GLOBAL_CONCURRENCY, next.globalConcurrency)
            .putInt(KEY_HOST_CONCURRENCY, next.hostConcurrency)
            .putFloat(KEY_HOST_PER_SECOND, next.hostRequestsPerSecond.toFloat())
            .apply()
        return next
    }

    companion object {
        /** 설정을 담는 SharedPreferences 이름. */
        const val PREFS_NAME = "kkabi_download"

        /** 전역 동시성(1~8, 기본 8). */
        const val KEY_GLOBAL_CONCURRENCY = "download_global_concurrency"

        /** 호스트 동시성(1~4, 기본 4). */
        const val KEY_HOST_CONCURRENCY = "download_host_concurrency"

        /** 호스트 초당 요청 수(0~20, 0=사이트 기본값). */
        const val KEY_HOST_PER_SECOND = "download_host_per_second"

        /** 앱 컨텍스트로 만든다(Activity를 들고 있지 않는다). */
        fun get(context: Context): DownloadSettingsStore =
            DownloadSettingsStore(context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE))
    }
}
