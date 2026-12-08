package com.kkabi.comicviewer.ui.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ImageSize

/**
 * 세로 웹툰 모드. 이미지를 여백 없이 이어 붙여 한 번에 훑어 읽는다.
 *
 * - 한 번 탭: 상·하단 바 토글
 * - 더블탭·핀치: 확대(1~3배). 확대한 동안 옆으로 끌면 좌우로 옮겨 볼 수 있다.
 * - 세로 스크롤은 목록이, 가로 끌기는 확대 이동이 맡아 서로 부딪히지 않는다.
 */
@Composable
fun WebtoonReader(
    chapter: ComicChapter,
    listState: LazyListState,
    hideSmallImages: Boolean,
    onToggleBars: () -> Unit,
    onReportSize: (Int, ImageSize) -> Unit,
    refreshNonce: Int = 0
) {
    var scale by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onToggleBars() },
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            panX = 0f
                        } else {
                            scale = 2f
                            panX = -size.width / 2f
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                val area = Size(size.width.toFloat(), size.height.toFloat())
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.count { it.pressed } > 1) {
                            val zoomChange = event.calculateZoom()
                            if (zoomChange != 1f) {
                                val next = (scale * zoomChange).coerceIn(1f, 3f)
                                if (next != scale) {
                                    scale = next
                                    panX = panX.coerceIn(minPanX(scale, area.width), 0f)
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                            val pan = event.calculatePan()
                            if (pan != androidx.compose.ui.geometry.Offset.Zero && scale > 1f) {
                                panX = (panX + pan.x).coerceIn(minPanX(scale, area.width), 0f)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, dragAmount ->
                    if (scale > 1f) {
                        val width = size.width.toFloat()
                        panX = (panX + dragAmount).coerceIn(minPanX(scale, width), 0f)
                        change.consume()
                    }
                }
            }
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = panX.coerceIn(minPanX(scale, widthPx), 0f)
                    transformOrigin = TransformOrigin(0.5f, 0f)
                }
        ) {
            itemsIndexed(
                items = chapter.images,
                key = { index, image -> "$index:${image.url}" }
            ) { index, image ->
                ChapterImage(
                    image = image,
                    contentScale = ContentScale.FillWidth,
                    modifier = Modifier.fillMaxWidth(),
                    lockAspect = true,
                    hideWhenTiny = hideSmallImages,
                    refreshNonce = refreshNonce,
                    onSize = { size -> onReportSize(index, size) }
                )
            }
        }
    }
}

/** 확대 배율에서 좌우로 밀 수 있는 최소 이동 값(음수). */
private fun minPanX(scale: Float, width: Float): Float = -(width * (scale - 1f)).coerceAtMost(0f)
