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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImagePainter
import coil.compose.rememberAsyncImagePainter
import coil.request.ImageRequest
import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.HalfSide
import com.kkabi.comicviewer.core.ImageFilter
import com.kkabi.comicviewer.core.ImageSize
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import kotlinx.coroutines.delay

private val ImageBackdrop = Color(0xFF08080C)

/** 한 번 실패한 이미지를 스스로 다시 받아 보기까지 기다리는 시간. */
private const val AutoRetryDelayMs = 800L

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
    onSize: ((ImageSize) -> Unit)? = null
) {
    val context = LocalContext.current
    val strings = LocalStrings.current

    // 이 이미지만 다시 받기 위한 값. 새로고침(화 전체)이나 이미지가 바뀌면 처음부터 다시 센다.
    var retryNonce by remember(image.url, image.referer, refreshNonce) { mutableIntStateOf(0) }
    var autoRetried by remember(image.url, image.referer, refreshNonce) { mutableStateOf(false) }

    val request = remember(image.url, image.referer, refreshNonce, retryNonce) {
        ImageRequest.Builder(context)
            .data(image.url)
            .setHeader("Referer", image.referer)
            .setHeader("User-Agent", ComicExtractor.UA)
            // 다시 받을 때마다 메모리 캐시 키를 달리해, 앞서 실패한 결과에 막히지 않게 한다.
            .memoryCacheKey("${image.url}#$refreshNonce-$retryNonce")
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
    LaunchedEffect(state) {
        if (state is AsyncImagePainter.State.Error && !autoRetried) {
            autoRetried = true
            delay(AutoRetryDelayMs)
            retryNonce++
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
 */
@Composable
fun HalfPageImage(
    image: ComicImage,
    side: HalfSide,
    modifier: Modifier = Modifier,
    hideWhenTiny: Boolean = true,
    refreshNonce: Int = 0,
    onSize: ((ImageSize) -> Unit)? = null
) {
    if (side == HalfSide.FULL) {
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            ChapterImage(
                image = image,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                hideWhenTiny = hideWhenTiny,
                refreshNonce = refreshNonce,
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
                refreshNonce = refreshNonce,
                // 두 배 너비로 그린 그림의 가운데는 두 반쪽의 경계라, 실패 안내는 보이는 쪽 반에 놓는다.
                errorAlignment = if (side == HalfSide.LEFT) Alignment.CenterStart else Alignment.CenterEnd,
                onSize = onSize
            )
        }
    }
}

private const val DefaultPlaceholderRatio = 0.7f
