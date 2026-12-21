package app.saljjak.alert

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import app.saljjak.MainActivity
import app.saljjak.R
import app.saljjak.capture.CaptureService
import app.saljjak.data.db.KeywordRuleEntity
import app.saljjak.data.repo.MessageRepository

/** 키워드·발신자 알림. 이 앱이 게시하는 알림은 자신의 알림 수집 대상에서 제외된다. */
class AlertNotifier(private val context: Context) {

    private val nm = context.getSystemService(NotificationManager::class.java)
    private val recent = HashMap<Int, Pair<Long, Int>>() // id → (마지막 알림 시각, 누적 건수)

    init {
        createChannels()
    }

    private fun createChannels() {
        val channels = listOf(
            NotificationChannel(CH_SOUND_VIBRATE, "키워드 알림 (소리+진동)", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(true)
            },
            NotificationChannel(CH_SOUND, "키워드 알림 (소리)", NotificationManager.IMPORTANCE_HIGH).apply {
                enableVibration(false)
                vibrationPattern = null
            },
            NotificationChannel(CH_VIBRATE, "키워드 알림 (진동)", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null)
                enableVibration(true)
            },
            NotificationChannel(CH_SILENT, "키워드 알림 (무음)", NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                enableVibration(false)
            },
            NotificationChannel(CH_DIAG, "진단", NotificationManager.IMPORTANCE_LOW).apply {
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        channels.forEach { it.setShowBadge(it.id != CH_DIAG) }
        nm.createNotificationChannels(channels)
    }

    fun canPost(): Boolean =
        NotificationManagerCompat.from(context).areNotificationsEnabled() &&
            (android.os.Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun onNewMessages(
        inserted: List<MessageRepository.Inserted>,
        rules: List<KeywordRuleEntity>,
        hideOnLockscreen: Boolean,
    ) {
        if (inserted.isEmpty() || rules.isEmpty() || !canPost()) return
        val alertRules = rules.filter { it.enabled }.map { it.toAlertRule() }
        if (alertRules.isEmpty()) return
        for (msg in inserted) {
            val (rule, hits) = KeywordMatcher.firstMatch(
                alertRules,
                AlertCandidate(msg.packageName, msg.roomId, msg.parsed.sender, msg.parsed.text),
            ) ?: continue
            post(rule, hits, msg, hideOnLockscreen)
        }
    }

    private fun post(rule: AlertRule, hits: List<String>, msg: MessageRepository.Inserted, hideOnLockscreen: Boolean) {
        val id = (31 * msg.roomId + rule.id).toInt() and 0x7fffffff
        val now = System.currentTimeMillis()
        val prev = recent[id]
        // 같은 대화방·규칙으로 연속 수신 시 알림을 새로 울리지 않고 내용만 갱신한다.
        val burst = prev != null && now - prev.first < BURST_WINDOW_MS
        val count = if (prev != null && now - prev.first < COUNT_RESET_MS) prev.second + 1 else 1
        recent[id] = now to count
        if (recent.size > 200) recent.keys.take(100).forEach { recent.remove(it) }

        val channel = when {
            rule.sound && rule.vibrate -> CH_SOUND_VIBRATE
            rule.sound -> CH_SOUND
            rule.vibrate -> CH_VIBRATE
            else -> CH_SILENT
        }
        val title = buildString {
            append(rule.name.ifBlank { "키워드 알림" })
            if (hits.isNotEmpty()) append(" · ").append(hits.joinToString(", "))
        }
        val body = "${msg.parsed.sender}: ${msg.parsed.text}"
        val contentIntent = PendingIntent.getActivity(
            context, id,
            MainActivity.roomIntent(context, msg.roomId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val publicVersion = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle("키워드 알림")
            .setContentText("새 메시지가 있습니다")
            .build()

        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle(title)
            .setContentText(body)
            .setSubText(if (count > 1) "${msg.roomName} · ${count}건" else msg.roomName)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .setOnlyAlertOnce(burst)
            .setWhen(msg.parsed.timestamp)
            .setShowWhen(true)
            .setGroup(GROUP)
            .setVisibility(if (hideOnLockscreen) NotificationCompat.VISIBILITY_PRIVATE else NotificationCompat.VISIBILITY_PUBLIC)
            .apply { if (hideOnLockscreen) setPublicVersion(publicVersion) }
            .build()
        runCatching { nm.notify(id, n) }
    }

    /** 진단: 알림 접근 서비스가 실제로 알림을 받는지 확인하는 테스트 알림(저장되지 않음). */
    fun postSelfTest(): Boolean {
        if (!canPost()) return false
        val n = NotificationCompat.Builder(context, CH_DIAG)
            .setSmallIcon(R.drawable.ic_stat_message)
            .setContentTitle("수집 상태 점검")
            .setContentText("이 알림은 자동으로 사라집니다")
            .setTimeoutAfter(15_000)
            .build()
        runCatching { nm.notify(CaptureService.SELF_TEST_TAG, CaptureService.SELF_TEST_ID, n) }
        return true
    }

    companion object {
        const val CH_SOUND_VIBRATE = "kw_sound_vibrate"
        const val CH_SOUND = "kw_sound"
        const val CH_VIBRATE = "kw_vibrate"
        const val CH_SILENT = "kw_silent"
        const val CH_DIAG = "diagnostics"
        private const val GROUP = "keyword_alerts"
        private const val BURST_WINDOW_MS = 20_000L
        private const val COUNT_RESET_MS = 10 * 60_000L

        fun KeywordRuleEntity.toAlertRule() = AlertRule(
            id = id, name = name, keywords = AlertRule.splitKeywords(keywords), matchAll = matchAll,
            senders = AlertRule.splitSenders(senderFilter), roomId = roomId, packageName = packageName,
            sound = sound, vibrate = vibrate, enabled = enabled,
        )
    }
}
