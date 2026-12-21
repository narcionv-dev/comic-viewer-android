package com.kkabi.comicviewer.ui.viewer

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.pm.ActivityInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 화면 방향 고정.
 *
 * 누워서 만화를 볼 때 폰이 조금만 기울어도 화면이 옆으로 돌아가 읽던 자리를 잃는다.
 * 그래서 뷰어(만화·소설) 안에서만 화면 방향을 붙잡아 두고, 뷰어를 닫으면 시스템 기본으로 돌려놓는다.
 *
 * - [AUTO] 자동 — 시스템/센서를 그대로 따른다(기본값). 액티비티에는 `SCREEN_ORIENTATION_UNSPECIFIED`.
 * - [PORTRAIT] 세로 고정 — `SCREEN_ORIENTATION_PORTRAIT`.
 * - [LANDSCAPE] 가로 고정 — `SCREEN_ORIENTATION_LANDSCAPE`.
 *
 * `USER_PORTRAIT`·`USER_LANDSCAPE` 대신 강제 값(`PORTRAIT`·`LANDSCAPE`)을 쓴다. 이 앱의 화면은
 * `configChanges`로 액티비티를 다시 만들지 않으므로, 센서·시스템 회전 설정과 무관하게 **고른 방향에
 * 그대로 머무는** 쪽이 "고정"이라는 말의 뜻과 맞는다(거꾸로 들어도 뒤집히지 않는다).
 *
 * 값은 `SharedPreferences("kkabi_reader")`의 `reader_screen_orientation`에 남아, 다음 화를 열거나
 * 앱을 다시 켜도 같은 방향으로 시작한다.
 */
enum class ScreenOrientation(val activityOrientation: Int) {

    /** 자동. 시스템·센서를 따른다(액티비티 값은 UNSPECIFIED). */
    AUTO(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED),

    /** 세로 고정. */
    PORTRAIT(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT),

    /** 가로 고정. */
    LANDSCAPE(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);

    /** 지금 방향을 붙잡아 둔 상태인지(자동이 아니면 고정). */
    val isLocked: Boolean get() = this != AUTO

    /**
     * 설정 시트에서 다음 값. 자동 → 세로 고정 → 가로 고정 → 자동.
     * (뷰어 HUD의 빠른 버튼은 [quickToggle]로 두 상태만 오간다.)
     */
    fun next(): ScreenOrientation = when (this) {
        AUTO -> PORTRAIT
        PORTRAIT -> LANDSCAPE
        LANDSCAPE -> AUTO
    }

    /**
     * HUD 빠른 버튼이 누를 때의 다음 값.
     * 고정 상태면 자동으로 풀고, 자동이면 **지금 화면 방향으로** 고정한다.
     */
    fun quickToggle(landscape: Boolean): ScreenOrientation =
        if (isLocked) AUTO else lockedTo(landscape)

    companion object {

        /** 저장된 값이 없거나 알 수 없는 값일 때 쓰는 값(자동). */
        val DEFAULT = AUTO

        /**
         * 지금 화면 모양에 맞춰 고정할 방향. 가로로 보고 있으면 가로 고정, 아니면 세로 고정.
         * HUD의 빠른 버튼이 "지금 이 방향으로 붙잡기"를 할 때 쓴다.
         */
        fun lockedTo(landscape: Boolean): ScreenOrientation = if (landscape) LANDSCAPE else PORTRAIT

        /**
         * 저장된 문자열을 방향으로 바꾼다. 모르는 값·빈 값·null은 [DEFAULT]로 본다
         * (설정 파일이 손상돼도 화면은 늘 자동으로 뜬다).
         */
        fun parse(raw: String?): ScreenOrientation {
            val name = raw?.trim()?.uppercase().orEmpty()
            return entries.firstOrNull { it.name == name } ?: DEFAULT
        }
    }
}

/** 설정 시트·HUD가 방향 이름을 그 언어로 보여 준다. */
fun orientationLabel(orientation: ScreenOrientation, strings: UiStrings): String = when (orientation) {
    ScreenOrientation.AUTO -> strings.orientationAuto
    ScreenOrientation.PORTRAIT -> strings.orientationPortrait
    ScreenOrientation.LANDSCAPE -> strings.orientationLandscape
}

/**
 * 화면 방향 고정의 영속 저장.
 *
 * 앱 전체가 이미 쓰는 `SharedPreferences("kkabi_reader")`에 문자열 하나(`reader_screen_orientation`)만
 * 남긴다. 안드로이드 `Context`는 만들 때만 쓰고 들고 있지 않다([create]가 applicationContext로 만든다).
 */
class ScreenOrientationSettings(private val prefs: SharedPreferences) {

    /** 저장된 방향. 없으면 자동. */
    fun current(): ScreenOrientation = ScreenOrientation.parse(prefs.getString(KEY, null))

    /**
     * 방향을 저장한다. `apply()`는 메모리에 바로 반영하고 디스크 쓰기는 백그라운드로 넘겨
     * 화면(메인 스레드)이 끊기지 않는다.
     */
    fun set(orientation: ScreenOrientation) {
        prefs.edit().putString(KEY, orientation.name).apply()
    }

    companion object {

        /** 코어 스위치(자동 삭제)·선명화 설정과 같은 저장 파일을 쓴다. */
        const val PREFERENCES_NAME = "kkabi_reader"

        /** 설정 키. 방향 이름(AUTO·PORTRAIT·LANDSCAPE)을 그대로 저장한다. */
        const val KEY = "reader_screen_orientation"

        /** 앱에서 한 번 만들어 둔다. Activity가 아니라 applicationContext 기준이라 화면 수명과 무관하다. */
        fun create(context: Context): ScreenOrientationSettings {
            val app = context.applicationContext ?: context
            return ScreenOrientationSettings(
                app.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            )
        }
    }
}

/**
 * 뷰어가 떠 있는 동안 액티비티의 화면 방향을 [orientation]으로 맞춘다.
 *
 * - 현재 화면의 호스트 Activity는 [LocalView] 컨텍스트에서 **컴포지션 안에서만 로컬로** 찾는다.
 *   ViewModel·정적 필드에 Activity/Context를 보관하지 않는다.
 * - [DisposableEffect]가 값이 바뀌거나 화면을 나갈 때 `requestedOrientation`을 적용·복원한다.
 *   적용·복원 전에는 [ReaderUxModel.canChangeOrientation]·[ReaderUxModel.canRestoreOrientation]으로
 *   `isFinishing`/`isDestroyed`를 확인해 이미 끝나는 Activity는 건드리지 않는다.
 * - 값이 바뀌면 **즉시** 반영한다(자동 → 시스템, 세로·가로 → 고정). 액티비티의 `configChanges`에
 *   `orientation|screenSize`가 있어 화면이 다시 만들어지지 않고, Compose 상태(읽던 자리·모드)도 그대로다.
 * - 리더에 들어오기 전 액티비티가 갖고 있던 방향([originalOrientation], 보통 시스템 기본
 *   `SCREEN_ORIENTATION_UNSPECIFIED`)으로 되돌려 홈·브라우저는 다시 시스템을 따른다.
 */
@Composable
fun ScreenOrientationEffect(orientation: ScreenOrientation) {
    val view = LocalView.current
    val activity = remember(view) { view.context.findHostActivity() }
    // 이 화면에 들어오기 전 액티비티가 갖고 있던 방향. 컴포지션 안에서만 기억한다.
    val originalOrientation = remember(activity) {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    DisposableEffect(activity, orientation) {
        val target = activity
        if (target != null && ReaderUxModel.canChangeOrientation(target.isFinishing, target.isDestroyed)) {
            target.requestedOrientation = ReaderUxModel.orientationRequest(orientation)
        }
        onDispose {
            // 화면을 나가거나 방향이 바뀌면 원래 방향으로 되돌린 뒤, 새 값은 다음 효과가 적용한다.
            if (target != null && ReaderUxModel.canRestoreOrientation(target.isFinishing, target.isDestroyed)) {
                target.requestedOrientation = ReaderUxModel.orientationRestore(originalOrientation)
            }
        }
    }
}

/** Compose의 View 컨텍스트에서 실제 Activity를 찾는다(테마 래퍼로 감싸여 있을 수 있다). */
private fun Context.findHostActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
