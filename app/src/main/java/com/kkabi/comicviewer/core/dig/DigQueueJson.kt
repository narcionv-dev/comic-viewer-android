package com.kkabi.comicviewer.core.dig

import com.kkabi.comicviewer.core.NovelJson
import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import com.kkabi.comicviewer.core.parser.CountSource
import com.kkabi.comicviewer.core.parser.DigImage
import java.io.File
import java.io.IOException

/** 검증을 통과해 확정된 이미지 한 장의 기록(`progress.json` · `meta.json`). */
internal data class VerifiedEntry(
    /** 0부터(`DigImage.index`). */
    val index: Int,
    /** `001.webp` 처럼 화 폴더 안의 파일 이름. */
    val file: String,
    /** 실제로 받아 온 주소(폴백을 썼으면 폴백 주소). */
    val sourceUrl: String,
    /** 원래 1순위 주소. */
    val originalUrl: String,
    val cdnHost: String?,
    val bytes: Long,
    val referer: String?
)

internal data class ProgressDoc(
    val chapterUrl: String,
    val resolvedUrl: String,
    val parserId: String,
    val title: String,
    val seriesTitle: String?,
    val expectedCount: Int?,
    val expectedCountSource: CountSource,
    val verified: List<VerifiedEntry>,
    val lastVerifiedIndex: Int,
    val updatedAt: Long
)

internal data class StoredRequests(
    val request: DigEnqueueRequest
)

internal data class StoredQueueItem(
    val id: String,
    val request: DigEnqueueRequest,
    val parserId: String,
    val siteTargetKey: String,
    val originAtEnqueue: String,
    val url: String,
    val title: String,
    val seriesTitle: String?,
    val state: DigItemState,
    val expectedImages: Int?,
    val expectedCountSource: CountSource,
    val verifiedImages: Int,
    val collectedImages: Int,
    val missingIndices: List<Int>,
    val retryCount: Int,
    val waitUntilMillis: Long?,
    val error: ViewerError?,
    val browser: BrowserChallenge?,
    val domainNotice: DomainChangeNotice?,
    val storageShortfall: StorageShortfall?,
    val prevUrl: String?,
    val nextUrl: String?,
    val workId: String?,
    val episodeId: String?,
    val sourceUrl: String?,
    val sourceCollectedAtMillis: Long?,
    val images: List<DigImage>?,
    val missingOnly: Boolean,
    val createdAt: Long,
    val updatedAt: Long
)

internal data class StoredQueueState(
    val paused: Boolean,
    val items: List<StoredQueueItem>
)

/**
 * 큐·진행·메타 JSON 읽고 쓰기. `org.json`이 JVM 테스트에서 껍데기라 [NovelJson]을 그대로 쓴다.
 */
internal object DigQueueJson {

    fun parse(text: String): Any? = NovelJson.parse(text)

    fun q(value: String): String = NovelJson.quote(value)
    fun qOrNull(value: String?): String = NovelJson.quoteOrNull(value)

    /** 임시 파일에 쓰고 rename하는 원자적 쓰기. 쓰거나 옮기지 못하면 [IOException]을 던진다. */
    fun writeAtomic(file: File, text: String) {
        val parent = file.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
            throw IOException("저장 폴더를 만들지 못했어요: ${parent.name}")
        }
        val tmp = File(parent, file.name + ".tmp")
        var targetTouched = false
        try {
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                targetTouched = true
                if (file.exists()) file.delete()
                if (!tmp.renameTo(file)) {
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
            }
        } catch (error: IOException) {
            // 실패하면 임시 파일과 일부만 쓰인 대상을 남기지 않는다(기존 정상 파일은 보존).
            runCatching { tmp.delete() }
            if (targetTouched) runCatching { if (file.isFile) file.delete() }
            throw error
        }
    }

    // ---------------------------------------------------------------- VerifiedEntry

    private fun verifiedToJson(v: VerifiedEntry): String = buildString {
        append("{\"index\":").append(v.index)
        append(", \"file\":").append(q(v.file))
        append(", \"sourceUrl\":").append(q(v.sourceUrl))
        append(", \"originalUrl\":").append(q(v.originalUrl))
        append(", \"cdnHost\":").append(qOrNull(v.cdnHost))
        append(", \"bytes\":").append(v.bytes)
        append(", \"referer\":").append(qOrNull(v.referer))
        append("}")
    }

    private fun verifiedFromMap(map: Map<*, *>): VerifiedEntry? {
        val index = (map["index"] as? Number)?.toInt() ?: return null
        val file = map["file"] as? String ?: return null
        val sourceUrl = map["sourceUrl"] as? String ?: return null
        val originalUrl = map["originalUrl"] as? String ?: sourceUrl
        return VerifiedEntry(
            index = index,
            file = file,
            sourceUrl = sourceUrl,
            originalUrl = originalUrl,
            cdnHost = (map["cdnHost"] as? String)?.takeIf { it.isNotBlank() },
            bytes = (map["bytes"] as? Number)?.toLong() ?: 0L,
            referer = (map["referer"] as? String)?.takeIf { it.isNotBlank() }
        )
    }

    // ---------------------------------------------------------------- progress.json

    fun progressToJson(doc: ProgressDoc): String = buildString {
        append("{\n")
        append("  \"version\": 1,\n")
        append("  \"chapterUrl\": ").append(q(doc.chapterUrl)).append(",\n")
        append("  \"resolvedUrl\": ").append(q(doc.resolvedUrl)).append(",\n")
        append("  \"parserId\": ").append(q(doc.parserId)).append(",\n")
        append("  \"title\": ").append(q(doc.title)).append(",\n")
        append("  \"seriesTitle\": ").append(qOrNull(doc.seriesTitle)).append(",\n")
        append("  \"expectedCount\": ").append(doc.expectedCount?.toString() ?: "null").append(",\n")
        append("  \"expectedCountSource\": ").append(q(doc.expectedCountSource.name)).append(",\n")
        append("  \"lastVerifiedIndex\": ").append(doc.lastVerifiedIndex).append(",\n")
        append("  \"updatedAt\": ").append(doc.updatedAt).append(",\n")
        append("  \"verified\": [")
        append(doc.verified.joinToString(", ") { verifiedToJson(it) })
        append("]\n")
        append("}\n")
    }

    fun progressFromJson(text: String): ProgressDoc? {
        val root = runCatching { parse(text) }.getOrNull() as? Map<*, *> ?: return null
        val verified = (root["verified"] as? List<*>).orEmpty().mapNotNull { (it as? Map<*, *>)?.let(::verifiedFromMap) }
        return ProgressDoc(
            chapterUrl = root["chapterUrl"] as? String ?: "",
            resolvedUrl = root["resolvedUrl"] as? String ?: "",
            parserId = root["parserId"] as? String ?: "",
            title = root["title"] as? String ?: "",
            seriesTitle = (root["seriesTitle"] as? String)?.takeIf { it.isNotBlank() },
            expectedCount = (root["expectedCount"] as? Number)?.toInt(),
            expectedCountSource = parseCountSource(root["expectedCountSource"] as? String),
            verified = verified,
            lastVerifiedIndex = (root["lastVerifiedIndex"] as? Number)?.toInt() ?: -1,
            updatedAt = (root["updatedAt"] as? Number)?.toLong() ?: 0L
        )
    }

    // ---------------------------------------------------------------- meta.json (형식 3)

    fun buildMetaJson(
        url: String,
        title: String,
        prevUrl: String?,
        nextUrl: String?,
        seriesTitle: String?,
        seriesKey: String?,
        savedAtMillis: Long,
        collectedAtMillis: Long,
        totalBytes: Long,
        verified: List<VerifiedEntry>,
        originalUrls: List<String>,
        cdnHosts: List<String>,
        expectedCount: Int?,
        expectedCountSource: CountSource,
        parserId: String,
        sourceUrl: String? = null,
        workTitle: String? = null,
        workId: String? = null,
        episodeId: String? = null,
        sourceCollectedAtMillis: Long? = null
    ): String = buildString {
        append("{\n")
        // 기존 형식 2 필드 — ChapterDownloadStore가 그대로 읽는다.
        append("  \"version\": 3,\n")
        append("  \"url\": ").append(q(url)).append(",\n")
        append("  \"title\": ").append(q(title)).append(",\n")
        append("  \"prevUrl\": ").append(qOrNull(prevUrl)).append(",\n")
        append("  \"nextUrl\": ").append(qOrNull(nextUrl)).append(",\n")
        append("  \"seriesTitle\": ").append(qOrNull(seriesTitle)).append(",\n")
        append("  \"seriesKey\": ").append(qOrNull(seriesKey)).append(",\n")
        append("  \"savedAtMillis\": ").append(savedAtMillis).append(",\n")
        append("  \"totalBytes\": ").append(totalBytes).append(",\n")
        append("  \"images\": [")
        append(
            verified.joinToString(", ") { v ->
                "{\"file\": ${q(v.file)}, \"referer\": ${q(v.referer ?: url)}, " +
                    "\"sourceUrl\": ${q(v.sourceUrl)}, \"originalUrl\": ${q(v.originalUrl)}, " +
                    "\"cdnHost\": ${qOrNull(v.cdnHost)}, \"bytes\": ${v.bytes}}"
            }
        )
        append("],\n")
        // 형식 3 추가 필드.
        append("  \"collectedAtMillis\": ").append(collectedAtMillis).append(",\n")
        append("  \"originalUrl\": ").append(q(url)).append(",\n")
        append("  \"sourceUrls\": [")
        append(originalUrls.joinToString(", ") { q(it) })
        append("],\n")
        append("  \"cdnHosts\": [")
        append(cdnHosts.joinToString(", ") { q(it) })
        append("],\n")
        append("  \"expectedCount\": ").append(expectedCount?.toString() ?: "null").append(",\n")
        append("  \"expectedCountSource\": ").append(q(expectedCountSource.name)).append(",\n")
        append("  \"parserId\": ").append(q(parserId)).append(",\n")
        append("  \"sourceUrl\": ").append(qOrNull(sourceUrl)).append(",\n")
        append("  \"workTitle\": ").append(qOrNull(workTitle)).append(",\n")
        append("  \"workId\": ").append(qOrNull(workId)).append(",\n")
        append("  \"episodeId\": ").append(qOrNull(episodeId)).append(",\n")
        append("  \"imageCount\": ").append(expectedCount?.toString() ?: verified.size.toString()).append(",\n")
        val collectedAt = sourceCollectedAtMillis ?: collectedAtMillis
        append("  \"collectedAt\": ").append(q(java.time.Instant.ofEpochMilli(collectedAt).toString())).append("\n")
        append("}\n")
    }

    // ---------------------------------------------------------------- queue_v1.json

    private fun imageToJson(img: DigImage): String = buildString {
        append("{\"index\":").append(img.index)
        append(", \"url\":").append(q(img.url))
        append(", \"cdnHost\":").append(qOrNull(img.cdnHost))
        append(", \"referer\":").append(qOrNull(img.referer))
        append(", \"fallbackUrl\":").append(qOrNull(img.fallbackUrl))
        append(", \"fallbackCdnHost\":").append(qOrNull(img.fallbackCdnHost))
        append("}")
    }

    private fun imageFromMap(map: Map<*, *>): DigImage? {
        val url = map["url"] as? String ?: return null
        return DigImage(
            index = (map["index"] as? Number)?.toInt() ?: 0,
            url = url,
            cdnHost = (map["cdnHost"] as? String)?.takeIf { it.isNotBlank() },
            referer = (map["referer"] as? String)?.takeIf { it.isNotBlank() },
            fallbackUrl = (map["fallbackUrl"] as? String)?.takeIf { it.isNotBlank() },
            fallbackCdnHost = (map["fallbackCdnHost"] as? String)?.takeIf { it.isNotBlank() }
        )
    }

    private fun viewerErrorToJson(error: ViewerError?): String {
        if (error == null) return "null"
        return "{\"category\": ${q(error.category.name)}, \"retryable\": ${error.retryable}, " +
            "\"suggestedWaitMs\": ${error.suggestedWaitMs?.toString() ?: "null"}, " +
            "\"safeSummary\": ${q(error.safeSummary)}, \"causeCode\": ${qOrNull(error.causeCode)}, " +
            "\"httpStatus\": ${error.httpStatus?.toString() ?: "null"}, \"scope\": ${q(error.scope.name)}, " +
            "\"host\": ${qOrNull(error.host)}}"
    }

    private fun viewerErrorFromMap(map: Map<*, *>?): ViewerError? {
        map ?: return null
        val category = runCatching { ViewerErrorCategory.valueOf(map["category"] as String) }.getOrNull() ?: return null
        val scope = runCatching { ViewerErrorScope.valueOf(map["scope"] as String) }.getOrNull() ?: ViewerErrorScope.SITE_CONNECTION
        return ViewerError(
            category = category,
            retryable = map["retryable"] as? Boolean ?: false,
            suggestedWaitMs = (map["suggestedWaitMs"] as? Number)?.toLong(),
            safeSummary = map["safeSummary"] as? String ?: "",
            causeCode = (map["causeCode"] as? String)?.takeIf { it.isNotBlank() },
            httpStatus = (map["httpStatus"] as? Number)?.toInt(),
            scope = scope,
            host = (map["host"] as? String)?.takeIf { it.isNotBlank() }
        )
    }

    private fun browserToJson(b: BrowserChallenge?): String {
        if (b == null) return "null"
        return "{\"chapterUrl\": ${q(b.chapterUrl)}, \"imageUrl\": ${q(b.imageUrl)}, " +
            "\"host\": ${q(b.host)}, \"reason\": ${q(b.reason)}, \"retryToken\": ${q(b.retryToken)}}"
    }

    private fun browserFromMap(map: Map<*, *>?): BrowserChallenge? {
        map ?: return null
        return BrowserChallenge(
            chapterUrl = map["chapterUrl"] as? String ?: "",
            imageUrl = map["imageUrl"] as? String ?: "",
            host = map["host"] as? String ?: "",
            reason = map["reason"] as? String ?: "",
            retryToken = map["retryToken"] as? String ?: ""
        )
    }

    private fun noticeToJson(n: DomainChangeNotice?): String {
        if (n == null) return "null"
        return "{\"siteLabel\": ${q(n.siteLabel)}, \"siteTargetKey\": ${q(n.siteTargetKey)}, " +
            "\"oldOrigin\": ${q(n.oldOrigin)}, \"newOrigin\": ${q(n.newOrigin)}, \"affectedItems\": ${n.affectedItems}}"
    }

    private fun noticeFromMap(map: Map<*, *>?): DomainChangeNotice? {
        map ?: return null
        return DomainChangeNotice(
            siteLabel = map["siteLabel"] as? String ?: "",
            siteTargetKey = map["siteTargetKey"] as? String ?: "",
            oldOrigin = map["oldOrigin"] as? String ?: "",
            newOrigin = map["newOrigin"] as? String ?: "",
            affectedItems = (map["affectedItems"] as? Number)?.toInt() ?: 0
        )
    }

    private fun shortfallToJson(s: StorageShortfall?): String {
        if (s == null) return "null"
        return "{\"requiredBytes\": ${s.requiredBytes}, \"availableBytes\": ${s.availableBytes}}"
    }

    private fun shortfallFromMap(map: Map<*, *>?): StorageShortfall? {
        map ?: return null
        return StorageShortfall(
            requiredBytes = (map["requiredBytes"] as? Number)?.toLong() ?: 0L,
            availableBytes = (map["availableBytes"] as? Number)?.toLong() ?: 0L
        )
    }

    private fun itemToJson(item: StoredQueueItem): String = buildString {
        append("    {\n")
        append("      \"id\": ").append(q(item.id)).append(",\n")
        append("      \"parserId\": ").append(q(item.parserId)).append(",\n")
        append("      \"siteTargetKey\": ").append(q(item.siteTargetKey)).append(",\n")
        append("      \"originAtEnqueue\": ").append(q(item.originAtEnqueue)).append(",\n")
        append("      \"url\": ").append(q(item.url)).append(",\n")
        append("      \"title\": ").append(q(item.title)).append(",\n")
        append("      \"seriesTitle\": ").append(qOrNull(item.seriesTitle)).append(",\n")
        append("      \"state\": ").append(q(item.state.name)).append(",\n")
        append("      \"expectedImages\": ").append(item.expectedImages?.toString() ?: "null").append(",\n")
        append("      \"expectedCountSource\": ").append(q(item.expectedCountSource.name)).append(",\n")
        append("      \"verifiedImages\": ").append(item.verifiedImages).append(",\n")
        append("      \"collectedImages\": ").append(item.collectedImages).append(",\n")
        append("      \"missingIndices\": [")
        append(item.missingIndices.joinToString(", ") { it.toString() })
        append("],\n")
        append("      \"retryCount\": ").append(item.retryCount).append(",\n")
        append("      \"waitUntilMillis\": ").append(item.waitUntilMillis?.toString() ?: "null").append(",\n")
        append("      \"lastErrorSummary\": ").append(qOrNull(item.error?.safeSummary)).append(",\n")
        append("      \"error\": ").append(viewerErrorToJson(item.error)).append(",\n")
        append("      \"browser\": ").append(browserToJson(item.browser)).append(",\n")
        append("      \"domainNotice\": ").append(noticeToJson(item.domainNotice)).append(",\n")
        append("      \"storageShortfall\": ").append(shortfallToJson(item.storageShortfall)).append(",\n")
        append("      \"prevUrl\": ").append(qOrNull(item.prevUrl)).append(",\n")
        append("      \"nextUrl\": ").append(qOrNull(item.nextUrl)).append(",\n")
        append("      \"workId\": ").append(qOrNull(item.workId)).append(",\n")
        append("      \"episodeId\": ").append(qOrNull(item.episodeId)).append(",\n")
        append("      \"sourceUrl\": ").append(qOrNull(item.sourceUrl)).append(",\n")
        append("      \"sourceCollectedAtMillis\": ").append(item.sourceCollectedAtMillis?.toString() ?: "null").append(",\n")
        append("      \"missingOnly\": ").append(item.missingOnly).append(",\n")
        append("      \"request\": {\"url\": ").append(q(item.url))
        append(", \"title\": ").append(qOrNull(item.title))
        append(", \"seriesTitle\": ").append(qOrNull(item.seriesTitle))
        append(", \"parserId\": ").append(qOrNull(item.parserId))
        append(", \"expectedCount\": ").append(item.expectedImages?.toString() ?: "null")
        append(", \"expectedCountSource\": ").append(q(item.expectedCountSource.name))
        append(", \"prevUrl\": ").append(qOrNull(item.prevUrl))
        append(", \"nextUrl\": ").append(qOrNull(item.nextUrl))
        append(", \"workId\": ").append(qOrNull(item.workId))
        append(", \"episodeId\": ").append(qOrNull(item.episodeId))
        append(", \"images\": ")
        if (item.images == null) append("null") else append(item.images.joinToString(", ", "[", "]") { imageToJson(it) })
        append("},\n")
        append("      \"createdAt\": ").append(item.createdAt).append(",\n")
        append("      \"updatedAt\": ").append(item.updatedAt).append("\n")
        append("    }")
    }

    fun stateToJson(paused: Boolean, items: List<StoredQueueItem>): String = buildString {
        append("{\n")
        append("  \"queueVersion\": ").append(DigDownloadQueue.QUEUE_VERSION).append(",\n")
        append("  \"paused\": ").append(paused).append(",\n")
        append("  \"items\": [\n")
        append(items.joinToString(",\n") { itemToJson(it) })
        append("\n  ]\n")
        append("}\n")
    }

    fun stateFromJson(text: String): StoredQueueState? {
        val root = runCatching { parse(text) }.getOrNull() as? Map<*, *> ?: return null
        val paused = root["paused"] as? Boolean ?: false
        val items = (root["items"] as? List<*>).orEmpty().mapNotNull { raw ->
            val map = raw as? Map<*, *> ?: return@mapNotNull null
            val requestMap = map["request"] as? Map<*, *>
            val state = runCatching { DigItemState.valueOf(map["state"] as? String ?: "") }.getOrNull()
                ?: DigItemState.QUEUED
            val url = (map["url"] as? String) ?: (requestMap?.get("url") as? String) ?: return@mapNotNull null
            val images = (requestMap?.get("images") as? List<*>)?.mapNotNull { (it as? Map<*, *>)?.let(::imageFromMap) }
            val request = DigEnqueueRequest(
                url = (requestMap?.get("url") as? String) ?: url,
                title = (requestMap?.get("title") as? String)?.takeIf { it.isNotBlank() },
                seriesTitle = (requestMap?.get("seriesTitle") as? String)?.takeIf { it.isNotBlank() },
                parserId = (requestMap?.get("parserId") as? String)?.takeIf { it.isNotBlank() },
                images = images?.takeIf { it.isNotEmpty() },
                expectedCount = (requestMap?.get("expectedCount") as? Number)?.toInt(),
                expectedCountSource = parseCountSource(requestMap?.get("expectedCountSource") as? String),
                prevUrl = (requestMap?.get("prevUrl") as? String)?.takeIf { it.isNotBlank() },
                nextUrl = (requestMap?.get("nextUrl") as? String)?.takeIf { it.isNotBlank() },
                workId = (requestMap?.get("workId") as? String)?.takeIf { it.isNotBlank() },
                episodeId = (requestMap?.get("episodeId") as? String)?.takeIf { it.isNotBlank() }
            )
            StoredQueueItem(
                id = map["id"] as? String ?: url,
                request = request,
                parserId = map["parserId"] as? String ?: "",
                siteTargetKey = map["siteTargetKey"] as? String ?: "",
                originAtEnqueue = map["originAtEnqueue"] as? String ?: "",
                url = url,
                title = map["title"] as? String ?: "",
                seriesTitle = (map["seriesTitle"] as? String)?.takeIf { it.isNotBlank() },
                state = state,
                expectedImages = (map["expectedImages"] as? Number)?.toInt(),
                expectedCountSource = parseCountSource(map["expectedCountSource"] as? String),
                verifiedImages = (map["verifiedImages"] as? Number)?.toInt() ?: 0,
                collectedImages = (map["collectedImages"] as? Number)?.toInt() ?: 0,
                missingIndices = (map["missingIndices"] as? List<*>).orEmpty().mapNotNull { (it as? Number)?.toInt() },
                retryCount = (map["retryCount"] as? Number)?.toInt() ?: 0,
                waitUntilMillis = (map["waitUntilMillis"] as? Number)?.toLong(),
                error = viewerErrorFromMap(map["error"] as? Map<*, *>),
                browser = browserFromMap(map["browser"] as? Map<*, *>),
                domainNotice = noticeFromMap(map["domainNotice"] as? Map<*, *>),
                storageShortfall = shortfallFromMap(map["storageShortfall"] as? Map<*, *>),
                prevUrl = (map["prevUrl"] as? String)?.takeIf { it.isNotBlank() },
                nextUrl = (map["nextUrl"] as? String)?.takeIf { it.isNotBlank() },
                workId = (map["workId"] as? String)?.takeIf { it.isNotBlank() },
                episodeId = (map["episodeId"] as? String)?.takeIf { it.isNotBlank() },
                sourceUrl = (map["sourceUrl"] as? String)?.takeIf { it.isNotBlank() },
                sourceCollectedAtMillis = (map["sourceCollectedAtMillis"] as? Number)?.toLong(),
                images = images,
                missingOnly = map["missingOnly"] as? Boolean ?: false,
                createdAt = (map["createdAt"] as? Number)?.toLong() ?: 0L,
                updatedAt = (map["updatedAt"] as? Number)?.toLong() ?: 0L
            )
        }
        return StoredQueueState(paused, items)
    }

    fun parseCountSource(raw: String?): CountSource =
        runCatching { CountSource.valueOf(raw ?: "") }.getOrNull() ?: CountSource.UNKNOWN
}
