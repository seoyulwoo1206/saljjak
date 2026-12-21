package app.saljjak.capture

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

/** 알림 접근 서비스 상태(같은 프로세스 안에서만 유효한 메모리 상태). */
object ServiceStatus {
    data class State(
        val connected: Boolean = false,
        val lastConnectedAt: Long = 0,
        val lastDisconnectedAt: Long = 0,
        val lastEventAt: Long = 0,
        val capturedThisProcess: Int = 0,
        val droppedNoKey: Int = 0,
        val selfTestReceivedAt: Long = 0,
        val lastError: String? = null,
        /** 플로팅 버튼 마지막 판단 결과(진단용, 내용 없음) */
        val floatingNote: String? = null,
    )

    fun onFloating(note: String) = _state.update { it.copy(floatingNote = note) }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    /**
     * 이번 실행 중 알림을 보낸 앱의 패키지 이름(메모리에만, 최대 60개).
     * 알림 내용은 포함하지 않으며 디스크에 저장하지 않는다. '기록할 앱' 선택을 돕는 용도.
     */
    private val _recentPackages = MutableStateFlow<List<String>>(emptyList())
    val recentPackages: StateFlow<List<String>> = _recentPackages

    fun onPackageSeen(pkg: String) {
        val cur = _recentPackages.value
        if (cur.firstOrNull() == pkg) return
        _recentPackages.value = (listOf(pkg) + cur.filter { it != pkg }).take(60)
    }

    fun onConnected() = _state.update { it.copy(connected = true, lastConnectedAt = System.currentTimeMillis()) }
    fun onDisconnected() = _state.update { it.copy(connected = false, lastDisconnectedAt = System.currentTimeMillis()) }
    fun onEvent() = _state.update { it.copy(lastEventAt = System.currentTimeMillis()) }
    fun onCaptured(n: Int) = _state.update { it.copy(capturedThisProcess = it.capturedThisProcess + n) }
    fun onDroppedNoKey() = _state.update { it.copy(droppedNoKey = it.droppedNoKey + 1) }
    fun onSelfTest() = _state.update { it.copy(selfTestReceivedAt = System.currentTimeMillis()) }
    /** 오류 종류만 기록한다(메시지 내용은 절대 포함하지 않는다). */
    fun onError(kind: String) = _state.update { it.copy(lastError = kind) }

    fun isPermissionGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun requestRebind(context: Context) {
        if (isPermissionGranted(context)) {
            runCatching {
                NotificationListenerService.requestRebind(ComponentName(context, CaptureService::class.java))
            }
        }
    }
}
