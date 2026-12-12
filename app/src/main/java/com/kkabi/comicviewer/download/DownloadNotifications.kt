package com.kkabi.comicviewer.download

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.result.ActivityResultLauncher
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.kkabi.comicviewer.MainActivity
import com.kkabi.comicviewer.R

/**
 * 저장 진행률 알림과 알림 권한.
 *
 * 알림은 **진행률 바 + 취소 버튼 + 누르면 앱 열기** 세 가지만 한다.
 * 알림 권한(Android 13+)이 없어도 서비스는 그대로 돌고, 알림만 보이지 않는다(크래시 없음).
 */
object DownloadNotifications {

    /** 알림 채널 id(저중요도 — 소리·진동 없이 조용히 진행률만 보여 준다). */
    const val CHANNEL_ID = "kkabi_downloads"

    /** 진행률 알림 id. 앱에 이 알림 하나만 쓴다. */
    const val NOTIFICATION_ID = 4101

    private const val CHANNEL_NAME = "회차 저장"

    /** 채널을 만든다(이미 있으면 그대로). 서비스와 알림 생성 양쪽에서 불러도 안전하다. */
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "만화·소설 회차를 저장하는 동안 진행률을 보여 줍니다."
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    /**
     * 진행률 알림을 만든다.
     * [snapshot]이 도는 작업이면 진행률 바와 취소 버튼을, 아직 시작 전이면 무한 진행 표시를 쓴다.
     */
    fun build(context: Context, snapshot: DownloadSnapshot): Notification {
        ensureChannel(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(snapshot.title.ifBlank { CHANNEL_NAME })
            .setContentText(snapshot.detail)
            .setContentIntent(openAppIntent(context))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        if (snapshot.active) {
            builder.setProgress(100, snapshot.percent, false)
            if (snapshot.canCancel) builder.addAction(0, "취소", cancelIntent(context))
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    /** 알림을 지운다. */
    fun dismiss(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID) }
    }

    /** 알림을 눌렀을 때 앱을 연다(실행 중이면 그대로 앞으로). */
    private fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_OPEN,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** 「취소」를 눌렀을 때 서비스로 보내는 인텐트. */
    private fun cancelIntent(context: Context): PendingIntent {
        val intent = Intent(context, DownloadService::class.java)
            .setAction(DownloadService.ACTION_CANCEL)
        return PendingIntent.getService(
            context,
            REQUEST_CANCEL,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    /** Android 13+에서 알림 권한이 아직 없는지. 그 아래 버전은 항상 false(권한 없이 그대로 뜬다). */
    fun needsPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED

    /**
     * 알림 권한을 아직 받지 않았으면 한 번 요청한다.
     * 두 번 거절되면 시스템이 조용히 무시하므로, 이 함수는 계속 불려도 크래시 없이 지나간다.
     * [context]는 Activity가 아니여도 된다(내부에서 Activity를 찾아 권한 창을 띄운다).
     */
    fun requestPermissionIfNeeded(context: Context, launcher: ActivityResultLauncher<String>) {
        if (!needsPermission(context)) return
        if (context.findActivity() == null) return
        runCatching { launcher.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
    }

    /** Compose의 `LocalContext`가 Activity를 감싼 경우가 있어 벗겨서 찾는다. */
    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    private const val REQUEST_OPEN = 41
    private const val REQUEST_CANCEL = 42
}
