package com.kkabi.comicviewer.core.backup

import java.net.URI
import java.util.Locale

/**
 * 백업 JSON 4묶음의 읽기·쓰기와 허용 목록·검증·병합 규칙.
 *
 * 여기 있는 규칙이 P0-1의 보안 경계다. 허용 목록에 없는 키는 **내보내기에서 빠지고**,
 * 복원 파일에 들어 있어도 **무시하고 경고만** 남긴다(비밀값이 몰래 저장소로 들어오지 않게).
 */
internal class BackupDecodeException(val error: BackupError) : Exception(error.message)

internal fun invalidContent(message: String, detail: String? = null): Nothing =
    throw BackupDecodeException(BackupError(BackupErrorCode.INVALID_CONTENT, message, detail))

internal object BackupLimits {
    const val MAX_ITEMS_PER_LIST = 5000
    const val MAX_URL_LENGTH = 4096
    const val MAX_TITLE_LENGTH = 1024
}

// ---------------------------------------------------------------- 즐겨찾기 · 보관함

internal object FavoritesCodec {

    const val STORE = "favorites"

    // ---- 라이브 저장소(관대: 깨진 값은 건너뜀) ----

    fun parseFavoritesLive(raw: String?): List<FavoriteEntry> =
        parseArrayLive(raw) { obj -> favoriteFromMap(obj) }

    fun parseLibraryLive(raw: String?): List<LibraryEntry> =
        parseArrayLive(raw) { obj -> libraryFromMap(obj) }

    private fun <T : Any> parseArrayLive(raw: String?, item: (Map<*, *>) -> T?): List<T> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = runCatching { BackupJson.parse(raw) }.getOrNull() as? List<*> ?: return emptyList()
        val out = ArrayList<T>()
        for (entry in parsed) {
            val obj = entry as? Map<*, *> ?: continue
            val value = runCatching { item(obj) }.getOrNull() ?: continue
            out.add(value)
            if (out.size >= BackupLimits.MAX_ITEMS_PER_LIST) break
        }
        return out
    }

    private fun favoriteFromMap(obj: Map<*, *>): FavoriteEntry? {
        val url = (obj["url"] as? String)?.trim().orEmpty()
        if (url.isEmpty()) return null
        val title = (obj["title"] as? String).orEmpty().trim().ifBlank { url }
        val addedAt = (obj["addedAt"] as? Number)?.toLong() ?: 0L
        return FavoriteEntry(url.take(BackupLimits.MAX_URL_LENGTH), title.take(BackupLimits.MAX_TITLE_LENGTH), addedAt.coerceAtLeast(0L))
    }

    private fun libraryFromMap(obj: Map<*, *>): LibraryEntry? {
        val url = (obj["url"] as? String)?.trim().orEmpty()
        if (url.isEmpty()) return null
        val title = (obj["title"] as? String).orEmpty().trim().ifBlank { url }
        val addedAt = (obj["addedAt"] as? Number)?.toLong() ?: 0L
        val lastReadAt = (obj["lastReadAt"] as? Number)?.toLong() ?: 0L
        val finished = obj["finished"] as? Boolean ?: false
        return LibraryEntry(
            url = url.take(BackupLimits.MAX_URL_LENGTH),
            title = title.take(BackupLimits.MAX_TITLE_LENGTH),
            addedAt = addedAt.coerceAtLeast(0L),
            lastReadAt = lastReadAt.coerceAtLeast(0L),
            finished = finished
        )
    }

    // ---- JSON 문자열 ----

    fun encodeFavoritesJson(list: List<FavoriteEntry>): String = BackupJson.stringify(list.map { favoriteToMap(it) })

    fun encodeLibraryJson(list: List<LibraryEntry>): String = BackupJson.stringify(list.map { libraryToMap(it) })

    private fun favoriteToMap(item: FavoriteEntry): Map<String, Any?> = linkedMapOf(
        "url" to item.url,
        "title" to item.title,
        "addedAt" to item.addedAt
    )

    private fun libraryToMap(item: LibraryEntry): Map<String, Any?> = linkedMapOf(
        "url" to item.url,
        "title" to item.title,
        "addedAt" to item.addedAt,
        "lastReadAt" to item.lastReadAt,
        "finished" to item.finished
    )

    // ---- 백업 문서(엄격) ----

    fun encodeDocument(section: FavoritesSection, schemaVersion: Int): ByteArray {
        val root = linkedMapOf(
            "schemaVersion" to schemaVersion,
            "store" to STORE,
            "favorites" to section.favorites.map { favoriteToMap(it) },
            "library" to section.library.map { libraryToMap(it) }
        )
        return BackupJson.stringify(root).toByteArray(Charsets.UTF_8)
    }

    fun decodeDocument(root: Map<String, Any?>, schemaVersion: Int): FavoritesSection {
        val favorites = decodeList(root["favorites"], "즐겨찾기") { favoriteFromBackup(it) }
        val library = decodeList(root["library"], "보관함") { libraryFromBackup(it) }
        return FavoritesSection(favorites, library)
    }

    private fun <T> decodeList(raw: Any?, label: String, item: (Map<*, *>) -> T): List<T> {
        val array = raw as? List<*> ?: invalidContent("백업의 $label 목록이 배열이 아니에요.")
        if (array.size > BackupLimits.MAX_ITEMS_PER_LIST) {
            throw BackupDecodeException(BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업의 $label 항목이 너무 많아요."))
        }
        val out = ArrayList<T>(array.size)
        for (entry in array) {
            val obj = entry as? Map<*, *> ?: invalidContent("백업의 $label 항목이 객체가 아니에요.")
            out.add(item(obj))
        }
        return out
    }

    private fun favoriteFromBackup(obj: Map<*, *>): FavoriteEntry {
        val url = requireUrl(obj["url"], "즐겨찾기")
        val title = requireTitle(obj["title"], url)
        val addedAt = optLong(obj["addedAt"], "즐겨찾기") ?: 0L
        if (addedAt < 0) invalidContent("즐겨찾기 시각이 음수예요.")
        return FavoriteEntry(url, title, addedAt)
    }

    private fun libraryFromBackup(obj: Map<*, *>): LibraryEntry {
        val url = requireUrl(obj["url"], "보관함")
        val title = requireTitle(obj["title"], url)
        val addedAt = optLong(obj["addedAt"], "보관함") ?: 0L
        val lastReadAt = optLong(obj["lastReadAt"], "보관함") ?: 0L
        if (addedAt < 0 || lastReadAt < 0) invalidContent("보관함 시각이 음수예요.")
        val finishedRaw = obj["finished"]
        val finished = when (finishedRaw) {
            null -> false
            is Boolean -> finishedRaw
            else -> invalidContent("보관함 완독 값이 참/거짓이 아니에요.")
        }
        return LibraryEntry(url, title, addedAt, lastReadAt, finished)
    }
}

private fun requireUrl(raw: Any?, label: String): String {
    val url = (raw as? String)?.trim().orEmpty()
    if (url.isEmpty()) invalidContent("백업의 $label 항목에 주소가 없어요.")
    if (url.length > BackupLimits.MAX_URL_LENGTH) invalidContent("백업의 $label 주소가 너무 길어요.")
    return url
}

private fun requireTitle(raw: Any?, url: String): String {
    if (raw != null && raw !is String) invalidContent("백업의 제목이 문자열이 아니에요.")
    val title = (raw as? String).orEmpty().trim().ifBlank { url }
    if (title.length > BackupLimits.MAX_TITLE_LENGTH) invalidContent("백업의 제목이 너무 길어요.")
    return title
}

private fun optLong(raw: Any?, label: String): Long? {
    if (raw == null) return null
    return when (raw) {
        is Long -> raw
        is Int -> raw.toLong()
        else -> invalidContent("백업의 $label 숫자 값이 정수가 아니에요.")
    }
}

private fun requireInt(raw: Any?, label: String): Int {
    val value = when (raw) {
        is Long -> raw
        is Int -> raw.toLong()
        else -> invalidContent("백업의 $label 값이 정수가 아니에요.")
    }
    if (value < 0 || value > Int.MAX_VALUE) invalidContent("백업의 $label 값이 범위를 벗어났어요.")
    return value.toInt()
}

// ---------------------------------------------------------------- 이어보기 위치 · 최근 기록

internal object PositionsCodec {

    const val STORE = "reader_positions"
    const val KEY_PREFIX = "pos_"
    private val KEY_REGEX = Regex("^pos_[0-9a-f]{1,64}$")

    // ---- 라이브 저장소 ----

    fun formatPositionValue(entry: PositionEntry): String = "${entry.index}|${entry.total}|${entry.updatedAt}"

    fun parsePositionValue(key: String, raw: String): PositionEntry? {
        if (!isPositionKey(key)) return null
        val parts = raw.split("|")
        if (parts.size < 3) return null
        val index = parts[0].toIntOrNull() ?: return null
        val total = parts[1].toIntOrNull() ?: 0
        val updatedAt = parts[2].toLongOrNull() ?: 0L
        return PositionEntry(
            key = key,
            index = index.coerceAtLeast(0),
            total = total.coerceAtLeast(0),
            updatedAt = updatedAt.coerceAtLeast(0L)
        )
    }

    fun isPositionKey(key: String): Boolean = KEY_REGEX.matches(key)

    fun parseRecentLive(raw: String?): List<RecentEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        val parsed = runCatching { BackupJson.parse(raw) }.getOrNull() as? List<*> ?: return emptyList()
        val out = ArrayList<RecentEntry>()
        for (entry in parsed) {
            val obj = entry as? Map<*, *> ?: continue
            val url = (obj["url"] as? String)?.trim().orEmpty()
            if (url.isEmpty()) continue
            out.add(
                RecentEntry(
                    url = url.take(BackupLimits.MAX_URL_LENGTH),
                    title = (obj["title"] as? String).orEmpty().trim().ifBlank { url }.take(BackupLimits.MAX_TITLE_LENGTH),
                    index = ((obj["index"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
                    total = ((obj["total"] as? Number)?.toInt() ?: 0).coerceAtLeast(0),
                    updatedAt = ((obj["updatedAt"] as? Number)?.toLong() ?: 0L).coerceAtLeast(0L)
                )
            )
            if (out.size >= BackupLimits.MAX_ITEMS_PER_LIST) break
        }
        return out
    }

    fun encodeRecentJson(list: List<RecentEntry>): String = BackupJson.stringify(list.map { recentToMap(it) })

    // ---- 백업 문서 ----

    fun encodeDocument(section: PositionsSection, schemaVersion: Int): ByteArray {
        val root = linkedMapOf(
            "schemaVersion" to schemaVersion,
            "store" to STORE,
            "positions" to section.positions.sortedBy { it.key }.map { positionToMap(it) },
            "recent" to section.recent.map { recentToMap(it) }
        )
        return BackupJson.stringify(root).toByteArray(Charsets.UTF_8)
    }

    fun decodeDocument(
        root: Map<String, Any?>,
        schemaVersion: Int,
        warnings: MutableList<String>
    ): PositionsSection {
        val positionsRaw = root["positions"] as? List<*>
            ?: invalidContent("백업의 이어보기 위치 목록이 배열이 아니에요.")
        if (positionsRaw.size > BackupLimits.MAX_ITEMS_PER_LIST) {
            throw BackupDecodeException(BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업의 이어보기 위치가 너무 많아요."))
        }
        val positions = LinkedHashMap<String, PositionEntry>()
        var skippedKeys = 0
        for (entry in positionsRaw) {
            val obj = entry as? Map<*, *> ?: invalidContent("백업의 이어보기 위치 항목이 객체가 아니에요.")
            val key = obj["key"] as? String ?: ""
            if (!isPositionKey(key)) {
                // 허용 목록 밖의 키(이름이 다른 값)는 조용히 버린다.
                skippedKeys++
                continue
            }
            if (positions.containsKey(key)) invalidContent("백업에 같은 이어보기 위치 키가 두 번 있어요.")
            val index = requireInt(obj["index"], "이어보기 위치")
            val total = requireInt(obj["total"], "이어보기 전체 장수")
            val updatedAt = optLong(obj["updatedAt"], "이어보기 시각") ?: 0L
            if (updatedAt < 0) invalidContent("이어보기 시각이 음수예요.")
            positions[key] = PositionEntry(key, index, total, updatedAt)
        }
        if (skippedKeys > 0) {
            warnings.add("이어보기 위치 목록에서 허용되지 않는 항목 ${skippedKeys}개를 건너뛰었어요.")
        }

        val recentRaw = root["recent"] as? List<*> ?: invalidContent("백업의 최근 기록 목록이 배열이 아니에요.")
        if (recentRaw.size > BackupLimits.MAX_ITEMS_PER_LIST) {
            throw BackupDecodeException(BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업의 최근 기록이 너무 많아요."))
        }
        val recent = ArrayList<RecentEntry>(recentRaw.size)
        for (entry in recentRaw) {
            val obj = entry as? Map<*, *> ?: invalidContent("백업의 최근 기록 항목이 객체가 아니에요.")
            val url = requireUrl(obj["url"], "최근 기록")
            val title = requireTitle(obj["title"], url)
            val index = requireInt(obj["index"], "최근 기록")
            val total = requireInt(obj["total"], "최근 기록")
            val updatedAt = optLong(obj["updatedAt"], "최근 기록 시각") ?: 0L
            if (updatedAt < 0) invalidContent("최근 기록 시각이 음수예요.")
            recent.add(RecentEntry(url, title, index, total, updatedAt))
        }
        return PositionsSection(positions.values.sortedBy { it.key }, recent)
    }

    private fun positionToMap(entry: PositionEntry): Map<String, Any?> = linkedMapOf(
        "key" to entry.key,
        "index" to entry.index,
        "total" to entry.total,
        "updatedAt" to entry.updatedAt
    )

    private fun recentToMap(entry: RecentEntry): Map<String, Any?> = linkedMapOf(
        "url" to entry.url,
        "title" to entry.title,
        "index" to entry.index,
        "total" to entry.total,
        "updatedAt" to entry.updatedAt
    )
}

// ---------------------------------------------------------------- 뷰어 · 화면 설정 (ui_settings)

internal sealed interface SettingRule {
    data class OneOf(val values: Set<String>) : SettingRule
    data class IntIn(val values: Set<Int>) : SettingRule
    data object BooleanRule : SettingRule
}

internal object UiSettingsSchema {

    const val STORE = "ui_settings"

    /**
     * `ui_settings` DataStore에서 백업하는 9개 키와 기대 타입.
     * 여기 없는 키는 절대 내보내지 않는다.
     */
    val RULES: Map<String, SettingRule> = linkedMapOf(
        "theme_mode" to SettingRule.OneOf(setOf("SYSTEM", "LIGHT", "DARK")),
        "language" to SettingRule.OneOf(setOf("KO", "EN", "ZH")),
        "default_mode" to SettingRule.OneOf(setOf("WEBTOON", "SINGLE", "DOUBLE", "SPLIT")),
        "last_reader_mode" to SettingRule.OneOf(setOf("WEBTOON", "SINGLE", "DOUBLE", "SPLIT")),
        "split_order" to SettingRule.OneOf(setOf("LR", "RL")),
        "rotation_degrees" to SettingRule.IntIn(setOf(0, 90, 180, 270)),
        "hide_small_images" to SettingRule.BooleanRule,
        "keep_screen_on" to SettingRule.BooleanRule,
        "tap_zone_guide" to SettingRule.BooleanRule
    )

    fun isValid(key: String, value: StoredValue): Boolean = when (val rule = RULES[key]) {
        null -> false
        is SettingRule.OneOf -> value is StoredValue.Str && value.value in rule.values
        is SettingRule.IntIn -> value is StoredValue.IntVal && value.value in rule.values
        SettingRule.BooleanRule -> value is StoredValue.BoolVal
    }

    fun encodeDocument(entries: Map<String, StoredValue>, schemaVersion: Int): ByteArray {
        val encoded = LinkedHashMap<String, Any?>()
        for (key in RULES.keys) {
            val value = entries[key] ?: continue
            if (!isValid(key, value)) continue
            encoded[key] = storedValueToJson(value)
        }
        val root = linkedMapOf(
            "schemaVersion" to schemaVersion,
            "store" to STORE,
            "entries" to encoded
        )
        return BackupJson.stringify(root).toByteArray(Charsets.UTF_8)
    }

    fun decodeDocument(
        root: Map<String, Any?>,
        schemaVersion: Int,
        warnings: MutableList<String>
    ): Map<String, StoredValue> {
        val rawEntries = root["entries"] as? Map<*, *> ?: invalidContent("백업의 설정 항목이 객체가 아니에요.")
        val parsed = LinkedHashMap<String, StoredValue>()
        var skipped = 0
        for ((rawKey, rawValue) in rawEntries) {
            val key = rawKey as? String ?: continue
            if (key !in RULES) {
                // 허용 목록 밖(예: 비밀값으로 쓰일 수 있는 키)은 버린다.
                skipped++
                continue
            }
            val value = storedValueFromJson(rawValue)
                ?: invalidContent("백업의 설정 항목 형식이 잘못됐어요.")
            if (!isValid(key, value)) invalidContent("백업의 설정 항목 값이 올바르지 않아요.")
            parsed[key] = value
        }
        if (skipped > 0) {
            warnings.add("설정에서 허용되지 않는 항목 ${skipped}개를 건너뛰었어요.")
        }
        val ordered = LinkedHashMap<String, StoredValue>()
        for (key in RULES.keys) parsed[key]?.let { ordered[key] = it }
        return ordered
    }
}

internal fun storedValueToJson(value: StoredValue): Map<String, Any?> = when (value) {
    is StoredValue.Str -> linkedMapOf("type" to "string", "value" to value.value)
    is StoredValue.IntVal -> linkedMapOf("type" to "int", "value" to value.value)
    is StoredValue.LongVal -> linkedMapOf("type" to "long", "value" to value.value)
    is StoredValue.FloatVal -> linkedMapOf("type" to "float", "value" to value.value)
    is StoredValue.DoubleVal -> linkedMapOf("type" to "double", "value" to value.value)
    is StoredValue.BoolVal -> linkedMapOf("type" to "bool", "value" to value.value)
    is StoredValue.StringSetVal -> linkedMapOf("type" to "string_set", "value" to value.value.sorted())
}

internal fun storedValueFromJson(raw: Any?): StoredValue? {
    val map = raw as? Map<*, *> ?: return null
    val value = map["value"]
    return when (map["type"] as? String) {
        "string" -> (value as? String)?.let { StoredValue.Str(it) }
        "int" -> {
            val n = (value as? Number)?.toLong() ?: return null
            if (n < Int.MIN_VALUE || n > Int.MAX_VALUE) null else StoredValue.IntVal(n.toInt())
        }
        "long" -> (value as? Number)?.toLong()?.let { StoredValue.LongVal(it) }
        "float" -> (value as? Number)?.toFloat()?.takeIf { it.isFinite() }?.let { StoredValue.FloatVal(it) }
        "double" -> (value as? Number)?.toDouble()?.takeIf { it.isFinite() }?.let { StoredValue.DoubleVal(it) }
        "bool" -> (value as? Boolean)?.let { StoredValue.BoolVal(it) }
        "string_set" -> {
            val list = value as? List<*> ?: return null
            if (list.any { it !is String }) return null
            StoredValue.StringSetVal(LinkedHashSet(list.map { it as String }))
        }
        else -> null
    }
}

// ---------------------------------------------------------------- 사이트 · API 주소 4개

internal object ApiUrlSchema {

    /** `ApiSettings`가 쓰는 SharedPreferences 파일 이름. 주소 4개 키만 다룬다. */
    const val PREFS_NAME = "kkabi_api_settings_v1"

    const val KEY_SITE = "novel_site_origin"
    const val KEY_NOVEL = "episode_api_origin"
    const val KEY_COOK = "comic_cook_page_origin"
    const val KEY_K = "comic_k_page_origin"

    val KEYS: List<String> = listOf(KEY_SITE, KEY_NOVEL, KEY_COOK, KEY_K)

    /** 1.0.82 `ApiSettings.Target`의 기본값과 같다. */
    val DEFAULTS: Map<String, String> = linkedMapOf(
        KEY_SITE to "https://marumaru118.com",
        KEY_NOVEL to "https://api.storagewebtoon.store",
        KEY_COOK to "https://cookmana.com",
        KEY_K to "https://kmana10.net"
    )

    private const val COOK_DEFAULT = "https://cookmana.com"
    private const val K_DEFAULT = "https://kmana10.net"

    private val HOST_REGEX = Regex("^[a-z0-9-]+(?:\\.[a-z0-9-]+)+$")
    private val TLD_REGEX = Regex("^[a-z][a-z0-9-]+$")
    private val BLOCKED_SUFFIX_REGEX = Regex(".*\\.(local|localhost|internal|lan|home|onion)$")

    /**
     * `localapi.Origin.normalize`와 같은 규칙의 HTTPS 도메인 정규화.
     * 올바르지 않으면 null. (스킴·호스트만 남기고 소문자로; 경로·포트·쿼리·사용자정보 금지)
     */
    fun normalizeOrigin(raw: String?): String? {
        if (raw == null) return null
        var s = raw.trim()
        if (s.isEmpty() || s.length > 300) return null
        if (!s.contains("://")) s = "https://$s"
        val uri = try {
            URI(s)
        } catch (_: Exception) {
            return null
        }
        val host = uri.host ?: return null
        if (!"https".equals(uri.scheme, ignoreCase = true)) return null
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null || uri.port != -1) return null
        val path = uri.rawPath
        if (!path.isNullOrEmpty() && path != "/") return null
        val lower = host.lowercase(Locale.ROOT)
        if (!lower.equals(uri.rawAuthority, ignoreCase = true)) return null
        if (lower.length > 253) return null
        if (!HOST_REGEX.matches(lower)) return null
        if (!TLD_REGEX.matches(lower.substring(lower.lastIndexOf('.') + 1))) return null
        if (BLOCKED_SUFFIX_REGEX.matches(lower)) return null
        for (label in lower.split(".")) {
            if (label.length > 63 || label.startsWith("-") || label.endsWith("-")) return null
        }
        return "https://$lower"
    }

    /** 두 만화 사이트 주소는 서로 다르고, 서로의 기본 주소가 아니어야 한다(`ApiSettings` 규칙). */
    fun validateEffective(entries: Map<String, String>): Boolean {
        val cook = entries[KEY_COOK] ?: DEFAULTS.getValue(KEY_COOK)
        val k = entries[KEY_K] ?: DEFAULTS.getValue(KEY_K)
        return cook != k && cook != K_DEFAULT && k != COOK_DEFAULT
    }

    fun encodeDocument(entries: Map<String, String>, schemaVersion: Int): ByteArray {
        val encoded = LinkedHashMap<String, Any?>()
        for (key in KEYS) entries[key]?.let { encoded[key] = it }
        val root = linkedMapOf(
            "schemaVersion" to schemaVersion,
            "store" to "api_urls",
            "entries" to encoded
        )
        return BackupJson.stringify(root).toByteArray(Charsets.UTF_8)
    }

    fun decodeDocument(
        root: Map<String, Any?>,
        schemaVersion: Int,
        warnings: MutableList<String>
    ): Map<String, String> {
        val rawEntries = root["entries"] as? Map<*, *> ?: invalidContent("백업의 주소 설정이 객체가 아니에요.")
        val parsed = LinkedHashMap<String, String>()
        var skipped = 0
        for ((rawKey, rawValue) in rawEntries) {
            val key = rawKey as? String ?: continue
            if (key !in KEYS) {
                // previous_* 같은 내부 키·남의 키는 절대 가져오지 않는다.
                skipped++
                continue
            }
            val raw = rawValue as? String
            val normalized = normalizeOrigin(raw)
                ?: throw BackupDecodeException(
                    BackupError(BackupErrorCode.INVALID_URL, "백업의 주소 설정이 올바른 HTTPS 주소가 아니에요.")
                )
            parsed[key] = normalized
        }
        if (skipped > 0) {
            warnings.add("주소 설정에서 허용되지 않는 항목 ${skipped}개를 건너뛰었어요.")
        }
        if (!validateEffective(parsed)) {
            throw BackupDecodeException(
                BackupError(BackupErrorCode.INVALID_URL, "백업의 두 만화 사이트 주소가 서로 충돌해요.")
            )
        }
        val ordered = LinkedHashMap<String, String>()
        for (key in KEYS) parsed[key]?.let { ordered[key] = it }
        return ordered
    }
}

// ---------------------------------------------------------------- 병합

internal object BackupMerge {

    /** 기존 데이터를 남기고 백업 항목을 더하거나 같은 항목(주소/키)을 백업 값으로 갱신한다. */
    fun merge(current: BackupSnapshot, incoming: BackupSnapshot): BackupSnapshot = BackupSnapshot(
        favorites = FavoritesSection(
            favorites = mergeKeyed(current.favorites.favorites, incoming.favorites.favorites, { it.url }),
            library = mergeKeyed(current.favorites.library, incoming.favorites.library, { it.url })
        ),
        positions = PositionsSection(
            positions = mergeKeyed(
                current.positions.positions,
                incoming.positions.positions,
                { it.key }
            ).sortedBy { it.key },
            recent = mergeKeyed(current.positions.recent, incoming.positions.recent, { it.url })
        ),
        uiSettings = mergeSettings(current.uiSettings, incoming.uiSettings),
        apiUrls = mergeApiUrls(current.apiUrls, incoming.apiUrls)
    )

    internal fun <T> mergeKeyed(current: List<T>, incoming: List<T>, key: (T) -> String): List<T> {
        val map = LinkedHashMap<String, T>()
        for (item in current) map[key(item)] = item
        for (item in incoming) map[key(item)] = item // 같은 키는 자리를 지키며 백업 값으로 바뀐다
        return map.values.toList()
    }

    private fun mergeSettings(
        current: Map<String, StoredValue>,
        incoming: Map<String, StoredValue>
    ): Map<String, StoredValue> {
        val merged = LinkedHashMap(current)
        merged.putAll(incoming)
        val ordered = LinkedHashMap<String, StoredValue>()
        for (key in UiSettingsSchema.RULES.keys) merged[key]?.let { ordered[key] = it }
        return ordered
    }

    private fun mergeApiUrls(current: Map<String, String>, incoming: Map<String, String>): Map<String, String> {
        val merged = LinkedHashMap(current)
        merged.putAll(incoming)
        val ordered = LinkedHashMap<String, String>()
        for (key in ApiUrlSchema.KEYS) merged[key]?.let { ordered[key] = it }
        return ordered
    }
}

// ---------------------------------------------------------------- 경고

internal object BackupWarnings {

    private val TOKEN_QUERY_REGEX = Regex(
        "(?i)(?:^|[?&])(?:token|access_token|key|api_key|apikey|auth|session|sessionid|sig|signature|password|passwd|secret|code)="
    )

    /** 백업 파일을 공유하기 전에 확인할 만한 경고. 실제 주소·비밀값은 문구에 넣지 않는다. */
    fun forSnapshot(snapshot: BackupSnapshot): List<String> {
        val urls = sequence {
            snapshot.favorites.favorites.forEach { yield(it.url) }
            snapshot.favorites.library.forEach { yield(it.url) }
            snapshot.positions.recent.forEach { yield(it.url) }
        }
        val suspicious = urls.count { TOKEN_QUERY_REGEX.containsMatchIn(it) }
        val out = ArrayList<String>()
        if (suspicious > 0) {
            out.add("링크 ${suspicious}개에 토큰처럼 보이는 쿼리 값이 들어 있어요. 백업 파일을 공유하기 전에 주소를 확인하세요.")
        }
        return out
    }
}
