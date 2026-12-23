package com.kkabi.comicviewer.core.translation

import com.kkabi.comicviewer.core.NovelJson
import java.io.File

/** 캐시에 저장하는 번역 결과 한 페이지 분량. */
data class TranslationCacheEntry(
    val key: TranslationCacheKey,
    val regions: List<TranslationRegion>,
    /** 합성(번역 이미지) 모드 결과 파일 이름 — [RenderedImageStore]가 관리한다. 없으면 null. */
    val renderedImageId: String? = null,
    val createdAtMillis: Long = 0L
)

/**
 * 디스크 JSON 캐시(순수 Kotlin).
 *
 * - 파일 하나가 이미지 하나(`entries/<imageHash>.json`). 안에 [TranslationCacheKey] 전체를 적어 둔다.
 * - 읽을 때 키(언어·OCR 버전·번역 버전·후처리 버전)가 지금 것과 다르면 **그 자리에서 파일을 지우고**
 *   miss로 돌려준다(버전 불일치 자동 무효화).
 * - JSON이 깨졌거나 필드가 빠졌으면 파일을 지우고 miss로 돌려준다(손상 캐시 복구).
 * - 쓰기는 임시 파일 → 이름 바꾸기로 원자적이다.
 * - 이미지 캐시(합성 이미지)는 [renderedFile] 자리에 따로 둔다.
 */
class TranslationCache(
    private val rootDir: File,
    private val clock: () -> Long = { System.currentTimeMillis() }
) {
    private val entriesDir: File get() = File(rootDir, "entries")
    private val renderedDir: File get() = File(rootDir, "rendered")

    fun entryFile(key: TranslationCacheKey): File = File(entriesDir, sanitizeName(key.imageHash) + ".json")

    fun renderedFile(id: String): File = File(renderedDir, sanitizeName(id))

    /** 캐시에서 읽는다. 없거나, 버전이 다르거나, 깨졌으면 null. */
    fun read(key: TranslationCacheKey): TranslationCacheEntry? {
        val file = entryFile(key)
        if (!file.isFile) return null
        val raw = try {
            file.readText(Charsets.UTF_8)
        } catch (_: Exception) {
            return null
        }
        val entry = try {
            decode(raw)
        } catch (_: Exception) {
            null
        }
        if (entry == null || entry.key != key) {
            // 깨진 파일이거나 버전(키)이 바뀐 옛 캐시 → 지우고 다시 번역하게 둔다.
            runCatching { file.delete() }
            return null
        }
        return entry
    }

    /** 캐시에 쓴다. 실패해도 앱 동작을 막지 않도록 false만 돌려준다. */
    fun write(entry: TranslationCacheEntry): Boolean {
        return try {
            if (!entriesDir.exists() && !entriesDir.mkdirs()) return false
            val file = entryFile(entry.key)
            val temp = File(entriesDir, file.name + ".tmp")
            temp.writeText(encode(entry), Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    /** 캐시를 한 번 쓴 값으로 다시 쓸 때(예: 합성 이미지 파일 이름을 뒤늦게 붙일 때). */
    fun updateRenderedImage(key: TranslationCacheKey, renderedImageId: String?): Boolean {
        val current = read(key) ?: return false
        return write(current.copy(renderedImageId = renderedImageId))
    }

    fun delete(key: TranslationCacheKey) {
        runCatching { entryFile(key).delete() }
    }

    /** 합성 이미지 파일을 지운다. */
    fun deleteRendered(id: String?) {
        if (id.isNullOrBlank()) return
        runCatching { renderedFile(id).delete() }
    }

    fun clear() {
        runCatching { entriesDir.deleteRecursively() }
        runCatching { renderedDir.deleteRecursively() }
    }

    /** 오래된 캐시부터 지워 항목 수를 [maxEntries] 이하로 맞춘다. 지운 개수를 돌려준다. */
    fun trim(maxEntries: Int = 200): Int {
        val files = entriesDir.listFiles { file -> file.isFile && file.name.endsWith(".json") } ?: return 0
        if (files.size <= maxEntries) return 0
        val sorted = files.sortedBy { it.lastModified() }
        var removed = 0
        val excess = files.size - maxEntries
        for (i in 0 until excess) {
            val doomed = sorted[i]
            val entry = runCatching { decode(doomed.readText(Charsets.UTF_8)) }.getOrNull()
            if (entry?.renderedImageId != null) deleteRendered(entry.renderedImageId)
            if (doomed.delete()) removed++
        }
        return removed
    }

    companion object {

        /** 저장용 JSON 문자열. */
        fun encode(entry: TranslationCacheEntry): String = buildString {
            append('{')
            append("\"key\":{")
            append("\"imageHash\":").append(NovelJson.quote(entry.key.imageHash)).append(',')
            append("\"sourceLanguage\":").append(NovelJson.quote(entry.key.sourceLanguage)).append(',')
            append("\"targetLanguage\":").append(NovelJson.quote(entry.key.targetLanguage)).append(',')
            append("\"ocrVersion\":").append(NovelJson.quote(entry.key.ocrVersion)).append(',')
            append("\"translationVersion\":").append(NovelJson.quote(entry.key.translationVersion)).append(',')
            append("\"processingVersion\":").append(NovelJson.quote(entry.key.processingVersion))
            append("},")
            append("\"renderedImageId\":").append(NovelJson.quoteOrNull(entry.renderedImageId)).append(',')
            append("\"createdAtMillis\":").append(entry.createdAtMillis).append(',')
            append("\"regions\":[")
            entry.regions.forEachIndexed { index, region ->
                if (index > 0) append(',')
                append('{')
                append("\"id\":").append(region.id).append(',')
                append("\"sourceText\":").append(NovelJson.quote(region.sourceText)).append(',')
                append("\"translatedText\":").append(NovelJson.quote(region.translatedText)).append(',')
                append("\"boundingBox\":{")
                append("\"left\":").append(region.boundingBox.left).append(',')
                append("\"top\":").append(region.boundingBox.top).append(',')
                append("\"right\":").append(region.boundingBox.right).append(',')
                append("\"bottom\":").append(region.boundingBox.bottom)
                append("},")
                append("\"orientation\":").append(NovelJson.quote(region.orientation.name)).append(',')
                append("\"type\":").append(NovelJson.quote(region.type.name))
                append('}')
            }
            append(']')
            append('}')
        }

        /** 저장된 JSON을 읽는다. 형식이 틀리거나 필드가 빠지면 null. */
        fun decode(raw: String): TranslationCacheEntry? {
            val root = NovelJson.parse(raw) as? Map<*, *> ?: return null
            val keyMap = root["key"] as? Map<*, *> ?: return null
            val imageHash = keyMap["imageHash"] as? String ?: return null
            val source = keyMap["sourceLanguage"] as? String ?: return null
            val target = keyMap["targetLanguage"] as? String ?: return null
            val ocrVersion = keyMap["ocrVersion"] as? String ?: return null
            val translationVersion = keyMap["translationVersion"] as? String ?: return null
            val processingVersion = keyMap["processingVersion"] as? String ?: return null
            if (imageHash.isBlank()) return null
            val key = TranslationCacheKey(
                imageHash = imageHash,
                sourceLanguage = source,
                targetLanguage = target,
                ocrVersion = ocrVersion,
                translationVersion = translationVersion,
                processingVersion = processingVersion
            )
            val regionList = root["regions"] as? List<*> ?: return null
            val regions = ArrayList<TranslationRegion>(regionList.size)
            for (item in regionList) {
                val map = item as? Map<*, *> ?: return null
                val id = (map["id"] as? Number)?.toInt() ?: return null
                val sourceText = map["sourceText"] as? String ?: return null
                val translatedText = map["translatedText"] as? String ?: return null
                val boxMap = map["boundingBox"] as? Map<*, *> ?: return null
                val left = (boxMap["left"] as? Number)?.toInt() ?: return null
                val top = (boxMap["top"] as? Number)?.toInt() ?: return null
                val right = (boxMap["right"] as? Number)?.toInt() ?: return null
                val bottom = (boxMap["bottom"] as? Number)?.toInt() ?: return null
                val orientation = TextOrientation.parse(map["orientation"] as? String)
                val type = OcrRegionType.parse(map["type"] as? String)
                regions.add(
                    TranslationRegion(
                        id = id,
                        sourceText = sourceText,
                        translatedText = translatedText,
                        boundingBox = IntBox(left, top, right, bottom),
                        orientation = orientation,
                        type = type
                    )
                )
            }
            val rendered = root["renderedImageId"] as? String
            val createdAt = (root["createdAtMillis"] as? Number)?.toLong() ?: 0L
            return TranslationCacheEntry(
                key = key,
                regions = regions,
                renderedImageId = rendered?.takeIf { it.isNotBlank() },
                createdAtMillis = createdAt
            )
        }

        private fun sanitizeName(raw: String): String {
            val cleaned = raw.map { c -> if (c.isLetterOrDigit() || c == '.' || c == '-' || c == '_') c else '_' }.joinToString("")
            return cleaned.take(120).ifBlank { sha256Hex(raw) }
        }
    }
}
