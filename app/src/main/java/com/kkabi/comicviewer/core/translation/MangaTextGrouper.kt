package com.kkabi.comicviewer.core.translation

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 일본어 만화 OCR 글자줄을 "번역할 한 덩어리(말풍선·효과음·캡션)"로 묶는 순수 규칙.
 *
 * - 세로쓰기(たてがき)는 **오른쪽 열 → 왼쪽 열**, 각 열은 **위 → 아래** 순서로 읽는다.
 * - 같은 블록이거나 서로 바짝 붙은 줄만 합치고, 떨어진 말풍선은 절대 합치지 않는다.
 * - 일본어가 한 글자도 없는 줄(영어·숫자만)은 번역 대상에서 뺀다.
 * - 대사 / 효과음(SFX) / 캡션 / 미정으로 나눈다.
 */
class MangaTextGrouper(
    /** 같은 블록 안 줄 사이 허용 간격(줄 높이 배수) */
    private val sameBlockGapFactor: Float = 1.2f,
    /** 다른 블록이라도 이만큼 바짝 붙어 있으면 같은 말풍선으로 본다(줄 높이 배수) */
    private val crossBlockGapFactor: Float = 0.35f,
    /** 다른 블록 합치기에 필요한 가로 겹침 비율 */
    private val minOverlapRatio: Float = 0.5f
) {

    private class Draft(
        val lines: MutableList<OcrRegion>,
        val orientation: TextOrientation,
        val blockIds: MutableSet<Int>,
        var box: IntBox
    )

    /**
     * [raw] 글자줄들을 읽을 순서대로 묶어 번역 덩어리로 만든다.
     * [pageWidth]·[pageHeight]를 주면 캡션 판정(가장자리·너비 비율)에 쓴다(0이면 이미지 크기를 모르는 것으로 본다).
     */
    fun group(raw: List<OcrRegion>, pageWidth: Int = 0, pageHeight: Int = 0): List<OcrRegion> {
        val lines = raw
            .map { region ->
                val text = region.text.trim()
                val box = region.boundingBox
                if (text.isEmpty() || !box.isValid) null
                else region.copy(
                    text = text,
                    orientation = if (region.orientation == TextOrientation.VERTICAL || looksVertical(box, text)) {
                        TextOrientation.VERTICAL
                    } else {
                        TextOrientation.HORIZONTAL
                    }
                )
            }
            .filterNotNull()
            .sortedWith(compareBy({ it.blockId }, { it.boundingBox.top }, { it.boundingBox.left }, { it.id }))

        val drafts = ArrayList<Draft>()
        for (line in lines) {
            var best: Draft? = null
            var bestGap = Float.MAX_VALUE
            for (draft in drafts) {
                if (draft.orientation != line.orientation) continue
                val gap = mergeGapOrNull(draft, line) ?: continue
                if (gap < bestGap) {
                    bestGap = gap
                    best = draft
                }
            }
            if (best != null) {
                best.lines.add(line)
                best.blockIds.add(line.blockId)
                best.box = best.box.union(line.boundingBox)
            } else {
                drafts.add(
                    Draft(
                        lines = mutableListOf(line),
                        orientation = line.orientation,
                        blockIds = mutableSetOf(line.blockId),
                        box = line.boundingBox
                    )
                )
            }
        }

        return drafts
            .map { draft -> toGroupedRegion(draft, pageWidth, pageHeight) }
            .sortedWith(
                compareBy(
                    { it.orientation != TextOrientation.VERTICAL },
                    { it.boundingBox.top },
                    { it.boundingBox.left }
                )
            )
            .mapIndexed { index, region -> region.copy(id = index) }
    }

    /**
     * [line]을 [draft]에 합쳐도 되는지. 합칠 수 있으면 정규화한 간격(줄 크기 대비 0 이상)을,
     * 아니면 null.
     */
    private fun mergeGapOrNull(draft: Draft, line: OcrRegion): Float? {
        val box = draft.box
        val other = line.boundingBox
        val sameBlock = line.blockId != 0 && line.blockId in draft.blockIds
        return when (draft.orientation) {
            TextOrientation.HORIZONTAL -> {
                val minH = min(box.height, other.height).coerceAtLeast(1)
                val overlap = min(box.right, other.right) - max(box.left, other.left)
                val overlapRatio = overlap.toFloat() / min(box.width, other.width).coerceAtLeast(1)
                val gap = box.verticalGap(other)
                if (gap < -minH) return null // 세로로 거의 겹치면 같은 줄이지 다음 줄이 아니다
                if (overlapRatio < minOverlapRatio) return null
                val normalized = if (gap <= 0) 0f else gap.toFloat() / minH
                val limit = if (sameBlock) sameBlockGapFactor else crossBlockGapFactor
                if (normalized <= limit) normalized else null
            }

            TextOrientation.VERTICAL -> {
                val minW = min(box.width, other.width).coerceAtLeast(1)
                val overlap = min(box.bottom, other.bottom) - max(box.top, other.top)
                val overlapRatio = overlap.toFloat() / min(box.height, other.height).coerceAtLeast(1)
                val gap = box.horizontalGap(other)
                if (gap < -minW) return null
                if (overlapRatio < minOverlapRatio) return null
                val normalized = if (gap <= 0) 0f else gap.toFloat() / minW
                val limit = if (sameBlock) sameBlockGapFactor else crossBlockGapFactor
                if (normalized <= limit) normalized else null
            }
        }
    }

    private fun toGroupedRegion(draft: Draft, pageWidth: Int, pageHeight: Int): OcrRegion {
        val ordered = when (draft.orientation) {
            TextOrientation.HORIZONTAL -> draft.lines.sortedWith(
                compareBy<OcrRegion>({ it.boundingBox.top }, { it.boundingBox.left }, { it.id })
            )

            TextOrientation.VERTICAL -> restoreVerticalOrder(draft.lines)
        }
        val text = ordered.joinToString("\n") { it.text.trim() }.trim()
        val confidence = draft.lines.minOf { it.confidence }.coerceIn(0f, 1f)
        return OcrRegion(
            id = 0,
            text = text,
            boundingBox = draft.box,
            confidence = confidence,
            orientation = draft.orientation,
            blockId = ordered.firstOrNull()?.blockId ?: 0,
            lineId = 0,
            type = classify(text, draft.box, draft.orientation, pageWidth, pageHeight)
        ).let { base ->
            // 줄 번호는 읽는 순서(0부터)를 남긴다.
            base.copy(lineId = ordered.size - 1)
        }
    }

    companion object {

        // ------------------------------------------------------------ 세로쓰기

        /**
         * 세로쓰기 줄(열)을 읽는 순서로 정렬한다: **오른쪽 열 → 왼쪽 열**, 같은 열 안은 **위 → 아래**.
         * 일본어 세로쓰기는 오른쪽에서 왼쪽으로 열을 넘기며 읽는다.
         */
        fun restoreVerticalOrder(lines: List<OcrRegion>): List<OcrRegion> {
            if (lines.size <= 1) return lines
            val averageWidth = lines.map { it.boundingBox.width.coerceAtLeast(1) }.average().toFloat().coerceAtLeast(1f)
            val columnTolerance = averageWidth * 0.45f
            // 먼저 오른쪽(centerX 큰 것)부터, 같은 열로 묶이는 것은 위부터.
            val sorted = lines.sortedWith(
                compareByDescending<OcrRegion> { it.boundingBox.centerX }.thenBy { it.boundingBox.top }
            )
            // 열 기준이 흔들리지 않도록 centerX가 tolerance 안에 있는 것들을 한 열로 본다.
            val columns = ArrayList<MutableList<OcrRegion>>()
            for (line in sorted) {
                val cx = line.boundingBox.centerX
                val column = columns.lastOrNull()
                if (column != null && abs(column.first().boundingBox.centerX - cx) <= columnTolerance) {
                    column.add(line)
                } else {
                    columns.add(mutableListOf(line))
                }
            }
            return columns.flatMap { column ->
                column.sortedWith(compareBy<OcrRegion>({ it.boundingBox.top }, { it.boundingBox.left }))
            }
        }

        /** 글자줄 상자만 보고 세로쓰기인지 추정한다(세로로 길고 글자가 둘 이상). */
        fun looksVertical(box: IntBox, text: String): Boolean {
            val compact = text.filter { !it.isWhitespace() }
            if (compact.length < 2) return false
            return box.height > box.width * 1.15f
        }

        fun detectOrientation(box: IntBox, text: String): TextOrientation =
            if (looksVertical(box, text)) TextOrientation.VERTICAL else TextOrientation.HORIZONTAL

        // ------------------------------------------------------------ 일본어 판별

        /** 히라가나·가타카나·한자 등 번역할 일본어 글자가 하나라도 있는지. 기호(ー·・)만 있으면 아니다. */
        fun containsJapanese(text: String): Boolean {
            for (c in text) {
                if (isJapaneseLetter(c)) return true
            }
            return false
        }

        fun isJapaneseLetter(c: Char): Boolean {
            val code = c.code
            return when {
                code in 0x3041..0x3096 -> true // 히라가나
                code in 0x30A1..0x30FA -> true // 가타카나(ー·・ 제외)
                code in 0x4E00..0x9FFF -> true // 한자
                code in 0x3400..0x4DBF -> true // 한자 확장 A
                code in 0xFF66..0xFF9D -> true // 반각 가타카나
                else -> false
            }
        }

        private fun isKatakanaLetter(c: Char): Boolean {
            val code = c.code
            return code in 0x30A1..0x30FA || code in 0xFF66..0xFF9D
        }

        private fun isSymbolLike(c: Char): Boolean = !c.isLetterOrDigit() || c.isWhitespace()

        // ------------------------------------------------------------ 분류

        /**
         * 묶인 글자를 대사·효과음·캡션·미정으로 나눈다.
         * 보수적으로: 확실한 효과음/캡션만 따로 분류하고 나머지 일본어는 대사로 본다.
         */
        fun classify(
            text: String,
            box: IntBox,
            orientation: TextOrientation,
            pageWidth: Int = 0,
            pageHeight: Int = 0
        ): OcrRegionType {
            val compact = text.filter { !it.isWhitespace() }
            if (compact.isEmpty()) return OcrRegionType.UNKNOWN
            // 기호만 있는 줄(！！！, ？？)은 일본어가 없어도 효과음으로 본다(번역 대상에서는 빠진다).
            if (compact.all { isSymbolLike(it) }) return OcrRegionType.SFX
            if (!containsJapanese(text)) return OcrRegionType.UNKNOWN
            if (isSfx(compact)) return OcrRegionType.SFX
            if (isCaption(compact, box, orientation, pageWidth, pageHeight)) return OcrRegionType.CAPTION
            return OcrRegionType.DIALOGUE
        }

        private fun isSfx(compact: String): Boolean {
            // 기호만 있는 줄(！！！, ？？)은 효과음이다.
            if (compact.all { isSymbolLike(it) }) return true
            // 같은 글자가 2번 이상 이어지는 의성어(ゴゴゴ, ドドド, ！！)는 길지 않을 때만.
            if (compact.length <= 10 && hasRepeatedRun(compact)) return true
            // 가타카나만으로 된 짧은 말(ドン, バン, ズキュン, ゴゴゴー)은 효과음.
            val katakanaOnly = compact.all { isKatakanaLetter(it) || it == 'ー' || it == 'ッ' || isSymbolLike(it) }
            if (katakanaOnly) {
                val hasSfxMark = compact.any { it == 'ー' || it == 'ッ' || it == 'ャ' || it == 'ュ' || it == 'ョ' }
                if (compact.length <= 6 && hasSfxMark) return true
                if (compact.length <= 4 && (compact.endsWith("ン") || compact.endsWith("ッ"))) return true
            }
            return false
        }

        private fun hasRepeatedRun(text: String): Boolean {
            var previous: Char? = null
            var run = 0
            for (c in text) {
                if (c == previous) {
                    run++
                    // 가타카나(ゴゴゴ)와 기호(！！)만 반복으로 본다 — 영문 단어의 겹치는 글자(ll)는 효과음이 아니다.
                    if (run >= 2 && (isKatakanaLetter(c) || isSymbolLike(c))) return true
                } else {
                    previous = c
                    run = 1
                }
            }
            return false
        }

        private fun isCaption(
            compact: String,
            box: IntBox,
            orientation: TextOrientation,
            pageWidth: Int,
            pageHeight: Int
        ): Boolean {
            if (orientation != TextOrientation.HORIZONTAL) return false
            val noDialogueMarks = compact.none {
                it == '。' || it == '、' || it == '「' || it == '」' || it == '…' ||
                    it == '？' || it == '?' || it == '！' || it == '!'
            }
            if (!noDialogueMarks) return false
            if (pageHeight > 0) {
                // 페이지 크기를 알면 가장자리(위·아래 12%)의 가로로 넓은 글만 캡션으로 본다.
                val nearEdge = box.bottom <= pageHeight * 0.12f || box.top >= pageHeight * 0.88f
                return nearEdge && box.width >= box.height * 2f
            }
            // 크기를 모르면 아주 넓은 가로 상자만 캡션으로 본다.
            return box.width >= box.height * 3f && compact.length <= 32 &&
                (pageWidth <= 0 || box.width >= pageWidth * 0.3f)
        }
    }
}
