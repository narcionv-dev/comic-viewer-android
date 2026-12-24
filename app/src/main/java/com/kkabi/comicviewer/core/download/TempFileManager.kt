package com.kkabi.comicviewer.core.download

import java.io.File
import java.io.IOException

/**
 * 임시 파일(`{이름}.download`)로 받고, 검증을 통과한 것만 최종 이름으로 옮긴다.
 *
 * 다운로드 중인 파일을 최종 이름으로 바로 쓰지 않으므로 앱이 죽어도 반쯤 받은 파일이
 * 정상 이미지로 인식되지 않는다. 최종 이름으로 옮길 때는 같은 폴더 안이라 rename이 원자적이다.
 * 옮기다 실패하면 임시 파일을 지우고 최종 파일은 건드리지 않는다(기존 정상 파일 보존).
 */
object TempFileManager {

    /** 다운로드 중인 파일에 붙는 꼬리표. */
    const val SUFFIX = ".download"

    /** 최종 파일에 대응하는 임시 파일(`001.jpg` → `001.jpg.download`). */
    fun tempFileFor(finalFile: File): File = File(finalFile.parentFile, finalFile.name + SUFFIX)

    /** 이 파일이 다운로드 중 임시 파일인지. */
    fun isTempFile(file: File): Boolean = file.name.endsWith(SUFFIX, ignoreCase = true)

    /** 최종 파일의 임시 파일을 지운다. 지웠으면 true. */
    fun cleanupTemp(finalFile: File): Boolean = runCatching {
        val temp = tempFileFor(finalFile)
        if (temp.exists()) temp.delete() else false
    }.getOrDefault(false)

    /**
     * 검증을 마친 [temp]를 [finalFile]로 원자적으로 옮긴다.
     *
     * 같은 볼륨이면 `renameTo`로 한 번에 바꾼다. 실패하면 복사+교체로 넘어간다.
     * 옮긴 뒤 임시 파일은 남지 않는다.
     */
    @Throws(IOException::class)
    fun commit(temp: File, finalFile: File): Boolean {
        if (!temp.isFile) throw IOException("임시 파일이 없어요: ${temp.name}")
        val parent = finalFile.parentFile
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
            throw IOException("저장 폴더를 만들지 못했어요: ${parent.name}")
        }
        if (finalFile.exists()) {
            // 같은 이름이 이미 있으면(손상 파일 재다운로드) 임시 파일로 대체한다.
            if (!finalFile.delete() && finalFile.exists()) throw IOException("기존 파일을 바꿀 수 없어요: ${finalFile.name}")
        }
        if (temp.renameTo(finalFile)) return true
        // rename이 실패하면 복사 후 원본을 지운다. 복사가 실패하면 최종 파일을 남기지 않는다.
        var copied = false
        try {
            temp.copyTo(finalFile, overwrite = true)
            copied = true
        } finally {
            if (!copied) runCatching { finalFile.delete() }
        }
        runCatching { temp.delete() }
        return finalFile.isFile
    }

    /**
     * 앱이 비정상 종료돼 남은 임시 파일(`*.download`)을 정리한다.
     *
     * @param minAgeMillis 이 시간보다 오래된 것만 지운다(지금 받고 있는 파일 보호). 0이면 모두.
     * @return 지운 파일 수.
     */
    fun cleanupOrphanTemps(
        rootDir: File,
        minAgeMillis: Long = 0L,
        now: () -> Long = System::currentTimeMillis
    ): Int {
        if (!rootDir.exists()) return 0
        val cutoff = now() - minAgeMillis.coerceAtLeast(0L)
        var removed = 0
        val stack = ArrayDeque<File>()
        stack.add(rootDir)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = dir.listFiles() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.add(child)
                } else if (isTempFile(child) && child.lastModified() <= cutoff) {
                    if (runCatching { child.delete() }.getOrDefault(false)) removed++
                }
            }
        }
        return removed
    }

    /** 임시 파일을 뺀 완성 이미지 파일만 이름 순서로 돌려준다(복구·검사용). */
    fun completedFiles(dir: File): List<File> = dir.listFiles().orEmpty()
        .filter { it.isFile && !isTempFile(it) && it.length() > 0L }
        .sortedBy { it.name }
}
