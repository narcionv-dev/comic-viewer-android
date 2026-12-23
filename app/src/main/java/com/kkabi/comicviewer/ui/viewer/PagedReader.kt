package com.kkabi.comicviewer.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.HalfPage
import com.kkabi.comicviewer.core.HalfSide
import com.kkabi.comicviewer.core.ImageSize
import com.kkabi.comicviewer.ui.translation.TranslationRenderSpec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** 마지막 페이지에서 한 번 더 밀어 다음 화를 열 때 필요한 거리. */
private val PullThreshold = 48.dp

/**
 * 페이지를 한 장씩 넘기는 모드(가로 1장·2장·반반).
 *
 * - 한 번 탭: [tapZonePreset]이 정한 영역에 따라 이전 페이지 · 메뉴(HUD) · 다음 페이지.
 *   기본([TapZonePreset.DEFAULT])은 화면 가운데는 상·하단 바 토글, 좌우 1/3은 이전/다음 페이지다.
 *   일본 만화 방향([reversed])이면 프리셋의 좌우 탭 방향이 뒤집힌다. 다만 반반 보기([ReaderMode.SPLIT])는
 *   반쪽이 이미 읽는 순서로 늘어서 있어 탭 방향을 뒤집지 않는다([AutoNextChapter.tapReversed]).
 * - 더블탭·핀치: 확대. 확대한 동안에는 한 손가락 끌기가 화면 이동을 맡고, 단일 탭으로 페이지를 넘기지 않는다([ZoomBox]).
 * - 마지막 페이지에서 다음 방향을 탭하거나 한 번 더 밀면 다음 화로 넘어간다.
 *   다음 화가 없으면 [onLastPage]로 "마지막 화" 안내만 한다.
 * - 이어보기 위치로 복원하는 중([restored] = false)에는 밀어 넘기기가 발동하지 않는다.
 */
@Composable
fun PagedReader(
    mode: ReaderMode,
    chapter: ComicChapter,
    halfPages: List<HalfPage>,
    pagerState: PagerState,
    hideSmallImages: Boolean,
    reversed: Boolean,
    onToggleBars: () -> Unit,
    onReportSize: (Int, ImageSize) -> Unit,
    onImageDecodeFailure: ((Int) -> Unit)? = null,
    refreshNonce: Int = 0,
    sharpening: SharpeningLevel = SharpeningLevel.OFF,
    hasNextChapter: Boolean = false,
    nextChapterLoading: Boolean = false,
    restored: Boolean = true,
    tapZonePreset: TapZonePreset = TapZonePreset.DEFAULT,
    preloader: ReaderImagePreloader? = null,
    preloadActive: Boolean = true,
    onNextChapter: () -> Unit = {},
    onLastPage: () -> Unit = {},
    onUserInteract: () -> Unit = {},
    // 장 번호 → 번역 표시 스펙(지금 보고 있는 장만 값이 있고 나머지는 null). 기본 null이면 번역 없음.
    translationFor: ((Int) -> TranslationRenderSpec?)? = null
) {
    val scope = rememberCoroutineScope()

    // P2-4 리더 이미지 프리로드: 페이지가 바뀌면 새 계획으로 갱신하고, 범위를 벗어난
    // 오래된 요청만 취소한다(범위 안 요청은 유지). 화면 이탈·백그라운드에서는 모두 취소한다.
    LaunchedEffect(
        preloader, chapter.url, pagerState, mode, halfPages, refreshNonce, preloadActive
    ) {
        val target = preloader ?: return@LaunchedEffect
        if (!preloadActive || chapter.images.isEmpty()) {
            target.cancelAll()
            return@LaunchedEffect
        }
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                target.preload(
                    chapterUrl = chapter.url,
                    images = chapter.images,
                    currentIndex = PageMapping.imageOf(mode, page, halfPages),
                    refreshNonce = refreshNonce
                )
            }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val height = constraints.maxHeight.toFloat()
        val pageCount = pagerState.pageCount
        // 반반 보기는 반쪽 순서가 읽는 순서를 이미 정하므로 좌우 탭은 뒤집지 않는다.
        val tapReversed = AutoNextChapter.tapReversed(mode, reversed)

        // 다음 화를 여는 중이면 중복 호출하지 않는다(화당 1회는 화면 쪽 가드가 함께 맡는다).
        fun openNext() {
            if (!AutoNextChapter.canOpenNext(hasNextChapter, alreadyOpened = false, loading = nextChapterLoading)) return
            onNextChapter()
        }

        // 마지막 페이지에서 다음 방향으로 한 번 더 밀면 다음 화로 넘긴다.
        val pullThresholdPx = with(LocalDensity.current) { PullThreshold.toPx() }
        var pullPx by remember(chapter.url) { mutableFloatStateOf(0f) }
        val pullConnection = object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                // 손으로 밀었다 — 이 화에서 사용자가 직접 움직인 것으로 본다.
                onUserInteract()
                // 복원 중(이어보기 위치로 옮기는 중)에는 다음 화로 넘기지 않는다.
                if (!restored) return Offset.Zero
                if (available.x >= 0f) {
                    pullPx = 0f
                    return Offset.Zero
                }
                pullPx = (pullPx - available.x).coerceAtLeast(0f)
                if (AutoNextChapter.isForwardPull(pagerState.canScrollForward, pullPx, pullThresholdPx)) {
                    pullPx = 0f
                    // 마지막 화면 "마지막 화" 안내만 해 웹툰 모드와 같게 한다.
                    if (hasNextChapter) openNext() else onLastPage()
                }
                return Offset.Zero
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(pullConnection),
            beyondViewportPageCount = 1
        ) { page ->
            ZoomBox(
                modifier = Modifier.fillMaxSize(),
                doubleTapZoom = false,
                onTap = { position ->
                    onUserInteract()
                    val action = ReaderUxModel.tapZoneAction(
                        preset = tapZonePreset,
                        x = if (width > 0f) position.x / width else 0f,
                        y = if (height > 0f) position.y / height else 0f,
                        reversed = tapReversed
                    )
                    when (action) {
                        TapZoneAction.PREV -> if (page > 0) {
                            scope.launch { pagerState.animateScrollToPage(page - 1) }
                        }

                        TapZoneAction.MENU -> onToggleBars()

                        TapZoneAction.NEXT -> when {
                            page < pageCount - 1 -> scope.launch {
                                pagerState.animateScrollToPage(page + 1)
                            }

                            hasNextChapter -> openNext()

                            else -> onLastPage()
                        }
                    }
                }
            ) {
                when (mode) {
                    ReaderMode.DOUBLE -> SpreadPage(
                        chapter = chapter,
                        page = page,
                        reversed = reversed,
                        hideSmallImages = hideSmallImages,
                        refreshNonce = refreshNonce,
                        sharpening = sharpening,
                        onReportSize = onReportSize,
                        onImageDecodeFailure = onImageDecodeFailure,
                        translationFor = translationFor
                    )

                    ReaderMode.SPLIT -> SplitViewPage(
                        chapter = chapter,
                        halfPages = halfPages,
                        page = page,
                        hideSmallImages = hideSmallImages,
                        refreshNonce = refreshNonce,
                        sharpening = sharpening,
                        onReportSize = onReportSize,
                        onImageDecodeFailure = onImageDecodeFailure,
                        translationFor = translationFor
                    )

                    else -> SingleViewPage(
                        chapter = chapter,
                        page = page,
                        hideSmallImages = hideSmallImages,
                        refreshNonce = refreshNonce,
                        sharpening = sharpening,
                        onReportSize = onReportSize,
                        onImageDecodeFailure = onImageDecodeFailure,
                        translationFor = translationFor
                    )
                }
            }
        }
    }
}

@Composable
private fun SingleViewPage(
    chapter: ComicChapter,
    page: Int,
    hideSmallImages: Boolean,
    refreshNonce: Int,
    sharpening: SharpeningLevel,
    onReportSize: (Int, ImageSize) -> Unit,
    onImageDecodeFailure: ((Int) -> Unit)? = null,
    translationFor: ((Int) -> TranslationRenderSpec?)? = null
) {
    val image = chapter.images.getOrNull(page) ?: return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ChapterImage(
            image = image,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            hideWhenTiny = hideSmallImages,
            refreshNonce = refreshNonce,
            sharpening = sharpening,
            onSize = { size -> onReportSize(page, size) },
            onDecodeFailure = onImageDecodeFailure?.let { callback -> { callback(page) } },
            translation = translationFor?.invoke(page)
        )
    }
}

@Composable
private fun SpreadPage(
    chapter: ComicChapter,
    page: Int,
    reversed: Boolean,
    hideSmallImages: Boolean,
    refreshNonce: Int,
    sharpening: SharpeningLevel,
    onReportSize: (Int, ImageSize) -> Unit,
    onImageDecodeFailure: ((Int) -> Unit)? = null,
    translationFor: ((Int) -> TranslationRenderSpec?)? = null
) {
    val firstIndex = page * 2
    val first = chapter.images.getOrNull(firstIndex)
    val second = chapter.images.getOrNull(firstIndex + 1)
    if (first == null && second == null) return

    // 일본 만화(우→좌)는 이번 묶음의 첫 장이 오른쪽에 온다.
    val left = if (reversed) second else first
    val right = if (reversed) first else second
    val leftIndex = if (reversed) firstIndex + 1 else firstIndex
    val rightIndex = if (reversed) firstIndex else firstIndex + 1

    Row(modifier = Modifier.fillMaxSize()) {
        SpreadSlot(
            image = left,
            index = leftIndex,
            hideSmallImages = hideSmallImages,
            refreshNonce = refreshNonce,
            sharpening = sharpening,
            onReportSize = onReportSize,
            onImageDecodeFailure = onImageDecodeFailure,
            translationFor = translationFor,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        SpreadSlot(
            image = right,
            index = rightIndex,
            hideSmallImages = hideSmallImages,
            refreshNonce = refreshNonce,
            sharpening = sharpening,
            onReportSize = onReportSize,
            onImageDecodeFailure = onImageDecodeFailure,
            translationFor = translationFor,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
    }
}

@Composable
private fun SpreadSlot(
    image: ComicImage?,
    index: Int,
    hideSmallImages: Boolean,
    refreshNonce: Int,
    sharpening: SharpeningLevel,
    onReportSize: (Int, ImageSize) -> Unit,
    modifier: Modifier = Modifier,
    onImageDecodeFailure: ((Int) -> Unit)? = null,
    translationFor: ((Int) -> TranslationRenderSpec?)? = null
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (image != null) {
            ChapterImage(
                image = image,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                hideWhenTiny = hideSmallImages,
                refreshNonce = refreshNonce,
                sharpening = sharpening,
                onSize = { size -> onReportSize(index, size) },
                onDecodeFailure = onImageDecodeFailure?.let { callback -> { callback(index) } },
                translation = translationFor?.invoke(index)
            )
        }
    }
}

@Composable
private fun SplitViewPage(
    chapter: ComicChapter,
    halfPages: List<HalfPage>,
    page: Int,
    hideSmallImages: Boolean,
    refreshNonce: Int,
    sharpening: SharpeningLevel,
    onReportSize: (Int, ImageSize) -> Unit,
    onImageDecodeFailure: ((Int) -> Unit)? = null,
    translationFor: ((Int) -> TranslationRenderSpec?)? = null
) {
    val halfPage = halfPages.getOrNull(page) ?: return
    val image = chapter.images.getOrNull(halfPage.imgIdx) ?: return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        HalfPageImage(
            image = image,
            side = if (halfPage.side == HalfSide.FULL) HalfSide.FULL else halfPage.side,
            modifier = Modifier.fillMaxWidth().fillMaxSize(),
            hideWhenTiny = hideSmallImages,
            refreshNonce = refreshNonce,
            sharpening = sharpening,
            onSize = { size -> onReportSize(halfPage.imgIdx, size) },
            onDecodeFailure = onImageDecodeFailure?.let { callback -> { callback(halfPage.imgIdx) } },
            translation = translationFor?.invoke(halfPage.imgIdx)
        )
    }
}

/** 다른 화면에서 같은 이동을 쓸 때. */
internal fun CoroutineScope.goToPage(pagerState: PagerState, page: Int) {
    if (page < 0 || page >= pagerState.pageCount) return
    launch { pagerState.animateScrollToPage(page) }
}
