package com.kkabi.comicviewer.ui.novel

/**
 * 소설 본문을 페이지로 나누는 순수 계산.
 *
 * Compose의 `TextMeasurer`는 JVM 유닛 테스트에서 쓸 수 없으므로, "글자를 줄로 나누는 일"만
 * [NovelTextMetrics]로 빼 두고 페이지 채우기·위치 계산은 여기서 한다. 화면은
 * `rememberTextMeasurer()`로 만든 측정기([NovelPageTextMetrics])를 넘긴다.
 *
 * 페이지는 **줄 단위**로 채운다. 한 문단이 페이지 높이를 넘으면 줄 경계에서 두 쪽으로 나뉘고,
 * 화면은 나뉜 조각을 줄바꿈(`\n`)으로 이어 그린다. 그래야 다시 배치할 때 폭에 따라 줄이 달라지지 않는다.
 *
 * 읽던 자리는 [NovelAnchor](블록 번호 + 블록 안 글자 위치) 하나로 기억한다. 글자 크기·줄 간격·여백이
 * 바뀌어 페이지가 다시 나뉘어도, 스크롤 ↔ 페이지를 오가도 이 자리로 돌아온다.
 * (스크롤 모드에서의 항목 번호 ↔ 블록 번호 변환은 [NovelContent.scrollItemOf]·[NovelContent.anchorOfScrollItem].)
 */

/** 본문 블록의 종류. 작품명·화 제목·구분선은 본문 앞에만 온다. */
enum class NovelBlockKind { SERIES, TITLE, RULE, PARAGRAPH }

/**
 * 본문 한 덩어리.
 *
 * @param text 그릴 글자(구분선은 빈 문자열)
 * @param paragraphIndex 문단이면 `paragraphs`에서의 위치, 제목·구분선이면 null
 * @param heightPx 글자 없는 블록(구분선)의 높이
 * @param spacingBeforePx 이 블록 **앞**에 두는 빈칸. 페이지의 첫 블록이면 쓰지 않는다.
 */
data class NovelBlock(
    val kind: NovelBlockKind,
    val text: String = "",
    val paragraphIndex: Int? = null,
    val heightPx: Float = 0f,
    val spacingBeforePx: Float = 0f
)

/**
 * 잰 줄 하나.
 *
 * @param text 그 줄에 그릴 글자(끝의 빈칸은 뺀 것)
 * @param heightPx 줄 높이(px)
 * @param startOffset 블록 안에서 이 줄이 시작하는 글자 위치
 */
data class NovelLine(val text: String, val heightPx: Float, val startOffset: Int)

/** 문단(또는 제목) 하나를 폭 [widthPx]에서 줄로 나눈다. 화면은 Compose `TextMeasurer`로 구현한다. */
fun interface NovelTextMetrics {
    fun lines(text: String, kind: NovelBlockKind, widthPx: Float): List<NovelLine>
}

/**
 * 읽던 자리. [blockIndex]는 본문 블록 번호, [offset]은 그 블록 안의 글자 위치다.
 *
 * 문단 하나가 페이지를 넘어가도 "몇 번째 블록의 몇 번째 글자"는 그대로라, 페이지가 다시 나뉘어도
 * 같은 자리를 찾을 수 있다.
 */
data class NovelAnchor(val blockIndex: Int, val offset: Int = 0) {
    companion object {
        val START = NovelAnchor(0, 0)
    }
}

/**
 * 한 페이지에 놓인 덩어리. 문단이 페이지를 넘어가면 양쪽 페이지에 하나씩 들어간다.
 *
 * @param text 그릴 글자(여러 줄이면 `\n`으로 이어 둔 것)
 * @param startOffset·[endOffset] 원래 블록 안에서의 글자 범위(읽던 자리 계산용)
 * @param firstInBlock 이 덩어리가 블록의 시작인지(앞 빈칸을 둘지 결정)
 * @param lastInBlock 이 덩어리가 블록의 끝인지
 * @param heightPx 글자 없는 블록(구분선)의 높이
 */
data class NovelPageBlock(
    val kind: NovelBlockKind,
    val text: String,
    val blockIndex: Int,
    val startOffset: Int,
    val endOffset: Int,
    val firstInBlock: Boolean,
    val lastInBlock: Boolean,
    val spacingBeforePx: Float,
    val heightPx: Float = 0f
) {
    /** 이 덩어리가 [anchor]를 담고 있는지. */
    fun contains(anchor: NovelAnchor): Boolean =
        blockIndex == anchor.blockIndex && anchor.offset >= startOffset && anchor.offset < endOffset
}

/** 페이지 한 장. */
data class NovelPage(val blocks: List<NovelPageBlock>) {

    /** 이 페이지가 [anchor]를 담고 있는지. */
    fun contains(anchor: NovelAnchor): Boolean {
        if (blocks.isEmpty()) return false
        val first = blocks.first()
        val last = blocks.last()
        val startsAfter = first.blockIndex > anchor.blockIndex ||
            (first.blockIndex == anchor.blockIndex && first.startOffset > anchor.offset)
        if (startsAfter || last.blockIndex < anchor.blockIndex) return false
        if (last.blockIndex == anchor.blockIndex) {
            // 글자가 있는 블록은 글자 범위 끝에서 자른다. 글자가 없는 블록(구분선)만 올라간 페이지는
            // 그 블록 자체([anchor.offset] 0)를 담는다 — 그래야 그 페이지로 다시 찾아갈 수 있다.
            val hasText = last.endOffset > last.startOffset
            if (hasText && last.endOffset <= anchor.offset) return false
        }
        return true
    }
}

/** 나뉜 페이지들. 항상 한 장 이상이다(빈 본문도 빈 페이지 한 장). */
data class NovelPages(val pages: List<NovelPage>) {

    val count: Int get() = pages.size

    /**
     * 본문 문단 블록이 하나라도 있는지. 제목·구분선만 있는 화는 false다.
     *
     * 페이지에는 제목·구분선 블록이 늘 들어가므로 [NovelPage.blocks]가 비었는지로는 본문 유무를 알 수 없다.
     */
    val hasParagraphs: Boolean by lazy {
        pages.any { page -> page.blocks.any { it.kind == NovelBlockKind.PARAGRAPH } }
    }

    /**
     * [page]에 "본문이 없어요" 안내를 그릴지.
     *
     * 문단이 하나도 없는 화에서만, 본문 머리(작품명·제목·구분선)가 끝나는 마지막 페이지에 붙인다.
     * 문단이 있는 화라면 머리만 올라간 페이지에도 안내를 그리지 않는다.
     */
    fun showsEmptyBodyNotice(page: Int): Boolean =
        !hasParagraphs && pages.isNotEmpty() && page == pages.lastIndex

    /** [page]의 첫 글자 자리. 페이지를 넘길 때 화면이 기억해 둔다. */
    fun anchorOf(page: Int): NovelAnchor {
        val target = pages.getOrNull(page) ?: pages.lastOrNull() ?: return NovelAnchor.START
        // 구분선처럼 글자가 없는 블록은 자리로 쓰지 않는다(그 자리로는 페이지를 되찾을 수 없다).
        val first = target.blocks.firstOrNull { it.endOffset > it.startOffset }
            ?: target.blocks.firstOrNull()
            ?: return NovelAnchor.START
        return NovelAnchor(first.blockIndex, first.startOffset)
    }

    /**
     * [anchor]가 들어 있는 페이지. 범위를 벗어난 자리(본문이 줄어든 경우 등)면 가장 가까운 페이지,
     * 아무 데도 없으면 마지막 페이지를 돌려준다.
     */
    fun pageOf(anchor: NovelAnchor): Int {
        if (pages.isEmpty()) return 0
        pages.forEachIndexed { index, page ->
            if (page.contains(anchor)) return index
        }
        // 담긴 페이지가 없다 — anchor보다 뒤에서 시작하는 첫 페이지, 없으면 마지막 페이지.
        val next = pages.indexOfFirst { page ->
            val first = page.blocks.firstOrNull() ?: return@indexOfFirst false
            first.blockIndex > anchor.blockIndex ||
                (first.blockIndex == anchor.blockIndex && first.startOffset > anchor.offset)
        }
        return if (next >= 0) next else pages.lastIndex
    }
}

/**
 * 리더가 그리는 본문의 순서: 작품명(있으면) → 화 제목 → 구분선 → 문단들.
 *
 * 스크롤 모드의 목록 항목(0 = 제목 묶음, 1부터 문단)과 페이지 모드의 블록 번호를 서로 바꾸는
 * 계산도 여기에 모아 두어, 두 모드가 같은 자리를 가리키게 한다([NovelReaderScreen]).
 */
data class NovelContent(
    val series: String?,
    val title: String,
    val paragraphs: List<String>
) {

    /** 본문 앞에 붙는 블록 수(작품명이 있으면 3, 없으면 2). */
    val headerBlockCount: Int get() = if (series.isNullOrBlank()) 2 else 3

    /** 블록 목록. 빈칸(px)은 화면의 dp 값을 그대로 받는다. */
    fun blocks(spacing: NovelBlockSpacing): List<NovelBlock> {
        val blocks = ArrayList<NovelBlock>(headerBlockCount + paragraphs.size)
        val hasSeries = !series.isNullOrBlank()
        if (hasSeries) {
            blocks.add(
                NovelBlock(
                    kind = NovelBlockKind.SERIES,
                    text = series.orEmpty(),
                    spacingBeforePx = 0f
                )
            )
        }
        blocks.add(
            NovelBlock(
                kind = NovelBlockKind.TITLE,
                text = title,
                spacingBeforePx = if (hasSeries) spacing.seriesToTitlePx else 0f
            )
        )
        blocks.add(
            NovelBlock(
                kind = NovelBlockKind.RULE,
                heightPx = spacing.ruleHeightPx,
                spacingBeforePx = spacing.titleToRulePx
            )
        )
        paragraphs.forEachIndexed { index, paragraph ->
            blocks.add(
                NovelBlock(
                    kind = NovelBlockKind.PARAGRAPH,
                    text = paragraph,
                    paragraphIndex = index,
                    spacingBeforePx = if (index == 0) spacing.ruleToBodyPx else spacing.paragraphPx
                )
            )
        }
        return blocks
    }

    /** 이 블록이 몇 번째 문단인지. 제목·구분선이면 null. */
    fun paragraphIndexOf(blockIndex: Int): Int? =
        (blockIndex - headerBlockCount).takeIf { it in paragraphs.indices }

    /** 스크롤 목록의 항목 번호(0 = 제목 묶음, 1부터 문단) → 블록 번호. */
    fun anchorOfScrollItem(itemIndex: Int): NovelAnchor {
        if (itemIndex <= 0) return NovelAnchor.START
        val paragraph = (itemIndex - 1).coerceIn(0, (paragraphs.size - 1).coerceAtLeast(0))
        return NovelAnchor(headerBlockCount + paragraph, 0)
    }

    /** 읽던 자리 → 스크롤 목록의 항목 번호. 본문 앞(제목·구분선)이면 0. */
    fun scrollItemOf(anchor: NovelAnchor): Int {
        val paragraph = paragraphIndexOf(anchor.blockIndex) ?: return 0
        return paragraph + 1
    }

    companion object {
        fun of(chapter: NovelChapterView): NovelContent = NovelContent(
            series = chapter.seriesTitle?.trim()?.takeIf { it.isNotEmpty() },
            title = chapter.title.trim(),
            paragraphs = chapter.paragraphs
        )
    }
}

/**
 * 블록 사이 빈칸(px). 화면이 dp 값을 px로 바꿔 넘기고, 페이지 나누기와 그리기가 **같은 값**을 쓴다.
 *
 * @param seriesToTitlePx 작품명 ↔ 화 제목
 * @param titleToRulePx 화 제목 ↔ 구분선
 * @param ruleToBodyPx 구분선 ↔ 첫 문단
 * @param paragraphPx 문단 ↔ 문단
 * @param ruleHeightPx 구분선 두께
 */
data class NovelBlockSpacing(
    val seriesToTitlePx: Float = 0f,
    val titleToRulePx: Float = 0f,
    val ruleToBodyPx: Float = 0f,
    val paragraphPx: Float = 0f,
    val ruleHeightPx: Float = 0f
)

/** 본문 블록을 페이지로 채운다. [NovelPaginator.paginate] 참고. */
object NovelPaginator {

    /**
     * [blocks]를 높이 [heightPx]·폭 [widthPx]에 맞춰 페이지로 나눈다.
     *
     * - 페이지의 첫 블록 앞에는 [NovelBlock.spacingBeforePx]를 두지 않는다(페이지마다 빈칸이 겹치지 않게).
     * - 한 줄이 페이지보다 커도 그 줄은 놓고 넘어간다(무한 반복 방지). 실제로는 글자 크기가 화면보다
     *   커야 하는 경우라 드물다.
     * - 본문이 비어 있으면 빈 페이지 한 장을 돌려준다([NovelPages.count]가 0이 되지 않게).
     */
    fun paginate(
        blocks: List<NovelBlock>,
        widthPx: Float,
        heightPx: Float,
        metrics: NovelTextMetrics
    ): NovelPages {
        val safeWidth = widthPx.coerceAtLeast(1f)
        val safeHeight = heightPx.coerceAtLeast(1f)

        val pages = ArrayList<NovelPage>()
        var current = ArrayList<NovelPageBlock>()
        var used = 0f

        fun flush() {
            if (current.isNotEmpty()) {
                pages.add(NovelPage(current))
                current = ArrayList()
                used = 0f
            }
        }

        blocks.forEachIndexed { blockIndex, block ->
            if (block.kind == NovelBlockKind.RULE || block.text.isBlank()) {
                val height = block.heightPx
                if (height > 0f) {
                    val gap = if (current.isEmpty()) 0f else block.spacingBeforePx
                    if (current.isNotEmpty() && used + gap + height > safeHeight) flush()
                    val top = if (current.isEmpty()) 0f else gap
                    current.add(
                        NovelPageBlock(
                            kind = block.kind,
                            text = "",
                            blockIndex = blockIndex,
                            startOffset = 0,
                            endOffset = 0,
                            firstInBlock = true,
                            lastInBlock = true,
                            spacingBeforePx = top,
                            heightPx = height
                        )
                    )
                    used += top + height
                }
                return@forEachIndexed
            }

            val lines = metrics.lines(block.text, block.kind, safeWidth)
            if (lines.isEmpty()) return@forEachIndexed

            var lineIndex = 0
            while (lineIndex < lines.size) {
                // 이 페이지에 이 줄이 (앞 빈칸까지) 들어가지 않으면 새 페이지로 넘긴다.
                if (current.isNotEmpty()) {
                    val gap = if (lineIndex == 0) block.spacingBeforePx else 0f
                    if (used + gap + lines[lineIndex].heightPx > safeHeight) flush()
                }
                val firstChunk = lineIndex == 0
                val spacing = if (current.isEmpty() || !firstChunk) 0f else block.spacingBeforePx
                val startOffset = lines[lineIndex].startOffset
                var endOffset = startOffset
                var chunkHeight = 0f
                var placed = 0
                val text = StringBuilder()

                while (lineIndex < lines.size) {
                    val line = lines[lineIndex]
                    val fits = used + spacing + chunkHeight + line.heightPx <= safeHeight
                    // 페이지가 이미 찼고 이 줄이 안 들어가면 다음 페이지로 넘긴다.
                    if (!fits && placed > 0) break
                    if (!fits && current.isNotEmpty()) break
                    if (placed > 0) text.append('\n')
                    text.append(line.text)
                    chunkHeight += line.heightPx
                    endOffset = line.startOffset + line.text.length
                    placed++
                    lineIndex++
                }
                if (placed == 0) {
                    // 빈 페이지에도 한 줄이 들어가지 않을 만큼 페이지가 낮다 — 그 줄만 놓고 넘어간다.
                    val line = lines[lineIndex]
                    text.append(line.text)
                    endOffset = line.startOffset + line.text.length
                    chunkHeight = line.heightPx
                    lineIndex++
                }

                current.add(
                    NovelPageBlock(
                        kind = block.kind,
                        text = text.toString(),
                        blockIndex = blockIndex,
                        startOffset = startOffset,
                        endOffset = endOffset,
                        firstInBlock = firstChunk,
                        lastInBlock = lineIndex >= lines.size,
                        spacingBeforePx = spacing
                    )
                )
                used += spacing + chunkHeight
                if (lineIndex < lines.size) flush()
            }
        }

        flush()
        if (pages.isEmpty()) pages.add(NovelPage(emptyList()))
        return NovelPages(pages)
    }
}
