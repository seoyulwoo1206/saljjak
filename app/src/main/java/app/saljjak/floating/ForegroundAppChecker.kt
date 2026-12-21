package app.saljjak.floating

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Process

/**
 * 현재 화면에 있는 앱 확인(플로팅 버튼 '특정 앱 사용 중 표시 제외' 기능 전용).
 * 사용 정보 접근 권한은 사용자가 이 기능을 켤 때만 요청한다. 권한이 없으면 null을 반환한다.
 * 새 메시지가 왔을 때 한 번만 조회한다(폴링하지 않음).
 */
class ForegroundAppChecker(private val context: Context) {

    fun hasPermission(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java) ?: return false
        val mode = if (android.os.Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun currentPackage(): String? {
        if (!hasPermission()) return null
        val usm = context.getSystemService(UsageStatsManager::class.java) ?: return null
        val end = System.currentTimeMillis()
        for (window in longArrayOf(10 * 60_000L, 6 * 60 * 60_000L)) {
            val events = usm.queryEvents(end - window, end) ?: continue
            val ev = UsageEvents.Event()
            var last: String? = null
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                if (ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED) last = ev.packageName
            }
            if (last != null) return last
        }
        return null
    }
}
