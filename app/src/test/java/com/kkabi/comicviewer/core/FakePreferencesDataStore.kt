package com.kkabi.comicviewer.core

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * 단위 테스트용 DataStore.
 *
 * 앱에서는 `preferencesDataStore` 위임이 `context.filesDir`에 파일을 쓰지만, 테스트에는 안드로이드
 * `Context`가 없다. [FavoritesStore.forTest]·[ReaderPositionStore.forTest]에 이 가짜를 넘기면
 * 저장·삭제가 메모리 안에서 그대로 일어나서, 영속 저장소에 무엇이 남았는지(`data.first()[키]`)까지
 * 확인할 수 있다.
 */
internal class FakePreferencesDataStore : DataStore<Preferences> {

    private val state = MutableStateFlow<Preferences>(emptyPreferences())

    override val data: Flow<Preferences> get() = state

    override suspend fun updateData(
        transform: suspend (t: Preferences) -> Preferences
    ): Preferences {
        val next = transform(state.value)
        state.value = next
        return next
    }
}
