package com.kkabi.comicviewer.ui.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.ui.i18n.AppLanguage
import com.kkabi.comicviewer.ui.theme.ThemeMode
import com.kkabi.comicviewer.ui.viewer.ReaderMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

// 앱 설정 전용 DataStore. 이어보기(reader_positions)·즐겨찾기(comic_favorites)와 파일을 따로 둔다.
private val Context.uiSettings: DataStore<Preferences> by preferencesDataStore(name = "ui_settings")

/**
 * 앱 설정 값. 뷰어 기본값과 화면 분위기를 정한다.
 *
 * - [themeMode]: 시스템/라이트/다크
 * - [language]: 한국어/English/中文 (앱 안에서 즉시 바뀐다)
 * - [defaultMode]: 뷰어를 열 때의 기본 읽기 모드(홈 설정에서 고른 값)
 * - [lastMode]: 뷰어에서 마지막으로 고른 읽기 모드. 다음 화·다음 실행에서 이 모드로 시작한다.
 *   null이면 아직 뷰어에서 고른 적이 없다는 뜻이고, 그때는 [defaultMode]를 쓴다.
 * - [splitOrder]: 반반 모드의 기본 방향(LR=좌→우 한국 만화, RL=우→좌 일본 만화)
 * - [rotation]: 본문 회전 각도(0/90/180/270). 화를 넘겨도 그대로 유지한다.
 * - [hideSmallImages]: 110px 미만 아이콘·배너를 목록에서 감출지
 * - [keepScreenOn]: 읽는 동안 화면이 꺼지지 않게 할지
 * - [tapZoneGuide]: 뷰어를 열 때 좌·중앙·우 터치 안내를 잠깐 보여 줄지(기본은 꺼짐,
 *   설정에서 직접 켜야 보인다)
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.KO,
    val defaultMode: ReaderMode = ReaderMode.WEBTOON,
    /** 뷰어에서 마지막으로 고른 읽기 모드(없으면 null). 다음 화·다음 실행은 이 모드로 시작한다. */
    val lastMode: ReaderMode? = null,
    val splitOrder: HalfOrder = HalfOrder.LR,
    val rotation: Int = 0,
    val hideSmallImages: Boolean = true,
    val keepScreenOn: Boolean = false,
    val tapZoneGuide: Boolean = false
)

/**
 * 설정을 DataStore에 저장하고 [settingsFlow]로 알려 준다.
 *
 * 저장 파일이 깨져도 앱이 죽지 않도록 읽기 오류는 기본값으로 넘긴다.
 *
 * 테스트에는 [FakePreferencesDataStore][com.kkabi.comicviewer.core.FakePreferencesDataStore] 같은
 * 가짜 [DataStore]를 넘겨 안드로이드 `Context` 없이 영속 저장을 확인한다.
 */
class SettingsStore(private val dataStore: DataStore<Preferences>) {

    /** 앱 설정 파일(`ui_settings`)을 쓰는 기본 생성자. */
    constructor(context: Context) : this(context.uiSettings)

    private val preferences: Flow<Preferences> = dataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }

    val settingsFlow: Flow<AppSettings> = preferences.map { prefs ->
        AppSettings(
            themeMode = parseThemeMode(prefs[THEME_KEY]),
            language = parseLanguage(prefs[LANGUAGE_KEY]),
            defaultMode = parseReaderMode(prefs[MODE_KEY]),
            lastMode = parseReaderModeOrNull(prefs[LAST_MODE_KEY]),
            splitOrder = parseHalfOrder(prefs[ORDER_KEY]),
            rotation = parseRotation(prefs[ROTATION_KEY]),
            hideSmallImages = prefs[HIDE_SMALL_KEY] ?: true,
            keepScreenOn = prefs[KEEP_AWAKE_KEY] ?: false,
            tapZoneGuide = prefs[TAP_GUIDE_KEY] ?: false
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { it[THEME_KEY] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        dataStore.edit { it[LANGUAGE_KEY] = language.name }
    }

    suspend fun setDefaultMode(mode: ReaderMode) {
        dataStore.edit { it[MODE_KEY] = mode.name }
    }

    /** 뷰어에서 마지막으로 고른 읽기 모드를 바로 저장한다(다음 화·다음 실행에 쓰인다). */
    suspend fun setLastReaderMode(mode: ReaderMode) {
        dataStore.edit { it[LAST_MODE_KEY] = mode.name }
    }

    suspend fun setSplitOrder(order: HalfOrder) {
        dataStore.edit { it[ORDER_KEY] = order.name }
    }

    suspend fun setRotation(degrees: Int) {
        dataStore.edit { it[ROTATION_KEY] = parseRotation(degrees) }
    }

    suspend fun setHideSmallImages(hide: Boolean) {
        dataStore.edit { it[HIDE_SMALL_KEY] = hide }
    }

    suspend fun setKeepScreenOn(keep: Boolean) {
        dataStore.edit { it[KEEP_AWAKE_KEY] = keep }
    }

    suspend fun setTapZoneGuide(show: Boolean) {
        dataStore.edit { it[TAP_GUIDE_KEY] = show }
    }

    private fun parseThemeMode(raw: String?): ThemeMode =
        ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM

    private fun parseLanguage(raw: String?): AppLanguage =
        AppLanguage.entries.firstOrNull { it.name == raw } ?: AppLanguage.KO

    private fun parseReaderMode(raw: String?): ReaderMode =
        ReaderMode.entries.firstOrNull { it.name == raw } ?: ReaderMode.WEBTOON

    /** 저장된 "마지막 읽기 모드"는 없을 수 있다(null = 아직 고른 적 없음). */
    private fun parseReaderModeOrNull(raw: String?): ReaderMode? =
        ReaderMode.entries.firstOrNull { it.name == raw }

    private fun parseHalfOrder(raw: String?): HalfOrder =
        HalfOrder.entries.firstOrNull { it.name == raw } ?: HalfOrder.LR

    /** 저장된 회전 값은 90° 단위 네 값만 받아들인다. */
    private fun parseRotation(degrees: Int?): Int =
        ROTATIONS.firstOrNull { it == degrees } ?: 0

    companion object {
        private val ROTATIONS = listOf(0, 90, 180, 270)
        private val THEME_KEY = stringPreferencesKey("theme_mode")
        private val LANGUAGE_KEY = stringPreferencesKey("language")
        private val MODE_KEY = stringPreferencesKey("default_mode")

        /** 뷰어에서 마지막으로 고른 읽기 모드(다음 화·다음 실행에 쓰인다). */
        private val LAST_MODE_KEY = stringPreferencesKey("last_reader_mode")
        private val ORDER_KEY = stringPreferencesKey("split_order")
        private val ROTATION_KEY = intPreferencesKey("rotation_degrees")
        private val HIDE_SMALL_KEY = booleanPreferencesKey("hide_small_images")
        private val KEEP_AWAKE_KEY = booleanPreferencesKey("keep_screen_on")
        private val TAP_GUIDE_KEY = booleanPreferencesKey("tap_zone_guide")
    }
}
