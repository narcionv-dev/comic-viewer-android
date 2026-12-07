package com.kkabi.comicviewer.ui.viewer

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.HalfSide
import com.kkabi.comicviewer.core.ImageFilter
import com.kkabi.comicviewer.core.ImageSize

private val ImageBackdrop = Color(0xFF08080C)

/**
 * 만화 이미지 한 장. Referer와 모바일 UA를 붙여 요청한다(코어 추출기와 같은 규칙).
 *
 * - [lockAspect]가 true면 받은 크기의 비율로 높이를 잡는다. 세로 웹툰 목록에서
 *   `ContentScale.FillWidth`로 그릴 때 그림과 칸 높이가 어긋나지 않게 하기 위해서다.
 * - 110px 미만 아이콘·배너는 받아 본 뒤 [hideWhenTiny]에 따라 접어 숨긴다([ImageFilter]).
 * - 받은 크기는 [onSize]로 알려 주고, 반반 모드 분할([com.kkabi.comicviewer.core.HalfSplitHelper])에 쓰인다.
 */
@Composable
fun ChapterImage(
    image: ComicImage,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.Center,
    lockAspect: Boolean = false,
    hideWhenTiny: Boolean = true,
    onSize: ((ImageSize) -> Unit)? = null
) {
    val context = LocalContext.current
    val request = remember(image.url, image.referer) {
        ImageRequest.Builder(context)
            .data(image.url)
            .setHeader("Referer", image.referer)
            .setHeader("User-Agent", ComicExtractor.UA)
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

    Box(
        modifier = sized.background(ImageBackdrop),
        contentAlignment = alignment
    ) {
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = contentScale,
            alignment = alignment,
            modifier = Modifier.fillMaxSize()
        )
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

            is AsyncImagePainter.State.Error -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.material3.Text(
                    text = "이미지를 불러오지 못했어요",
                    color = Color(0x99FFFFFF),
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall
                )
            }

            else -> Unit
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
 */
@Composable
fun HalfPageImage(
    image: ComicImage,
    side: HalfSide,
    modifier: Modifier = Modifier,
    hideWhenTiny: Boolean = true,
    onSize: ((ImageSize) -> Unit)? = null
) {
    if (side == HalfSide.FULL) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ChapterImage(
                image = image,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                hideWhenTiny = hideWhenTiny,
                onSize = onSize
            )
        }
        return
    }

    BoxWithConstraints(modifier = modifier.clipToBounds()) {
        val halfWidth = maxWidth
        val height = maxHeight
        Box(
            modifier = Modifier
                .width(halfWidth * 2)
                .height(height)
                .offset(x = if (side == HalfSide.LEFT) 0.dp else -halfWidth)
                .align(Alignment.TopStart)
        ) {
            ChapterImage(
                image = image,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxSize(),
                hideWhenTiny = hideWhenTiny,
                onSize = onSize
            )
        }
    }
}

private const val DefaultPlaceholderRatio = 0.7f
