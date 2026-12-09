package com.kkabi.comicviewer.ui.viewer

/**
 * 마지막 페이지·맨 아래에서 다음 화로 자동으로 넘어갈지 판단하는 순수 계산.
 *
 * 타이머·제스처는 [WebtoonReader]·[PagedReader]가 맡고, "언제 넘겨도 되는가"만 여기에 모아 둔다.
 * 안드로이드 없이 JVM 유닛 테스트로 조건(가드·범위·마지막 화)을 그대로 확인한다.
 */
object AutoNextChapter {

    /** 세로 웹툰에서 맨 아래에 이만큼 머무르면 다음 화를 연다. */
    const val DWELL_MILLIS = 900L

    /**
     * 세로 웹툰: 지금 맨 아래(마지막 항목까지)에 머무는 상태인지.
     *
     * 이어보기 위치 복원이 끝나기 전([restored] = false)에는 판단하지 않는다.
     * 복원 중에는 목록이 아직 맨 아래가 아닌데도 스크롤할 수 없는 순간이 있어 잘못 넘어갈 수 있다.
     *
     * [userInteracted]는 이 화에 들어온 뒤 사용자가 실제로 스크롤·탭·드래그를 했는지다. false면
     * 복원 직후(이미 본 화를 다시 열었거나 한 화면에 다 들어오는 짧은 화) 맨 아래에 머무는 것처럼
     * 보여도 900ms 자동 넘김을 발동하지 않는다. 손을 대기 전에 화가 저절로 넘어가지 않게 하기 위해서다.
     */
    fun isHoldingAtEnd(
        restored: Boolean,
        canScrollForward: Boolean,
        lastItemVisible: Boolean,
        userInteracted: Boolean = true
    ): Boolean = restored && userInteracted && !canScrollForward && lastItemVisible

    /**
     * 지금 다음 화를 열어도 되는지.
     *
     * 다음 화가 없으면 열 것이 없고, 이 화에서 이미 한 번 열었으면([alreadyOpened]) 다시 열지 않으며,
     * 다른 화를 여는 중([loading])이면 겹쳐 부르지 않는다.
     */
    fun canOpenNext(
        hasNext: Boolean,
        alreadyOpened: Boolean,
        loading: Boolean
    ): Boolean = hasNext && !alreadyOpened && !loading

    /** 페이지 모드에서 한 번 탭했을 때 할 일. */
    enum class TapAction {
        /** 앞뒤 페이지로 이동. */
        PAGE,

        /** 마지막 페이지를 넘어섰고 다음 화가 있다 — 다음 화를 연다. */
        OPEN_NEXT,

        /** 마지막 페이지를 넘어섰지만 다음 화가 없다 — 마지막 화라고 알린다. */
        ANNOUNCE_LAST,

        /** 가운데 탭 — 위아래 바를 토글한다. */
        TOGGLE_BARS,

        /** 첫 페이지에서 이전 방향 — 할 일 없음. */
        NONE
    }

    /**
     * 탭 넘김 방향을 뒤집을지.
     *
     * 반반 보기([ReaderMode.SPLIT])는 반쪽 페이지가 이미 읽는 순서대로 늘어서 있다([HalfOrder.RL]이면
     * 오른쪽 반쪽 → 왼쪽 반쪽). 그래서 좌우 탭까지 뒤집으면 넘김이 거꾸로 느껴지므로 반반 보기에서는
     * 뒤집지 않고 한국 만화와 같이 오른쪽 탭=다음, 왼쪽 탭=이전으로 둔다.
     * 2장 보기([ReaderMode.DOUBLE])·1장 보기([ReaderMode.SINGLE])는 [reversed]를 그대로 따른다.
     */
    fun tapReversed(mode: ReaderMode, reversed: Boolean): Boolean =
        if (mode == ReaderMode.SPLIT) false else reversed

    /**
     * 탭한 자리가 이전(-1)/다음(+1)/가운데(null) 중 어디인지.
     *
     * 일본 만화 방향([reversed])이면 다음이 왼쪽이다. 반반 보기에서 무엇을 넘길지는
     * [tapReversed]로 먼저 정한다.
     */
    fun tapTarget(x: Float, page: Int, third: Float, reversed: Boolean): Int? = when {
        x < third -> if (reversed) page + 1 else page - 1
        x > third * 2f -> if (reversed) page - 1 else page + 1
        else -> null
    }

    /**
     * 페이지 모드의 탭 결과.
     *
     * [target]은 [tapTarget]이 알려 준 페이지 번호다. 마지막 페이지에서 다음 방향을 탭하면
     * [target]이 페이지 수와 같아지는데, 그때 다음 화가 있으면 [TapAction.OPEN_NEXT],
     * 없으면 [TapAction.ANNOUNCE_LAST]다.
     */
    fun tapAction(target: Int?, pageCount: Int, hasNext: Boolean): TapAction = when {
        target == null -> TapAction.TOGGLE_BARS
        target in 0 until pageCount -> TapAction.PAGE
        target >= pageCount && hasNext -> TapAction.OPEN_NEXT
        target >= pageCount -> TapAction.ANNOUNCE_LAST
        else -> TapAction.NONE
    }

    /**
     * 페이지 모드: 마지막 페이지에서 다음 방향으로 더 민 거리가 기준을 넘었는지.
     *
     * 목록·페이지가 더 넘어갈 수 없는 상태([canScrollForward] = false)에서, 페이지가 소비하지 못해
     * 남은 끌기 거리([pullPx])가 [thresholdPx] 이상이면 다음 화로 넘긴다.
     */
    fun isForwardPull(canScrollForward: Boolean, pullPx: Float, thresholdPx: Float): Boolean =
        !canScrollForward && thresholdPx > 0f && pullPx >= thresholdPx

    /** 세로 웹툰 목록 끝에 다음 화 전환 푸터를 넣을지. 다음 화가 있을 때만 넣어 목록 길이가 흔들리지 않게 한다. */
    fun footerVisible(hasNext: Boolean): Boolean = hasNext
}
