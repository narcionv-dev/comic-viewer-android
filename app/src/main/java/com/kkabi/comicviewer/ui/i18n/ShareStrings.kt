package com.kkabi.comicviewer.ui.i18n

/**
 * 공유(Quick Share) 내보내기 문구 — **한국어 기준**.
 *
 * [UiStrings]에 넣지 않은 이유: 그 데이터 클래스는 이미 항목이 245개라 JVM 메서드 인자 한도(255)에
 * 닿았다. 하나라도 더 넣으면 컴파일된 클래스가 `ClassFormatError: Too many arguments in method
 * signature`로 깨져 문구를 쓰는 화면이 모두 멈춘다([UiStrings] 참고). 그래서 이 기능의 문구만
 * 따로 둔다.
 *
 * 다른 언어(영어·중국어) 키트는 추가하지 않는다 — 2026-12-09 사용자 지시("외국어키트는 이제
 * 추가하지마")를 따른다. 영어·중국어를 고른 사용자에게도 이 문구는 한국어로 보인다.
 */
object ShareStrings {

    /** 공유 아이콘·버튼의 이름. */
    const val share = "공유"

    /** 만화 작품 폴더의 공유 버튼(ZIP 하나로 묶어 보낸다). */
    const val shareComicZip = "ZIP 공유"

    /** 시스템 공유 시트의 제목. */
    const val shareChooserTitle = "공유할 앱 선택"

    /** 공유 파일을 만드는 동안 띄우는 안내. */
    const val sharePreparing = "공유할 파일을 만드는 중…"

    /** 소설 공유 형식 선택창 제목. */
    const val shareFormatTitle = "어떤 형식으로 공유할까요?"

    /** 형식 선택창의 설명. `%d`에 회차 수가 들어간다. */
    const val shareFormatHint = "저장된 %d화를 파일 하나로 만들어 공유해요. Quick Share·카카오톡·메일로 바로 보낼 수 있어요."

    const val shareFormatTxt = "TXT"
    const val shareFormatTxtBody = "글자만 있는 텍스트 파일 · 어디서나 열려요"
    const val shareFormatEpub = "EPUB"
    const val shareFormatEpubBody = "전자책 표준 파일 · 목차와 함께 리더에서 열려요"

    /** 공유 시트를 띄우지 못했을 때. */
    const val shareNoApp = "공유할 앱을 열지 못했어요"
}
