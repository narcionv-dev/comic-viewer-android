package com.kkabi.comicviewer.core.download

import java.io.File
import java.io.FileInputStream

/** 파일이 실제로 디코딩(열기) 가능한 이미지인지 확인하는 통로. */
fun interface ImageDecodeVerifier {
    fun canDecode(file: File): Boolean

    companion object {
        /**
         * 매직바이트와 크기로 확인하는 기본 구현(안드로이드 API 없이 JVM 테스트에서 그대로 돈다).
         *
         * 앱에서는 `BitmapFactory.Options(inJustDecodeBounds=true)`로 실제 디코딩 가능 여부를
         * 확인하는 구현을 [DuplicateResolver]에 넘길 수 있다.
         */
        val MagicBytes: ImageDecodeVerifier = ImageDecodeVerifier { file ->
            if (!file.isFile || file.length() <= 0L) return@ImageDecodeVerifier false
            val head = readHead(file, ImageValidation.SNIFF_BYTES)
            ImageValidation.sniff(head) != ImageMime.UNKNOWN
        }

        /** 파일 앞부분만 읽는다(전체를 메모리에 올리지 않는다). */
        fun readHead(file: File, maxBytes: Int): ByteArray {
            return runCatching {
                FileInputStream(file).use { input ->
                    val buffer = ByteArray(maxBytes.coerceAtLeast(0))
                    var total = 0
                    while (total < buffer.size) {
                        val read = input.read(buffer, total, buffer.size - total)
                        if (read <= 0) break
                        total += read
                    }
                    if (total == buffer.size) buffer else buffer.copyOf(total)
                }
            }.getOrDefault(ByteArray(0))
        }
    }
}

/** 중복 판정 결과. */
sealed interface DuplicateDecision {
    /** 이미 정상 저장된 파일이 있어 건너뛴다. */
    data class Skip(val record: DownloadRecord) : DuplicateDecision

    /** 받아야 한다([reason]은 진단용: 기록 없음·파일 없음·손상 등). */
    data class Download(val reason: String) : DuplicateDecision
}

/**
 * 이미 받은 그림인지 판단한다.
 *
 * **파일 이름만으로 판단하지 않는다.** 다섯 가지 신원([DownloadIdentity]: source·workId·episodeId·
 * pageIndex·urlHash)이 모두 같은 기록이 있고, 그 기록이 `COMPLETED`이며,
 * 저장 파일이 실제로 존재하고 · 최소 크기 이상이고 · 이미지로 열 수 있을 때만 건넌다.
 * 파일이 사라졌거나 0바이트·손상이면 다시 받는다.
 */
class DuplicateResolver(
    private val repository: DownloadRepository,
    private val minSizeBytes: Long = ImageValidation.MIN_BYTES,
    private val decodeVerifier: ImageDecodeVerifier = ImageDecodeVerifier.MagicBytes
) {

    /** [identity]의 그림을 [finalFile]로 받아도 되는지 판단한다. */
    fun check(identity: DownloadIdentity, finalFile: File): DuplicateDecision {
        val record = repository.record(identity) ?: return DuplicateDecision.Download("기록 없음")
        if (!record.isCompleted) return DuplicateDecision.Download("이전 상태 ${record.status.name}")
        if (record.filePath.isNotBlank() && record.filePath != finalFile.absolutePath) {
            // 같은 신원인데 저장 경로가 다르면(설정·제목 변경) 기록된 파일이 정상인지 새로 본다.
            val recorded = File(record.filePath)
            if (isHealthy(recorded)) return DuplicateDecision.Skip(record)
            return DuplicateDecision.Download("기록된 파일이 손상됐거나 없어요")
        }
        if (!isHealthy(finalFile)) return DuplicateDecision.Download("파일이 없거나 손상됐어요")
        return DuplicateDecision.Skip(record)
    }

    /** 파일이 존재·최소 크기·디코딩 가능 조건을 모두 만족하는지. */
    fun isHealthy(file: File): Boolean {
        if (!file.isFile) return false
        if (file.length() < minSizeBytes.coerceAtLeast(1L)) return false
        return runCatching { decodeVerifier.canDecode(file) }.getOrDefault(false)
    }
}
