package com.kkabi.comicviewer.ui.viewer

import android.content.Context
import android.content.SharedPreferences

/**
 * P2-1 리더 UX 설정의 영속 저장(자동 스크롤 속도·터치 영역 프리셋·야간 색온도).
 *
 * 앱 전체가 이미 쓰는 `SharedPreferences("kkabi_reader")`에 키 3개만 남긴다.
 * - `reader_auto_scroll_speed`: [AutoScrollSpeed] 이름(`SLOW`·`NORMAL`·`FAST`)
 * - `reader_tap_zone_preset`: [TapZonePreset] 이름(`DEFAULT`·`SIDE_HALVES`·`TOP_BOTTOM`·`ONE_HAND`)
 * - `reader_night_warmth`: 0~100 정수(0 = 오버레이 없음, 원본)
 *
 * 자동 스크롤의 **켜짐 상태**는 저장하지 않는다 — 회차가 바뀌면 꺼진 상태로 시작해야 하기 때문이다
 * ([ReaderUxModel.autoScrollOnChapterChange]).
 *
 * 안드로이드 `Context`는 만들 때만 쓰고 들고 있지 않다([create]가 applicationContext로 만든다).
 * `kkabi_reader`는 P0-1 백업 허용 목록 밖이라 기존 백업/복원(`ui_settings` 9키)과 충돌하지 않는다.
 */
class ReaderUxSettings(private val prefs: SharedPreferences) {

    /** 저장된 자동 스크롤 속도. 없으면 보통. */
    fun autoScrollSpeed(): AutoScrollSpeed =
        AutoScrollSpeed.parse(prefs.getString(KEY_AUTO_SCROLL_SPEED, null))

    /** 자동 스크롤 속도를 저장한다(`apply()`는 메모리 반영 후 디스크 쓰기를 백그라운드로 넘긴다). */
    fun setAutoScrollSpeed(speed: AutoScrollSpeed) {
        prefs.edit().putString(KEY_AUTO_SCROLL_SPEED, speed.name).apply()
    }

    /** 저장된 터치 영역 프리셋. 없으면 기본(기존 동작). */
    fun tapZonePreset(): TapZonePreset =
        TapZonePreset.parse(prefs.getString(KEY_TAP_ZONE_PRESET, null))

    fun setTapZonePreset(preset: TapZonePreset) {
        prefs.edit().putString(KEY_TAP_ZONE_PRESET, preset.name).apply()
    }

    /** 저장된 야간 색온도(0~100%). 없거나 범위 밖이면 0(원본). */
    fun nightWarmth(): Int =
        ReaderUxModel.parseNightWarmth(prefs.getInt(KEY_NIGHT_WARMTH, 0))

    fun setNightWarmth(percent: Int) {
        prefs.edit().putInt(KEY_NIGHT_WARMTH, ReaderUxModel.clampNightWarmth(percent)).apply()
    }

    companion object {

        /** 코어 스위치·선명화·화면 방향 설정과 같은 저장 파일을 쓴다. */
        const val PREFERENCES_NAME = "kkabi_reader"

        const val KEY_AUTO_SCROLL_SPEED = "reader_auto_scroll_speed"
        const val KEY_TAP_ZONE_PRESET = "reader_tap_zone_preset"
        const val KEY_NIGHT_WARMTH = "reader_night_warmth"

        /** 앱에서 한 번 만들어 둔다. applicationContext 기준이라 화면 수명과 무관하다. */
        fun create(context: Context): ReaderUxSettings {
            val app = context.applicationContext ?: context
            return ReaderUxSettings(
                app.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            )
        }
    }
}
