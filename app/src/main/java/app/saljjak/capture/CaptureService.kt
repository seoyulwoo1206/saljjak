package app.saljjak.capture

import android.app.NotificationManager
import android.content.ComponentName
import android.service.notification.StatusBarNotification
import android.service.notification.NotificationListenerService
import app.saljjak.container

/**
 * 알림 접근 서비스.
 *
 * - 시스템이 바인딩하는 이벤트 기반 서비스로, 폴링이나 상시 포그라운드 서비스를 쓰지 않는다.
 * - 알림을 취소하거나 알림의 동작(답장·읽음)을 실행하지 않으므로 원본 메신저의 읽음 상태에 영향을 주지 않는다.
 * - 기록 대상이 아닌 앱의 알림은 내용을 읽기 전에 버린다.
 */
class CaptureService : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        ServiceStatus.onConnected()
        // 서비스가 끊겨 있던 동안 게시된 알림 중 아직 알림창에 남은 것을 복구한다(중복은 DB에서 걸러진다).
        val active = runCatching { activeNotifications }.getOrNull().orEmpty()
        active.forEach { handle(it) }
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        ServiceStatus.onDisconnected()
        // 운영체제에 재연결을 요청한다. (보장되지 않으며, 상태는 진단 화면에 표시된다.)
        runCatching { requestRebind(ComponentName(this, CaptureService::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) handle(sbn)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName == packageName) return
        val pipeline = applicationContext.container.pipeline
        if (pipeline.shouldCapture(sbn.packageName)) pipeline.submitRemoved(sbn.key)
    }

    private fun handle(sbn: StatusBarNotification) {
        ServiceStatus.onEvent()
        if (sbn.packageName == packageName) {
            if (sbn.tag == SELF_TEST_TAG) {
                ServiceStatus.onSelfTest()
                getSystemService(NotificationManager::class.java)?.cancel(SELF_TEST_TAG, SELF_TEST_ID)
            }
            return
        }
        ServiceStatus.onPackageSeen(sbn.packageName)
        val pipeline = applicationContext.container.pipeline
        // 기록 대상이 아니면 알림 내용을 추출하지 않고 즉시 버린다.
        if (!pipeline.shouldCapture(sbn.packageName)) return
        val incoming = runCatching { NotificationExtractor.extract(sbn) }.getOrElse {
            ServiceStatus.onError("extract:${it.javaClass.simpleName}")
            return
        }
        pipeline.submit(incoming)
    }

    companion object {
        const val SELF_TEST_TAG = "saljjak_selftest"
        const val SELF_TEST_ID = 9001
    }
}
