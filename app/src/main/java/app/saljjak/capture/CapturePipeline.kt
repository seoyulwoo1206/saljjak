package app.saljjak.capture

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.graphics.drawable.toBitmap
import app.saljjak.AppContainer
import app.saljjak.Core
import app.saljjak.data.db.ExclusionEntity
import app.saljjak.data.db.ExclusionType
import app.saljjak.data.db.KeywordRuleEntity
import app.saljjak.data.db.MediaStatus
import app.saljjak.data.db.TrackedAppEntity
import app.saljjak.data.repo.MessageRepository
import app.saljjak.data.settings.AppSettings
import app.saljjak.CoreState
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 알림 처리 파이프라인.
 * 서비스(메인 스레드)는 알림을 추출해 채널에 넣기만 하고, 저장은 단일 코루틴이 묶음(batch)으로 처리한다.
 *  - 짧은 시간에 수십 개가 와도 하나의 트랜잭션으로 저장 → 디스크 쓰기·배터리 소모 최소화
 *  - 단일 소비자이므로 대화방 생성 경쟁 조건이 없다.
 */
class CapturePipeline(private val container: AppContainer) {
    private val context: Context = container.app
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val channel = Channel<Any>(Channel.UNLIMITED) // Incoming 또는 Removed

    @Volatile private var loaded = false
    @Volatile private var tracked: Map<String, TrackedAppEntity> = emptyMap()
    @Volatile private var exclusions: List<ExclusionEntity> = emptyList()
    @Volatile private var rules: List<KeywordRuleEntity> = emptyList()
    @Volatile private var settings: AppSettings = AppSettings()
    private val loadedFlow = MutableStateFlow(false)
    private val sequenceDeduper = SequenceDeduper()
    private var lastCapturedWrite = 0L

    /** 원본 앱 이동용 PendingIntent(메모리에만 보관, 최근 300개 대화방). */
    private val contentIntents = object : LinkedHashMap<String, PendingIntent>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PendingIntent>?) = size > 300
    }

    init {
        scope.launch(errorHandler) { container.settings.flow.collect { settings = it } }
        // 암호화 DB 상태가 바뀔 때마다(초기화·복구 후 포함) 새 DB로 다시 시작한다.
        scope.launch(errorHandler) {
            container.core.collectLatest { state ->
                when (state) {
                    CoreState.Loading -> resetLoaded() // 그동안 들어온 알림은 채널에 쌓아 둔다
                    is CoreState.KeyError -> {
                        resetLoaded()
                        // 암호화 키를 쓸 수 없으면 저장하지 않고 버린다(내용을 기록하지 않음).
                        for (ignored in channel) ServiceStatus.onDroppedNoKey()
                    }
                    is CoreState.Ready -> try {
                        coroutineScope {
                            val core = state.core
                            resetLoaded()
                            launch { core.db.trackedApps().observeAll().collect { list -> tracked = list.associateBy { it.packageName }; markLoaded() } }
                            launch { core.db.exclusions().observeAll().collect { exclusions = it } }
                            launch { core.db.keywordRules().observeAll().collect { rules = it } }
                            loadedFlow.first { it }
                            processLoop(core)
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // DB가 닫힌 경우 등: 다음 상태 변화(재오픈)를 기다린다.
                        ServiceStatus.onError("pipeline:${e.javaClass.simpleName}")
                    }
                }
            }
        }
    }

    private val errorHandler get() = CoroutineExceptionHandler { _, e -> ServiceStatus.onError("pipeline:${e.javaClass.simpleName}") }

    private fun resetLoaded() {
        loaded = false
        loadedFlow.value = false
    }

    private fun markLoaded() {
        loaded = true
        loadedFlow.value = true
    }

    /** 메인 스레드에서 호출: 내용을 읽기 전에 기록 대상인지 판단한다. 설정 로딩 전에는 일단 받아두고 나중에 거른다. */
    fun shouldCapture(pkg: String): Boolean {
        if (!loaded) return true
        if (settings.capturePaused) return false
        return tracked[pkg]?.enabled == true
    }

    /** 최근에 미리 읽은 이미지(알림이 갱신될 때마다 같은 이미지를 다시 읽지 않도록). 메인 스레드에서만 접근한다. */
    private val prefetchedUris = object : LinkedHashMap<String, Unit>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?) = size > 100
    }

    private fun prefetchImages(incoming: Incoming) {
        if (!loaded || !settings.saveImages) return
        val core = (container.core.value as? CoreState.Ready)?.core ?: return
        incoming.raw.messages.filter { it.dataMimeType?.startsWith("image/") == true }.takeLast(MAX_PREFETCH).forEach { m ->
            val uri = m.dataUri ?: return@forEach
            if (prefetchedUris.put("$uri|${m.timestamp}", Unit) != null) return@forEach
            incoming.prefetched[uri] = scope.async { core.media.readUri(uri) }
        }
    }

    fun submit(incoming: Incoming) {
        prefetchImages(incoming)
        channel.trySend(incoming)
    }

    private class Removed(val key: String)

    /** 알림이 사라지면 그 알림의 '이미 본 메시지 순서' 기억을 비운다(게시 이벤트와 순서를 지키도록 같은 채널 사용). */
    fun submitRemoved(key: String) {
        channel.trySend(Removed(key))
    }

    private suspend fun processLoop(core: Core) {
        while (true) {
            val first = channel.receive()
            val batch = ArrayList<Any>().apply { add(first) }
            delay(BATCH_WINDOW_MS)
            while (batch.size < MAX_BATCH) {
                val next = channel.tryReceive().getOrNull() ?: break
                batch += next
            }
            try {
                processBatch(core, batch)
            } catch (e: Exception) {
                ServiceStatus.onError("batch:${e.javaClass.simpleName}")
            }
        }
    }

    private suspend fun processBatch(core: Core, events: List<Any>) {
        val s = settings
        if (s.capturePaused) return
        val parsed = ArrayList<MessageRepository.Item>()
        val prefetched = HashMap<String, Deferred<ByteArray?>>()
        val pictures = HashMap<String, Incoming>() // dedupKey → 이미지 원본을 가진 알림
        for (ev in events) {
            if (ev is Removed) { sequenceDeduper.forget(ev.key); continue }
            val inc = ev as? Incoming ?: continue
            val app = tracked[inc.raw.packageName] ?: continue
            if (!app.enabled) continue
            prefetched += inc.prefetched
            val msgs = NotificationParser.parse(inc.raw, app.messagesOnly)
            var known = 0
            if (inc.raw.hasMessagingStyle && msgs.isNotEmpty()) {
                // 같은 알림의 갱신이면 이미 본 앞부분을 건너뛴다(메시지 시각을 새로 매기는 앱 대비).
                known = sequenceDeduper.knownPrefix(inc.raw.key, msgs.map { SequenceDeduper.signature(it.sender, it.text) })
            }
            for ((i, m) in msgs.withIndex()) {
                // 이미 본 메시지라도 사진이 나중에 붙었을 수 있으므로 사진이 있으면 확인한다.
                if (i < known && m.image == null) continue
                if (isExcluded(inc.raw.packageName, m)) continue
                parsed += MessageRepository.Item(inc.raw.packageName, m, imageOnly = i < known)
                if (m.image == ImageSource.NotificationPicture) pictures[m.dedupKey] = inc
                inc.contentIntent?.let { pi ->
                    synchronized(contentIntents) { contentIntents["${inc.raw.packageName}|${m.roomKey}"] = pi }
                }
            }
        }
        if (parsed.isEmpty()) return

        val receivedAt = System.currentTimeMillis()
        val inserted = core.messages.insertBatch(parsed, receivedAt)
        if (inserted.isEmpty()) return

        // 이미지 저장(DB 트랜잭션 밖에서 처리)
        for (ins in inserted) {
            val img = ins.parsed.image ?: continue
            val mime = (img as? ImageSource.Uri)?.mimeType ?: "image/*"
            if (!s.saveImages) {
                if (!ins.hadFailedImage) core.media.recordStatus(ins.messageId, ins.roomId, MediaStatus.DISABLED, mime, receivedAt)
                continue
            }
            val data: Pair<ByteArray, String>? = when (img) {
                is ImageSource.Uri -> (prefetched[img.uri]?.await() ?: core.media.readUri(img.uri))?.let { it to img.mimeType }
                ImageSource.NotificationPicture -> pictures[ins.parsed.dedupKey]?.let { inc ->
                    val bmp: Bitmap? = inc.picture ?: runCatching {
                        inc.pictureIcon?.loadDrawable(context)?.toBitmap()
                    }.getOrNull()
                    bmp?.let { core.media.encodeBitmap(it) }
                }
            }
            if (data == null) {
                if (!ins.hadFailedImage) core.media.recordStatus(ins.messageId, ins.roomId, MediaStatus.UNAVAILABLE, mime, receivedAt)
            } else {
                runCatching { core.media.save(ins.messageId, ins.roomId, data.first, data.second, receivedAt) }
                    .onFailure { core.media.recordStatus(ins.messageId, ins.roomId, MediaStatus.UNAVAILABLE, mime, receivedAt) }
            }
        }

        val fresh = inserted.filter { it.isNew }
        if (fresh.isEmpty()) return
        ServiceStatus.onCaptured(fresh.size)
        if (receivedAt - lastCapturedWrite > 60_000) {
            lastCapturedWrite = receivedAt
            container.settings.setLastCapturedAt(receivedAt)
        }

        // 내가 보낸 메시지에는 키워드 알림·플로팅 버튼을 띄우지 않는다.
        val received = fresh.filter { !it.parsed.isMine }
        if (s.keywordAlertsEnabled && received.isNotEmpty()) {
            container.alerts.onNewMessages(received, rules, s.hideAlertContentOnLockscreen)
        }
        if (received.isNotEmpty()) withContext(Dispatchers.Main) {
            container.floating.onNewMessages(received.map { it.packageName }.toSet())
        }
        runCatching { core.retention.runIfDue(receivedAt) }
    }

    private fun isExcluded(pkg: String, m: ParsedMessage): Boolean = exclusions.any { e ->
        e.packageName == pkg && when (e.type) {
            ExclusionType.SENDER -> !m.isMine && e.value.equals(m.sender, ignoreCase = true)
            ExclusionType.ROOM -> e.value == m.roomKey
            else -> false
        }
    }

    fun hasDirectLink(pkg: String, roomKey: String): Boolean =
        synchronized(contentIntents) { contentIntents.containsKey("$pkg|$roomKey") }

    /**
     * 원본 앱 열기. 알림이 가리키던 대화방으로 바로 이동할 수 있으면 그렇게 하고,
     * 불가능하면(앱 재시작 후 등) 앱 첫 화면을 연다. 사용자가 명시적으로 누를 때만 호출된다.
     */
    fun openOriginal(activityContext: Context, pkg: String, roomKey: String): Boolean {
        val pi = synchronized(contentIntents) { contentIntents["$pkg|$roomKey"] }
        if (pi != null) {
            try {
                val options = ActivityOptions.makeBasic()
                if (Build.VERSION.SDK_INT >= 36) {
                    options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE)
                } else if (Build.VERSION.SDK_INT >= 34) {
                    @Suppress("DEPRECATION")
                    options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                }
                pi.send(activityContext, 0, null, null, null, null, options.toBundle())
                return true
            } catch (e: Exception) {
                synchronized(contentIntents) { contentIntents.remove("$pkg|$roomKey") }
            }
        }
        val launch = activityContext.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching { activityContext.startActivity(launch) }.isSuccess
    }

    companion object {
        private const val BATCH_WINDOW_MS = 150L
        private const val MAX_BATCH = 300
        private const val MAX_PREFETCH = 10
    }
}
