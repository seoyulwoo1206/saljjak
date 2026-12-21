package app.saljjak.alert

/** 키워드 알림 규칙 판정(순수 코드: 단위 테스트 대상). */
data class AlertRule(
    val id: Long,
    val name: String,
    val keywords: List<String>,
    val matchAll: Boolean,
    val senders: List<String>,
    val roomId: Long?,
    val packageName: String?,
    val sound: Boolean,
    val vibrate: Boolean,
    val enabled: Boolean,
) {
    /** 조건이 하나도 없는 규칙은 모든 메시지에 울리므로 허용하지 않는다. */
    val hasCondition: Boolean get() = keywords.isNotEmpty() || senders.isNotEmpty() || roomId != null || packageName != null

    companion object {
        fun splitKeywords(raw: String): List<String> =
            raw.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        fun splitSenders(raw: String?): List<String> =
            raw.orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    }
}

data class AlertCandidate(
    val packageName: String,
    val roomId: Long,
    val sender: String,
    val text: String,
)

object KeywordMatcher {
    private fun norm(s: String) = s.lowercase().replace(Regex("\\s+"), " ")

    /** 일치하면 일치한 키워드 목록(키워드 조건이 없으면 빈 목록)을, 불일치면 null을 반환한다. */
    fun match(rule: AlertRule, c: AlertCandidate): List<String>? {
        if (!rule.enabled || !rule.hasCondition) return null
        if (rule.packageName != null && rule.packageName != c.packageName) return null
        if (rule.roomId != null && rule.roomId != c.roomId) return null
        if (rule.senders.isNotEmpty()) {
            val sender = norm(c.sender)
            if (rule.senders.none { sender.contains(norm(it)) }) return null
        }
        if (rule.keywords.isEmpty()) return emptyList()
        val text = norm(c.text)
        val hits = rule.keywords.filter { text.contains(norm(it)) }
        return when {
            rule.matchAll && hits.size == rule.keywords.size -> hits
            !rule.matchAll && hits.isNotEmpty() -> hits
            else -> null
        }
    }

    /** 여러 규칙 중 처음 일치한 규칙 하나만 사용한다(한 메시지에 알림 한 번). */
    fun firstMatch(rules: List<AlertRule>, c: AlertCandidate): Pair<AlertRule, List<String>>? {
        for (r in rules) {
            val m = match(r, c)
            if (m != null) return r to m
        }
        return null
    }
}
