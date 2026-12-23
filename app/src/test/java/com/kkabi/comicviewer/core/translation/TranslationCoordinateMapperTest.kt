package com.kkabi.comicviewer.core.translation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 좌표계 변환(OCR ↔ 원본 ↔ 뷰어 ↔ 화면) 순수 계산 테스트.
 * scale·pan·rotation·crop(반반)·축소 OCR 역변환을 모두 고정한다.
 */
class TranslationCoordinateMapperTest {

    private fun assertRect(expected: FloatRect, actual: FloatRect, eps: Float = 0.01f) {
        assertEquals("left", expected.left, actual.left, eps)
        assertEquals("top", expected.top, actual.top, eps)
        assertEquals("right", expected.right, actual.right, eps)
        assertEquals("bottom", expected.bottom, actual.bottom, eps)
    }

    // ---------------------------------------------------------------- ContentScale 배치

    @Test
    fun `Fit 배치는 비율을 유지해 가운데 맞추고 세로 여백을 남긴다`() {
        val placement = TranslationCoordinateMapper.fitPlacement(
            imageWidth = 1000,
            imageHeight = 1500,
            containerWidth = 1080f,
            containerHeight = 1920f
        )
        // scale = min(1080/1000, 1920/1500) = 1.08 → 1080 x 1620, 위아래 여백 150
        assertEquals(0f, placement.left, 0.01f)
        assertEquals(150f, placement.top, 0.01f)
        assertEquals(1080f, placement.width, 0.01f)
        assertEquals(1620f, placement.height, 0.01f)
        assertTrue(placement.isValid)
    }

    @Test
    fun `Fit 배치는 정렬 값에 따라 여백을 한쪽으로 몬다`() {
        val start = TranslationCoordinateMapper.fitPlacement(1000, 1500, 1080f, 1920f, alignX = 0f, alignY = 0f)
        assertEquals(0f, start.top, 0.01f)
        val end = TranslationCoordinateMapper.fitPlacement(1000, 1500, 1080f, 1920f, alignX = 1f, alignY = 1f)
        assertEquals(0f, end.left, 0.01f)
        assertEquals(300f, end.top, 0.01f)
    }

    @Test
    fun `FillWidth 배치는 너비에 꽉 채우고 높이는 이미지 비율만큼이다`() {
        val placement = TranslationCoordinateMapper.fillWidthPlacement(1000, 1500, 1080f)
        assertEquals(0f, placement.left, 0.01f)
        assertEquals(0f, placement.top, 0.01f)
        assertEquals(1080f, placement.width, 0.01f)
        assertEquals(1620f, placement.height, 0.01f)

        val fillHeight = TranslationCoordinateMapper.fillHeightPlacement(1000, 1500, 1920f)
        assertEquals(1280f, fillHeight.width, 0.01f)
        assertEquals(1920f, fillHeight.height, 0.01f)
    }

    @Test
    fun `이미지나 컨테이너 크기가 0이면 빈 배치이고 그리지 않는다`() {
        assertFalse(TranslationCoordinateMapper.fitPlacement(0, 100, 100f, 100f).isValid)
        assertFalse(TranslationCoordinateMapper.fitPlacement(100, 100, 0f, 100f).isValid)
        assertFalse(TranslationCoordinateMapper.fillWidthPlacement(100, 0, 100f).isValid)
        assertFalse(TranslationCoordinateMapper.fillHeightPlacement(-1, 100, 100f).isValid)
    }

    // ---------------------------------------------------------------- OCR 축소 역변환

    @Test
    fun `줄여서 OCR한 상자를 원본 좌표로 되돌린다`() {
        // 원본 2000x3000 → 긴 변 1500으로 줄임 → 배율 0.5 (1000x1500)
        val ocrRect = FloatRect(10f, 20f, 110f, 70f)
        val original = TranslationCoordinateMapper.ocrToOriginal(ocrRect, ocrScaleX = 0.5f, ocrScaleY = 0.5f)
        assertRect(FloatRect(20f, 40f, 220f, 140f), original)

        // 되돌린 좌표를 다시 OCR 좌표로 → 원래 값
        val back = TranslationCoordinateMapper.originalToOcr(original, 0.5f, 0.5f)
        assertRect(ocrRect, back)
    }

    @Test
    fun `OCR 축소 배율이 비균일해도 각각 적용하고 0 이하 배율은 빈 상자다`() {
        val rect = FloatRect(0f, 0f, 100f, 100f)
        assertRect(FloatRect(0f, 0f, 50f, 25f), TranslationCoordinateMapper.ocrToOriginal(rect, 2f, 4f))
        assertRect(FloatRect(5f, 10f, 55f, 35f), TranslationCoordinateMapper.ocrToOriginal(rect, 2f, 4f, offsetX = 5f, offsetY = 10f))
        assertEquals(FloatRect.EMPTY, TranslationCoordinateMapper.ocrToOriginal(rect, 0f, 1f))
        assertEquals(FloatRect.EMPTY, TranslationCoordinateMapper.ocrToOriginal(rect, 1f, -1f))
    }

    @Test
    fun `원본 상자를 OCR 좌표 정수 상자로 반올림하고 OCR 크기 안으로 자른다`() {
        val box = IntBox(10, 20, 31, 41)
        val mapped = TranslationCoordinateMapper.originalToOcrBox(box, 0.5f, 0.5f, ocrWidth = 100, ocrHeight = 100)
        assertEquals(IntBox(5, 10, 16, 21), mapped)

        val clipped = TranslationCoordinateMapper.originalToOcrBox(IntBox(190, -10, 210, 30), 0.5f, 0.5f, 100, 100)
        assertEquals(IntBox(95, 0, 100, 15), clipped)
    }

    // ---------------------------------------------------------------- 원본 ↔ 뷰어

    @Test
    fun `원본 상자를 뷰어 자리로 옮기고 되돌린다`() {
        val placement = ImagePlacement(left = 0f, top = 150f, width = 1080f, height = 1620f)
        val viewer = TranslationCoordinateMapper.originalToViewer(IntBox(100, 200, 300, 400), placement, 1000, 1500)
        // sx = 1.08, sy = 1.08
        assertRect(FloatRect(108f, 366f, 324f, 582f), viewer, 0.5f)

        val original = TranslationCoordinateMapper.viewerToOriginal(viewer, placement, 1000, 1500)
        assertRect(FloatRect(100f, 200f, 300f, 400f), original, 0.5f)
    }

    @Test
    fun `배치가 비었거나 이미지 크기가 0이면 뷰어 변환은 빈 상자다`() {
        assertEquals(FloatRect.EMPTY, TranslationCoordinateMapper.originalToViewer(IntBox(0, 0, 10, 10), ImagePlacement.EMPTY, 100, 100))
        assertEquals(FloatRect.EMPTY, TranslationCoordinateMapper.viewerToOriginal(FloatRect(0f, 0f, 1f, 1f), ImagePlacement(0f, 0f, 100f, 100f), 0, 100))
    }

    // ---------------------------------------------------------------- 확대·이동

    @Test
    fun `핀치 확대와 이동을 좌상단 피벗 기준으로 적용하고 역변환한다`() {
        val viewer = FloatRect(10f, 20f, 30f, 40f)
        val zoomed = TranslationCoordinateMapper.applyZoomPan(viewer, scale = 2f, panX = -100f, panY = -50f)
        assertRect(FloatRect(-80f, -10f, -40f, 30f), zoomed)

        val back = TranslationCoordinateMapper.inverseZoomPan(zoomed, scale = 2f, panX = -100f, panY = -50f)
        assertRect(viewer, back)
    }

    @Test
    fun `가운데 피벗 확대는 피벗을 중심으로 상자를 키운다`() {
        val viewer = FloatRect(40f, 40f, 60f, 60f)
        val zoomed = TranslationCoordinateMapper.applyZoomPan(viewer, scale = 2f, panX = 0f, panY = 0f, pivotX = 50f, pivotY = 50f)
        assertRect(FloatRect(30f, 30f, 70f, 70f), zoomed)
        assertEquals(0f, TranslationCoordinateMapper.applyZoomPan(viewer, 0f, 0f, 0f).width, 0.001f)
    }

    // ---------------------------------------------------------------- 회전

    @Test
    fun `90도 시계 회전은 상자를 컨테이너 가운데 기준으로 돌린다`() {
        val rotated = TranslationCoordinateMapper.rotateRect(
            rect = FloatRect(10f, 20f, 30f, 40f),
            degrees = 90,
            containerWidth = 100f,
            containerHeight = 200f
        )
        // 가운데 (50,100): (10,20)->(130,60), (30,40)->(110,80)
        assertRect(FloatRect(110f, 60f, 130f, 80f), rotated)
    }

    @Test
    fun `180도와 270도 회전은 각각 반대편과 시계 반대 방향 자리로 간다`() {
        val rect = FloatRect(10f, 20f, 30f, 40f)
        val r180 = TranslationCoordinateMapper.rotateRect(rect, 180, 100f, 200f)
        assertRect(FloatRect(70f, 160f, 90f, 180f), r180)
        val r270 = TranslationCoordinateMapper.rotateRect(rect, 270, 100f, 200f)
        // 270 시계 = 90 반시계: (10,20)->(-30,140), (30,40)->(-10,120)
        assertRect(FloatRect(-30f, 120f, -10f, 140f), r270)
        assertRect(rect, TranslationCoordinateMapper.rotateRect(rect, 0, 100f, 200f))
        assertRect(rect, TranslationCoordinateMapper.rotateRect(rect, 360, 100f, 200f))
    }

    @Test
    fun `회전 각도는 90도 단위로 정규화한다`() {
        assertEquals(0, TranslationCoordinateMapper.normalizeQuarterTurns(0))
        assertEquals(1, TranslationCoordinateMapper.normalizeQuarterTurns(90))
        assertEquals(1, TranslationCoordinateMapper.normalizeQuarterTurns(450))
        assertEquals(3, TranslationCoordinateMapper.normalizeQuarterTurns(-90))
        assertEquals(2, TranslationCoordinateMapper.normalizeQuarterTurns(180))
        assertEquals(0, TranslationCoordinateMapper.normalizeQuarterTurns(359))
    }

    @Test
    fun `네 번 회전하면 제자리로 돌아온다`() {
        val rect = FloatRect(12f, 34f, 56f, 78f)
        var current = rect
        repeat(4) {
            current = TranslationCoordinateMapper.rotateRect(current, 90, 200f, 300f)
        }
        assertRect(rect, current, 0.05f)
    }

    // ---------------------------------------------------------------- 반반(자르기)

    @Test
    fun `반반 프레임 자리만큼 민 배치는 자른 화면에서 같은 비율을 유지한다`() {
        val placement = ImagePlacement(left = 0f, top = 0f, width = 2160f, height = 1620f)
        val shifted = TranslationCoordinateMapper.subFramePlacement(placement, offsetX = -1080f, offsetY = 0f)
        assertEquals(-1080f, shifted.left, 0.01f)
        // 왼쪽으로 1080 민 프레임에서 원본 (1500,300)~(1600,400)은 화면 (420,300)~(520,400) 자리다.
        val viewer = TranslationCoordinateMapper.originalToViewer(IntBox(1500, 300, 1600, 400), shifted, 2160, 1620)
        assertRect(FloatRect(420f, 300f, 520f, 400f), viewer, 0.5f)
        assertEquals(1500f / 2160f, (viewer.left - shifted.left) / shifted.width, 0.01f)
    }

    // ---------------------------------------------------------------- 전체 매핑

    @Test
    fun `OCR에서 화면까지 확대 이동 회전을 한 번에 매핑한다`() {
        val placement = ImagePlacement(left = 0f, top = 150f, width = 1080f, height = 1620f) // 원본 1000x1500
        val ocrRect = FloatRect(50f, 100f, 150f, 200f) // 원본 100x200~300x400 (배율 0.5)
        val screen = TranslationCoordinateMapper.mapOcrToScreen(
            ocrRect = ocrRect,
            ocrScaleX = 0.5f,
            ocrScaleY = 0.5f,
            placement = placement,
            imageWidth = 1000,
            imageHeight = 1500,
            zoomScale = 2f,
            panX = -100f,
            panY = -50f,
            rotationDegrees = 90,
            containerWidth = 1080f,
            containerHeight = 1920f
        )
        // 1) 원본: (100,200)-(300,400)
        // 2) 뷰어: (108,366)-(324,582)
        // 3) 확대(2배, pan -100,-50): (116, 682) - (548,1114)
        // 4) 90° 회전(가운데 540,960): (540+(682-960), 960+(116-540)) = (262,536) ~ (818,968)
        //    — (116,682)→(818,536), (116,1114)→(386,536), (548,1114)→(386,968), (548,682)→(818,968)
        assertRect(FloatRect(386f, 536f, 818f, 968f), screen, 1f)

        val back = TranslationCoordinateMapper.mapScreenToOriginal(
            screenRect = screen,
            placement = placement,
            imageWidth = 1000,
            imageHeight = 1500,
            zoomScale = 2f,
            panX = -100f,
            panY = -50f,
            rotationDegrees = 90,
            containerWidth = 1080f,
            containerHeight = 1920f
        )
        assertRect(FloatRect(100f, 200f, 300f, 400f), back, 1f)
    }

    @Test
    fun `회전이 0이면 확대 결과만 그대로 돌려준다`() {
        val placement = ImagePlacement(0f, 0f, 500f, 500f)
        val screen = TranslationCoordinateMapper.mapOcrToScreen(
            ocrRect = FloatRect(100f, 100f, 200f, 200f),
            ocrScaleX = 1f,
            ocrScaleY = 1f,
            placement = placement,
            imageWidth = 500,
            imageHeight = 500,
            zoomScale = 1f,
            rotationDegrees = 0
        )
        assertRect(FloatRect(100f, 100f, 200f, 200f), screen)
    }
}
