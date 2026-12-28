package app.saljjak

import app.saljjak.alert.AlertCandidate
import app.saljjak.alert.AlertRule
import app.saljjak.alert.KeywordMatcher
import app.saljjak.backup.ExportFormatter
import app.saljjak.data.db.ChatMessage
import app.saljjak.data.db.MessageEntity
import app.saljjak.security.PinHasher
import app.saljjak.ui.chat.ChatItem
import app.saljjak.ui.chat.ChatViewModel
import app.saljjak.ui.chat.likePattern
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneOffset

class KeywordMatcherTest {
    private fun rule(
        keywords: String = "", all: Boolean = false, senders: String? = null, roomId: Long? = null,
        pkg: String? = null, enabled: Boolean = true,
    ) = AlertRule(1, "r", AlertRule.splitKeywords(keywords), all, AlertRule.splitSenders(senders), roomId, pkg, true, true, enabled)

    private val c = AlertCandidate("com.kakao.talk", 7, "엄마", "오늘 저녁 긴급 회의 있어")

    @Test fun anyKeyword() = assertEquals(listOf("긴급"), KeywordMatcher.match(rule("급식\n긴급"), c))
    @Test fun allKeywords() {
        assertNotNull(KeywordMatcher.match(rule("긴급, 회의", all = true), c))
        assertNull(KeywordMatcher.match(rule("긴급, 점심", all = true), c))
    }
    @Test fun caseAndSpaceInsensitive() {
        val c2 = c.copy(text = "URGENT   meeting")
        assertNotNull(KeywordMatcher.match(rule("urgent meeting"), c2))
    }
    @Test fun senderOnlyRule() {
        assertEquals(emptyList<String>(), KeywordMatcher.match(rule(senders = "아빠, 엄마"), c))
        assertNull(KeywordMatcher.match(rule(senders = "아빠"), c))
    }
    @Test fun roomAndAppFilters() {
        assertNotNull(KeywordMatcher.match(rule("긴급", roomId = 7), c))
        assertNull(KeywordMatcher.match(rule("긴급", roomId = 8), c))
        assertNull(KeywordMatcher.match(rule("긴급", pkg = "org.telegram.messenger"), c))
    }
    @Test fun disabledOrConditionless_neverMatch() {
        assertNull(KeywordMatcher.match(rule("긴급", enabled = false), c))
        assertNull(KeywordMatcher.match(rule(), c))
        assertFalse(rule().hasCondition)
    }
    @Test fun firstMatchOnly() {
        val r1 = rule("없음").copy(id = 1)
        val r2 = rule("긴급").copy(id = 2)
        val r3 = rule("회의").copy(id = 3)
        assertEquals(2L, KeywordMatcher.firstMatch(listOf(r1, r2, r3), c)?.first?.id)
    }
}

class ExportFormatterTest {
    @Test fun csvEscaping() {
        assertEquals("plain", ExportFormatter.csvEscape("plain"))
        assertEquals("\"a,b\"", ExportFormatter.csvEscape("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", ExportFormatter.csvEscape("say \"hi\""))
        assertEquals("\"line1\nline2\"", ExportFormatter.csvEscape("line1\nline2"))
        assertEquals("", ExportFormatter.csvEscape(null))
    }
    @Test fun csvFormulaInjectionNeutralized() {
        assertEquals("'=HYPERLINK(1)", ExportFormatter.csvEscape("=HYPERLINK(1)"))
        assertEquals("'+1", ExportFormatter.csvEscape("+1"))
        assertEquals("'@x", ExportFormatter.csvEscape("@x"))
    }
    @Test fun rowAndTxtFormat() {
        val ts = Instant.parse("2026-12-21T03:04:05Z").toEpochMilli()
        assertEquals(
            "카카오톡,가족방,엄마,2026-12-21 03:04:05,\"안녕, 잘 지내?\",Y,",
            ExportFormatter.csvRow("카카오톡", "가족방", "엄마", ts, "안녕, 잘 지내?", true, null, ZoneOffset.UTC),
        )
        assertEquals("[2026-12-21 03:04:05] 엄마: 안녕\n    (메모: 중요)", ExportFormatter.txtLine("엄마", ts, "안녕", "중요", ZoneOffset.UTC))
    }
}

class PinHasherTest {
    private val binder: (ByteArray) -> ByteArray = { MessageDigest.getInstance("SHA-256").digest(it) }

    @Test fun verifyCorrectAndWrong() {
        val stored = PinHasher.create("482913".toCharArray(), binder, iterations = 1000)
        assertTrue(PinHasher.verify("482913".toCharArray(), stored, binder))
        assertFalse(PinHasher.verify("482914".toCharArray(), stored, binder))
        assertFalse(stored.contains("482913"))
    }
    @Test fun saltMakesHashesDiffer() {
        assertFalse(PinHasher.create("1234".toCharArray(), binder, 1000) == PinHasher.create("1234".toCharArray(), binder, 1000))
    }
    @Test fun malformedStoredValue_rejected() {
        assertFalse(PinHasher.verify("1234".toCharArray(), "garbage", binder))
        assertFalse(PinHasher.verify("1234".toCharArray(), "v1:x:y:z", binder))
    }
    @Test fun pinValidation() {
        assertTrue(PinHasher.isValidPin("1234"))
        assertFalse(PinHasher.isValidPin("123"))
        assertFalse(PinHasher.isValidPin("12a4"))
    }
}

class ChatLogicTest {
    private fun cm(id: Long, ts: Long) = ChatMessage(
        MessageEntity(id = id, roomId = 1, packageName = "p", sender = "s", text = "t$id", timestamp = ts, receivedAt = ts, dedupKey = "k$id"),
        null, null, null, null,
    )

    @Test fun dateSeparatorsAndNewMarker() {
        val day = 86_400_000L
        // 최신순: 3(둘째 날), 2(첫째 날), 1(첫째 날)
        val msgs = listOf(cm(3, day + 10), cm(2, 20), cm(1, 10))
        val items = ChatViewModel.buildItems(msgs, firstUnreadId = 2) { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate() }
        val kinds = items.map {
            when (it) {
                is ChatItem.Msg -> "m${it.m.message.id}"
                is ChatItem.DateSep -> "d"
                ChatItem.NewMarker -> "new"
            }
        }
        assertEquals(listOf("m3", "d", "m2", "new", "m1", "d"), kinds)
    }

    @Test fun likePatternEscapesWildcards() {
        assertNull(likePattern("   "))
        assertEquals("%abc%", likePattern(" abc "))
        assertEquals("%50\\%\\_off%", likePattern("50%_off"))
    }
}

class ChatImageSizeTest {
    @Test
    fun keepsOriginalRatio_soNothingIsCropped() {
        for ((w, h) in listOf(4000 to 3000, 1080 to 2400, 500 to 500, 1600 to 600)) {
            val (dw, dh) = app.saljjak.ui.chat.chatImageSize(w, h)
            org.junit.Assert.assertEquals(w.toFloat() / h, dw / dh, 0.01f)
            org.junit.Assert.assertTrue(dw <= 240f && dh <= 360f)
        }
    }

    @Test
    fun extremeOrBrokenSizes_stayVisible() {
        for ((w, h) in listOf(100 to 10000, 10000 to 100, 0 to 0)) {
            val (dw, dh) = app.saljjak.ui.chat.chatImageSize(w, h)
            org.junit.Assert.assertTrue(dw in 72f..240f && dh in 72f..360f)
        }
    }
}
