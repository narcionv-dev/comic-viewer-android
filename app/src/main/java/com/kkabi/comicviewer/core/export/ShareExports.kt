package com.kkabi.comicviewer.core.export

import java.io.File

/** 소설을 공유할 때 고르는 형식. */
enum class NovelShareFormat(
    val extension: String,
    val mimeType: String,
    /** 화면(형식 선택창)에 보여 줄 짧은 이름. */
    val label: String
) {
    /** 글자만 있는 텍스트 파일. 어디서나 열린다. */
    TXT(".txt", "text/plain", "TXT"),

    /** 전자책 표준 파일. 리디·교보·애플 책·칼리버에서 목차와 함께 열린다. */
    EPUB(".epub", EpubExporter.MIME_TYPE, "EPUB")
}

/**
 * 공유용 파일을 만들었을 때의 결과.
 *
 * - [Ready]면 화면이 시스템 공유 시트(삼성 Quick Share 포함)를 연다.
 * - [Empty]·[Failed]의 문장은 사용자에게 그대로 보여 줄 수 있는 한국어다(스낵바).
 */
sealed interface ShareExportResult {

    /** 공유할 파일이 준비됐다. [mimeType]을 인텐트 `type`에 그대로 쓴다. */
    data class Ready(val file: File, val mimeType: String) : ShareExportResult

    /** 저장된 회차·이미지가 없어 만들 것이 없다. */
    data class Empty(val message: String) : ShareExportResult

    /** 만들다 실패했다. */
    data class Failed(val message: String) : ShareExportResult
}

/**
 * 공유용 임시 파일을 두는 캐시 폴더(`cacheDir/share_exports/`)를 관리한다.
 *
 * 공유는 인텐트로 다른 앱에 **파일 주소**를 넘기므로 파일이 잠시 남아 있어야 한다. 대신 캐시가
 * 끝없이 쌓이지 않게 새로 만들 때마다 정리한다.
 *
 * - 1시간이 지난 파일은 지운다(이미 공유가 끝났을 시간).
 * - 그래도 12개를 넘으면 오래된 것부터 지운다.
 * - 방금 만들 파일([keep])은 나이와 무관하게 남긴다.
 *
 * ```kotlin
 * val file = ShareExports.newFile(cacheDir, "원피스 (12화).zip")   // 정리까지 함께 한다
 * ```
 */
object ShareExports {

    /** 앱 캐시 폴더 안의 하위 폴더 이름. `FileProvider`의 `file_paths.xml`과 같은 값이어야 한다. */
    const val DIR_NAME = "share_exports"

    /** 이만큼 지난 파일은 지운다(1시간). */
    const val MAX_AGE_MILLIS = 60 * 60 * 1000L

    /** 정리 뒤에 남기는 최대 파일 수. */
    const val MAX_FILES = 12

    /** 캐시 폴더를 만든다(없으면). 실패해도 예외를 던지지 않는다 — 쓰기에서 다시 확인한다. */
    fun dir(cacheDir: File): File {
        val dir = File(cacheDir, DIR_NAME)
        if (!dir.isDirectory) dir.mkdirs()
        return dir
    }

    /**
     * [fileName]으로 새 공유 파일 자리를 만든다. 같은 이름의 옛 파일은 지우고 그 이름을 다시 쓴다
     * (같은 작품을 다시 내보내면 이름이 겹치기 때문이다). 쓰기 전에 오래된 파일을 정리한다.
     */
    fun newFile(cacheDir: File, fileName: String, nowMillis: Long = System.currentTimeMillis()): File {
        val dir = dir(cacheDir)
        val safeName = fileName.trim().ifBlank { ExportNames.FALLBACK_STEM }
        val target = File(dir, safeName)
        clean(dir, nowMillis, keep = target)
        if (target.exists()) runCatching { target.delete() }
        return target
    }

    /**
     * [dir]에서 오래된 공유 파일을 지운다.
     *
     * @param keep 지금 만들 파일(나이와 무관하게 남긴다). 없으면 null.
     */
    fun clean(dir: File, nowMillis: Long, keep: File? = null) {
        if (!dir.isDirectory) return
        val files = dir.listFiles().orEmpty().filter { it.isFile }
        if (files.isEmpty()) return

        val keepPath = keep?.absolutePath
        val survivors = ArrayList<File>(files.size)
        for (file in files) {
            if (file.absolutePath == keepPath) {
                survivors.add(file)
                continue
            }
            val age = nowMillis - file.lastModified()
            if (file.lastModified() > 0L && age > MAX_AGE_MILLIS) {
                runCatching { file.delete() }
            } else {
                survivors.add(file)
            }
        }

        val overflow = survivors.size - MAX_FILES
        if (overflow <= 0) return
        survivors
            .filter { it.absolutePath != keepPath }
            .sortedBy { it.lastModified() }
            .take(overflow)
            .forEach { file -> runCatching { file.delete() } }
    }
}
