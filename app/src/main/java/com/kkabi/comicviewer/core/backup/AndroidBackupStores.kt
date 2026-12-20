package com.kkabi.comicviewer.core.backup

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.core.ReaderPositionStore
import com.kkabi.comicviewer.core.favoritePreferences
import com.kkabi.comicviewer.core.readerPositions
import com.kkabi.comicviewer.localapi.ApiSettings
import com.kkabi.comicviewer.ui.data.SettingsStore
import com.kkabi.comicviewer.ui.i18n.AppLanguage
import com.kkabi.comicviewer.ui.theme.ThemeMode
import com.kkabi.comicviewer.ui.viewer.ReaderMode
import kotlinx.coroutines.flow.first
import java.io.IOException

/**
 * P0-1 백업 엔진의 Android 연결.
 *
 * ui(까바)는 [AndroidBackup.engine]만 부르면 된다. 이 파일은 **허용된 저장소 4곳만** 연다.
 *
 * - `comic_favorites` DataStore → `favorites_json` · `library_json`
 * - `reader_positions` DataStore → `pos_*` · `recent_json`
 * - `ui_settings` DataStore → 공개 [SettingsStore] API로 뷰어·화면 설정 9키
 * - `kkabi_api_settings_v1` SharedPreferences → 주소 4키(`previous_*` 등 다른 키는 건드리지 않음)
 *
 * Firecrawl(`firecrawl_options`·`firecrawl.bin`·KeyStore)·쿠키·토큰 저장소는 이 패키지 어디에서도
 * 열지 않는다. Context는 생성할 때만 쓰고 보관하지 않는다(Activity 참조 없음).
 */
object AndroidBackup {

    /** 앱 Context로 P0-1 백업 엔진을 만든다. Activity가 아니라 applicationContext를 쓴다. */
    @JvmStatic
    fun engine(context: Context): BackupEngine = engine(context) { System.currentTimeMillis() }

    /** 시계를 바꿔 끼울 수 있는 생성(테스트·재현용). */
    @JvmStatic
    fun engine(context: Context, clock: () -> Long): BackupEngine {
        val app = context.applicationContext ?: context
        val live = BackupLiveStores(
            favorites = DataStoreFavoritesSection(app.favoritePreferences),
            positions = DataStorePositionsSection(app.readerPositions),
            uiSettings = SettingsStoreSection(SettingsStore(app)),
            apiUrls = ApiUrlPreferencesSection(
                prefs = app.getSharedPreferences(ApiUrlSchema.PREFS_NAME, Context.MODE_PRIVATE),
                onApplied = { ApiSettings.init(app) }
            )
        )
        return BackupEngine(live = live, clock = clock, appVersion = null)
    }
}

// ---------------------------------------------------------------- 즐겨찾기 · 보관함

internal class DataStoreFavoritesSection(
    private val dataStore: DataStore<Preferences>
) : BackupSectionStore<FavoritesSection> {

    constructor(context: Context) : this(context.favoritePreferences)

    override suspend fun read(): FavoritesSection {
        val prefs = dataStore.data.first()
        return FavoritesSection(
            favorites = FavoritesCodec.parseFavoritesLive(prefs[FavoritesStore.FAVORITES_KEY]),
            library = FavoritesCodec.parseLibraryLive(prefs[FavoritesStore.LIBRARY_KEY])
        )
    }

    override suspend fun write(value: FavoritesSection) {
        dataStore.edit { prefs ->
            if (value.favorites.isEmpty()) {
                prefs.remove(FavoritesStore.FAVORITES_KEY)
            } else {
                prefs[FavoritesStore.FAVORITES_KEY] = FavoritesCodec.encodeFavoritesJson(value.favorites)
            }
            if (value.library.isEmpty()) {
                prefs.remove(FavoritesStore.LIBRARY_KEY)
            } else {
                prefs[FavoritesStore.LIBRARY_KEY] = FavoritesCodec.encodeLibraryJson(value.library)
            }
        }
    }
}

// ---------------------------------------------------------------- 이어보기 위치 · 최근 기록

internal class DataStorePositionsSection(
    private val dataStore: DataStore<Preferences>
) : BackupSectionStore<PositionsSection> {

    constructor(context: Context) : this(context.readerPositions)

    override suspend fun read(): PositionsSection {
        val prefs = dataStore.data.first()
        val positions = ArrayList<PositionEntry>()
        for ((key, value) in prefs.asMap()) {
            if (!key.name.startsWith(PositionsCodec.KEY_PREFIX) || value !is String) continue
            PositionsCodec.parsePositionValue(key.name, value)?.let { positions.add(it) }
        }
        return PositionsSection(
            positions = positions.sortedBy { it.key },
            recent = PositionsCodec.parseRecentLive(prefs[ReaderPositionStore.RECENT_KEY])
        )
    }

    override suspend fun write(value: PositionsSection) {
        dataStore.edit { prefs ->
            // 이어보기 위치 키(pos_*)만 모두 지우고 백업 값으로 다시 채운다. 다른 키는 건드리지 않는다.
            val stale = prefs.asMap().keys.filter { it.name.startsWith(PositionsCodec.KEY_PREFIX) }.toList()
            for (key in stale) removePreference(prefs, key)
            for (entry in value.positions) {
                prefs[stringPreferencesKey(entry.key)] = PositionsCodec.formatPositionValue(entry)
            }
            if (value.recent.isEmpty()) {
                prefs.remove(ReaderPositionStore.RECENT_KEY)
            } else {
                prefs[ReaderPositionStore.RECENT_KEY] = PositionsCodec.encodeRecentJson(value.recent)
            }
        }
    }
}

@Suppress("UNCHECKED_CAST")
private fun removePreference(prefs: MutablePreferences, key: Preferences.Key<*>) {
    prefs.remove(key as Preferences.Key<Any>)
}

// ---------------------------------------------------------------- 뷰어 · 화면 설정

/**
 * `ui_settings` DataStore를 **공개 [SettingsStore] API**로 읽고 쓴다.
 *
 * DataStore 인스턴스는 `SettingsStore(application)`가 기존에 쓰는 바로 그 싱글턴이다
 * (같은 파일에 두 번째 DataStore를 만들면 DataStore가 중복 활성으로 거부하기 때문).
 * 설정 값은 모두 타입이 있는 9개 항목이라 공개 setter로 충분하다.
 */
internal class SettingsStoreSection(
    private val store: SettingsStore
) : BackupSectionStore<Map<String, StoredValue>> {

    constructor(context: Context) : this(SettingsStore(context))

    override suspend fun read(): Map<String, StoredValue> {
        val settings = store.settingsFlow.first()
        val out = LinkedHashMap<String, StoredValue>()
        out["theme_mode"] = StoredValue.Str(settings.themeMode.name)
        out["language"] = StoredValue.Str(settings.language.name)
        out["default_mode"] = StoredValue.Str(settings.defaultMode.name)
        settings.lastMode?.let { out["last_reader_mode"] = StoredValue.Str(it.name) }
        out["split_order"] = StoredValue.Str(settings.splitOrder.name)
        out["rotation_degrees"] = StoredValue.IntVal(settings.rotation)
        out["hide_small_images"] = StoredValue.BoolVal(settings.hideSmallImages)
        out["keep_screen_on"] = StoredValue.BoolVal(settings.keepScreenOn)
        out["tap_zone_guide"] = StoredValue.BoolVal(settings.tapZoneGuide)
        return out
    }

    override suspend fun write(value: Map<String, StoredValue>) {
        value["theme_mode"]?.let { store.setThemeMode(ThemeMode.valueOf(text(it, "theme_mode"))) }
        value["language"]?.let { store.setLanguage(AppLanguage.valueOf(text(it, "language"))) }
        value["default_mode"]?.let { store.setDefaultMode(ReaderMode.valueOf(text(it, "default_mode"))) }
        // 공개 API에는 last_reader_mode를 지우는 메서드가 없어, 백업에 없으면 지금 값을 둔다(실패 아님).
        value["last_reader_mode"]?.let { store.setLastReaderMode(ReaderMode.valueOf(text(it, "last_reader_mode"))) }
        value["split_order"]?.let { store.setSplitOrder(HalfOrder.valueOf(text(it, "split_order"))) }
        value["rotation_degrees"]?.let { store.setRotation(int(it, "rotation_degrees")) }
        value["hide_small_images"]?.let { store.setHideSmallImages(bool(it, "hide_small_images")) }
        value["keep_screen_on"]?.let { store.setKeepScreenOn(bool(it, "keep_screen_on")) }
        value["tap_zone_guide"]?.let { store.setTapZoneGuide(bool(it, "tap_zone_guide")) }
    }

    private fun text(value: StoredValue, key: String): String =
        (value as? StoredValue.Str)?.value ?: throw IllegalArgumentException("설정 $key 형식이 잘못됐어요.")

    private fun int(value: StoredValue, key: String): Int =
        (value as? StoredValue.IntVal)?.value ?: throw IllegalArgumentException("설정 $key 형식이 잘못됐어요.")

    private fun bool(value: StoredValue, key: String): Boolean =
        (value as? StoredValue.BoolVal)?.value ?: throw IllegalArgumentException("설정 $key 형식이 잘못됐어요.")
}

// ---------------------------------------------------------------- 사이트 · API 주소 4개

/**
 * `kkabi_api_settings_v1` SharedPreferences에서 주소 4개 키만 읽고 쓴다.
 *
 * - 읽기: 저장된 키만(기본값으로 안 채움) → 백업에 사용자 지정 주소만 담긴다.
 * - 쓰기: 주소 4키를 지우고 백업에 있는 키를 다시 넣은 뒤 `commit()`으로 한 번에 반영한다.
 *   `previous_*` 등 다른 키는 그대로 둔다. 반영 뒤 [onApplied]로 `ApiSettings.init`을 다시 불러 캐시를 갱신한다.
 */
internal class ApiUrlPreferencesSection(
    private val prefs: SharedPreferences,
    private val onApplied: () -> Unit = {}
) : BackupSectionStore<Map<String, String>> {

    override suspend fun read(): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (key in ApiUrlSchema.KEYS) {
            val raw = prefs.getString(key, null) ?: continue
            val normalized = ApiUrlSchema.normalizeOrigin(raw) ?: continue
            out[key] = normalized
        }
        return out
    }

    override suspend fun write(value: Map<String, String>) {
        val normalized = LinkedHashMap<String, String>()
        for (key in ApiUrlSchema.KEYS) {
            val raw = value[key] ?: continue
            normalized[key] = ApiUrlSchema.normalizeOrigin(raw)
                ?: throw IllegalArgumentException("주소 설정 형식이 잘못됐어요.")
        }
        if (!ApiUrlSchema.validateEffective(normalized)) {
            throw IllegalArgumentException("두 만화 사이트 주소가 서로 충돌해요.")
        }
        val editor = prefs.edit()
        for (key in ApiUrlSchema.KEYS) editor.remove(key)
        for ((key, origin) in normalized) editor.putString(key, origin)
        if (!editor.commit()) throw IOException("주소 설정을 저장하지 못했어요.")
        onApplied()
    }
}
