package com.kkabi.comicviewer.ui.viewer

/**
 * "이 화를 끝까지 봤다"로 남겨도 되는지 판단하는 순수 계산.
 *
 * 뷰어는 마지막 페이지에 닿으면 저장본 자동 삭제 코어에 [com.kkabi.comicviewer.core.ReadPurgeController.noteViewed]로
 * 알린다. 그런데 저장본을 다시 열면 이어보기 위치가 이미 마지막 페이지인 경우가 많아, 손대지도 않았는데
 * "다 봤다"로 찍혀 그 화가 곧바로 지워질 수 있다. 그래서 복원이 끝났고([restored]) 사용자가 실제로
 * 스크롤·탭·드래그를 했고([userInteracted]) 마지막 페이지일 때([atEnd])만 표시한다.
 *
 * 타이머·제스처는 화면([com.kkabi.comicviewer.ui.viewer.ReaderScreen]·[com.kkabi.comicviewer.ui.novel.NovelReaderScreen])이
 * 맡고, 판단만 여기에 모아 두어 JVM 유닛 테스트로 고정한다([ChapterViewGuardTest]).
 */
object ChapterViewGuard {

    /** 마지막 페이지까지 봤다고 표시해도 되는지. */
    fun shouldNoteViewed(
        restored: Boolean,
        atEnd: Boolean,
        userInteracted: Boolean
    ): Boolean = restored && userInteracted && atEnd

    /**
     * 더 넘길 화가 없는 마지막 화를 완독으로 남겨도 되는지.
     * [shouldNoteViewed]와 같은 조건에 "다음 화가 없다"를 더한다.
     */
    fun shouldMarkFinished(
        restored: Boolean,
        atEnd: Boolean,
        userInteracted: Boolean,
        hasNext: Boolean
    ): Boolean = shouldNoteViewed(restored, atEnd, userInteracted) && !hasNext
}
