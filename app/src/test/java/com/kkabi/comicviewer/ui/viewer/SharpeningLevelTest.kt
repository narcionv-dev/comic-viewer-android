package com.kkabi.comicviewer.ui.viewer

import androidx.compose.ui.Modifier
import com.kkabi.comicviewer.ui.i18n.ChineseStrings
import com.kkabi.comicviewer.ui.i18n.EnglishStrings
import com.kkabi.comicviewer.ui.i18n.KoreanStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 화면 선명화 단계와 AGSL 셰이더의 계약을 고정한다.
 *
 * - 저장된 문자열 → 단계 해석(모르는 값은 보통)
 * - 단계별 강도(끔 0 · 약함 < 보통 < 강함, 모두 0~1)
 * - 세 언어의 설정 문구
 * - 셰이더가 `content` 셰이더와 강도 유니폼을 받는 언샵 마스크인지(문법이 아니라 계약만 확인)
 * - Android 13(API 33) 미만에서 아무 효과도 걸지 않고 원본을 그대로 쓰는지
 */
class SharpeningLevelTest {

    @Test
    fun `기본 단계는 보통이다`() {
        assertEquals(SharpeningLevel.NORMAL, SharpeningLevel.DEFAULT)
    }

    @Test
    fun `저장된 값이 없으면 보통으로 시작한다`() {
        assertEquals(SharpeningLevel.NORMAL, SharpeningLevel.parse(null))
    }

    @Test
    fun `네 단계 이름을 그대로 읽는다`() {
        SharpeningLevel.entries.forEach { level ->
            assertEquals(level, SharpeningLevel.parse(level.name))
        }
    }

    @Test
    fun `앞뒤 공백이나 소문자가 섞여도 읽는다`() {
        assertEquals(SharpeningLevel.OFF, SharpeningLevel.parse(" off "))
        assertEquals(SharpeningLevel.STRONG, SharpeningLevel.parse("strong"))
    }

    @Test
    fun `알 수 없는 값이나 빈 값은 보통으로 본다`() {
        assertEquals(SharpeningLevel.NORMAL, SharpeningLevel.parse(""))
        assertEquals(SharpeningLevel.NORMAL, SharpeningLevel.parse("   "))
        assertEquals(SharpeningLevel.NORMAL, SharpeningLevel.parse("VERY_STRONG"))
        assertEquals(SharpeningLevel.NORMAL, SharpeningLevel.parse("0"))
    }

    @Test
    fun `강도는 단계 순서대로 세지고 모두 0과 1 사이에 있다`() {
        assertEquals(0f, SharpeningLevel.OFF.sharpness, 0f)
        assertTrue(SharpeningLevel.WEAK.sharpness < SharpeningLevel.NORMAL.sharpness)
        assertTrue(SharpeningLevel.NORMAL.sharpness < SharpeningLevel.STRONG.sharpness)
        SharpeningLevel.entries.forEach { level ->
            assertTrue(
                "${level.name} 강도는 0~1이어야 해요",
                level.sharpness >= 0f && level.sharpness <= 1f
            )
        }
    }

    @Test
    fun `세 언어 모두 선명화 문구가 있고 네 단계가 서로 다르게 보인다`() {
        listOf(KoreanStrings, EnglishStrings, ChineseStrings).forEach { strings ->
            assertTrue(strings.imageSharpening.isNotBlank())
            assertTrue(strings.sharpeningHint.isNotBlank())
            val labels = SharpeningLevel.entries.map { sharpeningLabel(it, strings) }
            assertTrue(labels.all { it.isNotBlank() })
            assertEquals("단계마다 다른 이름이어야 해요: $labels", 4, labels.toSet().size)
        }
    }

    @Test
    fun `셰이더는 content 셰이더와 강도 유니폼을 받는 언샵 마스크다`() {
        assertTrue(SHARPEN_SHADER.contains("uniform shader content;"))
        assertTrue(SHARPEN_SHADER.contains("uniform float uSharpness;"))
        assertTrue(SHARPEN_SHADER.contains("half4 main("))
        // 중심 + 상하좌우 4이웃만 샘플링한다(비용이 큰 다중 패스 없음).
        assertTrue(SHARPEN_SHADER.contains("content.eval(coord)"))
        assertTrue(SHARPEN_SHADER.contains("float2(0.0, -1.0)"))
        assertTrue(SHARPEN_SHADER.contains("float2(1.0, 0.0)"))
        // 링잉 억제용 제한이 들어 있다.
        assertTrue(SHARPEN_SHADER.contains("clamp(sharpened"))
        assertNotNull(SHARPEN_SHADER)
    }

    @Test
    fun `API 33 미만에서는 어떤 단계도 효과를 걸지 않는다`() {
        // 단위 테스트 JVM의 Build.VERSION.SDK_INT는 0이라 API 33 미만 경로를 탄다.
        // 그때는 예외 없이 원본 그대로(빈 Modifier)여야 한다.
        SharpeningLevel.entries.forEach { level ->
            assertTrue(
                "${level.name}은 API 33 미만에서 원본 그대로여야 해요",
                sharpeningModifier(level) === Modifier
            )
        }
    }
}
