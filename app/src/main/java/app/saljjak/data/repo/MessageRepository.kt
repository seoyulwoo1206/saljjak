package app.saljjak.data.repo

import androidx.room.withTransaction
import app.saljjak.capture.ParsedMessage
import app.saljjak.data.db.AppDatabase
import app.saljjak.data.db.MessageEntity
import app.saljjak.data.db.RoomEntity

class MessageRepository(
    private val db: AppDatabase,
    private val media: MediaRepository,
) {
    data class Inserted(
        val messageId: Long,
        val roomId: Long,
        val packageName: String,
        val parsed: ParsedMessage,
        val roomName: String,
    )

    /**
     * 여러 알림에서 나온 메시지를 하나의 트랜잭션으로 저장한다(연속 수신 시 디스크 쓰기 최소화).
     * dedupKey 고유 인덱스로 중복 메시지는 무시된다. 실제로 새로 저장된 메시지만 반환한다.
     */
    suspend fun insertBatch(items: List<Pair<String, ParsedMessage>>, receivedAt: Long): List<Inserted> {
        if (items.isEmpty()) return emptyList()
        return db.withTransaction {
            val roomCache = HashMap<String, RoomEntity>()
            val result = ArrayList<Inserted>()
            for ((pkg, p) in items) {
                val cacheKey = "$pkg\u0001${p.roomKey}"
                var room = roomCache[cacheKey] ?: db.rooms().find(pkg, p.roomKey)
                if (room == null) {
                    val fresh = RoomEntity(
                        packageName = pkg, roomKey = p.roomKey, title = p.roomTitle, isGroup = p.isGroup,
                        lastMessageAt = 0, lastPreview = "", lastSender = null, createdAt = receivedAt,
                    )
                    val id = db.rooms().insertIgnore(fresh)
                    room = if (id > 0) fresh.copy(id = id) else db.rooms().find(pkg, p.roomKey) ?: continue
                }
                val id = db.messages().insertIgnore(
                    MessageEntity(
                        roomId = room.id, packageName = pkg, sender = p.sender, text = p.text,
                        timestamp = p.timestamp, receivedAt = receivedAt, kind = p.kind,
                        dedupKey = p.dedupKey, hasMedia = p.image != null,
                    )
                )
                if (id > 0) {
                    result += Inserted(id, room.id, pkg, p, room.displayName)
                    if (p.timestamp >= room.lastMessageAt) {
                        room = room.copy(
                            lastMessageAt = p.timestamp, lastPreview = p.text, lastSender = p.sender,
                            // 단체방 이름이 바뀐 경우 반영(별칭은 유지)
                            title = p.roomTitle, isGroup = room.isGroup || p.isGroup,
                        )
                        db.rooms().update(room)
                    }
                }
                roomCache[cacheKey] = room
            }
            result
        }
    }

    suspend fun deleteMessages(ids: List<Long>) {
        if (ids.isEmpty()) return
        ids.chunked(500).forEach { chunk ->
            val files = db.withTransaction {
                val files = db.media().fileNamesForMessages(chunk)
                val rooms = db.messages().roomIdsFor(chunk)
                db.messages().deleteByIds(chunk)
                rooms.forEach { db.rooms().refreshLast(it) }
                files
            }
            media.deleteFiles(files)
        }
    }

    suspend fun deleteRoom(roomId: Long) {
        val files = db.withTransaction {
            val files = db.media().fileNamesForRoom(roomId)
            db.rooms().delete(roomId)
            files
        }
        media.deleteFiles(files)
    }

    suspend fun deleteAllMessages() {
        db.withTransaction { db.rooms().deleteAll() }
        media.dir.listFiles()?.forEach { it.delete() }
    }
}
