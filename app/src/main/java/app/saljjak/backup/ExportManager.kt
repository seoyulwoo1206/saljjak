package app.saljjak.backup

import android.content.Context
import android.net.Uri
import android.util.JsonWriter
import app.saljjak.data.db.AppDatabase
import app.saljjak.data.db.MessageWithRoom
import app.saljjak.data.db.RoomEntity
import java.io.BufferedWriter
import java.io.IOException
import java.io.OutputStreamWriter

/**
 * 평문 내보내기(TXT/CSV/JSON). 사용자가 직접 저장 위치를 고른 경우(Storage Access Framework)에만 실행된다.
 * 내보낸 파일은 암호화되지 않으므로 화면에서 이를 안내한다.
 */
class ExportManager(private val context: Context, private val db: AppDatabase) {

    suspend fun export(uri: Uri, format: ExportFormat, roomId: Long?, from: Long, to: Long): Int {
        val rooms: List<RoomEntity> = if (roomId != null) listOfNotNull(db.rooms().get(roomId))
        else db.rooms().getAll().sortedBy { it.displayName }
        val pm = context.packageManager
        fun appLabel(pkg: String) = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

        val os = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("cannot open output")
        var count = 0
        os.use { raw ->
            val w = BufferedWriter(OutputStreamWriter(raw, Charsets.UTF_8))
            when (format) {
                ExportFormat.TXT -> {
                    for (room in rooms) {
                        var wroteHeader = false
                        forEachMessage(room.id, from, to) { m ->
                            if (!wroteHeader) {
                                if (count > 0) w.newLine()
                                w.write(ExportFormatter.txtRoomHeader(room.displayName, appLabel(room.packageName))); w.newLine()
                                wroteHeader = true
                            }
                            w.write(ExportFormatter.txtLine(m.message.sender, m.message.timestamp, m.message.text, m.message.memo)); w.newLine()
                            count++
                        }
                    }
                    w.flush()
                }
                ExportFormat.CSV -> {
                    w.write("\uFEFF") // 엑셀에서 한글이 깨지지 않도록 BOM
                    w.write(ExportFormatter.CSV_HEADER); w.write("\r\n")
                    for (room in rooms) {
                        val app = appLabel(room.packageName)
                        forEachMessage(room.id, from, to) { m ->
                            w.write(ExportFormatter.csvRow(app, room.displayName, m.message.sender, m.message.timestamp, m.message.text, m.message.bookmarked, m.message.memo))
                            w.write("\r\n")
                            count++
                        }
                    }
                    w.flush()
                }
                ExportFormat.JSON -> {
                    val jw = JsonWriter(w)
                    jw.setIndent("  ")
                    jw.beginObject()
                    jw.name("exportedAt").value(ExportFormatter.formatTime(System.currentTimeMillis()))
                    jw.name("rooms").beginArray()
                    for (room in rooms) {
                        jw.beginObject()
                        jw.name("app").value(appLabel(room.packageName))
                        jw.name("package").value(room.packageName)
                        jw.name("room").value(room.displayName)
                        jw.name("group").value(room.isGroup)
                        jw.name("messages").beginArray()
                        forEachMessage(room.id, from, to) { m ->
                            jw.beginObject()
                            jw.name("sender").value(m.message.sender)
                            jw.name("time").value(ExportFormatter.formatTime(m.message.timestamp))
                            jw.name("timestamp").value(m.message.timestamp)
                            jw.name("text").value(m.message.text)
                            if (m.message.bookmarked) jw.name("bookmarked").value(true)
                            m.message.memo?.let { jw.name("memo").value(it) }
                            jw.endObject()
                            count++
                        }
                        jw.endArray()
                        jw.endObject()
                    }
                    jw.endArray()
                    jw.endObject()
                    jw.flush()
                }
            }
        }
        return count
    }

    private suspend fun forEachMessage(roomId: Long, from: Long, to: Long, block: (MessageWithRoom) -> Unit) {
        var afterTs = Long.MIN_VALUE
        var afterId = Long.MIN_VALUE
        while (true) {
            val page = db.messages().pageRoomByTime(roomId, from, to, afterTs, afterId, 500)
            if (page.isEmpty()) return
            page.forEach(block)
            val last = page.last().message
            afterTs = last.timestamp
            afterId = last.id
            if (page.size < 500) return
        }
    }
}
