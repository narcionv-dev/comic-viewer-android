package com.kkabi.comicviewer.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 파일 이름(5) · 중복 판단(4) · 저장 기록 · 임시 파일(17) 검증.
 */
class FileNameAndDuplicateTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun jpegBytes(size: Int = 256): ByteArray {
        val bytes = ByteArray(size)
        bytes[0] = 0xFF.toByte()
        bytes[1] = 0xD8.toByte()
        bytes[2] = 0xFF.toByte()
        bytes[3] = 0xE0.toByte()
        return bytes
    }

    private fun writeJpeg(file: File, bytes: ByteArray = jpegBytes()): File {
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
        return file
    }

    // ---------------------------------------------------------------- 5. 파일명 생성

    @Test
    fun `위험한 문자와 예약 이름을 안전하게 바꾼다`() {
        val resolver = FileNameResolver()
        assertEquals("a_b_c______", resolver.sanitizeSegment("a/b:c*?\"<>|"))
        assertEquals("제목", resolver.sanitizeSegment("  ..제목..  "))
        assertEquals("_CON", resolver.sanitizeSegment("CON"))
        assertEquals("_con.txt", resolver.sanitizeSegment("con.txt"))
        assertEquals("untitled", resolver.sanitizeSegment("   "))
        assertEquals("fallback", resolver.sanitizeSegment("", fallback = "fallback"))
        assertEquals(80, resolver.sanitizeSegment("가".repeat(200)).length)
    }

    @Test
    fun `파일 이름은 title episode page 순서다`() {
        val resolver = FileNameResolver()
        assertEquals("내 작품_1/001화/001.jpg", resolver.resolveRelative("내 작품:1", "001화", 0, "jpg"))
        assertEquals("내 작품_1/001화/010.jpg", resolver.resolveRelative("내 작품:1", "001화", 9, "jpeg"))
        assertEquals("001화", resolver.episodeSegment(0, null))
        assertEquals("001화", resolver.episodeSegment(0, "  "))
        assertEquals("12화", resolver.episodeSegment(11, "12화"))
    }

    @Test
    fun `페이지 번호는 완료 순서와 관계없이 자리수가 맞다`() {
        val resolver = FileNameResolver()
        val names = listOf(9, 0, 1, 10).map { resolver.pageFileName(it, "jpg") }
        assertEquals(listOf("010.jpg", "001.jpg", "002.jpg", "011.jpg"), names)
        assertEquals(names.sorted(), listOf("001.jpg", "002.jpg", "010.jpg", "011.jpg"))
    }

    @Test
    fun `주소에서 확장자를 뽑고 모르면 jpg를 쓴다`() {
        val resolver = FileNameResolver()
        assertEquals("jpg", resolver.extensionFor("https://x/1/001.JPEG?token=abc"))
        assertEquals("webp", resolver.extensionFor("https://x/1/002.webp#frag"))
        assertEquals("jpg", resolver.extensionFor("https://x/image?id=3"))
        assertEquals("jpg", resolver.extensionFor("https://x/1/002.php"))
    }

    @Test
    fun `저장 루트 아래 최종 경로를 만들고 임시 파일은 빼고 목록한다`() {
        val resolver = FileNameResolver()
        val root = temp.newFolder("root")
        val file = resolver.resolve(root, "작품", "001화", 0, "jpg")
        writeJpeg(file)
        File(file.parentFile, "001.jpg.download").writeBytes(byteArrayOf(1, 2))
        writeJpeg(File(file.parentFile, "002.jpg"))

        assertEquals(listOf("001.jpg", "002.jpg"), resolver.finalImageFiles(file.parentFile).map { it.name })
    }

    // ---------------------------------------------------------------- 4. 중복 판단

    private fun identity(pageIndex: Int = 0, url: String = "https://cdn.example/1.jpg") =
        DownloadIdentity.of("generic", "work-1", "ep-1", pageIndex, url)

    @Test
    fun `완료 기록과 정상 파일이 있으면 건너뛴다`() {
        val root = temp.newFolder("dup")
        val repo = DownloadRepository(File(root, "records"))
        val file = writeJpeg(File(root, "작품/001화/001.jpg"))
        val id = identity()
        repo.put(DownloadRecord(id, file.absolutePath, DownloadStatus.COMPLETED, file.length(), 100L))
        val resolver = DuplicateResolver(repo)

        val decision = resolver.check(id, file)

        assertTrue(decision is DuplicateDecision.Skip)
        assertEquals(file.absolutePath, (decision as DuplicateDecision.Skip).record.filePath)
    }

    @Test
    fun `파일 이름이 같아도 신원이 다르면 중복이 아니다`() {
        val root = temp.newFolder("dup-identity")
        val repo = DownloadRepository(File(root, "records"))
        val file = writeJpeg(File(root, "작품/001화/001.jpg"))
        repo.put(DownloadRecord(identity(pageIndex = 0), file.absolutePath, DownloadStatus.COMPLETED, file.length(), 100L))
        val resolver = DuplicateResolver(repo)

        // 쪽 번호가 다르다
        assertTrue(resolver.check(identity(pageIndex = 1), file) is DuplicateDecision.Download)
        // 주소가 다르다(urlHash 다름)
        assertTrue(
            resolver.check(identity(url = "https://cdn.example/other.jpg"), file) is DuplicateDecision.Download
        )
        // 작품이 다르다
        assertTrue(
            resolver.check(identity().copy(workId = "work-2"), file) is DuplicateDecision.Download
        )
    }

    @Test
    fun `기록이 없으면 파일이 있어도 중복으로 보지 않는다`() {
        val root = temp.newFolder("dup-norecord")
        val repo = DownloadRepository(File(root, "records"))
        val file = writeJpeg(File(root, "작품/001화/001.jpg"))

        val decision = DuplicateResolver(repo).check(identity(), file)

        assertTrue(decision is DuplicateDecision.Download)
    }

    @Test
    fun `파일이 없거나 비었거나 매직바이트가 깨지면 다시 받는다`() {
        val root = temp.newFolder("dup-broken")
        val repo = DownloadRepository(File(root, "records"))
        val id = identity()
        val resolver = DuplicateResolver(repo)

        val missing = File(root, "작품/001화/001.jpg")
        repo.put(DownloadRecord(id, missing.absolutePath, DownloadStatus.COMPLETED, 256L, 100L))
        assertTrue(resolver.check(id, missing) is DuplicateDecision.Download)

        writeJpeg(missing, jpegBytes(20))
        assertTrue("최소 크기 미만", resolver.check(id, missing) is DuplicateDecision.Download)

        missing.writeBytes("not an image ".repeat(30).toByteArray())
        assertTrue("매직바이트 불일치", resolver.check(id, missing) is DuplicateDecision.Download)

        writeJpeg(missing)
        assertTrue(resolver.check(id, missing) is DuplicateDecision.Skip)
    }

    @Test
    fun `상태가 완료가 아니거나 디코딩 검증에 실패하면 다시 받는다`() {
        val root = temp.newFolder("dup-status")
        val repo = DownloadRepository(File(root, "records"))
        val id = identity()
        val file = writeJpeg(File(root, "작품/001화/001.jpg"))
        repo.put(DownloadRecord(id, file.absolutePath, DownloadStatus.FAILED, file.length(), 100L))

        val resolver = DuplicateResolver(repo)
        assertTrue(resolver.check(id, file) is DuplicateDecision.Download)

        repo.put(DownloadRecord(id, file.absolutePath, DownloadStatus.COMPLETED, file.length(), 100L))
        val strict = DuplicateResolver(repo, decodeVerifier = { false })
        assertTrue(strict.check(id, file) is DuplicateDecision.Download)
        val lenient = DuplicateResolver(repo, decodeVerifier = { true })
        assertTrue(lenient.check(id, file) is DuplicateDecision.Skip)
    }

    @Test
    fun `기록된 파일이 다른 경로에 있어도 정상이면 건너뛴다`() {
        val root = temp.newFolder("dup-oldpath")
        val repo = DownloadRepository(File(root, "records"))
        val id = identity()
        val oldFile = writeJpeg(File(root, "옛제목/001화/001.jpg"))
        val newFile = File(root, "새제목/001화/001.jpg")
        repo.put(DownloadRecord(id, oldFile.absolutePath, DownloadStatus.COMPLETED, oldFile.length(), 100L))

        val decision = DuplicateResolver(repo).check(id, newFile)

        assertTrue(decision is DuplicateDecision.Skip)
    }

    @Test
    fun `매직바이트 검사기는 이미지와 아닌 것을 구분한다`() {
        val root = temp.newFolder("verifier")
        assertTrue(ImageDecodeVerifier.MagicBytes.canDecode(writeJpeg(File(root, "ok.jpg"))))
        val html = File(root, "bad.jpg").apply { writeBytes("<html>error</html>".toByteArray()) }
        assertFalse(ImageDecodeVerifier.MagicBytes.canDecode(html))
        assertFalse(ImageDecodeVerifier.MagicBytes.canDecode(File(root, "missing.jpg")))
    }

    // ---------------------------------------------------------------- DownloadRepository

    @Test
    fun `다운로드 기록을 파일에 저장하고 다시 읽는다`() {
        val dir = temp.newFolder("repo")
        val repo = DownloadRepository(dir, clock = { 1_000L })
        val first = DownloadRecord(identity(1), "/sdcard/1.jpg", DownloadStatus.COMPLETED, 300L, 1_000L)
        val second = DownloadRecord(identity(0), "/sdcard/0.jpg", DownloadStatus.FAILED, 0L, 2_000L)
        repo.put(first)
        repo.put(second)

        assertTrue(repo.file.isFile)
        assertNull("임시 파일이 남으면 안 돼요", dir.listFiles()!!.firstOrNull { it.name.endsWith(".tmp") })
        assertEquals(2, repo.size())

        val reopened = DownloadRepository(dir)
        assertEquals(DownloadStatus.COMPLETED, reopened.record(first.identity)!!.status)
        assertEquals(300L, reopened.record(first.identity)!!.sizeBytes)
        assertEquals(listOf(0, 1), reopened.forEpisode("generic", "work-1", "ep-1").map { it.identity.pageIndex })

        reopened.mark(first.identity, DownloadStatus.CANCELLED)
        assertEquals(DownloadStatus.CANCELLED, DownloadRepository(dir).record(first.identity)!!.status)
        assertEquals("/sdcard/1.jpg", DownloadRepository(dir).record(first.identity)!!.filePath)

        reopened.remove(second.identity)
        assertNull(DownloadRepository(dir).record(second.identity))
    }

    @Test
    fun `깨진 기록 파일은 백업하고 빈 기록으로 시작한다`() {
        val dir = temp.newFolder("repo-corrupt")
        File(dir, DownloadRepository.FILE_NAME).writeText("{ this is not json", Charsets.UTF_8)

        val repo = DownloadRepository(dir)
        assertEquals(0, repo.size())
        assertNotNull(repo.restoreWarning)
        assertTrue(File(dir, DownloadRepository.FILE_NAME + ".bad").isFile)
    }

    @Test
    fun `기록 키는 다섯 신원 값으로 만든다`() {
        val id = DownloadIdentity.of("src", "w", "e", 2, "https://cdn.example/a.jpg")
        assertEquals("src|w|e|2|${id.urlHash}", id.key())
        assertEquals(16, id.urlHash.length)
        assertEquals(id.urlHash, DownloadIdentity.urlHash("  https://cdn.example/a.jpg  "))
        assertTrue(id.urlHash != DownloadIdentity.urlHash("https://cdn.example/b.jpg"))
    }

    // ---------------------------------------------------------------- 17. 임시 파일

    @Test
    fun `임시 파일로 받고 검증 뒤 원자적으로 최종 이름으로 옮긴다`() {
        val dir = temp.newFolder("temp")
        val finalFile = File(dir, "작품/001화/001.jpg")
        val tempFile = TempFileManager.tempFileFor(finalFile)

        assertEquals("001.jpg.download", tempFile.name)
        assertTrue(TempFileManager.isTempFile(tempFile))

        tempFile.parentFile?.mkdirs()
        tempFile.writeBytes(jpegBytes())
        assertFalse("아직 최종 파일이 없어야 해요", finalFile.exists())

        assertTrue(TempFileManager.commit(tempFile, finalFile))
        assertTrue(finalFile.isFile)
        assertFalse("임시 파일은 남지 않아요", tempFile.exists())
        assertEquals(256, finalFile.length())
    }

    @Test
    fun `최종 파일이 이미 있으면 임시 파일로 대체한다`() {
        val dir = temp.newFolder("temp-replace")
        val finalFile = writeJpeg(File(dir, "001.jpg"), jpegBytes(256))
        val tempFile = TempFileManager.tempFileFor(finalFile).apply { writeBytes(jpegBytes(300)) }

        assertTrue(TempFileManager.commit(tempFile, finalFile))

        assertEquals(300, finalFile.length())
        assertFalse(tempFile.exists())
    }

    @Test
    fun `임시 파일이 없으면 옮기지 못하고 최종 파일은 그대로다`() {
        val dir = temp.newFolder("temp-missing")
        val finalFile = writeJpeg(File(dir, "001.jpg"), jpegBytes(256))
        val result = runCatching { TempFileManager.commit(File(dir, "001.jpg.download"), finalFile) }
        assertTrue(result.isFailure)
        assertEquals(256, finalFile.length())
    }

    @Test
    fun `앱이 죽어 남은 임시 파일은 완성 이미지로 세지 않고 정리한다`() {
        val root = temp.newFolder("temp-orphan")
        val dir = File(root, "작품/001화").apply { mkdirs() }
        val orphan = File(dir, "001.jpg.download").apply { writeBytes(jpegBytes()) }
        val oldOrphan = File(dir, "002.jpg.download").apply {
            writeBytes(jpegBytes())
            setLastModified(System.currentTimeMillis() - 60 * 60 * 1000L)
        }
        val complete = writeJpeg(File(dir, "001.jpg"))

        assertEquals(listOf("001.jpg"), TempFileManager.completedFiles(dir).map { it.name })

        val removed = TempFileManager.cleanupOrphanTemps(root, minAgeMillis = 10 * 60 * 1000L)
        assertEquals(1, removed)
        assertFalse(oldOrphan.exists())
        assertTrue("지금 받는 임시 파일은 남겨요", orphan.exists())
        assertTrue(complete.isFile)

        assertEquals(1, TempFileManager.cleanupOrphanTemps(root, minAgeMillis = 0L))
        assertFalse(orphan.exists())
        assertTrue(complete.isFile)
    }

    @Test
    fun `cleanupTemp는 최종 파일에 대응하는 임시 파일만 지운다`() {
        val dir = temp.newFolder("temp-cleanup")
        val finalFile = writeJpeg(File(dir, "001.jpg"))
        val tempFile = File(dir, "001.jpg.download").apply { writeBytes(byteArrayOf(1)) }

        assertTrue(TempFileManager.cleanupTemp(finalFile))
        assertFalse(tempFile.exists())
        assertTrue(finalFile.isFile)
        assertFalse(TempFileManager.cleanupTemp(finalFile))
    }
}
