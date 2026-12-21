package app.saljjak

import android.app.Application
import android.content.Context
import androidx.lifecycle.ProcessLifecycleOwner
import app.saljjak.alert.AlertNotifier
import app.saljjak.backup.BackupManager
import app.saljjak.backup.ExportManager
import app.saljjak.capture.CapturePipeline
import app.saljjak.capture.ServiceStatus
import app.saljjak.data.db.AppDatabase
import app.saljjak.data.db.TrackedAppEntity
import app.saljjak.data.repo.MediaRepository
import app.saljjak.data.repo.MessageRepository
import app.saljjak.data.repo.RetentionManager
import app.saljjak.data.settings.AppSettings
import app.saljjak.data.settings.SettingsRepository
import app.saljjak.floating.FloatingController
import app.saljjak.security.AppLockManager
import app.saljjak.security.KeyManager
import app.saljjak.security.MediaCipher
import app.saljjak.security.PinVault
import app.saljjak.util.AppInfoCache
import app.saljjak.util.KnownApps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

/** 암호화 키를 연 뒤에만 사용할 수 있는 구성 요소 */
class Core(
    val db: AppDatabase,
    val media: MediaRepository,
    val messages: MessageRepository,
    val retention: RetentionManager,
    val backup: BackupManager,
    val export: ExportManager,
)

sealed interface CoreState {
    data object Loading : CoreState
    data class Ready(val core: Core) : CoreState
    data class KeyError(val failure: KeyManager.Failure) : CoreState
}

class AppContainer(val app: Application) {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = SettingsRepository(app)
    val keyManager = KeyManager(app)
    val pinVault = PinVault()
    val appInfo = AppInfoCache(app)

    val settingsState: StateFlow<AppSettings> = settings.flow.stateIn(
        appScope, SharingStarted.Eagerly, runBlocking { settings.current() }
    )

    private val _core = MutableStateFlow<CoreState>(CoreState.Loading)
    val core: StateFlow<CoreState> = _core

    val lockManager = AppLockManager(settingsState) { fg ->
        if (fg) floating.onAppForeground() else floating.onAppBackground()
    }
    val alerts by lazy { AlertNotifier(app) }
    val floating by lazy { FloatingController(app, this) }
    val pipeline by lazy { CapturePipeline(this) }

    fun start() {
        ProcessLifecycleOwner.get().lifecycle.addObserver(lockManager)
        appScope.launch(Dispatchers.IO) { openCore() }
        // 파이프라인을 미리 만들어 설정을 로딩해 둔다.
        appScope.launch { pipeline }
    }

    private suspend fun openCore() {
        _core.value = try {
            val keys = keyManager.loadOrCreate()
            val db = AppDatabase.open(app, keys.dbPassphrase.copyOf())
            // 실제로 DB를 열어 키가 맞는지 확인한다(열기 전에 키를 지우면 안 된다).
            db.openHelper.writableDatabase
            keys.dbPassphrase.fill(0)
            val media = MediaRepository(app, db, MediaCipher(keys.mediaKey))
            val messages = MessageRepository(db, media)
            val retention = RetentionManager(db, settings, messages, media)
            val core = Core(
                db = db, media = media, messages = messages, retention = retention,
                backup = BackupManager(app, db, media),
                export = ExportManager(app, db),
            )
            seedTrackedApps(core)
            CoreState.Ready(core)
        } catch (e: KeyManager.KeyUnavailableException) {
            CoreState.KeyError(e.failure)
        } catch (e: Exception) {
            ServiceStatus.onError("open:${e.javaClass.simpleName}")
            CoreState.KeyError(KeyManager.Failure.DECRYPT_FAILED)
        }
    }

    /** 처음 실행 시 설치된 주요 메신저를 기록 대상 후보로 등록한다(사용자가 시작 화면에서 확인·변경). */
    private suspend fun seedTrackedApps(core: Core) {
        if (settingsState.value.onboardingDone) return
        if (core.db.trackedApps().getAll().isNotEmpty()) return
        val now = System.currentTimeMillis()
        val installed = KnownApps.list.filter { appInfo.isInstalled(it.packageName) }
        core.db.trackedApps().insertIgnore(installed.map {
            TrackedAppEntity(it.packageName, appInfo.label(it.packageName) ?: it.label, enabled = true, addedAt = now)
        })
    }

    /** 암호화 키 오류 화면의 '다시 시도' */
    fun retryOpen() {
        if (core.value is CoreState.Ready) return
        _core.value = CoreState.Loading
        appScope.launch(Dispatchers.IO) { openCore() }
    }

    suspend fun awaitCore(): Core? = (core.first { it !is CoreState.Loading } as? CoreState.Ready)?.core

    fun coreOrNull(): Core? = (core.value as? CoreState.Ready)?.core

    /**
     * 모든 기록 데이터와 암호화 키를 삭제하고 새 키로 다시 시작한다.
     * (암호화 키를 쓸 수 없는 상황의 복구, 또는 설정의 '전체 기록 초기화')
     */
    suspend fun resetAllData() = withContext(Dispatchers.IO) {
        coreOrNull()?.db?.close()
        _core.value = CoreState.Loading
        listOf(KeyManager.DB_FILE_NAME, "${KeyManager.DB_FILE_NAME}-wal", "${KeyManager.DB_FILE_NAME}-shm", "${KeyManager.DB_FILE_NAME}-journal")
            .forEach { app.getDatabasePath(it).delete() }
        java.io.File(app.noBackupFilesDir, "media").deleteRecursively()
        keyManager.destroy()
        settings.clearForReset()
        openCore()
    }
}

val Context.container: AppContainer get() = (applicationContext as App).container
