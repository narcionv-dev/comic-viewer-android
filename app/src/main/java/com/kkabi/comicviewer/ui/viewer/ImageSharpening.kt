package com.kkabi.comicviewer.ui.viewer

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 화면 선명화(실시간 GPU 윤곽 보정) 단계.
 *
 * 만화는 선화와 말풍선 글자가 읽기의 전부라, 스캔본이 조금 흐려도 선이 서면 훨씬 편하다.
 * 그래서 원본 이미지를 다시 받거나 Bitmap을 복제하지 않고, 화면에 그릴 때 GPU 셰이더로
 * 이웃 픽셀을 보고 윤곽만 세운다([SHARPEN_SHADER]).
 *
 * [sharpness]는 0~1이며 셰이더의 `uSharpness` 유니폼으로 들어간다. 값이 클수록 보정이 세다.
 */
enum class SharpeningLevel(val sharpness: Float) {
    /** 끔. 셰이더를 아예 걸지 않아 원본 그대로(가장 가볍다). */
    OFF(0f),

    /** 약함. 은은하게 윤곽만 정돈한다. */
    WEAK(0.25f),

    /** 보통(기본). 선화와 대사 글자가 확연히 또렷해지고 노이즈는 거의 늘지 않는다. */
    NORMAL(0.5f),

    /** 강함. 저화질 스캔본에서도 선이 진하게 잡힌다. */
    STRONG(0.85f);

    companion object {

        /** 저장된 값이 없거나 알 수 없는 값일 때 쓰는 단계. */
        val DEFAULT = NORMAL

        /**
         * 저장된 문자열을 단계로 바꾼다. 모르는 값·빈 값·null은 [DEFAULT]로 본다
         * (설정 파일이 손상돼도 화면은 늘 같은 기본값으로 뜬다).
         */
        fun parse(raw: String?): SharpeningLevel {
            val name = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.name == name } ?: DEFAULT
        }
    }
}

/** 설정 시트가 단계 이름을 그 언어로 보여 준다. */
fun sharpeningLabel(level: SharpeningLevel, strings: UiStrings): String = when (level) {
    SharpeningLevel.OFF -> strings.sharpeningOff
    SharpeningLevel.WEAK -> strings.sharpeningWeak
    SharpeningLevel.NORMAL -> strings.sharpeningNormal
    SharpeningLevel.STRONG -> strings.sharpeningStrong
}

/**
 * AGSL(Android Graphics Shading Language) 선명화 셰이더.
 *
 * AMD FidelityFX CAS(Contrast Adaptive Sharpening)의 원리를 따른 언샵 마스크다.
 * 중심 픽셀과 상하좌우 4픽셀만 샘플링해 고주파 성분을 되돌려 더하되,
 * 1. 국소 휘도 범위가 작은 곳(만화의 흰 여백·단색 면)에서는 보정을 줄여 노이즈·색 번짐을 막고,
 * 2. 결과가 이웃의 최소·최대에서 8% 넘게 벗어나지 않게 잘라 링잉(테두리 번짐)을 억제한다.
 *
 * 좌표는 픽셀 단위라 기기 해상도에서 그대로 1px 이웃을 본다(확대한 화면에서는 확대 비율만큼 부드럽게).
 * 그림 밖(투명)을 샘플한 이웃은 중심색으로 대신해 이미지 가장자리에 테두리가 생기지 않게 한다.
 */
internal const val SHARPEN_SHADER: String = """
uniform shader content;
uniform float uSharpness;

float luma(float3 c) {
    return dot(c, float3(0.299, 0.587, 0.114));
}

half4 main(float2 coord) {
    float4 center = float4(content.eval(coord));
    if (center.a <= 0.0) {
        return half4(center);
    }

    float3 c = center.rgb;
    float4 up = float4(content.eval(coord + float2(0.0, -1.0)));
    float4 down = float4(content.eval(coord + float2(0.0, 1.0)));
    float4 left = float4(content.eval(coord + float2(-1.0, 0.0)));
    float4 right = float4(content.eval(coord + float2(1.0, 0.0)));

    // 그림 밖(투명)을 샘플한 이웃은 중심색으로 대신한다(가장자리 테두리 방지).
    float3 n = c + (up.rgb - c) * step(0.004, up.a);
    float3 s = c + (down.rgb - c) * step(0.004, down.a);
    float3 w = c + (left.rgb - c) * step(0.004, left.a);
    float3 e = c + (right.rgb - c) * step(0.004, right.a);

    // 4이웃 평균과의 차이(고주파)를 되돌려 더한다 — 언샵 마스크.
    float3 blur = (n + s + w + e) * 0.25;
    float3 detail = c - blur;

    // 국소 휘도 범위로 보정량을 조절한다(CAS의 적응형 강도).
    float lc = luma(c);
    float lmin = min(lc, min(min(luma(n), luma(s)), min(luma(w), luma(e))));
    float lmax = max(lc, max(max(luma(n), luma(s)), max(luma(w), luma(e))));
    float range = lmax - lmin;
    float amount = uSharpness * (0.35 + 0.65 * smoothstep(0.015, 0.09, range));

    float3 sharpened = c + detail * amount;

    // 링잉 억제: 이웃의 최소·최대에서 조금(8%)만 벗어나게 제한한다.
    float3 mn = min(c, min(min(n, s), min(w, e)));
    float3 mx = max(c, max(max(n, s), max(w, e)));
    float3 slack = (mx - mn) * 0.08;
    sharpened = clamp(sharpened, max(mn - slack, float3(0.0)), min(mx + slack, float3(1.0)));

    return half4(sharpened, center.a);
}
"""

/**
 * 단계별 [RenderEffect]를 한 번만 만들어 돌려준다.
 *
 * 리컴포지션마다 `RuntimeShader`·`RenderEffect`를 새로 만들면 GC 스파이크와 GPU 자원 낭비가 생기므로,
 * 단계별로 **프로세스 하나**씩만 만들어 [RuntimeShaderSharpening.modifiers]에 보관하고 같은 `Modifier`를
 * 재사용한다. 셰이더 컴파일이 실패한 기기에서는 `Modifier`(원본 그대로)를 보관해 매번 다시 시도하지 않는다.
 *
 * Android 13(API 33) 미만이거나 단계가 [SharpeningLevel.OFF]면 아무것도 걸지 않는다 — 예외 없이 원본 표시.
 * 화면 밖 항목까지 셰이더를 걸지 않도록, 걸리는 자리는 이미지 한 장의 `graphicsLayer`다.
 */
fun sharpeningModifier(level: SharpeningLevel): Modifier {
    if (level == SharpeningLevel.OFF) return Modifier
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return Modifier
    return RuntimeShaderSharpening.modifierFor(level)
}

/**
 * API 33+ 전용 구현. [sharpeningModifier]가 버전을 확인한 뒤에만 이 객체를 부르므로,
 * Android 13 미만 기기에서는 `RuntimeShader`/`RenderEffect` 클래스를 아예 건드리지 않는다.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object RuntimeShaderSharpening {

    /** 셰이더가 받는 content 셰이더의 유니폼 이름. */
    private const val CONTENT_UNIFORM = "content"

    /** 강도 유니폼 이름([SHARPEN_SHADER]). */
    private const val SHARPNESS_UNIFORM = "uSharpness"

    /** 단계별로 만든 `Modifier`(안에 RenderEffect가 하나씩 들어 있다). */
    private val modifiers = HashMap<SharpeningLevel, Modifier>()

    /**
     * 만든 셰이더를 계속 붙잡아 둔다. RenderEffect는 네이티브 셰이더를 참조하지만,
     * 자바 쪽 `RuntimeShader`가 정리되며 유니폼 버퍼까지 사라지는 일이 없도록 같은 수명으로 둔다.
     */
    private val shaders = HashMap<SharpeningLevel, RuntimeShader>()

    fun modifierFor(level: SharpeningLevel): Modifier {
        modifiers[level]?.let { return it }
        val modifier = createEffect(level)?.let { effect ->
            Modifier.graphicsLayer { renderEffect = effect.asComposeRenderEffect() }
        } ?: Modifier
        modifiers[level] = modifier
        return modifier
    }

    /** 셰이더를 컴파일해 RenderEffect를 만든다. 실패하면 null(원본 그대로 그린다). */
    private fun createEffect(level: SharpeningLevel): RenderEffect? = runCatching {
        val shader = RuntimeShader(SHARPEN_SHADER)
        shader.setFloatUniform(SHARPNESS_UNIFORM, level.sharpness)
        shaders[level] = shader
        RenderEffect.createRuntimeShaderEffect(shader, CONTENT_UNIFORM)
    }.getOrNull()
}
