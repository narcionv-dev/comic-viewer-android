package com.kkabi.comicviewer.core.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 백업 ZIP 컨테이너.
 *
 * ```
 * manifest.json          format·schemaVersion·app·createdAt·files[{name,bytes,sha256}]
 * favorites.json         즐겨찾기 · 보관함
 * reader_positions.json  이어보기 위치(pos_*) · 최근 기록
 * ui_settings.json       뷰어·화면 설정 9키(허용 목록)
 * api_urls.json          사이트·API 주소 4키
 * ```
 *
 * 무결성: manifest에 적힌 파일마다 크기와 SHA-256을 ZIP 안의 실제 바이트와 대조한다.
 * 상위 `schemaVersion`은 거부하고, 깨진 ZIP·빠진 파일·여분 항목·압축 폭탄은 모두 오류로 끝낸다.
 */
internal object BackupArchive {

    const val FORMAT = "kkabi-backup"
    const val APP_ID = "com.kkabi.comicviewer"
    const val SCHEMA_VERSION = 1

    const val MANIFEST = "manifest.json"
    const val FAVORITES_FILE = "favorites.json"
    const val POSITIONS_FILE = "reader_positions.json"
    const val UI_SETTINGS_FILE = "ui_settings.json"
    const val API_URLS_FILE = "api_urls.json"

    val DATA_FILES: List<String> = listOf(
        FAVORITES_FILE,
        POSITIONS_FILE,
        UI_SETTINGS_FILE,
        API_URLS_FILE
    )

    const val MAX_ENTRIES = 16
    const val MAX_ENTRY_BYTES = 4 * 1024 * 1024
    const val MAX_TOTAL_BYTES = 8 * 1024 * 1024
    const val MAX_ARCHIVE_BYTES = 8 * 1024 * 1024

    private val SHA256_REGEX = Regex("^[0-9a-f]{64}$")

    sealed interface Decode {
        data class Success(
            val schemaVersion: Int,
            val createdAt: Long,
            val snapshot: BackupSnapshot,
            val warnings: List<String>
        ) : Decode

        data class Failure(val error: BackupError) : Decode
    }

    // ---------------------------------------------------------------- 쓰기

    fun encode(snapshot: BackupSnapshot, createdAt: Long, appVersion: String?): ByteArray {
        val files = LinkedHashMap<String, ByteArray>()
        files[FAVORITES_FILE] = FavoritesCodec.encodeDocument(snapshot.favorites, SCHEMA_VERSION)
        files[POSITIONS_FILE] = PositionsCodec.encodeDocument(snapshot.positions, SCHEMA_VERSION)
        files[UI_SETTINGS_FILE] = UiSettingsSchema.encodeDocument(snapshot.uiSettings, SCHEMA_VERSION)
        files[API_URLS_FILE] = ApiUrlSchema.encodeDocument(snapshot.apiUrls, SCHEMA_VERSION)

        val fileEntries = files.map { (name, bytes) ->
            linkedMapOf(
                "name" to name,
                "bytes" to bytes.size.toLong(),
                "sha256" to sha256Hex(bytes)
            )
        }
        val manifest = linkedMapOf<String, Any?>(
            "format" to FORMAT,
            "schemaVersion" to SCHEMA_VERSION,
            "app" to APP_ID,
            "createdAt" to createdAt,
            "files" to fileEntries
        )
        if (!appVersion.isNullOrBlank()) manifest["appVersion"] = appVersion.take(64)
        val manifestBytes = BackupJson.stringify(manifest).toByteArray(Charsets.UTF_8)

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            writeEntry(zip, MANIFEST, manifestBytes, createdAt)
            for ((name, bytes) in files) writeEntry(zip, name, bytes, createdAt)
        }
        return out.toByteArray()
    }

    private fun writeEntry(zip: ZipOutputStream, name: String, bytes: ByteArray, time: Long) {
        val entry = ZipEntry(name)
        if (time > 0) entry.time = time
        zip.putNextEntry(entry)
        zip.write(bytes)
        zip.closeEntry()
    }

    // ---------------------------------------------------------------- 읽기

    fun decode(bytes: ByteArray): Decode {
        if (bytes.isEmpty()) {
            return Decode.Failure(BackupError(BackupErrorCode.EMPTY_ARCHIVE, "백업 파일이 비어 있어요."))
        }
        if (bytes.size > MAX_ARCHIVE_BYTES) {
            return Decode.Failure(BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업 파일이 너무 커요."))
        }
        // 표준 ZIP은 로컬 파일 헤더('PK\u0003\u0004')로 시작하고 끝에 중앙 디렉터리('PK\u0005\u0006')가 있다.
        // 엉뚱한 파일·잘린 ZIP을 여기서 구분한다(ZipInputStream은 헤더가 깨져도 조용히 끝나는 때가 있다).
        if (bytes.size < 4 || bytes[0] != 'P'.code.toByte() || bytes[1] != 'K'.code.toByte() ||
            !hasEndOfCentralDirectory(bytes)
        ) {
            return Decode.Failure(BackupError(BackupErrorCode.INVALID_ZIP, "백업 ZIP 파일이 아니거나 손상됐어요."))
        }

        val entries = LinkedHashMap<String, ByteArray>()
        var totalBytes = 0
        try {
            ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entries.size >= MAX_ENTRIES) {
                        return Decode.Failure(BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업 파일 항목이 너무 많아요."))
                    }
                    val name = entry.name.orEmpty()
                    if (name.isEmpty() || name.contains('/') || name.contains('\\') || name.contains("..") || entry.isDirectory) {
                        return Decode.Failure(BackupError(BackupErrorCode.INVALID_ZIP, "백업 압축 안에 허용되지 않는 경로가 있어요."))
                    }
                    if (entries.containsKey(name)) {
                        return Decode.Failure(BackupError(BackupErrorCode.INVALID_ZIP, "백업 압축 안에 같은 이름의 항목이 두 번 있어요."))
                    }
                    val limit = minOf(MAX_ENTRY_BYTES, MAX_TOTAL_BYTES - totalBytes)
                    val data = readLimited(zip, limit)
                        ?: return Decode.Failure(BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업 항목이 허용 크기를 넘어요."))
                    entries[name] = data
                    totalBytes += data.size
                    zip.closeEntry()
                }
            }
        } catch (t: Throwable) {
            return Decode.Failure(BackupError(BackupErrorCode.INVALID_ZIP, "백업 ZIP 파일이 손상됐어요.", t.message))
        }
        return decodeEntries(entries)
    }

    private fun decodeEntries(entries: Map<String, ByteArray>): Decode {
        val manifestBytes = entries[MANIFEST]
            ?: return Decode.Failure(BackupError(BackupErrorCode.MISSING_MANIFEST, "백업 파일에 manifest.json이 없어요."))
        val manifest = try {
            toStringMap(BackupJson.parse(manifestBytes.toString(Charsets.UTF_8)))
        } catch (t: Throwable) {
            null
        } ?: return Decode.Failure(BackupError(BackupErrorCode.INVALID_MANIFEST, "백업의 manifest.json을 읽지 못했어요."))

        if (manifest["format"] != FORMAT || manifest["app"] != APP_ID) {
            return Decode.Failure(
                BackupError(BackupErrorCode.INVALID_MANIFEST, "이 앱의 백업 파일이 아니에요.")
            )
        }

        val schemaRaw = manifest["schemaVersion"]
        val schemaVersion = when (schemaRaw) {
            is Long -> schemaRaw
            is Int -> schemaRaw.toLong()
            else -> null
        } ?: return Decode.Failure(BackupError(BackupErrorCode.INVALID_MANIFEST, "백업 스키마 버전이 없어요."))
        if (schemaVersion > SCHEMA_VERSION) {
            return Decode.Failure(
                BackupError(
                    BackupErrorCode.UNSUPPORTED_SCHEMA_VERSION,
                    "더 새 버전 앱에서 만든 백업이에요. 앱을 업데이트한 뒤 다시 시도해 주세요."
                )
            )
        }
        if (schemaVersion < 1L) {
            return Decode.Failure(BackupError(BackupErrorCode.INVALID_SCHEMA_VERSION, "백업 스키마 버전이 올바르지 않아요."))
        }
        // 현재 최신은 1이라 1보다 작은 버전은 없다. 나중에 2가 생기면 이 자리에서 1→2 변환을 적용한다.
        val version = schemaVersion.toInt()
        if (version != SCHEMA_VERSION) {
            return Decode.Failure(BackupError(BackupErrorCode.INVALID_SCHEMA_VERSION, "지원하지 않는 백업 스키마 버전이에요."))
        }

        val createdAtRaw = manifest["createdAt"]
        val createdAt = when (createdAtRaw) {
            null -> 0L
            is Long -> createdAtRaw
            is Int -> createdAtRaw.toLong()
            else -> return Decode.Failure(BackupError(BackupErrorCode.INVALID_MANIFEST, "백업 생성 시각이 올바르지 않아요."))
        }
        if (createdAt < 0) {
            return Decode.Failure(BackupError(BackupErrorCode.INVALID_MANIFEST, "백업 생성 시각이 올바르지 않아요."))
        }

        val filesRaw = manifest["files"] as? List<*>
            ?: return Decode.Failure(BackupError(BackupErrorCode.INVALID_MANIFEST, "백업 파일 목록이 없어요."))
        val listed = LinkedHashMap<String, ManifestFile>()
        for (raw in filesRaw) {
            val map = raw as? Map<*, *> ?: return Decode.Failure(invalidManifest("파일 목록 형식이 잘못됐어요."))
            val name = map["name"] as? String ?: return Decode.Failure(invalidManifest("파일 이름이 없어요."))
            val size = when (val v = map["bytes"]) {
                is Long -> v
                is Int -> v.toLong()
                else -> null
            } ?: return Decode.Failure(invalidManifest("파일 크기가 없어요."))
            val sha = map["sha256"] as? String ?: return Decode.Failure(invalidManifest("파일 체크섬이 없어요."))
            if (size < 0 || !SHA256_REGEX.matches(sha)) {
                return Decode.Failure(invalidManifest("파일 체크섬 형식이 잘못됐어요."))
            }
            if (listed.containsKey(name)) {
                return Decode.Failure(invalidManifest("파일 목록에 같은 이름이 두 번 있어요."))
            }
            listed[name] = ManifestFile(name, size, sha)
        }

        for (name in DATA_FILES) {
            if (!listed.containsKey(name)) {
                return Decode.Failure(BackupError(BackupErrorCode.MISSING_FILE, "백업 파일에 필요한 항목이 빠져 있어요."))
            }
        }
        for (name in listed.keys) {
            if (name !in DATA_FILES) {
                return Decode.Failure(BackupError(BackupErrorCode.UNEXPECTED_FILE, "백업 파일에 예상하지 못한 항목이 있어요."))
            }
        }
        for (name in entries.keys) {
            if (name != MANIFEST && name !in DATA_FILES) {
                return Decode.Failure(BackupError(BackupErrorCode.UNEXPECTED_FILE, "백업 파일에 예상하지 못한 항목이 있어요."))
            }
        }
        for (name in DATA_FILES) {
            if (!entries.containsKey(name)) {
                return Decode.Failure(BackupError(BackupErrorCode.MISSING_FILE, "백업 파일에 필요한 항목이 빠져 있어요."))
            }
        }

        // 체크섬·크기 검증
        for (name in DATA_FILES) {
            val meta = listed.getValue(name)
            val data = entries.getValue(name)
            if (data.size.toLong() != meta.bytes || sha256Hex(data) != meta.sha256) {
                return Decode.Failure(
                    BackupError(BackupErrorCode.CHECKSUM_MISMATCH, "백업 파일 내용이 손상됐어요(체크섬 불일치).")
                )
            }
        }

        val warnings = ArrayList<String>()
        return try {
            val favorites = FavoritesCodec.decodeDocument(
                dataRoot(entries.getValue(FAVORITES_FILE), FavoritesCodec.STORE, version),
                version
            )
            val positions = PositionsCodec.decodeDocument(
                dataRoot(entries.getValue(POSITIONS_FILE), PositionsCodec.STORE, version),
                version,
                warnings
            )
            val uiSettings = UiSettingsSchema.decodeDocument(
                dataRoot(entries.getValue(UI_SETTINGS_FILE), UiSettingsSchema.STORE, version),
                version,
                warnings
            )
            val apiUrls = ApiUrlSchema.decodeDocument(
                dataRoot(entries.getValue(API_URLS_FILE), "api_urls", version),
                version,
                warnings
            )
            val snapshot = BackupSnapshot(favorites, positions, uiSettings, apiUrls)
            warnings.addAll(BackupWarnings.forSnapshot(snapshot))
            Decode.Success(version, createdAt, snapshot, warnings.distinct())
        } catch (e: BackupDecodeException) {
            Decode.Failure(e.error)
        }
    }

    private fun dataRoot(bytes: ByteArray, expectedStore: String, schemaVersion: Int): Map<String, Any?> {
        val parsed = try {
            BackupJson.parse(bytes.toString(Charsets.UTF_8))
        } catch (t: Throwable) {
            throw BackupDecodeException(BackupError(BackupErrorCode.INVALID_JSON, "백업 안의 내용(JSON)을 읽지 못했어요."))
        }
        val root = toStringMap(parsed)
            ?: throw BackupDecodeException(BackupError(BackupErrorCode.INVALID_JSON, "백업 안의 내용 형식이 잘못됐어요."))
        val fileVersion = when (val v = root["schemaVersion"]) {
            is Long -> v
            is Int -> v.toLong()
            else -> null
        } ?: throw BackupDecodeException(BackupError(BackupErrorCode.INVALID_SCHEMA_VERSION, "백업 항목에 스키마 버전이 없어요."))
        if (fileVersion > SCHEMA_VERSION) {
            throw BackupDecodeException(
                BackupError(BackupErrorCode.UNSUPPORTED_SCHEMA_VERSION, "더 새 버전 앱에서 만든 백업이에요.")
            )
        }
        if (fileVersion.toInt() != schemaVersion) {
            throw BackupDecodeException(
                BackupError(BackupErrorCode.INVALID_SCHEMA_VERSION, "백업 항목의 스키마 버전이 서로 달라요.")
            )
        }
        if (root["store"] != expectedStore) {
            throw BackupDecodeException(BackupError(BackupErrorCode.INVALID_CONTENT, "백업 항목의 종류가 맞지 않아요."))
        }
        return root
    }

    private fun toStringMap(raw: Any?): Map<String, Any?>? {
        val map = raw as? Map<*, *> ?: return null
        val out = LinkedHashMap<String, Any?>(map.size)
        for ((k, v) in map) {
            val key = k as? String ?: return null
            out[key] = v
        }
        return out
    }

    private fun invalidManifest(message: String): BackupError =
        BackupError(BackupErrorCode.INVALID_MANIFEST, message)

    private data class ManifestFile(val name: String, val bytes: Long, val sha256: String)

    /** ZIP 끝의 EOCD 레코드(서명 `PK\u0005\u0006`)가 있는지 마지막 65557바이트에서 찾는다. */
    private fun hasEndOfCentralDirectory(bytes: ByteArray): Boolean {
        val minStart = maxOf(0, bytes.size - 22 - 65535)
        for (i in bytes.size - 22 downTo minStart) {
            if (bytes[i] == 'P'.code.toByte() && bytes[i + 1] == 'K'.code.toByte() &&
                bytes[i + 2] == 5.toByte() && bytes[i + 3] == 6.toByte()
            ) return true
        }
        return false
    }

    private fun readLimited(input: InputStream, limit: Int): ByteArray? {
        if (limit < 0) return null
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > limit) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    internal fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
