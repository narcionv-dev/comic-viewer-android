package com.kkabi.comicviewer.ui.data

import com.kkabi.comicviewer.core.download.DownloadConfig
import com.kkabi.comicviewer.ui.i18n.EnglishStrings
import com.kkabi.comicviewer.ui.i18n.KoreanStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 설정 시트의 **저장 속도** 구역 값 규칙([DownloadSettingsModel]).
 *
 * 코어([DownloadConfig])의 범위·기본값을 화면이 어떻게 슬라이더·칩으로 옮기는지,
 * 범위를 벗어난 값이 어떻게 잘리는지, 저장된 초당 요청이 어느 칩으로 보이는지를 확인한다.
 * (슬라이더·칩 컴포즈 자체는 에뮬레이터가 없어 확인하지 못하고, 여기서 값 규칙만 고정한다.)
 */
class DownloadSettingsModelTest {

    @Test
    fun `범위와 단계 수는 코어 설정과 같다`() {
        assertEquals(1..8, DownloadSettingsModel.GLOBAL_RANGE)
        assertEquals(1..4, DownloadSettingsModel.HOST_RANGE)
        // 1~8은 양 끝 사이 값이 6개, 1~4는 2개다.
        assertEquals(6, DownloadSettingsModel.sliderSteps(DownloadSettingsModel.GLOBAL_RANGE))
        assertEquals(2, DownloadSettingsModel.sliderSteps(DownloadSettingsModel.HOST_RANGE))
        assertEquals(1f..8f, DownloadSettingsModel.sliderRange(DownloadSettingsModel.GLOBAL_RANGE))
    }

    @Test
    fun `기본값은 전역 8 호스트 4 제한 없음이다`() {
        assertEquals(8, DownloadConfig.DEFAULT.globalConcurrency)
        assertEquals(4, DownloadConfig.DEFAULT.hostConcurrency)
        assertEquals(0.0, DownloadConfig.DEFAULT.hostRequestsPerSecond, 0.0001)
    }

    @Test
    fun `슬라이더 값을 반올림해 정수로 만들고 범위를 넘기지 않는다`() {
        assertEquals(1, DownloadSettingsModel.toGlobalConcurrency(1.2f))
        assertEquals(4, DownloadSettingsModel.toGlobalConcurrency(3.6f))
        assertEquals(1, DownloadSettingsModel.toGlobalConcurrency(0f))
        assertEquals(8, DownloadSettingsModel.toGlobalConcurrency(99f))
        assertEquals(1, DownloadSettingsModel.toHostConcurrency(-5f))
        assertEquals(4, DownloadSettingsModel.toHostConcurrency(9f))
    }

    @Test
    fun `저장된 동시성에서 슬라이더 위치를 되돌린다`() {
        val config = DownloadConfig(globalConcurrency = 5, hostConcurrency = 2)
        assertEquals(5f, DownloadSettingsModel.globalSliderValue(config), 0.0001f)
        assertEquals(2f, DownloadSettingsModel.hostSliderValue(config), 0.0001f)
        // 범위를 벗어난 저장 값도 양 끝으로 맞춰 보여 준다.
        assertEquals(8f, DownloadSettingsModel.globalSliderValue(config.copy(globalConcurrency = 40)), 0.0001f)
    }

    @Test
    fun `저장된 초당 요청은 가장 가까운 칩으로 보이고 같으면 작은 쪽을 고른다`() {
        assertEquals(0.0, DownloadSettingsModel.rateChoice(0.0), 0.0001)
        assertEquals(2.0, DownloadSettingsModel.rateChoice(2.4), 0.0001)
        assertEquals(4.0, DownloadSettingsModel.rateChoice(3.1), 0.0001)
        // 3.0은 2와 4에서 같은 거리 — 제한을 덜 거는 쪽(2)을 보여 준다.
        assertEquals(2.0, DownloadSettingsModel.rateChoice(3.0), 0.0001)
        // 저장 범위(0~20)의 양 끝도 목록 안으로 들어온다.
        assertEquals(0.0, DownloadSettingsModel.rateChoice(-1.0), 0.0001)
        assertEquals(10.0, DownloadSettingsModel.rateChoice(20.0), 0.0001)
    }

    @Test
    fun `칩 글자는 제한 없음과 초당 N회다`() {
        assertEquals("제한 없음", DownloadSettingsModel.rateLabel(0.0, KoreanStrings))
        assertEquals("초당 2회", DownloadSettingsModel.rateLabel(2.0, KoreanStrings))
        assertEquals("초당 10회", DownloadSettingsModel.rateLabel(10.0, KoreanStrings))
        // 저장된 값이 목록에 없어도 가장 가까운 칩 글자로 보여 준다.
        assertEquals("초당 4회", DownloadSettingsModel.rateLabel(4.6, KoreanStrings))
    }

    @Test
    fun `요약은 세 값을 한 줄로 쓴다`() {
        assertEquals(
            "동시 8장 · 사이트 4장 · 제한 없음",
            DownloadSettingsModel.summary(DownloadConfig.DEFAULT, KoreanStrings)
        )
        assertEquals(
            "동시 3장 · 사이트 2장 · 초당 4회",
            DownloadSettingsModel.summary(
                DownloadConfig(globalConcurrency = 3, hostConcurrency = 2, hostRequestsPerSecond = 4.0),
                KoreanStrings
            )
        )
    }

    @Test
    fun `바꾼 값은 범위 안으로 잘린다`() {
        val global = DownloadSettingsModel.withGlobalConcurrency(DownloadConfig.DEFAULT, 12)
        assertEquals(8, global.globalConcurrency)

        val host = DownloadSettingsModel.withHostConcurrency(DownloadConfig.DEFAULT, 0)
        assertEquals(1, host.hostConcurrency)

        // 칩은 0·2·4·10만 고르지만 저장 범위는 0~20이다(값 자체는 그대로 둔다).
        val rate = DownloadSettingsModel.withHostRequestsPerSecond(DownloadConfig.DEFAULT, 3.0)
        assertEquals(3.0, rate.hostRequestsPerSecond, 0.0001)
        // 저장 범위의 위 끝(20회)을 넘는 값은 코어가 잘라 낸다.
        assertEquals(20.0, DownloadSettingsModel.withHostRequestsPerSecond(DownloadConfig.DEFAULT, 25.0)
            .hostRequestsPerSecond, 0.0001)
    }

    @Test
    fun `새 문구는 한국어 기본값이 비어 있지 않고 다른 언어도 그대로 쓴다`() {
        assertTrue(KoreanStrings.downloadSpeed.isNotBlank())
        assertEquals("저장 속도", KoreanStrings.downloadSpeed)
        assertEquals(KoreanStrings.downloadSpeed, EnglishStrings.downloadSpeed)
        assertEquals(KoreanStrings.needsBrowserTitle, EnglishStrings.needsBrowserTitle)
        assertEquals(KoreanStrings.needsBrowserOpen, EnglishStrings.needsBrowserOpen)
    }
}
