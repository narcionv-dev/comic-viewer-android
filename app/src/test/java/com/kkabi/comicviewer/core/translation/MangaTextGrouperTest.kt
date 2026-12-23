package com.kkabi.comicviewer.core.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * OCR 글자줄 묶기·세로쓰기 순서 복원·분류 테스트.
 * 같은 말풍선은 합치고, 떨어진 말풍선·효과음·캡션·일본어 없음은 갈라 놓는다.
 */
class MangaTextGrouperTest {

    private val grouper = MangaTextGrouper()

    private fun line(
        id: Int,
        text: String,
        box: IntBox,
        blockId: Int = 1,
        lineId: Int = id,
        orientation: TextOrientation = TextOrientation.HORIZONTAL,
        confidence: Float = 0.9f
    ) = OcrRegion(id, text, box, confidence, orientation, blockId, lineId, OcrRegionType.UNKNOWN)

    // ---------------------------------------------------------------- 일본어 판별

    @Test
    fun `일본어 글자(히라가나·가타카나·한자)가 있는지 판별한다`() {
        assertTrue(MangaTextGrouper.containsJapanese("こんにちは"))
        assertTrue(MangaTextGrouper.containsJapanese("カタカナ"))
        assertTrue(MangaTextGrouper.containsJapanese("漢字"))
        assertTrue(MangaTextGrouper.containsJapanese("Hello 世界"))
        assertTrue(MangaTextGrouper.containsJapanese("ｱｲｳ"))
        assertFalse(MangaTextGrouper.containsJapanese("Hello 123"))
        assertFalse(MangaTextGrouper.containsJapanese("ー・！？…"))
        assertFalse(MangaTextGrouper.containsJapanese(""))
        assertFalse(MangaTextGrouper.containsJapanese("12345"))
    }

    @Test
    fun `세로쓰기는 세로로 길고 글자가 둘 이상일 때만 참이다`() {
        assertEquals(TextOrientation.VERTICAL, MangaTextGrouper.detectOrientation(IntBox(0, 0, 40, 120), "おはよう"))
        assertEquals(TextOrientation.HORIZONTAL, MangaTextGrouper.detectOrientation(IntBox(0, 0, 120, 40), "おはよう"))
        assertEquals(TextOrientation.HORIZONTAL, MangaTextGrouper.detectOrientation(IntBox(0, 0, 40, 120), "あ"))
    }

    // ---------------------------------------------------------------- 세로쓰기 순서

    @Test
    fun `세로쓰기는 오른쪽 열부터 왼쪽 열로, 같은 열은 위에서 아래로 읽는다`() {
        // 오른쪽 열: "おは" (위) 아래 "よう" — 한 열의 두 줄
        val rightTop = line(0, "おは", IntBox(100, 10, 130, 70), blockId = 1, lineId = 0)
        val rightBottom = line(1, "よう", IntBox(100, 80, 130, 140), blockId = 1, lineId = 1)
        val middle = line(2, "ござ", IntBox(60, 10, 90, 110), blockId = 1, lineId = 2)
        val left = line(3, "います", IntBox(20, 10, 50, 130), blockId = 1, lineId = 3)

        val ordered = MangaTextGrouper.restoreVerticalOrder(listOf(left, middle, rightBottom, rightTop))
        assertEquals(listOf("おは", "よう", "ござ", "います"), ordered.map { it.text })
    }

    @Test
    fun `품질이 섞인 세로 말풍선을 한 덩어리로 묶고 읽는 순서대로 이어 붙인다`() {
        val lines = listOf(
            line(0, "います", IntBox(20, 10, 50, 130), blockId = 1, lineId = 0, confidence = 0.8f),
            line(1, "おは", IntBox(100, 10, 130, 70), blockId = 1, lineId = 1, confidence = 0.95f),
            line(2, "よう", IntBox(100, 80, 130, 140), blockId = 1, lineId = 2, confidence = 0.9f),
            line(3, "ござ", IntBox(60, 10, 90, 110), blockId = 1, lineId = 3, confidence = 0.85f)
        )
        val grouped = grouper.group(lines, pageWidth = 400, pageHeight = 600)
        assertEquals(1, grouped.size)
        val region = grouped.first()
        assertEquals(TextOrientation.VERTICAL, region.orientation)
        assertEquals("おは\nよう\nござ\nいます", region.text)
        assertEquals(IntBox(20, 10, 130, 140), region.boundingBox)
        assertEquals(0.8f, region.confidence, 0.001f) // 가장 불확실한 줄 기준
        assertEquals(3, region.lineId)
    }

    // ---------------------------------------------------------------- 말풍선 묶기·분리

    @Test
    fun `같은 블록의 가까운 가로 줄들은 한 말풍선으로 묶는다`() {
        val lines = listOf(
            line(0, "これは", IntBox(50, 100, 200, 140), blockId = 2, lineId = 0),
            line(1, "テストです。", IntBox(50, 150, 220, 190), blockId = 2, lineId = 1)
        )
        val grouped = grouper.group(lines, 800, 1200)
        assertEquals(1, grouped.size)
        assertEquals("これは\nテストです。", grouped.first().text)
        assertEquals(IntBox(50, 100, 220, 190), grouped.first().boundingBox)
        assertEquals(TextOrientation.HORIZONTAL, grouped.first().orientation)
    }

    @Test
    fun `떨어진 말풍선은 같은 블록 번호여도 합치지 않는다`() {
        val lines = listOf(
            line(0, "おはよう", IntBox(50, 100, 200, 140), blockId = 1, lineId = 0),
            line(1, "さようなら", IntBox(50, 400, 200, 440), blockId = 1, lineId = 1)
        )
        val grouped = grouper.group(lines, 800, 1200)
        assertEquals(2, grouped.size)
        assertEquals(setOf("おはよう", "さようなら"), grouped.map { it.text }.toSet())
    }

    @Test
    fun `다른 블록의 말풍선은 나란히 있어도 합치지 않는다`() {
        val lines = listOf(
            line(0, "右です", IntBox(400, 100, 520, 140), blockId = 1, lineId = 0),
            line(1, "左です", IntBox(100, 100, 220, 140), blockId = 2, lineId = 1)
        )
        val grouped = grouper.group(lines, 800, 1200)
        assertEquals(2, grouped.size)
    }

    @Test
    fun `서로 다른 블록이라도 바짝 붙은 다음 줄은 같은 말풍선으로 본다`() {
        // blockId가 달라도 세로 겹침 없이 2px 간격(줄 높이 40의 5%)이고 가로로 겹친다.
        val lines = listOf(
            line(0, "これは", IntBox(50, 100, 200, 140), blockId = 1, lineId = 0),
            line(1, "テスト", IntBox(60, 142, 190, 182), blockId = 2, lineId = 0)
        )
        val grouped = grouper.group(lines, 800, 1200)
        assertEquals(1, grouped.size)
        assertEquals("これは\nテスト", grouped.first().text)
    }

    @Test
    fun `세로로 겹치며 옆에 붙은 다른 열은 합치지 않는다`() {
        val lines = listOf(
            line(0, "おは", IntBox(100, 20, 130, 120), blockId = 1, orientation = TextOrientation.VERTICAL),
            line(1, "よう", IntBox(300, 20, 330, 120), blockId = 2, orientation = TextOrientation.VERTICAL)
        )
        val grouped = grouper.group(lines, 800, 1200)
        assertEquals(2, grouped.size)
    }

    @Test
    fun `일본어와 영어·숫자가 섞인 줄도 번역 대상 대사로 남긴다`() {
        val lines = listOf(
            line(0, "第1話 Hello 世界", IntBox(50, 400, 300, 440), blockId = 1)
        )
        val grouped = grouper.group(lines, 800, 1200)
        assertEquals(1, grouped.size)
        assertEquals("第1話 Hello 世界", grouped.first().text)
        assertEquals(OcrRegionType.DIALOGUE, grouped.first().type)
    }

    @Test
    fun `빈 글자와 잘못된 상자는 버린다`() {
        val lines = listOf(
            line(0, "   ", IntBox(50, 100, 200, 140)),
            line(1, "おはよう", IntBox(50, 100, 50, 140)), // 너비 0
            line(2, "こんにちは", IntBox(50, 200, 200, 240), blockId = 3)
        )
        val grouped = grouper.group(lines, 800, 1200)
        assertEquals(1, grouped.size)
        assertEquals("こんにちは", grouped.first().text)
        assertEquals(0, grouped.first().id)
    }

    // ---------------------------------------------------------------- 분류

    @Test
    fun `효과음은 반복·가타카나 짧은 소리·기호로 분류한다`() {
        fun type(text: String, box: IntBox = IntBox(100, 100, 180, 140)) =
            MangaTextGrouper.classify(text, box, TextOrientation.HORIZONTAL, 800, 1200)

        assertEquals(OcrRegionType.SFX, type("ゴゴゴ"))
        assertEquals(OcrRegionType.SFX, type("ドン"))
        assertEquals(OcrRegionType.SFX, type("バン"))
        assertEquals(OcrRegionType.SFX, type("ズキュン"))
        assertEquals(OcrRegionType.SFX, type("！！"))
        assertEquals(OcrRegionType.SFX, type("ドドドドー"))
    }

    @Test
    fun `긴 문장과 짧은 가타카나 대사는 효과음으로 보지 않는다`() {
        fun type(text: String, box: IntBox = IntBox(100, 400, 260, 440)) =
            MangaTextGrouper.classify(text, box, TextOrientation.HORIZONTAL, 800, 1200)

        assertEquals(OcrRegionType.DIALOGUE, type("おはようございます。"))
        assertEquals(OcrRegionType.DIALOGUE, type("これは何？"))
        assertEquals(OcrRegionType.DIALOGUE, type("オレ"))
        assertEquals(OcrRegionType.DIALOGUE, type("「行くぞ」"))
    }

    @Test
    fun `가장자리의 넓은 가로 글은 캡션으로 분류한다`() {
        val caption = MangaTextGrouper.classify(
            text = "三日前",
            box = IntBox(50, 10, 450, 50),
            orientation = TextOrientation.HORIZONTAL,
            pageWidth = 800,
            pageHeight = 1200
        )
        assertEquals(OcrRegionType.CAPTION, caption)

        val wideTop = MangaTextGrouper.classify(
            text = "その夜",
            box = IntBox(100, 100, 500, 130),
            orientation = TextOrientation.HORIZONTAL,
            pageWidth = 800,
            pageHeight = 1200
        )
        assertEquals(OcrRegionType.CAPTION, wideTop)

        // 세로쓰기는 캡션이 아니다.
        val vertical = MangaTextGrouper.classify(
            text = "その夜",
            box = IntBox(100, 10, 140, 300),
            orientation = TextOrientation.VERTICAL,
            pageWidth = 800,
            pageHeight = 1200
        )
        assertEquals(OcrRegionType.DIALOGUE, vertical)
    }

    @Test
    fun `일본어가 없는 줄은 미정으로 남긴다`() {
        val type = MangaTextGrouper.classify(
            text = "Chapter 1",
            box = IntBox(50, 100, 200, 140),
            orientation = TextOrientation.HORIZONTAL,
            pageWidth = 800,
            pageHeight = 1200
        )
        assertEquals(OcrRegionType.UNKNOWN, type)
    }

    @Test
    fun `그룹 결과는 위에서 아래 순서로 번호가 매겨진다`() {
        val lines = listOf(
            line(0, "下です。", IntBox(50, 500, 200, 540), blockId = 2),
            line(1, "上です。", IntBox(50, 100, 200, 140), blockId = 1)
        )
        val grouped = grouper.group(lines, 800, 1200)
        assertEquals(listOf("上です。", "下です。"), grouped.map { it.text })
        assertEquals(listOf(0, 1), grouped.map { it.id })
    }
}
