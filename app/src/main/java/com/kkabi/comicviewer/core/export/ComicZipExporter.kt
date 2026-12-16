package com.kkabi.comicviewer.core.export

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** ZIP을 만들지 못했을 때 던진다. [message]는 사용자에게 그대로 보여 줄 수 있는 한국어 문장이다. */
class ComicExportException(message: String) : Exception(message)

/**
 * 저장해 둔 만화 이미지를 `.zip` 하나로 묶는다(Quick Share 공유용).
 *
 * 이미지를 메모리에 모으지 않고 **파일에서 ZIP으로 그대로 흘려보내**([ZipOutputStream]) 1GB짜리 작품도
 * OOM 없이 만들 수 있다. 한 장은 64KB 버퍼로 복사하고, 다 쓴 뒤 닫는다.
 *
 * - 작품 전체: `001_회차명/001.jpg` 처럼 회차 폴더를 만들고 그 안에 이미지를 번호 순으로 넣는다.
 * - 회차 하나: `001.jpg` 처럼 이미지만 넣는다.
 *
 * 번호를 앞에 붙이는 이유는, 받는 쪽(알집·Quick Share·갤러리)이 파일 이름을 글자 순으로 정렬해
 * `10.jpg`가 `2.jpg`보다 앞에 오는 것을 막기 위해서다([ExportNames]).
 *
 * ```kotlin
 * ComicZipExporter.writeSeries(
 *     chapters = listOf(ComicZipExporter.Chapter("원피스 1화", listOf(File("…/001.jpg")))),
 *     target = File(cacheDir, "share_exports/원피스 (1화).zip")
 * )
 * ```
 *
 * 안드로이드 API를 쓰지 않으므로 JVM 단위 테스트에서 그대로 돈다([ComicZipExporterTest]).
 */
object ComicZipExporter {

    /** 공유 인텐트에 넘길 MIME 형식. */
    const val MIME_TYPE = "application/zip"

    /** ZIP 확장자. */
    const val EXTENSION = ".zip"

    /** 한 번에 복사하는 바이트 수. */
    private const val BUFFER_SIZE = 64 * 1024

    /**
     * ZIP에 넣을 회차 하나. [images]는 **넣을 순서대로** 정렬된 이미지 파일이어야 한다
     * (저장소가 `001.jpg`, `002.jpg` 순으로 준 목록을 그대로 넘긴다).
     */
    data class Chapter(val title: String, val images: List<File>)

    /**
     * 회차 하나를 ZIP으로 만든다. 이미지가 없으면 [ComicExportException]을 던진다(빈 ZIP을 만들지 않는다).
     * 쓰다가 실패하면 반쯤 만든 파일을 지운다.
     */
    fun writeChapter(chapter: Chapter, target: File) {
        val images = usableImages(chapter.images)
        if (images.isEmpty()) throw ComicExportException("내보낼 이미지가 없어요.")
        val width = ExportNames.widthFor(images.size)
        write(target) { zip ->
            images.forEachIndexed { index, file ->
                addFile(zip, ExportNames.imageEntryName(index + 1, width, extensionOf(file)), file)
            }
        }
    }

    /**
     * 작품 전체를 ZIP으로 만든다. [chapters]는 **회차 순서대로** 넘긴다(저장소의 작품 폴더 순서 그대로).
     *
     * 이미지가 하나도 없는 회차는 건너뛴다(빈 폴더를 만들지 않는다). 남는 회차가 없으면
     * [ComicExportException]을 던진다.
     */
    fun writeSeries(chapters: List<Chapter>, target: File) {
        val usable = chapters.mapNotNull { chapter ->
            val images = usableImages(chapter.images)
            if (images.isEmpty()) null else chapter to images
        }
        if (usable.isEmpty()) throw ComicExportException("내보낼 회차가 없어요.")
        val folderWidth = ExportNames.widthFor(usable.size)
        write(target) { zip ->
            usable.forEachIndexed { chapterIndex, (chapter, images) ->
                val folder = ExportNames.chapterFolderName(chapterIndex + 1, chapter.title, folderWidth)
                val imageWidth = ExportNames.widthFor(images.size)
                images.forEachIndexed { index, file ->
                    addFile(
                        zip,
                        folder + "/" + ExportNames.imageEntryName(index + 1, imageWidth, extensionOf(file)),
                        file
                    )
                }
            }
        }
    }

    /** 있는 파일만, 원래 순서대로. */
    private fun usableImages(images: List<File>): List<File> =
        images.filter { file -> file.isFile && file.length() > 0L }

    /** [target]에 ZIP을 쓰고, 실패하면 만든 파일을 지운다. */
    private inline fun write(target: File, block: (ZipOutputStream) -> Unit) {
        val parent = target.parentFile
        if (parent != null && !parent.isDirectory && !parent.mkdirs()) {
            throw ComicExportException("공유 파일을 둘 폴더를 만들지 못했어요.")
        }
        var succeeded = false
        try {
            ZipOutputStream(BufferedOutputStream(FileOutputStream(target), BUFFER_SIZE)).use { zip ->
                block(zip)
                zip.finish()
            }
            succeeded = true
        } catch (error: ComicExportException) {
            throw error
        } catch (error: IOException) {
            throw ComicExportException("ZIP 파일을 만들지 못했어요: ${error.message ?: "알 수 없는 오류"}")
        } finally {
            if (!succeeded) runCatching { target.delete() }
        }
    }

    /** 파일 하나를 ZIP 항목으로 스트리밍한다(메모리에 통째로 올리지 않는다). */
    private fun addFile(zip: ZipOutputStream, entryName: String, file: File) {
        val entry = ZipEntry(entryName)
        entry.time = file.lastModified()
        zip.putNextEntry(entry)
        file.inputStream().use { input ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                zip.write(buffer, 0, read)
            }
        }
        zip.closeEntry()
    }

    /** 원본 파일의 확장자(모르면 `jpg`). 저장소가 `001.webp`처럼 원본 확장자를 남겨 둔다. */
    internal fun extensionOf(file: File): String {
        val ext = file.name.substringAfterLast('.', "").lowercase()
        return if (ext.isNotEmpty() && ext.length <= 5 && ext.all { it.isLetterOrDigit() }) ext else "jpg"
    }
}
