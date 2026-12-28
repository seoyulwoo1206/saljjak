package app.saljjak.capture

import android.app.Notification
import android.app.PendingIntent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.Deferred

/** 알림에서 추출한 데이터 + 이미지 원본(메모리) + 원본 앱 이동용 PendingIntent */
class Incoming(
    val raw: RawNotification,
    val picture: Bitmap?,
    val pictureIcon: Icon?,
    val contentIntent: PendingIntent?,
    val receivedAt: Long,
) {
    /** 알림이 사라지면 이미지 읽기 권한도 사라지므로 받자마자 읽어 둔 원본(uri → 내용) */
    val prefetched = HashMap<String, Deferred<ByteArray?>>()
}

object NotificationExtractor {

    fun extract(sbn: StatusBarNotification): Incoming {
        val n = sbn.notification
        val e = n.extras ?: Bundle.EMPTY

        val style = runCatching {
            NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
        }.getOrNull()

        val messages = style?.let { s ->
            val user = s.user
            (s.historicMessages + s.messages).map { m ->
                val person = m.person
                val isSelf = person == null ||
                    (user.key != null && person.key == user.key) ||
                    (user.key == null && person.key == null && person.name != null && person.name == user.name)
                RawMessage(
                    text = m.text?.toString(),
                    timestamp = m.timestamp,
                    senderName = person?.name?.toString(),
                    senderKey = person?.key,
                    isSelf = isSelf,
                    dataMimeType = m.dataMimeType,
                    dataUri = m.dataUri?.toString(),
                )
            }
        }.orEmpty()

        val picture: Bitmap? = runCatching {
            androidx.core.os.BundleCompat.getParcelable(e, Notification.EXTRA_PICTURE, Bitmap::class.java)
        }.getOrNull()
        val pictureIcon: Icon? = if (picture == null) runCatching {
            androidx.core.os.BundleCompat.getParcelable(e, "android.pictureIcon", Icon::class.java)
        }.getOrNull() else null

        val lines = e.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString() }
            .orEmpty()

        val raw = RawNotification(
            packageName = sbn.packageName,
            key = sbn.key,
            postTime = sbn.postTime,
            whenTime = n.`when`,
            isGroupSummary = (n.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
            isOngoing = (n.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
                (n.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0,
            category = n.category,
            title = e.getCharSequence(Notification.EXTRA_TITLE)?.toString()
                ?: e.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString(),
            text = e.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = e.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            subText = e.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            textLines = lines,
            hasMessagingStyle = style != null,
            conversationTitle = style?.conversationTitle?.toString(),
            isGroupConversation = style?.isGroupConversation,
            messages = messages,
            shortcutId = n.shortcutId,
            hasPicture = picture != null || pictureIcon != null,
        )
        return Incoming(raw, picture, pictureIcon, n.contentIntent, System.currentTimeMillis())
    }
}
