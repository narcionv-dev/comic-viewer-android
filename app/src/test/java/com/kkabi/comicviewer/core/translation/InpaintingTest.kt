package com.kkabi.comicviewer.core.translation

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 글자 마스크 생성과 로컬 배경 복원 테스트.
 * - 단색(흰 말풍선 포함)은 지우고, 복잡한 배경은 건너뛴다(Overlay로 가게).
 * - 원본 이미지는 절대 고치지 않는다.
 */
class InpaintingTest {

    private fun region(id: Int, box: IntBox) =
        OcrRegion(id, "テスト", box, 0.9f, TextOrientation.HORIZONTAL, 1, id, OcrRegionType.DIALOGUE)

    // ---------------------------------------------------------------- 마스크

    @Test
    fun `글자 영역을 여백만큼 넓혀 마스크로 표시한다`() {
        val mask = TextMaskGenerator.generate(20, 20, listOf(region(0, IntBox(2, 2, 5, 5))), paddingPx = 1)
        assertEquals(20, mask.width)
        assertEquals(20, mask.height)
        // (1,1)-(6,6) = 5x5 = 25픽셀
        assertEquals(25, mask.maskedCount())
        assertTrue(mask.isMasked(1, 1))
        assertTrue(mask.isMasked(5, 5))
        assertFalse(mask.isMasked(0, 0))
        assertFalse(mask.isMasked(6, 1))
        assertFalse("이미지 밖은 마스크 아님", mask.isMasked(-1, 0))
        assertEquals(listOf(IntBox(1, 1, 6, 6)), mask.rects)
    }

    @Test
    fun `마스크 영역은 이미지 가장자리에서 잘리고 잘못된 상자는 건너뛴다`() {
        val mask = TextMaskGenerator.generate(
            10,
            10,
            listOf(
                region(0, IntBox(-5, -5, 2, 2)),
                region(1, IntBox(5, 5, 5, 9)), // 너비 0
                region(2, IntBox(8, 8, 12, 12))
            ),
            paddingPx = 2
        )
        // 첫 영역: (0,0)-(4,4) = 16, 셋째 영역: (6,6)-(10,10) = 16 → 32 (겹치지 않음)
        assertEquals(2, mask.rects.size)
        assertEquals(IntBox(0, 0, 4, 4), mask.rects[0])
        assertEquals(IntBox(6, 6, 10, 10), mask.rects[1])
        assertEquals(32, mask.maskedCount())
    }

    @Test
    fun `글자 영역이 없으면 빈 마스크다`() {
        val mask = TextMaskGenerator.generate(8, 8, emptyList())
        assertEquals(0, mask.maskedCount())
        assertTrue(mask.rects.isEmpty())
    }

    @Test(expected = IllegalStateException::class)
    fun `너무 큰 이미지는 마스크를 만들지 않고 건너뛴다`() {
        TextMaskGenerator.generate(20_000, 20_000, listOf(region(0, IntBox(0, 0, 100, 100))))
    }

    // ---------------------------------------------------------------- 로컬 복원

    @Test
    fun `흰 말풍선 글자 영역을 배경색으로 복원하고 원본은 그대로 둔다`() = runBlocking {
        val box = IntBox(10, 10, 20, 20)
        val page = bubblePage(40, 40, box)
        val mask = TextMaskGenerator.generate(40, 40, listOf(region(0, box)), paddingPx = 2)
        val engine = LocalInpaintingEngine()

        val result = engine.inpaint(page, mask, listOf(region(0, box)))
        assertTrue(result is InpaintResult.Restored)
        val restored = (result as InpaintResult.Restored).image

        assertNotSame("새 이미지여야 한다", page, restored)
        // 지운 자리는 흰색
        for (y in box.top until box.bottom) {
            for (x in box.left until box.right) {
                assertEquals("($x,$y) 복원", 0xFFFFFFFF.toInt(), (restored as FakePageImage).pixelAt(x, y))
            }
        }
        // 원본은 검은 글자가 그대로 남아 있다
        assertEquals(0xFF111111.toInt(), page.pixelAt(15, 15))
        assertEquals(0xFFFFFFFF.toInt(), page.pixelAt(0, 0))
    }

    @Test
    fun `단색 말풍선은 그 색으로 복원한다`() = runBlocking {
        val box = IntBox(8, 8, 18, 18)
        val background = 0xFFEEDDCC.toInt()
        val page = bubblePage(32, 32, box, background = background, ink = 0xFF000000.toInt())
        val mask = TextMaskGenerator.generate(32, 32, listOf(region(0, box)), paddingPx = 2)

        val result = LocalInpaintingEngine().inpaint(page, mask, listOf(region(0, box)))
        assertTrue(result is InpaintResult.Restored)
        val restored = (result as InpaintResult.Restored).image as FakePageImage
        assertEquals(background, restored.pixelAt(12, 12))
        assertEquals(background, restored.pixelAt(8, 8))
        // 글자 상자 바깥 원본 픽셀도 그대로
        assertEquals(background, restored.pixelAt(0, 0))
    }

    @Test
    fun `복잡한 체커배경은 복원하지 않고 Unsupported를 돌려준다`() = runBlocking {
        val width = 40
        val height = 40
        val box = IntBox(12, 12, 28, 28)
        val pixels = IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            if ((x / 2 + y / 2) % 2 == 0) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        }
        val page = FakePageImage(width, height, pixels)
        val mask = TextMaskGenerator.generate(width, height, listOf(region(0, box)), paddingPx = 2)

        val result = LocalInpaintingEngine().inpaint(page, mask, listOf(region(0, box)))
        assertTrue(result is InpaintResult.Unsupported)
        // 원본 픽셀 배열은 한 픽셀도 바뀌지 않았다
        assertTrue(pixels.contentEquals(page.pixels))
        assertEquals(0, page.copiesMade)
    }

    @Test
    fun `마스크 크기가 이미지와 다르거나 픽셀을 읽지 못하면 실패로 돌려준다`() = runBlocking {
        val box = IntBox(2, 2, 5, 5)
        val page = solidPage(20, 20)
        val wrongMask = TextMaskGenerator.generate(10, 10, emptyList())
        val mismatched = LocalInpaintingEngine().inpaint(page, wrongMask, listOf(region(0, box)))
        assertTrue(mismatched is InpaintResult.Failed)

        val unreadable = FakePageImage(20, 20, IntArray(400), readable = false)
        val mask = TextMaskGenerator.generate(20, 20, listOf(region(0, box)), paddingPx = 1)
        val failed = LocalInpaintingEngine().inpaint(unreadable, mask, listOf(region(0, box)))
        assertTrue(failed is InpaintResult.Failed)
    }

    @Test
    fun `클라우드 인페인팅 스텁은 기본 꺼짐이고 아무것도 복원하지 않는다`() = runBlocking {
        val box = IntBox(2, 2, 5, 5)
        val page = solidPage(20, 20)
        val mask = TextMaskGenerator.generate(20, 20, listOf(region(0, box)), paddingPx = 1)
        val off = CloudInpaintingEngine()
        val result = off.inpaint(page, mask, listOf(region(0, box)))
        assertTrue(result is InpaintResult.Unsupported)
        assertTrue((result as InpaintResult.Unsupported).reason.contains("외부 서버"))
        assertEquals(0, page.copiesMade)
    }
}
