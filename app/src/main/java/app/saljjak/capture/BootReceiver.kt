package app.saljjak.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * 재부팅·앱 업데이트 후 알림 접근 서비스 재연결을 요청한다.
 * (보통 시스템이 자동으로 다시 연결하지만, One UI 절전 정책 등으로 늦어질 때를 대비한다.)
 * exported=false: 시스템 브로드캐스트만 받는다.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> ServiceStatus.requestRebind(context)
        }
    }
}
