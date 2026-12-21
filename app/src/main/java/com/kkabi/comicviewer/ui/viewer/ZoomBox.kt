package com.kkabi.comicviewer.ui.viewer

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged

/**
 * 확대 상태. 좌상단(0,0)을 기준으로 [scale]배 키우고 [offset]만큼 옮긴다.
 *
 * 두 손가락(핀치)으로 배율을 바꾸고, 확대된 동안에는 한 손가락 끌기로 화면을 민다.
 * 배율은 1배(원본)에서 5배까지이며, 1배로 돌아가면 이동 값도 함께 지운다.
 */
@Stable
class ZoomState {
    var scale by mutableFloatStateOf(1f)
        private set

    var offset by mutableStateOf(Offset.Zero)
        private set

    val isZoomed: Boolean get() = scale > 1.01f

    fun reset() {
        scale = 1f
        offset = Offset.Zero
    }

    /** 더블탭: 1배 ↔ 2.2배(가운데 기준). */
    fun toggle(area: Size) {
        if (isZoomed) {
            reset()
        } else {
            val target = DOUBLE_TAP_SCALE
            scale = target
            offset = centerOffset(target, area)
        }
    }

    /** 핀치·두 손가락 끌기. [centroid]를 중심으로 배율을 바꾸고 [pan]만큼 민다. */
    fun transform(centroid: Offset, pan: Offset, zoomChange: Float, area: Size) {
        val nextScale = (scale * zoomChange).coerceIn(MIN_SCALE, MAX_SCALE)
        if (nextScale <= MIN_SCALE) {
            reset()
            return
        }
        val factor = nextScale / scale
        val moved = (offset - centroid) * factor + centroid + pan
        scale = nextScale
        offset = clamp(moved, nextScale, area)
    }

    /** 확대된 상태에서 한 손가락으로 미는 이동. */
    fun pan(delta: Offset, area: Size) {
        if (!isZoomed) return
        offset = clamp(offset + delta, scale, area)
    }

    private fun clamp(value: Offset, scale: Float, area: Size): Offset {
        val minX = -(area.width * (scale - 1f)).coerceAtMost(0f)
        val minY = -(area.height * (scale - 1f)).coerceAtMost(0f)
        return Offset(
            x = value.x.coerceIn(minX, 0f),
            y = value.y.coerceIn(minY, 0f)
        )
    }

    private fun centerOffset(scale: Float, area: Size): Offset = Offset(
        x = -(area.width * (scale - 1f)) / 2f,
        y = -(area.height * (scale - 1f)) / 2f
    )

    companion object {
        const val MIN_SCALE = 1f
        const val MAX_SCALE = 5f
        const val DOUBLE_TAP_SCALE = 2.2f
    }
}

/**
 * 핀치 확대 + 더블탭 확대 + 한 번 탭을 함께 받는 상자.
 *
 * - 한 손가락 탭은 [onTap]으로, 두 손가락 제스처만 확대/이동으로 먹는다.
 *   그래서 한 손가락 스와이프는 바깥의 페이지 넘김이 그대로 받는다.
 * - 확대(핀치 줌) 상태에서는 단일 탭을 페이지 넘김으로 넘기지 않는다([ReaderUxModel.tapAllowedWhenZoomed]).
 *   확대한 동안에는 한 손가락 끌기가 화면 이동(팬)을 맡아 페이지 스와이프와 겹치지 않는다.
 * - [onDoubleTap]이 없으면 더블탭은 확대/원복을 토글한다.
 */
@Composable
fun ZoomBox(
    modifier: Modifier = Modifier,
    state: ZoomState = remember { ZoomState() },
    onTap: ((Offset) -> Unit)? = null,
    onDoubleTap: (() -> Unit)? = null,
    doubleTapZoom: Boolean = true,
    content: @Composable BoxScope.() -> Unit
) {
    BoxWithConstraints(
        modifier = modifier
            .clipToBounds()
            .pointerInput(onTap, onDoubleTap, doubleTapZoom) {
                val area = Size(size.width.toFloat(), size.height.toFloat())
                if (doubleTapZoom) {
                    detectTapGestures(
                        onTap = { position ->
                            if (ReaderUxModel.tapAllowedWhenZoomed(state.isZoomed)) onTap?.invoke(position)
                        },
                        onDoubleTap = {
                            if (onDoubleTap != null) onDoubleTap() else state.toggle(area)
                        }
                    )
                } else {
                    // 페이지 넘김이 바로 반응하도록 더블탭 대기 없이 한 번 탭만 받는다.
                    detectTapGestures(
                        onTap = { position ->
                            if (ReaderUxModel.tapAllowedWhenZoomed(state.isZoomed)) onTap?.invoke(position)
                        }
                    )
                }
            }
            .pointerInput(state) {
                val area = Size(size.width.toFloat(), size.height.toFloat())
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.count { it.pressed }
                        if (pressed > 1) {
                            val zoomChange = event.calculateZoom()
                            val panChange = event.calculatePan()
                            if (zoomChange != 1f || panChange != Offset.Zero) {
                                state.transform(
                                    centroid = event.calculateCentroid(useCurrent = true),
                                    pan = panChange,
                                    zoomChange = zoomChange,
                                    area = area
                                )
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            }
            .then(
                if (state.isZoomed) {
                    Modifier.pointerInput(state) {
                        val area = Size(size.width.toFloat(), size.height.toFloat())
                        detectDragGestures { change, drag ->
                            state.pan(drag, area)
                            change.consume()
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = state.scale
                    scaleY = state.scale
                    translationX = state.offset.x
                    translationY = state.offset.y
                    transformOrigin = TransformOrigin(0f, 0f)
                },
            content = content
        )
    }
}
