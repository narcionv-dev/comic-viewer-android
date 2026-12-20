package com.kkabi.comicviewer.core.backup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.OutputStream

/** P0-1 스트림 입출력·주소 규칙·JSON 도우미 검증. */
class BackupSupportRulesTest {

    @Test
    fun `스트림 입출력도 같은 결과를 내고 빈 스트림은 거부한다`() = runBlocking {
        val live = BackupTestLive()
        live.seed(SAMPLE_SNAPSHOT)

        val out = ByteArrayOutputStream()
        val exported = live.engine.exportTo(out)
        assertTrue(exported is BackupExportResult.Success)
        exported as BackupExportResult.Success

        val inspected = live.engine.inspect(ByteArrayInputStream(out.toByteArray()))
        assertTrue(inspected is BackupInspection.Valid)
        assertEquals(SAMPLE_SNAPSHOT.counts(), (inspected as BackupInspection.Valid).preview.counts)

        val fresh = BackupTestLive()
        val restored = fresh.engine.restore(ByteArrayInputStream(out.toByteArray()), RestoreMode.OVERWRITE)
        assertTrue(restored is BackupRestoreResult.Success)
        assertEquals(SAMPLE_SNAPSHOT, fresh.snapshot())

        val huge = live.engine.inspect(ByteArrayInputStream(ByteArray(BackupArchive.MAX_ARCHIVE_BYTES + 1)))
        assertTrue(huge is BackupInspection.Invalid)
        assertEquals(BackupErrorCode.LIMIT_EXCEEDED, (huge as BackupInspection.Invalid).error.code)

        val invalidRestore = live.engine.restore(ByteArrayInputStream("nope".toByteArray()), RestoreMode.MERGE)
        assertTrue(invalidRestore is BackupRestoreResult.Failure)
        assertEquals(BackupErrorCode.INVALID_ZIP, (invalidRestore as BackupRestoreResult.Failure).error.code)
    }

    @Test
    fun `출력 스트림에 쓰지 못하면 IO_ERROR를 돌려준다`() = runBlocking {
        val live = BackupTestLive()
        live.seed(SAMPLE_SNAPSHOT)
        val broken = object : OutputStream() {
            override fun write(b: Int) {
                throw IOException("disk full")
            }
        }
        val result = live.engine.exportTo(broken)
        assertTrue(result is BackupExportResult.Failure)
        assertEquals(BackupErrorCode.IO_ERROR, (result as BackupExportResult.Failure).error.code)
    }

    @Test
    fun `같은 시각에 두 번 내보내면 같은 ZIP 바이트가 나온다`() = runBlocking {
        val live = BackupTestLive(clock = FIXED_TIME)
        live.seed(SAMPLE_SNAPSHOT)
        val first = (live.engine.exportBytes() as BackupExportResult.Success).archive
        val second = (live.engine.exportBytes() as BackupExportResult.Success).archive
        assertArrayEquals(first, second)
    }

    @Test
    fun `주소 정규화는 HTTPS 도메인만 받아 소문자로 맞춘다`() {
        assertEquals("https://example.com", ApiUrlSchema.normalizeOrigin("https://example.com"))
        assertEquals("https://example.com", ApiUrlSchema.normalizeOrigin("https://Example.COM/"))
        assertEquals("https://example.com", ApiUrlSchema.normalizeOrigin("Example.com"))
        assertEquals("https://novel-1.example.co.kr", ApiUrlSchema.normalizeOrigin(" https://novel-1.example.co.kr "))

        assertNull("http 거부", ApiUrlSchema.normalizeOrigin("http://example.com"))
        assertNull("포트 거부", ApiUrlSchema.normalizeOrigin("https://example.com:443"))
        assertNull("경로 거부", ApiUrlSchema.normalizeOrigin("https://example.com/path"))
        assertNull("쿼리 거부", ApiUrlSchema.normalizeOrigin("https://example.com?a=1"))
        assertNull("조각 거부", ApiUrlSchema.normalizeOrigin("https://example.com/#x"))
        assertNull("사용자 정보 거부", ApiUrlSchema.normalizeOrigin("https://user@example.com"))
        assertNull("localhost 거부", ApiUrlSchema.normalizeOrigin("https://localhost"))
        assertNull("내부 도메인 거부", ApiUrlSchema.normalizeOrigin("https://box.local"))
        assertNull("빈 문자열 거부", ApiUrlSchema.normalizeOrigin(""))
        assertNull("null 거부", ApiUrlSchema.normalizeOrigin(null))
        assertNull("300자 초과 거부", ApiUrlSchema.normalizeOrigin("https://" + "a".repeat(300) + ".com"))
    }

    @Test
    fun `두 만화 사이트 주소 충돌 규칙은 ApiSettings와 같다`() {
        assertTrue(ApiUrlSchema.validateEffective(emptyMap()))
        assertTrue(
            ApiUrlSchema.validateEffective(
                mapOf(
                    ApiUrlSchema.KEY_COOK to "https://cook.example.com",
                    ApiUrlSchema.KEY_K to "https://k.example.com"
                )
            )
        )
        assertFalse(
            ApiUrlSchema.validateEffective(
                mapOf(
                    ApiUrlSchema.KEY_COOK to "https://same.example.com",
                    ApiUrlSchema.KEY_K to "https://same.example.com"
                )
            )
        )
        assertFalse(
            "쿡마나 자리에 K 기본 주소",
            ApiUrlSchema.validateEffective(mapOf(ApiUrlSchema.KEY_COOK to "https://kmana10.net"))
        )
        assertFalse(
            "K 자리에 쿡마나 기본 주소",
            ApiUrlSchema.validateEffective(mapOf(ApiUrlSchema.KEY_K to "https://cookmana.com"))
        )
    }

    @Test
    fun `JSON 도우미는 문자열을 그대로 왕복하고 중복 키를 거부한다`() {
        val value = linkedMapOf<String, Any?>(
            "text" to "줄\n바꿈 \"따옴표\" \\ 역슬래시 한글 😀",
            "list" to listOf(1L, true, null, "x"),
            "nested" to linkedMapOf("k" to -42L, "f" to 1.5)
        )
        val text = BackupJson.stringify(value)
        assertEquals(value, BackupJson.parse(text))
        assertTrue(text.contains("한글"))

        try {
            BackupJson.parse("""{"a":1,"a":2}""")
            fail("중복 키는 거부해야 해요")
        } catch (_: IllegalArgumentException) {
            // 기대한 예외
        }
        try {
            BackupJson.parse("""{"a":1} extra""")
            fail("뒤따르는 쓰레기는 거부해야 해요")
        } catch (_: IllegalArgumentException) {
            // 기대한 예외
        }
    }
}
