package com.kkabi.comicviewer.ui.home

import android.content.Context
import android.content.SharedPreferences
import com.kkabi.comicviewer.core.library.LibraryFilterState

/**
 * P2-2 보관함 검색·필터·정렬 상태의 영속 저장.
 *
 * 앱 전체가 이미 쓰는 `SharedPreferences("kkabi_reader")`에 키 하나(`library_filter_state`)만 둔다.
 * 값은 코어의 [LibraryFilterState.toJson] 문자열 그대로라 버전이 달라도 [LibraryFilterState.fromJson]이
 * 안전하게 읽고, 깨진 값·모르는 enum은 기본값으로 돌아간다.
 *
 * - `ui_settings`(P0-1 백업 허용 9키)와 `core/backup` 허용 목록은 건드리지 않는다.
 * - `kkabi_reader`의 기존 키(선명화·화면 방향·자동 삭제·P2-1 리더 UX 3키)와 겹치지 않는다.
 * - 안드로이드 `Context`는 만들 때만 쓰고 들고 있지 않다([create]가 applicationContext로 만든다).
 */
class LibraryFilterSettings(private val prefs: SharedPreferences) {

    /** 저장된 필터 상태. 없거나 깨졌으면 [LibraryFilterState.DEFAULT]. */
    fun current(): LibraryFilterState =
        LibraryFilterState.fromJson(prefs.getString(KEY_FILTER_STATE, null))

    /** 상태를 JSON 문자열로 저장한다(`apply()`는 메모리 반영 후 디스크 쓰기를 백그라운드로 넘긴다). */
    fun set(state: LibraryFilterState) {
        prefs.edit().putString(KEY_FILTER_STATE, LibraryUiModel.normalize(state).toJson()).apply()
    }

    /** 기본 상태로 되돌려 저장한다. */
    fun reset() {
        set(LibraryFilterState.DEFAULT)
    }

    companion object {

        /** 선명화·화면 방향·리더 UX 설정과 같은 저장 파일을 쓴다. */
        const val PREFERENCES_NAME = "kkabi_reader"

        /** 필터 상태 JSON 한 줄을 담는 키. */
        const val KEY_FILTER_STATE = "library_filter_state"

        /** 앱에서 한 번 만들어 둔다. applicationContext 기준이라 화면 수명과 무관하다. */
        fun create(context: Context): LibraryFilterSettings {
            val app = context.applicationContext ?: context
            return LibraryFilterSettings(
                app.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            )
        }
    }
}
