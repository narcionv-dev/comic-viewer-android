package com.kkabi.comicviewer.download

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 저장이 **화면을 떠난 뒤에도** 이어지게 하는 포그라운드 서비스(`dataSync`).
 *
 * - 앱을 백그라운드로 내리거나 화면을 꺼도 프로세스가 정리되지 않게 붙잡고, 진행률 알림을 보여 준다.
 * - 하는 일은 [DownloadCenter.status]를 구독해 알림만 다시 그리는 것이다. 실제 다운로드는
 *   [DownloadCenter]의 저장소·묶음 저장기가 하고(서비스가 직접 네트워크를 타지 않는다),
 *   그래서 앱이 포그라운드로 돌아오면 화면이 같은 상태를 그대로 이어 받는다.
 * - 도는 작업이 없어지면 알림을 지우고 스스로 끝난다([START_NOT_STICKY] — 죽으면 되살리지 않는다.
 *   진행 상태를 저장하지 않으므로 되살아나도 할 일이 없다).
 *
 * 누수 방지: 이 클래스는 applicationContext만 쓰고, 화면(Activity·View)을 참조하지 않는다.
 * 구독 코루틴은 [onDestroy]에서 취소한다.
 */
class DownloadService : Service() {

    /** 알림을 갱신하는 코루틴. 서비스가 끝날 때 함께 취소한다. */
    private var watcher: Job? = null

    /** 서비스 스코프. onDestroy에서 취소한다. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** 포그라운드로 올라가 있는지(내려갈 때 한 번만 내리려고). */
    private var foreground = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DownloadNotifications.ensureChannel(this)
        // startForegroundService 뒤 5초 안에 startForeground를 불러야 한다(준비 중 알림).
        goForeground(DownloadSnapshot(title = "회차 저장", detail = "저장을 준비하는 중"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_CANCEL -> DownloadCenter.get(this).cancelEverything()
            ACTION_START -> Unit
        }
        watch()
        return START_NOT_STICKY
    }

    /** 상태를 구독해 알림을 갱신하고, 도는 작업이 없어지면 서비스를 끝낸다. */
    private fun watch() {
        if (watcher?.isActive == true) return
        val center = DownloadCenter.get(this)
        watcher = scope.launch {
            center.status.collectLatest { snapshot ->
                if (snapshot.active) {
                    goForeground(snapshot)
                } else if (foreground) {
                    // 작업이 막 시작되는 순간(상태가 아직 안 흘러온 순간)에 끝내지 않도록 잠깐 기다린 뒤 다시 본다.
                    delay(IDLE_STOP_DELAY_MS)
                    if (!center.isBusy()) stopWork()
                }
            }
        }
    }

    /** 포그라운드 알림을 그리고, 필요하면 포그라운드로 올린다. */
    private fun goForeground(snapshot: DownloadSnapshot) {
        val notification = DownloadNotifications.build(this, snapshot)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        // 권한·정책 때문에 올리지 못해도 다운로드는 계속돼야 한다(크래시로 끝내지 않는다).
        runCatching {
            ServiceCompat.startForeground(this, DownloadNotifications.NOTIFICATION_ID, notification, type)
        }.onSuccess {
            foreground = true
        }.onFailure { error ->
            Log.w(TAG, "포그라운드 알림을 올리지 못했어요 — 알림 없이 저장만 계속합니다.", error)
            // 한 번도 포그라운드로 못 올라갔다면, 서비스 계약(startForegroundService → startForeground)을
            // 어긴 채 계속 떠 있지 않도록 서비스만 끝낸다. 저장 자체는 DownloadCenter가 계속한다.
            if (!foreground) stopSelf()
        }
    }

    /** 알림을 지우고 서비스를 끝낸다. */
    private fun stopWork() {
        foreground = false
        watcher?.cancel()
        watcher = null
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        DownloadNotifications.dismiss(this)
        stopSelf()
    }

    override fun onDestroy() {
        watcher?.cancel()
        watcher = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {

        /** 서비스에 "저장을 시작한다"고 알리는 액션. */
        const val ACTION_START = "com.kkabi.comicviewer.action.DOWNLOAD_START"

        /** 알림의 「취소」 버튼이 보내는 액션. */
        const val ACTION_CANCEL = "com.kkabi.comicviewer.action.DOWNLOAD_CANCEL"

        /** 작업이 없어진 것을 보고 끝내기까지 기다리는 시간. */
        private const val IDLE_STOP_DELAY_MS = 1500L

        private const val TAG = "DownloadService"

        /**
         * 서비스를 깨운다. 이미 떠 있으면 인텐트만 다시 전달한다.
         * 사용자가 화면에서 저장을 누른 직후에만 불리므로(포그라운드), Android 12+의 백그라운드 시작 제한에 걸리지 않는다.
         */
        fun ensureRunning(context: Context) {
            val intent = Intent(context, DownloadService::class.java).setAction(ACTION_START)
            runCatching { ContextCompat.startForegroundService(context, intent) }
                .onFailure { error ->
                    // 백그라운드 시작 제한 등으로 못 깨워도 저장 자체는 프로세스가 사는 동안 계속된다.
                    Log.w(TAG, "저장 서비스를 깨우지 못했어요.", error)
                }
        }
    }
}
