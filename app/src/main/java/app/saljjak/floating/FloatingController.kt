package app.saljjak.floating

import android.app.Application
import android.content.Intent
import android.graphics.PixelFormat
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import app.saljjak.AppContainer
import app.saljjak.MainActivity
import app.saljjak.capture.ServiceStatus
import app.saljjak.data.db.MessageWithRoom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 플로팅 버튼(다른 앱 위에 표시).
 * - '다른 앱 위에 표시' 권한은 사용자가 이 기능을 켤 때만 요청한다.
 * - 새 메시지가 저장될 때만 표시·갱신한다(이벤트 기반).
 * - 앱 잠금이 걸린 상태에서는 메시지 내용을 보여주지 않는다.
 */
class FloatingController(private val app: Application, private val container: AppContainer) {
    /** 오버레이 전용 창 컨텍스트(권한이 있을 때만 만든다). */
    private var windowContext: android.content.Context? = null
    private val wm: WindowManager
        get() {
            val ctx = windowContext ?: run {
                val dm = app.getSystemService(android.hardware.display.DisplayManager::class.java)
                val display = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY)
                val displayCtx = app.createDisplayContext(display)
                (if (android.os.Build.VERSION.SDK_INT >= 30) {
                    displayCtx.createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
                } else displayCtx).also { windowContext = it }
            }
            return ctx.getSystemService(WindowManager::class.java)
        }
    private val viewContext: android.content.Context get() = windowContext ?: app
    private val scope = MainScope()
    private val checker = ForegroundAppChecker(app)

    private var bubbleView: ComposeView? = null
    private var bubbleOwner: OverlayOwner? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panelView: ComposeView? = null
    private var panelOwner: OverlayOwner? = null

    val unreadCount = MutableStateFlow(0)
    val panelItems = MutableStateFlow<List<MessageWithRoom>>(emptyList())
    val panelLocked = MutableStateFlow(false)

    @Volatile var appInForeground = false
        private set

    fun canDraw(): Boolean = Settings.canDrawOverlays(app)

    fun onAppForeground() {
        appInForeground = true
        hideAll()
    }

    fun onAppBackground() {
        appInForeground = false
    }

    /** 메인 스레드에서 호출 */
    fun onNewMessages(packages: Set<String>) {
        val s = container.settingsState.value
        val skip = when {
            !s.floatingEnabled -> "꺼짐"
            appInForeground -> "앱 사용 중이라 표시 안 함"
            !canDraw() -> "다른 앱 위에 표시 권한 없음"
            else -> null
        }
        if (skip != null) { ServiceStatus.onFloating(skip); return }
        scope.launch {
            if (s.floatingExcludedPackages.isNotEmpty()) {
                val fg = withContext(Dispatchers.IO) { checker.currentPackage() }
                if (fg != null && fg in s.floatingExcludedPackages) {
                    ServiceStatus.onFloating("제외 앱 사용 중이라 표시 안 함")
                    return@launch
                }
            }
            refreshCounts()
            if (unreadCount.value > 0) showBubble()
            else ServiceStatus.onFloating("확인 안 한 메시지 없음")
        }
    }

    /** 설정 화면의 미리보기 버튼 */
    fun showPreview() {
        if (!canDraw()) return
        scope.launch {
            refreshCounts()
            showBubble()
        }
    }

    private suspend fun refreshCounts() {
        val core = container.awaitCore() ?: return
        val (count, items) = withContext(Dispatchers.IO) {
            core.db.messages().totalUnread() to core.db.messages().latestUnread(8)
        }
        unreadCount.value = count
        panelLocked.value = container.lockManager.isLockedNow()
        panelItems.value = if (panelLocked.value) emptyList() else items
    }

    private fun screenSize(): Pair<Int, Int> {
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            return b.width() to b.height()
        }
        val dm = viewContext.resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }

    private fun dp(v: Int): Int = (v * app.resources.displayMetrics.density).roundToInt()

    private fun showBubble() {
        val s = container.settingsState.value
        val sizePx = dp(s.floatingSizeDp)
        if (bubbleView != null) {
            bubbleParams?.let { p ->
                if (p.width != sizePx) {
                    p.width = sizePx; p.height = sizePx
                    runCatching { wm.updateViewLayout(bubbleView, p) }
                }
            }
            ServiceStatus.onFloating("이미 표시 중 · 개수 갱신")
            return
        }
        val (sw, sh) = screenSize()
        val params = WindowManager.LayoutParams(
            sizePx, sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (s.floatingX >= 0) s.floatingX.coerceIn(0, sw - sizePx) else sw - sizePx - dp(4)
            y = if (s.floatingY >= 0) s.floatingY.coerceIn(0, sh - sizePx) else sh / 3
        }
        val owner = OverlayOwner()
        val view = ComposeView(viewContext).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
            setContent {
                FloatingBubble(
                    controller = this@FloatingController,
                    settings = container.settingsState,
                    onDrag = { dx, dy -> moveBy(dx, dy) },
                    onDragEnd = { snap() },
                    onTap = { togglePanel() },
                    onLongPress = { hideAll() },
                )
            }
        }
        owner.start()
        try {
            wm.addView(view, params)
            bubbleView = view
            bubbleOwner = owner
            bubbleParams = params
            ServiceStatus.onFloating("표시함")
        } catch (e: Exception) {
            owner.destroy()
            ServiceStatus.onFloating("표시 실패: ${e.javaClass.simpleName}")
        }
    }

    private fun moveBy(dx: Float, dy: Float) {
        val p = bubbleParams ?: return
        val v = bubbleView ?: return
        val (sw, sh) = screenSize()
        p.x = (p.x + dx.roundToInt()).coerceIn(0, (sw - p.width).coerceAtLeast(0))
        p.y = (p.y + dy.roundToInt()).coerceIn(0, (sh - p.height).coerceAtLeast(0))
        runCatching { wm.updateViewLayout(v, p) }
    }

    private fun snap() {
        val p = bubbleParams ?: return
        val v = bubbleView ?: return
        val s = container.settingsState.value
        if (s.floatingSnapToEdge) {
            val (sw, _) = screenSize()
            p.x = if (p.x + p.width / 2 < sw / 2) 0 else sw - p.width
            runCatching { wm.updateViewLayout(v, p) }
        }
        val x = p.x
        val y = p.y
        container.appScope.launch { container.settings.setFloatingPosition(x, y) }
    }

    private fun togglePanel() {
        if (panelView != null) {
            hidePanel()
            return
        }
        scope.launch {
            refreshCounts()
            val (sw, _) = screenSize()
            val width = minOf(sw - dp(32), dp(400))
            val params = WindowManager.LayoutParams(
                width, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.CENTER }
            val owner = OverlayOwner()
            val view = ComposeView(viewContext).apply {
                setViewTreeLifecycleOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindowOrReleasedFromPool)
                setContent {
                    FloatingPanel(
                        controller = this@FloatingController,
                        settings = container.settingsState,
                        onOpenApp = { roomId -> openApp(roomId) },
                        onMarkAllRead = { markAllRead() },
                        onClose = { hidePanel() },
                    )
                }
            }
            owner.start()
            try {
                wm.addView(view, params)
                panelView = view
                panelOwner = owner
            } catch (e: Exception) {
                owner.destroy()
            }
        }
    }

    private fun openApp(roomId: Long?) {
        val intent = if (roomId != null) MainActivity.roomIntent(app, roomId) else Intent(app, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { app.startActivity(intent) }
        hideAll()
    }

    private fun markAllRead() {
        container.appScope.launch {
            container.awaitCore()?.db?.messages()?.markAllRead()
            withContext(Dispatchers.Main) { hideAll() }
        }
    }

    private fun hidePanel() {
        panelView?.let { runCatching { wm.removeView(it) } }
        panelOwner?.destroy()
        panelView = null
        panelOwner = null
    }

    fun hideAll() {
        hidePanel()
        bubbleView?.let { runCatching { wm.removeView(it) } }
        bubbleOwner?.destroy()
        bubbleView = null
        bubbleOwner = null
        bubbleParams = null
    }
}

/** 오버레이 ComposeView에 필요한 최소한의 Lifecycle/SavedState 소유자 */
private class OverlayOwner : LifecycleOwner, SavedStateRegistryOwner {
    private val registry = LifecycleRegistry(this)
    private val controller = SavedStateRegistryController.create(this)
    override val lifecycle: Lifecycle get() = registry
    override val savedStateRegistry: SavedStateRegistry get() = controller.savedStateRegistry

    fun start() {
        controller.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
    }

    fun destroy() {
        if (registry.currentState != Lifecycle.State.INITIALIZED) {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }
}
