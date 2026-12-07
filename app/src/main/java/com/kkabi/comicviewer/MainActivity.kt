package com.kkabi.comicviewer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import com.kkabi.comicviewer.ui.basic.BasicReaderScreen

/**
 * 앱 진입점. 화면은 ui 파트의 [BasicReaderScreen]이 그린다.
 * ui 파트가 새 루트 화면을 만들면 setContent 안만 바꾸면 된다.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                BasicReaderScreen()
            }
        }
    }
}
