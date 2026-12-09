package com.kkabi.comicviewer.ui.novel

/**
 * 소설 서비스([NovelService])의 프로세스 범위 코루틴을 언제 닫을지 정하는 규칙.
 *
 * 서비스는 앱 하나에 하나(싱글톤)라 화면을 옮겨 다녀도 살아 있어야 한다 — 리더에서 시작한
 * 묶음 저장이 홈으로 나가도 이어지려면 그 스코프가 화면보다 오래 살아야 하기 때문이다.
 * 그래서 화면(ViewModel)이 사라졌다고 무조건 닫으면 안 되고, **진행 중인 작업이 없을 때만** 닫는다.
 *
 * 판단을 이 한 곳에 모아 두어 화면 코드가 같은 조건을 되풀이하지 않게 한다.
 */
object NovelServiceLifetime {

    /** 아직 끝나지 않은 일이 있어 서비스를 계속 살려 두어야 하는지. */
    fun keepsServiceAlive(batchRunning: Boolean, startPreparing: Boolean): Boolean =
        batchRunning || startPreparing

    /** 화면이 모두 사라졌을 때 서비스를 닫아도 되는지. */
    fun canShutdown(batchRunning: Boolean, startPreparing: Boolean): Boolean =
        !keepsServiceAlive(batchRunning, startPreparing)
}
