package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.NovelJson
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * 다운로드 한 장을 구분하는 다섯 가지 값.
 *
 * 파일 이름만으로 중복을 판단하지 않는다. 같은 이름이라도 사이트·작품·회차·쪽·주소가 다르면
 * 다른 그림이고, 사이트·작품·회차·쪽·주소가 모두 같아야 같은 그림이다.
 *
 * @property sourceId 소스 식별자(`"generic"`·`"manatoki"`·`"parser:cookmana"` 등).
 * @property workId 작품 식별자(작품 주소·번호에서 뽑는다. 모르면 작품 주소 해시).
 * @property episodeId 회차 식별자(회차 주소·번호에서 뽑는다. 모르면 회차 주소 해시).
 * @property pageIndex 0부터 세는 쪽 번호.
 * @property urlHash 이미지 주소의 SHA-256 앞 16자리.
 */
data class DownloadIdentity(
    val sourceId: String,
    val workId: String,
    val episodeId: String,
    val pageIndex: Int,
    val urlHash: String
) {
    /** 저장소·중복 판정의 키. */
    fun key(): String = "$sourceId|$workId|$episodeId|$pageIndex|$urlHash"

    companion object {
        /** 이미지 주소의 해시(앞 16자리). */
        fun urlHash(imageUrl: String): String = sha256Prefix(imageUrl.trim())

        fun of(
            sourceId: String,
            workId: String,
            episodeId: String,
            pageIndex: Int,
            imageUrl: String
        ): DownloadIdentity = DownloadIdentity(
            sourceId = sourceId.trim(),
            workId = workId.trim(),
            episodeId = episodeId.trim(),
            pageIndex = pageIndex.coerceAtLeast(0),
            urlHash = urlHash(imageUrl)
        )

        internal fun sha256Prefix(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            val out = StringBuilder(16)
            for (index in 0 until 8) out.append("%02x".format(digest[index].toInt() and 0xFF))
            return out.toString()
        }
    }
}

/**
 * 다운로드 한 장의 영구 기록.
 *
 * @property filePath 최종 저장 파일의 절대 경로.
 * @property status 표준 상태.
 * @property sizeBytes 저장한 파일 크기(모르면 0).
 * @property timestamp 마지막 갱신 시각(밀리초).
 */
data class DownloadRecord(
    val identity: DownloadIdentity,
    val filePath: String,
    val status: DownloadStatus,
    val sizeBytes: Long = 0L,
    val timestamp: Long = 0L
) {
    val key: String get() = identity.key()

    /** 저장된 파일로 다시 받지 않아도 되는지(완료 상태). */
    val isCompleted: Boolean get() = status == DownloadStatus.COMPLETED
}

/**
 * 다운로드 상태 영구 기록소(`filesDir/download_records/records_v1.json`).
 *
 * 새 DB(Room)를 추가하지 않고 기존 앱의 JSON 파일 방식([com.kkabi.comicviewer.core.dig.DigDownloadQueue]의
 * `queue_v1.json`·[com.kkabi.comicviewer.core.NovelJson])을 그대로 잇는다.
 * 한 장을 마칠 때마다 임시 파일에 쓴 뒤 rename하는 원자적 쓰기로 저장한다.
 * 읽다가 깨진 파일은 `.bad`로 백업하고 빈 기록으로 시작한다(앱이 멈추지 않는다).
 *
 * 여러 코루틴(동시에 받는 페이지들)에서 불려도 안전하도록 내부 잠금으로 직렬화한다.
 */
class DownloadRepository(
    private val dir: File,
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxRecords: Int = MAX_RECORDS
) {

    private val lock = Any()
    private val records = LinkedHashMap<String, DownloadRecord>()
    private var loaded = false

    /** 기록 파일 경로. */
    val file: File get() = File(dir, FILE_NAME)

    /** 깨진 기록 파일을 백업했을 때 그 안내(없으면 null). */
    @Volatile
    var restoreWarning: String? = null
        private set

    private fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            restoreLocked()
            loaded = true
        }
    }

    /** [identity]의 기록. 없으면 null. */
    fun record(identity: DownloadIdentity): DownloadRecord? {
        ensureLoaded()
        return synchronized(lock) { records[identity.key()] }
    }

    /** 기록 하나를 넣는다(같은 키면 바꾼다). */
    fun put(record: DownloadRecord): DownloadRecord {
        ensureLoaded()
        val stamped = record.copy(timestamp = if (record.timestamp > 0L) record.timestamp else clock())
        synchronized(lock) {
            records.remove(stamped.key)
            records[stamped.key] = stamped
            pruneLocked()
            persistLocked()
        }
        return stamped
    }

    /** 상태만 바꿔 기록한다(기록이 없으면 [filePath]·[sizeBytes]로 새로 만든다). */
    fun mark(
        identity: DownloadIdentity,
        status: DownloadStatus,
        filePath: String? = null,
        sizeBytes: Long? = null,
        timestamp: Long = clock()
    ): DownloadRecord {
        ensureLoaded()
        return synchronized(lock) {
            val previous = records[identity.key()]
            val next = DownloadRecord(
                identity = identity,
                filePath = filePath ?: previous?.filePath.orEmpty(),
                status = status,
                sizeBytes = sizeBytes ?: previous?.sizeBytes ?: 0L,
                timestamp = timestamp
            )
            records.remove(next.key)
            records[next.key] = next
            pruneLocked()
            persistLocked()
            next
        }
    }

    /** 기록 하나를 지운다. */
    fun remove(identity: DownloadIdentity): Boolean {
        ensureLoaded()
        synchronized(lock) {
            if (records.remove(identity.key()) == null) return false
            persistLocked()
            return true
        }
    }

    /** [sourceId]·[workId]·[episodeId]의 모든 쪽 기록(쪽 번호 순). */
    fun forEpisode(sourceId: String, workId: String, episodeId: String): List<DownloadRecord> {
        ensureLoaded()
        return synchronized(lock) {
            records.values
                .filter {
                    it.identity.sourceId == sourceId &&
                        it.identity.workId == workId &&
                        it.identity.episodeId == episodeId
                }
                .sortedBy { it.identity.pageIndex }
        }
    }

    /** 전체 기록(갱신 순). */
    fun all(): List<DownloadRecord> {
        ensureLoaded()
        return synchronized(lock) { records.values.toList() }
    }

    /** 기록 수. */
    fun size(): Int {
        ensureLoaded()
        return synchronized(lock) { records.size }
    }

    /** 모든 기록을 지운다(파일도 비운다). */
    fun clear() {
        ensureLoaded()
        synchronized(lock) {
            records.clear()
            persistLocked()
        }
    }

    // ---------------------------------------------------------------- 내부

    private fun pruneLocked() {
        if (records.size <= maxRecords) return
        val overflow = records.size - maxRecords
        val keys = records.keys.take(overflow)
        for (key in keys) records.remove(key)
    }

    private fun restoreLocked() {
        records.clear()
        val target = file
        if (!target.isFile) return
        val text = runCatching { target.readText(Charsets.UTF_8) }.getOrNull()
        val parsed = text?.let { runCatching { NovelJson.parse(it) }.getOrNull() } as? Map<*, *>
        val list = parsed?.get("records") as? List<*>
        if (text != null && (parsed == null || list == null)) {
            backupCorruptLocked(target)
            return
        }
        for (item in list.orEmpty()) {
            val map = item as? Map<*, *> ?: continue
            val record = recordFromMap(map) ?: continue
            records[record.key] = record
        }
    }

    private fun backupCorruptLocked(target: File) {
        val backup = File(dir, FILE_NAME + ".bad")
        runCatching {
            if (backup.exists()) backup.delete()
            target.renameTo(backup)
        }
        restoreWarning = "다운로드 기록 파일이 깨져 백업하고 빈 기록으로 시작했어요."
    }

    private fun persistLocked() {
        val text = buildString(128 + records.size * 160) {
            append("{\n  \"version\": ").append(FORMAT_VERSION).append(",\n  \"records\": [")
            var first = true
            for (record in records.values) {
                if (!first) append(',')
                first = false
                append('\n')
                append("    ").append(recordToJson(record))
            }
            if (!first) append('\n')
            append("  ]\n}\n")
        }
        try {
            writeAtomic(file, text)
        } catch (error: IOException) {
            // 기록을 못 써도 파일 다운로드는 이어져야 한다(다음 기회에 다시 쓴다).
            runCatching { }
        }
    }

    private fun recordToJson(record: DownloadRecord): String = buildString(128) {
        append('{')
        append("\"sourceId\": ").append(NovelJson.quote(record.identity.sourceId)).append(", ")
        append("\"workId\": ").append(NovelJson.quote(record.identity.workId)).append(", ")
        append("\"episodeId\": ").append(NovelJson.quote(record.identity.episodeId)).append(", ")
        append("\"pageIndex\": ").append(record.identity.pageIndex).append(", ")
        append("\"urlHash\": ").append(NovelJson.quote(record.identity.urlHash)).append(", ")
        append("\"filePath\": ").append(NovelJson.quote(record.filePath)).append(", ")
        append("\"status\": ").append(NovelJson.quote(record.status.name)).append(", ")
        append("\"sizeBytes\": ").append(record.sizeBytes).append(", ")
        append("\"timestamp\": ").append(record.timestamp)
        append('}')
    }

    private fun recordFromMap(map: Map<*, *>): DownloadRecord? {
        val sourceId = map["sourceId"] as? String ?: return null
        val workId = map["workId"] as? String ?: return null
        val episodeId = map["episodeId"] as? String ?: return null
        val pageIndex = (map["pageIndex"] as? Number)?.toInt() ?: return null
        val urlHash = map["urlHash"] as? String ?: return null
        val status = runCatching {
            DownloadStatus.valueOf((map["status"] as? String).orEmpty().uppercase())
        }.getOrNull() ?: return null
        return DownloadRecord(
            identity = DownloadIdentity(sourceId, workId, episodeId, pageIndex, urlHash),
            filePath = map["filePath"] as? String ?: "",
            status = status,
            sizeBytes = (map["sizeBytes"] as? Number)?.toLong() ?: 0L,
            timestamp = (map["timestamp"] as? Number)?.toLong() ?: 0L
        )
    }

    private fun writeAtomic(target: File, text: String) {
        val parent = target.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
            throw IOException("기록 폴더를 만들지 못했어요: ${parent.name}")
        }
        val tmp = File(parent, target.name + ".tmp")
        try {
            tmp.writeText(text, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                if (target.exists() && !target.delete()) throw IOException("기록 파일을 바꿀 수 없어요.")
                if (!tmp.renameTo(target)) {
                    tmp.copyTo(target, overwrite = true)
                    tmp.delete()
                }
            }
        } catch (error: IOException) {
            runCatching { tmp.delete() }
            throw error
        }
    }

    companion object {
        /** 앱 내부 저장소의 기록 폴더 이름(`filesDir/download_records`). */
        const val DIR_NAME = "download_records"

        /** 기록 파일 이름. */
        const val FILE_NAME = "records_v1.json"

        const val FORMAT_VERSION = 1

        /** 기록을 이만큼만 남긴다(오래된 것부터 버린다). */
        const val MAX_RECORDS = 20_000
    }
}
