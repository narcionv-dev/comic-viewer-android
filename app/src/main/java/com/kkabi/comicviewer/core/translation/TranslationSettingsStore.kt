package com.kkabi.comicviewer.core.translation

import android.content.Context
import android.content.SharedPreferences

/**
 * 번역 설정의 영속 저장(`SharedPreferences("kkabi_translation")`의 `translation_settings_v1` JSON 한 값).
 *
 * 기존 `ui_settings`(백업 허용 목록 9키)·`kkabi_reader`와 파일이 달라 백업/복원 흐름에 영향을 주지 않는다.
 * 깨진 값은 [TranslationSettings.fromJson]이 기본값으로 복원한다.
 */
class TranslationSettingsStore(private val prefs: SharedPreferences) {

    fun load(): TranslationSettings = TranslationSettings.fromJson(prefs.getString(KEY_SETTINGS, null))

    fun save(settings: TranslationSettings) {
        prefs.edit().putString(KEY_SETTINGS, settings.normalized().toJson()).apply()
    }

    companion object {
        const val PREFERENCES_NAME = "kkabi_translation"
        const val KEY_SETTINGS = "translation_settings_v1"

        fun create(context: Context): TranslationSettingsStore {
            val app = context.applicationContext ?: context
            return TranslationSettingsStore(app.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE))
        }
    }
}
