package com.kkabi.comicviewer.core.export

import com.kkabi.comicviewer.core.NovelStore
import com.kkabi.comicviewer.core.NovelText
import com.kkabi.comicviewer.core.TxtExporter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 저장해 둔 소설을 `TXT`·`EPUB`으로 만들어 캐시에 두는 창구(Quick Share 공유용).
 *
 * 기기 저장(SAF, `TxtExporter`)은 **그대로 두고**, 공유에만 쓰는 파일을 여기서 만든다.
 * 회차 본문은 [NovelStore.seriesChapters]가 회차 순서대로 주므로 다시 받지 않는다.
 *
 * - 작품 전체: 저장된 모든 화를 이어 붙인다(`3/5화`처럼 일부만 저장했으면 그 3화만).
 * - 회차 고르기: [chapterUrls]를 주면 그 화만 넣는다(개별 회차 공유).
 *
 * ```kotlin
 * val result = NovelShareExports(cacheDir, novelStore)
 *     .export("novelpia.com_novel_1234", "검은 바다", null, NovelShareFormat.EPUB)
 * ```
 */
class NovelShareExports(
    private val cacheDir: File,
    private val novels: NovelStore
) {

    /**
     * 작품(또는 고른 회차)을 [format]으로 만든다.
     *
     * @param seriesKey [NovelStore]의 작품 폴더 키.
     * @param title 작품명(저장된 작품명이 있으면 그것을 먼저 쓴다).
     * @param chapterUrls 넣을 회차 주소. null이면 저장된 모든 화.
     */
    suspend fun export(
        seriesKey: String,
        title: String,
        chapterUrls: Set<String>? = null,
        format: NovelShareFormat
    ): ShareExportResult = withContext(Dispatchers.IO) {
        val stored = novels.seriesChapters(seriesKey)
        val wanted = chapterUrls?.map { it.trim() }?.toSet()
        val chapters = if (wanted == null) stored else stored.filter { it.url.trim() in wanted }
        if (chapters.isEmpty()) {
            return@withContext ShareExportResult.Empty("저장된 본문이 없어 내보낼 수 없어요.")
        }

        // 회차 하나를 고른 경우에는 그 화 제목을 파일 이름으로 쓴다(작품명보다 찾기 쉽다).
        val single = chapters.size == 1
        val nameTitle = if (single) {
            chapters.first().title.trim().ifBlank { title }
        } else {
            novels.seriesTitle(seriesKey).trim().ifBlank { title }
        }
        val fileName = ExportNames.fileName(
            nameTitle,
            chapterCount = if (single) 0 else chapters.size,
            extension = format.extension
        )

        build(fileName, format) { target ->
            when (format) {
                NovelShareFormat.TXT -> {
                    val text = NovelText.build(
                        title = nameTitle.trim().ifBlank { ExportNames.FALLBACK_STEM },
                        chapters = chapters,
                        includeTitle = true
                    )
                    target.writeBytes(TxtExporter.prepareBytes(text))
                }

                NovelShareFormat.EPUB -> EpubExporter.write(
                    EpubBook(
                        title = nameTitle.trim().ifBlank { ExportNames.FALLBACK_STEM },
                        chapters = chapters.map { chapter -> EpubChapter(chapter.title, chapter.paragraphs) }
                    ),
                    target
                )
            }
        }
    }

    private fun build(
        fileName: String,
        format: NovelShareFormat,
        block: (File) -> Unit
    ): ShareExportResult = runCatching {
        val target = ShareExports.newFile(cacheDir, fileName)
        block(target)
        if (!target.isFile || target.length() <= 0L) {
            throw EpubExportException("${format.label} 파일을 만들지 못했어요.")
        }
        ShareExportResult.Ready(target, format.mimeType)
    }.getOrElse { error ->
        ShareExportResult.Failed(
            error.message?.takeIf { it.isNotBlank() } ?: "${format.label} 파일을 만들지 못했어요."
        )
    }
}
