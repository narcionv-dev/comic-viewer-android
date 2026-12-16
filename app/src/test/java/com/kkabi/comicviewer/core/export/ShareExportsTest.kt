package com.kkabi.comicviewer.core.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 공유용 캐시 폴더(`cacheDir/share_exports/`) 관리 검증.
 *
 * 공유는 인텐트로 파일 주소를 넘기므로 파일이 잠시 남아야 하지만, 캐시가 끝없이 쌓이면 안 된다.
 * 새로 만들 때마다 오래된 파일을 지우고, 같은 이름은 다시 쓴다.
 */
class ShareExportsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val now = 1_767_000_000_000L

    private fun cache(): File = temp.newFolder("cache")

    private fun file(dir: File, name: String, ageMillis: Long): File =
        File(dir, name).apply {
            writeText("x")
            setLastModified(now - ageMillis)
        }

    @Test
    fun `오래된 파일은 지우고 최근 파일은 남긴다`() {
        val cache = cache()
        val dir = ShareExports.dir(cache)
        val stale = file(dir, "어제.zip", ShareExports.MAX_AGE_MILLIS + 60_000L)
        val fresh = file(dir, "방금.zip", 1_000L)

        ShareExports.clean(dir, now)

        assertFalse("1시간이 지난 파일은 지워요", stale.exists())
        assertTrue("방금 만든 파일은 남겨요", fresh.exists())
    }

    @Test
    fun `만들 파일은 나이와 무관하게 남긴다`() {
        val cache = cache()
        val dir = ShareExports.dir(cache)
        val target = file(dir, "지금만들.epub", ShareExports.MAX_AGE_MILLIS * 3)

        ShareExports.clean(dir, now, keep = target)

        assertTrue(target.exists())
    }

    @Test
    fun `파일이 너무 많으면 오래된 것부터 지운다`() {
        val cache = cache()
        val dir = ShareExports.dir(cache)
        val files = (1..ShareExports.MAX_FILES + 5).map { index ->
            // index가 작을수록 오래된 파일이 되게 나이를 준다.
            file(dir, "$index.zip", (ShareExports.MAX_FILES + 6 - index).toLong() * 1_000L)
        }

        ShareExports.clean(dir, now)

        val remaining = dir.listFiles().orEmpty()
        assertTrue("남은 파일이 너무 많아요: ${remaining.size}", remaining.size <= ShareExports.MAX_FILES)
        // 가장 최근에 만든 파일은 반드시 남는다.
        assertTrue(files.last().exists())
        // 가장 오래된 파일은 지워진다.
        assertFalse(files.first().exists())
    }

    @Test
    fun `새 파일 자리는 같은 이름의 옛 파일을 지우고 그 이름을 다시 쓴다`() {
        val cache = cache()
        val dir = ShareExports.dir(cache)
        val old = file(dir, "원피스 (12화).zip", 1_000L)

        val target = ShareExports.newFile(cache, "원피스 (12화).zip", now)

        assertEquals(old.absolutePath, target.absolutePath)
        assertFalse("이름이 같은 옛 파일은 지워요", old.exists())
    }

    @Test
    fun `이름이 비면 기본 이름으로 만든다`() {
        val cache = cache()
        val target = ShareExports.newFile(cache, "   ", now)
        assertEquals(ExportNames.FALLBACK_STEM, target.name)
        assertTrue(target.parentFile!!.isDirectory)
    }

    @Test
    fun `폴더가 없으면 만든다`() {
        val cache = temp.newFolder("empty-cache")
        val target = ShareExports.newFile(cache, "a.zip", now)
        assertTrue(target.parentFile!!.isDirectory)
        assertEquals(ShareExports.DIR_NAME, target.parentFile!!.name)
    }

    @Test
    fun `캐시 폴더 이름은 매니페스트의 file_paths와 같다`() {
        // res/xml/file_paths.xml 의 <cache-path path="share_exports/"> 와 짝이다.
        assertEquals("share_exports", ShareExports.DIR_NAME)
    }
}
