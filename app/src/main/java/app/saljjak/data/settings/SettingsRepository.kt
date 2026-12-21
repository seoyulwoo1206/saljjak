package app.saljjak.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/**
 * 민감하지 않은 앱 설정. 메시지 내용, 키워드, 제외 대상 등 민감한 데이터는 암호화 DB에 저장한다.
 * PIN은 Keystore에 묶인 검증값만 저장한다.
 */
data class AppSettings(
    val onboardingDone: Boolean = false,
    val capturePaused: Boolean = false,
    val saveImages: Boolean = true,
    val theme: ThemeMode = ThemeMode.LIGHT,
    val fontScale: Float = 1.0f,
    // 잠금
    val lockEnabled: Boolean = false,
    val biometricEnabled: Boolean = false,
    val lockTimeoutSec: Int = 0,
    val pinVerifier: String? = null,
    val pinFailCount: Int = 0,
    val pinLockedUntil: Long = 0,
    val hideInRecents: Boolean = true,
    val blockScreenshots: Boolean = false,
    // 키워드 알림
    val keywordAlertsEnabled: Boolean = true,
    val hideAlertContentOnLockscreen: Boolean = true,
    // 플로팅
    val floatingEnabled: Boolean = false,
    val floatingSizeDp: Int = 54,
    val floatingAlpha: Float = 0.92f,
    val floatingSnapToEdge: Boolean = true,
    val floatingX: Int = -1,
    val floatingY: Int = -1,
    val floatingExcludedPackages: Set<String> = emptySet(),
    // 저장 공간
    val messageRetentionDays: Int = 0,
    val imageRetentionDays: Int = 0,
    val lastCleanupAt: Long = 0,
    // 진단
    val lastCapturedAt: Long = 0,
)

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

class SettingsRepository(context: Context) {
    private val store = context.applicationContext.dataStore

    private object K {
        val onboardingDone = booleanPreferencesKey("onboarding_done")
        val capturePaused = booleanPreferencesKey("capture_paused")
        val saveImages = booleanPreferencesKey("save_images")
        val theme = stringPreferencesKey("theme")
        val fontScale = floatPreferencesKey("font_scale")
        val lockEnabled = booleanPreferencesKey("lock_enabled")
        val biometricEnabled = booleanPreferencesKey("biometric_enabled")
        val lockTimeoutSec = intPreferencesKey("lock_timeout_sec")
        val pinVerifier = stringPreferencesKey("pin_verifier")
        val pinFailCount = intPreferencesKey("pin_fail_count")
        val pinLockedUntil = longPreferencesKey("pin_locked_until")
        val hideInRecents = booleanPreferencesKey("hide_in_recents")
        val blockScreenshots = booleanPreferencesKey("block_screenshots")
        val keywordAlertsEnabled = booleanPreferencesKey("keyword_alerts_enabled")
        val hideAlertContent = booleanPreferencesKey("hide_alert_content")
        val floatingEnabled = booleanPreferencesKey("floating_enabled")
        val floatingSizeDp = intPreferencesKey("floating_size_dp")
        val floatingAlpha = floatPreferencesKey("floating_alpha")
        val floatingSnap = booleanPreferencesKey("floating_snap")
        val floatingX = intPreferencesKey("floating_x")
        val floatingY = intPreferencesKey("floating_y")
        val floatingExcluded = stringSetPreferencesKey("floating_excluded")
        val messageRetentionDays = intPreferencesKey("message_retention_days")
        val imageRetentionDays = intPreferencesKey("image_retention_days")
        val lastCleanupAt = longPreferencesKey("last_cleanup_at")
        val lastCapturedAt = longPreferencesKey("last_captured_at")
    }

    val flow: Flow<AppSettings> = store.data.map { p ->
        val d = AppSettings()
        AppSettings(
            onboardingDone = p[K.onboardingDone] ?: d.onboardingDone,
            capturePaused = p[K.capturePaused] ?: d.capturePaused,
            saveImages = p[K.saveImages] ?: d.saveImages,
            theme = p[K.theme]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: d.theme,
            fontScale = p[K.fontScale] ?: d.fontScale,
            lockEnabled = p[K.lockEnabled] ?: d.lockEnabled,
            biometricEnabled = p[K.biometricEnabled] ?: d.biometricEnabled,
            lockTimeoutSec = p[K.lockTimeoutSec] ?: d.lockTimeoutSec,
            pinVerifier = p[K.pinVerifier],
            pinFailCount = p[K.pinFailCount] ?: 0,
            pinLockedUntil = p[K.pinLockedUntil] ?: 0,
            hideInRecents = p[K.hideInRecents] ?: d.hideInRecents,
            blockScreenshots = p[K.blockScreenshots] ?: d.blockScreenshots,
            keywordAlertsEnabled = p[K.keywordAlertsEnabled] ?: d.keywordAlertsEnabled,
            hideAlertContentOnLockscreen = p[K.hideAlertContent] ?: d.hideAlertContentOnLockscreen,
            floatingEnabled = p[K.floatingEnabled] ?: d.floatingEnabled,
            floatingSizeDp = p[K.floatingSizeDp] ?: d.floatingSizeDp,
            floatingAlpha = p[K.floatingAlpha] ?: d.floatingAlpha,
            floatingSnapToEdge = p[K.floatingSnap] ?: d.floatingSnapToEdge,
            floatingX = p[K.floatingX] ?: d.floatingX,
            floatingY = p[K.floatingY] ?: d.floatingY,
            floatingExcludedPackages = p[K.floatingExcluded] ?: emptySet(),
            messageRetentionDays = p[K.messageRetentionDays] ?: 0,
            imageRetentionDays = p[K.imageRetentionDays] ?: 0,
            lastCleanupAt = p[K.lastCleanupAt] ?: 0,
            lastCapturedAt = p[K.lastCapturedAt] ?: 0,
        )
    }

    suspend fun current(): AppSettings = flow.first()

    suspend fun setOnboardingDone(v: Boolean) = store.edit { it[K.onboardingDone] = v }
    suspend fun setCapturePaused(v: Boolean) = store.edit { it[K.capturePaused] = v }
    suspend fun setSaveImages(v: Boolean) = store.edit { it[K.saveImages] = v }
    suspend fun setTheme(v: ThemeMode) = store.edit { it[K.theme] = v.name }
    suspend fun setFontScale(v: Float) = store.edit { it[K.fontScale] = v.coerceIn(0.8f, 1.4f) }

    suspend fun enableLock(pinVerifier: String) = store.edit {
        it[K.pinVerifier] = pinVerifier
        it[K.lockEnabled] = true
        it[K.pinFailCount] = 0
        it[K.pinLockedUntil] = 0
    }

    suspend fun disableLock() = store.edit {
        it.remove(K.pinVerifier)
        it[K.lockEnabled] = false
        it[K.biometricEnabled] = false
        it[K.pinFailCount] = 0
        it[K.pinLockedUntil] = 0
    }

    suspend fun setBiometricEnabled(v: Boolean) = store.edit { it[K.biometricEnabled] = v }
    suspend fun setLockTimeoutSec(v: Int) = store.edit { it[K.lockTimeoutSec] = v }
    suspend fun recordPinFailure(failCount: Int, lockedUntil: Long) = store.edit {
        it[K.pinFailCount] = failCount
        it[K.pinLockedUntil] = lockedUntil
    }
    suspend fun resetPinFailures() = store.edit {
        it[K.pinFailCount] = 0
        it[K.pinLockedUntil] = 0
    }

    suspend fun setHideInRecents(v: Boolean) = store.edit { it[K.hideInRecents] = v }
    suspend fun setBlockScreenshots(v: Boolean) = store.edit { it[K.blockScreenshots] = v }
    suspend fun setKeywordAlertsEnabled(v: Boolean) = store.edit { it[K.keywordAlertsEnabled] = v }
    suspend fun setHideAlertContent(v: Boolean) = store.edit { it[K.hideAlertContent] = v }

    suspend fun setFloatingEnabled(v: Boolean) = store.edit { it[K.floatingEnabled] = v }
    suspend fun setFloatingSize(v: Int) = store.edit { it[K.floatingSizeDp] = v.coerceIn(40, 80) }
    suspend fun setFloatingAlpha(v: Float) = store.edit { it[K.floatingAlpha] = v.coerceIn(0.3f, 1f) }
    suspend fun setFloatingSnap(v: Boolean) = store.edit { it[K.floatingSnap] = v }
    suspend fun setFloatingPosition(x: Int, y: Int) = store.edit {
        it[K.floatingX] = x
        it[K.floatingY] = y
    }
    suspend fun setFloatingExcluded(v: Set<String>) = store.edit { it[K.floatingExcluded] = v }

    suspend fun setMessageRetentionDays(v: Int) = store.edit { it[K.messageRetentionDays] = v }
    suspend fun setImageRetentionDays(v: Int) = store.edit { it[K.imageRetentionDays] = v }
    suspend fun setLastCleanupAt(v: Long) = store.edit { it[K.lastCleanupAt] = v }
    suspend fun setLastCapturedAt(v: Long) = store.edit { it[K.lastCapturedAt] = v }

    /** 전체 초기화 시 기록과 관련된 상태만 지운다(테마 등 화면 설정은 유지). */
    suspend fun clearForReset() = store.edit {
        it.remove(K.lastCleanupAt)
        it.remove(K.lastCapturedAt)
        it.remove(K.floatingExcluded)
    }
}
