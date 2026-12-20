package com.kkabi.comicviewer.core.backup

/**
 * P0-1 전체 백업/복원 엔진의 공개 모델.
 *
 * 백업 파일은 ZIP 컨테이너(`manifest.json` + 데이터 JSON 4개)이고,
 * **화면(`ui/`)은 이 패키지의 [AndroidBackup]·[BackupEngine]만 부르면 된다.**
 * SAF 선택창·미리보기 대화상자·병합/덮어쓰기 선택은 ui가 맡는다.
 *
 * 백업 대상(허용 목록만):
 * - 즐겨찾기·보관함 (`comic_favorites` DataStore: `favorites_json`·`library_json`)
 * - 이어보기 위치·최근 기록 (`reader_positions` DataStore: `pos_*`·`recent_json`)
 * - 뷰어·화면 설정 (`ui_settings` DataStore의 9개 키)
 * - 사이트·API 주소 4개 (`kkabi_api_settings_v1`: `novel_site_origin`·`episode_api_origin`·
 *   `comic_cook_page_origin`·`comic_k_page_origin`)
 *
 * **절대 넣지 않는 것**: Firecrawl 옵션·API 키(`firecrawl_options`·`firecrawl.bin`·AndroidKeyStore 별칭),
 * 로그인 토큰·쿠키, 그 밖의 어떤 키. 허용 목록에 없는 키는 내보내기에서도 복원에서도 건드리지 않는다.
 */
data class BackupCounts(
    val favorites: Int = 0,
    val library: Int = 0,
    val readingPositions: Int = 0,
    val recentChapters: Int = 0,
    val uiSettings: Int = 0,
    val apiUrls: Int = 0
) {
    val total: Int
        get() = favorites + library + readingPositions + recentChapters + uiSettings + apiUrls
}

/** 복원 방식. [MERGE]는 기존 데이터를 남기고 백업 항목을 더하거나 같은 항목을 갱신한다. */
enum class RestoreMode {
    /** 기존 데이터 유지 + 백업에 있는 항목 추가·갱신(같은 주소/키는 백업 값으로). */
    MERGE,

    /** 지금 기기 데이터 대신 백업 내용으로 교체(허용 목록 키만). */
    OVERWRITE
}

/**
 * 복원 전에 보여 주는 미리보기.
 *
 * [counts]는 백업 파일 안의 개수, [currentCounts]는 지금 기기에 있는 개수(읽기만 함)다.
 * [inspect]가 이 값을 만든 뒤에야 ui가 병합/덮어쓰기를 물을 수 있고, 그 전에는 저장소를 바꾸지 않는다.
 */
data class BackupPreview(
    val schemaVersion: Int,
    val createdAt: Long,
    val counts: BackupCounts,
    val currentCounts: BackupCounts,
    val warnings: List<String>
) {
    val favoriteCount: Int get() = counts.favorites
    val libraryCount: Int get() = counts.library
    val readingPositionCount: Int get() = counts.readingPositions
    val recentChapterCount: Int get() = counts.recentChapters
    val uiSettingCount: Int get() = counts.uiSettings
    val apiUrlCount: Int get() = counts.apiUrls

    /** 지금 기기에 덮어쓰거나 합칠 데이터가 하나라도 있는지(UI 경고 표시용). */
    val hasCurrentData: Boolean get() = currentCounts.total > 0
}

/**
 * 검증을 통과한 백업 문서. [BackupInspection.Valid]에서 받아 [BackupEngine.restore]에 그대로 넘긴다.
 * 파일을 한 번 더 읽지 않아도 된다.
 */
class BackupDocument internal constructor(
    val schemaVersion: Int,
    val createdAt: Long,
    internal val snapshot: BackupSnapshot,
    val warnings: List<String>
)

/** 백업 파일 검사 결과. [Invalid]일 때는 어떤 저장소도 바뀌지 않았다. */
sealed interface BackupInspection {
    data class Valid(val preview: BackupPreview, val document: BackupDocument) : BackupInspection
    data class Invalid(val error: BackupError) : BackupInspection
}

/** 내보내기 결과. [Success.archive]가 ZIP 바이트다(SAF 출력 스트림에 쓰면 된다). */
sealed interface BackupExportResult {
    class Success(
        val archive: ByteArray,
        val counts: BackupCounts,
        val warnings: List<String>
    ) : BackupExportResult

    data class Failure(val error: BackupError) : BackupExportResult
}

/** 복원 결과. [Failure]면 롤백을 시도해 기존 데이터를 유지한다. */
sealed interface BackupRestoreResult {
    data class Success(
        val mode: RestoreMode,
        val schemaVersion: Int,
        /** 복원 뒤 기기에 남은 개수. */
        val appliedCounts: BackupCounts,
        val warnings: List<String>
    ) : BackupRestoreResult

    data class Failure(val error: BackupError) : BackupRestoreResult
}

/** 백업 오류 원인. 메시지는 사용자에게 그대로 보여 줄 수 있는 한국어다(민감한 값은 담지 않는다). */
enum class BackupErrorCode {
    EMPTY_ARCHIVE,
    INVALID_ZIP,
    LIMIT_EXCEEDED,
    MISSING_MANIFEST,
    INVALID_MANIFEST,
    UNSUPPORTED_SCHEMA_VERSION,
    INVALID_SCHEMA_VERSION,
    MISSING_FILE,
    UNEXPECTED_FILE,
    CHECKSUM_MISMATCH,
    INVALID_JSON,
    INVALID_CONTENT,
    INVALID_URL,
    LIVE_READ_FAILED,
    RESTORE_FAILED,
    IO_ERROR
}

data class BackupError(
    val code: BackupErrorCode,
    val message: String,
    val detail: String? = null
)

// ---------------------------------------------------------------- 내부 백업 데이터

/** DataStore Preferences에 담길 수 있는 값(타입 보존). */
internal sealed interface StoredValue {
    data class Str(val value: String) : StoredValue
    data class IntVal(val value: Int) : StoredValue
    data class LongVal(val value: Long) : StoredValue
    data class FloatVal(val value: Float) : StoredValue
    data class DoubleVal(val value: Double) : StoredValue
    data class BoolVal(val value: Boolean) : StoredValue
    data class StringSetVal(val value: Set<String>) : StoredValue
}

internal data class FavoriteEntry(
    val url: String,
    val title: String,
    val addedAt: Long
)

internal data class LibraryEntry(
    val url: String,
    val title: String,
    val addedAt: Long,
    val lastReadAt: Long,
    val finished: Boolean
)

internal data class PositionEntry(
    val key: String,
    val index: Int,
    val total: Int,
    val updatedAt: Long
)

internal data class RecentEntry(
    val url: String,
    val title: String,
    val index: Int,
    val total: Int,
    val updatedAt: Long
)

internal data class FavoritesSection(
    val favorites: List<FavoriteEntry> = emptyList(),
    val library: List<LibraryEntry> = emptyList()
)

internal data class PositionsSection(
    val positions: List<PositionEntry> = emptyList(),
    val recent: List<RecentEntry> = emptyList()
)

internal data class BackupSnapshot(
    val favorites: FavoritesSection = FavoritesSection(),
    val positions: PositionsSection = PositionsSection(),
    val uiSettings: Map<String, StoredValue> = emptyMap(),
    val apiUrls: Map<String, String> = emptyMap()
)

internal fun BackupSnapshot.counts(): BackupCounts = BackupCounts(
    favorites = favorites.favorites.size,
    library = favorites.library.size,
    readingPositions = positions.positions.size,
    recentChapters = positions.recent.size,
    uiSettings = uiSettings.size,
    apiUrls = apiUrls.size
)
