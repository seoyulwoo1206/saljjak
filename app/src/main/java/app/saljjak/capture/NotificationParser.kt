package app.saljjak.capture

import app.saljjak.data.db.MessageKind
import java.security.MessageDigest

/** 안드로이드 Notification에서 뽑아낸 순수 데이터(테스트 가능하도록 Android 타입을 쓰지 않는다). */
data class RawMessage(
    val text: String?,
    val timestamp: Long,
    val senderName: String?,
    val senderKey: String?,
    /** MessagingStyle에서 '나(기기 사용자)'가 보낸 메시지 */
    val isSelf: Boolean,
    val dataMimeType: String? = null,
    val dataUri: String? = null,
)

data class RawNotification(
    val packageName: String,
    val key: String,
    val postTime: Long,
    val whenTime: Long,
    val isGroupSummary: Boolean,
    val isOngoing: Boolean,
    val category: String?,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val subText: String?,
    val textLines: List<String>,
    val hasMessagingStyle: Boolean,
    val conversationTitle: String?,
    val isGroupConversation: Boolean?,
    val messages: List<RawMessage>,
    val shortcutId: String?,
    val hasPicture: Boolean,
)

sealed interface ImageSource {
    data class Uri(val uri: String, val mimeType: String) : ImageSource
    /** BigPictureStyle 등 알림 자체에 포함된 그림 */
    data object NotificationPicture : ImageSource
}

data class ParsedMessage(
    val roomKey: String,
    val roomTitle: String,
    val isGroup: Boolean,
    val sender: String,
    val text: String,
    val timestamp: Long,
    val kind: Int,
    val image: ImageSource?,
    val dedupKey: String,
    /** 이미지가 붙기 전(글만 있을 때)의 dedupKey. 이미지가 없으면 dedupKey와 같다. */
    val textDedupKey: String = dedupKey,
    val isMine: Boolean = false,
)

/**
 * 알림 → 메시지 변환 규칙.
 *
 * 1) MessagingStyle(카카오톡·삼성 메시지·Google 메시지·텔레그램·WhatsApp 등 대부분의 메신저)
 *    - 알림 하나에 최근 메시지 여러 개가 들어 있으므로 메시지 단위로 분리한다.
 *    - 메시지마다 (앱, 대화방, 발신자, 메신저가 기록한 시각, 내용) 해시로 중복을 막는다.
 *      → 알림이 갱신·재게시되어 같은 메시지가 다시 들어와도 한 번만 저장된다.
 *      → 같은 내용을 여러 번 받아도 메신저 기록 시각이 다르므로 각각 저장된다.
 * 2) 일반 알림(제목/본문)
 *    - 제목=발신자, 본문=내용. 알림의 when 시각을 기준으로 중복을 막는다.
 */
object NotificationParser {
    const val KAKAO = "com.kakao.talk"
    /** 내가 보낸 메시지의 발신자 표시 */
    const val SELF_NAME = "나"
    private const val MAX_TEXT = 100_000

    private val SKIP_CATEGORIES = setOf(
        "service", "progress", "transport", "navigation", "status", "sys", "alarm",
        "stopwatch", "location_sharing", "workout", "call",
    )

    fun parse(n: RawNotification, messagesOnly: Boolean): List<ParsedMessage> {
        if (n.isGroupSummary || n.isOngoing) return emptyList()
        if (n.category != null && n.category in SKIP_CATEGORIES) return emptyList()

        if (n.hasMessagingStyle && n.messages.isNotEmpty()) {
            // 내 메시지만 있으면 상대 이름을 알 수 없으므로, 대화방을 확실히 구분할 수 있을 때만 저장한다.
            val roomKnown = n.messages.any { !it.isSelf } || !n.shortcutId.isNullOrBlank() || n.conversationTitle?.clean() != null
            return if (roomKnown) parseMessaging(n, n.messages) else emptyList()
        }
        if (messagesOnly && n.category != "msg") return emptyList()
        return parsePlain(n)
    }

    private fun parseMessaging(n: RawNotification, msgs: List<RawMessage>): List<ParsedMessage> {
        val kakaoRoom = if (n.packageName == KAKAO) n.subText?.clean() else null
        val convTitle = n.conversationTitle?.clean() ?: kakaoRoom
        val isGroup = n.isGroupConversation ?: (convTitle != null)
        val firstSender = msgs.firstNotNullOfOrNull { m -> if (m.isSelf) null else m.senderName?.clean() }
        val roomTitle = when {
            convTitle != null -> convTitle
            !isGroup && firstSender != null -> firstSender
            else -> n.title?.clean() ?: firstSender ?: "알 수 없는 대화"
        }
        val roomKey = roomKeyOf(n.shortcutId, roomTitle)

        // 알림에 그림이 있지만 MessagingStyle 메시지에 데이터 URI가 없으면 가장 최근 메시지에 붙인다.
        val attachPictureTo = if (n.hasPicture && msgs.none { it.isImage() }) msgs.filter { !it.isSelf }.maxByOrNull { it.timestamp } else null
        val repeats = HashMap<String, Int>()

        return msgs.mapNotNull { m ->
            val sender = if (m.isSelf) SELF_NAME else m.senderName?.clean() ?: if (!isGroup) roomTitle else "알 수 없음"
            val image: ImageSource? = when {
                m.isImage() -> ImageSource.Uri(m.dataUri!!, m.dataMimeType!!)
                m === attachPictureTo -> ImageSource.NotificationPicture
                else -> null
            }
            var text = m.text?.cleanBody().orEmpty()
            if (text.isEmpty() && image == null) return@mapNotNull null
            if (text.isEmpty()) text = "사진"
            val ts = if (m.timestamp > 0) m.timestamp else n.postTime
            // 시각을 초 단위로 기록하는 메신저에서 같은 초에 사진 여러 장이 오면 모두 같은 키가 되므로 순번을 붙인다.
            val textKey = dedupKey(n.packageName, roomKey, sender, ts, text, null)
            val nth = repeats.merge(textKey, 1, Int::plus)!! - 1
            val suffix = if (nth == 0) "" else "#$nth"
            ParsedMessage(
                roomKey = roomKey,
                roomTitle = roomTitle,
                isGroup = isGroup,
                sender = sender,
                text = text,
                timestamp = ts,
                kind = kindOf(text, image),
                image = image,
                dedupKey = dedupKey(n.packageName, roomKey, sender, ts, text, m.dataMimeType) + suffix,
                textDedupKey = textKey + suffix,
                isMine = m.isSelf,
            )
        }
    }

    private fun parsePlain(n: RawNotification): List<ParsedMessage> {
        val title = n.title?.clean() ?: return emptyList()
        val kakaoRoom = if (n.packageName == KAKAO) n.subText?.clean() else null
        val roomTitle = kakaoRoom ?: title
        val isGroup = kakaoRoom != null
        val roomKey = roomKeyOf(n.shortcutId, roomTitle)
        val ts = if (n.whenTime > 0) n.whenTime else n.postTime
        val body = (n.bigText ?: n.text)?.cleanBody()

        if (body.isNullOrEmpty() && n.textLines.isNotEmpty()) {
            // InboxStyle: 줄 단위로 저장. 줄에는 개별 시각이 없으므로 알림 시각 + 줄 순서로 구분한다.
            return n.textLines.mapIndexedNotNull { i, line ->
                val t = line.cleanBody()
                if (t.isEmpty()) null else ParsedMessage(
                    roomKey = roomKey, roomTitle = roomTitle, isGroup = isGroup, sender = title,
                    text = t, timestamp = ts, kind = MessageKind.TEXT, image = null,
                    dedupKey = dedupKey(n.packageName, roomKey, title, ts, "$i|$t", null),
                )
            }
        }
        val image = if (n.hasPicture) ImageSource.NotificationPicture else null
        if (body.isNullOrEmpty() && image == null) return emptyList()
        val text = if (body.isNullOrEmpty()) "사진" else body
        return listOf(
            ParsedMessage(
                roomKey = roomKey, roomTitle = roomTitle, isGroup = isGroup, sender = title,
                text = text, timestamp = ts, kind = kindOf(text, image), image = image,
                dedupKey = dedupKey(n.packageName, roomKey, title, ts, text, null),
            )
        )
    }

    fun roomKeyOf(shortcutId: String?, roomTitle: String): String =
        if (!shortcutId.isNullOrBlank()) "s:$shortcutId" else "t:$roomTitle"

    private fun RawMessage.isImage() =
        dataUri != null && dataMimeType != null && dataMimeType.startsWith("image/")

    private fun kindOf(text: String, image: ImageSource?): Int = when {
        image == null -> MessageKind.TEXT
        text.contains("이모티콘") || text.contains("emoticon", ignoreCase = true) || text.contains("스티커") ->
            MessageKind.EMOTICON
        else -> MessageKind.IMAGE
    }

    fun dedupKey(pkg: String, roomKey: String, sender: String, ts: Long, text: String, mime: String?): String {
        val md = MessageDigest.getInstance("SHA-256")
        val s = listOf(pkg, roomKey, sender, ts.toString(), text, mime.orEmpty()).joinToString("\u0001")
        return md.digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    private fun String.clean(): String? = trim().replace(Regex("[\\u200B-\\u200D\\uFEFF]"), "").ifEmpty { null }

    private fun String.cleanBody(): String = trim().let { if (it.length > MAX_TEXT) it.take(MAX_TEXT) else it }
}
