package com.kkabi.comicviewer.core.translation

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 번역 캐시 테스트 — 적중, 버전 변경 무효화, 손상 파일 복구, 합성 이미지 이름 저장.
 */
class TranslationCacheTest {

    private lateinit var dir: File
    private lateinit var cache: TranslationCache

    private val key = TranslationCacheKey.of(imageHash = "abc123")
    private val regions = listOf(
        TranslationRegion(
            id = 0,
            sourceText = "おはよう「テスト」",
            translatedText = "안녕\n\"테스트\" \\ 역슬래시",
            boundingBox = IntBox(10, 20, 110, 70),
            orientation = TextOrientation.VERTICAL,
            type = OcrRegionType.DIALOGUE
        ),
        TranslationRegion(
            id = 1,
            sourceText = "ドン",
            translatedText = "쿵",
            boundingBox = IntBox(200, 300, 260, 340),
            orientation = TextOrientation.HORIZONTAL,
            type = OcrRegionType.SFX
        )
    )

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("translation-cache-test").toFile()
        cache = TranslationCache(dir) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    @Test
    fun `저장한 번역을 같은 키로 그대로 읽는다`() {
        val entry = TranslationCacheEntry(key, regions, renderedImageId = null, createdAtMillis = 123L)
        assertTrue(cache.write(entry))

        val loaded = cache.read(key)
        assertNotNull(loaded)
        assertEquals(key, loaded!!.key)
        assertEquals(regions, loaded.regions)
        assertEquals(123L, loaded.createdAtMillis)
        assertNull(loaded.renderedImageId)
    }

    @Test
    fun `캐시가 없는 키는 null이다`() {
        assertNull(cache.read(key))
        assertNull(cache.read(TranslationCacheKey.of("other")))
    }

    @Test
    fun `버전이 하나라도 바뀌면 캐시를 무효화하고 옛 파일을 지운다`() {
        cache.write(TranslationCacheEntry(key, regions, null, 1L))
        val file = cache.entryFile(key)
        assertTrue(file.isFile)

        val changedOcr = key.copy(ocrVersion = "mlkit-ja-16.0.2")
        assertNull(cache.read(changedOcr))
        assertFalse("버전 불일치 캐시는 삭제돼야 한다", file.exists())

        cache.write(TranslationCacheEntry(key, regions, null, 1L))
        assertNull(cache.read(key.copy(translationVersion = "mlkit-translate-17.0.4-v1")))
        assertFalse(file.exists())

        cache.write(TranslationCacheEntry(key, regions, null, 1L))
        assertNull(cache.read(key.copy(processingVersion = "pipeline-v2")))
        assertFalse(file.exists())

        cache.write(TranslationCacheEntry(key, regions, null, 1L))
        assertNull(cache.read(key.copy(targetLanguage = "en")))
        assertFalse(file.exists())
    }

    @Test
    fun `깨진 JSON은 손상 캐시로 보고 지운 뒤 null을 돌려준다`() {
        val file = cache.entryFile(key)
        file.parentFile?.mkdirs()
        file.writeText("{이건 JSON이 아니에요", Charsets.UTF_8)

        assertNull(cache.read(key))
        assertFalse("손상 파일은 복구 대상으로 남기지 않는다", file.exists())

        // 그 뒤 정상 저장·읽기는 그대로 된다.
        cache.write(TranslationCacheEntry(key, regions, null, 5L))
        assertEquals(regions, cache.read(key)?.regions)
    }

    @Test
    fun `필드가 빠진 JSON과 잘못된 상자도 손상으로 처리한다`() {
        val file = cache.entryFile(key)
        file.parentFile?.mkdirs()
        file.writeText("""{"key":{"imageHash":"abc123"},"regions":[]}""", Charsets.UTF_8)
        assertNull(cache.read(key))
        assertFalse(file.exists())

        // 필수 필드가 모두 있지만 regions 항목에 boundingBox가 깨진 경우
        val brokenRegion = TranslationCache.encode(
            TranslationCacheEntry(
                key,
                listOf(TranslationRegion(0, "あ", "아", IntBox(0, 0, 10, 10))),
                null,
                1L
            )
        ).replace("\"left\":0", "\"left\":\"x\"")
        file.writeText(brokenRegion, Charsets.UTF_8)
        assertNull(cache.read(key))
        assertFalse(file.exists())
    }

    @Test
    fun `합성 이미지 파일 이름을 나중에 붙여 저장하고 다시 읽는다`() {
        cache.write(TranslationCacheEntry(key, regions, null, 1L))
        assertTrue(cache.updateRenderedImage(key, "rendered.png"))

        val loaded = cache.read(key)
        assertEquals("rendered.png", loaded?.renderedImageId)
        assertEquals(regions, loaded?.regions)

        cache.deleteRendered("rendered.png")
        assertTrue(cache.updateRenderedImage(key, null))
        assertNull(cache.read(key)?.renderedImageId)

        // 없는 키에는 붙이지 않는다.
        assertFalse(cache.updateRenderedImage(TranslationCacheKey.of("nope"), "x.png"))
    }

    @Test
    fun `캐시 키는 언어와 버전 전체를 포함하고 이미지 주소 해시는 안정적이다`() {
        val a = TranslationCacheKey.of("hash")
        assertEquals(a, TranslationCacheKey.of("hash"))
        assertEquals(64, TranslationCacheKey.imageHash("https://a.test/1.jpg", "https://a.test").length)
        assertEquals(
            TranslationCacheKey.imageHash("https://a.test/1.jpg", "https://a.test"),
            TranslationCacheKey.imageHash("https://a.test/1.jpg", "https://a.test")
        )
        assertTrue(TranslationCacheKey.imageHash("https://a.test/1.jpg") != TranslationCacheKey.imageHash("https://a.test/2.jpg"))
        assertEquals("ja", a.sourceLanguage)
        assertEquals("ko", a.targetLanguage)

        val base = a.cacheId()
        assertTrue(base != a.copy(ocrVersion = "x").cacheId())
        assertTrue(base != a.copy(translationVersion = "x").cacheId())
        assertTrue(base != a.copy(processingVersion = "x").cacheId())
        assertTrue(base != a.copy(sourceLanguage = "en").cacheId())
    }

    @Test
    fun `clear는 캐시 파일을 모두 지운다`() {
        cache.write(TranslationCacheEntry(key, regions, null, 1L))
        cache.write(TranslationCacheEntry(TranslationCacheKey.of("other"), regions, null, 1L))
        cache.clear()
        assertNull(cache.read(key))
        assertNull(cache.read(TranslationCacheKey.of("other")))
    }

    @Test
    fun `trim은 오래된 캐시부터 지워 최대 개수 안으로 맞춘다`() {
        val keys = (0 until 5).map { TranslationCacheKey.of("hash-$it") }
        keys.forEachIndexed { index, k ->
            cache.write(TranslationCacheEntry(k, regions, null, index.toLong()))
            cache.entryFile(k).setLastModified(1_000L + index * 1_000L)
        }
        val removed = cache.trim(maxEntries = 3)
        assertEquals(2, removed)
        assertNull(cache.read(keys[0]))
        assertNull(cache.read(keys[1]))
        assertNotNull(cache.read(keys[2]))
        assertNotNull(cache.read(keys[3]))
        assertNotNull(cache.read(keys[4]))

        // 개수 안이면 아무것도 지우지 않는다.
        assertEquals(0, cache.trim(maxEntries = 10))
    }
}
