package com.kkabi.comicviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kkabi.comicviewer.ui.browser.BrowserState
import com.kkabi.comicviewer.ui.browser.DownloadSession
import com.kkabi.comicviewer.ui.browser.createBrowserState
import com.kkabi.comicviewer.ui.home.HomeScreen
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.stringsFor
import com.kkabi.comicviewer.ui.novel.NovelReaderScreen
import com.kkabi.comicviewer.ui.novel.NovelViewModel
import com.kkabi.comicviewer.ui.theme.ComicViewerTheme
import com.kkabi.comicviewer.ui.viewer.ComicImages
import com.kkabi.comicviewer.ui.viewer.ReaderScreen
import kotlinx.coroutines.launch

/** 앱의 화면. 보관함(홈)에서 만화 뷰어나 소설 리더로 들어가고, 뒤로 가면 홈으로 돌아온다. */
private enum class Screen { HOME, READER, NOVEL_READER }

/**
 * 앱 루트. 테마·언어를 [ReaderViewModel.settings]에 맞춰 깔고, 홈과 뷰어를 오가며
 * 스낵바(붙여넣기·즐겨찾기·회전 같은 즉각 피드백)를 한곳에서 띄운다.
 */
@Composable
fun ComicViewerApp(
    vm: ReaderViewModel = viewModel(),
    novelVm: NovelViewModel = viewModel()
) {
    val settings = vm.settings
    val context = LocalContext.current

    // 만화 이미지 로더(넉넉한 타임아웃·자동 재시도·80MB 디스크 캐시)를 앱 전체 이미지 로더로 한 번만 꽂는다.
    // 컴포지션 중에 remember로 설치하지 않고, 컴포지션이 끝난 뒤 부수효과 블록에서 한 번만 실행한다.
    // 같은 자리에서 브라우저 세션(쿠키·User-Agent)을 다운로드 엔진에 연결한다 — 차단 페이지를
    // 브라우저에서 직접 통과한 뒤 그 세션으로 다시 저장할 수 있게(applicationContext만 쓴다).
    LaunchedEffect(context) {
        ComicImages.install(context)
        DownloadSession.install(context)
    }

    ComicViewerTheme(themeMode = settings.themeMode) {
        val strings = stringsFor(settings.language)
        CompositionLocalProvider(LocalStrings provides strings) {
            val snackbar = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            val notify: (String) -> Unit = remember(snackbar, scope) {
                { message ->
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        snackbar.showSnackbar(message)
                    }
                }
            }

            var screen by rememberSaveable { mutableStateOf(Screen.HOME) }

            // 브라우저 탭의 WebView는 홈보다 오래 살아 있어야(뷰어를 읽다 돌아와도) 페이지가 남는다.
            val browser: BrowserState = remember(context) { createBrowserState(context) }
            DisposableEffect(browser) {
                onDispose { browser.destroy() }
            }

            // 뷰어를 닫는다. 다 본 저장 회차는 이때 정리되고, 지운 화가 있으면 한 번만 알린다.
            val leaveReader: () -> Unit = {
                vm.leaveReader { purged ->
                    screen = Screen.HOME
                    when {
                        purged.size == 1 -> notify(strings.purgedOne)
                        purged.size > 1 -> notify(strings.purgedMany.format(purged.size))
                    }
                }
            }
            BackHandler(enabled = screen == Screen.READER) { leaveReader() }
            // 소설 리더를 닫는다. 페이지 모드로 끝까지 본 저장본은 이때 정리된다.
            val leaveNovelReader: () -> Unit = {
                novelVm.leaveChapter(novelVm.state.chapter?.url.orEmpty()) {
                    notify(strings.purgedOne)
                }
                screen = Screen.HOME
            }
            BackHandler(enabled = screen == Screen.NOVEL_READER) { leaveNovelReader() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        vm = vm,
                        novel = novelVm,
                        browser = browser,
                        onOpenReader = { screen = Screen.READER },
                        onOpenNovelReader = { screen = Screen.NOVEL_READER },
                        notify = notify
                    )

                    Screen.READER -> ReaderScreen(
                        vm = vm,
                        onBack = leaveReader,
                        // 차단 페이지를 연 주소는 이미 뷰모델(browserRequest)에 담겨 있다.
                        // 홈으로 돌아가면 홈이 그 주소를 큰 브라우저 창으로 연다.
                        onOpenInBrowser = { screen = Screen.HOME },
                        notify = notify
                    )

                    Screen.NOVEL_READER -> NovelReaderScreen(
                        vm = novelVm,
                        onBack = leaveNovelReader,
                        // 다음 화가 막히면 브라우저 탭으로 넘긴다. 홈(소설 구역)이 이 요청을 받아 연다.
                        onOpenInBrowser = { url ->
                            novelVm.requestBrowserOpen(url)
                            screen = Screen.HOME
                        },
                        notify = notify
                    )
                }

                SnackbarHost(
                    hostState = snackbar,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    snackbar = { data ->
                        Snackbar(
                            snackbarData = data,
                            shape = RoundedCornerShape(18.dp),
                            containerColor = MaterialTheme.colorScheme.inverseSurface,
                            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                            actionContentColor = MaterialTheme.colorScheme.inversePrimary
                        )
                    }
                )
            }
        }
    }
}
