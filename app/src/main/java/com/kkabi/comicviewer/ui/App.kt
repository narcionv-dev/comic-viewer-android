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
import com.kkabi.comicviewer.ui.home.HomeScreen
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.stringsFor
import com.kkabi.comicviewer.ui.theme.ComicViewerTheme
import com.kkabi.comicviewer.ui.viewer.ComicImages
import com.kkabi.comicviewer.ui.viewer.ReaderScreen
import kotlinx.coroutines.launch

/** 앱의 두 화면. 보관함(홈)에서 뷰어로 들어가고, 뒤로 가면 홈으로 돌아온다. */
private enum class Screen { HOME, READER }

/**
 * 앱 루트. 테마·언어를 [ReaderViewModel.settings]에 맞춰 깔고, 홈과 뷰어를 오가며
 * 스낵바(붙여넣기·즐겨찾기·회전 같은 즉각 피드백)를 한곳에서 띄운다.
 */
@Composable
fun ComicViewerApp(vm: ReaderViewModel = viewModel()) {
    val settings = vm.settings
    val context = LocalContext.current

    // 만화 이미지 로더(넉넉한 타임아웃·자동 재시도·80MB 디스크 캐시)를 앱 전체 이미지 로더로 한 번만 꽂는다.
    // 컴포지션 중에 remember로 설치하지 않고, 컴포지션이 끝난 뒤 부수효과 블록에서 한 번만 실행한다.
    LaunchedEffect(context) { ComicImages.install(context) }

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
            BackHandler(enabled = screen == Screen.READER) { screen = Screen.HOME }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                when (screen) {
                    Screen.HOME -> HomeScreen(
                        vm = vm,
                        onOpenReader = { screen = Screen.READER },
                        notify = notify
                    )

                    Screen.READER -> ReaderScreen(
                        vm = vm,
                        onBack = { screen = Screen.HOME },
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
