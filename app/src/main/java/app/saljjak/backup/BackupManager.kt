package app.saljjak.backup

import android.content.Context
import android.net.Uri
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import androidx.room.withTransaction
import app.saljjak.BuildConfig
import app.saljjak.data.db.AppDatabase
import app.saljjak.data.db.ExclusionEntity
import app.saljjak.data.db.KeywordRuleEntity
import app.saljjak.data.db.MediaEntity
import app.saljjak.data.db.MediaStatus
import app.saljjak.data.db.MessageEntity
import app.saljjak.data.db.RoomEntity
import app.saljjak.data.db.TrackedAppEntity
import app.saljjak.data.repo.MediaRepository
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * 암호화 백업/복원.
 * 백업 파일 = BackupCrypto(비밀번호 암호화) 안에 ZIP(manifest.json, data.json, media/…).
 * 복원은 2단계: ① 파일 전체를 복호화·검증(손상·비밀번호 오류 시 DB를 건드리지 않음) ② 병합 저장.
 */
class BackupManager(
    private val context: Context,
    private val db: AppDatabase,
    private val media: MediaRepository,
) {
    data class Summary(val rooms: Int, val messages: Int, val images: Int, val createdAt: Long)
    data class RestoreResult(val roomsAdded: Int, val messagesAdded: Int, val messagesSkipped: Int, val imagesAdded: Int)

    suspend fun create(uri: Uri, password: CharArray): Summary {
        val out = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("cannot open output")
        var rooms = 0
        var messages = 0
        var images = 0
        val createdAt = System.currentTimeMillis()
        BackupCrypto.EncryptingOutputStream(BufferedOutputStream(out), password).use { enc ->
            val zip = ZipOutputStream(enc)
            zip.setLevel(5)

            zip.putNextEntry(ZipEntry(DATA))
            val jw = JsonWriter(OutputStreamWriter(NonClosingOutputStream(zip), Charsets.UTF_8))
            jw.beginObject()
            jw.name("format").value(FORMAT_VERSION)
            jw.name("appVersion").value(BuildConfig.VERSION_NAME)
            jw.name("createdAt").value(createdAt)

            jw.name("trackedApps").beginArray()
            db.trackedApps().getAll().forEach { a ->
                jw.beginObject()
                jw.name("packageName").value(a.packageName)
                jw.name("label").value(a.label)
                jw.name("enabled").value(a.enabled)
                jw.name("messagesOnly").value(a.messagesOnly)
                jw.name("addedAt").value(a.addedAt)
                jw.endObject()
            }
            jw.endArray()

            jw.name("rooms").beginArray()
            db.rooms().getAll().forEach { r ->
                jw.beginObject()
                jw.name("id").value(r.id)
                jw.name("packageName").value(r.packageName)
                jw.name("roomKey").value(r.roomKey)
                jw.name("title").value(r.title)
                r.alias?.let { jw.name("alias").value(it) }
                jw.name("isGroup").value(r.isGroup)
                jw.name("pinned").value(r.pinned)
                jw.name("favorite").value(r.favorite)
                jw.name("archived").value(r.archived)
                jw.name("lastMessageAt").value(r.lastMessageAt)
                jw.name("lastPreview").value(r.lastPreview)
                r.lastSender?.let { jw.name("lastSender").value(it) }
                jw.name("createdAt").value(r.createdAt)
                jw.endObject()
                rooms++
            }
            jw.endArray()

            jw.name("messages").beginArray()
            var after = 0L
            while (true) {
                val page = db.messages().page(after, null, Long.MIN_VALUE, Long.MAX_VALUE, 500)
                if (page.isEmpty()) break
                for (mr in page) {
                    val m = mr.message
                    jw.beginObject()
                    jw.name("id").value(m.id)
                    jw.name("roomId").value(m.roomId)
                    jw.name("packageName").value(m.packageName)
                    jw.name("sender").value(m.sender)
                    jw.name("text").value(m.text)
                    jw.name("timestamp").value(m.timestamp)
                    jw.name("receivedAt").value(m.receivedAt)
                    jw.name("kind").value(m.kind)
                    jw.name("isRead").value(m.isRead)
                    jw.name("bookmarked").value(m.bookmarked)
                    m.memo?.let { jw.name("memo").value(it) }
                    jw.name("dedupKey").value(m.dedupKey)
                    jw.name("hasMedia").value(m.hasMedia)
                    jw.name("isMine").value(m.isMine)
                    jw.endObject()
                    messages++
                }
                after = page.last().message.id
            }
            jw.endArray()

            val savedFiles = ArrayList<String>()
            jw.name("media").beginArray()
            var afterMedia = 0L
            while (true) {
                val page = db.media().page(afterMedia, 500)
                if (page.isEmpty()) break
                for (md in page) {
                    jw.beginObject()
                    jw.name("messageId").value(md.messageId)
                    jw.name("roomId").value(md.roomId)
                    md.fileName?.let { jw.name("fileName").value(it); savedFiles += it }
                    jw.name("mimeType").value(md.mimeType)
                    jw.name("sizeBytes").value(md.sizeBytes)
                    jw.name("width").value(md.width)
                    jw.name("height").value(md.height)
                    jw.name("createdAt").value(md.createdAt)
                    jw.name("status").value(md.status)
                    jw.endObject()
                }
                afterMedia = page.last().id
            }
            jw.endArray()

            jw.name("exclusions").beginArray()
            db.exclusions().getAll().forEach { e ->
                jw.beginObject()
                jw.name("type").value(e.type)
                jw.name("packageName").value(e.packageName)
                jw.name("value").value(e.value)
                jw.name("label").value(e.label)
                jw.name("createdAt").value(e.createdAt)
                jw.endObject()
            }
            jw.endArray()

            jw.name("keywordRules").beginArray()
            db.keywordRules().getAll().forEach { k ->
                jw.beginObject()
                jw.name("name").value(k.name)
                jw.name("keywords").value(k.keywords)
                jw.name("matchAll").value(k.matchAll)
                k.senderFilter?.let { jw.name("senderFilter").value(it) }
                k.roomId?.let { jw.name("roomId").value(it) }
                k.packageName?.let { jw.name("packageName").value(it) }
                jw.name("sound").value(k.sound)
                jw.name("vibrate").value(k.vibrate)
                jw.name("enabled").value(k.enabled)
                jw.name("createdAt").value(k.createdAt)
                jw.endObject()
            }
            jw.endArray()
            jw.endObject()
            jw.flush()
            zip.closeEntry()

            for (name in savedFiles) {
                val bytes = media.load(name) ?: continue // 손상된 이미지는 건너뛴다
                zip.putNextEntry(ZipEntry(MEDIA_PREFIX + name))
                zip.write(bytes)
                zip.closeEntry()
                images++
            }
            zip.finish()
        }
        return Summary(rooms, messages, images, createdAt)
    }

    /** 1단계: 파일 전체를 복호화하여 비밀번호·무결성을 확인하고 요약을 돌려준다. DB는 변경하지 않는다. */
    fun verify(uri: Uri, password: CharArray): Summary {
        var rooms = 0
        var messages = 0
        var images = 0
        var createdAt = 0L
        var sawData = false
        openZip(uri, password).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                when {
                    entry.name == DATA -> {
                        sawData = true
                        val r = JsonReader(InputStreamReader(NonClosingInputStream(zip), Charsets.UTF_8))
                        r.beginObject()
                        while (r.hasNext()) {
                            when (r.nextName()) {
                                "format" -> if (r.nextInt() > FORMAT_VERSION) throw BackupCrypto.CorruptException("newer format")
                                "createdAt" -> createdAt = r.nextLong()
                                "rooms" -> rooms = countArray(r)
                                "messages" -> messages = countArray(r)
                                else -> r.skipValue()
                            }
                        }
                        r.endObject()
                    }
                    entry.name.startsWith(MEDIA_PREFIX) -> {
                        val buf = ByteArray(16 * 1024)
                        while (zip.read(buf) >= 0) { /* 끝까지 읽어 GCM 태그를 모두 검증 */ }
                        images++
                    }
                    else -> zip.skip(Long.MAX_VALUE)
                }
            }
            // 남은 청크까지 모두 읽어 마지막 청크 표시·잘림 여부를 검증한다.
            val rest = ByteArray(8 * 1024)
            while (zip.read(rest) >= 0) { }
        }
        if (!sawData) throw BackupCrypto.CorruptException("no data")
        return Summary(rooms, messages, images, createdAt)
    }

    /** 2단계: 기존 기록에 병합한다(이미 있는 메시지는 건너뜀). */
    suspend fun restore(uri: Uri, password: CharArray): RestoreResult {
        val roomMap = HashMap<Long, Long>()
        val newMessageMap = HashMap<Long, Long>() // 새로 추가된 메시지: 옛 id → 새 id
        val pendingMedia = HashMap<String, MediaEntity>() // 옛 파일 이름 → (새 messageId로 바뀐) 메타데이터
        var roomsAdded = 0
        var messagesAdded = 0
        var messagesSkipped = 0
        var imagesAdded = 0
        val now = System.currentTimeMillis()

        // ZIP 순회는 동기 스트림이므로 엔트리 단위로 데이터를 모은 뒤 트랜잭션으로 저장한다.
        val zip = openZip(uri, password)
        zip.use {
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == DATA) {
                    val r = JsonReader(InputStreamReader(NonClosingInputStream(zip), Charsets.UTF_8))
                    r.beginObject()
                    while (r.hasNext()) {
                        when (r.nextName()) {
                            "trackedApps" -> {
                                val list = readArray(r) { readTrackedApp(it, now) }
                                db.trackedApps().insertIgnore(list)
                            }
                            "rooms" -> {
                                val list = readArray(r) { readRoom(it) }
                                db.withTransaction {
                                    for ((oldId, room) in list) {
                                        val existing = db.rooms().find(room.packageName, room.roomKey)
                                        if (existing != null) {
                                            roomMap[oldId] = existing.id
                                            if (existing.alias == null && room.alias != null) db.rooms().setAlias(existing.id, room.alias)
                                            if (room.lastMessageAt > existing.lastMessageAt) {
                                                db.rooms().update(existing.copy(lastMessageAt = room.lastMessageAt, lastPreview = room.lastPreview, lastSender = room.lastSender))
                                            }
                                        } else {
                                            val id = db.rooms().insertIgnore(room)
                                            roomMap[oldId] = id
                                            roomsAdded++
                                        }
                                    }
                                }
                            }
                            "messages" -> {
                                r.beginArray()
                                val chunk = ArrayList<Pair<Long, MessageEntity>>()
                                suspend fun flush() {
                                    db.withTransaction {
                                        for ((oldId, m) in chunk) {
                                            val roomId = roomMap[m.roomId] ?: continue
                                            val id = db.messages().insertIgnore(m.copy(roomId = roomId))
                                            if (id > 0) { newMessageMap[oldId] = id; messagesAdded++ } else messagesSkipped++
                                        }
                                    }
                                    chunk.clear()
                                }
                                while (r.hasNext()) {
                                    chunk += readMessage(r)
                                    if (chunk.size >= 500) flush()
                                }
                                if (chunk.isNotEmpty()) flush()
                                r.endArray()
                            }
                            "media" -> {
                                val list = readArray(r) { readMedia(it) }
                                db.withTransaction {
                                    for ((fileName, md) in list) {
                                        val newMsg = newMessageMap[md.messageId] ?: continue // 이미 있던 메시지는 이미지 중복 추가 안 함
                                        val newRoom = roomMap[md.roomId] ?: continue
                                        val fixed = md.copy(messageId = newMsg, roomId = newRoom)
                                        if (fileName != null && md.status == MediaStatus.SAVED) {
                                            pendingMedia[fileName] = fixed
                                        } else {
                                            db.media().insert(fixed.copy(fileName = null, sizeBytes = 0, status = if (md.status == MediaStatus.SAVED) MediaStatus.UNAVAILABLE else md.status))
                                        }
                                    }
                                }
                            }
                            "exclusions" -> {
                                val list = readArray(r) { readExclusion(it) }
                                list.forEach { db.exclusions().insert(it) }
                            }
                            "keywordRules" -> {
                                val list = readArray(r) { readRule(it) }
                                list.forEach { rule ->
                                    val mappedRoom = rule.roomId?.let { roomMap[it] }
                                    if (rule.roomId != null && mappedRoom == null) return@forEach
                                    db.keywordRules().insertIgnore(rule.copy(id = 0, roomId = mappedRoom))
                                }
                            }
                            else -> r.skipValue()
                        }
                    }
                    r.endObject()
                } else if (entry.name.startsWith(MEDIA_PREFIX)) {
                    val oldName = entry.name.removePrefix(MEDIA_PREFIX)
                    val meta = pendingMedia.remove(oldName)
                    val bytes = zip.readBytes()
                    if (meta != null) {
                        val newName = UUID.randomUUID().toString() + ".bin"
                        media.writeEncrypted(newName, bytes)
                        db.media().insert(meta.copy(id = 0, fileName = newName, sizeBytes = bytes.size.toLong()))
                        imagesAdded++
                    }
                }
            }
        }
        // 파일이 빠진 이미지는 '접근 불가'로 기록
        pendingMedia.values.forEach { db.media().insert(it.copy(id = 0, fileName = null, sizeBytes = 0, status = MediaStatus.UNAVAILABLE)) }
        roomMap.values.distinct().forEach { db.rooms().refreshLast(it) }
        return RestoreResult(roomsAdded, messagesAdded, messagesSkipped, imagesAdded)
    }

    private fun openZip(uri: Uri, password: CharArray): ZipInputStream {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("cannot open input")
        return try {
            ZipInputStream(BackupCrypto.DecryptingInputStream(BufferedInputStream(input), password))
        } catch (e: Exception) {
            input.close()
            throw e
        }
    }

    private fun countArray(r: JsonReader): Int {
        var n = 0
        r.beginArray()
        while (r.hasNext()) { r.skipValue(); n++ }
        r.endArray()
        return n
    }

    private fun <T> readArray(r: JsonReader, item: (JsonReader) -> T): List<T> {
        val out = ArrayList<T>()
        r.beginArray()
        while (r.hasNext()) out += item(r)
        r.endArray()
        return out
    }

    private inline fun JsonReader.obj(block: (String) -> Unit) {
        beginObject()
        while (hasNext()) block(nextName())
        endObject()
    }

    private fun JsonReader.str(): String? = if (peek() == JsonToken.NULL) { nextNull(); null } else nextString()

    private fun readTrackedApp(r: JsonReader, now: Long): TrackedAppEntity {
        var pkg = ""; var label = ""; var enabled = true; var messagesOnly = false; var addedAt = now
        r.obj { n ->
            when (n) {
                "packageName" -> pkg = r.nextString()
                "label" -> label = r.nextString()
                "enabled" -> enabled = r.nextBoolean()
                "messagesOnly" -> messagesOnly = r.nextBoolean()
                "addedAt" -> addedAt = r.nextLong()
                else -> r.skipValue()
            }
        }
        return TrackedAppEntity(pkg, label, enabled, messagesOnly, addedAt)
    }

    private fun readRoom(r: JsonReader): Pair<Long, RoomEntity> {
        var id = 0L; var pkg = ""; var key = ""; var title = ""; var alias: String? = null
        var group = false; var pinned = false; var fav = false; var archived = false
        var last = 0L; var preview = ""; var lastSender: String? = null; var created = 0L
        r.obj { n ->
            when (n) {
                "id" -> id = r.nextLong()
                "packageName" -> pkg = r.nextString()
                "roomKey" -> key = r.nextString()
                "title" -> title = r.nextString()
                "alias" -> alias = r.str()
                "isGroup" -> group = r.nextBoolean()
                "pinned" -> pinned = r.nextBoolean()
                "favorite" -> fav = r.nextBoolean()
                "archived" -> archived = r.nextBoolean()
                "lastMessageAt" -> last = r.nextLong()
                "lastPreview" -> preview = r.nextString()
                "lastSender" -> lastSender = r.str()
                "createdAt" -> created = r.nextLong()
                else -> r.skipValue()
            }
        }
        if (pkg.isEmpty() || key.isEmpty()) throw BackupCrypto.CorruptException("bad room")
        return id to RoomEntity(0, pkg, key, title, alias, group, pinned, fav, archived, last, preview, lastSender, created)
    }

    private fun readMessage(r: JsonReader): Pair<Long, MessageEntity> {
        var id = 0L; var roomId = 0L; var pkg = ""; var sender = ""; var text = ""; var ts = 0L; var recv = 0L
        var kind = 0; var read = false; var bm = false; var memo: String? = null; var dedup = ""; var hasMedia = false; var mine = false
        r.obj { n ->
            when (n) {
                "id" -> id = r.nextLong()
                "roomId" -> roomId = r.nextLong()
                "packageName" -> pkg = r.nextString()
                "sender" -> sender = r.nextString()
                "text" -> text = r.nextString()
                "timestamp" -> ts = r.nextLong()
                "receivedAt" -> recv = r.nextLong()
                "kind" -> kind = r.nextInt()
                "isRead" -> read = r.nextBoolean()
                "bookmarked" -> bm = r.nextBoolean()
                "memo" -> memo = r.str()
                "dedupKey" -> dedup = r.nextString()
                "hasMedia" -> hasMedia = r.nextBoolean()
                "isMine" -> mine = r.nextBoolean()
                else -> r.skipValue()
            }
        }
        if (dedup.isEmpty()) throw BackupCrypto.CorruptException("bad message")
        return id to MessageEntity(0, roomId, pkg, sender, text, ts, recv, kind, read, bm, memo, dedup, hasMedia, mine)
    }

    private fun readMedia(r: JsonReader): Pair<String?, MediaEntity> {
        var msg = 0L; var room = 0L; var file: String? = null; var mime = "image/*"; var size = 0L
        var w = 0; var h = 0; var created = 0L; var status = MediaStatus.UNAVAILABLE
        r.obj { n ->
            when (n) {
                "messageId" -> msg = r.nextLong()
                "roomId" -> room = r.nextLong()
                "fileName" -> file = r.str()
                "mimeType" -> mime = r.nextString()
                "sizeBytes" -> size = r.nextLong()
                "width" -> w = r.nextInt()
                "height" -> h = r.nextInt()
                "createdAt" -> created = r.nextLong()
                "status" -> status = r.nextInt()
                else -> r.skipValue()
            }
        }
        return file to MediaEntity(0, msg, room, file, mime, size, w, h, created, status)
    }

    private fun readExclusion(r: JsonReader): ExclusionEntity {
        var type = 0; var pkg = ""; var value = ""; var label = ""; var created = 0L
        r.obj { n ->
            when (n) {
                "type" -> type = r.nextInt()
                "packageName" -> pkg = r.nextString()
                "value" -> value = r.nextString()
                "label" -> label = r.nextString()
                "createdAt" -> created = r.nextLong()
                else -> r.skipValue()
            }
        }
        return ExclusionEntity(0, type, pkg, value, label, created)
    }

    private fun readRule(r: JsonReader): KeywordRuleEntity {
        var name = ""; var kw = ""; var all = false; var sender: String? = null; var roomId: Long? = null
        var pkg: String? = null; var sound = true; var vib = true; var enabled = true; var created = 0L
        r.obj { n ->
            when (n) {
                "name" -> name = r.nextString()
                "keywords" -> kw = r.nextString()
                "matchAll" -> all = r.nextBoolean()
                "senderFilter" -> sender = r.str()
                "roomId" -> roomId = r.nextLong()
                "packageName" -> pkg = r.str()
                "sound" -> sound = r.nextBoolean()
                "vibrate" -> vib = r.nextBoolean()
                "enabled" -> enabled = r.nextBoolean()
                "createdAt" -> created = r.nextLong()
                else -> r.skipValue()
            }
        }
        return KeywordRuleEntity(0, name, kw, all, sender, roomId, pkg, sound, vib, enabled, created)
    }

    private class NonClosingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = flush()
    }

    private class NonClosingInputStream(input: InputStream) : FilterInputStream(input) {
        override fun close() {}
    }

    companion object {
        private const val FORMAT_VERSION = 1
        private const val DATA = "data.json"
        private const val MEDIA_PREFIX = "media/"
    }
}
