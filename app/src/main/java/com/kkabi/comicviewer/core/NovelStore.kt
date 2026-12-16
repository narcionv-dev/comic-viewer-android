package com.kkabi.comicviewer.core

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

/**
 * 웹소설 화를 작품별 폴더에 저장해 두고, 나중에 인터넷 없이 열거나 `.txt`로 내보낸다.
 *
 * 저장 위치는 `filesDir/novels/` 아래라서 별도 저장소 권한이 필요 없고, 앱을 지우면 같이 지워진다.
 * 만화 쪽 [ChapterDownloadStore]의 `downloaded_chapters/`와는 겹치지 않는다.
 *
 * ```
 * novels/
 *   novelpia.com_novel_1234/          ← 작품별 폴더(seriesKey)
 *     _series.json                    ← 작품명·최근 저장 시각(+ 회차 목록 캐시)
 *     3f2a91c0d47b8e15.json           ← 화 하나(제목·이전/다음 화·본문 문단)
 *     a1b2c3d4e5f60718.json
 * ```
 *
 * `_series.json`에는 사이트가 회차 목록을 따로 주는 경우(마루마루처럼 100건씩 페이지로 받는 곳) 그 목록을
 * `episodes`(회차 번호 → 사이트 회차 id)로 함께 남긴다. 다음 실행에서 목록을 다시 받지 않으려는 것이다
 * ([saveEpisodeIndex]·[episodeIndex]). 화 파일마다 같은 목록을 되풀이하지 않으려고 작품 정보에만 둔다.
 *
 * `seriesKey`는 화 주소의 정규화된 접두(호스트 + 작품을 가리키는 경로 조각, 필요하면 작품 번호 쿼리)를
 * 파일 이름으로 쓸 수 있게 바꾼 값이다. 같은 작품의 화들은 주소가 달라도 같은 폴더에 모인다.
 * 예: `https://novelpia.com/novel/1234/5678` → `novelpia.com_novel_1234`.
 *
 * 저장은 `{해시}.json.part-{작업번호}` 임시 파일에 다 쓴 뒤 rename 하므로, 중간에 앱이 죽어도
 * 반쯤 쓴 파일이 저장본으로 보이지 않는다. 읽다가 깨진 JSON은 건너뛴다(목록에서도 빠진다).
 *
 * 저장된 작품 목록은 [library]로 구독한다(StateFlow). Compose에서는 `collectAsState()`로 그대로 쓴다.
 * 폴더를 읽는 일은 [Dispatchers.IO]에서 하고, [library] 값 갱신은 함수가 끝나기 전에 반영된다.
 *
 * ```kotlin
 * val novels = NovelStore(context)
 * val extractor = NovelExtractor()
 * val chapter = withContext(Dispatchers.IO) { extractor.extract(url) }
 * novels.saveChapter(chapter)
 * novels.library.collectAsState()                 // 작품 폴더 목록
 * val text = withContext(Dispatchers.IO) { novels.seriesText(series.key) }   // .txt 본문
 * ```
 *
 * 테스트나 다른 저장 위치가 필요하면 [File]을 받는 생성자를 쓴다(안드로이드 API를 타지 않는다).
 */
class NovelStore(private val rootDir: File) {

    /** 앱 내부 저장소(`filesDir/novels`)를 쓰는 기본 생성자. */
    constructor(context: Context) : this(File(context.filesDir, DIR_NAME))

    private val writeLock = Mutex()

    private val _library = MutableStateFlow<List<NovelSeries>>(emptyList())

    /** 저장해 둔 작품 폴더 목록(최근에 저장한 작품부터). 디스크를 읽어 채운다. */
    val library: StateFlow<List<NovelSeries>> = _library.asStateFlow()

    init {
        refreshLibrary()
    }

    // ---------------------------------------------------------------- 저장·읽기

    /**
     * [chapter]를 작품 폴더에 저장한다. 같은 주소의 화가 있으면 덮어쓴다.
     *
     * 네트워크를 타지 않고 파일만 쓰지만 디스크 작업이므로 IO 스레드에서 부른다(이 함수가 알아서 옮긴다).
     *
     * @return 저장했으면 true, 주소가 비었거나 파일을 쓰지 못했으면 false.
     */
    suspend fun saveChapter(chapter: NovelChapter): Boolean = withContext(Dispatchers.IO) {
        writeLock.withLock {
            val saved = runCatching { writeChapter(chapter) }.isSuccess
            if (saved) refreshLibrary()
            saved
        }
    }

    /**
     * 저장해 둔 화를 돌려준다. 저장된 것이 없거나 파일이 깨졌으면 null.
     *
     * 오프라인 열람에 쓴다. 네트워크는 타지 않는다.
     */
    suspend fun loadChapter(url: String): NovelChapter? = withContext(Dispatchers.IO) {
        val key = url.trim()
        if (key.isEmpty()) return@withContext null
        readStored(chapterFile(seriesKeyOf(key), key))?.chapter
    }

    /** [url]의 화가 저장돼 있는지. */
    suspend fun isSaved(url: String): Boolean = withContext(Dispatchers.IO) {
        val key = url.trim()
        key.isNotEmpty() && chapterFile(seriesKeyOf(key), key).isFile
    }

    /**
     * 화 하나를 지운다. 그 화가 마지막이면 빈 작품 폴더도 함께 지운다.
     *
     * @param seriesKey [library]의 [NovelSeries.key] (또는 [seriesKeyOf]로 만든 값).
     */
    suspend fun deleteChapter(seriesKey: String, url: String) = withContext(Dispatchers.IO) {
        writeLock.withLock {
            val key = url.trim()
            val dir = File(rootDir, safeFolder(seriesKey))
            if (key.isNotEmpty()) chapterFile(dir.name, key).delete()
            if (dir.isDirectory && countChapters(dir) == 0) dir.deleteRecursively()
            refreshLibrary()
        }
    }

    /** 작품 폴더를 통째로 지운다. */
    suspend fun deleteSeries(seriesKey: String) = withContext(Dispatchers.IO) {
        writeLock.withLock {
            val dir = File(rootDir, safeFolder(seriesKey))
            if (dir.exists()) dir.deleteRecursively()
            refreshLibrary()
        }
    }

    // ---------------------------------------------------------------- 회차 목록 캐시

    /**
     * 작품 정보(`_series.json`)에 남긴 회차 목록(회차 번호 → 사이트 회차 id). 없으면 빈 맵.
     *
     * 사이트가 회차 목록을 따로 주는 곳(마루마루)에서 다음 화를 알기 위해 매번 목록을 받지 않게 쓴다.
     */
    suspend fun episodeIndex(seriesKey: String): Map<Int, String> = withContext(Dispatchers.IO) {
        readSeriesEpisodes(File(File(rootDir, safeFolder(seriesKey)), SERIES_META_NAME))
    }

    /**
     * 회차 목록을 작품 정보(`_series.json`)에 남긴다. 이미 있는 항목은 덮어쓰고, 없던 항목은 더한다.
     *
     * 같은 목록이 이미 있으면 파일을 쓰지 않는다(묶음 저장에서 화마다 다시 쓰지 않게).
     * 작품 폴더가 아직 없으면 만든다(화를 저장하기 전에 열기만 해도 목록은 남겨 둔다).
     *
     * @return 실제로 바뀐 것이 있어 썼으면 true.
     */
    suspend fun saveEpisodeIndex(seriesKey: String, episodes: Map<Int, String>): Boolean =
        withContext(Dispatchers.IO) {
            writeLock.withLock {
                if (episodes.isEmpty()) return@withLock false
                val dir = File(rootDir, safeFolder(seriesKey))
                val file = File(dir, SERIES_META_NAME)
                val existing = readSeriesEpisodes(file)
                val merged = java.util.TreeMap<Int, String>(existing)
                var changed = false
                for ((number, id) in episodes) {
                    val value = id.trim()
                    if (number <= 0 || value.isEmpty()) continue
                    if (merged.put(number, value) != value) changed = true
                }
                if (!changed && file.isFile) return@withLock false
                if (merged.isEmpty()) return@withLock false
                if (!dir.isDirectory && !dir.mkdirs()) return@withLock false
                val previous = readSeriesMeta(file)
                val savedAt = (previous?.get("savedAtMillis") as? Number)?.toLong() ?: System.currentTimeMillis()
                writeSeriesMeta(file, seriesKey, readSeriesTitle(file), savedAt, merged)
                true
            }
        }

    // ---------------------------------------------------------------- .txt 본문

    /**
     * 저장된 화를 회차 순서대로 이어 붙인 `.txt` 본문을 만든다.
     *
     * 형식(줄바꿈은 모두 `\r\n`):
     * ```
     * 작품명
     *
     * --- 1화 제목 ---
     *
     * 첫 문단
     *
     * 둘째 문단
     *
     * --- 2화 제목 ---
     *
     * ...
     * ```
     *
     * [includeTitle]이 false면 맨 위의 작품명 줄을 뺀다(작품명을 파일 이름에 쓰는 경우).
     * 파일을 읽는 함수라 IO 스레드에서 부른다. 저장된 화가 없으면 빈 문자열.
     */
    fun seriesText(seriesKey: String, includeTitle: Boolean = true): String {
        val dir = File(rootDir, safeFolder(seriesKey))
        val stored = readAllChapters(dir)
        if (stored.isEmpty()) return ""
        val title = seriesTitleOf(dir, stored)
        val ordered = orderChapters(stored)
        return NovelText.build(title, ordered.map { it.chapter }, includeTitle)
    }

    /**
     * 저장된 화의 본문 목록(회차 순서). 공유 내보내기(EPUB·TXT)가 회차별 문단을 쓰는 데 쓴다.
     * 저장된 화가 없으면 빈 목록.
     */
    fun seriesChapters(seriesKey: String): List<NovelChapter> {
        val dir = File(rootDir, safeFolder(seriesKey))
        return orderChapters(readAllChapters(dir)).map { it.chapter }
    }

    /** 작품명: `_series.json` → 화에 적힌 작품명 → 제목·주소로 짐작. 저장된 화가 없으면 폴더 이름. */
    fun seriesTitle(seriesKey: String): String {
        val dir = File(rootDir, safeFolder(seriesKey))
        return seriesTitleOf(dir, readAllChapters(dir))
    }

    /** 저장된 화 목록(회차 순서). 없으면 빈 목록. */
    fun chapters(seriesKey: String): List<NovelChapterSummary> {
        val dir = File(rootDir, safeFolder(seriesKey))
        return orderChapters(readAllChapters(dir)).map { it.summary() }
    }

    // ---------------------------------------------------------------- 내부: 쓰기

    private fun writeChapter(chapter: NovelChapter) {
        val url = chapter.url.trim()
        if (url.isEmpty()) throw IOException("화 주소가 없어요.")
        val seriesKey = seriesKeyOf(url)
        val dir = File(rootDir, seriesKey)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("저장 폴더를 만들지 못했어요.")

        val savedAt = System.currentTimeMillis()
        val target = File(dir, chapterFileName(url))
        val json = chapterJson(chapter, seriesKey, savedAt)
        val temp = File(dir, target.name + ".part-" + UUID.randomUUID().toString().take(8))
        try {
            temp.writeText(json, Charsets.UTF_8)
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } finally {
            if (temp.exists()) temp.delete()
        }

        val metaFile = File(dir, SERIES_META_NAME)
        val previousMeta = readSeriesMeta(metaFile)
        val existingTitle = (previousMeta?.get("title") as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val newTitle = chapter.seriesTitle?.trim()?.takeIf { it.isNotEmpty() }
        val title = newTitle ?: existingTitle ?: novelSeriesTitle(chapter.title, url, chapter.seriesTitle)
        if (title.isNotBlank() && (title != existingTitle || !metaFile.isFile)) {
            writeSeriesMeta(metaFile, seriesKey, title, savedAt, readSeriesEpisodes(metaFile))
        }
    }

    /**
     * 작품 정보 파일을 쓴다. [title]이 null이면 작품명 줄을 넣지 않는다(회차 목록만 먼저 남길 때).
     * [episodes]가 비어 있으면 `episodes` 키 자체를 쓰지 않는다(예전 형식 그대로).
     */
    private fun writeSeriesMeta(
        file: File,
        key: String,
        title: String?,
        savedAt: Long,
        episodes: Map<Int, String>
    ) {
        val json = buildString {
            append("{\n")
            append("  \"version\": ").append(SERIES_META_VERSION).append(",\n")
            append("  \"key\": ").append(NovelJson.quote(key)).append(",\n")
            if (!title.isNullOrBlank()) {
                append("  \"title\": ").append(NovelJson.quote(title)).append(",\n")
            }
            if (episodes.isNotEmpty()) {
                val entries = episodes.entries.sortedBy { it.key }
                    .joinToString(", ") { "${NovelJson.quote(it.key.toString())}: ${NovelJson.quote(it.value)}" }
                append("  \"episodes\": {").append(entries).append("},\n")
            }
            append("  \"savedAtMillis\": ").append(savedAt).append("\n")
            append("}\n")
        }
        val temp = File(file.parentFile, file.name + ".part-" + UUID.randomUUID().toString().take(8))
        try {
            temp.writeText(json, Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
        } finally {
            if (temp.exists()) temp.delete()
        }
    }

    /** 화 하나를 JSON으로 쓴다. 본문 문단은 배열로 담는다. */
    private fun chapterJson(chapter: NovelChapter, seriesKey: String, savedAt: Long): String = buildString {
        append("{\n")
        append("  \"version\": ").append(CHAPTER_JSON_VERSION).append(",\n")
        append("  \"url\": ").append(NovelJson.quote(chapter.url)).append(",\n")
        append("  \"title\": ").append(NovelJson.quote(chapter.title)).append(",\n")
        append("  \"prevUrl\": ").append(NovelJson.quoteOrNull(chapter.prevUrl)).append(",\n")
        append("  \"nextUrl\": ").append(NovelJson.quoteOrNull(chapter.nextUrl)).append(",\n")
        append("  \"seriesTitle\": ").append(NovelJson.quoteOrNull(chapter.seriesTitle)).append(",\n")
        append("  \"seriesKey\": ").append(NovelJson.quote(seriesKey)).append(",\n")
        append("  \"savedAtMillis\": ").append(savedAt).append(",\n")
        append("  \"paragraphs\": ").append(NovelJson.quoteList(chapter.paragraphs)).append("\n")
        append("}\n")
    }

    // ---------------------------------------------------------------- 내부: 읽기

    /** 화 파일 하나를 읽는다. 없거나 깨졌으면 null. */
    private fun readStored(file: File): StoredChapter? {
        if (!file.isFile) return null
        return runCatching {
            val root = NovelJson.parse(file.readText(Charsets.UTF_8)) as? Map<*, *> ?: return@runCatching null
            val url = (root["url"] as? String)?.trim().orEmpty()
            if (url.isEmpty()) return@runCatching null
            val paragraphs = (root["paragraphs"] as? List<*>).orEmpty()
                .mapNotNull { (it as? String)?.takeIf { line -> line.isNotBlank() } }
            val chapter = NovelChapter(
                title = (root["title"] as? String).orEmpty(),
                url = url,
                prevUrl = (root["prevUrl"] as? String)?.takeIf { it.isNotBlank() },
                nextUrl = (root["nextUrl"] as? String)?.takeIf { it.isNotBlank() },
                seriesTitle = (root["seriesTitle"] as? String)?.takeIf { it.isNotBlank() },
                paragraphs = paragraphs
            )
            StoredChapter(
                chapter = chapter,
                savedAtMillis = (root["savedAtMillis"] as? Number)?.toLong() ?: file.lastModified(),
                seriesKey = (root["seriesKey"] as? String)?.takeIf { it.isNotBlank() } ?: file.parentFile?.name.orEmpty()
            )
        }.getOrNull()
    }

    private fun readAllChapters(dir: File): List<StoredChapter> {
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".json") && it.name != SERIES_META_NAME }
            .mapNotNull { readStored(it) }
    }

    /** 작품 정보 파일을 읽는다. 없거나 깨졌으면 null. */
    private fun readSeriesMeta(file: File): Map<*, *>? {
        if (!file.isFile) return null
        return runCatching { NovelJson.parse(file.readText(Charsets.UTF_8)) as? Map<*, *> }.getOrNull()
    }

    private fun readSeriesTitle(file: File): String? =
        (readSeriesMeta(file)?.get("title") as? String)?.trim()?.takeIf { it.isNotEmpty() }

    /** 작품 정보의 `episodes`(회차 번호 → 회차 id). 없거나 깨진 항목은 건너뛴다. */
    private fun readSeriesEpisodes(file: File): Map<Int, String> {
        val root = readSeriesMeta(file) ?: return emptyMap()
        val raw = root["episodes"] as? Map<*, *> ?: return emptyMap()
        val episodes = java.util.TreeMap<Int, String>()
        for ((key, value) in raw) {
            val number = (key as? String)?.trim()?.toIntOrNull() ?: (key as? Number)?.toInt() ?: continue
            val id = (value as? String)?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (number <= 0) continue
            episodes[number] = id
        }
        return episodes
    }

    /** 디스크를 다시 훑어 [library]를 채운다. */
    private fun refreshLibrary() {
        val series = runCatching {
            if (!rootDir.isDirectory) return@runCatching emptyList<NovelSeries>()
            rootDir.listFiles().orEmpty()
                .filter { it.isDirectory && !it.name.startsWith(".") }
                .mapNotNull { dir ->
                    val stored = readAllChapters(dir)
                    if (stored.isEmpty()) return@mapNotNull null
                    NovelSeries(
                        key = dir.name,
                        title = seriesTitleOf(dir, stored),
                        chapters = orderChapters(stored).map { it.summary() },
                        lastSavedAtMillis = stored.maxOf { it.savedAtMillis }
                    )
                }
                .sortedByDescending { it.lastSavedAtMillis }
        }.getOrDefault(emptyList())
        _library.value = series
    }

    /** 작품명: `_series.json` → 화에 적힌 작품명 → 제목·주소로 짐작. */
    private fun seriesTitleOf(dir: File, stored: List<StoredChapter>): String {
        readSeriesTitle(File(dir, SERIES_META_NAME))?.let { return it }
        stored.firstNotNullOfOrNull { it.chapter.seriesTitle?.takeIf { title -> title.isNotBlank() } }
            ?.let { return it }
        val first = stored.minByOrNull { it.savedAtMillis }?.chapter
        if (first != null) return novelSeriesTitle(first.title, first.url, first.seriesTitle)
        return dir.name
    }

    /**
     * 회차 순서로 정렬한다.
     *
     * 1. 모든 화의 회차 번호가 서로 다르면 번호순(같으면 저장 순).
     * 2. 아니면 다음 화 링크를 따라 이어 보고, 남은 화는 번호·저장 순으로 뒤에 붙인다.
     */
    private fun orderChapters(stored: List<StoredChapter>): List<StoredChapter> {
        if (stored.size <= 1) return stored
        val numbers = stored.map { it.number }
        if (numbers.all { it != null } && numbers.distinct().size == numbers.size) {
            return stored.sortedWith(compareBy({ it.number }, { it.savedAtMillis }))
        }
        val byUrl = stored.associateBy { it.chapter.url }
        val referenced = stored.mapNotNull { it.chapter.nextUrl }.filter { byUrl.containsKey(it) }.toSet()
        var cursor = stored.firstOrNull { it.chapter.url !in referenced }
        val ordered = ArrayList<StoredChapter>(stored.size)
        val seen = HashSet<String>()

        while (cursor != null) {
            if (!seen.add(cursor.chapter.url)) break
            ordered.add(cursor)
            cursor = cursor.chapter.nextUrl?.let { byUrl[it] }
        }
        if (ordered.size < stored.size) {
            val rest = stored.filter { it.chapter.url !in seen }
                .sortedWith(compareBy({ it.number }, { it.savedAtMillis }))
            ordered.addAll(rest)
        }
        return ordered
    }

    private fun countChapters(dir: File): Int = readAllChapters(dir).size

    private fun chapterFile(seriesKey: String, url: String): File =
        File(File(rootDir, safeFolder(seriesKey)), chapterFileName(url))

    private fun chapterFileName(url: String): String = hashPrefix(url) + ".json"

    private fun hashPrefix(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.trim().toByteArray(Charsets.UTF_8))
        val hex = StringBuilder(digest.size * 2)
        for (byte in digest) hex.append("%02x".format(byte.toInt() and 0xFF))
        return hex.substring(0, HASH_CHARS)
    }

    /** 저장 파일 하나. [number]는 제목에서 뽑은 회차 번호다. */
    private data class StoredChapter(
        val chapter: NovelChapter,
        val savedAtMillis: Long,
        val seriesKey: String
    ) {
        val number: Int? get() = SeriesInfo.chapterNumber(chapter.title)

        fun summary(): NovelChapterSummary = NovelChapterSummary(
            url = chapter.url,
            title = chapter.title,
            paragraphCount = chapter.paragraphCount,
            charCount = chapter.charCount,
            savedAtMillis = savedAtMillis,
            number = number
        )
    }

    companion object {
        /** 앱 내부 저장소에서 소설 저장본을 두는 폴더 이름. */
        const val DIR_NAME = "novels"

        /** 작품 폴더 안의 작품 정보 파일 이름. 화 파일 이름(해시)과 겹치지 않게 밑줄로 시작한다. */
        const val SERIES_META_NAME = "_series.json"

        /** 작품 정보를 찾지 못했을 때 묶을 폴더 이름. */
        const val UNKNOWN_SERIES = "기타"

        /** txt 줄바꿈. */
        const val CRLF = "\r\n"

        private const val CHAPTER_JSON_VERSION = 1
        private const val SERIES_META_VERSION = 1

        /** 해시에서 파일 이름으로 쓰는 앞자리 수(64비트라 겹치지 않는다). */
        private const val HASH_CHARS = 16

        /** 폴더 이름 길이 상한(모바일 파일 시스템의 이름 길이 제한 안쪽). */
        private const val MAX_KEY_CHARS = 80

        /** 경로 조각이 회차 번호인지 보는 규칙(`5678`, `ep12`, `ch-3`, `12화`). */
        private val EPISODE_SEGMENT = Regex(
            """(?:(?:ep|episode|chapter|ch|no|part|vol)\.?[-_]?)?\d{1,12}\s*(?:화|회|話)?$""",
            RegexOption.IGNORE_CASE
        )

        /** 작품 번호가 쿼리로 오는 사이트의 값 이름들. 폴더를 나누는 데 쓴다. */
        private val ID_QUERY_NAMES = setOf(
            "productno", "novelid", "seriesid", "contentid", "bookid", "titleid", "id", "no", "num", "idx"
        )

        /**
         * 화 주소에서 작품을 구분하는 폴더 이름(seriesKey)을 만든다.
         *
         * - 호스트(앞의 `www.`는 뗀다) + 작품을 가리키는 경로 조각.
         * - 끝에 붙은 회차 번호 조각은 뗀다. 앞에 다른 번호(작품 번호)가 있거나, 바로 앞이 글자 제목이면
         *   회차 번호로 본다.
         *   `https://novelpia.com/novel/1234/5678` → `novelpia.com_novel_1234`
         *   `https://site.com/novel/my-story/ep1` → `site.com_novel_my-story`
         *   `https://site.com/viewer/5678` → `site.com_viewer_5678`(작품 번호를 알 수 없어 화마다 나뉜다)
         * - 작품 번호가 쿼리로 오면 그 값을 덧붙인다(`series.naver.com_novel_detail.series_productno-123`).
         * - 파일 이름에 쓸 수 없는 글자는 `_`로 바꾸고, 한글처럼 파일 이름으로 남길 수 없는 글자가 있으면
         *   주소 해시를 덧붙여 서로 다른 작품이 한 폴더에 섞이지 않게 한다.
         */
        fun seriesKeyOf(url: String): String {
            val raw = url.trim()
            if (raw.isEmpty()) return UNKNOWN_SERIES
            val parsed = raw.toHttpUrlOrNull() ?: return safeFolder(raw.substringBefore('?').substringBefore('#'))
            val host = parsed.host.lowercase().removePrefix("www.")
            val segments = parsed.pathSegments.filter { it.isNotEmpty() }.toMutableList()

            // 끝의 회차 표시를 떼어 낸다. 회차 하나만 있는 주소(`/viewer/5678`)는 그대로 둔다.
            while (segments.size >= 3) {
                val last = segments.last()
                val earlierEpisode = segments.dropLast(1).any { EPISODE_SEGMENT.matches(it) }
                if (EPISODE_SEGMENT.matches(last)) {
                    val precededByTitle = !EPISODE_SEGMENT.matches(segments[segments.size - 2])
                    if (!earlierEpisode && !precededByTitle) break
                    segments.removeAt(segments.size - 1)
                    continue
                }
                // `/novel/1234/prologue`처럼 작품 번호 뒤에 글자 회차 이름이 붙은 경우.
                if (!earlierEpisode) break
                segments.removeAt(segments.size - 1)
            }

            val path = segments.joinToString("/")
            val queryPart = ID_QUERY_NAMES
                .let { names -> parsed.queryParameterNames.firstOrNull { it.lowercase() in names } }
                ?.let { actual ->
                    val value = parsed.queryParameter(actual)?.trim().orEmpty()
                    if (value.isNotEmpty() && value.length <= 32) "${actual.lowercase()}-$value" else null
                }
            val base = listOf(host, path, queryPart.orEmpty()).filter { it.isNotEmpty() }.joinToString("/")
            val safe = safeFolder(base)
            if (safe.isBlank()) return UNKNOWN_SERIES
            // 한글·기호가 섞인 주소는 `_`로 뭉개져 서로 같은 이름이 될 수 있다. 그때는 해시를 덧붙인다.
            val asciiOnly = base.all { it.code < 128 }
            if (asciiOnly) return safe
            return safe.take(MAX_KEY_CHARS - 9).trimEnd('_', '.', '-') + "_" + shortHash(base)
        }

        /** 짧은 해시(8자). 폴더 이름이 겹치지 않게 덧붙이는 데 쓴다. */
        private fun shortHash(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            val hex = StringBuilder(digest.size * 2)
            for (byte in digest) hex.append("%02x".format(byte.toInt() and 0xFF))
            return hex.substring(0, 8)
        }

        /** 파일·폴더 이름으로 쓸 수 있게 바꾼다. `/`는 `_`가 되고, 너무 길면 해시를 붙여 자른다. */
        internal fun safeFolder(raw: String): String {
            val builder = StringBuilder(raw.length)
            var lastUnderscore = false
            for (c in raw.trim()) {
                val lower = c.lowercaseChar()
                val safe = lower.isLetterOrDigit() || lower == '.' || lower == '-' || lower == '_'
                if (safe) {
                    builder.append(lower)
                    lastUnderscore = false
                } else if (!lastUnderscore) {
                    builder.append('_')
                    lastUnderscore = true
                }
            }
            var name = builder.toString().trim('_', '.', '-')
            if (name.isEmpty()) return ""
            if (name == "." || name == "..") name = "_$name"
            if (name.length > MAX_KEY_CHARS) {
                val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
                val suffix = digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }.take(8)
                name = name.take(MAX_KEY_CHARS - 9).trimEnd('_', '.', '-') + "_" + suffix
            }
            return name
        }
    }
}
