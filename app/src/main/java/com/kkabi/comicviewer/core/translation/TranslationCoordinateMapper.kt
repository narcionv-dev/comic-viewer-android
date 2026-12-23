package com.kkabi.comicviewer.core.translation

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * OCR ↔ 원본 이미지 ↔ 뷰어(컨테이너) ↔ 화면 좌표계를 서로 옮기는 순수 계산.
 *
 * 각 좌표계:
 * - **OCR 좌표**: OCR 엔진에 넣으려고 줄인 이미지([ocrScaleX] = 축소폭 / 원본폭)
 * - **원본 이미지 좌표**: 페이지 이미지 픽셀(좌상단 원점)
 * - **뷰어 좌표**: 뷰어 컨테이너 안에서 이미지가 실제로 그려진 자리([ImagePlacement])
 * - **화면 좌표**: 뷰어 좌표에 핀치 확대(scale·pan, 피벗 기준)와 90° 단위 회전을 적용한 위치
 *
 * 회전은 화면 좌표(y가 아래로 증가)에서 양의 각도가 시계 방향이다.
 */
data class FloatPoint(val x: Float, val y: Float)

data class FloatRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val isValid: Boolean get() = right > left && bottom > top

    fun translate(dx: Float, dy: Float): FloatRect =
        FloatRect(left + dx, top + dy, right + dx, bottom + dy)

    fun expand(dx: Float, dy: Float = dx): FloatRect =
        FloatRect(left - dx, top - dy, right + dx, bottom + dy)

    fun clampTo(width: Float, height: Float): FloatRect = FloatRect(
        left = left.coerceIn(0f, width),
        top = top.coerceIn(0f, height),
        right = right.coerceIn(0f, width),
        bottom = bottom.coerceIn(0f, height)
    )

    fun clampTo(area: FloatRect): FloatRect = FloatRect(
        left = left.coerceIn(area.left, area.right),
        top = top.coerceIn(area.top, area.bottom),
        right = right.coerceIn(area.left, area.right),
        bottom = bottom.coerceIn(area.top, area.bottom)
    )

    fun contains(point: FloatPoint): Boolean =
        point.x >= left && point.x <= right && point.y >= top && point.y <= bottom

    companion object {
        val EMPTY = FloatRect(0f, 0f, 0f, 0f)
    }
}

/**
 * 원본 이미지가 뷰어 컨테이너 안에 그려진 자리(뷰어 좌표, 컨테이너 좌상단 원점).
 */
data class ImagePlacement(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
) {
    val right: Float get() = left + width
    val bottom: Float get() = top + height
    val isValid: Boolean get() = width > 0f && height > 0f
    val bounds: FloatRect get() = FloatRect(left, top, right, bottom)

    fun translated(dx: Float, dy: Float): ImagePlacement =
        ImagePlacement(left + dx, top + dy, width, height)

    companion object {
        val EMPTY = ImagePlacement(0f, 0f, 0f, 0f)
    }
}

object TranslationCoordinateMapper {

    // ---------------------------------------------------------------- 배치(ContentScale)

    /**
     * ContentScale.Fit: 이미지 전체가 컨테이너 안에 들어오도록 비율을 유지해 맞춘다.
     * [alignX]·[alignY]는 0(왼쪽/위)~1(오른쪽/아래), 0.5가 가운데다.
     */
    fun fitPlacement(
        imageWidth: Int,
        imageHeight: Int,
        containerWidth: Float,
        containerHeight: Float,
        alignX: Float = 0.5f,
        alignY: Float = 0.5f
    ): ImagePlacement {
        if (imageWidth <= 0 || imageHeight <= 0 || containerWidth <= 0f || containerHeight <= 0f) {
            return ImagePlacement.EMPTY
        }
        val scale = min(containerWidth / imageWidth, containerHeight / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        return ImagePlacement(
            left = (containerWidth - width) * alignX.coerceIn(0f, 1f),
            top = (containerHeight - height) * alignY.coerceIn(0f, 1f),
            width = width,
            height = height
        )
    }

    /** ContentScale.FillWidth: 컨테이너 너비에 꽉 채우고 높이는 이미지 비율만큼. */
    fun fillWidthPlacement(imageWidth: Int, imageHeight: Int, containerWidth: Float): ImagePlacement {
        if (imageWidth <= 0 || imageHeight <= 0 || containerWidth <= 0f) return ImagePlacement.EMPTY
        val height = containerWidth * imageHeight / imageWidth
        return ImagePlacement(0f, 0f, containerWidth, height)
    }

    /** ContentScale.FillHeight: 컨테이너 높이에 꽉 채우고 너비는 이미지 비율만큼. */
    fun fillHeightPlacement(imageWidth: Int, imageHeight: Int, containerHeight: Float): ImagePlacement {
        if (imageWidth <= 0 || imageHeight <= 0 || containerHeight <= 0f) return ImagePlacement.EMPTY
        val width = containerHeight * imageWidth / imageHeight
        return ImagePlacement(0f, 0f, width, containerHeight)
    }

    // ---------------------------------------------------------------- OCR ↔ 원본

    /**
     * 줄여서 OCR한 상자를 원본 이미지 좌표로 되돌린다.
     * [ocrScaleX] = ocrWidth / originalWidth 이므로 1 미만이다(원본 = ocr / scale).
     */
    fun ocrToOriginal(
        rect: FloatRect,
        ocrScaleX: Float,
        ocrScaleY: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f
    ): FloatRect {
        if (ocrScaleX <= 0f || ocrScaleY <= 0f) return FloatRect.EMPTY
        return FloatRect(
            left = rect.left / ocrScaleX + offsetX,
            top = rect.top / ocrScaleY + offsetY,
            right = rect.right / ocrScaleX + offsetX,
            bottom = rect.bottom / ocrScaleY + offsetY
        )
    }

    fun ocrToOriginal(rect: IntBox, ocrScaleX: Float, ocrScaleY: Float, offsetX: Float = 0f, offsetY: Float = 0f): FloatRect =
        ocrToOriginal(rect.toFloatRect(), ocrScaleX, ocrScaleY, offsetX, offsetY)

    /** 원본 좌표를 OCR용으로 줄인 좌표로 옮긴다. */
    fun originalToOcr(
        rect: FloatRect,
        ocrScaleX: Float,
        ocrScaleY: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f
    ): FloatRect = FloatRect(
        left = (rect.left - offsetX) * ocrScaleX,
        top = (rect.top - offsetY) * ocrScaleY,
        right = (rect.right - offsetX) * ocrScaleX,
        bottom = (rect.bottom - offsetY) * ocrScaleY
    )

    /** 원본 좌표 상자 → OCR 좌표 정수 상자(반올림, [0, ocrWidth]×[0, ocrHeight]로 자름). */
    fun originalToOcrBox(
        box: IntBox,
        ocrScaleX: Float,
        ocrScaleY: Float,
        ocrWidth: Int,
        ocrHeight: Int
    ): IntBox {
        val mapped = FloatRect(
            box.left * ocrScaleX,
            box.top * ocrScaleY,
            box.right * ocrScaleX,
            box.bottom * ocrScaleY
        )
        return IntBox(
            left = mapped.left.roundToInt().coerceIn(0, ocrWidth),
            top = mapped.top.roundToInt().coerceIn(0, ocrHeight),
            right = mapped.right.roundToInt().coerceIn(0, ocrWidth),
            bottom = mapped.bottom.roundToInt().coerceIn(0, ocrHeight)
        )
    }

    // ---------------------------------------------------------------- 원본 ↔ 뷰어

    /** 원본 좌표 상자를 뷰어 컨테이너 안에서 이미지가 그려진 자리로 옮긴다. */
    fun originalToViewer(
        rect: FloatRect,
        placement: ImagePlacement,
        imageWidth: Int,
        imageHeight: Int
    ): FloatRect {
        if (!placement.isValid || imageWidth <= 0 || imageHeight <= 0) return FloatRect.EMPTY
        val sx = placement.width / imageWidth
        val sy = placement.height / imageHeight
        return FloatRect(
            left = placement.left + rect.left * sx,
            top = placement.top + rect.top * sy,
            right = placement.left + rect.right * sx,
            bottom = placement.top + rect.bottom * sy
        )
    }

    fun originalToViewer(
        box: IntBox,
        placement: ImagePlacement,
        imageWidth: Int,
        imageHeight: Int
    ): FloatRect = originalToViewer(box.toFloatRect(), placement, imageWidth, imageHeight)

    /** 뷰어 좌표 상자 → 원본 좌표. */
    fun viewerToOriginal(
        rect: FloatRect,
        placement: ImagePlacement,
        imageWidth: Int,
        imageHeight: Int
    ): FloatRect {
        if (!placement.isValid || imageWidth <= 0 || imageHeight <= 0) return FloatRect.EMPTY
        val sx = imageWidth / placement.width
        val sy = imageHeight / placement.height
        return FloatRect(
            left = (rect.left - placement.left) * sx,
            top = (rect.top - placement.top) * sy,
            right = (rect.right - placement.left) * sx,
            bottom = (rect.bottom - placement.top) * sy
        )
    }

    // ---------------------------------------------------------------- 확대·이동

    /**
     * 핀치 확대·이동을 적용한다. Compose `graphicsLayer`(좌상단 원점 피벗)와 같은 식:
     * `화면 = 피벗 + (뷰어 - 피벗) * scale + pan`.
     * ZoomBox는 좌상단(0,0) 피벗과 translationX/Y를 쓰므로 기본 피벗은 0,0이다.
     */
    fun applyZoomPan(
        rect: FloatRect,
        scale: Float,
        panX: Float,
        panY: Float,
        pivotX: Float = 0f,
        pivotY: Float = 0f
    ): FloatRect {
        if (scale == 0f) return FloatRect.EMPTY
        return FloatRect(
            left = pivotX + (rect.left - pivotX) * scale + panX,
            top = pivotY + (rect.top - pivotY) * scale + panY,
            right = pivotX + (rect.right - pivotX) * scale + panX,
            bottom = pivotY + (rect.bottom - pivotY) * scale + panY
        )
    }

    /** 확대·이동의 역변환(화면 좌표 → 뷰어 좌표). */
    fun inverseZoomPan(
        rect: FloatRect,
        scale: Float,
        panX: Float,
        panY: Float,
        pivotX: Float = 0f,
        pivotY: Float = 0f
    ): FloatRect {
        if (scale == 0f) return FloatRect.EMPTY
        return FloatRect(
            left = pivotX + (rect.left - panX - pivotX) / scale,
            top = pivotY + (rect.top - panY - pivotY) / scale,
            right = pivotX + (rect.right - panX - pivotX) / scale,
            bottom = pivotY + (rect.bottom - panY - pivotY) / scale
        )
    }

    // ---------------------------------------------------------------- 회전

    /** 90° 단위 회전. 양수는 화면에서 시계 방향. */
    fun rotatePoint(point: FloatPoint, degrees: Int, centerX: Float, centerY: Float): FloatPoint {
        val quarter = normalizeQuarterTurns(degrees)
        val dx = point.x - centerX
        val dy = point.y - centerY
        return when (quarter) {
            1 -> FloatPoint(centerX - dy, centerY + dx)   // 90° 시계
            2 -> FloatPoint(centerX - dx, centerY - dy)   // 180°
            3 -> FloatPoint(centerX + dy, centerY - dx)   // 270° 시계
            else -> point
        }
    }

    /**
     * 본문 회전(90° 단위, 컨테이너 가운데 기준)을 상자에 적용한다.
     * 상자 네 모서리를 돌린 뒤 감싸는 새 상자를 돌려준다.
     */
    fun rotateRect(rect: FloatRect, degrees: Int, containerWidth: Float, containerHeight: Float): FloatRect {
        val quarter = normalizeQuarterTurns(degrees)
        if (quarter == 0) return rect
        val cx = containerWidth / 2f
        val cy = containerHeight / 2f
        val corners = listOf(
            FloatPoint(rect.left, rect.top),
            FloatPoint(rect.right, rect.top),
            FloatPoint(rect.right, rect.bottom),
            FloatPoint(rect.left, rect.bottom)
        ).map { rotatePoint(it, degrees, cx, cy) }
        return FloatRect(
            left = corners.minOf { it.x },
            top = corners.minOf { it.y },
            right = corners.maxOf { it.x },
            bottom = corners.maxOf { it.y }
        )
    }

    fun normalizeQuarterTurns(degrees: Int): Int {
        val mod = ((degrees % 360) + 360) % 360
        return ((mod + 45) / 90) % 4
    }

    // ---------------------------------------------------------------- 반반(자르기) · 전체 매핑

    /**
     * 반반 모드처럼 이미지 일부를 2배 너비 프레임에 그린 경우의 자리.
     * HalfPageGeometry.frame이 정한 자식 프레임 위치([offsetX], [offsetY])만큼 민다.
     */
    fun subFramePlacement(placement: ImagePlacement, offsetX: Float, offsetY: Float): ImagePlacement =
        placement.translated(offsetX, offsetY)

    /** OCR 좌표 상자 하나를 뷰어(확대·회전 전) 좌표까지 옮긴다. */
    fun ocrToViewer(
        ocrRect: FloatRect,
        ocrScaleX: Float,
        ocrScaleY: Float,
        placement: ImagePlacement,
        imageWidth: Int,
        imageHeight: Int,
        ocrOffsetX: Float = 0f,
        ocrOffsetY: Float = 0f
    ): FloatRect {
        val original = ocrToOriginal(ocrRect, ocrScaleX, ocrScaleY, ocrOffsetX, ocrOffsetY)
        return originalToViewer(original, placement, imageWidth, imageHeight)
    }

    /**
     * 전체 매핑: OCR 상자 → 원본 → 뷰어 → 확대·이동 → 본문 회전 → 화면.
     *
     * @param zoomScale ZoomBox 배율(1 = 원본 크기), [panX]·[panY]는 확대 상태의 이동
     * @param rotationDegrees 본문 회전(0/90/180/270, 시계 방향)
     * @param containerWidth·[containerHeight] 회전 전 뷰어 컨테이너 크기(회전 피벗은 가운데)
     */
    fun mapOcrToScreen(
        ocrRect: FloatRect,
        ocrScaleX: Float,
        ocrScaleY: Float,
        placement: ImagePlacement,
        imageWidth: Int,
        imageHeight: Int,
        zoomScale: Float = 1f,
        panX: Float = 0f,
        panY: Float = 0f,
        pivotX: Float = 0f,
        pivotY: Float = 0f,
        rotationDegrees: Int = 0,
        containerWidth: Float = 0f,
        containerHeight: Float = 0f
    ): FloatRect {
        val viewer = ocrToViewer(ocrRect, ocrScaleX, ocrScaleY, placement, imageWidth, imageHeight)
        val zoomed = applyZoomPan(viewer, zoomScale, panX, panY, pivotX, pivotY)
        if (normalizeQuarterTurns(rotationDegrees) == 0) return zoomed
        val width = if (containerWidth > 0f) containerWidth else placement.width
        val height = if (containerHeight > 0f) containerHeight else placement.height
        return rotateRect(zoomed, rotationDegrees, width, height)
    }

    /** 화면 좌표를 원본 이미지 좌표로 되돌린다(테스트·디버그용). */
    fun mapScreenToOriginal(
        screenRect: FloatRect,
        placement: ImagePlacement,
        imageWidth: Int,
        imageHeight: Int,
        zoomScale: Float = 1f,
        panX: Float = 0f,
        panY: Float = 0f,
        pivotX: Float = 0f,
        pivotY: Float = 0f,
        rotationDegrees: Int = 0,
        containerWidth: Float = 0f,
        containerHeight: Float = 0f
    ): FloatRect {
        val quarter = normalizeQuarterTurns(rotationDegrees)
        val unrotated = if (quarter == 0) {
            screenRect
        } else {
            val width = if (containerWidth > 0f) containerWidth else placement.width
            val height = if (containerHeight > 0f) containerHeight else placement.height
            rotateRect(screenRect, -rotationDegrees, width, height)
        }
        val unzoomed = inverseZoomPan(unrotated, zoomScale, panX, panY, pivotX, pivotY)
        return viewerToOriginal(unzoomed, placement, imageWidth, imageHeight)
    }
}

/** 정수 상자 → 실수 상자. */
fun IntBox.toFloatRect(): FloatRect = FloatRect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())

/** 실수 상자 → 정수 상자(바깥쪽으로 반올림). */
fun FloatRect.toIntBoxOutward(): IntBox = IntBox(
    left = kotlin.math.floor(left).toInt(),
    top = kotlin.math.floor(top).toInt(),
    right = kotlin.math.ceil(right).toInt(),
    bottom = kotlin.math.ceil(bottom).toInt()
)
