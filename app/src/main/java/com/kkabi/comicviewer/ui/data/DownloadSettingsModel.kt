package com.kkabi.comicviewer.ui.data

import com.kkabi.comicviewer.core.download.DownloadConfig
import com.kkabi.comicviewer.ui.i18n.UiStrings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 설정 시트의 **저장 속도** 구역이 쓰는 값 규칙.
 *
 * 코어([DownloadConfig])가 범위와 기본값을 정하고, 화면은 이 객체의 규칙만 따라 슬라이더·칩을 그린다.
 * 그래서 안드로이드 없이 JVM 테스트에서 그대로 확인할 수 있다.
 *
 * - 전역 동시성: **1~8장**(기본 8) — 앱 전체에서 동시에 받는 이미지 수
 * - 호스트 동시성: **1~4장**(기본 4) — 사이트 한 곳에서 동시에 받는 이미지 수
 * - 호스트 초당 요청: **0(제한 없음) / 2 / 4 / 10회**(기본 0, 저장 범위는 0~20)
 *
 * 범위를 벗어난 값은 코어가 [DownloadConfig.normalized]로 잘라 내고, 화면도 같은 값으로 맞춰 보여 준다.
 */
object DownloadSettingsModel {

    /** 전역 동시성 범위(코어와 같은 값). */
    val GLOBAL_RANGE: IntRange =
        DownloadConfig.MIN_GLOBAL_CONCURRENCY..DownloadConfig.MAX_GLOBAL_CONCURRENCY

    /** 호스트 동시성 범위(코어와 같은 값). */
    val HOST_RANGE: IntRange =
        DownloadConfig.MIN_HOST_CONCURRENCY..DownloadConfig.MAX_HOST_CONCURRENCY

    /**
     * 초당 요청 선택 칩. 0은 "제한 없음"이다.
     * 저장된 값이 이 목록에 없으면(예전 설정·직접 저장) 가장 가까운 칩을 골라 보여 준다.
     */
    val RATE_CHOICES: List<Double> = listOf(0.0, 2.0, 4.0, 10.0)

    /** 슬라이더가 움직일 수 있는 구간. */
    fun sliderRange(range: IntRange): ClosedFloatingPointRange<Float> =
        range.first.toFloat()..range.last.toFloat()

    /** 1~8처럼 정수만 고르게 할 때의 중간 단계 수(양 끝 사이 값의 수). */
    fun sliderSteps(range: IntRange): Int = (range.last - range.first - 1).coerceAtLeast(0)

    /** 슬라이더 값(연속)을 전역 동시성 정수로 맞춘다. */
    fun toGlobalConcurrency(slider: Float): Int =
        slider.roundToInt().coerceIn(GLOBAL_RANGE)

    /** 슬라이더 값(연속)을 호스트 동시성 정수로 맞춘다. */
    fun toHostConcurrency(slider: Float): Int =
        slider.roundToInt().coerceIn(HOST_RANGE)

    /** 저장된 전역 동시성을 슬라이더 위치로. */
    fun globalSliderValue(config: DownloadConfig): Float =
        config.globalConcurrency.coerceIn(GLOBAL_RANGE).toFloat()

    /** 저장된 호스트 동시성을 슬라이더 위치로. */
    fun hostSliderValue(config: DownloadConfig): Float =
        config.hostConcurrency.coerceIn(HOST_RANGE).toFloat()

    /**
     * 저장된 초당 요청 값에 가장 가까운 칩. 같으면 더 작은 쪽(제한을 덜 거는 쪽)을 고른다.
     */
    fun rateChoice(rate: Double): Double =
        RATE_CHOICES.minWithOrNull(
            compareBy<Double> { abs(it - rate) }.thenBy { it }
        ) ?: 0.0

    /** 칩에 그릴 글자. 0이면 "제한 없음", 아니면 "초당 N회". */
    fun rateLabel(rate: Double, strings: UiStrings): String {
        val choice = rateChoice(rate)
        return if (choice <= 0.0) strings.rateNone else strings.ratePerSecond.format(choice.toInt())
    }

    /** 설정 시트 위쪽에 한 줄로 보여 줄 요약("동시 8장 · 사이트 4장 · 제한 없음"). */
    fun summary(config: DownloadConfig, strings: UiStrings): String =
        strings.downloadSummary.format(
            config.normalized().globalConcurrency,
            config.normalized().hostConcurrency,
            rateLabel(config.normalized().hostRequestsPerSecond, strings)
        )

    /** 전역 동시성만 바꾼 설정(범위는 코어가 맞춘다). */
    fun withGlobalConcurrency(config: DownloadConfig, value: Int): DownloadConfig =
        config.copy(globalConcurrency = value).normalized()

    /** 호스트 동시성만 바꾼 설정. */
    fun withHostConcurrency(config: DownloadConfig, value: Int): DownloadConfig =
        config.copy(hostConcurrency = value).normalized()

    /** 호스트 초당 요청만 바꾼 설정. */
    fun withHostRequestsPerSecond(config: DownloadConfig, value: Double): DownloadConfig =
        config.copy(hostRequestsPerSecond = value).normalized()
}
