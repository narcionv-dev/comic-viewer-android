package com.kkabi.comicviewer.ui.viewer

/**
 * 뷰어를 열 때 어떤 읽기 모드로 시작할지 정한다.
 *
 * 우선순위는 **이번 실행에서 고른 모드 → 마지막으로 고른 모드(저장됨) → 홈 설정의 기본 모드**다.
 * 그래서 다음 화로 넘어가거나 뷰어를 나갔다 다시 들어와도, 앱을 다시 켜도 같은 모드로 이어진다.
 * 화면(ui) 계산과 단위 테스트([ReaderModePreferenceTest])가 같은 함수를 쓴다.
 */
object ReaderModePreference {

    /**
     * @param sessionMode 이번 실행에서 뷰어가 기억하는 모드(없으면 null)
     * @param lastMode 저장소에 남아 있는 마지막 모드(없으면 null)
     * @param defaultMode 홈 설정의 기본 읽기 모드
     */
    fun resolve(
        sessionMode: ReaderMode?,
        lastMode: ReaderMode?,
        defaultMode: ReaderMode
    ): ReaderMode = sessionMode ?: lastMode ?: defaultMode
}
