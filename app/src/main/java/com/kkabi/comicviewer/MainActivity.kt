package com.kkabi.comicviewer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kkabi.comicviewer.ui.ComicViewerApp

/**
 * 앱 진입점. 실제 화면은 ui 파트의 [ComicViewerApp]이 그린다.
 * 테마·언어·화면 전환은 모두 그 안에서 [com.kkabi.comicviewer.ui.ReaderViewModel] 설정을 따라간다.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 상태바·내비게이션 바 뒤까지 그림을 채우고, 여백은 각 화면이 직접 잡는다.
        enableEdgeToEdge()
        setContent {
            ComicViewerApp()
        }
    }
}
