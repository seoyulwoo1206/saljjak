package app.saljjak

import app.saljjak.capture.ImageSource
import app.saljjak.capture.NotificationParser
import app.saljjak.capture.RawMessage
import app.saljjak.capture.RawNotification
import app.saljjak.data.db.MessageKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationParserTest {

    private fun raw(
        pkg: String = "com.kakao.talk",
        messages: List<RawMessage> = emptyList(),
        conversationTitle: String? = null,
        isGroup: Boolean? = null,
        title: String? = null,
        text: String? = null,
        bigText: String? = null,
        subText: String? = null,
        lines: List<String> = emptyList(),
        shortcutId: String? = null,
        summary: Boolean = false,
        ongoing: Boolean = false,
        category: String? = "msg",
        hasPicture: Boolean = false,
        whenTime: Long = 1_000L,
    ) = RawNotification(
        packageName = pkg, key = "k", postTime = 2_000L, whenTime = whenTime, isGroupSummary = summary,
        isOngoing = ongoing, category = category, title = title, text = text, bigText = bigText, subText = subText,
        textLines = lines, hasMessagingStyle = messages.isNotEmpty(), conversationTitle = conversationTitle,
        isGroupConversation = isGroup, messages = messages, shortcutId = shortcutId, hasPicture = hasPicture,
    )

    private fun msg(text: String?, ts: Long, sender: String?, self: Boolean = false, mime: String? = null, uri: String? = null) =
        RawMessage(text, ts, sender, sender?.let { "key:$it" }, self, mime, uri)

    @Test
    fun kakaoOneToOne_usesShortcutAndSenderAsRoom() {
        val out = NotificationParser.parse(
            raw(messages = listOf(msg("안녕", 100, "홍길동")), isGroup = false, shortcutId = "room123"), false
        )
        assertEquals(1, out.size)
        val m = out[0]
        assertEquals("s:room123", m.roomKey)
        assertEquals("홍길동", m.roomTitle)
        assertEquals("홍길동", m.sender)
        assertFalse(m.isGroup)
        assertEquals(100L, m.timestamp)
    }

    @Test
    fun groupChat_distinguishesSenders() {
        val out = NotificationParser.parse(
            raw(
                messages = listOf(msg("밥 먹자", 100, "엄마"), msg("좋아", 101, "아빠"), msg("나도", 102, "동생")),
                conversationTitle = "가족방", isGroup = true,
            ),
            false,
        )
        assertEquals(listOf("엄마", "아빠", "동생"), out.map { it.sender })
        assertTrue(out.all { it.isGroup && it.roomTitle == "가족방" && it.roomKey == "t:가족방" })
    }

    @Test
    fun updatedNotification_producesSameDedupKeysForOldMessages() {
        val first = NotificationParser.parse(raw(messages = listOf(msg("1", 100, "A"))), false)
        val second = NotificationParser.parse(raw(messages = listOf(msg("1", 100, "A"), msg("2", 200, "A"))), false)
        assertEquals(first[0].dedupKey, second[0].dedupKey)
        assertNotEquals(second[0].dedupKey, second[1].dedupKey)
    }

    @Test
    fun sameTextDifferentTime_isNotDeduplicated() {
        val out = NotificationParser.parse(raw(messages = listOf(msg("ㅋㅋ", 100, "A"), msg("ㅋㅋ", 101, "A"))), false)
        assertEquals(2, out.map { it.dedupKey }.distinct().size)
    }

    @Test
    fun selfMessages_areMarkedMine_andDoNotNameTheRoom() {
        val out = NotificationParser.parse(raw(messages = listOf(msg("내 답장", 100, null, self = true), msg("상대", 101, "B"))), false)
        assertEquals(listOf("내 답장", "상대"), out.map { it.text })
        assertEquals(listOf(true, false), out.map { it.isMine })
        assertEquals(listOf("나", "B"), out.map { it.sender })
        assertTrue(out.all { it.roomTitle == "B" })
    }

    @Test
    fun onlySelfMessages_savedOnlyWhenRoomIsKnown() {
        val known = NotificationParser.parse(raw(messages = listOf(msg("내 답장", 100, null, self = true)), shortcutId = "r1"), false)
        assertEquals("s:r1", known.single().roomKey)
        val onlySelf = NotificationParser.parse(raw(messages = listOf(msg("내 답장", 100, null, self = true))), false)
        assertTrue(onlySelf.isEmpty())
    }

    @Test
    fun photosInSameSecond_getDistinctStableKeys() {
        val photos = listOf(1, 2, 3).map { msg("사진", 1000, "A", mime = "image/jpeg", uri = "content://x/$it") }
        val out = NotificationParser.parse(raw(messages = photos), false)
        assertEquals(3, out.map { it.dedupKey }.distinct().size)
        // 알림이 갱신돼도 같은 키
        val again = NotificationParser.parse(raw(messages = photos + msg("끝", 2000, "A")), false)
        assertEquals(out.map { it.dedupKey }, again.take(3).map { it.dedupKey })
    }

    @Test
    fun imageAddedLater_pointsToEarlierTextMessage() {
        val before = NotificationParser.parse(raw(messages = listOf(msg("사진을 보냈습니다.", 1000, "A"))), false).single()
        val after = NotificationParser.parse(raw(messages = listOf(msg("사진을 보냈습니다.", 1000, "A", mime = "image/jpeg", uri = "content://x/1"))), false).single()
        assertNotEquals(before.dedupKey, after.dedupKey)
        assertEquals(before.dedupKey, after.textDedupKey)
    }

    @Test
    fun summaryAndOngoingAndServiceCategories_areSkipped() {
        assertTrue(NotificationParser.parse(raw(title = "A", text = "x", summary = true), false).isEmpty())
        assertTrue(NotificationParser.parse(raw(title = "A", text = "x", ongoing = true), false).isEmpty())
        assertTrue(NotificationParser.parse(raw(title = "A", text = "x", category = "service"), false).isEmpty())
        assertTrue(NotificationParser.parse(raw(title = "A", text = "x", category = "progress"), false).isEmpty())
    }

    @Test
    fun plainNotification_fallback() {
        val out = NotificationParser.parse(raw(pkg = "com.example", title = "김철수", text = "짧은 글", bigText = "긴 전체 글", category = null), false)
        assertEquals(1, out.size)
        assertEquals("긴 전체 글", out[0].text)
        assertEquals("김철수", out[0].sender)
        assertEquals("t:김철수", out[0].roomKey)
        assertEquals(1_000L, out[0].timestamp)
    }

    @Test
    fun messagesOnly_skipsNonMessageNotifications() {
        assertTrue(NotificationParser.parse(raw(pkg = "com.example", title = "광고", text = "할인", category = "promo"), true).isEmpty())
        assertEquals(1, NotificationParser.parse(raw(pkg = "com.example", title = "A", text = "B", category = "msg"), true).size)
        // MessagingStyle은 messagesOnly여도 기록
        assertEquals(1, NotificationParser.parse(raw(pkg = "com.example", messages = listOf(msg("x", 1, "A")), category = null), true).size)
    }

    @Test
    fun kakaoPlain_withSubText_isGroupRoom() {
        val out = NotificationParser.parse(raw(title = "홍길동", text = "안녕", subText = "동창회"), false)
        assertEquals("동창회", out[0].roomTitle)
        assertEquals("홍길동", out[0].sender)
        assertTrue(out[0].isGroup)
    }

    @Test
    fun imageMessage_withUri() {
        val out = NotificationParser.parse(raw(messages = listOf(msg(null, 100, "A", mime = "image/jpeg", uri = "content://x/1"))), false)
        assertEquals("사진", out[0].text)
        assertEquals(MessageKind.IMAGE, out[0].kind)
        assertEquals(ImageSource.Uri("content://x/1", "image/jpeg"), out[0].image)
    }

    @Test
    fun notificationPicture_attachedToLatestMessage_andEmoticonDetected() {
        val out = NotificationParser.parse(
            raw(messages = listOf(msg("이전", 100, "A"), msg("이모티콘을 보냈습니다.", 200, "A")), hasPicture = true), false
        )
        assertEquals(null, out[0].image)
        assertEquals(ImageSource.NotificationPicture, out[1].image)
        assertEquals(MessageKind.EMOTICON, out[1].kind)
    }

    @Test
    fun inboxStyleLines_storedSeparately() {
        val out = NotificationParser.parse(raw(pkg = "com.example", title = "그룹", lines = listOf("A: 1", "B: 2", "  "), category = null), false)
        assertEquals(listOf("A: 1", "B: 2"), out.map { it.text })
        assertEquals(2, out.map { it.dedupKey }.distinct().size)
    }

    @Test
    fun burstOfFiftyMessages_allUnique() {
        val msgs = (1..50).map { msg("메시지 $it", 1000L + it, if (it % 2 == 0) "A" else "B") }
        val out = NotificationParser.parse(raw(messages = msgs, conversationTitle = "단톡", isGroup = true), false)
        assertEquals(50, out.size)
        assertEquals(50, out.map { it.dedupKey }.distinct().size)
    }

    @Test
    fun differentRooms_sameTextAndTime_areDifferentKeys() {
        val a = NotificationParser.parse(raw(messages = listOf(msg("hi", 100, "A")), shortcutId = "r1"), false)
        val b = NotificationParser.parse(raw(messages = listOf(msg("hi", 100, "A")), shortcutId = "r2"), false)
        assertNotEquals(a[0].dedupKey, b[0].dedupKey)
    }

    @Test
    fun emptyTextWithoutImage_isSkipped() {
        assertTrue(NotificationParser.parse(raw(messages = listOf(msg("   ", 100, "A"))), false).isEmpty())
        assertTrue(NotificationParser.parse(raw(pkg = "com.example", title = "A", text = null, category = null), false).isEmpty())
    }
}
