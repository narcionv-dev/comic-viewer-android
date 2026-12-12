package com.kkabi.comicviewer.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.kkabi.comicviewer.download.DownloadNotifications

/**
 * 저장 진행률 알림 권한을 필요할 때 요청하는 함수를 만든다(Android 13+).
 *
 * 저장 버튼을 누르는 자리에서 한 번 불러 주면, 앱을 열 때 거절했더라도 저장을 시작하는 순간
 * 다시 권한을 물어볼 수 있다. 거절·무응답이어도 저장은 그대로 되고 알림만 안 보인다.
 */
@Composable
fun rememberDownloadNotificationPermission(): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { /* 거절해도 저장은 계속된다 */ }
    return remember(context, launcher) {
        { DownloadNotifications.requestPermissionIfNeeded(context, launcher) }
    }
}
