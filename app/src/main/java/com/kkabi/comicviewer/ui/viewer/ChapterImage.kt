package com.kkabi.comicviewer.ui.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.HalfSide
import com.kkabi.comicviewer.core.ImageFilter
import com.kkabi.comicviewer.core.ImageSize
import com.kkabi.comicviewer.core.translation.ImagePlacement
import com.kkabi.comicviewer.core.translation.TranslationCoordinateMapper
import com.kkabi.comicviewer.core.translation.TranslationMode
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.translation.TranslationImage
import com.kkabi.comicviewer.ui.translation.TranslationOverlay
import com.kkabi.comicviewer.ui.translation.TranslationRenderSpec
import kotlinx.coroutines.delay

private val ImageBackdrop = Color(0xFF08080C)

/** 한 번 실패한 이미지를 스스로 다시 받아 보기까지 기다리는 시간. */
private const val AutoRetryDelayMs = 800L

/**
 * 뷰어 이미지의 메모리 캐시 키. 다시 받을 때마다([retryNonce]) 달라져, 앞서 실패한 결과에 막히지 않는다.
 * 리더 프리로더([ReaderImagePreloader])도 같은 키로 채워, 화면이 프리로드한 그림을 바로 메모리 캐시에서 그린다.
 */
internal fun readerImageMemoryCacheKey(url: String, refreshNonce: Int = 0, retryNonce: Int = 0): String =
    "$url#$refreshNonce-$retryNonce"

/**
 * 만화 이미지 한 장. Referer와 모바일 UA를 붙여 요청한다(코어 추출기와 같은 규칙).
 *
 * - [lockAspect]가 true면 받은 크기의 비율로 높이를 잡는다. 세로 웹툰 목록에서
 *   `ContentScale.FillWidth`로 그릴 때 그림과 칸 높이가 어긋나지 않게 하기 위해서다.
 * - 110px 미만 아이콘·배너는 받아 본 뒤 [hideWhenTiny]에 따라 접어 숨긴다([ImageFilter]).
 * - 받은 크기는 [onSize]로 알려 주고, 반반 모드 분할([com.kkabi.comicviewer.core.HalfSplitHelper])에 쓰인다.
 * - 로딩이 실패하면 짧게 기다렸다 한 번 스스로 다시 받아 보고([autoRetried]), 그래도 안 되면
 *   "다시 불러오기" 버튼을 띄운다. 버튼은 이 이미지만 다시 요청한다([retryNonce]).
 * - [refreshNonce]는 화 전체 새로고침 값이다. 값이 바뀌면 받아 둔 것과 상관없이 다시 요청한다.
 * - [errorAlignment]는 실패 안내를 놓을 자리다. 반반 모드에서는 화면에 보이는 쪽 반에 놓는다.
 * - [sharpening]은 화면 선명화 단계다. 켜져 있으면 그린 그림에 GPU 셰이더([SHARPEN_SHADER])를 건다
 *   (Android 13+에서만, 단계별 RenderEffect는 한 번만 만들어 재사용한다 — [sharpeningModifier]).
 */
@Composable
fun ChapterImage(
    image: ComicImage,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    lockAspect: Boolean = false,
    hideWhenTiny: Boolean = true,
    refreshNonce: Int = 0,
    errorAlignment: Alignment = Alignment.Center,
    sharpening: SharpeningLevel = SharpeningLevel.OFF,
    onSize: ((ImageSize) -> Unit)? = null,
    onDecodeFailure: (() -> Unit)? = null,
    // 일본어 번역 표시(원본 위 Overlay 또는 합성 이미지). null이면 기존과 똑같이 원본만 그린다.
    translation: TranslationRenderSpec? = null
) {
    val context = LocalContext.current
    val strings = LocalStrings.current

    // 이 이미지만 다시 받기 위한 값. 새로고침(화 전체)이나 이미지가 바뀌면 처음부터 다시 센다.
    var retryNonce by remember(image.url, image.referer, refreshNonce) { mutableIntStateOf(0) }
    var autoRetried by remember(image.url, image.referer, refreshNonce) { mutableStateOf(false) }
    // 자동 재시도 뒤에도 실패하면 한 번만 알린다(오프라인 저장본의 손상 장 복구 신고).
    var decodeFailureReported by remember(image.url, image.referer, refreshNonce) { mutableStateOf(false) }

    val request = remember(image.url, image.referer, refreshNonce, retryNonce) {
        ImageRequest.Builder(context)
            .data(image.url)
            .setHeader("Referer", image.referer)
            .setHeader("User-Agent", ComicExtractor.UA)
            // 다시 받을 때마다 메모리 캐시 키를 달리해, 앞서 실패한 결과에 막히지 않게 한다.
            .memoryCacheKey(readerImageMemoryCacheKey(image.url, refreshNonce, retryNonce))
            .crossfade(120)
            .build()
    }
    val painter = rememberAsyncImagePainter(model = request)
    val state = painter.state
    val size = (state as? AsyncImagePainter.State.Success)?.let { success ->
        val drawable = success.result.drawable
        ImageSize(drawable.intrinsicWidth, drawable.intrinsicHeight)
    }
    LaunchedEffect(size) {
        if (size != null && size.isValid) onSize?.invoke(size)
    }

    // 한 번은 스스로 다시 받아 본다. 네트워크가 잠깐 흔들린 경우가 많기 때문이다.
    // 자동 재시도 뒤에도 실패하면(오프라인 파일이면 손상) 한 번만 [onDecodeFailure]로 알린다.
    LaunchedEffect(state) {
        if (state is AsyncImagePainter.State.Error) {
            if (!autoRetried) {
                autoRetried = true
                delay(AutoRetryDelayMs)
                retryNonce++
            } else if (!decodeFailureReported) {
                decodeFailureReported = true
                onDecodeFailure?.invoke()
            }
        }
    }

    if (hideWhenTiny && size != null && ImageFilter.isTooSmall(size)) {
        // 아이콘·장식용 이미지는 자리만 남기지 않고 접어 둔다.
        Spacer(modifier.height(0.dp))
        return
    }

    val sized = if (lockAspect) {
        val ratio = if (size != null && size.isValid) size.ratio else DefaultPlaceholderRatio
        modifier.aspectRatio(if (ratio > 0f) ratio else DefaultPlaceholderRatio)
    } else {
        modifier
    }

    // 선명화는 그림에만 건다(로딩 표시·실패 안내는 원래대로). 단계별 Modifier는 캐시에서 꺼내 쓴다.
    val sharpen = remember(sharpening) { sharpeningModifier(sharpening) }

    BoxWithConstraints(
        modifier = sized.background(ImageBackdrop),
        contentAlignment = alignment
    ) {
        // 합성(번역 이미지) 모드: 원본 대신 복원·합성한 이미지를 같은 자리에 그린다.
        // 합성 결과가 없으면(실패·OOM·복잡 배경) 번역 스펙이 OVERLAY로 내려와 원본+Overlay로 그린다.
        val rendered = translation?.takeIf { spec ->
            spec.mode == TranslationMode.RENDERED && spec.renderedBitmap != null && !spec.renderedBitmap.isRecycled
        }?.renderedBitmap
        if (rendered != null) {
            TranslationImage(
                bitmap = rendered,
                contentScale = contentScale,
                alignment = alignment,
                modifier = Modifier
                    .fillMaxSize()
                    .then(sharpen)
            )
        } else {
            Image(
                painter = painter,
                contentDescription = null,
                contentScale = contentScale,
                alignment = alignment,
                modifier = Modifier
                    .fillMaxSize()
                    .then(sharpen)
            )
        }
        // 원본 위 번역 Overlay — ZoomBox·웹툰 확대·본문 회전·반반 자르기와 같은 좌표 공간 안에 그려진다.
        if (rendered == null && translation != null && translation.regions.isNotEmpty() && size != null && size.isValid) {
            val containerWidth = constraints.maxWidth.toFloat()
            val containerHeight = constraints.maxHeight.toFloat()
            if (constraints.hasBoundedWidth && constraints.hasBoundedHeight && containerWidth > 0f && containerHeight > 0f) {
                val placement = placementFor(
                    contentScale = contentScale,
                    imageWidth = size.width,
                    imageHeight = size.height,
                    containerWidth = containerWidth,
                    containerHeight = containerHeight,
                    alignment = alignment
                )
                if (placement.isValid) {
                    TranslationOverlay(
                        placement = placement,
                        imageWidth = size.width,
                        imageHeight = size.height,
                        regions = translation.regions,
                        settings = translation.settings,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        when (state) {
            is AsyncImagePainter.State.Loading -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 1.5.dp,
                    color = Color(0x66FFFFFF)
                )
            }

            is AsyncImagePainter.State.Error -> ImageErrorNotice(
                message = strings.imageLoadFailed,
                retryLabel = strings.imageRetry,
                alignment = errorAlignment,
                onRetry = { retryNonce++ }
            )

            else -> Unit
        }
    }
}

/**
 * 이미지를 받지 못했을 때의 안내. 문구만 띄우지 않고, 누르면 그 이미지만 다시 받는 버튼을 함께 둔다.
 * (터치 영역은 44dp 이상)
 */
@Composable
private fun ImageErrorNotice(
    message: String,
    retryLabel: String,
    alignment: Alignment,
    onRetry: () -> Unit
) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = alignment
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 200.dp)
                .padding(horizontal = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = message,
                color = Color(0x99FFFFFF),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable(onClick = onRetry)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = retryLabel,
                    color = Color.White.copy(alpha = 0.9f),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * 반반 모드의 한 쪽.
 *
 * 양면 스캔 이미지를 "화면 두 배 너비"로 그린 뒤 좌/우 반만 잘라 보여 준다.
 * 그래서 반쪽이 화면 너비에 꽉 차고, 원본 해상도 그대로 선명하게 보인다
 * (Coil에는 두 배 너비로 요청이 가므로 확대해도 흐려지지 않는다).
 * 나누지 않는 이미지([HalfSide.FULL])는 한 장으로 맞춰 보여 준다.
 *
 * 두 배 너비는 `Modifier.width()`로 줄 수 없다. 부모(컨테이너)의 최대 너비가 한 쪽 너비라
 * 그 값으로 잘려 버리기 때문이다(그래서 한 장이 쪼개지지 않고, 오른쪽은 빈 화면이었다).
 * 대신 [HalfPageGeometry]가 정한 두 배 너비로 `Constraints.fixed` 측정하고, 좌/우 위치만큼 밀어
 * 배치한 뒤 [clipToBounds]로 반대쪽 반을 잘라 낸다.
 * 그림은 [ContentScale.Fit]으로 맞춰, 세로가 넘치는 화면(가로 모드 등)에서도
 * 위아래가 잘리지 않고 이미지 가운데를 기준으로 반이 나뉜다.
 */
@Composable
fun HalfPageImage(
    image: ComicImage,
    side: HalfSide,
    modifier: Modifier = Modifier,
    hideWhenTiny: Boolean = true,
    refreshNonce: Int = 0,
    sharpening: SharpeningLevel = SharpeningLevel.OFF,
    onSize: ((ImageSize) -> Unit)? = null,
    onDecodeFailure: (() -> Unit)? = null,
    translation: TranslationRenderSpec? = null
) {
    if (side == HalfSide.FULL) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ChapterImage(
                image = image,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                hideWhenTiny = hideWhenTiny,
                refreshNonce = refreshNonce,
                sharpening = sharpening,
                onSize = onSize,
                onDecodeFailure = onDecodeFailure,
                translation = translation
            )
        }
        return
    }

    Box(modifier = modifier.clipToBounds().halfPageFrame(side)) {
        ChapterImage(
            image = image,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            hideWhenTiny = hideWhenTiny,
            refreshNonce = refreshNonce,
            // 두 배 너비로 그린 그림의 가운데는 두 반쪽의 경계라, 실패 안내는 보이는 쪽 반에 놓는다.
            errorAlignment = if (side == HalfSide.LEFT) Alignment.CenterStart else Alignment.CenterEnd,
            sharpening = sharpening,
            onSize = onSize,
            onDecodeFailure = onDecodeFailure,
            translation = translation
        )
    }
}

/**
 * 반반 한 쪽의 자리를 정하는 측정기.
 *
 * 부모가 정해 준 자리(컨테이너) 크기로 [HalfPageGeometry.frame]을 만들고, 그 값 그대로
 * 자식(두 배 너비 그림)을 측정해 좌/우 위치만큼 밀어 배치한다. 자식이 부모보다 넓어도
 * [clipToBounds]로 잘리므로, 넘치는 쪽은 화면 밖으로 나가고 보이는 반쪽만 남는다.
 */
private fun Modifier.halfPageFrame(side: HalfSide): Modifier = layout { measurable, constraints ->
    // 자리 크기를 모르는 곳(스크롤 안 등)에서는 두 배 너비를 만들 수 없으니 원래 크기로 둔다.
    if (!constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
        val placeable = measurable.measure(constraints)
        return@layout layout(placeable.width, placeable.height) { placeable.placeRelative(0, 0) }
    }

    val frame = HalfPageGeometry.frame(side, constraints.maxWidth, constraints.maxHeight)
    val placeable = measurable.measure(Constraints.fixed(frame.childWidthPx, frame.childHeightPx))
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.placeRelative(frame.childOffsetXPx, 0)
    }
}

private const val DefaultPlaceholderRatio = 0.7f

/**
 * 이미지가 컨테이너 안에 실제로 그려진 자리를 구한다(ContentScale별).
 * Fit은 정렬([alignment])을 반영하고, FillWidth·FillHeight는 한쪽에 꽉 찬 자리다.
 */
private fun placementFor(
    contentScale: ContentScale,
    imageWidth: Int,
    imageHeight: Int,
    containerWidth: Float,
    containerHeight: Float,
    alignment: Alignment
): ImagePlacement {
    // Alignment의 가로·세로 편향(-1~1)을 0~1 비율로 바꾼다. (예: CenterStart → 0, Center → 0.5)
    val probe = alignment.align(IntSize(1000, 1000), IntSize.Zero, LayoutDirection.Ltr)
    val alignX = (probe.x / 1000f).coerceIn(0f, 1f)
    val alignY = (probe.y / 1000f).coerceIn(0f, 1f)
    return when (contentScale) {
        ContentScale.FillWidth -> TranslationCoordinateMapper.fillWidthPlacement(imageWidth, imageHeight, containerWidth)
        ContentScale.FillHeight -> TranslationCoordinateMapper.fillHeightPlacement(imageWidth, imageHeight, containerHeight)
        else -> TranslationCoordinateMapper.fitPlacement(
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            containerWidth = containerWidth,
            containerHeight = containerHeight,
            alignX = alignX,
            alignY = alignY
        )
    }
}
