package com.kkabi.comicviewer.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.ui.viewer.ReaderMode

/**
 * material-icons-core에 없는 아이콘을 직접 그린다.
 *
 * 아이콘은 [androidx.compose.material3.Icon]이 tint로 칠하므로 선 색은 검정으로 두고 모양만 잡는다.
 */
object AppGlyphs {

    /** 아래로 내려받는 화살표(저장). 상단 바 저장 칩과 빈 보관함 안내에 쓴다. */
    val Download: ImageVector by lazy {
        ImageVector.Builder(
            name = "Download",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 3.5f)
                lineTo(12f, 14.5f)
                moveTo(7.5f, 10f)
                lineTo(12f, 14.5f)
                lineTo(16.5f, 10f)
                moveTo(5f, 18.5f)
                lineTo(19f, 18.5f)
            }
        }.build()
    }
}

/**
 * 읽기 모드를 한눈에 알아보는 작은 도해.
 *
 * 글자만으로는 "가로 2장"과 "반반"이 헷갈리므로, 페이지가 놓이는 모양을 직접 그린다.
 * - 세로 웹툰: 위아래로 이어진 두 칸
 * - 가로 1장: 한 장
 * - 가로 2장: 나란한 두 장
 * - 반반: 한 장을 점선으로 반 갈라 놓은 모양
 */
@Composable
fun ModeGlyph(
    mode: ReaderMode,
    modifier: Modifier = Modifier,
    tint: Color = MaterialTheme.colorScheme.primary
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val stroke = (size.minDimension * 0.075f).coerceAtLeast(1.2f)
        val gap = w * 0.10f
        when (mode) {
            ReaderMode.WEBTOON -> {
                val cellH = (h - gap) / 2f
                page(Offset(0f, 0f), Size(w, cellH), tint, stroke)
                page(Offset(0f, cellH + gap), Size(w, cellH), tint, stroke)
            }

            ReaderMode.SINGLE -> page(Offset(0f, 0f), Size(w, h), tint, stroke)

            ReaderMode.DOUBLE -> {
                val cellW = (w - gap) / 2f
                page(Offset(0f, 0f), Size(cellW, h), tint, stroke)
                page(Offset(cellW + gap, 0f), Size(cellW, h), tint, stroke)
            }

            ReaderMode.SPLIT -> {
                page(Offset(0f, 0f), Size(w, h), tint, stroke)
                drawLine(
                    color = tint.copy(alpha = 0.75f),
                    start = Offset(w / 2f, h * 0.08f),
                    end = Offset(w / 2f, h * 0.92f),
                    strokeWidth = stroke,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(stroke * 2.2f, stroke * 1.8f))
                )
            }
        }
    }
}

private fun DrawScope.page(
    topLeft: Offset,
    size: Size,
    color: Color,
    strokeWidth: Float
) {
    drawRoundRect(
        color = color,
        topLeft = topLeft,
        size = size,
        cornerRadius = CornerRadius(size.minDimension * 0.14f),
        style = Stroke(width = strokeWidth)
    )
}

/**
 * 테마 선택지의 색 견본. 고른 테마의 종이빛·잉크빛을 그대로 보여 준다.
 */
@Composable
fun ThemeSwatch(
    light: Color,
    dark: Color,
    split: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        if (split) {
            drawCircle(color = light, radius = radius, center = center)
            // 반만 어둡게 칠해 "시스템"을 나타낸다.
            drawArc(
                color = dark,
                startAngle = 90f,
                sweepAngle = 180f,
                useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2f, radius * 2f)
            )
        } else {
            drawCircle(color = light, radius = radius, center = center)
        }
        drawCircle(
            color = Color.White.copy(alpha = 0.28f),
            radius = radius - 0.5f.dp.toPx(),
            center = center,
            style = Stroke(width = 1f.dp.toPx())
        )
    }
}
