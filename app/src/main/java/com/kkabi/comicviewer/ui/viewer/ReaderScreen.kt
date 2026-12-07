package com.kkabi.comicviewer.ui.viewer

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.core.HalfSplitHelper
import com.kkabi.comicviewer.core.ImageSize
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.components.PagePill
import com.kkabi.comicviewer.ui.home.modeLabel
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.i18n.pageCounter
import com.kkabi.comicviewer.ui.theme.Coral400
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ReaderBackdrop = Color(0xFF05050A)
private val BarTop = Color(0xF20A0A10)
private val BarClear = Color(0x000A0A10)

/**
 * 뷰어 화면.
 *
 * - 읽기 모드 4종(세로 웹툰·가로 1장·가로 2장·반반)을 보기 설정에서 바꾼다.
 * - 본문을 한 번 탭하면 상·하단 바가 슬라이드+페이드로 숨고 나타난다.
 * - 페이지를 넘길 때마다 이어보기 위치를 자동 저장하고, 열 때 마지막 위치로 돌아간다.
 * - 90° 단위 회전은 본문만 돌리고, 상·하단 바는 항상 똑바로 둔다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    vm: ReaderViewModel,
    onBack: () -> Unit,
    notify: (String) -> Unit
) {
    val strings = LocalStrings.current
    val chapter = vm.state.chapter

    if (chapter == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var modeName by rememberSaveable(chapter.url) { mutableStateOf(vm.settings.defaultMode.name) }
    val mode = ReaderMode.entries.firstOrNull { it.name == modeName } ?: ReaderMode.WEBTOON
    var orderName by rememberSaveable(chapter.url) { mutableStateOf(vm.settings.splitOrder.name) }
    val order = HalfOrder.entries.firstOrNull { it.name == orderName } ?: HalfOrder.LR

    var rotationDegrees by rememberSaveable(chapter.url) { mutableIntStateOf(0) }
    val rotation = Rotation.ofDegrees(rotationDegrees)

    var barsVisible by remember { mutableStateOf(true) }
    var imageIndex by rememberSaveable(chapter.url) { mutableIntStateOf(0) }
    var restored by remember(chapter.url) { mutableStateOf(false) }
    var sheetOpen by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    // 화를 열면 저장해 둔 자리로 돌아간다.
    LaunchedEffect(chapter.url) {
        val saved = vm.loadPosition(chapter.url)
        if (saved != null) {
            imageIndex = saved.index.coerceIn(0, (chapter.pageCount - 1).coerceAtLeast(0))
        }
        restored = true
    }

    // 반반 모드는 이미지 크기를 알아야 좌/우로 나눌 수 있다(크기를 받는 대로 다시 계산된다).
    val sizes: List<ImageSize?> = List(chapter.pageCount) { vm.imageSizes[it] }
    val halfPages = remember(chapter.url, sizes, order) {
        HalfSplitHelper.pages(chapter.pageCount, sizes, order)
    }
    val pageCount = PageMapping.pageCount(mode, chapter.pageCount, halfPages).coerceAtLeast(1)

    val pagerState = if (mode == ReaderMode.WEBTOON) {
        null
    } else {
        key(mode, order, chapter.url, restored) {
            rememberPagerState(
                initialPage = PageMapping.pageOf(mode, imageIndex, halfPages)
                    .coerceIn(0, (pageCount - 1).coerceAtLeast(0))
            ) { pageCount }
        }
    }
    val listState = if (mode == ReaderMode.WEBTOON) {
        key(chapter.url, restored) {
            rememberLazyListState(
                initialFirstVisibleItemIndex = imageIndex
                    .coerceIn(0, (chapter.pageCount - 1).coerceAtLeast(0))
            )
        }
    } else {
        null
    }

    // 세로 웹툰에서 스크롤한 자리를 이미지 번호로 따라간다.
    LaunchedEffect(listState) {
        val state = listState ?: return@LaunchedEffect
        snapshotFlow { state.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { imageIndex = it }
    }

    val currentPage = pagerState?.currentPage ?: imageIndex
    val currentImageIndex =
        if (pagerState != null) PageMapping.imageOf(mode, currentPage, halfPages) else imageIndex

    // 페이지가 멈춘 뒤 잠깐 기다렸다 저장한다(넘기는 동안 계속 쓰지 않도록).
    LaunchedEffect(chapter.url, restored, mode, halfPages) {
        if (!restored) return@LaunchedEffect
        snapshotFlow {
            // 페이지 상태를 직접 읽어야 페이지를 넘길 때마다 흘러간다.
            val pager = pagerState
            if (pager != null) PageMapping.imageOf(mode, pager.currentPage, halfPages) else imageIndex
        }
            .distinctUntilChanged()
            .collectLatest { index ->
                delay(450)
                vm.savePosition(chapter.url, chapter.title, index, chapter.pageCount)
                if (index >= chapter.pageCount - 1 && !chapter.hasNext) {
                    vm.markFinishedIfNeeded(chapter.url, chapter.title)
                }
            }
    }

    // 이전화/다음화를 여는 데 실패하면 알리고 오류를 비운다(읽던 화면은 그대로 둔다).
    LaunchedEffect(vm.state.error) {
        val message = vm.state.error ?: return@LaunchedEffect
        notify(message)
        vm.clearError()
    }

    val isFavorite = vm.isFavorite(chapter.url)
    val isFinished = vm.isFinished(chapter.url)

    fun seekTo(page: Int) {
        val target = page.coerceIn(0, pageCount - 1)
        val pager = pagerState
        val list = listState
        when {
            pager != null -> scope.launch { pager.scrollToPage(target) }
            list != null -> scope.launch { list.scrollToItem(target) }
        }
    }

    fun changeMode(next: ReaderMode) {
        if (next == mode) return
        imageIndex = currentImageIndex
        modeName = next.name
        vm.setDefaultMode(next)
    }

    fun changeOrder(next: HalfOrder) {
        if (next == order) return
        imageIndex = currentImageIndex
        orderName = next.name
        vm.setSplitOrder(next)
        notify(if (next == HalfOrder.RL) strings.splitRtl else strings.splitLtr)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ReaderBackdrop)
    ) {
        // 본문(회전은 여기에만 적용한다)
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val quarter = rotation.isQuarterTurn
            val bodyWidth = if (quarter) maxHeight else maxWidth
            val bodyHeight = if (quarter) maxWidth else maxHeight
            Box(
                modifier = Modifier
                    .size(width = bodyWidth, height = bodyHeight)
                    .align(Alignment.Center)
                    .rotate(rotation.degrees.toFloat())
            ) {
                val webtoonState = listState
                val paged = pagerState
                when {
                    webtoonState != null -> WebtoonReader(
                        chapter = chapter,
                        listState = webtoonState,
                        hideSmallImages = vm.settings.hideSmallImages,
                        onToggleBars = { barsVisible = !barsVisible },
                        onReportSize = vm::onImageSize
                    )

                    paged != null -> PagedReader(
                        mode = mode,
                        chapter = chapter,
                        halfPages = halfPages,
                        pagerState = paged,
                        hideSmallImages = vm.settings.hideSmallImages,
                        reversed = order == HalfOrder.RL,
                        onToggleBars = { barsVisible = !barsVisible },
                        onReportSize = vm::onImageSize
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = barsVisible,
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { -it }
        ) {
            TopReaderBar(
                title = chapter.title,
                subtitle = "${modeLabel(mode, strings)} · ${pageCounter(currentPage + 1, pageCount)}",
                isFavorite = isFavorite,
                rotation = rotation,
                onBack = onBack,
                onToggleFavorite = {
                    vm.toggleFavorite(chapter.url, chapter.title) { favorite ->
                        notify(if (favorite) strings.favoriteAdded else strings.favoriteRemoved)
                    }
                },
                onRotate = {
                    val next = rotation.next()
                    rotationDegrees = next.degrees
                    notify(strings.rotated.format(next.degrees))
                },
                onOpenSettings = { sheetOpen = true }
            )
        }

        AnimatedVisibility(
            visible = barsVisible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it },
            exit = fadeOut(tween(140)) + slideOutVertically(tween(180)) { it }
        ) {
            BottomReaderBar(
                chapter = chapter,
                page = currentPage,
                pageCount = pageCount,
                onSeek = ::seekTo,
                onPrevChapter = vm::openPrev,
                onNextChapter = vm::openNext
            )
        }
    }

    if (sheetOpen) {
        ViewSettingsSheet(
            strings = strings,
            mode = mode,
            order = order,
            rotation = rotation,
            isFinished = isFinished,
            onMode = ::changeMode,
            onOrder = ::changeOrder,
            onRotation = { next ->
                rotationDegrees = next.degrees
                notify(strings.rotated.format(next.degrees))
            },
            onToggleFinished = {
                vm.setFinished(chapter.url, chapter.title, !isFinished) {
                    notify(if (!isFinished) strings.markedFinished else strings.unmarkedFinished)
                }
            },
            onDismiss = { sheetOpen = false }
        )
    }
}

@Composable
private fun TopReaderBar(
    title: String,
    subtitle: String,
    isFavorite: Boolean,
    rotation: Rotation,
    onBack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRotate: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(BarTop, BarClear)))
            .statusBarsPadding()
            .padding(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = strings.back,
                tint = Color.White
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = onToggleFavorite) {
            Icon(
                imageVector = if (isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                contentDescription = strings.favorite,
                tint = if (isFavorite) Coral400 else Color.White
            )
        }
        TextButton(onClick = onRotate) {
            Text(
                text = "${rotation.degrees}°",
                style = MaterialTheme.typography.labelLarge,
                color = Color.White
            )
        }
        IconButton(onClick = onOpenSettings) {
            Icon(
                imageVector = Icons.Filled.Settings,
                contentDescription = strings.viewSettings,
                tint = Color.White
            )
        }
    }
}

@Composable
private fun BottomReaderBar(
    chapter: ComicChapter,
    page: Int,
    pageCount: Int,
    onSeek: (Int) -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit
) {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(BarClear, BarTop)))
            .navigationBarsPadding()
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (pageCount > 1) {
                Slider(
                    value = page.coerceIn(0, pageCount - 1).toFloat(),
                    onValueChange = { value -> onSeek(value.roundToInt()) },
                    valueRange = 0f..(pageCount - 1).toFloat(),
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = Coral400,
                        activeTrackColor = Coral400,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f)
                    )
                )
                Spacer(Modifier.width(10.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
            PagePill(text = pageCounter(page + 1, pageCount), emphasized = true)
        }
        Spacer(Modifier.height(2.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onPrevChapter, enabled = chapter.hasPrev) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = if (chapter.hasPrev) 1f else 0.3f),
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = strings.prevChapter,
                    color = Color.White.copy(alpha = if (chapter.hasPrev) 1f else 0.3f),
                    style = MaterialTheme.typography.labelLarge
                )
            }
            Text(
                text = strings.readerHint,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            TextButton(onClick = onNextChapter, enabled = chapter.hasNext) {
                Text(
                    text = strings.nextChapter,
                    color = Color.White.copy(alpha = if (chapter.hasNext) 1f else 0.3f),
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = if (chapter.hasNext) 1f else 0.3f),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
