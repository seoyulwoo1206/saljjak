package app.saljjak.capture

import java.security.MessageDigest

/**
 * 같은 알림(알림 키)이 갱신될 때 이미 본 메시지를 걸러낸다(순수 코드: 단위 테스트 대상).
 *
 * 메신저 알림은 보통 '이전 메시지들 + 새 메시지'를 다시 게시한다. 대부분은 메시지 시각을 그대로 유지하므로
 * DB의 dedupKey로 충분하지만, 다시 게시할 때 시각을 새로 매기는 앱도 있다.
 * 그래서 직전에 본 메시지 순서(발신자+내용의 짧은 해시)를 알림 키별로 기억해 두고,
 * '직전 목록의 끝부분 == 새 목록의 앞부분'으로 가장 길게 겹치는 부분을 이미 본 것으로 처리한다.
 * 같은 내용이 실제로 다시 온 경우(예: ㅋㅋ, ㅋㅋ)는 겹침 뒤에 새로 붙으므로 그대로 저장된다.
 *
 * 메시지 내용 자체는 보관하지 않고 해시만 메모리에 둔다(최근 500개 알림).
 */
class SequenceDeduper(private val maxKeys: Int = 500) {
    private val seen = object : LinkedHashMap<String, List<String>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<String>>?) = size > maxKeys
    }

    /** @return 새 목록 중 '이미 본' 앞부분의 길이. 호출 후 상태는 새 목록으로 갱신된다. */
    @Synchronized
    fun knownPrefix(notificationKey: String, signatures: List<String>): Int {
        val prev = seen[notificationKey]
        seen[notificationKey] = signatures.takeLast(100)
        if (prev.isNullOrEmpty()) return 0
        val max = minOf(prev.size, signatures.size)
        for (k in max downTo 1) {
            var match = true
            for (i in 0 until k) {
                if (prev[prev.size - k + i] != signatures[i]) { match = false; break }
            }
            if (match) return k
        }
        return 0
    }

    @Synchronized
    fun forget(notificationKey: String) {
        seen.remove(notificationKey)
    }

    companion object {
        fun signature(sender: String, text: String): String {
            val d = MessageDigest.getInstance("SHA-256").digest("$sender\u0001$text".toByteArray(Charsets.UTF_8))
            return d.copyOfRange(0, 8).joinToString("") { "%02x".format(it) }
        }
    }
}
