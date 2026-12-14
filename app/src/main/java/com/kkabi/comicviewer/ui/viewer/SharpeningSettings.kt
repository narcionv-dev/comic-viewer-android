package com.kkabi.comicviewer.ui.viewer

import android.content.Context
import android.content.SharedPreferences

/**
 * 화면 선명화 단계의 영속 저장.
 *
 * 앱 전체가 이미 쓰는 `SharedPreferences("kkabi_reader")`에 문자열 하나(`reader_sharpening_level`)만
 * 남긴다. 뷰어를 나갔다 들어와도, 앱을 다시 켜도 같은 단계로 시작한다.
 * 값이 없거나 알 수 없는 문자열이면 [SharpeningLevel.DEFAULT](보통)로 읽는다.
 *
 * 안드로이드 `Context`는 생성할 때만 쓰고 들고 있지 않다([create]가 applicationContext로 만든다).
 */
class SharpeningSettings(private val prefs: SharedPreferences) {

    /** 저장된 단계. 없으면 보통. */
    fun currentLevel(): SharpeningLevel =
        SharpeningLevel.parse(prefs.getString(KEY, null))

    /**
     * 단계를 저장한다. `apply()`는 메모리에 바로 반영하고 디스크 쓰기는 백그라운드로 넘겨
     * 화면(메인 스레드)이 끊기지 않는다.
     */
    fun setLevel(level: SharpeningLevel) {
        prefs.edit().putString(KEY, level.name).apply()
    }

    companion object {

        /** 코어 스위치(자동 삭제 등)와 같은 저장 파일을 쓴다. */
        const val PREFERENCES_NAME = "kkabi_reader"

        /** 설정 키. 단계 이름(OFF·WEAK·NORMAL·STRONG)을 그대로 저장한다. */
        const val KEY = "reader_sharpening_level"

        /** 앱에서 한 번 만들어 둔다. Activity가 아니라 applicationContext 기준이라 화면 수명과 무관하다. */
        fun create(context: Context): SharpeningSettings {
            val app = context.applicationContext ?: context
            return SharpeningSettings(
                app.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            )
        }
    }
}
