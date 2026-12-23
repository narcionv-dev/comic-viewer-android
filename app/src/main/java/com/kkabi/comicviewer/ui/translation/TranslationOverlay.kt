package com.kkabi.comicviewer.ui.translation

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kkabi.comicviewer.core.translation.ImagePlacement
import com.kkabi.comicviewer.core.translation.TranslationCoordinateMapper
import com.kkabi.comicviewer.core.translation.TranslationRegion
import com.kkabi.comicviewer.core.translation.TranslationSettings
import com.kkabi.comicviewer.core.translation.TranslationTextLayout
import kotlin.math.roundToInt

/** 번역 영역 상자를 원본 글자보다 조금 넓혀 한국어가 들어갈 자리를 만든다. */
private const val OVERLAY_EXPAND_X = 0.12f
private const val OVERLAY_EXPAND_Y = 0.10f
private const val OVERLAY_MIN_FONT_SP = 7f

/**
 * 원본 이미지 위에 번역글을 겹쳐 그리는 레이어(원본은 그대로 둔다).
 *
 * - [placement]는 뷰어 컨테이너 안에서 원본 이미지가 실제로 그려진 자리다.
 *   ZoomBox·웹툰 확대(`graphicsLayer`)와 본문 회전(`rotate`) **안쪽**에 그려지므로 확대·이동·회전·반반 자르기를
 *   자동으로 따라간다.
 * - 각 번역 영역은 원본 좌표 → 뷰어 좌표([TranslationCoordinateMapper.originalToViewer])로 옮겨
 *   설정(배경·투명도·여백·글자 굵기/크기)대로 그린다.
 * - 글자는 한국어 가로쓰기로 자동 줄바꿈하고, 상자에 넘치면 글자 크기를 자동으로 줄인다.
 * - 터치 입력을 받지 않아 페이지 넘김·확대·탭에 간섭하지 않는다.
 */
@Composable
fun TranslationOverlay(
    placement: ImagePlacement,
    imageWidth: Int,
    imageHeight: Int,
    regions: List<TranslationRegion>,
    settings: TranslationSettings,
    modifier: Modifier = Modifier
) {
    if (!placement.isValid || imageWidth <= 0 || imageHeight <= 0 || regions.isEmpty()) return
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val normalized = remember(settings) { settings.normalized() }
    val padPx = with(density) { normalized.paddingDp.dp.toPx() }
    val baseFontPx = with(density) { normalized.fontSizeSp.sp.toPx() }
    val minFontPx = with(density) { OVERLAY_MIN_FONT_SP.coerceAtMost(normalized.fontSizeSp).sp.toPx() }
    val weight = remember(normalized.fontWeight) { FontWeight(normalized.fontWeight.coerceIn(100, 900)) }
    val imageBounds = placement.bounds

    Box(modifier = modifier) {
        regions.forEach { region ->
            val text = remember(region.translatedText) { TranslationTextLayout.normalize(region.translatedText) }
            if (text.isEmpty()) return@forEach
            val mapped = TranslationCoordinateMapper.originalToViewer(
                box = region.boundingBox,
                placement = placement,
                imageWidth = imageWidth,
                imageHeight = imageHeight
            )
            if (!mapped.isValid) return@forEach
            val display = mapped
                .expand(mapped.width * OVERLAY_EXPAND_X, mapped.height * OVERLAY_EXPAND_Y)
                .clampTo(imageBounds)
            val boxW = display.width
            val boxH = display.height
            if (boxW < 4f || boxH < 4f) return@forEach
            val innerW = (boxW - padPx * 2f).coerceAtLeast(4f)
            val innerH = (boxH - padPx * 2f).coerceAtLeast(4f)

            val fittedPx = remember(text, innerW.roundToInt(), innerH.roundToInt(), baseFontPx, weight) {
                TranslationTextLayout.fitFontSize(
                    text = text,
                    basePx = baseFontPx,
                    minPx = minFontPx,
                    maxHeightPx = innerH
                ) { candidateText, fontPx ->
                    val sp = (fontPx / density.density / density.fontScale).coerceAtLeast(1f).sp
                    val layout = measurer.measure(
                        text = AnnotatedString(candidateText),
                        style = TextStyle(
                            fontWeight = weight,
                            fontSize = sp,
                            lineHeight = sp * 1.15f,
                            textAlign = TextAlign.Center
                        ),
                        constraints = Constraints(maxWidth = innerW.roundToInt().coerceAtLeast(1)),
                        softWrap = true
                    )
                    layout.size.height.toFloat()
                }
            }
            val fittedSp = (fittedPx / density.density / density.fontScale).coerceAtLeast(1f).sp
            val textColor = if (normalized.backgroundEnabled) Color(0xFF111111) else Color.White
            val shadow = if (normalized.backgroundEnabled) null else Shadow(Color.Black, offset = Offset(0f, 0f), blurRadius = 4f)
            val description = "${TranslationUiStrings.modeLabel(com.kkabi.comicviewer.core.translation.TranslationMode.OVERLAY)}: $text"

            Box(
                modifier = Modifier
                    .offset { IntOffset(display.left.roundToInt(), display.top.roundToInt()) }
                    .size(
                        width = with(density) { boxW.toDp() },
                        height = with(density) { boxH.toDp() }
                    )
                    .then(
                        if (normalized.backgroundEnabled) {
                            Modifier.background(
                                color = Color.White.copy(alpha = normalized.backgroundOpacity.coerceIn(0f, 1f)),
                                shape = RoundedCornerShape(4.dp)
                            )
                        } else {
                            Modifier
                        }
                    )
                    .padding(normalized.paddingDp.dp)
                    .semantics { contentDescription = description },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = text,
                    color = textColor,
                    fontSize = fittedSp,
                    lineHeight = fittedSp * 1.15f,
                    fontWeight = weight,
                    textAlign = TextAlign.Center,
                    style = TextStyle(shadow = shadow, fontWeight = weight),
                    maxLines = 10,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * 합성(번역 이미지) 모드를 보여 주는 별도 이미지. 원본 이미지 대신 같은 자리에 그린다.
 * 합성이 실패하면 호출부(ChapterImage)가 [TranslationOverlay]로 자동 전환한다.
 */
@Composable
fun TranslationImage(
    bitmap: Bitmap,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Fit,
    alignment: Alignment = Alignment.Center
) {
    if (bitmap.isRecycled) return
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = null,
        contentScale = contentScale,
        alignment = alignment,
        modifier = modifier
    )
}
