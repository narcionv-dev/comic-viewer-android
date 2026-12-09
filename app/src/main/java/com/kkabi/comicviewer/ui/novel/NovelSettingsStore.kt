package com.kkabi.comicviewer.ui.novel

import android.content.Context
import android.content.SharedPreferences

/**
 * 소설 리더 표시 설정을 이 기기에 저장한다(SharedPreferences `novel_reader`).
 *
 * 읽는 동안 슬라이더를 움직일 때마다 저장하므로 앱을 다시 켜도 같은 글자 크기·줄 간격·여백·배경·읽기 방식으로
 * 시작한다. 저장값은 [NovelReaderSettings.fromStorage]가 범위 안으로 다듬는다.
 */
class NovelSettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun load(): NovelReaderSettings {
        val font = if (prefs.contains(KEY_FONT)) {
            prefs.getFloat(KEY_FONT, NovelReaderSettings.DEFAULT_FONT_SIZE)
        } else {
            null
        }
        val line = if (prefs.contains(KEY_LINE)) {
            prefs.getFloat(KEY_LINE, NovelReaderSettings.DEFAULT_LINE_HEIGHT)
        } else {
            null
        }
        val margin = if (prefs.contains(KEY_MARGIN)) {
            prefs.getInt(KEY_MARGIN, NovelReaderSettings.DEFAULT_MARGIN)
        } else {
            null
        }
        return NovelReaderSettings.fromStorage(
            fontSizeSp = font,
            lineHeight = line,
            marginDp = margin,
            themeName = prefs.getString(KEY_THEME, null),
            readModeName = prefs.getString(KEY_READ_MODE, null)
        )
    }

    fun save(settings: NovelReaderSettings) {
        val safe = settings.clamped()
        prefs.edit()
            .putFloat(KEY_FONT, safe.fontSizeSp)
            .putFloat(KEY_LINE, safe.lineHeight)
            .putInt(KEY_MARGIN, safe.marginDp)
            .putString(KEY_THEME, safe.theme.name)
            .putString(KEY_READ_MODE, safe.readMode.name)
            .apply()
    }

    companion object {
        /** 최근 소설 목록([NovelRecentStore])과 같은 파일을 쓴다. 키만 다르다. */
        const val PREF_NAME = NovelRecentStore.PREF_NAME

        private const val KEY_FONT = "font_size_sp"
        private const val KEY_LINE = "line_height"
        private const val KEY_MARGIN = "margin_dp"
        private const val KEY_THEME = "theme"
        private const val KEY_READ_MODE = "read_mode"
    }
}
