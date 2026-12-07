package com.kkabi.comicviewer.core

/**
 * 만화 이미지가 아닌 것(아이콘·로고·배너·광고 픽셀)과 화면에 띄울 수 없을 만큼 작은 이미지를 걸러 내는 헬퍼.
 *
 * 걸러 내는 기준은 두 가지다.
 * 1. 주소(또는 파일 이름)가 [SKIP_PATTERNS]에 걸린다 — 추출기([ComicExtractor])가 쓰는 것과 같은 규칙이다.
 * 2. 이미지 크기가 [MIN_SIZE_PX]보다 작다 — 웹 미니앱의 "작은 이미지 숨기기"와 같은 기준(110px)이다.
 *
 * 크기는 이미지를 받아 봐야 알 수 있으므로, 목록에서 미리 걸러 내는 데는 주소 기준([filterUrls])을,
 * 이미지를 받은 뒤에는 크기 기준([isTooSmall])을 쓴다. 필터는 사용자가 끌 수 있게 ui에서 토글로 두면 된다.
 */
object ImageFilter {

    /** 아이콘·로고·배너·1x1 픽셀 등 만화 이미지가 아닌 주소를 거르는 패턴. 추출기와 같은 규칙을 공유한다. */
    val SKIP_PATTERNS: Regex = ComicExtractor.SKIP_PATTERNS

    /** 이 크기(px)보다 작은 변이 있으면 아이콘·장식으로 보고 숨긴다. */
    const val MIN_SIZE_PX = 110

    /** 주소 전체에서 [SKIP_PATTERNS]를 찾는다. 추출기와 같은 방식(도메인·쿼리 포함)이다. */
    fun isSkippedUrl(url: String?): Boolean {
        if (url.isNullOrBlank()) return true
        return SKIP_PATTERNS.containsMatchIn(url)
    }

    /** 파일 이름 부분만 보고 [SKIP_PATTERNS]를 찾는다. `?from=logo` 같은 쿼리 때문에 멀쩡한 이미지가 빠지지 않는다. */
    fun isSkippedFileName(url: String?): Boolean {
        val name = fileName(url)
        return name.isEmpty() || SKIP_PATTERNS.containsMatchIn(name)
    }

    /** 주소에서 쿼리(`?`)·프래그먼트(`#`)를 떼고 마지막 경로 조각만 돌려준다. */
    fun fileName(url: String?): String {
        if (url.isNullOrBlank()) return ""
        val path = url.substringBefore('#').substringBefore('?')
        return path.substringAfterLast('/').trim()
    }

    /** 확장자(소문자, 점 제외). 없으면 빈 문자열. */
    fun extension(url: String?): String {
        val name = fileName(url)
        if (!name.contains('.')) return ""
        return name.substringAfterLast('.').lowercase()
    }

    /** [width]x[height]가 [minSize]보다 작은 변을 가졌는지. 크기를 모르는(0 이하) 이미지도 작은 것으로 본다. */
    fun isTooSmall(width: Int, height: Int, minSize: Int = MIN_SIZE_PX): Boolean =
        width < minSize || height < minSize

    /** [size]가 작은 이미지인지. null(아직 모름)이면 false — 받아 보기 전에는 숨기지 않는다. */
    fun isTooSmall(size: ImageSize?, minSize: Int = MIN_SIZE_PX): Boolean {
        if (size == null) return false
        if (!size.isValid) return true
        return isTooSmall(size.width, size.height, minSize)
    }

    /**
     * 주소와 크기 기준을 모두 통과하는지. 어느 쪽을 볼지는 [checkUrl], [checkSize]로 고른다.
     * 크기를 아직 모르면(null) 크기 조건은 통과한 것으로 본다.
     */
    fun isVisible(
        url: String?,
        size: ImageSize? = null,
        minSize: Int = MIN_SIZE_PX,
        checkUrl: Boolean = true,
        checkSize: Boolean = true
    ): Boolean {
        if (checkUrl && isSkippedUrl(url)) return false
        if (checkSize && isTooSmall(size, minSize)) return false
        return true
    }

    /** 주소 목록에서 아이콘·로고·배너를 걸러 낸다(순서 유지, 중복 제거). */
    fun filterUrls(urls: List<String>): List<String> {
        val seen = LinkedHashSet<String>(urls.size)
        for (url in urls) {
            if (!isSkippedUrl(url)) seen.add(url)
        }
        return seen.toList()
    }

    /**
     * [images]에서 주소·크기 기준으로 숨길 이미지를 걸러 낸 새 목록을 돌려준다.
     * [sizes]는 [images]와 같은 순서의 크기이고, 모자라거나 null이면 "아직 모름"으로 본다.
     */
    fun filterImages(
        images: List<ComicImage>,
        sizes: List<ImageSize?> = emptyList(),
        minSize: Int = MIN_SIZE_PX,
        checkUrl: Boolean = true,
        checkSize: Boolean = true
    ): List<ComicImage> {
        if (!checkUrl && !checkSize) return images
        return images.filterIndexed { index, image ->
            isVisible(
                url = image.url,
                size = sizes.getOrNull(index),
                minSize = minSize,
                checkUrl = checkUrl,
                checkSize = checkSize
            )
        }
    }
}
