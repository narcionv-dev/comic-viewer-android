package com.kkabi.comicviewer.core.backup

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kkabi.comicviewer.core.FakePreferencesDataStore
import com.kkabi.comicviewer.ui.data.SettingsStore
import com.kkabi.comicviewer.ui.viewer.FakeSharedPreferences
import kotlinx.coroutines.flow.first
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal const val FIXED_TIME = 1_700_000_000_000L

// ---------------------------------------------------------------- 공통 샘플 데이터

internal val SAMPLE_SNAPSHOT = BackupSnapshot(
    favorites = FavoritesSection(
        favorites = listOf(
            FavoriteEntry("https://comic.test/1", "1화", 1_000L),
            FavoriteEntry("https://comic.test/2", "2화", 2_000L)
        ),
        library = listOf(
            LibraryEntry("https://comic.test/1", "1화", 1_000L, 3_000L, finished = true),
            LibraryEntry("https://comic.test/3", "3화", 1_500L, 2_500L, finished = false)
        )
    ),
    positions = PositionsSection(
        positions = listOf(
            PositionEntry("pos_" + "a".repeat(24), 3, 20, 5_000L),
            PositionEntry("pos_" + "b".repeat(24), 0, 15, 6_000L)
        ),
        recent = listOf(
            RecentEntry("https://comic.test/1", "1화", 3, 20, 5_000L),
            RecentEntry("https://comic.test/2", "2화", 1, 15, 6_000L)
        )
    ),
    uiSettings = linkedMapOf(
        "theme_mode" to StoredValue.Str("DARK"),
        "language" to StoredValue.Str("KO"),
        "default_mode" to StoredValue.Str("SINGLE"),
        "last_reader_mode" to StoredValue.Str("SPLIT"),
        "split_order" to StoredValue.Str("RL"),
        "rotation_degrees" to StoredValue.IntVal(90),
        "hide_small_images" to StoredValue.BoolVal(false),
        "keep_screen_on" to StoredValue.BoolVal(true),
        "tap_zone_guide" to StoredValue.BoolVal(true)
    ),
    apiUrls = linkedMapOf(
        ApiUrlSchema.KEY_SITE to "https://novel.example.com",
        ApiUrlSchema.KEY_COOK to "https://cook.example.com"
    )
)

// ---------------------------------------------------------------- 테스트용 실 저장소 묶음

internal class CountingSectionStore<T>(
    private val delegate: BackupSectionStore<T>
) : BackupSectionStore<T> {
    var reads = 0
        private set
    var writes = 0
        private set

    override suspend fun read(): T {
        reads++
        return delegate.read()
    }

    override suspend fun write(value: T) {
        writes++
        delegate.write(value)
    }

    fun reset() {
        reads = 0
        writes = 0
    }
}

/** 부분 반영 뒤 한 번만 실패하는 저장소(롤백 검증용). */
internal class OneShotFailingSectionStore<T>(
    private val delegate: BackupSectionStore<T>,
    private val partialValue: T
) : BackupSectionStore<T> {
    var failOnce = true

    override suspend fun read(): T = delegate.read()

    override suspend fun write(value: T) {
        if (failOnce) {
            failOnce = false
            delegate.write(partialValue)
            throw IllegalStateException("simulated write failure")
        }
        delegate.write(value)
    }
}

/**
 * Android `Context` 없이 실제 섹션 저장소 구현을 그대로 쓰는 테스트 저장소 묶음.
 * (Fake DataStore/SharedPreferences + 공개 `SettingsStore(dataStore)` 생성자)
 */
internal class BackupTestLive(
    val favoritesData: FakePreferencesDataStore = FakePreferencesDataStore(),
    val positionsData: FakePreferencesDataStore = FakePreferencesDataStore(),
    val uiData: FakePreferencesDataStore = FakePreferencesDataStore(),
    val apiPrefs: FakeSharedPreferences = FakeSharedPreferences(),
    val clock: Long = FIXED_TIME
) {
    var apiInitCalls = 0
        private set

    val rawFavorites = DataStoreFavoritesSection(favoritesData)
    val rawPositions = DataStorePositionsSection(positionsData)
    val rawUi = SettingsStoreSection(SettingsStore(uiData))
    val rawApi = ApiUrlPreferencesSection(apiPrefs) { apiInitCalls++ }

    val favoritesStore = CountingSectionStore(rawFavorites)
    val positionsStore = CountingSectionStore(rawPositions)
    val uiStore = CountingSectionStore(rawUi)
    val apiStore = CountingSectionStore(rawApi)

    val liveStores = BackupLiveStores(favoritesStore, positionsStore, uiStore, apiStore)
    val engine = BackupEngine(liveStores, clock = { clock }, appVersion = null)

    suspend fun seed(snapshot: BackupSnapshot) {
        rawFavorites.write(snapshot.favorites)
        rawPositions.write(snapshot.positions)
        rawUi.write(snapshot.uiSettings)
        rawApi.write(snapshot.apiUrls)
        resetCounts()
    }

    suspend fun snapshot(): BackupSnapshot = liveStores.readAll()

    fun resetCounts() {
        favoritesStore.reset()
        positionsStore.reset()
        uiStore.reset()
        apiStore.reset()
    }

    val totalWrites: Int get() = favoritesStore.writes + positionsStore.writes + uiStore.writes + apiStore.writes
    val totalReads: Int get() = favoritesStore.reads + positionsStore.reads + uiStore.reads + apiStore.reads

    suspend fun putExtraFavorites(key: String, value: String) {
        favoritesData.edit { it[stringPreferencesKey(key)] = value }
    }

    suspend fun putExtraPositions(key: String, value: String) {
        positionsData.edit { it[stringPreferencesKey(key)] = value }
    }

    suspend fun putExtraUi(key: String, value: String) {
        uiData.edit { it[stringPreferencesKey(key)] = value }
    }

    suspend fun rawFavoritesKeys(): Set<String> =
        favoritesData.data.first().asMap().keys.map { it.name }.toSet()

    suspend fun rawPositionsKeys(): Set<String> =
        positionsData.data.first().asMap().keys.map { it.name }.toSet()

    suspend fun rawUiKeys(): Set<String> =
        uiData.data.first().asMap().keys.map { it.name }.toSet()
}

// ---------------------------------------------------------------- ZIP 도우미

internal fun zipEntries(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
    val out = LinkedHashMap<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            out[entry.name] = zip.readBytes()
            zip.closeEntry()
        }
    }
    return out
}

internal fun buildZip(entries: List<Pair<String, ByteArray>>): ByteArray {
    val out = ByteArrayOutputStream()
    ZipOutputStream(out).use { zip ->
        for ((name, data) in entries) {
            zip.putNextEntry(ZipEntry(name))
            zip.write(data)
            zip.closeEntry()
        }
    }
    return out.toByteArray()
}

internal fun buildManifest(
    files: Map<String, ByteArray>,
    schemaVersion: Long = BackupArchive.SCHEMA_VERSION.toLong(),
    format: String = BackupArchive.FORMAT,
    app: String = BackupArchive.APP_ID,
    createdAt: Long = FIXED_TIME,
    listedNames: List<String> = files.keys.toList()
): ByteArray {
    val fileList = listedNames.map { name ->
        val bytes = files[name] ?: ByteArray(0)
        linkedMapOf(
            "name" to name,
            "bytes" to bytes.size.toLong(),
            "sha256" to BackupArchive.sha256Hex(bytes)
        )
    }
    val manifest = linkedMapOf<String, Any?>(
        "format" to format,
        "schemaVersion" to schemaVersion,
        "app" to app,
        "createdAt" to createdAt,
        "files" to fileList
    )
    return BackupJson.stringify(manifest).toByteArray(Charsets.UTF_8)
}

internal fun archiveWith(
    files: Map<String, ByteArray>,
    manifestBytes: ByteArray = buildManifest(files)
): ByteArray {
    val entries = ArrayList<Pair<String, ByteArray>>()
    entries.add(BackupArchive.MANIFEST to manifestBytes)
    for ((name, data) in files) {
        if (name == BackupArchive.MANIFEST) continue
        entries.add(name to data)
    }
    return buildZip(entries)
}

internal fun dataFilesOf(archive: ByteArray): LinkedHashMap<String, ByteArray> {
    val all = zipEntries(archive)
    val out = LinkedHashMap<String, ByteArray>()
    for ((name, data) in all) if (name != BackupArchive.MANIFEST) out[name] = data
    return out
}
