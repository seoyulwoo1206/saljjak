package app.saljjak.backup

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ExportFormat(val mime: String, val ext: String, val label: String) {
    TXT("text/plain", "txt", "텍스트(TXT)"),
    CSV("text/csv", "csv", "표(CSV)"),
    JSON("application/json", "json", "JSON"),
}

/** 내보내기 문자열 형식(순수 코드: 단위 테스트 대상) */
object ExportFormatter {
    private val dateTime = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.KOREA)

    fun formatTime(ts: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        dateTime.format(Instant.ofEpochMilli(ts).atZone(zone))

    fun csvEscape(s: String?): String {
        val v = s.orEmpty()
        // 스프레드시트 수식 주입 방지: =,+,-,@ 로 시작하면 작은따옴표를 붙인다.
        val safe = if (v.isNotEmpty() && v[0] in "=+-@\t\r") "'$v" else v
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + safe.replace("\"", "\"\"") + "\""
        } else safe
    }

    val CSV_HEADER = listOf("앱", "대화방", "발신자", "시각", "내용", "북마크", "메모").joinToString(",")

    fun csvRow(app: String, room: String, sender: String, ts: Long, text: String, bookmarked: Boolean, memo: String?, zone: ZoneId = ZoneId.systemDefault()): String =
        listOf(app, room, sender, formatTime(ts, zone), text, if (bookmarked) "Y" else "", memo.orEmpty())
            .joinToString(",") { csvEscape(it) }

    fun txtRoomHeader(room: String, app: String): String = "===== $room ($app) ====="

    fun txtLine(sender: String, ts: Long, text: String, memo: String?, zone: ZoneId = ZoneId.systemDefault()): String {
        val base = "[${formatTime(ts, zone)}] $sender: $text"
        return if (memo.isNullOrBlank()) base else "$base\n    (메모: $memo)"
    }
}
