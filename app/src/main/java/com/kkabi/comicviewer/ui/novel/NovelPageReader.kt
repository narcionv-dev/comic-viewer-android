package com.kkabi.comicviewer.ui.novel

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.viewer.AutoNextChapter
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** 페이지 모드에서 본문 위·아래로 비워 두는 최소 여백(상태 바 아래·화면 아래). */
private val PageTopGap = 8.dp
private val PageBottomGap = 40.dp

/** 마지막 페이지에서 한 번 더 밀어 다음 화를 열 때 필요한 거리. */
private val PullThreshold = 48.dp

/**
 * 페이지 리더의 pager와 바깥에서 온 읽던 자리([NovelAnchor])를 맞추는 규칙.
 *
 * 화면 없이 확인할 수 있도록 판단만 따로 모아 둔다([NovelPageSyncTest]).
 */
internal object NovelPageSync {

    /** 읽던 자리가 있는 페이지. 페이지 수를 벗어나면 가까운 쪽(마지막 페이지)으로 당긴다. */
    fun target(pages: NovelPages, anchor: NovelAnchor): Int =
        pages.pageOf(anchor).coerceIn(0, (pages.count - 1).coerceAtLeast(0))

    /**
     * pager가 보고한 [page]를 읽던 자리로 받아들일지.
     *
     * [first]는 이 수집에서 처음 온 값인지다. pager는 읽던 자리로 옮겨가기 **전**의 값을 먼저
     * 내놓으므로(대개 첫 페이지), 그 값을 그대로 받으면 읽던 자리가 첫 페이지로 덮여
     * 스크롤에서 넘어올 때 1페이지로 튄다. 첫 값은 이미 그 자리일 때만 받아들인다.
     */
    fun adopts(first: Boolean, page: Int, target: Int): Boolean = !first || page == target
}

/**
 * 페이지 모드 본문.
 *
 * - [NovelPaginator]가 [NovelBlockSpacing]과 지금 글자 설정으로 나눈 페이지를 [HorizontalPager]로 한 장씩 보여 준다.
 * - 좌우 스와이프·좌/우 탭으로 페이지를 넘기고, 가운데 탭으로 위아래 HUD를 토글한다.
 * - 첫 페이지에서 왼쪽, 마지막 페이지에서 오른쪽으로 더 가면 이전 화·다음 화로 넘어간다
 *   (마지막 페이지에서 한 번 더 미는 것도 같다). 다음 화가 없으면 [onLastChapter]로만 알린다.
 * - 페이지가 바뀔 때마다 첫 글자 자리([NovelAnchor])를 [onAnchorChanged]로 알려, 글자 설정이 바뀌어
 *   페이지가 다시 나뉘어도 읽던 자리로 돌아오게 한다.
 */
@Composable
fun NovelPageReader(
    chapter: NovelChapterView,
    settings: NovelReaderSettings,
    palette: NovelPalette,
    anchor: NovelAnchor,
    restored: Boolean,
    onAnchorChanged: (NovelAnchor) -> Unit,
    onPageChanged: (Int, Int) -> Unit,
    onToggleBars: () -> Unit,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onLastChapter: () -> Unit,
    onUserInteract: () -> Unit
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val scope = rememberCoroutineScope()

    val content = remember(chapter.url, chapter.seriesTitle, chapter.title, chapter.paragraphs) {
        NovelContent.of(chapter)
    }
    val spacing = remember(density) {
        NovelBlockSpacing(
            seriesToTitlePx = with(density) { 6.dp.toPx() },
            titleToRulePx = with(density) { 14.dp.toPx() },
            ruleToBodyPx = with(density) { 18.dp.toPx() },
            paragraphPx = with(density) { 14.dp.toPx() },
            ruleHeightPx = with(density) { 1.dp.toPx() }
        )
    }
    val blocks = remember(content, spacing) { content.blocks(spacing) }
    val metrics = remember(measurer, settings.fontSizeSp, settings.lineHeight) {
        NovelPageTextMetrics(measurer, settings)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val marginPx = with(density) { settings.marginDp.dp.toPx() }
        val topInsetPx = WindowInsets.statusBars.getTop(density).toFloat()
        val gapsPx = with(density) { (PageTopGap + PageBottomGap).toPx() }
        // 측정값과 실제 그리기의 반올림 차이로 마지막 줄이 잘리지 않도록 조금 남겨 둔다.
        val safetyPx = with(density) { 8.dp.toPx() }
        val widthPx = (constraints.maxWidth - marginPx * 2f).coerceAtLeast(1f)
        val heightPx =
            (constraints.maxHeight - topInsetPx - gapsPx - safetyPx).coerceAtLeast(1f)

        val pages = remember(blocks, widthPx, heightPx, metrics) {
            NovelPaginator.paginate(blocks, widthPx, heightPx, metrics)
        }
        val pageCount = pages.count
        val pagerState = rememberPagerState(
            initialPage = NovelPageSync.target(pages, anchor)
        ) { pageCount }

        // 바깥에서 온 읽던 자리. 이 효과는 페이지가 다시 나뉠 때만 다시 시작하므로, 그 사이에
        // 자리가 바뀌어도 지금 값을 읽도록 최신 상태를 들고 있는다.
        val readingAnchor by rememberUpdatedState(anchor)

        // 읽던 자리가 바뀌거나(스크롤 → 페이지 전환), 글자 크기·줄 간격·여백이 바뀌어 페이지가 다시
        // 나뉘면 그 자리의 페이지로 맞춘다. 이미 그 자리면 아무것도 하지 않는다.
        LaunchedEffect(pagerState, pages, anchor) {
            val target = NovelPageSync.target(pages, anchor)
            if (pagerState.currentPage != target) pagerState.scrollToPage(target)
        }

        // 페이지가 바뀔 때마다 화면에 알리고, 사용자가 넘긴 페이지를 읽던 자리로 기억한다.
        // 처음 온 값은 pager가 읽던 자리로 옮겨가기 전의 값일 수 있으므로 그대로 받지 않는다.
        LaunchedEffect(pagerState, pages) {
            var first = true
            snapshotFlow { pagerState.currentPage }
                .distinctUntilChanged()
                .collect { raw ->
                    val page = raw.coerceIn(0, (pages.count - 1).coerceAtLeast(0))
                    onPageChanged(page, pages.count)
                    val adopt = NovelPageSync.adopts(
                        first = first,
                        page = page,
                        target = NovelPageSync.target(pages, readingAnchor)
                    )
                    first = false
                    // 첫 값이 아직 읽던 자리가 아니면 버린다 — 그 값으로 읽던 자리를 덮으면
                    // 스크롤에서 넘어온 자리가 첫 페이지로 튄다.
                    if (adopt) onAnchorChanged(pages.anchorOf(page))
                }
        }

        // 마지막 페이지에서 다음 방향으로 한 번 더 밀면 다음 화(또는 마지막 화 안내).
        val thresholdPx = with(density) { PullThreshold.toPx() }
        var pullPx by remember(chapter.url) { mutableFloatStateOf(0f) }
        val pullConnection = remember(chapter.url, restored) {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    onUserInteract()
                    if (!restored) return Offset.Zero
                    if (available.x >= 0f) {
                        pullPx = 0f
                        return Offset.Zero
                    }
                    pullPx = (pullPx - available.x).coerceAtLeast(0f)
                    if (AutoNextChapter.isForwardPull(pagerState.canScrollForward, pullPx, thresholdPx)) {
                        pullPx = 0f
                        if (chapter.hasNext) onNextChapter() else onLastChapter()
                    }
                    return Offset.Zero
                }
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(pullConnection),
            beyondViewportPageCount = 1
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(chapter.url, page, pageCount) {
                        detectTapGestures { position ->
                            onUserInteract()
                            val third = size.width / 3f
                            val target = AutoNextChapter.tapTarget(
                                x = position.x,
                                page = page,
                                third = third,
                                reversed = false
                            )
                            when (AutoNextChapter.tapAction(target, pageCount, chapter.hasNext)) {
                                AutoNextChapter.TapAction.PAGE -> target?.let { next ->
                                    scope.launch { pagerState.animateScrollToPage(next) }
                                }

                                AutoNextChapter.TapAction.OPEN_NEXT -> onNextChapter()

                                AutoNextChapter.TapAction.ANNOUNCE_LAST -> onLastChapter()

                                AutoNextChapter.TapAction.TOGGLE_BARS -> onToggleBars()

                                // 첫 페이지에서 이전 방향 — 이전 화가 있으면 그쪽으로.
                                AutoNextChapter.TapAction.NONE -> if (chapter.hasPrev) onPrevChapter()
                            }
                        }
                    }
            ) {
                NovelPageContent(
                    page = pages.pages.getOrNull(page),
                    showEmptyBody = pages.showsEmptyBodyNotice(page),
                    settings = settings,
                    palette = palette
                )
            }
        }
    }
}

/**
 * 페이지 한 장을 그린다. 빈칸·구분선 두께는 페이지를 나눌 때 쓴 값과 같다.
 *
 * [showEmptyBody]는 본문 문단이 하나도 없는 화에서만 참이다. 제목·구분선 같은 블록은 있어도
 * 문단이 없으면, 스크롤 모드와 같은 "본문이 없어요" 안내를 본문 머리 아래에 붙인다.
 */
@Composable
private fun NovelPageContent(
    page: NovelPage?,
    showEmptyBody: Boolean,
    settings: NovelReaderSettings,
    palette: NovelPalette
) {
    if (page == null) return
    val density = LocalDensity.current
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(
                start = settings.marginDp.dp,
                end = settings.marginDp.dp,
                top = PageTopGap,
                bottom = PageBottomGap
            )
    ) {
        page.blocks.forEach { block ->
            val spacing = with(density) { block.spacingBeforePx.toDp() }
            if (block.kind == NovelBlockKind.RULE) {
                Spacer(Modifier.height(spacing))
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .height(with(density) { block.heightPx.toDp() })
                        .background(palette.divider)
                )
            } else {
                Text(
                    text = block.text,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = spacing),
                    style = novelTextStyle(block.kind, settings).copy(
                        color = if (block.kind == NovelBlockKind.SERIES) palette.secondary else palette.content
                    ),
                    overflow = TextOverflow.Clip
                )
            }
        }
        if (showEmptyBody) {
            // 본문이 없는 화 — 스크롤 모드와 같은 안내를 보여 준다(빈 화면이 되지 않게).
            Text(
                text = strings.novelEmptyBody,
                modifier = Modifier.padding(top = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = palette.secondary
            )
        }
    }
}

/** 본문 블록 하나의 글자 모양. 재는 쪽과 그리는 쪽이 **같은 값**을 쓴다. */
fun novelTextStyle(kind: NovelBlockKind, settings: NovelReaderSettings): TextStyle = when (kind) {
    NovelBlockKind.SERIES -> TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Normal
    )

    NovelBlockKind.TITLE -> TextStyle(
        fontSize = (settings.fontSizeSp + 3f).sp,
        lineHeight = ((settings.fontSizeSp + 3f) * settings.lineHeight).sp,
        fontWeight = FontWeight.Bold
    )

    NovelBlockKind.PARAGRAPH -> TextStyle(
        fontSize = settings.fontSizeSp.sp,
        lineHeight = (settings.fontSizeSp * settings.lineHeight).sp
    )

    NovelBlockKind.RULE -> TextStyle()
}

/**
 * Compose `TextMeasurer`로 [NovelTextMetrics]를 구현한다.
 *
 * 한 문단을 지금 폭에서 배치하고, 그 결과의 줄마다 글자 범위·높이를 뽑는다. 줄 끝의 빈칸은 빼 두어
 * 페이지 조각을 `\n`으로 이어 그릴 때 다시 배치되지 않게 한다.
 */
class NovelPageTextMetrics(
    private val measurer: TextMeasurer,
    private val settings: NovelReaderSettings
) : NovelTextMetrics {

    override fun lines(text: String, kind: NovelBlockKind, widthPx: Float): List<NovelLine> {
        if (text.isBlank()) return emptyList()
        val layout = measurer.measure(
            text = AnnotatedString(text),
            style = novelTextStyle(kind, settings),
            overflow = TextOverflow.Clip,
            softWrap = true,
            maxLines = Int.MAX_VALUE,
            constraints = Constraints(maxWidth = widthPx.toInt().coerceAtLeast(1))
        )
        val lines = ArrayList<NovelLine>(layout.lineCount)
        for (index in 0 until layout.lineCount) {
            val start = layout.getLineStart(index)
            val end = layout.getLineEnd(index, visibleEnd = true).coerceIn(start, text.length)
            val height = layout.getLineBottom(index) - layout.getLineTop(index)
            lines.add(
                NovelLine(
                    text = text.substring(start, end),
                    heightPx = height.coerceAtLeast(1f),
                    startOffset = start
                )
            )
        }
        return lines
    }
}
