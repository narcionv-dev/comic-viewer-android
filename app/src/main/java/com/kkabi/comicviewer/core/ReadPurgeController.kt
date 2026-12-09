package com.kkabi.comicviewer.core

import android.content.Context
import android.content.SharedPreferences

/**
 * 켜고 끄는 값 하나를 담는 아주 얇은 통로.
 *
 * 앱에서는 [SharedBooleanPrefs](SharedPreferences)를 쓰고, 단위 테스트에서는 간단한 가짜 구현을 넣는다.
 * `null`은 "아직 저장된 값이 없다"는 뜻이고, 그때는 [ReadPurgeController]가 기본값(켜짐)을 쓴다.
 */
interface BooleanPrefs {
    var autoDelete: Boolean?
}

/**
 * [BooleanPrefs]의 SharedPreferences 구현.
 *
 * 설정 파일 이름은 기본으로 [PREF_NAME]("kkabi_reader")을 쓴다. 값이 없으면 `null`을 돌려주고,
 * `null`을 넣으면 저장된 값을 지워 다시 기본값으로 돌아간다.
 */
class SharedBooleanPrefs(
    context: Context,
    private val fileName: String = PREF_NAME
) : BooleanPrefs {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(fileName, Context.MODE_PRIVATE)

    override var autoDelete: Boolean?
        get() = if (prefs.contains(KEY_AUTO_DELETE)) prefs.getBoolean(KEY_AUTO_DELETE, true) else null
        set(value) {
            val editor = prefs.edit()
            if (value == null) editor.remove(KEY_AUTO_DELETE) else editor.putBoolean(KEY_AUTO_DELETE, value)
            editor.apply()
        }

    companion object {
        /** 설정 파일 이름. 앱 안의 다른 저장소(reader_positions·comic_favorites·ui_settings)와 따로 둔다. */
        const val PREF_NAME = "kkabi_reader"

        /** 자동 삭제 스위치를 담는 키. */
        const val KEY_AUTO_DELETE = "auto_delete_read_chapters"
    }
}

/** 단위 테스트·미리보기용 메모리 [BooleanPrefs]. 앱에서는 쓰지 않는다. */
internal class MemoryBooleanPrefs(initial: Boolean? = null) : BooleanPrefs {
    override var autoDelete: Boolean? = initial
}

/**
 * 저장(다운로드)해 둔 화를 **끝까지 보고 그 화를 벗어나면 자동으로 지워** 저장 공간을 되찾는다.
 *
 * 사용자가 맡긴 일은 "받고 나서 보고 나면 자동으로 지워지게"였다. 그래서 기본값은 **켜짐**이고,
 * 지우는 대상은 [ChapterDownloadStore]에 저장된 사본뿐이다(네트워크로 본 화는 지울 것이 없다).
 *
 * ## 언제 지우는가
 *
 * 아래 네 가지가 **모두** 맞을 때만 [ChapterDownloadStore.deleteChapter]를 부른다.
 *
 * 1. [autoDeleteEnabled]가 true (기본값 true, 사용자가 끌 수 있다)
 * 2. 그 화가 저장본이다([ChapterDownloadStore.isDownloaded])
 * 3. [noteViewed]로 "끝까지 봤다"고 표시됐다 — 끝까지 안 본 화는 지우지 않는다
 * 4. [isProtected]가 false — 즐겨찾기처럼 남겨야 할 화를 ui가 알려 주는 자리(기본은 아무도 보호하지 않음)
 *
 * 받는 중인 화(`states[url]`가 [DownloadState.Downloading])는 지우지 않고 **다음 기회로 미룬다**
 * ([purgePending]). 받다 만 화를 지우면 저장이 어긋나기 때문이다.
 *
 * ## 지우지 않을 때 표시를 버리는 이유
 *
 * 벗어나는 순간 아래 중 하나면 그 화의 "읽음" 표시를 지운다.
 *
 * - 저장본이 아니다(지울 것이 없다)
 * - [isProtected]가 true (사용자가 남기라고 한 화를 나중에 몰래 지우지 않는다)
 * - [autoDeleteEnabled]가 false (잠시 껐다가 다시 켰을 때 지난 화가 한꺼번에 지워지지 않게)
 *
 * 그래서 "지금 지울 수 없는 화"가 나중에 조건이 바뀌어 갑자기 사라지는 일은 없다.
 * 다만 받는 중이라 미룬 화는 "이미 벗어난 화"로 따로 기억해 [purgePending]에서 다시 시도한다.
 * 아직 보고 있는 화(끝까지 봤지만 벗어나지 않은 화)는 [purgePending]도 건드리지 않는다.
 *
 * ## 상태는 메모리에만 둔다
 *
 * 읽음 표시는 앱이 살아 있는 동안만 의미가 있다(앱을 다시 켜면 "이번에 봤다"는 사실이 사라진다).
 * 그래서 메모리 집합만 쓰고 디스크에 남기지 않는다. 앱이 죽어 지우지 못한 저장본은
 * 보관함(홈의 저장됨 목록)에 그대로 남아 사용자가 직접 지울 수 있고, 다시 읽고 벗어나면 그때 지워진다.
 * 저장하는 값은 스위치 하나([autoDeleteEnabled])뿐이다.
 *
 * ## ui에서 쓰는 법
 *
 * ```kotlin
 * val purge = ReadPurgeController(context, downloads, isProtected = { url -> isFavorite(url) })
 *
 * purge.autoDeleteEnabled                    // 토글의 현재 값(기본 true)
 * purge.autoDeleteEnabled = false            // 토글을 끄면 저장되고, 그 뒤로는 아무 것도 지우지 않는다
 *
 * purge.noteViewed(chapter.url)              // 마지막 페이지까지 봤을 때
 * val purgedTitle = purge.onLeaveChapter(chapter.url)   // 다음 화로 넘어가거나 뷰어를 닫을 때
 * purgedTitle?.let { notify("$it 저장본을 지웠어요") }
 *
 * purge.purgePending()                       // 홈으로 돌아왔을 때 등, 미뤄 둔 화를 정리(지운 제목 목록)
 * ```
 *
 * [onLeaveChapter]·[purgePending]은 [ChapterDownloadStore.deleteChapter]와 마찬가지로 파일을 그 자리에서
 * 지운다(한 화는 이미지 몇 장이라 짧다). 큰 목록을 한꺼번에 정리할 때는 ui가 IO 스레드에서 부르면 된다.
 */
class ReadPurgeController(
    private val store: ChapterDownloadStore,
    private val prefs: BooleanPrefs,
    private val isProtected: (String) -> Boolean = { false }
) {

    /** 앱에서 쓰는 기본 생성자. 스위치는 [SharedBooleanPrefs]("kkabi_reader")에 저장한다. */
    constructor(
        context: Context,
        store: ChapterDownloadStore,
        isProtected: (String) -> Boolean = { false }
    ) : this(store, SharedBooleanPrefs(context), isProtected)

    private val lock = Any()

    /** 끝까지 봤고 아직 벗어나지 않은 화. 지금 보고 있는 화라 [purgePending]도 건드리지 않는다. */
    private val viewed = LinkedHashSet<String>()

    /** 끝까지 보고 벗어났지만 받는 중이라 지우지 못한 화. 다음 기회([purgePending])에 다시 본다. */
    private val deferred = LinkedHashSet<String>()

    /**
     * 저장본을 다 보고 벗어날 때 자동으로 지울지. 기본값은 **켜짐**이고, 값을 넣으면 바로 저장된다.
     * 토글을 그리는 쪽은 이 값을 읽어 스위치 상태로 쓰고, 바꿀 때 그대로 넣으면 된다.
     *
     * 끄면 그때까지 모아 둔 읽음 표시도 함께 버린다(끄기 전에 보던 화가 나중에 지워지지 않게).
     */
    var autoDeleteEnabled: Boolean
        get() = prefs.autoDelete ?: DEFAULT_AUTO_DELETE
        set(value) {
            if (prefs.autoDelete != value) prefs.autoDelete = value
            if (!value) clearViewed()
        }

    /** 끝까지 봤다고 표시된 화 주소들(아직 보고 있는 화 + 미뤄 둔 화, 읽기용 사본). */
    val viewedChapters: Set<String>
        get() = synchronized(lock) { LinkedHashSet(viewed + deferred) }

    /** [url]이 "끝까지 봤다"로 표시돼 있는지. */
    fun isViewed(url: String): Boolean {
        val key = url.trim()
        if (key.isEmpty()) return false
        return synchronized(lock) { key in viewed || key in deferred }
    }

    /**
     * [url]의 화를 끝까지 봤다고 표시한다. 뷰어가 마지막 페이지에 닿았을 때 부른다.
     *
     * 저장본이 아니어도 표시는 해 둔다. 보던 중에 저장이 끝나는 화(묶음 저장 직후 등)도
     * 벗어날 때 저장본이면 정리되게 하기 위해서다. 실제로 지울지는 [onLeaveChapter]가 다시 판단한다.
     */
    fun noteViewed(url: String) {
        val key = url.trim()
        if (key.isEmpty()) return
        synchronized(lock) {
            // 미뤄 뒀던 화를 다시 열어 보는 중이면, 벗어나기 전까지는 정리 대상에서 뺀다.
            deferred.remove(key)
            viewed.add(key)
            // 화를 벗어나지 않은 채로 계속 읽기만 해도 무한정 쌓이지 않게 오래된 것부터 잊는다.
            trim(viewed)
        }
    }

    /**
     * [url]의 화를 벗어난다(다음 화로 넘어가거나 뷰어를 닫을 때). 그 화가 저장본이고
     * 끝까지 봤으며 보호 대상이 아니면 지우고, **지운 회차 제목**을 돌려준다(안내 문구용).
     * 지우지 않았으면 null.
     *
     * [url]이 null이거나 비어 있으면 아무 것도 지우지 않는다(열려 있던 화가 없는 경우).
     * 받는 중이라 미룬 화는 따로 기억해 [purgePending]에서 다시 시도한다.
     */
    fun onLeaveChapter(url: String?): String? {
        val key = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (!autoDeleteEnabled) {
            // 사용자가 자동 삭제를 껐다. 지금 화는 두고, 표시도 버려 나중에 켰을 때 지워지지 않게 한다.
            forget(key)
            return null
        }
        // 끝까지 보지 않은 화는 아무 것도 하지 않는다(미뤄 둔 화를 다시 열었다가 그냥 나간 경우도 그대로 둔다).
        val wasViewed = synchronized(lock) { viewed.remove(key) }
        if (!wasViewed) return null
        return purgeOrDefer(key)
    }

    /**
     * 지난번에 미뤄 둔 화(벗어날 때 받는 중이라 지우지 못한 화)를 다시 정리한다.
     * 홈으로 돌아왔을 때나 저장이 끝난 뒤처럼, 지금 지울 수 있는지 다시 볼 만한 시점에 부른다.
     * 아직 보고 있는 화(끝까지 봤지만 벗어나지 않은 화)는 건드리지 않는다.
     *
     * @return 이번에 지운 회차 제목들(지운 순서대로). 지운 것이 없으면 빈 목록.
     */
    fun purgePending(): List<String> {
        if (!autoDeleteEnabled) return emptyList()
        val candidates = synchronized(lock) { deferred.toList() }
        val purged = ArrayList<String>(candidates.size)
        for (candidate in candidates) {
            synchronized(lock) { deferred.remove(candidate) }
            purgeOrDefer(candidate)?.let { purged.add(it) }
        }
        return purged
    }

    /** 읽음 표시(아직 보고 있는 화 + 미뤄 둔 화)를 모두 지운다. */
    fun clearViewed() {
        synchronized(lock) {
            viewed.clear()
            deferred.clear()
        }
    }

    // ---------------------------------------------------------------- 내부

    /**
     * 조건이 다 맞으면 그 화를 지우고 제목을 돌려준다. 아니면 null.
     * 받는 중인 화만 "나중에 다시"([deferred]에 남김)이고, 그 밖의 경우는 표시를 버린다.
     */
    private fun purgeOrDefer(url: String): String? {
        val key = url.trim()
        if (key.isEmpty()) return null

        // 받는 중인 화는 지우지 않는다. 저장이 끝난 뒤 다음 기회(purgePending)에 다시 본다.
        if (store.states.value[key] is DownloadState.Downloading) {
            synchronized(lock) {
                deferred.add(key)
                trim(deferred)
            }
            return null
        }

        if (!store.isDownloaded(key)) {
            // 저장본이 아니다(네트워크로 본 화, 저장 실패·취소한 화). 지울 것이 없으니 표시도 버린다.
            forget(key)
            return null
        }
        if (isProtected(key)) {
            // 즐겨찾기 등 남겨야 할 화. 지금 지우지 않고 표시도 버려, 나중에 보호가 풀려도 지워지지 않게 한다.
            forget(key)
            return null
        }

        // 지우면 meta.json이 사라지므로 제목을 먼저 읽어 둔다.
        val title = titleOf(key)
        store.deleteChapter(key)
        forget(key)
        return title.ifBlank { key }
    }

    /** 저장본의 제목. 목록([ChapterDownloadStore.downloadedList])을 먼저 보고, 없으면 meta.json을 읽는다. */
    private fun titleOf(url: String): String {
        val listed = store.downloadedList.value.firstOrNull { it.url.trim() == url }?.title
        if (!listed.isNullOrBlank()) return listed
        return runCatching { store.loadDownloadedChapter(url)?.title }.getOrNull()?.takeIf { it.isNotBlank() } ?: url
    }

    private fun forget(url: String) {
        synchronized(lock) {
            viewed.remove(url)
            deferred.remove(url)
        }
    }

    /** [set]이 [MAX_VIEWED]개를 넘으면 오래된 것부터 잊는다(잠금을 잡은 채 부른다). */
    private fun trim(set: LinkedHashSet<String>) {
        while (set.size > MAX_VIEWED) {
            val first = set.firstOrNull() ?: break
            set.remove(first)
        }
    }

    companion object {
        /** 자동 삭제의 기본값. 사용자가 "받고 보고 나면 지워지게" 했으므로 켜진 채로 시작한다. */
        const val DEFAULT_AUTO_DELETE = true

        /** 읽음 표시를 기억하는 최대 화 수. 벗어나면 지워지므로 보통은 몇 개 안 남는다. */
        private const val MAX_VIEWED = 32
    }
}
