package app.saljjak.ui.common

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeFormat {
    private val zone: ZoneId get() = ZoneId.systemDefault()
    private val timeFmt = DateTimeFormatter.ofPattern("a h:mm", Locale.KOREA)
    private val monthDay = DateTimeFormatter.ofPattern("M월 d일", Locale.KOREA)
    private val fullDate = DateTimeFormatter.ofPattern("yyyy. M. d.", Locale.KOREA)
    private val dayHeader = DateTimeFormatter.ofPattern("yyyy년 M월 d일 EEEE", Locale.KOREA)
    private val dateTime = DateTimeFormatter.ofPattern("yyyy. M. d. a h:mm", Locale.KOREA)

    fun localDate(ts: Long): LocalDate = Instant.ofEpochMilli(ts).atZone(zone).toLocalDate()

    /** 목록용: 오늘이면 시각, 어제, 올해면 월일, 그 외 연월일 */
    fun short(ts: Long): String {
        val d = localDate(ts)
        val today = LocalDate.now(zone)
        return when {
            d == today -> timeFmt.format(Instant.ofEpochMilli(ts).atZone(zone))
            d == today.minusDays(1) -> "어제"
            d.year == today.year -> monthDay.format(d)
            else -> fullDate.format(d)
        }
    }

    fun time(ts: Long): String = timeFmt.format(Instant.ofEpochMilli(ts).atZone(zone))
    fun dayHeader(ts: Long): String = dayHeader.format(Instant.ofEpochMilli(ts).atZone(zone))
    fun dateTime(ts: Long): String = dateTime.format(Instant.ofEpochMilli(ts).atZone(zone))
    fun date(ts: Long): String = fullDate.format(Instant.ofEpochMilli(ts).atZone(zone))

    fun bytes(b: Long): String = when {
        b < 1024 -> "$b B"
        b < 1024 * 1024 -> "%.1f KB".format(b / 1024.0)
        b < 1024L * 1024 * 1024 -> "%.1f MB".format(b / 1024.0 / 1024.0)
        else -> "%.2f GB".format(b / 1024.0 / 1024.0 / 1024.0)
    }
}
