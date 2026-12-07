package com.kkabi.comicviewer.ui.viewer

/** 뷰어가 이미지를 보여 주는 방식. 설정에서 기본값을 고르고 뷰어에서 바로 바꾼다. */
enum class ReaderMode {
    /** 세로 웹툰: LazyColumn으로 끊김 없이 위에서 아래로. */
    WEBTOON,

    /** 가로 1장: 한 페이지씩 좌우로 넘긴다. */
    SINGLE,

    /** 가로 2장: 두 페이지를 나란히 본다(태블릿·가로 화면). */
    DOUBLE,

    /** 반반 모드: 양면 스캔 이미지를 좌/우 반으로 나눠 한 쪽씩 크게. */
    SPLIT
}

/** 뷰어 본문 회전. 90°/270°에서는 화면 가로·세로 길이를 바꿔 그린다. */
enum class Rotation(val degrees: Int) {
    NONE(0),
    CW90(90),
    CW180(180),
    CW270(270);

    /** 가로·세로가 뒤바뀌는 회전인지. */
    val isQuarterTurn: Boolean get() = this == CW90 || this == CW270

    /** 회전 버튼을 누를 때 다음 각도. 0 → 90 → 180 → 270 → 0. */
    fun next(): Rotation = when (this) {
        NONE -> CW90
        CW90 -> CW180
        CW180 -> CW270
        CW270 -> NONE
    }

    companion object {
        fun ofDegrees(degrees: Int): Rotation =
            entries.firstOrNull { it.degrees == degrees } ?: NONE
    }
}
