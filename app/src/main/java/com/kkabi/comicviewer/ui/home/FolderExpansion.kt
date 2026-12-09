package com.kkabi.comicviewer.ui.home

/**
 * 홈 "저장됨" 탭의 작품 폴더 펼침 상태.
 *
 * 예전에는 `remember(folders.size)`로 상태 맵을 새로 만들어, 화를 하나 더 저장하는 등 목록이 바뀌면
 * 펼쳐 둔 폴더가 전부 접혔다. 지금은 **작품 키(folder.key)만** 모아 두고, 목록이 바뀌어도 그 키가
 * 남아 있으면 그대로 펼쳐 둔다. 상태를 계산하는 부분만 여기에 모아 JVM 유닛 테스트로 고정한다
 * ([FolderExpansionTest]).
 */
object FolderExpansion {

    fun isOpen(openKeys: Set<String>, key: String): Boolean = key in openKeys

    /** 한 폴더를 펼치거나 접는다. 다른 폴더의 상태는 건드리지 않는다. */
    fun toggle(openKeys: Set<String>, key: String): Set<String> =
        if (key in openKeys) openKeys - key else openKeys + key

    fun open(openKeys: Set<String>, key: String): Set<String> = openKeys + key

    fun close(openKeys: Set<String>, key: String): Set<String> = openKeys - key

    /**
     * 목록이 처음 도착했을 때 한 번만 부른다.
     *
     * 이미 펼친 폴더가 있거나(사용자가 만진 상태) 이미 한 번 정했으면([seeded]) 그대로 둔다.
     * 처음이고 폴더가 하나뿐이면 그 폴더를 펼쳐, 한 편만 보고 있을 때 바로 보이게 한다.
     */
    fun seed(
        openKeys: Set<String>,
        folderKeys: List<String>,
        seeded: Boolean,
        expandSingle: Boolean = true
    ): Set<String> {
        if (seeded || openKeys.isNotEmpty() || !expandSingle) return openKeys
        val only = folderKeys.singleOrNull() ?: return openKeys
        return setOf(only)
    }

    /** 목록에서 사라진 폴더의 키를 버린다(다시 나타나도 자동으로 펼쳐지지 않게). */
    fun prune(openKeys: Set<String>, folderKeys: List<String>): Set<String> {
        if (openKeys.isEmpty()) return openKeys
        val alive = folderKeys.toSet()
        return openKeys.filterTo(LinkedHashSet()) { it in alive }
    }

    /** 저장용 목록. 순서가 흔들리지 않도록 정렬한다. */
    fun toList(openKeys: Set<String>): List<String> = openKeys.sorted()

    /** 저장해 둔 목록을 다시 집합으로. 빈 값은 버린다. */
    fun fromList(saved: List<String>): Set<String> =
        saved.filterTo(LinkedHashSet()) { it.isNotBlank() }
}
