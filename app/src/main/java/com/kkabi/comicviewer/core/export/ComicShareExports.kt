package com.kkabi.comicviewer.core.export

import com.kkabi.comicviewer.core.ChapterDownloadStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 저장해 둔 만화를 ZIP으로 만들어 캐시에 두는 창구(Quick Share 공유용).
 *
 * 화면(ui)은 이 클래스만 부르고 파일·폴더를 직접 다루지 않는다. 저장 위치(`downloaded_chapters`)는
 * [ChapterDownloadStore]가 알고 있으므로, 여기서는 "이 화의 이미지 파일 목록"만 받아 ZIP으로 흘려보낸다
 * ([ComicZipExporter]). 그래서 이미지를 다시 받지 않고, 한 장도 메모리에 통째로 올리지 않는다.
 *
 * ```kotlin
 * val result = ComicShareExports(cacheDir, chapterStore).exportSeries("원피스", urls)
 * if (result is ShareExportResult.Ready) share(context, result.file, result.mimeType)
 * ```
 */
class ComicShareExports(
    private val cacheDir: File,
    private val chapters: ChapterDownloadStore
) {

    /**
     * 작품 전체를 ZIP 하나로 만든다. [chapterUrls]는 **읽는 순서대로** 넘긴다(작품 폴더의 화 순서).
     *
     * 저장된 이미지가 하나도 없으면 [ShareExportResult.Empty]를 돌려준다(빈 ZIP을 만들지 않는다).
     */
    suspend fun exportSeries(title: String, chapterUrls: List<String>): ShareExportResult =
        withContext(Dispatchers.IO) {
            val sources = chapterUrls.distinct().mapNotNull { url ->
                val images = chapters.savedImageFiles(url)
                if (images.isEmpty()) {
                    null
                } else {
                    ComicZipExporter.Chapter(title = chapters.savedChapterTitle(url), images = images)
                }
            }
            if (sources.isEmpty()) {
                return@withContext ShareExportResult.Empty("저장된 이미지가 없어 내보낼 수 없어요.")
            }
            build(
                fileName = ExportNames.fileName(title, sources.size, ComicZipExporter.EXTENSION),
                block = { target -> ComicZipExporter.writeSeries(sources, target) }
            )
        }

    /** 회차 하나를 ZIP으로 만든다(이미지 이름은 `001.jpg`처럼 번호만). */
    suspend fun exportChapter(url: String): ShareExportResult = withContext(Dispatchers.IO) {
        val images = chapters.savedImageFiles(url)
        if (images.isEmpty()) {
            return@withContext ShareExportResult.Empty("저장된 이미지가 없어 내보낼 수 없어요.")
        }
        val title = chapters.savedChapterTitle(url)
        build(
            fileName = ExportNames.fileName(title, chapterCount = 0, extension = ComicZipExporter.EXTENSION),
            block = { target -> ComicZipExporter.writeChapter(ComicZipExporter.Chapter(title, images), target) }
        )
    }

    /** 파일 자리를 만들고 ZIP을 쓴다. 실패는 [ShareExportResult.Failed]로 바꾼다. */
    private fun build(fileName: String, block: (File) -> Unit): ShareExportResult = runCatching {
        val target = ShareExports.newFile(cacheDir, fileName)
        block(target)
        if (!target.isFile || target.length() <= 0L) {
            throw ComicExportException("ZIP 파일을 만들지 못했어요.")
        }
        ShareExportResult.Ready(target, ComicZipExporter.MIME_TYPE)
    }.getOrElse { error ->
        ShareExportResult.Failed(error.message?.takeIf { it.isNotBlank() } ?: "ZIP 파일을 만들지 못했어요.")
    }
}
