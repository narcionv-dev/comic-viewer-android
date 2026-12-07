package com.kkabi.comicviewer.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ComicRepository
import com.kkabi.comicviewer.core.NextChapterPreloader
import com.kkabi.comicviewer.core.ReaderPositionStore
import kotlinx.coroutines.launch

/**
 * 만화 화면의 상태와 동작을 담당한다.
 *
 * ui 파트에서 필요한 것:
 * - [state]를 읽어 화면을 그린다.
 * - [onUrlChange], [load], [openPrev], [openNext]를 버튼/입력에 연결한다.
 * - 스크롤 위치가 바뀔 때 [savePosition]을, 화가 열릴 때 [loadPosition]을 부른다.
 *
 * 코어(추출·프리로드·이어보기 저장)는 모두 여기서 처리하므로 ui는 신경 쓰지 않아도 된다.
 */
class ReaderViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ComicRepository()
    private val positionStore = ReaderPositionStore(application)
    private val preloader = NextChapterPreloader(application, repository)

    var state by mutableStateOf(ReaderUiState())
        private set

    fun onUrlChange(value: String) {
        state = state.copy(urlInput = value)
    }

    /** [url]을 열어 이미지 목록을 받는다. 비어 있으면 [state]의 입력값을 쓴다. */
    fun load(url: String = state.urlInput) {
        val target = url.trim()
        if (target.isEmpty() || state.loading) return
        preloader.cancel()
        viewModelScope.launch {
            state = state.copy(urlInput = target, loading = true, error = null)
            repository.loadChapter(target)
                .onSuccess { chapter ->
                    state = state.copy(loading = false, chapter = chapter)
                    // 다음 화는 뒤에서 미리 받아 둔다(실패해도 화면에는 영향 없음).
                    preloader.prefetch(chapter.nextUrl)
                }
                .onFailure { e ->
                    state = state.copy(
                        loading = false,
                        chapter = null,
                        error = e.message ?: "페이지를 열지 못했어요."
                    )
                }
        }
    }

    fun openPrev() {
        state.chapter?.prevUrl?.let { load(it) }
    }

    fun openNext() {
        state.chapter?.nextUrl?.let { load(it) }
    }

    fun reload() {
        state.chapter?.url?.let { load(it) }
    }

    suspend fun loadPosition(chapterUrl: String): ReaderPositionStore.Position? =
        positionStore.load(chapterUrl)

    /** 이어보기 위치와 최근 기록을 함께 남긴다. */
    suspend fun savePosition(chapterUrl: String, title: String, index: Int, total: Int) {
        positionStore.save(chapterUrl, index, total)
        positionStore.remember(chapterUrl, title, index, total)
    }

    suspend fun recentChapters(): List<ReaderPositionStore.RecentChapter> = positionStore.recent()

    /** 최근 기록/보관함에서 화를 지울 때 ui가 부른다. */
    suspend fun forget(chapterUrl: String) {
        positionStore.forget(chapterUrl)
    }

    /** 화면 테스트나 ui 작업용으로 현재 화를 직접 넣을 때. */
    fun showChapter(chapter: ComicChapter) {
        state = state.copy(loading = false, error = null, chapter = chapter)
    }

    override fun onCleared() {
        preloader.cancel()
        super.onCleared()
    }
}
