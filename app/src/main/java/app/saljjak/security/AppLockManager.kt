package app.saljjak.security

import android.os.SystemClock
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.saljjak.data.settings.AppSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 앱 잠금 상태. ProcessLifecycleOwner로 앱 전체의 포그라운드/백그라운드 전환을 감지한다.
 * 백그라운드로 간 뒤 설정한 시간이 지나 다시 열면 잠근다.
 */
class AppLockManager(
    private val settings: StateFlow<AppSettings>,
    private val onForegroundChanged: (Boolean) -> Unit,
) : DefaultLifecycleObserver {

    private val _locked = MutableStateFlow(settings.value.lockEnabled)
    val locked: StateFlow<Boolean> = _locked

    private var backgroundAt: Long? = null
    private var externalAllowedUntil = 0L

    override fun onStart(owner: LifecycleOwner) {
        val s = settings.value
        val bg = backgroundAt
        backgroundAt = null
        val now = SystemClock.elapsedRealtime()
        if (s.lockEnabled && bg != null && now - bg >= s.lockTimeoutSec * 1000L && now > externalAllowedUntil) {
            _locked.value = true
        }
        externalAllowedUntil = 0
        onForegroundChanged(true)
    }

    override fun onStop(owner: LifecycleOwner) {
        backgroundAt = SystemClock.elapsedRealtime()
        onForegroundChanged(false)
    }

    /** 파일 선택기·시스템 설정처럼 사용자가 앱에서 직접 연 화면에서 돌아올 때는 잠그지 않는다. */
    fun allowExternalScreen() {
        externalAllowedUntil = SystemClock.elapsedRealtime() + 5 * 60_000L
    }

    fun unlock() {
        _locked.value = false
    }

    fun lockNow() {
        if (settings.value.lockEnabled) _locked.value = true
    }

    fun onLockDisabled() {
        _locked.value = false
    }

    /** 앱이 백그라운드에 있어도 잠금 시간이 지났으면 잠긴 것으로 본다(플로팅 미리보기 제한용). */
    fun isLockedNow(): Boolean {
        val s = settings.value
        if (!s.lockEnabled) return false
        if (_locked.value) return true
        val bg = backgroundAt ?: return false
        return SystemClock.elapsedRealtime() - bg >= s.lockTimeoutSec * 1000L
    }
}
