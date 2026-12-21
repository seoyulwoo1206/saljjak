package app.saljjak

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import app.saljjak.data.settings.AppSettings
import app.saljjak.ui.AppRoot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.security.SecureRandom

class MainActivity : FragmentActivity() {

    /** 알림·플로팅에서 특정 대화방을 열도록 요청받은 경우 */
    val pendingRoom = MutableStateFlow<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) handleIntent(intent)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.CREATED) {
                combine(container.settingsState, container.lockManager.locked) { s, locked -> s to locked }
                    .collect { (s, locked) -> applyWindowPrivacy(s, locked) }
            }
        }

        setContent { AppRoot(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val roomId = intent.getLongExtra(EXTRA_ROOM_ID, -1)
        val token = intent.getStringExtra(EXTRA_TOKEN)
        // 다른 앱이 임의로 대화방을 열 수 없도록 이 앱이 만든 인텐트만 처리한다.
        if (roomId > 0 && token != null && token == intentToken(this)) {
            pendingRoom.value = roomId
        }
        intent.removeExtra(EXTRA_TOKEN)
    }

    private fun applyWindowPrivacy(s: AppSettings, locked: Boolean) {
        val hideRecents = s.hideInRecents || (s.lockEnabled && locked)
        // Android 13 미만에는 최근 앱 미리보기만 숨기는 API가 없어 FLAG_SECURE로 대신한다(스크린샷도 막힘).
        val secure = s.blockScreenshots || (Build.VERSION.SDK_INT < 33 && hideRecents)
        if (secure) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        // 최근 앱 화면에서 대화 내용이 보이지 않도록 미리보기 이미지를 숨긴다.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!hideRecents)
    }

    companion object {
        private const val EXTRA_ROOM_ID = "room_id"
        private const val EXTRA_TOKEN = "token"
        @Volatile private var cachedToken: String? = null

        private fun intentToken(context: Context): String {
            cachedToken?.let { return it }
            val prefs = context.applicationContext.getSharedPreferences("internal", Context.MODE_PRIVATE)
            val existing = prefs.getString("intent_token", null)
            val token = existing ?: ByteArray(16).also { SecureRandom().nextBytes(it) }
                .joinToString("") { "%02x".format(it) }
                .also { prefs.edit().putString("intent_token", it).apply() }
            cachedToken = token
            return token
        }

        fun roomIntent(context: Context, roomId: Long): Intent =
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_ROOM_ID, roomId)
                .putExtra(EXTRA_TOKEN, intentToken(context))
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
}
