package com.kkabi.comicviewer.ui.novel

/**
 * "이 화를 끝까지 봤다"는 표시와, 그 화를 벗어날 때 저장본을 지울지 판단한다.
 *
 * 만화의 [com.kkabi.comicviewer.core.ReadPurgeController]와 같은 규칙을 소설 저장본(작품 폴더의 화)에
 * 적용한다. 다만 소설에는 화마다 이미지 대신 본문 파일 하나가 있고, "끝까지 봤다"는 판단도 페이지 모드의
 * 마지막 페이지처럼 화면이 알려 줄 때만 한다([com.kkabi.comicviewer.ui.viewer.ChapterViewGuard]).
 *
 * - 표시는 화면이 마지막 페이지에서 **사용자가 실제로 움직인 뒤**에만 남긴다([noteViewed]).
 * - 화를 벗어날 때([onLeave]) 그 화가 저장본이고 자동 삭제가 켜져 있으면 지울지 돌려준다(true).
 * - 끝까지 보지 않은 화, 저장본이 아닌 화, 자동 삭제를 꺼 둔 화는 지우지 않는다. 이때는 표시도 버려,
 *   나중에 조건이 바뀌어 갑자기 지워지는 일이 없게 한다([com.kkabi.comicviewer.core.ReadPurgeController]와 같다).
 *
 * 표시는 앱이 살아 있는 동안만 의미가 있으므로 디스크에 남기지 않는다. 판단만 여기에 모아 두어
 * 안드로이드 없이 JVM 유닛 테스트로 고정한다([NovelReadTrackerTest]).
 */
class NovelReadTracker(private val maxTracked: Int = MAX_TRACKED) {

    /** 끝까지 봤고 아직 그 화를 벗어나지 않은 회차 주소. */
    private val viewed = LinkedHashSet<String>()

    /** [url]의 화를 끝까지 봤다고 표시한다. 저장본이 아니어도 표시해 둔다(보는 중에 저장이 끝날 수 있다). */
    @Synchronized
    fun noteViewed(url: String) {
        val key = url.trim()
        if (key.isEmpty()) return
        viewed.remove(key)
        viewed.add(key)
        trim()
    }

    /** [url]이 "끝까지 봤다"로 표시돼 있는지. */
    @Synchronized
    fun isViewed(url: String): Boolean {
        val key = url.trim()
        return key.isNotEmpty() && key in viewed
    }

    /**
     * [url]의 화를 벗어난다. 그 화를 지워야 하면 true.
     *
     * @param saved 그 화가 기기에 저장돼 있는지(작품 폴더에 있는지)
     * @param autoDelete 사용자가 저장본 자동 삭제를 켜 두었는지
     */
    @Synchronized
    fun onLeave(url: String, saved: Boolean, autoDelete: Boolean): Boolean {
        val key = url.trim()
        if (key.isEmpty()) return false
        val wasViewed = viewed.remove(key)
        if (!autoDelete) return false
        if (!wasViewed) return false
        return saved
    }

    /** 표시를 모두 버린다(자동 삭제를 끄거나 화면을 떠날 때). */
    @Synchronized
    fun clear() {
        viewed.clear()
    }

    /** 너무 많이 쌓이지 않게 오래된 것부터 잊는다(잠금을 잡은 채 부른다). */
    private fun trim() {
        while (viewed.size > maxTracked) {
            val first = viewed.firstOrNull() ?: break
            viewed.remove(first)
        }
    }

    companion object {
        /** 기억하는 최대 화 수. 벗어나면 지워지므로 보통은 몇 개 안 남는다. */
        const val MAX_TRACKED = 32
    }
}
