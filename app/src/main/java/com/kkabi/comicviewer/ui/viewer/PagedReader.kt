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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.ContentScale
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.HalfPage
import com.kkabi.comicviewer.core.HalfSide
import com.kkabi.comicviewer.core.ImageSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * 페이지를 한 장씩 넘기는 모드(가로 1장·2장·반반).
 *
 * - 한 번 탭: 화면 가운데는 상·하단 바 토글, 좌우 가장자리는 이전/다음 페이지.
 *   일본 만화 방향([reversed])이면 좌우 탭의 방향도 뒤집힌다.
 * - 더블탭·핀치: 확대. 확대한 동안에는 한 손가락 끌기가 화면 이동을 맡는다.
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
    refreshNonce: Int = 0
) {
    val scope = rememberCoroutineScope()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val width = constraints.maxWidth.toFloat()
        val third = width / 3f
        val pageCount = pagerState.pageCount

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize(),
            beyondViewportPageCount = 1
        ) { page ->
            ZoomBox(
                modifier = Modifier.fillMaxSize(),
                doubleTapZoom = false,
                onTap = { position ->
                    val target = tapTarget(position = position, page = page, third = third, reversed = reversed)
                    when {
                        target == null -> onToggleBars()
                        target in 0 until pageCount -> scope.launch {
                            pagerState.animateScrollToPage(target)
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
                        onReportSize = onReportSize
                    )

                    ReaderMode.SPLIT -> SplitViewPage(
                        chapter = chapter,
                        halfPages = halfPages,
                        page = page,
                        hideSmallImages = hideSmallImages,
                        refreshNonce = refreshNonce,
                        onReportSize = onReportSize
                    )

                    else -> SingleViewPage(
                        chapter = chapter,
                        page = page,
                        hideSmallImages = hideSmallImages,
                        refreshNonce = refreshNonce,
                        onReportSize = onReportSize
                    )
                }
            }
        }
    }
}

/** 탭한 자리가 이전(-1)/다음(+1)/가운데(null) 중 어디인지. */
private fun tapTarget(position: Offset, page: Int, third: Float, reversed: Boolean): Int? {
    val forwardOnRight = !reversed
    return when {
        position.x < third -> if (forwardOnRight) page - 1 else page + 1
        position.x > third * 2f -> if (forwardOnRight) page + 1 else page - 1
        else -> null
    }
}

@Composable
private fun SingleViewPage(
    chapter: ComicChapter,
    page: Int,
    hideSmallImages: Boolean,
    refreshNonce: Int,
    onReportSize: (Int, ImageSize) -> Unit
) {
    val image = chapter.images.getOrNull(page) ?: return
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        ChapterImage(
            image = image,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
            hideWhenTiny = hideSmallImages,
            refreshNonce = refreshNonce,
            onSize = { size -> onReportSize(page, size) }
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
    onReportSize: (Int, ImageSize) -> Unit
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
            onReportSize = onReportSize,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
        )
        SpreadSlot(
            image = right,
            index = rightIndex,
            hideSmallImages = hideSmallImages,
            refreshNonce = refreshNonce,
            onReportSize = onReportSize,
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
    onReportSize: (Int, ImageSize) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        if (image != null) {
            ChapterImage(
                image = image,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
                hideWhenTiny = hideSmallImages,
                refreshNonce = refreshNonce,
                onSize = { size -> onReportSize(index, size) }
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
    onReportSize: (Int, ImageSize) -> Unit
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
            onSize = { size -> onReportSize(halfPage.imgIdx, size) }
        )
    }
}

/** 다른 화면에서 같은 이동을 쓸 때. */
internal fun CoroutineScope.goToPage(pagerState: PagerState, page: Int) {
    if (page < 0 || page >= pagerState.pageCount) return
    launch { pagerState.animateScrollToPage(page) }
}
