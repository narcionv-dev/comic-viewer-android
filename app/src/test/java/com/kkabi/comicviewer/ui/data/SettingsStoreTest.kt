package com.kkabi.comicviewer.ui.data

import com.kkabi.comicviewer.core.FakePreferencesDataStore
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.ui.viewer.ReaderMode
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 뷰어 설정의 **영속 저장** 검증.
 *
 * 사용자가 뷰어에서 읽기 모드·반반 방향·회전을 바꾸면 곧바로 저장돼, 다음 화·새 화·앱 재실행에서도
 * 같은 값으로 시작해야 한다. 안드로이드 `Context` 대신 [FakePreferencesDataStore]를 넣어
 * 저장소에 실제로 무엇이 남는지까지 확인한다.
 */
class SettingsStoreTest {

    private val data = FakePreferencesDataStore()

    /** 앱이 새로 켜질 때처럼 같은 저장소로 새 인스턴스를 만든다. */
    private fun newStore() = SettingsStore(data)

    @Test
    fun `아직 뷰어에서 고른 적이 없으면 마지막 모드는 비어 있다`() = runBlocking {
        val settings = newStore().settingsFlow.first()

        assertNull(settings.lastMode)
        assertEquals(ReaderMode.WEBTOON, settings.defaultMode)
    }

    @Test
    fun `뷰어에서 고른 읽기 모드는 바로 저장되고 다시 읽힌다`() = runBlocking {
        newStore().setLastReaderMode(ReaderMode.SPLIT)

        // 앱을 다시 켠 것처럼 새 인스턴스로 읽어도 같은 값이어야 한다.
        val reopened = newStore().settingsFlow.first()
        assertEquals(ReaderMode.SPLIT, reopened.lastMode)
        assertEquals("홈 설정의 기본 모드는 건드리지 않아요", ReaderMode.WEBTOON, reopened.defaultMode)
    }

    @Test
    fun `홈에서 기본 모드를 바꾸면 기본 모드가 저장된다`() = runBlocking {
        newStore().setDefaultMode(ReaderMode.SINGLE)

        val settings = newStore().settingsFlow.first()
        assertEquals(ReaderMode.SINGLE, settings.defaultMode)
    }

    @Test
    fun `반반 방향과 회전도 저장돼 다음 화에도 이어진다`() = runBlocking {
        newStore().setSplitOrder(HalfOrder.RL)
        newStore().setRotation(90)

        val settings = newStore().settingsFlow.first()
        assertEquals(HalfOrder.RL, settings.splitOrder)
        assertEquals(90, settings.rotation)
    }

    @Test
    fun `회전은 90도 단위 네 값만 받는다`() = runBlocking {
        newStore().setRotation(45)

        assertEquals(0, newStore().settingsFlow.first().rotation)
    }

    @Test
    fun `저장된 마지막 모드가 알 수 없는 값이면 비어 있는 것으로 본다`() = runBlocking {
        data.edit { it[stringPreferencesKey("last_reader_mode")] = "OLD_MODE" }

        assertNull(newStore().settingsFlow.first().lastMode)
    }

    @Test
    fun `뷰어 표시 설정 스위치도 저장된다`() = runBlocking {
        newStore().setKeepScreenOn(true)
        newStore().setTapZoneGuide(true)
        newStore().setHideSmallImages(false)

        val settings = newStore().settingsFlow.first()
        assertEquals(true, settings.keepScreenOn)
        assertEquals(true, settings.tapZoneGuide)
        assertEquals(false, settings.hideSmallImages)
    }
}
