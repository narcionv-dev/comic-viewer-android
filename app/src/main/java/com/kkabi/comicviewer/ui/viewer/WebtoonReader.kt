package com.kkabi.comicviewer.ui.viewer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ImageSize
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.translation.TranslationRenderSpec
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

/** 맨 아래에서 한 번 더 당겨 다음 화를 열 때 필요한 거리. */
private val PullThreshold = 48.dp

/** 다음 화 전환 푸터의 목록 키(이미지 항목과 겹치지 않게). */
private const val NEXT_FOOTER_KEY = "next-chapter-footer"

/**
 * 세로 웹툰 모드. 이미지를 여백 없이 이어 붙여 한 번에 훑어 읽는다.
 *
 * - 한 번 탭: 상·하단 바 토글(자동 스크롤 중이면 화면 쪽이 일시정지로 연결한다)
 * - 더블탭·핀치: 확대(1~3배). 확대한 동안 옆으로 끌면 좌우로 옮겨 볼 수 있다.
 *   확대 상태는 [onZoomChange]로 알려 주어 자동 스크롤이 멈추고, 회차가 바뀌면 1배로 돌아간다.
 * - 세로 스크롤은 목록이, 가로 끌기는 확대 이동이 맡아 서로 부딪히지 않는다.
 * - 다음 화가 있으면 맨 아래에 전환 푸터를 붙인다. 맨 아래에 머물면 [AutoNextChapter.DWELL_MILLIS] 뒤,
 *   푸터를 탭하거나 한 번 더 당기면 곧바로 [onNextChapter]를 부른다(화당 1회).
 * - 복원 직후(이미 본 화를 다시 열었거나 한 화면에 다 들어오는 짧은 화)에는 사용자가 실제로
 *   스크롤·탭·드래그하기 전까지 자동 넘김이 발동하지 않는다 — 손을 대기 전에 화가 저절로 넘어가지 않게.
 * - 마지막 화에서는 같은 동작(푸터 탭·한 번 더 당김)에 [onLastChapter]로 "마지막 화" 안내만 한다.
 */
@Composable
fun WebtoonReader(
    chapter: ComicChapter,
    listState: LazyListState,
    hideSmallImages: Boolean,
    onToggleBars: () -> Unit,
    onReportSize: (Int, ImageSize) -> Unit,
    onImageDecodeFailure: ((Int) -> Unit)? = null,
    refreshNonce: Int = 0,
    sharpening: SharpeningLevel = SharpeningLevel.OFF,
    restored: Boolean = true,
    nextChapterLoading: Boolean = false,
    nextChapterLabel: String = "",
    nextChapterTapLabel: String = "",
    nextChapterLoadingLabel: String = "",
    preloader: ReaderImagePreloader? = null,
    preloadActive: Boolean = true,
    onZoomChange: (Boolean) -> Unit = {},
    onNextChapter: () -> Unit = {},
    onLastChapter: () -> Unit = {},
    onUserInteract: () -> Unit = {},
    // 장 번호 → 번역 표시 스펙(지금 보고 있는 장만 값이 있고 나머지는 null). 기본 null이면 번역 없음.
    translationFor: ((Int) -> TranslationRenderSpec?)? = null
) {
    // 확대 배율은 회차마다 1배에서 시작한다(다음 화로 넘어가면 이전 화의 확대가 남지 않게).
    var scale by remember(chapter.url) { mutableFloatStateOf(1f) }
    var panX by remember(chapter.url) { mutableFloatStateOf(0f) }
    // 확대(1배 초과) 상태가 바뀔 때만 화면에 알린다 — 자동 스크롤이 확대 중에는 멈추도록.
    val zoomed = ReaderUxModel.isWebtoonZoomed(scale)
    LaunchedEffect(zoomed) { onZoomChange(zoomed) }

    // 화당 한 번만 다음 화를 연다. 새 화가 열리면(chapter.url 변경) 다시 열린다.
    var fired by remember(chapter.url) { mutableStateOf(false) }

    // 이 화에 들어온 뒤 사용자가 실제로 스크롤·탭·드래그를 했는지(복원 직후 자동 넘김 가드).
    var userInteracted by remember(chapter.url) { mutableStateOf(false) }

    // 이 화에서 사용자가 손을 댔음을 화면(ReaderScreen)에도 알린다 — "다 봤다" 표시를 미루는 데 쓴다.
    fun markInteracted() {
        userInteracted = true
        onUserInteract()
    }

    val footer = AutoNextChapter.footerVisible(chapter.hasNext)
    val itemCount = chapter.images.size + if (footer) 1 else 0

    // P2-4 리더 이미지 프리로드: 맨 위 이미지 번호가 바뀌면 새 계획으로 갱신하고, 범위를 벗어난
    // 오래된 요청만 취소한다(범위 안 요청은 유지). 화면 이탈·백그라운드에서는 모두 취소한다.
    LaunchedEffect(
        preloader, chapter.url, listState, chapter.images.size, refreshNonce, preloadActive
    ) {
        val target = preloader ?: return@LaunchedEffect
        if (!preloadActive || chapter.images.isEmpty()) {
            target.cancelAll()
            return@LaunchedEffect
        }
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { index ->
                target.preload(
                    chapterUrl = chapter.url,
                    images = chapter.images,
                    currentIndex = index.coerceIn(0, chapter.images.size - 1),
                    refreshNonce = refreshNonce
                )
            }
    }

    // 맨 아래(마지막 항목까지)에 머무는 상태.
    val holdingAtEnd by remember(chapter.url, itemCount, restored, userInteracted) {
        derivedStateOf {
            AutoNextChapter.isHoldingAtEnd(
                restored = restored,
                canScrollForward = listState.canScrollForward,
                lastItemVisible = (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= itemCount - 1,
                userInteracted = userInteracted
            )
        }
    }

    fun canFire(): Boolean =
        chapter.images.isNotEmpty() &&
            AutoNextChapter.canOpenNext(chapter.hasNext, fired, nextChapterLoading)

    // 저절로 부를 때는 화당 한 번, 직접 누르거나 당겼을 때는 실패 뒤에도 다시 시도할 수 있게 한다.
    fun fire(manual: Boolean = false) {
        if (chapter.images.isEmpty()) return
        if (!chapter.hasNext) {
            // 마지막 화: 넘길 곳이 없으니 직접 시도했을 때만 안내한다(가만히 머물러도 잔소리하지 않는다).
            if (manual) onLastChapter()
            return
        }
        if (nextChapterLoading) return
        if (fired && !manual) return
        fired = true
        onNextChapter()
    }

    // 맨 아래에 머물면 잠깐 기다렸다가 다음 화를 연다(손을 떼지 않고 더 내려가면 취소된다).
    LaunchedEffect(chapter.url, holdingAtEnd, fired, nextChapterLoading) {
        if (!holdingAtEnd || !canFire()) return@LaunchedEffect
        delay(AutoNextChapter.DWELL_MILLIS)
        fire()
    }

    // 맨 아래에서 한 번 더 아래로 당기면 곧바로 넘긴다(마지막 화면 안내만).
    val pullThresholdPx = with(LocalDensity.current) { PullThreshold.toPx() }
    var pullPx by remember(chapter.url) { mutableFloatStateOf(0f) }
    val pullConnection = object : NestedScrollConnection {
        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource
        ): Offset {
            if (source != NestedScrollSource.UserInput) return Offset.Zero
            // 손으로 스크롤했다 — 이제부터는 자동 넘김이 발동해도 된다.
            markInteracted()
            if (available.y >= 0f) {
                pullPx = 0f
                return Offset.Zero
            }
            pullPx = (pullPx - available.y).coerceAtLeast(0f)
            if (AutoNextChapter.isForwardPull(!listState.canScrollForward, pullPx, pullThresholdPx)) {
                pullPx = 0f
                fire(manual = true)
            }
            return Offset.Zero
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .pointerInput(chapter.url) {
                detectTapGestures(
                    onTap = {
                        markInteracted()
                        onToggleBars()
                    },
                    onDoubleTap = {
                        markInteracted()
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
            .pointerInput(chapter.url) {
                val area = Size(size.width.toFloat(), size.height.toFloat())
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    while (true) {
                        val event = awaitPointerEvent()
                        // 손가락이 실제로 움직였을 때만 "사용자가 손을 댔다"로 본다(누르고만 있어도 짧은 화가 넘어가지 않게).
                        if (event.changes.any { it.positionChanged() }) markInteracted()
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
                            if (pan != Offset.Zero && scale > 1f) {
                                panX = (panX + pan.x).coerceIn(minPanX(scale, area.width), 0f)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        }
                        if (event.changes.none { it.pressed }) break
                    }
                }
            }
            .pointerInput(chapter.url) {
                detectHorizontalDragGestures { change, dragAmount ->
                    markInteracted()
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
                .nestedScroll(pullConnection)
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
                    sharpening = sharpening,
                    onSize = { size -> onReportSize(index, size) },
                    onDecodeFailure = onImageDecodeFailure?.let { callback -> { callback(index) } },
                    translation = translationFor?.invoke(index)
                )
            }
            if (footer) {
                item(key = NEXT_FOOTER_KEY) {
                    NextChapterFooter(
                        label = nextChapterLabel,
                        tapLabel = nextChapterTapLabel,
                        loadingLabel = nextChapterLoadingLabel,
                        loading = nextChapterLoading,
                        onClick = { fire(manual = true) }
                    )
                }
            }
        }
    }
}

/**
 * 목록 맨 아래의 다음 화 전환 푸터.
 *
 * 맨 아래까지 내려오면 저절로 나타나고, 탭하면 [AutoNextChapter.DWELL_MILLIS]를 기다리지 않고 바로 넘어간다.
 * 여는 중에는 진행 표시를 붙여 같은 화를 두 번 열지 않는다는 것을 보여 준다.
 */
@Composable
private fun NextChapterFooter(
    label: String,
    tapLabel: String,
    loadingLabel: String,
    loading: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(HudOutline)
        )
        Spacer(Modifier.height(20.dp))
        Surface(
            shape = CircleShape,
            color = Color.White.copy(alpha = 0.10f),
            border = BorderStroke(1.dp, HudOutline)
        ) {
            Row(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(14.dp),
                        strokeWidth = 2.dp,
                        color = Coral400
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = if (loading && loadingLabel.isNotBlank()) loadingLabel else label,
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White
                )
                if (!loading) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = Coral400,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        if (tapLabel.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = tapLabel,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.45f),
                maxLines = 1
            )
        }
    }
}

/** 확대 배율에서 좌우로 밀 수 있는 최소 이동 값(음수). */
private fun minPanX(scale: Float, width: Float): Float = -(width * (scale - 1f)).coerceAtMost(0f)
