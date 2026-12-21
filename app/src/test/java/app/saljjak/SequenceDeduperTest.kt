package app.saljjak

import app.saljjak.capture.SequenceDeduper
import org.junit.Assert.assertEquals
import org.junit.Test

class SequenceDeduperTest {
    private fun s(vararg t: String) = t.map { SequenceDeduper.signature("A", it) }

    @Test fun firstTime_nothingKnown() = assertEquals(0, SequenceDeduper().knownPrefix("k", s("a", "b")))

    @Test fun appendedMessage_onlyNewIsUnknown() {
        val d = SequenceDeduper()
        d.knownPrefix("k", s("a", "b"))
        assertEquals(2, d.knownPrefix("k", s("a", "b", "c")))
    }

    @Test fun repostWithoutChange_allKnown() {
        val d = SequenceDeduper()
        d.knownPrefix("k", s("a", "b"))
        assertEquals(2, d.knownPrefix("k", s("a", "b")))
    }

    @Test fun historyTrimmedFromFront() {
        val d = SequenceDeduper()
        d.knownPrefix("k", s("a", "b", "c"))
        assertEquals(2, d.knownPrefix("k", s("b", "c", "d")))
    }

    @Test fun genuinelyRepeatedSameText_isNew() {
        val d = SequenceDeduper()
        d.knownPrefix("k", s("ㅋㅋ"))
        assertEquals(1, d.knownPrefix("k", s("ㅋㅋ", "ㅋㅋ")))   // 두 번째 ㅋㅋ는 새 메시지
        assertEquals(2, d.knownPrefix("k", s("ㅋㅋ", "ㅋㅋ", "ㅋㅋ")))
    }

    @Test fun differentKeys_independent() {
        val d = SequenceDeduper()
        d.knownPrefix("k1", s("a"))
        assertEquals(0, d.knownPrefix("k2", s("a")))
    }

    @Test fun forgetAfterRemoval_sameTextIsNewAgain() {
        val d = SequenceDeduper()
        d.knownPrefix("k", s("ok"))
        d.forget("k")
        assertEquals(0, d.knownPrefix("k", s("ok")))
    }

    @Test fun senderMatters() {
        val d = SequenceDeduper()
        d.knownPrefix("k", listOf(SequenceDeduper.signature("엄마", "네")))
        assertEquals(0, d.knownPrefix("k", listOf(SequenceDeduper.signature("아빠", "네"))))
    }
}
