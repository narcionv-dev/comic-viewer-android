package com.kkabi.comicviewer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.kkabi.comicviewer.download.DownloadNotifications
import com.kkabi.comicviewer.localapi.ApiSettings
import com.kkabi.comicviewer.ui.ComicViewerApp

/**
 * 앱 진입점. 실제 화면은 ui 파트의 [ComicViewerApp]이 그린다.
 * 테마·언어·화면 전환은 모두 그 안에서 [com.kkabi.comicviewer.ui.ReaderViewModel] 설정을 따라간다.
 *
 * Android 13+에서는 저장 진행률 알림을 보여 주려면 알림 권한이 필요하다. 앱을 열 때 아직 없으면
 * 한 번 요청한다 — 거절해도 저장은 그대로 되고(알림만 안 보인다) 크래시도 나지 않는다.
 */
class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { /* 거절해도 저장은 계속된다 */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 주소 설정·쿡마나/소설 웹 열기(localapi)를 초기화한다. CookTap이 이 Activity를 약하게 참조한다.
        ApiSettings.init(this)
        // 상태바·내비게이션 바 뒤까지 그림을 채우고, 여백은 각 화면이 직접 잡는다.
        enableEdgeToEdge()
        DownloadNotifications.requestPermissionIfNeeded(this, notificationPermission)
        setContent {
            ComicViewerApp()
        }
    }
}
