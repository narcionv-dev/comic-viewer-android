package com.kkabi.comicviewer.ui.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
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
 * - [language]: 한국어/English (앱 안에서 즉시 바뀐다)
 * - [defaultMode]: 뷰어를 열 때의 기본 읽기 모드
 * - [splitOrder]: 반반 모드의 기본 방향(LR=좌→우 한국 만화, RL=우→좌 일본 만화)
 * - [hideSmallImages]: 110px 미만 아이콘·배너를 목록에서 감출지
 */
data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val language: AppLanguage = AppLanguage.KO,
    val defaultMode: ReaderMode = ReaderMode.WEBTOON,
    val splitOrder: HalfOrder = HalfOrder.LR,
    val hideSmallImages: Boolean = true
)

/**
 * 설정을 DataStore에 저장하고 [settingsFlow]로 알려 준다.
 *
 * 저장 파일이 깨져도 앱이 죽지 않도록 읽기 오류는 기본값으로 넘긴다.
 */
class SettingsStore(private val context: Context) {

    private val preferences: Flow<Preferences> = context.uiSettings.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }

    val settingsFlow: Flow<AppSettings> = preferences.map { prefs ->
        AppSettings(
            themeMode = parseThemeMode(prefs[THEME_KEY]),
            language = parseLanguage(prefs[LANGUAGE_KEY]),
            defaultMode = parseReaderMode(prefs[MODE_KEY]),
            splitOrder = parseHalfOrder(prefs[ORDER_KEY]),
            hideSmallImages = prefs[HIDE_SMALL_KEY] ?: true
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.uiSettings.edit { it[THEME_KEY] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.uiSettings.edit { it[LANGUAGE_KEY] = language.name }
    }

    suspend fun setDefaultMode(mode: ReaderMode) {
        context.uiSettings.edit { it[MODE_KEY] = mode.name }
    }

    suspend fun setSplitOrder(order: HalfOrder) {
        context.uiSettings.edit { it[ORDER_KEY] = order.name }
    }

    suspend fun setHideSmallImages(hide: Boolean) {
        context.uiSettings.edit { it[HIDE_SMALL_KEY] = hide }
    }

    private fun parseThemeMode(raw: String?): ThemeMode =
        ThemeMode.entries.firstOrNull { it.name == raw } ?: ThemeMode.SYSTEM

    private fun parseLanguage(raw: String?): AppLanguage =
        AppLanguage.entries.firstOrNull { it.name == raw } ?: AppLanguage.KO

    private fun parseReaderMode(raw: String?): ReaderMode =
        ReaderMode.entries.firstOrNull { it.name == raw } ?: ReaderMode.WEBTOON

    private fun parseHalfOrder(raw: String?): HalfOrder =
        HalfOrder.entries.firstOrNull { it.name == raw } ?: HalfOrder.LR

    companion object {
        private val THEME_KEY = stringPreferencesKey("theme_mode")
        private val LANGUAGE_KEY = stringPreferencesKey("language")
        private val MODE_KEY = stringPreferencesKey("default_mode")
        private val ORDER_KEY = stringPreferencesKey("split_order")
        private val HIDE_SMALL_KEY = booleanPreferencesKey("hide_small_images")
    }
}
