package com.kkabi.comicviewer.core.download

import java.io.File

/** 저장 공간을 알려 주는 통로. 테스트는 가짜 값을, 앱은 기기의 남은 공간을 넣는다. */
fun interface StorageSpaceProbe {

    fun availableBytes(dir: File): Long

    companion object {
        /** 늘 충분한 공간이 있다고 보는 기본값(테스트·단위 검증). */
        val AlwaysAvailable: StorageSpaceProbe = StorageSpaceProbe { Long.MAX_VALUE }

        /** 기기의 `StatFs(rootDir.path).availableBytes`. 실패하면 모른다고 보고 통과시킨다. */
        fun android(): StorageSpaceProbe = StorageSpaceProbe { dir ->
            runCatching { android.os.StatFs(dir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        }
    }
}

/** 저장 공간 부족 정보. 화면은 “약 N MB 필요 · 남은 공간 M MB”를 보여 준다. */
data class StorageShortfallInfo(
    val requiredBytes: Long,
    val availableBytes: Long
) {
    val requiredMb: Long get() = (requiredBytes + MB - 1) / MB
    val availableMb: Long get() = availableBytes / MB

    /** 사용자 문장. */
    fun message(): String = "저장 공간이 부족해요. 약 ${requiredMb}MB 필요 · 남은 공간 ${availableMb}MB"

    private companion object {
        const val MB = 1024L * 1024L
    }
}

/** 저장 공간 검사 결과. */
sealed interface StorageCheck {
    /** 시작해도 된다. */
    data object Enough : StorageCheck

    /** 공간이 모자란다 — 다운로드를 시작하지 않는다. */
    data class Insufficient(val shortfall: StorageShortfallInfo) : StorageCheck
}

/**
 * 다운로드 시작 전에 저장 공간을 확인한다.
 *
 * 충분하지 않으면 [DownloadErrorType.STORAGE_ERROR]로 시작하지 않는다.
 * 이미지 한 장의 크기는 서버·사이트마다 달라서 [bytesPerPageEstimate]를 설정으로 바꿀 수 있게 둔다.
 */
object StorageGuard {

    /** 만화 이미지 한 장의 기본 예상 크기(1.5MB). */
    const val DEFAULT_BYTES_PER_PAGE: Long = 1_500_000L

    /** [pageCount]장을 받는 데 필요할 것으로 보는 바이트 수. */
    fun estimateBytes(pageCount: Int, bytesPerPage: Long = DEFAULT_BYTES_PER_PAGE): Long =
        pageCount.coerceAtLeast(0).toLong() * bytesPerPage.coerceAtLeast(0L)

    /** [requiredBytes]를 받을 공간이 [dir]에 있는지 확인한다. */
    fun check(dir: File, requiredBytes: Long, probe: StorageSpaceProbe = StorageSpaceProbe.AlwaysAvailable): StorageCheck {
        if (requiredBytes <= 0L) return StorageCheck.Enough
        val available = runCatching { probe.availableBytes(dir) }.getOrDefault(Long.MAX_VALUE)
        return if (available >= requiredBytes) {
            StorageCheck.Enough
        } else {
            StorageCheck.Insufficient(StorageShortfallInfo(requiredBytes, available))
        }
    }

    /** 검사에 실패하면 [DownloadErrorType.STORAGE_ERROR]를 만든다. */
    fun errorFor(shortfall: StorageShortfallInfo): DownloadError = DownloadError(
        type = DownloadErrorType.STORAGE_ERROR,
        retryable = false,
        userMessage = shortfall.message(),
        detail = "storage shortfall required=${shortfall.requiredBytes} available=${shortfall.availableBytes}"
    )
}
